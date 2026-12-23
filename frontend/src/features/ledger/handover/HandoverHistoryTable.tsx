import { useMemo, useState } from 'react';
import {
  Alert,
  Box,
  Chip,
  LinearProgress,
  Stack,
  Table,
  TableBody,
  TableCell,
  TableHead,
  TablePagination,
  TableRow,
  Typography,
} from '@mui/material';
import { useTranslation } from 'react-i18next';
import { toApiError } from '../../../shared/api/client';
import { resolveErrorMessage } from '../../../shared/api/errorMessage';
import { FilterBar } from '../../../shared/filters/FilterBar';
import type { FilterField, FilterOption } from '../../../shared/filters/types';
import { useFilterParams } from '../../../shared/filters/useFilterParams';
import { useMyBranches } from '../../../shared/filters/useMyBranches';
import { formatDate, formatMoney } from '../../../shared/format';
import { HandoverDetailDrawer } from './HandoverDetailDrawer';
import {
  type HandoverStatus,
  type HistoryQuery,
  useGetHandoverHistoryQuery,
  useGetTodayAgentsQuery,
} from './handoverApi';

interface HandoverHistoryTableProps {
  ownOnly: boolean;
}

export function HandoverHistoryTable({ ownOnly }: HandoverHistoryTableProps) {
  const { t } = useTranslation(['handover', 'errors']);
  const [size, setSize] = useState(20);
  const [detailId, setDetailId] = useState<number | null>(null);
  const { branches } = useMyBranches('cash.handover.view', !ownOnly);

  const baseFields = useMemo<FilterField[]>(() => {
    const list: FilterField[] = [
      {
        name: 'dateRange',
        type: 'dateRange',
        labelKey: 'handover:history.dateRange',
        fromName: 'from',
        toName: 'to',
        fromLabelKey: 'handover:history.fromDate',
        toLabelKey: 'handover:history.toDate',
        maxSpanDays: 366,
      },
      {
        name: 'status',
        type: 'select',
        labelKey: 'handover:history.status',
        options: [
          { value: 'OPEN', labelKey: 'handover:status.OPEN' },
          { value: 'CONFIRMED', labelKey: 'handover:status.CONFIRMED' },
          { value: 'SHORT', labelKey: 'handover:status.SHORT' },
        ],
      },
    ];
    if (!ownOnly) {
      list.push(
        {
          name: 'branchId',
          type: 'branch',
          labelKey: 'handover:history.branch',
          permission: 'cash.handover.view',
        },
        {
          name: 'agentUserId',
          type: 'select',
          labelKey: 'handover:history.agent',
          options: [],
        },
      );
    }
    return list;
  }, [ownOnly]);

  const { values } = useFilterParams(baseFields);
  const selectedBranchId =
    !ownOnly && typeof values.branchId === 'string' && values.branchId
      ? Number(values.branchId)
      : null;
  const agentLookupBranchId =
    selectedBranchId !== null && Number.isFinite(selectedBranchId)
      ? selectedBranchId
      : (branches[0]?.id ?? null);

  const { data: todayAgents = [] } = useGetTodayAgentsQuery(agentLookupBranchId ?? 0, {
    skip: ownOnly || agentLookupBranchId === null,
  });

  const filterKey = JSON.stringify([
    values.from ?? '',
    values.to ?? '',
    values.status ?? '',
    values.branchId ?? '',
    values.agentUserId ?? '',
    ownOnly,
  ]);
  const [pageState, setPageState] = useState({ filterKey, page: 0 });
  const page = pageState.filterKey === filterKey ? pageState.page : 0;
  const setPage = (nextPage: number) => setPageState({ filterKey, page: nextPage });

  const query = useMemo<HistoryQuery>(() => {
    const q: HistoryQuery = { page, size };
    if (typeof values.from === 'string' && values.from) q.from = values.from;
    if (typeof values.to === 'string' && values.to) q.to = values.to;
    if (typeof values.status === 'string' && values.status) {
      q.status = values.status as HandoverStatus;
    }
    if (!ownOnly && typeof values.branchId === 'string' && values.branchId) {
      const parsed = Number(values.branchId);
      if (Number.isFinite(parsed)) q.branchId = parsed;
    }
    if (!ownOnly && typeof values.agentUserId === 'string' && values.agentUserId) {
      const parsed = Number(values.agentUserId);
      if (Number.isFinite(parsed)) q.agentUserId = parsed;
    }
    return q;
  }, [values, page, size, ownOnly]);

  const { data, isFetching, error } = useGetHandoverHistoryQuery(query);
  const rows = useMemo(() => data?.content ?? [], [data]);

  const fields = useMemo<FilterField[]>(() => {
    if (ownOnly) return baseFields;
    const byId = new Map<string, string>();
    for (const a of todayAgents) {
      byId.set(String(a.agentUserId), a.agentName || `Agent ${a.agentUserId}`);
    }
    for (const row of rows) {
      const key = String(row.agentUserId);
      if (!byId.has(key)) {
        byId.set(key, row.agentName || `Agent ${row.agentUserId}`);
      }
    }
    const agentOptions: FilterOption[] = Array.from(byId.entries())
      .map(([value, label]) => ({ value, label }))
      .sort((a, b) => (a.label ?? '').localeCompare(b.label ?? ''));
    return baseFields.map((f) => (f.name === 'agentUserId' ? { ...f, options: agentOptions } : f));
  }, [ownOnly, baseFields, todayAgents, rows]);

  return (
    <Stack spacing={2}>
      <FilterBar fields={fields} />
      {isFetching && <LinearProgress />}
      {error ? <Alert severity="error">{resolveErrorMessage(toApiError(error), t)}</Alert> : null}

      {!isFetching && !error && rows.length === 0 && (
        <Alert severity="info">{t('handover:history.empty')}</Alert>
      )}

      {rows.length > 0 && (
        <>
          <Box sx={{ overflowX: 'auto' }}>
            <Table size="small" data-testid="history-table">
              <TableHead>
                <TableRow>
                  <TableCell>{t('handover:history.date')}</TableCell>
                  {!ownOnly && <TableCell>{t('handover:history.agent')}</TableCell>}
                  <TableCell>{t('handover:history.branch')}</TableCell>
                  <TableCell align="right">{t('handover:history.opening')}</TableCell>
                  <TableCell align="right">{t('handover:history.collected')}</TableCell>
                  <TableCell align="right">{t('handover:history.expected')}</TableCell>
                  <TableCell align="right">{t('handover:history.handed')}</TableCell>
                  <TableCell align="right">{t('handover:history.shortfall')}</TableCell>
                  <TableCell>{t('handover:history.status')}</TableCell>
                </TableRow>
              </TableHead>
              <TableBody>
                {rows.map((row) => (
                  <TableRow
                    key={row.id}
                    hover
                    onClick={() => setDetailId(row.id)}
                    data-testid={`history-row-${row.id}`}
                    sx={{
                      cursor: 'pointer',
                      bgcolor:
                        row.status === 'SHORT' ? 'rgba(237, 108, 2, 0.08)' : undefined,
                    }}
                  >
                    <TableCell>{formatDate(row.handoverDate)}</TableCell>
                    {!ownOnly && (
                      <TableCell>
                        <Typography variant="body2" fontWeight={500}>
                          {row.agentName}
                        </Typography>
                      </TableCell>
                    )}
                    <TableCell>{row.branchName}</TableCell>
                    <TableCell align="right">
                      {formatMoney(row.openingBalance, { paise: 'always' })}
                    </TableCell>
                    <TableCell align="right">
                      {formatMoney(row.cashCollected, { paise: 'always' })}
                    </TableCell>
                    <TableCell align="right">
                      {formatMoney(row.expected, { paise: 'always' })}
                    </TableCell>
                    <TableCell align="right">
                      {formatMoney(row.cashHanded, { paise: 'always' })}
                    </TableCell>
                    <TableCell align="right">
                      {formatMoney(row.shortfall, { paise: 'always' })}
                    </TableCell>
                    <TableCell>
                      <Stack direction="row" spacing={0.5} alignItems="center">
                        <Chip
                          size="small"
                          color={
                            row.status === 'CONFIRMED'
                              ? 'success'
                              : row.status === 'SHORT'
                                ? 'warning'
                                : 'info'
                          }
                          label={t(`handover:status.${row.status}`)}
                        />
                        {row.lapsed && (
                          <Chip
                            size="small"
                            variant="outlined"
                            color="warning"
                            label={t('handover:status.LAPSED')}
                          />
                        )}
                      </Stack>
                    </TableCell>
                  </TableRow>
                ))}
              </TableBody>
            </Table>
          </Box>
          <TablePagination
            component="div"
            count={data?.totalElements ?? 0}
            page={data?.number ?? page}
            onPageChange={(_e, next) => setPage(next)}
            rowsPerPage={data?.size ?? size}
            onRowsPerPageChange={(e) => {
              setSize(Number(e.target.value));
              setPage(0);
            }}
            rowsPerPageOptions={[10, 20, 50]}
          />
        </>
      )}

      <HandoverDetailDrawer handoverId={detailId} onClose={() => setDetailId(null)} />
    </Stack>
  );
}
