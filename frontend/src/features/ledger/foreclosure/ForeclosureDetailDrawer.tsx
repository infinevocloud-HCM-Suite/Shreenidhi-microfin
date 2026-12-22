import type { AxiosError } from 'axios';
import { useEffect, useState } from 'react';
import {
  Alert,
  Box,
  Button,
  Divider,
  Drawer,
  Grid,
  LinearProgress,
  Link,
  MenuItem,
  Stack,
  TextField,
  Typography,
} from '@mui/material';
import { useTranslation } from 'react-i18next';
import { Link as RouterLink, useNavigate } from 'react-router';
import { toApiError } from '../../../shared/api/client';
import { resolveErrorMessage } from '../../../shared/api/errorMessage';
import { formatDate, formatDateTime, formatMoney } from '../../../shared/format';
import { useCan } from '../../core/auth/useCan';
import type { LookupValueDto } from '../../core/settings/api';
import { receiptsApi } from '../receipts/receiptsApi';
import {
  foreclosureApi,
  type ForeclosurePreviewResponse,
  type ForeclosureResponse,
} from './foreclosureApi';
import { ForeclosureStatusChip } from './ForeclosureStatusChip';

interface Props {
  foreclosureId: number | null;
  onClose: () => void;
  onUpdated: (message: string) => void;
}

function createRequestId(): string {
  if (typeof crypto !== 'undefined' && typeof crypto.randomUUID === 'function') {
    return crypto.randomUUID();
  }
  return `fcl-${Date.now().toString(36)}-${Math.random().toString(36).slice(2, 10)}`;
}

export function ForeclosureDetailDrawer({ foreclosureId, onClose, onUpdated }: Props) {
  const { t } = useTranslation(['ledger', 'errors', 'common']);
  const navigate = useNavigate();
  const canOverrideRebate = useCan('foreclosure.rebate.override');
  const canRejectAction = useCan('foreclosure.approve');

  const [detail, setDetail] = useState<ForeclosureResponse | null>(null);
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);

  // Approve form state
  const [overrideInput, setOverrideInput] = useState('');
  const [overrideReason, setOverrideReason] = useState('');
  const [approveNote, setApproveNote] = useState('');

  // Reject form state
  const [rejectMode, setRejectMode] = useState(false);
  const [rejectNote, setRejectNote] = useState('');
  const [rejectInlineError, setRejectInlineError] = useState<string | null>(null);

  // Settle form state
  const [modes, setModes] = useState<LookupValueDto[]>([]);
  const [settleMode, setSettleMode] = useState('CASH');
  const [settleRef, setSettleRef] = useState('');
  const [settleRequestId, setSettleRequestId] = useState(() => createRequestId());

  useEffect(() => {
    if (foreclosureId === null) {
      setDetail(null);
      return;
    }
    let active = true;
    setLoading(true);
    setError(null);
    setRejectMode(false);
    setRejectNote('');
    setRejectInlineError(null);
    setOverrideInput('');
    setOverrideReason('');
    setApproveNote('');
    setSettleRef('');
    setSettleRequestId(createRequestId());

    foreclosureApi
      .detail(foreclosureId)
      .then((res) => {
        if (active) {
          setDetail(res);
        }
      })
      .catch((err) => {
        if (active) setError(resolveErrorMessage(toApiError(err), t));
      })
      .finally(() => {
        if (active) setLoading(false);
      });
    return () => {
      active = false;
    };
  }, [foreclosureId, t]);

  useEffect(() => {
    if (!detail?.canSettle) return;
    let active = true;
    receiptsApi
      .listPaymentModes()
      .then((vals) => {
        if (active) {
          const activeModes = vals.filter((v) => v.active);
          setModes(activeModes);
          if (activeModes.length > 0 && !activeModes.some((m) => m.code === settleMode)) {
            setSettleMode(activeModes[0].code);
          }
        }
      })
      .catch(() => {
        if (active) setModes([]);
      });
    return () => {
      active = false;
    };
  }, [detail?.canSettle, settleMode]);

  const effectivePreview = detail?.currentFigures;
  const activeCap = effectivePreview?.rebateCap ?? detail?.rebateComputed ?? 0;
  const activeTotal = effectivePreview?.totalOutstanding ?? detail?.totalOutstanding ?? 0;

  const trimmedOverride = overrideInput.trim();
  const hasOverride = trimmedOverride !== '';
  const parsedOverride = hasOverride ? Number(trimmedOverride) : null;
  // Subtract in whole paise so the expectedSettlement sent matches the server's BigDecimal figure.
  const toPaise = (value: number) => Math.round(value * 100);
  const previewSettlementAfterOverride =
    hasOverride && parsedOverride !== null && Number.isFinite(parsedOverride)
      ? Math.max(0, toPaise(activeTotal) - toPaise(parsedOverride)) / 100
      : (effectivePreview?.settlementAmount ?? detail?.settlementAmount ?? 0);

  async function handleApprove() {
    if (!detail || busy) return;
    if (hasOverride) {
      if (parsedOverride === null || !Number.isFinite(parsedOverride) || parsedOverride < 0 || parsedOverride > activeCap) {
        setError(t('ledger:foreclosure.overrideRangeError', { max: formatMoney(activeCap, { paise: 'always' }) }));
        return;
      }
      if (overrideReason.trim().length < 10 || overrideReason.trim().length > 500) {
        setError(t('ledger:foreclosure.overrideReasonLengthError'));
        return;
      }
    }
    setBusy(true);
    setError(null);
    try {
      await foreclosureApi.approve(detail.id, {
        expectedSettlement: previewSettlementAfterOverride.toFixed(2),
        rebateAmount: hasOverride && parsedOverride !== null ? parsedOverride.toFixed(2) : null,
        overrideReason: hasOverride ? overrideReason.trim() : undefined,
        note: approveNote.trim() || undefined,
      });
      onUpdated(t('ledger:foreclosure.approvedToast'));
    } catch (err) {
      const apiErr = toApiError(err);
      const axiosErr = err as AxiosError<{ current?: ForeclosurePreviewResponse }>;
      if (apiErr.code === 'FORECLOSURE_AMOUNT_CHANGED' && axiosErr.response?.data?.current) {
        setDetail((prev) => (prev ? { ...prev, currentFigures: axiosErr.response!.data.current! } : prev));
        setError(t('ledger:foreclosure.amountChangedRefreshed'));
      } else {
        setError(resolveErrorMessage(apiErr, t));
      }
    } finally {
      setBusy(false);
    }
  }

  async function handleReject() {
    if (!detail || busy) return;
    const trimmed = rejectNote.trim();
    if (trimmed.length < 10 || trimmed.length > 500) {
      setRejectInlineError(t('ledger:foreclosure.decisionNoteLengthError'));
      return;
    }
    setRejectInlineError(null);
    setBusy(true);
    setError(null);
    try {
      await foreclosureApi.reject(detail.id, trimmed);
      onUpdated(t('ledger:foreclosure.rejectedToast'));
    } catch (err) {
      setError(resolveErrorMessage(toApiError(err), t));
    } finally {
      setBusy(false);
    }
  }

  async function handleWithdraw() {
    if (!detail || busy) return;
    setBusy(true);
    setError(null);
    try {
      await foreclosureApi.withdraw(detail.id);
      onUpdated(t('ledger:foreclosure.withdrawnToast'));
    } catch (err) {
      setError(resolveErrorMessage(toApiError(err), t));
    } finally {
      setBusy(false);
    }
  }

  async function handleSettle() {
    if (!detail || busy) return;
    if (settleMode !== 'CASH' && !settleRef.trim()) {
      setError(t('errors:REFERENCE_REQUIRED'));
      return;
    }
    setBusy(true);
    setError(null);
    try {
      const res = await foreclosureApi.settle(detail.id, {
        requestId: settleRequestId,
        amount: detail.settlementAmount.toFixed(2),
        mode: settleMode,
        reference: settleRef.trim() || null,
      });
      onClose();
      navigate(`/app/receipts/${res.receipt.id}`);
    } catch (err) {
      setError(resolveErrorMessage(toApiError(err), t));
    } finally {
      setBusy(false);
    }
  }

  const showReject =
    detail !== null &&
    (detail.canApprove || (detail.status === 'APPROVED' && canRejectAction));

  return (
    <Drawer
      anchor="right"
      open={foreclosureId !== null}
      onClose={onClose}
      PaperProps={{ sx: { width: { xs: '100%', sm: 480 }, p: 3 } }}
    >
      <Stack spacing={2} data-testid="foreclosure-detail-drawer">
        <Typography variant="h6" fontWeight={700}>
          {t('ledger:foreclosure.detailTitle')}
        </Typography>
        {loading && <LinearProgress />}
        {error && <Alert severity="error">{error}</Alert>}

        {detail && (
          <>
            <Stack direction="row" justifyContent="space-between" alignItems="center">
              <Box>
                <Typography variant="subtitle1" fontWeight={700}>
                  {detail.loanNumber}
                </Typography>
                <Typography variant="body2" color="text.secondary">
                  {[detail.borrowerName, detail.branchName, detail.productName].filter(Boolean).join(' · ')}
                </Typography>
              </Box>
              <ForeclosureStatusChip status={detail.status} expired={detail.expired} />
            </Stack>

            <Box sx={{ bgcolor: 'action.hover', p: 1.5, borderRadius: 1 }}>
              <Typography variant="caption" color="text.secondary">
                {t('ledger:foreclosure.snapshotTitle', { date: formatDate(detail.quoteDate) })}
              </Typography>
              <Grid container spacing={1} mt={0.5}>
                <Grid size={{ xs: 6 }}>
                  <KV label={t('ledger:foreclosure.fields.principal')} value={formatMoney(detail.principalOutstanding, { paise: 'always' })} />
                  <KV label={t('ledger:foreclosure.fields.interestUnpaid')} value={formatMoney(detail.interestUnpaid, { paise: 'always' })} />
                  <KV label={t('ledger:foreclosure.fields.penalty')} value={formatMoney(detail.penaltyOutstanding, { paise: 'always' })} />
                </Grid>
                <Grid size={{ xs: 6 }}>
                  <KV label={t('ledger:foreclosure.fields.fee')} value={formatMoney(detail.feeOutstanding, { paise: 'always' })} />
                  <KV label={t('ledger:foreclosure.fields.rebate')} value={formatMoney(detail.rebateAmount, { paise: 'always' })} testId="drawer-rebate-amount" />
                  <KV label={t('ledger:foreclosure.fields.settlementAmount')} value={formatMoney(detail.settlementAmount, { paise: 'always' })} bold />
                </Grid>
              </Grid>
            </Box>

            {detail.currentFigures && (
              <Box sx={{ border: 1, borderColor: 'divider', p: 1.5, borderRadius: 1 }}>
                <Typography variant="caption" color="text.secondary">
                  {t('ledger:foreclosure.todayFiguresTitle', { date: formatDate(detail.currentFigures.quoteDate) })}
                </Typography>
                <Stack direction="row" justifyContent="space-between" mt={0.5}>
                  <Typography variant="body2">{t('ledger:foreclosure.fields.rebateCap')}</Typography>
                  <Typography variant="body2">{formatMoney(detail.currentFigures.rebateCap, { paise: 'always' })}</Typography>
                </Stack>
                <Stack direction="row" justifyContent="space-between">
                  <Typography variant="body2" fontWeight={600}>{t('ledger:foreclosure.fields.settlementAmount')}</Typography>
                  <Typography variant="body2" fontWeight={600}>
                    {formatMoney(detail.currentFigures.settlementAmount, { paise: 'always' })}
                  </Typography>
                </Stack>
              </Box>
            )}

            <Divider />

            <Stack spacing={0.5}>
              <Typography variant="caption" color="text.secondary">
                {t('ledger:foreclosure.trailRequested', {
                  by: detail.requestedByName || `#${detail.requestedBy}`,
                  at: formatDateTime(detail.requestedAt),
                })}
              </Typography>
              {detail.requestRemarks && (
                <Typography variant="body2">{detail.requestRemarks}</Typography>
              )}
              {detail.decidedBy && (
                <Typography variant="caption" color="text.secondary">
                  {t('ledger:foreclosure.trailDecided', {
                    by: detail.decidedByName || `#${detail.decidedBy}`,
                    at: detail.decidedAt ? formatDateTime(detail.decidedAt) : '',
                  })}
                </Typography>
              )}
              {detail.overrideReason && (
                <Typography variant="body2" color="text.secondary">
                  {t('ledger:foreclosure.overrideNoteLine', { reason: detail.overrideReason })}
                </Typography>
              )}
              {detail.decisionNote && (
                <Typography variant="body2">{detail.decisionNote}</Typography>
              )}
              {detail.settledBy && (
                <Typography variant="caption" color="text.secondary">
                  {t('ledger:foreclosure.trailSettled', {
                    by: detail.settledByName || `#${detail.settledBy}`,
                    at: detail.settledAt ? formatDateTime(detail.settledAt) : '',
                  })}
                </Typography>
              )}
              {detail.receiptId && (
                <Link component={RouterLink} to={`/app/receipts/${detail.receiptId}`}>
                  {t('ledger:foreclosure.viewReceipt', { number: detail.receiptNumber ?? `#${detail.receiptId}` })}
                </Link>
              )}
            </Stack>

            {detail.canApprove && !rejectMode && (
              <>
                <Divider />
                <Stack spacing={1.5}>
                  <Typography variant="subtitle2" fontWeight={600}>
                    {t('ledger:foreclosure.approveSection')}
                  </Typography>
                  {canOverrideRebate && (
                    <>
                      <TextField
                        size="small"
                        label={t('ledger:foreclosure.overrideRebateLabel', {
                          max: formatMoney(activeCap, { paise: 'always' }),
                        })}
                        value={overrideInput}
                        onChange={(e) => setOverrideInput(e.target.value)}
                        disabled={activeCap <= 0 || busy}
                        helperText={t('ledger:foreclosure.overrideHint')}
                        inputProps={{ 'data-testid': 'override-rebate-input' }}
                      />
                      {hasOverride && (
                        <TextField
                          size="small"
                          label={t('ledger:foreclosure.overrideReasonLabel')}
                          value={overrideReason}
                          onChange={(e) => setOverrideReason(e.target.value)}
                          disabled={busy}
                          inputProps={{ maxLength: 500, 'data-testid': 'override-reason-input' }}
                        />
                      )}
                    </>
                  )}
                  <TextField
                    size="small"
                    label={t('ledger:foreclosure.approveNoteLabel')}
                    value={approveNote}
                    onChange={(e) => setApproveNote(e.target.value)}
                    disabled={busy}
                    inputProps={{ maxLength: 500 }}
                  />
                  <Stack direction="row" spacing={1}>
                    <Button
                      variant="contained"
                      onClick={() => void handleApprove()}
                      disabled={busy}
                      data-testid="foreclosure-approve-button"
                    >
                      {t('ledger:foreclosure.approve')}
                    </Button>
                    {showReject && (
                      <Button
                        variant="outlined"
                        color="error"
                        onClick={() => setRejectMode(true)}
                        disabled={busy}
                        data-testid="foreclosure-open-reject"
                      >
                        {t('ledger:foreclosure.reject')}
                      </Button>
                    )}
                  </Stack>
                </Stack>
              </>
            )}

            {showReject && (rejectMode || !detail.canApprove) && (
              <>
                <Divider />
                <Stack spacing={1.5}>
                  <Typography variant="subtitle2" fontWeight={600}>
                    {t('ledger:foreclosure.rejectSection')}
                  </Typography>
                  <TextField
                    size="small"
                    label={t('ledger:foreclosure.rejectNoteLabel')}
                    value={rejectNote}
                    onChange={(e) => {
                      setRejectNote(e.target.value);
                      setRejectInlineError(null);
                    }}
                    error={Boolean(rejectInlineError)}
                    helperText={rejectInlineError ?? undefined}
                    disabled={busy}
                    multiline
                    minRows={2}
                    inputProps={{ maxLength: 500, 'data-testid': 'foreclosure-reject-note' }}
                  />
                  <Stack direction="row" spacing={1}>
                    <Button
                      variant="contained"
                      color="error"
                      onClick={() => void handleReject()}
                      disabled={busy}
                      data-testid="foreclosure-confirm-reject"
                    >
                      {t('ledger:foreclosure.confirmReject')}
                    </Button>
                    {rejectMode && (
                      <Button onClick={() => setRejectMode(false)} disabled={busy}>
                        {t('common:cancel')}
                      </Button>
                    )}
                  </Stack>
                </Stack>
              </>
            )}

            {detail.canWithdraw && (
              <>
                <Divider />
                <Button
                  variant="outlined"
                  color="warning"
                  onClick={() => void handleWithdraw()}
                  disabled={busy}
                  data-testid="foreclosure-withdraw-button"
                >
                  {t('ledger:foreclosure.withdraw')}
                </Button>
              </>
            )}

            {detail.canSettle && (
              <>
                <Divider />
                <Stack spacing={1.5}>
                  <Typography variant="subtitle2" fontWeight={600}>
                    {t('ledger:foreclosure.settleSection')}
                  </Typography>
                  <TextField
                    size="small"
                    label={t('ledger:foreclosure.fields.settlementAmount')}
                    value={detail.settlementAmount.toFixed(2)}
                    InputProps={{ readOnly: true }}
                  />
                  <TextField
                    select
                    size="small"
                    label={t('ledger:receipt.mode')}
                    value={settleMode}
                    onChange={(e) => setSettleMode(e.target.value)}
                    disabled={busy}
                  >
                    {(modes.length > 0
                      ? modes
                      : [
                          { code: 'CASH', label: 'Cash' },
                          { code: 'UPI', label: 'UPI' },
                          { code: 'BANK_TRANSFER', label: 'Bank transfer' },
                          { code: 'CHEQUE', label: 'Cheque' },
                        ]
                    ).map((m) => (
                      <MenuItem key={m.code} value={m.code}>
                        {m.label}
                      </MenuItem>
                    ))}
                  </TextField>
                  {settleMode !== 'CASH' && (
                    <TextField
                      size="small"
                      label={t('ledger:foreclosure.referenceLabel')}
                      value={settleRef}
                      onChange={(e) => setSettleRef(e.target.value)}
                      disabled={busy}
                      inputProps={{ maxLength: 50 }}
                    />
                  )}
                  <Button
                    variant="contained"
                    color="success"
                    onClick={() => void handleSettle()}
                    disabled={busy}
                    data-testid="foreclosure-settle-button"
                  >
                    {t('ledger:foreclosure.recordSettlement')}
                  </Button>
                </Stack>
              </>
            )}
          </>
        )}
      </Stack>
    </Drawer>
  );
}

function KV({
  label,
  value,
  bold = false,
  testId,
}: {
  label: string;
  value: string;
  bold?: boolean;
  testId?: string;
}) {
  return (
    <Box mb={0.75}>
      <Typography variant="caption" color="text.secondary" display="block">
        {label}
      </Typography>
      <Typography variant="body2" fontWeight={bold ? 700 : 500} data-testid={testId}>
        {value}
      </Typography>
    </Box>
  );
}
