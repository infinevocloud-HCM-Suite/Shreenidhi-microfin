import { useCallback, useEffect, useMemo, useState } from 'react';
import PaymentsIcon from '@mui/icons-material/Payments';
import WarningAmberIcon from '@mui/icons-material/WarningAmber';
import {
  Alert,
  Box,
  Button,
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
  Typography,
  useMediaQuery,
  useTheme,
} from '@mui/material';
import { useTranslation } from 'react-i18next';
import { useSelector } from 'react-redux';
import { Link as RouterLink, useSearchParams } from 'react-router';
import type { RootState } from '../../../app/store';
import { toApiError } from '../../../shared/api/client';
import { resolveErrorMessage } from '../../../shared/api/errorMessage';
import { FilterBar } from '../../../shared/filters/FilterBar';
import type { DataScope, FilterField } from '../../../shared/filters/types';
import { useFilterParams } from '../../../shared/filters/useFilterParams';
import { formatDateTime, formatMoney } from '../../../shared/format';
import type { PageResponse } from '../accounts/loanAccountsApi';
import { statusChipColor } from '../accounts/loanAccountsApi';
import type { CollectorOption } from '../receipts/RecordReceiptForm';
import { LoanStatusChip } from '../status/LoanStatusChip';
import { useCan } from '../../core/auth/useCan';
import { collectionApi, type DueLoanRow } from './collectionApi';
import { DueLoanCard } from './DueLoanCard';
import type { DuesSnapshot } from './offline/types';

const DEFAULT_SORT = 'totalDue,desc';

const SORT_OPTIONS = [
  { value: 'totalDue,desc', labelKey: 'collection:dues.sorts.totalDueDesc' },
  { value: 'loanNumber,asc', labelKey: 'collection:dues.sorts.loanNumberAsc' },
  { value: 'overdueInstalments,desc', labelKey: 'collection:dues.sorts.overdueInstalmentsDesc' },
] as const;

const STATUS_VALUES = [
  'ALL',
  'DUE',
  'OVERDUE',
  'PARTIAL',
  'PAID_TODAY',
  'NOT_DUE',
  'ADVANCE',
] as const;

interface DuesTabProps {
  scope: DataScope | null;
  branchesCount: number;
  singleBranchId: string | null;
  canBranches: boolean;
  refreshTick: number;
  isOnline: boolean;
  queuedAmountByLoanId: Map<number, number>;
  saveDuesCache: (rows: DueLoanRow[]) => Promise<void>;
  loadDuesCache: () => Promise<DuesSnapshot | null>;
  onCollect: (row: DueLoanRow) => void;
  onPenalties: (row: DueLoanRow) => void;
  onScopeParamsChange: (branchId: string | null, heldBy: string | null) => void;
}

export function DuesTab({
  scope,
  branchesCount,
  singleBranchId,
  canBranches,
  refreshTick,
  isOnline,
  queuedAmountByLoanId,
  saveDuesCache,
  loadDuesCache,
  onCollect,
  onPenalties,
  onScopeParamsChange,
}: DuesTabProps) {
  const { t } = useTranslation(['collection', 'errors']);
  const theme = useTheme();
  const isPhone = useMediaQuery(theme.breakpoints.down('md'));
  const [searchParams, setSearchParams] = useSearchParams();

  const loanType = useSelector((state: RootState) => state.auth.workspace);
  const canRecord = useCan('collection.record');
  const canViewPenalty = useCan('penalty.view');
  const canViewLoanStatus = useCan('loan.status.view');

  const isOwn = scope === 'OWN';
  const isGroup = loanType === 'GROUP';

  const branchParam = searchParams.get('branchId');
  const effectiveBranchId = isOwn ? null : (branchParam || singleBranchId || null);

  const [collectors, setCollectors] = useState<CollectorOption[]>([]);
  useEffect(() => {
    if (isOwn || isGroup || !effectiveBranchId) {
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
  }, [isOwn, isGroup, effectiveBranchId]);

  const filterFields = useMemo<FilterField[]>(() => {
    const fields: FilterField[] = [
      { name: 'q', type: 'search', labelKey: 'collection:dues.filters.q' },
      {
        name: 'status',
        type: 'select',
        labelKey: 'collection:dues.filters.status',
        multiple: true,
        options: STATUS_VALUES.map((s) => ({
          value: s,
          label: t(`collection:status.${s}`, { defaultValue: s }),
        })),
      },
    ];
    if (canBranches && !isOwn) {
      fields.push({
        name: 'branchId',
        type: 'branch',
        labelKey: 'collection:dues.filters.branchId',
        permission: 'collection.view',
      });
    }
    if (!isOwn && !isGroup) {
      fields.push({
        name: 'heldBy',
        type: 'custom',
        labelKey: 'collection:dues.filters.heldBy',
        render: ({ value, onChange }) => {
          const disabled = !effectiveBranchId;
          const strVal = typeof value === 'string' ? value : '';
          return (
            <FormControl size="small" sx={{ minWidth: 190 }} disabled={disabled}>
              <InputLabel id="filter-held-by">{t('collection:dues.filters.heldBy')}</InputLabel>
              <Select<string>
                labelId="filter-held-by"
                label={t('collection:dues.filters.heldBy')}
                value={disabled ? '' : strVal}
                displayEmpty
                onChange={(e) => onChange(e.target.value || null)}
              >
                <MenuItem value="">
                  {disabled
                    ? t('collection:dues.filters.pickBranchFirst')
                    : t('collection:dues.filters.allHolders')}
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
    return fields;
  }, [canBranches, isOwn, isGroup, effectiveBranchId, collectors, t]);

  const { values } = useFilterParams(filterFields);

  const qVal = typeof values.q === 'string' && values.q.trim() !== '' ? values.q.trim() : null;
  const branchVal = typeof values.branchId === 'string' && values.branchId !== ''
    ? values.branchId
    : (branchesCount === 1 && !isOwn ? singleBranchId : null);
  const heldByVal = !isOwn && !isGroup && effectiveBranchId && typeof values.heldBy === 'string' && values.heldBy !== ''
    ? values.heldBy
    : null;
  const statusesVal = useMemo(
    () => (Array.isArray(values.status) ? values.status.filter((s) => s !== '') : []),
    [values.status],
  );

  useEffect(() => {
    onScopeParamsChange(branchVal, heldByVal);
  }, [branchVal, heldByVal, onScopeParamsChange]);

  const page = Math.max(0, Number.parseInt(searchParams.get('page') ?? '0', 10) || 0);
  const size = Math.min(100, Math.max(1, Number.parseInt(searchParams.get('size') ?? '20', 10) || 20));
  const sort = searchParams.get('sort') || DEFAULT_SORT;

  const [data, setData] = useState<PageResponse<DueLoanRow> | null>(null);
  const [loading, setLoading] = useState(false);
  const [errorMsg, setErrorMsg] = useState<string | null>(null);
  const [cachedAt, setCachedAt] = useState<string | null>(null);

  const fetchDues = useCallback(() => {
    let active = true;
    setLoading(true);
    setErrorMsg(null);

    const applySnapshot = (snapshot: DuesSnapshot | null, fallbackErr: unknown) => {
      if (!active) return;
      if (snapshot) {
        const needle = qVal ? qVal.toLowerCase() : null;
        const filtered = snapshot.rows.filter((row) => {
          if (statusesVal.length > 0 && !statusesVal.includes('ALL') && !statusesVal.includes(row.collectionStatus)) {
            return false;
          }
          if (needle) {
            const matchesLoan = row.loanNumber.toLowerCase().includes(needle);
            const matchesName = row.borrowerName?.toLowerCase().includes(needle) ?? false;
            const matchesPhone = row.borrowerPhone?.toLowerCase().includes(needle) ?? false;
            if (!matchesLoan && !matchesName && !matchesPhone) return false;
          }
          return true;
        });
        setData({
          content: filtered,
          number: 0,
          size: filtered.length || 20,
          totalElements: filtered.length,
          totalPages: 1,
        });
        setCachedAt(snapshot.cachedAt);
        setErrorMsg(null);
      } else if (fallbackErr) {
        setErrorMsg(resolveErrorMessage(toApiError(fallbackErr), t));
      }
      setLoading(false);
    };

    if (!isOnline) {
      void loadDuesCache().then((snapshot) => applySnapshot(snapshot, null));
      return () => {
        active = false;
      };
    }

    collectionApi
      .dues({
        branchId: branchVal,
        heldBy: heldByVal,
        status: statusesVal.length > 0 ? statusesVal : undefined,
        q: qVal,
        page,
        size,
        sort: sort !== DEFAULT_SORT ? sort : undefined,
      })
      .then((res) => {
        if (!active) return;
        setData(res);
        setCachedAt(null);
        setLoading(false);
        // Cache only the unfiltered first page so the offline list is never a filtered subset.
        const branchFiltered = typeof values.branchId === 'string' && values.branchId !== '';
        if (!qVal && page === 0 && statusesVal.length === 0 && heldByVal === null && !branchFiltered) {
          void saveDuesCache(res.content);
        }
      })
      .catch((err) => {
        if (!active) return;
        const apiErr = toApiError(err);
        if (apiErr.status === 0) {
          void loadDuesCache().then((snapshot) => applySnapshot(snapshot, err));
        } else {
          setErrorMsg(resolveErrorMessage(apiErr, t));
          setLoading(false);
        }
      });
    return () => {
      active = false;
    };
  }, [branchVal, heldByVal, statusesVal, qVal, page, size, sort, isOnline, loadDuesCache, saveDuesCache, values.branchId, t]);

  useEffect(() => fetchDues(), [fetchDues, refreshTick]);

  const rows = data?.content ?? [];
  const totalElements = data?.totalElements ?? 0;

  return (
    <Stack spacing={2}>
      <Stack
        direction={{ xs: 'column', sm: 'row' }}
        spacing={1.5}
        justifyContent="space-between"
        alignItems={{ sm: 'flex-start' }}
      >
        <Box sx={{ flex: 1 }}>
          <FilterBar fields={filterFields} />
        </Box>
        <FormControl size="small" sx={{ minWidth: 210 }}>
          <InputLabel id="dues-sort-select">{t('collection:dues.sortLabel')}</InputLabel>
          <Select<string>
            labelId="dues-sort-select"
            label={t('collection:dues.sortLabel')}
            value={sort}
            onChange={(e) => {
              const next = new URLSearchParams(searchParams.toString());
              if (e.target.value === DEFAULT_SORT) {
                next.delete('sort');
              } else {
                next.set('sort', e.target.value);
              }
              next.delete('page');
              setSearchParams(next, { replace: true });
            }}
          >
            {SORT_OPTIONS.map((opt) => (
              <MenuItem key={opt.value} value={opt.value}>
                {t(opt.labelKey)}
              </MenuItem>
            ))}
          </Select>
        </FormControl>
      </Stack>

      {loading ? <LinearProgress /> : null}
      {cachedAt ? (
        <Alert severity="info" data-testid="cached-dues-banner">
          {t('collection:offline.cachedDuesBanner', { time: formatDateTime(cachedAt) })}
        </Alert>
      ) : null}
      {errorMsg ? <Alert severity="error">{errorMsg}</Alert> : null}

      {isPhone ? (
        <Stack spacing={1.5} data-testid="dues-card-list">
          {rows.length === 0 && !loading ? (
            <Alert severity="info">{t('collection:dues.empty')}</Alert>
          ) : (
            rows.map((row) => (
              <DueLoanCard
                key={row.loanId}
                row={row}
                queuedAmount={queuedAmountByLoanId.get(row.loanId) ?? 0}
                canRecord={canRecord}
                canViewPenalty={canViewPenalty}
                canViewLoanStatus={canViewLoanStatus}
                onCollect={onCollect}
                onPenalties={onPenalties}
              />
            ))
          )}
        </Stack>
      ) : (
        <TableContainer component={Paper} variant="outlined">
          <Table size="small" data-testid="dues-table">
            <TableHead>
              <TableRow>
                <TableCell>{t('collection:dues.columns.loanNumber')}</TableCell>
                <TableCell>{t('collection:dues.columns.borrower')}</TableCell>
                <TableCell>{t('collection:dues.columns.branch')}</TableCell>
                <TableCell>{t('collection:dues.columns.heldBy')}</TableCell>
                <TableCell>{t('collection:dues.columns.loanStatus')}</TableCell>
                <TableCell align="right">{t('collection:dues.columns.todayEmi')}</TableCell>
                <TableCell align="right">{t('collection:dues.columns.overdueEarlier')}</TableCell>
                <TableCell align="right">{t('collection:dues.columns.penalty')}</TableCell>
                <TableCell align="right">{t('collection:dues.columns.totalDue')}</TableCell>
                <TableCell align="right">{t('collection:dues.columns.paidToday')}</TableCell>
                <TableCell>{t('collection:dues.columns.status')}</TableCell>
                <TableCell align="right">{t('collection:dues.columns.actions')}</TableCell>
              </TableRow>
            </TableHead>
            <TableBody>
              {rows.length === 0 && !loading ? (
                <TableRow>
                  <TableCell colSpan={12}>
                    <Typography variant="body2" color="text.secondary" sx={{ py: 2, textAlign: 'center' }}>
                      {t('collection:dues.empty')}
                    </Typography>
                  </TableCell>
                </TableRow>
              ) : (
                rows.map((row) => {
                  const isOpenLoan =
                    row.loanStatus === 'ACTIVE'
                    || row.loanStatus === 'OVERDUE'
                    || row.loanStatus === 'NPA';
                  return (
                    <TableRow key={row.loanId} hover data-testid={`due-row-${row.loanNumber}`}>
                      <TableCell>
                        <Stack direction="row" spacing={0.5} alignItems="center">
                          <Typography variant="body2" fontWeight={600}>
                            {row.loanNumber}
                          </Typography>
                          {row.pastTenure ? (
                            <Chip size="small" color="warning" label={t('collection:dues.pastTenure')} />
                          ) : null}
                        </Stack>
                      </TableCell>
                      <TableCell>
                        <Typography variant="body2">{row.borrowerName ?? '—'}</Typography>
                        {row.borrowerPhone ? (
                          <Typography
                            component="a"
                            href={`tel:${row.borrowerPhone}`}
                            variant="caption"
                            color="primary"
                            sx={{ textDecoration: 'none' }}
                          >
                            {row.borrowerPhone}
                          </Typography>
                        ) : null}
                      </TableCell>
                      <TableCell>{row.branchName}</TableCell>
                      <TableCell>{row.agentName ?? '—'}</TableCell>
                      <TableCell>
                        {canViewLoanStatus ? (
                          <Box
                            component={RouterLink}
                            to={`/app/loans/status?loanId=${row.loanId}`}
                            sx={{ textDecoration: 'none' }}
                          >
                            <LoanStatusChip status={row.loanStatus} />
                          </Box>
                        ) : (
                          <LoanStatusChip status={row.loanStatus} />
                        )}
                      </TableCell>
                      <TableCell align="right">{formatMoney(row.todayEmiDue)}</TableCell>
                      <TableCell align="right">{formatMoney(row.overdueEarlierDue)}</TableCell>
                      <TableCell align="right">{formatMoney(row.penaltyDue)}</TableCell>
                      <TableCell align="right">
                        <Typography variant="body2" fontWeight={700}>
                          {formatMoney(row.totalDue)}
                        </Typography>
                      </TableCell>
                      <TableCell align="right">{formatMoney(row.paidToday)}</TableCell>
                      <TableCell>
                        <Stack direction="row" spacing={0.5} alignItems="center" flexWrap="wrap" useFlexGap>
                          <Chip
                            size="small"
                            color={statusChipColor(row.collectionStatus)}
                            label={t(`collection:status.${row.collectionStatus}`, {
                              defaultValue: row.collectionStatus,
                            })}
                          />
                          {(queuedAmountByLoanId.get(row.loanId) ?? 0) > 0 ? (
                            <Chip
                              size="small"
                              color="warning"
                              variant="outlined"
                              data-testid={`due-row-queued-${row.loanNumber}`}
                              label={t('collection:offline.queuedChip', {
                                amount: formatMoney(queuedAmountByLoanId.get(row.loanId) ?? 0),
                              })}
                            />
                          ) : null}
                        </Stack>
                      </TableCell>
                      <TableCell align="right">
                        <Stack direction="row" spacing={0.5} justifyContent="flex-end">
                          {canRecord && isOpenLoan ? (
                            <Button
                              size="small"
                              variant="contained"
                              startIcon={<PaymentsIcon />}
                              onClick={() => onCollect(row)}
                            >
                              {t('collection:actions.collect')}
                            </Button>
                          ) : null}
                          {canViewPenalty ? (
                            <Button
                              size="small"
                              variant="outlined"
                              startIcon={<WarningAmberIcon />}
                              onClick={() => onPenalties(row)}
                            >
                              {t('collection:actions.penalties')}
                            </Button>
                          ) : null}
                        </Stack>
                      </TableCell>
                    </TableRow>
                  );
                })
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
