import dayjs, { type Dayjs } from 'dayjs';
import utc from 'dayjs/plugin/utc';
import timezone from 'dayjs/plugin/timezone';

dayjs.extend(utc);
dayjs.extend(timezone);

export const APP_TIMEZONE = 'Asia/Kolkata';
dayjs.tz.setDefault(APP_TIMEZONE);

const DATE_ONLY_RE = /^(\d{4})-(\d{2})-(\d{2})$/;
const HAS_TZ_RE = /(Z|[+-]\d{2}:?\d{2})$/i;

function parseIstDateTime(iso: string | null | undefined): Dayjs | null {
  if (!iso || !iso.trim()) return null;
  const trimmed = iso.trim();
  const parsed = HAS_TZ_RE.test(trimmed)
    ? dayjs(trimmed).tz(APP_TIMEZONE)
    : dayjs.tz(trimmed, APP_TIMEZONE);
  return parsed.isValid() ? parsed : null;
}

export function formatDate(iso: string | null | undefined): string {
  if (!iso || !iso.trim()) return '—';
  const trimmed = iso.trim();
  const dateOnlyMatch = DATE_ONLY_RE.exec(trimmed);
  if (dateOnlyMatch) {
    const [, year, month, day] = dateOnlyMatch;
    return `${day}-${month}-${year}`;
  }
  const parsed = parseIstDateTime(trimmed);
  return parsed ? parsed.format('DD-MM-YYYY') : '—';
}

export function formatDateTime(iso: string | null | undefined): string {
  const parsed = parseIstDateTime(iso);
  return parsed ? parsed.format('DD-MM-YYYY hh:mm a') : '—';
}

export function formatTime(iso: string | null | undefined): string {
  const parsed = parseIstDateTime(iso);
  return parsed ? parsed.format('hh:mm a') : '—';
}

export function toApiDate(value: Date | Dayjs | null | undefined): string | null {
  if (!value) return null;
  const d = dayjs.isDayjs(value) ? value.tz(APP_TIMEZONE) : dayjs(value).tz(APP_TIMEZONE);
  return d.isValid() ? d.format('YYYY-MM-DD') : null;
}

/** MUI date pickers show dates as dd-MM-yyyy (rule 20); passed to LocalizationProvider in main.tsx. */
export const PICKER_DATE_FORMATS = { keyboardDate: 'DD-MM-YYYY' } as const;

export { dayjs };
