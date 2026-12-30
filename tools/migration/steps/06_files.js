const { StepError, startRun, finishRun } = require('../lib/db');
const { launchMigrationRunner } = require('../lib/java-runner');

const LOG_PATTERN = /T-29 (BUSINESS|GROUP|file copy|HEAD check|download failed|rollback delete|starting|file migration)/i;

async function tableExists(pool, schema, table) {
  const [[row]] = await pool.query(
    `SELECT COUNT(*) AS cnt FROM information_schema.tables WHERE table_schema = ? AND table_name = ?`,
    [schema, table]
  );
  return Number(row.cnt) > 0;
}

async function countLegacyRows(pool, loanType) {
  const tables = [];
  if (loanType === 'business' || loanType === 'all') {
    tables.push('loan_files', 'shop_verification_files', 'disbursement_files');
  }
  if (loanType === 'group' || loanType === 'all') {
    tables.push('member_files', 'nominee_files', 'loan_documents');
  }
  let total = 0;
  for (const tbl of tables) {
    if (await tableExists(pool, 'sn_legacy', tbl)) {
      const [[row]] = await pool.query(`SELECT COUNT(*) AS cnt FROM sn_legacy.${tbl}`);
      total += Number(row.cnt || 0);
    }
  }
  return total;
}

async function run({ pool, cfg, opts }) {
  const loanType = opts.loanType || 'all';
  const mode = opts.mode || 'trial';
  const sampleLimit = opts.fileSampleLimit ?? 50;

  if ((loanType === 'business' || loanType === 'all')
      && (!(await tableExists(pool, 'sn_business', 'customer_file'))
          || !(await tableExists(pool, 'sn_business', 'application_file')))) {
    throw new StepError('06-files requires sn_business.customer_file and sn_business.application_file.');
  }
  if ((loanType === 'group' || loanType === 'all')
      && (!(await tableExists(pool, 'sn_group', 'member_file'))
          || !(await tableExists(pool, 'sn_group', 'loan_document')))) {
    throw new StepError('06-files requires sn_group.member_file and sn_group.loan_document.');
  }

  const totalLegacyRows = await countLegacyRows(pool, loanType);
  if (totalLegacyRows === 0) {
    const runId = await startRun(pool, '06-files', mode);
    const counts = {
      loanType: loanType.toUpperCase(),
      legacyRowsSeen: 0,
      filesCopied: 0,
      filesSkippedExisting: 0,
      filesSkippedFailed: 0,
      headChecked: 0,
      headBroken: 0,
      totalBytesCopied: 0
    };
    await finishRun(pool, runId, 'SUCCESS', counts);
    return { runId, status: 'PASS', counts };
  }

  await launchMigrationRunner(cfg, 'files', LOG_PATTERN, [
    `--app.migration.files.mode=${mode}`,
    `--app.migration.files.loan-type=${loanType}`,
    `--app.migration.files.sample-limit=${sampleLimit}`
  ]);

  const [runRows] = await pool.query(
    `SELECT id, status, counts_json, error_summary
       FROM sn_legacy.migration_run
      WHERE step_name = '06-files'
      ORDER BY id DESC
      LIMIT 1`
  );
  if (!runRows.length) {
    throw new StepError('Java FileMigrationRunner finished without recording a migration_run row.');
  }
  const latest = runRows[0];
  if (latest.status !== 'SUCCESS') {
    throw new StepError(`06-files Java runner ended with status ${latest.status}: ${latest.error_summary || 'UNKNOWN'}`);
  }
  const counts = typeof latest.counts_json === 'string' ? JSON.parse(latest.counts_json) : (latest.counts_json || {});
  return { runId: Number(latest.id), status: 'PASS', counts };
}

module.exports = { run };
