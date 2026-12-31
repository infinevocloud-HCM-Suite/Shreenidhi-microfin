const fs = require('fs');
const path = require('path');
const { REPO_ROOT, StepError, startRun, finishRun, safeErrorText } = require('../lib/db');

// The version the target must be at: the highest Flyway file in this checkout (T-45 §8.2).
function expectedFlywayVersion() {
  const dir = path.join(REPO_ROOT, 'backend', 'src', 'main', 'resources', 'db', 'migration');
  const versions = fs.readdirSync(dir)
    .map((f) => /^V(\d+)__.+\.sql$/.exec(f))
    .filter(Boolean)
    .map((m) => Number(m[1]));
  if (!versions.length) throw new StepError('No Flyway files found in backend/src/main/resources/db/migration.');
  return Math.max(...versions);
}

async function safeCount(pool, sql) {
  const [rows] = await pool.query(sql);
  return Number(Object.values(rows[0])[0]);
}

async function tableSet(pool, schema) {
  const [rows] = await pool.query(
    `SELECT table_name AS tbl FROM information_schema.tables WHERE table_schema = ?`,
    [schema]
  );
  return new Set(rows.map((r) => String(r.tbl ?? r.TABLE_NAME ?? r.table_name).toLowerCase()));
}

async function columnSet(pool, schema, table) {
  const [rows] = await pool.query(
    `SELECT LOWER(column_name) AS col FROM information_schema.columns WHERE table_schema = ? AND table_name = ?`,
    [schema, table]
  );
  return new Set(rows.map((r) => String(r.col)));
}

const PART_B_TABLES = [
  'customer_file',
  'application_file',
  'loan_application',
  'guarantor',
  'tele_verification',
  'processing_fee',
  'shop_verification',
  'disbursement',
  'document_verification',
  'agent_loan_assignment'
];

const GROUP_PART_B_TABLES = [
  'member',
  'nominee',
  'member_file',
  'centre',
  'centre_agent',
  'centre_member',
  'centre_size_request',
  'member_loan_application',
  'loan_document',
  'tele_verification',
  'processing_fee',
  'disbursement'
];

async function findMissingPartBTables(pool, loanType = 'all') {
  const missing = [];
  if (loanType === 'business' || loanType === 'all') {
    const businessTables = await tableSet(pool, 'sn_business');
    for (const t of PART_B_TABLES) {
      if (!businessTables.has(t)) missing.push(`sn_business.${t}`);
    }
  }
  if (loanType === 'group' || loanType === 'all') {
    const groupTables = await tableSet(pool, 'sn_group');
    for (const t of GROUP_PART_B_TABLES) {
      if (!groupTables.has(t)) missing.push(`sn_group.${t}`);
    }
  }
  return missing;
}

async function computeGroupPreflightCounts(pool, legacyTables) {
  const out = {
    groupCentresCount: legacyTables.has('center')
      ? await safeCount(pool, `SELECT COUNT(*) FROM sn_legacy.center`)
      : 0,
    groupMembersCount: legacyTables.has('members')
      ? await safeCount(pool, `SELECT COUNT(*) FROM sn_legacy.members`)
      : 0,
    groupMembersInvalidAadhaar: 0,
    groupMembersDuplicateAadhaar: 0,
    groupLoansCount: legacyTables.has('member_loans')
      ? await safeCount(pool, `SELECT COUNT(*) FROM sn_legacy.member_loans`)
      : 0,
    groupLoansByStatus: {},
    groupLoansMissingBasis: 0,
    groupCollectionsWithoutReceipt: 0
  };
  if (legacyTables.has('members')) {
    const mCols = await columnSet(pool, 'sn_legacy', 'members');
    if (mCols.has('aadhaar_card_number')) {
      out.groupMembersInvalidAadhaar = await safeCount(
        pool,
        `SELECT COUNT(*) FROM sn_legacy.members WHERE aadhaar_card_number IS NULL OR REPLACE(REPLACE(TRIM(aadhaar_card_number), ' ', ''), '-', '') NOT REGEXP '^[0-9]{12}$'`
      );
      out.groupMembersDuplicateAadhaar = await safeCount(
        pool,
        `SELECT COUNT(*) FROM (SELECT REPLACE(REPLACE(TRIM(aadhaar_card_number), ' ', ''), '-', '') AS a FROM sn_legacy.members WHERE aadhaar_card_number IS NOT NULL AND TRIM(aadhaar_card_number) <> '' GROUP BY a HAVING COUNT(*) > 1) x`
      );
    }
  }
  if (legacyTables.has('member_loans')) {
    const mlCols = await columnSet(pool, 'sn_legacy', 'member_loans');
    const stCol = mlCols.has('status') ? 'status' : mlCols.has('loan_status') ? 'loan_status' : null;
    if (stCol) {
      const [rows] = await pool.query(
        `SELECT UPPER(COALESCE(${stCol}, 'UNKNOWN')) AS st, COUNT(*) AS cnt FROM sn_legacy.member_loans GROUP BY UPPER(COALESCE(${stCol}, 'UNKNOWN'))`
      );
      rows.forEach((r) => { out.groupLoansByStatus[r.st] = Number(r.cnt); });
    }
    if (mlCols.has('interest_basis')) {
      out.groupLoansMissingBasis = await safeCount(
        pool,
        `SELECT COUNT(*) FROM sn_legacy.member_loans WHERE interest_basis IS NULL OR TRIM(interest_basis) = ''`
      );
    }
  }
  if (legacyTables.has('loan_collection')) {
    const cCols = await columnSet(pool, 'sn_legacy', 'loan_collection');
    if (cCols.has('receipt_id')) {
      out.groupCollectionsWithoutReceipt = await safeCount(
        pool,
        `SELECT COUNT(*) FROM sn_legacy.loan_collection WHERE receipt_id IS NULL OR TRIM(receipt_id) = ''`
      );
    } else if (legacyTables.has('loan_collection_receipt')) {
      out.groupCollectionsWithoutReceipt = await safeCount(
        pool,
        `SELECT COUNT(*) FROM sn_legacy.loan_collection lc WHERE NOT EXISTS (SELECT 1 FROM sn_legacy.loan_collection_receipt lcr WHERE lcr.member_loan_id = lc.member_loan_id)`
      );
    } else {
      out.groupCollectionsWithoutReceipt = await safeCount(pool, `SELECT COUNT(*) FROM sn_legacy.loan_collection`);
    }
  }
  return out;
}

// T-14 spec §10: missing T-54 tables stop preflight whenever group steps can run (--loan-type group or all).
// Business-only runs need --require-part-b to stop on missing T-34 tables (T-45 behaviour kept).
function shouldRequirePartB(opts) {
  return Boolean(opts && (opts.requirePartB || (opts.loanType || 'all') !== 'business'));
}

async function run({ pool, opts }) {
  const runId = await startRun(pool, '02-preflight', opts.mode);
  try {
    const coreTables = await tableSet(pool, 'sn_core');
    if (!coreTables.has('flyway_schema_history') || !coreTables.has('loan_product') || !coreTables.has('branch')) {
      throw new StepError('Target schema sn_core is missing Flyway baseline tables (flyway_schema_history, loan_product, branch).');
    }
    const [fwRows] = await pool.query(
      `SELECT version FROM sn_core.flyway_schema_history WHERE success = 1 AND version IS NOT NULL ORDER BY installed_rank DESC LIMIT 1`
    );
    const flywayVersion = fwRows.length ? String(fwRows[0].version) : 'NONE';
    const expectedVersion = expectedFlywayVersion();
    if (Number(flywayVersion) !== expectedVersion) {
      throw new StepError(
        `Target database is at Flyway version ${flywayVersion}, expected ${expectedVersion} (the latest file in this checkout). Run Flyway first.`
      );
    }
    const productsPresent = await safeCount(
      pool,
      `SELECT COUNT(*) FROM sn_core.loan_product WHERE code IN ('BL-STD', 'GL-STD')`
    );
    if (productsPresent < 2) {
      throw new StepError(`Expected seeded BL-STD and GL-STD in sn_core.loan_product, found ${productsPresent}.`);
    }

    const missingPartBTables = await findMissingPartBTables(pool, opts.loanType || 'all');
    if (shouldRequirePartB(opts) && missingPartBTables.length > 0) {
      throw new StepError(`Target schema is missing Part B tables (T-34 / T-54): ${missingPartBTables.join(', ')}`);
    }

    const legacyTables = await tableSet(pool, 'sn_legacy');
    const groupCounts = await computeGroupPreflightCounts(pool, legacyTables);
    const counts = {
      flywayVersion,
      partBReady: missingPartBTables.length === 0,
      missingPartBTables,
      legacyTableCount: [...legacyTables].filter((t) => !t.startsWith('migration_')).length,
      businessSettingsPresent: legacyTables.has('loan_settings')
        ? await safeCount(pool, `SELECT COUNT(*) FROM sn_legacy.loan_settings WHERE loan_type = 'business'`)
        : 0,
      groupSettingsPresent: legacyTables.has('loan_settings')
        ? await safeCount(pool, `SELECT COUNT(*) FROM sn_legacy.loan_settings WHERE loan_type = 'group'`)
        : 0,
      nullRegionBranches: legacyTables.has('branch')
        ? await safeCount(pool, `SELECT COUNT(*) FROM sn_legacy.branch WHERE region_id IS NULL`)
        : 0,
      duplicateStateNames: legacyTables.has('states')
        ? await safeCount(pool, `SELECT COUNT(*) FROM (SELECT state_name FROM sn_legacy.states GROUP BY state_name HAVING COUNT(*) > 1) x`)
        : 0,
      duplicateRegionNames: legacyTables.has('region')
        ? await safeCount(pool, `SELECT COUNT(*) FROM (SELECT state_id, region_name FROM sn_legacy.region GROUP BY state_id, region_name HAVING COUNT(*) > 1) x`)
        : 0,
      duplicateBranchNames: legacyTables.has('branch')
        ? await safeCount(pool, `SELECT COUNT(*) FROM (SELECT IFNULL(region_id, 0) AS r, loan_type, branch_name FROM sn_legacy.branch GROUP BY r, loan_type, branch_name HAVING COUNT(*) > 1) x`)
        : 0,
      duplicateUserEmails: legacyTables.has('users')
        ? await safeCount(pool, `SELECT COUNT(*) FROM (SELECT LOWER(email) AS e FROM sn_legacy.users WHERE email IS NOT NULL AND email <> '' GROUP BY e HAVING COUNT(*) > 1) x`)
        : 0,
      duplicateUserPhones: legacyTables.has('users')
        ? await safeCount(pool, `SELECT COUNT(*) FROM (SELECT phone_no FROM sn_legacy.users WHERE phone_no IS NOT NULL AND phone_no <> '' GROUP BY phone_no HAVING COUNT(*) > 1) x`)
        : 0,
      orphanUserRoleMappings: (legacyTables.has('user_role_mapping') && legacyTables.has('users') && legacyTables.has('roles'))
        ? await safeCount(pool, `SELECT COUNT(*) FROM sn_legacy.user_role_mapping urm LEFT JOIN sn_legacy.users u ON u.user_id = urm.user_id LEFT JOIN sn_legacy.roles r ON r.id = urm.role_id WHERE u.id IS NULL OR r.id IS NULL`)
        : 0,
      orphanRoleActionMappings: (legacyTables.has('role_action_mapping') && legacyTables.has('roles') && legacyTables.has('actions'))
        ? await safeCount(pool, `SELECT COUNT(*) FROM sn_legacy.role_action_mapping ram LEFT JOIN sn_legacy.roles r ON r.id = ram.role_id LEFT JOIN sn_legacy.actions a ON a.id = ram.action_id WHERE r.id IS NULL OR a.id IS NULL`)
        : 0,
      orphanLoanSchedules: (legacyTables.has('loan_schedule') && legacyTables.has('loan_applications'))
        ? await safeCount(pool, `SELECT COUNT(*) FROM sn_legacy.loan_schedule ls LEFT JOIN sn_legacy.loan_applications la ON la.id = ls.loan_application_id WHERE la.id IS NULL`)
        : 0,
      orphanMemberLoans: (legacyTables.has('member_loans') && legacyTables.has('members') && legacyTables.has('center'))
        ? await safeCount(pool, `SELECT COUNT(*) FROM sn_legacy.member_loans ml LEFT JOIN sn_legacy.members m ON m.member_id = ml.member_id LEFT JOIN sn_legacy.center c ON c.center_id = ml.center_id WHERE m.id IS NULL OR c.id IS NULL`)
        : 0,
      orphanLoanEmis: (legacyTables.has('loan_emi') && legacyTables.has('member_loans'))
        ? await safeCount(pool, `SELECT COUNT(*) FROM sn_legacy.loan_emi le LEFT JOIN sn_legacy.member_loans ml ON ml.member_loan_id = le.member_loan_id WHERE ml.id IS NULL`)
        : 0,
      groupCollectionRows: legacyTables.has('loan_collection')
        ? await safeCount(pool, `SELECT COUNT(*) FROM sn_legacy.loan_collection`)
        : 0,
      groupCollectionReceiptRows: legacyTables.has('loan_collection_receipt')
        ? await safeCount(pool, `SELECT COUNT(*) FROM sn_legacy.loan_collection_receipt`)
        : 0,
      customerCount: legacyTables.has('customer')
        ? await safeCount(pool, `SELECT COUNT(*) FROM sn_legacy.customer`)
        : 0,
      customerMissingAadhaar: legacyTables.has('customer')
        ? await safeCount(pool, `SELECT COUNT(*) FROM sn_legacy.customer WHERE aadhaar_number IS NULL OR REPLACE(REPLACE(TRIM(aadhaar_number), ' ', ''), '-', '') NOT REGEXP '^[0-9]{12}$'`)
        : 0,
      customerDuplicateAadhaar: legacyTables.has('customer')
        ? await safeCount(pool, `SELECT COUNT(*) FROM (SELECT REPLACE(REPLACE(TRIM(aadhaar_number), ' ', ''), '-', '') AS a FROM sn_legacy.customer WHERE aadhaar_number IS NOT NULL AND TRIM(aadhaar_number) <> '' GROUP BY a HAVING COUNT(*) > 1) x`)
        : 0,
      customerDuplicatePhones: legacyTables.has('customer')
        ? await safeCount(pool, `SELECT COUNT(*) FROM (SELECT RIGHT(REGEXP_REPLACE(phone, '[^0-9]', ''), 10) AS p FROM sn_legacy.customer WHERE phone IS NOT NULL AND TRIM(phone) <> '' GROUP BY p HAVING COUNT(*) > 1) x`)
        : 0,
      customerMissingBranchLink: (legacyTables.has('customer') && legacyTables.has('loan_applications'))
        ? await safeCount(pool, `SELECT COUNT(*) FROM sn_legacy.customer c LEFT JOIN sn_legacy.loan_applications sa ON sa.id = c.source_application_id WHERE (sa.branch_id IS NULL) AND NOT EXISTS (SELECT 1 FROM sn_legacy.loan_applications la WHERE la.customer_id = c.id AND la.branch_id IS NOT NULL)`)
        : 0,
      customerNeedsReview: legacyTables.has('customer')
        ? await safeCount(pool, `SELECT COUNT(*) FROM sn_legacy.customer WHERE COALESCE(needs_review, 0) = 1`)
        : 0,
      businessAppsCount: legacyTables.has('loan_applications')
        ? await safeCount(pool, `SELECT COUNT(*) FROM sn_legacy.loan_applications`)
        : 0,
      businessLoansDisbursed: legacyTables.has('loan_schedule')
        ? await safeCount(pool, `SELECT COUNT(*) FROM sn_legacy.loan_schedule`)
        : 0,
      businessTxnsCount: legacyTables.has('loan_transaction')
        ? await safeCount(pool, `SELECT COUNT(*) FROM sn_legacy.loan_transaction WHERE transaction_type = 'PAYMENT_ADDED'`)
        : 0,
      businessPaymentReversals: legacyTables.has('loan_transaction')
        ? await safeCount(pool, `SELECT COUNT(*) FROM sn_legacy.loan_transaction WHERE transaction_type = 'PAYMENT_REVERSAL'`)
        : 0,
      businessPenaltiesCount: legacyTables.has('penalty')
        ? await safeCount(pool, `SELECT COUNT(*) FROM sn_legacy.penalty`)
        : 0,
      businessGuarantorsCount: legacyTables.has('guarantors')
        ? await safeCount(pool, `SELECT COUNT(*) FROM sn_legacy.guarantors`)
        : 0,
      businessLoanFilesCount: legacyTables.has('loan_files')
        ? await safeCount(pool, `SELECT COUNT(*) FROM sn_legacy.loan_files`)
        : 0,
      shopVerificationFilesCount: legacyTables.has('shop_verification_files')
        ? await safeCount(pool, `SELECT COUNT(*) FROM sn_legacy.shop_verification_files`)
        : 0,
      disbursementFilesCount: legacyTables.has('disbursement_files')
        ? await safeCount(pool, `SELECT COUNT(*) FROM sn_legacy.disbursement_files`)
        : 0,
      groupMemberFilesCount: legacyTables.has('member_files')
        ? await safeCount(pool, `SELECT COUNT(*) FROM sn_legacy.member_files`)
        : 0,
      groupNomineeFilesCount: legacyTables.has('nominee_files')
        ? await safeCount(pool, `SELECT COUNT(*) FROM sn_legacy.nominee_files`)
        : 0,
      groupLoanDocumentsCount: legacyTables.has('loan_documents')
        ? await safeCount(pool, `SELECT COUNT(*) FROM sn_legacy.loan_documents`)
        : 0,
      ...groupCounts
    };

    await finishRun(pool, runId, 'SUCCESS', counts);
    return { runId, status: 'PASS', counts };
  } catch (err) {
    await finishRun(pool, runId, 'FAILED', null, safeErrorText(err));
    throw err;
  }
}

module.exports = { run, findMissingPartBTables, shouldRequirePartB, PART_B_TABLES, GROUP_PART_B_TABLES, expectedFlywayVersion };
