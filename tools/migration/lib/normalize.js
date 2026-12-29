/**
 * Pure formatting and validation helpers for the T-45 master and people migration.
 * Never log raw PII inputs passed into these helpers.
 */

function cleanText(raw, maxLen = 255) {
  if (raw === null || raw === undefined) return null;
  const trimmed = String(raw).trim().replace(/\s+/g, ' ');
  if (!trimmed) return null;
  return trimmed.length > maxLen ? trimmed.slice(0, maxLen) : trimmed;
}

function normalizeEmail(raw) {
  const s = cleanText(raw, 120);
  if (!s) return null;
  const lower = s.toLowerCase();
  return /^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(lower) ? lower : null;
}

function normalizeIndianPhone(raw) {
  if (raw === null || raw === undefined) return null;
  let digits = String(raw).replace(/\D/g, '');
  if (!digits) return null;
  if (digits.length === 12 && digits.startsWith('91')) {
    digits = digits.slice(2);
  } else if (digits.length === 11 && digits.startsWith('0')) {
    digits = digits.slice(1);
  }
  return /^[6-9]\d{9}$/.test(digits) ? digits : null;
}

function normalizeAadhaar(raw) {
  if (raw === null || raw === undefined) return null;
  const digits = String(raw).replace(/\D/g, '');
  return /^\d{12}$/.test(digits) ? digits : null;
}

function normalizePan(raw) {
  if (raw === null || raw === undefined) return null;
  const cleaned = String(raw).trim().toUpperCase().replace(/\s+/g, '');
  return /^[A-Z]{5}[0-9]{4}[A-Z]$/.test(cleaned) ? cleaned : null;
}

function normalizePincode(raw) {
  if (raw === null || raw === undefined) return null;
  const digits = String(raw).replace(/\D/g, '');
  return /^\d{6}$/.test(digits) ? digits : null;
}

function normalizeLoanType(raw, defaultType = 'BOTH') {
  const up = String(raw || '').trim().toUpperCase();
  if (up === 'BUSINESS' || up === 'BL') return 'BUSINESS';
  if (up === 'GROUP' || up === 'GL') return 'GROUP';
  if (up === 'BOTH' || up === 'ALL' || up === 'SHARED') return 'BOTH';
  return defaultType;
}

function normalizeRoleCode(roleName, loanType, legacyId) {
  const cleanedName = String(roleName || '').trim().toUpperCase().replace(/[^A-Z0-9]+/g, '_').replace(/^_+|_+$/g, '');
  if (cleanedName === 'ADMIN' && loanType === 'BOTH') return 'ADMIN';
  const prefix = loanType === 'BUSINESS' ? 'BL_' : loanType === 'GROUP' ? 'GL_' : '';
  const body = cleanedName || `ROLE_${legacyId}`;
  const combined = `${prefix}${body}`;
  return combined.slice(0, 40);
}

function normalizeUsername(rawUsername, legacyId) {
  let base = String(rawUsername || '')
    .trim()
    .toLowerCase()
    .replace(/[^a-z0-9._-]+/g, '_')
    .replace(/^_+|_+$/g, '');
  if (!base || base === 'system') {
    base = `user_${legacyId}`;
  }
  return base.slice(0, 60);
}

function fitsRolePermission(roleLoanType, permissionLoanType) {
  if (roleLoanType === 'BOTH') return true;
  return permissionLoanType === 'BOTH' || permissionLoanType === roleLoanType;
}

function fitsBranchWorkspace(branchLoanType, workspaces) {
  if (branchLoanType === 'BOTH') return workspaces.size > 0;
  return workspaces.has(branchLoanType);
}

// Owner's answer to T-45 open question 2: a role whose legacy name contains "agent" is one-branch-only
// ("Agents", "FieldAgent", "Sub-Agent" included).
function isAgentRoleName(roleName) {
  return /agent/i.test(String(roleName || ''));
}

const MEETING_DAYS = new Map([
  ['MON', 'MON'], ['MONDAY', 'MON'],
  ['TUE', 'TUE'], ['TUESDAY', 'TUE'],
  ['WED', 'WED'], ['WEDNESDAY', 'WED'],
  ['THU', 'THU'], ['THURSDAY', 'THU'],
  ['FRI', 'FRI'], ['FRIDAY', 'FRI'],
  ['SAT', 'SAT'], ['SATURDAY', 'SAT'],
  ['SUN', 'SUN'], ['SUNDAY', 'SUN'],
  ['DAILY', 'DAILY'], ['EVERYDAY', 'DAILY']
]);

function normalizeMeetingDay(raw) {
  const key = String(raw || '').trim().toUpperCase();
  return MEETING_DAYS.get(key) || null;
}

function normalizeMeetingTime(raw) {
  const s = String(raw || '').trim();
  if (!s) return null;
  const m24 = /^([01]?\d|2[0-3]):([0-5]\d)(?::([0-5]\d))?$/.exec(s);
  if (m24) {
    return `${m24[1].padStart(2, '0')}:${m24[2]}:${m24[3] || '00'}`;
  }
  const m12 = /^(\d{1,2}):([0-5]\d)\s*(AM|PM)$/i.exec(s);
  if (m12) {
    let h = Number(m12[1]);
    if (h < 1 || h > 12) return null;
    const ampm = m12[3].toUpperCase();
    if (ampm === 'AM' && h === 12) h = 0;
    else if (ampm === 'PM' && h < 12) h += 12;
    return `${String(h).padStart(2, '0')}:${m12[2]}:00`;
  }
  return null;
}

function normalizeGender(raw) {
  const s = String(raw || '').trim().toUpperCase();
  if (s === 'M' || s === 'MALE') return 'MALE';
  if (s === 'F' || s === 'FEMALE') return 'FEMALE';
  if (s === 'O' || s === 'OTHER') return 'OTHER';
  return null;
}

function normalizeMaritalStatus(raw) {
  const s = String(raw || '').trim().toUpperCase();
  if (['SINGLE', 'MARRIED', 'DIVORCED', 'WIDOWED'].includes(s)) return s;
  return null;
}

const RELATION_CODES = new Set(['FATHER', 'MOTHER', 'BROTHER', 'SISTER', 'SPOUSE', 'FRIEND', 'OTHER']);

function normalizeNomineeRelation(raw) {
  const cleaned = cleanText(raw, 100);
  if (!cleaned) return { code: 'OTHER', other: null };
  const up = cleaned.toUpperCase();
  if (RELATION_CODES.has(up)) {
    return { code: up, other: null };
  }
  return { code: 'OTHER', other: cleaned };
}

// String-based DECIMAL(15,2) HALF_UP formatter (avoids JS float rounding on money).
function toMoneyDecimal(raw) {
  if (raw === null || raw === undefined) return null;
  const s = String(raw).trim();
  if (!s) return null;
  if (s.startsWith('-')) return null;
  const m = /^(\d+)(?:\.(\d+))?$/.exec(s);
  if (!m) return null;
  const intPart = m[1];
  const fracPart = m[2] || '';
  if (fracPart.length <= 2) {
    return `${intPart}.${fracPart.padEnd(2, '0')}`;
  }
  const kept = fracPart.slice(0, 2);
  const roundDigit = Number(fracPart[2]);
  let scaled = BigInt(intPart + kept);
  if (roundDigit >= 5) scaled += 1n;
  const digits = scaled.toString().padStart(3, '0');
  return `${digits.slice(0, -2)}.${digits.slice(-2)}`;
}

module.exports = {
  cleanText,
  normalizeEmail,
  normalizeIndianPhone,
  normalizeAadhaar,
  normalizePan,
  normalizePincode,
  normalizeLoanType,
  normalizeRoleCode,
  normalizeUsername,
  fitsRolePermission,
  fitsBranchWorkspace,
  isAgentRoleName,
  normalizeMeetingDay,
  normalizeMeetingTime,
  normalizeGender,
  normalizeMaritalStatus,
  normalizeNomineeRelation,
  toMoneyDecimal
};
