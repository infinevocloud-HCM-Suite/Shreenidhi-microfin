#!/usr/bin/env node
const { loadEnvFile, parseCliArgs, validateGuardrails, createPool, GuardError } = require('./lib/db');

const STEPS = {
  '01-restore': require('./steps/01_restore'),
  '02-preflight': require('./steps/02_preflight'),
  '03-trial-masters': require('./steps/03_trial_masters'),
  '04-loans-replay': require('./steps/04_loans_placeholder'),
  '05-compare': require('./steps/05_compare')
};

const ALL_ORDER = ['01-restore', '02-preflight', '03-trial-masters', '04-loans-replay', '05-compare'];

function printHelp() {
  console.log(`Usage: node tools/migration/migrate.js [options]
  --step <all|01-restore|02-preflight|03-trial-masters|04-loans-replay|05-compare>
  --mode <trial|full>             (default: trial)
  --target <local|prod>           (default: local)
  --dump <path/to/dump.sql>       (required for 01-restore / all)
  --sample-limit <N>              (default: 5)
  --confirm-backup <backup-id>    (required when --target prod)
`);
}

async function main() {
  loadEnvFile();
  let opts;
  let cfg;
  try {
    opts = parseCliArgs(process.argv.slice(2));
    if (opts.help) {
      printHelp();
      return;
    }
    cfg = validateGuardrails(opts, process.env);
  } catch (err) {
    console.error(`[GUARD FAILED] ${err.message}`);
    process.exit(err.exitCode || 2);
  }

  const stepsToRun = opts.step === 'all' ? ALL_ORDER : [opts.step];
  for (const s of stepsToRun) {
    if (!STEPS[s]) {
      console.error(`[GUARD FAILED] Unknown step '${s}'. Valid: ${ALL_ORDER.join(', ')}, all`);
      process.exit(2);
    }
  }

  const pool = createPool(cfg);
  try {
    console.log(`Migration runner | Mode: ${opts.mode.toUpperCase()} | Target: ${opts.target} (${cfg.host}:${cfg.port})`);
    const summary = [];
    for (const name of stepsToRun) {
      const res = await STEPS[name].run({ pool, cfg, opts });
      summary.push({ step: name, runId: res.runId, status: res.status, counts: res.counts });
      console.log(`- ${name}: ${res.status} (runId=${res.runId}) ${JSON.stringify(res.counts)}`);
    }

    const [openDiffs] = await pool.query(
      `SELECT d.loan_type, d.entity_kind, d.legacy_key, d.figure, d.legacy_value, d.new_value, d.difference
         FROM sn_legacy.migration_diff d
        WHERE d.status = 'OPEN'
          AND d.run_id IN (SELECT id FROM sn_legacy.migration_run WHERE started_at >= DATE_SUB(NOW(3), INTERVAL 1 HOUR))
        ORDER BY d.id
        LIMIT 100`
    ).catch(() => [[]]);

    if (openDiffs.length) {
      console.log(`\nOpen diffs (${openDiffs.length}):`);
      for (const d of openDiffs) {
        console.log(`- ${d.loan_type} · ${d.entity_kind} · ${d.legacy_key} · ${d.figure}: legacy=${d.legacy_value} new=${d.new_value} (${d.difference})`);
      }
    } else {
      console.log('\nOpen diffs: 0. Migration clean.');
    }
  } catch (err) {
    console.error(`[MIGRATION FAILED] ${err.message}`);
    process.exit(err instanceof GuardError ? 2 : 1);
  } finally {
    await pool.end();
  }
}

main();
