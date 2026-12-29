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

async function groupByType(pool, schema, table, cols) {
  const typeCol = pickCol(cols, 'file_type', 'document_type', 'doc_type', 'type');
  if (!typeCol) return {};
  const [rows] = await pool.query(
    `SELECT UPPER(COALESCE(${typeCol}, 'UNKNOWN')) AS ft, COUNT(*) AS cnt FROM ${schema}.${table} GROUP BY ft`
  );
  const out = {};
  for (const r of rows) out[String(r.ft)] = Number(r.cnt);
  return out;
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

    result.targetFilesByType.customer_file = await groupByType(pool, 'sn_business', 'customer_file', new Set(['file_type']));
    result.targetFilesByType.application_file = await groupByType(pool, 'sn_business', 'application_file', new Set(['file_type']));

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
    result.targetFilesByType.member_file = await groupByType(pool, 'sn_group', 'member_file', new Set(['file_type']));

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

module.exports = { compareFiles };
