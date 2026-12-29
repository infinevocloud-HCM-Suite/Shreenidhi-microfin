const { formatLocationCode, StepError } = require('./db');

async function recordDiff(pool, runId, loanType, entityKind, legacyKey, figure, legacyVal, newVal, extraDiff = null) {
  const [dec] = await pool.query(
    `SELECT chosen_source, chosen_value, reason
       FROM sn_legacy.migration_decision
      WHERE loan_type = ? AND entity_kind = ? AND legacy_key = ? AND figure = ?`,
    [loanType, entityKind, legacyKey, figure]
  );
  const status = dec.length ? 'RESOLVED' : 'OPEN';
  const chosenSource = dec.length ? dec[0].chosen_source : null;
  const reason = dec.length ? dec[0].reason : null;
  const diff = extraDiff || `${legacyVal ?? 'NULL'} vs ${newVal ?? 'NULL'}`;

  await pool.execute(
    `INSERT INTO sn_legacy.migration_diff
       (run_id, loan_type, entity_kind, legacy_key, figure, legacy_value, new_value, difference, status, chosen_source, reason)
     VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)`,
    [runId, loanType, entityKind, legacyKey, figure, String(legacyVal ?? ''), String(newVal ?? ''), diff, status, chosenSource, reason]
  );
  return { status, decision: dec[0] || null };
}

async function upsertIdMap(conn, entityKind, legacyId, legacyCode, targetSchema, targetTable, targetId) {
  await conn.execute(
    `INSERT INTO sn_legacy.migration_id_map
       (entity_kind, legacy_id, legacy_code, target_schema, target_table, target_id, updated_at)
     VALUES (?, ?, ?, ?, ?, ?, NOW(3))
     ON DUPLICATE KEY UPDATE
       legacy_code = VALUES(legacy_code),
       target_schema = VALUES(target_schema),
       target_table = VALUES(target_table),
       target_id = VALUES(target_id),
       updated_at = NOW(3)`,
    [entityKind, Number(legacyId), legacyCode ? String(legacyCode).slice(0, 64) : null, targetSchema, targetTable, Number(targetId)]
  );
}

async function getProductSnapshot(conn, code) {
  const [prods] = await conn.query(
    `SELECT id, loan_type, code, interest_rate, rate_basis, max_amount, processing_fee_percent, grace_days
       FROM sn_core.loan_product WHERE code = ?`,
    [code]
  );
  if (!prods.length) return null;
  const p = prods[0];
  const [penalties] = await conn.query(
    `SELECT rule_type, amount, grace_days FROM sn_core.penalty_rule WHERE product_id = ?`,
    [p.id]
  );
  const [ranges] = await conn.query(
    `SELECT min_amount, max_amount, tenures_months, sort_order
       FROM sn_core.loan_product_range WHERE product_id = ? ORDER BY sort_order`,
    [p.id]
  );
  const [settings] = await conn.query(
    `SELECT setting_key, setting_value FROM sn_core.app_setting WHERE setting_key IN ('golive.business_date', 'golive.group_date') ORDER BY setting_key`
  );
  return {
    code: p.code,
    interestRate: String(p.interest_rate),
    rateBasis: p.rate_basis,
    maxAmount: String(p.max_amount),
    processingFeePercent: String(p.processing_fee_percent),
    graceDays: Number(p.grace_days),
    penalty: penalties[0] ? { ruleType: penalties[0].rule_type, amount: String(penalties[0].amount), graceDays: Number(penalties[0].grace_days) } : null,
    ranges: ranges.map((r) => ({ min: String(r.min_amount), max: String(r.max_amount), tenures: r.tenures_months, sortOrder: Number(r.sort_order) })),
    goLiveDates: Object.fromEntries(settings.map((s) => [s.setting_key, s.setting_value]))
  };
}

async function syncProductFromLegacy(conn, legacyType, productCode, goLiveKey) {
  const [lsRows] = await conn.query(
    `SELECT default_interest_rate, default_interest_basis, max_loan_amount, processing_fee_percent,
            penalty_amount, grace_days, go_live_date, penalty_job_start_month
       FROM sn_legacy.loan_settings WHERE loan_type = ?`,
    [legacyType]
  );
  if (!lsRows.length) return { updated: false, penaltyJobStartMonth: null };
  const ls = lsRows[0];

  const [prodRows] = await conn.query(`SELECT id FROM sn_core.loan_product WHERE code = ?`, [productCode]);
  if (!prodRows.length) throw new StepError(`Seeded product ${productCode} missing from sn_core.loan_product.`);
  const productId = prodRows[0].id;

  await conn.execute(
    `UPDATE sn_core.loan_product
        SET interest_rate = ?, rate_basis = ?, max_amount = ?, processing_fee_percent = ?,
            grace_days = ?, updated_at = NOW(3), updated_by = 1
      WHERE id = ?`,
    [ls.default_interest_rate, String(ls.default_interest_basis).toUpperCase(), ls.max_loan_amount, ls.processing_fee_percent, ls.grace_days, productId]
  );

  await conn.execute(
    `UPDATE sn_core.penalty_rule
        SET amount = ?, grace_days = ?, updated_at = NOW(3), updated_by = 1
      WHERE product_id = ?`,
    [ls.penalty_amount, ls.grace_days, productId]
  );

  const [ranges] = await conn.query(
    `SELECT r.id, r.from_amount, r.to_amount, r.sort_order,
            GROUP_CONCAT(t.tenure_months ORDER BY t.tenure_months ASC SEPARATOR ',') AS tenures
       FROM sn_legacy.loan_amount_range r
       JOIN sn_legacy.loan_amount_range_tenure t ON t.range_id = r.id
      WHERE r.loan_type = ?
      GROUP BY r.id, r.from_amount, r.to_amount, r.sort_order
      ORDER BY r.sort_order`,
    [legacyType]
  );

  if (ranges.length > 0) {
    await conn.execute(`DELETE FROM sn_core.loan_product_range WHERE product_id = ?`, [productId]);
    for (const r of ranges) {
      await conn.execute(
        `INSERT INTO sn_core.loan_product_range
           (product_id, min_amount, max_amount, tenures_months, sort_order, created_at, created_by)
         VALUES (?, ?, ?, ?, ?, NOW(3), 1)`,
        [productId, r.from_amount, r.to_amount, r.tenures, r.sort_order]
      );
    }
  }

  await conn.execute(
    `UPDATE sn_core.app_setting
        SET setting_value = ?, updated_at = NOW(3), updated_by = 1
      WHERE setting_key = ?`,
    [ls.go_live_date ? String(ls.go_live_date) : null, goLiveKey]
  );

  return { updated: true, penaltyJobStartMonth: ls.penalty_job_start_month || null, rangeCount: ranges.length };
}

async function syncSettingsWithAudit(conn, loanType = 'all') {
  const syncBusiness = loanType === 'business' || loanType === 'all';
  const syncGroup = loanType === 'group' || loanType === 'all';
  const beforeSnapshot = {
    ...(syncBusiness ? { BL_STD: await getProductSnapshot(conn, 'BL-STD') } : {}),
    ...(syncGroup ? { GL_STD: await getProductSnapshot(conn, 'GL-STD') } : {})
  };

  const bl = syncBusiness ? await syncProductFromLegacy(conn, 'business', 'BL-STD', 'golive.business_date') : { updated: false, penaltyJobStartMonth: null };
  const gl = syncGroup ? await syncProductFromLegacy(conn, 'group', 'GL-STD', 'golive.group_date') : { updated: false, penaltyJobStartMonth: null };

  const afterSnapshot = {
    ...(syncBusiness ? { BL_STD: await getProductSnapshot(conn, 'BL-STD') } : {}),
    ...(syncGroup ? { GL_STD: await getProductSnapshot(conn, 'GL-STD') } : {}),
    penaltyJobStartMonth: {
      ...(syncBusiness ? { business: bl.penaltyJobStartMonth } : {}),
      ...(syncGroup ? { group: gl.penaltyJobStartMonth } : {})
    }
  };

  let auditWritten = 0;
  const beforeComparable = JSON.stringify({
    ...(syncBusiness ? { BL_STD: beforeSnapshot.BL_STD } : {}),
    ...(syncGroup ? { GL_STD: beforeSnapshot.GL_STD } : {})
  });
  const afterComparable = JSON.stringify({
    ...(syncBusiness ? { BL_STD: afterSnapshot.BL_STD } : {}),
    ...(syncGroup ? { GL_STD: afterSnapshot.GL_STD } : {})
  });
  if (beforeComparable !== afterComparable) {
    const [existingAudit] = await conn.query(
      `SELECT COUNT(*) AS cnt FROM sn_core.audit_log
        WHERE schema_name = 'sn_core' AND table_name = 'loan_product' AND action = 'SETTING'
          AND reason = 'legacy settings imported' AND JSON_UNQUOTE(JSON_EXTRACT(after_json, '$.BL_STD.interestRate')) = ?`,
      [afterSnapshot.BL_STD ? afterSnapshot.BL_STD.interestRate : '']
    );
    if (Number(existingAudit[0].cnt) === 0) {
      const targetCode = syncBusiness ? 'BL-STD' : 'GL-STD';
      const [prod] = await conn.query(`SELECT id FROM sn_core.loan_product WHERE code = ?`, [targetCode]);
      await conn.execute(
        `INSERT INTO sn_core.audit_log
           (at, user_id, schema_name, table_name, row_id, action, before_json, after_json, reason, created_at, created_by)
         VALUES (NOW(3), 1, 'sn_core', 'loan_product', ?, 'SETTING', ?, ?, 'legacy settings imported', NOW(3), 1)`,
        [prod[0].id, JSON.stringify(beforeSnapshot), JSON.stringify(afterSnapshot)]
      );
      auditWritten = 1;
    }
  }

  return {
    businessProductUpdated: bl.updated,
    groupProductUpdated: gl.updated,
    auditWritten
  };
}

async function copyLocations(conn, pool, runId, { sampleLimit = null, recordIdMap = false } = {}) {
  const limitSql = sampleLimit != null ? ` LIMIT ?` : '';
  const limitArgs = sampleLimit != null ? [sampleLimit] : [];

  const [states] = await conn.query(`SELECT id, state_id, state_name FROM sn_legacy.states ORDER BY id${limitSql}`, limitArgs);
  const stateIdMap = new Map();
  let statesCopied = 0;
  let conflicts = 0;
  let firstTargetStateId = null;

  for (const s of states) {
    const code = formatLocationCode(s.state_id, 'S', s.id, 2);
    const name = String(s.state_name).trim();
    const [dup] = await conn.query(`SELECT id, code FROM sn_core.state WHERE LOWER(TRIM(name)) = LOWER(?) AND code <> ?`, [name, code]);
    if (dup.length) {
      const { status } = await recordDiff(pool, runId, 'CORE', 'STATE_CONFLICT', code, 'name', name, dup[0].code, 'DUPLICATE_NAME');
      if (status === 'OPEN') conflicts++;
      continue;
    }
    await conn.execute(
      `INSERT INTO sn_core.state (code, name, active, created_at, created_by)
       VALUES (?, ?, 1, NOW(3), 1)
       ON DUPLICATE KEY UPDATE name = VALUES(name), updated_at = NOW(3), updated_by = 1`,
      [code, name]
    );
    const [row] = await conn.query(`SELECT id FROM sn_core.state WHERE code = ?`, [code]);
    const targetId = Number(row[0].id);
    stateIdMap.set(Number(s.id), targetId);
    if (!firstTargetStateId) firstTargetStateId = targetId;
    if (recordIdMap) await upsertIdMap(conn, 'STATE', s.id, code, 'sn_core', 'state', targetId);
    statesCopied++;
  }

  const [regions] = await conn.query(`SELECT id, region_id, region_name, state_id FROM sn_legacy.region ORDER BY id${limitSql}`, limitArgs);
  const regionIdMap = new Map();
  const regionCodeToId = new Map();
  let regionsCopied = 0;

  for (const r of regions) {
    const code = formatLocationCode(r.region_id, 'R', r.id, 3);
    const targetStateId = stateIdMap.get(Number(r.state_id));
    if (!targetStateId) {
      const { status } = await recordDiff(pool, runId, 'CORE', 'REGION_CONFLICT', code, 'state_id', String(r.state_id ?? 'NULL'), 'SKIPPED', 'MISSING_STATE');
      if (status === 'OPEN') conflicts++;
      continue;
    }
    const name = String(r.region_name).trim();
    const [dup] = await conn.query(
      `SELECT id, code FROM sn_core.region WHERE state_id = ? AND LOWER(TRIM(name)) = LOWER(?) AND code <> ?`,
      [targetStateId, name, code]
    );
    if (dup.length) {
      const { status } = await recordDiff(pool, runId, 'CORE', 'REGION_CONFLICT', code, 'name', name, dup[0].code, 'DUPLICATE_NAME');
      if (status === 'OPEN') conflicts++;
      continue;
    }
    await conn.execute(
      `INSERT INTO sn_core.region (state_id, code, name, active, created_at, created_by)
       VALUES (?, ?, ?, 1, NOW(3), 1)
       ON DUPLICATE KEY UPDATE state_id = VALUES(state_id), name = VALUES(name), updated_at = NOW(3), updated_by = 1`,
      [targetStateId, code, name]
    );
    const [row] = await conn.query(`SELECT id FROM sn_core.region WHERE code = ?`, [code]);
    const targetId = Number(row[0].id);
    regionIdMap.set(Number(r.id), targetId);
    regionCodeToId.set(code, targetId);
    if (recordIdMap) await upsertIdMap(conn, 'REGION', r.id, code, 'sn_core', 'region', targetId);
    regionsCopied++;
  }

  // Load any explicit BRANCH_REGION decisions so NULL-region branches can map to chosen regions
  const [regionDecisions] = await pool.query(
    `SELECT legacy_key, chosen_value
       FROM sn_legacy.migration_decision
      WHERE loan_type = 'CORE' AND entity_kind = 'BRANCH_REGION' AND figure = 'region_code' AND chosen_source = 'MANUAL'`
  );
  const branchRegionOverrides = new Map(regionDecisions.map((d) => [String(d.legacy_key).trim().toUpperCase(), String(d.chosen_value || '').trim().toUpperCase()]));

  const [branches] = await conn.query(`SELECT id, branch_id, branch_name, region_id, loan_type FROM sn_legacy.branch ORDER BY id${limitSql}`, limitArgs);
  const branchIdMap = new Map();
  let branchesCopied = 0;
  let unassignedRegionCreated = false;
  let branchRegionOverridden = 0;

  for (const b of branches) {
    const code = formatLocationCode(b.branch_id, 'B', b.id, 3);
    let targetRegionId = b.region_id == null ? null : regionIdMap.get(Number(b.region_id));
    if (b.region_id == null) {
      const chosenCode = branchRegionOverrides.get(code);
      if (chosenCode && regionCodeToId.has(chosenCode)) {
        targetRegionId = regionCodeToId.get(chosenCode);
        branchRegionOverridden++;
      } else {
        if (!firstTargetStateId) {
          const { status } = await recordDiff(pool, runId, 'CORE', 'BRANCH_CONFLICT', code, 'region_id', 'NULL', 'SKIPPED', 'MISSING_STATE');
          if (status === 'OPEN') conflicts++;
          continue;
        }
        await conn.execute(
          `INSERT INTO sn_core.region (state_id, code, name, active, created_at, created_by)
           VALUES (?, 'R000', 'Unassigned', 1, NOW(3), 1)
           ON DUPLICATE KEY UPDATE updated_at = NOW(3), updated_by = 1`,
          [firstTargetStateId]
        );
        const [unassignedRow] = await conn.query(`SELECT id FROM sn_core.region WHERE code = 'R000'`);
        targetRegionId = Number(unassignedRow[0].id);
        unassignedRegionCreated = true;
      }
    }
    if (!targetRegionId) {
      const { status } = await recordDiff(pool, runId, 'CORE', 'BRANCH_CONFLICT', code, 'region_id', String(b.region_id ?? 'NULL'), 'SKIPPED', 'MISSING_REGION');
      if (status === 'OPEN') conflicts++;
      continue;
    }

    const name = String(b.branch_name || code).trim();
    const loanType = String(b.loan_type || 'GROUP').trim().toUpperCase();
    const [dup] = await conn.query(
      `SELECT id, code FROM sn_core.branch WHERE region_id = ? AND LOWER(TRIM(name)) = LOWER(?) AND loan_type = ? AND code <> ?`,
      [targetRegionId, name, loanType, code]
    );
    if (dup.length) {
      const { status } = await recordDiff(pool, runId, 'CORE', 'BRANCH_CONFLICT', code, 'name', name, dup[0].code, 'DUPLICATE_NAME');
      if (status === 'OPEN') conflicts++;
      continue;
    }
    await conn.execute(
      `INSERT INTO sn_core.branch (region_id, code, name, loan_type, active, created_at, created_by)
       VALUES (?, ?, ?, ?, 1, NOW(3), 1)
       ON DUPLICATE KEY UPDATE region_id = VALUES(region_id), name = VALUES(name), loan_type = VALUES(loan_type), updated_at = NOW(3), updated_by = 1`,
      [targetRegionId, code, name, loanType]
    );
    const [row] = await conn.query(`SELECT id FROM sn_core.branch WHERE code = ?`, [code]);
    const targetId = Number(row[0].id);
    branchIdMap.set(Number(b.id), { id: targetId, code, loanType });
    if (recordIdMap) await upsertIdMap(conn, 'BRANCH', b.id, code, 'sn_core', 'branch', targetId);
    branchesCopied++;
  }

  return {
    counts: {
      statesCopied,
      regionsCopied,
      branchesCopied,
      unassignedRegionCreated,
      branchRegionOverridden,
      conflicts
    },
    maps: {
      stateIdMap,
      regionIdMap,
      branchIdMap
    }
  };
}

module.exports = {
  recordDiff,
  upsertIdMap,
  getProductSnapshot,
  syncProductFromLegacy,
  syncSettingsWithAudit,
  copyLocations
};
