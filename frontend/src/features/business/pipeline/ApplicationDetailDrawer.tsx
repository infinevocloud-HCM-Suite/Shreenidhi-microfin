import { useCallback, useEffect, useState } from 'react';
import CloseIcon from '@mui/icons-material/Close';
import {
  Alert,
  Box,
  Button,
  Chip,
  CircularProgress,
  Dialog,
  DialogActions,
  DialogContent,
  DialogTitle,
  Divider,
  Drawer,
  FormControl,
  IconButton,
  InputLabel,
  MenuItem,
  Select,
  Stack,
  TextField,
  Typography,
  useMediaQuery,
  useTheme,
} from '@mui/material';
import { useTranslation } from 'react-i18next';
import { toApiError } from '../../../shared/api/client';
import { resolveErrorMessage } from '../../../shared/api/errorMessage';
import { useNotify } from '../../../shared/feedback/useNotify';
import { useDocumentPreview } from '../../../shared/files/useDocumentPreview';
import { formatDate, formatMoney } from '../../../shared/format';
import { useCan } from '../../core/auth/useCan';
import { DisbursementStageForm } from './DisbursementStageForm';
import { DocumentsStageForm } from './DocumentsStageForm';
import { FeeStageForm } from './FeeStageForm';
import { pipelineApi } from './pipelineApi';
import { ShopStageForm } from './ShopStageForm';
import { StageHistoryPanel } from './StageHistoryPanel';
import { TeleVerificationStageForm } from './TeleVerificationStageForm';
import type {
  BusinessApplicationDetail,
  DisbursementView,
  FeeView,
  ShopVerificationView,
  StageEventView,
  StageInfo,
  VerificationSummary,
} from './types';

interface Props {
  applicationId: number | null;
  stages: StageInfo[];
  onClose: () => void;
  onChanged: () => Promise<void>;
  onEditApply: (detail: BusinessApplicationDetail) => void;
}

const GENERIC_COMMAND_STAGES = new Set(['FEE', 'SHOP_VERIFICATION', 'DISBURSEMENT']);

export function ApplicationDetailDrawer({ applicationId, stages, onClose, onChanged, onEditApply }: Props) {
  const { t } = useTranslation(['pipeline', 'errors']);
  const theme = useTheme();
  const isPhone = useMediaQuery(theme.breakpoints.down('md'));
  const notify = useNotify();
  const openPreview = useDocumentPreview();
  const canHistory = useCan('pipeline.history.view');
  const canApply = useCan('pipeline.apply.act');
  const canDoc = useCan('pipeline.documents.act');
  const canTele = useCan('pipeline.tele_verification.act');
  const canFee = useCan('pipeline.fee.act');
  const canShop = useCan('pipeline.shop_verification.act');
  const canDisburse = useCan('pipeline.disbursement.act');

  const [detail, setDetail] = useState<BusinessApplicationDetail | null>(null);
  const [verification, setVerification] = useState<VerificationSummary | null>(null);
  const [fee, setFee] = useState<FeeView | null>(null);
  const [shop, setShop] = useState<ShopVerificationView | null>(null);
  const [disbursement, setDisbursement] = useState<DisbursementView | null>(null);
  const [history, setHistory] = useState<StageEventView[]>([]);
  const [historyLoading, setHistoryLoading] = useState(false);
  const [historyError, setHistoryError] = useState<string | null>(null);
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [stageError, setStageError] = useState<string | null>(null);
  const [conflict, setConflict] = useState(false);

  const [sendBackOpen, setSendBackOpen] = useState(false);
  const [toStage, setToStage] = useState('APPLY');
  const [rejectOpen, setRejectOpen] = useState(false);
  const [reason, setReason] = useState('');
  const [acting, setActing] = useState(false);

  const loadAll = useCallback(async () => {
    if (applicationId == null) return;
    setLoading(true);
    setError(null);
    setStageError(null);
    setConflict(false);
    try {
      const app = await pipelineApi.get(applicationId);
      setDetail(app);

      const stagePromises: Promise<void>[] = [];
      const captureStageErr = (err: unknown) => {
        setStageError(resolveErrorMessage(toApiError(err), t));
      };
      if (app.currentStage === 'DOCUMENTS' || app.currentStage === 'TELE_VERIFICATION') {
        stagePromises.push(
          pipelineApi.getVerification(applicationId).then(setVerification).catch((err) => {
            setVerification(null);
            captureStageErr(err);
          })
        );
      }
      if (app.currentStage === 'FEE' || app.currentStage === 'DISBURSEMENT' || app.status === 'DISBURSED') {
        stagePromises.push(
          pipelineApi.getFee(applicationId).then(setFee).catch((err) => {
            setFee(null);
            captureStageErr(err);
          })
        );
      }
      if (app.currentStage === 'SHOP_VERIFICATION') {
        stagePromises.push(
          pipelineApi.getShopVerification(applicationId).then(setShop).catch((err) => {
            setShop(null);
            captureStageErr(err);
          })
        );
      }
      if (app.currentStage === 'DISBURSEMENT' || app.status === 'DISBURSED') {
        stagePromises.push(
          pipelineApi.getDisbursement(applicationId).then(setDisbursement).catch((err) => {
            setDisbursement(null);
            captureStageErr(err);
          })
        );
      }
      await Promise.all(stagePromises);

      if (canHistory) {
        setHistoryLoading(true);
        setHistoryError(null);
        pipelineApi
          .history(applicationId)
          .then(setHistory)
          .catch((err) => setHistoryError(resolveErrorMessage(toApiError(err), t)))
          .finally(() => setHistoryLoading(false));
      }
    } catch (err) {
      setError(resolveErrorMessage(toApiError(err), t));
    } finally {
      setLoading(false);
    }
  }, [applicationId, canHistory, t]);

  useEffect(() => {
    if (applicationId != null) {
      loadAll();
    } else {
      setDetail(null);
    }
  }, [applicationId, loadAll]);

  async function handleStageUpdated() {
    await loadAll();
    await onChanged();
  }

  function canActCurrentStage(stage: string): boolean {
    switch (stage) {
      case 'APPLY':
        return canApply;
      case 'DOCUMENTS':
        return canDoc;
      case 'TELE_VERIFICATION':
        return canTele;
      case 'FEE':
        return canFee;
      case 'SHOP_VERIFICATION':
        return canShop;
      case 'DISBURSEMENT':
        return canDisburse;
      default:
        return false;
    }
  }

  async function handleSendBack() {
    if (!detail) return;
    setActing(true);
    try {
      await pipelineApi.sendBack(detail.id, {
        expectedStage: detail.currentStage,
        toStage,
        reason: reason.trim(),
      });
      notify.success(t('pipeline:actions.sentBack'));
      setSendBackOpen(false);
      setReason('');
      await handleStageUpdated();
    } catch (err) {
      const apiErr = toApiError(err);
      if (apiErr.status === 409) {
        setSendBackOpen(false);
        setConflict(true);
        return;
      }
      notify.apiError(err);
    } finally {
      setActing(false);
    }
  }

  async function handleReject() {
    if (!detail) return;
    setActing(true);
    try {
      await pipelineApi.reject(detail.id, {
        expectedStage: detail.currentStage,
        reason: reason.trim(),
      });
      notify.success(t('pipeline:actions.rejected'));
      setRejectOpen(false);
      setReason('');
      await handleStageUpdated();
    } catch (err) {
      const apiErr = toApiError(err);
      if (apiErr.status === 409) {
        setRejectOpen(false);
        setConflict(true);
        return;
      }
      notify.apiError(err);
    } finally {
      setActing(false);
    }
  }

  const showGenericCommands =
    detail != null &&
    detail.status === 'IN_PROGRESS' &&
    GENERIC_COMMAND_STAGES.has(detail.currentStage) &&
    canActCurrentStage(detail.currentStage);

  const sendBackTargets = (() => {
    if (!detail) return [];
    const current = stages.find((s) => s.code === detail.currentStage);
    if (!current) return [];
    return stages.filter((s) => s.sortOrder < current.sortOrder);
  })();

  const canResubmit =
    detail != null &&
    detail.currentStage === 'APPLY' &&
    (detail.stageStatus === 'PENDING' || detail.stageStatus === 'SENT_BACK') &&
    canApply;

  return (
    <Drawer
      anchor="right"
      open={applicationId != null}
      onClose={onClose}
      PaperProps={{ sx: { width: isPhone ? '100%' : 640, p: 2.5 } }}
      data-testid="application-detail-drawer"
    >
      <Stack spacing={2}>
        <Stack direction="row" justifyContent="space-between" alignItems="center">
          <Typography variant="h6" fontWeight={700}>
            {detail ? t('pipeline:drawer.title', { number: detail.applicationNumber }) : '...'}
          </Typography>
          <IconButton onClick={onClose} aria-label={t('pipeline:drawer.close')}>
            <CloseIcon />
          </IconButton>
        </Stack>

        {loading && <CircularProgress size={24} />}
        {error && <Alert severity="error">{error}</Alert>}
        {stageError && <Alert severity="error" data-testid="drawer-stage-error">{stageError}</Alert>}
        {conflict && (
          <Alert
            severity="warning"
            data-testid="drawer-conflict-alert"
            action={
              <Button color="inherit" size="small" onClick={loadAll} data-testid="drawer-reload-btn">
                {t('pipeline:drawer.reload')}
              </Button>
            }
          >
            {t('pipeline:drawer.staleConflict')}
          </Alert>
        )}

        {detail && (
          <>
            <Stack direction="row" spacing={1} flexWrap="wrap" useFlexGap alignItems="center">
              <Chip label={detail.currentStage} color="primary" size="small" />
              <Chip label={t(`pipeline:stageStatus.${detail.stageStatus}`)} size="small" />
              <Chip
                label={t(`pipeline:status.${detail.status}`)}
                color={detail.status === 'REJECTED' ? 'error' : detail.status === 'DISBURSED' ? 'success' : 'default'}
                size="small"
              />
            </Stack>

            <Stack direction="row" spacing={1} flexWrap="wrap" useFlexGap>
              {canResubmit && (
                <Button variant="outlined" size="small" onClick={() => onEditApply(detail)}>
                  {t('pipeline:drawer.editResubmit')}
                </Button>
              )}
              {showGenericCommands && (
                <>
                  <Button
                    variant="outlined"
                    color="warning"
                    size="small"
                    onClick={() => {
                      if (sendBackTargets.length > 0 && !sendBackTargets.some((s) => s.code === toStage)) {
                        setToStage(sendBackTargets[0].code);
                      }
                      setSendBackOpen(true);
                    }}
                  >
                    {t('pipeline:drawer.sendBack')}
                  </Button>
                  <Button
                    variant="outlined"
                    color="error"
                    size="small"
                    onClick={() => setRejectOpen(true)}
                  >
                    {t('pipeline:drawer.reject')}
                  </Button>
                </>
              )}
            </Stack>

            <Divider />

            <Box>
              <Typography variant="subtitle2" color="text.secondary">
                {t('pipeline:drawer.applicant')}
              </Typography>
              <Typography variant="body2" fontWeight={600}>
                {detail.customerName} · {detail.customerPhone} · {detail.customerAadhaar}
              </Typography>
              <Typography variant="body2" color="text.secondary">
                {t('pipeline:drawer.loanSummaryLine', {
                  branch: detail.branchName,
                  product: detail.productName,
                  amount: formatMoney(detail.requestedAmount),
                  tenure: detail.tenureMonths,
                  frequency: detail.repaymentFrequency,
                  date: formatDate(detail.appliedOn),
                })}
              </Typography>
            </Box>

            <Box>
              <Typography variant="subtitle2" color="text.secondary">
                {t('pipeline:drawer.guarantors')} ({detail.guarantors.length})
              </Typography>
              {detail.guarantors.map((g) => (
                <Typography key={g.id} variant="body2">
                  {t('pipeline:drawer.guarantorLine', {
                    seq: g.seqNo,
                    name: g.name,
                    relation: g.relationLabel,
                    phone: g.phone,
                  })}
                </Typography>
              ))}
            </Box>

            {(detail.applicantFiles.length > 0 || detail.files.length > 0) && (
              <Box>
                <Typography variant="subtitle2" color="text.secondary">
                  {t('pipeline:drawer.files')}
                </Typography>
                <Stack direction="row" spacing={1} flexWrap="wrap" useFlexGap sx={{ mt: 0.5 }}>
                  {[...detail.applicantFiles, ...detail.files]
                    .filter((f) => f.active)
                    .map((f) => (
                      <Chip
                        key={`${f.source}-${f.id}`}
                        size="small"
                        label={`${f.fileType}: ${f.fileName}`}
                        onClick={() =>
                          openPreview([
                            {
                              id: f.id,
                              fileName: f.fileName,
                              contentType: f.contentType,
                              getLink: () => pipelineApi.fileLink(detail.id, f.id, f.source),
                            },
                          ])
                        }
                      />
                    ))}
                </Stack>
              </Box>
            )}

            <Divider />

            {detail.currentStage === 'DOCUMENTS' && verification && (
              <DocumentsStageForm
                application={detail}
                summary={verification}
                onUpdated={handleStageUpdated}
                onConflict={() => setConflict(true)}
              />
            )}

            {detail.currentStage === 'TELE_VERIFICATION' && verification && (
              <TeleVerificationStageForm
                application={detail}
                summary={verification}
                onUpdated={handleStageUpdated}
                onConflict={() => setConflict(true)}
              />
            )}

            {detail.currentStage === 'FEE' && fee && (
              <FeeStageForm
                application={detail}
                fee={fee}
                backdateLimitDays={fee.backdateLimitDays}
                onUpdated={handleStageUpdated}
                onConflict={() => setConflict(true)}
              />
            )}

            {detail.currentStage === 'SHOP_VERIFICATION' && shop && (
              <ShopStageForm
                application={detail}
                shop={shop}
                onUpdated={handleStageUpdated}
                onConflict={() => setConflict(true)}
              />
            )}

            {(detail.currentStage === 'DISBURSEMENT' || detail.status === 'DISBURSED') && disbursement && (
              <DisbursementStageForm
                application={detail}
                disbursement={disbursement}
                feeStatus={fee?.status ?? null}
                onUpdated={handleStageUpdated}
                onConflict={() => setConflict(true)}
              />
            )}

            {canHistory && (
              <>
                <Divider />
                <Typography variant="subtitle1" fontWeight={600}>
                  {t('pipeline:drawer.history')}
                </Typography>
                <StageHistoryPanel events={history} loading={historyLoading} error={historyError} />
              </>
            )}
          </>
        )}
      </Stack>

      <Dialog open={sendBackOpen} onClose={() => setSendBackOpen(false)} maxWidth="xs" fullWidth>
        <DialogTitle>{t('pipeline:actions.sendBackTitle')}</DialogTitle>
        <DialogContent>
          <Stack spacing={1.5} sx={{ mt: 1 }}>
            <FormControl size="small" fullWidth>
              <InputLabel>{t('pipeline:actions.toStage')}</InputLabel>
              <Select
                label={t('pipeline:actions.toStage')}
                value={toStage}
                onChange={(e) => setToStage(e.target.value)}
              >
                {sendBackTargets.map((s) => (
                  <MenuItem key={s.code} value={s.code}>
                    {t(`pipeline:tabs.${s.code}`, { defaultValue: s.name })}
                  </MenuItem>
                ))}
              </Select>
            </FormControl>
            <TextField
              size="small"
              label={t('pipeline:actions.reason')}
              value={reason}
              onChange={(e) => setReason(e.target.value)}
              multiline
              minRows={2}
              required
            />
          </Stack>
        </DialogContent>
        <DialogActions>
          <Button onClick={() => setSendBackOpen(false)}>{t('common:cancel', { defaultValue: 'Cancel' })}</Button>
          <Button variant="contained" color="warning" disabled={acting || !reason.trim()} onClick={handleSendBack}>
            {t('pipeline:actions.confirmSendBack')}
          </Button>
        </DialogActions>
      </Dialog>

      <Dialog open={rejectOpen} onClose={() => setRejectOpen(false)} maxWidth="xs" fullWidth>
        <DialogTitle>{t('pipeline:actions.rejectTitle')}</DialogTitle>
        <DialogContent>
          <TextField
            sx={{ mt: 1 }}
            size="small"
            label={t('pipeline:actions.reason')}
            value={reason}
            onChange={(e) => setReason(e.target.value)}
            multiline
            minRows={2}
            fullWidth
            required
          />
        </DialogContent>
        <DialogActions>
          <Button onClick={() => setRejectOpen(false)}>{t('common:cancel', { defaultValue: 'Cancel' })}</Button>
          <Button variant="contained" color="error" disabled={acting || !reason.trim()} onClick={handleReject}>
            {t('pipeline:actions.confirmReject')}
          </Button>
        </DialogActions>
      </Dialog>
    </Drawer>
  );
}
