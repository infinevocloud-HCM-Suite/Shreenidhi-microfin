const { StepError, safeErrorText, startRun, finishRun } = require('../lib/db');
const { syncSettingsWithAudit, copyLocations, recordDiff, upsertIdMap } = require('../lib/masters-sync');
const {
  cleanText,
  normalizeEmail,
  normalizeIndianPhone,
  normalizeAadhaar,
  normalizePan,
  normalizePincode,
  normalizeLoanType,
  normalizeRoleCode,
  normalizeUsername,
  fitsRolePermission,
  fitsBranchWorkspace,
  isAgentRoleName
} = require('../lib/normalize');
const { resolveCrosswalk } = require('../lib/permission-crosswalk');

const SCOPE_RANK = { OWN: 1, BRANCH: 2, ALL: 3 };

// Each part of the step commits on its own (T-45 §8.3), so a failure in a later part keeps the earlier ones.
async function inTransaction(pool, fn) {
  const conn = await pool.getConnection();
  try {
    await conn.beginTransaction();
    const result = await fn(conn);
    await conn.commit();
    return result;
  } catch (err) {
    await conn.rollback();
    throw err;
  } finally {
    conn.release();
  }
}

// Lock timeouts and deadlocks end the whole transaction; every other database error belongs to one row.
function isRowError(err) {
  return Boolean(err && (err.errno || err.sqlState) && err.errno !== 1205 && err.errno !== 1213);
}

// A bad row never stops the good rows (T-45 rule 9): the row's writes run inside a savepoint; when the
// database rejects them, only that row is undone and onReject lists it with a coded reason.
async function rowGuard(conn, write, onReject) {
  await conn.query('SAVEPOINT migration_row');
  try {
    await write();
    await conn.query('RELEASE SAVEPOINT migration_row');
  } catch (err) {
    if (!isRowError(err)) throw err;
    await conn.query('ROLLBACK TO SAVEPOINT migration_row');
    await onReject(err);
  }
}

async function verifyTargetTables(pool) {
  const [rows] = await pool.query(
    `SELECT table_schema, table_name
       FROM information_schema.tables
      WHERE (table_schema = 'sn_core' AND table_name IN ('roles', 'permission', 'role_permission', 'user_login', 'users', 'user_role', 'user_branch'))
         OR (table_schema = 'sn_business' AND table_name = 'customer')`
  );
  const found = new Set(rows.map((r) => `${r.table_schema ?? r.TABLE_SCHEMA}.${r.table_name ?? r.TABLE_NAME}`.toLowerCase()));
  const required = [
    'sn_core.roles',
    'sn_core.permission',
    'sn_core.role_permission',
    'sn_core.user_login',
    'sn_core.users',
    'sn_core.user_role',
    'sn_core.user_branch',
    'sn_business.customer'
  ];
  const missing = required.filter((t) => !found.has(t));
  if (missing.length) {
    throw new StepError(`Target schema missing tables required for the T-45 full copy: ${missing.join(', ')}`);
  }
}

async function copyRolesAndGrants(conn, pool, runId) {
  const [permRows] = await conn.query(`SELECT id, code, loan_type FROM sn_core.permission`);
  const permByCode = new Map(permRows.map((p) => [p.code, { id: Number(p.id), loanType: p.loan_type }]));

  const [legacyRoles] = await conn.query(`SELECT id, role_name, role_description, loan_type FROM sn_legacy.roles ORDER BY id`);
  const roleIdMap = new Map();
  let rolesCopied = 0;
  let adminMapped = 0;
  const agentRoles = [];

  for (const r of legacyRoles) {
    const loanType = normalizeLoanType(r.loan_type);
    const name = cleanText(r.role_name, 80) || `ROLE_${r.id}`;
    let code = normalizeRoleCode(name, loanType, r.id);
    const desc = cleanText(r.role_description, 255);
    const singleBranch = isAgentRoleName(name) ? 1 : 0;

    // Preserve Flyway-seeded ADMIN role intact when legacy role matches (ADMIN, BOTH)
    if (code === 'ADMIN' || (name.toUpperCase() === 'ADMIN' && loanType === 'BOTH')) {
      const [adminRow] = await conn.query(`SELECT id, code, loan_type, system_role FROM sn_core.roles WHERE code = 'ADMIN'`);
      if (adminRow.length) {
        const targetId = Number(adminRow[0].id);
        roleIdMap.set(Number(r.id), { id: targetId, code: 'ADMIN', loanType: 'BOTH', systemRole: true, singleBranch: 0 });
        await upsertIdMap(conn, 'ROLE', r.id, 'ADMIN', 'sn_core', 'roles', targetId);
        adminMapped++;
        continue;
      }
    }

    const [existingByKey] = await conn.query(
      `SELECT id, code, system_role FROM sn_core.roles WHERE code = ? OR (LOWER(name) = LOWER(?) AND loan_type = ?) LIMIT 1`,
      [code, name, loanType]
    );
    let targetId;
    let isSystemRole = false;

    if (existingByKey.length) {
      targetId = Number(existingByKey[0].id);
      code = existingByKey[0].code;
      isSystemRole = Number(existingByKey[0].system_role) === 1;
      if (!isSystemRole) {
        await conn.execute(
          `UPDATE sn_core.roles SET description = ?, single_branch = ?, updated_at = NOW(3), updated_by = 1 WHERE id = ?`,
          [desc, singleBranch, targetId]
        );
      }
    } else {
      const [codeTaken] = await conn.query(`SELECT id FROM sn_core.roles WHERE code = ?`, [code]);
      if (codeTaken.length) {
        code = `${code.slice(0, 34)}_${r.id}`.slice(0, 40);
      }
      const [ins] = await conn.execute(
        `INSERT INTO sn_core.roles (code, name, description, loan_type, system_role, single_branch, active, created_at, created_by)
         VALUES (?, ?, ?, ?, 0, ?, 1, NOW(3), 1)`,
        [code, name, desc, loanType, singleBranch]
      );
      targetId = Number(ins.insertId);
    }

    roleIdMap.set(Number(r.id), { id: targetId, code, loanType, systemRole: isSystemRole, singleBranch });
    if (singleBranch === 1 && !isSystemRole) agentRoles.push(code);
    await upsertIdMap(conn, 'ROLE', r.id, code, 'sn_core', 'roles', targetId);
    rolesCopied++;
  }

  const [mappings] = await conn.query(
    `SELECT ram.role_id, ram.loan_type, a.action_name
       FROM sn_legacy.role_action_mapping ram
       JOIN sn_legacy.actions a ON a.id = ram.action_id
      ORDER BY ram.id`
  );

  let grantsUpserted = 0;
  let unmappedRoleGrants = 0;
  let pendingPermissionSeedGrants = 0;
  let skippedFitGrants = 0;

  for (const m of mappings) {
    const roleInfo = roleIdMap.get(Number(m.role_id));
    if (!roleInfo || roleInfo.systemRole) continue;

    const mapped = resolveCrosswalk(m.action_name);
    if (!mapped) {
      unmappedRoleGrants++;
      continue;
    }

    for (const target of mapped) {
      const perm = permByCode.get(target.code);
      if (!perm) {
        pendingPermissionSeedGrants++;
        continue;
      }
      if (!fitsRolePermission(roleInfo.loanType, perm.loanType)) {
        skippedFitGrants++;
        continue;
      }

      const [existing] = await conn.query(
        `SELECT id, scope FROM sn_core.role_permission WHERE role_id = ? AND permission_id = ?`,
        [roleInfo.id, perm.id]
      );
      if (existing.length) {
        if ((SCOPE_RANK[target.scope] || 0) > (SCOPE_RANK[existing[0].scope] || 0)) {
          await conn.execute(
            `UPDATE sn_core.role_permission SET scope = ?, updated_at = NOW(3), updated_by = 1 WHERE id = ?`,
            [target.scope, existing[0].id]
          );
          grantsUpserted++;
        }
      } else {
        await conn.execute(
          `INSERT INTO sn_core.role_permission (role_id, permission_id, scope, created_at, created_by)
           VALUES (?, ?, ?, NOW(3), 1)`,
          [roleInfo.id, perm.id, target.scope]
        );
        grantsUpserted++;
      }
    }
  }

  return {
    counts: {
      rolesCopied,
      adminMapped,
      agentRoles,
      grantsUpserted,
      unmappedRoleGrants,
      pendingPermissionSeedGrants,
      skippedFitGrants
    },
    roleIdMap
  };
}

function clusterLegacyUsers(legacyUsers) {
  const n = legacyUsers.length;
  const parent = Array.from({ length: n }, (_, i) => i);
  const find = (x) => (parent[x] === x ? x : (parent[x] = find(parent[x])));
  const union = (a, b) => {
    const ra = find(a);
    const rb = find(b);
    if (ra !== rb) parent[rb] = ra;
  };

  const byEmail = new Map();
  const byPhone = new Map();
  let usersInvalidPhones = 0;

  legacyUsers.forEach((u, idx) => {
    const email = normalizeEmail(u.email);
    const phone = normalizeIndianPhone(u.phone_no);
    if (u.phone_no && String(u.phone_no).trim() && !phone) {
      usersInvalidPhones++;
    }
    if (email) {
      if (byEmail.has(email)) union(idx, byEmail.get(email));
      else byEmail.set(email, idx);
    }
    if (phone) {
      if (byPhone.has(phone)) union(idx, byPhone.get(phone));
      else byPhone.set(phone, idx);
    }
  });

  const groups = new Map();
  legacyUsers.forEach((u, idx) => {
    const root = find(idx);
    if (!groups.has(root)) groups.set(root, []);
    groups.get(root).push({
      ...u,
      normEmail: normalizeEmail(u.email),
      normPhone: normalizeIndianPhone(u.phone_no)
    });
  });

  return { clusters: [...groups.values()], usersInvalidPhones };
}

async function resolveUniqueUsername(conn, preferred, existingLoginId) {
  let candidate = preferred;
  let suffix = 1;
  while (true) {
    const [rows] = await conn.query(`SELECT id FROM sn_core.user_login WHERE username = ?`, [candidate]);
    if (!rows.length || Number(rows[0].id) === existingLoginId) return candidate;
    const tag = `_${suffix++}`;
    candidate = `${preferred.slice(0, 60 - tag.length)}${tag}`;
  }
}

async function resolveUniqueEmployeeCode(conn, rawEmpCode, existingUserId) {
  if (!rawEmpCode) return null;
  let candidate = rawEmpCode.slice(0, 20);
  let suffix = 1;
  while (true) {
    const [rows] = await conn.query(`SELECT id FROM sn_core.users WHERE employee_code = ?`, [candidate]);
    if (!rows.length || Number(rows[0].id) === existingUserId) return candidate;
    const tag = `_${suffix++}`;
    candidate = `${rawEmpCode.slice(0, 20 - tag.length)}${tag}`;
  }
}

async function copyUsersAndLinks(conn, pool, runId, branchIdMap, roleIdMap) {
  const [legacyUsers] = await conn.query(`SELECT id, email, first_name, last_name, loan_type, phone_no, user_id, username FROM sn_legacy.users ORDER BY id`);
  const [userRoles] = await conn.query(`SELECT user_id, role_id FROM sn_legacy.user_role_mapping ORDER BY id`);
  const [userBranches] = await conn.query(`SELECT user_id, branch_id FROM sn_legacy.user_branch_mapping ORDER BY id`);

  const rolesByUserKey = new Map();
  for (const ur of userRoles) {
    const key = String(ur.user_id || '').trim();
    if (!rolesByUserKey.has(key)) rolesByUserKey.set(key, []);
    rolesByUserKey.get(key).push(Number(ur.role_id));
  }

  const branchesByUserKey = new Map();
  for (const ub of userBranches) {
    const key = String(ub.user_id || '').trim();
    if (!branchesByUserKey.has(key)) branchesByUserKey.set(key, []);
    branchesByUserKey.get(key).push(Number(ub.branch_id));
  }

  const { clusters, usersInvalidPhones } = clusterLegacyUsers(legacyUsers);

  let usersCopied = 0;
  let mergedPeople = 0;
  const mergedUserGroups = [];
  let userConflicts = 0;
  let userRolesLinked = 0;
  let userBranchesLinked = 0;
  let userBranchMismatches = 0;
  let singleBranchConflicts = 0;
  let usersRejected = 0;

  for (const cluster of clusters) {
    const primary = cluster[0];
    const emails = [...new Set(cluster.map((u) => u.normEmail).filter(Boolean))];
    const phones = [...new Set(cluster.map((u) => u.normPhone).filter(Boolean))];

    if (emails.length > 1 || phones.length > 1) {
      const legacyKey = `USR-${primary.id}`;
      const { status } = await recordDiff(
        pool,
        runId,
        'CORE',
        'USER_IDENTITY_CONFLICT',
        legacyKey,
        'identity_cluster',
        `emails=${emails.length},phones=${phones.length}`,
        'SKIPPED',
        'AMBIGUOUS_MERGE'
      );
      if (status === 'OPEN') userConflicts++;
      continue;
    }

    const email = emails[0] || null;
    const phone = phones[0] || null;
    const legacyIds = cluster.map((u) => Number(u.id));

    // Look up the existing user: migration_id_map, then the legacy staff id kept as employee_code (the
    // natural key that survives a fresh restore, rule 8), then e-mail or phone. Never the system user.
    let targetUserId = null;
    let targetLoginId = null;

    const [mappedRows] = await conn.query(
      `SELECT u.id AS user_id, u.login_id
         FROM sn_legacy.migration_id_map m
         JOIN sn_core.users u ON u.id = m.target_id
        WHERE m.entity_kind = 'USER' AND m.legacy_id IN (${legacyIds.map(() => '?').join(',')})
        LIMIT 1`,
      legacyIds
    );
    if (mappedRows.length) {
      targetUserId = Number(mappedRows[0].user_id);
      targetLoginId = Number(mappedRows[0].login_id);
    }
    if (!targetUserId) {
      const empCodes = [...new Set(cluster.map((u) => cleanText(u.user_id || String(u.id), 20)).filter(Boolean))];
      const [codeMatch] = await conn.query(
        `SELECT u.id AS user_id, u.login_id
           FROM sn_core.users u
          WHERE u.login_id <> 1 AND u.employee_code IN (${empCodes.map(() => '?').join(',')})
          ORDER BY u.id
          LIMIT 1`,
        empCodes
      );
      if (codeMatch.length) {
        targetUserId = Number(codeMatch[0].user_id);
        targetLoginId = Number(codeMatch[0].login_id);
      }
    }
    if (!targetUserId && (email || phone)) {
      const conds = [];
      const params = [];
      if (email) { conds.push('LOWER(email) = ?'); params.push(email); }
      if (phone) { conds.push('phone = ?'); params.push(phone); }
      const [loginMatch] = await conn.query(
        `SELECT l.id AS login_id, u.id AS user_id
           FROM sn_core.user_login l
           JOIN sn_core.users u ON u.login_id = l.id
          WHERE l.id <> 1 AND (${conds.join(' OR ')})
          LIMIT 1`,
        params
      );
      if (loginMatch.length) {
        targetLoginId = Number(loginMatch[0].login_id);
        targetUserId = Number(loginMatch[0].user_id);
      }
    }

    await rowGuard(conn, async () => {
      const username = await resolveUniqueUsername(conn, normalizeUsername(primary.username, primary.id), targetLoginId);
      const firstName = cleanText(primary.first_name, 60) || `User${primary.id}`;
      const lastName = cleanText(primary.last_name, 60);
      const empCode = await resolveUniqueEmployeeCode(conn, cleanText(primary.user_id || String(primary.id), 20), targetUserId);

      if (targetLoginId && targetUserId) {
        await conn.execute(
          `UPDATE sn_core.user_login
              SET username = ?, email = ?, phone = ?, updated_at = NOW(3), updated_by = 1
            WHERE id = ?`,
          [username, email, phone, targetLoginId]
        );
        await conn.execute(
          `UPDATE sn_core.users
              SET first_name = ?, last_name = ?, employee_code = ?, updated_at = NOW(3), updated_by = 1
            WHERE id = ?`,
          [firstName, lastName, empCode, targetUserId]
        );
      } else {
        const [insLogin] = await conn.execute(
          `INSERT INTO sn_core.user_login
             (username, email, phone, password_hash, must_reset_password, failed_attempts, active, created_at, created_by)
           VALUES (?, ?, ?, '!', 1, 0, 1, NOW(3), 1)`,
          [username, email, phone]
        );
        targetLoginId = Number(insLogin.insertId);
        const [insUser] = await conn.execute(
          `INSERT INTO sn_core.users
             (login_id, first_name, last_name, employee_code, default_workspace, active, created_at, created_by)
           VALUES (?, ?, ?, ?, NULL, 1, NOW(3), 1)`,
          [targetLoginId, firstName, lastName, empCode]
        );
        targetUserId = Number(insUser.insertId);
      }

      for (const u of cluster) {
        await upsertIdMap(conn, 'USER', u.id, u.user_id || String(u.id), 'sn_core', 'users', targetUserId);
      }

      // Gather union of roles and branches across all merged legacy rows
      const userKeys = [...new Set(cluster.flatMap((u) => [u.user_id, String(u.id)]).filter(Boolean).map((k) => String(k).trim()))];
      const targetRoles = new Map();
      for (const k of userKeys) {
        for (const legacyRoleId of (rolesByUserKey.get(k) || [])) {
          const mapped = roleIdMap.get(legacyRoleId);
          if (mapped) targetRoles.set(mapped.id, mapped);
        }
      }

      const workspaces = new Set();
      const singleBranchTypes = new Set();
      for (const role of targetRoles.values()) {
        await conn.execute(
          `INSERT IGNORE INTO sn_core.user_role (user_id, role_id, created_at, created_by) VALUES (?, ?, NOW(3), 1)`,
          [targetUserId, role.id]
        );
        userRolesLinked++;
        if (role.loanType === 'BOTH') {
          workspaces.add('BUSINESS');
          workspaces.add('GROUP');
          if (role.singleBranch === 1) {
            singleBranchTypes.add('BUSINESS');
            singleBranchTypes.add('GROUP');
          }
        } else {
          workspaces.add(role.loanType);
          if (role.singleBranch === 1) singleBranchTypes.add(role.loanType);
        }
      }

      const candidateBranches = new Map();
      for (const k of userKeys) {
        for (const legacyBranchId of (branchesByUserKey.get(k) || [])) {
          const b = branchIdMap.get(legacyBranchId);
          if (b) candidateBranches.set(b.id, b);
        }
      }

      const fittingBranches = [];
      for (const b of candidateBranches.values()) {
        if (!fitsBranchWorkspace(b.loanType, workspaces)) {
          const { status } = await recordDiff(
            pool,
            runId,
            'CORE',
            'USER_BRANCH_MISMATCH',
            `USR-${primary.id}`,
            `branch:${b.code}`,
            b.loanType,
            [...workspaces].join(',') || 'NONE',
            'OUTSIDE_WORKSPACES'
          );
          if (status === 'OPEN') userBranchMismatches++;
          continue;
        }
        fittingBranches.push(b);
      }

      fittingBranches.sort((a, b) => a.id - b.id);
      const blockedBranchIds = new Set();
      for (const lt of singleBranchTypes) {
        const ltBranches = fittingBranches.filter((b) => b.loanType === lt || b.loanType === 'BOTH');
        if (ltBranches.length > 1) {
          const { status } = await recordDiff(
            pool,
            runId,
            'CORE',
            'USER_SINGLE_BRANCH_CONFLICT',
            `USR-${primary.id}`,
            `branch_count:${lt}`,
            String(ltBranches.length),
            '1',
            'KEPT_PRIMARY_BRANCH'
          );
          if (status === 'OPEN') singleBranchConflicts++;
          for (let idx = 1; idx < ltBranches.length; idx++) {
            blockedBranchIds.add(ltBranches[idx].id);
          }
        }
      }
      const branchesToKeep = fittingBranches.filter((b) => !blockedBranchIds.has(b.id));

      for (let i = 0; i < branchesToKeep.length; i++) {
        const b = branchesToKeep[i];
        await conn.execute(
          `INSERT INTO sn_core.user_branch (user_id, branch_id, primary_branch, created_at, created_by)
           VALUES (?, ?, ?, NOW(3), 1)
           ON DUPLICATE KEY UPDATE primary_branch = VALUES(primary_branch), updated_at = NOW(3), updated_by = 1`,
          [targetUserId, b.id, i === 0 ? 1 : 0]
        );
        userBranchesLinked++;
      }

      usersCopied++;
      if (cluster.length > 1) {
        mergedPeople++;
        mergedUserGroups.push(legacyIds.map((id) => `USR-${id}`).join('+'));
      }
    }, async (err) => {
      await recordDiff(pool, runId, 'CORE', 'USER_REJECTED', `USR-${primary.id}`, 'row', 'REJECTED', 'SKIPPED', safeErrorText(err));
      usersRejected++;
    });
  }

  return {
    usersRejected,
    usersCopied,
    mergedPeople,
    mergedUserGroups,
    usersInvalidPhones,
    userConflicts,
    userRolesLinked,
    userBranchesLinked,
    userBranchMismatches,
    singleBranchConflicts
  };
}

async function copyBusinessCustomers(conn, pool, runId, branchIdMap) {
  const [apps] = await conn.query(`SELECT id, customer_id, branch_id FROM sn_legacy.loan_applications ORDER BY id DESC`);
  const appIdToLegacyBranchId = new Map();
  const custIdToLatestBranchId = new Map();
  for (const a of apps) {
    if (a.branch_id == null) continue;
    appIdToLegacyBranchId.set(Number(a.id), Number(a.branch_id));
    if (!custIdToLatestBranchId.has(Number(a.customer_id))) {
      custIdToLatestBranchId.set(Number(a.customer_id), Number(a.branch_id));
    }
  }

  const [stateRows] = await conn.query(`SELECT id, name FROM sn_core.state`);
  const stateByName = new Map(stateRows.map((s) => [String(s.name).trim().toLowerCase(), Number(s.id)]));

  const [existingCustomers] = await conn.query(
    `SELECT id, customer_number, aadhaar_number, phone, pan_number, migrated_from FROM sn_business.customer`
  );
  const byMigratedFrom = new Map();
  const ownerByAadhaar = new Map();
  const ownerByPhone = new Map();
  const ownerByPan = new Map();
  for (const ec of existingCustomers) {
    if (ec.pan_number) ownerByPan.set(ec.pan_number, { customerNumber: ec.customer_number, migratedFrom: ec.migrated_from });
    if (ec.migrated_from) byMigratedFrom.set(String(ec.migrated_from), ec);
    ownerByAadhaar.set(ec.aadhaar_number, { customerNumber: ec.customer_number, migratedFrom: ec.migrated_from });
    ownerByPhone.set(ec.phone, { customerNumber: ec.customer_number, migratedFrom: ec.migrated_from });
  }

  const [legacyCustomers] = await conn.query(
    `SELECT id, aadhaar_number, name, gender, marital_status, dob, phone, email, pan_number,
            address, district, state, pincode, business_name, business_type, source_application_id
       FROM sn_legacy.customer
      ORDER BY id`
  );

  let customersCopied = 0;
  let customersQuarantined = 0;

  for (const c of legacyCustomers) {
    const legacyKey = `CUST-${c.id}`;
    const legacyBranchId =
      (c.source_application_id != null ? appIdToLegacyBranchId.get(Number(c.source_application_id)) : null) ??
      custIdToLatestBranchId.get(Number(c.id));
    const targetBranch = legacyBranchId != null ? branchIdMap.get(Number(legacyBranchId)) : null;

    if (!targetBranch) {
      await recordDiff(pool, runId, 'BUSINESS', 'CUSTOMER_HYGIENE', legacyKey, 'branch_id', 'MISSING', 'SKIPPED', 'MISSING_BRANCH');
      customersQuarantined++;
      continue;
    }

    const aadhaar = normalizeAadhaar(c.aadhaar_number);
    if (!aadhaar) {
      await recordDiff(pool, runId, 'BUSINESS', 'CUSTOMER_HYGIENE', legacyKey, 'aadhaar_number', 'INVALID', 'SKIPPED', 'INVALID_OR_MISSING_AADHAAR');
      customersQuarantined++;
      continue;
    }

    const phone = normalizeIndianPhone(c.phone);
    if (!phone) {
      await recordDiff(pool, runId, 'BUSINESS', 'CUSTOMER_HYGIENE', legacyKey, 'phone', 'INVALID', 'SKIPPED', 'INVALID_OR_MISSING_PHONE');
      customersQuarantined++;
      continue;
    }

    const name = cleanText(c.name, 120);
    const address = cleanText(c.address, 500);
    if (!name || !address) {
      await recordDiff(
        pool,
        runId,
        'BUSINESS',
        'CUSTOMER_HYGIENE',
        legacyKey,
        !name ? 'name' : 'address',
        'MISSING',
        'SKIPPED',
        'MISSING_REQUIRED_TEXT'
      );
      customersQuarantined++;
      continue;
    }

    const migStr = String(c.id);
    const aadhaarOwner = ownerByAadhaar.get(aadhaar);
    if (aadhaarOwner && aadhaarOwner.migratedFrom !== migStr) {
      await recordDiff(pool, runId, 'BUSINESS', 'CUSTOMER_CONFLICT', legacyKey, 'aadhaar_number', 'DUPLICATE', aadhaarOwner.customerNumber, 'DUPLICATE_AADHAAR');
      customersQuarantined++;
      continue;
    }
    const phoneOwner = ownerByPhone.get(phone);
    if (phoneOwner && phoneOwner.migratedFrom !== migStr) {
      await recordDiff(pool, runId, 'BUSINESS', 'CUSTOMER_CONFLICT', legacyKey, 'phone', 'DUPLICATE', phoneOwner.customerNumber, 'DUPLICATE_PHONE');
      customersQuarantined++;
      continue;
    }

    // PAN is unique in sn_business.customer; a second customer with the same PAN is listed, not guessed.
    const pan = normalizePan(c.pan_number);
    const panOwner = pan ? ownerByPan.get(pan) : null;
    if (panOwner && panOwner.migratedFrom !== migStr) {
      await recordDiff(pool, runId, 'BUSINESS', 'CUSTOMER_CONFLICT', legacyKey, 'pan_number', 'DUPLICATE', panOwner.customerNumber, 'DUPLICATE_PAN');
      customersQuarantined++;
      continue;
    }
    const pincode = normalizePincode(c.pincode);
    const email = normalizeEmail(c.email);
    const rawGender = cleanText(c.gender, 20);
    const genderUpper = rawGender ? rawGender.toUpperCase() : null;
    const gender = genderUpper && ['MALE', 'FEMALE', 'OTHER'].includes(genderUpper) ? genderUpper : null;
    const rawMarital = cleanText(c.marital_status, 30);
    const maritalUpper = rawMarital ? rawMarital.toUpperCase() : null;
    const maritalStatus = maritalUpper && ['SINGLE', 'MARRIED', 'DIVORCED', 'WIDOWED'].includes(maritalUpper) ? maritalUpper : null;
    const district = cleanText(c.district, 80);
    const businessName = cleanText(c.business_name, 150);
    const businessType = cleanText(c.business_type, 40);
    const stateId = c.state ? stateByName.get(String(c.state).trim().toLowerCase()) || null : null;

    const existing = byMigratedFrom.get(migStr);
    let targetId;
    let customerNumber;

    await rowGuard(conn, async () => {

      if (existing) {
        targetId = Number(existing.id);
        customerNumber = existing.customer_number;
        await conn.execute(
          `UPDATE sn_business.customer
              SET aadhaar_number = ?, pan_number = ?, name = ?, gender = ?, date_of_birth = ?, marital_status = ?,
                  phone = ?, email = ?, address = ?, district = ?, state_id = ?, pincode = ?,
                  business_name = ?, business_type = ?, branch_id = ?,
                  updated_at = NOW(3), updated_by = 1
            WHERE id = ?`,
          [aadhaar, pan, name, gender, c.dob || null, maritalStatus, phone, email, address, district, stateId, pincode, businessName, businessType, targetBranch.id, targetId]
        );
      } else {
        customerNumber = `CUS-${String(c.id).padStart(6, '0')}`;
        const [ins] = await conn.execute(
          `INSERT INTO sn_business.customer
             (customer_number, aadhaar_number, pan_number, name, gender, date_of_birth, marital_status,
              phone, email, address, district, state_id, pincode, business_name, business_type,
              branch_id, status, migrated_from, created_at, created_by)
           VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 'ACTIVE', ?, NOW(3), 1)`,
          [customerNumber, aadhaar, pan, name, gender, c.dob || null, maritalStatus, phone, email, address, district, stateId, pincode, businessName, businessType, targetBranch.id, migStr]
        );
        targetId = Number(ins.insertId);
        byMigratedFrom.set(migStr, { id: targetId, customer_number: customerNumber });
      }

      await upsertIdMap(conn, 'CUSTOMER', c.id, customerNumber, 'sn_business', 'customer', targetId);
      ownerByAadhaar.set(aadhaar, { customerNumber, migratedFrom: migStr });
      ownerByPhone.set(phone, { customerNumber, migratedFrom: migStr });
      if (pan) ownerByPan.set(pan, { customerNumber, migratedFrom: migStr });
      customersCopied++;
    }, async (err) => {
      // e.g. a date of birth the database refuses: listed by code only, never with the value.
      if (!existing) byMigratedFrom.delete(migStr);
      await recordDiff(pool, runId, 'BUSINESS', 'CUSTOMER_REJECTED', legacyKey, 'row', 'REJECTED', 'SKIPPED', safeErrorText(err));
      customersQuarantined++;
    });
  }

  return { customersCopied, customersQuarantined };
}

async function run({ pool, opts }) {
  const runId = await startRun(pool, '03-masters', opts.mode);
  try {
    await verifyTargetTables(pool);

    // Settings → locations → roles and grants → staff → customers, each in its own transaction (§8.3).
    const settingsCounts = await inTransaction(pool, (conn) => syncSettingsWithAudit(conn, opts.loanType));
    const { counts: locCounts, maps: locMaps } = await inTransaction(pool, (conn) =>
      copyLocations(conn, pool, runId, { sampleLimit: null, recordIdMap: true })
    );
    const { counts: roleCounts, roleIdMap } = await inTransaction(pool, (conn) => copyRolesAndGrants(conn, pool, runId));
    const userCounts = await inTransaction(pool, (conn) => copyUsersAndLinks(conn, pool, runId, locMaps.branchIdMap, roleIdMap));
    const customerCounts = await inTransaction(pool, (conn) => copyBusinessCustomers(conn, pool, runId, locMaps.branchIdMap));

    const counts = {
      ...settingsCounts,
      ...locCounts,
      ...roleCounts,
      ...userCounts,
      ...customerCounts
    };
    await finishRun(pool, runId, 'SUCCESS', counts);
    return { runId, status: 'PASS', counts };
  } catch (err) {
    await finishRun(pool, runId, 'FAILED', null, safeErrorText(err));
    throw err;
  }
}

module.exports = { run };
