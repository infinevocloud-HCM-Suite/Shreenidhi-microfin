import { describe, expect, it } from 'vitest';
import {
  computeScaledDimensions,
  needsPreShrink,
  preShrinkImage,
  toJpgFileName,
} from './preShrink';

describe('shared/files/preShrink', () => {
  it('checks size and longest-side thresholds and skips PDFs', async () => {
    expect(needsPreShrink(300 * 1024, 800, 600, true)).toBe(false);
    expect(needsPreShrink(2 * 1024 * 1024, 2500, 1800, true)).toBe(false);
    expect(needsPreShrink(2 * 1024 * 1024 + 1, 800, 600, true)).toBe(true);
    expect(needsPreShrink(500 * 1024, 4000, 3000, true)).toBe(true);
    expect(needsPreShrink(8 * 1024 * 1024, 4000, 3000, false)).toBe(false);

    expect(computeScaledDimensions(4000, 3000, 2500)).toEqual({ width: 2500, height: 1875 });
    expect(computeScaledDimensions(800, 600, 2500)).toEqual({ width: 800, height: 600 });
    expect(toJpgFileName('capture.png')).toBe('capture.jpg');

    const pdf = new File(['%PDF-1.7'], 'statement.pdf', { type: 'application/pdf' });
    expect(await preShrinkImage(pdf)).toBe(pdf);
  });
});
