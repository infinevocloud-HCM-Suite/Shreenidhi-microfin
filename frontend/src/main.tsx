import '@fontsource/roboto/300.css';
import '@fontsource/roboto/400.css';
import '@fontsource/roboto/500.css';
import '@fontsource/roboto/700.css';
import { StrictMode } from 'react';
import { createRoot } from 'react-dom/client';
import { CssBaseline, ThemeProvider } from '@mui/material';
import { LocalizationProvider } from '@mui/x-date-pickers';
import { AdapterDayjs } from '@mui/x-date-pickers/AdapterDayjs';
import { Provider } from 'react-redux';
import { RouterProvider } from 'react-router';
import { router } from './app/routes';
import { store } from './app/store';
import { appTheme } from './app/theme';
import { attachSessionStorageListener } from './features/core/auth/authSlice';
import { setApiClientHooks } from './shared/api/client';
import { ConfirmProvider } from './shared/feedback/ConfirmProvider';
import { NotifyProvider } from './shared/feedback/NotifyProvider';
import { PreviewProvider } from './shared/files/PreviewProvider';
import { PICKER_DATE_FORMATS } from './shared/format/date';
import { initI18n } from './shared/i18n';

async function bootstrap() {
  await initI18n();
  attachSessionStorageListener(store);

  setApiClientHooks({
    onUnauthorized: (returnTo, reason) => {
      const qs = new URLSearchParams();
      if (reason) qs.set('reason', reason);
      qs.set('returnTo', returnTo);
      void router.navigate(`/login?${qs.toString()}`, {
        replace: true,
      });
    },
    getCurrentPath: () =>
      `${router.state.location.pathname}${router.state.location.search}`,
  });

  createRoot(document.getElementById('root')!).render(
    <StrictMode>
      <Provider store={store}>
        <ThemeProvider theme={appTheme}>
          <CssBaseline />
          <LocalizationProvider dateAdapter={AdapterDayjs} dateFormats={PICKER_DATE_FORMATS}>
            <NotifyProvider>
              <ConfirmProvider>
                <PreviewProvider>
                  <RouterProvider router={router} />
                </PreviewProvider>
              </ConfirmProvider>
            </NotifyProvider>
          </LocalizationProvider>
        </ThemeProvider>
      </Provider>
    </StrictMode>,
  );
}

void bootstrap();
