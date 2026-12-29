import { useCallback, useEffect, useState } from 'react';
import {
  Alert,
  FormControl,
  InputLabel,
  LinearProgress,
  MenuItem,
  Paper,
  Select,
  Stack,
  Table,
  TableBody,
  TableCell,
  TableContainer,
  TableFooter,
  TableHead,
  TablePagination,
  TableRow,
  TextField,
} from '@mui/material';
import { useTranslation } from 'react-i18next';
import { toApiError } from '../../shared/api/client';
import { resolveErrorMessage } from '../../shared/api/errorMessage';
import { APP_TIMEZONE, dayjs, formatDate, formatMoney } from '../../shared/format';
import { useMyBranches } from '../../shared/filters/useMyBranches';
import { ReportExportButtons } from './ReportExportButtons';
import { reportsApi, type LoanReportResponse } from './reportsApi';

const STATUS_OPTIONS = ['ACTIVE', 'OVERDUE', 'NPA', 'CLOSED', 'FORECLOSED', 'WRITTEN_OFF'] as const;

export function LoanReportTab() {
  const { t } = useTranslation(['reports', 'errors']);
  const { branches, scope } = useMyBranches('report.loan.view', true);

  const today = dayjs().tz(APP_TIMEZONE).format('YYYY-MM-DD');
  const monthStart = dayjs().tz(APP_TIMEZONE).startOf('month').format('YYYY-MM-DD');

  const [from, setFrom] = useState(monthStart);
  const [to, setTo] = useState(today);
  const [branchId, setBranchId] = useState('');
  const [status, setStatus] = useState('');
  const [q, setQ] = useState('');
  const [page, setPage] = useState(0);
  const [size, setSize] = useState(20);

  const [data, setData] = useState<LoanReportResponse | null>(null);
  const [loading, setLoading] = useState(false);
  const [errorMsg, setErrorMsg] = useState<string | null>(null);

  const queryParams = useCallback(
    (includePage: boolean) => ({
      from,
      to,
      branchId: branchId || undefined,
      status: status || undefined,
      q: q.trim().length >= 2 ? q.trim() : undefined,
      ...(includePage ? { page, size } : {}),
    }),
    [from, to, branchId, status, q, page, size],
  );

  const load = useCallback(async () => {
    setLoading(true);
    setErrorMsg(null);
    try {
      const res = await reportsApi.loanReport(queryParams(true));
      setData(res);
    } catch (err) {
      setErrorMsg(resolveErrorMessage(toApiError(err), t));
      setData(null);
    } finally {
      setLoading(false);
    }
  }, [queryParams, t]);

  useEffect(() => {
    void load();
  }, [load]);

  return (
    <Stack spacing={2} data-testid="loan-report-tab">
      <Stack direction={{ xs: 'column', md: 'row' }} spacing={1.5} alignItems={{ md: 'center' }} flexWrap="wrap">
        <TextField
          type="date"
          size="small"
          label={t('reports:common.from')}
          value={from}
          onChange={(e) => {
            setFrom(e.target.value);
            setPage(0);
          }}
          slotProps={{ inputLabel: { shrink: true } }}
          inputProps={{ 'data-testid': 'loan-from-input' }}
        />
        <TextField
          type="date"
          size="small"
          label={t('reports:common.to')}
          value={to}
          onChange={(e) => {
            setTo(e.target.value);
            setPage(0);
          }}
          slotProps={{ inputLabel: { shrink: true } }}
          inputProps={{ 'data-testid': 'loan-to-input' }}
        />
        {scope !== 'OWN' && (
          <FormControl size="small" sx={{ minWidth: 180 }}>
            <InputLabel>{t('reports:common.branch')}</InputLabel>
            <Select
              label={t('reports:common.branch')}
              value={branchId}
              onChange={(e) => {
                setBranchId(e.target.value);
                setPage(0);
              }}
              data-testid="loan-branch-select"
            >
              <MenuItem value="">
                {scope === 'ALL' ? t('reports:common.allBranches') : t('reports:common.myBranches')}
              </MenuItem>
              {branches.map((b) => (
                <MenuItem key={b.id} value={String(b.id)}>
                  {b.name}
                </MenuItem>
              ))}
            </Select>
          </FormControl>
        )}
        <FormControl size="small" sx={{ minWidth: 140 }}>
          <InputLabel>{t('reports:common.status')}</InputLabel>
          <Select
            label={t('reports:common.status')}
            value={status}
            onChange={(e) => {
              setStatus(e.target.value);
              setPage(0);
            }}
            data-testid="loan-status-select"
          >
            <MenuItem value="">{t('reports:common.all')}</MenuItem>
            {STATUS_OPTIONS.map((s) => (
              <MenuItem key={s} value={s}>
                {s}
              </MenuItem>
            ))}
          </Select>
        </FormControl>
        <TextField
          size="small"
          label={t('reports:common.search')}
          value={q}
          onChange={(e) => {
            setQ(e.target.value);
            setPage(0);
          }}
          inputProps={{ 'data-testid': 'loan-search-input' }}
        />
        <ReportExportButtons
          onExport={(fmt) => reportsApi.exportLoanReport(queryParams(false), fmt)}
        />
      </Stack>

      {loading && <LinearProgress />}
      {errorMsg && <Alert severity="error">{errorMsg}</Alert>}

      <TableContainer component={Paper} variant="outlined">
        <Table size="small">
          <TableHead>
            <TableRow>
              <TableCell>{t('reports:loan.columns.loanNumber')}</TableCell>
              <TableCell>{t('reports:loan.columns.borrower')}</TableCell>
              <TableCell>{t('reports:loan.columns.branch')}</TableCell>
              <TableCell>{t('reports:loan.columns.product')}</TableCell>
              <TableCell>{t('reports:loan.columns.disbursedOn')}</TableCell>
              <TableCell align="right">{t('reports:loan.columns.disbursed')}</TableCell>
              <TableCell align="right">{t('reports:loan.columns.paid')}</TableCell>
              <TableCell align="right">{t('reports:loan.columns.outstanding')}</TableCell>
              <TableCell align="right">{t('reports:loan.columns.penaltyCharged')}</TableCell>
              <TableCell align="right">{t('reports:loan.columns.penaltyPaid')}</TableCell>
              <TableCell align="right">{t('reports:loan.columns.penaltyDue')}</TableCell>
              <TableCell align="right">{t('reports:loan.columns.overdue')}</TableCell>
              <TableCell align="right">{t('reports:loan.columns.advance')}</TableCell>
              <TableCell align="right">{t('reports:loan.columns.daysOverdue')}</TableCell>
              <TableCell>{t('reports:loan.columns.status')}</TableCell>
              <TableCell>{t('reports:loan.columns.migrated')}</TableCell>
            </TableRow>
          </TableHead>
          <TableBody>
            {data && data.rows.length > 0 ? (
              data.rows.map((r) => (
                <TableRow key={r.loanId} hover>
                  <TableCell>{r.loanNumber}</TableCell>
                  <TableCell>{r.borrowerName}</TableCell>
                  <TableCell>{r.branchName}</TableCell>
                  <TableCell>{r.productName}</TableCell>
                  <TableCell>{formatDate(r.disbursedOn)}</TableCell>
                  <TableCell align="right">{formatMoney(r.disbursed)}</TableCell>
                  <TableCell align="right">{formatMoney(r.paid)}</TableCell>
                  <TableCell align="right">{formatMoney(r.outstanding)}</TableCell>
                  <TableCell align="right">{formatMoney(r.penaltyCharged)}</TableCell>
                  <TableCell align="right">{formatMoney(r.penaltyPaid)}</TableCell>
                  <TableCell align="right">{formatMoney(r.penaltyDue)}</TableCell>
                  <TableCell align="right">{formatMoney(r.overdue)}</TableCell>
                  <TableCell align="right">{formatMoney(r.advance)}</TableCell>
                  <TableCell align="right">{r.daysOverdue}</TableCell>
                  <TableCell>{r.status}</TableCell>
                  <TableCell>{r.migrated ? t('reports:common.yes') : t('reports:common.no')}</TableCell>
                </TableRow>
              ))
            ) : (
              <TableRow>
                <TableCell colSpan={16} align="center">
                  {t('reports:common.noRows')}
                </TableCell>
              </TableRow>
            )}
          </TableBody>
          {data && (
            <TableFooter>
              <TableRow>
                <TableCell colSpan={5}><strong>{t('reports:common.totals')}</strong></TableCell>
                <TableCell align="right"><strong>{formatMoney(data.totals.disbursed)}</strong></TableCell>
                <TableCell align="right"><strong>{formatMoney(data.totals.paid)}</strong></TableCell>
                <TableCell align="right"><strong>{formatMoney(data.totals.outstanding)}</strong></TableCell>
                <TableCell />
                <TableCell />
                <TableCell align="right"><strong>{formatMoney(data.totals.penaltyDue)}</strong></TableCell>
                <TableCell align="right"><strong>{formatMoney(data.totals.overdue)}</strong></TableCell>
                <TableCell align="right"><strong>{formatMoney(data.totals.advance)}</strong></TableCell>
                <TableCell colSpan={3} />
              </TableRow>
            </TableFooter>
          )}
        </Table>
        <TablePagination
          component="div"
          count={data?.totalRows ?? 0}
          page={page}
          onPageChange={(_, p) => setPage(p)}
          rowsPerPage={size}
          onRowsPerPageChange={(e) => {
            setSize(Number(e.target.value));
            setPage(0);
          }}
        />
      </TableContainer>
    </Stack>
  );
}

