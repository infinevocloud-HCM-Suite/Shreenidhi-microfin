const { startRun, finishRun, formatLocationCode } = require('../lib/db');
const { recordDiff } = require('../lib/masters-sync');
const { normalizeAadhaar, normalizeIndianPhone, cleanText } = require('../lib/normalize');

async function compareLocationsAndSettings(pool, runId, opts, bump) {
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

  const limitSql = opts.mode === 'full' ? '' : ' LIMIT ?';
  const limitArgs = opts.mode === 'full' ? [] : [opts.sampleLimit];

  const [states] = await pool.query(`SELECT id, state_id FROM sn_legacy.states ORDER BY id${limitSql}`, limitArgs);
  for (const s of states) {
    const code = formatLocationCode(s.state_id, 'S', s.id, 2);
    const [found] = await pool.query(`SELECT id FROM sn_core.state WHERE code = ?`, [code]);
    if (!found.length) bump((await recordDiff(pool, runId, 'CORE', 'STATE', code, 'present', '1', '0')).status);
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
    sampleBranchesChecked: branches.length
  };
}

async function compareFullMastersAndPeople(pool, runId, bump) {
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

  let validCustomerCount = 0;
  for (const c of custRows) {
    if (normalizeAadhaar(c.aadhaar_number) && normalizeIndianPhone(c.phone) && cleanText(c.name, 120) && cleanText(c.address, 500)) {
      validCustomerCount++;
    }
  }

  return {
    rolesChecked: Number(roleRows[0].cnt),
    rolesMapped: Number(mappedRoles[0].cnt),
    legacyUsersChecked: Number(userRows[0].cnt),
    legacyUsersMapped: Number(mappedUsers[0].cnt),
    legacyCustomersChecked: custRows.length,
    validCustomersEstimated: validCustomerCount,
    customersMigrated: Number(targetCusts[0].cnt)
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

    const locCounts = await compareLocationsAndSettings(pool, runId, opts, bump);
    const fullCounts = opts.mode === 'full' ? await compareFullMastersAndPeople(pool, runId, bump) : {};

    const masterStepName = opts.mode === 'full' ? '03-masters' : '03-trial-masters';
    const [priorOpen] = await pool.query(
      `SELECT COUNT(*) AS cnt
         FROM sn_legacy.migration_diff
        WHERE status = 'OPEN'
          AND run_id = (SELECT COALESCE(MAX(id), 0) FROM sn_legacy.migration_run WHERE step_name = ?)`,
      [masterStepName]
    );

    const counts = {
      ...locCounts,
      ...fullCounts,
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
