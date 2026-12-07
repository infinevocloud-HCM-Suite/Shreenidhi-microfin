import { beforeAll, describe, expect, it } from 'vitest';

beforeAll(() => {
  process.env.TZ = 'America/New_York';
});

describe('date formatting in non-IST browser timezone', () => {
  it('keeps date-only strings unshifted across timezones', async () => {
    const { formatDate } = await import('./date');
    expect(formatDate('2026-12-31')).toBe('31-12-2026');
    expect(formatDate(null)).toBe('—');
  });

  it('formats datetimes and times in IST', async () => {
    const { formatDateTime, formatTime, toApiDate } = await import('./date');
    expect(formatDateTime('2026-12-31T23:30:00')).toBe('31-12-2026 11:30 pm');
    expect(formatDateTime('2026-12-31T18:00:00Z')).toBe('31-12-2026 11:30 pm');
    expect(formatTime('2026-12-31T09:05:00')).toBe('09:05 am');
    expect(toApiDate(new Date('2026-12-31T20:00:00Z'))).toBe('2027-01-01');
  });

  it('gives MUI pickers the dd-MM-yyyy keyboard format', async () => {
    const { PICKER_DATE_FORMATS, dayjs } = await import('./date');
    expect(dayjs('2026-12-31').format(PICKER_DATE_FORMATS.keyboardDate)).toBe('31-12-2026');
  });
});
