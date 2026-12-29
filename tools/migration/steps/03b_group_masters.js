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
  normalizeMaritalStatus,
  normalizeNomineeRelation,
  toMoneyDecimal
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
const SCHEMA_ERROR_ERRNOS = new Set([1051, 1052, 1054, 1064, 1136, 1146]);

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
  if (!err || (!err.errno && !err.sqlState)) return false;
  if (err.errno === 1205 || err.errno === 1213) return false;
  if (SCHEMA_ERROR_ERRNOS.has(Number(err.errno))) return false;
  return true;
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

function toBit(val) {
  if (Buffer.isBuffer(val)) return val.length > 0 && val[0] !== 0 ? 1 : 0;
  if (typeof val === 'boolean') return val ? 1 : 0;
  return Number(val) === 1 ? 1 : 0;
}

async function tableExists(pool, schema, table) {
  const [rows] = await pool.query(
    `SELECT COUNT(*) AS cnt FROM information_schema.tables WHERE table_schema = ? AND table_name = ?`,
    [schema, table]
  );
  return Number(rows[0].cnt) > 0;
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

function toIsoDate(raw) {
  if (!raw) return null;
  const s = String(raw).trim();
  const m = /^(\d{4}-\d{2}-\d{2})/.exec(s);
  return m ? m[1] : null;
}

function toIsoDateTime(raw) {
  if (!raw) return null;
  const s = String(raw).trim();
  const m = /^(\d{4}-\d{2}-\d{2})(?:[ T](\d{2}:\d{2}:\d{2}))?/.exec(s);
  if (!m) return null;
  return `${m[1]} ${m[2] || '00:00:00'}`;
}

function parsePositiveInt(raw) {
  if (raw === null || raw === undefined) return null;
  const s = String(raw).trim();
  if (!/^\d+$/.test(s)) return null;
  const n = Number(s);
  return Number.isSafeInteger(n) && n > 0 ? n : null;
}

function joinNameParts(first, middle, last) {
  const parts = [cleanText(first, 80), cleanText(middle, 80), cleanText(last, 80)].filter(Boolean);
  return parts.length ? parts.join(' ').slice(0, 150) : null;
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
  const branchIdByCode = new Map(branches.map((b) => [String(b.code).trim().toUpperCase(), Number(b.id)]));

  // Fallback for `--step all --loan-type group` when migration_id_map has no BRANCH rows yet.
  const branchMap = byKindId.get('BRANCH') || new Map();
  if (await tableExists(pool, 'sn_legacy', 'branch')) {
    const [legacyBranches] = await pool.query(`SELECT id, branch_id FROM sn_legacy.branch`);
    for (const lb of legacyBranches) {
      const id = Number(lb.id);
      if (branchMap.has(id)) continue;
      const code = cleanText(lb.branch_id, 20);
      if (code && branchIdByCode.has(code.toUpperCase())) {
        branchMap.set(id, branchIdByCode.get(code.toUpperCase()));
      }
    }
  }

  const [users] = await pool.query(`SELECT id, employee_code FROM sn_core.users WHERE employee_code IS NOT NULL`);
  for (const u of users) {
    userByCode.set(String(u.employee_code).trim().toUpperCase(), Number(u.id));
  }
  return {
    branchMap,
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
  const beforeJson = JSON.stringify(before);
  const afterJson = JSON.stringify(after);
  if (res.updated && beforeJson !== afterJson) {
    const [prod] = await conn.query(`SELECT id FROM sn_core.loan_product WHERE code = 'GL-STD'`);
    const [existing] = await conn.query(
      `SELECT after_json FROM sn_core.audit_log
        WHERE schema_name = 'sn_core' AND table_name = 'loan_product' AND row_id = ?
          AND action = 'SETTING' AND reason = 'legacy group settings imported'
        ORDER BY id DESC LIMIT 1`,
      [prod[0].id]
    );
    const prevAfter = existing.length
      ? (typeof existing[0].after_json === 'string' ? existing[0].after_json : JSON.stringify(existing[0].after_json))
      : null;
    if (prevAfter !== afterJson) {
      await conn.execute(
        `INSERT INTO sn_core.audit_log
           (at, user_id, schema_name, table_name, row_id, action, before_json, after_json, reason, created_at, created_by)
         VALUES (NOW(3), ?, 'sn_core', 'loan_product', ?, 'SETTING', ?, ?, 'legacy group settings imported', NOW(3), ?)`,
        [SYSTEM_USER_ID, prod[0].id, beforeJson, afterJson, SYSTEM_USER_ID]
      );
      auditWritten = 1;
    }
  }
  return { groupProductUpdated: res.updated, groupSettingsAuditWritten: auditWritten };
}

async function copyCentres(conn, pool, runId, maps, sampleLimit) {
  if (!(await tableExists(pool, 'sn_legacy', 'center'))) {
    return {
      centresCopied: 0,
      centresSkipped: 0,
      centreIdMap: new Map(),
      centreBranchMap: new Map(),
      centreCreatedDateMap: new Map(),
      centreSizeMap: new Map(),
      legacyCodeToId: new Map(),
      skippedCentreCodes: new Set(),
      centresRaw: []
    };
  }

  const limitSql = sampleLimit != null ? ` LIMIT ${Number(sampleLimit)}` : '';
  const [rows] = await conn.query(
    `SELECT id, center_id, center_name, branch_id, collection_day, collection_time, agent_id, center_size, status, created_at
       FROM sn_legacy.center ORDER BY id${limitSql}`
  );
  const centreIdMap = new Map();
  const centreBranchMap = new Map();
  const centreCreatedDateMap = new Map();
  const centreSizeMap = new Map();
  const legacyCodeToId = new Map();
  const skippedCentreCodes = new Set();
  let centresCopied = 0;
  let centresSkipped = 0;

  for (const r of rows) {
    const legacyId = Number(r.id);
    const legacyKey = `CTR-${legacyId}`;
    const legacyCode = cleanText(r.center_id, 50) || legacyKey;
    const rawDay = r.collection_day;
    const meetingDay = normalizeMeetingDay(rawDay);
    if (!meetingDay) {
      await recordDiff(
        pool, runId, 'GROUP', 'CENTRE_BAD_MEETING_DAY', legacyKey, 'collection_day',
        rawDay ? 'INVALID' : 'MISSING', 'SKIPPED', 'INVALID_MEETING_DAY'
      );
      skippedCentreCodes.add(legacyCode).add(String(legacyId));
      centresSkipped++;
      continue;
    }
    const targetBranchId = maps.branchMap.get(Number(r.branch_id));
    if (!targetBranchId) {
      await recordDiff(
        pool, runId, 'GROUP', 'CENTRE_MISSING_BRANCH', legacyKey, 'branch_id',
        r.branch_id ? String(r.branch_id) : 'MISSING', 'SKIPPED', 'MISSING_BRANCH'
      );
      skippedCentreCodes.add(legacyCode).add(String(legacyId));
      centresSkipped++;
      continue;
    }
    const branchCode = maps.branchCodeById.get(targetBranchId) || 'B000';
    const centreNumber = String(cleanText(r.center_id, 30) || `${branchCode}-C${String(legacyId).padStart(4, '0')}`).slice(0, 30);
    const name = cleanText(r.center_name, 150) || `Centre ${legacyId}`;
    const meetingTime = normalizeMeetingTime(r.collection_time);
    const parsedSize = parsePositiveInt(r.center_size);
    const maxMembers = parsedSize || 10;
    if (!parsedSize) {
      await recordDiff(
        pool, runId, 'GROUP', 'CENTRE_SIZE_DEFAULTED', legacyKey, 'center_size',
        r.center_size === null || r.center_size === undefined ? 'MISSING' : 'INVALID', '10',
        r.center_size === null || r.center_size === undefined ? 'MISSING_DEFAULT_10' : 'INVALID_DEFAULT_10'
      );
    }

    const rawStatus = r.status ? String(r.status).trim().toUpperCase() : null;
    let status = 'ACTIVE';
    if (!rawStatus) {
      await recordDiff(
        pool, runId, 'GROUP', 'CENTRE_STATUS_DEFAULTED', legacyKey, 'status',
        'MISSING', 'ACTIVE', 'MISSING_STATUS_DEFAULTED'
      );
    } else if (['ACTIVE', 'INACTIVE', 'CLOSED'].includes(rawStatus)) {
      status = rawStatus;
    } else {
      await recordDiff(
        pool, runId, 'GROUP', 'CENTRE_STATUS_UNKNOWN', legacyKey, 'status',
        'INVALID', 'ACTIVE', 'UNKNOWN_STATUS_DEFAULTED'
      );
    }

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
             VALUES (?, ?, ?, ?, ?, NULL, ?, 1, ?, ?, NOW(3), ?)`,
            [centreNumber, name, targetBranchId, meetingDay, meetingTime, maxMembers, status, String(legacyId), SYSTEM_USER_ID]
          );
          targetId = Number(ins.insertId);
        }
        centreIdMap.set(legacyId, targetId);
        centreBranchMap.set(legacyId, targetBranchId);
        centreCreatedDateMap.set(legacyId, toIsoDate(r.created_at));
        centreSizeMap.set(legacyId, maxMembers);
        legacyCodeToId.set(legacyCode, legacyId);
        legacyCodeToId.set(String(legacyId), legacyId);
        await upsertIdMap(conn, 'CENTRE', legacyId, legacyCode, 'sn_group', 'centre', targetId);
        centresCopied++;
      },
      async (err) => {
        await recordDiff(pool, runId, 'GROUP', 'CENTRE_CONFLICT', legacyKey, 'insert', 'LEGACY', 'SKIPPED', err.code || 'DB_ERROR');
        skippedCentreCodes.add(legacyCode).add(String(legacyId));
        centresSkipped++;
      }
    );
  }

  return {
    centresCopied,
    centresSkipped,
    centreIdMap,
    centreBranchMap,
    centreCreatedDateMap,
    centreSizeMap,
    legacyCodeToId,
    skippedCentreCodes,
    centresRaw: rows
  };
}

async function copyCentreAgents(conn, pool, runId, maps, centreCtx) {
  let agentsCopied = 0;
  let centresNoAgent = 0;

  for (const r of centreCtx.centresRaw) {
    const legacyId = Number(r.id);
    const targetCentreId = centreCtx.centreIdMap.get(legacyId);
    if (!targetCentreId) continue;
    const legacyKey = `CTR-${legacyId}`;
    const rawAgent = r.agent_id;
    const agentUserId = resolveUserId(rawAgent, maps);
    if (!agentUserId) {
      await recordDiff(
        pool, runId, 'GROUP', 'CENTRE_NO_AGENT', legacyKey, 'agent_id',
        rawAgent ? 'UNMAPPED' : 'MISSING', 'NO_AGENT', 'AGENT_MISSING_OR_UNMAPPED'
      );
      centresNoAgent++;
      continue;
    }
    const startDate = toIsoDate(r.created_at);
    if (!startDate) {
      await recordDiff(
        pool, runId, 'GROUP', 'CENTRE_AGENT_MISSING_DATE', legacyKey, 'created_at',
        'MISSING', 'SKIPPED', 'MISSING_DATE'
      );
      centresNoAgent++;
      continue;
    }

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
        if (openRows.length) {
          await recordDiff(pool, runId, 'GROUP', 'CENTRE_AGENT_SKIPPED', legacyKey, 'agent_id', 'LEGACY', 'EXISTING_OPEN_ROW', 'OPEN_AGENT_EXISTS');
          return;
        }
        await conn.execute(
          `INSERT INTO sn_group.centre_agent
             (centre_id, agent_user_id, start_date, end_date, reason, migrated_from, created_at, created_by)
           VALUES (?, ?, ?, NULL, 'Migrated from legacy', ?, NOW(3), ?)`,
          [targetCentreId, agentUserId, startDate, String(legacyId), SYSTEM_USER_ID]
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
    if (m.center_id == null || m.member_id == null) continue;
    const legCtrId = centreCtx.legacyCodeToId.get(String(m.center_id).trim());
    if (legCtrId === undefined) continue;
    const key = String(m.member_id).trim();
    if (!byMember.has(key)) byMember.set(key, []);
    const status = String(m.status || 'ACTIVE').trim().toUpperCase();
    const isActive = status !== 'INACTIVE' && status !== 'LEFT';
    byMember.get(key).push({ legCtrId, isActive });
  }
  for (const list of byMember.values()) {
    list.sort((a, b) => Number(b.isActive) - Number(a.isActive) || a.legCtrId - b.legCtrId);
  }
  return byMember;
}

async function copyMembers(conn, pool, runId, maps, centreCtx, mappingRows, sampleLimit) {
  if (!(await tableExists(pool, 'sn_legacy', 'members'))) {
    return {
      membersCopied: 0,
      membersSkipped: 0,
      membersFlaggedReview: 0,
      memberIdMap: new Map(),
      memberCodeToId: new Map()
    };
  }

  const memberCentres = buildMemberCentreLookup(mappingRows, centreCtx);
  // Members whose mapping rows point only at centres skipped above (§10): listed as CENTRE_SKIPPED, not MISSING_CENTRE.
  const membersOfSkippedCentres = new Set();
  for (const m of mappingRows) {
    if (m.center_id == null || m.member_id == null) continue;
    if (centreCtx.skippedCentreCodes.has(String(m.center_id).trim())) {
      membersOfSkippedCentres.add(String(m.member_id).trim());
    }
  }
  const limitSql = sampleLimit != null ? ` LIMIT ${Number(sampleLimit)}` : '';
  const [rows] = await conn.query(
    `SELECT id, member_id, first_name, middle_name, last_name,
            father_name, mother_name, husband_name, dob, gender, marital_status,
            religion, category, subcaste, phone_no, aadhaar_card_number, pan_card_number,
            house_type, present_address_line1, present_address_line2, present_pincode,
            permanent_address_line1, permanent_address_line2, permanent_pincode,
            years_in_present_location, CAST(monthly_income AS DECIMAL(18,4)) AS monthly_income_dec,
            occupation_details
       FROM sn_legacy.members ORDER BY id${limitSql}`
  );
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
    const chosen = links[0];
    if (!chosen) {
      const onlySkipped = membersOfSkippedCentres.has(legacyCode) || membersOfSkippedCentres.has(String(legacyId));
      await recordDiff(
        pool, runId, 'GROUP', 'MEMBER_NO_CENTRE', legacyKey, 'center_id',
        onlySkipped ? 'SKIPPED_CENTRE' : 'NONE', 'SKIPPED', onlySkipped ? 'CENTRE_SKIPPED' : 'MISSING_CENTRE'
      );
      membersSkipped++;
      continue;
    }
    const targetBranchId = centreCtx.centreBranchMap.get(chosen.legCtrId);
    if (!targetBranchId) {
      await recordDiff(pool, runId, 'GROUP', 'MEMBER_NO_CENTRE', legacyKey, 'branch_id', 'MISSING', 'SKIPPED', 'CENTRE_SKIPPED');
      membersSkipped++;
      continue;
    }

    const activeLinks = links.filter((l) => l.isActive);
    const distinctBranches = new Set(links.map((l) => centreCtx.centreBranchMap.get(l.legCtrId)).filter(Boolean));
    if (activeLinks.length > 1 || distinctBranches.size > 1) {
      await recordDiff(
        pool, runId, 'GROUP', 'MEMBER_AMBIGUOUS_BRANCH', legacyKey, 'branch_id',
        String(distinctBranches.size), `CTR-${chosen.legCtrId}`, 'DETERMINISTIC_FIRST_CENTRE'
      );
    }

    const rawAadhaar = r.aadhaar_card_number;
    const aadhaar = normalizeAadhaar(rawAadhaar);
    const rawPhone = r.phone_no;
    const phone = normalizeIndianPhone(rawPhone);
    let needsReview = 0;
    if (!aadhaar) {
      needsReview = 1;
      await recordDiff(
        pool, runId, 'GROUP', 'MEMBER_IDENTITY_REVIEW', legacyKey, 'aadhaar_card_number',
        rawAadhaar ? 'INVALID' : 'MISSING', 'NULL_NEEDS_REVIEW', 'INVALID_AADHAAR'
      );
    }
    if (!phone) {
      needsReview = 1;
      await recordDiff(
        pool, runId, 'GROUP', 'MEMBER_IDENTITY_REVIEW', legacyKey, 'phone_no',
        rawPhone ? 'INVALID' : 'MISSING', 'NULL_NEEDS_REVIEW', 'INVALID_PHONE'
      );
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
      await recordDiff(pool, runId, 'GROUP', 'MEMBER_DUPLICATE_AADHAAR', legacyKey, 'aadhaar_card_number', 'DUPLICATE', 'SKIPPED', 'DUPLICATE_AADHAAR');
      membersSkipped++;
      continue;
    }

    const firstName = cleanText(r.first_name, 80) || `Member ${legacyId}`;
    const middleName = cleanText(r.middle_name, 80);
    const lastName = cleanText(r.last_name, 80);
    const branchCode = maps.branchCodeById.get(targetBranchId) || 'B000';
    const memberNumber = String(cleanText(r.member_id, 30) || `${branchCode}-M${String(legacyId).padStart(5, '0')}`).slice(0, 30);

    await rowGuard(
      conn,
      async () => {
        const [ins] = await conn.execute(
          `INSERT INTO sn_group.member
             (member_number, aadhaar_number, pan_number, first_name, middle_name, last_name,
              father_name, mother_name, spouse_name, date_of_birth, gender, marital_status,
              religion, category, sub_caste, phone, house_type,
              present_address_line1, present_address_line2, present_pincode,
              permanent_address_line1, permanent_address_line2, permanent_pincode,
              years_at_address, monthly_income, occupation_details,
              branch_id, status, needs_review, migrated_from, created_at, created_by)
           VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 'ACTIVE', ?, ?, NOW(3), ?)`,
          [
            memberNumber,
            aadhaar,
            normalizePan(r.pan_card_number),
            firstName,
            middleName,
            lastName,
            cleanText(r.father_name, 150),
            cleanText(r.mother_name, 150),
            cleanText(r.husband_name, 150),
            toIsoDate(r.dob),
            normalizeGender(r.gender),
            normalizeMaritalStatus(r.marital_status),
            cleanText(r.religion, 40),
            cleanText(r.category, 40),
            cleanText(r.subcaste, 80),
            phone,
            cleanText(r.house_type, 40),
            cleanText(r.present_address_line1, 250),
            cleanText(r.present_address_line2, 250),
            normalizePincode(r.present_pincode),
            cleanText(r.permanent_address_line1, 250),
            cleanText(r.permanent_address_line2, 250),
            normalizePincode(r.permanent_pincode),
            r.years_in_present_location !== null && r.years_in_present_location !== undefined && Number.isInteger(Number(r.years_in_present_location))
              ? Number(r.years_in_present_location)
              : null,
            toMoneyDecimal(r.monthly_income_dec),
            cleanText(r.occupation_details, 255),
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
  if (!(await tableExists(pool, 'sn_legacy', 'nominees'))) {
    return { nomineesCopied: 0, nomineesSkipped: 0 };
  }

  const [rows] = await conn.query(
    `SELECT id, nominee_id, member_id,
            nominee_first_name, nominee_middle_name, nominee_last_name, nominee_relation,
            nominee_father_name, nominee_mother_name, nominee_spouse_name,
            nominee_dob, nominee_gender, nominee_marital_status, nominee_occupation_details,
            nominee_phone, nominee_adhaar, nominee_pan,
            nominee_address_line1, nominee_address_line2, nominee_pincode
       FROM sn_legacy.nominees ORDER BY id`
  );
  let nomineesCopied = 0;
  let nomineesSkipped = 0;

  for (const r of rows) {
    const legacyId = Number(r.id);
    const legacyKey = `NOM-${legacyId}`;
    const legMemId = Number(r.member_id);
    const targetMemberId = memberCtx.memberIdMap.get(legMemId);
    if (!targetMemberId) {
      await recordDiff(pool, runId, 'GROUP', 'NOMINEE_SKIPPED', legacyKey, 'member_id', `MEM-${legMemId}`, 'SKIPPED', 'MEMBER_SKIPPED');
      nomineesSkipped++;
      continue;
    }

    const [existingByMig] = await conn.query(
      `SELECT id FROM sn_group.nominee WHERE migrated_from = ? LIMIT 1`,
      [String(legacyId)]
    );
    if (existingByMig.length) {
      await upsertIdMap(conn, 'NOMINEE', legacyId, cleanText(r.nominee_id, 50) || legacyKey, 'sn_group', 'nominee', Number(existingByMig[0].id));
      continue;
    }

    const [existingForMember] = await conn.query(
      `SELECT id FROM sn_group.nominee WHERE member_id = ? LIMIT 1`,
      [targetMemberId]
    );
    if (existingForMember.length) {
      await recordDiff(pool, runId, 'GROUP', 'NOMINEE_SKIPPED', legacyKey, 'member_id', `MEM-${legMemId}`, 'SKIPPED', 'MEMBER_HAS_NOMINEE');
      nomineesSkipped++;
      continue;
    }

    await rowGuard(
      conn,
      async () => {
        const name = joinNameParts(r.nominee_first_name, r.nominee_middle_name, r.nominee_last_name) || `Nominee ${legacyId}`;
        const rel = normalizeNomineeRelation(r.nominee_relation);
        const [ins] = await conn.execute(
          `INSERT INTO sn_group.nominee
             (member_id, name, relation, relation_other, father_name, mother_name, spouse_name,
              date_of_birth, gender, marital_status, occupation_details, phone, aadhaar_number,
              pan_number, address_line1, address_line2, pincode, migrated_from, created_at, created_by)
           VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, NOW(3), ?)`,
          [
            targetMemberId,
            name,
            rel.code,
            rel.other,
            cleanText(r.nominee_father_name, 150),
            cleanText(r.nominee_mother_name, 150),
            cleanText(r.nominee_spouse_name, 150),
            toIsoDate(r.nominee_dob),
            normalizeGender(r.nominee_gender),
            normalizeMaritalStatus(r.nominee_marital_status),
            cleanText(r.nominee_occupation_details, 255),
            normalizeIndianPhone(r.nominee_phone),
            normalizeAadhaar(r.nominee_adhaar),
            normalizePan(r.nominee_pan),
            cleanText(r.nominee_address_line1, 250),
            cleanText(r.nominee_address_line2, 250),
            normalizePincode(r.nominee_pincode),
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
  if (!mappingRows.length) {
    return {
      centreMembersCopied: 0,
      centreMembersSkipped: 0,
      doubleActiveMembers: 0,
      centresNoLeader: 0,
      centresOverSize: 0
    };
  }

  // T-14 rule 8: if a member is active in two or more centres, list and drop both rows (neither copied as active).
  const activeCount = new Map();
  for (const m of mappingRows) {
    if (!centreCtx.legacyCodeToId.has(String(m.center_id || '').trim())) continue;
    const legMemId = memberCtx.memberCodeToId.get(String(m.member_id || '').trim());
    if (legMemId === undefined) continue;
    const status = String(m.status || 'ACTIVE').trim().toUpperCase();
    if (status !== 'INACTIVE' && status !== 'LEFT') {
      activeCount.set(legMemId, (activeCount.get(legMemId) || 0) + 1);
    }
  }

  const flaggedDouble = new Set();
  let centreMembersCopied = 0;
  let centreMembersSkipped = 0;
  let doubleActiveMembers = 0;

  for (const m of mappingRows) {
    const legacyId = Number(m.id);
    const legacyKey = `CM-${legacyId}`;
    const legCtrId = centreCtx.legacyCodeToId.get(String(m.center_id || '').trim());
    const legMemId = memberCtx.memberCodeToId.get(String(m.member_id || '').trim());
    const targetCentreId = legCtrId !== undefined ? centreCtx.centreIdMap.get(legCtrId) : null;
    const targetMemberId = legMemId !== undefined ? memberCtx.memberIdMap.get(legMemId) : null;
    if (!targetCentreId) {
      await recordDiff(pool, runId, 'GROUP', 'CENTRE_MEMBER_SKIPPED', legacyKey, 'center_id', 'MISSING', 'SKIPPED', 'CENTRE_SKIPPED');
      centreMembersSkipped++;
      continue;
    }
    if (!targetMemberId) {
      await recordDiff(pool, runId, 'GROUP', 'CENTRE_MEMBER_SKIPPED', legacyKey, 'member_id', 'MISSING', 'SKIPPED', 'MEMBER_SKIPPED');
      centreMembersSkipped++;
      continue;
    }

    const status = String(m.status || 'ACTIVE').trim().toUpperCase();
    const isActive = status !== 'INACTIVE' && status !== 'LEFT';

    if (isActive && (activeCount.get(legMemId) || 0) > 1) {
      if (!flaggedDouble.has(legMemId)) {
        flaggedDouble.add(legMemId);
        doubleActiveMembers++;
        await recordDiff(
          pool, runId, 'GROUP', 'MEMBER_DOUBLE_ACTIVE_CENTRE', `MEM-${legMemId}`,
          'active_centres', String(activeCount.get(legMemId)), 'NONE_ACTIVE', 'DOUBLE_ACTIVE_CENTRE'
        );
      }
      centreMembersSkipped++;
      continue;
    }

    const updatedDate = toIsoDate(m.updated_at);
    const joinedOn = updatedDate || centreCtx.centreCreatedDateMap.get(legCtrId) || null;
    if (!joinedOn) {
      await recordDiff(pool, runId, 'GROUP', 'CENTRE_MEMBER_MISSING_DATE', legacyKey, 'joined_on', 'MISSING', 'SKIPPED', 'MISSING_DATE');
      centreMembersSkipped++;
      continue;
    }
    if (!isActive && !updatedDate) {
      await recordDiff(pool, runId, 'GROUP', 'CENTRE_MEMBER_MISSING_DATE', legacyKey, 'left_on', 'MISSING', 'SKIPPED', 'MISSING_DATE');
      centreMembersSkipped++;
      continue;
    }
    const leftOn = isActive ? null : updatedDate;
    const isLeader = toBit(m.is_leader);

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
          [targetCentreId, targetMemberId, isLeader, joinedOn, leftOn, leftOn ? 'Migrated inactive' : null, String(legacyId), SYSTEM_USER_ID]
        );
        centreMembersCopied++;
      },
      async (err) => {
        await recordDiff(pool, runId, 'GROUP', 'CENTRE_MEMBER_CONFLICT', legacyKey, 'insert', 'LEGACY', 'SKIPPED', err.code || 'DB_ERROR');
        centreMembersSkipped++;
      }
    );
  }

  // T-14 rule 9: legacy centres with no leader or more open members than max_members stay copied and are listed.
  let centresNoLeader = 0;
  let centresOverSize = 0;
  for (const [legCtrId, targetCentreId] of [...centreCtx.centreIdMap.entries()].sort((a, b) => a[0] - b[0])) {
    const [[agg]] = await conn.query(
      `SELECT COUNT(*) AS active_members, SUM(CASE WHEN is_leader = 1 THEN 1 ELSE 0 END) AS active_leaders
         FROM sn_group.centre_member
        WHERE centre_id = ? AND left_on IS NULL`,
      [targetCentreId]
    );
    const activeMembers = Number(agg.active_members || 0);
    const activeLeaders = Number(agg.active_leaders || 0);
    const maxMembers = centreCtx.centreSizeMap.get(legCtrId) || 10;
    const legacyKey = `CTR-${legCtrId}`;
    if (activeLeaders === 0) {
      await recordDiff(pool, runId, 'GROUP', 'CENTRE_NO_LEADER', legacyKey, 'leader', '0', 'COPIED', 'NO_LEADER');
      centresNoLeader++;
    }
    if (activeMembers > maxMembers) {
      await recordDiff(pool, runId, 'GROUP', 'CENTRE_OVER_SIZE', legacyKey, 'active_members', String(activeMembers), String(maxMembers), 'OVER_MAX_SIZE');
      centresOverSize++;
    }
  }

  return { centreMembersCopied, centreMembersSkipped, doubleActiveMembers, centresNoLeader, centresOverSize };
}

async function copySizeRequests(conn, pool, runId, maps, centreCtx) {
  if (!(await tableExists(pool, 'sn_legacy', 'center_size_request'))) {
    return { sizeRequestsCopied: 0, sizeRequestsSkipped: 0 };
  }

  const [rows] = await conn.query(
    `SELECT id, center_id, requested_value, reason, status, created_by, created_at, updated_by, updated_at, rejection_reason
       FROM sn_legacy.center_size_request ORDER BY id`
  );
  let sizeRequestsCopied = 0;
  let sizeRequestsSkipped = 0;

  for (const r of rows) {
    const legacyId = Number(r.id);
    const legacyKey = `CSR-${legacyId}`;
    const legCtrId = centreCtx.legacyCodeToId.get(String(r.center_id || '').trim());
    const targetCentreId = legCtrId !== undefined ? centreCtx.centreIdMap.get(legCtrId) : null;
    if (!targetCentreId) {
      await recordDiff(pool, runId, 'GROUP', 'SIZE_REQ_SKIPPED', legacyKey, 'center_id', 'MISSING', 'SKIPPED', 'CENTRE_SKIPPED');
      sizeRequestsSkipped++;
      continue;
    }

    const currentSize = centreCtx.centreSizeMap.get(legCtrId);
    if (!currentSize) {
      await recordDiff(pool, runId, 'GROUP', 'SIZE_REQ_INVALID', legacyKey, 'center_size', 'MISSING', 'SKIPPED', 'MISSING_CURRENT_SIZE');
      sizeRequestsSkipped++;
      continue;
    }
    const requestedSize = parsePositiveInt(r.requested_value);
    if (!requestedSize) {
      await recordDiff(pool, runId, 'GROUP', 'SIZE_REQ_INVALID', legacyKey, 'requested_value', 'INVALID', 'SKIPPED', 'NON_NUMERIC_SIZE');
      sizeRequestsSkipped++;
      continue;
    }
    if (requestedSize <= currentSize) {
      await recordDiff(pool, runId, 'GROUP', 'SIZE_REQ_INVALID', legacyKey, 'requested_value', String(requestedSize), 'SKIPPED', 'SIZE_NOT_LARGER');
      sizeRequestsSkipped++;
      continue;
    }

    const requestedAt = toIsoDateTime(r.created_at);
    if (!requestedAt) {
      await recordDiff(pool, runId, 'GROUP', 'SIZE_REQ_INVALID', legacyKey, 'created_at', 'MISSING', 'SKIPPED', 'MISSING_DATE');
      sizeRequestsSkipped++;
      continue;
    }

    const status = normalizeSizeRequestStatus(r.status);
    let requestedBy = resolveUserId(r.created_by, maps);
    if (!requestedBy) {
      await recordDiff(pool, runId, 'GROUP', 'USER_UNMAPPED_FALLBACK', legacyKey, 'created_by', r.created_by ? 'UNMAPPED' : 'MISSING', 'SYSTEM_USER', 'USER_UNMAPPED');
      requestedBy = SYSTEM_USER_ID;
    }

    let decidedBy = null;
    let decidedAt = null;
    if (status !== 'PENDING') {
      decidedAt = toIsoDateTime(r.updated_at);
      if (!decidedAt) {
        await recordDiff(pool, runId, 'GROUP', 'SIZE_REQ_INVALID', legacyKey, 'updated_at', 'MISSING', 'SKIPPED', 'MISSING_DATE');
        sizeRequestsSkipped++;
        continue;
      }
      decidedBy = resolveUserId(r.updated_by, maps);
      if (!decidedBy) {
        await recordDiff(pool, runId, 'GROUP', 'USER_UNMAPPED_FALLBACK', legacyKey, 'updated_by', r.updated_by ? 'UNMAPPED' : 'MISSING', 'SYSTEM_USER', 'USER_UNMAPPED');
        decidedBy = SYSTEM_USER_ID;
      }
    }

    let remarks = cleanText(r.rejection_reason, 500);
    if (status === 'REJECTED' && !remarks) {
      await recordDiff(pool, runId, 'GROUP', 'SIZE_REQ_REMARK_DEFAULTED', legacyKey, 'rejection_reason', 'MISSING', 'DEFAULT_TEXT', 'REMARK_DEFAULTED');
      remarks = 'Migrated rejected';
    }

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
            cleanText(r.reason, 2000),
            status,
            requestedBy,
            requestedAt,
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
    const mappingRows = (await tableExists(pool, 'sn_legacy', 'center_member_mapping'))
      ? (await pool.query(`SELECT id, center_id, member_id, is_leader, status, updated_at FROM sn_legacy.center_member_mapping ORDER BY id`))[0]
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

module.exports = { run, isRowError, toBit };
