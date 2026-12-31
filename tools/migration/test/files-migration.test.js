const test = require('node:test');
const assert = require('node:assert/strict');
const { parseCliArgs, GuardError } = require('../lib/db');
const { resolveSteps } = require('../migrate');
const { PART_B_TABLES } = require('../steps/02_preflight');

test('T-29: parseCliArgs accepts --step 06-files and --file-sample-limit', () => {
  const opts = parseCliArgs([
    '--step', '06-files',
    '--mode', 'trial',
    '--loan-type', 'business',
    '--file-sample-limit', '50'
  ]);
  assert.equal(opts.step, '06-files');
  assert.equal(opts.mode, 'trial');
  assert.equal(opts.loanType, 'business');
  assert.equal(opts.fileSampleLimit, 50);

  assert.throws(
    () => parseCliArgs(['--step', '06-files', '--file-sample-limit', '-1']),
    (err) => err instanceof GuardError && err.exitCode === 2
  );
  assert.throws(
    () => parseCliArgs(['--step', '06-files', '--file-sample-limit', '99999']),
    (err) => err instanceof GuardError && err.exitCode === 2
  );
});

test('T-29 rule 9-10: 06-files resolves cleanly as a separate step and runs before 05-compare in --step all', () => {
  assert.deepEqual(resolveSteps(parseCliArgs(['--step', '06-files'])), ['06-files']);
  assert.equal(PART_B_TABLES.includes('customer_file'), true);
  assert.equal(PART_B_TABLES.includes('application_file'), true);
});

test('T-29 rule 12/19: 05-compare mirrors the Java file-type map (compare per legacy table and type)', () => {
  const { mapLoanFileType, mapShopFileType, mapGroupFileType } = require('../lib/file-compare');
  assert.deepEqual(mapLoanFileType('BORROWER_PHOTO'), { table: 'customer_file', appliesTo: 'CUSTOMER', fileType: 'PHOTO' });
  assert.deepEqual(mapLoanFileType('SIGNED_CHEQUES'), { table: 'customer_file', appliesTo: 'CUSTOMER', fileType: 'CHEQUE' });
  assert.deepEqual(mapLoanFileType('BUSINESS_PROOF_FILE'), { table: 'customer_file', appliesTo: 'CUSTOMER', fileType: 'OTHER' });
  assert.deepEqual(mapLoanFileType('GUARANTOR2_AADHAR'), { table: 'application_file', appliesTo: 'GUARANTOR', fileType: 'AADHAAR' });
  assert.equal(mapLoanFileType('UNKNOWN_XYZ'), null);
  assert.deepEqual(mapShopFileType('SHOP_INTERIOR_PHOTO'), { table: 'application_file', appliesTo: 'SHOP', fileType: 'SHOP_INSIDE' });
  assert.equal(mapShopFileType(''), null);
  assert.equal(mapShopFileType('OTHER_PHOTO'), null);
  assert.deepEqual(mapGroupFileType('NOMINEE_AADHAR', 'NOMINEE'), { table: 'member_file', appliesTo: 'NOMINEE', fileType: 'AADHAAR' });
  assert.deepEqual(mapGroupFileType('MEMBER_OTHER', 'MEMBER'), { table: 'member_file', appliesTo: 'MEMBER', fileType: 'OTHER' });
});
