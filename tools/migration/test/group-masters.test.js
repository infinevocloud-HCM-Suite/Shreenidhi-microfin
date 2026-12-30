const test = require('node:test');
const assert = require('node:assert/strict');
const { parseCliArgs, GuardError } = require('../lib/db');
const { resolveSteps } = require('../migrate');
const { shouldRequirePartB } = require('../steps/02_preflight');
const { isRowError, toBit } = require('../steps/03b_group_masters');
const {
  normalizeMeetingDay,
  normalizeMeetingTime,
  normalizeGender,
  normalizeMaritalStatus,
  normalizeNomineeRelation,
  toMoneyDecimal
} = require('../lib/normalize');

test('N5: resolveSteps isolates --loan-type group from business steps and orders all cleanly', () => {
  const groupFull = resolveSteps(parseCliArgs(['--step', 'all', '--loan-type', 'group', '--mode', 'full']));
  assert.deepEqual(groupFull, ['01-restore', '02-preflight', '03b-group-masters', '04b-group-loans-replay', '06-files', '05-compare']);
  assert.equal(groupFull.includes('03-masters'), false);
  assert.equal(groupFull.includes('03-trial-masters'), false);
  assert.equal(groupFull.includes('04-loans-replay'), false);

  const groupTrial = resolveSteps(parseCliArgs(['--step', 'all', '--loan-type', 'group', '--mode', 'trial']));
  assert.deepEqual(groupTrial, ['01-restore', '02-preflight', '03b-group-masters', '04b-group-loans-replay', '06-files', '05-compare']);

  const allFull = resolveSteps(parseCliArgs(['--step', 'all', '--loan-type', 'all', '--mode', 'full']));
  assert.deepEqual(allFull, ['01-restore', '02-preflight', '03-masters', '03b-group-masters', '04-loans-replay', '04b-group-loans-replay', '06-files', '05-compare']);

  const bizFull = resolveSteps(parseCliArgs(['--step', 'all', '--loan-type', 'business', '--mode', 'full']));
  assert.deepEqual(bizFull, ['01-restore', '02-preflight', '03-masters', '04-loans-replay', '06-files', '05-compare']);
  assert.equal(bizFull.includes('03b-group-masters'), false);
});

test('T-14 §10: 02-preflight enforces Part B tables whenever --loan-type group is selected', () => {
  assert.equal(shouldRequirePartB(parseCliArgs(['--loan-type', 'group'])), true);
  assert.equal(shouldRequirePartB(parseCliArgs(['--loan-type', 'business'])), false);
  assert.equal(shouldRequirePartB(parseCliArgs(['--loan-type', 'all'])), true);
  assert.equal(shouldRequirePartB(parseCliArgs(['--loan-type', 'business', '--require-part-b'])), true);
});

test('toBit and isRowError handle mysql2 bit Buffers and fail fast on schema errors', () => {
  assert.equal(toBit(Buffer.from([1])), 1);
  assert.equal(toBit(Buffer.from([0])), 0);
  assert.equal(toBit(1), 1);
  assert.equal(toBit(0), 0);
  assert.equal(toBit(true), 1);

  assert.equal(isRowError({ errno: 1062, sqlState: '23000' }), true);
  assert.equal(isRowError({ errno: 1054, sqlState: '42S22' }), false);
  assert.equal(isRowError({ errno: 1146, sqlState: '42S02' }), false);
  assert.equal(isRowError({ errno: 1213, sqlState: '40001' }), false);
});

test('parseCliArgs supports --loan-type business|group|all and defaults to all', () => {
  assert.equal(parseCliArgs([]).loanType, 'all');
  assert.equal(parseCliArgs(['--loan-type', 'group']).loanType, 'group');
  assert.equal(parseCliArgs(['--loan-type', 'BUSINESS']).loanType, 'business');
  assert.throws(() => parseCliArgs(['--loan-type', 'invalid']), GuardError);
});

test('normalizeMeetingDay maps weekdays and DAILY and rejects invalid values', () => {
  assert.equal(normalizeMeetingDay('Monday'), 'MON');
  assert.equal(normalizeMeetingDay('wed'), 'WED');
  assert.equal(normalizeMeetingDay('FRIDAY'), 'FRI');
  assert.equal(normalizeMeetingDay('Sunday'), 'SUN');
  assert.equal(normalizeMeetingDay('daily'), 'DAILY');
  assert.equal(normalizeMeetingDay('Everyday'), 'DAILY');
  assert.equal(normalizeMeetingDay('FUNDAY'), null);
  assert.equal(normalizeMeetingDay(''), null);
  assert.equal(normalizeMeetingDay(null), null);
});

test('normalizeMeetingTime parses 12h and 24h times and rejects invalid strings', () => {
  assert.equal(normalizeMeetingTime('09:30 AM'), '09:30:00');
  assert.equal(normalizeMeetingTime('12:00 AM'), '00:00:00');
  assert.equal(normalizeMeetingTime('12:15 PM'), '12:15:00');
  assert.equal(normalizeMeetingTime('3:45 pm'), '15:45:00');
  assert.equal(normalizeMeetingTime('10:00'), '10:00:00');
  assert.equal(normalizeMeetingTime('23:59:30'), '23:59:30');
  assert.equal(normalizeMeetingTime('25:00'), null);
  assert.equal(normalizeMeetingTime('morning'), null);
});

test('normalizeGender and normalizeMaritalStatus map valid codes only', () => {
  assert.equal(normalizeGender('f'), 'FEMALE');
  assert.equal(normalizeGender('Male'), 'MALE');
  assert.equal(normalizeGender('other'), 'OTHER');
  assert.equal(normalizeGender('unknown'), null);

  assert.equal(normalizeMaritalStatus('married'), 'MARRIED');
  assert.equal(normalizeMaritalStatus('SINGLE'), 'SINGLE');
  assert.equal(normalizeMaritalStatus('DIVORCED'), 'DIVORCED');
  assert.equal(normalizeMaritalStatus('WIDOWED'), 'WIDOWED');
  assert.equal(normalizeMaritalStatus('x'), null);
});

test('normalizeNomineeRelation maps lookup codes and preserves free text in other', () => {
  assert.deepEqual(normalizeNomineeRelation('spouse'), { code: 'SPOUSE', other: null });
  assert.deepEqual(normalizeNomineeRelation('Brother'), { code: 'BROTHER', other: null });
  assert.deepEqual(normalizeNomineeRelation('Uncle'), { code: 'OTHER', other: 'Uncle' });
  assert.deepEqual(normalizeNomineeRelation(''), { code: 'OTHER', other: null });
});

test('toMoneyDecimal formats DECIMAL(15,2) HALF_UP without float rounding', () => {
  assert.equal(toMoneyDecimal('15000.1250'), '15000.13');
  assert.equal(toMoneyDecimal('100.004'), '100.00');
  assert.equal(toMoneyDecimal('100.005'), '100.01');
  assert.equal(toMoneyDecimal('1.005'), '1.01');
  assert.equal(toMoneyDecimal('500'), '500.00');
  assert.equal(toMoneyDecimal('-5.00'), null);
  assert.equal(toMoneyDecimal('abc'), null);
  assert.equal(toMoneyDecimal(null), null);
});
