import {
  Box,
  Button,
  Card,
  CardContent,
  Container,
  Typography,
} from '@mui/material';
import { useTranslation } from 'react-i18next';
import { useDispatch, useSelector } from 'react-redux';
import { Navigate, useNavigate } from 'react-router';
import type { AppDispatch, RootState } from '../../../app/store';
import type { Session } from '../../../shared/api/types';
import { authApi } from './authApi';
import { loggedOut, sessionStarted } from './authSlice';
import { PasswordForm } from './PasswordForm';

export function ChangePasswordPage() {
  const { t } = useTranslation(['auth']);
  const dispatch = useDispatch<AppDispatch>();
  const navigate = useNavigate();
  const auth = useSelector((state: RootState) => state.auth);

  if (auth.status !== 'authenticated' || !auth.user) {
    return <Navigate to="/login" replace />;
  }

  if (!auth.mustResetPassword) {
    if (!auth.workspace && auth.user.workspaces.length > 1) {
      return <Navigate to="/select-workspace" replace />;
    }
    return <Navigate to="/app" replace />;
  }

  function handleSuccess(session: Session) {
    dispatch(sessionStarted(session));
    if (session.user.workspaces.length === 0) {
      navigate('/unauthorized', { replace: true });
    } else if (!session.workspace && session.user.workspaces.length > 1) {
      navigate('/select-workspace', { replace: true });
    } else {
      navigate('/app', { replace: true });
    }
  }

  async function handleLogout() {
    try {
      await authApi.logout();
    } catch {
      // Ignore server errors during logout
    } finally {
      dispatch(loggedOut());
      navigate('/login', { replace: true });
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
              {t('auth:title')}
            </Typography>
            <Typography variant="body2" color="text.secondary" sx={{ mb: 2 }}>
              {t('auth:subtitle')}
            </Typography>

            <PasswordForm onSuccess={handleSuccess} />

            <Box sx={{ mt: 2, textAlign: 'right' }}>
              <Button variant="text" size="small" onClick={() => void handleLogout()}>
                {t('auth:logout')}
              </Button>
            </Box>
          </CardContent>
        </Card>
      </Container>
    </Box>
  );
}
