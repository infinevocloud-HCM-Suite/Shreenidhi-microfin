import { useEffect, useState, type FormEvent } from 'react';
import {
  Alert,
  Button,
  Dialog,
  DialogActions,
  DialogContent,
  DialogTitle,
  Stack,
  TextField,
  Typography,
} from '@mui/material';
import { useTranslation } from 'react-i18next';
import { useDispatch } from 'react-redux';
import type { AppDispatch } from '../../../app/store';
import { toApiError } from '../../../shared/api/client';
import { resolveErrorMessage } from '../../../shared/api/errorMessage';
import { formatMoney } from '../../../shared/format';
import { showNotification } from '../../../shared/notifications/notificationsSlice';
import { penaltiesApi, type PenaltyRow } from './penaltiesApi';

export interface WaiveDialogProps {
  open: boolean;
  loanId: number;
  row: PenaltyRow | null;
  waiveLimit: number | null;
  onClose: () => void;
  onWaived: () => void;
}

export function WaiveDialog({
  open,
  loanId,
  row,
  waiveLimit,
  onClose,
  onWaived,
}: WaiveDialogProps) {
  const { t } = useTranslation(['ledger', 'common', 'errors']);
  const dispatch = useDispatch<AppDispatch>();

  const [reason, setReason] = useState('');
  const [fieldError, setFieldError] = useState<string | null>(null);
  const [serverError, setServerError] = useState<string | null>(null);
  const [submitting, setSubmitting] = useState(false);

  useEffect(() => {
    if (open) {
      setReason('');
      setFieldError(null);
      setServerError(null);
      setSubmitting(false);
    }
  }, [open, row?.chargeId]);

  async function handleSubmit(e: FormEvent) {
    e.preventDefault();
    if (!row) return;
    const trimmed = reason.trim();
    if (trimmed.length < 5 || trimmed.length > 200) {
      setFieldError(t('ledger:penalties.waiveDialog.reasonMinError'));
      return;
    }
    setFieldError(null);
    setServerError(null);
    setSubmitting(true);
    try {
      await penaltiesApi.waive(loanId, row.chargeId, trimmed);
      dispatch(showNotification({
        severity: 'success',
        message: t('ledger:penalties.waiveDialog.success'),
      }));
      onWaived();
      onClose();
    } catch (err) {
      const apiErr = toApiError(err);
      setServerError(apiErr.detail ?? resolveErrorMessage(apiErr, t));
    } finally {
      setSubmitting(false);
    }
  }

  const limitText = waiveLimit === null
    ? t('ledger:penalties.waiveDialog.noLimitHint')
    : t('ledger:penalties.waiveDialog.limitHint', { limit: formatMoney(waiveLimit) });

  return (
    <Dialog open={open} onClose={submitting ? undefined : onClose} fullWidth maxWidth="xs">
      <form onSubmit={handleSubmit} noValidate>
        <DialogTitle>{t('ledger:penalties.waiveDialog.title')}</DialogTitle>
        <DialogContent>
          <Stack spacing={2} sx={{ pt: 1 }}>
            {serverError && <Alert severity="error">{serverError}</Alert>}

            <Stack direction="row" justifyContent="space-between" alignItems="baseline">
              <Typography variant="body2" color="text.secondary">
                {t('ledger:penalties.waiveDialog.amountLabel')}
              </Typography>
              <Typography variant="h6" fontWeight={600}>
                {row ? formatMoney(row.balance) : ''}
              </Typography>
            </Stack>

            <Typography variant="caption" color="text.secondary">
              {limitText}
            </Typography>

            <TextField
              label={t('ledger:penalties.waiveDialog.reasonLabel')}
              placeholder={t('ledger:penalties.waiveDialog.reasonPlaceholder')}
              value={reason}
              onChange={(e) => {
                setReason(e.target.value);
                if (fieldError) setFieldError(null);
              }}
              multiline
              minRows={2}
              inputProps={{ maxLength: 200 }}
              error={Boolean(fieldError)}
              helperText={fieldError ?? `${reason.trim().length} / 200`}
              required
              fullWidth
              autoFocus
            />
          </Stack>
        </DialogContent>
        <DialogActions>
          <Button onClick={onClose} disabled={submitting}>
            {t('common:cancel', { defaultValue: 'Cancel' })}
          </Button>
          <Button type="submit" variant="contained" disabled={submitting}>
            {submitting
              ? t('ledger:penalties.waiveDialog.submitting')
              : t('ledger:penalties.waiveDialog.confirm')}
          </Button>
        </DialogActions>
      </form>
    </Dialog>
  );
}
