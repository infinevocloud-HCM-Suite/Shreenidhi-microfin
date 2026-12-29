import { useEffect, useMemo, useState } from 'react';
import AddIcon from '@mui/icons-material/Add';
import DeleteOutlineIcon from '@mui/icons-material/DeleteOutline';
import {
  Alert,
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
  IconButton,
  InputLabel,
  MenuItem,
  Paper,
  Select,
  Stack,
  TextField,
  Typography,
} from '@mui/material';
import { useTranslation } from 'react-i18next';
import { toApiError } from '../../../shared/api/client';
import { resolveErrorMessage } from '../../../shared/api/errorMessage';
import { useNotify } from '../../../shared/feedback/useNotify';
import { FileUploadField, type FileFieldValue } from '../../../shared/files/FileUploadField';
import { useDocumentPreview } from '../../../shared/files/useDocumentPreview';
import { useMyBranches } from '../../../shared/filters/useMyBranches';
import { useCan } from '../../core/auth/useCan';
import { QuoteBox } from '../../ledger/quote/QuoteBox';
import { useQuote } from '../../ledger/quote/useQuote';
import {
  customersApi,
  type CustomerFileResponse,
  type CustomerSummary,
} from '../customers/customersApi';
import { pipelineApi, type LookupValueDto, type ProductOption } from './pipelineApi';
import type {
  BusinessApplicationDetail,
  GuarantorInput,
  RateBasis,
  RepaymentFrequency,
} from './types';

interface Props {
  open: boolean;
  editing: BusinessApplicationDetail | null;
  onClose: () => void;
  onSaved: (detail: BusinessApplicationDetail) => Promise<void>;
  onConflict?: () => Promise<void>;
}

const EMPTY_GUARANTOR: GuarantorInput = {
  name: '',
  phone: '',
  aadhaarNumber: '',
  panNumber: '',
  relation: 'SPOUSE',
  relationOther: '',
  occupation: '',
  address: '',
};

export function ApplyStageForm({ open, editing, onClose, onSaved, onConflict }: Props) {
  const { t } = useTranslation(['pipeline', 'errors']);
  const notify = useNotify();
  const openPreview = useDocumentPreview();
  const canOverrideRate = useCan('loan.rate.override');
  const { branches } = useMyBranches('pipeline.apply.act', open);

  const [products, setProducts] = useState<ProductOption[]>([]);
  const [relations, setRelations] = useState<LookupValueDto[]>([]);
  const [lookupQuery, setLookupQuery] = useState('');
  const [customer, setCustomer] = useState<CustomerSummary | null>(null);
  const [customerFiles, setCustomerFiles] = useState<CustomerFileResponse[]>([]);
  const [customerId, setCustomerId] = useState<number | null>(editing?.customerId ?? null);
  const [branchId, setBranchId] = useState<number | ''>(editing?.branchId ?? '');
  const [productId, setProductId] = useState<number | ''>(editing?.productId ?? '');
  const [requestedAmount, setRequestedAmount] = useState(
    editing ? String(editing.requestedAmount) : ''
  );
  const [tenureMonths, setTenureMonths] = useState<number | ''>(editing?.tenureMonths ?? '');
  const [frequency, setFrequency] = useState<RepaymentFrequency>(
    editing?.repaymentFrequency ?? 'DAILY'
  );
  const [overrideRate, setOverrideRate] = useState(
    editing ? String(editing.interestRate) : ''
  );
  const [rateBasis, setRateBasis] = useState<RateBasis>(editing?.rateBasis ?? 'MONTHLY');
  const [loanPurpose, setLoanPurpose] = useState(editing?.loanPurpose ?? '');
  const [shopAddress, setShopAddress] = useState(editing?.shopAddress ?? '');
  const [yearsInBusiness, setYearsInBusiness] = useState(
    editing?.yearsInBusiness != null ? String(editing.yearsInBusiness) : ''
  );
  const [monthlyIncome, setMonthlyIncome] = useState(
    editing?.monthlyIncome != null ? String(editing.monthlyIncome) : ''
  );
  const [hasExistingLoan, setHasExistingLoan] = useState(editing?.hasExistingLoan ?? false);
  const [existingLoanAmount, setExistingLoanAmount] = useState(
    editing?.existingLoanAmount != null ? String(editing.existingLoanAmount) : ''
  );
  const [existingLoanProvider, setExistingLoanProvider] = useState(
    editing?.existingLoanProvider ?? ''
  );
  const [existingLoanEndDate, setExistingLoanEndDate] = useState(
    editing?.existingLoanEndDate ?? ''
  );
  const [termsAccepted, setTermsAccepted] = useState(editing?.termsAccepted ?? true);
  const [guarantors, setGuarantors] = useState<GuarantorInput[]>(
    editing && editing.guarantors.length > 0
      ? editing.guarantors.map((g) => ({
          name: g.name,
          phone: g.phone,
          aadhaarNumber: g.aadhaarNumber,
          panNumber: g.panNumber ?? '',
          relation: g.relation,
          relationOther: g.relationOther ?? '',
          occupation: g.occupation ?? '',
          address: g.address ?? '',
        }))
      : [{ ...EMPTY_GUARANTOR }]
  );
  const [guarantorFiles, setGuarantorFiles] = useState<Record<number, FileFieldValue>>({});
  const [createdApp, setCreatedApp] = useState<BusinessApplicationDetail | null>(null);
  const [submitting, setSubmitting] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [conflict, setConflict] = useState(false);

  useEffect(() => {
    if (!open) return;
    setError(null);
    setConflict(false);
    setLookupQuery('');
    setCustomer(null);
    setCustomerFiles([]);
    setCustomerId(editing?.customerId ?? null);
    setBranchId(editing?.branchId ?? '');
    setProductId(editing?.productId ?? '');
    setRequestedAmount(editing ? String(editing.requestedAmount) : '');
    setTenureMonths(editing?.tenureMonths ?? '');
    setFrequency(editing?.repaymentFrequency ?? 'DAILY');
    setOverrideRate(editing ? String(editing.interestRate) : '');
    setRateBasis(editing?.rateBasis ?? 'MONTHLY');
    setLoanPurpose(editing?.loanPurpose ?? '');
    setShopAddress(editing?.shopAddress ?? '');
    setYearsInBusiness(editing?.yearsInBusiness != null ? String(editing.yearsInBusiness) : '');
    setMonthlyIncome(editing?.monthlyIncome != null ? String(editing.monthlyIncome) : '');
    setHasExistingLoan(editing?.hasExistingLoan ?? false);
    setExistingLoanAmount(editing?.existingLoanAmount != null ? String(editing.existingLoanAmount) : '');
    setExistingLoanProvider(editing?.existingLoanProvider ?? '');
    setExistingLoanEndDate(editing?.existingLoanEndDate ?? '');
    setTermsAccepted(editing?.termsAccepted ?? true);
    setGuarantors(
      editing && editing.guarantors.length > 0
        ? editing.guarantors.map((g) => ({
            name: g.name,
            phone: g.phone,
            aadhaarNumber: g.aadhaarNumber,
            panNumber: g.panNumber ?? '',
            relation: g.relation,
            relationOther: g.relationOther ?? '',
            occupation: g.occupation ?? '',
            address: g.address ?? '',
          }))
        : [{ ...EMPTY_GUARANTOR }]
    );
    setGuarantorFiles({});
    setCreatedApp(null);
  }, [open, editing]);

  useEffect(() => {
    if (!open) return;
    let active = true;
    pipelineApi
      .listProducts()
      .then((list) => {
        if (!active) return;
        setProducts(list);
        if (!editing && list.length > 0) {
          const def = list.find((p) => p.isDefault) ?? list[0];
          setProductId((prev) => (prev === '' ? def.id : prev));
          if (def.allowedFrequencies.length > 0) {
            setFrequency((prev) =>
              def.allowedFrequencies.includes(prev) ? prev : def.allowedFrequencies[0]
            );
          }
        }
      })
      .catch((err) => {
        if (active) setError(resolveErrorMessage(toApiError(err), t));
      });
    pipelineApi
      .lookupValues('RELATION')
      .then((list) => {
        if (active) setRelations(list);
      })
      .catch((err) => {
        if (active) setError(resolveErrorMessage(toApiError(err), t));
      });
    return () => {
      active = false;
    };
  }, [open, editing, t]);

  useEffect(() => {
    if (open && !editing && branchId === '' && branches.length > 0) {
      setBranchId(branches[0].id);
    }
  }, [open, editing, branchId, branches]);

  const selectedProduct = useMemo(
    () => products.find((p) => p.id === productId) ?? null,
    [products, productId]
  );

  const allowedTenures = useMemo(() => {
    if (!selectedProduct) return [];
    const amt = Number(requestedAmount);
    const matched = Number.isFinite(amt)
      ? selectedProduct.ranges?.find((r) => amt >= Number(r.minAmount) && amt <= Number(r.maxAmount))
      : undefined;
    if (matched && matched.tenuresMonths.length > 0) {
      return [...matched.tenuresMonths].sort((a, b) => a - b);
    }
    const all = new Set<number>();
    for (const r of selectedProduct.ranges ?? []) {
      for (const ten of r.tenuresMonths) all.add(ten);
    }
    return [...all].sort((a, b) => a - b);
  }, [selectedProduct, requestedAmount]);

  const allowedFrequencies = useMemo(
    () => selectedProduct?.allowedFrequencies ?? [],
    [selectedProduct]
  );

  useEffect(() => {
    if (allowedFrequencies.length > 0 && !allowedFrequencies.includes(frequency)) {
      setFrequency(allowedFrequencies[0]);
    }
  }, [allowedFrequencies, frequency]);

  const amountNumber = Number(requestedAmount);
  const amountOutOfRange =
    Boolean(selectedProduct) &&
    requestedAmount.trim() !== '' &&
    (!Number.isFinite(amountNumber) ||
      amountNumber < Number(selectedProduct!.minAmount) ||
      amountNumber > Number(selectedProduct!.maxAmount));

  const showRateOverride = Boolean(canOverrideRate && selectedProduct?.allowRateOverride);
  const customerInactive = Boolean(!editing && customer && customer.status !== 'ACTIVE');

  useEffect(() => {
    if (tenureMonths !== '' && !allowedTenures.includes(Number(tenureMonths))) {
      setTenureMonths('');
    }
  }, [allowedTenures, tenureMonths]);

  const quoteReq = useMemo(() => {
    const amt = Number(requestedAmount);
    if (!productId || !Number.isFinite(amt) || amt <= 0 || !tenureMonths) {
      return null;
    }
    return {
      productId: Number(productId),
      amount: amt,
      tenureMonths: Number(tenureMonths),
      frequency,
      ...(showRateOverride && overrideRate
        ? { interestRate: Number(overrideRate), rateBasis }
        : {}),
    };
  }, [productId, requestedAmount, tenureMonths, frequency, showRateOverride, overrideRate, rateBasis]);

  const { quote, loading: quoteLoading, error: quoteError } = useQuote(quoteReq);

  async function handleLookup() {
    const trimmed = lookupQuery.trim();
    if (!trimmed) return;
    setError(null);
    try {
      const isAadhaar = /^\d{12}$/.test(trimmed);
      const found = await customersApi.lookup(isAadhaar ? { aadhaar: trimmed } : { phone: trimmed });
      if (!found.found || !found.inScope || !found.customer) {
        setCustomer(null);
        setCustomerFiles([]);
        setCustomerId(null);
        setError(t('pipeline:apply.customerIneligible'));
        return;
      }
      setCustomer(found.customer);
      setCustomerId(found.customer.id);
      if (found.customer.branchId) {
        setBranchId(found.customer.branchId);
      }
      if (found.customer.status !== 'ACTIVE') {
        setError(t('pipeline:apply.customerNotActive'));
      }
      customersApi
        .listFiles(found.customer.id, false)
        .then((list) => setCustomerFiles(list.filter((f) => f.active)))
        .catch(() => setCustomerFiles([]));
    } catch (err) {
      setCustomer(null);
      setCustomerFiles([]);
      setError(resolveErrorMessage(toApiError(err), t));
    }
  }

  async function handleSubmit() {
    if (!customerId || !branchId || !productId || !tenureMonths || customerInactive) return;
    setSubmitting(true);
    setError(null);
    try {
      const payload = {
        customerId,
        branchId: Number(branchId),
        productId: Number(productId),
        requestedAmount: Number(requestedAmount),
        tenureMonths: Number(tenureMonths),
        repaymentFrequency: frequency,
        ...(showRateOverride && overrideRate
          ? { interestRate: Number(overrideRate), rateBasis }
          : {}),
        loanPurpose: loanPurpose.trim() || undefined,
        shopAddress: shopAddress.trim() || undefined,
        yearsInBusiness: yearsInBusiness ? Number(yearsInBusiness) : undefined,
        monthlyIncome: monthlyIncome ? Number(monthlyIncome) : undefined,
        hasExistingLoan,
        existingLoanAmount: hasExistingLoan && existingLoanAmount ? Number(existingLoanAmount) : undefined,
        existingLoanProvider: hasExistingLoan ? existingLoanProvider.trim() || undefined : undefined,
        existingLoanEndDate: hasExistingLoan ? existingLoanEndDate || undefined : undefined,
        termsAccepted,
        guarantors: guarantors.map((g) => ({
          ...g,
          panNumber: g.panNumber?.trim() || undefined,
          relationOther: g.relationOther?.trim() || undefined,
          occupation: g.occupation?.trim() || undefined,
          address: g.address?.trim() || undefined,
        })),
      };

      const target = editing ?? createdApp;
      const saved = target
        ? createdApp && !editing
          ? createdApp
          : await pipelineApi.update(target.id, { ...payload, version: target.version })
        : await pipelineApi.create(payload);

      if (!editing && !createdApp) {
        setCreatedApp(saved);
      }

      const failedIndices: number[] = [];
      for (const [idxStr, fileVal] of Object.entries(guarantorFiles)) {
        if (fileVal instanceof File) {
          const idx = Number(idxStr);
          const g = saved.guarantors[idx];
          if (g) {
            try {
              await pipelineApi.uploadFile(saved.id, 'GUARANTOR', 'AADHAAR', fileVal, g.id);
              setGuarantorFiles((prev) => {
                const next = { ...prev };
                delete next[idx];
                return next;
              });
            } catch (uploadErr) {
              failedIndices.push(idx);
              setError(resolveErrorMessage(toApiError(uploadErr), t));
            }
          }
        }
      }
      if (failedIndices.length > 0) {
        return;
      }

      setCreatedApp(null);
      notify.success(
        t(editing ? 'pipeline:apply.updated' : 'pipeline:apply.created', {
          number: saved.applicationNumber,
        })
      );
      await onSaved(saved);
    } catch (err) {
      const apiErr = toApiError(err);
      if (apiErr.status === 409 && editing && onConflict) {
        setConflict(true);
        return;
      }
      setError(resolveErrorMessage(apiErr, t));
    } finally {
      setSubmitting(false);
    }
  }

  return (
    <Dialog open={open} onClose={onClose} maxWidth="md" fullWidth>
      <DialogTitle>
        {editing ? t('pipeline:apply.editTitle') : t('pipeline:apply.createTitle')}
      </DialogTitle>
      <DialogContent dividers>
        <Stack spacing={2}>
          {error && <Alert severity="error">{error}</Alert>}
          {conflict && (
            <Alert
              severity="warning"
              data-testid="apply-conflict-alert"
              action={
                onConflict && (
                  <Button
                    color="inherit"
                    size="small"
                    onClick={async () => {
                      setConflict(false);
                      await onConflict();
                    }}
                  >
                    {t('pipeline:drawer.reload')}
                  </Button>
                )
              }
            >
              {t('pipeline:drawer.staleConflict')}
            </Alert>
          )}

          {!editing && (
            <Stack direction={{ xs: 'column', sm: 'row' }} spacing={1} alignItems={{ sm: 'center' }}>
              <TextField
                size="small"
                label={t('pipeline:apply.lookupLabel')}
                value={lookupQuery}
                onChange={(e) => setLookupQuery(e.target.value)}
                fullWidth
                data-testid="apply-customer-lookup"
              />
              <Button variant="outlined" onClick={handleLookup} data-testid="apply-customer-lookup-btn">
                {t('pipeline:apply.lookupButton')}
              </Button>
            </Stack>
          )}

          {customer && (
            <Alert severity={customer.status === 'ACTIVE' ? 'info' : 'error'} data-testid="apply-customer-alert">
              {t('pipeline:apply.customerSelected', {
                name: customer.name,
                number: customer.customerNumber,
                status: customer.status,
              })}
            </Alert>
          )}

          {((!editing && customerFiles.length > 0) || (editing && editing.applicantFiles.length > 0)) && (
            <Stack spacing={0.5} data-testid="apply-kyc-files">
              <Typography variant="caption" color="text.secondary" fontWeight={600}>
                {t('pipeline:apply.applicantKycFiles')}
              </Typography>
              <Stack direction="row" spacing={1} flexWrap="wrap" useFlexGap>
                {editing
                  ? editing.applicantFiles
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
                                getLink: () => pipelineApi.fileLink(editing.id, f.id, f.source),
                              },
                            ])
                          }
                        />
                      ))
                  : customerFiles.map((f) => (
                      <Chip
                        key={f.id}
                        size="small"
                        label={`${f.fileType}: ${f.fileName}`}
                        onClick={() =>
                          customer &&
                          openPreview([
                            {
                              id: f.id,
                              fileName: f.fileName,
                              contentType: f.contentType,
                              getLink: () => customersApi.fileLink(customer.id, f.id),
                            },
                          ])
                        }
                      />
                    ))}
              </Stack>
            </Stack>
          )}

          <Stack direction={{ xs: 'column', sm: 'row' }} spacing={1.5}>
            <FormControl size="small" fullWidth>
              <InputLabel>{t('pipeline:apply.branch')}</InputLabel>
              <Select
                label={t('pipeline:apply.branch')}
                value={branchId}
                onChange={(e) => setBranchId(e.target.value as number)}
              >
                {branches.map((b) => (
                  <MenuItem key={b.id} value={b.id}>
                    {b.name}
                  </MenuItem>
                ))}
              </Select>
            </FormControl>

            <FormControl size="small" fullWidth>
              <InputLabel>{t('pipeline:apply.product')}</InputLabel>
              <Select
                label={t('pipeline:apply.product')}
                value={productId}
                onChange={(e) => setProductId(e.target.value as number)}
              >
                {products.map((p) => (
                  <MenuItem key={p.id} value={p.id}>
                    {p.name}
                  </MenuItem>
                ))}
              </Select>
            </FormControl>
          </Stack>

          <Stack direction={{ xs: 'column', sm: 'row' }} spacing={1.5}>
            <TextField
              size="small"
              type="number"
              label={t('pipeline:apply.amount')}
              value={requestedAmount}
              onChange={(e) => setRequestedAmount(e.target.value)}
              error={amountOutOfRange}
              helperText={
                selectedProduct && amountOutOfRange
                  ? t('pipeline:apply.amountRangeError', {
                      min: selectedProduct.minAmount,
                      max: selectedProduct.maxAmount,
                    })
                  : undefined
              }
              inputProps={
                selectedProduct
                  ? { min: selectedProduct.minAmount, max: selectedProduct.maxAmount }
                  : undefined
              }
              fullWidth
            />
            <FormControl size="small" fullWidth>
              <InputLabel id="apply-tenure-label">{t('pipeline:apply.tenure')}</InputLabel>
              <Select
                labelId="apply-tenure-label"
                label={t('pipeline:apply.tenure')}
                value={tenureMonths}
                onChange={(e) => setTenureMonths(e.target.value as number)}
              >
                {allowedTenures.map((ten) => (
                  <MenuItem key={ten} value={ten}>
                    {t('pipeline:drawer.tenureMonthsLong', { count: ten })}
                  </MenuItem>
                ))}
              </Select>
            </FormControl>
            <FormControl size="small" fullWidth>
              <InputLabel>{t('pipeline:apply.frequency')}</InputLabel>
              <Select
                label={t('pipeline:apply.frequency')}
                value={frequency}
                onChange={(e) => setFrequency(e.target.value as RepaymentFrequency)}
              >
                {allowedFrequencies.map((f) => (
                  <MenuItem key={f} value={f}>
                    {t(`pipeline:apply.frequency${f}`)}
                  </MenuItem>
                ))}
              </Select>
            </FormControl>
          </Stack>

          {showRateOverride && (
            <Stack direction={{ xs: 'column', sm: 'row' }} spacing={1.5} data-testid="rate-override-fields">
              <TextField
                size="small"
                type="number"
                label={t('pipeline:apply.overrideRate')}
                value={overrideRate}
                onChange={(e) => setOverrideRate(e.target.value)}
                fullWidth
              />
              <FormControl size="small" fullWidth>
                <InputLabel>{t('pipeline:apply.rateBasis')}</InputLabel>
                <Select
                  label={t('pipeline:apply.rateBasis')}
                  value={rateBasis}
                  onChange={(e) => setRateBasis(e.target.value as RateBasis)}
                >
                  <MenuItem value="MONTHLY">{t('pipeline:apply.rateBasisMONTHLY')}</MenuItem>
                  <MenuItem value="ANNUAL">{t('pipeline:apply.rateBasisANNUAL')}</MenuItem>
                </Select>
              </FormControl>
            </Stack>
          )}

          <QuoteBox quote={quote} loading={quoteLoading} error={quoteError} />

          <Stack direction={{ xs: 'column', sm: 'row' }} spacing={1.5}>
            <TextField
              size="small"
              label={t('pipeline:apply.loanPurpose')}
              value={loanPurpose}
              onChange={(e) => setLoanPurpose(e.target.value)}
              fullWidth
            />
            <TextField
              size="small"
              label={t('pipeline:apply.shopAddress')}
              value={shopAddress}
              onChange={(e) => setShopAddress(e.target.value)}
              fullWidth
            />
          </Stack>

          <Stack direction={{ xs: 'column', sm: 'row' }} spacing={1.5}>
            <TextField
              size="small"
              type="number"
              label={t('pipeline:apply.yearsInBusiness')}
              value={yearsInBusiness}
              onChange={(e) => setYearsInBusiness(e.target.value)}
              fullWidth
            />
            <TextField
              size="small"
              type="number"
              label={t('pipeline:apply.monthlyIncome')}
              value={monthlyIncome}
              onChange={(e) => setMonthlyIncome(e.target.value)}
              fullWidth
            />
          </Stack>

          <FormControlLabel
            control={<Checkbox checked={hasExistingLoan} onChange={(e) => setHasExistingLoan(e.target.checked)} />}
            label={t('pipeline:apply.hasExistingLoan')}
          />

          {hasExistingLoan && (
            <Stack direction={{ xs: 'column', sm: 'row' }} spacing={1.5}>
              <TextField
                size="small"
                type="number"
                label={t('pipeline:apply.existingLoanAmount')}
                value={existingLoanAmount}
                onChange={(e) => setExistingLoanAmount(e.target.value)}
                fullWidth
              />
              <TextField
                size="small"
                label={t('pipeline:apply.existingLoanProvider')}
                value={existingLoanProvider}
                onChange={(e) => setExistingLoanProvider(e.target.value)}
                fullWidth
              />
              <TextField
                size="small"
                type="date"
                label={t('pipeline:apply.existingLoanEndDate')}
                value={existingLoanEndDate}
                onChange={(e) => setExistingLoanEndDate(e.target.value)}
                InputLabelProps={{ shrink: true }}
                fullWidth
              />
            </Stack>
          )}

          <Divider />

          <Stack direction="row" justifyContent="space-between" alignItems="center">
            <Typography variant="subtitle1" fontWeight={600}>
              {t('pipeline:apply.guarantorsTitle')}
            </Typography>
            {guarantors.length < 2 && (
              <Button
                size="small"
                startIcon={<AddIcon />}
                onClick={() => setGuarantors((prev) => [...prev, { ...EMPTY_GUARANTOR }])}
              >
                {t('pipeline:apply.addGuarantor')}
              </Button>
            )}
          </Stack>

          {guarantors.map((g, idx) => (
            <Paper key={idx} variant="outlined" sx={{ p: 1.5 }}>
              <Stack spacing={1.5}>
                <Stack direction="row" justifyContent="space-between" alignItems="center">
                  <Typography variant="body2" fontWeight={600}>
                    {t('pipeline:apply.guarantorHeading', { index: idx + 1 })}
                  </Typography>
                  {guarantors.length > 1 && (
                    <IconButton
                      size="small"
                      aria-label={t('pipeline:apply.removeGuarantor')}
                      onClick={() => setGuarantors((prev) => prev.filter((_, i) => i !== idx))}
                    >
                      <DeleteOutlineIcon fontSize="small" />
                    </IconButton>
                  )}
                </Stack>
                <Stack direction={{ xs: 'column', sm: 'row' }} spacing={1.5}>
                  <TextField
                    size="small"
                    label={t('pipeline:apply.guarantorName')}
                    value={g.name}
                    onChange={(e) =>
                      setGuarantors((prev) =>
                        prev.map((item, i) => (i === idx ? { ...item, name: e.target.value } : item))
                      )
                    }
                    fullWidth
                  />
                  <TextField
                    size="small"
                    label={t('pipeline:apply.guarantorPhone')}
                    value={g.phone}
                    onChange={(e) =>
                      setGuarantors((prev) =>
                        prev.map((item, i) => (i === idx ? { ...item, phone: e.target.value } : item))
                      )
                    }
                    fullWidth
                  />
                  <TextField
                    size="small"
                    label={t('pipeline:apply.guarantorAadhaar')}
                    value={g.aadhaarNumber}
                    onChange={(e) =>
                      setGuarantors((prev) =>
                        prev.map((item, i) =>
                          i === idx ? { ...item, aadhaarNumber: e.target.value } : item
                        )
                      )
                    }
                    fullWidth
                  />
                </Stack>
                <Stack direction={{ xs: 'column', sm: 'row' }} spacing={1.5}>
                  <FormControl size="small" fullWidth>
                    <InputLabel>{t('pipeline:apply.guarantorRelation')}</InputLabel>
                    <Select
                      label={t('pipeline:apply.guarantorRelation')}
                      value={g.relation}
                      onChange={(e) =>
                        setGuarantors((prev) =>
                          prev.map((item, i) =>
                            i === idx ? { ...item, relation: e.target.value } : item
                          )
                        )
                      }
                    >
                      {relations.map((r) => (
                        <MenuItem key={r.code} value={r.code}>
                          {r.label}
                        </MenuItem>
                      ))}
                    </Select>
                  </FormControl>
                  <TextField
                    size="small"
                    label={t('pipeline:apply.guarantorPan')}
                    value={g.panNumber ?? ''}
                    onChange={(e) =>
                      setGuarantors((prev) =>
                        prev.map((item, i) =>
                          i === idx ? { ...item, panNumber: e.target.value } : item
                        )
                      )
                    }
                    fullWidth
                  />
                  <TextField
                    size="small"
                    label={t('pipeline:apply.guarantorAddress')}
                    value={g.address ?? ''}
                    onChange={(e) =>
                      setGuarantors((prev) =>
                        prev.map((item, i) =>
                          i === idx ? { ...item, address: e.target.value } : item
                        )
                      )
                    }
                    fullWidth
                  />
                </Stack>
                <FileUploadField
                  label={t('pipeline:apply.guarantorFiles')}
                  value={guarantorFiles[idx] ?? null}
                  onChange={(val) => setGuarantorFiles((prev) => ({ ...prev, [idx]: val }))}
                />
              </Stack>
            </Paper>
          ))}

          <FormControlLabel
            control={<Checkbox checked={termsAccepted} onChange={(e) => setTermsAccepted(e.target.checked)} />}
            label={t('pipeline:apply.termsAccepted')}
          />
        </Stack>
      </DialogContent>
      <DialogActions>
        <Button onClick={onClose}>{t('common:cancel', { defaultValue: 'Cancel' })}</Button>
        <Button
          variant="contained"
          onClick={handleSubmit}
          disabled={
            submitting ||
            !customerId ||
            !branchId ||
            !productId ||
            !tenureMonths ||
            !requestedAmount.trim() ||
            amountOutOfRange ||
            customerInactive
          }
          data-testid="submit-apply-form"
        >
          {editing ? t('pipeline:apply.resubmit') : t('pipeline:apply.submit')}
        </Button>
      </DialogActions>
    </Dialog>
  );
}
