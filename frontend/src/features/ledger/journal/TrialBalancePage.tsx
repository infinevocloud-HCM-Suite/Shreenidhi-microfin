import { useEffect, useMemo, useState } from 'react';
import CheckCircleOutlineIcon from '@mui/icons-material/CheckCircleOutline';
import ErrorOutlineIcon from '@mui/icons-material/ErrorOutline';
import {
  Alert,
  Card,
  CardContent,
  Chip,
  LinearProgress,
  MenuItem,
  Stack,
  Table,
  TableBody,
  TableCell,
  TableContainer,
  TableFooter,
  TableHead,
  TableRow,
  TextField,
  Typography,
} from '@mui/material';
import { useTranslation } from 'react-i18next';
import { useSelector } from 'react-redux';
import type { RootState } from '../../../app/store';
import { toApiError } from '../../../shared/api/client';
import { resolveErrorMessage } from '../../../shared/api/errorMessage';
import type { LoanType } from '../../../shared/api/types';
import { dayjs, formatMoney, toApiDate } from '../../../shared/format';
import { receiptsApi, type TrialBalance } from '../receipts/receiptsApi';

export function TrialBalancePage() {
  const { t } = useTranslation(['ledger', 'errors']);
  const auth = useSelector((state: RootState) => state.auth);
  const workspaces = auth.user?.workspaces ?? [];
  const hasBothWorkspaces = workspaces.length > 1;
  const defaultScope: LoanType | 'BOTH' = hasBothWorkspaces
    ? 'BOTH'
    : (auth.workspace ?? 'BUSINESS');

  const todayStr = useMemo(() => toApiDate(dayjs()) ?? '', []);
  const [asOf, setAsOf] = useState(todayStr);
  const [loanType, setLoanType] = useState<LoanType | 'BOTH'>(defaultScope);

  const [data, setData] = useState<TrialBalance | null>(null);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    let active = true;
    setLoading(true);
    setError(null);
    receiptsApi
      .getTrialBalance({ asOf: asOf || undefined, book: loanType })
      .then((res) => {
        if (!active) return;
        setData(res);
      })
      .catch((err) => {
        if (!active) return;
        setError(resolveErrorMessage(toApiError(err), t));
      })
      .finally(() => {
        if (active) setLoading(false);
      });

    return () => {
      active = false;
    };
  }, [asOf, loanType, t]);

  const isBalanced = data
    ? Math.abs(Number(data.totalDebit) - Number(data.totalCredit)) < 0.005
    : false;

  return (
    <Stack spacing={2.5}>
      <Stack direction="row" justifyContent="space-between" alignItems="center" flexWrap="wrap" gap={1.5}>
        <Stack>
          <Typography variant="h5" fontWeight={600}>
            {t('ledger:trialBalance.title')}
          </Typography>
          <Typography variant="body2" color="text.secondary">
            {t('ledger:trialBalance.subtitle')}
          </Typography>
        </Stack>
        {data ? (
          <Chip
            data-testid="balanced-chip"
            icon={isBalanced ? <CheckCircleOutlineIcon /> : <ErrorOutlineIcon />}
            label={
              isBalanced
                ? t('ledger:trialBalance.balancedChip')
                : t('ledger:trialBalance.unbalancedChip')
            }
            color={isBalanced ? 'success' : 'error'}
            variant="outlined"
          />
        ) : null}
      </Stack>

      <Card variant="outlined">
        <CardContent>
          <Stack direction={{ xs: 'column', sm: 'row' }} spacing={2}>
            <TextField
              label={t('ledger:trialBalance.asOfLabel')}
              type="date"
              value={asOf}
              onChange={(e) => setAsOf(e.target.value)}
              slotProps={{ inputLabel: { shrink: true } }}
              inputProps={{ max: todayStr, 'data-testid': 'trial-balance-as-of' }}
            />
            {hasBothWorkspaces ? (
              <TextField
                select
                label={t('ledger:trialBalance.loanTypeLabel')}
                value={loanType}
                onChange={(e) => setLoanType(e.target.value as LoanType | 'BOTH')}
                sx={{ minWidth: 220 }}
                data-testid="trial-balance-scope"
              >
                <MenuItem value="BOTH">{t('ledger:trialBalance.scopeBoth')}</MenuItem>
                <MenuItem value="BUSINESS">{t('ledger:trialBalance.scopeBusiness')}</MenuItem>
                <MenuItem value="GROUP">{t('ledger:trialBalance.scopeGroup')}</MenuItem>
              </TextField>
            ) : null}
          </Stack>
        </CardContent>
      </Card>

      {loading && <LinearProgress />}
      {error && <Alert severity="error">{error}</Alert>}

      {data ? (
        <TableContainer component={Card} variant="outlined">
          <Table size="small" data-testid="trial-balance-table">
            <TableHead>
              <TableRow>
                <TableCell>{t('ledger:trialBalance.code')}</TableCell>
                <TableCell>{t('ledger:trialBalance.accountName')}</TableCell>
                <TableCell>{t('ledger:trialBalance.type')}</TableCell>
                <TableCell align="right">{t('ledger:trialBalance.debit')}</TableCell>
                <TableCell align="right">{t('ledger:trialBalance.credit')}</TableCell>
                <TableCell align="right">{t('ledger:trialBalance.balance')}</TableCell>
              </TableRow>
            </TableHead>
            <TableBody>
              {data.rows.map((row) => (
                <TableRow key={row.accountCode} data-testid="trial-balance-row">
                  <TableCell>{row.accountCode}</TableCell>
                  <TableCell>{row.name}</TableCell>
                  <TableCell>{row.type}</TableCell>
                  <TableCell align="right">{formatMoney(row.debit, { paise: 'always' })}</TableCell>
                  <TableCell align="right">{formatMoney(row.credit, { paise: 'always' })}</TableCell>
                  <TableCell align="right">{formatMoney(row.balance, { paise: 'always' })}</TableCell>
                </TableRow>
              ))}
            </TableBody>
            <TableFooter>
              <TableRow>
                <TableCell colSpan={3} sx={{ fontWeight: 700 }}>
                  {t('ledger:trialBalance.totals')}
                </TableCell>
                <TableCell align="right" sx={{ fontWeight: 700 }} data-testid="trial-balance-total-debit">
                  {formatMoney(data.totalDebit, { paise: 'always' })}
                </TableCell>
                <TableCell align="right" sx={{ fontWeight: 700 }} data-testid="trial-balance-total-credit">
                  {formatMoney(data.totalCredit, { paise: 'always' })}
                </TableCell>
                <TableCell />
              </TableRow>
            </TableFooter>
          </Table>
        </TableContainer>
      ) : null}
    </Stack>
  );
}
