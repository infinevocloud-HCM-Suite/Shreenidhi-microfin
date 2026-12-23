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
  isAgentRoleName
};
