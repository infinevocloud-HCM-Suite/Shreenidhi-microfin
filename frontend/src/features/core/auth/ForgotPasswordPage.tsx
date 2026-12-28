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
import { Link as RouterLink } from 'react-router';
import { toApiError } from '../../../shared/api/client';
import { resolveErrorMessage } from '../../../shared/api/errorMessage';
import { authApi } from './authApi';

export function ForgotPasswordPage() {
  const { t } = useTranslation(['auth', 'errors']);

  const [email, setEmail] = useState('');
  const [submitting, setSubmitting] = useState(false);
  const [submitted, setSubmitted] = useState(false);
  const [errorMessage, setErrorMessage] = useState<string | null>(null);
  const [emailError, setEmailError] = useState<string | null>(null);

  async function handleSubmit(event: FormEvent) {
    event.preventDefault();
    setSubmitting(true);
    setErrorMessage(null);
    setEmailError(null);
    try {
      await authApi.forgotPassword(email);
      setSubmitted(true);
    } catch (err) {
      const apiError = toApiError(err);
      const fieldErr = apiError.errors?.find((e) => e.field === 'email');
      if (fieldErr) {
        setEmailError(fieldErr.message);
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
              {t('auth:forgotPassword.title')}
            </Typography>
            <Typography variant="body2" color="text.secondary" sx={{ mb: 3 }}>
              {t('auth:forgotPassword.subtitle')}
            </Typography>

            {submitted ? (
              <Alert severity="success" sx={{ mb: 2 }}>
                {t('auth:forgotPassword.sent')}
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
                type="email"
                label={t('auth:forgotPassword.email')}
                value={email}
                onChange={(e) => setEmail(e.target.value)}
                error={Boolean(emailError)}
                helperText={emailError ?? undefined}
                autoComplete="email"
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
                {submitting ? t('auth:forgotPassword.submitting') : t('auth:forgotPassword.submit')}
              </Button>
              <Box sx={{ textAlign: 'center', mt: 2 }}>
                <Link component={RouterLink} to="/login" variant="body2">
                  {t('auth:forgotPassword.backToLogin')}
                </Link>
              </Box>
            </Box>
          </CardContent>
        </Card>
      </Container>
    </Box>
  );
}
