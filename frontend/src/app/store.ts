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

const resetApiOnAuthChangeMiddleware: Middleware = (storeApi) => (next) => (action) => {
  const result = next(action);
  if (loggedOut.match(action) || sessionStarted.match(action) || workspacePicked.match(action)) {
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
