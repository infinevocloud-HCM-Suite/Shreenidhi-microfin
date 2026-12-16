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
        ? 'End date is required (DD-MM-YYYY)'
        : !parsedEndIso
          ? 'Use DD-MM-YYYY format'
          : parsedEndIso < todayIso
            ? 'End date must be today or later'
            : null
      : null;

  const canConfirm = agentUserId !== '' && (kind === 'PERMANENT' || dateError === null) && !submitting;

  const title =
    mode === 'assign' ? 'Assign to agent' : mode === 'moveAll' ? 'Move all loans' : 'Move selected loans';

  return (
    <Dialog open={open} onClose={onClose} fullWidth maxWidth="sm">
      <DialogTitle>{title}</DialogTitle>
      <DialogContent>
        <Stack spacing={2} sx={{ mt: 1 }}>
          <Typography variant="body2" color="text.secondary">
            {countLabel}
          </Typography>

          <FormControl fullWidth size="small">
            <InputLabel id="assign-agent-label">Agent</InputLabel>
            <Select
              labelId="assign-agent-label"
              label="Agent"
              value={agentUserId}
              onChange={(e) => setAgentUserId(e.target.value === '' ? '' : Number(e.target.value))}
            >
              {selectable.map((agent) => (
                <MenuItem key={agent.userId} value={agent.userId}>
                  {agent.name} ({agent.heldCount} held)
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
              <FormControlLabel value="PERMANENT" control={<Radio />} label="Permanent" />
              <FormControlLabel value="TEMPORARY" control={<Radio />} label="Temporary cover" />
            </RadioGroup>
          </FormControl>

          {kind === 'TEMPORARY' && (
            <FormControl error={Boolean(dateError)}>
              <TextField
                size="small"
                label="Cover end date (DD-MM-YYYY)"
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
            label="Reason (optional)"
            value={reason}
            onChange={(e) => setReason(e.target.value)}
            inputProps={{ maxLength: 200 }}
          />
        </Stack>
      </DialogContent>
      <DialogActions>
        <Button onClick={onClose} disabled={submitting}>
          Cancel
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
          Confirm ({countLabel})
        </Button>
      </DialogActions>
    </Dialog>
  );
}
