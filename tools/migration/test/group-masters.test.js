const test = require('node:test');
const assert = require('node:assert/strict');
const { parseCliArgs, GuardError } = require('../lib/db');
const {
  normalizeMeetingDay,
  normalizeMeetingTime,
  normalizeGender,
  normalizeMaritalStatus
} = require('../lib/normalize');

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
