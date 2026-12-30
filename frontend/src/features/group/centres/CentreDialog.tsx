import { useEffect, useState } from 'react';
import {
  Button,
  Dialog,
  DialogActions,
  DialogContent,
  DialogTitle,
  MenuItem,
  Stack,
  TextField,
} from '@mui/material';
import { useTranslation } from 'react-i18next';
import { toApiError } from '../../../shared/api/client';
import { resolveErrorMessage } from '../../../shared/api/errorMessage';
import { useNotify } from '../../../shared/feedback/useNotify';
import { useMyBranches } from '../../../shared/filters/useMyBranches';
import {
  centresApi,
  type CentreDetailResponse,
  type MeetingDay,
  type StaffRef,
} from './centresApi';

const MEETING_DAYS: MeetingDay[] = ['MON', 'TUE', 'WED', 'THU', 'FRI', 'SAT', 'SUN', 'DAILY'];

interface Props {
  open: boolean;
  centre?: CentreDetailResponse | null;
  onClose: () => void;
  onSaved: (saved: CentreDetailResponse) => void;
}

export function CentreDialog({ open, centre, onClose, onSaved }: Props) {
  const { t } = useTranslation(['centres', 'common', 'errors']);
  const notify = useNotify();
  const isEdit = Boolean(centre);

  const [branchId, setBranchId] = useState<number | null>(null);
  const [name, setName] = useState('');
  const [meetingDay, setMeetingDay] = useState<MeetingDay>('MON');
  const [meetingTime, setMeetingTime] = useState('');
  const [meetingPlace, setMeetingPlace] = useState('');
  const [agentUserId, setAgentUserId] = useState<number | ''>('');
  const [minMembers, setMinMembers] = useState('1');
  const [maxMembers, setMaxMembers] = useState('10');
  const [agents, setAgents] = useState<StaffRef[]>([]);
  const [saving, setSaving] = useState(false);
  const { branches } = useMyBranches('centre.create', open && !isEdit);

  useEffect(() => {
    if (!open) return;
    if (centre) {
      setBranchId(centre.branchId);
      setName(centre.name);
      setMeetingDay(centre.meetingDay);
      setMeetingTime(centre.meetingTime ? centre.meetingTime.slice(0, 5) : '');
      setMeetingPlace(centre.meetingPlace ?? '');
      setMinMembers(String(centre.minMembers));
      setMaxMembers(String(centre.maxMembers));
      setAgentUserId(centre.currentAgentUserId ?? '');
    } else {
      setBranchId(null);
      setName('');
      setMeetingDay('MON');
      setMeetingTime('');
      setMeetingPlace('');
      setMinMembers('1');
      setMaxMembers('10');
      setAgentUserId('');
      setAgents([]);
    }
  }, [open, centre]);

  useEffect(() => {
    if (!open || isEdit || !branchId) {
      return;
    }
    let active = true;
    centresApi
      .eligibleAgents(branchId)
      .then((list) => {
        if (active) setAgents(list);
      })
      .catch(() => {
        if (active) setAgents([]);
      });
    return () => {
      active = false;
    };
  }, [open, isEdit, branchId]);

  const handleSubmit = async () => {
    setSaving(true);
    try {
      let saved: CentreDetailResponse;
      if (centre) {
        saved = await centresApi.update(centre.id, {
          name: name.trim(),
          meetingDay,
          meetingTime: meetingTime ? `${meetingTime}:00` : null,
          meetingPlace: meetingPlace.trim() || null,
          minMembers: Number(minMembers) || 1,
          version: centre.version,
        });
        notify.success(t('centres:messages.updated'));
      } else {
        if (!branchId || !agentUserId) {
          notify.error(t('centres:messages.branchAgentRequired'));
          setSaving(false);
          return;
        }
        saved = await centresApi.create({
          branchId,
          name: name.trim(),
          meetingDay,
          meetingTime: meetingTime ? `${meetingTime}:00` : null,
          meetingPlace: meetingPlace.trim() || null,
          agentUserId: Number(agentUserId),
          minMembers: Number(minMembers) || 1,
          maxMembers: Number(maxMembers) || 10,
        });
        notify.success(t('centres:messages.created'));
      }
      onSaved(saved);
    } catch (err) {
      notify.error(resolveErrorMessage(toApiError(err), t));
    } finally {
      setSaving(false);
    }
  };

  return (
    <Dialog open={open} onClose={onClose} maxWidth="sm" fullWidth>
      <DialogTitle>{isEdit ? t('centres:editCentre') : t('centres:newCentre')}</DialogTitle>
      <DialogContent>
        <Stack spacing={2} sx={{ mt: 1 }}>
          {!isEdit && (
            <TextField
              select
              label={t('centres:fields.branch')}
              value={branchId ?? ''}
              onChange={(e) => {
                setBranchId(Number(e.target.value));
                setAgentUserId('');
              }}
              required
              fullWidth
            >
              {branches.map((b) => (
                <MenuItem key={b.id} value={b.id}>
                  {b.name}
                </MenuItem>
              ))}
            </TextField>
          )}
          <TextField
            label={t('centres:fields.centreName')}
            value={name}
            onChange={(e) => setName(e.target.value)}
            required
            fullWidth
          />
          <Stack direction={{ xs: 'column', sm: 'row' }} spacing={2}>
            <TextField
              select
              label={t('centres:fields.meetingDay')}
              value={meetingDay}
              onChange={(e) => setMeetingDay(e.target.value as MeetingDay)}
              fullWidth
            >
              {MEETING_DAYS.map((d) => (
                <MenuItem key={d} value={d}>
                  {t(`centres:days.${d}`)}
                </MenuItem>
              ))}
            </TextField>
            <TextField
              label={t('centres:fields.meetingTime')}
              type="time"
              value={meetingTime}
              onChange={(e) => setMeetingTime(e.target.value)}
              slotProps={{ inputLabel: { shrink: true } }}
              fullWidth
            />
          </Stack>
          <TextField
            label={t('centres:fields.meetingPlace')}
            value={meetingPlace}
            onChange={(e) => setMeetingPlace(e.target.value)}
            fullWidth
          />
          {!isEdit && (
            <TextField
              select
              label={t('centres:fields.collectionAgent')}
              value={agentUserId}
              onChange={(e) => setAgentUserId(Number(e.target.value))}
              required
              disabled={!branchId}
              fullWidth
            >
              {agents.map((a) => (
                <MenuItem key={a.id} value={a.id}>
                  {a.displayName}
                </MenuItem>
              ))}
            </TextField>
          )}
          <Stack direction="row" spacing={2}>
            <TextField
              label={t('centres:fields.minMembers')}
              type="number"
              value={minMembers}
              onChange={(e) => setMinMembers(e.target.value)}
              fullWidth
            />
            {!isEdit && (
              <TextField
                label={t('centres:fields.maxMembers')}
                type="number"
                value={maxMembers}
                onChange={(e) => setMaxMembers(e.target.value)}
                fullWidth
              />
            )}
          </Stack>
        </Stack>
      </DialogContent>
      <DialogActions>
        <Button onClick={onClose} disabled={saving}>
          {t('centres:actions.cancel')}
        </Button>
        <Button
          variant="contained"
          onClick={handleSubmit}
          disabled={saving || !name.trim()}
        >
          {isEdit ? t('centres:actions.save') : t('centres:actions.create')}
        </Button>
      </DialogActions>
    </Dialog>
  );
}
