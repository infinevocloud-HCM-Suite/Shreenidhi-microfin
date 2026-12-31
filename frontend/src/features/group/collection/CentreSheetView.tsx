import { useCallback, useContext, useEffect, useMemo, useRef, useState } from 'react';
import ArrowBackIcon from '@mui/icons-material/ArrowBack';
import {
  Alert,
  Box,
  Button,
  Card,
  CardContent,
  Chip,
  Divider,
  Grid,
  LinearProgress,
  MenuItem,
  Paper,
  Stack,
  Switch,
  Table,
  TableBody,
  TableCell,
  TableContainer,
  TableHead,
  TableRow,
  TextField,
  ToggleButton,
  ToggleButtonGroup,
  Typography,
  useMediaQuery,
  useTheme,
} from '@mui/material';
import { alpha } from '@mui/material/styles';
import { useTranslation } from 'react-i18next';
import { useSelector } from 'react-redux';
import { Link as RouterLink } from 'react-router';
import type { RootState } from '../../../app/store';
import { toApiError } from '../../../shared/api/client';
import { resolveErrorMessage } from '../../../shared/api/errorMessage';
import { NotifyContext } from '../../../shared/feedback/feedbackContext';
import { dayjs, formatMoney, toApiDate } from '../../../shared/format';
import { useCan } from '../../core/auth/useCan';
import { statusChipColor } from '../../ledger/accounts/loanAccountsApi';
import { LoanStatusChip } from '../../ledger/status/LoanStatusChip';
import {
  centreCollectionApi,
  type CentreCollectionLoanRow,
  type CentreCollectionSheetResponse,
  type CentreCollectionSubmitResponse,
} from './centreCollectionApi';
import {
  analyzeBatchSelection,
  buildSubmitPayloadItems,
  isAcceptableDraftInput,
  isOpenLoanStatus,
  toDecimalText,
  type RequestIdEntry,
  type RowCollectionDraft,
} from './centreCollectionUtils';

interface CentreSheetViewProps {
  centreId: number;
  onBack: () => void;
}

export function CentreSheetView({ centreId, onBack }: CentreSheetViewProps) {
  const { t } = useTranslation(['centreCollection', 'collection', 'errors']);
  const theme = useTheme();
  const isPhone = useMediaQuery(theme.breakpoints.down('md'));
  const notify = useContext(NotifyContext);
  const authUser = useSelector((state: RootState) => state.auth.user);

  const canRecord = useCan('collection.record');
  const canEmiOnly = useCan('collection.emi_only');
  const canBackdate = useCan('collection.backdate');
  const canRecordForOther = useCan('collection.record_for_other');

  const todayStr = useMemo(() => toApiDate(dayjs()) ?? '', []);

  const [sheet, setSheet] = useState<CentreCollectionSheetResponse | null>(null);
  const [loading, setLoading] = useState(true);
  const [loadError, setLoadError] = useState<string | null>(null);

  const [defaultMode, setDefaultMode] = useState('CASH');
  const [receiptDate, setReceiptDate] = useState(todayStr);
  const [reason, setReason] = useState('');
  const [collectedBy, setCollectedBy] = useState<number | ''>(authUser?.id ?? '');
  const [drafts, setDrafts] = useState<Record<number, RowCollectionDraft>>({});

  const requestIdsRef = useRef<Record<number, RequestIdEntry>>({});
  const [submitting, setSubmitting] = useState(false);
  const [submitError, setSubmitError] = useState<string | null>(null);
  const [errorLoanId, setErrorLoanId] = useState<number | null>(null);
  const [submitResult, setSubmitResult] = useState<CentreCollectionSubmitResponse | null>(null);

  const initDrafts = useCallback((rows: CentreCollectionLoanRow[], mode: string) => {
    const next: Record<number, RowCollectionDraft> = {};
    for (const r of rows) {
      next[r.loanId] = { amountText: '', mode, reference: '', emiOnly: false };
    }
    setDrafts(next);
  }, []);

  const fetchSheet = useCallback(() => {
    let active = true;
    setLoading(true);
    setLoadError(null);
    centreCollectionApi
      .getSheet(centreId)
      .then((res) => {
        if (!active) return;
        setSheet(res);
        const firstMode = res.paymentModes[0]?.code ?? 'CASH';
        setDefaultMode((prev) =>
          res.paymentModes.some((m) => m.code === prev) ? prev : firstMode,
        );
        initDrafts(res.rows, res.paymentModes.some((m) => m.code === defaultMode) ? defaultMode : firstMode);
        requestIdsRef.current = {};
        setLoading(false);
      })
      .catch((err) => {
        if (!active) return;
        setLoadError(resolveErrorMessage(toApiError(err), t));
        setLoading(false);
      });
    return () => {
      active = false;
    };
  }, [centreId, initDrafts, defaultMode, t]);

  useEffect(() => fetchSheet(), [centreId]); // eslint-disable-line react-hooks/exhaustive-deps

  const modeOptions = useMemo(() => {
    if (sheet && sheet.paymentModes.length > 0) {
      return sheet.paymentModes;
    }
    return [{ id: 0, code: 'CASH', label: 'Cash', sortOrder: 1, active: true }];
  }, [sheet]);

  const collectorOptions = useMemo(() => {
    const map = new Map<number, string>();
    if (authUser) {
      map.set(authUser.id, t('centreCollection:batch.selfCollector', { name: authUser.displayName }));
    }
    if (sheet) {
      for (const c of sheet.collectors) {
        if (!map.has(c.id)) {
          map.set(c.id, c.displayName);
        }
      }
    }
    return [...map.entries()].map(([id, label]) => ({ id, label }));
  }, [authUser, sheet, t]);

  const isBackdated = Boolean(canBackdate && receiptDate && (sheet?.date ?? todayStr) && receiptDate < (sheet?.date ?? todayStr));

  const batchSummary = useMemo(
    () => (sheet ? analyzeBatchSelection(sheet.rows, drafts, defaultMode) : {
      selectedCount: 0,
      totalAmount: 0,
      invalidAmountLoanIds: [],
      exceedsMaxLoanIds: [],
      missingRefLoanIds: [],
    }),
    [sheet, drafts, defaultMode],
  );

  const updateRowDraft = (loanId: number, patch: Partial<RowCollectionDraft>) => {
    setErrorLoanId((prev) => (prev === loanId ? null : prev));
    setSubmitError(null);
    setDrafts((prev) => {
      const curr = prev[loanId] ?? { amountText: '', mode: defaultMode, reference: '', emiOnly: false };
      return { ...prev, [loanId]: { ...curr, ...patch } };
    });
  };

  const handleFillTodayDue = () => {
    if (!sheet) return;
    setSubmitError(null);
    setErrorLoanId(null);
    setDrafts((prev) => {
      const next = { ...prev };
      for (const row of sheet.rows) {
        if (!isOpenLoanStatus(row.loanStatus)) continue;
        const curr = next[row.loanId] ?? { amountText: '', mode: defaultMode, reference: '', emiOnly: false };
        next[row.loanId] = {
          ...curr,
          amountText: row.totalDue > 0 ? toDecimalText(row.totalDue) : '',
        };
      }
      return next;
    });
  };

  const handleClearAll = () => {
    if (!sheet) return;
    setSubmitError(null);
    setErrorLoanId(null);
    initDrafts(sheet.rows, defaultMode);
  };

  const handleApplyModeAll = () => {
    if (!sheet) return;
    setSubmitError(null);
    setDrafts((prev) => {
      const next = { ...prev };
      for (const row of sheet.rows) {
        const curr = next[row.loanId] ?? { amountText: '', mode: defaultMode, reference: '', emiOnly: false };
        next[row.loanId] = {
          ...curr,
          mode: defaultMode,
          reference: defaultMode === 'CASH' ? '' : curr.reference,
        };
      }
      return next;
    });
  };

  const handleSubmit = async () => {
    if (!sheet || !canRecord) return;
    setSubmitError(null);
    setErrorLoanId(null);

    if (batchSummary.invalidAmountLoanIds.length > 0) {
      setErrorLoanId(batchSummary.invalidAmountLoanIds[0]);
      setSubmitError(t('centreCollection:validation.invalidAmount'));
      return;
    }
    if (batchSummary.exceedsMaxLoanIds.length > 0) {
      const badId = batchSummary.exceedsMaxLoanIds[0];
      const badRow = sheet.rows.find((r) => r.loanId === badId);
      setErrorLoanId(badId);
      setSubmitError(t('centreCollection:validation.exceedsMax', {
        max: formatMoney(badRow?.maxCollectible ?? 0),
      }));
      return;
    }
    if (batchSummary.missingRefLoanIds.length > 0) {
      setErrorLoanId(batchSummary.missingRefLoanIds[0]);
      setSubmitError(t('centreCollection:validation.referenceRequired'));
      return;
    }

    const trimmedReason = reason.trim();
    if (isBackdated && (trimmedReason.length < 5 || trimmedReason.length > 200)) {
      setSubmitError(t('centreCollection:validation.reasonRequired'));
      return;
    }

    const effectiveDate = isBackdated && receiptDate ? receiptDate : null;
    const effectiveCollector =
      canRecordForOther && collectedBy !== '' && Number(collectedBy) !== authUser?.id
        ? Number(collectedBy)
        : null;

    const { items, nextRequestIds } = buildSubmitPayloadItems(
      sheet.rows,
      drafts,
      defaultMode,
      {
        emiOnlyAllowed: canEmiOnly,
        receiptDate: effectiveDate,
        reason: isBackdated ? trimmedReason : null,
        collectedBy: effectiveCollector,
      },
      requestIdsRef.current,
    );
    requestIdsRef.current = nextRequestIds;

    if (items.length === 0) {
      setSubmitError(t('centreCollection:batch.noneSelected'));
      return;
    }

    setSubmitting(true);
    try {
      const result = await centreCollectionApi.submitCollection(sheet.centreId, {
        receiptDate: effectiveDate,
        reason: isBackdated ? trimmedReason : null,
        collectedBy: effectiveCollector,
        items,
      });
      requestIdsRef.current = {};
      setSubmitResult(result);
      notify?.success(
        t(result.replayed ? 'centreCollection:result.replayedTitle' : 'centreCollection:result.title', {
          count: result.collectedCount,
          amount: formatMoney(result.totalCollectedAmount),
        }),
      );
      fetchSheet();
    } catch (err) {
      const apiErr = toApiError(err);
      const rawLoanId = apiErr.properties?.loanId;
      const loanIdNum = typeof rawLoanId === 'number' ? rawLoanId : Number(rawLoanId);
      const failingLoanId = Number.isFinite(loanIdNum) && loanIdNum > 0 ? loanIdNum : null;
      const failingLoanNumber = typeof apiErr.properties?.loanNumber === 'string'
        ? apiErr.properties.loanNumber
        : null;
      const resolved = apiErr.code === 'CASH_LIMIT_EXCEEDED'
        ? resolveErrorMessage(apiErr, t)
        : apiErr.detail || resolveErrorMessage(apiErr, t);
      if (failingLoanId !== null) {
        setErrorLoanId(failingLoanId);
        setSubmitError(failingLoanNumber
          ? t('centreCollection:validation.rowHighlight', {
              loanNumber: failingLoanNumber,
              message: resolved,
            })
          : resolved);
      } else {
        setSubmitError(resolved);
      }
    } finally {
      setSubmitting(false);
    }
  };

  if (loading && !sheet) {
    return (
      <Stack spacing={2}>
        <Button startIcon={<ArrowBackIcon />} onClick={onBack} sx={{ alignSelf: 'flex-start' }}>
          {t('centreCollection:actions.backToCentres')}
        </Button>
        <LinearProgress />
      </Stack>
    );
  }

  if (loadError && !sheet) {
    return (
      <Stack spacing={2}>
        <Button startIcon={<ArrowBackIcon />} onClick={onBack} sx={{ alignSelf: 'flex-start' }}>
          {t('centreCollection:actions.backToCentres')}
        </Button>
        <Alert
          severity="error"
          action={
            <Button color="inherit" size="small" onClick={fetchSheet}>
              {t('centreCollection:actions.retry')}
            </Button>
          }
        >
          {loadError}
        </Alert>
      </Stack>
    );
  }

  if (!sheet) return null;

  const summaryItems = [
    { key: 'todayEmiDue', label: t('centreCollection:summary.todayEmiDue'), value: formatMoney(sheet.todayEmiDue) },
    { key: 'overdueEarlierDue', label: t('centreCollection:summary.overdueEarlierDue'), value: formatMoney(sheet.overdueEarlierDue) },
    { key: 'penaltyDue', label: t('centreCollection:summary.penaltyDue'), value: formatMoney(sheet.penaltyDue) },
    { key: 'totalDue', label: t('centreCollection:summary.totalDue'), value: formatMoney(sheet.totalDue), primary: true },
    { key: 'collectedToday', label: t('centreCollection:summary.collectedToday'), value: formatMoney(sheet.collectedToday) },
    { key: 'cashByMeToday', label: t('centreCollection:summary.cashByMeToday'), value: formatMoney(sheet.cashCollectedByMeToday) },
  ];

  return (
    <Stack spacing={2.5} data-testid="centre-sheet-view">
      <Stack direction={{ xs: 'column', sm: 'row' }} justifyContent="space-between" alignItems={{ sm: 'center' }} spacing={1.5}>
        <Box>
          <Button
            startIcon={<ArrowBackIcon />}
            onClick={onBack}
            data-testid="back-to-centres-btn"
            sx={{ mb: 0.5, minHeight: 44 }}
          >
            {t('centreCollection:actions.backToCentres')}
          </Button>
          <Typography variant="h6" fontWeight={700} data-testid="centre-sheet-heading">
            {`${sheet.centreNumber} — ${sheet.centreName}`}
          </Typography>
          <Typography variant="body2" color="text.secondary">
            {[
              sheet.branchName,
              t(`centreCollection:days.${sheet.meetingDay}`),
              sheet.meetingTime?.slice(0, 5),
              sheet.meetingPlace,
              sheet.currentAgentName,
            ].filter(Boolean).join(' · ')}
          </Typography>
        </Box>
        <Chip
          color={sheet.loansPendingCount > 0 ? 'warning' : 'success'}
          label={t('centreCollection:summary.loansPendingCount', {
            pending: sheet.loansPendingCount,
            due: sheet.loansDueCount,
          })}
          data-testid="centre-pending-chip"
        />
      </Stack>

      {isPhone ? (
        <Card variant="outlined" data-testid="centre-sheet-summary">
          <Stack direction="row" spacing={2} sx={{ overflowX: 'auto', px: 1.5, py: 1 }}>
            {summaryItems.map((item) => (
              <Box key={item.key} sx={{ flex: '0 0 auto', minWidth: 96 }}>
                <Typography variant="caption" color="text.secondary" display="block" noWrap>
                  {item.label}
                </Typography>
                <Typography
                  variant="body2"
                  fontWeight={700}
                  color={item.primary ? 'primary' : undefined}
                  noWrap
                  data-testid={`centre-summary-${item.key}`}
                >
                  {item.value}
                </Typography>
              </Box>
            ))}
          </Stack>
        </Card>
      ) : (
        <Grid container spacing={1.5} data-testid="centre-sheet-summary">
          {summaryItems.map((item) => (
            <Grid key={item.key} size={{ xs: 6, sm: 4, md: 2 }}>
              <Card variant="outlined">
                <CardContent sx={{ py: 1.25, '&:last-child': { pb: 1.25 } }}>
                  <Typography variant="caption" color="text.secondary" noWrap display="block">
                    {item.label}
                  </Typography>
                  <Typography
                    variant="subtitle1"
                    fontWeight={700}
                    color={item.primary ? 'primary' : undefined}
                    data-testid={`centre-summary-${item.key}`}
                  >
                    {item.value}
                  </Typography>
                </CardContent>
              </Card>
            </Grid>
          ))}
        </Grid>
      )}

      {submitResult ? (
        <Alert
          severity="success"
          data-testid="centre-submit-result"
          onClose={() => setSubmitResult(null)}
        >
          <Stack spacing={1}>
            <Typography variant="subtitle2" fontWeight={700}>
              {t(submitResult.replayed ? 'centreCollection:result.replayedTitle' : 'centreCollection:result.title', {
                count: submitResult.collectedCount,
                amount: formatMoney(submitResult.totalCollectedAmount),
              })}
            </Typography>
            <Stack direction="row" spacing={1} flexWrap="wrap" useFlexGap>
              {submitResult.receipts.map((rcp) => (
                <Button
                  key={rcp.id}
                  component={RouterLink}
                  to={`/app/receipts/${rcp.id}`}
                  size="small"
                  variant="outlined"
                  data-testid={`posted-receipt-link-${rcp.receiptNumber}`}
                >
                  {`${rcp.receiptNumber} (${formatMoney(rcp.amount)})`}
                </Button>
              ))}
            </Stack>
          </Stack>
        </Alert>
      ) : null}

      {!canRecord ? (
        <Alert severity="info" data-testid="centre-view-only-notice">
          {t('centreCollection:batch.viewOnlyNotice')}
        </Alert>
      ) : (
        <Paper variant="outlined" sx={{ p: 2 }} data-testid="centre-batch-controls">
          <Stack spacing={2}>
            <Stack direction={{ xs: 'column', md: 'row' }} spacing={2} alignItems={{ md: 'center' }} justifyContent="space-between">
              <Stack direction={{ xs: 'column', sm: 'row' }} spacing={1.5} alignItems={{ sm: 'center' }} flexWrap="wrap" useFlexGap>
                <Box>
                  <Typography variant="caption" color="text.secondary" display="block" gutterBottom>
                    {t('centreCollection:batch.defaultMode')}
                  </Typography>
                  <ToggleButtonGroup
                    exclusive
                    size="small"
                    value={defaultMode}
                    onChange={(_, next) => {
                      if (next) setDefaultMode(next);
                    }}
                  >
                    {modeOptions.map((m) => (
                      <ToggleButton key={m.code} value={m.code} data-testid={`batch-mode-${m.code}`}>
                        {m.label}
                      </ToggleButton>
                    ))}
                  </ToggleButtonGroup>
                </Box>
                <Button
                  size="small"
                  variant="outlined"
                  onClick={handleApplyModeAll}
                  data-testid="apply-mode-all-btn"
                  sx={{ minHeight: 40 }}
                >
                  {t('centreCollection:actions.applyModeAll')}
                </Button>
              </Stack>

              <Stack direction="row" spacing={1} flexWrap="wrap" useFlexGap>
                <Button
                  variant="outlined"
                  onClick={handleFillTodayDue}
                  data-testid="fill-today-due-btn"
                  sx={{ minHeight: 44 }}
                >
                  {t('centreCollection:actions.fillTodayDue')}
                </Button>
                <Button
                  variant="text"
                  onClick={handleClearAll}
                  data-testid="clear-all-btn"
                  sx={{ minHeight: 44 }}
                >
                  {t('centreCollection:actions.clearAll')}
                </Button>
              </Stack>
            </Stack>

            {canBackdate || (canRecordForOther && sheet.collectors.length > 0) ? (
              <Stack direction={{ xs: 'column', sm: 'row' }} spacing={2}>
                {canBackdate ? (
                  <>
                    <TextField
                      size="small"
                      type="date"
                      label={t('centreCollection:batch.receiptDate')}
                      value={receiptDate}
                      onChange={(e) => setReceiptDate(e.target.value)}
                      slotProps={{ inputLabel: { shrink: true } }}
                      inputProps={{ max: sheet.date || todayStr, 'data-testid': 'batch-receipt-date' }}
                    />
                    {isBackdated ? (
                      <TextField
                        size="small"
                        required
                        label={t('centreCollection:batch.reason')}
                        helperText={t('centreCollection:batch.reasonHint')}
                        value={reason}
                        onChange={(e) => setReason(e.target.value)}
                        sx={{ minWidth: { xs: '100%', sm: 260 } }}
                        inputProps={{ minLength: 5, maxLength: 200, 'data-testid': 'batch-backdate-reason' }}
                      />
                    ) : null}
                  </>
                ) : null}

                {canRecordForOther && sheet.collectors.length > 0 ? (
                  <TextField
                    select
                    size="small"
                    label={t('centreCollection:batch.collectedBy')}
                    value={collectedBy}
                    onChange={(e) => setCollectedBy(e.target.value === '' ? '' : Number(e.target.value))}
                    sx={{ minWidth: { xs: '100%', sm: 220 } }}
                    data-testid="batch-collected-by"
                  >
                    {collectorOptions.map((c) => (
                      <MenuItem key={c.id} value={c.id}>
                        {c.label}
                      </MenuItem>
                    ))}
                  </TextField>
                ) : null}
              </Stack>
            ) : null}
          </Stack>
        </Paper>
      )}

      {submitError ? (
        <Alert severity="error" data-testid="centre-submit-error">
          {submitError}
        </Alert>
      ) : null}

      {sheet.rows.length === 0 ? (
        <Alert severity="info" data-testid="centre-no-loans">
          {t('centreCollection:sheet.noOpenLoans')}
        </Alert>
      ) : isPhone ? (
        <Stack spacing={1.5} data-testid="centre-sheet-card-list">
          {sheet.rows.map((row) => {
            const isOpen = isOpenLoanStatus(row.loanStatus);
            const draft = drafts[row.loanId] ?? { amountText: '', mode: defaultMode, reference: '', emiOnly: false };
            const isRowError = errorLoanId === row.loanId;
            return (
              <Card
                key={row.loanId}
                variant="outlined"
                data-testid={`sheet-card-${row.loanId}`}
                data-row-error={isRowError ? 'true' : undefined}
                sx={{ borderColor: isRowError ? 'error.main' : undefined, borderWidth: isRowError ? 2 : 1 }}
              >
                <CardContent sx={{ '&:last-child': { pb: 2 } }}>
                  <Stack spacing={1.25}>
                    <Stack direction="row" justifyContent="space-between" alignItems="flex-start" spacing={1}>
                      <Box>
                        <Stack direction="row" spacing={0.75} alignItems="center" flexWrap="wrap" useFlexGap>
                          <Typography variant="subtitle1" fontWeight={700}>
                            {row.borrowerName ?? '—'}
                          </Typography>
                          {row.leader ? (
                            <Chip size="small" color="primary" label={t('centreCollection:sheet.leaderBadge')} />
                          ) : null}
                        </Stack>
                        <Typography variant="caption" color="text.secondary" display="block">
                          {row.loanNumber}
                          {row.borrowerPhone ? ` · ${row.borrowerPhone}` : ''}
                        </Typography>
                      </Box>
                      <Stack alignItems="flex-end" spacing={0.5}>
                        <Chip
                          size="small"
                          color={statusChipColor(row.collectionStatus)}
                          label={t(`collection:status.${row.collectionStatus}`, { defaultValue: row.collectionStatus })}
                        />
                        <LoanStatusChip status={row.loanStatus} />
                      </Stack>
                    </Stack>

                    <Stack direction="row" justifyContent="space-between">
                      <Typography variant="body2" color="text.secondary">
                        {t('centreCollection:sheet.columns.totalDue')}: <strong>{formatMoney(row.totalDue)}</strong>
                      </Typography>
                      <Typography variant="body2" color="text.secondary">
                        {t('centreCollection:sheet.columns.paidToday')}: <strong>{formatMoney(row.paidToday)}</strong>
                      </Typography>
                    </Stack>

                    {isOpen && canRecord ? (
                      <Stack spacing={1.25}>
                        <TextField
                          label={t('centreCollection:sheet.columns.amount')}
                          value={draft.amountText}
                          onChange={(e) => {
                            if (isAcceptableDraftInput(e.target.value)) {
                              updateRowDraft(row.loanId, { amountText: e.target.value });
                            }
                          }}
                          helperText={t('centreCollection:sheet.maxCollectible', { max: formatMoney(row.maxCollectible) })}
                          error={isRowError}
                          fullWidth
                          inputProps={{
                            inputMode: 'decimal',
                            'data-testid': `row-amount-${row.loanId}`,
                          }}
                        />
                        <Stack direction="row" spacing={1}>
                          <TextField
                            select
                            size="small"
                            label={t('centreCollection:sheet.columns.mode')}
                            value={draft.mode}
                            onChange={(e) => updateRowDraft(row.loanId, {
                              mode: e.target.value,
                              reference: e.target.value === 'CASH' ? '' : draft.reference,
                            })}
                            sx={{ minWidth: 130 }}
                            data-testid={`row-mode-${row.loanId}`}
                          >
                            {modeOptions.map((m) => (
                              <MenuItem key={m.code} value={m.code}>
                                {m.label}
                              </MenuItem>
                            ))}
                          </TextField>
                          {draft.mode !== 'CASH' ? (
                            <TextField
                              size="small"
                              required
                              label={t('centreCollection:sheet.columns.reference')}
                              value={draft.reference}
                              onChange={(e) => updateRowDraft(row.loanId, { reference: e.target.value })}
                              fullWidth
                              inputProps={{ maxLength: 50, 'data-testid': `row-ref-${row.loanId}` }}
                            />
                          ) : null}
                        </Stack>
                        {canEmiOnly ? (
                          <Stack direction="row" alignItems="center" justifyContent="space-between">
                            <Typography variant="body2">{t('centreCollection:sheet.columns.emiOnly')}</Typography>
                            <Switch
                              checked={draft.emiOnly}
                              onChange={(e) => updateRowDraft(row.loanId, { emiOnly: e.target.checked })}
                              data-testid={`row-emi-only-${row.loanId}`}
                              inputProps={{ 'aria-label': t('centreCollection:sheet.columns.emiOnly') }}
                            />
                          </Stack>
                        ) : null}
                      </Stack>
                    ) : null}
                  </Stack>
                </CardContent>
              </Card>
            );
          })}
        </Stack>
      ) : (
        <TableContainer component={Paper} variant="outlined">
          <Table size="small" data-testid="centre-sheet-table">
            <TableHead>
              <TableRow>
                <TableCell>{t('centreCollection:sheet.columns.member')}</TableCell>
                <TableCell>{t('centreCollection:sheet.columns.loanNumber')}</TableCell>
                <TableCell>{t('centreCollection:sheet.columns.due')}</TableCell>
                <TableCell align="right">{t('centreCollection:sheet.columns.totalDue')}</TableCell>
                <TableCell align="right">{t('centreCollection:sheet.columns.paidToday')}</TableCell>
                <TableCell>{t('centreCollection:sheet.columns.status')}</TableCell>
                {canRecord ? (
                  <>
                    <TableCell>{t('centreCollection:sheet.columns.amount')}</TableCell>
                    <TableCell>{t('centreCollection:sheet.columns.mode')}</TableCell>
                    <TableCell>{t('centreCollection:sheet.columns.reference')}</TableCell>
                    {canEmiOnly ? <TableCell>{t('centreCollection:sheet.columns.emiOnly')}</TableCell> : null}
                  </>
                ) : null}
              </TableRow>
            </TableHead>
            <TableBody>
              {sheet.rows.map((row) => {
                const isOpen = isOpenLoanStatus(row.loanStatus);
                const draft = drafts[row.loanId] ?? { amountText: '', mode: defaultMode, reference: '', emiOnly: false };
                const isRowError = errorLoanId === row.loanId;
                return (
                  <TableRow
                    key={row.loanId}
                    data-testid={`sheet-row-${row.loanId}`}
                    data-row-error={isRowError ? 'true' : undefined}
                    sx={{ bgcolor: isRowError ? (theme) => alpha(theme.palette.error.main, 0.08) : undefined }}
                  >
                    <TableCell>
                      <Stack direction="row" spacing={0.5} alignItems="center">
                        <Typography variant="body2" fontWeight={600}>
                          {row.borrowerName ?? '—'}
                        </Typography>
                        {row.leader ? (
                          <Chip
                            size="small"
                            color="primary"
                            label={t('centreCollection:sheet.leaderBadge')}
                            data-testid={`leader-badge-${row.loanId}`}
                          />
                        ) : null}
                      </Stack>
                      {row.borrowerPhone ? (
                        <Typography
                          component="a"
                          href={`tel:${row.borrowerPhone}`}
                          variant="caption"
                          color="primary"
                          sx={{ textDecoration: 'none' }}
                        >
                          {row.borrowerPhone}
                        </Typography>
                      ) : null}
                    </TableCell>
                    <TableCell>
                      <Stack direction="row" spacing={0.5} alignItems="center">
                        <Typography variant="body2" fontWeight={600}>
                          {row.loanNumber}
                        </Typography>
                        <LoanStatusChip status={row.loanStatus} />
                      </Stack>
                      {row.pastTenure ? (
                        <Chip size="small" color="warning" label={t('centreCollection:sheet.pastTenure')} />
                      ) : null}
                    </TableCell>
                    <TableCell>
                      <Typography variant="caption" color="text.secondary">
                        {t('centreCollection:sheet.dueBreakdown', {
                          today: formatMoney(row.todayEmiDue),
                          overdue: formatMoney(row.overdueEarlierDue),
                          penalty: formatMoney(row.penaltyDue),
                        })}
                      </Typography>
                    </TableCell>
                    <TableCell align="right">
                      <Typography variant="body2" fontWeight={700}>
                        {formatMoney(row.totalDue)}
                      </Typography>
                    </TableCell>
                    <TableCell align="right">{formatMoney(row.paidToday)}</TableCell>
                    <TableCell>
                      <Chip
                        size="small"
                        color={statusChipColor(row.collectionStatus)}
                        label={t(`collection:status.${row.collectionStatus}`, { defaultValue: row.collectionStatus })}
                      />
                    </TableCell>
                    {canRecord ? (
                      <>
                        <TableCell sx={{ minWidth: 145 }}>
                          {isOpen ? (
                            <TextField
                              size="small"
                              value={draft.amountText}
                              onChange={(e) => {
                                if (isAcceptableDraftInput(e.target.value)) {
                                  updateRowDraft(row.loanId, { amountText: e.target.value });
                                }
                              }}
                              error={isRowError}
                              helperText={t('centreCollection:sheet.maxCollectible', {
                                max: formatMoney(row.maxCollectible),
                              })}
                              inputProps={{
                                inputMode: 'decimal',
                                'data-testid': `row-amount-${row.loanId}`,
                              }}
                            />
                          ) : (
                            <Typography variant="caption" color="text.secondary">
                              {t('centreCollection:sheet.settledToday')}
                            </Typography>
                          )}
                        </TableCell>
                        <TableCell sx={{ minWidth: 130 }}>
                          {isOpen ? (
                            <TextField
                              select
                              size="small"
                              fullWidth
                              value={draft.mode}
                              onChange={(e) => updateRowDraft(row.loanId, {
                                mode: e.target.value,
                                reference: e.target.value === 'CASH' ? '' : draft.reference,
                              })}
                              data-testid={`row-mode-${row.loanId}`}
                            >
                              {modeOptions.map((m) => (
                                <MenuItem key={m.code} value={m.code}>
                                  {m.label}
                                </MenuItem>
                              ))}
                            </TextField>
                          ) : null}
                        </TableCell>
                        <TableCell sx={{ minWidth: 150 }}>
                          {isOpen && draft.mode !== 'CASH' ? (
                            <TextField
                              size="small"
                              fullWidth
                              required
                              placeholder={t('centreCollection:sheet.columns.reference')}
                              value={draft.reference}
                              onChange={(e) => updateRowDraft(row.loanId, { reference: e.target.value })}
                              inputProps={{ maxLength: 50, 'data-testid': `row-ref-${row.loanId}` }}
                            />
                          ) : null}
                        </TableCell>
                        {canEmiOnly ? (
                          <TableCell align="center">
                            {isOpen ? (
                              <Switch
                                size="small"
                                checked={draft.emiOnly}
                                onChange={(e) => updateRowDraft(row.loanId, { emiOnly: e.target.checked })}
                                data-testid={`row-emi-only-${row.loanId}`}
                                inputProps={{ 'aria-label': t('centreCollection:sheet.columns.emiOnly') }}
                              />
                            ) : null}
                          </TableCell>
                        ) : null}
                      </>
                    ) : null}
                  </TableRow>
                );
              })}
            </TableBody>
          </Table>
        </TableContainer>
      )}

      {canRecord && sheet.rows.length > 0 ? (
        <Paper
          variant="outlined"
          data-testid="centre-batch-footer"
          sx={{
            p: 2,
            position: 'sticky',
            bottom: 8,
            zIndex: 2,
            bgcolor: 'background.paper',
          }}
        >
          <Divider sx={{ display: 'none' }} />
          <Stack
            direction={{ xs: 'column', sm: 'row' }}
            justifyContent="space-between"
            alignItems={{ sm: 'center' }}
            spacing={1.5}
          >
            <Typography variant="subtitle1" fontWeight={700} data-testid="batch-selected-summary">
              {t('centreCollection:batch.selectedSummary', {
                count: batchSummary.selectedCount,
                amount: formatMoney(batchSummary.totalAmount),
              })}
            </Typography>
            <Button
              variant="contained"
              size="large"
              disabled={submitting || batchSummary.selectedCount === 0}
              onClick={() => void handleSubmit()}
              data-testid="submit-centre-collection-btn"
              sx={{ minHeight: 48, minWidth: 200 }}
            >
              {submitting
                ? t('centreCollection:actions.submitting')
                : t('centreCollection:actions.submit')}
            </Button>
          </Stack>
        </Paper>
      ) : null}
    </Stack>
  );
}
