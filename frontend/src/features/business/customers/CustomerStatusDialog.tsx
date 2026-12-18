import { useEffect, useState } from 'react';
import {
  Alert,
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
import { customersApi, type CustomerResponse, type CustomerStatus } from './customersApi';

interface Props {
  open: boolean;
  customer: CustomerResponse;
  onClose: () => void;
  onSaved: (updated: CustomerResponse) => void;
}

const ALL_STATUSES: CustomerStatus[] = ['ACTIVE', 'INACTIVE', 'BLACKLISTED'];

export function CustomerStatusDialog({ open, customer, onClose, onSaved }: Props) {
  const { t } = useTranslation(['customers', 'errors']);
  const [status, setStatus] = useState<CustomerStatus>(customer.status);
  const [reason, setReason] = useState('');
  const [reasonError, setReasonError] = useState<string | null>(null);
  const [serverError, setServerError] = useState<string | null>(null);
  const [saving, setSaving] = useState(false);

  useEffect(() => {
    if (!open) return;
    const nextDefault = ALL_STATUSES.find((s) => s !== customer.status) ?? customer.status;
    setStatus(nextDefault);
    setReason('');
    setReasonError(null);
    setServerError(null);
  }, [open, customer.id, customer.status]);

  async function handleSubmit() {
    const trimmed = reason.trim();
    if (trimmed.length < 5 || trimmed.length > 200) {
      setReasonError(t('customers:validation.REASON_LENGTH'));
      return;
    }
    setReasonError(null);
    setServerError(null);
    setSaving(true);
    try {
      const updated = await customersApi.changeStatus(customer.id, {
        version: customer.version,
        status,
        reason: trimmed,
      });
      onSaved(updated);
    } catch (err) {
      setServerError(resolveErrorMessage(toApiError(err), t));
    } finally {
      setSaving(false);
    }
  }

  return (
    <Dialog open={open} onClose={saving ? undefined : onClose} maxWidth="xs" fullWidth>
      <DialogTitle>{t('customers:dialogs.statusTitle')}</DialogTitle>
      <DialogContent>
        <Stack spacing={2} sx={{ mt: 1 }}>
          {serverError && <Alert severity="error">{serverError}</Alert>}
          <FormControl fullWidth>
            <InputLabel id="customer-status-select-label">{t('customers:fields.status')}</InputLabel>
            <Select
              labelId="customer-status-select-label"
              label={t('customers:fields.status')}
              value={status}
              onChange={(e) => setStatus(e.target.value as CustomerStatus)}
            >
              {ALL_STATUSES.map((s) => (
                <MenuItem key={s} value={s} disabled={s === customer.status}>
                  {t(`customers:status.${s}`)}
                </MenuItem>
              ))}
            </Select>
          </FormControl>
          <TextField
            label={t('customers:fields.reason')}
            value={reason}
            onChange={(e) => setReason(e.target.value)}
            required
            multiline
            minRows={2}
            error={Boolean(reasonError)}
            helperText={reasonError}
            fullWidth
          />
        </Stack>
      </DialogContent>
      <DialogActions>
        <Button onClick={onClose} disabled={saving}>
          {t('customers:actions.cancel')}
        </Button>
        <Button variant="contained" onClick={handleSubmit} disabled={saving}>
          {t('customers:actions.save')}
        </Button>
      </DialogActions>
    </Dialog>
  );
}
