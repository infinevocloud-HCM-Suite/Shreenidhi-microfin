import { createSlice, type PayloadAction } from '@reduxjs/toolkit';

export type NotificationSeverity = 'info' | 'success' | 'warning' | 'error';

export interface NotificationMessage {
  id: string;
  severity: NotificationSeverity;
  message: string;
}

interface NotificationsState {
  current: NotificationMessage | null;
}

const initialState: NotificationsState = {
  current: null,
};

const notificationsSlice = createSlice({
  name: 'notifications',
  initialState,
  reducers: {
    showNotification(
      state,
      action: PayloadAction<{ severity: NotificationSeverity; message: string }>,
    ) {
      state.current = {
        id: `${Date.now()}-${Math.random().toString(36).slice(2, 8)}`,
        severity: action.payload.severity,
        message: action.payload.message,
      };
    },
    clearNotification(state) {
      state.current = null;
    },
  },
});

export const { showNotification, clearNotification } = notificationsSlice.actions;
export default notificationsSlice.reducer;
