import { useCallback, useEffect, useState } from 'react';
import {
  Alert,
  Box,
  Button,
  Checkbox,
  CircularProgress,
  Dialog,
  DialogActions,
  DialogContent,
  DialogTitle,
  Divider,
  FormControlLabel,
  Stack,
  TextField,
  Typography,
  useMediaQuery,
  useTheme,
} from '@mui/material';
import { useTranslation } from 'react-i18next';
import { toApiError } from '../../../shared/api/client';
import { resolveErrorMessage } from '../../../shared/api/errorMessage';
import { loanStatusApi, type WriteOffPreview } from './loanStatusApi';

interface WriteOffDialogProps {
  open: boolean;
  loanId: number;
  onClose: () => void;
  onSuccess: () => void;
}

function formatInr(amount: number): string {
  return `₹${amount.toLocaleString('en-IN', { minimumFractionDigits: 2, maximumFractionDigits: 2 })}`;
}

export function WriteOffDialog({ open, loanId, onClose, onSuccess }: WriteOffDialogProps) {
  const { t } = useTranslation(['ledger', 'errors']);
  const theme = useTheme();
  const fullScreen = useMediaQuery(theme.breakpoints.down('sm'));

  const [preview, setPreview] = useState<WriteOffPreview | null>(null);
  const [loadingPreview, setLoadingPreview] = useState(false);
  const [comment, setComment] = useState('');
  const [checked, setChecked] = useState(false);
  const [submitting, setSubmitting] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const loadPreview = useCallback(async () => {
    setLoadingPreview(true);
    try {
      const res = await loanStatusApi.getWriteOffPreview(loanId);
      setPreview(res);
    } catch (err) {
      setError(resolveErrorMessage(toApiError(err), t));
    } finally {
      setLoadingPreview(false);
    }
  }, [loanId, t]);

  useEffect(() => {
    if (open) {
      setComment('');
      setChecked(false);
      setError(null);
      void loadPreview();
    }
  }, [open, loadPreview]);

  const trimmedLen = comment.trim().length;
  const canConfirm =
    !loadingPreview &&
    !submitting &&
    preview !== null &&
    trimmedLen >= 10 &&
    trimmedLen <= 500 &&
    checked;

  async function handleConfirm() {
    if (!preview || !canConfirm) return;
    setSubmitting(true);
    setError(null);
    try {
      await loanStatusApi.writeOff(loanId, comment.trim(), preview.total.toFixed(2));
      onSuccess();
    } catch (err) {
      const apiErr = toApiError(err);
      if (apiErr.code === 'WRITE_OFF_AMOUNT_CHANGED') {
        setChecked(false);
        setError(t('ledger:writeOff.amountChanged'));
        await loadPreview();
      } else {
        setError(resolveErrorMessage(apiErr, t));
      }
    } finally {
      setSubmitting(false);
    }
  }

  return (
    <Dialog open={open} onClose={onClose} fullWidth maxWidth="sm" fullScreen={fullScreen}>
      <DialogTitle>{t('ledger:writeOff.dialogTitle')}</DialogTitle>
      <DialogContent dividers>
        <Stack spacing={2}>
          <Alert severity="warning">{t('ledger:writeOff.warning')}</Alert>

          {error && <Alert severity="error">{error}</Alert>}

          {loadingPreview && (
            <Box display="flex" justifyContent="center" py={2}>
              <CircularProgress size={24} />
            </Box>
          )}

          {preview && !loadingPreview && (
            <Stack spacing={1} sx={{ bgcolor: 'action.hover', p: 2, borderRadius: 1 }}>
              <Stack direction="row" justifyContent="space-between">
                <Typography variant="body2" color="text.secondary">{t('ledger:writeOff.principal')}</Typography>
                <Typography variant="body2">{formatInr(preview.principal)}</Typography>
              </Stack>
              <Stack direction="row" justifyContent="space-between">
                <Typography variant="body2" color="text.secondary">{t('ledger:writeOff.interest')}</Typography>
                <Typography variant="body2">{formatInr(preview.interest)}</Typography>
              </Stack>
              <Stack direction="row" justifyContent="space-between">
                <Typography variant="body2" color="text.secondary">{t('ledger:writeOff.penalty')}</Typography>
                <Typography variant="body2">{formatInr(preview.penalty)}</Typography>
              </Stack>
              <Stack direction="row" justifyContent="space-between">
                <Typography variant="body2" color="text.secondary">{t('ledger:writeOff.fee')}</Typography>
                <Typography variant="body2">{formatInr(preview.fee)}</Typography>
              </Stack>
              <Divider />
              <Stack direction="row" justifyContent="space-between">
                <Typography variant="subtitle2" fontWeight={700}>{t('ledger:writeOff.total')}</Typography>
                <Typography variant="subtitle2" fontWeight={700} data-testid="write-off-total">
                  {formatInr(preview.total)}
                </Typography>
              </Stack>
            </Stack>
          )}

          <TextField
            label={t('ledger:writeOff.commentLabel')}
            placeholder={t('ledger:writeOff.commentPlaceholder')}
            value={comment}
            onChange={(e) => setComment(e.target.value)}
            multiline
            minRows={3}
            fullWidth
            helperText={`${trimmedLen}/500`}
            inputProps={{ maxLength: 500 }}
          />

          <FormControlLabel
            control={
              <Checkbox
                checked={checked}
                onChange={(e) => setChecked(e.target.checked)}
              />
            }
            label={t('ledger:writeOff.confirmCheck')}
          />
        </Stack>
      </DialogContent>
      <DialogActions>
        <Button onClick={onClose} disabled={submitting}>
          {t('ledger:writeOff.cancel')}
        </Button>
        <Button
          variant="contained"
          color="error"
          disabled={!canConfirm}
          onClick={() => void handleConfirm()}
        >
          {submitting ? t('ledger:writeOff.submitting') : t('ledger:writeOff.confirm')}
        </Button>
      </DialogActions>
    </Dialog>
  );
}
