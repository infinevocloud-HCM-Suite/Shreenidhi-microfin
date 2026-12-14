import { describe, expect, it } from 'vitest';
import type { TFunction } from 'i18next';
import {
  collapseName,
  isBranchTypeNarrowing,
  validateAddress,
  validateCode,
  validateName,
  validatePhone,
  validatePrefix,
} from './locationValidation';

const t = ((key: string) => key) as unknown as TFunction;

describe('locationValidation', () => {
  it('validates codes and collapses names', () => {
    expect(validateCode(' b014 ', t)).toBeUndefined();
    expect(validateCode('B-014', t)).toBe('locations:validation.codeInvalid');
    expect(validateCode('1AB', t)).toBe('locations:validation.codeInvalid');
    expect(validateCode('', t)).toBe('locations:validation.codeRequired');

    expect(collapseName('  Lake   view ')).toBe('Lake view');
    expect(validateName('A', t)).toBe('locations:validation.nameLength');
    expect(validateName('Lakeview', t)).toBeUndefined();
  });

  it('validates optional address, phone, and prefix', () => {
    expect(validateAddress('  ', t)).toBeUndefined();
    expect(validateAddress('a'.repeat(256), t)).toBe('locations:validation.addressLength');

    expect(validatePhone('90000 00014', t)).toBeUndefined();
    expect(validatePhone('5000000000', t)).toBe('locations:validation.phoneInvalid');

    expect(validatePrefix(' lkv ', t)).toBeUndefined();
    expect(validatePrefix('', t)).toBeUndefined();
    expect(validatePrefix('LK-V', t)).toBe('locations:validation.prefixInvalid');
  });

  it('detects branch type narrowing', () => {
    expect(isBranchTypeNarrowing('BOTH', 'BUSINESS')).toBe(true);
    expect(isBranchTypeNarrowing('BOTH', 'GROUP')).toBe(true);
    expect(isBranchTypeNarrowing('BUSINESS', 'GROUP')).toBe(true);
    expect(isBranchTypeNarrowing('BUSINESS', 'BOTH')).toBe(false);
    expect(isBranchTypeNarrowing('GROUP', 'BOTH')).toBe(false);
  });
});
