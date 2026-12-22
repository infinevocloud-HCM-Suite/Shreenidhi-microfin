import {
  Alert,
  Button,
  Card,
  CardContent,
  LinearProgress,
  Paper,
  Snackbar,
  Stack,
  Tab,
  Table,
  TableBody,
  TableCell,
  TableContainer,
  TableHead,
  TablePagination,
  TableRow,
  Tabs,
  Typography,
  useMediaQuery,
  useTheme,
} from '@mui/material';
import { useCallback, useEffect, useState } from 'react';
import { useTranslation } from 'react-i18next';
import { useSearchParams } from 'react-router';
import { toApiError } from '../../../shared/api/client';
import { resolveErrorMessage } from '../../../shared/api/errorMessage';
import { formatDate, formatMoney } from '../../../shared/format';
import { ForeclosureDetailDrawer } from './ForeclosureDetailDrawer';
import { ForeclosureStatusChip } from './ForeclosureStatusChip';
import { foreclosureApi, type ForeclosureRow } from './foreclosureApi';

type TabKey = 'OPEN' | 'SETTLED' | 'REJECTED';

const TAB_TO_STATUS: Record<TabKey, string> = {
  OPEN: 'REQUESTED,APPROVED',
  SETTLED: 'SETTLED',
  REJECTED: 'REJECTED',
};

export function ForeclosuresPage() {
  const { t } = useTranslation(['ledger', 'errors']);
  const theme = useTheme();
  const isPhone = useMediaQuery(theme.breakpoints.down('sm'));
  const [searchParams, setSearchParams] = useSearchParams();

  const [tab, setTab] = useState<TabKey>('OPEN');
  const [page, setPage] = useState(0);
  const [rows, setRows] = useState<ForeclosureRow[]>([]);
  const [totalElements, setTotalElements] = useState(0);
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [selectedId, setSelectedId] = useState<number | null>(() => {
    const raw = searchParams.get('id');
    const parsed = raw ? Number(raw) : NaN;
    return Number.isFinite(parsed) && parsed > 0 ? parsed : null;
  });
  const [toast, setToast] = useState<string | null>(null);

  const load = useCallback(async () => {
    setLoading(true);
    setError(null);
    try {
      const res = await foreclosureApi.list(TAB_TO_STATUS[tab], page, 20);
      setRows(res.content);
      setTotalElements(res.totalElements);
    } catch (err) {
      setError(resolveErrorMessage(toApiError(err), t));
    } finally {
      setLoading(false);
    }
  }, [tab, page, t]);

  useEffect(() => {
    void load();
  }, [load]);

  const handleCloseDrawer = () => {
    setSelectedId(null);
    if (searchParams.has('id')) {
      const next = new URLSearchParams(searchParams);
      next.delete('id');
      setSearchParams(next, { replace: true });
    }
  };

  return (
    <Stack spacing={2.5} data-testid="foreclosures-page">
      <Typography variant="h5" fontWeight={700}>
        {t('ledger:foreclosure.pageTitle')}
      </Typography>

      {error && <Alert severity="error">{error}</Alert>}

      <Paper variant="outlined">
        <Tabs
          value={tab}
          onChange={(_e, next: TabKey) => {
            setTab(next);
            setPage(0);
          }}
        >
          <Tab value="OPEN" label={t('ledger:foreclosure.tabs.OPEN')} />
          <Tab value="SETTLED" label={t('ledger:foreclosure.tabs.SETTLED')} />
          <Tab value="REJECTED" label={t('ledger:foreclosure.tabs.REJECTED')} />
        </Tabs>

        {loading && <LinearProgress />}

        {rows.length === 0 && !loading ? (
          <Typography variant="body2" color="text.secondary" sx={{ p: 3 }}>
            {t('ledger:foreclosure.empty')}
          </Typography>
        ) : isPhone ? (
          <Stack spacing={1.5} sx={{ p: 1.5 }} data-testid="foreclosures-phone-cards">
            {rows.map((r) => (
              <Card key={r.id} variant="outlined" data-testid={`foreclosure-card-${r.id}`}>
                <CardContent>
                  <Stack spacing={1}>
                    <Stack direction="row" justifyContent="space-between" alignItems="center">
                      <Typography variant="subtitle2" fontWeight={700}>
                        {r.loanNumber}
                      </Typography>
                      <ForeclosureStatusChip status={r.status} expired={r.expired} />
                    </Stack>
                    <Typography variant="body2" color="text.secondary">
                      {[r.borrowerName, r.branchName].filter(Boolean).join(' · ')}
                    </Typography>
                    <Stack direction="row" justifyContent="space-between">
                      <Typography variant="caption" color="text.secondary">
                        {formatDate(r.requestedOn)} · {r.requestedByName}
                      </Typography>
                      <Typography variant="body2" fontWeight={700}>
                        {formatMoney(r.settlementAmount, { paise: 'always' })}
                      </Typography>
                    </Stack>
                    <Button
                      size="small"
                      variant="outlined"
                      onClick={() => setSelectedId(r.id)}
                      data-testid={`foreclosure-open-${r.id}`}
                    >
                      {t('ledger:foreclosure.openDetail')}
                    </Button>
                  </Stack>
                </CardContent>
              </Card>
            ))}
          </Stack>
        ) : (
          <TableContainer>
            <Table size="small" data-testid="foreclosures-table">
              <TableHead>
                <TableRow>
                  <TableCell>{t('ledger:foreclosure.columns.loan')}</TableCell>
                  <TableCell>{t('ledger:foreclosure.columns.borrower')}</TableCell>
                  <TableCell>{t('ledger:foreclosure.columns.branch')}</TableCell>
                  <TableCell>{t('ledger:foreclosure.columns.requestedOn')}</TableCell>
                  <TableCell>{t('ledger:foreclosure.columns.requestedBy')}</TableCell>
                  <TableCell align="right">{t('ledger:foreclosure.columns.settlement')}</TableCell>
                  <TableCell>{t('ledger:foreclosure.columns.status')}</TableCell>
                </TableRow>
              </TableHead>
              <TableBody>
                {rows.map((r) => (
                  <TableRow
                    key={r.id}
                    hover
                    onClick={() => setSelectedId(r.id)}
                    sx={{ cursor: 'pointer' }}
                    data-testid={`foreclosure-row-${r.id}`}
                  >
                    <TableCell>{r.loanNumber}</TableCell>
                    <TableCell>{r.borrowerName ?? '—'}</TableCell>
                    <TableCell>{r.branchName}</TableCell>
                    <TableCell>{formatDate(r.requestedOn)}</TableCell>
                    <TableCell>{r.requestedByName}</TableCell>
                    <TableCell align="right">{formatMoney(r.settlementAmount, { paise: 'always' })}</TableCell>
                    <TableCell>
                      <ForeclosureStatusChip status={r.status} expired={r.expired} />
                    </TableCell>
                  </TableRow>
                ))}
              </TableBody>
            </Table>
          </TableContainer>
        )}

        <TablePagination
          component="div"
          count={totalElements}
          page={page}
          onPageChange={(_e, next) => setPage(next)}
          rowsPerPage={20}
          rowsPerPageOptions={[20]}
        />
      </Paper>

      <ForeclosureDetailDrawer
        foreclosureId={selectedId}
        onClose={handleCloseDrawer}
        onUpdated={(msg) => {
          setToast(msg);
          handleCloseDrawer();
          void load();
        }}
      />

      <Snackbar
        open={Boolean(toast)}
        autoHideDuration={4000}
        onClose={() => setToast(null)}
        message={toast ?? ''}
      />
    </Stack>
  );
}
