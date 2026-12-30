#!/usr/bin/env node
const { loadEnvFile, parseCliArgs, validateGuardrails, createPool, GuardError, safeErrorText } = require('./lib/db');

const STEPS = {
  '01-restore': require('./steps/01_restore'),
  '02-preflight': require('./steps/02_preflight'),
  '03-trial-masters': require('./steps/03_trial_masters'),
  '03-masters': require('./steps/03_masters'),
  '03b-group-masters': require('./steps/03b_group_masters'),
  '04-loans-replay': require('./steps/04_loans_replay'),
  '04b-group-loans-replay': require('./steps/04b_group_loans_replay'),
  '05-compare': require('./steps/05_compare'),
  '06-files': require('./steps/06_files')
};

function resolveSteps(opts) {
  if (opts.step === 'all') {
    const steps = ['01-restore', '02-preflight'];
    if (opts.loanType === 'business' || opts.loanType === 'all') {
      steps.push(opts.mode === 'full' ? '03-masters' : '03-trial-masters');
    }
    if (opts.loanType === 'group' || opts.loanType === 'all') {
      steps.push('03b-group-masters');
    }
    if (opts.loanType === 'business' || opts.loanType === 'all') {
      steps.push('04-loans-replay');
    }
    if (opts.loanType === 'group' || opts.loanType === 'all') {
      steps.push('04b-group-loans-replay');
    }
    steps.push('06-files');
    steps.push('05-compare');
    return steps;
  }
  return [opts.step];
}

function printHelp() {
  console.log(`Usage: node tools/migration/migrate.js [options]
  --step <all|01-restore|02-preflight|03-trial-masters|03-masters|03b-group-masters|04-loans-replay|04b-group-loans-replay|05-compare|06-files>
  --mode <trial|full>             (default: trial)
  --loan-type <business|group|all> (default: all)
  --target <local|prod>           (default: local)
  --dump <path/to/dump.sql>       (required for 01-restore / all)
  --sample-limit <N>              (default: 5; masters trial mode)
  --file-sample-limit <N>         (default: 50; 06-files trial mode)
  --confirm-backup <backup-id>    (required when --target prod)
  --require-part-b                (fail 02-preflight if T-34 tables are missing; implied unless --loan-type business)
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

  const stepsToRun = resolveSteps(opts);
  for (const s of stepsToRun) {
    if (!STEPS[s]) {
      console.error(`[GUARD FAILED] Unknown step '${s}'. Valid: ${Object.keys(STEPS).join(', ')}, all`);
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

    // Open differences = the OPEN lines of the latest run of every step, not only the steps run now, so a
    // lone `--step 05-compare` cannot hide open 03-masters lines. A failed query fails the run: "clean" is
    // printed only when the count really is 0 (T-45 rule 22).
    const latestRuns = `SELECT MAX(id) FROM sn_legacy.migration_run GROUP BY step_name`;
    const [[{ total }]] = await pool.query(
      `SELECT COUNT(*) AS total FROM sn_legacy.migration_diff WHERE status = 'OPEN' AND run_id IN (${latestRuns})`
    );
    const openTotal = Number(total);
    if (openTotal > 0) {
      const [openDiffs] = await pool.query(
        `SELECT d.loan_type, d.entity_kind, d.legacy_key, d.figure, d.legacy_value, d.new_value, d.difference
           FROM sn_legacy.migration_diff d
          WHERE d.status = 'OPEN' AND d.run_id IN (${latestRuns})
          ORDER BY d.id
          LIMIT 100`
      );
      console.log(`\nOpen diffs: ${openTotal}${openTotal > openDiffs.length ? ` (first ${openDiffs.length} shown)` : ''}`);
      for (const d of openDiffs) {
        console.log(`- ${d.loan_type} · ${d.entity_kind} · ${d.legacy_key} · ${d.figure}: legacy=${d.legacy_value} new=${d.new_value} (${d.difference})`);
      }
    } else {
      console.log('\nOpen diffs: 0. Migration clean.');
    }
  } catch (err) {
    console.error(`[MIGRATION FAILED] ${safeErrorText(err)}`);
    process.exit(err instanceof GuardError ? 2 : 1);
  } finally {
    await pool.end();
  }
}

if (require.main === module) {
  main();
}

module.exports = { resolveSteps, STEPS };
