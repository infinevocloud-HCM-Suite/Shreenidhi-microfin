#!/usr/bin/env node
const fs = require('fs');
const path = require('path');
const { MIGRATION_ROOT, loadEnvFile, validateGuardrails, createPool, GuardError } = require('./lib/db');

function parseDecisionArgs(argv) {
  const out = {};
  for (let i = 0; i < argv.length; i++) {
    const a = argv[i];
    if (a.startsWith('--')) {
      out[a.slice(2)] = argv[++i];
    }
  }
  return out;
}

async function main() {
  loadEnvFile();
  const args = parseDecisionArgs(process.argv.slice(2));
  const required = ['loan-type', 'entity-kind', 'legacy-key', 'figure', 'source', 'reason'];
  for (const r of required) {
    if (!args[r]) {
      console.error(`Usage: node tools/migration/decide.js --loan-type <CORE|BUSINESS|GROUP> --entity-kind <kind> --legacy-key <key> --figure <fig> --source <LEGACY|NEW|MANUAL> [--value <val>] --reason <text>`);
      process.exit(2);
    }
  }
  const source = args.source.toUpperCase();
  if (!['LEGACY', 'NEW', 'MANUAL'].includes(source)) {
    console.error(`Invalid --source '${source}'; expected LEGACY, NEW, or MANUAL`);
    process.exit(2);
  }

  let cfg;
  try {
    cfg = validateGuardrails({ mode: 'trial', target: 'local', sampleLimit: 5 }, process.env);
  } catch (err) {
    console.error(`[GUARD FAILED] ${err.message}`);
    process.exit(err instanceof GuardError ? 2 : 1);
  }

  const pool = createPool(cfg);
  try {
    await pool.execute(
      `INSERT INTO sn_legacy.migration_decision
         (loan_type, entity_kind, legacy_key, figure, chosen_source, chosen_value, reason, decided_at)
       VALUES (?, ?, ?, ?, ?, ?, ?, NOW(3))
       ON DUPLICATE KEY UPDATE
         chosen_source = VALUES(chosen_source),
         chosen_value = VALUES(chosen_value),
         reason = VALUES(reason),
         decided_at = VALUES(decided_at)`,
      [args['loan-type'].toUpperCase(), args['entity-kind'].toUpperCase(), args['legacy-key'], args.figure, source, args.value || null, args.reason]
    );

    const [rows] = await pool.query(
      `SELECT loan_type, entity_kind, legacy_key, figure, chosen_source, chosen_value, reason, decided_at
         FROM sn_legacy.migration_decision ORDER BY id`
    );
    const workDir = path.join(MIGRATION_ROOT, 'work');
    fs.mkdirSync(workDir, { recursive: true });
    fs.writeFileSync(path.join(workDir, 'decisions.json'), JSON.stringify(rows, null, 2));
    console.log(`Saved decision (${rows.length} total decisions exported to work/decisions.json).`);
  } finally {
    await pool.end();
  }
}

main();
