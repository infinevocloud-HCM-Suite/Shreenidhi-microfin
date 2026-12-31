import { useEffect, useState } from 'react';
import {
  Alert,
  Button,
  FormControl,
  InputLabel,
  Link,
  MenuItem,
  Paper,
  Select,
  Stack,
  TextField,
  Typography,
} from '@mui/material';
import { useTranslation } from 'react-i18next';
import { Link as RouterLink } from 'react-router';
import { toApiError } from '../../../shared/api/client';
import { resolveErrorMessage } from '../../../shared/api/errorMessage';
import { useNotify } from '../../../shared/feedback/useNotify';
import { formatDate, formatMoney } from '../../../shared/format';
import { useCan } from '../../core/auth/useCan';
import { pipelineApi, type LookupValueDto } from '../../business/pipeline/pipelineApi';
import { groupPipelineApi } from './groupPipelineApi';
import type { GroupApplicationDetail, GroupDisbursementView, GroupFeeStatus } from './types';

interface Props {
  application: GroupApplicationDetail;
  disbursement: GroupDisbursementView;
  feeStatus?: GroupFeeStatus | null;
  onUpdated: () => Promise<void> | void;
  onConflict: () => void;
}

function isoDaysAgo(days?: number): string {
  const safeDays = Number.isFinite(days) ? Math.max(0, Number(days)) : 0;
  const d = new Date();
  d.setDate(d.getDate() - safeDays);
  return d.toISOString().slice(0, 10);
}

function isoDaysAfter(isoDate: string, days: number): string {
  const d = new Date(`${isoDate}T00:00:00Z`);
  if (Number.isNaN(d.getTime())) return isoDate;
  d.setUTCDate(d.getUTCDate() + days);
  return d.toISOString().slice(0, 10);
}

function addMonthsIso(isoDate: string, months: number): string {
  const d = new Date(`${isoDate}T00:00:00Z`);
  if (Number.isNaN(d.getTime())) return isoDate;
  d.setUTCMonth(d.getUTCMonth() + months);
  return d.toISOString().slice(0, 10);
}

export function GroupDisbursementStageForm({
  application,
  disbursement,
  feeStatus,
  onUpdated,
  onConflict,
}: Props) {
  const { t } = useTranslation(['pipeline', 'errors']);
  const notify = useNotify();
  const canAct = useCan('pipeline.disbursement.act');
  const canOverride = useCan('loan.override_terms');

  const isActionable =
    canAct &&
    application.currentStage === 'DISBURSEMENT' &&
    !disbursement.disbursed &&
    (application.status === 'IN_PROGRESS' || application.status === 'APPROVED');

  const isDaily = disbursement.repaymentFrequency === 'DAILY';

  const [modes, setModes] = useState<LookupValueDto[]>([]);
  const [disbursedAmount, setDisbursedAmount] = useState(String(disbursement.sanctionedAmount));
  const [disbursedOn, setDisbursedOn] = useState(new Date().toISOString().slice(0, 10));
  const [firstDueDate, setFirstDueDate] = useState(disbursement.defaultFirstDueDate ?? '');
  const [mode, setMode] = useState('');
  const [reference, setReference] = useState('');
  const [remarks, setRemarks] = useState('');
  const [submitting, setSubmitting] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const todayIso = new Date().toISOString().slice(0, 10);
  const minDisbursedOn = isoDaysAgo(disbursement.backdateLimitDays);
  const amountNum = Number(disbursedAmount);
  const amountInvalid =
    !Number.isFinite(amountNum) ||
    amountNum <= 0 ||
    amountNum > Number(disbursement.sanctionedAmount);

  useEffect(() => {
    setDisbursedAmount(String(disbursement.sanctionedAmount));
    setFirstDueDate(disbursement.defaultFirstDueDate ?? '');
  }, [disbursement.sanctionedAmount, disbursement.defaultFirstDueDate]);

  useEffect(() => {
    if (!isActionable) return;
    let active = true;
    pipelineApi
      .lookupValues('PAYMENT_MODE')
      .then((list) => {
        if (!active) return;
        setModes(list);
        if (list.length > 0) {
          setMode((prev) => (list.some((m) => m.code === prev) ? prev : list[0].code));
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
      const res = await groupPipelineApi.disburse(application.id, {
        version: disbursement.version,
        disbursedAmount: amountNum,
        disbursedOn,
        firstDueDate: isDaily ? null : firstDueDate || null,
        mode,
        reference: reference.trim() || null,
        remarks: remarks.trim() || null,
      });
      notify.success(t('pipeline:disbursement.completed', { number: res.loanNumber }));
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
        <Typography variant="subtitle2">{t('pipeline:disbursement.title')}</Typography>

        <Stack direction="row" spacing={3} flexWrap="wrap">
          <Typography variant="body2">
            <strong>{t('pipeline:disbursement.sanctionedAmount')}:</strong>{' '}
            {formatMoney(disbursement.sanctionedAmount)}
          </Typography>
          <Typography variant="body2">
            <strong>{t('pipeline:disbursement.meetingDay')}:</strong>{' '}
            {disbursement.centreMeetingDay}
            {disbursement.centreName ? ` (${disbursement.centreName})` : ''}
          </Typography>
          <Typography variant="body2">
            <strong>{t('pipeline:disbursement.repaymentFrequency')}:</strong>{' '}
            {disbursement.repaymentFrequency}
          </Typography>
          <Typography variant="body2">
            <strong>{t('pipeline:disbursement.centreAgent')}:</strong>{' '}
            {disbursement.centreAgentName ??
              (disbursement.centreAgentUserId
                ? `#${disbursement.centreAgentUserId}`
                : t('pipeline:disbursement.noActiveAgent'))}
          </Typography>
          {feeStatus && (
            <Typography variant="body2">
              <strong>{t('pipeline:disbursement.feeStatus')}:</strong> {feeStatus}
            </Typography>
          )}
        </Stack>

        {disbursement.disbursed && disbursement.loanId && (
          <Alert severity="success">
            <Typography variant="body2">
              <strong>{t('pipeline:disbursement.disbursedLoan')}:</strong>{' '}
              <Link component={RouterLink} to={`/app/loans/${disbursement.loanId}`}>
                {disbursement.loanNumber}
              </Link>{' '}
              · {formatMoney(disbursement.disbursedAmount ?? 0)} · {formatDate(disbursement.disbursedOn)}
              {disbursement.firstDueDate ? ` · ${t('pipeline:disbursement.firstDueDate')}: ${formatDate(disbursement.firstDueDate)}` : ''}
            </Typography>
          </Alert>
        )}

        {!disbursement.disbursed && !disbursement.centreAgentUserId && (
          <Alert severity="warning">{t('pipeline:disbursement.noActiveAgent')}</Alert>
        )}

        {isActionable && (
          <>
            <Stack direction="row" spacing={1.5}>
              <TextField
                size="small"
                label={t('pipeline:disbursement.disbursedAmount')}
                type="number"
                inputProps={{ step: '0.01', min: '0.01', max: disbursement.sanctionedAmount }}
                value={disbursedAmount}
                onChange={(e) => setDisbursedAmount(e.target.value)}
                disabled={!canOverride}
                error={amountInvalid}
              />
              <TextField
                size="small"
                label={t('pipeline:disbursement.disbursedOn')}
                type="date"
                InputLabelProps={{ shrink: true }}
                inputProps={{ min: minDisbursedOn, max: todayIso }}
                value={disbursedOn}
                onChange={(e) => setDisbursedOn(e.target.value)}
              />
            </Stack>

            {isDaily ? (
              <Typography variant="caption" color="text.secondary">
                {t('pipeline:disbursement.dailyScheduleNote')}
              </Typography>
            ) : (
              <TextField
                size="small"
                label={t('pipeline:disbursement.firstDueDate')}
                type="date"
                InputLabelProps={{ shrink: true }}
                inputProps={{
                  min: isoDaysAfter(disbursedOn, 1),
                  max: addMonthsIso(disbursedOn, application.tenureMonths),
                }}
                value={firstDueDate}
                onChange={(e) => setFirstDueDate(e.target.value)}
              />
            )}

            <Stack direction="row" spacing={1.5}>
              <FormControl size="small" sx={{ minWidth: 180 }}>
                <InputLabel>{t('pipeline:disbursement.mode')}</InputLabel>
                <Select
                  label={t('pipeline:disbursement.mode')}
                  value={mode}
                  onChange={(e) => setMode(e.target.value)}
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
                label={t('pipeline:disbursement.reference')}
                value={reference}
                onChange={(e) => setReference(e.target.value)}
                fullWidth
              />
            </Stack>

            <TextField
              size="small"
              label={t('pipeline:disbursement.remarks')}
              value={remarks}
              onChange={(e) => setRemarks(e.target.value)}
              multiline
              minRows={2}
            />

            {error && <Alert severity="error">{error}</Alert>}

            <Button
              variant="contained"
              onClick={handleSubmit}
              disabled={
                submitting ||
                !disbursement.centreAgentUserId ||
                !mode ||
                amountInvalid ||
                (!isDaily && !firstDueDate)
              }
            >
              {t('pipeline:disbursement.submit')}
            </Button>
          </>
        )}
      </Stack>
    </Paper>
  );
}

