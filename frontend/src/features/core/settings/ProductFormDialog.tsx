import { useEffect, useMemo, useState } from 'react';
import {
  Alert,
  Box,
  Button,
  Checkbox,
  Chip,
  Dialog,
  DialogActions,
  DialogContent,
  DialogTitle,
  Divider,
  FormControl,
  FormControlLabel,
  FormGroup,
  Grid,
  IconButton,
  InputLabel,
  MenuItem,
  Select,
  Stack,
  Switch,
  TextField,
  Typography,
  useMediaQuery,
  useTheme,
} from '@mui/material';
import DeleteOutlineIcon from '@mui/icons-material/DeleteOutline';
import { useTranslation } from 'react-i18next';
import { toApiError } from '../../../shared/api/client';
import { resolveErrorMessage } from '../../../shared/api/errorMessage';
import { formatMoney, toApiDate } from '../../../shared/format';
import type { LoanType } from '../../../shared/api/types';
import {
  settingsApi,
  type DocumentAppliesTo,
  type PenaltyRuleType,
  type ProductDocumentDto,
  type ProductResponse,
  type ProductWritePayload,
  type RateBasis,
  type RepaymentFrequency,
} from './api';
import { validateRangesClient, type EditableRangeRow } from './rangeValidation';

interface SlabRow {
  fromDay: string;
  toDay: string;
  amountPerDay: string;
  flatAmount: string;
}

interface Props {
  open: boolean;
  mode: 'add' | 'edit' | 'view';
  workspace: LoanType;
  product: ProductResponse | null;
  onClose: () => void;
  onSaved: () => Promise<void> | void;
  onReloadProduct?: (id: number) => Promise<ProductResponse>;
  /** Called after a 409 with the fresh product; the parent remounts the form from it (spec §10). */
  onConflictReloaded?: (fresh: ProductResponse) => void;
  /** Message shown when the form is (re)opened, e.g. after a conflict reload. */
  initialNotice?: string | null;
}

const ALL_FREQUENCIES: readonly RepaymentFrequency[] = [
  'DAILY',
  'WEEKLY',
  'FORTNIGHTLY',
  'MONTHLY',
];

const QUICK_TENURES = [3, 6, 9, 12, 15, 18, 21, 24, 30, 36, 48, 60];

interface SelectOption {
  code: string;
  label: string;
}

const FALLBACK_STAGES: Record<LoanType, SelectOption[]> = {
  BUSINESS: [
    { code: 'APPLY', label: 'APPLY' },
    { code: 'DOCUMENTS', label: 'DOCUMENTS' },
    { code: 'TELE_VERIFICATION', label: 'TELE_VERIFICATION' },
    { code: 'FEE', label: 'FEE' },
    { code: 'SHOP_VERIFICATION', label: 'SHOP_VERIFICATION' },
    { code: 'DISBURSEMENT', label: 'DISBURSEMENT' },
  ],
  GROUP: [
    { code: 'APPLY', label: 'APPLY' },
    { code: 'DOCUMENTS', label: 'DOCUMENTS' },
    { code: 'TELE_VERIFICATION', label: 'TELE_VERIFICATION' },
    { code: 'FEE', label: 'FEE' },
    { code: 'DISBURSEMENT', label: 'DISBURSEMENT' },
  ],
};

const FALLBACK_DOC_TYPES: SelectOption[] = [
  { code: 'PHOTO', label: 'Photo' },
  { code: 'AADHAAR', label: 'Aadhaar' },
  { code: 'PAN', label: 'PAN' },
  { code: 'ADDRESS_PROOF', label: 'Address proof' },
  { code: 'BANK_STATEMENT', label: 'Bank statement' },
  { code: 'CHEQUE', label: 'Cheque' },
  { code: 'SHOP_FRONT', label: 'Shop front photo' },
];

function toWholeInput(n: number | string | null | undefined): string {
  if (n === null || n === undefined) return '';
  const num = Number(n);
  return Number.isFinite(num) ? String(Math.trunc(num)) : String(n);
}

function toDecimalInput(n: number | string | null | undefined): string {
  if (n === null || n === undefined) return '';
  return String(n);
}

export function ProductFormDialog({
  open,
  mode,
  workspace,
  product,
  onClose,
  onSaved,
  onReloadProduct,
  onConflictReloaded,
  initialNotice = null,
}: Props) {
  const { t } = useTranslation(['settings', 'errors', 'common']);
  const theme = useTheme();
  const fullScreen = useMediaQuery(theme.breakpoints.down('sm'));
  const readOnly = mode === 'view';

  const [code, setCode] = useState(() => product?.code ?? '');
  const [name, setName] = useState(() => product?.name ?? '');
  const [description, setDescription] = useState(() => product?.description ?? '');
  const [interestRate, setInterestRate] = useState(() =>
    product ? toDecimalInput(product.interestRate) : '1.5000',
  );
  const [rateBasis, setRateBasis] = useState<RateBasis>(() => product?.rateBasis ?? 'MONTHLY');
  const [allowedFrequencies, setAllowedFrequencies] = useState<RepaymentFrequency[]>(() =>
    product ? [...product.allowedFrequencies] : ['DAILY'],
  );
  const [minAmount, setMinAmount] = useState(() =>
    product ? toWholeInput(product.minAmount) : '1',
  );
  const [maxAmount, setMaxAmount] = useState(() =>
    product ? toWholeInput(product.maxAmount) : '300000',
  );
  const [processingFeePercent, setProcessingFeePercent] = useState(() =>
    product ? toDecimalInput(product.processingFeePercent) : '5',
  );
  const [feeGstPercent, setFeeGstPercent] = useState(() =>
    product ? toDecimalInput(product.feeGstPercent) : '',
  );
  const [graceDays, setGraceDays] = useState(() => String(product?.graceDays ?? 0));
  const [overdueAfterDays, setOverdueAfterDays] = useState(() =>
    String(product?.overdueAfterDays ?? 1),
  );
  const [npaAfterDays, setNpaAfterDays] = useState(() => String(product?.npaAfterDays ?? 90));
  const [backdateLimitDays, setBackdateLimitDays] = useState(() =>
    String(product?.backdateLimitDays ?? 0),
  );
  const [foreclosureRebateCapPercent, setForeclosureRebateCapPercent] = useState(() =>
    product ? toDecimalInput(product.foreclosureRebateCapPercent) : '100',
  );
  const [maxActiveLoans, setMaxActiveLoans] = useState(() =>
    String(product?.maxActiveLoansPerPerson ?? 1),
  );
  const [skipSundays, setSkipSundays] = useState(() => product?.skipSundays ?? false);
  const [skipHolidays, setSkipHolidays] = useState(() => product?.skipHolidays ?? false);
  const [allowRateOverride, setAllowRateOverride] = useState(
    () => product?.allowRateOverride ?? true,
  );
  const [effectiveFrom, setEffectiveFrom] = useState(
    () => product?.effectiveFrom ?? toApiDate(new Date()) ?? '',
  );
  const [isDefault, setIsDefault] = useState(() => product?.isDefault ?? false);
  const [active, setActive] = useState(() => product?.active ?? true);
  const [version, setVersion] = useState<number | undefined>(() => product?.version);

  const [ranges, setRanges] = useState<EditableRangeRow[]>(() =>
    product?.ranges?.length
      ? product.ranges.map((r) => ({
          minAmount: toWholeInput(r.minAmount),
          maxAmount: toWholeInput(r.maxAmount),
          tenuresMonths: [...r.tenuresMonths],
        }))
      : [{ minAmount: '1', maxAmount: '300000', tenuresMonths: [12] }],
  );
  const [tenureInputs, setTenureInputs] = useState<Record<number, string>>({});

  const [ruleType, setRuleType] = useState<PenaltyRuleType>(
    () => product?.penalty?.ruleType ?? 'MONTHLY_FLAT',
  );
  const [penaltyAmount, setPenaltyAmount] = useState(() =>
    product?.penalty ? toDecimalInput(product.penalty.amount) : '0',
  );
  const [penaltyGraceDays, setPenaltyGraceDays] = useState(() =>
    String(product?.penalty?.graceDays ?? 0),
  );
  const [penaltyCapAmount, setPenaltyCapAmount] = useState(() =>
    product?.penalty ? toDecimalInput(product.penalty.capAmount) : '',
  );
  const [penaltyCapPercent, setPenaltyCapPercent] = useState(() =>
    product?.penalty ? toDecimalInput(product.penalty.capPercentOfEmi) : '',
  );
  const [stopAtEndDate, setStopAtEndDate] = useState(
    () => product?.penalty?.stopAtEndDate ?? false,
  );
  const [slabs, setSlabs] = useState<SlabRow[]>(() =>
    product?.penalty?.slabs?.length
      ? product.penalty.slabs.map((s) => ({
          fromDay: String(s.fromDay),
          toDay: s.toDay === null ? '' : String(s.toDay),
          amountPerDay: toDecimalInput(s.amountPerDay),
          flatAmount: toDecimalInput(s.flatAmount),
        }))
      : [],
  );

  const [documents, setDocuments] = useState<ProductDocumentDto[]>(() =>
    product?.documents ? product.documents.map((d) => ({ ...d })) : [],
  );

  const [saving, setSaving] = useState(false);
  const [errorMsg, setErrorMsg] = useState<string | null>(null);
  const [notice, setNotice] = useState<string | null>(initialNotice);
  const [optionsWarning, setOptionsWarning] = useState<string | null>(null);
  const [stageOptions, setStageOptions] = useState<SelectOption[]>(() => FALLBACK_STAGES[workspace]);
  const [docTypeOptions, setDocTypeOptions] = useState<SelectOption[]>(FALLBACK_DOC_TYPES);

  useEffect(() => {
    if (!open) return;
    let cancelled = false;
    setStageOptions(FALLBACK_STAGES[workspace]);

    void settingsApi
      .listStages()
      .then((stages) => {
        if (cancelled || stages.length === 0) return;
        const sorted = [...stages].sort((a, b) => a.sortOrder - b.sortOrder);
        setStageOptions(sorted.map((s) => ({ code: s.code, label: `${s.name} (${s.code})` })));
      })
      .catch(() => {
        // Keep the workspace fallback stages, but say so (review 2026-12-09)
        if (!cancelled) setOptionsWarning(t('settings:products.optionsFallback'));
      });

    void settingsApi
      .listLookups()
      .then((types) => {
        if (cancelled) return;
        const fileType = types.find((lt) => lt.code === 'FILE_TYPE');
        const activeDocs = (fileType?.values ?? [])
          .filter((v) => v.active)
          .sort((a, b) => a.sortOrder - b.sortOrder)
          .map((v) => ({ code: v.code, label: `${v.label} (${v.code})` }));
        if (activeDocs.length > 0) {
          setDocTypeOptions(activeDocs);
        }
      })
      .catch(() => {
        if (!cancelled) setOptionsWarning(t('settings:products.optionsFallback'));
      });

    return () => {
      cancelled = true;
    };
  }, [open, workspace, t]);

  const rangeErrors = useMemo(
    () => validateRangesClient(minAmount, maxAmount, ranges),
    [minAmount, maxAmount, ranges],
  );

  const frequencyChoices =
    workspace === 'BUSINESS' ? (['DAILY'] as const) : ALL_FREQUENCIES;

  const appliesToOptions: readonly DocumentAppliesTo[] =
    workspace === 'BUSINESS'
      ? ['APPLICANT', 'GUARANTOR', 'SHOP']
      : ['APPLICANT', 'NOMINEE'];

  const toggleFrequency = (freq: RepaymentFrequency) => {
    setAllowedFrequencies((prev) =>
      prev.includes(freq) ? prev.filter((f) => f !== freq) : [...prev, freq],
    );
  };

  const toggleTenure = (rowIdx: number, tenure: number) => {
    setRanges((prev) =>
      prev.map((r, i) => {
        if (i !== rowIdx) return r;
        const next = r.tenuresMonths.includes(tenure)
          ? r.tenuresMonths.filter((v) => v !== tenure)
          : [...r.tenuresMonths, tenure].sort((a, b) => a - b);
        return { ...r, tenuresMonths: next };
      }),
    );
  };

  const addCustomTenure = (rowIdx: number) => {
    const raw = (tenureInputs[rowIdx] ?? '').trim();
    const val = Number(raw);
    if (!Number.isInteger(val) || val < 1 || val > 60) return;
    setRanges((prev) =>
      prev.map((r, i) =>
        i === rowIdx && !r.tenuresMonths.includes(val)
          ? { ...r, tenuresMonths: [...r.tenuresMonths, val].sort((a, b) => a - b) }
          : r,
      ),
    );
    setTenureInputs((prev) => ({ ...prev, [rowIdx]: '' }));
  };

  const handleSave = async () => {
    setErrorMsg(null);
    setSaving(true);
    try {
      const payload: ProductWritePayload = {
        code: code.trim(),
        name: name.trim(),
        description: description.trim() ? description.trim() : null,
        interestRate: interestRate.trim(),
        rateBasis,
        interestMethod: 'FLAT',
        allowedFrequencies,
        minAmount: minAmount.trim(),
        maxAmount: maxAmount.trim(),
        processingFeePercent: processingFeePercent.trim(),
        feeGstPercent: feeGstPercent.trim() ? feeGstPercent.trim() : null,
        graceDays: Number(graceDays),
        overdueAfterDays: Number(overdueAfterDays),
        npaAfterDays: Number(npaAfterDays),
        backdateLimitDays: Number(backdateLimitDays),
        foreclosureRebateCapPercent: foreclosureRebateCapPercent.trim() || '100',
        maxActiveLoansPerPerson: Number(maxActiveLoans),
        skipSundays,
        skipHolidays,
        allowRateOverride,
        effectiveFrom: effectiveFrom.trim(),
        isDefault,
        active,
        ...(mode === 'edit' && version !== undefined ? { version } : {}),
        penalty: {
          ruleType,
          amount:
            ruleType === 'MONTHLY_FLAT' || ruleType === 'PER_MISSED_INSTALMENT'
              ? penaltyAmount.trim() || '0'
              : '0',
          graceDays: Number(penaltyGraceDays),
          capAmount: penaltyCapAmount.trim() ? penaltyCapAmount.trim() : null,
          capPercentOfEmi: penaltyCapPercent.trim() ? penaltyCapPercent.trim() : null,
          stopAtEndDate,
          slabs:
            ruleType === 'PER_DAY_SLAB'
              ? slabs.map((s) => ({
                  fromDay: Number(s.fromDay),
                  toDay: s.toDay.trim() ? Number(s.toDay) : null,
                  amountPerDay: s.amountPerDay.trim() ? s.amountPerDay.trim() : null,
                  flatAmount: s.flatAmount.trim() ? s.flatAmount.trim() : null,
                }))
              : [],
        },
        ranges: ranges.map((r) => ({
          minAmount: r.minAmount.trim(),
          maxAmount: r.maxAmount.trim(),
          tenuresMonths: r.tenuresMonths,
        })),
        documents,
      };

      if (mode === 'add') {
        await settingsApi.createProduct(payload);
      } else if (product) {
        await settingsApi.updateProduct(product.id, payload);
      }
      await onSaved();
      onClose();
    } catch (err) {
      const apiErr = toApiError(err);
      if (apiErr.status === 409 && apiErr.code === 'CONFLICT' && product && onReloadProduct) {
        try {
          const fresh = await onReloadProduct(product.id);
          if (onConflictReloaded) {
            // Parent remounts the form from the fresh product so every field reloads (spec §10)
            onConflictReloaded(fresh);
          } else {
            setVersion(fresh.version);
            setErrorMsg(t('settings:products.conflictReloaded'));
          }
        } catch {
          setErrorMsg(resolveErrorMessage(apiErr, t));
        }
      } else {
        setErrorMsg(apiErr.detail || resolveErrorMessage(apiErr, t));
      }
    } finally {
      setSaving(false);
    }
  };

  const title =
    mode === 'add'
      ? t('settings:products.dialogAdd')
      : mode === 'edit'
        ? t('settings:products.dialogEdit')
        : t('settings:products.dialogView');

  const canSave = !readOnly && !saving && rangeErrors.length === 0 && ranges.length > 0;

  return (
    <Dialog open={open} onClose={onClose} fullScreen={fullScreen} fullWidth maxWidth="md">
      <DialogTitle>{title}</DialogTitle>
      <DialogContent dividers>
        <Stack spacing={3}>
          {notice && (
            <Alert severity="warning" onClose={() => setNotice(null)} data-testid="product-conflict-notice">
              {notice}
            </Alert>
          )}
          {optionsWarning && <Alert severity="info">{optionsWarning}</Alert>}
          {errorMsg && <Alert severity="error">{errorMsg}</Alert>}

          {/* Terms */}
          <Box>
            <Typography variant="subtitle1" fontWeight={600} gutterBottom>
              {t('settings:products.sections.terms')}
            </Typography>
            <Grid container spacing={2}>
              <Grid size={{ xs: 12, sm: 4 }}>
                <TextField
                  fullWidth
                  label={t('settings:products.code')}
                  value={code}
                  disabled={readOnly}
                  onChange={(e) => setCode(e.target.value)}
                />
              </Grid>
              <Grid size={{ xs: 12, sm: 8 }}>
                <TextField
                  fullWidth
                  label={t('settings:products.name')}
                  value={name}
                  disabled={readOnly}
                  onChange={(e) => setName(e.target.value)}
                />
              </Grid>
              <Grid size={{ xs: 12, sm: 4 }}>
                <TextField
                  fullWidth
                  label={t('settings:products.rate')}
                  value={interestRate}
                  disabled={readOnly}
                  onChange={(e) => setInterestRate(e.target.value)}
                />
              </Grid>
              <Grid size={{ xs: 12, sm: 4 }}>
                <FormControl fullWidth disabled={readOnly}>
                  <InputLabel>{t('settings:products.rateBasis')}</InputLabel>
                  <Select
                    label={t('settings:products.rateBasis')}
                    value={rateBasis}
                    onChange={(e) => setRateBasis(e.target.value as RateBasis)}
                  >
                    <MenuItem value="MONTHLY">{t('settings:products.monthly')}</MenuItem>
                    <MenuItem value="ANNUAL">{t('settings:products.annual')}</MenuItem>
                  </Select>
                </FormControl>
              </Grid>
              <Grid size={{ xs: 12, sm: 4 }}>
                <TextField
                  fullWidth
                  label={t('settings:products.effectiveFrom')}
                  type="date"
                  value={effectiveFrom}
                  disabled={readOnly}
                  slotProps={{ inputLabel: { shrink: true } }}
                  onChange={(e) => setEffectiveFrom(e.target.value)}
                />
              </Grid>
              <Grid size={{ xs: 12, sm: 3 }}>
                <TextField
                  fullWidth
                  label={t('settings:products.minAmount')}
                  value={minAmount}
                  disabled={readOnly}
                  helperText={formatMoney(minAmount)}
                  onChange={(e) => setMinAmount(e.target.value)}
                />
              </Grid>
              <Grid size={{ xs: 12, sm: 3 }}>
                <TextField
                  fullWidth
                  label={t('settings:products.maxAmount')}
                  value={maxAmount}
                  disabled={readOnly}
                  helperText={formatMoney(maxAmount)}
                  onChange={(e) => setMaxAmount(e.target.value)}
                />
              </Grid>
              <Grid size={{ xs: 12, sm: 3 }}>
                <TextField
                  fullWidth
                  label={t('settings:products.feePercent')}
                  value={processingFeePercent}
                  disabled={readOnly}
                  onChange={(e) => setProcessingFeePercent(e.target.value)}
                />
              </Grid>
              <Grid size={{ xs: 12, sm: 3 }}>
                <TextField
                  fullWidth
                  label={t('settings:products.gstPercent')}
                  value={feeGstPercent}
                  disabled={readOnly}
                  onChange={(e) => setFeeGstPercent(e.target.value)}
                />
              </Grid>
              <Grid size={{ xs: 12 }}>
                <Typography variant="body2" color="text.secondary" gutterBottom>
                  {t('settings:products.frequencies')}
                </Typography>
                <FormGroup row>
                  {frequencyChoices.map((freq) => (
                    <FormControlLabel
                      key={freq}
                      control={
                        <Checkbox
                          checked={allowedFrequencies.includes(freq)}
                          disabled={readOnly}
                          onChange={() => toggleFrequency(freq)}
                        />
                      }
                      label={freq}
                    />
                  ))}
                </FormGroup>
              </Grid>
              <Grid size={{ xs: 12 }}>
                <TextField
                  fullWidth
                  label={t('settings:products.description')}
                  value={description}
                  disabled={readOnly}
                  onChange={(e) => setDescription(e.target.value)}
                />
              </Grid>
              <Grid size={{ xs: 12 }}>
                <Stack direction="row" spacing={2} flexWrap="wrap">
                  <FormControlLabel
                    control={
                      <Switch
                        checked={isDefault}
                        disabled={readOnly}
                        onChange={(e) => setIsDefault(e.target.checked)}
                      />
                    }
                    label={t('settings:products.isDefault')}
                  />
                  <FormControlLabel
                    control={
                      <Switch
                        checked={active}
                        disabled={readOnly}
                        onChange={(e) => setActive(e.target.checked)}
                      />
                    }
                    label={t('settings:products.active')}
                  />
                  <FormControlLabel
                    control={
                      <Switch
                        checked={allowRateOverride}
                        disabled={readOnly}
                        onChange={(e) => setAllowRateOverride(e.target.checked)}
                      />
                    }
                    label={t('settings:products.allowRateOverride')}
                  />
                </Stack>
              </Grid>
            </Grid>
          </Box>

          <Divider />

          {/* Days and limits */}
          <Box>
            <Typography variant="subtitle1" fontWeight={600} gutterBottom>
              {t('settings:products.sections.daysAndLimits')}
            </Typography>
            <Grid container spacing={2}>
              <Grid size={{ xs: 6, sm: 2.4 }}>
                <TextField
                  fullWidth
                  label={t('settings:products.graceDays')}
                  value={graceDays}
                  disabled={readOnly}
                  onChange={(e) => setGraceDays(e.target.value)}
                />
              </Grid>
              <Grid size={{ xs: 6, sm: 2.4 }}>
                <TextField
                  fullWidth
                  label={t('settings:products.overdueAfterDays')}
                  value={overdueAfterDays}
                  disabled={readOnly}
                  onChange={(e) => setOverdueAfterDays(e.target.value)}
                />
              </Grid>
              <Grid size={{ xs: 6, sm: 2.4 }}>
                <TextField
                  fullWidth
                  label={t('settings:products.npaAfterDays')}
                  value={npaAfterDays}
                  disabled={readOnly}
                  onChange={(e) => setNpaAfterDays(e.target.value)}
                />
              </Grid>
              <Grid size={{ xs: 6, sm: 2.4 }}>
                <TextField
                  fullWidth
                  label={t('settings:products.backdateLimitDays')}
                  value={backdateLimitDays}
                  disabled={readOnly}
                  onChange={(e) => setBackdateLimitDays(e.target.value)}
                />
              </Grid>
              <Grid size={{ xs: 6, sm: 2.4 }}>
                <TextField
                  fullWidth
                  label={t('settings:products.foreclosureRebateCapPercent')}
                  value={foreclosureRebateCapPercent}
                  disabled={readOnly}
                  onChange={(e) => setForeclosureRebateCapPercent(e.target.value)}
                  inputProps={{ 'data-testid': 'product-rebate-cap-input' }}
                />
              </Grid>
              <Grid size={{ xs: 12, sm: 2.4 }}>
                <TextField
                  fullWidth
                  label={t('settings:products.maxActiveLoans')}
                  value={maxActiveLoans}
                  disabled={readOnly}
                  onChange={(e) => setMaxActiveLoans(e.target.value)}
                />
              </Grid>
              <Grid size={{ xs: 12 }}>
                <Stack direction="row" spacing={2} flexWrap="wrap">
                  <FormControlLabel
                    control={
                      <Switch
                        checked={skipSundays}
                        disabled={readOnly}
                        onChange={(e) => setSkipSundays(e.target.checked)}
                      />
                    }
                    label={t('settings:products.skipSundays')}
                  />
                  <FormControlLabel
                    control={
                      <Switch
                        checked={skipHolidays}
                        disabled={readOnly}
                        onChange={(e) => setSkipHolidays(e.target.checked)}
                      />
                    }
                    label={t('settings:products.skipHolidays')}
                  />
                </Stack>
                <Typography variant="caption" color="text.secondary">
                  {t('settings:products.decision3Hint')}
                </Typography>
              </Grid>
            </Grid>
          </Box>

          <Divider />

          {/* Amount ranges */}
          <Box>
            <Stack direction="row" justifyContent="space-between" alignItems="center" mb={1}>
              <Typography variant="subtitle1" fontWeight={600}>
                {t('settings:products.sections.ranges')}
              </Typography>
              {!readOnly && (
                <Button
                  size="small"
                  onClick={() =>
                    setRanges((prev) => [...prev, { minAmount: '', maxAmount: '', tenuresMonths: [12] }])
                  }
                >
                  {t('settings:actions.addRow')}
                </Button>
              )}
            </Stack>
            <Stack spacing={2}>
              {ranges.map((row, idx) => {
                const rowErr = rangeErrors.find((e) => e.rowIndex === idx);
                const errText = rowErr
                  ? t(`settings:products.errors.${rowErr.code}`, {
                      expected: rowErr.expected ? formatMoney(rowErr.expected) : '',
                    })
                  : undefined;

                return (
                  <Box
                    key={idx}
                    data-testid={`range-row-${idx}`}
                    sx={{ p: 1.5, border: '1px solid', borderColor: rowErr ? 'error.main' : 'divider', borderRadius: 1 }}
                  >
                    <Grid container spacing={1.5} alignItems="center">
                      <Grid size={{ xs: 12, sm: 4 }}>
                        <TextField
                          fullWidth
                          size="small"
                          label={t('settings:products.rangeFrom')}
                          inputProps={{ 'data-testid': `range-${idx}-min` }}
                          value={row.minAmount}
                          disabled={readOnly}
                          error={rowErr?.field === 'minAmount'}
                          helperText={rowErr?.field === 'minAmount' ? errText : undefined}
                          onChange={(e) =>
                            setRanges((prev) =>
                              prev.map((item, i) =>
                                i === idx ? { ...item, minAmount: e.target.value } : item,
                              ),
                            )
                          }
                        />
                      </Grid>
                      <Grid size={{ xs: 12, sm: 4 }}>
                        <TextField
                          fullWidth
                          size="small"
                          label={t('settings:products.rangeTo')}
                          inputProps={{ 'data-testid': `range-${idx}-max` }}
                          value={row.maxAmount}
                          disabled={readOnly}
                          error={rowErr?.field === 'maxAmount'}
                          helperText={rowErr?.field === 'maxAmount' ? errText : undefined}
                          onChange={(e) =>
                            setRanges((prev) =>
                              prev.map((item, i) =>
                                i === idx ? { ...item, maxAmount: e.target.value } : item,
                              ),
                            )
                          }
                        />
                      </Grid>
                      <Grid size={{ xs: 12, sm: 4 }}>
                        {!readOnly && ranges.length > 1 && (
                          <IconButton
                            aria-label={t('settings:actions.removeRow')}
                            onClick={() => setRanges((prev) => prev.filter((_, i) => i !== idx))}
                          >
                            <DeleteOutlineIcon />
                          </IconButton>
                        )}
                      </Grid>
                      <Grid size={{ xs: 12 }}>
                        <Typography variant="caption" color="text.secondary" display="block" mb={0.5}>
                          {t('settings:products.tenures')}
                        </Typography>
                        <Stack direction="row" spacing={0.5} flexWrap="wrap" useFlexGap>
                          {QUICK_TENURES.map((ten) => (
                            <Chip
                              key={ten}
                              size="small"
                              label={String(ten)}
                              color={row.tenuresMonths.includes(ten) ? 'primary' : 'default'}
                              variant={row.tenuresMonths.includes(ten) ? 'filled' : 'outlined'}
                              onClick={readOnly ? undefined : () => toggleTenure(idx, ten)}
                            />
                          ))}
                          {row.tenuresMonths
                            .filter((ten) => !QUICK_TENURES.includes(ten))
                            .map((ten) => (
                              <Chip
                                key={ten}
                                size="small"
                                label={String(ten)}
                                color="primary"
                                onDelete={readOnly ? undefined : () => toggleTenure(idx, ten)}
                              />
                            ))}
                        </Stack>
                        {!readOnly && (
                          <Stack direction="row" spacing={1} mt={1} alignItems="center">
                            <TextField
                              size="small"
                              label={t('settings:products.addTenure')}
                              value={tenureInputs[idx] ?? ''}
                              onChange={(e) =>
                                setTenureInputs((prev) => ({ ...prev, [idx]: e.target.value }))
                              }
                              sx={{ width: 160 }}
                            />
                            <Button size="small" onClick={() => addCustomTenure(idx)}>
                              {t('settings:actions.add')}
                            </Button>
                          </Stack>
                        )}
                        {rowErr?.field === 'tenuresMonths' && (
                          <Typography variant="caption" color="error">
                            {errText}
                          </Typography>
                        )}
                      </Grid>
                    </Grid>
                  </Box>
                );
              })}
            </Stack>
          </Box>

          <Divider />

          {/* Penalty */}
          <Box>
            <Stack direction="row" justifyContent="space-between" alignItems="center" mb={1}>
              <Typography variant="subtitle1" fontWeight={600}>
                {t('settings:products.sections.penalty')}
              </Typography>
              {!readOnly && ruleType === 'PER_DAY_SLAB' && (
                <Button
                  size="small"
                  onClick={() =>
                    setSlabs((prev) => [
                      ...prev,
                      { fromDay: '', toDay: '', amountPerDay: '', flatAmount: '' },
                    ])
                  }
                >
                  {t('settings:actions.addRow')}
                </Button>
              )}
            </Stack>
            <Grid container spacing={2}>
              <Grid size={{ xs: 12, sm: 4 }}>
                <FormControl fullWidth disabled={readOnly}>
                  <InputLabel>{t('settings:products.penaltyRuleType')}</InputLabel>
                  <Select
                    label={t('settings:products.penaltyRuleType')}
                    value={ruleType}
                    onChange={(e) => setRuleType(e.target.value as PenaltyRuleType)}
                  >
                    <MenuItem value="MONTHLY_FLAT">MONTHLY_FLAT</MenuItem>
                    <MenuItem value="PER_MISSED_INSTALMENT">PER_MISSED_INSTALMENT</MenuItem>
                    <MenuItem value="PER_DAY_SLAB">PER_DAY_SLAB</MenuItem>
                    <MenuItem value="NONE">NONE</MenuItem>
                  </Select>
                </FormControl>
              </Grid>
              {(ruleType === 'MONTHLY_FLAT' || ruleType === 'PER_MISSED_INSTALMENT') && (
                <Grid size={{ xs: 12, sm: 4 }}>
                  <TextField
                    fullWidth
                    label={t('settings:products.penaltyAmount')}
                    value={penaltyAmount}
                    disabled={readOnly}
                    onChange={(e) => setPenaltyAmount(e.target.value)}
                  />
                </Grid>
              )}
              <Grid size={{ xs: 6, sm: 4 }}>
                <TextField
                  fullWidth
                  label={t('settings:products.penaltyGraceDays')}
                  value={penaltyGraceDays}
                  disabled={readOnly}
                  onChange={(e) => setPenaltyGraceDays(e.target.value)}
                />
              </Grid>
              <Grid size={{ xs: 6, sm: 4 }}>
                <TextField
                  fullWidth
                  label={t('settings:products.penaltyCapAmount')}
                  value={penaltyCapAmount}
                  disabled={readOnly}
                  onChange={(e) => setPenaltyCapAmount(e.target.value)}
                />
              </Grid>
              <Grid size={{ xs: 6, sm: 4 }}>
                <TextField
                  fullWidth
                  label={t('settings:products.penaltyCapPercent')}
                  value={penaltyCapPercent}
                  disabled={readOnly}
                  onChange={(e) => setPenaltyCapPercent(e.target.value)}
                />
              </Grid>
              <Grid size={{ xs: 6, sm: 4 }}>
                <FormControlLabel
                  control={
                    <Switch
                      checked={stopAtEndDate}
                      disabled={readOnly}
                      onChange={(e) => setStopAtEndDate(e.target.checked)}
                    />
                  }
                  label={t('settings:products.penaltyStopAtEnd')}
                />
              </Grid>
            </Grid>

            {ruleType === 'PER_DAY_SLAB' && (
              <Stack spacing={1} mt={2}>
                {slabs.map((slab, idx) => (
                  <Grid container spacing={1} key={idx} alignItems="center">
                    <Grid size={{ xs: 3, sm: 2 }}>
                      <TextField
                        size="small"
                        fullWidth
                        label={t('settings:products.slabFromDay')}
                        inputProps={{ 'data-testid': `slab-${idx}-from` }}
                        value={slab.fromDay}
                        disabled={readOnly}
                        onChange={(e) =>
                          setSlabs((prev) =>
                            prev.map((s, i) => (i === idx ? { ...s, fromDay: e.target.value } : s)),
                          )
                        }
                      />
                    </Grid>
                    <Grid size={{ xs: 3, sm: 2 }}>
                      <TextField
                        size="small"
                        fullWidth
                        label={t('settings:products.slabToDay')}
                        inputProps={{ 'data-testid': `slab-${idx}-to` }}
                        value={slab.toDay}
                        disabled={readOnly}
                        onChange={(e) =>
                          setSlabs((prev) =>
                            prev.map((s, i) => (i === idx ? { ...s, toDay: e.target.value } : s)),
                          )
                        }
                      />
                    </Grid>
                    <Grid size={{ xs: 6, sm: 3 }}>
                      <TextField
                        size="small"
                        fullWidth
                        label={t('settings:products.slabAmountPerDay')}
                        inputProps={{ 'data-testid': `slab-${idx}-per-day` }}
                        value={slab.amountPerDay}
                        disabled={readOnly}
                        onChange={(e) =>
                          setSlabs((prev) =>
                            prev.map((s, i) =>
                              i === idx ? { ...s, amountPerDay: e.target.value } : s,
                            ),
                          )
                        }
                      />
                    </Grid>
                    <Grid size={{ xs: 6, sm: 3 }}>
                      <TextField
                        size="small"
                        fullWidth
                        label={t('settings:products.slabFlatAmount')}
                        inputProps={{ 'data-testid': `slab-${idx}-flat` }}
                        value={slab.flatAmount}
                        disabled={readOnly}
                        onChange={(e) =>
                          setSlabs((prev) =>
                            prev.map((s, i) =>
                              i === idx ? { ...s, flatAmount: e.target.value } : s,
                            ),
                          )
                        }
                      />
                    </Grid>
                    <Grid size={{ xs: 6, sm: 2 }}>
                      {!readOnly && (
                        <IconButton
                          aria-label={t('settings:actions.removeRow')}
                          onClick={() => setSlabs((prev) => prev.filter((_, i) => i !== idx))}
                        >
                          <DeleteOutlineIcon />
                        </IconButton>
                      )}
                    </Grid>
                  </Grid>
                ))}
              </Stack>
            )}
          </Box>

          <Divider />

          {/* Documents */}
          <Box>
            <Stack direction="row" justifyContent="space-between" alignItems="center" mb={1}>
              <Typography variant="subtitle1" fontWeight={600}>
                {t('settings:products.sections.documents')}
              </Typography>
              {!readOnly && (
                <Button
                  size="small"
                  onClick={() =>
                    setDocuments((prev) => [
                      ...prev,
                      {
                        stageCode: stageOptions[0]?.code ?? 'APPLY',
                        documentType: docTypeOptions[0]?.code ?? 'AADHAAR',
                        appliesTo: appliesToOptions[0],
                        mandatory: true,
                      },
                    ])
                  }
                >
                  {t('settings:actions.addRow')}
                </Button>
              )}
            </Stack>
            <Stack spacing={1}>
              {documents.map((doc, idx) => {
                const rowStageOptions = stageOptions.some((o) => o.code === doc.stageCode)
                  ? stageOptions
                  : [...stageOptions, { code: doc.stageCode, label: doc.stageCode }];
                const rowDocTypeOptions = docTypeOptions.some((o) => o.code === doc.documentType)
                  ? docTypeOptions
                  : [...docTypeOptions, { code: doc.documentType, label: doc.documentType }];
                return (
                <Grid container spacing={1} key={idx} alignItems="center">
                  <Grid size={{ xs: 6, sm: 3 }}>
                    <FormControl fullWidth size="small" disabled={readOnly}>
                      <InputLabel id={`doc-stage-label-${idx}`}>
                        {t('settings:products.docStage')}
                      </InputLabel>
                      <Select
                        labelId={`doc-stage-label-${idx}`}
                        label={t('settings:products.docStage')}
                        value={doc.stageCode}
                        data-testid={`doc-${idx}-stage`}
                        onChange={(e) =>
                          setDocuments((prev) =>
                            prev.map((d, i) =>
                              i === idx ? { ...d, stageCode: e.target.value } : d,
                            ),
                          )
                        }
                      >
                        {rowStageOptions.map((opt) => (
                          <MenuItem key={opt.code} value={opt.code}>
                            {opt.label}
                          </MenuItem>
                        ))}
                      </Select>
                    </FormControl>
                  </Grid>
                  <Grid size={{ xs: 6, sm: 3 }}>
                    <FormControl fullWidth size="small" disabled={readOnly}>
                      <InputLabel id={`doc-type-label-${idx}`}>
                        {t('settings:products.docType')}
                      </InputLabel>
                      <Select
                        labelId={`doc-type-label-${idx}`}
                        label={t('settings:products.docType')}
                        value={doc.documentType}
                        data-testid={`doc-${idx}-type`}
                        onChange={(e) =>
                          setDocuments((prev) =>
                            prev.map((d, i) =>
                              i === idx ? { ...d, documentType: e.target.value } : d,
                            ),
                          )
                        }
                      >
                        {rowDocTypeOptions.map((opt) => (
                          <MenuItem key={opt.code} value={opt.code}>
                            {opt.label}
                          </MenuItem>
                        ))}
                      </Select>
                    </FormControl>
                  </Grid>
                  <Grid size={{ xs: 6, sm: 3 }}>
                    <FormControl fullWidth size="small" disabled={readOnly}>
                      <InputLabel>{t('settings:products.docAppliesTo')}</InputLabel>
                      <Select
                        label={t('settings:products.docAppliesTo')}
                        value={doc.appliesTo}
                        onChange={(e) =>
                          setDocuments((prev) =>
                            prev.map((d, i) =>
                              i === idx
                                ? { ...d, appliesTo: e.target.value as DocumentAppliesTo }
                                : d,
                            ),
                          )
                        }
                      >
                        {appliesToOptions.map((opt) => (
                          <MenuItem key={opt} value={opt}>
                            {opt}
                          </MenuItem>
                        ))}
                      </Select>
                    </FormControl>
                  </Grid>
                  <Grid size={{ xs: 4, sm: 2 }}>
                    <FormControlLabel
                      control={
                        <Checkbox
                          checked={doc.mandatory}
                          disabled={readOnly}
                          onChange={(e) =>
                            setDocuments((prev) =>
                              prev.map((d, i) =>
                                i === idx ? { ...d, mandatory: e.target.checked } : d,
                              ),
                            )
                          }
                        />
                      }
                      label={t('settings:products.docMandatory')}
                    />
                  </Grid>
                  <Grid size={{ xs: 2, sm: 1 }}>
                    {!readOnly && (
                      <IconButton
                        aria-label={t('settings:actions.removeRow')}
                        onClick={() => setDocuments((prev) => prev.filter((_, i) => i !== idx))}
                      >
                        <DeleteOutlineIcon />
                      </IconButton>
                    )}
                  </Grid>
                </Grid>
                );
              })}
            </Stack>
          </Box>
        </Stack>
      </DialogContent>
      <DialogActions>
        <Button onClick={onClose}>
          {readOnly ? t('settings:actions.close') : t('settings:actions.cancel')}
        </Button>
        {!readOnly && (
          <Button variant="contained" disabled={!canSave} onClick={handleSave}>
            {t('settings:actions.save')}
          </Button>
        )}
      </DialogActions>
    </Dialog>
  );
}
