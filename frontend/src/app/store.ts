import { configureStore, type Middleware } from '@reduxjs/toolkit';
import authReducer, {
  createAuthPersistenceMiddleware,
  loggedOut,
  sessionStarted,
  workspacePicked,
  type AuthState,
} from '../features/core/auth/authSlice';
import menuReducer from '../features/core/menu/menuSlice';
import { baseApi } from '../shared/api/baseApi';
import notificationsReducer from '../shared/notifications/notificationsSlice';

/** What cached API data depends on: a silent token refresh that keeps all of these keeps the cache. */
export function authCacheKey(auth: AuthState): string {
  if (auth.status !== 'authenticated' || !auth.user) return 'anonymous';
  const branches = [...auth.user.branchIds].sort((a, b) => a - b).join(',');
  const actions = [...auth.actions].sort().join(',');
  return `${auth.user.id}|${auth.workspace ?? ''}|${branches}|${actions}`;
}

const resetApiOnAuthChangeMiddleware: Middleware = (storeApi) => (next) => (action) => {
  const isAuthAction =
    loggedOut.match(action) || sessionStarted.match(action) || workspacePicked.match(action);
  const before = isAuthAction ? authCacheKey(storeApi.getState().auth as AuthState) : null;
  const result = next(action);
  if (isAuthAction && before !== authCacheKey(storeApi.getState().auth as AuthState)) {
    storeApi.dispatch(baseApi.util.resetApiState());
  }
  return result;
};

export function createAppStore(preloadedAuth?: AuthState) {
  return configureStore({
    reducer: {
      auth: authReducer,
      menu: menuReducer,
      notifications: notificationsReducer,
      [baseApi.reducerPath]: baseApi.reducer,
    },
    preloadedState: preloadedAuth ? { auth: preloadedAuth } : undefined,
    middleware: (getDefaultMiddleware) =>
      getDefaultMiddleware()
        .concat(createAuthPersistenceMiddleware())
        .concat(baseApi.middleware)
        .concat(resetApiOnAuthChangeMiddleware),
  });
}

export const store = createAppStore();

export type AppStore = ReturnType<typeof createAppStore>;
export type RootState = ReturnType<AppStore['getState']>;
export type AppDispatch = AppStore['dispatch'];
