import { createAsyncThunk, createSlice } from '@reduxjs/toolkit';
import type { LoanType, MenuView } from '../../../shared/api/types';
import { loggedOut, sessionStarted, workspacePicked } from '../auth/authSlice';

export interface MenuState {
  status: 'idle' | 'loading' | 'ready' | 'error';
  view: MenuView | null;
  loadedFor: string | null;
}

const INITIAL_STATE: MenuState = {
  status: 'idle',
  view: null,
  loadedFor: null,
};

export function buildMenuSessionKey(
  userId: number | null | undefined,
  workspace: LoanType | null | undefined,
  actions: readonly string[],
): string {
  const sorted = [...actions].sort().join(',');
  return `${userId ?? ''}|${workspace ?? ''}|${sorted}`;
}

export const loadMenu = createAsyncThunk<
  MenuView,
  string,
  { state: { menu: MenuState } }
>(
  'menu/load',
  async () => {
    const { apiClient } = await import('../../../shared/api/client');
    const response = await apiClient.get<MenuView>('/me/menu');
    return response.data;
  },
  {
    condition: (sessionKey, { getState }) => {
      const { menu } = getState();
      return !(menu.status === 'loading' && menu.loadedFor === sessionKey);
    },
  },
);

const menuSlice = createSlice({
  name: 'menu',
  initialState: INITIAL_STATE,
  reducers: {},
  extraReducers: (builder) => {
    builder
      .addCase(loadMenu.pending, (state, action) => {
        state.status = 'loading';
        state.view = null;
        state.loadedFor = action.meta.arg;
      })
      .addCase(loadMenu.fulfilled, (state, action) => {
        if (state.loadedFor === action.meta.arg) {
          state.status = 'ready';
          state.view = action.payload;
        }
      })
      .addCase(loadMenu.rejected, (state, action) => {
        if (state.loadedFor === action.meta.arg) {
          state.status = 'error';
          state.view = null;
        }
      })
      .addCase(sessionStarted, (state, action) => {
        const nextKey = buildMenuSessionKey(
          action.payload.user?.id,
          action.payload.workspace,
          action.payload.actions,
        );
        return state.loadedFor && state.loadedFor !== nextKey ? INITIAL_STATE : state;
      })
      .addCase(loggedOut, () => INITIAL_STATE)
      .addCase(workspacePicked, () => INITIAL_STATE);
  },
});

export default menuSlice.reducer;
