import { useState } from 'react';
import {
  Alert,
  Button,
  Chip,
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
import { toApiError } from '../../../shared/api/client';
import { resolveErrorMessage } from '../../../shared/api/errorMessage';
import { useNotify } from '../../../shared/feedback/useNotify';
import { formatDate } from '../../../shared/format';
import { useCan } from '../../core/auth/useCan';
import { pipelineApi } from './pipelineApi';
import type {
  BusinessApplicationDetail,
  TeleAction,
  TeleCallResult,
  TelePerson,
  VerificationSummary,
} from './types';

interface Props {
  application: BusinessApplicationDetail;
  summary: VerificationSummary;
  onUpdated: () => Promise<void>;
  onConflict: () => void;
}

export function TeleVerificationStageForm({ application, summary, onUpdated, onConflict }: Props) {
  const { t } = useTranslation(['pipeline', 'errors']);
  const notify = useNotify();
  const canAct = useCan('pipeline.tele_verification.act');
  const isActionable = canAct && application.currentStage === 'TELE_VERIFICATION';

  const [person, setPerson] = useState<TelePerson>(summary.teleSubjects[0]?.person ?? 'APPLICANT');
  const [callResult, setCallResult] = useState<TeleCallResult>('VERIFIED');
  const [nextCallOn, setNextCallOn] = useState('');
  const [remarks, setRemarks] = useState('');
  const [submitting, setSubmitting] = useState(false);
  const [error, setError] = useState<string | null>(null);

  async function handleAction(action: TeleAction) {
    setSubmitting(true);
    setError(null);
    try {
      const includeAttempt = action === 'LOG_ATTEMPT' || action === 'COMPLETE';
      await pipelineApi.recordTeleVerification(application.id, {
        expectedStage: 'TELE_VERIFICATION',
        version: application.version,
        action,
        remarks: remarks.trim() || undefined,
        toStage: action === 'SEND_BACK' ? 'APPLY' : undefined,
        attempts: includeAttempt
          ? [
              {
                person,
                result: callResult,
                nextCallOn: nextCallOn || undefined,
                remarks: remarks.trim() || undefined,
              },
            ]
          : [],
      });
      notify.success(t('pipeline:tele.saved'));
      setRemarks('');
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
    <Stack spacing={2} data-testid="tele-stage-form">
      <Typography variant="subtitle1" fontWeight={600}>
        {t('pipeline:tele.title')}
      </Typography>
      {error && <Alert severity="error">{error}</Alert>}

      <Stack spacing={1}>
        {summary.teleSubjects.map((subj) => (
          <Paper key={subj.person} variant="outlined" sx={{ p: 1.5 }}>
            <Stack direction="row" justifyContent="space-between" alignItems="center" flexWrap="wrap" gap={1}>
              <Stack>
                <Typography variant="body2" fontWeight={600}>
                  {subj.name} ({subj.person})
                </Typography>
                <Typography variant="caption" color="text.secondary">
                  {subj.currentPhone} · {t('pipeline:tele.failedCount', { count: subj.failedCount })} ·{' '}
                  {t('pipeline:tele.attemptsLeft', { count: subj.attemptsLeft })}
                </Typography>
              </Stack>
              <Chip
                size="small"
                label={subj.status}
                color={subj.status === 'VERIFIED' ? 'success' : subj.status === 'FAILED' ? 'error' : 'default'}
              />
            </Stack>
          </Paper>
        ))}
      </Stack>

      {isActionable && (
        <Stack spacing={1.5}>
          <Stack direction={{ xs: 'column', sm: 'row' }} spacing={1.5}>
            <FormControl size="small" fullWidth>
              <InputLabel>{t('pipeline:tele.person')}</InputLabel>
              <Select
                label={t('pipeline:tele.person')}
                value={person}
                onChange={(e) => setPerson(e.target.value as TelePerson)}
              >
                {summary.teleSubjects.map((s) => (
                  <MenuItem key={s.person} value={s.person}>
                    {s.name} ({s.person})
                  </MenuItem>
                ))}
              </Select>
            </FormControl>

            <FormControl size="small" fullWidth>
              <InputLabel>{t('pipeline:tele.callResult')}</InputLabel>
              <Select
                label={t('pipeline:tele.callResult')}
                value={callResult}
                onChange={(e) => setCallResult(e.target.value as TeleCallResult)}
              >
                <MenuItem value="VERIFIED">{t('pipeline:tele.resultVERIFIED')}</MenuItem>
                <MenuItem value="NO_ANSWER">{t('pipeline:tele.resultNO_ANSWER')}</MenuItem>
                <MenuItem value="WRONG_NUMBER">{t('pipeline:tele.resultWRONG_NUMBER')}</MenuItem>
                <MenuItem value="REFUSED">{t('pipeline:tele.resultREFUSED')}</MenuItem>
                <MenuItem value="CALLBACK">{t('pipeline:tele.resultCALLBACK')}</MenuItem>
              </Select>
            </FormControl>

            <TextField
              size="small"
              type="date"
              label={t('pipeline:tele.nextCallOn')}
              value={nextCallOn}
              onChange={(e) => setNextCallOn(e.target.value)}
              InputLabelProps={{ shrink: true }}
              fullWidth
            />
          </Stack>

          <TextField
            size="small"
            label={t('pipeline:tele.remarks')}
            value={remarks}
            onChange={(e) => setRemarks(e.target.value)}
            multiline
            minRows={2}
            fullWidth
          />

          <Stack direction="row" spacing={1} flexWrap="wrap" useFlexGap>
            <Button
              variant="outlined"
              disabled={submitting}
              onClick={() => handleAction('LOG_ATTEMPT')}
              data-testid="tele-log-attempt"
            >
              {t('pipeline:tele.logAttempt')}
            </Button>
            <Button
              variant="contained"
              disabled={submitting}
              onClick={() => handleAction('COMPLETE')}
              data-testid="tele-complete"
            >
              {t('pipeline:tele.complete')}
            </Button>
            <Button
              variant="outlined"
              color="warning"
              disabled={submitting}
              onClick={() => handleAction('SEND_BACK')}
              data-testid="tele-send-back"
            >
              {t('pipeline:tele.sendBack')}
            </Button>
            <Button
              variant="outlined"
              color="error"
              disabled={submitting}
              onClick={() => handleAction('REJECT')}
              data-testid="tele-reject"
            >
              {t('pipeline:tele.reject')}
            </Button>
          </Stack>
        </Stack>
      )}

      {summary.teleAttempts.length > 0 && (
        <Stack spacing={1}>
          <Typography variant="caption" color="text.secondary" fontWeight={600}>
            {t('pipeline:tele.history')}
          </Typography>
          {summary.teleAttempts.map((a) => (
            <Typography key={a.id} variant="caption" color="text.secondary">
              {t('pipeline:tele.attemptLine', {
                attemptNo: a.attemptNo,
                person: a.person,
                phone: a.phoneCalled,
                result: a.result,
                date: formatDate(a.callDate),
                caller: a.calledByName,
              })}
              {a.remarks ? ` — ${a.remarks}` : ''}
            </Typography>
          ))}
        </Stack>
      )}
    </Stack>
  );
}
