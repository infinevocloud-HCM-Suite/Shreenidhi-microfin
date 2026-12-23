import { useCallback, useEffect, useMemo, useState } from 'react';
import {
  Alert,
  Box,
  Card,
  CardContent,
  Chip,
  FormControl,
  FormControlLabel,
  InputLabel,
  LinearProgress,
  Link,
  MenuItem,
  Paper,
  Select,
  Stack,
  Switch,
  Table,
  TableBody,
  TableCell,
  TableContainer,
  TableHead,
  TablePagination,
  TableRow,
  Typography,
  useMediaQuery,
  useTheme,
} from '@mui/material';
import { useTranslation } from 'react-i18next';
import { Link as RouterLink, useSearchParams } from 'react-router';
import { toApiError } from '../../../shared/api/client';
import { resolveErrorMessage } from '../../../shared/api/errorMessage';
import { FilterBar } from '../../../shared/filters/FilterBar';
import type { DataScope, FilterField } from '../../../shared/filters/types';
import { useFilterParams } from '../../../shared/filters/useFilterParams';
import { formatDate, formatMoney } from '../../../shared/format';
import { useCan } from '../../core/auth/useCan';
import type { LookupValueDto } from '../../core/settings/api';
import { type PageResponse, statusChipColor } from '../accounts/loanAccountsApi';
import type { CollectorOption } from '../receipts/RecordReceiptForm';
import { receiptsApi } from '../receipts/receiptsApi';
import { collectionApi, type CollectionHistoryRow } from './collectionApi';

interface HistoryTabProps {
  scope: DataScope | null;
  branchesCount: number;
  singleBranchId: string | null;
  canBranches: boolean;
  refreshTick: number;
}

export function HistoryTab({
  scope,
  branchesCount,
  singleBranchId,
  canBranches,
  refreshTick,
}: HistoryTabProps) {
  const { t } = useTranslation(['collection', 'loans', 'errors']);
  const theme = useTheme();
  const isPhone = useMediaQuery(theme.breakpoints.down('md'));
  const [searchParams, setSearchParams] = useSearchParams();

  const canReadLookup = useCan('lookup.read');
  const isOwn = scope === 'OWN';

  const branchParam = searchParams.get('branchId');
  const effectiveBranchId = isOwn ? null : (branchParam || singleBranchId || null);

  const [collectors, setCollectors] = useState<CollectorOption[]>([]);
  const [modes, setModes] = useState<LookupValueDto[]>([]);

  useEffect(() => {
    if (isOwn || !effectiveBranchId) {
      setCollectors([]);
      return;
    }
    let active = true;
    collectionApi
      .listCollectors(effectiveBranchId)
      .then((list) => {
        if (active) setCollectors(list);
      })
      .catch(() => {
        if (active) setCollectors([]);
      });
    return () => {
      active = false;
    };
  }, [isOwn, effectiveBranchId]);

  useEffect(() => {
    if (!canReadLookup) {
      setModes([]);
      return;
    }
    let active = true;
    receiptsApi
      .listPaymentModes()
      .then((list) => {
        if (active) setModes(list);
      })
      .catch(() => {
        if (active) setModes([]);
      });
    return () => {
      active = false;
    };
  }, [canReadLookup]);

  const filterFields = useMemo<FilterField[]>(() => {
    const fields: FilterField[] = [
      { name: 'q', type: 'search', labelKey: 'collection:history.filters.q' },
      {
        name: 'dateRange',
        type: 'dateRange',
        labelKey: 'collection:history.filters.dateRange',
        fromName: 'from',
        toName: 'to',
        fromLabelKey: 'collection:history.filters.from',
        toLabelKey: 'collection:history.filters.to',
        maxSpanDays: 90,
      },
    ];
    if (canBranches && !isOwn) {
      fields.push({
        name: 'branchId',
        type: 'branch',
        labelKey: 'collection:history.filters.branchId',
        permission: 'collection.view',
      });
    }
    if (!isOwn) {
      fields.push({
        name: 'collectedBy',
        type: 'custom',
        labelKey: 'collection:history.filters.collectedBy',
        render: ({ value, onChange }) => {
          const disabled = !effectiveBranchId;
          const strVal = typeof value === 'string' ? value : '';
          return (
            <FormControl size="small" sx={{ minWidth: 190 }} disabled={disabled}>
              <InputLabel id="filter-collected-by">
                {t('collection:history.filters.collectedBy')}
              </InputLabel>
              <Select<string>
                labelId="filter-collected-by"
                label={t('collection:history.filters.collectedBy')}
                value={disabled ? '' : strVal}
                displayEmpty
                onChange={(e) => onChange(e.target.value || null)}
              >
                <MenuItem value="">
                  {disabled
                    ? t('collection:dues.filters.pickBranchFirst')
                    : t('collection:history.filters.allCollectors')}
                </MenuItem>
                {collectors.map((c) => (
                  <MenuItem key={c.id} value={String(c.id)}>
                    {c.label}
                  </MenuItem>
                ))}
              </Select>
            </FormControl>
          );
        },
      });
    }
    if (canReadLookup) {
      fields.push({
        name: 'mode',
        type: 'select',
        labelKey: 'collection:history.filters.mode',
        options: modes.map((m) => ({ value: m.code, label: m.label })),
      });
    }
    fields.push({
      name: 'includeReversed',
      type: 'custom',
      labelKey: 'collection:history.filters.includeReversed',
      render: ({ value, onChange }) => {
        const checked = value !== 'false';
        return (
          <FormControlLabel
            control={
              <Switch
                size="small"
                checked={checked}
                onChange={(_, next) => onChange(next ? null : 'false')}
              />
            }
            label={t('collection:history.filters.includeReversed')}
          />
        );
      },
    });
    return fields;
  }, [canBranches, isOwn, effectiveBranchId, collectors, canReadLookup, modes, t]);

  const { values } = useFilterParams(filterFields);

  const qVal = typeof values.q === 'string' && values.q.trim() !== '' ? values.q.trim() : null;
  const fromVal = typeof values.from === 'string' && values.from !== '' ? values.from : null;
  const toVal = typeof values.to === 'string' && values.to !== '' ? values.to : null;
  const branchVal = typeof values.branchId === 'string' && values.branchId !== ''
    ? values.branchId
    : (branchesCount === 1 && !isOwn ? singleBranchId : null);
  const collectedByVal = !isOwn && effectiveBranchId && typeof values.collectedBy === 'string' && values.collectedBy !== ''
    ? values.collectedBy
    : null;
  const modeVal = canReadLookup && typeof values.mode === 'string' && values.mode !== '' ? values.mode : null;
  const includeReversedVal = values.includeReversed === 'false' ? false : true;

  const page = Math.max(0, Number.parseInt(searchParams.get('page') ?? '0', 10) || 0);
  const size = Math.min(100, Math.max(1, Number.parseInt(searchParams.get('size') ?? '20', 10) || 20));

  const [data, setData] = useState<PageResponse<CollectionHistoryRow> | null>(null);
  const [loading, setLoading] = useState(false);
  const [errorMsg, setErrorMsg] = useState<string | null>(null);

  const fetchHistory = useCallback(() => {
    let active = true;
    setLoading(true);
    setErrorMsg(null);
    collectionApi
      .history({
        from: fromVal,
        to: toVal,
        branchId: branchVal,
        collectedBy: collectedByVal,
        mode: modeVal,
        includeReversed: includeReversedVal,
        q: qVal,
        page,
        size,
      })
      .then((res) => {
        if (!active) return;
        setData(res);
        setLoading(false);
      })
      .catch((err) => {
        if (!active) return;
        setErrorMsg(resolveErrorMessage(toApiError(err), t));
        setLoading(false);
      });
    return () => {
      active = false;
    };
  }, [fromVal, toVal, branchVal, collectedByVal, modeVal, includeReversedVal, qVal, page, size, t]);

  useEffect(() => fetchHistory(), [fetchHistory, refreshTick]);

  const rows = data?.content ?? [];
  const totalElements = data?.totalElements ?? 0;

  return (
    <Stack spacing={2}>
      <FilterBar fields={filterFields} />

      {loading ? <LinearProgress /> : null}
      {errorMsg ? <Alert severity="error">{errorMsg}</Alert> : null}

      {isPhone ? (
        <Stack spacing={1.5} data-testid="history-card-list">
          {rows.length === 0 && !loading ? (
            <Alert severity="info">{t('collection:history.empty')}</Alert>
          ) : (
            rows.map((row) => (
              <Card key={row.receipt.id} variant="outlined" data-testid={`history-card-${row.receipt.receiptNumber}`}>
                <CardContent sx={{ '&:last-child': { pb: 2 } }}>
                  <Stack spacing={1}>
                    <Stack direction="row" justifyContent="space-between" alignItems="center">
                      <Link
                        component={RouterLink}
                        to={`/app/receipts/${row.receipt.id}`}
                        fontWeight={700}
                      >
                        {row.receipt.receiptNumber}
                      </Link>
                      <Chip
                        size="small"
                        color={statusChipColor(row.receipt.status)}
                        label={t(`loans:receiptStatus.${row.receipt.status}`, { defaultValue: row.receipt.status })}
                      />
                    </Stack>
                    <Stack direction="row" justifyContent="space-between" alignItems="baseline">
                      <Box>
                        <Typography variant="body2" fontWeight={600}>
                          {row.loanNumber}
                        </Typography>
                        <Typography variant="caption" color="text.secondary">
                          {row.borrowerName ?? '—'} · {formatDate(row.receipt.receiptDate)}
                        </Typography>
                      </Box>
                      <Typography variant="subtitle1" fontWeight={700}>
                        {formatMoney(row.receipt.amount)}
                      </Typography>
                    </Stack>
                    <Typography variant="caption" color="text.secondary">
                      {row.receipt.modeLabel || row.receipt.mode} · {t('collection:history.columns.collectedBy')}:{' '}
                      {row.receipt.collectedByName}
                    </Typography>
                  </Stack>
                </CardContent>
              </Card>
            ))
          )}
        </Stack>
      ) : (
        <TableContainer component={Paper} variant="outlined">
          <Table size="small" data-testid="history-table">
            <TableHead>
              <TableRow>
                <TableCell>{t('collection:history.columns.receiptNumber')}</TableCell>
                <TableCell>{t('collection:history.columns.date')}</TableCell>
                <TableCell>{t('collection:history.columns.loanNumber')}</TableCell>
                <TableCell>{t('collection:history.columns.borrower')}</TableCell>
                <TableCell>{t('collection:history.columns.branch')}</TableCell>
                <TableCell>{t('collection:history.columns.collectedBy')}</TableCell>
                <TableCell>{t('collection:history.columns.mode')}</TableCell>
                <TableCell align="right">{t('collection:history.columns.amount')}</TableCell>
                <TableCell>{t('collection:history.columns.status')}</TableCell>
              </TableRow>
            </TableHead>
            <TableBody>
              {rows.length === 0 && !loading ? (
                <TableRow>
                  <TableCell colSpan={9}>
                    <Typography variant="body2" color="text.secondary" sx={{ py: 2, textAlign: 'center' }}>
                      {t('collection:history.empty')}
                    </Typography>
                  </TableCell>
                </TableRow>
              ) : (
                rows.map((row) => (
                  <TableRow key={row.receipt.id} hover data-testid={`history-row-${row.receipt.receiptNumber}`}>
                    <TableCell>
                      <Link
                        component={RouterLink}
                        to={`/app/receipts/${row.receipt.id}`}
                        fontWeight={600}
                      >
                        {row.receipt.receiptNumber}
                      </Link>
                    </TableCell>
                    <TableCell>{formatDate(row.receipt.receiptDate)}</TableCell>
                    <TableCell>{row.loanNumber}</TableCell>
                    <TableCell>{row.borrowerName ?? '—'}</TableCell>
                    <TableCell>{row.branchName}</TableCell>
                    <TableCell>{row.receipt.collectedByName}</TableCell>
                    <TableCell>{row.receipt.modeLabel || row.receipt.mode}</TableCell>
                    <TableCell align="right">
                      <Typography variant="body2" fontWeight={700}>
                        {formatMoney(row.receipt.amount)}
                      </Typography>
                    </TableCell>
                    <TableCell>
                      <Chip
                        size="small"
                        color={row.receipt.status === 'REVERSED' ? 'error' : 'success'}
                        variant="outlined"
                        label={t(`loans:receiptStatus.${row.receipt.status}`, { defaultValue: row.receipt.status })}
                      />
                    </TableCell>
                  </TableRow>
                ))
              )}
            </TableBody>
          </Table>
        </TableContainer>
      )}

      <TablePagination
        component="div"
        count={totalElements}
        page={page}
        rowsPerPage={size}
        rowsPerPageOptions={[10, 20, 50, 100]}
        onPageChange={(_, nextPage) => {
          const next = new URLSearchParams(searchParams.toString());
          next.set('page', String(nextPage));
          setSearchParams(next, { replace: true });
        }}
        onRowsPerPageChange={(e) => {
          const next = new URLSearchParams(searchParams.toString());
          next.set('size', e.target.value);
          next.delete('page');
          setSearchParams(next, { replace: true });
        }}
      />
    </Stack>
  );
}

