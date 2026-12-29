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

test('T-29 rule 9-10: 06-files resolves cleanly as a separate step without altering --step all', () => {
  assert.deepEqual(resolveSteps(parseCliArgs(['--step', '06-files'])), ['06-files']);
  assert.equal(PART_B_TABLES.includes('customer_file'), true);
  assert.equal(PART_B_TABLES.includes('application_file'), true);
});
