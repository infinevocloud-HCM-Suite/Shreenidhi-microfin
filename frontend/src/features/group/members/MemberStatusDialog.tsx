import { useState } from 'react';
import {
  Button,
  Dialog,
  DialogActions,
  DialogContent,
  DialogTitle,
  FormControl,
  InputLabel,
  MenuItem,
  Select,
  Stack,
  TextField,
} from '@mui/material';
import { useTranslation } from 'react-i18next';
import { toApiError } from '../../../shared/api/client';
import { resolveErrorMessage } from '../../../shared/api/errorMessage';
import { useNotify } from '../../../shared/feedback/useNotify';
import { membersApi, type MemberResponse, type MemberStatus } from './membersApi';

interface Props {
  open: boolean;
  member: MemberResponse;
  onClose: () => void;
  onSaved: (updated: MemberResponse) => void;
}

export function MemberStatusDialog({ open, member, onClose, onSaved }: Props) {
  const { t } = useTranslation(['members', 'errors']);
  const notify = useNotify();

  const [status, setStatus] = useState<MemberStatus>(member.status);
  const [reason, setReason] = useState('');
  const [error, setError] = useState('');
  const [saving, setSaving] = useState(false);

  const handleSave = async () => {
    if (status === member.status) {
      setError(t('members:errors.STATUS_UNCHANGED'));
      return;
    }
    if (reason.trim().length < 5 || reason.trim().length > 200) {
      setError(t('members:errors.REASON_REQUIRED'));
      return;
    }
    setError('');
    setSaving(true);
    try {
      const saved = await membersApi.changeStatus(member.id, {
        version: member.version,
        status,
        reason: reason.trim(),
      });
      notify.success(t('members:messages.statusUpdated'));
      onSaved(saved);
    } catch (err) {
      notify.error(resolveErrorMessage(toApiError(err), t));
    } finally {
      setSaving(false);
    }
  };

  return (
    <Dialog open={open} onClose={onClose} maxWidth="xs" fullWidth>
      <DialogTitle>{t('members:actions.changeStatus')}</DialogTitle>
      <DialogContent>
        <Stack spacing={2} mt={1}>
          <FormControl fullWidth size="small">
            <InputLabel>{t('members:fields.status')}</InputLabel>
            <Select
              label={t('members:fields.status')}
              value={status}
              onChange={(e) => setStatus(e.target.value as MemberStatus)}
            >
              <MenuItem value="ACTIVE">{t('members:status.ACTIVE')}</MenuItem>
              <MenuItem value="INACTIVE">{t('members:status.INACTIVE')}</MenuItem>
              <MenuItem value="BLACKLISTED">{t('members:status.BLACKLISTED')}</MenuItem>
            </Select>
          </FormControl>
          <TextField
            fullWidth
            size="small"
            required
            multiline
            minRows={2}
            label={t('members:fields.reason')}
            value={reason}
            onChange={(e) => setReason(e.target.value)}
            error={Boolean(error)}
            helperText={error}
          />
        </Stack>
      </DialogContent>
      <DialogActions>
        <Button onClick={onClose}>{t('members:actions.cancel')}</Button>
        <Button variant="contained" disabled={saving} onClick={() => void handleSave()}>
          {t('members:actions.save')}
        </Button>
      </DialogActions>
    </Dialog>
  );
}

