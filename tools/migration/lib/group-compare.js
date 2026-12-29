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
    groupNomineesMigrated: Number(nomNew.cnt),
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
      const emiAppSel = rCols.has('emi_applied') ? 'COALESCE(SUM(emi_applied), 0)' : 'NULL';
      const penAppSel = rCols.has('penalty_applied') ? 'COALESCE(SUM(penalty_applied), 0)' : 'NULL';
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
    const newOutstanding = Number(na.cached_outstanding || 0);

    sumLegacyPrincipal += legPrincipal;
    sumNewPrincipal += newPrincipal;
    sumLegacyReceipts += legPaid;
    sumNewReceipts += newPaid;
    sumNewOutstanding += newOutstanding;

    let clean = true;
    const moneyPairs = [
      ['principal', legPrincipal, newPrincipal],
      ['total_receivable', legTotal, newTotal],
      ['total_paid', legPaid, newPaid],
      ['net_penalty', legPen, newPen]
    ];
    if (legRcpt.emiPaid !== null && fclSettle === 0) {
      moneyPairs.push(['emi_paid', legRcpt.emiPaid, rStats.emiPaid]);
    }
    if (legRcpt.penPaid !== null && fclSettle === 0) {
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

    const expectedSt = st === 'FORECLOSED' ? 'FORECLOSED' : (st === 'COMPLETED' || st === 'CLOSED' ? 'CLOSED' : 'OPEN');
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

  return {
    groupLoansChecked: loansChecked,
    groupLoansMigrated: newAccounts.length,
    groupLoansReconciled: loansReconciled,
    groupLoanDiffs: loanDiffs,
    groupSumPrincipal: Number(sumNewPrincipal.toFixed(2)),
    groupSumReceipts: Number(sumNewReceipts.toFixed(2)),
    groupSumOutstanding: Number(sumNewOutstanding.toFixed(2)),
    groupJournalBalanced
  };
}

module.exports = { compareGroupMasters, compareGroupLoans };
