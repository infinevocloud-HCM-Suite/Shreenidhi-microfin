const { StepError, startRun, finishRun } = require('../lib/db');
const { launchMigrationRunner } = require('../lib/java-runner');
const { findMissingPartBTables } = require('./02_preflight');

const LOG_PATTERN = /T-14 (progress:|quarantined|DB_ERROR detail|skipped application|group loan migration finished|group loan migration failed)/i;

async function run({ pool, cfg, opts }) {
  if (opts.mode === 'trial') {
    const runId = await startRun(pool, '04b-group-loans-replay', opts.mode);
    const counts = {
      message: 'SKIPPED: trial mode runs masters only; pass --mode full for group loan replay'
    };
    await finishRun(pool, runId, 'SUCCESS', counts);
    return { runId, status: 'SKIPPED', counts };
  }

  const missingGroupTables = await findMissingPartBTables(pool, 'group');
  if (missingGroupTables.length > 0) {
    throw new StepError(`04b-group-loans-replay requires T-54 group tables; missing: ${missingGroupTables.join(', ')}`);
  }

  const [loanTables] = await pool.query(
    `SELECT COUNT(*) AS cnt FROM information_schema.tables
      WHERE table_schema = 'sn_legacy' AND table_name = 'member_loans'`
  );
  let legacyLoanRows = 0;
  if (Number(loanTables[0].cnt) > 0) {
    const [[cntRow]] = await pool.query(`SELECT COUNT(*) AS cnt FROM sn_legacy.member_loans`);
    legacyLoanRows = Number(cntRow.cnt || 0);
  }

  if (legacyLoanRows === 0) {
    const runId = await startRun(pool, '04b-group-loans-replay', opts.mode);
    const counts = {
      applicationsProcessed: 0,
      appsCopied: 0,
      loansMigrated: 0,
      loansSkippedExisting: 0,
      loansQuarantined: 0
    };
    await finishRun(pool, runId, 'SUCCESS', counts);
    return { runId, status: 'PASS', counts };
  }

  const [prereqRows] = await pool.query(
    `SELECT SUM(entity_kind = 'MEMBER') AS members, SUM(entity_kind = 'CENTRE') AS centres
       FROM sn_legacy.migration_id_map`
  );
  if (Number(prereqRows[0]?.members || 0) === 0 || Number(prereqRows[0]?.centres || 0) === 0) {
    throw new StepError(
      '04b-group-loans-replay requires 03b-group-masters to populate MEMBER and CENTRE mappings in sn_legacy.migration_id_map first.'
    );
  }

  await launchMigrationRunner(cfg, 'group', LOG_PATTERN);

  const [runRows] = await pool.query(
    `SELECT id, status, counts_json, error_summary
       FROM sn_legacy.migration_run
      WHERE step_name = '04b-group-loans-replay'
      ORDER BY id DESC
      LIMIT 1`
  );
  if (!runRows.length) {
    throw new StepError('Java GroupLoanMigrationRunner finished without recording a migration_run row.');
  }
  const latest = runRows[0];
  if (latest.status !== 'SUCCESS') {
    throw new StepError(`04b-group-loans-replay Java runner ended with status ${latest.status}: ${latest.error_summary || 'UNKNOWN'}`);
  }
  const counts = typeof latest.counts_json === 'string' ? JSON.parse(latest.counts_json) : (latest.counts_json || {});
  return { runId: Number(latest.id), status: 'PASS', counts };
}

module.exports = { run };
