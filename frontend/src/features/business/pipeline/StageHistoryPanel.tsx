import { Alert, Chip, CircularProgress, Stack, Typography } from '@mui/material';
import { useTranslation } from 'react-i18next';
import { formatDateTime } from '../../../shared/format';
import type { StageEventView } from './types';

interface Props {
  events: StageEventView[];
  loading: boolean;
  error: string | null;
}

export function StageHistoryPanel({ events, loading, error }: Props) {
  const { t } = useTranslation(['pipeline']);
  if (loading) {
    return <CircularProgress size={20} />;
  }
  if (error) {
    return <Alert severity="error">{error}</Alert>;
  }
  if (events.length === 0) {
    return (
      <Typography variant="body2" color="text.secondary">
        {t('pipeline:drawer.historyEmpty')}
      </Typography>
    );
  }

  return (
    <Stack spacing={1.5} data-testid="stage-history-list">
      {events.map((ev) => (
        <Stack
          key={ev.seq}
          spacing={0.5}
          sx={{ p: 1.5, border: '1px solid', borderColor: 'divider', borderRadius: 1 }}
        >
          <Stack direction="row" justifyContent="space-between" alignItems="center" flexWrap="wrap" gap={1}>
            <Stack direction="row" spacing={1} alignItems="center">
              <Chip size="small" label={ev.kind} color={ev.kind === 'REJECT' ? 'error' : ev.kind === 'SEND_BACK' ? 'warning' : 'primary'} />
              <Typography variant="body2" fontWeight={600}>
                {ev.fromStage ? `${ev.fromStage} → ${ev.toStage}` : ev.toStage}
              </Typography>
            </Stack>
            <Typography variant="caption" color="text.secondary">
              {formatDateTime(ev.at)} · {ev.byUserName}
            </Typography>
          </Stack>
          {ev.remarks && (
            <Typography variant="body2" color="text.secondary">
              {ev.remarks}
            </Typography>
          )}
        </Stack>
      ))}
    </Stack>
  );
}
