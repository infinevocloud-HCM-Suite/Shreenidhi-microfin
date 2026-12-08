import { describe, expect, it } from 'vitest';
import { validateRangesClient } from './rangeValidation';

describe('validateRangesClient', () => {
  it('accepts contiguous ranges matching product bounds', () => {
    const errors = validateRangesClient('1', '300000', [
      { minAmount: '1', maxAmount: '100000', tenuresMonths: [12] },
      { minAmount: '100001', maxAmount: '300000', tenuresMonths: [12, 15] },
    ]);
    expect(errors).toEqual([]);
  });

  it('flags gap on row 2 and bound mismatch', () => {
    const errors = validateRangesClient('1', '300000', [
      { minAmount: '1', maxAmount: '100000', tenuresMonths: [12] },
      { minAmount: '100002', maxAmount: '300000', tenuresMonths: [12, 15] },
    ]);
    expect(errors).toEqual([
      { rowIndex: 1, field: 'minAmount', code: 'rangeGap', expected: 100001 },
    ]);
  });
});
