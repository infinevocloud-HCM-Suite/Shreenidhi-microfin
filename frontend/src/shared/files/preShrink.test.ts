import { describe, expect, it, vi } from 'vitest';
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

  it('returns the original File when the re-encoded JPEG blob is larger', async () => {
    const close = vi.fn();
    vi.stubGlobal('createImageBitmap', async () => ({ width: 4000, height: 3000, close }));
    vi.stubGlobal('document', {
      createElement: () => ({
        width: 0,
        height: 0,
        getContext: () => ({
          fillStyle: '',
          fillRect: vi.fn(),
          drawImage: vi.fn(),
        }),
        toBlob: (cb: (b: Blob | null) => void) => cb(new Blob([new Uint8Array(600)], { type: 'image/jpeg' })),
      }),
    });

    try {
      const original = new File([new Uint8Array(300)], 'tiny-wide.png', { type: 'image/png' });
      const result = await preShrinkImage(original);
      expect(result).toBe(original);
      expect(close).toHaveBeenCalledTimes(1);
    } finally {
      vi.unstubAllGlobals();
    }
  });
});
