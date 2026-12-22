import type { AxiosError } from 'axios';
import { useCallback, useEffect, useState } from 'react';
import {
  Alert,
  Box,
  Button,
  CircularProgress,
  Dialog,
  DialogActions,
  DialogContent,
  DialogTitle,
  Divider,
  Grid,
  Link,
  Stack,
  TextField,
  Typography,
  useMediaQuery,
  useTheme,
} from '@mui/material';
import { useTranslation } from 'react-i18next';
import { Link as RouterLink } from 'react-router';
import { toApiError } from '../../../shared/api/client';
import { resolveErrorMessage } from '../../../shared/api/errorMessage';
import { formatMoney } from '../../../shared/format';
import { useCan } from '../../core/auth/useCan';
import { foreclosureApi, type ForeclosurePreviewResponse } from './foreclosureApi';

interface ForeclosureRequestDialogProps {
  open: boolean;
  loanId: number;
  onClose: () => void;
  onSuccess: () => void;
}

export function ForeclosureRequestDialog({
  open,
  loanId,
  onClose,
  onSuccess,
}: ForeclosureRequestDialogProps) {
  const { t } = useTranslation(['ledger', 'errors', 'common']);
  const theme = useTheme();
  const fullScreen = useMediaQuery(theme.breakpoints.down('sm'));
  const canWaivePenalty = useCan('penalty.waive');

  const [preview, setPreview] = useState<ForeclosurePreviewResponse | null>(null);
  const [loading, setLoading] = useState(false);
  const [remarks, setRemarks] = useState('');
  const [submitting, setSubmitting] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const loadPreview = useCallback(async () => {
    setLoading(true);
    setError(null);
    try {
      const res = await foreclosureApi.preview(loanId);
      setPreview(res);
    } catch (err) {
      setError(resolveErrorMessage(toApiError(err), t));
    } finally {
      setLoading(false);
    }
  }, [loanId, t]);

  useEffect(() => {
    if (open) {
      setRemarks('');
      void loadPreview();
    }
  }, [open, loadPreview]);

  async function handleSubmit() {
    if (!preview || submitting) return;
    setSubmitting(true);
    setError(null);
    try {
      await foreclosureApi.request(
        loanId,
        preview.settlementAmount.toFixed(2),
        remarks.trim() || undefined,
      );
      onSuccess();
    } catch (err) {
      const apiErr = toApiError(err);
      const axiosErr = err as AxiosError<{ current?: ForeclosurePreviewResponse }>;
      if (apiErr.code === 'FORECLOSURE_AMOUNT_CHANGED' && axiosErr.response?.data?.current) {
        setPreview(axiosErr.response.data.current);
        setError(t('ledger:foreclosure.amountChangedRefreshed'));
      } else {
        setError(resolveErrorMessage(apiErr, t));
      }
    } finally {
      setSubmitting(false);
    }
  }

  return (
    <Dialog open={open} onClose={onClose} fullWidth maxWidth="sm" fullScreen={fullScreen}>
      <DialogTitle>{t('ledger:foreclosure.requestDialogTitle')}</DialogTitle>
      <DialogContent dividers>
        <Stack spacing={2}>
          {error && <Alert severity="error">{error}</Alert>}

          {loading && (
            <Box display="flex" justifyContent="center" py={2}>
              <CircularProgress size={24} />
            </Box>
          )}

          {preview && !loading && (
            <>
              <Typography variant="body2" color="text.secondary">
                {[preview.loanNumber, preview.borrowerName, preview.productName].filter(Boolean).join(' · ')}
              </Typography>

              <Box
                sx={{ bgcolor: 'action.hover', p: 2, borderRadius: 1 }}
                data-testid="foreclosure-preview-figures"
              >
                <Grid container spacing={1.5}>
                  <Grid size={{ xs: 12, sm: 6 }}>
                    <FigureRow label={t('ledger:foreclosure.fields.principal')} value={formatMoney(preview.principalOutstanding, { paise: 'always' })} />
                    <FigureRow label={t('ledger:foreclosure.fields.interestDue')} value={formatMoney(preview.interestDueTillDate, { paise: 'always' })} />
                    <FigureRow label={t('ledger:foreclosure.fields.runningInterest')} value={formatMoney(preview.interestRunningPeriodEarned, { paise: 'always' })} />
                    <FigureRow label={t('ledger:foreclosure.fields.unearnedInterest')} value={formatMoney(preview.unearnedInterest, { paise: 'always' })} />
                  </Grid>
                  <Grid size={{ xs: 12, sm: 6 }}>
                    <FigureRow label={t('ledger:foreclosure.fields.rebate')} value={formatMoney(preview.rebate, { paise: 'always' })} />
                    <FigureRow label={t('ledger:foreclosure.fields.penalty')} value={formatMoney(preview.penaltyOutstanding, { paise: 'always' })} />
                    <FigureRow label={t('ledger:foreclosure.fields.fee')} value={formatMoney(preview.feeOutstanding, { paise: 'always' })} />
                    <Divider sx={{ my: 0.75 }} />
                    <Stack direction="row" justifyContent="space-between">
                      <Typography variant="subtitle2" fontWeight={700}>
                        {t('ledger:foreclosure.fields.settlementAmount')}
                      </Typography>
                      <Typography
                        variant="subtitle2"
                        fontWeight={700}
                        data-testid="foreclosure-preview-settlement"
                      >
                        {formatMoney(preview.settlementAmount, { paise: 'always' })}
                      </Typography>
                    </Stack>
                  </Grid>
                </Grid>
              </Box>

              {preview.penaltyOutstanding > 0 && canWaivePenalty && (
                <Alert severity="info">
                  {t('ledger:foreclosure.waivePenaltyHint')}{' '}
                  <Link component={RouterLink} to="/app/penalties" onClick={onClose}>
                    {t('ledger:foreclosure.waivePenaltyLink')}
                  </Link>
                </Alert>
              )}

              <TextField
                label={t('ledger:foreclosure.remarksLabel')}
                placeholder={t('ledger:foreclosure.remarksPlaceholder')}
                value={remarks}
                onChange={(e) => setRemarks(e.target.value)}
                multiline
                minRows={2}
                fullWidth
                inputProps={{ maxLength: 500 }}
              />
            </>
          )}
        </Stack>
      </DialogContent>
      <DialogActions>
        <Button onClick={onClose} disabled={submitting}>
          {t('common:cancel')}
        </Button>
        <Button
          variant="contained"
          onClick={() => void handleSubmit()}
          disabled={loading || submitting || !preview}
          data-testid="foreclosure-submit-request"
        >
          {t('ledger:foreclosure.submitRequest')}
        </Button>
      </DialogActions>
    </Dialog>
  );
}

function FigureRow({ label, value }: { label: string; value: string }) {
  return (
    <Stack direction="row" justifyContent="space-between" mb={0.5}>
      <Typography variant="body2" color="text.secondary">
        {label}
      </Typography>
      <Typography variant="body2">{value}</Typography>
    </Stack>
  );
}
