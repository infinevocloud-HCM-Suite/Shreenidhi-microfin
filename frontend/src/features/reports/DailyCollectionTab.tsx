import { useCallback, useEffect, useState } from 'react';
import {
  Alert,
  Card,
  CardContent,
  FormControl,
  Grid,
  InputLabel,
  LinearProgress,
  MenuItem,
  Paper,
  Select,
  Stack,
  Tab,
  Table,
  TableBody,
  TableCell,
  TableContainer,
  TableFooter,
  TableHead,
  TablePagination,
  TableRow,
  Tabs,
  TextField,
  Typography,
} from '@mui/material';
import { useTranslation } from 'react-i18next';
import { toApiError } from '../../shared/api/client';
import { resolveErrorMessage } from '../../shared/api/errorMessage';
import { APP_TIMEZONE, dayjs, formatDate, formatMoney, formatPercent } from '../../shared/format';
import { useMyBranches } from '../../shared/filters/useMyBranches';
import { ReportExportButtons } from './ReportExportButtons';
import {
  reportsApi,
  type DailyCollectionSheetKey,
  type DailyLoanRow,
  type DailySummary,
  type MonthlyDuesSheet,
  type PageResponse,
} from './reportsApi';

type SubSheetTab = 'SUMMARY' | DailyCollectionSheetKey;

function formatMonthHeader(key: string, olderLabel: string): string {
  if (key === 'OLDER') return olderLabel;
  return dayjs(`${key}-01`).format('MMM-YYYY');
}

export function DailyCollectionTab() {
  const { t } = useTranslation(['reports', 'errors']);
  const { branches, scope } = useMyBranches('report.daily_collection.view', true);
  const today = dayjs().tz(APP_TIMEZONE).format('YYYY-MM-DD');

  const [asOf, setAsOf] = useState(today);
  const [branchId, setBranchId] = useState('');
  const [activeSheet, setActiveSheet] = useState<SubSheetTab>('SUMMARY');
  const [page, setPage] = useState(0);
  const [size, setSize] = useState(20);

  const [summary, setSummary] = useState<DailySummary | null>(null);
  const [loanDetails, setLoanDetails] = useState<PageResponse<DailyLoanRow> | null>(null);
  const [monthlySheet, setMonthlySheet] = useState<MonthlyDuesSheet | null>(null);
  const [loading, setLoading] = useState(false);
  const [errorMsg, setErrorMsg] = useState<string | null>(null);

  const loadData = useCallback(async () => {
    setLoading(true);
    setErrorMsg(null);
    try {
      const baseParams = { asOf, branchId: branchId || undefined };
      if (activeSheet === 'SUMMARY') {
        const res = await reportsApi.dailySummary(baseParams);
        setSummary(res);
      } else if (activeSheet === 'LOAN_DETAILS') {
        const res = await reportsApi.dailySheet<PageResponse<DailyLoanRow>>('LOAN_DETAILS', {
          ...baseParams,
          page,
          size,
        });
        setLoanDetails(res);
      } else {
        const res = await reportsApi.dailySheet<MonthlyDuesSheet>(activeSheet, {
          ...baseParams,
          page,
          size,
        });
        setMonthlySheet(res);
      }
    } catch (err) {
      setErrorMsg(resolveErrorMessage(toApiError(err), t));
    } finally {
      setLoading(false);
    }
  }, [activeSheet, asOf, branchId, page, size, t]);

  useEffect(() => {
    void loadData();
  }, [loadData]);

  return (
    <Stack spacing={2} data-testid="daily-collection-tab">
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
          inputProps={{ 'data-testid': 'daily-asof-input' }}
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
              data-testid="daily-branch-select"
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
        <ReportExportButtons
          onExport={(fmt) =>
            reportsApi.exportDailyCollection({ asOf, branchId: branchId || undefined }, fmt)
          }
        />
      </Stack>

      <Tabs
        value={activeSheet}
        onChange={(_, next: SubSheetTab) => {
          setActiveSheet(next);
          setPage(0);
        }}
        variant="scrollable"
        scrollButtons="auto"
        data-testid="daily-sheet-tabs"
      >
        <Tab value="SUMMARY" label={t('reports:daily.sheets.summary')} />
        <Tab value="LOAN_DETAILS" label={t('reports:daily.sheets.loanDetails')} />
        <Tab value="MONTHLY_DUES" label={t('reports:daily.sheets.monthlyDues')} />
        <Tab value="DEFAULTERS_TILL_DATE" label={t('reports:daily.sheets.defaultersTillDate')} />
        <Tab value="PREVIOUS_MONTHS" label={t('reports:daily.sheets.previousMonths')} />
      </Tabs>

      {loading && <LinearProgress />}
      {errorMsg && <Alert severity="error">{errorMsg}</Alert>}

      {activeSheet === 'SUMMARY' && summary && (
        <Stack spacing={2}>
          <Grid container spacing={1.5}>
            {[
              [t('reports:daily.cards.fundsDeployed'), formatMoney(summary.fundsDeployed)],
              [t('reports:daily.cards.totalCollected'), formatMoney(summary.totalCollected)],
              [t('reports:daily.cards.outstanding'), formatMoney(summary.outstanding)],
              [t('reports:daily.cards.expectedToday'), formatMoney(summary.expectedToday)],
              [t('reports:daily.cards.collectedToday'), formatMoney(summary.collectedToday)],
              [t('reports:daily.cards.efficiency'), formatPercent(summary.efficiencyPercent)],
            ].map(([label, val]) => (
              <Grid size={{ xs: 6, sm: 4, md: 2 }} key={label}>
                <Card variant="outlined">
                  <CardContent sx={{ py: 1.5, '&:last-child': { pb: 1.5 } }}>
                    <Typography variant="caption" color="text.secondary">
                      {label}
                    </Typography>
                    <Typography variant="subtitle1" fontWeight={700}>
                      {val}
                    </Typography>
                  </CardContent>
                </Card>
              </Grid>
            ))}
          </Grid>

          <TableContainer component={Paper} variant="outlined">
            <Table size="small">
              <TableHead>
                <TableRow>
                  <TableCell>{t('reports:daily.columns.branch')}</TableCell>
                  <TableCell align="right">{t('reports:daily.cards.fundsDeployed')}</TableCell>
                  <TableCell align="right">{t('reports:daily.cards.totalCollected')}</TableCell>
                  <TableCell align="right">{t('reports:daily.cards.outstanding')}</TableCell>
                  <TableCell align="right">{t('reports:daily.cards.expectedToday')}</TableCell>
                  <TableCell align="right">{t('reports:daily.cards.collectedToday')}</TableCell>
                  <TableCell align="right">{t('reports:daily.cards.emiToday')}</TableCell>
                  <TableCell align="right">{t('reports:daily.cards.penaltyToday')}</TableCell>
                  <TableCell align="right">{t('reports:daily.cards.feeToday')}</TableCell>
                  <TableCell align="right">{t('reports:daily.cards.otherToday')}</TableCell>
                  <TableCell align="right">{t('reports:daily.cards.overdue')}</TableCell>
                  <TableCell align="right">{t('reports:daily.cards.advance')}</TableCell>
                  <TableCell align="right">{t('reports:daily.cards.monthExpected')}</TableCell>
                  <TableCell align="right">{t('reports:daily.cards.monthCollected')}</TableCell>
                  <TableCell align="right">{t('reports:daily.cards.monthShortfall')}</TableCell>
                  <TableCell align="right">{t('reports:daily.cards.efficiency')}</TableCell>
                </TableRow>
              </TableHead>
              <TableBody>
                {summary.branches.map((b) => (
                  <TableRow key={b.branchId} hover>
                    <TableCell>{b.branchName}</TableCell>
                    <TableCell align="right">{formatMoney(b.fundsDeployed)}</TableCell>
                    <TableCell align="right">{formatMoney(b.totalCollected)}</TableCell>
                    <TableCell align="right">{formatMoney(b.outstanding)}</TableCell>
                    <TableCell align="right">{formatMoney(b.expectedToday)}</TableCell>
                    <TableCell align="right">{formatMoney(b.collectedToday)}</TableCell>
                    <TableCell align="right">{formatMoney(b.emiPaidToday)}</TableCell>
                    <TableCell align="right">{formatMoney(b.penaltyPaidToday)}</TableCell>
                    <TableCell align="right">{formatMoney(b.feePaidToday)}</TableCell>
                    <TableCell align="right">{formatMoney(b.otherPaidToday)}</TableCell>
                    <TableCell align="right">{formatMoney(b.overdue)}</TableCell>
                    <TableCell align="right">{formatMoney(b.advance)}</TableCell>
                    <TableCell align="right">{formatMoney(b.monthExpected)}</TableCell>
                    <TableCell align="right">{formatMoney(b.monthCollected)}</TableCell>
                    <TableCell align="right">{formatMoney(b.monthShortfall)}</TableCell>
                    <TableCell align="right">{formatPercent(b.efficiencyPercent)}</TableCell>
                  </TableRow>
                ))}
              </TableBody>
            </Table>
          </TableContainer>
        </Stack>
      )}

      {activeSheet === 'LOAN_DETAILS' && (
        <TableContainer component={Paper} variant="outlined" data-testid="daily-loan-details-table">
          <Table size="small">
            <TableHead>
              <TableRow>
                <TableCell>{t('reports:daily.columns.loanNumber')}</TableCell>
                <TableCell>{t('reports:daily.columns.borrower')}</TableCell>
                <TableCell>{t('reports:daily.columns.branch')}</TableCell>
                <TableCell align="right">{t('reports:daily.columns.disbursed')}</TableCell>
                <TableCell align="right">{t('reports:daily.columns.todayEmi')}</TableCell>
                <TableCell align="right">{t('reports:daily.columns.todayPaid')}</TableCell>
                <TableCell align="right">{t('reports:daily.columns.todayEmiPaid')}</TableCell>
                <TableCell align="right">{t('reports:daily.columns.todayPenaltyPaid')}</TableCell>
                <TableCell>{t('reports:daily.columns.emiOnly')}</TableCell>
                <TableCell align="right">{t('reports:daily.columns.totalPaid')}</TableCell>
                <TableCell align="right">{t('reports:daily.columns.outstanding')}</TableCell>
                <TableCell align="right">{t('reports:daily.columns.overdue')}</TableCell>
                <TableCell align="right">{t('reports:daily.columns.advance')}</TableCell>
                <TableCell align="right">{t('reports:daily.columns.dueTillDate')}</TableCell>
                <TableCell align="right">{t('reports:daily.columns.receivedTillDate')}</TableCell>
                <TableCell align="right">{t('reports:daily.columns.totalPenaltyPaid')}</TableCell>
                <TableCell align="right">{t('reports:daily.columns.totalPenaltyDue')}</TableCell>
                <TableCell>{t('reports:daily.columns.status')}</TableCell>
                <TableCell>{t('reports:daily.columns.lastCollectionDate')}</TableCell>
                <TableCell>{t('reports:daily.columns.migrated')}</TableCell>
              </TableRow>
            </TableHead>
            <TableBody>
              {loanDetails && loanDetails.content.length > 0 ? (
                loanDetails.content.map((r) => (
                  <TableRow key={r.loanId} hover>
                    <TableCell>{r.loanNumber}</TableCell>
                    <TableCell>{r.borrowerName}</TableCell>
                    <TableCell>{r.branchName}</TableCell>
                    <TableCell align="right">{formatMoney(r.disbursed)}</TableCell>
                    <TableCell align="right">{formatMoney(r.todayEmi)}</TableCell>
                    <TableCell align="right">{formatMoney(r.todayPaid)}</TableCell>
                    <TableCell align="right">{formatMoney(r.todayEmiPaid)}</TableCell>
                    <TableCell align="right">{formatMoney(r.todayPenaltyPaid)}</TableCell>
                    <TableCell>{r.emiOnly ? t('reports:common.yes') : t('reports:common.no')}</TableCell>
                    <TableCell align="right">{formatMoney(r.totalPaid)}</TableCell>
                    <TableCell align="right">{formatMoney(r.outstanding)}</TableCell>
                    <TableCell align="right">{formatMoney(r.overdue)}</TableCell>
                    <TableCell align="right">{formatMoney(r.advance)}</TableCell>
                    <TableCell align="right">{formatMoney(r.dueTillDate)}</TableCell>
                    <TableCell align="right">{formatMoney(r.receivedTillDate)}</TableCell>
                    <TableCell align="right">{formatMoney(r.totalPenaltyPaid)}</TableCell>
                    <TableCell align="right">{formatMoney(r.totalPenaltyDue)}</TableCell>
                    <TableCell>{r.status}</TableCell>
                    <TableCell>{formatDate(r.lastCollectionDate)}</TableCell>
                    <TableCell>{r.migrated ? t('reports:common.yes') : t('reports:common.no')}</TableCell>
                  </TableRow>
                ))
              ) : (
                <TableRow>
                  <TableCell colSpan={20} align="center">
                    {t('reports:common.noRows')}
                  </TableCell>
                </TableRow>
              )}
            </TableBody>
          </Table>
          <TablePagination
            component="div"
            count={loanDetails?.totalElements ?? 0}
            page={page}
            onPageChange={(_, p) => setPage(p)}
            rowsPerPage={size}
            onRowsPerPageChange={(e) => {
              setSize(Number(e.target.value));
              setPage(0);
            }}
          />
        </TableContainer>
      )}

      {activeSheet !== 'SUMMARY' && activeSheet !== 'LOAN_DETAILS' && monthlySheet && (
        <TableContainer component={Paper} variant="outlined" data-testid="daily-monthly-table">
          <Table size="small">
            <TableHead>
              <TableRow>
                <TableCell>{t('reports:daily.columns.loanNumber')}</TableCell>
                <TableCell>{t('reports:daily.columns.borrower')}</TableCell>
                {monthlySheet.months.map((m) => (
                  <TableCell key={m} align="right">
                    {formatMonthHeader(m, t('reports:daily.columns.older'))}
                  </TableCell>
                ))}
                {monthlySheet.penaltyDueTotal !== null && (
                  <TableCell align="right">{t('reports:daily.columns.totalPenaltyDue')}</TableCell>
                )}
                <TableCell align="right">{t('reports:daily.columns.total')}</TableCell>
              </TableRow>
            </TableHead>
            <TableBody>
              {monthlySheet.rows.length > 0 ? (
                monthlySheet.rows.map((r) => (
                  <TableRow key={r.loanId} hover>
                    <TableCell>{r.loanNumber}</TableCell>
                    <TableCell>{r.borrowerName}</TableCell>
                    {monthlySheet.months.map((m) => (
                      <TableCell key={m} align="right">
                        {formatMoney(r.dues[m] ?? 0)}
                      </TableCell>
                    ))}
                    {monthlySheet.penaltyDueTotal !== null && (
                      <TableCell align="right">{formatMoney(r.penaltyDue)}</TableCell>
                    )}
                    <TableCell align="right">{formatMoney(r.total)}</TableCell>
                  </TableRow>
                ))
              ) : (
                <TableRow>
                  <TableCell
                    colSpan={3 + monthlySheet.months.length + (monthlySheet.penaltyDueTotal !== null ? 1 : 0)}
                    align="center"
                  >
                    {t('reports:common.noRows')}
                  </TableCell>
                </TableRow>
              )}
            </TableBody>
            <TableFooter>
              <TableRow>
                <TableCell colSpan={2}><strong>{t('reports:common.totals')}</strong></TableCell>
                {monthlySheet.months.map((m) => (
                  <TableCell key={m} align="right">
                    <strong>{formatMoney(monthlySheet.totals[m] ?? 0)}</strong>
                  </TableCell>
                ))}
                {monthlySheet.penaltyDueTotal !== null && (
                  <TableCell align="right"><strong>{formatMoney(monthlySheet.penaltyDueTotal)}</strong></TableCell>
                )}
                <TableCell align="right"><strong>{formatMoney(monthlySheet.grandTotal)}</strong></TableCell>
              </TableRow>
            </TableFooter>
          </Table>
          <TablePagination
            component="div"
            count={monthlySheet.totalRows}
            page={page}
            onPageChange={(_, p) => setPage(p)}
            rowsPerPage={size}
            onRowsPerPageChange={(e) => {
              setSize(Number(e.target.value));
              setPage(0);
            }}
          />
        </TableContainer>
      )}
    </Stack>
  );
}

