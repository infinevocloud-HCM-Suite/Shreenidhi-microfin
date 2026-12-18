import { Box, Button, Card, CardContent, Container, Stack, Typography } from '@mui/material';
import { useTranslation } from 'react-i18next';
import { useDispatch, useSelector } from 'react-redux';
import { useNavigate } from 'react-router';
import { firstAllowedFallbackPath } from '../../app/appRoutes';
import type { AppDispatch, RootState } from '../../app/store';
import { loggedOut } from '../../features/core/auth/authSlice';

export function UnauthorizedPage() {
  const { t } = useTranslation(['shell']);
  const dispatch = useDispatch<AppDispatch>();
  const navigate = useNavigate();
  const auth = useSelector((state: RootState) => state.auth);
  const menu = useSelector((state: RootState) => state.menu);

  const firstAllowed =
    menu.status === 'ready'
      ? (menu.view?.landingPath ?? null)
      : firstAllowedFallbackPath(auth.actions);
  const canSwitchWorkspace = (auth.user?.workspaces.length ?? 0) > 1;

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
        <Card>
          <CardContent sx={{ p: 3, textAlign: 'center' }}>
            <Typography variant="h5" component="h1" gutterBottom>
              {t('shell:unauthorized.title')}
            </Typography>
            <Typography variant="body1" color="text.secondary" sx={{ mb: 3 }}>
              {t('shell:unauthorized.message')}
            </Typography>
            <Stack direction="row" spacing={2} justifyContent="center" flexWrap="wrap">
              {firstAllowed ? (
                <Button variant="contained" onClick={() => navigate(firstAllowed)}>
                  {t('shell:unauthorized.backHome')}
                </Button>
              ) : null}
              {canSwitchWorkspace ? (
                <Button variant="outlined" onClick={() => navigate('/select-workspace')}>
                  {t('shell:unauthorized.switchWorkspace')}
                </Button>
              ) : null}
              {auth.status === 'authenticated' ? (
                <Button
                  variant="text"
                  onClick={() => {
                    dispatch(loggedOut());
                    navigate('/login', { replace: true });
                  }}
                >
                  {t('shell:unauthorized.logout')}
                </Button>
              ) : null}
            </Stack>
          </CardContent>
        </Card>
      </Container>
    </Box>
  );
}
