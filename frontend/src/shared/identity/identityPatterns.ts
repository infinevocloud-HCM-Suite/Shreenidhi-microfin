// Verhoeff dihedral group tables & client-side identity patterns matching backend IdentityRules (spec §2, §9).

const D_TABLE: readonly (readonly number[])[] = [
  [0, 1, 2, 3, 4, 5, 6, 7, 8, 9],
  [1, 2, 3, 4, 0, 6, 7, 8, 9, 5],
  [2, 3, 4, 0, 1, 7, 8, 9, 5, 6],
  [3, 4, 0, 1, 2, 8, 9, 5, 6, 7],
  [4, 0, 1, 2, 3, 9, 5, 6, 7, 8],
  [5, 9, 8, 7, 6, 0, 4, 3, 2, 1],
  [6, 5, 9, 8, 7, 1, 0, 4, 3, 2],
  [7, 6, 5, 9, 8, 2, 1, 0, 4, 3],
  [8, 7, 6, 5, 9, 3, 2, 1, 0, 4],
  [9, 8, 7, 6, 5, 4, 3, 2, 1, 0],
];

const P_TABLE: readonly (readonly number[])[] = [
  [0, 1, 2, 3, 4, 5, 6, 7, 8, 9],
  [1, 5, 7, 6, 2, 8, 3, 0, 9, 4],
  [5, 8, 0, 3, 7, 9, 6, 1, 4, 2],
  [8, 9, 1, 6, 0, 4, 3, 5, 2, 7],
  [9, 4, 5, 3, 1, 2, 6, 8, 7, 0],
  [4, 2, 8, 6, 5, 7, 3, 9, 0, 1],
  [2, 7, 9, 3, 8, 0, 6, 4, 1, 5],
  [7, 0, 4, 6, 9, 1, 3, 2, 5, 8],
];

export function isValidVerhoeff(digits: string): boolean {
  if (!/^[0-9]+$/.test(digits)) return false;
  let c = 0;
  for (let i = 0; i < digits.length; i += 1) {
    const digit = Number(digits[digits.length - 1 - i]);
    c = D_TABLE[c][P_TABLE[i % 8][digit]];
  }
  return c === 0;
}

export const AADHAAR_REGEX = /^[2-9][0-9]{11}$/;
export const PHONE_REGEX = /^[6-9][0-9]{9}$/;
export const PAN_REGEX = /^[A-Z]{5}[0-9]{4}[A-Z]$/;
export const PINCODE_REGEX = /^[1-9][0-9]{5}$/;
export const EMAIL_REGEX = /^[^\s@]+@[^\s@]+\.[^\s@]+$/;

export function normalizeAadhaar(raw: string): string {
  return raw.replace(/[\s-]+/g, '');
}

export function isValidAadhaar(raw: string): boolean {
  const norm = normalizeAadhaar(raw);
  return AADHAAR_REGEX.test(norm) && isValidVerhoeff(norm);
}

export function normalizePhone(raw: string): string {
  let cleaned = raw.replace(/[\s.\-()+]+/g, '');
  if (cleaned.length === 12 && cleaned.startsWith('91')) {
    cleaned = cleaned.slice(2);
  } else if (cleaned.length === 11 && cleaned.startsWith('0')) {
    cleaned = cleaned.slice(1);
  }
  return cleaned;
}

export function isValidPhone(raw: string): boolean {
  return PHONE_REGEX.test(normalizePhone(raw));
}

export function normalizePan(raw: string): string {
  return raw.trim().toUpperCase();
}

export function isValidPan(raw: string): boolean {
  return PAN_REGEX.test(normalizePan(raw));
}

export function normalizePincode(raw: string): string {
  return raw.replace(/\s+/g, '');
}

export function isValidPincode(raw: string): boolean {
  return PINCODE_REGEX.test(normalizePincode(raw));
}

export function normalizeEmail(raw: string): string {
  return raw.trim().toLowerCase();
}

export function isValidEmail(raw: string): boolean {
  const norm = normalizeEmail(raw);
  return norm.length > 0 && norm.length <= 254 && EMAIL_REGEX.test(norm);
}

export function ageOnDate(dobIso: string, onDate: Date = new Date()): number | null {
  if (!/^\d{4}-\d{2}-\d{2}$/.test(dobIso)) return null;
  const [y, m, d] = dobIso.split('-').map(Number);
  let age = onDate.getFullYear() - y;
  const monthDiff = onDate.getMonth() + 1 - m;
  if (monthDiff < 0 || (monthDiff === 0 && onDate.getDate() < d)) {
    age -= 1;
  }
  return age;
}
