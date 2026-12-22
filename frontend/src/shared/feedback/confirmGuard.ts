import type { ConfirmOptions, ConfirmResult } from './feedbackContext';

export interface ActiveConfirm {
  options: ConfirmOptions;
  resolve: (result: ConfirmResult) => void;
}

/**
 * Opens a confirm through the guard and clears the reason box only when it actually opens: a rejected second
 * call must leave the open dialog's typed reason alone (spec rule 18).
 */
export function openConfirm(
  guard: ConfirmGuard,
  options: ConfirmOptions,
  setActive: (active: ActiveConfirm | null) => void,
  clearReason: () => void,
): Promise<ConfirmResult> {
  return guard.open(options, (next) => {
    if (next) clearReason();
    setActive(next);
  });
}

export class ConfirmGuard {
  private current: ActiveConfirm | null = null;

  isOpen(): boolean {
    return this.current !== null;
  }

  open(
    options: ConfirmOptions,
    onStateChange: (active: ActiveConfirm | null) => void,
  ): Promise<ConfirmResult> {
    if (this.current !== null) {
      return Promise.reject(new Error('Confirm dialog is already open'));
    }
    return new Promise<ConfirmResult>((resolve) => {
      const entry: ActiveConfirm = { options, resolve };
      this.current = entry;
      onStateChange(entry);
    });
  }

  close(
    result: ConfirmResult,
    onStateChange: (active: ActiveConfirm | null) => void,
  ): void {
    const existing = this.current;
    this.current = null;
    onStateChange(null);
    existing?.resolve(result);
  }
}
