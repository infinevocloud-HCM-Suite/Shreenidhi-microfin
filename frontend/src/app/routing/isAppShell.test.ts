import { describe, expect, it } from 'vitest';
import { isAppShell } from './isAppShell';

describe('isAppShell', () => {
  it('returns false in standard web browser builds', () => {
    expect(isAppShell(false, undefined)).toBe(false);
    expect(isAppShell(false, 'WEB')).toBe(false);
  });

  it('returns true when running inside Capacitor native shell or APP flavor build', () => {
    expect(isAppShell(true, undefined)).toBe(true);
    expect(isAppShell(false, 'APP')).toBe(true);
    expect(isAppShell(true, 'APP')).toBe(true);
  });
});
