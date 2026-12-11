import { configureStore } from '@reduxjs/toolkit';
import authReducer, {
  createAuthPersistenceMiddleware,
  type AuthState,
} from '../features/core/auth/authSlice';
import menuReducer from '../features/core/menu/menuSlice';
import notificationsReducer from '../shared/notifications/notificationsSlice';

export function createAppStore(preloadedAuth?: AuthState) {
  return configureStore({
    reducer: {
      auth: authReducer,
      menu: menuReducer,
      notifications: notificationsReducer,
    },
    preloadedState: preloadedAuth ? { auth: preloadedAuth } : undefined,
    middleware: (getDefaultMiddleware) =>
      getDefaultMiddleware().concat(createAuthPersistenceMiddleware()),
  });
}

export const store = createAppStore();

export type AppStore = ReturnType<typeof createAppStore>;
export type RootState = ReturnType<AppStore['getState']>;
export type AppDispatch = AppStore['dispatch'];
