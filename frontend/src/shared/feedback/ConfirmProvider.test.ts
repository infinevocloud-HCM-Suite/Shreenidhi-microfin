import { describe, expect, it, vi } from 'vitest';
import { ConfirmGuard, openConfirm } from './confirmGuard';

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

  it('openConfirm clears the reason on a real open only, never on a rejected second call', async () => {
    const guard = new ConfirmGuard();
    const setActive = vi.fn();
    const clearReason = vi.fn();

    void openConfirm(guard, { title: 'T', message: 'M' }, setActive, clearReason);
    expect(clearReason).toHaveBeenCalledTimes(1);
    expect(setActive).toHaveBeenCalledTimes(1);

    // The user has typed a reason into the open dialog; a second confirm() is a developer mistake.
    await expect(openConfirm(guard, { title: 'T2', message: 'M2' }, setActive, clearReason)).rejects.toThrow(
      'Confirm dialog is already open',
    );
    expect(clearReason).toHaveBeenCalledTimes(1);
    expect(setActive).toHaveBeenCalledTimes(1);
  });
});
