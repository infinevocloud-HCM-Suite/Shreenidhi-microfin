const { recordDiff } = require('./masters-sync');

async function columnSet(pool, schema, table) {
  const [rows] = await pool.query(
    `SELECT LOWER(column_name) AS col FROM information_schema.columns WHERE table_schema = ? AND table_name = ?`,
    [schema, table]
  );
  return new Set(rows.map((r) => String(r.col)));
}

function pickCol(cols, ...names) {
  return names.find((n) => cols.has(n)) || null;
}

async function tableExists(pool, schema, table) {
  const [[row]] = await pool.query(
    `SELECT COUNT(*) AS cnt FROM information_schema.tables WHERE table_schema = ? AND table_name = ?`,
    [schema, table]
  );
  return Number(row.cnt) > 0;
}

async function compareGroupMasters(pool, runId, bump) {
  const hasCenter = await tableExists(pool, 'sn_legacy', 'center');
  const hasMembers = await tableExists(pool, 'sn_legacy', 'members');
  if (!hasCenter && !hasMembers) {
    return { groupCentresLegacy: 0, groupMembersLegacy: 0 };
  }

  const [[ctrLegacy]] = hasCenter ? await pool.query(`SELECT COUNT(*) AS cnt FROM sn_legacy.center`) : [{ cnt: 0 }];
  const [[ctrNew]] = await pool.query(`SELECT COUNT(*) AS cnt FROM sn_group.centre WHERE migrated_from IS NOT NULL`);
  const [[ctrSkipped]] = await pool.query(
    `SELECT COUNT(DISTINCT legacy_key) AS cnt FROM sn_legacy.migration_diff
      WHERE run_id = (SELECT COALESCE(MAX(id), 0) FROM sn_legacy.migration_run WHERE step_name = '03b-group-masters')
        AND entity_kind IN ('CENTRE_BAD_DAY', 'CENTRE_MISSING_BRANCH', 'CENTRE_CONFLICT')`
  );
  if (Number(ctrLegacy.cnt) - Number(ctrSkipped.cnt) !== Number(ctrNew.cnt)) {
    bump((await recordDiff(pool, runId, 'GROUP', 'COUNT', 'ALL', 'centres',
      String(Number(ctrLegacy.cnt) - Number(ctrSkipped.cnt)), String(ctrNew.cnt))).status);
  }

  const [[memLegacy]] = hasMembers ? await pool.query(`SELECT COUNT(*) AS cnt FROM sn_legacy.members`) : [{ cnt: 0 }];
  const [[memNew]] = await pool.query(`SELECT COUNT(*) AS cnt FROM sn_group.member WHERE migrated_from IS NOT NULL`);
  const [[memSkipped]] = await pool.query(
    `SELECT COUNT(DISTINCT legacy_key) AS cnt FROM sn_legacy.migration_diff
      WHERE run_id = (SELECT COALESCE(MAX(id), 0) FROM sn_legacy.migration_run WHERE step_name = '03b-group-masters')
        AND entity_kind IN ('MEMBER_DUPLICATE_AADHAAR', 'MEMBER_NO_CENTRE', 'MEMBER_CONFLICT')`
  );
  if (Number(memLegacy.cnt) - Number(memSkipped.cnt) !== Number(memNew.cnt)) {
    bump((await recordDiff(pool, runId, 'GROUP', 'COUNT', 'ALL', 'members',
      String(Number(memLegacy.cnt) - Number(memSkipped.cnt)), String(memNew.cnt))).status);
  }

  const hasNominees = await tableExists(pool, 'sn_legacy', 'nominees');
  const [[nomLegacy]] = hasNominees ? await pool.query(`SELECT COUNT(*) AS cnt FROM sn_legacy.nominees`) : [{ cnt: 0 }];
  const [[nomNew]] = await pool.query(`SELECT COUNT(*) AS cnt FROM sn_group.nominee WHERE migrated_from IS NOT NULL`);
  const [[nomSkipped]] = await pool.query(
    `SELECT COUNT(DISTINCT legacy_key) AS cnt FROM sn_legacy.migration_diff
      WHERE run_id = (SELECT COALESCE(MAX(id), 0) FROM sn_legacy.migration_run WHERE step_name = '03b-group-masters')
        AND entity_kind IN ('NOMINEE_SKIPPED', 'NOMINEE_CONFLICT')`
  );
  if (Number(nomLegacy.cnt) - Number(nomSkipped.cnt) !== Number(nomNew.cnt)) {
    bump((await recordDiff(pool, runId, 'GROUP', 'COUNT', 'ALL', 'nominees',
      String(Number(nomLegacy.cnt) - Number(nomSkipped.cnt)), String(nomNew.cnt))).status);
  }

  const hasCmm = await tableExists(pool, 'sn_legacy', 'center_member_mapping');
  const [[cmmLegacy]] = hasCmm ? await pool.query(`SELECT COUNT(*) AS cnt FROM sn_legacy.center_member_mapping`) : [{ cnt: 0 }];
  const [[cmmNew]] = await pool.query(`SELECT COUNT(*) AS cnt FROM sn_group.centre_member WHERE migrated_from IS NOT NULL`);
  const [[cmmSkipped]] = await pool.query(
    `SELECT COALESCE((SELECT COUNT(DISTINCT legacy_key) FROM sn_legacy.migration_diff
              WHERE run_id = (SELECT COALESCE(MAX(id), 0) FROM sn_legacy.migration_run WHERE step_name = '03b-group-masters')
                AND entity_kind IN ('CENTRE_MEMBER_SKIPPED', 'CENTRE_MEMBER_MISSING_DATE', 'CENTRE_MEMBER_CONFLICT')), 0)
          + COALESCE((SELECT SUM(CAST(legacy_value AS UNSIGNED)) FROM sn_legacy.migration_diff
              WHERE run_id = (SELECT COALESCE(MAX(id), 0) FROM sn_legacy.migration_run WHERE step_name = '03b-group-masters')
                AND entity_kind = 'MEMBER_DOUBLE_ACTIVE_CENTRE' AND legacy_value REGEXP '^[0-9]+$'), 0) AS cnt`
  );
  if (Number(cmmLegacy.cnt) - Number(cmmSkipped.cnt) !== Number(cmmNew.cnt)) {
    bump((await recordDiff(pool, runId, 'GROUP', 'COUNT', 'ALL', 'memberships',
      String(Number(cmmLegacy.cnt) - Number(cmmSkipped.cnt)), String(cmmNew.cnt))).status);
  }

  const hasSr = await tableExists(pool, 'sn_legacy', 'center_size_request');
  const [[srLegacy]] = hasSr ? await pool.query(`SELECT COUNT(*) AS cnt FROM sn_legacy.center_size_request`) : [{ cnt: 0 }];
  const [[srNew]] = await pool.query(`SELECT COUNT(*) AS cnt FROM sn_group.centre_size_request WHERE migrated_from IS NOT NULL`);
  const [[srSkipped]] = await pool.query(
    `SELECT COUNT(DISTINCT legacy_key) AS cnt FROM sn_legacy.migration_diff
      WHERE run_id = (SELECT COALESCE(MAX(id), 0) FROM sn_legacy.migration_run WHERE step_name = '03b-group-masters')
        AND entity_kind IN ('SIZE_REQ_SKIPPED', 'SIZE_REQ_INVALID', 'SIZE_REQ_CONFLICT')`
  );
  if (Number(srLegacy.cnt) - Number(srSkipped.cnt) !== Number(srNew.cnt)) {
    bump((await recordDiff(pool, runId, 'GROUP', 'COUNT', 'ALL', 'size_requests',
      String(Number(srLegacy.cnt) - Number(srSkipped.cnt)), String(srNew.cnt))).status);
  }

  let groupSettingsKeys = 0;
  if (await tableExists(pool, 'sn_legacy', 'settings')) {
    const sCols = await columnSet(pool, 'sn_legacy', 'settings');
    if (sCols.size > 0) {
      const [[sc]] = await pool.query(`SELECT COUNT(*) AS cnt FROM sn_legacy.settings`);
      groupSettingsKeys = Number(sc.cnt);
    }
  }

  return {
    groupCentresLegacy: Number(ctrLegacy.cnt),
    groupCentresMigrated: Number(ctrNew.cnt),
    groupMembersLegacy: Number(memLegacy.cnt),
    groupMembersMigrated: Number(memNew.cnt),
    groupNomineesLegacy: Number(nomLegacy.cnt),
    groupNomineesMigrated: Number(nomNew.cnt),
    groupMembershipsLegacy: Number(cmmLegacy.cnt),
    groupMembershipsMigrated: Number(cmmNew.cnt),
    groupSizeRequestsLegacy: Number(srLegacy.cnt),
    groupSizeRequestsMigrated: Number(srNew.cnt),
    groupSettingsKeysListed: groupSettingsKeys
  };
}

async function compareGroupLoans(pool, runId, bump) {
  if (!(await tableExists(pool, 'sn_legacy', 'member_loans'))) {
    return { groupLoansChecked: 0, groupLoansReconciled: 0, groupLoanDiffs: 0 };
  }
  const mlCols = await columnSet(pool, 'sn_legacy', 'member_loans');
  const statusCol = pickCol(mlCols, 'status', 'loan_status');
  const statusSelect = statusCol ? `${statusCol} AS legacy_status` : `NULL AS legacy_status`;
  const [legacyLoans] = await pool.query(
    `SELECT id, member_loan_id, loan_amount, interest_amount, total_payable_amount, ${statusSelect}
       FROM sn_legacy.member_loans ORDER BY id`
  );
  if (!legacyLoans.length) {
    return { groupLoansChecked: 0, groupLoansReconciled: 0, groupLoanDiffs: 0 };
  }

  const [newAccounts] = await pool.query(
    `SELECT id, migrated_from, principal, total_receivable, cached_outstanding, instalment_count, status
       FROM sn_group.loan_account WHERE migrated_from IS NOT NULL`
  );
  const newByLegacyId = new Map(newAccounts.map((a) => [String(a.migrated_from), a]));

  const [rcptAggs] = await pool.query(
    `SELECT r.loan_id,
            COALESCE(SUM(CASE WHEN r.status = 'POSTED' THEN r.amount ELSE 0 END), 0) AS paid_sum,
            COALESCE(SUM(CASE WHEN r.status = 'POSTED' THEN COALESCE(al.emi_paid, 0) ELSE 0 END), 0) AS emi_paid_sum,
            COALESCE(SUM(CASE WHEN r.status = 'POSTED' THEN COALESCE(al.pen_paid, 0) ELSE 0 END), 0) AS pen_paid_sum
       FROM sn_group.loan_receipt r
       LEFT JOIN (
         SELECT receipt_id,
                SUM(CASE WHEN kind IN ('PRINCIPAL', 'INTEREST') THEN amount ELSE 0 END) AS emi_paid,
                SUM(CASE WHEN kind = 'PENALTY' THEN amount ELSE 0 END) AS pen_paid
           FROM sn_group.loan_allocation
          GROUP BY receipt_id
       ) al ON al.receipt_id = r.id
      GROUP BY r.loan_id`
  );
  const receiptStatsByLoanId = new Map(rcptAggs.map((r) => [Number(r.loan_id), {
    paid: Number(r.paid_sum),
    emiPaid: Number(r.emi_paid_sum),
    penPaid: Number(r.pen_paid_sum)
  }]));

  const [chargeAggs] = await pool.query(
    `SELECT loan_id, COALESCE(SUM(CASE WHEN charge_type IN ('PENALTY', 'WAIVER') THEN amount ELSE 0 END), 0) AS net_pen
       FROM sn_group.loan_charge GROUP BY loan_id`
  );
  const netPenByLoanId = new Map(chargeAggs.map((c) => [Number(c.loan_id), Number(c.net_pen)]));

  const hasDisb = await tableExists(pool, 'sn_legacy', 'loan_disbursement');
  const disbByCode = new Map();
  if (hasDisb) {
    const [dRows] = await pool.query(
      `SELECT member_loan_id, SUM(disbursed_amount) AS amt FROM sn_legacy.loan_disbursement GROUP BY member_loan_id`
    );
    dRows.forEach((r) => disbByCode.set(String(r.member_loan_id), Number(r.amt || 0)));
  }

  const hasEmi = await tableExists(pool, 'sn_legacy', 'loan_emi');
  const emiCntByCode = new Map();
  if (hasEmi) {
    const [eRows] = await pool.query(
      `SELECT member_loan_id, COUNT(*) AS cnt FROM sn_legacy.loan_emi GROUP BY member_loan_id`
    );
    eRows.forEach((r) => emiCntByCode.set(String(r.member_loan_id), Number(r.cnt)));
  }

  const hasRcpt = await tableExists(pool, 'sn_legacy', 'loan_collection_receipt');
  const rcptLegacyByCode = new Map();
  if (hasRcpt) {
    const rCols = await columnSet(pool, 'sn_legacy', 'loan_collection_receipt');
    const amtCol = pickCol(rCols, 'total_amount', 'amount');
    if (amtCol) {
      const emiCol = pickCol(rCols, 'emi_applied_amount', 'emi_applied');
      const penCol = pickCol(rCols, 'penalty_applied_amount', 'penalty_applied');
      const emiAppSel = emiCol ? `COALESCE(SUM(${emiCol}), 0)` : 'NULL';
      const penAppSel = penCol ? `COALESCE(SUM(${penCol}), 0)` : 'NULL';
      const [rows] = await pool.query(
        `SELECT member_loan_id, COALESCE(SUM(${amtCol}), 0) AS total_amt, ${emiAppSel} AS emi_amt, ${penAppSel} AS pen_amt
           FROM sn_legacy.loan_collection_receipt GROUP BY member_loan_id`
      );
      rows.forEach((r) => rcptLegacyByCode.set(String(r.member_loan_id), {
        paid: Number(r.total_amt || 0),
        emiPaid: r.emi_amt == null ? null : Number(r.emi_amt),
        penPaid: r.pen_amt == null ? null : Number(r.pen_amt)
      }));
    }
  }

  const hasColl = await tableExists(pool, 'sn_legacy', 'loan_collection');
  const collFallbackByCode = new Map();
  if (hasColl) {
    const cCols = await columnSet(pool, 'sn_legacy', 'loan_collection');
    const amtCol = pickCol(cCols, 'collected_amount', 'amount');
    if (amtCol) {
      const recFilter = cCols.has('receipt_id') ? ` WHERE (receipt_id IS NULL OR receipt_id = '')` : '';
      const [cRows] = await pool.query(
        `SELECT member_loan_id, COALESCE(SUM(${amtCol}), 0) AS amt FROM sn_legacy.loan_collection${recFilter} GROUP BY member_loan_id`
      );
      if (cCols.has('receipt_id')) {
        cRows.forEach((r) => collFallbackByCode.set(String(r.member_loan_id), Number(r.amt || 0)));
      } else {
        cRows.forEach((r) => {
          if (!rcptLegacyByCode.has(String(r.member_loan_id))) {
            collFallbackByCode.set(String(r.member_loan_id), Number(r.amt || 0));
          }
        });
      }
    }
  }

  const hasPen = await tableExists(pool, 'sn_legacy', 'loan_penalty');
  const penLegacyByCode = new Map();
  if (hasPen) {
    const pCols = await columnSet(pool, 'sn_legacy', 'loan_penalty');
    const stCol = pickCol(pCols, 'penalty_status', 'status');
    const stExpr = stCol ? `UPPER(COALESCE(${stCol}, ''))` : `''`;
    const [pRows] = await pool.query(
      `SELECT member_loan_id,
              COALESCE(SUM(CASE WHEN ${stExpr} NOT LIKE '%WAIVED%' THEN penalty_amount ELSE COALESCE(paid_amount, 0) END), 0) AS net_pen
         FROM sn_legacy.loan_penalty GROUP BY member_loan_id`
    );
    pRows.forEach((r) => penLegacyByCode.set(String(r.member_loan_id), Number(r.net_pen || 0)));
  }

  const hasFcl = await tableExists(pool, 'sn_legacy', 'loan_foreclosure');
  const fclByCode = new Map();
  if (hasFcl) {
    const [fRows] = await pool.query(
      `SELECT member_loan_id, COALESCE(settlement_amount, 0) AS settle_amt FROM sn_legacy.loan_foreclosure`
    );
    fRows.forEach((r) => fclByCode.set(String(r.member_loan_id), Number(r.settle_amt || 0)));
  }

  const [quarantinedRows] = await pool.query(
    `SELECT DISTINCT legacy_key FROM sn_legacy.migration_diff
      WHERE run_id = (SELECT COALESCE(MAX(id), 0) FROM sn_legacy.migration_run WHERE step_name = '04b-group-loans-replay')
        AND entity_kind IN ('LOAN_PREREQ_MISSING', 'LOAN_REPLAY_CONFLICT', 'APP_PREREQ_MISSING', 'APP_CONFLICT')`
  );
  const quarantinedKeys = new Set(quarantinedRows.map((r) => r.legacy_key));

  let loansChecked = 0;
  let loansReconciled = 0;
  let loanDiffs = 0;
  let sumLegacyPrincipal = 0;
  let sumNewPrincipal = 0;
  let sumLegacyReceipts = 0;
  let sumNewReceipts = 0;
  let sumLegacyOutstanding = 0;
  let sumNewOutstanding = 0;

  for (const ml of legacyLoans) {
    const legacyId = Number(ml.id);
    const legacyKey = `ML-${legacyId}`;
    const loanCode = String(ml.member_loan_id || legacyKey);
    const st = String(ml.legacy_status || '').trim().toUpperCase();
    if (st === 'APPLIED' || st === 'REJECTED') {
      continue;
    }
    loansChecked++;
    const na = newByLegacyId.get(String(legacyId));
    if (!na) {
      if (!quarantinedKeys.has(legacyKey)) {
        bump((await recordDiff(pool, runId, 'GROUP', 'LOAN_RECONCILE', legacyKey, 'present', '1', '0')).status);
        loanDiffs++;
      }
      continue;
    }

    const loanId = Number(na.id);
    const legPrincipal = disbByCode.has(loanCode) ? disbByCode.get(loanCode) : Number(ml.loan_amount || 0);
    const newPrincipal = Number(na.principal);
    const legTotal = Number(ml.total_payable_amount || 0);
    const newTotal = Number(na.total_receivable);
    const rStats = receiptStatsByLoanId.get(loanId) || { paid: 0, emiPaid: 0, penPaid: 0 };
    const legRcpt = rcptLegacyByCode.get(loanCode) || { paid: 0, emiPaid: null, penPaid: null };
    const legColl = collFallbackByCode.get(loanCode) || 0;
    const fclSettle = st === 'FORECLOSED' && fclByCode.has(loanCode) ? fclByCode.get(loanCode) : 0;
    const legPaid = Number((legRcpt.paid + legColl + fclSettle).toFixed(2));
    const newPaid = rStats.paid;
    const legPen = penLegacyByCode.get(loanCode) || 0;
    const newPen = netPenByLoanId.get(loanId) || 0;
    const legacyOutstanding = (st === 'FORECLOSED' && fclByCode.has(loanCode))
      ? 0
      : Math.max(0, Number((legTotal + legPen - legPaid).toFixed(2)));
    const newOutstanding = Number(na.cached_outstanding || 0);

    sumLegacyPrincipal += legPrincipal;
    sumNewPrincipal += newPrincipal;
    sumLegacyReceipts += legPaid;
    sumNewReceipts += newPaid;
    sumLegacyOutstanding += legacyOutstanding;
    sumNewOutstanding += newOutstanding;

    let clean = true;
    const moneyPairs = [
      ['principal', legPrincipal, newPrincipal],
      ['total_receivable', legTotal, newTotal],
      ['total_paid', legPaid, newPaid],
      ['outstanding', legacyOutstanding, newOutstanding],
      ['net_penalty', legPen, newPen]
    ];
    // Receiptless loan_collection rows carry no EMI/penalty split in legacy, so the split is only
    // compared when every payment of the loan came through a receipt (total_paid still covers them).
    if (legRcpt.emiPaid !== null && fclSettle === 0 && legColl === 0) {
      moneyPairs.push(['emi_paid', legRcpt.emiPaid, rStats.emiPaid]);
    }
    if (legRcpt.penPaid !== null && fclSettle === 0 && legColl === 0) {
      moneyPairs.push(['penalty_paid', legRcpt.penPaid, rStats.penPaid]);
    }
    for (const [fig, lv, nv] of moneyPairs) {
      if (Math.abs(lv - nv) > 0.01) {
        bump((await recordDiff(pool, runId, 'GROUP', 'LOAN_RECONCILE', legacyKey, fig, lv.toFixed(2), nv.toFixed(2))).status);
        loanDiffs++;
        clean = false;
      }
    }

    if (emiCntByCode.has(loanCode)) {
      const legCnt = emiCntByCode.get(loanCode);
      const newCnt = Number(na.instalment_count);
      if (legCnt !== newCnt) {
        bump((await recordDiff(pool, runId, 'GROUP', 'LOAN_RECONCILE', legacyKey, 'instalment_count', String(legCnt), String(newCnt))).status);
        loanDiffs++;
        clean = false;
      }
    }

    // Rule 17 + decision 6: legacy ACTIVE loans that are fully paid become CLOSED after replay.
    const legacyFullyPaid = legacyOutstanding <= 0.01 && legPaid >= legTotal - 0.01;
    const expectedSt = st === 'FORECLOSED'
      ? 'FORECLOSED'
      : (st === 'COMPLETED' || st === 'CLOSED' || legacyFullyPaid ? 'CLOSED' : 'OPEN');
    const actualSt = (na.status === 'CLOSED' || na.status === 'FORECLOSED') ? na.status : 'OPEN';
    if (expectedSt !== actualSt) {
      bump((await recordDiff(pool, runId, 'GROUP', 'LOAN_RECONCILE', legacyKey, 'status', st || 'ACTIVE', na.status)).status);
      loanDiffs++;
      clean = false;
    }

    if (clean) loansReconciled++;
  }

  // Whole group book totals & balanced journal (rule 18)
  if (Math.abs(sumLegacyPrincipal - sumNewPrincipal) > 0.01) {
    bump((await recordDiff(pool, runId, 'GROUP', 'BOOK_TOTAL', 'ALL', 'sum_principal',
      sumLegacyPrincipal.toFixed(2), sumNewPrincipal.toFixed(2))).status);
  }
  if (Math.abs(sumLegacyReceipts - sumNewReceipts) > 0.01) {
    bump((await recordDiff(pool, runId, 'GROUP', 'BOOK_TOTAL', 'ALL', 'sum_receipts',
      sumLegacyReceipts.toFixed(2), sumNewReceipts.toFixed(2))).status);
  }
  if (Math.abs(sumLegacyOutstanding - sumNewOutstanding) > 0.01) {
    bump((await recordDiff(pool, runId, 'GROUP', 'BOOK_TOTAL', 'ALL', 'sum_outstanding',
      sumLegacyOutstanding.toFixed(2), sumNewOutstanding.toFixed(2))).status);
  }

  const [[jrnl]] = await pool.query(
    `SELECT COALESCE(SUM(CASE WHEN direction = 'DEBIT' THEN amount ELSE 0 END), 0) AS dr,
            COALESCE(SUM(CASE WHEN direction = 'CREDIT' THEN amount ELSE 0 END), 0) AS cr
       FROM sn_group.journal_line`
  );
  const groupJournalDr = Number(jrnl.dr || 0);
  const groupJournalCr = Number(jrnl.cr || 0);
  const groupJournalBalanced = Math.abs(groupJournalDr - groupJournalCr) <= 0.01;
  if (!groupJournalBalanced) {
    bump((await recordDiff(pool, runId, 'GROUP', 'JOURNAL', 'ALL', 'debit_vs_credit',
      groupJournalDr.toFixed(2), groupJournalCr.toFixed(2))).status);
  }

  // Rule 18 table count lines (applications by status, loans, receipts, penalties, foreclosures)
  const appStatusByLegacyId = new Map();
  const groupAppsByStatusLegacy = { IN_PROGRESS: 0, REJECTED: 0, DISBURSED: 0 };
  const skippedByAppStatus = { IN_PROGRESS: 0, REJECTED: 0, DISBURSED: 0 };
  for (const ml of legacyLoans) {
    const legSt = String(ml.legacy_status || '').trim().toUpperCase();
    const mappedAppSt = legSt === 'APPLIED' ? 'IN_PROGRESS' : legSt === 'REJECTED' ? 'REJECTED' : 'DISBURSED';
    appStatusByLegacyId.set(`ML-${ml.id}`, mappedAppSt);
    groupAppsByStatusLegacy[mappedAppSt]++;
  }
  for (const qk of quarantinedKeys) {
    const mapped = appStatusByLegacyId.get(qk);
    if (mapped) skippedByAppStatus[mapped]++;
  }
  const [newAppStatusRows] = await pool.query(
    `SELECT status, COUNT(*) AS cnt FROM sn_group.member_loan_application WHERE migrated_from IS NOT NULL GROUP BY status`
  );
  const groupAppsByStatusMigrated = { IN_PROGRESS: 0, APPROVED: 0, REJECTED: 0, DISBURSED: 0 };
  for (const r of newAppStatusRows) {
    groupAppsByStatusMigrated[String(r.status)] = Number(r.cnt);
  }
  for (const stKey of ['IN_PROGRESS', 'REJECTED', 'DISBURSED']) {
    const expected = groupAppsByStatusLegacy[stKey] - skippedByAppStatus[stKey];
    if (expected !== groupAppsByStatusMigrated[stKey]) {
      bump((await recordDiff(pool, runId, 'GROUP', 'COUNT', 'ALL', `apps_${stKey.toLowerCase()}`,
        String(expected), String(groupAppsByStatusMigrated[stKey]))).status);
    }
  }

  const migratedCodes = new Set(
    legacyLoans.filter((ml) => newByLegacyId.has(String(ml.id))).map((ml) => String(ml.member_loan_id || `ML-${ml.id}`))
  );
  const migratedCodeList = [...migratedCodes];
  const codePlaceholders = migratedCodeList.map(() => '?').join(', ');

  let groupReceiptsLegacy = 0;
  if (migratedCodeList.length) {
    if (hasRcpt) {
      const rCols = await columnSet(pool, 'sn_legacy', 'loan_collection_receipt');
      const rAmtCol = pickCol(rCols, 'total_amount', 'amount');
      if (rAmtCol) {
        const [[rr]] = await pool.query(
          `SELECT COUNT(*) AS cnt FROM sn_legacy.loan_collection_receipt WHERE member_loan_id IN (${codePlaceholders}) AND COALESCE(${rAmtCol}, 0) > 0`,
          migratedCodeList
        );
        groupReceiptsLegacy += Number(rr.cnt || 0);
      }
    }
    if (hasColl) {
      const cCols = await columnSet(pool, 'sn_legacy', 'loan_collection');
      const amtCol = pickCol(cCols, 'collected_amount', 'amount');
      if (amtCol) {
        if (cCols.has('receipt_id')) {
          const [[cr]] = await pool.query(
            `SELECT COUNT(*) AS cnt FROM sn_legacy.loan_collection WHERE member_loan_id IN (${codePlaceholders}) AND (receipt_id IS NULL OR receipt_id = '') AND COALESCE(${amtCol}, 0) > 0`,
            migratedCodeList
          );
          groupReceiptsLegacy += Number(cr.cnt || 0);
        } else {
          const [[cr]] = await pool.query(
            `SELECT COUNT(*) AS cnt FROM sn_legacy.loan_collection lc
              WHERE lc.member_loan_id IN (${codePlaceholders}) AND COALESCE(lc.${amtCol}, 0) > 0
                AND NOT EXISTS (SELECT 1 FROM sn_legacy.loan_collection_receipt r WHERE r.member_loan_id = lc.member_loan_id)`,
            migratedCodeList
          );
          groupReceiptsLegacy += Number(cr.cnt || 0);
        }
      }
    }
  }
  const [[recMigRow]] = await pool.query(
    `SELECT COUNT(*) AS cnt FROM sn_group.loan_receipt r
       LEFT JOIN sn_group.foreclosure f ON f.receipt_id = r.id
      WHERE r.migrated_from IS NOT NULL AND f.id IS NULL`
  );
  const groupReceiptsMigrated = Number(recMigRow.cnt || 0);
  if (groupReceiptsLegacy !== groupReceiptsMigrated) {
    bump((await recordDiff(pool, runId, 'GROUP', 'COUNT', 'ALL', 'receipts',
      String(groupReceiptsLegacy), String(groupReceiptsMigrated))).status);
  }

  let groupPenaltiesLegacy = 0;
  if (hasPen && migratedCodeList.length) {
    const [[pr]] = await pool.query(
      `SELECT COUNT(*) AS cnt FROM sn_legacy.loan_penalty WHERE member_loan_id IN (${codePlaceholders}) AND COALESCE(penalty_amount, 0) > 0`,
      migratedCodeList
    );
    groupPenaltiesLegacy = Number(pr.cnt || 0);
  }
  const [[penMigRow]] = await pool.query(
    `SELECT COUNT(*) AS cnt
       FROM sn_group.loan_charge c
       JOIN sn_group.loan_account la ON la.id = c.loan_id
      WHERE la.migrated_from IS NOT NULL
        AND c.charge_type = 'PENALTY'
        AND c.reason LIKE '%[MIG:%]'`
  );
  const groupPenaltiesMigrated = Number(penMigRow.cnt || 0);
  if (groupPenaltiesLegacy !== groupPenaltiesMigrated) {
    bump((await recordDiff(pool, runId, 'GROUP', 'COUNT', 'ALL', 'penalties',
      String(groupPenaltiesLegacy), String(groupPenaltiesMigrated))).status);
  }

  let groupForeclosuresLegacy = 0;
  const migratedForeclosedCodes = legacyLoans
    .filter((ml) => newByLegacyId.has(String(ml.id)) && String(ml.legacy_status || '').trim().toUpperCase() === 'FORECLOSED')
    .map((ml) => String(ml.member_loan_id || `ML-${ml.id}`));
  if (hasFcl && migratedForeclosedCodes.length) {
    const fPlaceholders = migratedForeclosedCodes.map(() => '?').join(', ');
    const [[fr]] = await pool.query(
      `SELECT COUNT(DISTINCT member_loan_id) AS cnt FROM sn_legacy.loan_foreclosure WHERE member_loan_id IN (${fPlaceholders})`,
      migratedForeclosedCodes
    );
    groupForeclosuresLegacy = Number(fr.cnt || 0);
  }
  const [[fclMigRow]] = await pool.query(
    `SELECT COUNT(*) AS cnt FROM sn_group.foreclosure f
       JOIN sn_group.loan_account la ON la.id = f.loan_id
      WHERE la.migrated_from IS NOT NULL`
  );
  const groupForeclosuresMigrated = Number(fclMigRow.cnt || 0);
  if (groupForeclosuresLegacy !== groupForeclosuresMigrated) {
    bump((await recordDiff(pool, runId, 'GROUP', 'COUNT', 'ALL', 'foreclosures',
      String(groupForeclosuresLegacy), String(groupForeclosuresMigrated))).status);
  }

  const groupLoansQuarantinedDisbursed = skippedByAppStatus.DISBURSED;
  if (loansChecked - groupLoansQuarantinedDisbursed !== newAccounts.length) {
    bump((await recordDiff(pool, runId, 'GROUP', 'COUNT', 'ALL', 'loans',
      String(loansChecked - groupLoansQuarantinedDisbursed), String(newAccounts.length))).status);
  }

  // §5 "Data from legacy": tele_verification count per application, processing_fee sum received,
  // and disbursement sum = sum of principal.
  const [migratedAppRows] = await pool.query(
    `SELECT id, migrated_from, application_number FROM sn_group.member_loan_application WHERE migrated_from IS NOT NULL ORDER BY id`
  );
  const migratedAppCodeList = migratedAppRows.map((a) => String(a.application_number));

  let groupTeleVerifLegacy = 0;
  let groupTeleVerifMigrated = 0;
  const hasTele = await tableExists(pool, 'sn_legacy', 'loan_televerification');
  const legTvByCode = new Map();
  if (hasTele && migratedAppCodeList.length) {
    const [tvLegRows] = await pool.query(
      `SELECT member_loan_id, COUNT(*) AS cnt FROM sn_legacy.loan_televerification GROUP BY member_loan_id`
    );
    tvLegRows.forEach((r) => legTvByCode.set(String(r.member_loan_id), Number(r.cnt || 0)));
  }
  const [tvNewRows] = await pool.query(
    `SELECT application_id, COUNT(*) AS cnt FROM sn_group.tele_verification WHERE migrated_from IS NOT NULL GROUP BY application_id`
  );
  const newTvByAppId = new Map(tvNewRows.map((r) => [Number(r.application_id), Number(r.cnt || 0)]));
  for (const app of migratedAppRows) {
    const lCnt = legTvByCode.get(String(app.application_number)) || 0;
    const nCnt = newTvByAppId.get(Number(app.id)) || 0;
    groupTeleVerifLegacy += lCnt;
    groupTeleVerifMigrated += nCnt;
    if (lCnt !== nCnt) {
      bump((await recordDiff(pool, runId, 'GROUP', 'COUNT', `ML-${app.migrated_from}`,
        'tele_verifications', String(lCnt), String(nCnt))).status);
    }
  }

  let groupProcessingFeeReceivedLegacy = 0;
  const hasFee = await tableExists(pool, 'sn_legacy', 'loan_processing_fee');
  if (hasFee && migratedAppCodeList.length) {
    const fCols = await columnSet(pool, 'sn_legacy', 'loan_processing_fee');
    const feePaidCol = pickCol(fCols, 'fee_amount_received', 'amount_received', 'amount_paid', 'paid_amount');
    if (feePaidCol) {
      const [skippedFeeRows] = await pool.query(
        `SELECT DISTINCT legacy_key FROM sn_legacy.migration_diff
          WHERE run_id = (SELECT COALESCE(MAX(id), 0) FROM sn_legacy.migration_run WHERE step_name = '04b-group-loans-replay')
            AND entity_kind = 'PROCESSING_FEE_SKIPPED'`
      );
      const skippedFeeKeys = new Set(skippedFeeRows.map((r) => String(r.legacy_key)));
      const migratedCodeByLegacyKey = new Map(migratedAppRows.map((a) => [`ML-${a.migrated_from}`, String(a.application_number)]));
      const eligibleAppCodes = [...migratedCodeByLegacyKey.entries()]
        .filter(([k]) => !skippedFeeKeys.has(k))
        .map(([, code]) => code);
      if (eligibleAppCodes.length) {
        const feePh = eligibleAppCodes.map(() => '?').join(', ');
        const [[feeLeg]] = await pool.query(
          `SELECT COALESCE(SUM(COALESCE(f.${feePaidCol}, 0)), 0) AS amt
             FROM sn_legacy.loan_processing_fee f
             JOIN (
               SELECT member_loan_id, MAX(id) AS max_id
                 FROM sn_legacy.loan_processing_fee
                WHERE member_loan_id IN (${feePh})
                GROUP BY member_loan_id
             ) latest ON latest.max_id = f.id`,
          eligibleAppCodes
        );
        groupProcessingFeeReceivedLegacy = Number(feeLeg.amt || 0);
      }
    }
  }
  const [[feeNewRow]] = await pool.query(
    `SELECT COALESCE(SUM(amount_paid), 0) AS amt FROM sn_group.processing_fee WHERE migrated_from IS NOT NULL`
  );
  const groupProcessingFeeReceivedMigrated = Number(feeNewRow.amt || 0);
  if (Math.abs(groupProcessingFeeReceivedLegacy - groupProcessingFeeReceivedMigrated) > 0.01) {
    bump((await recordDiff(pool, runId, 'GROUP', 'BOOK_TOTAL', 'ALL', 'processing_fee_received',
      groupProcessingFeeReceivedLegacy.toFixed(2), groupProcessingFeeReceivedMigrated.toFixed(2))).status);
  }

  const [[disbRow]] = await pool.query(
    `SELECT COUNT(*) AS cnt, COALESCE(SUM(disbursed_amount), 0) AS amt FROM sn_group.disbursement WHERE migrated_from IS NOT NULL`
  );
  const groupDisbursementsMigrated = Number(disbRow.cnt || 0);
  const groupDisbursementSum = Number(disbRow.amt || 0);
  if (groupDisbursementsMigrated !== newAccounts.length) {
    bump((await recordDiff(pool, runId, 'GROUP', 'COUNT', 'ALL', 'disbursements',
      String(newAccounts.length), String(groupDisbursementsMigrated))).status);
  }
  if (Math.abs(groupDisbursementSum - sumNewPrincipal) > 0.01) {
    bump((await recordDiff(pool, runId, 'GROUP', 'BOOK_TOTAL', 'ALL', 'disbursement_principal',
      sumNewPrincipal.toFixed(2), groupDisbursementSum.toFixed(2))).status);
  }

  return {
    groupAppsByStatusLegacy,
    groupAppsByStatusMigrated,
    groupLoansLegacy: loansChecked,
    groupLoansChecked: loansChecked,
    groupLoansMigrated: newAccounts.length,
    groupLoansReconciled: loansReconciled,
    groupLoanDiffs: loanDiffs,
    groupReceiptsLegacy,
    groupReceiptsMigrated,
    groupPenaltiesLegacy,
    groupPenaltiesMigrated,
    groupForeclosuresLegacy,
    groupForeclosuresMigrated,
    groupTeleVerifLegacy,
    groupTeleVerifMigrated,
    groupProcessingFeeReceivedLegacy: Number(groupProcessingFeeReceivedLegacy.toFixed(2)),
    groupProcessingFeeReceivedMigrated: Number(groupProcessingFeeReceivedMigrated.toFixed(2)),
    groupDisbursementsMigrated,
    groupDisbursementSum: Number(groupDisbursementSum.toFixed(2)),
    groupSumPrincipal: Number(sumNewPrincipal.toFixed(2)),
    groupSumReceipts: Number(sumNewReceipts.toFixed(2)),
    groupSumLegacyOutstanding: Number(sumLegacyOutstanding.toFixed(2)),
    groupSumOutstanding: Number(sumNewOutstanding.toFixed(2)),
    groupJournalBalanced
  };
}

module.exports = { compareGroupMasters, compareGroupLoans };
