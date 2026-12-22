const fs = require('node:fs');
const test = require('node:test');
const assert = require('node:assert/strict');
const path = require('node:path');
const { execFileSync } = require('node:child_process');
const {
  MIGRATION_ROOT,
  parseCliArgs,
  validateGuardrails,
  formatLocationCode,
  GuardError,
  createPool
} = require('../lib/db');

test('M1a: refuses sn_app and missing FLYWAY_USER', () => {
  assert.throws(
    () => validateGuardrails(parseCliArgs([]), { DB_HOST: 'localhost', FLYWAY_USER: '', FLYWAY_PASSWORD: '' }),
    (err) => err instanceof GuardError && err.exitCode === 2
  );
  assert.throws(
    () => validateGuardrails(parseCliArgs([]), { DB_HOST: 'localhost', FLYWAY_USER: 'sn_app', FLYWAY_PASSWORD: 'x', DB_USER: 'sn_app' }),
    (err) => err instanceof GuardError && err.exitCode === 2
  );
  assert.throws(
    () => validateGuardrails(parseCliArgs([]), { DB_HOST: 'localhost', FLYWAY_USER: 'custom_app', FLYWAY_PASSWORD: 'x', DB_USER: 'custom_app' }),
    (err) => err instanceof GuardError && err.exitCode === 2
  );
});

test('M1b: refuses non-local DB_HOST without --target prod and --confirm-backup', () => {
  const validEnv = { DB_HOST: 'prod-mysql.internal', FLYWAY_USER: 'sn_migrate', FLYWAY_PASSWORD: 'x', DB_USER: 'sn_app' };
  assert.throws(
    () => validateGuardrails(parseCliArgs([]), validEnv),
    (err) => err instanceof GuardError && err.exitCode === 2
  );
  assert.throws(
    () => validateGuardrails(parseCliArgs(['--target', 'prod', '--mode', 'full']), validEnv),
    (err) => err instanceof GuardError && err.exitCode === 2
  );
  const ok = validateGuardrails(parseCliArgs(['--target', 'prod', '--mode', 'full', '--confirm-backup', 'bkp-001']), validEnv);
  assert.equal(ok.host, 'prod-mysql.internal');
});

test('formatLocationCode respects valid legacy codes and falls back to padded id', () => {
  assert.equal(formatLocationCode('s01', 'S', 1, 2), 'S01');
  assert.equal(formatLocationCode(null, 'B', 7, 3), 'B007');
  assert.equal(formatLocationCode('bad-code!', 'R', 12, 3), 'R012');
});

const hasLiveDb = Boolean(process.env.FLYWAY_USER && process.env.FLYWAY_PASSWORD && process.env.FLYWAY_USER !== 'sn_app');

test('M2-M6: end-to-end synthetic fixture restore, preflight, trial copy, idempotency, and decision carry-over', { skip: !hasLiveDb }, async () => {
  const decFile = path.join(MIGRATION_ROOT, 'work', 'decisions.json');
  if (fs.existsSync(decFile)) fs.unlinkSync(decFile);
  const cfg = validateGuardrails(parseCliArgs([]), process.env);
  const dumpPath = path.join(MIGRATION_ROOT, 'testdata', 'sample_legacy.sql');
  const migrateJs = path.join(MIGRATION_ROOT, 'migrate.js');
  const decideJs = path.join(MIGRATION_ROOT, 'decide.js');

  const out1 = execFileSync(process.execPath, [migrateJs, '--mode', 'trial', '--sample-limit', '3', '--dump', dumpPath], { encoding: 'utf8' });
  assert.match(out1, /01-restore: PASS/);
  assert.match(out1, /02-preflight: PASS/);
  assert.match(out1, /"nullRegionBranches":1/);
  assert.match(out1, /"duplicateBranchNames":1/);
  assert.match(out1, /03-trial-masters: PASS/);
  assert.match(out1, /04-loans-replay: SKIPPED/);
  assert.match(out1, /05-compare: PASS/);

  const pool = createPool(cfg);
  try {
    const [prods] = await pool.query(`SELECT interest_rate, max_amount FROM sn_core.loan_product WHERE code = 'BL-STD'`);
    assert.equal(Number(prods[0].interest_rate), 1.75);
    assert.equal(Number(prods[0].max_amount), 250000);

    const [auditBefore] = await pool.query(`SELECT COUNT(*) AS cnt FROM sn_core.audit_log WHERE action = 'SETTING' AND reason = 'legacy settings imported'`);
    assert.equal(Number(auditBefore[0].cnt), 1);

    // M5: idempotent re-run
    execFileSync(process.execPath, [migrateJs, '--step', '03-trial-masters', '--sample-limit', '3'], { encoding: 'utf8' });
    const [auditAfter] = await pool.query(`SELECT COUNT(*) AS cnt FROM sn_core.audit_log WHERE action = 'SETTING' AND reason = 'legacy settings imported'`);
    assert.equal(Number(auditAfter[0].cnt), 1);

    // M6: decision carry-over across restore (B003 was skipped due to duplicate name in sample_legacy.sql)
    execFileSync(process.execPath, [decideJs, '--loan-type', 'CORE', '--entity-kind', 'BRANCH', '--legacy-key', 'B003', '--figure', 'present', '--source', 'LEGACY', '--reason', 'duplicate branch name skipped in trial'], { encoding: 'utf8' });
    const out2 = execFileSync(process.execPath, [migrateJs, '--mode', 'trial', '--sample-limit', '3', '--dump', dumpPath], { encoding: 'utf8' });
    assert.match(out2, /"restoredDecisions":1/);
    assert.match(out2, /"resolvedDiffsInCompare":1/);
  } finally {
    const decFile = path.join(MIGRATION_ROOT, 'work', 'decisions.json');
    if (fs.existsSync(decFile)) fs.unlinkSync(decFile);
    await pool.end();
  }
});
