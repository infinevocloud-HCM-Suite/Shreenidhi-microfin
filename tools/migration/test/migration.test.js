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
  StepError,
  safeErrorText,
  createPool
} = require('../lib/db');
const {
  normalizeEmail,
  normalizeIndianPhone,
  normalizeAadhaar,
  normalizePan,
  normalizePincode,
  normalizeRoleCode,
  normalizeUsername,
  fitsRolePermission,
  fitsBranchWorkspace,
  isAgentRoleName
} = require('../lib/normalize');
const { resolveCrosswalk } = require('../lib/permission-crosswalk');
const { expectedFlywayVersion } = require('../steps/02_preflight');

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

test('M7: normalizers and role/workspace compatibility helpers work deterministically', () => {
  assert.equal(normalizeIndianPhone('+91 98765-43210'), '9876543210');
  assert.equal(normalizeIndianPhone('09876543210'), '9876543210');
  assert.equal(normalizeIndianPhone('12345'), null);
  assert.equal(normalizeIndianPhone('5876543210'), null);

  assert.equal(normalizeAadhaar('9999 0000 1111'), '999900001111');
  assert.equal(normalizeAadhaar('1234'), null);

  assert.equal(normalizePan('abcde1234f'), 'ABCDE1234F');
  assert.equal(normalizePan('INVALID'), null);
  assert.equal(normalizePincode('560001'), '560001');
  assert.equal(normalizeEmail('  User@Example.TEST '), 'user@example.test');

  assert.equal(normalizeRoleCode('ADMIN', 'BOTH', 1), 'ADMIN');
  assert.equal(normalizeRoleCode('Field Agent', 'BUSINESS', 2), 'BL_FIELD_AGENT');
  assert.equal(normalizeUsername('System', 5), 'user_5');

  assert.equal(fitsRolePermission('BUSINESS', 'BUSINESS'), true);
  assert.equal(fitsRolePermission('BUSINESS', 'BOTH'), true);
  assert.equal(fitsRolePermission('BUSINESS', 'GROUP'), false);
  assert.equal(fitsBranchWorkspace('GROUP', new Set(['BUSINESS'])), false);
  assert.equal(fitsBranchWorkspace('BOTH', new Set(['BUSINESS'])), true);
});

test('rule 14: a role whose legacy name contains "agent" is one-branch-only', () => {
  for (const name of ['Field Agent', 'FieldAgent', 'Agents', 'Sub-Agent', 'group_agent', 'AGENT']) {
    assert.equal(isAgentRoleName(name), true, name);
  }
  for (const name of ['Branch Manager', 'ADMIN', '', null]) {
    assert.equal(isAgentRoleName(name), false, String(name));
  }
});

test('rule 13: legacy update-user does not grant password reset', () => {
  const codes = resolveCrosswalk('update-user').map((t) => t.code);
  assert.deepEqual(codes.sort(), ['user.edit', 'user.view']);
  assert.equal(resolveCrosswalk('no-such-legacy-action'), null);
});

test('rule 3: a database error is reported by code only, never with its message', () => {
  const dbErr = Object.assign(new Error("Duplicate entry '9876500001' for key 'customer.uk_customer_phone'"), {
    code: 'ER_DUP_ENTRY',
    errno: 1062,
    sqlState: '23000'
  });
  assert.equal(safeErrorText(dbErr), 'DB_ERROR ER_DUP_ENTRY (errno 1062)');
  assert.equal(safeErrorText(new Error('some raw text 9876500001')), 'ERROR Error');
  assert.equal(safeErrorText(new StepError('step text')), 'step text');
  assert.equal(safeErrorText(new GuardError('guard text')), 'guard text');
});

test('preflight expects the latest Flyway file of this checkout', () => {
  const v = expectedFlywayVersion();
  assert.equal(Number.isInteger(v) && v >= 22, true);
});

const hasLiveDb = Boolean(process.env.FLYWAY_USER && process.env.FLYWAY_PASSWORD && process.env.FLYWAY_USER !== 'sn_app');

const SYNTHETIC_PII_TOKENS = [
  'Asha',
  'Babu',
  'Clash',
  'Synthetic Customer One',
  'Synthetic Dup Phone',
  'Synthetic Missing Aadhaar',
  'Synthetic No Application',
  'Synthetic Guarantor One',
  'Synthetic Dup Pan',
  'Synthetic Bad Aadhaar',
  'Nokey',
  '999900005555',
  '9876500005',
  '9876500006',
  'staff1@example.test',
  'STAFF1@example.test',
  'mgr@example.test',
  'clash@example.test',
  'cust1@example.test',
  'cust4@example.test',
  '9876543210',
  '9876543211',
  '9876543212',
  '9876543299',
  '9876500001',
  '9876500003',
  '9876500004',
  '9876511111',
  '999900001111',
  '999900002222',
  '999900004444',
  '888877776666',
  'ABCDE1234F',
  'WXYZA5678B'
];

function assertNoPiiLeak(text, context) {
  for (const token of SYNTHETIC_PII_TOKENS) {
    assert.equal(
      String(text).includes(token),
      false,
      `PII token leaked in ${context}: <redacted length=${token.length}>`
    );
  }
}

test('M6: guardrails refuse sn_app, missing credentials, and non-local host without prod flags', () => {
  assert.throws(
    () => validateGuardrails(parseCliArgs([]), { DB_HOST: 'localhost', FLYWAY_USER: '', FLYWAY_PASSWORD: '' }),
    (err) => err instanceof GuardError && err.exitCode === 2
  );
  assert.throws(
    () => validateGuardrails(parseCliArgs([]), { DB_HOST: 'localhost', FLYWAY_USER: 'sn_app', FLYWAY_PASSWORD: 'x', DB_USER: 'sn_app' }),
    (err) => err instanceof GuardError && err.exitCode === 2
  );
  const validEnv = { DB_HOST: 'prod-mysql.internal', FLYWAY_USER: 'sn_migrate', FLYWAY_PASSWORD: 'x', DB_USER: 'sn_app' };
  assert.throws(
    () => validateGuardrails(parseCliArgs([]), validEnv),
    (err) => err instanceof GuardError && err.exitCode === 2
  );
  assert.throws(
    () => validateGuardrails(parseCliArgs(['--target', 'prod', '--mode', 'full']), validEnv),
    (err) => err instanceof GuardError && err.exitCode === 2
  );
});

test('CI never skips the live-database tests', () => {
  // Without FLYWAY_* the test below is skipped; in CI that would be a green run that tested nothing.
  if (process.env.CI) assert.equal(hasLiveDb, true, 'FLYWAY_USER / FLYWAY_PASSWORD must be set in CI');
});

test('M1-M7: Part A restore, preflight, masters, staff merge, customer quarantine, decisions, and PII isolation', { skip: !hasLiveDb }, async () => {
  const decFile = path.join(MIGRATION_ROOT, 'work', 'decisions.json');
  if (fs.existsSync(decFile)) fs.unlinkSync(decFile);
  const cfg = validateGuardrails(parseCliArgs(['--mode', 'full']), process.env);
  const dumpPath = path.join(MIGRATION_ROOT, 'testdata', 'sample_legacy.sql');
  const migrateJs = path.join(MIGRATION_ROOT, 'migrate.js');
  const decideJs = path.join(MIGRATION_ROOT, 'decide.js');

  const pool = createPool(cfg);
  try {
    // M1: Restore & preflight on synthetic fixture
    const outRestore = execFileSync(process.execPath, [migrateJs, '--step', '01-restore', '--mode', 'full', '--dump', dumpPath], { encoding: 'utf8' });
    assert.match(outRestore, /01-restore: PASS/);

    const outPreflight = execFileSync(process.execPath, [migrateJs, '--step', '02-preflight', '--mode', 'full'], { encoding: 'utf8' });
    assert.match(outPreflight, /02-preflight: PASS/);
    assert.match(outPreflight, /"flywayVersion":/);
    assert.match(outPreflight, /"nullRegionBranches":1/);
    assert.match(outPreflight, /"duplicateBranchNames":1/);
    assert.match(outPreflight, /"customerMissingBranchLink":1/);

    const [stagingTables] = await pool.query(
      `SELECT table_name FROM information_schema.tables
        WHERE table_schema = 'sn_legacy'
          AND table_name IN ('migration_run', 'migration_diff', 'migration_decision', 'migration_id_map')`
    );
    assert.equal(stagingTables.length, 4);

    // M2 + M3 + M4: Full Part A masters copy with NO branch-region override so R000 is created
    const outMasters = execFileSync(process.execPath, [migrateJs, '--step', '03-masters', '--mode', 'full'], { encoding: 'utf8' });
    assert.match(outMasters, /03-masters: PASS/);
    assert.match(outMasters, /"unassignedRegionCreated":true/);
    assert.match(outMasters, /"agentRoles":\[.*"BL_FIELD_AGENT".*"GL_GROUP_AGENT"/);
    assert.match(outMasters, /"mergedUserGroups":\["USR-1\+USR-2"\]/);

    // M2 assertions: R000 used for NULL-region B002; duplicate B003 listed
    const [b2] = await pool.query(
      `SELECT r.code AS region_code, r.name AS region_name
         FROM sn_core.branch b JOIN sn_core.region r ON r.id = b.region_id
        WHERE b.code = 'B002'`
    );
    assert.equal(b2.length, 1);
    assert.equal(b2[0].region_code, 'R000');
    assert.equal(b2[0].region_name, 'Unassigned');

    const [dupBranchDiff] = await pool.query(
      `SELECT entity_kind, legacy_key, difference FROM sn_legacy.migration_diff
        WHERE entity_kind = 'BRANCH_CONFLICT' AND legacy_key = 'B003'`
    );
    assert.equal(dupBranchDiff.length, 1);
    assert.equal(dupBranchDiff[0].difference, 'DUPLICATE_NAME');

    // Settings overwritten from legacy + single audit_log row with penalty_job_start_month
    const [prods] = await pool.query(`SELECT interest_rate, max_amount FROM sn_core.loan_product WHERE code = 'BL-STD'`);
    assert.equal(Number(prods[0].interest_rate), 1.75);
    assert.equal(Number(prods[0].max_amount), 250000);
    const [auditRows] = await pool.query(
      `SELECT after_json FROM sn_core.audit_log WHERE action = 'SETTING' AND reason = 'legacy settings imported'`
    );
    assert.equal(auditRows.length, 1);
    const afterJsonStr = typeof auditRows[0].after_json === 'string'
      ? auditRows[0].after_json
      : JSON.stringify(auditRows[0].after_json);
    assert.match(afterJsonStr, /penaltyJobStartMonth/);

    // M3 assertions: roles copied, ADMIN preserved, agent roles single_branch = 1, grants respect fit
    const [roles] = await pool.query(`SELECT code, loan_type, single_branch, system_role FROM sn_core.roles`);
    const roleMap = new Map(roles.map((r) => [r.code, r]));
    assert.equal(roleMap.get('ADMIN').system_role, 1);
    assert.equal(roleMap.get('BL_FIELD_AGENT').single_branch, 1);
    assert.equal(roleMap.get('GL_GROUP_AGENT').single_branch, 1);
    assert.equal(roleMap.get('BL_BRANCH_MANAGER').single_branch, 0);

    const [agentGrants] = await pool.query(
      `SELECT p.code FROM sn_core.role_permission rp
         JOIN sn_core.roles r ON r.id = rp.role_id
         JOIN sn_core.permission p ON p.id = rp.permission_id
        WHERE r.code = 'BL_FIELD_AGENT'`
    );
    const codes = new Set(agentGrants.map((g) => g.code));
    assert.equal(codes.has('home.view'), true);
    assert.equal(codes.has('collection.record'), true);

    // Merged staff (users 1 & 2) -> 1 login with unusable password + both roles & branches
    const [mergedLogin] = await pool.query(
      `SELECT l.id, l.password_hash, l.must_reset_password, u.id AS user_id
         FROM sn_core.user_login l JOIN sn_core.users u ON u.login_id = l.id
        WHERE l.email = 'staff1@example.test'`
    );
    assert.equal(mergedLogin.length, 1);
    assert.equal(mergedLogin[0].password_hash, '!');
    assert.equal(Number(mergedLogin[0].must_reset_password), 1);

    const [mergedMap] = await pool.query(
      `SELECT DISTINCT target_id FROM sn_legacy.migration_id_map WHERE entity_kind = 'USER' AND legacy_id IN (1, 2)`
    );
    assert.equal(mergedMap.length, 1);
    assert.equal(Number(mergedMap[0].target_id), Number(mergedLogin[0].user_id));

    const [mergedRoles] = await pool.query(`SELECT COUNT(*) AS cnt FROM sn_core.user_role WHERE user_id = ?`, [mergedLogin[0].user_id]);
    assert.equal(Number(mergedRoles[0].cnt), 2);
    const [mergedBranches] = await pool.query(`SELECT COUNT(*) AS cnt FROM sn_core.user_branch WHERE user_id = ?`, [mergedLogin[0].user_id]);
    assert.equal(Number(mergedBranches[0].cnt), 2);

    // Conflicting phones with same email (users 4 & 5) NOT merged and listed
    const [usrConflicts] = await pool.query(
      `SELECT legacy_key, difference FROM sn_legacy.migration_diff
        WHERE entity_kind = 'USER_IDENTITY_CONFLICT' AND status = 'OPEN'`
    );
    assert.equal(usrConflicts.length, 1);
    assert.equal(usrConflicts[0].difference, 'AMBIGUOUS_MERGE');

    // M4 assertions: 1 clean customer migrated, 5 skipped and listed (duplicate phone, missing Aadhaar,
    // no application, duplicate PAN, malformed Aadhaar)
    const [custs] = await pool.query(
      `SELECT c.customer_number, c.phone, c.aadhaar_number, c.migrated_from, b.code AS branch_code, s.code AS state_code
         FROM sn_business.customer c
         JOIN sn_core.branch b ON b.id = c.branch_id
         LEFT JOIN sn_core.state s ON s.id = c.state_id
        WHERE c.migrated_from IS NOT NULL`
    );
    assert.equal(custs.length, 1);
    assert.equal(custs[0].migrated_from, '1');
    assert.equal(custs[0].branch_code, 'B001');
    assert.equal(custs[0].state_code, 'S01');
    assert.equal(custs[0].phone, '9876500001');

    const [custDiffs] = await pool.query(
      `SELECT legacy_key, difference FROM sn_legacy.migration_diff
        WHERE entity_kind IN ('CUSTOMER_HYGIENE', 'CUSTOMER_CONFLICT')
        ORDER BY legacy_key`
    );
    assert.equal(custDiffs.length, 5);
    const custDiffMap = new Map(custDiffs.map((d) => [d.legacy_key, d.difference]));
    assert.equal(custDiffMap.get('CUST-2'), 'DUPLICATE_PHONE');
    assert.equal(custDiffMap.get('CUST-3'), 'INVALID_OR_MISSING_AADHAAR');
    assert.equal(custDiffMap.get('CUST-4'), 'MISSING_BRANCH');
    assert.equal(custDiffMap.get('CUST-5'), 'DUPLICATE_PAN');
    assert.equal(custDiffMap.get('CUST-6'), 'INVALID_OR_MISSING_AADHAAR');

    // Staff with no e-mail and no phone (USR-6) still gets one login, keyed by the legacy staff id
    const [noKeyStaff] = await pool.query(`SELECT id, active FROM sn_core.users WHERE employee_code = '10006'`);
    assert.equal(noKeyStaff.length, 1);

    // Idempotent second run of 03-masters produces no duplicates and no extra audit row
    execFileSync(process.execPath, [migrateJs, '--step', '03-masters', '--mode', 'full'], { encoding: 'utf8' });
    const [auditAfter] = await pool.query(
      `SELECT COUNT(*) AS cnt FROM sn_core.audit_log WHERE action = 'SETTING' AND reason = 'legacy settings imported'`
    );
    assert.equal(Number(auditAfter[0].cnt), 1);
    const [custCountAfter] = await pool.query(`SELECT COUNT(*) AS cnt FROM sn_business.customer WHERE migrated_from IS NOT NULL`);
    assert.equal(Number(custCountAfter[0].cnt), 1);

    // M5: Compare with saved decision, restore again -> decision survives and diff is RESOLVED
    const outCmp1 = execFileSync(process.execPath, [migrateJs, '--step', '05-compare', '--mode', 'full'], { encoding: 'utf8' });
    assert.match(outCmp1, /05-compare: PASS/);
    assert.match(outCmp1, /"businessLoansSkipped":/);
    // Rule 22: a lone 05-compare still reports the open 03-masters lines; it never prints "clean" over them
    assert.match(outCmp1, /Open diffs: [1-9]\d*/);
    assert.doesNotMatch(outCmp1, /Migration clean/);

    // §8.5: a decision recorded after 03-masters ran closes that line on the next 05-compare
    execFileSync(process.execPath, [
      decideJs,
      '--loan-type', 'CORE',
      '--entity-kind', 'BRANCH_CONFLICT',
      '--legacy-key', 'B003',
      '--figure', 'name',
      '--source', 'LEGACY',
      '--reason', 'duplicate branch name accepted by owner'
    ], { encoding: 'utf8' });
    const outCmpDecided = execFileSync(process.execPath, [migrateJs, '--step', '05-compare', '--mode', 'full'], { encoding: 'utf8' });
    assert.match(outCmpDecided, /"earlierDiffsResolvedByDecision":[1-9]/);
    const [stillOpen] = await pool.query(
      `SELECT COUNT(*) AS cnt FROM sn_legacy.migration_diff
        WHERE entity_kind = 'BRANCH_CONFLICT' AND legacy_key = 'B003' AND status = 'OPEN'`
    );
    assert.equal(Number(stillOpen[0].cnt), 0);

    execFileSync(process.execPath, [
      decideJs,
      '--loan-type', 'CORE',
      '--entity-kind', 'BRANCH',
      '--legacy-key', 'B003',
      '--figure', 'present',
      '--source', 'LEGACY',
      '--reason', 'duplicate branch name accepted by owner'
    ], { encoding: 'utf8' });

    const outRestore2 = execFileSync(process.execPath, [migrateJs, '--step', '01-restore', '--mode', 'full', '--dump', dumpPath], { encoding: 'utf8' });
    assert.match(outRestore2, /"restoredDecisions":2/);

    const outCmp2 = execFileSync(process.execPath, [migrateJs, '--step', '05-compare', '--mode', 'full'], { encoding: 'utf8' });
    assert.match(outCmp2, /"resolvedDiffsInCompare":1/);

    // Rule 8 / R2: 03-masters again after a fresh restore (migration_id_map is empty) adds no login and
    // does not switch a deactivated user back on
    await pool.query(`UPDATE sn_core.users SET active = 0 WHERE employee_code = '10006'`);
    const [[loginsBefore]] = await pool.query(`SELECT COUNT(*) AS cnt FROM sn_core.user_login`);
    const outMasters3 = execFileSync(process.execPath, [migrateJs, '--step', '03-masters', '--mode', 'full'], { encoding: 'utf8' });
    assert.match(outMasters3, /03-masters: PASS/);
    const [[loginsAfter]] = await pool.query(`SELECT COUNT(*) AS cnt FROM sn_core.user_login`);
    assert.equal(Number(loginsAfter.cnt), Number(loginsBefore.cnt));
    const [noKeyAfter] = await pool.query(`SELECT active FROM sn_core.users WHERE employee_code = '10006'`);
    assert.equal(noKeyAfter.length, 1);
    assert.equal(Number(noKeyAfter[0].active), 0);

    // Part B: 04-loans-replay (real Java migration profile runner) + 05-compare loan-by-loan + idempotency
    const outReplay1 = execFileSync(process.execPath, [migrateJs, '--step', '04-loans-replay', '--mode', 'full'], { encoding: 'utf8' });
    assert.match(outReplay1, /04-loans-replay: PASS/);
    assert.match(outReplay1, /"loansMigrated":3/);
    assert.match(outReplay1, /"loansClosed":1/);
    assert.match(outReplay1, /"loansQuarantined":/);

    const outCmpPartB = execFileSync(process.execPath, [migrateJs, '--step', '05-compare', '--mode', 'full'], { encoding: 'utf8' });
    assert.match(outCmpPartB, /05-compare: PASS/);
    assert.match(outCmpPartB, /"businessLoansChecked":4/);
    assert.match(outCmpPartB, /"businessLoansReconciled":3/);
    assert.match(outCmpPartB, /"businessLoanDiffs":0/);
    assert.match(outCmpPartB, /"journalBalanced":true/);

    // Second run of 04-loans-replay creates no duplicates
    const outReplay2 = execFileSync(process.execPath, [migrateJs, '--step', '04-loans-replay', '--mode', 'full'], { encoding: 'utf8' });
    assert.match(outReplay2, /04-loans-replay: PASS/);
    assert.match(outReplay2, /"loansMigrated":0/);
    assert.match(outReplay2, /"loansSkippedExisting":3/);

    // Check M7: Search stdout, all 4 staging tables, and decisions.json for fixture PII tokens
    const allStdout = [outRestore, outPreflight, outMasters, outCmp1, outCmpDecided, outRestore2, outCmp2, outMasters3, outReplay1, outCmpPartB, outReplay2].join('\n');
    assertNoPiiLeak(allStdout, 'CLI stdout');

    for (const tbl of ['migration_run', 'migration_diff', 'migration_decision', 'migration_id_map']) {
      const [rows] = await pool.query(`SELECT * FROM sn_legacy.${tbl}`);
      assertNoPiiLeak(JSON.stringify(rows), `sn_legacy.${tbl}`);
    }
    if (fs.existsSync(decFile)) {
      assertNoPiiLeak(fs.readFileSync(decFile, 'utf8'), 'work/decisions.json');
    }
  } finally {
    if (fs.existsSync(decFile)) fs.unlinkSync(decFile);
    await pool.end();
  }
});
