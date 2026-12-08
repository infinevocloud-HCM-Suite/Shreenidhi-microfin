import { configureStore } from '@reduxjs/toolkit';
import { describe, expect, it } from 'vitest';
import type { Session } from '../../../shared/api/types';
import authReducer, {
  ANONYMOUS_AUTH_STATE,
  SESSION_STORAGE_KEY,
  createAuthPersistenceMiddleware,
  loadAuthState,
  loggedOut,
  sessionStarted,
  workspacePicked,
} from './authSlice';
import { hasAnyAction } from './useCan';

function createMemoryStorage() {
  const data = new Map<string, string>();
  return {
    getItem: (key: string) => data.get(key) ?? null,
    setItem: (key: string, value: string) => {
      data.set(key, value);
    },
    removeItem: (key: string) => {
      data.delete(key);
    },
  };
}

describe('authSlice and persistence', () => {
  it('stores server-supplied workspace on sessionStarted and persists sn.session', () => {
    const storage = createMemoryStorage();
    const store = configureStore({
      reducer: { auth: authReducer },
      preloadedState: { auth: ANONYMOUS_AUTH_STATE },
      middleware: (getDefault) =>
        getDefault().concat(createAuthPersistenceMiddleware(storage)),
    });

    const session: Session = {
      accessToken: 'tok-1',
      user: {
        id: 7,
        username: 'asha',
        displayName: 'Asha',
        workspaces: ['BUSINESS'],
        branchIds: [3],
      },
      workspace: 'BUSINESS',
      actions: ['home.view'],
    };

    store.dispatch(sessionStarted(session));
    expect(store.getState().auth.status).toBe('authenticated');
    expect(store.getState().auth.workspace).toBe('BUSINESS');

    const loaded = loadAuthState(storage);
    expect(loaded).toEqual(store.getState().auth);

    store.dispatch(loggedOut());
    expect(store.getState().auth).toEqual(ANONYMOUS_AUTH_STATE);
    expect(storage.getItem(SESSION_STORAGE_KEY)).toBeNull();
  });

  it('handles workspacePicked and discards malformed stored sessions', () => {
    const storage = createMemoryStorage();
    storage.setItem(SESSION_STORAGE_KEY, JSON.stringify({ token: 'old-format' }));
    expect(loadAuthState(storage)).toEqual(ANONYMOUS_AUTH_STATE);
    expect(storage.getItem(SESSION_STORAGE_KEY)).toBeNull();

    storage.setItem(SESSION_STORAGE_KEY, '{not-json');
    expect(loadAuthState(storage)).toEqual(ANONYMOUS_AUTH_STATE);

    const store = configureStore({
      reducer: { auth: authReducer },
      preloadedState: { auth: ANONYMOUS_AUTH_STATE },
      middleware: (getDefault) =>
        getDefault().concat(createAuthPersistenceMiddleware(storage)),
    });

    store.dispatch(
      sessionStarted({
        accessToken: 'tok-2',
        user: {
          id: 9,
          username: 'ravi',
          displayName: 'Ravi',
          workspaces: ['BUSINESS', 'GROUP'],
          branchIds: [1],
        },
        workspace: null,
        actions: [],
      }),
    );
    expect(store.getState().auth.workspace).toBeNull();

    store.dispatch(workspacePicked('GROUP', ['home.view']));
    expect(store.getState().auth.workspace).toBe('GROUP');
    expect(store.getState().auth.actions).toEqual(['home.view']);
  });

  it('evaluates hasAnyAction with OR semantics', () => {
    expect(hasAnyAction(['home.view'], 'home.view')).toBe(true);
    expect(hasAnyAction(['home.view'], ['other.edit', 'home.view'])).toBe(true);
    expect(hasAnyAction(['home.view'], ['other.edit'])).toBe(false);
  });

  it('keeps workspace null when mustResetPassword is true and persists expiresAt', () => {
    const storage = createMemoryStorage();
    const store = configureStore({
      reducer: { auth: authReducer },
      preloadedState: { auth: ANONYMOUS_AUTH_STATE },
      middleware: (getDefault) =>
        getDefault().concat(createAuthPersistenceMiddleware(storage)),
    });

    store.dispatch(
      sessionStarted({
        accessToken: 'tok-pwd',
        expiresAt: '2026-12-05T09:45:00+05:30',
        user: {
          id: 10,
          username: 'new.user',
          displayName: 'New User',
          workspaces: ['BUSINESS'],
          branchIds: [],
        },
        workspace: null,
        actions: ['account.logout', 'account.password.change', 'account.view'],
        mustResetPassword: true,
      }),
    );

    expect(store.getState().auth.mustResetPassword).toBe(true);
    expect(store.getState().auth.workspace).toBeNull();
    expect(store.getState().auth.expiresAt).toBe('2026-12-05T09:45:00+05:30');
    expect(loadAuthState(storage)).toEqual(store.getState().auth);
  });
});
