import type { TFunction } from 'i18next';
import type { ApiError } from './types';

export function resolveErrorMessage(error: ApiError, t: TFunction): string {
  const key = `errors:${error.code}`;
  const translated = t(key, { defaultValue: '' });
  if (translated) return translated;
  if (error.detail) return error.detail;
  return t('errors:UNKNOWN', { defaultValue: 'Request failed. Please try again.' });
}
