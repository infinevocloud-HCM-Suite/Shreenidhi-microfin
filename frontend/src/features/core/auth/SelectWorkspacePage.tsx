import { useState } from 'react';
import {
  Alert,
  Box,
  Card,
  CardActionArea,
  CardContent,
  Checkbox,
  Container,
  FormControlLabel,
  Grid,
  Typography,
} from '@mui/material';
import BusinessCenterIcon from '@mui/icons-material/BusinessCenter';
import GroupsIcon from '@mui/icons-material/Groups';
import { useTranslation } from 'react-i18next';
import { useDispatch, useSelector } from 'react-redux';
import { Navigate, useNavigate, useSearchParams } from 'react-router';
import { toApiError } from '../../../shared/api/client';
import { resolveErrorMessage } from '../../../shared/api/errorMessage';
import type { LoanType } from '../../../shared/api/types';
import { showNotification } from '../../../shared/notifications/notificationsSlice';
import type { AppDispatch, RootState } from '../../../app/store';
import { authApi } from './authApi';
import { sessionStarted } from './authSlice';

function sanitizeReturnTo(raw: string | null): string {
  if (!raw || !raw.startsWith('/app')) return '/app';
  return raw;
}

export function SelectWorkspacePage() {
  const { t } = useTranslation(['common', 'shell', 'errors']);
  const dispatch = useDispatch<AppDispatch>();
  const navigate = useNavigate();
  const [searchParams] = useSearchParams();
  const auth = useSelector((state: RootState) => state.auth);

  const initialAlwaysStart = Boolean(auth.user?.defaultWorkspace);
  const [alwaysStart, setAlwaysStart] = useState(initialAlwaysStart);
  const [submitting, setSubmitting] = useState(false);
  const [errorMessage, setErrorMessage] = useState<string | null>(null);

  if (auth.status !== 'authenticated' || !auth.user) {
    return <Navigate to="/login" replace />;
  }

  if (auth.mustResetPassword) {
    return <Navigate to="/change-password" replace />;
  }

  if (auth.user.workspaces.length === 0) {
    return <Navigate to="/unauthorized" replace />;
  }

  const currentUser = auth.user;
  const returnTo = sanitizeReturnTo(searchParams.get('returnTo'));

  async function handleSelect(choice: LoanType) {
    if (submitting) return;
    setSubmitting(true);
    setErrorMessage(null);
    try {
      const data = await authApi.pickWorkspace(choice);
      dispatch(sessionStarted(data));
      const checkboxChanged = alwaysStart !== initialAlwaysStart;
      if (checkboxChanged || (alwaysStart && currentUser.defaultWorkspace !== choice)) {
        try {
          await authApi.setDefaultWorkspace(alwaysStart ? choice : null);
        } catch {
          dispatch(
            showNotification({
              severity: 'error',
              message: t('shell:workspace.saveDefaultFailed'),
            }),
          );
        }
      }
      navigate(returnTo, { replace: true });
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
      <Container maxWidth="sm">
        <Typography variant="h5" component="h1" gutterBottom align="center">
          {t('shell:workspace.title')}
        </Typography>
        <Typography variant="body2" color="text.secondary" align="center" sx={{ mb: 3 }}>
          {t('shell:workspace.subtitle')}
        </Typography>

        {errorMessage ? (
          <Alert severity="error" sx={{ mb: 2 }}>
            {errorMessage}
          </Alert>
        ) : null}

        <Grid container spacing={2}>
          {currentUser.workspaces.map((ws) => {
            const roleNames = currentUser.workspaceRoles?.[ws];
            return (
              <Grid size={{ xs: 12, sm: 6 }} key={ws}>
                <Card>
                  <CardActionArea
                    disabled={submitting}
                    onClick={() => void handleSelect(ws)}
                    sx={{ p: 2 }}
                  >
                    <CardContent sx={{ textAlign: 'center' }}>
                      {ws === 'BUSINESS' ? (
                        <BusinessCenterIcon color="primary" sx={{ fontSize: 40, mb: 1 }} />
                      ) : (
                        <GroupsIcon color="primary" sx={{ fontSize: 40, mb: 1 }} />
                      )}
                      <Typography variant="h6">
                        {t(`common:workspaces.${ws}`)}
                      </Typography>
                      <Typography variant="body2" color="text.secondary">
                        {ws === 'BUSINESS'
                          ? t('shell:workspace.businessDescription')
                          : t('shell:workspace.groupDescription')}
                      </Typography>
                      {roleNames && roleNames.length > 0 ? (
                        <Typography
                          variant="body2"
                          color="text.secondary"
                          sx={{ mt: 1 }}
                          data-testid={`workspace-roles-${ws}`}
                        >
                          {t('shell:workspace.asRoles', { roles: roleNames.join(', ') })}
                        </Typography>
                      ) : null}
                    </CardContent>
                  </CardActionArea>
                </Card>
              </Grid>
            );
          })}
        </Grid>

        <Box sx={{ mt: 2, display: 'flex', justifyContent: 'center' }}>
          <FormControlLabel
            control={
              <Checkbox
                checked={alwaysStart}
                disabled={submitting}
                onChange={(e) => setAlwaysStart(e.target.checked)}
              />
            }
            label={t('shell:workspace.alwaysStartHere')}
          />
        </Box>
      </Container>
    </Box>
  );
}
