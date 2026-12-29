import { useEffect, useState } from 'react';
import {
  Alert,
  Button,
  FormControl,
  FormControlLabel,
  InputLabel,
  MenuItem,
  Paper,
  Radio,
  RadioGroup,
  Select,
  Stack,
  TextField,
  Typography,
} from '@mui/material';
import { useTranslation } from 'react-i18next';
import { toApiError } from '../../../shared/api/client';
import { resolveErrorMessage } from '../../../shared/api/errorMessage';
import { useNotify } from '../../../shared/feedback/useNotify';
import { formatMoney } from '../../../shared/format';
import { useCan } from '../../core/auth/useCan';
import { pipelineApi, type LookupValueDto } from './pipelineApi';
import type { BusinessApplicationDetail, FeeAction, FeeView } from './types';

interface Props {
  application: BusinessApplicationDetail;
  fee: FeeView;
  onUpdated: () => Promise<void>;
  onConflict: () => void;
}

export function FeeStageForm({ application, fee, onUpdated, onConflict }: Props) {
  const { t } = useTranslation(['pipeline', 'errors']);
  const notify = useNotify();
  const canAct = useCan('pipeline.fee.act');
  const canWaive = useCan('pipeline.fee.waive');
  const canOverride = useCan('loan.override_terms');
  const isActionable = canAct && application.currentStage === 'FEE' && fee.status === 'DUE';

  const [modes, setModes] = useState<LookupValueDto[]>([]);
  const [action, setAction] = useState<FeeAction>('PAY');
  const [feePercent, setFeePercent] = useState(String(fee.feePercent));
  const [amountPaid, setAmountPaid] = useState(String(fee.totalDue));
  const [paidOn, setPaidOn] = useState(new Date().toISOString().slice(0, 10));
  const [paymentMode, setPaymentMode] = useState('CASH');
  const [paymentReference, setPaymentReference] = useState('');
  const [remarks, setRemarks] = useState('');
  const [submitting, setSubmitting] = useState(false);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    setFeePercent(String(fee.feePercent));
    setAmountPaid(String(fee.totalDue));
  }, [fee.feePercent, fee.totalDue]);

  useEffect(() => {
    if (!isActionable) return;
    pipelineApi.lookupValues('PAYMENT_MODE').then((list) => {
      setModes(list);
      if (list.length > 0 && !list.some((m) => m.code === paymentMode)) {
        setPaymentMode(list[0].code);
      }
    }).catch(() => {});
  }, [isActionable, paymentMode]);

  async function handleSubmit() {
    setSubmitting(true);
    setError(null);
    try {
      await pipelineApi.actFee(application.id, {
        version: fee.version,
        action,
        feePercent: canOverride ? Number(feePercent) : undefined,
        amountPaid: action === 'PAY' ? (canOverride ? Number(amountPaid) : fee.totalDue) : undefined,
        paidOn: action === 'PAY' ? paidOn : undefined,
        paymentMode: action === 'PAY' ? paymentMode : undefined,
        paymentReference: action === 'PAY' && paymentReference.trim() ? paymentReference.trim() : undefined,
        remarks: remarks.trim() || undefined,
      });
      notify.success(t('pipeline:fee.saved'));
      await onUpdated();
    } catch (err) {
      const apiErr = toApiError(err);
      if (apiErr.status === 409) {
        onConflict();
        return;
      }
      setError(resolveErrorMessage(apiErr, t));
    } finally {
      setSubmitting(false);
    }
  }

  return (
    <Stack spacing={2} data-testid="fee-stage-form">
      <Typography variant="subtitle1" fontWeight={600}>
        {t('pipeline:fee.title')}
      </Typography>
      {error && <Alert severity="error">{error}</Alert>}

      <Paper variant="outlined" sx={{ p: 1.5 }}>
        <Stack spacing={0.75}>
          <Typography variant="body2">
            {t('pipeline:fee.sanctionedAmount')}: <strong>{formatMoney(fee.sanctionedAmount)}</strong>
          </Typography>
          <Typography variant="body2">
            {t('pipeline:fee.feePercent')}: <strong>{fee.feePercent}%</strong> ·{' '}
            {t('pipeline:fee.feeAmount')}: <strong>{formatMoney(fee.feeAmount)}</strong>
          </Typography>
          <Typography variant="body2">
            {t('pipeline:fee.gstAmount', { percent: fee.gstPercent })}: <strong>{formatMoney(fee.gstAmount)}</strong>
          </Typography>
          <Typography variant="body1" fontWeight={700}>
            {t('pipeline:fee.totalDue')}: {formatMoney(fee.totalDue)} ({fee.status})
          </Typography>
        </Stack>
      </Paper>

      {isActionable && (
        <Stack spacing={1.5}>
          <RadioGroup row value={action} onChange={(e) => setAction(e.target.value as FeeAction)}>
            <FormControlLabel value="PAY" control={<Radio />} label={t('pipeline:fee.pay')} />
            {canWaive && <FormControlLabel value="WAIVE" control={<Radio />} label={t('pipeline:fee.waive')} />}
          </RadioGroup>

          {canOverride && action === 'PAY' && (
            <Stack direction={{ xs: 'column', sm: 'row' }} spacing={1.5}>
              <TextField
                size="small"
                type="number"
                label={t('pipeline:fee.feePercent')}
                value={feePercent}
                onChange={(e) => setFeePercent(e.target.value)}
                fullWidth
              />
              <TextField
                size="small"
                type="number"
                label={t('pipeline:fee.totalDue')}
                value={amountPaid}
                onChange={(e) => setAmountPaid(e.target.value)}
                fullWidth
              />
            </Stack>
          )}

          {action === 'PAY' && (
            <Stack direction={{ xs: 'column', sm: 'row' }} spacing={1.5}>
              <FormControl size="small" fullWidth>
                <InputLabel>{t('pipeline:fee.mode')}</InputLabel>
                <Select
                  label={t('pipeline:fee.mode')}
                  value={paymentMode}
                  onChange={(e) => setPaymentMode(e.target.value)}
                >
                  {(modes.length > 0 ? modes : [{ code: 'CASH', label: 'Cash', active: true }]).map((m) => (
                    <MenuItem key={m.code} value={m.code}>
                      {m.label}
                    </MenuItem>
                  ))}
                </Select>
              </FormControl>

              <TextField
                size="small"
                type="date"
                label={t('pipeline:fee.paidOn')}
                value={paidOn}
                onChange={(e) => setPaidOn(e.target.value)}
                InputLabelProps={{ shrink: true }}
                fullWidth
              />

              <TextField
                size="small"
                label={t('pipeline:fee.reference')}
                value={paymentReference}
                onChange={(e) => setPaymentReference(e.target.value)}
                fullWidth
              />
            </Stack>
          )}

          <TextField
            size="small"
            label={t('pipeline:fee.remarks')}
            value={remarks}
            onChange={(e) => setRemarks(e.target.value)}
            required={action === 'WAIVE'}
            multiline
            minRows={2}
          />

          <Button
            variant="contained"
            onClick={handleSubmit}
            disabled={submitting}
            data-testid="submit-fee-action"
          >
            {action === 'PAY' ? t('pipeline:fee.submitPay') : t('pipeline:fee.submitWaive')}
          </Button>
        </Stack>
      )}
    </Stack>
  );
}
