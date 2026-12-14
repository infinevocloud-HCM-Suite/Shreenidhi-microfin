import type { TFunction } from 'i18next';
import { toApiError } from '../../../shared/api/client';
import { resolveErrorMessage } from '../../../shared/api/errorMessage';
import type { RoleLoanType } from '../../../shared/api/types';

const CODE_REGEX = /^[A-Z][A-Z0-9]{1,9}$/;
const PHONE_REGEX = /^[6-9][0-9]{9}$/;
const PREFIX_REGEX = /^[A-Z0-9]{1,10}$/;

export function normaliseCodeInput(raw: string): string {
  return raw.toUpperCase();
}

export function collapseName(raw: string): string {
  return raw.trim().replace(/\s+/g, ' ');
}

export function validateCode(raw: string, t: TFunction): string | undefined {
  const value = raw.trim().toUpperCase();
  if (!value) return t('locations:validation.codeRequired');
  if (!CODE_REGEX.test(value)) return t('locations:validation.codeInvalid');
  return undefined;
}

export function validateName(raw: string, t: TFunction): string | undefined {
  const value = collapseName(raw);
  if (!value) return t('locations:validation.nameRequired');
  if (value.length < 2 || value.length > 80) return t('locations:validation.nameLength');
  return undefined;
}

export function validateAddress(raw: string, t: TFunction): string | undefined {
  const value = raw.trim();
  if (value.length > 255) return t('locations:validation.addressLength');
  return undefined;
}

export function validatePhone(raw: string, t: TFunction): string | undefined {
  const value = raw.trim();
  if (!value) return undefined;
  const compact = value.replace(/\s+/g, '');
  if (!PHONE_REGEX.test(compact)) return t('locations:validation.phoneInvalid');
  return undefined;
}

export function validatePrefix(raw: string, t: TFunction): string | undefined {
  const value = raw.trim().toUpperCase();
  if (!value) return undefined;
  if (!PREFIX_REGEX.test(value)) return t('locations:validation.prefixInvalid');
  return undefined;
}

export function isBranchTypeNarrowing(from: RoleLoanType, to: RoleLoanType): boolean {
  if (from === to) return false;
  if (from === 'BOTH') return to === 'BUSINESS' || to === 'GROUP';
  if (from === 'BUSINESS') return to === 'GROUP';
  if (from === 'GROUP') return to === 'BUSINESS';
  return false;
}

const CONFLICT_FIELD_MAP: Record<string, string> = {
  STATE_CODE_TAKEN: 'code',
  REGION_CODE_TAKEN: 'code',
  BRANCH_CODE_TAKEN: 'code',
  STATE_NAME_TAKEN: 'name',
  REGION_NAME_TAKEN: 'name',
  BRANCH_NAME_TAKEN: 'name',
  RECEIPT_PREFIX_TAKEN: 'receiptPrefix',
};

export function mapLocationApiError(
  err: unknown,
  t: TFunction,
): { fieldErrors: Record<string, string>; pageError: string | null } {
  const apiErr = toApiError(err);
  const fieldErrors: Record<string, string> = {};

  if (apiErr.errors && apiErr.errors.length > 0) {
    for (const item of apiErr.errors) {
      fieldErrors[item.field] = t(`errors:${item.code}`, { defaultValue: item.message });
    }
    return { fieldErrors, pageError: null };
  }

  const mappedField = CONFLICT_FIELD_MAP[apiErr.code];
  if (mappedField) {
    fieldErrors[mappedField] = resolveErrorMessage(apiErr, t);
    return { fieldErrors, pageError: null };
  }

  return { fieldErrors, pageError: resolveErrorMessage(apiErr, t) };
}
