import { useEffect, useState } from 'react';
import {
  Alert,
  Box,
  Button,
  Card,
  CardContent,
  Chip,
  CircularProgress,
  Divider,
  FormControl,
  Grid,
  InputLabel,
  MenuItem,
  Select,
  Stack,
  Typography,
  type SelectChangeEvent,
} from '@mui/material';
import { useTranslation } from 'react-i18next';
import { useDispatch } from 'react-redux';
import { useNavigate } from 'react-router';
import type { AppDispatch } from '../../../app/store';
import { toApiError } from '../../../shared/api/client';
import { resolveErrorMessage } from '../../../shared/api/errorMessage';
import type { LoanType, ProfileView, Session, SupportedLanguage } from '../../../shared/api/types';
import { formatDateTime } from '../../../shared/format';
import { SUPPORTED_LANGUAGES } from '../../../shared/i18n';
import { showNotification } from '../../../shared/notifications/notificationsSlice';
import { authApi } from '../auth/authApi';
import { preferredLanguageUpdated, sessionStarted } from '../auth/authSlice';
import { PasswordForm } from '../auth/PasswordForm';

export function AccountPage() {
  const { t, i18n } = useTranslation(['account', 'common', 'errors']);
  const dispatch = useDispatch<AppDispatch>();
  const navigate = useNavigate();

  const [profile, setProfile] = useState<ProfileView | null>(null);
  const [loading, setLoading] = useState(true);
  const [savingDefault, setSavingDefault] = useState(false);
  const [savingLanguage, setSavingLanguage] = useState(false);
  const [errorMessage, setErrorMessage] = useState<string | null>(null);

  useEffect(() => {
    let active = true;
    async function loadProfile() {
      setLoading(true);
      setErrorMessage(null);
      try {
        const data = await authApi.me();
        if (active) {
          setProfile(data);
        }
      } catch (err) {
        if (active) {
          setErrorMessage(resolveErrorMessage(toApiError(err), t));
        }
      } finally {
        if (active) {
          setLoading(false);
        }
      }
    }
    void loadProfile();
    return () => {
      active = false;
    };
  }, [t]);

  function handlePasswordChanged(session: Session) {
    dispatch(sessionStarted(session));
    dispatch(
      showNotification({
        severity: 'success',
        message: t('account:passwordUpdated'),
      }),
    );
  }

  async function handleDefaultWorkspaceChange(event: SelectChangeEvent<string>) {
    const raw = event.target.value;
    const choice: LoanType | null = raw === 'BUSINESS' || raw === 'GROUP' ? raw : null;
    setSavingDefault(true);
    try {
      const updated = await authApi.setDefaultWorkspace(choice);
      setProfile(updated);
      dispatch(
        showNotification({
          severity: 'success',
          message: t('account:startInSaved'),
        }),
      );
    } catch (err) {
      dispatch(
        showNotification({
          severity: 'error',
          message: resolveErrorMessage(toApiError(err), t),
        }),
      );
    } finally {
      setSavingDefault(false);
    }
  }

  async function handleLanguageChange(event: SelectChangeEvent<string>) {
    const lang: SupportedLanguage = event.target.value === 'kn' ? 'kn' : 'en';
    setSavingLanguage(true);
    try {
      const updated = await authApi.setLanguage(lang);
      setProfile(updated);
      await i18n.changeLanguage(updated.preferredLanguage);
      dispatch(preferredLanguageUpdated(updated.preferredLanguage));
      dispatch(
        showNotification({
          severity: 'success',
          message: t('account:languageSaved'),
        }),
      );
    } catch (err) {
      dispatch(
        showNotification({
          severity: 'error',
          message: resolveErrorMessage(toApiError(err), t),
        }),
      );
    } finally {
      setSavingLanguage(false);
    }
  }

  return (
    <Stack spacing={3}>
      <Box sx={{ display: 'flex', alignItems: 'center', justifyContent: 'space-between', flexWrap: 'wrap', gap: 2 }}>
        <Typography variant="h4" component="h1">
          {t('account:title')}
        </Typography>
        {profile && profile.workspaces.length > 1 ? (
          <Button variant="outlined" onClick={() => navigate('/select-workspace')}>
            {t('account:switchWorkspace')}
          </Button>
        ) : null}
      </Box>

      <Card>
        <CardContent>
          <Typography variant="h6" gutterBottom>
            {t('account:profileTitle')}
          </Typography>
          <Divider sx={{ mb: 2 }} />

          {loading ? (
            <Box sx={{ display: 'flex', justifyContent: 'center', py: 4 }}>
              <CircularProgress />
            </Box>
          ) : errorMessage ? (
            <Alert severity="error">{errorMessage}</Alert>
          ) : profile ? (
            <Grid container spacing={2}>
              <Grid size={{ xs: 12, sm: 6 }}>
                <Typography variant="caption" color="text.secondary">
                  {t('account:name')}
                </Typography>
                <Typography variant="body1" data-testid="account-name">
                  {profile.displayName}
                </Typography>
              </Grid>
              <Grid size={{ xs: 12, sm: 6 }}>
                <Typography variant="caption" color="text.secondary">
                  {t('account:username')}
                </Typography>
                <Typography variant="body1">{profile.username}</Typography>
              </Grid>
              <Grid size={{ xs: 12, sm: 6 }}>
                <Typography variant="caption" color="text.secondary">
                  {t('account:email')}
                </Typography>
                <Typography variant="body1">{profile.email ?? t('account:none')}</Typography>
              </Grid>
              <Grid size={{ xs: 12, sm: 6 }}>
                <Typography variant="caption" color="text.secondary">
                  {t('account:phone')}
                </Typography>
                <Typography variant="body1" data-testid="account-phone">
                  {profile.phoneMasked ?? t('account:none')}
                </Typography>
              </Grid>
              <Grid size={{ xs: 12, sm: 6 }}>
                <Typography variant="caption" color="text.secondary">
                  {t('account:employeeCode')}
                </Typography>
                <Typography variant="body1">{profile.employeeCode ?? t('account:none')}</Typography>
              </Grid>
              <Grid size={{ xs: 12, sm: 6 }}>
                <Typography variant="caption" color="text.secondary">
                  {t('account:designation')}
                </Typography>
                <Typography variant="body1">{profile.designation ?? t('account:none')}</Typography>
              </Grid>
              <Grid size={{ xs: 12, sm: 6 }}>
                <Typography variant="caption" color="text.secondary">
                  {t('account:workspace')}
                </Typography>
                <Box sx={{ mt: 0.5 }}>
                  {profile.workspace ? (
                    <Chip label={t(`common:workspaces.${profile.workspace}`)} size="small" />
                  ) : (
                    <Typography variant="body1">{t('account:none')}</Typography>
                  )}
                </Box>
              </Grid>
              {profile.workspaces.length > 1 ? (
                <Grid size={{ xs: 12, sm: 6 }}>
                  <FormControl size="small" fullWidth disabled={savingDefault}>
                    <InputLabel id="start-in-select-label">{t('account:startIn')}</InputLabel>
                    <Select
                      labelId="start-in-select-label"
                      value={profile.defaultWorkspace ?? ''}
                      label={t('account:startIn')}
                      onChange={(e) => void handleDefaultWorkspaceChange(e)}
                    >
                      <MenuItem value="">{t('account:startInAsk')}</MenuItem>
                      <MenuItem value="BUSINESS">{t('common:workspaces.BUSINESS')}</MenuItem>
                      <MenuItem value="GROUP">{t('common:workspaces.GROUP')}</MenuItem>
                    </Select>
                  </FormControl>
                </Grid>
              ) : null}
              <Grid size={{ xs: 12, sm: 6 }}>
                <FormControl size="small" fullWidth disabled={savingLanguage}>
                  <InputLabel id="language-select-label">{t('account:language')}</InputLabel>
                  <Select
                    labelId="language-select-label"
                    value={profile.preferredLanguage}
                    label={t('account:language')}
                    onChange={(e) => void handleLanguageChange(e)}
                  >
                    {SUPPORTED_LANGUAGES.map((lang) => (
                      <MenuItem key={lang} value={lang}>
                        {t(`common:languages.${lang}`)}
                      </MenuItem>
                    ))}
                  </Select>
                </FormControl>
              </Grid>
              <Grid size={{ xs: 12, sm: 6 }}>
                <Typography variant="caption" color="text.secondary">
                  {t('account:roles')}
                </Typography>
                {profile.roles.length > 0 ? (
                  <Stack spacing={1} sx={{ mt: 0.5 }}>
                    {(['BUSINESS', 'GROUP'] as const)
                      .map((ws) => ({
                        ws,
                        items: profile.roles.filter((r) => r.loanType === ws || r.loanType === 'BOTH'),
                      }))
                      .filter((group) => group.items.length > 0)
                      .map((group) => (
                        <Box key={group.ws} data-testid={`account-roles-${group.ws}`}>
                          <Typography variant="subtitle2" component="div">
                            {t(`common:workspaces.${group.ws}`)}
                          </Typography>
                          <Stack direction="row" spacing={1} flexWrap="wrap" useFlexGap sx={{ mt: 0.5 }}>
                            {group.items.map((r) => (
                              <Chip key={`${group.ws}-${r.code}`} label={r.name} size="small" variant="outlined" />
                            ))}
                          </Stack>
                        </Box>
                      ))}
                  </Stack>
                ) : (
                  <Typography variant="body1">{t('account:none')}</Typography>
                )}
              </Grid>
              <Grid size={{ xs: 12, sm: 6 }}>
                <Typography variant="caption" color="text.secondary">
                  {t('account:branches')}
                </Typography>
                <Stack direction="row" spacing={1} flexWrap="wrap" useFlexGap sx={{ mt: 0.5 }}>
                  {profile.branches.length > 0 ? (
                    profile.branches.map((b) => <Chip key={b.id} label={b.name} size="small" variant="outlined" />)
                  ) : (
                    <Typography variant="body1">{t('account:none')}</Typography>
                  )}
                </Stack>
              </Grid>
              <Grid size={{ xs: 12, sm: 6 }}>
                <Typography variant="caption" color="text.secondary">
                  {t('account:lastLoginAt')}
                </Typography>
                <Typography variant="body1">
                  {profile.lastLoginAt ? formatDateTime(profile.lastLoginAt) : t('account:none')}
                </Typography>
              </Grid>
            </Grid>
          ) : null}
        </CardContent>
      </Card>

      <Card>
        <CardContent>
          <Typography variant="h6" gutterBottom>
            {t('account:changePasswordTitle')}
          </Typography>
          <Divider sx={{ mb: 2 }} />
          <Box sx={{ maxWidth: 420 }}>
            <PasswordForm onSuccess={handlePasswordChanged} />
          </Box>
        </CardContent>
      </Card>
    </Stack>
  );
}
