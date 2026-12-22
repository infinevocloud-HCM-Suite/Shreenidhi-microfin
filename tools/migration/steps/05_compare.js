const { startRun, finishRun, formatLocationCode } = require('../lib/db');

async function recordDiff(pool, runId, loanType, entityKind, legacyKey, figure, legacyVal, newVal) {
  const [dec] = await pool.query(
    `SELECT chosen_source, chosen_value, reason
       FROM sn_legacy.migration_decision
      WHERE loan_type = ? AND entity_kind = ? AND legacy_key = ? AND figure = ?`,
    [loanType, entityKind, legacyKey, figure]
  );
  const status = dec.length ? 'RESOLVED' : 'OPEN';
  const chosenSource = dec.length ? dec[0].chosen_source : null;
  const reason = dec.length ? dec[0].reason : null;
  const diff = `${legacyVal ?? 'NULL'} vs ${newVal ?? 'NULL'}`;

  await pool.execute(
    `INSERT INTO sn_legacy.migration_diff
       (run_id, loan_type, entity_kind, legacy_key, figure, legacy_value, new_value, difference, status, chosen_source, reason)
     VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)`,
    [runId, loanType, entityKind, legacyKey, figure, String(legacyVal ?? ''), String(newVal ?? ''), diff, status, chosenSource, reason]
  );
  return status;
}

async function run({ pool, opts }) {
  const runId = await startRun(pool, '05-compare', opts.mode);
  try {
    let openDiffs = 0;
    let resolvedDiffs = 0;
    const bump = (st) => { if (st === 'OPEN') openDiffs++; else resolvedDiffs++; };

    // 1. Compare loan_settings vs sn_core.loan_product
    const [legacySettings] = await pool.query(`SELECT * FROM sn_legacy.loan_settings`);
    for (const ls of legacySettings) {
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
        bump(await recordDiff(pool, runId, ls.loan_type.toUpperCase(), 'PRODUCT', productCode, 'exists', '1', '0'));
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
          bump(await recordDiff(pool, runId, ls.loan_type.toUpperCase(), 'PRODUCT', productCode, fig, lv, nv));
        }
      }
    }

    // 2. Compare sampled states/regions/branches presence
    const [states] = await pool.query(`SELECT id, state_id FROM sn_legacy.states ORDER BY id LIMIT ?`, [opts.sampleLimit]);
    for (const s of states) {
      const code = formatLocationCode(s.state_id, 'S', s.id, 2);
      const [found] = await pool.query(`SELECT id FROM sn_core.state WHERE code = ?`, [code]);
      if (!found.length) bump(await recordDiff(pool, runId, 'CORE', 'STATE', code, 'present', '1', '0'));
    }

    const [branches] = await pool.query(`SELECT id, branch_id FROM sn_legacy.branch ORDER BY id LIMIT ?`, [opts.sampleLimit]);
    for (const b of branches) {
      const code = formatLocationCode(b.branch_id, 'B', b.id, 3);
      const [found] = await pool.query(`SELECT id FROM sn_core.branch WHERE code = ?`, [code]);
      if (!found.length) bump(await recordDiff(pool, runId, 'CORE', 'BRANCH', code, 'present', '1', '0'));
    }

    // Include conflicts recorded earlier in this trial pipeline
    const [priorOpen] = await pool.query(
      `SELECT COUNT(*) AS cnt FROM sn_legacy.migration_diff WHERE status = 'OPEN' AND run_id IN (SELECT MAX(id) FROM sn_legacy.migration_run WHERE step_name = '03-trial-masters')`
    );

    const counts = {
      settingsChecked: legacySettings.length,
      sampleStatesChecked: states.length,
      sampleBranchesChecked: branches.length,
      openDiffsInCompare: openDiffs,
      resolvedDiffsInCompare: resolvedDiffs,
      priorMasterConflictsOpen: Number(priorOpen[0].cnt)
    };
    await finishRun(pool, runId, 'SUCCESS', counts);
    return { runId, status: 'PASS', counts };
  } catch (err) {
    await finishRun(pool, runId, 'FAILED', null, err.message);
    throw err;
  }
}

module.exports = { run };
