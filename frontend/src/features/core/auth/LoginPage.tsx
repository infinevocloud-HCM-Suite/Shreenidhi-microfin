import { useEffect, useState, type FormEvent } from 'react';
import {
  Alert,
  Box,
  Button,
  Card,
  CardContent,
  Container,
  Link,
  TextField,
  Typography,
} from '@mui/material';
import { useTranslation } from 'react-i18next';
import { useDispatch, useSelector } from 'react-redux';
import { Link as RouterLink, Navigate, useNavigate, useSearchParams } from 'react-router';
import { toApiError } from '../../../shared/api/client';
import { resolveErrorMessage } from '../../../shared/api/errorMessage';
import type { AppDispatch, RootState } from '../../../app/store';
import { authApi } from './authApi';
import { clearSkipReturnTo, sessionStarted } from './authSlice';

function sanitizeReturnTo(raw: string | null): string {
  if (!raw || !raw.startsWith('/app')) return '/app';
  return raw;
}

export function LoginPage() {
  const { t } = useTranslation(['auth', 'common', 'shell', 'errors']);
  const dispatch = useDispatch<AppDispatch>();
  const navigate = useNavigate();
  const [searchParams] = useSearchParams();
  const auth = useSelector((state: RootState) => state.auth);

  const [username, setUsername] = useState('');
  const [password, setPassword] = useState('');
  const [submitting, setSubmitting] = useState(false);
  const [errorMessage, setErrorMessage] = useState<string | null>(null);

  const returnTo = sanitizeReturnTo(searchParams.get('returnTo'));
  const reason = searchParams.get('reason');
  const rawMinutes = Number(searchParams.get('minutes'));
  const idleMinutes = Number.isFinite(rawMinutes) && rawMinutes > 0 ? Math.trunc(rawMinutes) : 30;
  const infoMessage =
    reason === 'idle'
      ? t('auth:sessionBanners.idle', { count: idleMinutes })
      : reason === 'expired'
        ? t('auth:sessionBanners.expired')
        : reason === 'revoked'
          ? t('auth:sessionBanners.revoked')
          : null;

  useEffect(() => {
    clearSkipReturnTo();
  }, []);

  if (auth.status === 'authenticated' && auth.user) {
    if (auth.mustResetPassword) {
      return <Navigate to="/change-password" replace />;
    }
    if (!auth.workspace) {
      if (auth.user.workspaces.length === 0) {
        return <Navigate to="/unauthorized" replace />;
      }
      return (
        <Navigate
          to={`/select-workspace?returnTo=${encodeURIComponent(returnTo)}`}
          replace
        />
      );
    }
    return <Navigate to={returnTo} replace />;
  }

  async function handleSubmit(event: FormEvent) {
    event.preventDefault();
    setSubmitting(true);
    setErrorMessage(null);
    try {
      const session = await authApi.login(username, password);
      dispatch(sessionStarted(session));

      if (session.mustResetPassword) {
        navigate('/change-password', { replace: true });
      } else if (session.user.workspaces.length === 0) {
        navigate('/unauthorized', { replace: true });
      } else if (session.workspace === null) {
        navigate(`/select-workspace?returnTo=${encodeURIComponent(returnTo)}`, {
          replace: true,
        });
      } else {
        navigate(returnTo, { replace: true });
      }
    } catch (err) {
      const apiError = toApiError(err);
      setErrorMessage(resolveErrorMessage(apiError, t));
    } finally {
      setSubmitting(false);
    }
  }

  return (
    <Box
      sx={{
        minHeight: '100vh',
        display: 'flex',
        alignItems: 'center',
        bgcolor: 'background.default',
        py: 4,
      }}
    >
      <Container maxWidth="xs">
        <Card>
          <CardContent sx={{ p: 3 }}>
            <Typography variant="h5" component="h1" gutterBottom>
              {t('shell:login.title')}
            </Typography>
            <Typography variant="body2" color="text.secondary" sx={{ mb: 3 }}>
              {t('shell:login.subtitle')}
            </Typography>

            {infoMessage ? (
              <Alert severity="info" sx={{ mb: 2 }}>
                {infoMessage}
              </Alert>
            ) : null}

            {errorMessage ? (
              <Alert severity="error" sx={{ mb: 2 }}>
                {errorMessage}
              </Alert>
            ) : null}

            <Box component="form" onSubmit={(e) => void handleSubmit(e)} noValidate>
              <TextField
                fullWidth
                margin="normal"
                label={t('shell:login.username')}
                value={username}
                onChange={(e) => setUsername(e.target.value)}
                autoComplete="username"
                required
              />
              <TextField
                fullWidth
                margin="normal"
                type="password"
                label={t('shell:login.password')}
                value={password}
                onChange={(e) => setPassword(e.target.value)}
                autoComplete="current-password"
                required
              />
              <Button
                type="submit"
                fullWidth
                variant="contained"
                size="large"
                disabled={submitting}
                sx={{ mt: 2 }}
              >
                {submitting ? t('shell:login.submitting') : t('shell:login.submit')}
              </Button>
              <Box sx={{ textAlign: 'center', mt: 2 }}>
                <Link component={RouterLink} to="/forgot-password" variant="body2">
                  {t('shell:login.forgotPassword')}
                </Link>
              </Box>
              {import.meta.env.VITE_SHOW_APK_LINK === '1' ? (
                <Link
                  href="/downloads/shreenidhi-finance.apk"
                  sx={{ display: 'block', textAlign: 'center', mt: 2 }}
                >
                  {t('shell:login.downloadApp')}
                </Link>
              ) : null}
            </Box>
          </CardContent>
        </Card>
      </Container>
    </Box>
  );
}
