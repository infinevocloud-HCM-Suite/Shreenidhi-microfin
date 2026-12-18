import { useCallback, useEffect, useRef, useState } from 'react';

export const LAST_ACTIVITY_KEY = 'sn.lastActivity';
const ACTIVITY_THROTTLE_MS = 15_000;
const CHECK_INTERVAL_MS = 30_000;
const WARNING_WINDOW_MS = 60_000;
const DEFAULT_IDLE_MINUTES = 30;

function readLastActivity(fallback: number): number {
  if (typeof localStorage === 'undefined') return fallback;
  const raw = localStorage.getItem(LAST_ACTIVITY_KEY);
  const parsed = raw ? Number(raw) : NaN;
  return Number.isFinite(parsed) && parsed > 0 ? parsed : fallback;
}

function writeLastActivity(ts: number): void {
  if (typeof localStorage !== 'undefined') {
    localStorage.setItem(LAST_ACTIVITY_KEY, String(ts));
  }
}

export interface IdleLogoutState {
  warningOpen: boolean;
  secondsRemaining: number;
  stayLoggedIn: () => void;
}

/**
 * Monitors shared user activity via {@code sn.lastActivity}, shows a 60-second countdown dialog,
 * and triggers idle logout at {@code idleMinutes} (T-04 rule 21).
 */
export function useIdleLogout(
  enabled: boolean,
  idleMinutes: number | undefined,
  onIdleTimeout: (effectiveMinutes: number) => Promise<void> | void,
): IdleLogoutState {
  const effectiveMinutes =
    typeof idleMinutes === 'number' && idleMinutes > 0 ? idleMinutes : DEFAULT_IDLE_MINUTES;

  const [warningOpen, setWarningOpen] = useState(false);
  const [secondsRemaining, setSecondsRemaining] = useState(60);

  const lastWriteRef = useRef(0);
  const timedOutRef = useRef(false);
  const callbackRef = useRef(onIdleTimeout);
  callbackRef.current = onIdleTimeout;

  const recordActivity = useCallback((force: boolean) => {
    if (!enabled) return;
    const now = Date.now();
    if (!force && now - lastWriteRef.current < ACTIVITY_THROTTLE_MS) {
      return;
    }
    lastWriteRef.current = now;
    writeLastActivity(now);
    if (force) {
      timedOutRef.current = false;
      setWarningOpen(false);
      setSecondsRemaining(60);
    }
  }, [enabled]);

  const stayLoggedIn = useCallback(() => {
    recordActivity(true);
  }, [recordActivity]);

  const evaluate = useCallback(() => {
    if (!enabled || timedOutRef.current) return;
    const now = Date.now();
    const last = readLastActivity(now);
    const idleMs = effectiveMinutes * 60_000;
    const remainingMs = last + idleMs - now;

    if (remainingMs <= 0) {
      timedOutRef.current = true;
      setWarningOpen(false);
      void callbackRef.current(effectiveMinutes);
      return;
    }

    if (remainingMs <= WARNING_WINDOW_MS) {
      setWarningOpen(true);
      setSecondsRemaining(Math.max(1, Math.ceil(remainingMs / 1000)));
    } else {
      setWarningOpen(false);
    }
  }, [enabled, effectiveMinutes]);

  useEffect(() => {
    if (!enabled) {
      setWarningOpen(false);
      return;
    }
    timedOutRef.current = false;
    const existing = typeof localStorage !== 'undefined' ? localStorage.getItem(LAST_ACTIVITY_KEY) : null;
    if (!existing) {
      const now = Date.now();
      lastWriteRef.current = now;
      writeLastActivity(now);
    }

    const onActivity = () => recordActivity(false);
    const onVisibility = () => {
      if (document.visibilityState === 'visible') {
        evaluate();
      }
    };

    const events: Array<keyof WindowEventMap> = ['pointerdown', 'keydown', 'touchstart', 'wheel'];
    events.forEach((ev) => window.addEventListener(ev, onActivity, { passive: true }));
    document.addEventListener('visibilitychange', onVisibility);

    const checkId = window.setInterval(evaluate, CHECK_INTERVAL_MS);

    return () => {
      events.forEach((ev) => window.removeEventListener(ev, onActivity));
      document.removeEventListener('visibilitychange', onVisibility);
      window.clearInterval(checkId);
    };
  }, [enabled, recordActivity, evaluate]);

  useEffect(() => {
    if (!warningOpen) return;
    const tickId = window.setInterval(evaluate, 1000);
    return () => window.clearInterval(tickId);
  }, [warningOpen, evaluate]);

  return { warningOpen, secondsRemaining, stayLoggedIn };
}
