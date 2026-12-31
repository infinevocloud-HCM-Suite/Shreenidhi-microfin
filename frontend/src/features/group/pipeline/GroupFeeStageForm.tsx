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
import { formatDate, formatMoney } from '../../../shared/format';
import { useCan } from '../../core/auth/useCan';
import { pipelineApi, type LookupValueDto } from '../../business/pipeline/pipelineApi';
import { groupPipelineApi } from './groupPipelineApi';
import type { GroupApplicationDetail, GroupFeeAction, GroupFeeView } from './types';

interface Props {
  application: GroupApplicationDetail;
  fee: GroupFeeView;
  onUpdated: () => Promise<void> | void;
  onConflict: () => void;
}

function isoDaysAgo(days?: number): string {
  const safeDays = Number.isFinite(days) ? Math.max(0, Number(days)) : 0;
  const d = new Date();
  d.setDate(d.getDate() - safeDays);
  return d.toISOString().slice(0, 10);
}

function round2(value: number): number {
  return Math.round((value + Number.EPSILON) * 100) / 100;
}

export function GroupFeeStageForm({ application, fee, onUpdated, onConflict }: Props) {
  const { t } = useTranslation(['pipeline', 'errors']);
  const notify = useNotify();
  const canAct = useCan('pipeline.fee.act');
  const canWaive = useCan('pipeline.fee.waive');
  const canOverride = useCan('loan.override_terms');

  const isActionable =
    canAct &&
    application.currentStage === 'FEE' &&
    fee.status === 'DUE' &&
    application.status === 'IN_PROGRESS';

  const [modes, setModes] = useState<LookupValueDto[]>([]);
  const [action, setAction] = useState<GroupFeeAction>('PAY');
  const [feePercent, setFeePercent] = useState(String(fee.feePercent));
  const [otherFeeAmount, setOtherFeeAmount] = useState(String(fee.otherFeeAmount ?? 0));
  const [amountPaid, setAmountPaid] = useState(String(fee.totalDue));
  const [paidOn, setPaidOn] = useState(new Date().toISOString().slice(0, 10));
  const [paymentMode, setPaymentMode] = useState('');
  const [paymentReference, setPaymentReference] = useState('');
  const [remarks, setRemarks] = useState('');
  const [submitting, setSubmitting] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const parsedFeePct = Number(feePercent);
  const feePercentInvalid =
    canOverride &&
    action === 'PAY' &&
    (feePercent.trim() === '' || !Number.isFinite(parsedFeePct) || parsedFeePct < 0 || parsedFeePct > 100);
  const effectiveFeePct =
    canOverride && !feePercentInvalid && Number.isFinite(parsedFeePct) && parsedFeePct >= 0 && parsedFeePct <= 100
      ? parsedFeePct
      : Number(fee.feePercent);
  const parsedOtherFee = Number(otherFeeAmount);
  const otherFeeInvalid =
    canOverride &&
    action === 'PAY' &&
    (otherFeeAmount.trim() === '' || !Number.isFinite(parsedOtherFee) || parsedOtherFee < 0);
  const effectiveOtherFee =
    canOverride && !otherFeeInvalid && Number.isFinite(parsedOtherFee) && parsedOtherFee >= 0
      ? round2(parsedOtherFee)
      : Number(fee.otherFeeAmount ?? 0);

  const computedFeeAmount = round2((Number(fee.sanctionedAmount) * effectiveFeePct) / 100);
  const gstPctNum = Number(fee.gstPercent ?? 0);
  const computedGstAmount = gstPctNum > 0 ? round2((computedFeeAmount * gstPctNum) / 100) : 0;
  const computedTotalDue = round2(computedFeeAmount + computedGstAmount + effectiveOtherFee);

  const todayIso = new Date().toISOString().slice(0, 10);
  const minPaidOn = isoDaysAgo(fee.backdateLimitDays);
  const amountNum = Number(amountPaid);
  const amountMismatch =
    action === 'PAY' && (!Number.isFinite(amountNum) || Math.abs(amountNum - computedTotalDue) > 0.005);
  const waiveRemarksInvalid = action === 'WAIVE' && remarks.trim().length < 5;

  useEffect(() => {
    setFeePercent(String(fee.feePercent));
    setOtherFeeAmount(String(fee.otherFeeAmount ?? 0));
    setAmountPaid(String(fee.totalDue));
  }, [fee.feePercent, fee.otherFeeAmount, fee.totalDue]);

  useEffect(() => {
    if (!isActionable) return;
    let active = true;
    pipelineApi
      .lookupValues('PAYMENT_MODE')
      .then((list) => {
        if (!active) return;
        setModes(list);
        if (list.length > 0) {
          setPaymentMode((prev) => (list.some((m) => m.code === prev) ? prev : list[0].code));
        }
      })
      .catch((err) => {
        if (active) setError(resolveErrorMessage(toApiError(err), t));
      });
    return () => {
      active = false;
    };
  }, [isActionable, t]);

  async function handleSubmit() {
    setSubmitting(true);
    setError(null);
    try {
      await groupPipelineApi.actFee(application.id, {
        version: fee.version,
        action,
        feePercent:
          canOverride && action === 'PAY' && effectiveFeePct !== Number(fee.feePercent)
            ? effectiveFeePct
            : null,
        otherFeeAmount: canOverride && action === 'PAY' ? effectiveOtherFee : null,
        amountPaid: action === 'PAY' ? round2(amountNum) : null,
        paidOn: action === 'PAY' ? paidOn : null,
        paymentMode: action === 'PAY' ? paymentMode : null,
        paymentReference: action === 'PAY' ? paymentReference.trim() || null : null,
        remarks: remarks.trim() || null,
      });
      notify.success(t('pipeline:fee.saved'));
      await onUpdated();
    } catch (err) {
      const apiErr = toApiError(err);
      if (apiErr.status === 409) {
        onConflict();
      }
      setError(resolveErrorMessage(apiErr, t));
    } finally {
      setSubmitting(false);
    }
  }

  return (
    <Paper variant="outlined" sx={{ p: 2 }}>
      <Stack spacing={1.5}>
        <Typography variant="subtitle2">{t('pipeline:fee.title')}</Typography>

        <Stack direction="row" spacing={3} flexWrap="wrap">
          <Typography variant="body2">
            <strong>{t('pipeline:fee.sanctionedAmount')}:</strong> {formatMoney(fee.sanctionedAmount)}
          </Typography>
          <Typography variant="body2">
            <strong>{t('pipeline:fee.feePercent')}:</strong> {effectiveFeePct}%
          </Typography>
          <Typography variant="body2">
            <strong>{t('pipeline:fee.feeAmount')}:</strong> {formatMoney(computedFeeAmount)}
          </Typography>
          {fee.gstPercent !== null && (
            <Typography variant="body2">
              <strong>{t('pipeline:fee.gstAmount', { percent: fee.gstPercent })}:</strong>{' '}
              {formatMoney(computedGstAmount)}
            </Typography>
          )}
          <Typography variant="body2">
            <strong>{t('pipeline:fee.otherFeeAmount')}:</strong> {formatMoney(effectiveOtherFee)}
          </Typography>
          <Typography variant="body2">
            <strong>{t('pipeline:fee.totalDue')}:</strong> {formatMoney(computedTotalDue)}
          </Typography>
          <Typography variant="body2">
            <strong>{t('pipeline:fee.status')}:</strong> {fee.status}
          </Typography>
        </Stack>

        {fee.status !== 'DUE' && (
          <Typography variant="body2" color="text.secondary">
            {fee.status === 'PAID'
              ? `${formatMoney(fee.amountPaid)} · ${fee.paymentMode ?? ''} · ${formatDate(fee.paidOn)}`
              : fee.remarks ?? ''}
          </Typography>
        )}

        {isActionable && (
          <>
            <RadioGroup
              row
              value={action}
              onChange={(e) => setAction(e.target.value as GroupFeeAction)}
            >
              <FormControlLabel value="PAY" control={<Radio />} label={t('pipeline:fee.pay')} />
              {canWaive && (
                <FormControlLabel value="WAIVE" control={<Radio />} label={t('pipeline:fee.waive')} />
              )}
            </RadioGroup>

            {action === 'PAY' && (
              <Stack spacing={1.5}>
                {canOverride && (
                  <Stack direction="row" spacing={1.5}>
                    <TextField
                      size="small"
                      label={t('pipeline:fee.feePercent')}
                      type="number"
                      inputProps={{ step: '0.01', min: '0', max: '100' }}
                      value={feePercent}
                      onChange={(e) => setFeePercent(e.target.value)}
                      error={feePercentInvalid}
                    />
                    <TextField
                      size="small"
                      label={t('pipeline:fee.otherFeeAmount')}
                      type="number"
                      inputProps={{ step: '0.01', min: '0' }}
                      value={otherFeeAmount}
                      onChange={(e) => setOtherFeeAmount(e.target.value)}
                      error={otherFeeInvalid}
                    />
                  </Stack>
                )}

                <Stack direction="row" spacing={1.5}>
                  <TextField
                    size="small"
                    label={t('pipeline:fee.amountPaid')}
                    type="number"
                    inputProps={{ step: '0.01', min: '0' }}
                    value={amountPaid}
                    onChange={(e) => setAmountPaid(e.target.value)}
                    error={amountMismatch}
                    helperText={amountMismatch ? t('pipeline:fee.amountMismatch') : undefined}
                  />
                  <TextField
                    size="small"
                    label={t('pipeline:fee.paidOn')}
                    type="date"
                    InputLabelProps={{ shrink: true }}
                    inputProps={{ min: minPaidOn, max: todayIso }}
                    value={paidOn}
                    onChange={(e) => setPaidOn(e.target.value)}
                  />
                </Stack>

                <Stack direction="row" spacing={1.5}>
                  <FormControl size="small" sx={{ minWidth: 180 }}>
                    <InputLabel>{t('pipeline:fee.mode')}</InputLabel>
                    <Select
                      label={t('pipeline:fee.mode')}
                      value={paymentMode}
                      onChange={(e) => setPaymentMode(e.target.value)}
                    >
                      {modes.map((m) => (
                        <MenuItem key={m.code} value={m.code}>
                          {m.label}
                        </MenuItem>
                      ))}
                    </Select>
                  </FormControl>
                  <TextField
                    size="small"
                    label={t('pipeline:fee.reference')}
                    value={paymentReference}
                    onChange={(e) => setPaymentReference(e.target.value)}
                    fullWidth
                  />
                </Stack>
              </Stack>
            )}

            <TextField
              size="small"
              label={t('pipeline:fee.remarks')}
              value={remarks}
              onChange={(e) => setRemarks(e.target.value)}
              multiline
              minRows={2}
              required={action === 'WAIVE'}
            />

            {error && <Alert severity="error">{error}</Alert>}

            <Button
              variant="contained"
              onClick={handleSubmit}
              disabled={
                submitting ||
                waiveRemarksInvalid ||
                feePercentInvalid ||
                otherFeeInvalid ||
                amountMismatch ||
                (action === 'PAY' && !paymentMode)
              }
            >
              {action === 'PAY' ? t('pipeline:fee.submitPay') : t('pipeline:fee.submitWaive')}
            </Button>
          </>
        )}
      </Stack>
    </Paper>
  );
}
