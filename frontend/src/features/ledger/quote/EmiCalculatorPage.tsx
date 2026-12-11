import { useEffect, useMemo, useState } from 'react';
import {
  Alert,
  Button,
  Card,
  CardContent,
  FormControlLabel,
  LinearProgress,
  MenuItem,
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
} from '@mui/material';
import { useTranslation } from 'react-i18next';
import { toApiError } from '../../../shared/api/client';
import { resolveErrorMessage } from '../../../shared/api/errorMessage';
import { dayjs, formatDate, formatMoney, toApiDate } from '../../../shared/format';
import { useCan } from '../../core/auth/useCan';
import type { RateBasis, RepaymentFrequency } from '../../core/settings/api';
import { QuoteBox } from './QuoteBox';
import { quoteApi, type OfferedProduct, type QuoteRequest } from './quoteApi';
import { resolveTenuresForAmount, useQuote } from './useQuote';

export function EmiCalculatorPage() {
  const { t } = useTranslation(['quote', 'errors']);
  const canOverrideRate = useCan('loan.rate.override');

  const [products, setProducts] = useState<OfferedProduct[]>([]);
  const [loadingProducts, setLoadingProducts] = useState(true);
  const [loadError, setLoadError] = useState<string | null>(null);

  const [productId, setProductId] = useState<number | ''>('');
  const [amountInput, setAmountInput] = useState('');
  const [tenureMonths, setTenureMonths] = useState<number | null>(null);
  const [frequency, setFrequency] = useState<RepaymentFrequency>('DAILY');
  const [disbursedOn, setDisbursedOn] = useState<string>(() => toApiDate(dayjs()) ?? '');
  const [firstDueDate, setFirstDueDate] = useState<string>('');
  const [interestRateInput, setInterestRateInput] = useState<string>('');
  const [rateBasis, setRateBasis] = useState<RateBasis>('MONTHLY');
  const [showInstalments, setShowInstalments] = useState(false);

  useEffect(() => {
    let active = true;
    setLoadingProducts(true);
    setLoadError(null);
    quoteApi
      .listOfferedProducts()
      .then((list) => {
        if (!active) return;
        setProducts(list);
        const preferred = list.find((p) => p.isDefault) ?? list[0];
        if (preferred) {
          setProductId(preferred.id);
          setFrequency(preferred.allowedFrequencies.includes('DAILY') ? 'DAILY' : preferred.allowedFrequencies[0] ?? 'DAILY');
          setInterestRateInput(String(preferred.interestRate));
          setRateBasis(preferred.rateBasis);
          const initialTenures = resolveTenuresForAmount(preferred, preferred.minAmount);
          setTenureMonths(initialTenures[0] ?? null);
        }
      })
      .catch((err) => {
        if (!active) return;
        setLoadError(resolveErrorMessage(toApiError(err), t));
      })
      .finally(() => {
        if (active) setLoadingProducts(false);
      });
    return () => {
      active = false;
    };
  }, [t]);

  const selectedProduct = useMemo(
    () => products.find((p) => p.id === productId) ?? null,
    [products, productId],
  );

  const parsedAmount = useMemo(() => {
    const trimmed = amountInput.trim();
    if (!trimmed) return null;
    const num = Number(trimmed);
    return Number.isFinite(num) ? num : null;
  }, [amountInput]);

  const tenureOptions = useMemo(
    () => resolveTenuresForAmount(selectedProduct, parsedAmount),
    [selectedProduct, parsedAmount],
  );

  useEffect(() => {
    if (!tenureOptions.length) {
      setTenureMonths(null);
      return;
    }
    if (tenureMonths === null || !tenureOptions.includes(tenureMonths)) {
      setTenureMonths(tenureOptions[0]);
    }
  }, [tenureOptions, tenureMonths]);

  const handleProductChange = (nextId: number) => {
    setProductId(nextId);
    const next = products.find((p) => p.id === nextId);
    if (!next) return;
    setFrequency(next.allowedFrequencies.includes('DAILY') ? 'DAILY' : next.allowedFrequencies[0] ?? 'DAILY');
    setInterestRateInput(String(next.interestRate));
    setRateBasis(next.rateBasis);
    setFirstDueDate('');
    const nextTenures = resolveTenuresForAmount(next, parsedAmount);
    setTenureMonths(nextTenures[0] ?? null);
  };

  const showRateFields = Boolean(selectedProduct?.allowRateOverride && canOverrideRate);
  const showFrequencyField = Boolean(selectedProduct && selectedProduct.allowedFrequencies.length > 1);

  const quoteRequest: QuoteRequest | null = useMemo(() => {
    if (!selectedProduct || parsedAmount === null || parsedAmount <= 0 || tenureMonths === null) {
      return null;
    }
    const req: QuoteRequest = {
      productId: selectedProduct.id,
      amount: parsedAmount,
      tenureMonths,
      frequency,
      includeRows: showInstalments,
    };
    if (disbursedOn) {
      req.disbursedOn = disbursedOn;
    }
    if (frequency !== 'DAILY' && firstDueDate) {
      req.firstDueDate = firstDueDate;
    }
    if (showRateFields && interestRateInput.trim()) {
      const rateNum = Number(interestRateInput.trim());
      if (Number.isFinite(rateNum)) {
        req.interestRate = rateNum;
        req.rateBasis = rateBasis;
      }
    }
    return req;
  }, [
    selectedProduct,
    parsedAmount,
    tenureMonths,
    frequency,
    disbursedOn,
    firstDueDate,
    showRateFields,
    interestRateInput,
    rateBasis,
    showInstalments,
  ]);

  const { quote, loading: quoteLoading, error: quoteError } = useQuote(quoteRequest);

  return (
    <Stack spacing={2.5}>
      <Stack>
        <Typography variant="h5" fontWeight={600}>
          {t('quote:title')}
        </Typography>
        <Typography variant="body2" color="text.secondary">
          {t('quote:subtitle')}
        </Typography>
      </Stack>

      {loadingProducts && <LinearProgress />}
      {loadError && <Alert severity="error">{loadError}</Alert>}
      {!loadingProducts && !loadError && products.length === 0 && (
        <Alert severity="info">{t('quote:noProducts')}</Alert>
      )}

      {products.length > 0 && (
        <Card variant="outlined">
          <CardContent>
            <Stack spacing={2}>
              <Stack direction={{ xs: 'column', sm: 'row' }} spacing={2}>
                <TextField
                  select
                  fullWidth
                  label={t('quote:fields.product')}
                  value={productId}
                  onChange={(e) => handleProductChange(Number(e.target.value))}
                >
                  {products.map((p) => (
                    <MenuItem key={p.id} value={p.id}>
                      {p.name} ({p.code})
                    </MenuItem>
                  ))}
                </TextField>

                <TextField
                  fullWidth
                  type="number"
                  label={t('quote:fields.amount')}
                  value={amountInput}
                  onChange={(e) => setAmountInput(e.target.value)}
                  inputProps={{ min: selectedProduct?.minAmount ?? 1, max: selectedProduct?.maxAmount, step: 1 }}
                />

                <TextField
                  fullWidth
                  type="date"
                  label={t('quote:fields.disbursedOn')}
                  value={disbursedOn}
                  onChange={(e) => setDisbursedOn(e.target.value)}
                  InputLabelProps={{ shrink: true }}
                />
              </Stack>

              <Stack spacing={1}>
                <Typography variant="caption" color="text.secondary">
                  {t('quote:fields.tenure')}
                </Typography>
                <ToggleButtonGroup
                  exclusive
                  size="small"
                  value={tenureMonths}
                  onChange={(_, val: number | null) => {
                    if (val !== null) setTenureMonths(val);
                  }}
                >
                  {tenureOptions.map((months) => (
                    <ToggleButton key={months} value={months} aria-label={`${months} months`}>
                      {months}
                    </ToggleButton>
                  ))}
                </ToggleButtonGroup>
              </Stack>

              {(showFrequencyField || frequency !== 'DAILY' || showRateFields) && (
                <Stack direction={{ xs: 'column', sm: 'row' }} spacing={2}>
                  {showFrequencyField && (
                    <TextField
                      select
                      fullWidth
                      label={t('quote:fields.frequency')}
                      value={frequency}
                      onChange={(e) => setFrequency(e.target.value as RepaymentFrequency)}
                    >
                      {selectedProduct?.allowedFrequencies.map((freq) => (
                        <MenuItem key={freq} value={freq}>
                          {t(`quote:frequencies.${freq}`)}
                        </MenuItem>
                      ))}
                    </TextField>
                  )}

                  {frequency !== 'DAILY' && (
                    <TextField
                      fullWidth
                      type="date"
                      label={t('quote:fields.firstDueDate')}
                      value={firstDueDate}
                      onChange={(e) => setFirstDueDate(e.target.value)}
                      InputLabelProps={{ shrink: true }}
                    />
                  )}

                  {showRateFields && (
                    <>
                      <TextField
                        fullWidth
                        type="number"
                        label={t('quote:fields.interestRate')}
                        value={interestRateInput}
                        onChange={(e) => setInterestRateInput(e.target.value)}
                        inputProps={{ step: '0.01', min: '0.01' }}
                      />
                      <TextField
                        select
                        fullWidth
                        label={t('quote:fields.rateBasis')}
                        value={rateBasis}
                        onChange={(e) => setRateBasis(e.target.value as RateBasis)}
                      >
                        <MenuItem value="MONTHLY">{t('quote:rateBases.MONTHLY')}</MenuItem>
                        <MenuItem value="ANNUAL">{t('quote:rateBases.ANNUAL')}</MenuItem>
                      </TextField>
                    </>
                  )}
                </Stack>
              )}

              <Stack direction="row" justifyContent="space-between" alignItems="center">
                <FormControlLabel
                  control={
                    <Switch
                      checked={showInstalments}
                      onChange={(e) => setShowInstalments(e.target.checked)}
                    />
                  }
                  label={t('quote:showInstalments')}
                />
                {showInstalments && quote && !quote.rows && (
                  <Button size="small" disabled={quoteLoading}>
                    {t('quote:quoteBox.calculating')}
                  </Button>
                )}
              </Stack>
            </Stack>
          </CardContent>
        </Card>
      )}

      <QuoteBox quote={quote} loading={quoteLoading} error={quoteError} />

      {showInstalments && quote?.rows && quote.rows.length > 0 && (
        <Card variant="outlined">
          <TableContainer sx={{ maxHeight: 420 }}>
            <Table size="small" stickyHeader aria-label={t('quote:showInstalments')}>
              <TableHead>
                <TableRow>
                  <TableCell>{t('quote:table.seq')}</TableCell>
                  <TableCell>{t('quote:table.dueDate')}</TableCell>
                  <TableCell align="right">{t('quote:table.principal')}</TableCell>
                  <TableCell align="right">{t('quote:table.interest')}</TableCell>
                  <TableCell align="right">{t('quote:table.amount')}</TableCell>
                </TableRow>
              </TableHead>
              <TableBody>
                {quote.rows.map((row) => (
                  <TableRow key={row.seqNo} hover>
                    <TableCell>{row.seqNo}</TableCell>
                    <TableCell>{formatDate(row.dueDate)}</TableCell>
                    <TableCell align="right">{formatMoney(row.principalDue, { paise: 'always' })}</TableCell>
                    <TableCell align="right">{formatMoney(row.interestDue, { paise: 'always' })}</TableCell>
                    <TableCell align="right">{formatMoney(row.amountDue, { paise: 'always' })}</TableCell>
                  </TableRow>
                ))}
              </TableBody>
            </Table>
          </TableContainer>
        </Card>
      )}
    </Stack>
  );
}

