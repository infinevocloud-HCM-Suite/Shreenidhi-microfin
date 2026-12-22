import { useCallback, useEffect, useState, type FormEvent } from 'react';
import SearchIcon from '@mui/icons-material/Search';
import {
  Alert,
  Button,
  Card,
  CardContent,
  Chip,
  Grid,
  LinearProgress,
  Stack,
  TextField,
  Typography,
} from '@mui/material';
import { useTranslation } from 'react-i18next';
import { useNavigate, useSearchParams } from 'react-router';
import { toApiError } from '../../../shared/api/client';
import { resolveErrorMessage } from '../../../shared/api/errorMessage';
import { formatDate, formatMoney } from '../../../shared/format';
import { RecordReceiptForm } from './RecordReceiptForm';
import { receiptsApi, type LoanLookup } from './receiptsApi';
import { useDues } from './useDues';

export function RecordReceiptPage() {
  const { t } = useTranslation(['ledger', 'errors']);
  const navigate = useNavigate();
  const [searchParams] = useSearchParams();
  const initialLoanNumber = searchParams.get('loanNumber')?.trim() ?? '';

  const [loanNumberInput, setLoanNumberInput] = useState(initialLoanNumber);
  const [searching, setSearching] = useState(false);
  const [searchError, setSearchError] = useState<string | null>(null);
  const [loan, setLoan] = useState<LoanLookup | null>(null);

  const [previewParams, setPreviewParams] = useState<{
    amount?: number;
    asOf?: string;
    emiOnly: boolean;
  }>({ emiOnly: false });

  const runLoanLookup = useCallback(async (trimmed: string) => {
    if (!trimmed) return;
    setSearching(true);
    setSearchError(null);
    try {
      const found = await receiptsApi.findLoanByNumber(trimmed);
      setLoan(found);
      setPreviewParams({ emiOnly: false });
    } catch (err) {
      setLoan(null);
      setSearchError(resolveErrorMessage(toApiError(err), t));
    } finally {
      setSearching(false);
    }
  }, [t]);

  useEffect(() => {
    if (initialLoanNumber) {
      void runLoanLookup(initialLoanNumber);
    }
  }, [initialLoanNumber, runLoanLookup]);

  const handlePreviewChange = useCallback(
    (next: { amount?: number; asOf?: string; emiOnly: boolean }) => {
      setPreviewParams((prev) => {
        if (
          prev.amount === next.amount &&
          prev.asOf === next.asOf &&
          prev.emiOnly === next.emiOnly
        ) {
          return prev;
        }
        return next;
      });
    },
    [],
  );

  const { dues, loading: duesLoading, error: duesError } = useDues({
    loanId: loan?.loanId ?? null,
    amount: previewParams.amount,
    asOf: previewParams.asOf,
    emiOnly: previewParams.emiOnly,
  });

  const handleSearch = async (e: FormEvent) => {
    e.preventDefault();
    await runLoanLookup(loanNumberInput.trim());
  };

  return (
    <Stack spacing={2.5} sx={{ maxWidth: 680, mx: 'auto' }}>
      <Stack>
        <Typography variant="h5" fontWeight={600}>
          {t('ledger:record.title')}
        </Typography>
        <Typography variant="body2" color="text.secondary">
          {t('ledger:record.subtitle')}
        </Typography>
      </Stack>

      <Card variant="outlined">
        <CardContent>
          <Stack
            component="form"
            direction={{ xs: 'column', sm: 'row' }}
            spacing={1.5}
            onSubmit={handleSearch}
          >
            <TextField
              label={t('ledger:record.loanNumberLabel')}
              placeholder={t('ledger:record.loanNumberPlaceholder')}
              value={loanNumberInput}
              onChange={(e) => setLoanNumberInput(e.target.value)}
              fullWidth
              inputProps={{ 'data-testid': 'loan-number-input' }}
            />
            <Button
              type="submit"
              variant="contained"
              startIcon={<SearchIcon />}
              disabled={searching || !loanNumberInput.trim()}
              sx={{ minWidth: 140 }}
              data-testid="find-loan-btn"
            >
              {searching ? t('ledger:record.searching') : t('ledger:record.findLoan')}
            </Button>
          </Stack>
          {searchError ? (
            <Alert severity="error" sx={{ mt: 1.5 }}>
              {searchError}
            </Alert>
          ) : null}
        </CardContent>
      </Card>

      {loan ? (
        <>
          <Card variant="outlined" data-testid="dues-panel">
            <CardContent>
              <Stack spacing={1.5}>
                <Stack direction="row" justifyContent="space-between" alignItems="center" flexWrap="wrap" gap={1}>
                  <Stack>
                    <Typography variant="subtitle1" fontWeight={700}>
                      {loan.loanNumber}
                    </Typography>
                    <Typography variant="body2" color="text.secondary">
                      {[loan.borrowerName, loan.branchName, loan.productName].filter(Boolean).join(' · ')}
                    </Typography>
                  </Stack>
                  <Chip label={loan.status} size="small" color="primary" variant="outlined" />
                </Stack>

                {duesLoading && !dues ? <LinearProgress /> : null}
                {duesError && !dues ? (
                  <Alert severity="error">{resolveErrorMessage(duesError, t)}</Alert>
                ) : null}

                {dues ? (
                  <Grid container spacing={1.5}>
                    <Grid size={{ xs: 6, sm: 4 }}>
                      <Typography variant="caption" color="text.secondary">
                        {t('ledger:record.instalmentDue')}
                      </Typography>
                      <Typography variant="body1" fontWeight={600} data-testid="dues-instalment-due">
                        {formatMoney(dues.instalmentDue, { paise: 'always' })}
                      </Typography>
                    </Grid>
                    <Grid size={{ xs: 6, sm: 4 }}>
                      <Typography variant="caption" color="text.secondary">
                        {t('ledger:record.chargesDue')}
                      </Typography>
                      <Typography variant="body1" fontWeight={600} data-testid="dues-charges-due">
                        {formatMoney(dues.chargesDue, { paise: 'always' })}
                      </Typography>
                    </Grid>
                    <Grid size={{ xs: 6, sm: 4 }}>
                      <Typography variant="caption" color="text.secondary">
                        {t('ledger:record.maxCollectible')}
                      </Typography>
                      <Typography variant="body1" fontWeight={700} data-testid="dues-max-collectible">
                        {formatMoney(dues.maxCollectible, { paise: 'always' })}
                      </Typography>
                    </Grid>
                    <Grid size={{ xs: 6, sm: 4 }}>
                      <Typography variant="caption" color="text.secondary">
                        {t('ledger:record.instalmentOutstanding')}
                      </Typography>
                      <Typography variant="body2">
                        {formatMoney(dues.instalmentOutstanding, { paise: 'always' })}
                      </Typography>
                    </Grid>
                    <Grid size={{ xs: 6, sm: 4 }}>
                      <Typography variant="caption" color="text.secondary">
                        {t('ledger:record.nextDueDate')}
                      </Typography>
                      <Typography variant="body2" data-testid="dues-next-due-date">
                        {dues.nextDueDate ? formatDate(dues.nextDueDate) : '—'}
                      </Typography>
                    </Grid>
                    <Grid size={{ xs: 6, sm: 4 }}>
                      <Typography variant="caption" color="text.secondary">
                        {t('ledger:record.overdueInstalments')}
                      </Typography>
                      <Typography variant="body2">{dues.overdueInstalments}</Typography>
                    </Grid>
                  </Grid>
                ) : null}
              </Stack>
            </CardContent>
          </Card>

          <RecordReceiptForm
            loanId={loan.loanId}
            branchId={loan.branchId}
            dues={dues}
            duesLoading={duesLoading}
            duesErrorMessage={duesError ? resolveErrorMessage(duesError, t) : null}
            onPreviewChange={handlePreviewChange}
            onSuccess={(saved) => navigate(`/app/receipts/${saved.id}`)}
          />
        </>
      ) : null}
    </Stack>
  );
}
