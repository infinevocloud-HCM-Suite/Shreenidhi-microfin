import { describe, expect, it } from 'vitest';
import { formatMoney } from './money';
import { formatNumber, formatPercent } from './number';

describe('formatMoney', () => {
  it('formats spec edge cases with Indian grouping and auto paise', () => {
    expect(formatMoney('1000.5')).toBe('₹1,000.50');
    expect(formatMoney('0')).toBe('₹0');
    expect(formatMoney('-250.00')).toBe('-₹250');
    expect(formatMoney(undefined)).toBe('—');
    expect(formatMoney(null)).toBe('—');
    expect(formatMoney('')).toBe('—');
    expect(formatMoney('100000.50')).toBe('₹1,00,000.50');
    expect(formatMoney('100000.00')).toBe('₹1,00,000');
  });

  it('supports paise and symbol options', () => {
    expect(formatMoney('100000', { paise: 'always' })).toBe('₹1,00,000.00');
    expect(formatMoney('1000.50', { paise: 'never' })).toBe('₹1,001');
    expect(formatMoney('1000.5', { symbol: false })).toBe('1,000.50');
    expect(formatMoney(-1234.5, { symbol: false })).toBe('-1,234.50');
  });
});

describe('formatNumber and formatPercent', () => {
  it('formats numbers with Indian grouping and percentages', () => {
    expect(formatNumber(1234567)).toBe('12,34,567');
    expect(formatNumber(1234.567, 2)).toBe('1,234.57');
    expect(formatNumber(null)).toBe('—');
    expect(formatPercent('1.5000')).toBe('1.5%');
    expect(formatPercent(12)).toBe('12%');
    expect(formatPercent(undefined)).toBe('—');
  });
});
