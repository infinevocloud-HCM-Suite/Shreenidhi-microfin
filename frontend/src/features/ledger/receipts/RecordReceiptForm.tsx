import { useContext, useEffect, useMemo, useRef, useState, type FormEvent } from 'react';
import {
  Alert,
  Box,
  Button,
  Card,
  CardContent,
  Divider,
  FormControlLabel,
  Grid,
  MenuItem,
  Stack,
  Switch,
  TextField,
  ToggleButton,
  ToggleButtonGroup,
  Typography,
} from '@mui/material';
import { useTranslation } from 'react-i18next';
import { useSelector } from 'react-redux';
import type { RootState } from '../../../app/store';
import { toApiError } from '../../../shared/api/client';
import { resolveErrorMessage } from '../../../shared/api/errorMessage';
import { NotifyContext } from '../../../shared/feedback/feedbackContext';
import { dayjs, formatMoney, toApiDate } from '../../../shared/format';
import { useCan } from '../../core/auth/useCan';
import type { LookupValueDto } from '../../core/settings/api';
import { usersApi } from '../../core/users/usersApi';
import {
  receiptsApi,
  type DuesResponse,
  type PostReceiptRequest,
  type ReceiptResponse,
} from './receiptsApi';

export interface CollectorOption {
  id: number;
  label: string;
}

export interface RecordReceiptFormProps {
  loanId: number;
  branchId: number;
  dues: DuesResponse | null;
  duesLoading?: boolean;
  duesErrorMessage?: string | null;
  onPreviewChange: (params: { amount?: number; asOf?: string; emiOnly: boolean }) => void;
  onSuccess: (receipt: ReceiptResponse) => void;
  collectors?: CollectorOption[];
  cachedModes?: LookupValueDto[];
  onModesLoaded?: (modes: LookupValueDto[]) => void;
  isOffline?: boolean;
  onQueueOffline?: (payload: PostReceiptRequest) => Promise<void>;
}

function createRequestId(): string {
  if (typeof crypto !== 'undefined' && typeof crypto.randomUUID === 'function') {
    return crypto.randomUUID();
  }
  return `req-${Date.now().toString(36)}-${Math.random().toString(36).slice(2, 10)}`;
}

export function RecordReceiptForm({
  loanId,
  branchId,
  dues,
  duesLoading = false,
  duesErrorMessage = null,
  onPreviewChange,
  onSuccess,
  collectors: collectorsProp,
  cachedModes,
  onModesLoaded,
  isOffline = false,
  onQueueOffline,
}: RecordReceiptFormProps) {
  const { t } = useTranslation(['ledger', 'errors', 'collection']);
  const notify = useContext(NotifyContext);
  const authUser = useSelector((state: RootState) => state.auth.user);

  const canEmiOnly = useCan('collection.emi_only');
  const canBackdate = useCan('collection.backdate');
  const canRecordForOther = useCan('collection.record_for_other');
  const canViewUsers = useCan('user.view');

  const todayStr = useMemo(() => toApiDate(dayjs()) ?? '', []);

  const [modes, setModes] = useState<LookupValueDto[]>([]);
  const [modesError, setModesError] = useState(false);
  const [amountInput, setAmountInput] = useState('');
  const [mode, setMode] = useState('CASH');
  const [reference, setReference] = useState('');
  const [emiOnly, setEmiOnly] = useState(false);
  const [receiptDate, setReceiptDate] = useState(todayStr);
  const [reason, setReason] = useState('');
  const [collectedBy, setCollectedBy] = useState<number | ''>(authUser?.id ?? '');
  const [loadedCollectors, setLoadedCollectors] = useState<CollectorOption[]>([]);

  const [submitting, setSubmitting] = useState(false);
  const [submitError, setSubmitError] = useState<string | null>(null);
  const [canRetry, setCanRetry] = useState(false);

  const amountInputRef = useRef<HTMLInputElement | null>(null);
  const requestIdRef = useRef<{ signature: string; id: string } | null>(null);

  useEffect(() => {
    let active = true;
    receiptsApi
      .listPaymentModes()
      .then((list) => {
        if (!active) return;
        if (!list.length) {
          setModesError(true);
          return;
        }
        setModes(list);
        onModesLoaded?.(list);
        if (!list.some((item) => item.code === mode)) {
          setMode(list[0].code);
        }
      })
      .catch(() => {
        if (!active) return;
        if (cachedModes && cachedModes.length > 0) {
          setModes(cachedModes);
          if (!cachedModes.some((item) => item.code === mode)) {
            setMode(cachedModes[0].code);
          }
          setModesError(false);
        } else {
          setModesError(true);
        }
      });
    return () => {
      active = false;
    };
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);

  useEffect(() => {
    if (!canRecordForOther || collectorsProp || !canViewUsers) return;
    let active = true;
    usersApi
      .listUsers({ active: true, branchId, page: 0, size: 50 })
      .then((page) => {
        if (!active) return;
        setLoadedCollectors(
          page.content.map((u) => ({ id: u.id, label: u.displayName || u.username })),
        );
      })
      .catch(() => {
        if (active) setLoadedCollectors([]);
      });
    return () => {
      active = false;
    };
  }, [canRecordForOther, canViewUsers, branchId, collectorsProp]);

  const collectorOptions = useMemo(() => {
    const base = collectorsProp ?? loadedCollectors;
    const map = new Map<number, string>();
    if (authUser) {
      map.set(authUser.id, t('ledger:record.selfCollector', { name: authUser.displayName }));
    }
    for (const item of base) {
      if (!map.has(item.id)) {
        map.set(item.id, item.label);
      }
    }
    return [...map.entries()].map(([id, label]) => ({ id, label }));
  }, [collectorsProp, loadedCollectors, authUser, t]);

  const parsedAmount = useMemo(() => {
    const trimmed = amountInput.trim();
    if (!trimmed) return undefined;
    const num = Number(trimmed);
    return Number.isFinite(num) && num > 0 ? num : undefined;
  }, [amountInput]);

  useEffect(() => {
    onPreviewChange({
      amount: parsedAmount,
      asOf: canBackdate && receiptDate ? receiptDate : undefined,
      emiOnly: canEmiOnly ? emiOnly : false,
    });
  }, [parsedAmount, receiptDate, emiOnly, canBackdate, canEmiOnly, onPreviewChange]);

  const isBackdated = Boolean(canBackdate && receiptDate && todayStr && receiptDate < todayStr);
  const modeOptions = modes;

  const handleSubmit = async (e: FormEvent) => {
    e.preventDefault();
    setSubmitError(null);
    setCanRetry(false);

    if (parsedAmount === undefined) {
      setSubmitError(t('errors:AMOUNT_INVALID'));
      amountInputRef.current?.focus();
      return;
    }

    const trimmedRef = reference.trim();
    if (mode !== 'CASH' && !trimmedRef) {
      setSubmitError(t('ledger:record.referenceRequiredError'));
      return;
    }

    const trimmedReason = reason.trim();
    if (isBackdated && (trimmedReason.length < 5 || trimmedReason.length > 200)) {
      setSubmitError(t('ledger:record.reasonRequiredError'));
      return;
    }

    const effectiveEmiOnly = canEmiOnly ? emiOnly : false;
    const effectiveDate = canBackdate && isBackdated && receiptDate ? receiptDate : null;
    const effectiveCollector =
      canRecordForOther && collectedBy !== '' && Number(collectedBy) !== authUser?.id
        ? Number(collectedBy)
        : null;

    const signature = JSON.stringify({
      loanId,
      amount: parsedAmount,
      mode,
      reference: trimmedRef || null,
      emiOnly: effectiveEmiOnly,
      receiptDate: effectiveDate,
      reason: isBackdated ? trimmedReason : null,
      collectedBy: effectiveCollector,
    });

    const requestId =
      requestIdRef.current && requestIdRef.current.signature === signature
        ? requestIdRef.current.id
        : createRequestId();
    requestIdRef.current = { signature, id: requestId };

    const body: PostReceiptRequest = {
      requestId,
      amount: amountInput.trim(),
      mode,
      reference: trimmedRef || null,
      emiOnly: effectiveEmiOnly,
      receiptDate: effectiveDate,
      reason: isBackdated ? trimmedReason : null,
      collectedBy: effectiveCollector,
    };

    setSubmitting(true);
    try {
      if (isOffline && onQueueOffline) {
        await onQueueOffline(body);
        requestIdRef.current = null;
        return;
      }
      const saved = await receiptsApi.postReceipt(loanId, body);
      requestIdRef.current = null;
      onSuccess(saved);
    } catch (err) {
      const apiErr = toApiError(err);
      if (apiErr.status === 0 && onQueueOffline) {
        try {
          await onQueueOffline(body);
          requestIdRef.current = null;
          return;
        } catch {
          // Fall through to normal error display if queue storage fails.
        }
      }
      if (apiErr.code === 'CASH_LIMIT_EXCEEDED') {
        const heldVal = apiErr.properties?.held as number | string | undefined;
        const limitVal = apiErr.properties?.limit as number | string | undefined;
        const limitMsg =
          heldVal !== undefined && limitVal !== undefined
            ? t('ledger:record.cashLimitReached', {
                held: formatMoney(heldVal, { paise: 'auto' }),
                limit: formatMoney(limitVal, { paise: 'auto' }),
              })
            : resolveErrorMessage(apiErr, t);
        notify?.error(limitMsg, { requestId: apiErr.requestId });
        setSubmitError(limitMsg);
      } else {
        const message =
          apiErr.code === 'AMOUNT_EXCEEDS_DUE' || apiErr.code === 'EMI_ONLY_EXCEEDS_DUE'
            ? apiErr.detail || resolveErrorMessage(apiErr, t)
            : resolveErrorMessage(apiErr, t);
        setSubmitError(message);
        if (apiErr.code === 'AMOUNT_EXCEEDS_DUE' || apiErr.code === 'EMI_ONLY_EXCEEDS_DUE') {
          amountInputRef.current?.focus();
        } else if (apiErr.status === 0 || apiErr.status >= 500) {
          setCanRetry(true);
        }
      }
    } finally {
      setSubmitting(false);
    }
  };

  return (
    <Card variant="outlined">
      <CardContent>
        <Stack component="form" spacing={2.5} onSubmit={handleSubmit} noValidate>
          {modesError ? (
            <Alert severity="error" data-testid="receipt-modes-error">
              {t('ledger:record.modesLoadError')}
            </Alert>
          ) : null}

          {submitError ? (
            <Alert severity="error" data-testid="receipt-submit-error">
              {submitError}
            </Alert>
          ) : null}

          <TextField
            inputRef={amountInputRef}
            label={t('ledger:record.amountLabel')}
            type="number"
            value={amountInput}
            onChange={(e) => setAmountInput(e.target.value)}
            required
            fullWidth
            inputProps={{ min: '0.01', step: '0.01', 'data-testid': 'receipt-amount-input' }}
            sx={{ '& input': { fontSize: '1.25rem', fontWeight: 600 } }}
          />

          <Stack spacing={1}>
            <Typography variant="body2" color="text.secondary">
              {t('ledger:record.modeLabel')}
            </Typography>
            <ToggleButtonGroup
              exclusive
              fullWidth
              value={mode}
              onChange={(_e, next) => {
                if (next) setMode(next);
              }}
              sx={{ flexWrap: 'wrap' }}
            >
              {modeOptions.map((opt) => (
                <ToggleButton key={opt.code} value={opt.code} data-testid={`mode-${opt.code}`}>
                  {opt.label}
                </ToggleButton>
              ))}
            </ToggleButtonGroup>
          </Stack>

          {mode !== 'CASH' ? (
            <TextField
              label={t('ledger:record.referenceLabel')}
              value={reference}
              onChange={(e) => setReference(e.target.value)}
              required
              fullWidth
              inputProps={{ maxLength: 50, 'data-testid': 'receipt-reference-input' }}
            />
          ) : null}

          {canEmiOnly ? (
            <FormControlLabel
              control={
                <Switch
                  checked={emiOnly}
                  onChange={(e) => setEmiOnly(e.target.checked)}
                  inputProps={{ 'aria-label': t('ledger:record.emiOnlyLabel') }}
                />
              }
              label={t('ledger:record.emiOnlyLabel')}
              data-testid="emi-only-toggle"
            />
          ) : null}

          {canBackdate ? (
            <Stack spacing={2}>
              <TextField
                label={t('ledger:record.receiptDateLabel')}
                type="date"
                value={receiptDate}
                onChange={(e) => setReceiptDate(e.target.value)}
                slotProps={{ inputLabel: { shrink: true } }}
                inputProps={{ max: todayStr, 'data-testid': 'receipt-date-input' }}
                fullWidth
              />
              {isBackdated ? (
                <TextField
                  label={t('ledger:record.reasonLabel')}
                  value={reason}
                  onChange={(e) => setReason(e.target.value)}
                  required
                  fullWidth
                  inputProps={{ minLength: 5, maxLength: 200, 'data-testid': 'backdate-reason-input' }}
                />
              ) : null}
            </Stack>
          ) : null}

          {canRecordForOther ? (
            <TextField
              select
              label={t('ledger:record.collectedByLabel')}
              value={collectedBy}
              onChange={(e) => setCollectedBy(e.target.value === '' ? '' : Number(e.target.value))}
              fullWidth
              data-testid="collected-by-select"
            >
              {collectorOptions.map((opt) => (
                <MenuItem key={opt.id} value={opt.id}>
                  {opt.label}
                </MenuItem>
              ))}
            </TextField>
          ) : null}

          {duesErrorMessage && parsedAmount !== undefined ? (
            <Alert severity="warning">{duesErrorMessage}</Alert>
          ) : null}

          {dues?.plan ? (
            <Box
              data-testid="allocation-preview"
              sx={{ p: 1.5, borderRadius: 1, bgcolor: 'action.hover' }}
            >
              <Typography variant="subtitle2" fontWeight={600} gutterBottom>
                {t('ledger:record.previewTitle')}
              </Typography>
              <Divider sx={{ mb: 1 }} />
              <Grid container spacing={1}>
                <Grid size={{ xs: 6, sm: 3 }}>
                  <Typography variant="caption" color="text.secondary">
                    {t('ledger:receipt.penalty')}
                  </Typography>
                  <Typography variant="body2" fontWeight={600}>
                    {formatMoney(dues.plan.penaltyApplied, { paise: 'always' })}
                  </Typography>
                </Grid>
                <Grid size={{ xs: 6, sm: 3 }}>
                  <Typography variant="caption" color="text.secondary">
                    {t('ledger:receipt.fee')}
                  </Typography>
                  <Typography variant="body2" fontWeight={600}>
                    {formatMoney(dues.plan.feeApplied, { paise: 'always' })}
                  </Typography>
                </Grid>
                <Grid size={{ xs: 6, sm: 3 }}>
                  <Typography variant="caption" color="text.secondary">
                    {t('ledger:receipt.interest')}
                  </Typography>
                  <Typography variant="body2" fontWeight={600}>
                    {formatMoney(dues.plan.interestApplied, { paise: 'always' })}
                  </Typography>
                </Grid>
                <Grid size={{ xs: 6, sm: 3 }}>
                  <Typography variant="caption" color="text.secondary">
                    {t('ledger:receipt.principal')}
                  </Typography>
                  <Typography variant="body2" fontWeight={600}>
                    {formatMoney(dues.plan.principalApplied, { paise: 'always' })}
                  </Typography>
                </Grid>
              </Grid>
            </Box>
          ) : null}

          <Button
            type="submit"
            variant="contained"
            size="large"
            disabled={submitting || (!isOffline && duesLoading) || modesError || !modes.length}
            fullWidth
            data-testid="submit-receipt-btn"
          >
            {submitting
              ? t('ledger:record.submitting')
              : isOffline && onQueueOffline
                ? t('collection:offline.saveToQueue')
                : canRetry
                  ? t('ledger:record.retry')
                  : t('ledger:record.submit')}
          </Button>
        </Stack>
      </CardContent>
    </Card>
  );
}
