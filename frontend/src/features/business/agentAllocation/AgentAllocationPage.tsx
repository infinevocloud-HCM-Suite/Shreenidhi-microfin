import { useCallback, useEffect, useState } from 'react';
import {
  Alert,
  Box,
  Button,
  Card,
  CardContent,
  Checkbox,
  Chip,
  Dialog,
  DialogActions,
  DialogContent,
  DialogTitle,
  FormControl,
  InputLabel,
  List,
  ListItemButton,
  ListItemText,
  MenuItem,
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
import { useDispatch, useSelector } from 'react-redux';
import type { AppDispatch, RootState } from '../../../app/store';
import { apiClient, toApiError } from '../../../shared/api/client';
import { resolveErrorMessage } from '../../../shared/api/errorMessage';
import { formatDate, formatMoney } from '../../../shared/format';
import { showNotification } from '../../../shared/notifications/notificationsSlice';
import { Can } from '../../core/auth/Can';
import {
  agentAllocationApi,
  type AgentSummary,
  type AssignmentHistoryRow,
  type AssignmentLoanRow,
  type EligibleAgent,
} from './agentAllocationApi';
import { AssignDialog, type AssignDialogSubmit } from './AssignDialog';
import { HistoryDialog } from './HistoryDialog';

type SelectionKey = 'POOL' | number;

export function AgentAllocationPage() {
  const { t } = useTranslation(['agentAllocation', 'errors']);
  const dispatch = useDispatch<AppDispatch>();
  const userBranchIds = useSelector((s: RootState) => s.auth.user?.branchIds ?? []);

  const [branchId, setBranchId] = useState<number | ''>('');
  const [profileBranches, setProfileBranches] = useState<Array<{ id: number; name: string }>>([]);
  const [search, setSearch] = useState('');
  const [debouncedSearch, setDebouncedSearch] = useState('');
  const [selection, setSelection] = useState<SelectionKey>('POOL');

  const [agents, setAgents] = useState<AgentSummary[]>([]);
  const [poolCount, setPoolCount] = useState<number>(0);
  const [loans, setLoans] = useState<AssignmentLoanRow[]>([]);
  const [totalLoans, setTotalLoans] = useState(0);
  const [page, setPage] = useState(0);
  const [rowsPerPage, setRowsPerPage] = useState(50);

  const [selectedLoanIds, setSelectedLoanIds] = useState<number[]>([]);
  const [loading, setLoading] = useState(false);
  const [errorBanner, setErrorBanner] = useState<string | null>(null);

  const [dialogMode, setDialogMode] = useState<'assign' | 'move' | 'moveAll' | null>(null);
  const [eligibleAgents, setEligibleAgents] = useState<EligibleAgent[]>([]);
  const [submitting, setSubmitting] = useState(false);

  const [confirmRemoveOpen, setConfirmRemoveOpen] = useState(false);
  const [confirmEndCoverLoan, setConfirmEndCoverLoan] = useState<AssignmentLoanRow | null>(null);
  const [historyLoan, setHistoryLoan] = useState<AssignmentLoanRow | null>(null);
  const [historyRows, setHistoryRows] = useState<AssignmentHistoryRow[]>([]);
  const [historyLoading, setHistoryLoading] = useState(false);

  const effectiveBranchId = branchId === '' ? null : branchId;

  const notifyApiError = useCallback(
    (err: unknown) => {
      const apiErr = toApiError(err);
      const base = resolveErrorMessage(apiErr, t);
      const msg =
        apiErr.status === 409 ? t('agentAllocation:messages.refreshHint', { message: base }) : base;
      dispatch(showNotification({ severity: 'error', message: msg }));
    },
    [dispatch, t],
  );

  useEffect(() => {
    const timer = window.setTimeout(() => {
      setDebouncedSearch(search);
    }, 300);
    return () => window.clearTimeout(timer);
  }, [search]);

  useEffect(() => {
    let active = true;
    void apiClient
      .get<{ branches?: Array<{ id: number; name: string }> }>('/api/auth/me')
      .then((res) => {
        if (active && Array.isArray(res.data?.branches)) {
          setProfileBranches(res.data.branches.map((b) => ({ id: b.id, name: b.name })));
        }
      })
      .catch(() => {
        // Fallback to branch names from loaded loans if /api/auth/me is unavailable
      });
    return () => {
      active = false;
    };
  }, []);

  const loadData = useCallback(async () => {
    setLoading(true);
    setErrorBanner(null);
    try {
      const [agentList, poolPage, loanPage] = await Promise.all([
        agentAllocationApi.listAgents(effectiveBranchId),
        agentAllocationApi.listLoans({ branchId: effectiveBranchId, filter: 'UNASSIGNED', page: 0, size: 1 }),
        agentAllocationApi.listLoans({
          branchId: effectiveBranchId,
          agentUserId: selection === 'POOL' ? undefined : selection,
          filter: selection === 'POOL' ? 'UNASSIGNED' : 'ALL',
          q: debouncedSearch,
          page,
          size: rowsPerPage,
        }),
      ]);
      setAgents(agentList);
      setPoolCount(poolPage.totalElements);
      setLoans(loanPage.content);
      setTotalLoans(loanPage.totalElements);
      setSelectedLoanIds([]);
    } catch (err) {
      const apiErr = toApiError(err);
      setErrorBanner(resolveErrorMessage(apiErr, t));
    } finally {
      setLoading(false);
    }
  }, [effectiveBranchId, selection, debouncedSearch, page, rowsPerPage, t]);

  useEffect(() => {
    void loadData();
  }, [loadData]);

  async function openAssignDialog(mode: 'assign' | 'move' | 'moveAll') {
    const firstSelectedLoan = loans.find((l) => selectedLoanIds.includes(l.loanId)) ?? loans[0];
    const query =
      effectiveBranchId != null
        ? { branchId: effectiveBranchId }
        : firstSelectedLoan
          ? { loanId: firstSelectedLoan.loanId }
          : userBranchIds[0]
            ? { branchId: userBranchIds[0] }
            : null;
    if (!query) {
      dispatch(showNotification({ severity: 'warning', message: t('agentAllocation:messages.selectFirst') }));
      return;
    }
    try {
      const list = await agentAllocationApi.eligibleAgents(query);
      setEligibleAgents(list);
      setDialogMode(mode);
    } catch (err) {
      notifyApiError(err);
    }
  }

  async function handleDialogSubmit(payload: AssignDialogSubmit) {
    if (!dialogMode) return;
    setSubmitting(true);
    try {
      if (dialogMode === 'assign') {
        const res = await agentAllocationApi.assign({
          loanIds: selectedLoanIds,
          agentUserId: payload.agentUserId,
          kind: payload.kind,
          plannedEndDate: payload.plannedEndDate,
          reason: payload.reason || undefined,
        });
        dispatch(
          showNotification({
            severity: 'success',
            message: t('agentAllocation:messages.assigned', { count: res.processed }),
          }),
        );
      } else if (dialogMode === 'move') {
        const res = await agentAllocationApi.move({
          loanIds: selectedLoanIds,
          toAgentUserId: payload.agentUserId,
          kind: payload.kind,
          plannedEndDate: payload.plannedEndDate,
          reason: payload.reason || undefined,
        });
        dispatch(
          showNotification({
            severity: 'success',
            message: t('agentAllocation:messages.moved', { count: res.processed }),
          }),
        );
      } else if (dialogMode === 'moveAll' && typeof selection === 'number') {
        const res = await agentAllocationApi.move({
          fromAgentUserId: selection,
          toAgentUserId: payload.agentUserId,
          kind: payload.kind,
          plannedEndDate: payload.plannedEndDate,
          reason: payload.reason || undefined,
        });
        dispatch(
          showNotification({
            severity: 'success',
            message: t('agentAllocation:messages.moved', { count: res.processed }),
          }),
        );
      }
      setDialogMode(null);
      await loadData();
    } catch (err) {
      notifyApiError(err);
    } finally {
      setSubmitting(false);
    }
  }

  async function handleRemoveConfirm() {
    setSubmitting(true);
    try {
      const res = await agentAllocationApi.remove({ loanIds: selectedLoanIds });
      dispatch(
        showNotification({
          severity: 'success',
          message: t('agentAllocation:messages.removed', { count: res.processed }),
        }),
      );
      setConfirmRemoveOpen(false);
      await loadData();
    } catch (err) {
      notifyApiError(err);
    } finally {
      setSubmitting(false);
    }
  }

  async function handleEndCoverConfirm() {
    if (!confirmEndCoverLoan) return;
    setSubmitting(true);
    try {
      await agentAllocationApi.endCover(confirmEndCoverLoan.loanId);
      dispatch(
        showNotification({
          severity: 'success',
          message: t('agentAllocation:messages.endedCover', { loanNumber: confirmEndCoverLoan.loanNumber }),
        }),
      );
      setConfirmEndCoverLoan(null);
      await loadData();
    } catch (err) {
      notifyApiError(err);
    } finally {
      setSubmitting(false);
    }
  }

  async function openHistory(loan: AssignmentLoanRow) {
    setHistoryLoan(loan);
    setHistoryRows([]);
    setHistoryLoading(true);
    try {
      const rows = await agentAllocationApi.history(loan.loanId);
      setHistoryRows(rows);
    } catch (err) {
      notifyApiError(err);
    } finally {
      setHistoryLoading(false);
    }
  }

  const allSelected = loans.length > 0 && loans.every((l) => selectedLoanIds.includes(l.loanId));
  const selectedAgent = typeof selection === 'number' ? agents.find((a) => a.userId === selection) ?? null : null;
  const branchOptions = Array.from(
    new Map<number, string>([
      ...userBranchIds.map((id): [number, string] => [id, String(id)]),
      ...profileBranches.map((b): [number, string] => [b.id, b.name]),
      ...loans.map((l): [number, string] => [l.branchId, l.branchName]),
    ]).entries(),
  ).map(([id, name]) => ({ id, name }));

  return (
    <Stack spacing={2.5}>
      <Stack>
        <Typography variant="h5" fontWeight={600}>
          {t('agentAllocation:title')}
        </Typography>
        <Typography variant="body2" color="text.secondary">
          {t('agentAllocation:subtitle')}
        </Typography>
      </Stack>

      <Card>
        <CardContent>
          <Stack direction={{ xs: 'column', sm: 'row' }} spacing={1.5} alignItems={{ sm: 'center' }}>
            <FormControl size="small" sx={{ minWidth: 200 }}>
              <InputLabel id="branch-filter-label">{t('agentAllocation:filters.branch')}</InputLabel>
              <Select
                labelId="branch-filter-label"
                label={t('agentAllocation:filters.branch')}
                value={branchId}
                onChange={(e) => {
                  const val = e.target.value;
                  setBranchId(String(val) === '' ? '' : Number(val));
                  setPage(0);
                }}
              >
                <MenuItem value="">{t('agentAllocation:filters.allBranches')}</MenuItem>
                {branchOptions.map((b) => (
                  <MenuItem key={b.id} value={b.id}>
                    {b.name}
                  </MenuItem>
                ))}
              </Select>
            </FormControl>

            <TextField
              size="small"
              label={t('agentAllocation:filters.search')}
              value={search}
              onChange={(e) => {
                setSearch(e.target.value);
                setPage(0);
              }}
              sx={{ minWidth: 240 }}
            />

            <Button variant="outlined" size="small" onClick={() => void loadData()} disabled={loading}>
              {t('agentAllocation:filters.refresh')}
            </Button>
          </Stack>
        </CardContent>
      </Card>

      {errorBanner && <Alert severity="error">{errorBanner}</Alert>}

      <Stack direction={{ xs: 'column', md: 'row' }} spacing={2} alignItems="flex-start">
        <Card sx={{ width: { xs: '100%', md: 300 }, flexShrink: 0 }}>
          <CardContent sx={{ p: 1 }}>
            <List dense disablePadding>
              <ListItemButton
                selected={selection === 'POOL'}
                onClick={() => {
                  setSelection('POOL');
                  setPage(0);
                }}
              >
                <ListItemText
                  primary={t('agentAllocation:agents.unassigned', { count: poolCount })}
                  secondary={t('agentAllocation:agents.pool')}
                />
              </ListItemButton>
              {agents.map((agent) => (
                <ListItemButton
                  key={agent.userId}
                  selected={selection === agent.userId}
                  onClick={() => {
                    setSelection(agent.userId);
                    setPage(0);
                  }}
                >
                  <ListItemText
                    primary={
                      <Stack direction="row" spacing={1} alignItems="center" justifyContent="space-between">
                        <Typography variant="body2" fontWeight={500}>
                          {agent.name}
                        </Typography>
                        <Stack direction="row" spacing={0.5}>
                          <Chip size="small" label={agent.heldCount} />
                          {agent.temporaryCount > 0 && (
                            <Chip
                              size="small"
                              color="warning"
                              label={t('agentAllocation:agents.tempChip', { count: agent.temporaryCount })}
                            />
                          )}
                        </Stack>
                      </Stack>
                    }
                    secondary={agent.branchNames.join(', ')}
                  />
                </ListItemButton>
              ))}
            </List>
          </CardContent>
        </Card>

        <Card sx={{ flex: 1, width: '100%' }}>
          <CardContent>
            <Stack
              direction={{ xs: 'column', sm: 'row' }}
              spacing={1}
              justifyContent="space-between"
              alignItems={{ sm: 'center' }}
              sx={{ mb: 1.5 }}
            >
              <Typography variant="subtitle1" fontWeight={600}>
                {selection === 'POOL'
                  ? t('agentAllocation:loans.poolTitle')
                  : selectedAgent?.name ?? t('agentAllocation:loans.agentFallback')}
              </Typography>

              <Can action="agent_assignment.manage">
                <Stack direction="row" spacing={1} flexWrap="wrap">
                  {selection === 'POOL' ? (
                    <Button
                      variant="contained"
                      size="small"
                      disabled={selectedLoanIds.length === 0}
                      onClick={() => void openAssignDialog('assign')}
                    >
                      {t('agentAllocation:loans.assign')}
                    </Button>
                  ) : (
                    <>
                      <Button
                        variant="contained"
                        size="small"
                        disabled={selectedLoanIds.length === 0}
                        onClick={() => void openAssignDialog('move')}
                      >
                        {t('agentAllocation:loans.moveSelected')}
                      </Button>
                      <Button
                        variant="outlined"
                        size="small"
                        disabled={totalLoans === 0}
                        onClick={() => void openAssignDialog('moveAll')}
                      >
                        {t('agentAllocation:loans.moveAll')}
                      </Button>
                      <Button
                        variant="outlined"
                        color="error"
                        size="small"
                        disabled={selectedLoanIds.length === 0}
                        onClick={() => setConfirmRemoveOpen(true)}
                      >
                        {t('agentAllocation:loans.removeToPool')}
                      </Button>
                    </>
                  )}
                </Stack>
              </Can>
            </Stack>

            <TableContainer>
              <Table size="small">
                <TableHead>
                  <TableRow>
                    <TableCell padding="checkbox">
                      <Checkbox
                        size="small"
                        checked={allSelected}
                        indeterminate={selectedLoanIds.length > 0 && !allSelected}
                        onChange={(e) => {
                          if (e.target.checked) {
                            setSelectedLoanIds(loans.map((l) => l.loanId));
                          } else {
                            setSelectedLoanIds([]);
                          }
                        }}
                      />
                    </TableCell>
                    <TableCell>{t('agentAllocation:loans.columns.loanNumber')}</TableCell>
                    <TableCell>{t('agentAllocation:loans.columns.borrower')}</TableCell>
                    <TableCell>{t('agentAllocation:loans.columns.branch')}</TableCell>
                    <TableCell align="right">{t('agentAllocation:loans.columns.instalment')}</TableCell>
                    <TableCell align="right">{t('agentAllocation:loans.columns.outstanding')}</TableCell>
                    <TableCell>{t('agentAllocation:loans.columns.assignment')}</TableCell>
                    <TableCell>{t('agentAllocation:loans.columns.from')}</TableCell>
                    <TableCell align="right">{t('agentAllocation:loans.columns.actions')}</TableCell>
                  </TableRow>
                </TableHead>
                <TableBody>
                  {loans.length === 0 ? (
                    <TableRow>
                      <TableCell colSpan={9}>
                        <Typography variant="body2" color="text.secondary" sx={{ py: 2, textAlign: 'center' }}>
                          {loading ? t('agentAllocation:loans.loading') : t('agentAllocation:loans.empty')}
                        </Typography>
                      </TableCell>
                    </TableRow>
                  ) : (
                    loans.map((loan) => {
                      const checked = selectedLoanIds.includes(loan.loanId);
                      return (
                        <TableRow key={loan.loanId} hover selected={checked}>
                          <TableCell padding="checkbox">
                            <Checkbox
                              size="small"
                              checked={checked}
                              onChange={(e) => {
                                setSelectedLoanIds((prev) =>
                                  e.target.checked
                                    ? [...prev, loan.loanId]
                                    : prev.filter((id) => id !== loan.loanId),
                                );
                              }}
                            />
                          </TableCell>
                          <TableCell>{loan.loanNumber}</TableCell>
                          <TableCell>{loan.borrowerName || '—'}</TableCell>
                          <TableCell>{loan.branchName}</TableCell>
                          <TableCell align="right">{formatMoney(loan.instalmentAmount)}</TableCell>
                          <TableCell align="right">
                            {loan.cachedOutstanding !== null ? formatMoney(loan.cachedOutstanding) : '—'}
                          </TableCell>
                          <TableCell>
                            {loan.kind === 'TEMPORARY' ? (
                              <Chip
                                size="small"
                                color="warning"
                                label={
                                  loan.revertToAgentName
                                    ? t('agentAllocation:loans.temporaryChipWithRevert', {
                                        date: formatDate(loan.plannedEndDate),
                                        agent: loan.revertToAgentName,
                                      })
                                    : t('agentAllocation:loans.temporaryChip', {
                                        date: formatDate(loan.plannedEndDate),
                                      })
                                }
                              />
                            ) : loan.kind === 'PERMANENT' ? (
                              <Chip size="small" label={t('agentAllocation:dialog.permanent')} />
                            ) : (
                              t('agentAllocation:loans.unassigned')
                            )}
                          </TableCell>
                          <TableCell>{loan.startDate ? formatDate(loan.startDate) : '—'}</TableCell>
                          <TableCell align="right">
                            <Box sx={{ display: 'inline-flex', gap: 1 }}>
                              <Button size="small" onClick={() => void openHistory(loan)}>
                                {t('agentAllocation:loans.history')}
                              </Button>
                              {loan.kind === 'TEMPORARY' && (
                                <Can action="agent_assignment.manage">
                                  <Button
                                    size="small"
                                    color="warning"
                                    onClick={() => setConfirmEndCoverLoan(loan)}
                                  >
                                    {t('agentAllocation:loans.endCover')}
                                  </Button>
                                </Can>
                              )}
                            </Box>
                          </TableCell>
                        </TableRow>
                      );
                    })
                  )}
                </TableBody>
              </Table>
            </TableContainer>

            <TablePagination
              component="div"
              count={totalLoans}
              page={page}
              rowsPerPage={rowsPerPage}
              rowsPerPageOptions={[25, 50, 100]}
              onPageChange={(_, p) => setPage(p)}
              onRowsPerPageChange={(e) => {
                setRowsPerPage(Number(e.target.value));
                setPage(0);
              }}
            />
          </CardContent>
        </Card>
      </Stack>

      <AssignDialog
        open={dialogMode !== null}
        mode={dialogMode ?? 'assign'}
        countLabel={t('agentAllocation:dialog.countLoans', {
          count: dialogMode === 'moveAll' ? totalLoans : selectedLoanIds.length,
        })}
        agents={eligibleAgents}
        excludeAgentId={typeof selection === 'number' ? selection : null}
        submitting={submitting}
        onClose={() => setDialogMode(null)}
        onSubmit={(payload) => void handleDialogSubmit(payload)}
      />

      <Dialog open={confirmRemoveOpen} onClose={() => setConfirmRemoveOpen(false)}>
        <DialogTitle>{t('agentAllocation:dialog.removeTitle')}</DialogTitle>
        <DialogContent>
          <Typography variant="body2">
            {t('agentAllocation:dialog.removePrompt', { count: selectedLoanIds.length })}
          </Typography>
        </DialogContent>
        <DialogActions>
          <Button onClick={() => setConfirmRemoveOpen(false)} disabled={submitting}>
            {t('agentAllocation:dialog.cancel')}
          </Button>
          <Button
            variant="contained"
            color="error"
            disabled={submitting}
            onClick={() => void handleRemoveConfirm()}
          >
            {t('agentAllocation:dialog.confirm')}
          </Button>
        </DialogActions>
      </Dialog>

      <Dialog open={confirmEndCoverLoan !== null} onClose={() => setConfirmEndCoverLoan(null)}>
        <DialogTitle>{t('agentAllocation:dialog.endCoverTitle')}</DialogTitle>
        <DialogContent>
          <Typography variant="body2">
            {t('agentAllocation:dialog.endCoverPrompt', { loanNumber: confirmEndCoverLoan?.loanNumber ?? '' })}
          </Typography>
        </DialogContent>
        <DialogActions>
          <Button onClick={() => setConfirmEndCoverLoan(null)} disabled={submitting}>
            {t('agentAllocation:dialog.cancel')}
          </Button>
          <Button
            variant="contained"
            color="warning"
            disabled={submitting}
            onClick={() => void handleEndCoverConfirm()}
          >
            {t('agentAllocation:dialog.confirm')}
          </Button>
        </DialogActions>
      </Dialog>

      <HistoryDialog
        open={historyLoan !== null}
        loanNumber={historyLoan?.loanNumber ?? ''}
        rows={historyRows}
        loading={historyLoading}
        onClose={() => setHistoryLoan(null)}
      />
    </Stack>
  );
}
