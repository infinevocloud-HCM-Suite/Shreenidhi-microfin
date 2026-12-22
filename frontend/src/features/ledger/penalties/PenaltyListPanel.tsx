import { Fragment, useMemo, useState } from 'react';
import ExpandLessIcon from '@mui/icons-material/ExpandLess';
import ExpandMoreIcon from '@mui/icons-material/ExpandMore';
import {
  Alert,
  Box,
  Button,
  Card,
  CardContent,
  Chip,
  Collapse,
  IconButton,
  LinearProgress,
  Stack,
  Table,
  TableBody,
  TableCell,
  TableContainer,
  TableHead,
  TableRow,
  ToggleButton,
  ToggleButtonGroup,
  Typography,
} from '@mui/material';
import { useTranslation } from 'react-i18next';
import { formatDate, formatMoney } from '../../../shared/format';
import {
  type PenaltyFilter,
  type PenaltyListResponse,
  type PenaltyRow,
} from './penaltiesApi';
import { usePenaltyList } from './usePenaltyList';
import { WaiveDialog } from './WaiveDialog';

export interface PenaltyListPanelProps {
  loanId: number;
  onChanged?: (data: PenaltyListResponse) => void;
}

interface PenaltyGroup {
  key: string;
  dueDate: string | null;
  instalmentOrPeriod: string;
  dpd: number | null;
  chargedOn: string;
  amount: number;
  paid: number;
  waived: number;
  balance: number;
  status: Exclude<PenaltyFilter, 'ALL'>;
  statusLabel: string;
  rows: PenaltyRow[];
  primaryWaivableRow: PenaltyRow | null;
}

const FILTER_ORDER: PenaltyFilter[] = ['ALL', 'UNPAID', 'PARTLY_PAID', 'PAID', 'WAIVED'];

function statusColor(status: Exclude<PenaltyFilter, 'ALL'>): 'error' | 'warning' | 'success' | 'default' {
  switch (status) {
    case 'UNPAID':
      return 'error';
    case 'PARTLY_PAID':
      return 'warning';
    case 'PAID':
      return 'success';
    case 'WAIVED':
      return 'default';
  }
}

function toPaise(value: number): number {
  return Math.round(value * 100);
}

function groupRows(
  items: PenaltyRow[],
  instalmentLabelFn: (seq: number) => string,
): PenaltyGroup[] {
  const groups = new Map<string, PenaltyRow[]>();
  for (const row of items) {
    const key = row.installmentId !== null ? `inst:${row.installmentId}` : `period:${row.periodKey}`;
    const list = groups.get(key);
    if (list) {
      list.push(row);
    } else {
      groups.set(key, [row]);
    }
  }

  const result: PenaltyGroup[] = [];
  for (const [key, rows] of groups.entries()) {
    const first = rows[0];
    const amountPaise = rows.reduce((s, r) => s + toPaise(r.amount), 0);
    const paidPaise = rows.reduce((s, r) => s + toPaise(r.paid), 0);
    const waivedPaise = rows.reduce((s, r) => s + toPaise(r.waived), 0);
    const balancePaise = rows.reduce((s, r) => s + toPaise(r.balance), 0);
    const amount = amountPaise / 100;
    const paid = paidPaise / 100;
    const waived = waivedPaise / 100;
    const balance = balancePaise / 100;
    const maxDpd = rows.reduce<number | null>(
      (m, r) => (r.dpd === null ? m : m === null ? r.dpd : Math.max(m, r.dpd)),
      null,
    );
    const lastChargedOn = rows.reduce((d, r) => (r.chargedOn > d ? r.chargedOn : d), first.chargedOn);

    let status: Exclude<PenaltyFilter, 'ALL'> = 'UNPAID';
    let statusLabel = 'Unpaid';
    if (waivedPaise > 0 && balancePaise === 0) {
      status = 'WAIVED';
      statusLabel = 'Waived';
    } else if (balancePaise === 0) {
      status = 'PAID';
      statusLabel = 'Paid';
    } else if (paidPaise > 0) {
      status = 'PARTLY_PAID';
      statusLabel = 'Partly paid';
    }

    const instalmentOrPeriod = first.instalmentSeq !== null
      ? instalmentLabelFn(first.instalmentSeq)
      : first.periodKey;

    const waivableRows = rows.filter((r) => r.waivable);
    const primaryWaivableRow = waivableRows.length === 1 && rows.length === 1 ? waivableRows[0] : null;

    result.push({
      key,
      dueDate: first.dueDate,
      instalmentOrPeriod,
      dpd: maxDpd,
      chargedOn: lastChargedOn,
      amount,
      paid,
      waived,
      balance,
      status,
      statusLabel,
      rows,
      primaryWaivableRow,
    });
  }
  return result;
}

export function PenaltyListPanel({ loanId, onChanged }: PenaltyListPanelProps) {
  const { t } = useTranslation(['ledger']);
  const { filter, setFilter, data, loading, error, reload } = usePenaltyList(loanId);
  const [expanded, setExpanded] = useState<Record<string, boolean>>({});
  const [waiveTarget, setWaiveTarget] = useState<PenaltyRow | null>(null);

  const groups = useMemo(() => {
    if (!data) return [];
    return groupRows(data.items, (seq) => t('ledger:penalties.instalmentLabel', { seq }));
  }, [data, t]);

  const toggleExpand = (key: string) => {
    setExpanded((prev) => ({ ...prev, [key]: !prev[key] }));
  };

  const handleWaived = async () => {
    const fresh = await reload();
    if (fresh && onChanged) {
      onChanged(fresh);
    }
  };

  return (
    <Card data-testid="penalty-list">
      <CardContent>
        <Stack spacing={2}>
          <Box sx={{ overflowX: 'auto', pb: 0.5 }}>
            <ToggleButtonGroup
              size="small"
              exclusive
              value={filter}
              onChange={(_, next: PenaltyFilter | null) => {
                if (next) setFilter(next);
              }}
              sx={{ flexWrap: 'nowrap', whiteSpace: 'nowrap' }}
            >
              {FILTER_ORDER.map((key) => {
                const count = data?.counts?.[key] ?? 0;
                return (
                  <ToggleButton key={key} value={key} data-testid={`penalty-filter-${key}`}>
                    {`${t(`ledger:penalties.filters.${key}`)} (${count})`}
                  </ToggleButton>
                );
              })}
            </ToggleButtonGroup>
          </Box>

          {loading && <LinearProgress />}
          {error && <Alert severity="error">{error}</Alert>}

          {!loading && data && groups.length === 0 && (
            <Typography variant="body2" color="text.secondary" sx={{ py: 2, textAlign: 'center' }}>
              {filter === 'ALL'
                ? t('ledger:penalties.emptyAll')
                : t('ledger:penalties.emptyFiltered', {
                    filter: t(`ledger:penalties.filters.${filter}`),
                  })}
            </Typography>
          )}

          {groups.length > 0 && (
            <TableContainer>
              <Table size="small">
                <TableHead>
                  <TableRow>
                    <TableCell padding="checkbox" />
                    <TableCell>{t('ledger:penalties.columns.dueDate')}</TableCell>
                    <TableCell sx={{ display: { xs: 'none', sm: 'table-cell' } }}>
                      {t('ledger:penalties.columns.instalmentOrPeriod')}
                    </TableCell>
                    <TableCell align="right" sx={{ display: { xs: 'none', sm: 'table-cell' } }}>
                      {t('ledger:penalties.columns.dpd')}
                    </TableCell>
                    <TableCell sx={{ display: { xs: 'none', sm: 'table-cell' } }}>
                      {t('ledger:penalties.columns.chargedOn')}
                    </TableCell>
                    <TableCell align="right" sx={{ display: { xs: 'none', sm: 'table-cell' } }}>
                      {t('ledger:penalties.columns.paidOfTotal')}
                    </TableCell>
                    <TableCell align="right">{t('ledger:penalties.columns.balance')}</TableCell>
                    <TableCell>{t('ledger:penalties.columns.status')}</TableCell>
                    <TableCell align="right">{t('ledger:penalties.columns.action')}</TableCell>
                  </TableRow>
                </TableHead>
                <TableBody>
                  {groups.map((group) => {
                    const hasDetails = group.rows.length > 1 || group.rows.some((r) => r.waiver !== null);
                    const isOpen = Boolean(expanded[group.key]);
                    return (
                      <Fragment key={group.key}>
                        <TableRow data-testid="penalty-row" data-status={group.status} hover>
                          <TableCell padding="checkbox">
                            {hasDetails && (
                              <IconButton
                                size="small"
                                onClick={() => toggleExpand(group.key)}
                                aria-label="expand"
                              >
                                {isOpen ? <ExpandLessIcon fontSize="small" /> : <ExpandMoreIcon fontSize="small" />}
                              </IconButton>
                            )}
                          </TableCell>
                          <TableCell>
                            {group.dueDate ? formatDate(group.dueDate) : group.instalmentOrPeriod}
                          </TableCell>
                          <TableCell sx={{ display: { xs: 'none', sm: 'table-cell' } }}>
                            <Stack>
                              <Typography variant="body2">{group.instalmentOrPeriod}</Typography>
                              {group.rows.length > 1 && (
                                <Typography variant="caption" color="text.secondary">
                                  {t('ledger:penalties.nightlyRowsCount', { count: group.rows.length })}
                                </Typography>
                              )}
                            </Stack>
                          </TableCell>
                          <TableCell align="right" sx={{ display: { xs: 'none', sm: 'table-cell' } }}>
                            {group.dpd ?? '—'}
                          </TableCell>
                          <TableCell sx={{ display: { xs: 'none', sm: 'table-cell' } }}>
                            {formatDate(group.chargedOn)}
                          </TableCell>
                          <TableCell align="right" sx={{ display: { xs: 'none', sm: 'table-cell' } }}>
                            {`${formatMoney(group.paid)} / ${formatMoney(group.amount)}`}
                          </TableCell>
                          <TableCell align="right">
                            <Typography variant="body2" fontWeight={600}>
                              {formatMoney(group.balance)}
                            </Typography>
                          </TableCell>
                          <TableCell>
                            <Chip
                              size="small"
                              color={statusColor(group.status)}
                              label={group.statusLabel}
                            />
                          </TableCell>
                          <TableCell align="right">
                            {data?.canWaive && group.primaryWaivableRow && (
                              <Button
                                size="small"
                                variant="outlined"
                                onClick={() => setWaiveTarget(group.primaryWaivableRow)}
                              >
                                {t('ledger:penalties.waiveButton')}
                              </Button>
                            )}
                          </TableCell>
                        </TableRow>

                        {hasDetails && (
                          <TableRow>
                            <TableCell colSpan={9} sx={{ py: 0, borderBottom: isOpen ? undefined : 0 }}>
                              <Collapse in={isOpen} timeout="auto" unmountOnExit>
                                <Box sx={{ py: 1, pl: 4 }}>
                                  <Stack spacing={1}>
                                    {group.rows.map((r) => (
                                      <Stack
                                        key={r.chargeId}
                                        direction="row"
                                        justifyContent="space-between"
                                        alignItems="center"
                                        flexWrap="wrap"
                                        gap={1}
                                      >
                                        <Stack>
                                          <Typography variant="body2">
                                            {`${formatDate(r.chargedOn)} · ${r.reason} — ${formatMoney(r.balance)} (${r.statusLabel})`}
                                          </Typography>
                                          {r.waiver && (
                                            <Typography variant="caption" color="text.secondary">
                                              {t('ledger:penalties.waiverDetails', {
                                                amount: formatMoney(r.waiver.amount),
                                                date: formatDate(r.waiver.waivedOn),
                                                by: r.waiver.approvedByName ?? String(r.waiver.approvedBy),
                                                reason: r.waiver.reason,
                                              })}
                                            </Typography>
                                          )}
                                        </Stack>
                                        {data?.canWaive && r.waivable && (
                                          <Button
                                            size="small"
                                            variant="outlined"
                                            onClick={() => setWaiveTarget(r)}
                                          >
                                            {t('ledger:penalties.waiveButton')}
                                          </Button>
                                        )}
                                      </Stack>
                                    ))}
                                  </Stack>
                                </Box>
                              </Collapse>
                            </TableCell>
                          </TableRow>
                        )}
                      </Fragment>
                    );
                  })}
                </TableBody>
              </Table>
            </TableContainer>
          )}

          {data && (
            <Stack
              direction={{ xs: 'column', sm: 'row' }}
              justifyContent="space-between"
              alignItems={{ sm: 'center' }}
              spacing={1}
              sx={{ pt: 1, borderTop: 1, borderColor: 'divider' }}
            >
              <Typography variant="subtitle1" fontWeight={700}>
                {t('ledger:penalties.unpaidTotal', { amount: formatMoney(data.unpaidTotal) })}
              </Typography>
              <Typography variant="body2" color="text.secondary">
                {t('ledger:penalties.totalsLine', {
                  charged: formatMoney(data.totalCharged),
                  paid: formatMoney(data.totalPaid),
                  waived: formatMoney(data.totalWaived),
                })}
              </Typography>
            </Stack>
          )}
        </Stack>
      </CardContent>

      <WaiveDialog
        open={waiveTarget !== null}
        loanId={loanId}
        row={waiveTarget}
        waiveLimit={data?.waiveLimit ?? null}
        onClose={() => setWaiveTarget(null)}
        onWaived={handleWaived}
      />
    </Card>
  );
}
