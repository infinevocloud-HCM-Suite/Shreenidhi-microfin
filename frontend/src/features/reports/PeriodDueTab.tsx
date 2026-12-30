import { useCallback, useEffect, useState } from 'react';
import {
  Alert,
  Chip,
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
import { reportsApi, type PeriodDueResponse, type PeriodDueStatus } from './reportsApi';

function statusColor(status: string): 'success' | 'error' | 'warning' | 'default' {
  switch (status) {
    case 'PAID':
      return 'success';
    case 'OVERDUE':
      return 'error';
    case 'PARTLY_PAID':
      return 'warning';
    default:
      return 'default';
  }
}

export function PeriodDueTab() {
  const { t } = useTranslation(['reports', 'errors']);
  const { branches, scope } = useMyBranches('report.period_due.view', true);
  const today = dayjs().tz(APP_TIMEZONE).format('YYYY-MM-DD');
  const nextWeek = dayjs().tz(APP_TIMEZONE).add(6, 'day').format('YYYY-MM-DD');

  const [from, setFrom] = useState(today);
  const [to, setTo] = useState(nextWeek);
  const [branchId, setBranchId] = useState('');
  const [status, setStatus] = useState<PeriodDueStatus>('ALL');
  const [q, setQ] = useState('');
  const [page, setPage] = useState(0);
  const [size, setSize] = useState(20);

  const [data, setData] = useState<PeriodDueResponse | null>(null);
  const [loading, setLoading] = useState(false);
  const [errorMsg, setErrorMsg] = useState<string | null>(null);

  const buildParams = useCallback(
    (includePage: boolean) => ({
      from,
      to,
      branchId: branchId || undefined,
      status,
      q: q.trim().length >= 2 ? q.trim() : undefined,
      ...(includePage ? { page, size } : {}),
    }),
    [from, to, branchId, status, q, page, size],
  );

  const load = useCallback(async () => {
    setLoading(true);
    setErrorMsg(null);
    try {
      const res = await reportsApi.periodDue(buildParams(true));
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
    <Stack spacing={2} data-testid="period-due-tab">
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
          inputProps={{ 'data-testid': 'period-due-from-input' }}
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
          inputProps={{ 'data-testid': 'period-due-to-input' }}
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
              data-testid="period-due-branch-select"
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
              setStatus(e.target.value as PeriodDueStatus);
              setPage(0);
            }}
            data-testid="period-due-status-select"
          >
            <MenuItem value="ALL">{t('reports:periodDue.statuses.ALL')}</MenuItem>
            <MenuItem value="UNPAID">{t('reports:periodDue.statuses.UNPAID')}</MenuItem>
            <MenuItem value="OVERDUE">{t('reports:periodDue.statuses.OVERDUE')}</MenuItem>
            <MenuItem value="PAID">{t('reports:periodDue.statuses.PAID')}</MenuItem>
          </Select>
        </FormControl>
        <TextField
          size="small"
          sx={{ minWidth: 200 }}
          label={t('reports:common.search')}
          value={q}
          onChange={(e) => {
            setQ(e.target.value);
            setPage(0);
          }}
          inputProps={{ 'data-testid': 'period-due-search-input' }}
        />
        <ReportExportButtons
          onExport={(fmt) => reportsApi.exportPeriodDue(buildParams(false), fmt)}
        />
      </Stack>

      {loading && <LinearProgress />}
      {errorMsg && <Alert severity="error">{errorMsg}</Alert>}

      <TableContainer component={Paper} variant="outlined">
        <Table size="small">
          <TableHead>
            <TableRow>
              <TableCell>{t('reports:periodDue.columns.dueDate')}</TableCell>
              <TableCell>{t('reports:periodDue.columns.loanNumber')}</TableCell>
              <TableCell align="right">{t('reports:periodDue.columns.seqNo')}</TableCell>
              <TableCell>{t('reports:periodDue.columns.borrower')}</TableCell>
              <TableCell>{t('reports:periodDue.columns.mobile')}</TableCell>
              <TableCell>{t('reports:periodDue.columns.branch')}</TableCell>
              <TableCell>{t('reports:periodDue.columns.agent')}</TableCell>
              <TableCell align="right">{t('reports:periodDue.columns.principalDue')}</TableCell>
              <TableCell align="right">{t('reports:periodDue.columns.interestDue')}</TableCell>
              <TableCell align="right">{t('reports:periodDue.columns.amountDue')}</TableCell>
              <TableCell align="right">{t('reports:periodDue.columns.paidAmount')}</TableCell>
              <TableCell align="right">{t('reports:periodDue.columns.balanceDue')}</TableCell>
              <TableCell>{t('reports:periodDue.columns.status')}</TableCell>
              <TableCell>{t('reports:periodDue.columns.migrated')}</TableCell>
            </TableRow>
          </TableHead>
          <TableBody>
            {data && data.rows.length > 0 ? (
              data.rows.map((r) => (
                <TableRow key={r.installmentId} hover>
                  <TableCell>{formatDate(r.dueDate)}</TableCell>
                  <TableCell>{r.loanNumber}</TableCell>
                  <TableCell align="right">{r.seqNo}</TableCell>
                  <TableCell>{r.borrowerName}</TableCell>
                  <TableCell>{r.mobile}</TableCell>
                  <TableCell>{r.branchName}</TableCell>
                  <TableCell>{r.agentName}</TableCell>
                  <TableCell align="right">{formatMoney(r.principalDue)}</TableCell>
                  <TableCell align="right">{formatMoney(r.interestDue)}</TableCell>
                  <TableCell align="right">{formatMoney(r.amountDue)}</TableCell>
                  <TableCell align="right">{formatMoney(r.paidAmount)}</TableCell>
                  <TableCell align="right">{formatMoney(r.balanceDue)}</TableCell>
                  <TableCell>
                    <Chip
                      size="small"
                      label={t(`reports:periodDue.rowStatuses.${r.status}`, r.status)}
                      color={statusColor(r.status)}
                    />
                  </TableCell>
                  <TableCell>{r.migrated ? t('reports:common.yes') : t('reports:common.no')}</TableCell>
                </TableRow>
              ))
            ) : (
              <TableRow>
                <TableCell colSpan={14} align="center">
                  {t('reports:common.noRows')}
                </TableCell>
              </TableRow>
            )}
          </TableBody>
          {data && (
            <TableFooter>
              <TableRow data-testid="period-due-totals-row">
                <TableCell colSpan={7}>
                  <strong>
                    {t('reports:common.totals')} (
                    {t('reports:periodDue.summaryCount', {
                      instalments: data.totals.instalments,
                      loans: data.totals.loans,
                    })}
                    )
                  </strong>
                </TableCell>
                <TableCell align="right"><strong>{formatMoney(data.totals.principalDue)}</strong></TableCell>
                <TableCell align="right"><strong>{formatMoney(data.totals.interestDue)}</strong></TableCell>
                <TableCell align="right"><strong>{formatMoney(data.totals.amountDue)}</strong></TableCell>
                <TableCell align="right"><strong>{formatMoney(data.totals.paidAmount)}</strong></TableCell>
                <TableCell align="right"><strong>{formatMoney(data.totals.balanceDue)}</strong></TableCell>
                <TableCell colSpan={2} />
              </TableRow>
            </TableFooter>
          )}
        </Table>
        <TablePagination
          component="div"
          count={data?.totalRows ?? 0}
          rowsPerPageOptions={[20, 50, 100]}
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
