import { createSlice, type Middleware, type PayloadAction } from '@reduxjs/toolkit';
import type { LoanType, Session, SessionUser, SupportedLanguage } from '../../../shared/api/types';
import i18n, { isSupportedLanguage } from '../../../shared/i18n';

export const SESSION_STORAGE_KEY = 'sn.session';

export interface AuthState {
  status: 'anonymous' | 'authenticated';
  accessToken: string | null;
  expiresAt?: string | null;
  refreshToken?: string | null;
  refreshExpiresAt?: string | null;
  idleMinutes?: number;
  user: SessionUser | null;
  workspace: LoanType | null;
  actions: string[];
  mustResetPassword?: boolean;
}

export const ANONYMOUS_AUTH_STATE: AuthState = {
  status: 'anonymous',
  accessToken: null,
  expiresAt: null,
  refreshToken: null,
  refreshExpiresAt: null,
  idleMinutes: undefined,
  user: null,
  workspace: null,
  actions: [],
  mustResetPassword: false,
};

function isLoanType(value: unknown): value is LoanType {
  return value === 'BUSINESS' || value === 'GROUP';
}

function isValidSessionUser(value: unknown): value is SessionUser {
  if (!value || typeof value !== 'object') return false;
  const u = value as Record<string, unknown>;
  return (
    typeof u.id === 'number' &&
    Number.isFinite(u.id) &&
    typeof u.username === 'string' &&
    typeof u.displayName === 'string' &&
    Array.isArray(u.workspaces) &&
    u.workspaces.every(isLoanType) &&
    Array.isArray(u.branchIds) &&
    u.branchIds.every((b) => typeof b === 'number' && Number.isFinite(b))
  );
}

export function isValidStoredAuthState(value: unknown): value is AuthState {
  if (!value || typeof value !== 'object') return false;
  const s = value as Record<string, unknown>;
  if (s.status !== 'authenticated') return false;
  if (typeof s.accessToken !== 'string' || s.accessToken.length === 0) return false;
  if (!isValidSessionUser(s.user)) return false;
  if (s.workspace !== null && !isLoanType(s.workspace)) return false;
  if (!Array.isArray(s.actions) || !s.actions.every((a) => typeof a === 'string')) return false;
  if (s.mustResetPassword !== undefined && typeof s.mustResetPassword !== 'boolean') return false;
  if (s.expiresAt !== undefined && s.expiresAt !== null && typeof s.expiresAt !== 'string') return false;
  if (s.refreshToken !== undefined && s.refreshToken !== null && typeof s.refreshToken !== 'string') return false;
  if (s.refreshExpiresAt !== undefined && s.refreshExpiresAt !== null && typeof s.refreshExpiresAt !== 'string') return false;
  if (s.idleMinutes !== undefined && typeof s.idleMinutes !== 'number') return false;
  return true;
}

export function loadAuthState(storage: Pick<Storage, 'getItem' | 'removeItem'> | undefined =
  typeof localStorage !== 'undefined' ? localStorage : undefined): AuthState {
  if (!storage) return ANONYMOUS_AUTH_STATE;
  const raw = storage.getItem(SESSION_STORAGE_KEY);
  if (!raw) return ANONYMOUS_AUTH_STATE;
  try {
    const parsed: unknown = JSON.parse(raw);
    if (isValidStoredAuthState(parsed)) {
      return parsed;
    }
  } catch {
    // Discard malformed session
  }
  storage.removeItem(SESSION_STORAGE_KEY);
  return ANONYMOUS_AUTH_STATE;
}

export type AuthRedirectReason = 'idle' | 'expired' | 'revoked';

let skipReturnToOnRedirect = false;
let loginRedirectReason: { reason: AuthRedirectReason; minutes?: number } | null = null;

export function shouldSkipReturnTo(): boolean {
  return skipReturnToOnRedirect;
}

export function getLoginRedirectReason(): { reason: AuthRedirectReason; minutes?: number } | null {
  return loginRedirectReason;
}

export function clearSkipReturnTo(): void {
  skipReturnToOnRedirect = false;
  loginRedirectReason = null;
}

const authSlice = createSlice({
  name: 'auth',
  initialState: (): AuthState => loadAuthState(),
  reducers: {
    sessionStarted(state, action: PayloadAction<Session>) {
      skipReturnToOnRedirect = false;
      loginRedirectReason = null;
      const {
        accessToken,
        expiresAt,
        refreshToken,
        refreshExpiresAt,
        idleMinutes,
        user,
        workspace,
        actions,
        mustResetPassword,
      } = action.payload;
      state.status = 'authenticated';
      state.accessToken = accessToken;
      state.expiresAt = expiresAt ?? null;
      state.refreshToken = refreshToken ?? null;
      state.refreshExpiresAt = refreshExpiresAt ?? null;
      state.idleMinutes = typeof idleMinutes === 'number' ? idleMinutes : undefined;
      state.user = user;
      state.workspace = workspace ?? null;
      state.actions = actions;
      state.mustResetPassword = Boolean(mustResetPassword);
    },
    workspacePicked: {
      reducer(state, action: PayloadAction<{ workspace: LoanType; actions: string[] }>) {
        if (state.status !== 'authenticated') return;
        state.workspace = action.payload.workspace;
        state.actions = action.payload.actions;
      },
      prepare(workspace: LoanType, actions: string[]) {
        return { payload: { workspace, actions } };
      },
    },
    preferredLanguageUpdated(state, action: PayloadAction<SupportedLanguage>) {
      if (state.status !== 'authenticated' || !state.user) return;
      state.user.preferredLanguage = action.payload;
    },
    loggedOut: {
      reducer() {
        return ANONYMOUS_AUTH_STATE;
      },
      prepare(opts?: { preserveReturnTo?: boolean; reason?: AuthRedirectReason; minutes?: number }) {
        skipReturnToOnRedirect = !opts?.preserveReturnTo;
        loginRedirectReason = opts?.reason
          ? { reason: opts.reason, minutes: opts.minutes }
          : null;
        return { payload: undefined };
      },
    },
  },
});

export const { sessionStarted, workspacePicked, preferredLanguageUpdated, loggedOut } = authSlice.actions;
export default authSlice.reducer;

export function createAuthPersistenceMiddleware(
  storage: Pick<Storage, 'setItem' | 'removeItem'> | undefined =
    typeof localStorage !== 'undefined' ? localStorage : undefined,
): Middleware {
  return (storeApi) => (next) => (action) => {
    const result = next(action);
    if (
      storage &&
      (sessionStarted.match(action) ||
        workspacePicked.match(action) ||
        preferredLanguageUpdated.match(action) ||
        loggedOut.match(action))
    ) {
      const state = (storeApi.getState() as { auth: AuthState }).auth;
      if (state.status === 'authenticated') {
        storage.setItem(SESSION_STORAGE_KEY, JSON.stringify(state));
        if (
          sessionStarted.match(action) &&
          isSupportedLanguage(state.user?.preferredLanguage) &&
          i18n.language !== state.user.preferredLanguage
        ) {
          void i18n.changeLanguage(state.user.preferredLanguage);
        }
      } else {
        storage.removeItem(SESSION_STORAGE_KEY);
        storage.removeItem('sn.lastActivity');
      }
    }
    return result;
  };
}

export function attachSessionStorageListener(
  storeApi: { dispatch: (action: unknown) => unknown },
  target: Pick<Window, 'addEventListener' | 'removeEventListener'> | undefined =
    typeof window !== 'undefined' ? window : undefined,
): () => void {
  if (!target) return () => {};
  const handler = (event: StorageEvent) => {
    if (event.key !== SESSION_STORAGE_KEY) return;
    if (!event.newValue) {
      storeApi.dispatch(loggedOut({ preserveReturnTo: true }));
      return;
    }
    try {
      const parsed: unknown = JSON.parse(event.newValue);
      if (isValidStoredAuthState(parsed)) {
        storeApi.dispatch(
          sessionStarted({
            accessToken: parsed.accessToken!,
            expiresAt: parsed.expiresAt ?? undefined,
            refreshToken: parsed.refreshToken ?? null,
            refreshExpiresAt: parsed.refreshExpiresAt ?? null,
            idleMinutes: parsed.idleMinutes,
            user: parsed.user!,
            workspace: parsed.workspace,
            actions: parsed.actions,
            mustResetPassword: parsed.mustResetPassword,
          }),
        );
      }
    } catch {
      // Ignore malformed cross-tab payload
    }
  };
  target.addEventListener('storage', handler as EventListener);
  return () => target.removeEventListener('storage', handler as EventListener);
}
