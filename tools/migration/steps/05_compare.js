const { startRun, finishRun, formatLocationCode, safeErrorText } = require('../lib/db');
const { recordDiff } = require('../lib/masters-sync');
const { compareGroupMasters, compareGroupLoans } = require('../lib/group-compare');
const { compareFiles } = require('../lib/file-compare');
const { normalizeAadhaar, normalizeIndianPhone, cleanText } = require('../lib/normalize');

async function compareLocationsAndSettings(pool, runId, opts, bump) {
  const loanType = opts.loanType || 'all';
  const [legacySettings] = await pool.query(`SELECT * FROM sn_legacy.loan_settings`);
  for (const ls of legacySettings) {
    if (loanType === 'business' && ls.loan_type !== 'business') continue;
    if (loanType === 'group' && ls.loan_type !== 'group') continue;
    const productCode = ls.loan_type === 'business' ? 'BL-STD' : ls.loan_type === 'group' ? 'GL-STD' : null;
    if (!productCode) continue;
    const [prods] = await pool.query(
      `SELECT lp.interest_rate, lp.max_amount, lp.processing_fee_percent, lp.grace_days, pr.amount AS penalty_amount
         FROM sn_core.loan_product lp
         LEFT JOIN sn_core.penalty_rule pr ON pr.product_id = lp.id
        WHERE lp.code = ?`,
      [productCode]
    );
    if (!prods.length) {
      bump((await recordDiff(pool, runId, ls.loan_type.toUpperCase(), 'PRODUCT', productCode, 'exists', '1', '0')).status);
      continue;
    }
    const np = prods[0];
    const checks = [
      ['interest_rate', Number(ls.default_interest_rate).toFixed(4), Number(np.interest_rate).toFixed(4)],
      ['max_amount', Number(ls.max_loan_amount).toFixed(2), Number(np.max_amount).toFixed(2)],
      ['processing_fee_percent', Number(ls.processing_fee_percent).toFixed(2), Number(np.processing_fee_percent).toFixed(2)],
      ['grace_days', String(ls.grace_days), String(np.grace_days)],
      ['penalty_amount', Number(ls.penalty_amount).toFixed(2), Number(np.penalty_amount).toFixed(2)]
    ];
    for (const [fig, lv, nv] of checks) {
      if (lv !== nv) {
        bump((await recordDiff(pool, runId, ls.loan_type.toUpperCase(), 'PRODUCT', productCode, fig, lv, nv)).status);
      }
    }
  }

  const limitSql = opts.mode === 'full' ? '' : ' LIMIT ?';
  const limitArgs = opts.mode === 'full' ? [] : [opts.sampleLimit];

  const [states] = await pool.query(`SELECT id, state_id FROM sn_legacy.states ORDER BY id${limitSql}`, limitArgs);
  for (const s of states) {
    const code = formatLocationCode(s.state_id, 'S', s.id, 2);
    const [found] = await pool.query(`SELECT id FROM sn_core.state WHERE code = ?`, [code]);
    if (!found.length) bump((await recordDiff(pool, runId, 'CORE', 'STATE', code, 'present', '1', '0')).status);
  }

  const [regions] = await pool.query(`SELECT id, region_id FROM sn_legacy.region ORDER BY id${limitSql}`, limitArgs);
  for (const r of regions) {
    const code = formatLocationCode(r.region_id, 'R', r.id, 3);
    const [found] = await pool.query(`SELECT id FROM sn_core.region WHERE code = ?`, [code]);
    if (!found.length) bump((await recordDiff(pool, runId, 'CORE', 'REGION', code, 'present', '1', '0')).status);
  }

  const [branches] = await pool.query(`SELECT id, branch_id FROM sn_legacy.branch ORDER BY id${limitSql}`, limitArgs);
  for (const b of branches) {
    const code = formatLocationCode(b.branch_id, 'B', b.id, 3);
    const [found] = await pool.query(`SELECT id FROM sn_core.branch WHERE code = ?`, [code]);
    if (!found.length) bump((await recordDiff(pool, runId, 'CORE', 'BRANCH', code, 'present', '1', '0')).status);
  }

  return {
    settingsChecked: legacySettings.length,
    sampleStatesChecked: states.length,
    sampleRegionsChecked: regions.length,
    sampleBranchesChecked: branches.length
  };
}

async function compareFullMastersAndPeople(pool, runId, bump) {
  const [stateLegacy] = await pool.query(`SELECT COUNT(*) AS cnt FROM sn_legacy.states`);
  const [stateMapped] = await pool.query(`SELECT COUNT(*) AS cnt FROM sn_legacy.migration_id_map WHERE entity_kind = 'STATE'`);
  const [regionLegacy] = await pool.query(`SELECT COUNT(*) AS cnt FROM sn_legacy.region`);
  const [regionMapped] = await pool.query(`SELECT COUNT(*) AS cnt FROM sn_legacy.migration_id_map WHERE entity_kind = 'REGION'`);
  const [branchLegacy] = await pool.query(`SELECT COUNT(*) AS cnt FROM sn_legacy.branch`);
  const [branchMapped] = await pool.query(`SELECT COUNT(*) AS cnt FROM sn_legacy.migration_id_map WHERE entity_kind = 'BRANCH'`);

  const [roleRows] = await pool.query(`SELECT COUNT(*) AS cnt FROM sn_legacy.roles`);
  const [mappedRoles] = await pool.query(`SELECT COUNT(*) AS cnt FROM sn_legacy.migration_id_map WHERE entity_kind = 'ROLE'`);
  if (Number(roleRows[0].cnt) !== Number(mappedRoles[0].cnt)) {
    bump((await recordDiff(pool, runId, 'CORE', 'ROLE', 'ALL', 'count', String(roleRows[0].cnt), String(mappedRoles[0].cnt))).status);
  }

  const [userRows] = await pool.query(`SELECT COUNT(*) AS cnt FROM sn_legacy.users`);
  const [mappedUsers] = await pool.query(`SELECT COUNT(*) AS cnt FROM sn_legacy.migration_id_map WHERE entity_kind = 'USER'`);
  const [unmappedUsers] = await pool.query(
    `SELECT u.id FROM sn_legacy.users u LEFT JOIN sn_legacy.migration_id_map m ON m.entity_kind = 'USER' AND m.legacy_id = u.id WHERE m.id IS NULL ORDER BY u.id`
  );
  for (const u of unmappedUsers) {
    bump((await recordDiff(pool, runId, 'CORE', 'USER', `USR-${u.id}`, 'present', '1', '0')).status);
  }

  const [custRows] = await pool.query(`SELECT id, aadhaar_number, phone, name, address FROM sn_legacy.customer ORDER BY id`);
  const [mappedCusts] = await pool.query(`SELECT COUNT(*) AS cnt FROM sn_legacy.migration_id_map WHERE entity_kind = 'CUSTOMER'`);
  const [targetCusts] = await pool.query(`SELECT COUNT(*) AS cnt FROM sn_business.customer WHERE migrated_from IS NOT NULL`);
  if (Number(mappedCusts[0].cnt) !== Number(targetCusts[0].cnt)) {
    bump((await recordDiff(pool, runId, 'BUSINESS', 'CUSTOMER', 'ALL', 'map_vs_target_count', String(mappedCusts[0].cnt), String(targetCusts[0].cnt))).status);
  }

  // Spec §5: customers copied = legacy − listed. Every legacy customer is either mapped or has a line in
  // the latest 03-masters run; one that is neither is a difference of its own.
  const [unaccounted] = await pool.query(
    `SELECT c.id
       FROM sn_legacy.customer c
       LEFT JOIN sn_legacy.migration_id_map m ON m.entity_kind = 'CUSTOMER' AND m.legacy_id = c.id
      WHERE m.id IS NULL
        AND NOT EXISTS (
              SELECT 1 FROM sn_legacy.migration_diff d
               WHERE d.legacy_key = CONCAT('CUST-', c.id)
                 AND d.entity_kind IN ('CUSTOMER_HYGIENE', 'CUSTOMER_CONFLICT', 'CUSTOMER_REJECTED')
                 AND d.run_id = (SELECT MAX(id) FROM sn_legacy.migration_run WHERE step_name = '03-masters'))
      ORDER BY c.id`
  );
  for (const c of unaccounted) {
    bump((await recordDiff(pool, runId, 'BUSINESS', 'CUSTOMER', `CUST-${c.id}`, 'present', '1', '0')).status);
  }

  let validCustomerCount = 0;
  for (const c of custRows) {
    if (normalizeAadhaar(c.aadhaar_number) && normalizeIndianPhone(c.phone) && cleanText(c.name, 120) && cleanText(c.address, 500)) {
      validCustomerCount++;
    }
  }

  return {
    statesLegacy: Number(stateLegacy[0].cnt),
    statesMapped: Number(stateMapped[0].cnt),
    regionsLegacy: Number(regionLegacy[0].cnt),
    regionsMapped: Number(regionMapped[0].cnt),
    branchesLegacy: Number(branchLegacy[0].cnt),
    branchesMapped: Number(branchMapped[0].cnt),
    rolesChecked: Number(roleRows[0].cnt),
    rolesMapped: Number(mappedRoles[0].cnt),
    legacyUsersChecked: Number(userRows[0].cnt),
    legacyUsersMapped: Number(mappedUsers[0].cnt),
    legacyCustomersChecked: custRows.length,
    validCustomersEstimated: validCustomerCount,
    customersMigrated: Number(targetCusts[0].cnt)
  };
}

async function compareBusinessLoans(pool, runId, bump) {
  const [legacyScheds] = await pool.query(
    `SELECT ls.loan_application_id, ls.disbursed_amount, ls.total_amount,
            ls.total_paid_amount, ls.total_outstanding_amount, ls.penalty_amount, ls.status
       FROM sn_legacy.loan_schedule ls
      ORDER BY ls.loan_application_id`
  );
  if (!legacyScheds.length) {
    return { businessLoansChecked: 0, businessLoansReconciled: 0, businessLoanDiffs: 0 };
  }

  const [newAccounts] = await pool.query(
    `SELECT id, migrated_from, principal, total_receivable, cached_outstanding, status
       FROM sn_business.loan_account
      WHERE migrated_from IS NOT NULL`
  );
  const newByAppId = new Map(newAccounts.map((a) => [String(a.migrated_from), a]));

  const [receiptAggs] = await pool.query(
    `SELECT loan_id, COALESCE(SUM(CASE WHEN status = 'POSTED' THEN amount ELSE 0 END), 0) AS paid_sum
       FROM sn_business.loan_receipt
      GROUP BY loan_id`
  );
  const paidByLoanId = new Map(receiptAggs.map((r) => [Number(r.loan_id), Number(r.paid_sum)]));

  const [chargeAggs] = await pool.query(
    `SELECT loan_id, COALESCE(SUM(CASE WHEN charge_type IN ('PENALTY', 'WAIVER') THEN amount ELSE 0 END), 0) AS net_penalty
       FROM sn_business.loan_charge
      GROUP BY loan_id`
  );
  const penaltyByLoanId = new Map(chargeAggs.map((c) => [Number(c.loan_id), Number(c.net_penalty)]));

  const [legacyTxnAggs] = await pool.query(
    `SELECT loan_application_id,
            COALESCE(SUM(CASE
              WHEN transaction_type = 'PAYMENT_ADDED' THEN paid_amount
              WHEN transaction_type = 'PAYMENT_REVERSAL' THEN -paid_amount
              ELSE 0
            END), 0) AS txn_paid
       FROM sn_legacy.loan_transaction
      GROUP BY loan_application_id`
  );
  const legacyTxnByApp = new Map(legacyTxnAggs.map((t) => [Number(t.loan_application_id), Number(t.txn_paid)]));

  const [legacyPenAggs] = await pool.query(
    `SELECT loan_application_id,
            COALESCE(SUM(CASE WHEN UPPER(COALESCE(status, '')) NOT LIKE '%WAIVED%' THEN penalty_amount ELSE COALESCE(paid_amount, 0) END), 0) AS active_pen
       FROM sn_legacy.penalty
      GROUP BY loan_application_id`
  );
  const legacyPenByApp = new Map(legacyPenAggs.map((p) => [Number(p.loan_application_id), Number(p.active_pen)]));

  const [quarantinedRows] = await pool.query(
    `SELECT DISTINCT legacy_key
       FROM sn_legacy.migration_diff
      WHERE run_id = (SELECT COALESCE(MAX(id), 0) FROM sn_legacy.migration_run WHERE step_name = '04-loans-replay')
        AND entity_kind IN ('LOAN_PREREQ_MISSING', 'LOAN_REPLAY_CONFLICT', 'REVERSAL_NO_MATCH', 'APP_PREREQ_MISSING', 'APP_CONFLICT')`
  );
  const quarantinedKeys = new Set(quarantinedRows.map((r) => r.legacy_key));

  // Table counts (rule 21): applications, loans, receipts, penalties. Legacy minus listed rows must equal new;
  // any other gap is written as a COUNT diff line so the owner sees it.
  const [[appLegacyCnt]] = await pool.query(`SELECT COUNT(*) AS cnt FROM sn_legacy.loan_applications`);
  const [[appNewCnt]] = await pool.query(`SELECT COUNT(*) AS cnt FROM sn_business.loan_application WHERE migrated_from IS NOT NULL`);
  const [[appListedCnt]] = await pool.query(
    `SELECT COUNT(DISTINCT legacy_key) AS cnt FROM sn_legacy.migration_diff
      WHERE run_id = (SELECT COALESCE(MAX(id), 0) FROM sn_legacy.migration_run WHERE step_name = '04-loans-replay')
        AND entity_kind IN ('APP_PREREQ_MISSING', 'APP_CONFLICT', 'LOAN_PREREQ_MISSING')
        AND legacy_key NOT IN (SELECT CONCAT('APP-', migrated_from) FROM sn_business.loan_application WHERE migrated_from IS NOT NULL)`
  );
  const [[loanLegacyCnt]] = await pool.query(`SELECT COUNT(*) AS cnt FROM sn_legacy.loan_schedule`);
  const [[loanNewCnt]] = await pool.query(`SELECT COUNT(*) AS cnt FROM sn_business.loan_account WHERE migrated_from IS NOT NULL`);
  // A FORECLOSED legacy loan's last payment becomes the settlement receipt (request_id MIG-FCL-*), so it still counts.
  const [[rcptLegacyCnt]] = await pool.query(
    `SELECT COUNT(*) AS cnt FROM sn_legacy.loan_transaction t
      WHERE transaction_type = 'PAYMENT_ADDED' AND paid_amount > 0
        AND loan_application_id IN (SELECT CAST(migrated_from AS UNSIGNED) FROM sn_business.loan_account WHERE migrated_from IS NOT NULL)`
  );
  const [[rcptNewCnt]] = await pool.query(
    `SELECT COUNT(*) AS cnt FROM sn_business.loan_receipt WHERE migrated_from IS NOT NULL`
  );
  // One legacy penalty row may become two charges when it was partly paid and the rest waived; count legacy ids.
  const [[penLegacyCnt]] = await pool.query(
    `SELECT COUNT(*) AS cnt FROM sn_legacy.penalty
      WHERE penalty_amount > 0
        AND loan_application_id IN (SELECT CAST(migrated_from AS UNSIGNED) FROM sn_business.loan_account WHERE migrated_from IS NOT NULL)`
  );
  const [[penNewCnt]] = await pool.query(
    `SELECT COUNT(DISTINCT REGEXP_SUBSTR(reason, '\\\\[MIG:[0-9]+')) AS cnt
       FROM sn_business.loan_charge WHERE charge_type = 'PENALTY' AND reason LIKE '%[MIG:%'`
  );
  const countChecks = [
    ['applications', Number(appLegacyCnt.cnt) - Number(appListedCnt.cnt), Number(appNewCnt.cnt)],
    ['loans', Number(loanLegacyCnt.cnt), Number(loanNewCnt.cnt)],
    ['receipts', Number(rcptLegacyCnt.cnt), Number(rcptNewCnt.cnt)],
    ['penalties', Number(penLegacyCnt.cnt), Number(penNewCnt.cnt)]
  ];

  let loansChecked = legacyScheds.length;
  let loansReconciled = 0;
  let loanDiffs = 0;
  let sumLegacyPrincipal = 0;
  let sumNewPrincipal = 0;
  let sumLegacyReceipts = 0;
  let sumNewReceipts = 0;
  let sumLegacyOutstanding = 0;
  let sumNewOutstanding = 0;

  for (const ls of legacyScheds) {
    const appId = Number(ls.loan_application_id);
    const legacyKey = `APP-${appId}`;
    const na = newByAppId.get(String(appId));

    if (!na) {
      if (!quarantinedKeys.has(legacyKey)) {
        const st = (await recordDiff(pool, runId, 'BUSINESS', 'LOAN_RECONCILE', legacyKey, 'present', '1', '0')).status;
        bump(st);
        loanDiffs++;
      }
      continue;
    }

    const loanId = Number(na.id);
    const legacyPrincipal = Number(ls.disbursed_amount);
    const newPrincipal = Number(na.principal);
    const legacyTotal = Number(ls.total_amount);
    const newTotal = Number(na.total_receivable);
    const legacyPaid = legacyTxnByApp.has(appId) ? legacyTxnByApp.get(appId) : Number(ls.total_paid_amount);
    const newPaid = paidByLoanId.get(loanId) || 0;
    const legacyPen = legacyPenByApp.get(appId) || 0;
    const newPen = penaltyByLoanId.get(loanId) || 0;
    const legacyOutstanding = Number(ls.total_outstanding_amount);
    const newOutstanding = na.cached_outstanding != null
      ? Number(na.cached_outstanding)
      : Number((newTotal + Math.max(0, newPen) - newPaid).toFixed(2));

    sumLegacyPrincipal += legacyPrincipal;
    sumNewPrincipal += newPrincipal;
    sumLegacyReceipts += legacyPaid;
    sumNewReceipts += newPaid;
    sumLegacyOutstanding += legacyOutstanding;
    sumNewOutstanding += newOutstanding;

    const pairs = [
      ['principal', legacyPrincipal, newPrincipal],
      ['total_receivable', legacyTotal, newTotal],
      ['total_paid', legacyPaid, newPaid],
      ['outstanding', legacyOutstanding, newOutstanding],
      ['penalty_net', legacyPen, newPen]
    ];

    let thisLoanClean = true;
    for (const [fig, lv, nv] of pairs) {
      if (Math.abs(lv - nv) > 0.01) {
        const st = (await recordDiff(pool, runId, 'BUSINESS', 'LOAN_RECONCILE', legacyKey, fig, lv.toFixed(2), nv.toFixed(2))).status;
        bump(st);
        loanDiffs++;
        thisLoanClean = false;
      }
    }

    // Status check (rule 21, decision 6): legacy CLOSED/FORECLOSED must match; a legacy loan that is fully paid but
    // still ACTIVE (spec §4 row 5) is expected CLOSED; every other legacy status is expected open.
    const legStatus = String(ls.status || '').trim().toUpperCase();
    const newStatus = String(na.status || '').trim().toUpperCase();
    const legacyFullyPaid = legacyOutstanding <= 0.01 && legacyPaid >= legacyTotal - 0.01;
    const expectedStatus = (legStatus === 'CLOSED' || legStatus === 'FORECLOSED')
      ? legStatus
      : (legacyFullyPaid ? 'CLOSED' : 'OPEN');
    const actualStatus = (newStatus === 'CLOSED' || newStatus === 'FORECLOSED') ? newStatus : 'OPEN';
    if (expectedStatus !== actualStatus) {
      const st = (await recordDiff(pool, runId, 'BUSINESS', 'LOAN_RECONCILE', legacyKey, 'status', legStatus || 'ACTIVE', newStatus)).status;
      bump(st);
      loanDiffs++;
      thisLoanClean = false;
    }

    if (thisLoanClean) loansReconciled++;
  }

  // Table counts (rule 21): legacy minus listed rows versus new
  let countDiffs = 0;
  for (const [fig, lv, nv] of countChecks) {
    if (lv !== nv) {
      // The loan count is checked against quarantined loans: legacy loans minus listed ones must equal new.
      const expected = fig === 'loans'
        ? legacyScheds.filter((ls) => !quarantinedKeys.has(`APP-${Number(ls.loan_application_id)}`)).length
        : lv;
      if (expected !== nv) {
        bump((await recordDiff(pool, runId, 'BUSINESS', 'COUNT', 'ALL', fig, String(expected), String(nv))).status);
        countDiffs++;
      }
    }
  }

  // Whole-book sums (rule 21, excluding quarantined loans so diffs match the migrated book)
  const bookChecks = [
    ['sum_principal', sumLegacyPrincipal, sumNewPrincipal],
    ['sum_receipts', sumLegacyReceipts, sumNewReceipts],
    ['sum_outstanding', sumLegacyOutstanding, sumNewOutstanding]
  ];
  for (const [fig, lv, nv] of bookChecks) {
    if (Math.abs(lv - nv) > 0.01) {
      bump((await recordDiff(pool, runId, 'BUSINESS', 'BOOK_TOTAL', 'ALL', fig, lv.toFixed(2), nv.toFixed(2))).status);
    }
  }

  // Double-entry balance check (rule 21)
  const [[jrnl]] = await pool.query(
    `SELECT COALESCE(SUM(CASE WHEN direction = 'DEBIT' THEN amount ELSE 0 END), 0) AS dr,
            COALESCE(SUM(CASE WHEN direction = 'CREDIT' THEN amount ELSE 0 END), 0) AS cr
       FROM sn_business.journal_line`
  );
  const jrnlDr = Number(jrnl.dr || 0);
  const jrnlCr = Number(jrnl.cr || 0);
  const journalBalanced = Math.abs(jrnlDr - jrnlCr) <= 0.01;
  if (!journalBalanced) {
    bump((await recordDiff(pool, runId, 'BUSINESS', 'JOURNAL', 'ALL', 'debit_vs_credit', jrnlDr.toFixed(2), jrnlCr.toFixed(2))).status);
  }

  return {
    legacyAppsCount: Number(appLegacyCnt.cnt),
    migratedAppsCount: Number(appNewCnt.cnt),
    legacyReceiptsCount: Number(rcptLegacyCnt.cnt),
    migratedReceiptsCount: Number(rcptNewCnt.cnt),
    legacyPenaltiesCount: Number(penLegacyCnt.cnt),
    migratedPenaltiesCount: Number(penNewCnt.cnt),
    legacyLoansCount: Number(loanLegacyCnt.cnt),
    migratedLoansCount: Number(loanNewCnt.cnt),
    countDiffs,
    businessLoansChecked: loansChecked,
    businessLoansReconciled: loansReconciled,
    businessLoanDiffs: loanDiffs,
    sumPrincipalMigrated: Number(sumNewPrincipal.toFixed(2)),
    sumReceiptsMigrated: Number(sumNewReceipts.toFixed(2)),
    sumOutstandingMigrated: Number(sumNewOutstanding.toFixed(2)),
    journalDebitTotal: Number(jrnlDr.toFixed(2)),
    journalCreditTotal: Number(jrnlCr.toFixed(2)),
    journalBalanced
  };
}

async function run({ pool, opts }) {
  const runId = await startRun(pool, '05-compare', opts.mode);
  try {
    let openDiffs = 0;
    let resolvedDiffs = 0;
    const bump = (st) => {
      if (st === 'OPEN') openDiffs++;
      else resolvedDiffs++;
    };

    // A decision recorded after a step ran closes that step's lines too (§8.5, rule 22): without this,
    // 03-masters lines stayed OPEN until 03-masters was run again.
    const [resolved] = await pool.query(
      `UPDATE sn_legacy.migration_diff d
         JOIN sn_legacy.migration_decision x
           ON x.loan_type = d.loan_type AND x.entity_kind = d.entity_kind
          AND x.legacy_key = d.legacy_key AND x.figure = d.figure
          SET d.status = 'RESOLVED', d.chosen_source = x.chosen_source, d.reason = x.reason
        WHERE d.status = 'OPEN'`
    );

    const loanType = opts.loanType || 'all';
    const locCounts = await compareLocationsAndSettings(pool, runId, opts, bump);
    const fullCounts = (opts.mode === 'full' && loanType !== 'group')
      ? await compareFullMastersAndPeople(pool, runId, bump)
      : {};
    let loanCounts = {};
    if (opts.mode === 'full' && loanType !== 'group') {
      const [replayRunRows] = await pool.query(
        `SELECT COUNT(*) AS cnt
           FROM sn_legacy.migration_run
          WHERE step_name = '04-loans-replay'
            AND status = 'SUCCESS'
            AND JSON_EXTRACT(counts_json, '$.message') IS NULL`
      );
      if (Number(replayRunRows[0].cnt) > 0) {
        loanCounts = await compareBusinessLoans(pool, runId, bump);
      } else {
        loanCounts = { businessLoansSkipped: '04-loans-replay not run yet (Part A)' };
      }
    }

    let groupMasterCounts = {};
    let groupLoanCounts = {};
    if (loanType !== 'business') {
      const [groupMasterRows] = await pool.query(
        `SELECT COUNT(*) AS cnt
           FROM sn_legacy.migration_run
          WHERE step_name = '03b-group-masters'
            AND status = 'SUCCESS'`
      );
      if (Number(groupMasterRows[0].cnt) > 0) {
        groupMasterCounts = await compareGroupMasters(pool, runId, bump);
      } else {
        groupMasterCounts = { groupMastersSkipped: '03b-group-masters not run yet' };
      }
      if (opts.mode === 'full') {
        const [groupReplayRows] = await pool.query(
          `SELECT COUNT(*) AS cnt
             FROM sn_legacy.migration_run
            WHERE step_name = '04b-group-loans-replay'
              AND status = 'SUCCESS'
              AND JSON_EXTRACT(counts_json, '$.message') IS NULL`
        );
        if (Number(groupReplayRows[0].cnt) > 0) {
          groupLoanCounts = await compareGroupLoans(pool, runId, bump);
        } else {
          groupLoanCounts = { groupLoansSkipped: '04b-group-loans-replay not run yet' };
        }
      }
    }

    const fileCounts = await compareFiles(pool, runId, loanType, bump);

    const activeSteps = [];
    if (opts.mode === 'full') {
      if (loanType !== 'group') activeSteps.push('03-masters', '04-loans-replay');
      if (loanType !== 'business') activeSteps.push('03b-group-masters', '04b-group-loans-replay');
    } else {
      if (loanType !== 'group') activeSteps.push('03-trial-masters');
      if (loanType !== 'business') activeSteps.push('03b-group-masters');
    }
    if (!fileCounts.filesSkipped) {
      activeSteps.push('06-files');
    }
    const stepPlaceholders = activeSteps.map(() => '?').join(', ');
    const [priorOpen] = await pool.query(
      `SELECT COUNT(*) AS cnt
         FROM sn_legacy.migration_diff
        WHERE status = 'OPEN'
          AND run_id IN (
            SELECT MAX(id) FROM sn_legacy.migration_run WHERE step_name IN (${stepPlaceholders}) GROUP BY step_name
          )`,
      activeSteps
    );

    const counts = {
      ...locCounts,
      ...fullCounts,
      ...loanCounts,
      ...groupMasterCounts,
      ...groupLoanCounts,
      ...fileCounts,
      earlierDiffsResolvedByDecision: Number(resolved.affectedRows),
      openDiffsInCompare: openDiffs,
      resolvedDiffsInCompare: resolvedDiffs,
      priorStepConflictsOpen: Number(priorOpen[0].cnt)
    };
    await finishRun(pool, runId, 'SUCCESS', counts);
    return { runId, status: 'PASS', counts };
  } catch (err) {
    await finishRun(pool, runId, 'FAILED', null, safeErrorText(err));
    throw err;
  }
}

module.exports = { run };
