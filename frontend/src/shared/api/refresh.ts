import type { AppStore } from '../../app/store';
import {
  isValidStoredAuthState,
  SESSION_STORAGE_KEY,
  sessionStarted,
  type AuthState,
} from '../../features/core/auth/authSlice';
import type { ApiError, Session } from './types';

export type RefreshFn = (refreshToken: string) => Promise<Session>;

let inFlight: Promise<string> | null = null;

function readStoredSession(storage: Pick<Storage, 'getItem'> | undefined): AuthState | null {
  if (!storage) return null;
  const raw = storage.getItem(SESSION_STORAGE_KEY);
  if (!raw) return null;
  try {
    const parsed: unknown = JSON.parse(raw);
    return isValidStoredAuthState(parsed) ? parsed : null;
  } catch {
    return null;
  }
}

function toSessionPayload(stored: AuthState): Session {
  return {
    accessToken: stored.accessToken!,
    expiresAt: stored.expiresAt ?? undefined,
    refreshToken: stored.refreshToken ?? null,
    refreshExpiresAt: stored.refreshExpiresAt ?? null,
    idleMinutes: stored.idleMinutes,
    user: stored.user!,
    workspace: stored.workspace,
    actions: stored.actions,
    mustResetPassword: stored.mustResetPassword,
  };
}

async function runWithCrossTabLock<T>(work: () => Promise<T>): Promise<T> {
  if (typeof navigator !== 'undefined' && navigator.locks && typeof navigator.locks.request === 'function') {
    return navigator.locks.request('sn.refresh', work);
  }
  return work();
}

function expiredError(): ApiError {
  return {
    status: 401,
    code: 'SESSION_EXPIRED',
    title: 'Unauthorized',
    detail: 'Your session has ended. Please log in again.',
  };
}

/**
 * Single-flight refresh guarded across tabs via {@code navigator.locks} and localStorage
 * re-read for 409 REFRESH_RACE / stale-token protection (T-04 rules 19, 20).
 */
export function runSingleFlightRefresh(
  store: AppStore,
  heldRefreshToken: string | null | undefined,
  callRefresh: RefreshFn,
  storage: Pick<Storage, 'getItem'> | undefined =
    typeof localStorage !== 'undefined' ? localStorage : undefined,
): Promise<string> {
  if (inFlight) {
    return inFlight;
  }

  inFlight = runWithCrossTabLock(async () => {
    const storedBefore = readStoredSession(storage);
    const tokenInStore = store.getState().auth.refreshToken;
    const candidate = storedBefore?.refreshToken ?? tokenInStore ?? heldRefreshToken;

    if (!candidate) {
      throw expiredError();
    }

    if (
      storedBefore &&
      storedBefore.refreshToken &&
      heldRefreshToken &&
      storedBefore.refreshToken !== heldRefreshToken &&
      storedBefore.accessToken
    ) {
      store.dispatch(sessionStarted(toSessionPayload(storedBefore)));
      return storedBefore.accessToken;
    }

    try {
      const nextSession = await callRefresh(candidate);
      store.dispatch(sessionStarted(nextSession));
      return nextSession.accessToken;
    } catch (err) {
      const apiErr = err as ApiError;
      if (apiErr && apiErr.code === 'REFRESH_RACE') {
        const storedAfter = readStoredSession(storage);
        if (
          storedAfter &&
          storedAfter.refreshToken &&
          storedAfter.refreshToken !== candidate &&
          storedAfter.accessToken
        ) {
          store.dispatch(sessionStarted(toSessionPayload(storedAfter)));
          return storedAfter.accessToken;
        }
        throw expiredError();
      }
      throw err;
    }
  }).finally(() => {
    inFlight = null;
  });

  return inFlight;
}
