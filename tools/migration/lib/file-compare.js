const { recordDiff } = require('./masters-sync');

async function tableExists(pool, schema, table) {
  const [[row]] = await pool.query(
    `SELECT COUNT(*) AS cnt FROM information_schema.tables WHERE table_schema = ? AND table_name = ?`,
    [schema, table]
  );
  return Number(row.cnt) > 0;
}

async function columnSet(pool, schema, table) {
  const [rows] = await pool.query(
    `SELECT LOWER(column_name) AS col FROM information_schema.columns WHERE table_schema = ? AND table_name = ?`,
    [schema, table]
  );
  return new Set(rows.map((r) => String(r.col)));
}

function pickCol(cols, ...candidates) {
  return candidates.find((c) => cols.has(c)) || null;
}

async function safeCount(pool, sql, args = []) {
  const [[row]] = await pool.query(sql, args);
  return Number(Object.values(row)[0] || 0);
}

async function groupByType(pool, schema, table, cols, migratedOnly = false) {
  const typeCol = pickCol(cols, 'file_type', 'document_type', 'doc_type', 'type');
  if (!typeCol) return {};
  const where = migratedOnly ? ' WHERE migrated_from IS NOT NULL' : '';
  const [rows] = await pool.query(
    `SELECT UPPER(COALESCE(${typeCol}, 'UNKNOWN')) AS ft, COUNT(*) AS cnt FROM ${schema}.${table}${where} GROUP BY ft`
  );
  const out = {};
  for (const r of rows) out[String(r.ft)] = Number(r.cnt);
  return out;
}


// ---- T-29 rule 12 map, mirrored from BusinessFileCopySupport / GroupFileCopySupport (compare only, rule 19) ----

const SKIP_KINDS = ['FILE_SKIPPED', 'FILE_PREREQ_MISSING', 'FILE_UNKNOWN_TYPE'];

function mapLoanFileType(raw) {
  const u = String(raw || '').trim().toUpperCase();
  const applicant = {
    BORROWER_PHOTO: 'PHOTO', PHOTO: 'PHOTO', APPLICANT_PHOTO: 'PHOTO',
    AADHAR: 'AADHAAR', AADHAAR: 'AADHAAR', APPLICANT_AADHAR: 'AADHAAR', APPLICANT_AADHAAR: 'AADHAAR',
    PAN: 'PAN', PAN_CARD: 'PAN', APPLICANT_PAN: 'PAN',
    ADDRESS_PROOF_FILE: 'ADDRESS_PROOF', ADDRESS_PROOF: 'ADDRESS_PROOF',
    SIGNATURE: 'SIGNATURE', APPLICANT_SIGNATURE: 'SIGNATURE',
    BANK_STATEMENT: 'BANK_STATEMENT',
    SIGNED_CHEQUES: 'CHEQUE', CHEQUE: 'CHEQUE', SIGNED_CHEQUE: 'CHEQUE',
    BUSINESS_PROOF_FILE: 'OTHER', BUSINESS_PROOF: 'OTHER', OTHER: 'OTHER'
  };
  if (applicant[u]) return { table: 'customer_file', appliesTo: 'CUSTOMER', fileType: applicant[u] };
  const g = /^GUARANTOR[12]_(AADHAR|AADHAAR|SIGNATURE|PHOTO|PAN)$/.exec(u);
  if (g) {
    const t = g[1] === 'AADHAR' ? 'AADHAAR' : g[1];
    return { table: 'application_file', appliesTo: 'GUARANTOR', fileType: t };
  }
  return null;
}

function mapShopFileType(raw) {
  const u = String(raw || '').trim().toUpperCase();
  if (!u) return null;
  if (u.includes('INTERIOR') || u.includes('INSIDE')) return { table: 'application_file', appliesTo: 'SHOP', fileType: 'SHOP_INSIDE' };
  if (u.includes('FRONT')) return { table: 'application_file', appliesTo: 'SHOP', fileType: 'SHOP_FRONT' };
  return null;
}

function mapGroupFileType(raw, appliesTo) {
  const u = String(raw || '').trim().toUpperCase();
  let t = 'OTHER';
  if (u.includes('PHOTO')) t = 'PHOTO';
  else if (u.includes('AADHAR') || u.includes('AADHAAR')) t = 'AADHAAR';
  else if (u.includes('PAN')) t = 'PAN';
  else if (u.includes('ADDRESS')) t = 'ADDRESS_PROOF';
  else if (u.includes('SIGNATURE')) t = 'SIGNATURE';
  return { table: 'member_file', appliesTo, fileType: t };
}

const BUSINESS_SOURCES = [
  { table: 'loan_files', prefix: 'LF-', map: mapLoanFileType },
  { table: 'shop_verification_files', prefix: 'SVF-', map: mapShopFileType },
  { table: 'disbursement_files', prefix: 'DF-', map: () => ({ table: 'application_file', appliesTo: 'DISBURSEMENT', fileType: 'OTHER' }) }
];
const GROUP_SOURCES = [
  { table: 'member_files', prefix: 'M-', map: (raw) => mapGroupFileType(raw, 'MEMBER') },
  { table: 'nominee_files', prefix: 'N-', map: (raw) => mapGroupFileType(raw, 'NOMINEE') }
];

function typeKey(m) {
  return `${m.table}|${m.appliesTo}|${m.fileType}`;
}

/** Expected rows per (target table, applies_to, file_type): legacy rows per type minus the ones skipped in the file run. */
async function expectedByTargetType(pool, sources, loanType, fileRunId) {
  const expected = {};
  for (const src of sources) {
    if (!(await tableExists(pool, 'sn_legacy', src.table))) continue;
    const cols = await columnSet(pool, 'sn_legacy', src.table);
    const typeCol = pickCol(cols, 'file_type', 'document_type', 'doc_type', 'type');
    const typeExpr = typeCol ? `UPPER(COALESCE(f.${typeCol}, ''))` : `''`;
    const [legacyRows] = await pool.query(
      `SELECT ${typeExpr} AS ft, COUNT(*) AS cnt FROM sn_legacy.${src.table} f GROUP BY ft`
    );
    const [skippedRows] = await pool.query(
      `SELECT ${typeExpr} AS ft, COUNT(DISTINCT d.legacy_key) AS cnt
         FROM sn_legacy.migration_diff d
         JOIN sn_legacy.${src.table} f ON d.legacy_key = CONCAT(?, f.id)
        WHERE d.run_id = ? AND d.loan_type = ? AND d.entity_kind IN (?, ?, ?)
        GROUP BY ft`,
      [src.prefix, fileRunId, loanType, ...SKIP_KINDS]
    );
    const skippedByType = {};
    for (const r of skippedRows) skippedByType[String(r.ft)] = Number(r.cnt);
    for (const r of legacyRows) {
      const m = src.map(r.ft);
      if (!m) continue; // unknown legacy type: skipped and listed by the Java step, nothing expected
      const k = typeKey(m);
      expected[k] = (expected[k] || 0) + Number(r.cnt) - (skippedByType[String(r.ft)] || 0);
    }
  }
  return expected;
}

/** Migrated rows per (target table, applies_to, file_type). */
async function actualByTargetType(pool, schema, table, hasAppliesTo) {
  const appliesExpr = hasAppliesTo ? 'applies_to' : `'CUSTOMER'`;
  const [rows] = await pool.query(
    `SELECT ${appliesExpr} AS at, file_type AS ft, COUNT(*) AS cnt
       FROM ${schema}.${table} WHERE migrated_from IS NOT NULL GROUP BY at, ft`
  );
  const out = {};
  for (const r of rows) out[`${table}|${r.at}|${r.ft}`] = Number(r.cnt);
  return out;
}

async function comparePerType(pool, runId, loanType, expected, actual, bump, isTrial) {
  const perType = {};
  const keys = new Set([...Object.keys(expected), ...Object.keys(actual)]);
  for (const k of [...keys].sort()) {
    const exp = expected[k] || 0;
    const act = actual[k] || 0;
    perType[k] = { expected: exp, migrated: act };
    if (!isTrial && exp !== act) {
      bump((await recordDiff(pool, runId, loanType, 'FILE_TYPE_COUNT', k, 'files', String(exp), String(act))).status);
    }
  }
  return perType;
}

async function compareFiles(pool, runId, loanType, bump) {
  const [fileRuns] = await pool.query(
    `SELECT id, mode, counts_json
       FROM sn_legacy.migration_run
      WHERE step_name = '06-files' AND status = 'SUCCESS'
      ORDER BY id DESC
      LIMIT 1`
  );
  if (!fileRuns.length) {
    return { filesSkipped: '06-files not run yet (Part B)' };
  }
  const latestRun = fileRuns[0];
  const latestRunId = Number(latestRun.id);
  const isTrial = String(latestRun.mode || '').toUpperCase() === 'TRIAL';

  const result = {
    filesRunMode: String(latestRun.mode || 'FULL'),
    legacyFilesByTable: {},
    legacyFilesByType: {},
    targetFilesByTable: {},
    targetFilesByType: {},
    filesByTargetType: {},
    filesSkippedByReason: {},
    totalBytesCopied: 0
  };

  let businessBytes = 0;
  let groupBytes = 0;

  if (loanType !== 'group') {
    const lfExists = await tableExists(pool, 'sn_legacy', 'loan_files');
    const svfExists = await tableExists(pool, 'sn_legacy', 'shop_verification_files');
    const dfExists = await tableExists(pool, 'sn_legacy', 'disbursement_files');

    const lfCount = lfExists ? await safeCount(pool, `SELECT COUNT(*) FROM sn_legacy.loan_files`) : 0;
    const svfCount = svfExists ? await safeCount(pool, `SELECT COUNT(*) FROM sn_legacy.shop_verification_files`) : 0;
    const dfCount = dfExists ? await safeCount(pool, `SELECT COUNT(*) FROM sn_legacy.disbursement_files`) : 0;

    result.legacyFilesByTable.loan_files = lfCount;
    result.legacyFilesByTable.shop_verification_files = svfCount;
    result.legacyFilesByTable.disbursement_files = dfCount;

    if (lfExists) result.legacyFilesByType.loan_files = await groupByType(pool, 'sn_legacy', 'loan_files', await columnSet(pool, 'sn_legacy', 'loan_files'));
    if (svfExists) result.legacyFilesByType.shop_verification_files = await groupByType(pool, 'sn_legacy', 'shop_verification_files', await columnSet(pool, 'sn_legacy', 'shop_verification_files'));
    if (dfExists) result.legacyFilesByType.disbursement_files = await groupByType(pool, 'sn_legacy', 'disbursement_files', await columnSet(pool, 'sn_legacy', 'disbursement_files'));

    const custCount = await safeCount(pool, `SELECT COUNT(*) FROM sn_business.customer_file WHERE migrated_from IS NOT NULL`);
    const appFileCount = await safeCount(pool, `SELECT COUNT(*) FROM sn_business.application_file WHERE migrated_from IS NOT NULL`);
    result.targetFilesByTable.customer_file = custCount;
    result.targetFilesByTable.application_file = appFileCount;

    result.targetFilesByType.customer_file = await groupByType(pool, 'sn_business', 'customer_file', new Set(['file_type']), true);
    result.targetFilesByType.application_file = await groupByType(pool, 'sn_business', 'application_file', new Set(['file_type']), true);

    // Rule 19: count per legacy table and type against the new tables (rule 12 map)
    const bizExpected = await expectedByTargetType(pool, BUSINESS_SOURCES, 'BUSINESS', latestRunId);
    const bizActual = {
      ...(await actualByTargetType(pool, 'sn_business', 'customer_file', false)),
      ...(await actualByTargetType(pool, 'sn_business', 'application_file', true))
    };
    Object.assign(result.filesByTargetType, await comparePerType(pool, runId, 'BUSINESS', bizExpected, bizActual, bump, isTrial));

    businessBytes = await safeCount(
      pool,
      `SELECT COALESCE((SELECT SUM(size_bytes) FROM sn_business.customer_file WHERE migrated_from IS NOT NULL), 0)
            + COALESCE((SELECT SUM(size_bytes) FROM sn_business.application_file WHERE migrated_from IS NOT NULL), 0)`
    );

    const bizLegacyTotal = lfCount + svfCount + dfCount;
    const bizTargetTotal = custCount + appFileCount;
    const bizSkipped = await safeCount(
      pool,
      `SELECT COUNT(DISTINCT legacy_key) FROM sn_legacy.migration_diff
        WHERE run_id = ? AND loan_type = 'BUSINESS'
          AND entity_kind IN ('FILE_SKIPPED', 'FILE_PREREQ_MISSING', 'FILE_UNKNOWN_TYPE')`,
      [latestRunId]
    );
    if (!isTrial && bizLegacyTotal - bizSkipped !== bizTargetTotal) {
      bump((await recordDiff(pool, runId, 'BUSINESS', 'FILE_COUNT', 'ALL', 'files',
        String(bizLegacyTotal - bizSkipped), String(bizTargetTotal))).status);
    }
  }

  if (loanType !== 'business') {
    const mfExists = await tableExists(pool, 'sn_legacy', 'member_files');
    const nfExists = await tableExists(pool, 'sn_legacy', 'nominee_files');
    const ldExists = await tableExists(pool, 'sn_legacy', 'loan_documents');

    const mfCount = mfExists ? await safeCount(pool, `SELECT COUNT(*) FROM sn_legacy.member_files`) : 0;
    const nfCount = nfExists ? await safeCount(pool, `SELECT COUNT(*) FROM sn_legacy.nominee_files`) : 0;
    const ldCount = ldExists ? await safeCount(pool, `SELECT COUNT(*) FROM sn_legacy.loan_documents`) : 0;

    result.legacyFilesByTable.member_files = mfCount;
    result.legacyFilesByTable.nominee_files = nfCount;
    result.legacyFilesByTable.loan_documents = ldCount;

    if (mfExists) result.legacyFilesByType.member_files = await groupByType(pool, 'sn_legacy', 'member_files', await columnSet(pool, 'sn_legacy', 'member_files'));
    if (nfExists) result.legacyFilesByType.nominee_files = await groupByType(pool, 'sn_legacy', 'nominee_files', await columnSet(pool, 'sn_legacy', 'nominee_files'));

    const memFileCount = await safeCount(pool, `SELECT COUNT(*) FROM sn_group.member_file WHERE migrated_from IS NOT NULL`);
    const docCount = await safeCount(pool, `SELECT COUNT(*) FROM sn_group.loan_document WHERE migrated_from IS NOT NULL`);
    result.targetFilesByTable.member_file = memFileCount;
    result.targetFilesByTable.loan_document = docCount;
    result.targetFilesByType.member_file = await groupByType(pool, 'sn_group', 'member_file', new Set(['file_type']), true);

    const grpExpected = await expectedByTargetType(pool, GROUP_SOURCES, 'GROUP', latestRunId);
    const grpActual = await actualByTargetType(pool, 'sn_group', 'member_file', true);
    Object.assign(result.filesByTargetType, await comparePerType(pool, runId, 'GROUP', grpExpected, grpActual, bump, isTrial));

    groupBytes = await safeCount(
      pool,
      `SELECT COALESCE(SUM(size_bytes), 0) FROM sn_group.member_file WHERE migrated_from IS NOT NULL`
    );

    const grpFileSkipped = await safeCount(
      pool,
      `SELECT COUNT(DISTINCT legacy_key) FROM sn_legacy.migration_diff
        WHERE run_id = ? AND loan_type = 'GROUP'
          AND entity_kind IN ('FILE_SKIPPED', 'FILE_PREREQ_MISSING', 'FILE_UNKNOWN_TYPE')`,
      [latestRunId]
    );
    if (!isTrial && (mfCount + nfCount) - grpFileSkipped !== memFileCount) {
      bump((await recordDiff(pool, runId, 'GROUP', 'FILE_COUNT', 'ALL', 'member_files',
        String((mfCount + nfCount) - grpFileSkipped), String(memFileCount))).status);
    }

    const docSkipped = await safeCount(
      pool,
      `SELECT COUNT(DISTINCT legacy_key) FROM sn_legacy.migration_diff
        WHERE run_id = ? AND loan_type = 'GROUP'
          AND entity_kind IN ('FILE_PREREQ_MISSING', 'LOAN_DOC_UNMATCHED', 'LOAN_DOC_DUPLICATE')`,
      [latestRunId]
    );
    if (!isTrial && ldCount - docSkipped !== docCount) {
      bump((await recordDiff(pool, runId, 'GROUP', 'FILE_COUNT', 'ALL', 'loan_documents',
        String(ldCount - docSkipped), String(docCount))).status);
    }
  }

  result.totalBytesCopied = businessBytes + groupBytes;

  const [reasonRows] = await pool.query(
    `SELECT COALESCE(difference, 'UNKNOWN') AS reason, COUNT(*) AS cnt
       FROM sn_legacy.migration_diff
      WHERE run_id = ?
      GROUP BY COALESCE(difference, 'UNKNOWN')
      ORDER BY reason`,
    [latestRunId]
  );
  for (const r of reasonRows) {
    result.filesSkippedByReason[String(r.reason)] = Number(r.cnt);
  }

  return result;
}

module.exports = { compareFiles, mapLoanFileType, mapShopFileType, mapGroupFileType };
