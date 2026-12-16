import { describe, expect, it } from 'vitest';
import { ConfirmGuard } from './confirmGuard';

describe('shared/feedback/ConfirmGuard single-open rule', () => {
  it('rejects a second concurrent confirm and allows opening again after close', async () => {
    const guard = new ConfirmGuard();
    const states: unknown[] = [];

    const first = guard.open({ title: 'T', message: 'M' }, (s) => states.push(s));
    expect(guard.isOpen()).toBe(true);

    await expect(guard.open({ title: 'T2', message: 'M2' }, (s) => states.push(s))).rejects.toThrow(
      'Confirm dialog is already open',
    );
    // The rejected call never touches state, so ConfirmProvider keeps the open dialog's typed reason.
    expect(states).toHaveLength(1);

    guard.close({ confirmed: true, reason: 'ok' }, (s) => states.push(s));
    await expect(first).resolves.toEqual({ confirmed: true, reason: 'ok' });
    expect(guard.isOpen()).toBe(false);

    const second = guard.open({ title: 'T3', message: 'M3' }, (s) => states.push(s));
    guard.close({ confirmed: false }, (s) => states.push(s));
    await expect(second).resolves.toEqual({ confirmed: false });
  });
});
