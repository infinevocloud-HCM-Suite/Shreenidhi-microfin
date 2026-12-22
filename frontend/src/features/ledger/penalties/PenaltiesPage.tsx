import { useEffect, useState, type FormEvent } from 'react';
import SearchIcon from '@mui/icons-material/Search';
import {
  Alert,
  Button,
  Card,
  CardContent,
  Chip,
  Stack,
  TextField,
  Typography,
} from '@mui/material';
import { useTranslation } from 'react-i18next';
import { useSearchParams } from 'react-router';
import { toApiError } from '../../../shared/api/client';
import { resolveErrorMessage } from '../../../shared/api/errorMessage';
import { Can } from '../../core/auth/Can';
import { penaltiesApi, type PenaltyListResponse } from './penaltiesApi';
import { PenaltyListPanel } from './PenaltyListPanel';

export function PenaltiesPage() {
  const { t } = useTranslation(['ledger', 'errors']);
  const [searchParams, setSearchParams] = useSearchParams();
  const loanIdParam = searchParams.get('loanId');
  const parsedLoanId = loanIdParam && /^\d+$/.test(loanIdParam) ? Number(loanIdParam) : null;

  const [loanNumber, setLoanNumber] = useState('');
  const [searching, setSearching] = useState(false);
  const [searchError, setSearchError] = useState<string | null>(null);
  const [headerInfo, setHeaderInfo] = useState<PenaltyListResponse | null>(null);

  useEffect(() => {
    if (parsedLoanId === null) {
      setHeaderInfo(null);
      return;
    }
    let active = true;
    void penaltiesApi.list(parsedLoanId, 'ALL').then((res) => {
      if (active) setHeaderInfo(res);
    }).catch(() => {
      if (active) setHeaderInfo(null);
    });
    return () => {
      active = false;
    };
  }, [parsedLoanId]);

  async function handleSearch(e: FormEvent) {
    e.preventDefault();
    const trimmed = loanNumber.trim();
    if (!trimmed) return;
    setSearching(true);
    setSearchError(null);
    try {
      const found = await penaltiesApi.lookupLoanByNumber(trimmed);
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
          {t('ledger:penalties.title')}
        </Typography>
        <Typography variant="body2" color="text.secondary">
          {t('ledger:penalties.subtitle')}
        </Typography>
      </Stack>

      <Can action="collection.view">
        <Card>
          <CardContent>
            <Stack component="form" onSubmit={handleSearch} direction={{ xs: 'column', sm: 'row' }} spacing={1.5}>
              <TextField
                label={t('ledger:penalties.loanNumberLabel')}
                placeholder={t('ledger:penalties.loanNumberPlaceholder')}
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
                {searching ? t('ledger:penalties.searching') : t('ledger:penalties.findLoan')}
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

      {headerInfo && (
        <Card>
          <CardContent>
            <Stack direction="row" justifyContent="space-between" alignItems="center" flexWrap="wrap" gap={1}>
              <Stack>
                <Typography variant="subtitle1" fontWeight={600}>
                  {headerInfo.loanNumber}
                  {headerInfo.borrowerName ? ` · ${headerInfo.borrowerName}` : ''}
                </Typography>
                <Typography variant="body2" color="text.secondary">
                  {`${headerInfo.productName} · ${headerInfo.ruleType}`}
                </Typography>
              </Stack>
              <Chip size="small" label={headerInfo.loanStatus} />
            </Stack>
          </CardContent>
        </Card>
      )}

      {parsedLoanId !== null ? (
        <PenaltyListPanel
          loanId={parsedLoanId}
          onChanged={(next) => setHeaderInfo(next)}
        />
      ) : (
        <Alert severity="info">{t('ledger:penalties.missingLoanId')}</Alert>
      )}
    </Stack>
  );
}
