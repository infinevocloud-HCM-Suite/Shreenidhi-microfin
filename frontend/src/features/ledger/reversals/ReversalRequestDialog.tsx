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
import { useEffect, useState } from 'react';
import { useTranslation } from 'react-i18next';
import { toApiError } from '../../../shared/api/client';
import { resolveErrorMessage } from '../../../shared/api/errorMessage';
import { formatDate } from '../../../shared/format';
import { reversalsApi, type ReversalKind, type ReversalRow } from './reversalsApi';

export interface ReversalRequestDialogProps {
  open: boolean;
  receiptId: number;
  kind: ReversalKind;
  windowEndsOn: string | null;
  onClose: () => void;
  onSubmitted: (row: ReversalRow) => void;
}

export function ReversalRequestDialog({
  open,
  receiptId,
  kind,
  windowEndsOn,
  onClose,
  onSubmitted,
}: ReversalRequestDialogProps) {
  const { t } = useTranslation(['ledger', 'errors']);
  const [reason, setReason] = useState('');
  const [validationError, setValidationError] = useState<string | null>(null);
  const [submitError, setSubmitError] = useState<string | null>(null);
  const [submitting, setSubmitting] = useState(false);

  useEffect(() => {
    if (open) {
      setReason('');
      setValidationError(null);
      setSubmitError(null);
    }
  }, [open]);

  const handleSubmit = async () => {
    const trimmed = reason.trim();
    if (trimmed.length < 10 || trimmed.length > 500) {
      setValidationError(t('ledger:reversal.reasonLengthError'));
      return;
    }
    setValidationError(null);
    setSubmitError(null);
    setSubmitting(true);
    try {
      const row = await reversalsApi.request(receiptId, { kind, reason: trimmed });
      onSubmitted(row);
      onClose();
    } catch (err) {
      setSubmitError(resolveErrorMessage(toApiError(err), t));
    } finally {
      setSubmitting(false);
    }
  };

  return (
    <Dialog open={open} onClose={onClose} maxWidth="sm" fullWidth>
      <DialogTitle>
        {kind === 'CHEQUE_BOUNCE' ? t('ledger:reversal.reportBounceTitle') : t('ledger:reversal.requestTitle')}
      </DialogTitle>
      <DialogContent>
        <Stack spacing={2} sx={{ mt: 1 }}>
          {windowEndsOn ? (
            <Typography variant="body2" color="text.secondary">
              {t('ledger:reversal.windowEndsOn', { date: formatDate(windowEndsOn) })}
            </Typography>
          ) : null}
          {submitError ? <Alert severity="error">{submitError}</Alert> : null}
          <TextField
            label={t('ledger:reversal.reasonLabel')}
            placeholder={t('ledger:reversal.reasonPlaceholder')}
            multiline
            minRows={3}
            fullWidth
            value={reason}
            onChange={(e) => setReason(e.target.value)}
            error={Boolean(validationError)}
            helperText={validationError}
            inputProps={{ maxLength: 500 }}
          />
        </Stack>
      </DialogContent>
      <DialogActions>
        <Button onClick={onClose} disabled={submitting}>
          {t('ledger:reversal.cancelAction')}
        </Button>
        <Button variant="contained" onClick={() => void handleSubmit()} disabled={submitting}>
          {t('ledger:reversal.submitRequest')}
        </Button>
      </DialogActions>
    </Dialog>
  );
}
