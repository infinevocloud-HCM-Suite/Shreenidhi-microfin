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
import { reportsApi, type OverdueEmiResponse } from './reportsApi';

export function OverdueEmiTab() {
  const { t } = useTranslation(['reports', 'errors']);
  const { branches, scope } = useMyBranches('report.overdue_emi.view', true);
  const today = dayjs().tz(APP_TIMEZONE).format('YYYY-MM-DD');

  const [asOf, setAsOf] = useState(today);
  const [branchId, setBranchId] = useState('');
  const [minDaysOverdue, setMinDaysOverdue] = useState('1');
  const [maxDaysOverdue, setMaxDaysOverdue] = useState('');
  const [minOverdueAmount, setMinOverdueAmount] = useState('');
  const [page, setPage] = useState(0);
  const [size, setSize] = useState(20);

  const [data, setData] = useState<OverdueEmiResponse | null>(null);
  const [loading, setLoading] = useState(false);
  const [errorMsg, setErrorMsg] = useState<string | null>(null);

  const buildParams = useCallback(
    (includePage: boolean) => ({
      asOf,
      branchId: branchId || undefined,
      minDaysOverdue: minDaysOverdue || 1,
      maxDaysOverdue: maxDaysOverdue || undefined,
      minOverdueAmount: minOverdueAmount || undefined,
      ...(includePage ? { page, size } : {}),
    }),
    [asOf, branchId, minDaysOverdue, maxDaysOverdue, minOverdueAmount, page, size],
  );

  const load = useCallback(async () => {
    setLoading(true);
    setErrorMsg(null);
    try {
      const res = await reportsApi.overdueEmi(buildParams(true));
      setData(res);
    } catch (err) {
      setErrorMsg(resolveErrorMessage(toApiError(err), t));
      setData(null);
    } finally {
      setLoading(false);
    }
  }, [buildParams, t]);

  useEffect(() => {
    void load();
  }, [load]);

  return (
    <Stack spacing={2} data-testid="overdue-emi-tab">
      <Stack direction={{ xs: 'column', md: 'row' }} spacing={1.5} alignItems={{ md: 'center' }} flexWrap="wrap">
        <TextField
          type="date"
          size="small"
          label={t('reports:common.asOf')}
          value={asOf}
          onChange={(e) => {
            setAsOf(e.target.value);
            setPage(0);
          }}
          slotProps={{ inputLabel: { shrink: true } }}
          inputProps={{ 'data-testid': 'overdue-asof-input' }}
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
              data-testid="overdue-branch-select"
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
        <TextField
          type="number"
          size="small"
          sx={{ width: 150 }}
          label={t('reports:overdue.filters.minDaysOverdue')}
          value={minDaysOverdue}
          onChange={(e) => {
            setMinDaysOverdue(e.target.value);
            setPage(0);
          }}
          inputProps={{ min: 1, 'data-testid': 'overdue-mindays-input' }}
        />
        <TextField
          type="number"
          size="small"
          sx={{ width: 150 }}
          label={t('reports:overdue.filters.maxDaysOverdue')}
          value={maxDaysOverdue}
          onChange={(e) => {
            setMaxDaysOverdue(e.target.value);
            setPage(0);
          }}
          inputProps={{ min: 1 }}
        />
        <TextField
          type="number"
          size="small"
          sx={{ width: 170 }}
          label={t('reports:overdue.filters.minOverdueAmount')}
          value={minOverdueAmount}
          onChange={(e) => {
            setMinOverdueAmount(e.target.value);
            setPage(0);
          }}
          inputProps={{ min: 0 }}
        />
        <ReportExportButtons
          onExport={(fmt) => reportsApi.exportOverdueEmi(buildParams(false), fmt)}
        />
      </Stack>

      {loading && <LinearProgress />}
      {errorMsg && <Alert severity="error">{errorMsg}</Alert>}

      <TableContainer component={Paper} variant="outlined">
        <Table size="small">
          <TableHead>
            <TableRow>
              <TableCell>{t('reports:overdue.columns.loanNumber')}</TableCell>
              <TableCell>{t('reports:overdue.columns.borrower')}</TableCell>
              <TableCell>{t('reports:overdue.columns.mobile')}</TableCell>
              <TableCell>{t('reports:overdue.columns.branch')}</TableCell>
              <TableCell>{t('reports:overdue.columns.agent')}</TableCell>
              <TableCell align="right">{t('reports:overdue.columns.loanAmount')}</TableCell>
              <TableCell align="right">{t('reports:overdue.columns.paidTillDate')}</TableCell>
              <TableCell align="right">{t('reports:overdue.columns.paidThisMonth')}</TableCell>
              <TableCell align="right">{t('reports:overdue.columns.overdueInstalments')}</TableCell>
              <TableCell align="right">{t('reports:overdue.columns.overdueAmount')}</TableCell>
              <TableCell align="right">{t('reports:overdue.columns.penaltyDue')}</TableCell>
              <TableCell align="right">{t('reports:overdue.columns.totalReceivable')}</TableCell>
              <TableCell>{t('reports:overdue.columns.oldestUnpaidDueDate')}</TableCell>
              <TableCell align="right">{t('reports:overdue.columns.daysOverdue')}</TableCell>
              <TableCell>{t('reports:overdue.columns.migrated')}</TableCell>
            </TableRow>
          </TableHead>
          <TableBody>
            {data && data.rows.length > 0 ? (
              data.rows.map((r) => (
                <TableRow key={r.loanId} hover>
                  <TableCell>{r.loanNumber}</TableCell>
                  <TableCell>{r.borrowerName}</TableCell>
                  <TableCell>{r.mobile}</TableCell>
                  <TableCell>{r.branchName}</TableCell>
                  <TableCell>{r.agentName}</TableCell>
                  <TableCell align="right">{formatMoney(r.loanAmount)}</TableCell>
                  <TableCell align="right">{formatMoney(r.paidTillDate)}</TableCell>
                  <TableCell align="right">{formatMoney(r.paidThisMonth)}</TableCell>
                  <TableCell align="right">{r.overdueInstalments}</TableCell>
                  <TableCell align="right">{formatMoney(r.overdueAmount)}</TableCell>
                  <TableCell align="right">{formatMoney(r.penaltyDue)}</TableCell>
                  <TableCell align="right">{formatMoney(r.totalReceivable)}</TableCell>
                  <TableCell>{formatDate(r.oldestUnpaidDueDate)}</TableCell>
                  <TableCell align="right">{r.daysOverdue}</TableCell>
                  <TableCell>{r.migrated ? t('reports:common.yes') : t('reports:common.no')}</TableCell>
                </TableRow>
              ))
            ) : (
              <TableRow>
                <TableCell colSpan={15} align="center">
                  {t('reports:common.noRows')}
                </TableCell>
              </TableRow>
            )}
          </TableBody>
          {data && (
            <TableFooter>
              <TableRow>
                <TableCell colSpan={9}>
                  <strong>
                    {t('reports:common.totals')} ({t('reports:overdue.loansCount', { count: data.totals.loans })})
                  </strong>
                </TableCell>
                <TableCell align="right"><strong>{formatMoney(data.totals.overdueAmount)}</strong></TableCell>
                <TableCell align="right"><strong>{formatMoney(data.totals.penaltyDue)}</strong></TableCell>
                <TableCell align="right"><strong>{formatMoney(data.totals.totalReceivable)}</strong></TableCell>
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

