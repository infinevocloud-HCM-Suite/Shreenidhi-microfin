import { useState, type FormEvent } from 'react';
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
import { Link as RouterLink, useSearchParams } from 'react-router';
import { toApiError } from '../../../shared/api/client';
import { resolveErrorMessage } from '../../../shared/api/errorMessage';
import { authApi } from './authApi';

export function ResetPasswordPage() {
  const { t } = useTranslation(['auth', 'errors']);
  const [searchParams] = useSearchParams();
  const token = searchParams.get('token')?.trim() ?? '';

  const [newPassword, setNewPassword] = useState('');
  const [confirmPassword, setConfirmPassword] = useState('');
  const [submitting, setSubmitting] = useState(false);
  const [succeeded, setSucceeded] = useState(false);
  const [errorMessage, setErrorMessage] = useState<string | null>(null);
  const [tokenInvalid, setTokenInvalid] = useState(false);
  const [fieldErrors, setFieldErrors] = useState<string[]>([]);

  async function handleSubmit(event: FormEvent) {
    event.preventDefault();
    setErrorMessage(null);
    setTokenInvalid(false);
    setFieldErrors([]);

    if (newPassword !== confirmPassword) {
      setErrorMessage(t('auth:confirmMismatch'));
      return;
    }

    setSubmitting(true);
    try {
      await authApi.resetPassword(token, newPassword);
      setSucceeded(true);
    } catch (err) {
      const apiError = toApiError(err);
      if (apiError.code === 'RESET_TOKEN_INVALID') {
        setTokenInvalid(true);
        setErrorMessage(resolveErrorMessage(apiError, t));
      } else if (apiError.code === 'VALIDATION_FAILED' && apiError.errors?.length) {
        const msgs = apiError.errors.map((e) => {
          const translated = t(`errors:${e.code}`, { defaultValue: '' });
          return translated || e.message;
        });
        setFieldErrors(msgs);
      } else {
        setErrorMessage(resolveErrorMessage(apiError, t));
      }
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
              {t('auth:resetPassword.title')}
            </Typography>
            <Typography variant="body2" color="text.secondary" sx={{ mb: 2 }}>
              {t('auth:resetPassword.subtitle')}
            </Typography>

            {!token ? (
              <Box>
                <Alert severity="error" sx={{ mb: 2 }}>
                  {t('auth:resetPassword.missingToken')}
                </Alert>
                <Box sx={{ display: 'flex', justifyContent: 'space-between', mt: 2 }}>
                  <Link component={RouterLink} to="/forgot-password" variant="body2">
                    {t('auth:resetPassword.requestNewLink')}
                  </Link>
                  <Link component={RouterLink} to="/login" variant="body2">
                    {t('auth:forgotPassword.backToLogin')}
                  </Link>
                </Box>
              </Box>
            ) : succeeded ? (
              <Box>
                <Alert severity="success" sx={{ mb: 2 }}>
                  {t('auth:resetPassword.success')}
                </Alert>
                <Button component={RouterLink} to="/login" variant="contained" fullWidth>
                  {t('auth:resetPassword.signIn')}
                </Button>
              </Box>
            ) : (
              <Box component="form" onSubmit={(e) => void handleSubmit(e)} noValidate>
                {errorMessage ? (
                  <Alert severity="error" sx={{ mb: 2 }}>
                    {errorMessage}
                  </Alert>
                ) : null}

                {fieldErrors.length > 0 ? (
                  <Alert severity="error" sx={{ mb: 2 }}>
                    {fieldErrors.map((msg) => (
                      <Box key={msg}>{msg}</Box>
                    ))}
                  </Alert>
                ) : null}

                <TextField
                  fullWidth
                  margin="normal"
                  type="password"
                  label={t('auth:newPassword')}
                  value={newPassword}
                  onChange={(e) => setNewPassword(e.target.value)}
                  autoComplete="new-password"
                  required
                />
                <TextField
                  fullWidth
                  margin="normal"
                  type="password"
                  label={t('auth:confirmPassword')}
                  value={confirmPassword}
                  onChange={(e) => setConfirmPassword(e.target.value)}
                  autoComplete="new-password"
                  required
                />
                <Typography variant="caption" color="text.secondary" sx={{ display: 'block', mt: 0.5 }}>
                  {t('auth:policyHint')}
                </Typography>

                <Button
                  type="submit"
                  fullWidth
                  variant="contained"
                  size="large"
                  disabled={submitting}
                  sx={{ mt: 2 }}
                >
                  {submitting ? t('auth:resetPassword.submitting') : t('auth:resetPassword.submit')}
                </Button>

                <Box sx={{ display: 'flex', justifyContent: 'space-between', mt: 2 }}>
                  {tokenInvalid ? (
                    <Link component={RouterLink} to="/forgot-password" variant="body2">
                      {t('auth:resetPassword.requestNewLink')}
                    </Link>
                  ) : (
                    <span />
                  )}
                  <Link component={RouterLink} to="/login" variant="body2">
                    {t('auth:forgotPassword.backToLogin')}
                  </Link>
                </Box>
              </Box>
            )}
          </CardContent>
        </Card>
      </Container>
    </Box>
  );
}
