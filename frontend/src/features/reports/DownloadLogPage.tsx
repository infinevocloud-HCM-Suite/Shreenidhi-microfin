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
  TableHead,
  TablePagination,
  TableRow,
  TextField,
  Typography,
} from '@mui/material';
import { useTranslation } from 'react-i18next';
import { toApiError } from '../../shared/api/client';
import { resolveErrorMessage } from '../../shared/api/errorMessage';
import { formatDateTime } from '../../shared/format';
import { reportsApi, type DownloadLogRow } from './reportsApi';

const REPORT_CODES = [
  'LOAN_REPORT',
  'DAILY_COLLECTION',
  'OVERDUE_EMI',
  'AGENT_EFFICIENCY',
  'LOAN_ACCOUNTS',
  'LOAN_STATEMENT',
] as const;

const FORMATS = ['SCREEN', 'XLSX', 'PDF', 'EMAIL'] as const;

export function DownloadLogPage() {
  const { t } = useTranslation(['reports', 'errors']);

  const [reportCode, setReportCode] = useState('');
  const [format, setFormat] = useState('');
  const [from, setFrom] = useState('');
  const [to, setTo] = useState('');
  const [page, setPage] = useState(0);
  const [size, setSize] = useState(20);

  const [rows, setRows] = useState<DownloadLogRow[]>([]);
  const [totalElements, setTotalElements] = useState(0);
  const [loading, setLoading] = useState(true);
  const [errorMsg, setErrorMsg] = useState<string | null>(null);

  const load = useCallback(async () => {
    setLoading(true);
    setErrorMsg(null);
    try {
      const res = await reportsApi.downloadLog({
        reportCode: reportCode || undefined,
        format: format || undefined,
        from: from || undefined,
        to: to || undefined,
        page,
        size,
      });
      setRows(res.content);
      setTotalElements(res.totalElements);
    } catch (err) {
      setErrorMsg(resolveErrorMessage(toApiError(err), t));
      setRows([]);
    } finally {
      setLoading(false);
    }
  }, [reportCode, format, from, to, page, size, t]);

  useEffect(() => {
    void load();
  }, [load]);

  return (
    <Stack spacing={2.5} data-testid="download-log-page">
      <Typography variant="h5" fontWeight={700}>
        {t('reports:downloads.title')}
      </Typography>

      <Stack direction={{ xs: 'column', md: 'row' }} spacing={1.5} alignItems={{ md: 'center' }} flexWrap="wrap">
        <FormControl size="small" sx={{ minWidth: 200 }}>
          <InputLabel>{t('reports:downloads.filters.reportCode')}</InputLabel>
          <Select
            label={t('reports:downloads.filters.reportCode')}
            value={reportCode}
            onChange={(e) => {
              setReportCode(e.target.value);
              setPage(0);
            }}
            data-testid="download-log-report-select"
          >
            <MenuItem value="">{t('reports:common.all')}</MenuItem>
            {REPORT_CODES.map((c) => (
              <MenuItem key={c} value={c}>
                {c}
              </MenuItem>
            ))}
          </Select>
        </FormControl>

        <FormControl size="small" sx={{ minWidth: 150 }}>
          <InputLabel>{t('reports:downloads.filters.format')}</InputLabel>
          <Select
            label={t('reports:downloads.filters.format')}
            value={format}
            onChange={(e) => {
              setFormat(e.target.value);
              setPage(0);
            }}
            data-testid="download-log-format-select"
          >
            <MenuItem value="">{t('reports:common.all')}</MenuItem>
            {FORMATS.map((f) => (
              <MenuItem key={f} value={f}>
                {f}
              </MenuItem>
            ))}
          </Select>
        </FormControl>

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
        />
      </Stack>

      {loading && <LinearProgress />}
      {errorMsg && <Alert severity="error">{errorMsg}</Alert>}

      <TableContainer component={Paper} variant="outlined">
        <Table size="small">
          <TableHead>
            <TableRow>
              <TableCell>{t('reports:downloads.columns.at')}</TableCell>
              <TableCell>{t('reports:downloads.columns.user')}</TableCell>
              <TableCell>{t('reports:downloads.columns.report')}</TableCell>
              <TableCell>{t('reports:downloads.columns.format')}</TableCell>
              <TableCell>{t('reports:downloads.columns.branch')}</TableCell>
              <TableCell align="right">{t('reports:downloads.columns.rowCount')}</TableCell>
              <TableCell>{t('reports:downloads.columns.filters')}</TableCell>
            </TableRow>
          </TableHead>
          <TableBody>
            {rows.length > 0 ? (
              rows.map((r) => (
                <TableRow key={r.id} hover>
                  <TableCell>{formatDateTime(r.at)}</TableCell>
                  <TableCell>{r.userName}</TableCell>
                  <TableCell>{r.reportCode}</TableCell>
                  <TableCell>
                    <Chip size="small" label={r.format} />
                  </TableCell>
                  <TableCell>{r.branchName ?? t('reports:common.allBranches')}</TableCell>
                  <TableCell align="right">{r.rowCount}</TableCell>
                  <TableCell>{JSON.stringify(r.filters)}</TableCell>
                </TableRow>
              ))
            ) : (
              <TableRow>
                <TableCell colSpan={7} align="center">
                  {t('reports:common.noRows')}
                </TableCell>
              </TableRow>
            )}
          </TableBody>
        </Table>
        <TablePagination
          component="div"
          count={totalElements}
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

