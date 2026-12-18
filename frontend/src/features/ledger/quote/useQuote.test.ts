import { describe, expect, it } from 'vitest';
import { resolveTenuresForAmount } from './useQuote';
import type { OfferedProduct } from './quoteApi';

const SAMPLE_PRODUCT: OfferedProduct = {
  id: 1,
  code: 'BL-STD',
  name: 'Business loan (standard)',
  interestRate: 1.5,
  rateBasis: 'MONTHLY',
  allowedFrequencies: ['DAILY'],
  minAmount: 1,
  maxAmount: 300000,
  processingFeePercent: 5,
  feeGstPercent: null,
  allowRateOverride: true,
  isDefault: true,
  ranges: [
    { minAmount: 1, maxAmount: 100000, tenuresMonths: [12] },
    { minAmount: 100001, maxAmount: 200000, tenuresMonths: [12, 15, 18] },
  ],
};

describe('resolveTenuresForAmount', () => {
  it('returns matching range tenures when amount falls inside a band', () => {
    expect(resolveTenuresForAmount(SAMPLE_PRODUCT, 100000)).toEqual([12]);
    expect(resolveTenuresForAmount(SAMPLE_PRODUCT, 150000)).toEqual([12, 15, 18]);
  });

  it('falls back to all unique sorted tenures when amount is empty or outside bands', () => {
    expect(resolveTenuresForAmount(SAMPLE_PRODUCT, null)).toEqual([12, 15, 18]);
    expect(resolveTenuresForAmount(SAMPLE_PRODUCT, 500000)).toEqual([12, 15, 18]);
  });

  it('returns empty array when no product is selected', () => {
    expect(resolveTenuresForAmount(null, 100000)).toEqual([]);
  });
});

