const fs = require('node:fs');
const os = require('node:os');
const http = require('node:http');
const test = require('node:test');
const assert = require('node:assert/strict');
const path = require('node:path');
const { execFile, execFileSync } = require('node:child_process');
const { promisify } = require('node:util');
const execFileAsync = promisify(execFile);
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
  'WXYZA5678B',
  // T-14 group fixture synthetic tokens (N6)
  'MemberOne',
  'BadAadhaar',
  'DupAadhaar',
  'NoCentre',
  'DoubleActive',
  'GroupAppliedSyn',
  'GroupRejectedSyn',
  'GroupMonthlyActiveSyn',
  'GroupMonthlyClosedSyn',
  'GroupBadOneTimeSyn',
  'RejectedGroupSyn',
  'Syn group call ok',
  'OverSizeOne',
  'OverSizeTwo',
  'BadPhone',
  'SkippedCentre',
  'NomineeOne',
  'NomineeTwo',
  'NomineeSkipped',
  'NomineeDupMember',
  'Syn Father',
  'Syn Mother',
  'Syn Spouse',
  '777700001111',
  '777700004444',
  '777700005555',
  '777700006666',
  '777700007777',
  '777799990001',
  '777799990002',
  '777799990003',
  '777799990004',
  '9876600001',
  '9876600002',
  '9876600003',
  '9876600004',
  '9876600005',
  '9876600006',
  '9876600007',
  '9876610001',
  '9876610002',
  '9876610003',
  '9876610004',
  'FGHIJ5678K',
  'FUNDAY',
  'mystery'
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

test('N1-N3, N6: T-14 group masters copy, extended fields, nominee relations, size requests, idempotency, and PII isolation', { skip: !hasLiveDb }, async () => {
  const decFile = path.join(MIGRATION_ROOT, 'work', 'decisions.json');
  if (fs.existsSync(decFile)) fs.unlinkSync(decFile);
  const cfg = validateGuardrails(parseCliArgs(['--mode', 'full']), process.env);
  const dumpPath = path.join(MIGRATION_ROOT, 'testdata', 'sample_legacy.sql');
  const migrateJs = path.join(MIGRATION_ROOT, 'migrate.js');

  const pool = createPool(cfg);
  try {
    const outRestore = execFileSync(process.execPath, [migrateJs, '--step', '01-restore', '--mode', 'full', '--dump', dumpPath], { encoding: 'utf8' });
    assert.match(outRestore, /01-restore: PASS/);

    const outMasters = execFileSync(process.execPath, [migrateJs, '--step', '03-masters', '--mode', 'full'], { encoding: 'utf8' });
    assert.match(outMasters, /03-masters: PASS/);

    const outGroup1 = execFileSync(process.execPath, [migrateJs, '--step', '03b-group-masters', '--mode', 'full'], { encoding: 'utf8' });
    assert.match(outGroup1, /03b-group-masters: PASS/);

    // Rule 4: GL-STD product, range and penalty overwritten from legacy group settings; exactly one audit row.
    const [glProd] = await pool.query(
      `SELECT id, interest_rate, max_amount, processing_fee_percent FROM sn_core.loan_product WHERE code = 'GL-STD'`
    );
    assert.equal(glProd.length, 1);
    assert.equal(Number(glProd[0].interest_rate), 2);
    assert.equal(Number(glProd[0].max_amount), 50000);
    assert.equal(Number(glProd[0].processing_fee_percent), 2);
    const [glRanges] = await pool.query(
      `SELECT min_amount, max_amount FROM sn_core.loan_product_range WHERE product_id = ? ORDER BY sort_order`, [glProd[0].id]
    );
    assert.equal(glRanges.length, 1);
    assert.equal(Number(glRanges[0].min_amount), 1);
    assert.equal(Number(glRanges[0].max_amount), 50000);
    const [glPenalty] = await pool.query(`SELECT amount FROM sn_core.penalty_rule WHERE product_id = ?`, [glProd[0].id]);
    assert.equal(glPenalty.length, 1);
    assert.equal(Number(glPenalty[0].amount), 50);
    const countGlAudit = async () => Number((await pool.query(
      `SELECT COUNT(*) AS cnt FROM sn_core.audit_log WHERE action = 'SETTING' AND table_name = 'loan_product' AND after_json LIKE '%GL-STD%'`
    ))[0][0].cnt);
    assert.equal(await countGlAudit(), 1);

    // Rule 6: one open centre_agent row for C001 from the centre's creation date, agent = mapped legacy user 10002.
    const [agentUser] = await pool.query(
      `SELECT target_id FROM sn_legacy.migration_id_map WHERE entity_kind = 'USER' AND (legacy_code = '10002' OR legacy_id = 10002) LIMIT 1`
    );
    assert.equal(agentUser.length, 1);
    const [c1Agents] = await pool.query(
      `SELECT ca.agent_user_id, ca.start_date, ca.end_date FROM sn_group.centre_agent ca
         JOIN sn_group.centre c ON c.id = ca.centre_id WHERE c.centre_number = 'C001'`
    );
    assert.equal(c1Agents.length, 1);
    assert.equal(Number(c1Agents[0].agent_user_id), Number(agentUser[0].target_id));
    assert.equal(String(c1Agents[0].start_date).slice(0, 10), '2026-01-01');
    assert.equal(c1Agents[0].end_date, null);

    // N1: Centres (C001 copied, C002 NULL size + NULL status defaulted + no agent, C003 bad day skipped, C004 unknown status + over size)
    const [centres] = await pool.query(`SELECT centre_number, meeting_day, status, max_members FROM sn_group.centre ORDER BY centre_number`);
    assert.equal(centres.length, 3);
    assert.equal(centres[0].centre_number, 'C001');
    assert.equal(centres[0].meeting_day, 'MON');
    assert.equal(centres[0].status, 'ACTIVE');
    assert.equal(Number(centres[0].max_members), 10);
    assert.equal(centres[1].centre_number, 'C002');
    assert.equal(centres[1].meeting_day, 'WED');
    assert.equal(centres[1].status, 'ACTIVE');
    assert.equal(Number(centres[1].max_members), 10);
    assert.equal(centres[2].centre_number, 'C004');
    assert.equal(centres[2].status, 'ACTIVE');
    assert.equal(Number(centres[2].max_members), 1);

    const [badDayDiff] = await pool.query(
      `SELECT legacy_value, difference FROM sn_legacy.migration_diff
        WHERE entity_kind = 'CENTRE_BAD_MEETING_DAY' AND legacy_key = 'CTR-3'`
    );
    assert.equal(badDayDiff.length, 1);
    assert.equal(badDayDiff[0].legacy_value, 'INVALID');

    const [noAgentDiff] = await pool.query(
      `SELECT difference FROM sn_legacy.migration_diff
        WHERE entity_kind = 'CENTRE_NO_AGENT' AND legacy_key = 'CTR-2'`
    );
    assert.equal(noAgentDiff.length, 1);

    const [defaultSizeDiff] = await pool.query(
      `SELECT difference FROM sn_legacy.migration_diff
        WHERE entity_kind = 'CENTRE_SIZE_DEFAULTED' AND legacy_key = 'CTR-2'`
    );
    assert.equal(defaultSizeDiff.length, 1);

    const [defaultStatusDiff] = await pool.query(
      `SELECT difference FROM sn_legacy.migration_diff
        WHERE entity_kind = 'CENTRE_STATUS_DEFAULTED' AND legacy_key = 'CTR-2'`
    );
    assert.equal(defaultStatusDiff.length, 1);

    const [unknownStatusDiff] = await pool.query(
      `SELECT legacy_value, difference FROM sn_legacy.migration_diff
        WHERE entity_kind = 'CENTRE_STATUS_UNKNOWN' AND legacy_key = 'CTR-4'`
    );
    assert.equal(unknownStatusDiff.length, 1);
    assert.equal(unknownStatusDiff[0].legacy_value, 'INVALID');

    const [noLeaderDiff] = await pool.query(
      `SELECT legacy_key FROM sn_legacy.migration_diff
        WHERE entity_kind = 'CENTRE_NO_LEADER' ORDER BY legacy_key`
    );
    assert.deepEqual(noLeaderDiff.map((r) => r.legacy_key), ['CTR-2', 'CTR-4']);

    const [overSizeDiff] = await pool.query(
      `SELECT legacy_key, legacy_value, new_value FROM sn_legacy.migration_diff
        WHERE entity_kind = 'CENTRE_OVER_SIZE'`
    );
    assert.equal(overSizeDiff.length, 1);
    assert.equal(overSizeDiff[0].legacy_key, 'CTR-4');
    assert.equal(overSizeDiff[0].legacy_value, '2');
    assert.equal(overSizeDiff[0].new_value, '1');

    // N2: Members (M001 full extended fields incl. husband_name -> spouse_name, dob -> date_of_birth,
    // subcaste -> sub_caste, years_in_present_location -> years_at_address, CAST(monthly_income) HALF_UP)
    const [m1Rows] = await pool.query(
      `SELECT aadhaar_number, pan_number, phone, father_name, mother_name, spouse_name,
              date_of_birth, religion, category, sub_caste, house_type, permanent_pincode,
              years_at_address, monthly_income, occupation_details, needs_review
         FROM sn_group.member WHERE member_number = 'M001'`
    );
    assert.equal(m1Rows.length, 1);
    assert.equal(m1Rows[0].aadhaar_number, '777700001111');
    assert.equal(m1Rows[0].pan_number, 'FGHIJ5678K');
    assert.equal(m1Rows[0].phone, '9876600001');
    assert.equal(m1Rows[0].father_name, 'Syn Father');
    assert.equal(m1Rows[0].spouse_name, 'Syn Spouse');
    assert.equal(String(m1Rows[0].date_of_birth).slice(0, 10), '1991-01-10');
    assert.equal(m1Rows[0].religion, 'REL_SYN');
    assert.equal(m1Rows[0].sub_caste, 'SUB_SYN');
    assert.equal(m1Rows[0].permanent_pincode, '560012');
    assert.equal(Number(m1Rows[0].years_at_address), 5);
    assert.equal(String(m1Rows[0].monthly_income), '15000.13');
    assert.equal(Number(m1Rows[0].needs_review), 0);

    const [m2Rows] = await pool.query(
      `SELECT aadhaar_number, needs_review FROM sn_group.member WHERE member_number = 'M002'`
    );
    assert.equal(m2Rows.length, 1);
    assert.equal(m2Rows[0].aadhaar_number, null);
    assert.equal(Number(m2Rows[0].needs_review), 1);

    // Rule 7: invalid phone -> NULL + needs_review = 1, listed as INVALID_PHONE (M008)
    const [m8Rows] = await pool.query(
      `SELECT phone, aadhaar_number, needs_review FROM sn_group.member WHERE member_number = 'M008'`
    );
    assert.equal(m8Rows.length, 1);
    assert.equal(m8Rows[0].phone, null);
    assert.equal(m8Rows[0].aadhaar_number, '777700008888');
    assert.equal(Number(m8Rows[0].needs_review), 1);
    const [badPhoneDiff] = await pool.query(
      `SELECT difference FROM sn_legacy.migration_diff
        WHERE entity_kind = 'MEMBER_IDENTITY_REVIEW' AND legacy_key = 'MEM-8' AND figure = 'phone_no'`
    );
    assert.equal(badPhoneDiff.length, 1);
    assert.equal(badPhoneDiff[0].difference, 'INVALID_PHONE');

    const [dupMemberDiff] = await pool.query(
      `SELECT difference FROM sn_legacy.migration_diff
        WHERE entity_kind = 'MEMBER_DUPLICATE_AADHAAR' AND legacy_key = 'MEM-3'`
    );
    assert.equal(dupMemberDiff.length, 1);
    assert.equal(dupMemberDiff[0].difference, 'DUPLICATE_AADHAAR');

    const [noCtrDiff] = await pool.query(
      `SELECT difference FROM sn_legacy.migration_diff
        WHERE entity_kind = 'MEMBER_NO_CENTRE' AND legacy_key = 'MEM-4'`
    );
    assert.equal(noCtrDiff.length, 1);
    assert.equal(noCtrDiff[0].difference, 'MISSING_CENTRE');

    // §10: a member whose only centre was skipped (M009 -> C003) is told apart as CENTRE_SKIPPED
    const [skipCtrDiff] = await pool.query(
      `SELECT difference FROM sn_legacy.migration_diff
        WHERE entity_kind = 'MEMBER_NO_CENTRE' AND legacy_key = 'MEM-9'`
    );
    assert.equal(skipCtrDiff.length, 1);
    assert.equal(skipCtrDiff[0].difference, 'CENTRE_SKIPPED');
    const [m9Rows] = await pool.query(`SELECT id FROM sn_group.member WHERE member_number = 'M009'`);
    assert.equal(m9Rows.length, 0);

    // Nominees: 3-part name joined, SPOUSE mapped, Uncle -> OTHER + relation_other, skipped member + second nominee listed
    const [n1] = await pool.query(`SELECT name, relation, relation_other FROM sn_group.nominee WHERE migrated_from = '1'`);
    assert.equal(n1.length, 1);
    assert.equal(n1[0].name, 'Synthetic Kumar NomineeOne');
    assert.equal(n1[0].relation, 'SPOUSE');
    assert.equal(n1[0].relation_other, null);

    const [n2] = await pool.query(`SELECT relation, relation_other FROM sn_group.nominee WHERE migrated_from = '2'`);
    assert.equal(n2.length, 1);
    assert.equal(n2[0].relation, 'OTHER');
    assert.equal(n2[0].relation_other, 'Uncle');

    const [nomSkipDiff] = await pool.query(
      `SELECT difference FROM sn_legacy.migration_diff WHERE entity_kind = 'NOMINEE_SKIPPED' AND legacy_key = 'NOM-3'`
    );
    assert.equal(nomSkipDiff.length, 1);
    assert.equal(nomSkipDiff[0].difference, 'MEMBER_SKIPPED');

    const [nomDupDiff] = await pool.query(
      `SELECT difference FROM sn_legacy.migration_diff WHERE entity_kind = 'NOMINEE_SKIPPED' AND legacy_key = 'NOM-4'`
    );
    assert.equal(nomDupDiff.length, 1);
    assert.equal(nomDupDiff[0].difference, 'MEMBER_HAS_NOMINEE');

    // N3: is_leader decoded cleanly for M001; Double-active member (M005) listed and NO active centre_member row copied
    const [m1Cm] = await pool.query(
      `SELECT cm.is_leader FROM sn_group.centre_member cm JOIN sn_group.member m ON m.id = cm.member_id WHERE m.member_number = 'M001'`
    );
    assert.equal(m1Cm.length, 1);
    assert.equal(Number(m1Cm[0].is_leader), 1);

    const [m5Active] = await pool.query(
      `SELECT COUNT(*) AS cnt FROM sn_group.centre_member cm
         JOIN sn_group.member m ON m.id = cm.member_id
        WHERE m.member_number = 'M005' AND cm.left_on IS NULL`
    );
    assert.equal(Number(m5Active[0].cnt), 0);

    const [doubleDiff] = await pool.query(
      `SELECT difference FROM sn_legacy.migration_diff
        WHERE entity_kind = 'MEMBER_DOUBLE_ACTIVE_CENTRE' AND legacy_key = 'MEM-5'`
    );
    assert.equal(doubleDiff.length, 1);

    // M002 has NULL updated_at -> falls back to centre C001 created_at (2026-01-01), never guessed fallback
    const [m2Cm] = await pool.query(
      `SELECT cm.joined_on FROM sn_group.centre_member cm JOIN sn_group.member m ON m.id = cm.member_id WHERE m.member_number = 'M002'`
    );
    assert.equal(m2Cm.length, 1);
    assert.equal(String(m2Cm[0].joined_on).slice(0, 10), '2026-01-01');

    // Skipped centre membership (C003) listed
    const [cmSkipDiff] = await pool.query(
      `SELECT difference FROM sn_legacy.migration_diff WHERE entity_kind = 'CENTRE_MEMBER_SKIPPED' AND legacy_key = 'CM-6'`
    );
    assert.equal(cmSkipDiff.length, 1);
    assert.equal(cmSkipDiff[0].difference, 'CENTRE_SKIPPED');

    // Size requests: CSR-1 copied (requested_size=15), CSR-2 non-numeric skipped, CSR-3 unmapped user listed,
    // CSR-4 against NULL center_size C002 uses defaulted effective size 10
    const [csrRows] = await pool.query(
      `SELECT current_size, requested_size, status, migrated_from FROM sn_group.centre_size_request ORDER BY id`
    );
    assert.equal(csrRows.length, 3);
    assert.equal(csrRows[0].migrated_from, '1');
    assert.equal(Number(csrRows[0].current_size), 10);
    assert.equal(Number(csrRows[0].requested_size), 15);
    assert.equal(csrRows[0].status, 'APPROVED');
    assert.equal(csrRows[2].migrated_from, '4');
    assert.equal(Number(csrRows[2].current_size), 10);
    assert.equal(Number(csrRows[2].requested_size), 12);

    const [nonNumDiff] = await pool.query(
      `SELECT difference FROM sn_legacy.migration_diff WHERE entity_kind = 'SIZE_REQ_INVALID' AND legacy_key = 'CSR-2'`
    );
    assert.equal(nonNumDiff.length, 1);
    assert.equal(nonNumDiff[0].difference, 'NON_NUMERIC_SIZE');

    const [unmappedUserDiff] = await pool.query(
      `SELECT difference FROM sn_legacy.migration_diff WHERE entity_kind = 'USER_UNMAPPED_FALLBACK' AND legacy_key = 'CSR-3'`
    );
    assert.equal(unmappedUserDiff.length, 1);

    // Idempotent second run: identical row counts across all 6 sn_group tables AND identical migration_diff set
    const countTable = async (tbl) => Number((await pool.query(`SELECT COUNT(*) AS cnt FROM sn_group.${tbl}`))[0][0].cnt);
    const loadDiffSet = async (runMatch) => {
      const [r] = await pool.query(
        `SELECT d.loan_type, d.entity_kind, d.legacy_key, d.figure, d.difference
           FROM sn_legacy.migration_diff d
           JOIN sn_legacy.migration_run r ON r.id = d.run_id
          WHERE r.step_name = '03b-group-masters' AND r.id = (
            SELECT id FROM sn_legacy.migration_run WHERE step_name = '03b-group-masters' ORDER BY id ${runMatch} LIMIT 1
          )
          ORDER BY d.entity_kind, d.legacy_key, d.figure`
      );
      return r.map((x) => `${x.loan_type}|${x.entity_kind}|${x.legacy_key}|${x.figure}|${x.difference}`);
    };
    const beforeCounts = {
      centre: await countTable('centre'),
      centre_agent: await countTable('centre_agent'),
      member: await countTable('member'),
      nominee: await countTable('nominee'),
      centre_member: await countTable('centre_member'),
      centre_size_request: await countTable('centre_size_request')
    };
    const diffsRun1 = await loadDiffSet('DESC');
    const outGroup2 = execFileSync(process.execPath, [migrateJs, '--step', '03b-group-masters', '--mode', 'full'], { encoding: 'utf8' });
    assert.match(outGroup2, /03b-group-masters: PASS/);
    const afterCounts = {
      centre: await countTable('centre'),
      centre_agent: await countTable('centre_agent'),
      member: await countTable('member'),
      nominee: await countTable('nominee'),
      centre_member: await countTable('centre_member'),
      centre_size_request: await countTable('centre_size_request')
    };
    assert.deepEqual(afterCounts, beforeCounts);
    const diffsRun2 = await loadDiffSet('DESC');
    assert.deepEqual(diffsRun2, diffsRun1);
    assert.equal(await countGlAudit(), 1);

    // N4: Group loan applications, 04b-group-loans-replay, and 05-compare (--loan-type group)
    const outPreflightGroup = execFileSync(process.execPath, [migrateJs, '--step', '02-preflight', '--loan-type', 'group', '--mode', 'full'], { encoding: 'utf8' });
    assert.match(outPreflightGroup, /02-preflight: PASS/);
    assert.match(outPreflightGroup, /"groupLoansMissingBasis":1/);

    const outGroupReplay1 = execFileSync(process.execPath, [migrateJs, '--step', '04b-group-loans-replay', '--loan-type', 'group', '--mode', 'full'], { encoding: 'utf8' });
    assert.match(outGroupReplay1, /04b-group-loans-replay: PASS/);
    assert.match(outGroupReplay1, /"loansMigrated":2/);
    assert.match(outGroupReplay1, /"loansClosed":1/);
    assert.match(outGroupReplay1, /"loansQuarantined":1/);

    const [ml1] = await pool.query(
      `SELECT status, current_stage FROM sn_group.member_loan_application WHERE application_number = 'ML-SYN-001'`
    );
    assert.equal(ml1.length, 1);
    assert.equal(ml1[0].status, 'IN_PROGRESS');
    assert.equal(ml1[0].current_stage, null);

    const [stageNotSetDiff] = await pool.query(
      `SELECT difference FROM sn_legacy.migration_diff WHERE legacy_key = 'ML-1' AND difference = 'STAGE_NOT_SET'`
    );
    assert.equal(stageNotSetDiff.length, 1);

    const [ml2] = await pool.query(
      `SELECT status FROM sn_group.member_loan_application WHERE application_number = 'ML-SYN-002'`
    );
    assert.equal(ml2.length, 1);
    assert.equal(ml2[0].status, 'REJECTED');

    const [ml3Loan] = await pool.query(
      `SELECT status, cached_outstanding FROM sn_group.loan_account WHERE migrated_from = '3'`
    );
    assert.equal(ml3Loan.length, 1);
    assert.equal(ml3Loan[0].status, 'ACTIVE');
    // 10600 receivable - 500 receipt - 200 receiptless loan_collection (T-14 §10, GCOL-1)
    assert.equal(String(ml3Loan[0].cached_outstanding), '9900.00');
    const [gcolReceipt] = await pool.query(
      `SELECT amount FROM sn_group.loan_receipt WHERE migrated_from = 'GCOL-1' AND status = 'POSTED'`
    );
    assert.equal(gcolReceipt.length, 1);
    assert.equal(String(gcolReceipt[0].amount), '200.00');

    const [ml4Loan] = await pool.query(
      `SELECT status, cached_outstanding FROM sn_group.loan_account WHERE migrated_from = '4'`
    );
    assert.equal(ml4Loan.length, 1);
    assert.equal(ml4Loan[0].status, 'CLOSED');
    assert.equal(String(ml4Loan[0].cached_outstanding), '0.00');

    const [ml5Loan] = await pool.query(
      `SELECT id FROM sn_group.loan_account WHERE migrated_from = '5'`
    );
    assert.equal(ml5Loan.length, 0);

    const outGroupCompare = execFileSync(process.execPath, [migrateJs, '--step', '05-compare', '--loan-type', 'group', '--mode', 'full'], { encoding: 'utf8' });
    assert.match(outGroupCompare, /05-compare: PASS/);
    assert.match(outGroupCompare, /"groupMembershipsMigrated":5/);
    assert.match(outGroupCompare, /"groupSizeRequestsMigrated":3/);
    assert.match(outGroupCompare, /"groupAppsByStatusMigrated":\{"IN_PROGRESS":1,"APPROVED":0,"REJECTED":1,"DISBURSED":2\}/);
    assert.match(outGroupCompare, /"groupLoansMigrated":2/);
    assert.match(outGroupCompare, /"groupLoansReconciled":2/);
    assert.match(outGroupCompare, /"groupLoanDiffs":0/);
    assert.match(outGroupCompare, /"groupReceiptsMigrated":3/);
    assert.match(outGroupCompare, /"groupPenaltiesMigrated":0/);
    assert.match(outGroupCompare, /"groupForeclosuresMigrated":0/);
    assert.match(outGroupCompare, /"groupTeleVerifMigrated":1/);
    assert.match(outGroupCompare, /"groupProcessingFeeReceivedMigrated":200/);
    assert.match(outGroupCompare, /"groupDisbursementsMigrated":2/);
    assert.match(outGroupCompare, /"groupSumLegacyOutstanding":9900/);
    assert.match(outGroupCompare, /"groupSumOutstanding":9900/);
    assert.match(outGroupCompare, /"groupJournalBalanced":true/);

    // Idempotent second run of 04b-group-loans-replay adds 0 rows
    const outGroupReplay2 = execFileSync(process.execPath, [migrateJs, '--step', '04b-group-loans-replay', '--loan-type', 'group', '--mode', 'full'], { encoding: 'utf8' });
    assert.match(outGroupReplay2, /"loansMigrated":0/);
    assert.match(outGroupReplay2, /"loansSkippedExisting":2/);

    // SMALL #1 / N5 fallback: after 01-restore empties migration_id_map, 03b-group-masters still resolves
    // branches by code against sn_core.branch without failing MISSING_BRANCH.
    execFileSync(process.execPath, [migrateJs, '--step', '01-restore', '--mode', 'full', '--dump', dumpPath], { encoding: 'utf8' });
    const outGroupFallback = execFileSync(process.execPath, [migrateJs, '--step', '03b-group-masters', '--mode', 'full'], { encoding: 'utf8' });
    assert.match(outGroupFallback, /03b-group-masters: PASS/);
    const [missingBranchAfter] = await pool.query(
      `SELECT COUNT(*) AS cnt FROM sn_legacy.migration_diff d
         JOIN sn_legacy.migration_run r ON r.id = d.run_id
        WHERE r.id = (SELECT MAX(id) FROM sn_legacy.migration_run WHERE step_name = '03b-group-masters')
          AND d.entity_kind = 'CENTRE_MISSING_BRANCH'`
    );
    assert.equal(Number(missingBranchAfter[0].cnt), 0);

    // N6: No PII leaked in stdout or staging tables
    assertNoPiiLeak([outRestore, outMasters, outGroup1, outGroup2, outPreflightGroup, outGroupReplay1, outGroupCompare, outGroupReplay2].join('\n'), 'T-14 CLI stdout');
    for (const tbl of ['migration_run', 'migration_diff', 'migration_decision', 'migration_id_map']) {
      const [rows] = await pool.query(`SELECT * FROM sn_legacy.${tbl}`);
      assertNoPiiLeak(JSON.stringify(rows), `sn_legacy.${tbl}`);
    }
  } finally {
    if (fs.existsSync(decFile)) fs.unlinkSync(decFile);
    await pool.end();
  }
});

test('T-29 (06-files + 05-compare): copies files via Java runner, reconciles counts/bytes, checks idempotency, and never leaks URLs', { skip: !hasLiveDb }, async () => {
  const cfg = validateGuardrails(parseCliArgs(['--mode', 'full']), process.env);
  const dumpPath = path.join(MIGRATION_ROOT, 'testdata', 'sample_legacy.sql');
  const migrateJs = path.join(MIGRATION_ROOT, 'migrate.js');
  const tmpStoreDir = fs.mkdtempSync(path.join(os.tmpdir(), 'sn-t29-store-'));
  const sampleJpg = Buffer.from([0xff, 0xd8, 0xff, 0xe0, 0x00, 0x10, 0x4a, 0x46, 0x49, 0x46, 0x00, 0x01, 0x01, 0x00, 0x00, 0x01, 0x00]);
  const samplePdf = Buffer.from('%PDF-1.4\n1 0 obj\n<<>>\nendobj\n');
  const samplePng = Buffer.from([0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a, 0x00, 0x00, 0x00, 0x0d, 0x49, 0x48, 0x44, 0x52, 0x00]);
  const badHtml = Buffer.from('<html>not-an-image</html>');

  const urlToken = 'secret-node-9911';
  const origNameToken = 'secret_orig_9922';

  const server = http.createServer((req, res) => {
    const reqPath = req.url || '';
    let body = null;
    let status = 200;
    if (reqPath.endsWith(`/${origNameToken}.jpg`) || reqPath.endsWith('/ok.jpg')) body = sampleJpg;
    else if (reqPath.endsWith('/ok.pdf')) body = samplePdf;
    else if (reqPath.endsWith('/ok.png')) body = samplePng;
    else if (reqPath.endsWith('/bad.jpg')) body = badHtml;
    else status = 404;
    res.statusCode = status;
    if (body) res.setHeader('Content-Length', String(body.length));
    if (req.method === 'HEAD' || !body) res.end();
    else res.end(body);
  });

  await new Promise((resolve) => server.listen(0, '127.0.0.1', resolve));
  const { port } = server.address();
  const baseUrl = `http://127.0.0.1:${port}/${urlToken}`;

  const pool = createPool(cfg);
  const childEnv = {
    ...process.env,
    APP_MIGRATION_FILES_ALLOW_LOOPBACK_HTTP: 'true',
    FILE_STORE_DIR: tmpStoreDir
  };
  try {
    execFileSync(process.execPath, [migrateJs, '--step', '01-restore', '--mode', 'full', '--dump', dumpPath], { encoding: 'utf8', env: childEnv });
    execFileSync(process.execPath, [migrateJs, '--step', '03-masters', '--mode', 'full'], { encoding: 'utf8', env: childEnv });
    execFileSync(process.execPath, [migrateJs, '--step', '03b-group-masters', '--mode', 'full'], { encoding: 'utf8', env: childEnv });
    execFileSync(process.execPath, [migrateJs, '--step', '04-loans-replay', '--mode', 'full'], { encoding: 'utf8', env: childEnv });
    execFileSync(process.execPath, [migrateJs, '--step', '04b-group-loans-replay', '--mode', 'full'], { encoding: 'utf8', env: childEnv });

    // Empty legacy file tables succeed cleanly without failing
    const { stdout: outEmpty } = await execFileAsync(process.execPath, [migrateJs, '--step', '06-files', '--mode', 'full'], { encoding: 'utf8', env: childEnv });
    assert.match(outEmpty, /06-files: PASS/);
    assert.match(outEmpty, /"filesCopied":0/);

    // Seed synthetic legacy file rows pointing to local HTTP server
    await pool.query(
      `INSERT INTO sn_legacy.loan_files (id, loan_application_id, file_type, file_url, file_name, uploaded_at) VALUES
        (1, 1, 'BORROWER_PHOTO', ?, ?, '2026-01-10 10:00:00'),
        (2, 1, 'AADHAR', ?, 'aadhaar_new.png', '2026-01-12 10:00:00'),
        (3, 4, 'AADHAR', ?, 'aadhaar_old.jpg', '2026-01-05 10:00:00'),
        (4, 1, 'GUARANTOR1_AADHAR', ?, 'g1.pdf', '2026-01-10 10:00:00'),
        (5, 1, 'PAN', ?, 'bad.jpg', '2026-01-10 10:00:00'),
        (6, 1, 'SIGNATURE', ?, 'missing.jpg', '2026-01-10 10:00:00')`,
      [`${baseUrl}/${origNameToken}.jpg`, `${origNameToken}.jpg`, `${baseUrl}/ok.png`, `${baseUrl}/ok.jpg`, `${baseUrl}/ok.pdf`, `${baseUrl}/bad.jpg`, `${baseUrl}/missing.jpg`]
    );
    await pool.query(
      `INSERT INTO sn_legacy.shop_verification_files (id, loan_application_id, file_type, file_url, file_name, uploaded_at)
       VALUES (1, 1, 'SHOP_FRONT_PHOTO', ?, 'shop.jpg', '2026-01-10 11:00:00')`,
      [`${baseUrl}/ok.jpg`]
    );
    await pool.query(
      `INSERT INTO sn_legacy.disbursement_files (id, loan_application_id, file_type, file_url, file_name, uploaded_at)
       VALUES (1, 1, 'DISBURSEMENT_RECEIPT', ?, 'disb.pdf', '2026-01-10 12:00:00')`,
      [`${baseUrl}/ok.pdf`]
    );
    await pool.query(
      `INSERT INTO sn_legacy.member_files (id, member_id, file_type, file_url, file_name, uploaded_at)
       VALUES (1, 'M006', 'MEMBER_PHOTO', ?, 'mem.jpg', '2026-01-10 10:00:00')`,
      [`${baseUrl}/ok.jpg`]
    );
    await pool.query(
      `INSERT INTO sn_legacy.nominee_files (id, nominee_id, file_type, file_url, file_name, uploaded_at)
       VALUES (1, 1, 'NOMINEE_AADHAR', ?, 'nom.png', '2026-01-10 10:00:00')`,
      [`${baseUrl}/ok.png`]
    );
    await pool.query(
      `INSERT INTO sn_legacy.loan_documents (id, loan_document_id, member_loan_id, document_type, document_url, verification_status, uploaded_at, verified_at)
       VALUES (1, 'LDOC-1', 'ML-SYN-003', 'MEMBER_PHOTO', ?, 'VERIFIED', '2026-01-10 10:00:00', '2026-01-11 09:00:00'),
              (2, 'LDOC-2', 'ML-SYN-003', 'MEMBER_PAN', ?, 'PENDING', '2026-01-10 10:00:00', NULL)`,
      [`${baseUrl}/ok.jpg`, `${baseUrl}/ok.pdf`]
    );

    const { stdout: outPreflight } = await execFileAsync(process.execPath, [migrateJs, '--step', '02-preflight', '--mode', 'full'], { encoding: 'utf8', env: childEnv });
    assert.match(outPreflight, /"businessLoanFilesCount":6/);
    assert.match(outPreflight, /"groupMemberFilesCount":1/);

    const { stdout: outTrial } = await execFileAsync(process.execPath, [migrateJs, '--step', '06-files', '--mode', 'trial', '--file-sample-limit', '1'], { encoding: 'utf8', env: childEnv });
    assert.match(outTrial, /06-files: PASS/);
    assert.match(outTrial, /"headChecked":/);
    assert.match(outTrial, /"headBroken":1/);

    const { stdout: outFull1 } = await execFileAsync(process.execPath, [migrateJs, '--step', '06-files', '--mode', 'full'], { encoding: 'utf8', env: childEnv });
    assert.match(outFull1, /06-files: PASS/);
    assert.match(outFull1, /"filesSkippedFailed":3/);

    const [[custFileStats]] = await pool.query(
      `SELECT COUNT(*) AS total, SUM(active = 1) AS active_cnt, SUM(active = 0 AND remove_reason = 'older legacy file') AS old_cnt FROM sn_business.customer_file`
    );
    assert.equal(Number(custFileStats.total), 3);
    assert.equal(Number(custFileStats.active_cnt), 2);
    assert.equal(Number(custFileStats.old_cnt), 1);

    const [[appFileStats]] = await pool.query(`SELECT COUNT(*) AS total FROM sn_business.application_file`);
    assert.equal(Number(appFileStats.total), 3);

    const [[memFileStats]] = await pool.query(`SELECT COUNT(*) AS total FROM sn_group.member_file`);
    assert.equal(Number(memFileStats.total), 2);

    const [[docStats]] = await pool.query(`SELECT COUNT(*) AS total FROM sn_group.loan_document WHERE verification_status = 'OK'`);
    assert.equal(Number(docStats.total), 1);

    const { stdout: outCompare } = await execFileAsync(process.execPath, [migrateJs, '--step', '05-compare', '--mode', 'full'], { encoding: 'utf8', env: childEnv });
    assert.match(outCompare, /05-compare: PASS/);
    assert.match(outCompare, /"customer_file":3/);
    assert.match(outCompare, /"application_file":3/);
    assert.match(outCompare, /"member_file":2/);
    assert.match(outCompare, /"loan_document":1/);
    assert.match(outCompare, /"totalBytesCopied":[1-9]/);

    const { stdout: outFull2 } = await execFileAsync(process.execPath, [migrateJs, '--step', '06-files', '--mode', 'full'], { encoding: 'utf8', env: childEnv });
    assert.match(outFull2, /"filesCopied":0/);
    assert.match(outFull2, /"filesSkippedExisting":9/);

    const allOut = [outPreflight, outTrial, outFull1, outCompare, outFull2].join('\n');
    assert.equal(allOut.includes(urlToken), false);
    assert.equal(allOut.includes(origNameToken), false);
    assertNoPiiLeak(allOut, 'T-29 CLI stdout');
    for (const tbl of ['migration_run', 'migration_diff']) {
      const [rows] = await pool.query(`SELECT * FROM sn_legacy.${tbl}`);
      const dump = JSON.stringify(rows);
      assert.equal(dump.includes(urlToken), false, `${tbl} leaked raw URL`);
      assert.equal(dump.includes(origNameToken), false, `${tbl} leaked raw filename`);
      assertNoPiiLeak(dump, `sn_legacy.${tbl}`);
    }
  } finally {
    server.close();
    fs.rmSync(tmpStoreDir, { recursive: true, force: true });
    await pool.end();
  }
});
