export interface FormatMoneyOptions {
  paise?: 'auto' | 'always' | 'never';
  symbol?: boolean;
}

function toFiniteNumber(value: string | number | null | undefined): number | null {
  if (value === null || value === undefined) return null;
  if (typeof value === 'string' && value.trim() === '') return null;
  const num = typeof value === 'number' ? value : Number(value);
  return Number.isFinite(num) ? num : null;
}

export function formatMoney(
  value: string | number | null | undefined,
  opts: FormatMoneyOptions = {},
): string {
  const num = toFiniteNumber(value);
  if (num === null) return '—';

  const { paise = 'auto', symbol = true } = opts;
  const isNegative = num < 0;
  const abs = Math.abs(num);

  let fractionDigits = 0;
  if (paise === 'always') {
    fractionDigits = 2;
  } else if (paise === 'auto') {
    const roundedCents = Math.round(abs * 100) % 100;
    fractionDigits = roundedCents !== 0 ? 2 : 0;
  }

  const formatted = new Intl.NumberFormat('en-IN', {
    minimumFractionDigits: fractionDigits,
    maximumFractionDigits: fractionDigits,
  }).format(abs);

  const prefix = `${isNegative ? '-' : ''}${symbol ? '₹' : ''}`;
  return `${prefix}${formatted}`;
}
