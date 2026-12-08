import { useState, type FormEvent } from 'react';
import {
  Alert,
  Box,
  Button,
  FormHelperText,
  TextField,
} from '@mui/material';
import { useTranslation } from 'react-i18next';
import { toApiError } from '../../../shared/api/client';
import { resolveErrorMessage } from '../../../shared/api/errorMessage';
import type { Session } from '../../../shared/api/types';
import { authApi } from './authApi';

interface PasswordFormProps {
  onSuccess: (session: Session) => void;
}

export function PasswordForm({ onSuccess }: PasswordFormProps) {
  const { t } = useTranslation(['auth', 'errors']);
  const [currentPassword, setCurrentPassword] = useState('');
  const [newPassword, setNewPassword] = useState('');
  const [confirmPassword, setConfirmPassword] = useState('');
  const [submitting, setSubmitting] = useState(false);
  const [formError, setFormError] = useState<string | null>(null);
  const [newPasswordErrors, setNewPasswordErrors] = useState<string[]>([]);
  const [confirmError, setConfirmError] = useState<string | null>(null);

  async function handleSubmit(event: FormEvent) {
    event.preventDefault();
    setFormError(null);
    setNewPasswordErrors([]);
    setConfirmError(null);

    if (newPassword !== confirmPassword) {
      setConfirmError(t('auth:confirmMismatch'));
      return;
    }

    setSubmitting(true);
    try {
      const session = await authApi.changePassword(currentPassword, newPassword);
      setCurrentPassword('');
      setNewPassword('');
      setConfirmPassword('');
      onSuccess(session);
    } catch (err) {
      const apiError = toApiError(err);
      const fieldErrors = (apiError.errors ?? []).filter(
        (item) => item.field === 'newPassword' || item.code.startsWith('PASSWORD_'),
      );
      if (fieldErrors.length > 0) {
        setNewPasswordErrors(
          fieldErrors.map((item) =>
            t(`errors:${item.code}`, { defaultValue: item.message || apiError.detail }),
          ),
        );
      } else {
        setFormError(resolveErrorMessage(apiError, t));
      }
    } finally {
      setSubmitting(false);
    }
  }

  return (
    <Box component="form" onSubmit={(e) => void handleSubmit(e)} noValidate>
      {formError ? (
        <Alert severity="error" sx={{ mb: 2 }}>
          {formError}
        </Alert>
      ) : null}

      <TextField
        fullWidth
        margin="normal"
        type="password"
        label={t('auth:currentPassword')}
        value={currentPassword}
        onChange={(e) => setCurrentPassword(e.target.value)}
        autoComplete="current-password"
        required
      />

      <TextField
        fullWidth
        margin="normal"
        type="password"
        label={t('auth:newPassword')}
        value={newPassword}
        onChange={(e) => setNewPassword(e.target.value)}
        autoComplete="new-password"
        error={newPasswordErrors.length > 0}
        helperText={newPasswordErrors.length === 0 ? t('auth:policyHint') : undefined}
        required
      />
      {newPasswordErrors.length > 0 ? (
        <Box data-testid="new-password-errors" sx={{ mt: 0.5, mb: 1, px: 1.75 }}>
          {newPasswordErrors.map((msg, idx) => (
            <FormHelperText error key={`${idx}-${msg}`}>
              {msg}
            </FormHelperText>
          ))}
        </Box>
      ) : null}

      <TextField
        fullWidth
        margin="normal"
        type="password"
        label={t('auth:confirmPassword')}
        value={confirmPassword}
        onChange={(e) => setConfirmPassword(e.target.value)}
        autoComplete="new-password"
        error={Boolean(confirmError)}
        helperText={confirmError ?? undefined}
        required
      />

      <Button
        type="submit"
        variant="contained"
        disabled={submitting}
        sx={{ mt: 2 }}
      >
        {submitting ? t('auth:submitting') : t('auth:submit')}
      </Button>
    </Box>
  );
}
