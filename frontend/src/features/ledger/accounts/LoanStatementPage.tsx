import { useEffect, useState } from 'react';
import ArrowBackIcon from '@mui/icons-material/ArrowBack';
import DownloadIcon from '@mui/icons-material/Download';
import GavelIcon from '@mui/icons-material/Gavel';
import PaymentsIcon from '@mui/icons-material/Payments';
import UpdateIcon from '@mui/icons-material/Update';
import {
  Alert,
  Box,
  Button,
  Card,
  CardContent,
  Chip,
  Divider,
  Grid,
  LinearProgress,
  Stack,
  Tab,
  Tabs,
  Typography,
} from '@mui/material';
import { useTranslation } from 'react-i18next';
import { Navigate, useNavigate, useParams } from 'react-router';
import { toApiError } from '../../../shared/api/client';
import { resolveErrorMessage } from '../../../shared/api/errorMessage';
import { formatDate, formatMoney } from '../../../shared/format';
import { Can } from '../../core/auth/Can';
import { loanAccountsApi, statusChipColor, type ExportFormat, type LoanStatementResponse } from './loanAccountsApi';
import { StatementChargesTab } from './StatementChargesTab';
import { StatementReceiptsTab } from './StatementReceiptsTab';
import { StatementScheduleTab } from './StatementScheduleTab';
import { StatementStatusTab } from './StatementStatusTab';

const OPEN_STATUSES = new Set(['ACTIVE', 'OVERDUE', 'NPA']);

export function LoanStatementPage() {
  const { t } = useTranslation(['loans', 'errors']);
  const navigate = useNavigate();
  const { loanId: rawLoanId } = useParams();

  const isPositiveInt = Boolean(rawLoanId && /^[1-9]\d*$/.test(rawLoanId));
  const loanId = isPositiveInt ? Number(rawLoanId) : null;

  const [statement, setStatement] = useState<LoanStatementResponse | null>(null);
  const [loading, setLoading] = useState(isPositiveInt);
  const [error, setError] = useState<string | null>(null);
  const [exportError, setExportError] = useState<string | null>(null);
  const [exporting, setExporting] = useState<ExportFormat | null>(null);
  const [tab, setTab] = useState(0);

  useEffect(() => {
    if (loanId === null) {
      return;
    }
    let active = true;
    setLoading(true);
    setError(null);
    loanAccountsApi.statement(loanId)
      .then((res) => {
        if (active) setStatement(res);
      })
      .catch((err) => {
        if (active) setError(resolveErrorMessage(toApiError(err), t));
      })
      .finally(() => {
        if (active) setLoading(false);
      });
    return () => {
      active = false;
    };
  }, [loanId, t]);

  if (!isPositiveInt) {
    return <Navigate to="/not-found" replace />;
  }

  const handleExport = async (format: ExportFormat) => {
    if (!statement) return;
    setExporting(format);
    setExportError(null);
    try {
      await loanAccountsApi.exportStatement(statement.summary.loanId, statement.summary.loanNumber, format);
    } catch (err) {
      setExportError(resolveErrorMessage(toApiError(err), t));
    } finally {
      setExporting(null);
    }
  };

  if (loading) {
    return <LinearProgress />;
  }

  if (error || !statement) {
    return (
      <Stack spacing={2}>
        <Button startIcon={<ArrowBackIcon />} onClick={() => navigate('/app/loans')} sx={{ alignSelf: 'flex-start' }}>
          {t('loans:statement.backToList')}
        </Button>
        <Alert severity="error">{error || t('errors:NOT_FOUND')}</Alert>
      </Stack>
    );
  }

  const s = statement.summary;
  const isOpen = OPEN_STATUSES.has(s.status);

  return (
    <Stack spacing={2.5} data-testid="loan-statement-page">
      <Stack direction={{ xs: 'column', md: 'row' }} justifyContent="space-between" alignItems={{ md: 'center' }} spacing={1.5}>
        <Stack spacing={0.5}>
          <Button
            startIcon={<ArrowBackIcon />}
            onClick={() => navigate('/app/loans')}
            size="small"
            sx={{ alignSelf: 'flex-start' }}
          >
            {t('loans:statement.backToList')}
          </Button>
          <Stack direction="row" spacing={1} alignItems="center" flexWrap="wrap">
            <Typography variant="h5" fontWeight={700}>
              {s.loanNumber}
            </Typography>
            <Chip
              size="small"
              label={t(`loans:status.${s.status}`, { defaultValue: s.status })}
              color={statusChipColor(s.status)}
              variant="outlined"
            />
            {s.dpd > 0 ? (
              <Chip size="small" color="warning" label={t('loans:statement.dpdValue', { count: s.dpd })} />
            ) : null}
            {s.pastTenure ? (
              <Chip size="small" color="error" variant="outlined" label={t('loans:statement.pastTenure')} />
            ) : null}
            {s.totalRebated > 0 ? (
              <Chip
                size="small"
                color="info"
                variant="outlined"
                label={t('loans:statement.badges.rebated', { amount: formatMoney(s.totalRebated, { paise: 'always' }) })}
                data-testid="rebated-badge"
              />
            ) : null}
            {s.totalWrittenOff > 0 ? (
              <Chip
                size="small"
                color="error"
                variant="outlined"
                label={t('loans:statement.badges.writtenOff', { amount: formatMoney(s.totalWrittenOff, { paise: 'always' }) })}
                data-testid="written-off-badge"
              />
            ) : null}
          </Stack>
        </Stack>

        <Stack direction="row" spacing={1} flexWrap="wrap" useFlexGap>
          {isOpen ? (
            <Can action="collection.record">
              <Button
                variant="contained"
                size="small"
                startIcon={<PaymentsIcon />}
                onClick={() => navigate(`/app/collection/receipt?loanNumber=${encodeURIComponent(s.loanNumber)}`)}
                data-testid="statement-collect-btn"
              >
                {t('loans:statement.actions.collect')}
              </Button>
            </Can>
          ) : null}
          <Can action="penalty.view">
            <Button
              variant="outlined"
              size="small"
              startIcon={<GavelIcon />}
              onClick={() => navigate(`/app/penalties?loanId=${s.loanId}`)}
              data-testid="statement-penalties-btn"
            >
              {t('loans:statement.actions.penalties')}
            </Button>
          </Can>
          <Can action="loan.status.view">
            <Button
              variant="outlined"
              size="small"
              startIcon={<UpdateIcon />}
              onClick={() => navigate(`/app/loans/status?loanId=${s.loanId}`)}
              data-testid="statement-status-btn"
            >
              {t('loans:statement.actions.loanStatus')}
            </Button>
          </Can>
          <Can action="loan.account.export">
            <Button
              variant="outlined"
              size="small"
              startIcon={<DownloadIcon />}
              disabled={exporting !== null}
              onClick={() => void handleExport('XLSX')}
              data-testid="statement-export-xlsx-btn"
            >
              {t('loans:statement.actions.exportExcel')}
            </Button>
            <Button
              variant="outlined"
              size="small"
              startIcon={<DownloadIcon />}
              disabled={exporting !== null}
              onClick={() => void handleExport('PDF')}
              data-testid="statement-export-pdf-btn"
            >
              {t('loans:statement.actions.exportPdf')}
            </Button>
          </Can>
        </Stack>
      </Stack>

      {exportError ? <Alert severity="error">{exportError}</Alert> : null}

      <Grid container spacing={1.5}>
        <Grid size={{ xs: 12, sm: 6, md: 2.4 }}>
          <Card variant="outlined" sx={{ height: '100%' }}>
            <CardContent>
              <Typography variant="caption" color="text.secondary">{t('loans:statement.kpi.principalTitle')}</Typography>
              <Typography variant="h6" fontWeight={700}>{formatMoney(s.principal, { paise: 'always' })}</Typography>
              <Typography variant="caption" color="text.secondary" display="block">
                {t('loans:statement.kpi.totalInterest', { amount: formatMoney(s.totalInterest, { paise: 'always' }) })}
              </Typography>
              <Typography variant="caption" color="text.secondary" display="block">
                {t('loans:statement.kpi.totalReceivable', { amount: formatMoney(s.totalReceivable, { paise: 'always' }) })}
              </Typography>
            </CardContent>
          </Card>
        </Grid>

        <Grid size={{ xs: 12, sm: 6, md: 2.4 }}>
          <Card variant="outlined" sx={{ height: '100%' }}>
            <CardContent>
              <Typography variant="caption" color="text.secondary">{t('loans:statement.kpi.collectedTitle')}</Typography>
              <Typography variant="h6" fontWeight={700}>{formatMoney(s.totalCollected, { paise: 'always' })}</Typography>
              <Typography variant="caption" color="text.secondary" display="block">
                {t('loans:statement.kpi.instalmentPaid', { amount: formatMoney(s.instalmentPaid, { paise: 'always' }) })}
              </Typography>
            </CardContent>
          </Card>
        </Grid>

        <Grid size={{ xs: 12, sm: 6, md: 2.4 }}>
          <Card variant="outlined" sx={{ height: '100%' }} data-testid="kpi-total-due">
            <CardContent>
              <Typography variant="caption" color="text.secondary">{t('loans:statement.kpi.totalDueTitle')}</Typography>
              <Typography variant="h6" fontWeight={700}>{formatMoney(s.instalmentOutstanding, { paise: 'always' })}</Typography>
              <Stack direction="row" justifyContent="space-between" spacing={1}>
                <Typography variant="caption" color="warning.main">
                  {t('loans:statement.kpi.overdue')}: {formatMoney(s.overdueAmount, { paise: 'always' })}
                </Typography>
                <Typography variant="caption" color="text.secondary">
                  {t('loans:statement.kpi.notYetDue')}: {formatMoney(s.notYetDueAmount, { paise: 'always' })}
                </Typography>
              </Stack>
              {s.dueTodayAmount > 0 ? (
                <Typography variant="caption" color="info.main" display="block">
                  {t('loans:statement.kpi.dueToday', { amount: formatMoney(s.dueTodayAmount, { paise: 'always' }) })}
                </Typography>
              ) : null}
            </CardContent>
          </Card>
        </Grid>

        <Grid size={{ xs: 12, sm: 6, md: 2.4 }}>
          <Card variant="outlined" sx={{ height: '100%' }}>
            <CardContent>
              <Typography variant="caption" color="text.secondary">{t('loans:statement.kpi.chargesTitle')}</Typography>
              <Typography variant="h6" fontWeight={700}>{formatMoney(s.chargesOutstanding, { paise: 'always' })}</Typography>
              <Typography variant="caption" color="text.secondary" display="block">
                {t('loans:statement.kpi.penalty', { amount: formatMoney(s.penaltyOutstanding, { paise: 'always' }) })}
              </Typography>
              <Typography variant="caption" color="text.secondary" display="block">
                {t('loans:statement.kpi.bounce', { amount: formatMoney(s.bounceOutstanding, { paise: 'always' }) })}
              </Typography>
            </CardContent>
          </Card>
        </Grid>

        <Grid size={{ xs: 12, sm: 6, md: 2.4 }}>
          <Card variant="outlined" sx={{ height: '100%' }} data-testid="kpi-total-outstanding">
            <CardContent>
              <Typography variant="caption" color="text.secondary">{t('loans:statement.kpi.outstandingTitle')}</Typography>
              <Typography variant="h6" fontWeight={700}>{formatMoney(s.totalOutstanding, { paise: 'always' })}</Typography>
              <Typography variant="caption" color="text.secondary" display="block">
                {t('loans:statement.kpi.disbursed', { date: formatDate(s.disbursedOn) })}
              </Typography>
              {s.closedOn ? (
                <Typography variant="caption" color="text.secondary" display="block">
                  {t('loans:statement.closedOnLabel', { date: formatDate(s.closedOn) })}
                </Typography>
              ) : null}
            </CardContent>
          </Card>
        </Grid>
      </Grid>

      <Card variant="outlined">
        <CardContent>
          <Grid container spacing={2}>
            <Grid size={{ xs: 6, sm: 3 }}>
              <Typography variant="caption" color="text.secondary">{t('loans:statement.terms.borrower')}</Typography>
              <Typography variant="body2" fontWeight={600}>
                {s.borrowerName ? `${s.borrowerName}${s.borrowerNumber ? ` (${s.borrowerNumber})` : ''}` : '—'}
              </Typography>
            </Grid>
            <Grid size={{ xs: 6, sm: 3 }}>
              <Typography variant="caption" color="text.secondary">{t('loans:statement.terms.branch')}</Typography>
              <Typography variant="body2">{s.branchName}</Typography>
            </Grid>
            <Grid size={{ xs: 6, sm: 3 }}>
              <Typography variant="caption" color="text.secondary">{t('loans:statement.terms.product')}</Typography>
              <Typography variant="body2">{s.productName}</Typography>
            </Grid>
            <Grid size={{ xs: 6, sm: 3 }}>
              <Typography variant="caption" color="text.secondary">{t('loans:statement.terms.agent')}</Typography>
              <Typography variant="body2">{s.agentName || '—'}</Typography>
            </Grid>
          </Grid>
        </CardContent>
      </Card>

      <Box>
        <Tabs value={tab} onChange={(_, next) => setTab(next)} variant="scrollable" scrollButtons="auto">
          <Tab label={t('loans:statement.tabs.schedule')} data-testid="tab-schedule" />
          <Tab label={t('loans:statement.tabs.receipts')} data-testid="tab-receipts" />
          <Tab label={t('loans:statement.tabs.charges')} data-testid="tab-charges" />
          <Tab label={t('loans:statement.tabs.statusHistory')} data-testid="tab-status-history" />
        </Tabs>
        <Divider sx={{ mb: 2 }} />

        {tab === 0 ? <StatementScheduleTab schedule={statement.schedule} charges={statement.charges} /> : null}
        {tab === 1 ? <StatementReceiptsTab receipts={statement.receipts} /> : null}
        {tab === 2 ? <StatementChargesTab charges={statement.charges} /> : null}
        {tab === 3 ? <StatementStatusTab history={statement.statusHistory} /> : null}
      </Box>
    </Stack>
  );
}
