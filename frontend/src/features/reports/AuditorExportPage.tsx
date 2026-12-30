import { useCallback, useEffect, useState } from 'react';
import {
  Alert,
  Button,
  Card,
  CardContent,
  Chip,
  MenuItem,
  Stack,
  TextField,
  Typography,
} from '@mui/material';
import dayjs from 'dayjs';
import { useTranslation } from 'react-i18next';
import { useSelector } from 'react-redux';
import type { RootState } from '../../app/store';
import { toApiError } from '../../shared/api/client';
import { formatMoney } from '../../shared/format';
import { ReportExportButtons } from './ReportExportButtons';
import { reportsApi, type AuditorExportSummary, type ExportFormat } from './reportsApi';

const ENTRY_TYPES = [
  '',
  'RECEIPT',
  'DISBURSEMENT',
  'CHARGE',
  'WAIVER',
  'REBATE',
  'REVERSAL',
  'WRITE_OFF',
  'HANDOVER',
] as const;

const LOAN_STATUSES = [
  '',
  'ACTIVE',
  'OVERDUE',
  'NPA',
  'CLOSED',
  'FORECLOSED',
  'WRITTEN_OFF',
] as const;

export function AuditorExportPage() {
  const { t } = useTranslation(['reports', 'errors', 'common']);
  const workspace = useSelector((state: RootState) => state.auth.workspace);
  const today = dayjs().format('YYYY-MM-DD');
  const monthStart = dayjs().startOf('month').format('YYYY-MM-DD');

  const [from, setFrom] = useState(monthStart);
  const [to, setTo] = useState(today);
  const [asOf, setAsOf] = useState(today);
  const [entryType, setEntryType] = useState('');
  const [accountCode, setAccountCode] = useState('');
  const [status, setStatus] = useState('');

  const [summary, setSummary] = useState<AuditorExportSummary | null>(null);
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const loadSummary = useCallback(async () => {
    setLoading(true);
    setError(null);
    try {
      const data = await reportsApi.auditorSummary({
        from,
        to,
        asOf,
        entryType: entryType || undefined,
        accountCode: accountCode.trim() || undefined,
        status: status || undefined,
      });
      setSummary(data);
    } catch (err) {
      const apiErr = toApiError(err);
      setError(t(`errors:${apiErr.code}`, { defaultValue: apiErr.detail || apiErr.title }));
    } finally {
      setLoading(false);
    }
  }, [from, to, asOf, entryType, accountCode, status, t]);

  useEffect(() => {
    void loadSummary();
  }, [loadSummary]);

  const handleJournalExport = (format: ExportFormat) =>
    reportsApi.exportAuditorJournal(
      {
        from,
        to,
        entryType: entryType || undefined,
        accountCode: accountCode.trim() || undefined,
      },
      format,
    );

  const handleTrialBalanceExport = (format: ExportFormat) =>
    reportsApi.exportAuditorTrialBalance({ asOf }, format);

  const handleLoanStatementsExport = (format: ExportFormat) =>
    reportsApi.exportAuditorLoanStatements(
      {
        from,
        to,
        status: status || undefined,
      },
      format,
    );

  return (
    <Stack spacing={2.5} data-testid="auditor-export-page">
      <Stack direction={{ xs: 'column', sm: 'row' }} justifyContent="space-between" alignItems={{ sm: 'center' }} spacing={1}>
        <Stack spacing={0.5}>
          <Stack direction="row" spacing={1} alignItems="center">
            <Typography variant="h5" fontWeight={700}>
              {t('reports:auditor.title')}
            </Typography>
            {workspace && (
              <Chip
                size="small"
                color="primary"
                label={t(`common:workspaces.${workspace}`)}
                data-testid="auditor-workspace-badge"
              />
            )}
          </Stack>
          <Typography variant="body2" color="text.secondary">
            {t('reports:auditor.subtitle')}
          </Typography>
        </Stack>
        <Button
          variant="outlined"
          onClick={() => void loadSummary()}
          disabled={loading}
          data-testid="auditor-check-counts"
        >
          {t('reports:auditor.checkCounts')}
        </Button>
      </Stack>

      {error && <Alert severity="error">{error}</Alert>}

      {/* 1. Journal Export */}
      <Card variant="outlined" data-testid="auditor-card-journal">
        <CardContent>
          <Stack spacing={2}>
            <Stack direction={{ xs: 'column', sm: 'row' }} justifyContent="space-between" alignItems={{ sm: 'center' }} spacing={1}>
              <Stack spacing={0.25}>
                <Typography variant="h6" fontWeight={600}>
                  {t('reports:auditor.journalTitle')}
                </Typography>
                <Typography variant="body2" color="text.secondary">
                  {t('reports:auditor.journalDesc')}
                </Typography>
              </Stack>
              {summary && (
                <Chip
                  size="small"
                  label={t('reports:auditor.rowsCount', { count: summary.journalLineCount })}
                  data-testid="auditor-journal-count"
                />
              )}
            </Stack>

            <Stack direction={{ xs: 'column', md: 'row' }} spacing={2} alignItems={{ md: 'center' }}>
              <TextField
                label={t('reports:common.from')}
                type="date"
                size="small"
                value={from}
                onChange={(e) => setFrom(e.target.value)}
                slotProps={{ inputLabel: { shrink: true } }}
              />
              <TextField
                label={t('reports:common.to')}
                type="date"
                size="small"
                value={to}
                onChange={(e) => setTo(e.target.value)}
                slotProps={{ inputLabel: { shrink: true } }}
              />
              <TextField
                label={t('reports:auditor.entryType')}
                select
                size="small"
                value={entryType}
                onChange={(e) => setEntryType(e.target.value)}
                sx={{ minWidth: 160 }}
              >
                <MenuItem value="">{t('reports:common.all')}</MenuItem>
                {ENTRY_TYPES.filter(Boolean).map((type) => (
                  <MenuItem key={type} value={type}>{type}</MenuItem>
                ))}
              </TextField>
              <TextField
                label={t('reports:auditor.accountCode')}
                size="small"
                value={accountCode}
                onChange={(e) => setAccountCode(e.target.value)}
                placeholder="1010"
                sx={{ width: 130 }}
              />
              <ReportExportButtons
                onExport={handleJournalExport}
                action="report.auditor.export"
                testIdPrefix="auditor-journal-export"
              />
            </Stack>
          </Stack>
        </CardContent>
      </Card>

      {/* 2. Trial Balance Export */}
      <Card variant="outlined" data-testid="auditor-card-trial-balance">
        <CardContent>
          <Stack spacing={2}>
            <Stack direction={{ xs: 'column', sm: 'row' }} justifyContent="space-between" alignItems={{ sm: 'center' }} spacing={1}>
              <Stack spacing={0.25}>
                <Typography variant="h6" fontWeight={600}>
                  {t('reports:auditor.trialBalanceTitle')}
                </Typography>
                <Typography variant="body2" color="text.secondary">
                  {t('reports:auditor.trialBalanceDesc')}
                </Typography>
              </Stack>
              {summary && (
                <Stack direction="row" spacing={1} alignItems="center">
                  <Chip
                    size="small"
                    label={t('reports:auditor.accountsCount', { count: summary.trialBalanceAccountCount })}
                  />
                  <Chip
                    size="small"
                    color={summary.trialBalanceBalanced ? 'success' : 'error'}
                    label={
                      summary.trialBalanceBalanced
                        ? t('reports:auditor.balanced')
                        : `${t('reports:auditor.unbalanced')} (${formatMoney(summary.trialBalanceDifference)})`
                    }
                    data-testid="auditor-tb-balance-chip"
                  />
                </Stack>
              )}
            </Stack>

            <Stack direction={{ xs: 'column', md: 'row' }} spacing={2} alignItems={{ md: 'center' }}>
              <TextField
                label={t('reports:common.asOf')}
                type="date"
                size="small"
                value={asOf}
                onChange={(e) => setAsOf(e.target.value)}
                slotProps={{ inputLabel: { shrink: true } }}
              />
              <ReportExportButtons
                onExport={handleTrialBalanceExport}
                action="report.auditor.export"
                testIdPrefix="auditor-tb-export"
              />
            </Stack>
          </Stack>
        </CardContent>
      </Card>

      {/* 3. Loan Statements Pack */}
      <Card variant="outlined" data-testid="auditor-card-loan-statements">
        <CardContent>
          <Stack spacing={2}>
            <Stack direction={{ xs: 'column', sm: 'row' }} justifyContent="space-between" alignItems={{ sm: 'center' }} spacing={1}>
              <Stack spacing={0.25}>
                <Typography variant="h6" fontWeight={600}>
                  {t('reports:auditor.loanStatementsTitle')}
                </Typography>
                <Typography variant="body2" color="text.secondary">
                  {t('reports:auditor.loanStatementsDesc')}
                </Typography>
              </Stack>
              {summary && (
                <Chip
                  size="small"
                  label={t('reports:auditor.packCounts', {
                    loans: summary.loanCount,
                    receipts: summary.receiptCount,
                    charges: summary.chargeCount,
                  })}
                  data-testid="auditor-pack-count"
                />
              )}
            </Stack>

            <Stack direction={{ xs: 'column', md: 'row' }} spacing={2} alignItems={{ md: 'center' }}>
              <TextField
                label={t('reports:common.from')}
                type="date"
                size="small"
                value={from}
                onChange={(e) => setFrom(e.target.value)}
                slotProps={{ inputLabel: { shrink: true } }}
              />
              <TextField
                label={t('reports:common.to')}
                type="date"
                size="small"
                value={to}
                onChange={(e) => setTo(e.target.value)}
                slotProps={{ inputLabel: { shrink: true } }}
              />
              <TextField
                label={t('reports:common.status')}
                select
                size="small"
                value={status}
                onChange={(e) => setStatus(e.target.value)}
                sx={{ minWidth: 160 }}
              >
                <MenuItem value="">{t('reports:common.all')}</MenuItem>
                {LOAN_STATUSES.filter(Boolean).map((st) => (
                  <MenuItem key={st} value={st}>{st}</MenuItem>
                ))}
              </TextField>
              <ReportExportButtons
                onExport={handleLoanStatementsExport}
                action="report.auditor.export"
                testIdPrefix="auditor-pack-export"
              />
            </Stack>
          </Stack>
        </CardContent>
      </Card>
    </Stack>
  );
}
