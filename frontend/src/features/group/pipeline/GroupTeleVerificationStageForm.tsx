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

  const capReached = tele.failedAttempts >= tele.maxTeleAttempts;

  const [result, setResult] = useState<GroupTeleResult>('VERIFIED');
  const [nextCallOn, setNextCallOn] = useState('');
  const [attemptRemarks, setAttemptRemarks] = useState('');
  const [stageRemarks, setStageRemarks] = useState('');
  const [submitting, setSubmitting] = useState(false);
  const [error, setError] = useState<string | null>(null);

  async function submitAction(action: GroupTeleAction, includeAttempt: boolean) {
    setError(null);
    if (
      includeAttempt &&
      (result === 'UNREACHABLE' || result === 'CALL_BACK') &&
      nextCallOn
    ) {
      const todayIso = new Date().toISOString().slice(0, 10);
      if (nextCallOn < todayIso) {
        setError(t('pipeline:group.pastDateError'));
        return;
      }
    }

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
      notify.success(t('pipeline:group.teleUpdated'));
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

      {actionable && capReached && !tele.verified && (
        <Alert severity="warning">{t('pipeline:group.attemptsExhausted')}</Alert>
      )}

      <Paper variant="outlined" sx={{ p: 1.5 }}>
        <Stack direction="row" spacing={1.5} alignItems="center" flexWrap="wrap">
          <Typography variant="subtitle2">
            {t('pipeline:group.phone')}: {tele.phoneCalled ?? tele.phoneMasked ?? '—'}
          </Typography>
          <Chip
            size="small"
            label={t('pipeline:group.failedAttempts', {
              failed: tele.failedAttempts,
              max: tele.maxTeleAttempts,
            })}
            color={capReached ? 'error' : 'default'}
          />
          {tele.verified && <Chip size="small" color="success" label={t('pipeline:group.teleResult.VERIFIED')} />}
        </Stack>
      </Paper>

      {tele.attempts.length > 0 && (
        <Table size="small">
          <TableHead>
            <TableRow>
              <TableCell>#</TableCell>
              <TableCell>{t('pipeline:group.callResult')}</TableCell>
              <TableCell>{t('pipeline:group.nextCallOn')}</TableCell>
              <TableCell>{t('pipeline:columns.createdBy')}</TableCell>
              <TableCell>{t('pipeline:columns.appliedOn')}</TableCell>
              <TableCell>{t('pipeline:group.attemptRemarks')}</TableCell>
            </TableRow>
          </TableHead>
          <TableBody>
            {tele.attempts.map((a) => (
              <TableRow key={a.id}>
                <TableCell>{a.attemptNo}</TableCell>
                <TableCell>{t(`pipeline:group.teleResult.${a.result}`)}</TableCell>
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
              <InputLabel id="group-tele-result-label">{t('pipeline:group.callResult')}</InputLabel>
              <Select
                labelId="group-tele-result-label"
                label={t('pipeline:group.callResult')}
                value={result}
                onChange={(e) => setResult(e.target.value as GroupTeleResult)}
              >
                {TELE_RESULTS.map((r) => (
                  <MenuItem key={r} value={r}>
                    {t(`pipeline:group.teleResult.${r}`)}
                  </MenuItem>
                ))}
              </Select>
            </FormControl>

            {(result === 'UNREACHABLE' || result === 'CALL_BACK') && (
              <TextField
                size="small"
                fullWidth
                type="date"
                label={t('pipeline:group.nextCallOn')}
                InputLabelProps={{ shrink: true }}
                value={nextCallOn}
                onChange={(e) => setNextCallOn(e.target.value)}
              />
            )}
          </Stack>

          <TextField
            size="small"
            fullWidth
            label={t('pipeline:group.attemptRemarks')}
            value={attemptRemarks}
            onChange={(e) => setAttemptRemarks(e.target.value)}
          />

          <TextField
            size="small"
            fullWidth
            label={t('pipeline:group.stageRemarks')}
            value={stageRemarks}
            onChange={(e) => setStageRemarks(e.target.value)}
          />

          <Stack direction="row" spacing={1} flexWrap="wrap">
            <Button
              variant="outlined"
              disabled={submitting || (capReached && result !== 'VERIFIED')}
              onClick={() => submitAction('LOG_ATTEMPT', true)}
            >
              {t('pipeline:group.logAttempt')}
            </Button>
            <Button
              variant="contained"
              disabled={submitting || (!tele.verified && result !== 'VERIFIED')}
              onClick={() => submitAction('COMPLETE', result === 'VERIFIED')}
            >
              {t('pipeline:group.completeTele')}
            </Button>
            <Button
              variant="outlined"
              color="warning"
              disabled={submitting}
              onClick={() => submitAction('SEND_BACK', false)}
            >
              {t('pipeline:drawer.sendBack')}
            </Button>
            <Button
              variant="outlined"
              color="error"
              disabled={submitting}
              onClick={() => submitAction('REJECT', false)}
            >
              {t('pipeline:drawer.reject')}
            </Button>
          </Stack>
        </Stack>
      )}
    </Stack>
  );
}
