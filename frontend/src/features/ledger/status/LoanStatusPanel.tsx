import { useState } from 'react';
import {
  Alert,
  Box,
  Button,
  Card,
  CardContent,
  Chip,
  CircularProgress,
  Stack,
  Table,
  TableBody,
  TableCell,
  TableContainer,
  TableHead,
  TableRow,
  Typography,
  useMediaQuery,
  useTheme,
} from '@mui/material';
import { useTranslation } from 'react-i18next';
import { Link as RouterLink } from 'react-router';
import { ForeclosureRequestDialog } from '../foreclosure/ForeclosureRequestDialog';
import { LoanStatusChip } from './LoanStatusChip';
import { useLoanStatus } from './useLoanStatus';
import { WriteOffDialog } from './WriteOffDialog';

interface LoanStatusPanelProps {
  loanId: number | null;
}

function formatInr(amount: number): string {
  return `₹${amount.toLocaleString('en-IN', { minimumFractionDigits: 2, maximumFractionDigits: 2 })}`;
}

export function LoanStatusPanel({ loanId }: LoanStatusPanelProps) {
  const { t } = useTranslation(['ledger', 'errors']);
  const theme = useTheme();
  const isPhone = useMediaQuery(theme.breakpoints.down('sm'));
  const { data, loading, error, reload } = useLoanStatus(loanId);
  const [dialogOpen, setDialogOpen] = useState(false);
  const [forecloseOpen, setForecloseOpen] = useState(false);

  if (loanId === null) {
    return (
      <Card>
        <CardContent>
          <Typography variant="body2" color="text.secondary">
            {t('ledger:status.missingLoanId')}
          </Typography>
        </CardContent>
      </Card>
    );
  }

  if (loading && !data) {
    return (
      <Box display="flex" justifyContent="center" py={4}>
        <CircularProgress />
      </Box>
    );
  }

  if (error) {
    return <Alert severity="error">{error}</Alert>;
  }

  if (!data) {
    return null;
  }

  return (
    <Stack spacing={2.5} data-testid="loan-status-panel">
      <Card>
        <CardContent>
          <Stack spacing={2}>
            <Stack
              direction={{ xs: 'column', sm: 'row' }}
              justifyContent="space-between"
              alignItems={{ xs: 'flex-start', sm: 'center' }}
              spacing={1.5}
            >
              <Stack spacing={0.5}>
                <Stack direction="row" spacing={1.5} alignItems="center" flexWrap="wrap">
                  <Typography variant="h6" fontWeight={700}>
                    {data.loanNumber}
                  </Typography>
                  <LoanStatusChip status={data.status} />
                  {data.statusSince && (
                    <Typography variant="caption" color="text.secondary">
                      {t('ledger:status.since', { date: data.statusSince.slice(0, 10) })}
                    </Typography>
                  )}
                </Stack>
                <Typography variant="body2" color="text.secondary">
                  {[data.borrowerName, data.branchName, data.productName].filter(Boolean).join(' · ')}
                </Typography>
              </Stack>

              <Stack direction="row" spacing={1} alignItems="center" flexWrap="wrap">
                {data.openForeclosureId !== null && (
                  <Chip
                    component={RouterLink}
                    to={`/app/collection/foreclosures?id=${data.openForeclosureId}`}
                    clickable
                    color="warning"
                    variant="outlined"
                    label={t('ledger:foreclosure.openChip')}
                    data-testid="foreclosure-open-chip"
                  />
                )}
                {data.canRequestForeclosure && (
                  <Button
                    variant="outlined"
                    color="warning"
                    onClick={() => setForecloseOpen(true)}
                    data-testid="foreclose-button"
                  >
                    {t('ledger:foreclosure.button')}
                  </Button>
                )}
                {data.canWriteOff && (
                  <Button
                    variant="contained"
                    color="error"
                    onClick={() => setDialogOpen(true)}
                  >
                    {t('ledger:writeOff.button')}
                  </Button>
                )}
              </Stack>
            </Stack>

            <Stack
              direction={{ xs: 'column', sm: 'row' }}
              spacing={{ xs: 1, sm: 4 }}
              divider={<Box sx={{ display: { xs: 'none', sm: 'block' }, borderLeft: 1, borderColor: 'divider' }} />}
            >
              <Stack>
                <Typography variant="caption" color="text.secondary">{t('ledger:status.dpdLabel')}</Typography>
                <Typography variant="body2" fontWeight={600}>
                  {t('ledger:status.dpdLine', {
                    dpd: data.dpd,
                    overdue: data.overdueAfterDays,
                    npa: data.npaAfterDays,
                  })}
                </Typography>
              </Stack>
              <Stack>
                <Typography variant="caption" color="text.secondary">{t('ledger:status.outstandingLabel')}</Typography>
                <Typography variant="body2" fontWeight={600}>
                  {formatInr(data.outstanding)}
                </Typography>
              </Stack>
              {data.closedOn && (
                <Stack>
                  <Typography variant="caption" color="text.secondary">{t('ledger:status.closedOnLabel')}</Typography>
                  <Typography variant="body2" fontWeight={600}>
                    {data.closedOn}
                  </Typography>
                </Stack>
              )}
            </Stack>
          </Stack>
        </CardContent>
      </Card>

      <Card>
        <CardContent>
          <Typography variant="subtitle1" fontWeight={600} gutterBottom>
            {t('ledger:status.historyTitle')}
          </Typography>
          {data.history.length === 0 ? (
            <Typography variant="body2" color="text.secondary">
              {t('ledger:status.emptyHistory')}
            </Typography>
          ) : (
            <TableContainer>
              <Table size="small" data-testid="status-history-table">
                <TableHead>
                  <TableRow>
                    <TableCell>{t('ledger:status.columns.when')}</TableCell>
                    {!isPhone && <TableCell>{t('ledger:status.columns.from')}</TableCell>}
                    <TableCell>{t('ledger:status.columns.to')}</TableCell>
                    {!isPhone && <TableCell>{t('ledger:status.columns.by')}</TableCell>}
                    <TableCell>{t('ledger:status.columns.reason')}</TableCell>
                  </TableRow>
                </TableHead>
                <TableBody>
                  {data.history.map((row, idx) => (
                    <TableRow key={`${row.changedAt}-${idx}`}>
                      <TableCell sx={{ whiteSpace: 'nowrap' }}>
                        {row.changedAt.replace('T', ' ').slice(0, 16)}
                      </TableCell>
                      {!isPhone && (
                        <TableCell>
                          {row.fromStatus ? <LoanStatusChip status={row.fromStatus} /> : '—'}
                        </TableCell>
                      )}
                      <TableCell>
                        <LoanStatusChip status={row.toStatus} />
                      </TableCell>
                      {!isPhone && (
                        <TableCell>{row.changedByName ?? '—'}</TableCell>
                      )}
                      <TableCell sx={{ whiteSpace: 'normal', wordBreak: 'break-word' }}>
                        {row.reason ?? '—'}
                      </TableCell>
                    </TableRow>
                  ))}
                </TableBody>
              </Table>
            </TableContainer>
          )}
        </CardContent>
      </Card>

      <WriteOffDialog
        open={dialogOpen}
        loanId={data.loanId}
        onClose={() => setDialogOpen(false)}
        onSuccess={() => {
          setDialogOpen(false);
          void reload();
        }}
      />

      <ForeclosureRequestDialog
        open={forecloseOpen}
        loanId={data.loanId}
        onClose={() => setForecloseOpen(false)}
        onSuccess={() => {
          setForecloseOpen(false);
          void reload();
        }}
      />
    </Stack>
  );
}
