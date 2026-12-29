import { useEffect, useState } from 'react';
import {
  Alert,
  Button,
  FormControl,
  InputLabel,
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
import { FileUploadField, type FileFieldValue } from '../../../shared/files/FileUploadField';
import { formatMoney } from '../../../shared/format';
import { useCan } from '../../core/auth/useCan';
import { pipelineApi, type EligibleAgentDto, type LookupValueDto } from './pipelineApi';
import type { BusinessApplicationDetail, DisbursementView, ProcessingFeeStatus } from './types';

interface Props {
  application: BusinessApplicationDetail;
  disbursement: DisbursementView;
  feeStatus?: ProcessingFeeStatus | null;
  onUpdated: () => Promise<void>;
  onConflict: () => void;
}

function isoDaysAgo(days: number): string {
  const d = new Date();
  d.setDate(d.getDate() - days);
  return d.toISOString().slice(0, 10);
}

export function DisbursementStageForm({ application, disbursement, feeStatus, onUpdated, onConflict }: Props) {
  const { t } = useTranslation(['pipeline', 'errors']);
  const notify = useNotify();
  const canAct = useCan('pipeline.disbursement.act');
  const canOverride = useCan('loan.override_terms');
  const isActionable =
    canAct &&
    application.currentStage === 'DISBURSEMENT' &&
    !disbursement.disbursed &&
    (application.status === 'IN_PROGRESS' || application.status === 'APPROVED');

  const [agents, setAgents] = useState<EligibleAgentDto[]>([]);
  const [modes, setModes] = useState<LookupValueDto[]>([]);
  const [disbursedAmount, setDisbursedAmount] = useState(String(disbursement.sanctionedAmount));
  const [disbursedOn, setDisbursedOn] = useState(new Date().toISOString().slice(0, 10));
  const [mode, setMode] = useState('');
  const [reference, setReference] = useState('');
  const [remarks, setRemarks] = useState('');
  const [agentId, setAgentId] = useState<number | ''>(disbursement.suggestedAgentUserId ?? '');
  const [proofFileId, setProofFileId] = useState<number | null>(disbursement.proofFileId);
  const [pendingProof, setPendingProof] = useState<FileFieldValue>(null);
  const [uploading, setUploading] = useState(false);
  const [submitting, setSubmitting] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const todayIso = new Date().toISOString().slice(0, 10);
  const minDisbursedOn = isoDaysAgo(disbursement.backdateLimitDays);
  const disbursedAmountNum = Number(disbursedAmount);
  const disbursedAmountInvalid =
    !Number.isFinite(disbursedAmountNum) ||
    disbursedAmountNum <= 0 ||
    disbursedAmountNum > Number(disbursement.sanctionedAmount);

  useEffect(() => {
    if (!isActionable) return;
    let active = true;
    pipelineApi
      .eligibleAgents(application.branchId)
      .then((list) => {
        if (!active) return;
        setAgents(list);
        if (list.length > 0) {
          setAgentId((prev) =>
            prev !== '' ? prev : (disbursement.suggestedAgentUserId ?? list[0].userId)
          );
        }
      })
      .catch((err) => {
        if (active) setError(resolveErrorMessage(toApiError(err), t));
      });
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
  }, [isActionable, application.branchId, disbursement.suggestedAgentUserId, t]);

  async function handleUploadProof() {
    if (!(pendingProof instanceof File)) return;
    setUploading(true);
    setError(null);
    try {
      const uploaded = await pipelineApi.uploadFile(
        application.id,
        'DISBURSEMENT',
        'DISBURSEMENT_PROOF',
        pendingProof
      );
      setProofFileId(uploaded.id);
      setPendingProof(null);
    } catch (err) {
      setError(resolveErrorMessage(toApiError(err), t));
    } finally {
      setUploading(false);
    }
  }

  async function handleDisburse() {
    if (agentId === '') return;
    setSubmitting(true);
    setError(null);
    try {
      const res = await pipelineApi.disburse(application.id, {
        version: disbursement.version,
        disbursedAmount: Number(disbursedAmount),
        disbursedOn,
        mode,
        reference: reference.trim() || undefined,
        remarks: remarks.trim() || undefined,
        proofFileId: proofFileId ?? undefined,
        collectionAgentUserId: Number(agentId),
      });
      notify.success(t('pipeline:disbursement.completed', { number: res.loanNumber }));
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
    <Stack spacing={2} data-testid="disbursement-stage-form">
      <Typography variant="subtitle1" fontWeight={600}>
        {t('pipeline:disbursement.title')}
      </Typography>
      {error && (
        <Alert severity="error" data-testid="disbursement-stage-error">
          {error}
        </Alert>
      )}

      <Paper variant="outlined" sx={{ p: 1.5 }}>
        <Stack spacing={0.75}>
          <Typography variant="body2">
            {t('pipeline:disbursement.sanctionedAmount')}: <strong>{formatMoney(disbursement.sanctionedAmount)}</strong>
          </Typography>
          {feeStatus && (
            <Typography variant="body2" data-testid="disbursement-fee-status">
              {t('pipeline:disbursement.feeStatus')}: <strong>{feeStatus}</strong>
            </Typography>
          )}
          {disbursement.disbursed && disbursement.loanId && (
            <Button
              component={RouterLink}
              to={`/app/loans/${disbursement.loanId}`}
              variant="outlined"
              size="small"
              sx={{ alignSelf: 'flex-start' }}
              data-testid="disbursed-loan-link"
            >
              {t('pipeline:drawer.viewLoan', { number: disbursement.loanNumber })}
            </Button>
          )}
        </Stack>
      </Paper>

      {isActionable && (
        <Stack spacing={1.5}>
          <Stack direction={{ xs: 'column', sm: 'row' }} spacing={1.5}>
            <TextField
              size="small"
              type="number"
              label={t('pipeline:disbursement.disbursedAmount')}
              value={disbursedAmount}
              onChange={(e) => setDisbursedAmount(e.target.value)}
              disabled={!canOverride}
              error={disbursedAmountInvalid}
              inputProps={{ min: 0.01, max: disbursement.sanctionedAmount, step: '0.01' }}
              fullWidth
            />
            <TextField
              size="small"
              type="date"
              label={t('pipeline:disbursement.disbursedOn')}
              value={disbursedOn}
              onChange={(e) => setDisbursedOn(e.target.value)}
              InputLabelProps={{ shrink: true }}
              inputProps={{ min: minDisbursedOn, max: todayIso }}
              fullWidth
            />
          </Stack>

          <Stack direction={{ xs: 'column', sm: 'row' }} spacing={1.5}>
            <FormControl size="small" fullWidth>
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

            <FormControl size="small" fullWidth>
              <InputLabel id="disbursement-agent-label">{t('pipeline:disbursement.agent')}</InputLabel>
              <Select
                labelId="disbursement-agent-label"
                label={t('pipeline:disbursement.agent')}
                value={agentId}
                onChange={(e) => setAgentId(e.target.value as number)}
              >
                {agents.map((a) => (
                  <MenuItem key={a.userId} value={a.userId}>
                    {a.name} ({a.heldCount})
                  </MenuItem>
                ))}
              </Select>
            </FormControl>
          </Stack>

          <Stack direction={{ xs: 'column', sm: 'row' }} spacing={1} alignItems={{ sm: 'center' }}>
            <FileUploadField
              label={t('pipeline:disbursement.proofFile')}
              value={pendingProof}
              onChange={setPendingProof}
              disabled={uploading}
            />
            <Button
              variant="outlined"
              onClick={handleUploadProof}
              disabled={!(pendingProof instanceof File) || uploading}
              data-testid="upload-disbursement-proof"
            >
              {t('pipeline:disbursement.uploadProof')}
            </Button>
            {proofFileId && (
              <Typography variant="caption" color="success.main">
                {t('pipeline:disbursement.proofUploaded', { id: proofFileId })}
              </Typography>
            )}
          </Stack>

          <TextField
            size="small"
            label={t('pipeline:disbursement.remarks')}
            value={remarks}
            onChange={(e) => setRemarks(e.target.value)}
            multiline
            minRows={2}
          />

          <Button
            variant="contained"
            onClick={handleDisburse}
            disabled={submitting || agentId === '' || !mode || disbursedAmountInvalid}
            data-testid="submit-disbursement"
          >
            {t('pipeline:disbursement.submit')}
          </Button>
        </Stack>
      )}
    </Stack>
  );
}
