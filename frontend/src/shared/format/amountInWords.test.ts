import { describe, expect, it } from 'vitest';
import { amountInWords } from './amountInWords';

describe('amountInWords', () => {
  it('converts round rupees and paise in Indian grouping (U17)', () => {
    expect(amountInWords(1000.0)).toBe('One thousand rupees only');
    expect(amountInWords('123456.78')).toBe(
      'One lakh twenty-three thousand four hundred fifty-six rupees and seventy-eight paise only',
    );
  });

  it('handles singular, zero, and crore amounts', () => {
    expect(amountInWords(0)).toBe('Zero rupees only');
    expect(amountInWords('1.01')).toBe('One rupee and one paisa only');
    expect(amountInWords('10000000')).toBe('One crore rupees only');
    expect(amountInWords('50.5')).toBe('Fifty rupees and fifty paise only');
  });
});
