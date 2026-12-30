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
import { GroupDisbursementStageForm } from './GroupDisbursementStageForm';
import { GroupFeeStageForm } from './GroupFeeStageForm';
import { GroupTeleVerificationStageForm } from './GroupTeleVerificationStageForm';
import { groupPipelineApi } from './groupPipelineApi';
import type {
  GroupApplicationDetail,
  GroupDisbursementView,
  GroupFeeView,
} from './types';

interface GroupApplicationDetailDrawerProps {
  applicationId: number | null;
  onClose: () => void;
  onChanged: () => void;
  onEditDraft: (app: GroupApplicationDetail) => void;
}

export function GroupApplicationDetailDrawer({
  applicationId,
  onClose,
  onChanged,
  onEditDraft,
}: GroupApplicationDetailDrawerProps) {
  const { t } = useTranslation(['pipeline', 'errors']);
  const canHistory = useCan('pipeline.history.view');
  const canApply = useCan('pipeline.apply.act');

  const [detail, setDetail] = useState<GroupApplicationDetail | null>(null);
  const [fee, setFee] = useState<GroupFeeView | null>(null);
  const [disbursement, setDisbursement] = useState<GroupDisbursementView | null>(null);
  const [history, setHistory] = useState<StageEventView[]>([]);
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const load = useCallback(async () => {
    if (!applicationId) {
      setDetail(null);
      setFee(null);
      setDisbursement(null);
      return;
    }
    setLoading(true);
    setError(null);
    try {
      const app = await groupPipelineApi.get(applicationId);
      setDetail(app);

      const hasFee =
        app.currentStage === 'FEE' ||
        app.currentStage === 'DISBURSEMENT' ||
        app.status === 'DISBURSED';
      const hasDisb =
        app.currentStage === 'DISBURSEMENT' || app.status === 'DISBURSED';

      const [feeRes, disbRes] = await Promise.all([
        hasFee ? groupPipelineApi.getFee(applicationId).catch(() => null) : Promise.resolve(null),
        hasDisb
          ? groupPipelineApi.getDisbursement(applicationId).catch(() => null)
          : Promise.resolve(null),
      ]);
      setFee(feeRes && typeof feeRes.applicationId === 'number' ? feeRes : null);
      setDisbursement(disbRes && typeof disbRes.applicationId === 'number' ? disbRes : null);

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

  async function handleSubmitDraft() {
    if (!detail) return;
    setLoading(true);
    try {
      await groupPipelineApi.submit(detail.id);
      await load();
      onChanged();
    } catch (err) {
      setError(resolveErrorMessage(toApiError(err), t));
    } finally {
      setLoading(false);
    }
  }

  return (
    <Drawer anchor="right" open={applicationId !== null} onClose={onClose} PaperProps={{ sx: { width: { xs: '100%', md: 680 }, p: 2.5 } }}>
      {loading && <LinearProgress sx={{ mb: 1 }} />}
      {error && <Alert severity="error" sx={{ mb: 2 }}>{error}</Alert>}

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
            </Box>
            <Stack direction="row" spacing={1} alignItems="center">
              <Chip size="small" label={detail.currentStage ?? 'APPLY'} />
              <Chip size="small" label={detail.stageStatus} color="primary" variant="outlined" />
              <Chip size="small" label={detail.status} />
              <IconButton size="small" aria-label={t('pipeline:actions.closeDrawer', 'Close drawer')} onClick={onClose}>
                <CloseIcon fontSize="small" />
              </IconButton>
            </Stack>
          </Stack>

          <Stack direction="row" spacing={3} flexWrap="wrap">
            <Typography variant="body2">
              <strong>{t('pipeline:apply.product', 'Product')}:</strong> {detail.productName}
            </Typography>
            <Typography variant="body2">
              <strong>{t('pipeline:apply.requestedAmount', 'Amount')}:</strong> {formatMoney(detail.requestedAmount)}
            </Typography>
            <Typography variant="body2">
              <strong>{t('pipeline:apply.tenureMonths', 'Tenure')}:</strong>{' '}
              {t('pipeline:group.tenureSummary', '{{months}} months ({{frequency}})', {
                months: detail.tenureMonths,
                frequency: detail.repaymentFrequency,
              })}
            </Typography>
            <Typography variant="body2">
              <strong>{t('pipeline:filters.appliedOn', 'Applied')}:</strong> {formatDate(detail.appliedOn)}
            </Typography>
          </Stack>

          {canApply &&
            detail.status === 'IN_PROGRESS' &&
            (detail.currentStage === null ||
              (detail.currentStage === 'APPLY' &&
                (detail.stageStatus === 'PENDING' || detail.stageStatus === 'SENT_BACK'))) && (
              <Stack direction="row" spacing={1}>
                <Button variant="outlined" onClick={() => onEditDraft(detail)}>
                  {t('pipeline:group.editDraft', 'Edit Draft')}
                </Button>
                <Button variant="contained" onClick={handleSubmitDraft}>
                  {t('pipeline:group.submit', 'Submit to Documents')}
                </Button>
              </Stack>
            )}

          <Divider />

          <Box>
            <Typography variant="subtitle1" gutterBottom>
              {t('pipeline:stages.DOCUMENTS', 'Document Verification')}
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
              {t('pipeline:stages.TELE_VERIFICATION', 'Tele-Verification')}
            </Typography>
            <GroupTeleVerificationStageForm
              application={detail}
              onUpdated={() => {
                load();
                onChanged();
              }}
            />
          </Box>

          {fee && (
            <>
              <Divider />
              <GroupFeeStageForm
                application={detail}
                fee={fee}
                onUpdated={async () => {
                  await load();
                  onChanged();
                }}
                onConflict={load}
              />
            </>
          )}

          {disbursement && (
            <>
              <Divider />
              <GroupDisbursementStageForm
                application={detail}
                disbursement={disbursement}
                feeStatus={fee?.status ?? null}
                onUpdated={async () => {
                  await load();
                  onChanged();
                }}
                onConflict={load}
              />
            </>
          )}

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
