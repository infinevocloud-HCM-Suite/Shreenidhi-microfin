import { describe, expect, it } from 'vitest';
import {
  MAX_IMAGE_INPUT_BYTES,
  MAX_PDF_BYTES,
  detectClientKind,
  validateClientFile,
} from './limits';

describe('shared/files/limits', () => {
  it('accepts JPEG, PNG, and PDF within byte limits and rejects disallowed types/sizes', () => {
    expect(detectClientKind({ name: 'doc.jpg', type: 'image/jpeg' })).toBe('image');
    expect(detectClientKind({ name: 'scan.png', type: 'image/png' })).toBe('image');
    expect(detectClientKind({ name: 'stmt.PDF', type: 'application/pdf' })).toBe('pdf');
    expect(detectClientKind({ name: 'anim.gif', type: 'image/gif' })).toBeNull();
    expect(detectClientKind({ name: 'bad.jpg', type: 'text/html' })).toBeNull();

    expect(
      validateClientFile({ name: 'ok.jpg', type: 'image/jpeg', size: MAX_IMAGE_INPUT_BYTES }),
    ).toEqual({ ok: true, kind: 'image' });

    expect(
      validateClientFile({ name: 'big.jpg', type: 'image/jpeg', size: MAX_IMAGE_INPUT_BYTES + 1 }),
    ).toEqual({ ok: false, code: 'tooLargeImage' });

    expect(
      validateClientFile({ name: 'ok.pdf', type: 'application/pdf', size: MAX_PDF_BYTES }),
    ).toEqual({ ok: true, kind: 'pdf' });

    expect(
      validateClientFile({ name: 'big.pdf', type: 'application/pdf', size: MAX_PDF_BYTES + 1 }),
    ).toEqual({ ok: false, code: 'tooLargePdf' });

    expect(validateClientFile({ name: 'bad.gif', type: 'image/gif', size: 100 })).toEqual({
      ok: false,
      code: 'type',
    });
  });
});
