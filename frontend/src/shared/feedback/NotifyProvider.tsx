import { useCallback, useMemo, type ReactNode } from 'react';
import { useTranslation } from 'react-i18next';
import { useDispatch } from 'react-redux';
import type { AppDispatch } from '../../app/store';
import { toApiError } from '../api/client';
import { NotificationSnackbar } from '../notifications/NotificationSnackbar';
import {
  showNotification,
  type NotificationSeverity,
} from '../notifications/notificationsSlice';
import {
  NotifyContext,
  appendRequestRef,
  formatApiErrorNotification,
  type NotifyApi,
  type NotifyOptions,
} from './feedbackContext';

export function NotifyProvider({ children }: { children: ReactNode }) {
  const { t, i18n } = useTranslation(['shared', 'errors', 'common']);
  const dispatch = useDispatch<AppDispatch>();

  const emit = useCallback(
    (severity: NotificationSeverity, messageOrKey: string, opts?: NotifyOptions) => {
      const resolved = i18n.exists(messageOrKey) ? i18n.t(messageOrKey) : messageOrKey;
      const message =
        severity === 'error' ? appendRequestRef(resolved, opts?.requestId) : resolved;
      dispatch(showNotification({ severity, message }));
    },
    [dispatch, i18n],
  );

  const api = useMemo<NotifyApi>(
    () => ({
      success: (msg, opts) => emit('success', msg, opts),
      info: (msg, opts) => emit('info', msg, opts),
      warning: (msg, opts) => emit('warning', msg, opts),
      error: (msg, opts) => emit('error', msg, opts),
      apiError: (rawErr) => {
        const parsed = toApiError(rawErr);
        const text = formatApiErrorNotification(parsed, t);
        dispatch(showNotification({ severity: 'error', message: text }));
      },
    }),
    [dispatch, emit, t],
  );

  return (
    <NotifyContext.Provider value={api}>
      {children}
      <NotificationSnackbar />
    </NotifyContext.Provider>
  );
}
