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
  Table,
  TableBody,
  TableCell,
  TableHead,
  TableRow,
  TextField,
  Typography,
} from '@mui/material';
import { useTranslation } from 'react-i18next';
import { toApiError } from '../../../shared/api/client';
import { resolveErrorMessage } from '../../../shared/api/errorMessage';
import { useNotify } from '../../../shared/feedback/useNotify';
import { formatDate, formatDateTime } from '../../../shared/format';
import { useCan } from '../../core/auth/useCan';
import { groupPipelineApi } from './groupPipelineApi';
import type { GroupApplicationDetail, GroupTeleAction, GroupTeleResult } from './types';

interface GroupTeleVerificationStageFormProps {
  application: GroupApplicationDetail;
  onUpdated: () => void;
}

const TELE_RESULTS: GroupTeleResult[] = [
  'VERIFIED',
  'NOT_VERIFIED',
  'UNREACHABLE',
  'REFUSED',
  'CALL_BACK',
];

export function GroupTeleVerificationStageForm({
  application,
  onUpdated,
}: GroupTeleVerificationStageFormProps) {
  const { t } = useTranslation(['pipeline', 'errors']);
  const notify = useNotify();
  const canAct = useCan('pipeline.tele_verification.act');
  const tele = application.teleVerification;

  const actionable =
    canAct &&
    application.currentStage === 'TELE_VERIFICATION' &&
    application.status === 'IN_PROGRESS';

  const [result, setResult] = useState<GroupTeleResult>('VERIFIED');
  const [nextCallOn, setNextCallOn] = useState('');
  const [attemptRemarks, setAttemptRemarks] = useState('');
  const [stageRemarks, setStageRemarks] = useState('');
  const [submitting, setSubmitting] = useState(false);
  const [error, setError] = useState<string | null>(null);

  async function submitAction(action: GroupTeleAction, includeAttempt: boolean) {
    setError(null);
    setSubmitting(true);
    try {
      await groupPipelineApi.actTeleVerification(application.id, {
        action,
        attempt: includeAttempt
          ? {
              result,
              nextCallOn: nextCallOn || null,
              remarks: attemptRemarks.trim() || null,
            }
          : null,
        toStage: action === 'SEND_BACK' ? 'DOCUMENTS' : null,
        remarks: stageRemarks.trim() || null,
      });
      notify.success(t('pipeline:tele.updated', 'Tele-verification updated'));
      onUpdated();
    } catch (err) {
      setError(resolveErrorMessage(toApiError(err), t));
    } finally {
      setSubmitting(false);
    }
  }

  return (
    <Stack spacing={2}>
      {error && <Alert severity="error">{error}</Alert>}

      <Paper variant="outlined" sx={{ p: 1.5 }}>
        <Stack direction="row" spacing={1.5} alignItems="center" flexWrap="wrap">
          <Typography variant="subtitle2">
            {t('pipeline:tele.phone', 'Phone')}: {tele.phoneCalled ?? '—'}
          </Typography>
          <Chip
            size="small"
            label={`${t('pipeline:tele.failedAttempts', 'Failed')}: ${tele.failedAttempts} / ${tele.maxTeleAttempts}`}
            color={tele.remainingAttempts === 0 ? 'error' : 'default'}
          />
          {tele.verified && <Chip size="small" color="success" label="VERIFIED" />}
        </Stack>
      </Paper>

      {tele.attempts.length > 0 && (
        <Table size="small">
          <TableHead>
            <TableRow>
              <TableCell>#</TableCell>
              <TableCell>{t('pipeline:tele.result', 'Result')}</TableCell>
              <TableCell>{t('pipeline:tele.nextCall', 'Next call')}</TableCell>
              <TableCell>{t('pipeline:tele.by', 'By')}</TableCell>
              <TableCell>{t('pipeline:tele.at', 'At')}</TableCell>
              <TableCell>{t('pipeline:tele.remarks', 'Remarks')}</TableCell>
            </TableRow>
          </TableHead>
          <TableBody>
            {tele.attempts.map((a) => (
              <TableRow key={a.id}>
                <TableCell>{a.attemptNo}</TableCell>
                <TableCell>{a.result}</TableCell>
                <TableCell>{a.nextCallOn ? formatDate(a.nextCallOn) : '—'}</TableCell>
                <TableCell>{a.calledByName ?? a.calledBy}</TableCell>
                <TableCell>{formatDateTime(a.calledAt)}</TableCell>
                <TableCell>{a.remarks ?? '—'}</TableCell>
              </TableRow>
            ))}
          </TableBody>
        </Table>
      )}

      {actionable && (
        <Stack spacing={1.5}>
          <Stack direction={{ xs: 'column', sm: 'row' }} spacing={1.5}>
            <FormControl fullWidth size="small">
              <InputLabel id="group-tele-result-label">
                {t('pipeline:tele.callResult', 'Call Result')}
              </InputLabel>
              <Select
                labelId="group-tele-result-label"
                label={t('pipeline:tele.callResult', 'Call Result')}
                value={result}
                onChange={(e) => setResult(e.target.value as GroupTeleResult)}
              >
                {TELE_RESULTS.map((r) => (
                  <MenuItem key={r} value={r}>
                    {r}
                  </MenuItem>
                ))}
              </Select>
            </FormControl>

            {(result === 'UNREACHABLE' || result === 'CALL_BACK') && (
              <TextField
                size="small"
                fullWidth
                type="date"
                label={t('pipeline:tele.nextCallOn', 'Next Call Date')}
                InputLabelProps={{ shrink: true }}
                value={nextCallOn}
                onChange={(e) => setNextCallOn(e.target.value)}
              />
            )}
          </Stack>

          <TextField
            size="small"
            fullWidth
            label={t('pipeline:tele.attemptRemarks', 'Call remarks')}
            value={attemptRemarks}
            onChange={(e) => setAttemptRemarks(e.target.value)}
          />

          <TextField
            size="small"
            fullWidth
            label={t('pipeline:tele.stageRemarks', 'Stage remarks (required for Send back / Reject)')}
            value={stageRemarks}
            onChange={(e) => setStageRemarks(e.target.value)}
          />

          <Stack direction="row" spacing={1} flexWrap="wrap">
            <Button
              variant="outlined"
              disabled={submitting}
              onClick={() => submitAction('LOG_ATTEMPT', true)}
            >
              {t('pipeline:tele.logAttempt', 'Log Attempt')}
            </Button>
            <Button
              variant="contained"
              disabled={submitting || (!tele.verified && result !== 'VERIFIED')}
              onClick={() => submitAction('COMPLETE', result === 'VERIFIED')}
            >
              {t('pipeline:tele.complete', 'Complete Tele-Verification')}
            </Button>
            <Button
              variant="outlined"
              color="warning"
              disabled={submitting}
              onClick={() => submitAction('SEND_BACK', false)}
            >
              {t('pipeline:actions.sendBack', 'Send Back')}
            </Button>
            <Button
              variant="outlined"
              color="error"
              disabled={submitting}
              onClick={() => submitAction('REJECT', false)}
            >
              {t('pipeline:actions.reject', 'Reject')}
            </Button>
          </Stack>
        </Stack>
      )}
    </Stack>
  );
}
