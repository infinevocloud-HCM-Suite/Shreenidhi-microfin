const { StepError } = require('../lib/db');
const { launchMigrationRunner } = require('../lib/java-runner');
const { findMissingPartBTables } = require('./02_preflight');

const LOG_PATTERN = /T-45 (progress:|quarantined|skipped application|business loan migration finished|business loan migration failed)/i;

async function run({ pool, cfg, opts }) {
  if (opts.mode === 'trial') {
    const runId = await startRun(pool, '04-loans-replay', opts.mode);
    const counts = {
      message: 'SKIPPED: trial mode runs masters only; pass --mode full for business loan replay'
    };
    await finishRun(pool, runId, 'SUCCESS', counts);
    return { runId, status: 'SKIPPED', counts };
  }

  const missingPartBTables = await findMissingPartBTables(pool, 'business');
  if (missingPartBTables.length > 0) {
    throw new StepError(`04-loans-replay requires T-34 / T-54 target tables; missing: ${missingPartBTables.join(', ')}`);
  }

  const [prereqRows] = await pool.query(
    `SELECT SUM(entity_kind = 'BRANCH') AS branches FROM sn_legacy.migration_id_map`
  );
  if (Number(prereqRows[0]?.branches || 0) === 0) {
    throw new StepError('04-loans-replay requires 03-masters to populate BRANCH mappings in sn_legacy.migration_id_map first.');
  }

  await launchMigrationRunner(cfg, 'business', LOG_PATTERN);

  const [runRows] = await pool.query(
    `SELECT id, status, counts_json, error_summary
       FROM sn_legacy.migration_run
      WHERE step_name = '04-loans-replay'
      ORDER BY id DESC
      LIMIT 1`
  );
  if (!runRows.length) {
    throw new StepError('Java BusinessLoanMigrationRunner finished without recording a migration_run row.');
  }
  const latest = runRows[0];
  if (latest.status !== 'SUCCESS') {
    throw new StepError(`04-loans-replay Java runner ended with status ${latest.status}: ${latest.error_summary || 'UNKNOWN'}`);
  }
  const counts = typeof latest.counts_json === 'string' ? JSON.parse(latest.counts_json) : (latest.counts_json || {});
  return { runId: Number(latest.id), status: 'PASS', counts };
}

module.exports = { run };
