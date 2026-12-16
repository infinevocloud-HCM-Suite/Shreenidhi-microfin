import { useEffect, useState } from 'react';
import {
  Button,
  Dialog,
  DialogActions,
  DialogContent,
  DialogTitle,
  FormControl,
  FormControlLabel,
  FormHelperText,
  InputLabel,
  MenuItem,
  Radio,
  RadioGroup,
  Select,
  Stack,
  TextField,
  Typography,
} from '@mui/material';
import { useTranslation } from 'react-i18next';
import { dayjs } from '../../../shared/format';
import type { AssignmentKind, EligibleAgent } from './agentAllocationApi';

export interface AssignDialogSubmit {
  agentUserId: number;
  kind: AssignmentKind;
  plannedEndDate: string | null;
  reason: string;
}

interface AssignDialogProps {
  open: boolean;
  mode: 'assign' | 'move' | 'moveAll';
  countLabel: string;
  agents: EligibleAgent[];
  excludeAgentId?: number | null;
  submitting: boolean;
  onClose: () => void;
  onSubmit: (payload: AssignDialogSubmit) => void;
}

function parseDdmmyyyy(value: string): string | null {
  const trimmed = value.trim();
  const match = /^(\d{2})-(\d{2})-(\d{4})$/.exec(trimmed);
  if (!match) return null;
  const [, dd, mm, yyyy] = match;
  const iso = `${yyyy}-${mm}-${dd}`;
  const parsed = dayjs(iso, 'YYYY-MM-DD', true);
  if (!parsed.isValid() || parsed.format('YYYY-MM-DD') !== iso) return null;
  return iso;
}

export function AssignDialog({
  open,
  mode,
  countLabel,
  agents,
  excludeAgentId,
  submitting,
  onClose,
  onSubmit,
}: AssignDialogProps) {
  const { t } = useTranslation(['agentAllocation']);
  const selectable = agents.filter((a) => a.userId !== excludeAgentId);
  const [agentUserId, setAgentUserId] = useState<number | ''>('');
  const [kind, setKind] = useState<AssignmentKind>('PERMANENT');
  const [endDateInput, setEndDateInput] = useState('');
  const [reason, setReason] = useState('');

  useEffect(() => {
    if (open) {
      setAgentUserId('');
      setKind('PERMANENT');
      setEndDateInput('');
      setReason('');
    }
  }, [open]);

  const parsedEndIso = kind === 'TEMPORARY' ? parseDdmmyyyy(endDateInput) : null;
  const todayIso = dayjs().format('YYYY-MM-DD');
  const dateError =
    kind === 'TEMPORARY'
      ? !endDateInput.trim()
        ? t('agentAllocation:dialog.dateRequired')
        : !parsedEndIso
          ? t('agentAllocation:dialog.dateFormat')
          : parsedEndIso < todayIso
            ? t('agentAllocation:dialog.dateFuture')
            : null
      : null;

  const canConfirm = agentUserId !== '' && (kind === 'PERMANENT' || dateError === null) && !submitting;

  const title =
    mode === 'assign'
      ? t('agentAllocation:dialog.assignTitle')
      : mode === 'moveAll'
        ? t('agentAllocation:dialog.moveAllTitle')
        : t('agentAllocation:dialog.moveTitle');

  return (
    <Dialog open={open} onClose={onClose} fullWidth maxWidth="sm">
      <DialogTitle>{title}</DialogTitle>
      <DialogContent>
        <Stack spacing={2} sx={{ mt: 1 }}>
          <Typography variant="body2" color="text.secondary">
            {countLabel}
          </Typography>

          <FormControl fullWidth size="small">
            <InputLabel id="assign-agent-label">{t('agentAllocation:dialog.agent')}</InputLabel>
            <Select
              labelId="assign-agent-label"
              label={t('agentAllocation:dialog.agent')}
              value={agentUserId}
              onChange={(e) => {
                const val = e.target.value;
                setAgentUserId(String(val) === '' ? '' : Number(val));
              }}
            >
              {selectable.map((agent) => (
                <MenuItem key={agent.userId} value={agent.userId}>
                  {t('agentAllocation:dialog.agentOption', { name: agent.name, count: agent.heldCount })}
                </MenuItem>
              ))}
            </Select>
          </FormControl>

          <FormControl>
            <RadioGroup
              row
              value={kind}
              onChange={(e) => setKind(e.target.value as AssignmentKind)}
            >
              <FormControlLabel
                value="PERMANENT"
                control={<Radio />}
                label={t('agentAllocation:dialog.permanent')}
              />
              <FormControlLabel
                value="TEMPORARY"
                control={<Radio />}
                label={t('agentAllocation:dialog.temporary')}
              />
            </RadioGroup>
          </FormControl>

          {kind === 'TEMPORARY' && (
            <FormControl error={Boolean(dateError)}>
              <TextField
                size="small"
                label={t('agentAllocation:dialog.endDate')}
                placeholder="DD-MM-YYYY"
                value={endDateInput}
                onChange={(e) => setEndDateInput(e.target.value)}
                error={Boolean(dateError)}
              />
              {dateError && <FormHelperText>{dateError}</FormHelperText>}
            </FormControl>
          )}

          <TextField
            size="small"
            label={t('agentAllocation:dialog.reason')}
            value={reason}
            onChange={(e) => setReason(e.target.value)}
            inputProps={{ maxLength: 200 }}
          />
        </Stack>
      </DialogContent>
      <DialogActions>
        <Button onClick={onClose} disabled={submitting}>
          {t('agentAllocation:dialog.cancel')}
        </Button>
        <Button
          variant="contained"
          disabled={!canConfirm}
          onClick={() => {
            if (agentUserId === '') return;
            onSubmit({
              agentUserId: Number(agentUserId),
              kind,
              plannedEndDate: kind === 'TEMPORARY' ? parsedEndIso : null,
              reason: reason.trim(),
            });
          }}
        >
          {t('agentAllocation:dialog.confirmWithCount', { count: countLabel })}
        </Button>
      </DialogActions>
    </Dialog>
  );
}
