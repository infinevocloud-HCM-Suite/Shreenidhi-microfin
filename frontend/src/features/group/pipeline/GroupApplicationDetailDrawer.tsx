import { useCallback, useEffect, useState } from 'react';
import CloseIcon from '@mui/icons-material/Close';
import {
  Alert,
  Box,
  Button,
  Chip,
  Divider,
  Drawer,
  IconButton,
  LinearProgress,
  Stack,
  Typography,
} from '@mui/material';
import { useTranslation } from 'react-i18next';
import { toApiError } from '../../../shared/api/client';
import { resolveErrorMessage } from '../../../shared/api/errorMessage';
import { formatDate, formatMoney } from '../../../shared/format';
import { useCan } from '../../core/auth/useCan';
import { StageHistoryPanel } from '../../business/pipeline/StageHistoryPanel';
import { pipelineApi } from '../../business/pipeline/pipelineApi';
import type { StageEventView } from '../../business/pipeline/types';
import { GroupDocumentsStageForm } from './GroupDocumentsStageForm';
import { GroupTeleVerificationStageForm } from './GroupTeleVerificationStageForm';
import { groupPipelineApi } from './groupPipelineApi';
import type { GroupApplicationDetail } from './types';

interface GroupApplicationDetailDrawerProps {
  applicationId: number | null;
  onClose: () => void;
  onChanged: () => void;
  onEditResubmit: (app: GroupApplicationDetail) => void;
}

export function GroupApplicationDetailDrawer({
  applicationId,
  onClose,
  onChanged,
  onEditResubmit,
}: GroupApplicationDetailDrawerProps) {
  const { t } = useTranslation(['pipeline', 'errors']);
  const canHistory = useCan('pipeline.history.view');
  const canApply = useCan('pipeline.apply.act');

  const [detail, setDetail] = useState<GroupApplicationDetail | null>(null);
  const [history, setHistory] = useState<StageEventView[]>([]);
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const load = useCallback(async () => {
    if (!applicationId) {
      setDetail(null);
      return;
    }
    setLoading(true);
    setError(null);
    try {
      const app = await groupPipelineApi.get(applicationId);
      setDetail(app);
      if (canHistory) {
        const events = await pipelineApi.history(applicationId).catch(() => []);
        setHistory(events);
      }
    } catch (err) {
      setError(resolveErrorMessage(toApiError(err), t));
    } finally {
      setLoading(false);
    }
  }, [applicationId, canHistory, t]);

  useEffect(() => {
    load();
  }, [load]);

  return (
    <Drawer
      anchor="right"
      open={applicationId !== null}
      onClose={onClose}
      PaperProps={{ sx: { width: { xs: '100%', md: 680 }, p: 2.5 } }}
    >
      {loading && <LinearProgress sx={{ mb: 1 }} />}
      {error && (
        <Alert severity="error" sx={{ mb: 2 }}>
          {error}
        </Alert>
      )}

      {detail && (
        <Stack spacing={2.5}>
          <Stack direction="row" justifyContent="space-between" alignItems="flex-start" flexWrap="wrap" gap={1}>
            <Box>
              <Typography variant="h6">{detail.applicationNumber}</Typography>
              <Typography variant="body2" color="text.secondary">
                {[detail.member?.name, detail.member?.memberNumber, detail.centreName, detail.branchName]
                  .filter(Boolean)
                  .join(' • ')}
              </Typography>
              {detail.nomineeName && (
                <Typography variant="caption" color="text.secondary">
                  {t('pipeline:group.nominee')}: {detail.nomineeName}
                </Typography>
              )}
            </Box>
            <Stack direction="row" spacing={1} alignItems="center">
              <Chip
                size="small"
                label={detail.currentStage ? t(`pipeline:tabs.${detail.currentStage}`, { defaultValue: detail.currentStage }) : '—'}
              />
              <Chip
                size="small"
                label={t(`pipeline:stageStatus.${detail.stageStatus}`)}
                color="primary"
                variant="outlined"
              />
              <Chip size="small" label={t(`pipeline:status.${detail.status}`)} />
              <IconButton size="small" aria-label={t('pipeline:group.closeDrawer')} onClick={onClose}>
                <CloseIcon fontSize="small" />
              </IconButton>
            </Stack>
          </Stack>

          <Stack direction="row" spacing={3} flexWrap="wrap">
            <Typography variant="body2">
              <strong>{t('pipeline:group.product')}:</strong> {detail.productName}
            </Typography>
            <Typography variant="body2">
              <strong>{t('pipeline:group.requestedAmount')}:</strong> {formatMoney(detail.requestedAmount)}
            </Typography>
            <Typography variant="body2">
              <strong>{t('pipeline:group.tenureMonths')}:</strong>{' '}
              {t('pipeline:group.tenureSummary', {
                months: detail.tenureMonths,
                frequency: detail.repaymentFrequency,
              })}
            </Typography>
            <Typography variant="body2">
              <strong>{t('pipeline:columns.appliedOn')}:</strong> {formatDate(detail.appliedOn)}
            </Typography>
          </Stack>

          {canApply &&
            detail.status === 'IN_PROGRESS' &&
            detail.currentStage === 'APPLY' &&
            detail.stageStatus === 'SENT_BACK' && (
              <Stack direction="row" spacing={1}>
                <Button variant="contained" onClick={() => onEditResubmit(detail)}>
                  {t('pipeline:drawer.editResubmit')}
                </Button>
              </Stack>
            )}

          <Divider />

          <Box>
            <Typography variant="subtitle1" gutterBottom>
              {t('pipeline:tabs.DOCUMENTS')}
            </Typography>
            <GroupDocumentsStageForm
              key={`${detail.id}-${detail.version}`}
              application={detail}
              onUpdated={(updated) => {
                setDetail(updated);
                onChanged();
              }}
            />
          </Box>

          <Divider />

          <Box>
            <Typography variant="subtitle1" gutterBottom>
              {t('pipeline:tabs.TELE_VERIFICATION')}
            </Typography>
            <GroupTeleVerificationStageForm
              application={detail}
              onUpdated={() => {
                load();
                onChanged();
              }}
            />
          </Box>

          {canHistory && history.length > 0 && (
            <>
              <Divider />
              <StageHistoryPanel events={history} loading={false} error={null} />
            </>
          )}
        </Stack>
      )}
    </Drawer>
  );
}
