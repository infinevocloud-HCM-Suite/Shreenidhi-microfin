import { useCallback, useEffect, useState } from 'react';
import {
  Alert,
  Box,
  Button,
  Chip,
  Dialog,
  DialogActions,
  DialogContent,
  DialogTitle,
  MenuItem,
  Paper,
  Stack,
  Tab,
  Table,
  TableBody,
  TableCell,
  TableContainer,
  TableHead,
  TableRow,
  Tabs,
  TextField,
  Typography,
} from '@mui/material';
import { useTranslation } from 'react-i18next';
import { Link as RouterLink, useNavigate, useParams } from 'react-router';
import { toApiError } from '../../../shared/api/client';
import { resolveErrorMessage } from '../../../shared/api/errorMessage';
import { useNotify } from '../../../shared/feedback/useNotify';
import { Can } from '../../core/auth/Can';
import { membersApi, type MemberListRow } from '../members/membersApi';
import { CentreDialog } from './CentreDialog';
import {
  centresApi,
  type CentreDetailResponse,
  type CentreStatus,
  type SizeRequestStatus,
  type StaffRef,
} from './centresApi';

const STATUS_CHIP: Record<CentreStatus, 'success' | 'default' | 'error'> = {
  ACTIVE: 'success',
  INACTIVE: 'default',
  CLOSED: 'error',
};

const REQ_CHIP: Record<SizeRequestStatus, 'warning' | 'success' | 'error'> = {
  PENDING: 'warning',
  APPROVED: 'success',
  REJECTED: 'error',
};

export function CentreDetailPage() {
  const { t } = useTranslation(['centres', 'centreCollection', 'common', 'errors']);
  const { id } = useParams();
  const centreId = Number(id);
  const navigate = useNavigate();
  const notify = useNotify();

  const [centre, setCentre] = useState<CentreDetailResponse | null>(null);
  const [loadError, setLoadError] = useState<string | null>(null);
  const [tab, setTab] = useState<'members' | 'agents' | 'requests'>('members');
  const [editOpen, setEditOpen] = useState(false);

  const [agentDialogOpen, setAgentDialogOpen] = useState(false);
  const [eligibleAgents, setEligibleAgents] = useState<StaffRef[]>([]);
  const [newAgentId, setNewAgentId] = useState<number | ''>('');
  const [agentReason, setAgentReason] = useState('');

  const [addMemberOpen, setAddMemberOpen] = useState(false);
  const [memberSearch, setMemberSearch] = useState('');
  const [memberMatches, setMemberMatches] = useState<MemberListRow[]>([]);
  const [selectedMemberId, setSelectedMemberId] = useState<number | ''>('');

  const [removeMemberId, setRemoveMemberId] = useState<number | null>(null);
  const [removeReason, setRemoveReason] = useState('');

  const [sizeReqOpen, setSizeReqOpen] = useState(false);
  const [requestedSize, setRequestedSize] = useState('');
  const [sizeReason, setSizeReason] = useState('');

  const [rejectReqId, setRejectReqId] = useState<number | null>(null);
  const [rejectRemarks, setRejectRemarks] = useState('');

  const load = useCallback(async () => {
    if (!centreId) return;
    setLoadError(null);
    try {
      const data = await centresApi.get(centreId);
      setCentre(data);
    } catch (err) {
      const msg = resolveErrorMessage(toApiError(err), t);
      setLoadError(msg);
      notify.error(msg);
    }
  }, [centreId, notify, t]);

  useEffect(() => {
    void load();
  }, [load]);

  const openAgentDialog = async () => {
    if (!centre) return;
    setAgentDialogOpen(true);
    setNewAgentId('');
    setAgentReason('');
    try {
      const list = await centresApi.eligibleAgents(centre.branchId);
      setEligibleAgents(list);
    } catch {
      setEligibleAgents([]);
    }
  };

  const searchMembers = async (q: string) => {
    if (!centre) return;
    setMemberSearch(q);
    try {
      const res = await membersApi.list({
        q: q.trim() || undefined,
        branchId: centre.branchId,
        status: ['ACTIVE'],
        page: 0,
        size: 20,
      });
      setMemberMatches(res.content);
    } catch {
      setMemberMatches([]);
    }
  };

  if (loadError) {
    return (
      <Box sx={{ p: 3 }}>
        <Alert severity="error" sx={{ mb: 2 }}>
          {loadError}
        </Alert>
        <Stack direction="row" spacing={1}>
          <Button variant="outlined" onClick={() => navigate('/app/group/centres')}>
            {t('centres:back')}
          </Button>
          <Button variant="contained" onClick={() => void load()}>
            {t('centres:actions.retry')}
          </Button>
        </Stack>
      </Box>
    );
  }

  if (!centre) {
    return (
      <Box sx={{ p: 3 }}>
        <Typography>{t('centres:loading')}</Typography>
      </Box>
    );
  }

  return (
    <Box sx={{ p: { xs: 2, md: 3 } }}>
      <Button onClick={() => navigate('/app/group/centres')} sx={{ mb: 1 }}>
        {t('centres:back')}
      </Button>

      <Paper sx={{ p: 2, mb: 2 }}>
        <Stack direction={{ xs: 'column', md: 'row' }} justifyContent="space-between" spacing={2}>
          <Box>
            <Stack direction="row" spacing={1} alignItems="center">
              <Typography variant="h5">
                {`${centre.centreNumber} — ${centre.name}`}
              </Typography>
              <Chip size="small" label={centre.status} color={STATUS_CHIP[centre.status]} />
            </Stack>
            <Typography variant="body2" color="text.secondary" sx={{ mt: 0.5 }}>
              {t('centres:labels.branchMeetingSummary', {
                branch: centre.branchName,
                day: centre.meetingDay,
                time: centre.meetingTime ? ` (${centre.meetingTime.slice(0, 5)})` : '',
                place: centre.meetingPlace ? ` (${centre.meetingPlace})` : '',
              })}
            </Typography>
            <Typography variant="body2" sx={{ mt: 0.5 }}>
              {t('centres:labels.agentCapacitySummary', {
                agent: centre.currentAgentName ?? '—',
                active: centre.activeMemberCount,
                max: centre.maxMembers,
                min: centre.minMembers,
              })}
            </Typography>
          </Box>

          <Stack direction="row" spacing={1} flexWrap="wrap" alignItems="flex-start">
            {centre.status !== 'CLOSED' && (
              <Can action="collection.centre_sheet.view">
                <Button
                  variant="contained"
                  color="secondary"
                  component={RouterLink}
                  to={`/app/collection/centre-sheet?centreId=${centre.id}`}
                  data-testid="centre-detail-collect-sheet-btn"
                >
                  {t('centreCollection:actions.collectSheet')}
                </Button>
              </Can>
            )}
            {centre.status !== 'CLOSED' && (
              <Can action="centre.edit">
                <Button variant="outlined" onClick={() => setEditOpen(true)}>
                  {t('centres:actions.edit')}
                </Button>
                <Button variant="outlined" onClick={openAgentDialog}>
                  {t('centres:actions.changeAgent')}
                </Button>
                <Button
                  variant="outlined"
                  onClick={async () => {
                    const next: CentreStatus = centre.status === 'ACTIVE' ? 'INACTIVE' : 'ACTIVE';
                    try {
                      const updated = await centresApi.changeStatus(centre.id, next);
                      setCentre(updated);
                      notify.success(t('centres:messages.statusChanged', { status: next }));
                    } catch (err) {
                      notify.error(resolveErrorMessage(toApiError(err), t));
                    }
                  }}
                >
                  {centre.status === 'ACTIVE'
                    ? t('centres:actions.deactivate')
                    : t('centres:actions.activate')}
                </Button>
                <Button
                  variant="outlined"
                  color="error"
                  onClick={async () => {
                    try {
                      const updated = await centresApi.changeStatus(centre.id, 'CLOSED');
                      setCentre(updated);
                      notify.success(t('centres:messages.closed'));
                    } catch (err) {
                      notify.error(resolveErrorMessage(toApiError(err), t));
                    }
                  }}
                >
                  {t('centres:actions.close')}
                </Button>
              </Can>
            )}
            {centre.status === 'ACTIVE' && (
              <Can action="centre.size.request">
                <Button
                  variant="contained"
                  onClick={() => {
                    setRequestedSize(String(centre.maxMembers + 5));
                    setSizeReason('');
                    setSizeReqOpen(true);
                  }}
                >
                  {t('centres:actions.requestSizeIncrease')}
                </Button>
              </Can>
            )}
          </Stack>
        </Stack>
      </Paper>

      <Tabs value={tab} onChange={(_, v) => setTab(v)} sx={{ mb: 2 }}>
        <Tab label={t('centres:tabs.members', { count: centre.activeMemberCount })} value="members" />
        <Tab label={t('centres:tabs.agentHistory', { count: centre.agentHistory.length })} value="agents" />
        <Tab label={t('centres:tabs.sizeRequests', { count: centre.sizeRequests.length })} value="requests" />
      </Tabs>

      {tab === 'members' && (
        <Paper>
          {centre.status === 'ACTIVE' && (
            <Box sx={{ p: 2, display: 'flex', justifyContent: 'flex-end' }}>
              <Can action="centre.members.manage">
                <Button
                  variant="contained"
                  onClick={() => {
                    setSelectedMemberId('');
                    setAddMemberOpen(true);
                    void searchMembers('');
                  }}
                >
                  {t('centres:actions.addMember')}
                </Button>
              </Can>
            </Box>
          )}
          <TableContainer>
            <Table size="small">
              <TableHead>
                <TableRow>
                  <TableCell>{t('centres:fields.memberNumber')}</TableCell>
                  <TableCell>{t('centres:fields.name')}</TableCell>
                  <TableCell>{t('centres:fields.phone')}</TableCell>
                  <TableCell>{t('centres:fields.joinedOn')}</TableCell>
                  <TableCell>{t('centres:fields.role')}</TableCell>
                  <TableCell align="right">{t('centres:fields.actions')}</TableCell>
                </TableRow>
              </TableHead>
              <TableBody>
                {centre.members.map((m) => (
                  <TableRow key={m.centreMemberId}>
                    <TableCell>{m.memberNumber}</TableCell>
                    <TableCell>{m.fullName}</TableCell>
                    <TableCell>{m.phone ?? '—'}</TableCell>
                    <TableCell>{m.joinedOn}</TableCell>
                    <TableCell>
                      {m.leader ? (
                        <Chip size="small" color="primary" label={t('centres:labels.leader')} />
                      ) : (
                        t('centres:labels.member')
                      )}
                    </TableCell>
                    <TableCell align="right">
                      <Can action="centre.members.manage">
                        <Stack direction="row" spacing={1} justifyContent="flex-end">
                          <Button
                            size="small"
                            onClick={async () => {
                              try {
                                const updated = await centresApi.setLeader(
                                  centre.id,
                                  m.leader ? null : m.memberId,
                                );
                                setCentre(updated);
                                notify.success(
                                  m.leader
                                    ? t('centres:messages.leaderCleared')
                                    : t('centres:messages.leaderUpdated'),
                                );
                              } catch (err) {
                                notify.error(resolveErrorMessage(toApiError(err), t));
                              }
                            }}
                          >
                            {m.leader ? t('centres:actions.clearLeader') : t('centres:actions.setLeader')}
                          </Button>
                          <Button
                            size="small"
                            color="error"
                            onClick={() => {
                              setRemoveMemberId(m.memberId);
                              setRemoveReason('');
                            }}
                          >
                            {t('centres:actions.remove')}
                          </Button>
                        </Stack>
                      </Can>
                    </TableCell>
                  </TableRow>
                ))}
                {centre.members.length === 0 && (
                  <TableRow>
                    <TableCell colSpan={6} align="center">
                      {t('centres:labels.noMembers')}
                    </TableCell>
                  </TableRow>
                )}
              </TableBody>
            </Table>
          </TableContainer>
        </Paper>
      )}

      {tab === 'agents' && (
        <TableContainer component={Paper}>
          <Table size="small">
            <TableHead>
              <TableRow>
                <TableCell>{t('centres:fields.agent')}</TableCell>
                <TableCell>{t('centres:fields.startDate')}</TableCell>
                <TableCell>{t('centres:fields.endDate')}</TableCell>
                <TableCell>{t('centres:fields.reason')}</TableCell>
              </TableRow>
            </TableHead>
            <TableBody>
              {centre.agentHistory.map((a) => (
                <TableRow key={a.id}>
                  <TableCell>{a.agentName}</TableCell>
                  <TableCell>{a.startDate}</TableCell>
                  <TableCell>
                    {a.endDate ?? <Chip size="small" color="success" label={t('centres:labels.current')} />}
                  </TableCell>
                  <TableCell>{a.reason ?? '—'}</TableCell>
                </TableRow>
              ))}
            </TableBody>
          </Table>
        </TableContainer>
      )}

      {tab === 'requests' && (
        <TableContainer component={Paper}>
          <Table size="small">
            <TableHead>
              <TableRow>
                <TableCell>{t('centres:fields.size')}</TableCell>
                <TableCell>{t('centres:fields.requestedBy')}</TableCell>
                <TableCell>{t('centres:fields.reason')}</TableCell>
                <TableCell>{t('centres:fields.status')}</TableCell>
                <TableCell>{t('centres:fields.remarks')}</TableCell>
                <TableCell align="right">{t('centres:fields.actions')}</TableCell>
              </TableRow>
            </TableHead>
            <TableBody>
              {centre.sizeRequests.map((r) => (
                <TableRow key={r.id}>
                  <TableCell>{`${r.currentSize} → ${r.requestedSize}`}</TableCell>
                  <TableCell>{r.requestedByName}</TableCell>
                  <TableCell>{r.reason ?? '—'}</TableCell>
                  <TableCell>
                    <Chip size="small" label={r.status} color={REQ_CHIP[r.status]} />
                  </TableCell>
                  <TableCell>{r.decisionRemarks ?? '—'}</TableCell>
                  <TableCell align="right">
                    {r.status === 'PENDING' && (
                      <Can action="centre.size.approve">
                        <Stack direction="row" spacing={1} justifyContent="flex-end">
                          <Button
                            size="small"
                            onClick={async () => {
                              try {
                                await centresApi.approveSizeRequest(r.id);
                                notify.success(t('centres:messages.sizeApproved'));
                                void load();
                              } catch (err) {
                                notify.error(resolveErrorMessage(toApiError(err), t));
                              }
                            }}
                          >
                            {t('centres:actions.approve')}
                          </Button>
                          <Button
                            size="small"
                            color="error"
                            onClick={() => {
                              setRejectReqId(r.id);
                              setRejectRemarks('');
                            }}
                          >
                            {t('centres:actions.reject')}
                          </Button>
                        </Stack>
                      </Can>
                    )}
                  </TableCell>
                </TableRow>
              ))}
              {centre.sizeRequests.length === 0 && (
                <TableRow>
                  <TableCell colSpan={6} align="center">
                    {t('centres:labels.noRequests')}
                  </TableCell>
                </TableRow>
              )}
            </TableBody>
          </Table>
        </TableContainer>
      )}

      <CentreDialog
        open={editOpen}
        centre={centre}
        onClose={() => setEditOpen(false)}
        onSaved={(saved) => {
          setEditOpen(false);
          setCentre(saved);
        }}
      />

      <Dialog open={agentDialogOpen} onClose={() => setAgentDialogOpen(false)} maxWidth="xs" fullWidth>
        <DialogTitle>{t('centres:dialogs.changeAgentTitle')}</DialogTitle>
        <DialogContent>
          <Stack spacing={2} sx={{ mt: 1 }}>
            <TextField
              select
              label={t('centres:fields.newAgent')}
              value={newAgentId}
              onChange={(e) => setNewAgentId(Number(e.target.value))}
              fullWidth
            >
              {eligibleAgents.map((a) => (
                <MenuItem key={a.id} value={a.id}>
                  {a.displayName}
                </MenuItem>
              ))}
            </TextField>
            <TextField
              label={t('centres:fields.reason')}
              value={agentReason}
              onChange={(e) => setAgentReason(e.target.value)}
              multiline
              rows={2}
              fullWidth
            />
          </Stack>
        </DialogContent>
        <DialogActions>
          <Button onClick={() => setAgentDialogOpen(false)}>{t('centres:actions.cancel')}</Button>
          <Button
            variant="contained"
            disabled={!newAgentId || agentReason.trim().length < 5}
            onClick={async () => {
              try {
                const updated = await centresApi.changeAgent(centre.id, Number(newAgentId), agentReason.trim());
                setCentre(updated);
                setAgentDialogOpen(false);
                notify.success(t('centres:messages.agentUpdated'));
              } catch (err) {
                notify.error(resolveErrorMessage(toApiError(err), t));
              }
            }}
          >
            {t('centres:actions.save')}
          </Button>
        </DialogActions>
      </Dialog>

      <Dialog open={addMemberOpen} onClose={() => setAddMemberOpen(false)} maxWidth="xs" fullWidth>
        <DialogTitle>{t('centres:dialogs.addMemberTitle')}</DialogTitle>
        <DialogContent>
          <Stack spacing={2} sx={{ mt: 1 }}>
            <TextField
              label={t('centres:fields.searchMember')}
              value={memberSearch}
              onChange={(e) => void searchMembers(e.target.value)}
              fullWidth
            />
            <TextField
              select
              label={t('centres:fields.selectMember')}
              value={selectedMemberId}
              onChange={(e) => setSelectedMemberId(Number(e.target.value))}
              fullWidth
            >
              {memberMatches.map((m) => (
                <MenuItem key={m.id} value={m.id}>
                  {`${m.memberNumber} — ${m.name}`}
                </MenuItem>
              ))}
            </TextField>
          </Stack>
        </DialogContent>
        <DialogActions>
          <Button onClick={() => setAddMemberOpen(false)}>{t('centres:actions.cancel')}</Button>
          <Button
            variant="contained"
            disabled={!selectedMemberId}
            onClick={async () => {
              try {
                const updated = await centresApi.addMember(centre.id, Number(selectedMemberId));
                setCentre(updated);
                setAddMemberOpen(false);
                notify.success(t('centres:messages.memberAdded'));
              } catch (err) {
                notify.error(resolveErrorMessage(toApiError(err), t));
              }
            }}
          >
            {t('centres:actions.add')}
          </Button>
        </DialogActions>
      </Dialog>

      <Dialog open={removeMemberId !== null} onClose={() => setRemoveMemberId(null)} maxWidth="xs" fullWidth>
        <DialogTitle>{t('centres:dialogs.removeMemberTitle')}</DialogTitle>
        <DialogContent>
          <TextField
            label={t('centres:fields.reason')}
            value={removeReason}
            onChange={(e) => setRemoveReason(e.target.value)}
            multiline
            rows={2}
            fullWidth
            sx={{ mt: 1 }}
          />
        </DialogContent>
        <DialogActions>
          <Button onClick={() => setRemoveMemberId(null)}>{t('centres:actions.cancel')}</Button>
          <Button
            color="error"
            variant="contained"
            disabled={removeReason.trim().length < 5}
            onClick={async () => {
              if (removeMemberId === null) return;
              try {
                const updated = await centresApi.removeMember(
                  centre.id,
                  removeMemberId,
                  removeReason.trim(),
                );
                setCentre(updated);
                setRemoveMemberId(null);
                notify.success(t('centres:messages.memberRemoved'));
              } catch (err) {
                notify.error(resolveErrorMessage(toApiError(err), t));
              }
            }}
          >
            {t('centres:actions.remove')}
          </Button>
        </DialogActions>
      </Dialog>

      <Dialog open={sizeReqOpen} onClose={() => setSizeReqOpen(false)} maxWidth="xs" fullWidth>
        <DialogTitle>{t('centres:dialogs.requestSizeTitle')}</DialogTitle>
        <DialogContent>
          <Stack spacing={2} sx={{ mt: 1 }}>
            <TextField
              label={t('centres:fields.requestedMaxMembers')}
              type="number"
              value={requestedSize}
              onChange={(e) => setRequestedSize(e.target.value)}
              fullWidth
            />
            <TextField
              label={t('centres:fields.reason')}
              value={sizeReason}
              onChange={(e) => setSizeReason(e.target.value)}
              multiline
              rows={2}
              fullWidth
            />
          </Stack>
        </DialogContent>
        <DialogActions>
          <Button onClick={() => setSizeReqOpen(false)}>{t('centres:actions.cancel')}</Button>
          <Button
            variant="contained"
            disabled={Number(requestedSize) <= centre.maxMembers || sizeReason.trim().length < 5}
            onClick={async () => {
              try {
                await centresApi.requestSizeIncrease(centre.id, Number(requestedSize), sizeReason.trim());
                setSizeReqOpen(false);
                notify.success(t('centres:messages.sizeSubmitted'));
                void load();
              } catch (err) {
                notify.error(resolveErrorMessage(toApiError(err), t));
              }
            }}
          >
            {t('centres:actions.submit')}
          </Button>
        </DialogActions>
      </Dialog>

      <Dialog open={rejectReqId !== null} onClose={() => setRejectReqId(null)} maxWidth="xs" fullWidth>
        <DialogTitle>{t('centres:dialogs.rejectSizeTitle')}</DialogTitle>
        <DialogContent>
          <TextField
            label={t('centres:fields.rejectionRemarks')}
            value={rejectRemarks}
            onChange={(e) => setRejectRemarks(e.target.value)}
            multiline
            rows={2}
            fullWidth
            sx={{ mt: 1 }}
          />
        </DialogContent>
        <DialogActions>
          <Button onClick={() => setRejectReqId(null)}>{t('centres:actions.cancel')}</Button>
          <Button
            color="error"
            variant="contained"
            disabled={rejectRemarks.trim().length < 5}
            onClick={async () => {
              if (rejectReqId === null) return;
              try {
                await centresApi.rejectSizeRequest(rejectReqId, rejectRemarks.trim());
                setRejectReqId(null);
                notify.success(t('centres:messages.sizeRejected'));
                void load();
              } catch (err) {
                notify.error(resolveErrorMessage(toApiError(err), t));
              }
            }}
          >
            {t('centres:actions.reject')}
          </Button>
        </DialogActions>
      </Dialog>
    </Box>
  );
}
