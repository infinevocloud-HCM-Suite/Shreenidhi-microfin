const { StepError, safeErrorText, startRun, finishRun } = require('../lib/db');
const { syncProductFromLegacy, getProductSnapshot, recordDiff, upsertIdMap } = require('../lib/masters-sync');
const {
  cleanText,
  normalizeIndianPhone,
  normalizeAadhaar,
  normalizePan,
  normalizePincode,
  normalizeMeetingDay,
  normalizeMeetingTime,
  normalizeGender,
  normalizeMaritalStatus
} = require('../lib/normalize');

const REQUIRED_GROUP_TABLES = [
  'centre',
  'centre_agent',
  'member',
  'nominee',
  'centre_member',
  'centre_size_request'
];

const SYSTEM_USER_ID = 1;
const TODAY_SQL = 'CURDATE()';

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

function isRowError(err) {
  return Boolean(err && (err.errno || err.sqlState) && err.errno !== 1205 && err.errno !== 1213);
}

async function rowGuard(conn, write, onReject) {
  await conn.query('SAVEPOINT grp_mig_row');
  try {
    await write();
    await conn.query('RELEASE SAVEPOINT grp_mig_row');
  } catch (err) {
    if (!isRowError(err)) throw err;
    await conn.query('ROLLBACK TO SAVEPOINT grp_mig_row');
    await onReject(err);
  }
}

async function getColumns(pool, schema, table) {
  const [rows] = await pool.query(
    `SELECT column_name AS col FROM information_schema.columns WHERE table_schema = ? AND table_name = ?`,
    [schema, table]
  );
  return new Set(rows.map((r) => String(r.col ?? r.COLUMN_NAME ?? r.column_name).toLowerCase()));
}

async function verifyTargetTables(pool) {
  const [rows] = await pool.query(
    `SELECT table_name AS tbl FROM information_schema.tables WHERE table_schema = 'sn_group'`
  );
  const found = new Set(rows.map((r) => String(r.tbl ?? r.TABLE_NAME ?? r.table_name).toLowerCase()));
  const missing = REQUIRED_GROUP_TABLES.filter((t) => !found.has(t)).map((t) => `sn_group.${t}`);
  if (missing.length) {
    throw new StepError(`Target schema missing T-54 group master tables: ${missing.join(', ')}`);
  }
}

function pick(row, ...keys) {
  for (const k of keys) {
    if (row[k] !== undefined && row[k] !== null && String(row[k]).trim() !== '') {
      return row[k];
    }
  }
  return null;
}

function toIsoDate(raw) {
  if (!raw) return null;
  const s = String(raw).trim();
  const m = /^(\d{4}-\d{2}-\d{2})/.exec(s);
  return m ? m[1] : null;
}

function toNonNegativeAmount(raw) {
  if (raw === null || raw === undefined || raw === '') return null;
  const n = Number(raw);
  if (!Number.isFinite(n) || n < 0) return null;
  return n.toFixed(2);
}

function splitName(fullName) {
  const cleaned = cleanText(fullName, 240);
  if (!cleaned) return { first: 'Unknown', middle: null, last: null };
  const parts = cleaned.split(' ');
  if (parts.length === 1) return { first: parts[0].slice(0, 80), middle: null, last: null };
  if (parts.length === 2) return { first: parts[0].slice(0, 80), middle: null, last: parts[1].slice(0, 80) };
  return {
    first: parts[0].slice(0, 80),
    middle: parts.slice(1, -1).join(' ').slice(0, 80),
    last: parts[parts.length - 1].slice(0, 80)
  };
}

function normalizeSizeRequestStatus(raw) {
  const s = String(raw || '').trim().toUpperCase();
  if (s === 'APPROVED' || s === 'ACCEPTED') return 'APPROVED';
  if (s === 'REJECTED' || s === 'DECLINED') return 'REJECTED';
  return 'PENDING';
}

async function loadIdMaps(pool) {
  const [rows] = await pool.query(`SELECT entity_kind, legacy_id, legacy_code, target_id FROM sn_legacy.migration_id_map`);
  const byKindId = new Map();
  const userByCode = new Map();
  for (const r of rows) {
    const kind = String(r.entity_kind);
    if (!byKindId.has(kind)) byKindId.set(kind, new Map());
    byKindId.get(kind).set(Number(r.legacy_id), Number(r.target_id));
    if (kind === 'USER' && r.legacy_code) {
      userByCode.set(String(r.legacy_code).trim().toUpperCase(), Number(r.target_id));
    }
  }
  const [branches] = await pool.query(`SELECT id, code FROM sn_core.branch`);
  const branchCodeById = new Map(branches.map((b) => [Number(b.id), String(b.code)]));
  const [users] = await pool.query(`SELECT id, employee_code FROM sn_core.users WHERE employee_code IS NOT NULL`);
  for (const u of users) {
    userByCode.set(String(u.employee_code).trim().toUpperCase(), Number(u.id));
  }
  return {
    branchMap: byKindId.get('BRANCH') || new Map(),
    userMap: byKindId.get('USER') || new Map(),
    userByCode,
    branchCodeById
  };
}

function resolveUserId(raw, maps) {
  if (raw === null || raw === undefined || String(raw).trim() === '') return null;
  const s = String(raw).trim();
  const asNum = Number(s);
  if (Number.isInteger(asNum) && maps.userMap.has(asNum)) return maps.userMap.get(asNum);
  const up = s.toUpperCase();
  if (maps.userByCode.has(up)) return maps.userByCode.get(up);
  return null;
}

async function syncGroupSettings(conn) {
  const before = await getProductSnapshot(conn, 'GL-STD');
  const res = await syncProductFromLegacy(conn, 'group', 'GL-STD', 'golive.group_date');
  const after = await getProductSnapshot(conn, 'GL-STD');
  let auditWritten = 0;
  if (res.updated && JSON.stringify(before) !== JSON.stringify(after)) {
    const [prod] = await conn.query(`SELECT id FROM sn_core.loan_product WHERE code = 'GL-STD'`);
    const [existing] = await conn.query(
      `SELECT COUNT(*) AS cnt FROM sn_core.audit_log
        WHERE schema_name = 'sn_core' AND table_name = 'loan_product' AND row_id = ?
          AND action = 'SETTING' AND reason = 'legacy group settings imported'
          AND JSON_UNQUOTE(JSON_EXTRACT(after_json, '$.interestRate')) = ?`,
      [prod[0].id, after ? after.interestRate : '']
    );
    if (Number(existing[0].cnt) === 0) {
      await conn.execute(
        `INSERT INTO sn_core.audit_log
           (at, user_id, schema_name, table_name, row_id, action, before_json, after_json, reason, created_at, created_by)
         VALUES (NOW(3), ?, 'sn_core', 'loan_product', ?, 'SETTING', ?, ?, 'legacy group settings imported', NOW(3), ?)`,
        [SYSTEM_USER_ID, prod[0].id, JSON.stringify(before), JSON.stringify(after), SYSTEM_USER_ID]
      );
      auditWritten = 1;
    }
  }
  return { groupProductUpdated: res.updated, groupSettingsAuditWritten: auditWritten };
}

async function copyCentres(conn, pool, runId, maps, sampleLimit) {
  const cols = await getColumns(pool, 'sn_legacy', 'center');
  if (!cols.size) return { centresCopied: 0, centresSkipped: 0, centreIdMap: new Map(), centreBranchMap: new Map(), legacyCodeToId: new Map(), centresRaw: [] };

  const limitSql = sampleLimit != null ? ` LIMIT ${Number(sampleLimit)}` : '';
  const [rows] = await conn.query(`SELECT * FROM sn_legacy.center ORDER BY id${limitSql}`);
  const centreIdMap = new Map();
  const centreBranchMap = new Map();
  const legacyCodeToId = new Map();
  let centresCopied = 0;
  let centresSkipped = 0;

  for (const r of rows) {
    const legacyId = Number(r.id);
    const legacyKey = `CTR-${legacyId}`;
    const legacyCode = cleanText(r.center_id, 50) || legacyKey;
    const rawDay = pick(r, 'meeting_day', 'center_meeting_day');
    const meetingDay = normalizeMeetingDay(rawDay);
    if (!meetingDay) {
      await recordDiff(pool, runId, 'GROUP', 'CENTRE_BAD_MEETING_DAY', legacyKey, 'meeting_day', String(rawDay ?? 'NULL'), 'SKIPPED', 'INVALID_MEETING_DAY');
      centresSkipped++;
      continue;
    }
    const targetBranchId = maps.branchMap.get(Number(r.branch_id));
    if (!targetBranchId) {
      await recordDiff(pool, runId, 'GROUP', 'CENTRE_MISSING_BRANCH', legacyKey, 'branch_id', String(r.branch_id ?? 'NULL'), 'SKIPPED', 'MISSING_BRANCH');
      centresSkipped++;
      continue;
    }
    const branchCode = maps.branchCodeById.get(targetBranchId) || 'B000';
    const centreNumber = String(pick(r, 'center_id') || `${branchCode}-C${String(legacyId).padStart(4, '0')}`).slice(0, 30);
    const name = cleanText(r.center_name, 150) || `Centre ${legacyId}`;
    const meetingTime = normalizeMeetingTime(pick(r, 'meeting_time'));
    const meetingPlace = cleanText(pick(r, 'meeting_place', 'address'), 255);
    const minMembers = Math.max(1, Number(pick(r, 'min_members', 'min_size')) || 1);
    const maxMembers = Math.max(minMembers, Number(pick(r, 'max_members', 'max_size', 'center_size')) || 10);
    const rawStatus = String(pick(r, 'status') || 'ACTIVE').trim().toUpperCase();
    const status = ['ACTIVE', 'INACTIVE', 'CLOSED'].includes(rawStatus) ? rawStatus : 'ACTIVE';

    await rowGuard(
      conn,
      async () => {
        const [existing] = await conn.query(
          `SELECT id FROM sn_group.centre WHERE migrated_from = ? LIMIT 1`,
          [String(legacyId)]
        );
        let targetId;
        if (existing.length) {
          targetId = Number(existing[0].id);
        } else {
          const [ins] = await conn.execute(
            `INSERT INTO sn_group.centre
               (centre_number, name, branch_id, meeting_day, meeting_time, meeting_place,
                max_members, min_members, status, migrated_from, created_at, created_by)
             VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, NOW(3), ?)`,
            [centreNumber, name, targetBranchId, meetingDay, meetingTime, meetingPlace, maxMembers, minMembers, status, String(legacyId), SYSTEM_USER_ID]
          );
          targetId = Number(ins.insertId);
        }
        centreIdMap.set(legacyId, targetId);
        centreBranchMap.set(legacyId, targetBranchId);
        legacyCodeToId.set(legacyCode, legacyId);
        legacyCodeToId.set(String(legacyId), legacyId);
        await upsertIdMap(conn, 'CENTRE', legacyId, legacyCode, 'sn_group', 'centre', targetId);
        centresCopied++;
      },
      async (err) => {
        await recordDiff(pool, runId, 'GROUP', 'CENTRE_CONFLICT', legacyKey, 'insert', 'LEGACY', 'SKIPPED', err.code || 'DB_ERROR');
        centresSkipped++;
      }
    );
  }

  return { centresCopied, centresSkipped, centreIdMap, centreBranchMap, legacyCodeToId, centresRaw: rows };
}

async function copyCentreAgents(conn, pool, runId, maps, centreCtx) {
  let agentsCopied = 0;
  let centresNoAgent = 0;

  for (const r of centreCtx.centresRaw) {
    const legacyId = Number(r.id);
    const targetCentreId = centreCtx.centreIdMap.get(legacyId);
    if (!targetCentreId) continue;
    const legacyKey = `CTR-${legacyId}`;
    const rawAgent = pick(r, 'agent_id', 'agent_user_id', 'assigned_agent_id');
    const agentUserId = resolveUserId(rawAgent, maps);
    if (!agentUserId) {
      await recordDiff(pool, runId, 'GROUP', 'CENTRE_NO_AGENT', legacyKey, 'agent_id', rawAgent ? 'UNMAPPED' : 'NULL', 'NO_AGENT', 'AGENT_MISSING_OR_UNMAPPED');
      centresNoAgent++;
      continue;
    }
    const startDate = toIsoDate(pick(r, 'created_at', 'start_date'));

    await rowGuard(
      conn,
      async () => {
        const [existing] = await conn.query(
          `SELECT id FROM sn_group.centre_agent WHERE migrated_from = ? LIMIT 1`,
          [String(legacyId)]
        );
        if (existing.length) return;
        const [openRows] = await conn.query(
          `SELECT id FROM sn_group.centre_agent WHERE centre_id = ? AND end_date IS NULL LIMIT 1`,
          [targetCentreId]
        );
        if (openRows.length) return;
        await conn.execute(
          `INSERT INTO sn_group.centre_agent
             (centre_id, agent_user_id, start_date, end_date, reason, migrated_from, created_at, created_by)
           VALUES (?, ?, ${startDate ? '?' : TODAY_SQL}, NULL, 'Migrated from legacy', ?, NOW(3), ?)`,
          startDate
            ? [targetCentreId, agentUserId, startDate, String(legacyId), SYSTEM_USER_ID]
            : [targetCentreId, agentUserId, String(legacyId), SYSTEM_USER_ID]
        );
        agentsCopied++;
      },
      async (err) => {
        await recordDiff(pool, runId, 'GROUP', 'CENTRE_AGENT_CONFLICT', legacyKey, 'insert', 'LEGACY', 'SKIPPED', err.code || 'DB_ERROR');
      }
    );
  }

  return { centreAgentsCopied: agentsCopied, centresNoAgent };
}

function buildMemberCentreLookup(mappingRows, centreCtx) {
  const byMember = new Map();
  for (const m of mappingRows) {
    const rawCtr = pick(m, 'center_id');
    const rawMem = pick(m, 'member_id');
    if (rawCtr === null || rawMem === null) continue;
    const legCtrId = centreCtx.legacyCodeToId.get(String(rawCtr).trim());
    if (legCtrId === undefined) continue;
    const key = String(rawMem).trim();
    if (!byMember.has(key)) byMember.set(key, []);
    const status = String(pick(m, 'status') || 'ACTIVE').trim().toUpperCase();
    const isActive = status !== 'INACTIVE' && status !== 'LEFT' && !toIsoDate(pick(m, 'left_on', 'leave_date'));
    byMember.get(key).push({ legCtrId, isActive });
  }
  return byMember;
}

async function copyMembers(conn, pool, runId, maps, centreCtx, mappingRows, sampleLimit) {
  const cols = await getColumns(pool, 'sn_legacy', 'members');
  if (!cols.size) return { membersCopied: 0, membersSkipped: 0, membersFlaggedReview: 0, memberIdMap: new Map(), memberCodeToId: new Map() };

  const memberCentres = buildMemberCentreLookup(mappingRows, centreCtx);
  const limitSql = sampleLimit != null ? ` LIMIT ${Number(sampleLimit)}` : '';
  const [rows] = await conn.query(`SELECT * FROM sn_legacy.members ORDER BY id${limitSql}`);
  const memberIdMap = new Map();
  const memberCodeToId = new Map();
  const usedAadhaar = new Set();
  const [existingAadhaarRows] = await conn.query(
    `SELECT aadhaar_number FROM sn_group.member WHERE aadhaar_number IS NOT NULL`
  );
  for (const a of existingAadhaarRows) usedAadhaar.add(String(a.aadhaar_number));

  let membersCopied = 0;
  let membersSkipped = 0;
  let membersFlaggedReview = 0;

  for (const r of rows) {
    const legacyId = Number(r.id);
    const legacyKey = `MEM-${legacyId}`;
    const legacyCode = cleanText(r.member_id, 50) || legacyKey;
    const links = memberCentres.get(legacyCode) || memberCentres.get(String(legacyId)) || [];
    const chosen = links.find((l) => l.isActive) || links[0];
    if (!chosen) {
      await recordDiff(pool, runId, 'GROUP', 'MEMBER_NO_CENTRE', legacyKey, 'centre_id', 'NONE', 'SKIPPED', 'MISSING_CENTRE');
      membersSkipped++;
      continue;
    }
    const targetBranchId = centreCtx.centreBranchMap.get(chosen.legCtrId);
    if (!targetBranchId) {
      await recordDiff(pool, runId, 'GROUP', 'MEMBER_NO_CENTRE', legacyKey, 'branch_id', 'MISSING', 'SKIPPED', 'CENTRE_SKIPPED');
      membersSkipped++;
      continue;
    }

    const rawAadhaar = pick(r, 'aadhaar_number', 'aadhar', 'aadhaar');
    const aadhaar = normalizeAadhaar(rawAadhaar);
    const rawPhone = pick(r, 'phone', 'phone_no', 'mobile');
    const phone = normalizeIndianPhone(rawPhone);
    let needsReview = 0;
    if ((rawAadhaar !== null && !aadhaar) || !aadhaar) {
      needsReview = 1;
      await recordDiff(pool, runId, 'GROUP', 'MEMBER_IDENTITY_REVIEW', legacyKey, 'aadhaar', rawAadhaar ? 'INVALID' : 'MISSING', 'NULL_NEEDS_REVIEW', 'INVALID_AADHAAR');
    }
    if ((rawPhone !== null && !phone) || !phone) {
      needsReview = 1;
      await recordDiff(pool, runId, 'GROUP', 'MEMBER_IDENTITY_REVIEW', legacyKey, 'phone', rawPhone ? 'INVALID' : 'MISSING', 'NULL_NEEDS_REVIEW', 'INVALID_PHONE');
    }

    const [existingMig] = await conn.query(
      `SELECT id FROM sn_group.member WHERE migrated_from = ? LIMIT 1`,
      [String(legacyId)]
    );
    if (existingMig.length) {
      const targetId = Number(existingMig[0].id);
      memberIdMap.set(legacyId, targetId);
      memberCodeToId.set(legacyCode, legacyId);
      memberCodeToId.set(String(legacyId), legacyId);
      await upsertIdMap(conn, 'MEMBER', legacyId, legacyCode, 'sn_group', 'member', targetId);
      continue;
    }

    if (aadhaar && usedAadhaar.has(aadhaar)) {
      await recordDiff(pool, runId, 'GROUP', 'MEMBER_DUPLICATE_AADHAAR', legacyKey, 'aadhaar', 'DUPLICATE', 'SKIPPED', 'DUPLICATE_AADHAAR');
      membersSkipped++;
      continue;
    }

    const rawFirst = pick(r, 'first_name');
    const nameParts = rawFirst
      ? { first: cleanText(rawFirst, 80), middle: cleanText(pick(r, 'middle_name'), 80), last: cleanText(pick(r, 'last_name'), 80) }
      : splitName(pick(r, 'name', 'full_name', 'member_name') || `Member ${legacyId}`);
    const branchCode = maps.branchCodeById.get(targetBranchId) || 'B000';
    const memberNumber = String(pick(r, 'member_id') || `${branchCode}-M${String(legacyId).padStart(5, '0')}`).slice(0, 30);

    await rowGuard(
      conn,
      async () => {
        const [ins] = await conn.execute(
          `INSERT INTO sn_group.member
             (member_number, aadhaar_number, pan_number, first_name, middle_name, last_name,
              date_of_birth, gender, marital_status, phone, present_address_line1, present_pincode,
              monthly_income, branch_id, status, needs_review, migrated_from, created_at, created_by)
           VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 'ACTIVE', ?, ?, NOW(3), ?)`,
          [
            memberNumber,
            aadhaar,
            normalizePan(pick(r, 'pan_number', 'pan')),
            nameParts.first,
            nameParts.middle,
            nameParts.last,
            toIsoDate(pick(r, 'date_of_birth', 'dob')),
            normalizeGender(pick(r, 'gender')),
            normalizeMaritalStatus(pick(r, 'marital_status')),
            phone,
            cleanText(pick(r, 'present_address_line1', 'address'), 250),
            normalizePincode(pick(r, 'present_pincode', 'pincode')),
            toNonNegativeAmount(pick(r, 'monthly_income')),
            targetBranchId,
            needsReview,
            String(legacyId),
            SYSTEM_USER_ID
          ]
        );
        const targetId = Number(ins.insertId);
        if (aadhaar) usedAadhaar.add(aadhaar);
        memberIdMap.set(legacyId, targetId);
        memberCodeToId.set(legacyCode, legacyId);
        memberCodeToId.set(String(legacyId), legacyId);
        await upsertIdMap(conn, 'MEMBER', legacyId, legacyCode, 'sn_group', 'member', targetId);
        membersCopied++;
        if (needsReview) membersFlaggedReview++;
      },
      async (err) => {
        await recordDiff(pool, runId, 'GROUP', 'MEMBER_CONFLICT', legacyKey, 'insert', 'LEGACY', 'SKIPPED', err.code || 'DB_ERROR');
        membersSkipped++;
      }
    );
  }

  return { membersCopied, membersSkipped, membersFlaggedReview, memberIdMap, memberCodeToId };
}

async function copyNominees(conn, pool, runId, memberCtx) {
  const cols = await getColumns(pool, 'sn_legacy', 'nominees');
  if (!cols.size) return { nomineesCopied: 0, nomineesSkipped: 0 };

  const [rows] = await conn.query(`SELECT * FROM sn_legacy.nominees ORDER BY id`);
  let nomineesCopied = 0;
  let nomineesSkipped = 0;

  for (const r of rows) {
    const legacyId = Number(r.id);
    const legacyKey = `NOM-${legacyId}`;
    const legMemId = Number(r.member_id);
    const targetMemberId = memberCtx.memberIdMap.get(legMemId);
    if (!targetMemberId) {
      nomineesSkipped++;
      continue;
    }

    await rowGuard(
      conn,
      async () => {
        const [existing] = await conn.query(
          `SELECT id FROM sn_group.nominee WHERE migrated_from = ? OR member_id = ? LIMIT 1`,
          [String(legacyId), targetMemberId]
        );
        if (existing.length) {
          await upsertIdMap(conn, 'NOMINEE', legacyId, cleanText(r.nominee_id, 50) || legacyKey, 'sn_group', 'nominee', Number(existing[0].id));
          return;
        }
        const name = cleanText(pick(r, 'name', 'nominee_name'), 150) || `Nominee ${legacyId}`;
        const relation = cleanText(pick(r, 'relation', 'relationship'), 40) || 'OTHER';
        const [ins] = await conn.execute(
          `INSERT INTO sn_group.nominee
             (member_id, name, relation, phone, aadhaar_number, pan_number, date_of_birth,
              gender, marital_status, address_line1, pincode, migrated_from, created_at, created_by)
           VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, NOW(3), ?)`,
          [
            targetMemberId,
            name,
            relation.toUpperCase(),
            normalizeIndianPhone(pick(r, 'phone', 'phone_no', 'mobile')),
            normalizeAadhaar(pick(r, 'aadhaar_number', 'aadhar', 'aadhaar')),
            normalizePan(pick(r, 'pan_number', 'pan')),
            toIsoDate(pick(r, 'date_of_birth', 'dob')),
            normalizeGender(pick(r, 'gender')),
            normalizeMaritalStatus(pick(r, 'marital_status')),
            cleanText(pick(r, 'address_line1', 'address'), 250),
            normalizePincode(pick(r, 'pincode')),
            String(legacyId),
            SYSTEM_USER_ID
          ]
        );
        await upsertIdMap(conn, 'NOMINEE', legacyId, cleanText(r.nominee_id, 50) || legacyKey, 'sn_group', 'nominee', Number(ins.insertId));
        nomineesCopied++;
      },
      async (err) => {
        await recordDiff(pool, runId, 'GROUP', 'NOMINEE_CONFLICT', legacyKey, 'insert', 'LEGACY', 'SKIPPED', err.code || 'DB_ERROR');
        nomineesSkipped++;
      }
    );
  }

  return { nomineesCopied, nomineesSkipped };
}

async function copyCentreMembers(conn, pool, runId, centreCtx, memberCtx, mappingRows) {
  if (!mappingRows.length) return { centreMembersCopied: 0, centreMembersSkipped: 0, doubleActiveMembers: 0 };

  // T-14 rule 8: count active rows per member; if > 1, list and copy NONE as active.
  const activeCount = new Map();
  for (const m of mappingRows) {
    const legMemId = memberCtx.memberCodeToId.get(String(pick(m, 'member_id') || '').trim());
    if (legMemId === undefined) continue;
    const status = String(pick(m, 'status') || 'ACTIVE').trim().toUpperCase();
    const isActive = status !== 'INACTIVE' && status !== 'LEFT' && !toIsoDate(pick(m, 'left_on', 'leave_date'));
    if (isActive) activeCount.set(legMemId, (activeCount.get(legMemId) || 0) + 1);
  }

  const flaggedDouble = new Set();
  let centreMembersCopied = 0;
  let centreMembersSkipped = 0;
  let doubleActiveMembers = 0;

  for (const m of mappingRows) {
    const legacyId = Number(m.id);
    const legacyKey = `CM-${legacyId}`;
    const legCtrId = centreCtx.legacyCodeToId.get(String(pick(m, 'center_id') || '').trim());
    const legMemId = memberCtx.memberCodeToId.get(String(pick(m, 'member_id') || '').trim());
    const targetCentreId = legCtrId !== undefined ? centreCtx.centreIdMap.get(legCtrId) : null;
    const targetMemberId = legMemId !== undefined ? memberCtx.memberIdMap.get(legMemId) : null;
    if (!targetCentreId || !targetMemberId) {
      centreMembersSkipped++;
      continue;
    }

    const status = String(pick(m, 'status') || 'ACTIVE').trim().toUpperCase();
    const rawLeft = toIsoDate(pick(m, 'left_on', 'leave_date'));
    const isActive = status !== 'INACTIVE' && status !== 'LEFT' && !rawLeft;

    if (isActive && (activeCount.get(legMemId) || 0) > 1) {
      if (!flaggedDouble.has(legMemId)) {
        flaggedDouble.add(legMemId);
        doubleActiveMembers++;
        await recordDiff(pool, runId, 'GROUP', 'MEMBER_DOUBLE_ACTIVE_CENTRE', `MEM-${legMemId}`, 'active_centres', String(activeCount.get(legMemId)), 'NONE_ACTIVE', 'DOUBLE_ACTIVE_CENTRE');
      }
      centreMembersSkipped++;
      continue;
    }

    const joinedOn = toIsoDate(pick(m, 'joined_on', 'created_at', 'join_date')) || '2026-01-01';
    let leftOn = isActive ? null : (rawLeft || joinedOn);
    if (leftOn && leftOn < joinedOn) leftOn = joinedOn;
    const isLeader = Number(pick(m, 'is_leader')) === 1 ? 1 : 0;

    await rowGuard(
      conn,
      async () => {
        const [existing] = await conn.query(
          `SELECT id FROM sn_group.centre_member WHERE migrated_from = ? LIMIT 1`,
          [String(legacyId)]
        );
        if (existing.length) return;
        await conn.execute(
          `INSERT INTO sn_group.centre_member
             (centre_id, member_id, is_leader, joined_on, left_on, leave_reason, migrated_from, created_at, created_by)
           VALUES (?, ?, ?, ?, ?, ?, ?, NOW(3), ?)`,
          [targetCentreId, targetMemberId, isLeader, joinedOn, leftOn, leftOn ? cleanText(pick(m, 'leave_reason'), 200) || 'Migrated inactive' : null, String(legacyId), SYSTEM_USER_ID]
        );
        centreMembersCopied++;
      },
      async (err) => {
        await recordDiff(pool, runId, 'GROUP', 'CENTRE_MEMBER_CONFLICT', legacyKey, 'insert', 'LEGACY', 'SKIPPED', err.code || 'DB_ERROR');
        centreMembersSkipped++;
      }
    );
  }

  return { centreMembersCopied, centreMembersSkipped, doubleActiveMembers };
}

async function copySizeRequests(conn, pool, runId, maps, centreCtx) {
  const cols = await getColumns(pool, 'sn_legacy', 'center_size_request');
  if (!cols.size) return { sizeRequestsCopied: 0, sizeRequestsSkipped: 0 };

  const [rows] = await conn.query(`SELECT * FROM sn_legacy.center_size_request ORDER BY id`);
  let sizeRequestsCopied = 0;
  let sizeRequestsSkipped = 0;

  for (const r of rows) {
    const legacyId = Number(r.id);
    const legacyKey = `CSR-${legacyId}`;
    const legCtrId = centreCtx.legacyCodeToId.get(String(pick(r, 'center_id') || '').trim());
    const targetCentreId = legCtrId !== undefined ? centreCtx.centreIdMap.get(legCtrId) : null;
    if (!targetCentreId) {
      sizeRequestsSkipped++;
      continue;
    }

    const currentSize = Number(pick(r, 'current_size')) || 10;
    const requestedSize = Number(pick(r, 'requested_size')) || 0;
    if (requestedSize <= currentSize) {
      await recordDiff(pool, runId, 'GROUP', 'SIZE_REQ_INVALID', legacyKey, 'requested_size', String(requestedSize), 'SKIPPED', 'SIZE_NOT_LARGER');
      sizeRequestsSkipped++;
      continue;
    }

    const status = normalizeSizeRequestStatus(pick(r, 'status'));
    const requestedBy = resolveUserId(pick(r, 'requested_by'), maps) || SYSTEM_USER_ID;
    const decidedBy = status === 'PENDING' ? null : (resolveUserId(pick(r, 'decided_by', 'approved_by'), maps) || SYSTEM_USER_ID);
    const decidedAt = status === 'PENDING' ? null : (pick(r, 'decided_at', 'updated_at', 'created_at') || '2026-01-01 00:00:00');
    const remarks = status === 'REJECTED'
      ? (cleanText(pick(r, 'decision_remarks', 'remarks', 'rejection_reason'), 500) || 'Migrated rejected')
      : cleanText(pick(r, 'decision_remarks', 'remarks'), 500);

    await rowGuard(
      conn,
      async () => {
        const [existing] = await conn.query(
          `SELECT id FROM sn_group.centre_size_request WHERE migrated_from = ? LIMIT 1`,
          [String(legacyId)]
        );
        if (existing.length) return;
        await conn.execute(
          `INSERT INTO sn_group.centre_size_request
             (centre_id, current_size, requested_size, reason, status, requested_by, requested_at,
              decided_by, decided_at, decision_remarks, migrated_from, created_at, created_by)
           VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, NOW(3), ?)`,
          [
            targetCentreId,
            currentSize,
            requestedSize,
            cleanText(pick(r, 'reason'), 2000),
            status,
            requestedBy,
            pick(r, 'requested_at', 'created_at') || '2026-01-01 00:00:00',
            decidedBy,
            decidedAt,
            remarks,
            String(legacyId),
            SYSTEM_USER_ID
          ]
        );
        sizeRequestsCopied++;
      },
      async (err) => {
        await recordDiff(pool, runId, 'GROUP', 'SIZE_REQ_CONFLICT', legacyKey, 'insert', 'LEGACY', 'SKIPPED', err.code || 'DB_ERROR');
        sizeRequestsSkipped++;
      }
    );
  }

  return { sizeRequestsCopied, sizeRequestsSkipped };
}

async function run({ pool, opts }) {
  const stepName = '03b-group-masters';
  const runId = await startRun(pool, stepName, opts.mode);
  const sampleLimit = opts.mode === 'trial' ? opts.sampleLimit : null;
  try {
    await verifyTargetTables(pool);
    const maps = await loadIdMaps(pool);
    const mapCols = await getColumns(pool, 'sn_legacy', 'center_member_mapping');
    const mappingRows = mapCols.size
      ? (await pool.query(`SELECT * FROM sn_legacy.center_member_mapping ORDER BY id`))[0]
      : [];

    const settingsRes = await inTransaction(pool, (conn) => syncGroupSettings(conn));
    const centreCtx = await inTransaction(pool, (conn) => copyCentres(conn, pool, runId, maps, sampleLimit));
    const agentRes = await inTransaction(pool, (conn) => copyCentreAgents(conn, pool, runId, maps, centreCtx));
    const memberCtx = await inTransaction(pool, (conn) => copyMembers(conn, pool, runId, maps, centreCtx, mappingRows, sampleLimit));
    const nomineeRes = await inTransaction(pool, (conn) => copyNominees(conn, pool, runId, memberCtx));
    const cmRes = await inTransaction(pool, (conn) => copyCentreMembers(conn, pool, runId, centreCtx, memberCtx, mappingRows));
    const csrRes = await inTransaction(pool, (conn) => copySizeRequests(conn, pool, runId, maps, centreCtx));

    const counts = {
      ...settingsRes,
      centresCopied: centreCtx.centresCopied,
      centresSkipped: centreCtx.centresSkipped,
      ...agentRes,
      membersCopied: memberCtx.membersCopied,
      membersSkipped: memberCtx.membersSkipped,
      membersFlaggedReview: memberCtx.membersFlaggedReview,
      ...nomineeRes,
      ...cmRes,
      ...csrRes
    };
    await finishRun(pool, runId, 'SUCCESS', counts);
    return { runId, status: 'PASS', counts };
  } catch (err) {
    await finishRun(pool, runId, 'FAILED', null, safeErrorText(err));
    throw err;
  }
}

module.exports = { run };
