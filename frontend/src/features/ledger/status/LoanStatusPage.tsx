import { useState, type FormEvent } from 'react';
import SearchIcon from '@mui/icons-material/Search';
import {
  Alert,
  Button,
  Card,
  CardContent,
  Stack,
  TextField,
  Typography,
} from '@mui/material';
import { useTranslation } from 'react-i18next';
import { useSearchParams } from 'react-router';
import { toApiError } from '../../../shared/api/client';
import { resolveErrorMessage } from '../../../shared/api/errorMessage';
import { Can } from '../../core/auth/Can';
import { loanStatusApi } from './loanStatusApi';
import { LoanStatusPanel } from './LoanStatusPanel';

export function LoanStatusPage() {
  const { t } = useTranslation(['ledger', 'errors']);
  const [searchParams, setSearchParams] = useSearchParams();
  const loanIdParam = searchParams.get('loanId');
  const parsedLoanId = loanIdParam && /^\d+$/.test(loanIdParam) ? Number(loanIdParam) : null;

  const [loanNumber, setLoanNumber] = useState('');
  const [searching, setSearching] = useState(false);
  const [searchError, setSearchError] = useState<string | null>(null);

  async function handleSearch(e: FormEvent) {
    e.preventDefault();
    const trimmed = loanNumber.trim();
    if (!trimmed) return;
    setSearching(true);
    setSearchError(null);
    try {
      const found = await loanStatusApi.lookupLoanByNumber(trimmed);
      setSearchParams({ loanId: String(found.loanId) });
    } catch (err) {
      setSearchError(resolveErrorMessage(toApiError(err), t));
    } finally {
      setSearching(false);
    }
  }

  return (
    <Stack spacing={2.5}>
      <Stack>
        <Typography variant="h5" fontWeight={600}>
          {t('ledger:status.title')}
        </Typography>
        <Typography variant="body2" color="text.secondary">
          {t('ledger:status.subtitle')}
        </Typography>
      </Stack>

      <Can action="collection.view">
        <Card>
          <CardContent>
            <Stack component="form" onSubmit={handleSearch} direction={{ xs: 'column', sm: 'row' }} spacing={1.5}>
              <TextField
                label={t('ledger:status.loanNumberLabel')}
                placeholder={t('ledger:status.loanNumberPlaceholder')}
                value={loanNumber}
                onChange={(e) => setLoanNumber(e.target.value)}
                size="small"
                fullWidth
              />
              <Button
                type="submit"
                variant="contained"
                startIcon={<SearchIcon />}
                disabled={searching || !loanNumber.trim()}
                sx={{ whiteSpace: 'nowrap' }}
              >
                {searching ? t('ledger:status.searching') : t('ledger:status.findLoan')}
              </Button>
            </Stack>
            {searchError && (
              <Alert severity="error" sx={{ mt: 1.5 }}>
                {searchError}
              </Alert>
            )}
          </CardContent>
        </Card>
      </Can>

      <LoanStatusPanel loanId={parsedLoanId} />
    </Stack>
  );
}
