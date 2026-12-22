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
const {
  normalizeEmail,
  normalizeIndianPhone,
  normalizeAadhaar,
  normalizePan,
  normalizePincode,
  normalizeRoleCode,
  normalizeUsername,
  fitsRolePermission,
  fitsBranchWorkspace
} = require('../lib/normalize');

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
    if (fs.existsSync(decFile)) fs.unlinkSync(decFile);
    await pool.end();
  }
});

test('M8-M12: T-46 full copy of locations, roles/grants, merged staff, business customers, quarantine, and idempotency', { skip: !hasLiveDb }, async () => {
  const decFile = path.join(MIGRATION_ROOT, 'work', 'decisions.json');
  if (fs.existsSync(decFile)) fs.unlinkSync(decFile);
  const cfg = validateGuardrails(parseCliArgs(['--mode', 'full']), process.env);
  const dumpPath = path.join(MIGRATION_ROOT, 'testdata', 'sample_legacy.sql');
  const migrateJs = path.join(MIGRATION_ROOT, 'migrate.js');
  const decideJs = path.join(MIGRATION_ROOT, 'decide.js');

  // M8: Record explicit BRANCH_REGION override for B002 (region_id NULL) -> R001
  execFileSync(process.execPath, [
    decideJs,
    '--loan-type', 'CORE',
    '--entity-kind', 'BRANCH_REGION',
    '--legacy-key', 'B002',
    '--figure', 'region_code',
    '--source', 'MANUAL',
    '--value', 'R001',
    '--reason', 'Assign B002 to Test Region North'
  ], { encoding: 'utf8' });

  const out1 = execFileSync(process.execPath, [migrateJs, '--mode', 'full', '--dump', dumpPath], { encoding: 'utf8' });
  assert.match(out1, /01-restore: PASS/);
  assert.match(out1, /02-preflight: PASS/);
  assert.match(out1, /03-masters: PASS/);
  assert.match(out1, /04-loans-replay: PASS/);
  assert.match(out1, /05-compare: PASS/);

  // PII boundary check: stdout must never echo synthetic phone digits, Aadhaar digits, or guarantor/staff names
  assert.doesNotMatch(out1, /999900001111/);
  assert.doesNotMatch(out1, /9876543210/);
  assert.doesNotMatch(out1, /staff1@example\.test/);
  assert.doesNotMatch(out1, /888877776666/);

  const pool = createPool(cfg);
  try {
    // M8 check: B002 assigned to R001 per decision
    const [b2] = await pool.query(
      `SELECT r.code AS region_code FROM sn_core.branch b JOIN sn_core.region r ON r.id = b.region_id WHERE b.code = 'B002'`
    );
    assert.equal(b2[0].region_code, 'R001');

    // M9 checks: roles copied, single_branch set for agents, ADMIN intact, grants respect fit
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

    // M10 checks: dual users (id=1 BUSINESS + id=2 GROUP) merged into 1 user_login + 1 users, password_hash='!', both IDs mapped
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

    const [mergedBranches] = await pool.query(
      `SELECT COUNT(*) AS cnt FROM sn_core.user_branch WHERE user_id = ?`,
      [mergedLogin[0].user_id]
    );
    assert.equal(Number(mergedBranches[0].cnt), 2);

    // Conflicting phones with same email (users 4 & 5) must log USER_IDENTITY_CONFLICT
    const [usrConflicts] = await pool.query(
      `SELECT COUNT(*) AS cnt FROM sn_legacy.migration_diff WHERE entity_kind = 'USER_IDENTITY_CONFLICT' AND status = 'OPEN'`
    );
    assert.equal(Number(usrConflicts[0].cnt), 1);

    // M11 checks: 1 clean customer migrated with derived branch_id, 2 quarantined (dup phone + missing Aadhaar)
    const [custs] = await pool.query(
      `SELECT c.customer_number, c.phone, c.aadhaar_number, c.migrated_from, b.code AS branch_code, s.code AS state_code
         FROM sn_business.customer c
         JOIN sn_core.branch b ON b.id = c.branch_id
         LEFT JOIN sn_core.state s ON s.id = c.state_id
        WHERE c.migrated_from = '1'`
    );
    assert.equal(custs.length, 1);
    assert.equal(custs[0].branch_code, 'B001');
    assert.equal(custs[0].state_code, 'S01');
    assert.equal(custs[0].phone, '9876500001');

    const [custDiffs] = await pool.query(
      `SELECT entity_kind, figure FROM sn_legacy.migration_diff WHERE entity_kind IN ('CUSTOMER_HYGIENE', 'CUSTOMER_CONFLICT')`
    );
    assert.equal(custDiffs.length, 2);

    // M12 checks: idempotent rerun preserves exact counts
    const [custBefore] = await pool.query(`SELECT COUNT(*) AS cnt FROM sn_business.customer WHERE migrated_from IS NOT NULL`);
    const [usersBefore] = await pool.query(`SELECT COUNT(*) AS cnt FROM sn_core.users`);
    execFileSync(process.execPath, [migrateJs, '--step', '03-masters', '--mode', 'full'], { encoding: 'utf8' });
    const [custCountAfter] = await pool.query(`SELECT COUNT(*) AS cnt FROM sn_business.customer WHERE migrated_from IS NOT NULL`);
    assert.equal(Number(custCountAfter[0].cnt), Number(custBefore[0].cnt));
    assert.equal(Number(custCountAfter[0].cnt), 1);
    const [userCountAfter] = await pool.query(`SELECT COUNT(*) AS cnt FROM sn_core.users`);
    assert.equal(Number(userCountAfter[0].cnt), Number(usersBefore[0].cnt));
    const [mappedDistinctUsers] = await pool.query(`SELECT COUNT(DISTINCT target_id) AS cnt FROM sn_legacy.migration_id_map WHERE entity_kind = 'USER'`);
    assert.equal(Number(mappedDistinctUsers[0].cnt), 2);

    // M13 checks: business loan 1 schedule rebuilt via ScheduleGenerator & receipt replayed via PostingService.replay
    const [loan1] = await pool.query(
      `SELECT id, principal, total_interest, total_receivable, instalment_count, cached_outstanding, status
         FROM sn_business.loan_account WHERE migrated_from = '1'`
    );
    const [app1Diffs] = await pool.query(
      `SELECT entity_kind, figure, difference FROM sn_legacy.migration_diff WHERE legacy_key = 'APP-1'`
    );
    assert.equal(loan1.length, 1, `APP-1 not migrated; diffs=${JSON.stringify(app1Diffs)}`);
    assert.equal(Number(loan1[0].principal), 10000);
    assert.equal(Number(loan1[0].total_interest), 600);
    assert.equal(Number(loan1[0].total_receivable), 10600);
    assert.equal(Number(loan1[0].instalment_count), 90);
    assert.equal(Number(loan1[0].cached_outstanding), 10450);
    assert.equal(loan1[0].status, 'ACTIVE');

    const [instRows1] = await pool.query(`SELECT COUNT(*) AS cnt FROM sn_business.loan_installment WHERE loan_id = ?`, [loan1[0].id]);
    assert.equal(Number(instRows1[0].cnt), 90);

    // Stage tables populated for loan 1
    const [guarantors1] = await pool.query(
      `SELECT g.seq_no FROM sn_business.guarantor g JOIN sn_business.loan_application la ON la.id = g.application_id WHERE la.migrated_from = '1'`
    );
    assert.equal(guarantors1.length, 1);
    const [disb1] = await pool.query(`SELECT disbursed_amount, mode FROM sn_business.disbursement WHERE loan_id = ?`, [loan1[0].id]);
    assert.equal(Number(disb1[0].disbursed_amount), 10000);
    assert.equal(disb1[0].mode, 'BANK_TRANSFER');

    // M14 checks: penalty + waiver split cleanly, receipt allocated penalty first (100) then instalment (150)
    const [alloc1] = await pool.query(
      `SELECT a.kind, SUM(a.amount) AS total
         FROM sn_business.loan_allocation a
         JOIN sn_business.loan_receipt r ON r.id = a.receipt_id
        WHERE r.loan_id = ?
        GROUP BY a.kind`,
      [loan1[0].id]
    );
    const allocMap = new Map(alloc1.map((x) => [x.kind, Number(x.total)]));
    assert.equal(allocMap.get('PENALTY'), 100);
    assert.equal((allocMap.get('PRINCIPAL') || 0) + (allocMap.get('INTEREST') || 0) + (allocMap.get('ADVANCE') || 0), 150);

    const [journalBalance] = await pool.query(
      `SELECT COALESCE(SUM(CASE WHEN l.direction = 'DEBIT' THEN l.amount ELSE 0 END), 0) AS dr,
              COALESCE(SUM(CASE WHEN l.direction = 'CREDIT' THEN l.amount ELSE 0 END), 0) AS cr
         FROM sn_business.journal_line l`
    );
    assert.equal(Number(journalBalance[0].dr), Number(journalBalance[0].cr));
    assert.ok(Number(journalBalance[0].dr) > 0);

    // M15 checks: overpay loan 5 rolled back cleanly and quarantined
    const [loan5] = await pool.query(`SELECT COUNT(*) AS cnt FROM sn_business.loan_account WHERE migrated_from = '5'`);
    assert.equal(Number(loan5[0].cnt), 0);
    const [loan5Diff] = await pool.query(
      `SELECT entity_kind, figure, status FROM sn_legacy.migration_diff WHERE legacy_key = 'APP-5' AND entity_kind = 'LOAN_REPLAY_CONFLICT'`
    );
    assert.equal(loan5Diff.length, 1);
    assert.equal(loan5Diff[0].figure, 'AMOUNT_EXCEEDS_DUE');

    // M16 checks: fully paid loan 4 auto-closed + history written; idempotent rerun adds 0 duplicate receipts/loans
    const [loan4] = await pool.query(
      `SELECT id, status, cached_outstanding FROM sn_business.loan_account WHERE migrated_from = '4'`
    );
    assert.equal(loan4.length, 1);
    assert.equal(loan4[0].status, 'CLOSED');
    assert.equal(Number(loan4[0].cached_outstanding), 0);
    const [hist4] = await pool.query(`SELECT to_status FROM sn_business.loan_status_history WHERE loan_id = ?`, [loan4[0].id]);
    assert.equal(hist4[0].to_status, 'CLOSED');

    const [receiptsBefore] = await pool.query(`SELECT COUNT(*) AS cnt FROM sn_business.loan_receipt`);
    execFileSync(process.execPath, [migrateJs, '--step', '04-loans-replay', '--mode', 'full'], { encoding: 'utf8' });
    const [receiptsAfter] = await pool.query(`SELECT COUNT(*) AS cnt FROM sn_business.loan_receipt`);
    assert.equal(Number(receiptsAfter[0].cnt), Number(receiptsBefore[0].cnt));

    // M17 check: 05-compare reports 2 clean reconciled loans (loan 1 & loan 4; loan 5 quarantined) and preserves Decision-9
    const outCmp = execFileSync(process.execPath, [migrateJs, '--step', '05-compare', '--mode', 'full'], { encoding: 'utf8' });
    assert.match(outCmp, /"businessLoansReconciled":2/);
    assert.match(outCmp, /"businessLoanDiffs":0/);
  } finally {
    if (fs.existsSync(decFile)) fs.unlinkSync(decFile);
    await pool.end();
  }
});
