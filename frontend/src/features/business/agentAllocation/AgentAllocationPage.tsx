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
import { useAppDispatch, useAppSelector } from '../../../app/hooks';
import { toApiError } from '../../../shared/api/client';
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
  const { t } = useTranslation(['errors']);
  const dispatch = useAppDispatch();
  const branches = useAppSelector((s) => s.auth.session?.user?.branches ?? []);

  const [branchId, setBranchId] = useState<number | ''>('');
  const [search, setSearch] = useState('');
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
  const [historyLoan, setHistoryLoan] = useState<AssignmentLoanRow | null>(null);
  const [historyRows, setHistoryRows] = useState<AssignmentHistoryRow[]>([]);
  const [historyLoading, setHistoryLoading] = useState(false);

  const effectiveBranchId = branchId === '' ? null : branchId;

  const notifyApiError = useCallback(
    (err: unknown) => {
      const apiErr = toApiError(err);
      const msg =
        apiErr.status === 409
          ? `${resolveErrorMessage(apiErr, t)} Please refresh the list.`
          : resolveErrorMessage(apiErr, t);
      dispatch(showNotification({ severity: 'error', message: msg }));
    },
    [dispatch, t],
  );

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
          q: search,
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
  }, [effectiveBranchId, selection, search, page, rowsPerPage, t]);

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
          : branches[0]
            ? { branchId: branches[0].id }
            : null;
    if (!query) {
      dispatch(showNotification({ severity: 'warning', message: 'Select a branch or loan first.' }));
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
        dispatch(showNotification({ severity: 'success', message: `Assigned ${res.processed} loan(s).` }));
      } else if (dialogMode === 'move') {
        const res = await agentAllocationApi.move({
          loanIds: selectedLoanIds,
          toAgentUserId: payload.agentUserId,
          kind: payload.kind,
          plannedEndDate: payload.plannedEndDate,
          reason: payload.reason || undefined,
        });
        dispatch(showNotification({ severity: 'success', message: `Moved ${res.processed} loan(s).` }));
      } else if (dialogMode === 'moveAll' && typeof selection === 'number') {
        const res = await agentAllocationApi.move({
          fromAgentUserId: selection,
          toAgentUserId: payload.agentUserId,
          kind: payload.kind,
          plannedEndDate: payload.plannedEndDate,
          reason: payload.reason || undefined,
        });
        dispatch(showNotification({ severity: 'success', message: `Moved ${res.processed} loan(s).` }));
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
      dispatch(showNotification({ severity: 'success', message: `Removed ${res.processed} loan(s) to pool.` }));
      setConfirmRemoveOpen(false);
      await loadData();
    } catch (err) {
      notifyApiError(err);
    } finally {
      setSubmitting(false);
    }
  }

  async function handleEndCover(loan: AssignmentLoanRow) {
    try {
      await agentAllocationApi.endCover(loan.loanId);
      dispatch(showNotification({ severity: 'success', message: `Ended cover on ${loan.loanNumber}.` }));
      await loadData();
    } catch (err) {
      notifyApiError(err);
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

  return (
    <Stack spacing={2.5}>
      <Stack>
        <Typography variant="h5" fontWeight={600}>
          Agent allocation
        </Typography>
        <Typography variant="body2" color="text.secondary">
          Assign business loans to field agents, manage temporary leave covers, and inspect assignment history.
        </Typography>
      </Stack>

      <Card>
        <CardContent>
          <Stack direction={{ xs: 'column', sm: 'row' }} spacing={1.5} alignItems={{ sm: 'center' }}>
            <FormControl size="small" sx={{ minWidth: 200 }}>
              <InputLabel id="branch-filter-label">Branch</InputLabel>
              <Select
                labelId="branch-filter-label"
                label="Branch"
                value={branchId}
                onChange={(e) => {
                  setBranchId(e.target.value === '' ? '' : Number(e.target.value));
                  setPage(0);
                }}
              >
                <MenuItem value="">All branches</MenuItem>
                {branches.map((b) => (
                  <MenuItem key={b.id} value={b.id}>
                    {b.name}
                  </MenuItem>
                ))}
              </Select>
            </FormControl>

            <TextField
              size="small"
              label="Search loan number"
              value={search}
              onChange={(e) => {
                setSearch(e.target.value);
                setPage(0);
              }}
              sx={{ minWidth: 240 }}
            />

            <Button variant="outlined" size="small" onClick={() => void loadData()} disabled={loading}>
              Refresh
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
                <ListItemText primary={`Unassigned (${poolCount})`} secondary="Pool" />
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
                            <Chip size="small" color="warning" label={`${agent.temporaryCount} temp`} />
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
                {selection === 'POOL' ? 'Unassigned pool' : selectedAgent?.name ?? 'Agent loans'}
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
                      Assign to agent
                    </Button>
                  ) : (
                    <>
                      <Button
                        variant="contained"
                        size="small"
                        disabled={selectedLoanIds.length === 0}
                        onClick={() => void openAssignDialog('move')}
                      >
                        Move selected
                      </Button>
                      <Button
                        variant="outlined"
                        size="small"
                        disabled={totalLoans === 0}
                        onClick={() => void openAssignDialog('moveAll')}
                      >
                        Move all
                      </Button>
                      <Button
                        variant="outlined"
                        color="error"
                        size="small"
                        disabled={selectedLoanIds.length === 0}
                        onClick={() => setConfirmRemoveOpen(true)}
                      >
                        Remove to pool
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
                    <TableCell>Loan #</TableCell>
                    <TableCell>Borrower</TableCell>
                    <TableCell>Branch</TableCell>
                    <TableCell align="right">Instalment</TableCell>
                    <TableCell align="right">Outstanding</TableCell>
                    <TableCell>Assignment</TableCell>
                    <TableCell>From</TableCell>
                    <TableCell align="right">Actions</TableCell>
                  </TableRow>
                </TableHead>
                <TableBody>
                  {loans.length === 0 ? (
                    <TableRow>
                      <TableCell colSpan={9}>
                        <Typography variant="body2" color="text.secondary" sx={{ py: 2, textAlign: 'center' }}>
                          {loading ? 'Loading loans...' : 'No loans found.'}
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
                                label={`Temporary until ${formatDate(loan.plannedEndDate)}${
                                  loan.revertToAgentName ? ` → reverts to ${loan.revertToAgentName}` : ''
                                }`}
                              />
                            ) : loan.kind === 'PERMANENT' ? (
                              <Chip size="small" label="Permanent" />
                            ) : (
                              'Unassigned'
                            )}
                          </TableCell>
                          <TableCell>{loan.startDate ? formatDate(loan.startDate) : '—'}</TableCell>
                          <TableCell align="right">
                            <Box sx={{ display: 'inline-flex', gap: 1 }}>
                              <Button size="small" onClick={() => void openHistory(loan)}>
                                History
                              </Button>
                              {loan.kind === 'TEMPORARY' && (
                                <Can action="agent_assignment.manage">
                                  <Button
                                    size="small"
                                    color="warning"
                                    onClick={() => void handleEndCover(loan)}
                                  >
                                    End cover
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
        countLabel={
          dialogMode === 'moveAll'
            ? `${totalLoans} loan(s)`
            : `${selectedLoanIds.length} loan(s)`
        }
        agents={eligibleAgents}
        excludeAgentId={typeof selection === 'number' ? selection : null}
        submitting={submitting}
        onClose={() => setDialogMode(null)}
        onSubmit={(payload) => void handleDialogSubmit(payload)}
      />

      <Dialog open={confirmRemoveOpen} onClose={() => setConfirmRemoveOpen(false)}>
        <DialogTitle>Remove to pool</DialogTitle>
        <DialogContent>
          <Typography variant="body2">
            Return {selectedLoanIds.length} selected loan(s) to the unassigned pool?
          </Typography>
        </DialogContent>
        <DialogActions>
          <Button onClick={() => setConfirmRemoveOpen(false)} disabled={submitting}>
            Cancel
          </Button>
          <Button
            variant="contained"
            color="error"
            disabled={submitting}
            onClick={() => void handleRemoveConfirm()}
          >
            Confirm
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
