import { useEffect, useState } from 'react';
import {
  Alert,
  Button,
  Dialog,
  DialogActions,
  DialogContent,
  DialogTitle,
  Stack,
  TextField,
} from '@mui/material';
import { useTranslation } from 'react-i18next';
import { toApiError } from '../../../shared/api/client';
import { resolveErrorMessage } from '../../../shared/api/errorMessage';
import { customersApi, type CustomerResponse } from './customersApi';
import {
  ageOnDate,
  isValidAadhaar,
  isValidPan,
  isValidPhone,
  normalizeAadhaar,
  normalizePan,
  normalizePhone,
} from '../../../shared/identity/identityPatterns';

interface Props {
  open: boolean;
  customer: CustomerResponse;
  onClose: () => void;
  onSaved: (updated: CustomerResponse) => void;
}

export function CustomerIdentityDialog({ open, customer, onClose, onSaved }: Props) {
  const { t } = useTranslation(['customers', 'errors']);

  const [name, setName] = useState('');
  const [dateOfBirth, setDateOfBirth] = useState('');
  const [aadhaarNumber, setAadhaarNumber] = useState('');
  const [phone, setPhone] = useState('');
  const [panNumber, setPanNumber] = useState('');
  const [reason, setReason] = useState('');

  const [fieldErrors, setFieldErrors] = useState<Record<string, string>>({});
  const [serverError, setServerError] = useState<string | null>(null);
  const [saving, setSaving] = useState(false);

  useEffect(() => {
    if (!open) return;
    setName('');
    setDateOfBirth('');
    setAadhaarNumber('');
    setPhone('');
    setPanNumber('');
    setReason('');
    setFieldErrors({});
    setServerError(null);
  }, [open, customer.id]);

  async function handleSubmit() {
    const errors: Record<string, string> = {};
    const trimmedName = name.trim();
    const trimmedDob = dateOfBirth.trim();
    const normAadhaar = aadhaarNumber.trim() ? normalizeAadhaar(aadhaarNumber) : '';
    const normPhone = phone.trim() ? normalizePhone(phone) : '';
    const normPan = panNumber.trim() ? normalizePan(panNumber) : '';
    const trimmedReason = reason.trim();

    if (!trimmedName && !trimmedDob && !normAadhaar && !normPhone && !normPan) {
      setServerError(t('customers:validation.NOTHING_TO_CHANGE'));
      return;
    }

    if (normAadhaar && !isValidAadhaar(normAadhaar)) {
      errors.aadhaarNumber = t('customers:validation.INVALID_AADHAAR');
    }
    if (normPhone && !isValidPhone(normPhone)) {
      errors.phone = t('customers:validation.INVALID_PHONE');
    }
    if (normPan && !isValidPan(normPan)) {
      errors.panNumber = t('customers:validation.INVALID_PAN');
    }
    if (trimmedDob) {
      const age = ageOnDate(trimmedDob);
      if (age == null || age < 18) {
        errors.dateOfBirth = t('customers:validation.UNDER_AGE');
      }
    }
    if (trimmedReason.length < 5 || trimmedReason.length > 200) {
      errors.reason = t('customers:validation.REASON_LENGTH');
    }

    setFieldErrors(errors);
    setServerError(null);
    if (Object.keys(errors).length > 0) return;

    setSaving(true);
    try {
      const updated = await customersApi.updateIdentity(customer.id, {
        version: customer.version,
        name: trimmedName || null,
        dateOfBirth: trimmedDob || null,
        aadhaarNumber: normAadhaar || null,
        phone: normPhone || null,
        panNumber: normPan || null,
        reason: trimmedReason,
      });
      onSaved(updated);
    } catch (err) {
      const apiErr = toApiError(err);
      if (apiErr.errors && apiErr.errors.length > 0) {
        const next: Record<string, string> = {};
        for (const fe of apiErr.errors) {
          next[fe.field] = t(`customers:validation.${fe.code}`, { defaultValue: fe.message });
        }
        setFieldErrors(next);
      } else if (apiErr.code === 'AADHAAR_EXISTS') {
        setFieldErrors({ aadhaarNumber: t('customers:validation.AADHAAR_EXISTS') });
      } else if (apiErr.code === 'PHONE_IN_USE') {
        setFieldErrors({ phone: t('customers:validation.PHONE_IN_USE') });
      } else if (apiErr.code === 'PAN_EXISTS') {
        setFieldErrors({ panNumber: t('customers:validation.PAN_EXISTS') });
      } else {
        setServerError(resolveErrorMessage(apiErr, t));
      }
    } finally {
      setSaving(false);
    }
  }

  return (
    <Dialog open={open} onClose={saving ? undefined : onClose} maxWidth="sm" fullWidth>
      <DialogTitle>{t('customers:dialogs.identityTitle')}</DialogTitle>
      <DialogContent>
        <Stack spacing={2} sx={{ mt: 1 }}>
          {serverError && <Alert severity="error">{serverError}</Alert>}
          <TextField
            label={t('customers:fields.name')}
            value={name}
            onChange={(e) => setName(e.target.value)}
            placeholder={customer.name}
            error={Boolean(fieldErrors.name)}
            helperText={fieldErrors.name}
            fullWidth
          />
          <TextField
            label={t('customers:fields.dateOfBirth')}
            type="date"
            value={dateOfBirth}
            onChange={(e) => setDateOfBirth(e.target.value)}
            InputLabelProps={{ shrink: true }}
            error={Boolean(fieldErrors.dateOfBirth)}
            helperText={fieldErrors.dateOfBirth}
            fullWidth
          />
          <TextField
            label={t('customers:fields.aadhaar')}
            value={aadhaarNumber}
            onChange={(e) => setAadhaarNumber(e.target.value)}
            error={Boolean(fieldErrors.aadhaarNumber)}
            helperText={fieldErrors.aadhaarNumber}
            fullWidth
          />
          <TextField
            label={t('customers:fields.phone')}
            value={phone}
            onChange={(e) => setPhone(e.target.value)}
            placeholder={customer.phone ?? ''}
            error={Boolean(fieldErrors.phone)}
            helperText={fieldErrors.phone}
            fullWidth
          />
          <TextField
            label={t('customers:fields.pan')}
            value={panNumber}
            onChange={(e) => setPanNumber(e.target.value)}
            error={Boolean(fieldErrors.panNumber)}
            helperText={fieldErrors.panNumber}
            fullWidth
          />
          <TextField
            label={t('customers:fields.reason')}
            value={reason}
            onChange={(e) => setReason(e.target.value)}
            required
            multiline
            minRows={2}
            error={Boolean(fieldErrors.reason)}
            helperText={fieldErrors.reason}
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
