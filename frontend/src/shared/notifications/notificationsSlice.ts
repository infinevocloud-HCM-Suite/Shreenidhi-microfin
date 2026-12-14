import { createSlice, type PayloadAction } from '@reduxjs/toolkit';

export type NotificationSeverity = 'info' | 'success' | 'warning' | 'error';

export interface NotificationMessage {
  id: string;
  severity: NotificationSeverity;
  message: string;
  autoHideDuration: number | null;
}

interface NotificationsState {
  current: NotificationMessage | null;
  queue: NotificationMessage[];
}

const initialState: NotificationsState = {
  current: null,
  queue: [],
};

export function defaultAutoHideDuration(severity: NotificationSeverity): number | null {
  if (severity === 'success' || severity === 'info') return 4000;
  if (severity === 'warning') return 6000;
  return null;
}

const notificationsSlice = createSlice({
  name: 'notifications',
  initialState,
  reducers: {
    showNotification(
      state,
      action: PayloadAction<{
        severity: NotificationSeverity;
        message: string;
        autoHideDuration?: number | null;
      }>,
    ) {
      const next: NotificationMessage = {
        id: `${Date.now()}-${Math.random().toString(36).slice(2, 8)}`,
        severity: action.payload.severity,
        message: action.payload.message,
        autoHideDuration:
          action.payload.autoHideDuration !== undefined
            ? action.payload.autoHideDuration
            : defaultAutoHideDuration(action.payload.severity),
      };
      if (!state.current) {
        state.current = next;
      } else {
        state.queue.push(next);
      }
    },
    clearNotification(state) {
      state.current = state.queue.shift() ?? null;
    },
  },
});

export const { showNotification, clearNotification } = notificationsSlice.actions;
export default notificationsSlice.reducer;
