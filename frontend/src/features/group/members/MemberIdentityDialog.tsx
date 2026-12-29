import { useState } from 'react';
import {
  Button,
  Checkbox,
  Dialog,
  DialogActions,
  DialogContent,
  DialogTitle,
  Divider,
  FormControlLabel,
  Grid,
  Stack,
  TextField,
  Typography,
} from '@mui/material';
import { useTranslation } from 'react-i18next';
import { toApiError } from '../../../shared/api/client';
import { resolveErrorMessage } from '../../../shared/api/errorMessage';
import { useNotify } from '../../../shared/feedback/useNotify';
import {
  ageOnDate,
  isValidAadhaar,
  isValidPan,
  isValidPhone,
  normalizeAadhaar,
  normalizePan,
  normalizePhone,
} from '../../../shared/identity/identityPatterns';
import { membersApi, type MemberResponse } from './membersApi';

interface Props {
  open: boolean;
  member: MemberResponse;
  onClose: () => void;
  onSaved: (updated: MemberResponse) => void;
}

export function MemberIdentityDialog({ open, member, onClose, onSaved }: Props) {
  const { t } = useTranslation(['members', 'errors']);
  const notify = useNotify();

  const [firstName, setFirstName] = useState('');
  const [lastName, setLastName] = useState('');
  const [clearLastName, setClearLastName] = useState(false);
  const [dateOfBirth, setDateOfBirth] = useState('');
  const [phone, setPhone] = useState('');
  const [aadhaarNumber, setAadhaarNumber] = useState('');
  const [panNumber, setPanNumber] = useState('');
  const [clearPan, setClearPan] = useState(false);
  const [nomineeAadhaarNumber, setNomineeAadhaarNumber] = useState('');
  const [nomineePanNumber, setNomineePanNumber] = useState('');
  const [clearNomineePan, setClearNomineePan] = useState(false);
  const [reason, setReason] = useState('');
  const [fieldErrors, setFieldErrors] = useState<Record<string, string>>({});
  const [saving, setSaving] = useState(false);

  const handleSave = async () => {
    const errs: Record<string, string> = {};
    if (reason.trim().length < 5 || reason.trim().length > 200) {
      errs.reason = t('members:errors.REASON_REQUIRED');
    }
    if (phone.trim() && !isValidPhone(phone)) errs.phone = t('members:errors.INVALID_PHONE');
    if (aadhaarNumber.trim() && !isValidAadhaar(aadhaarNumber)) {
      errs.aadhaarNumber = t('members:errors.INVALID_AADHAAR');
    }
    if (!clearPan && panNumber.trim() && !isValidPan(panNumber)) {
      errs.panNumber = t('members:errors.INVALID_PAN');
    }
    if (nomineeAadhaarNumber.trim() && !isValidAadhaar(nomineeAadhaarNumber)) {
      errs.nomineeAadhaarNumber = t('members:errors.INVALID_AADHAAR');
    }
    if (!clearNomineePan && nomineePanNumber.trim() && !isValidPan(nomineePanNumber)) {
      errs.nomineePanNumber = t('members:errors.INVALID_PAN');
    }
    if (dateOfBirth) {
      const age = ageOnDate(dateOfBirth);
      if (age !== null && age < 18) errs.dateOfBirth = t('members:errors.UNDER_AGE');
    }
    setFieldErrors(errs);
    if (Object.keys(errs).length > 0) return;

    setSaving(true);
    try {
      const saved = await membersApi.updateIdentity(member.id, {
        version: member.version,
        firstName: firstName.trim() || null,
        lastName: clearLastName ? null : lastName.trim() || null,
        clearLastName,
        dateOfBirth: dateOfBirth || null,
        phone: phone.trim() ? normalizePhone(phone) : null,
        aadhaarNumber: aadhaarNumber.trim() ? normalizeAadhaar(aadhaarNumber) : null,
        panNumber: clearPan ? null : panNumber.trim() ? normalizePan(panNumber) : null,
        clearPan,
        nomineeAadhaarNumber: nomineeAadhaarNumber.trim() ? normalizeAadhaar(nomineeAadhaarNumber) : null,
        nomineePanNumber: clearNomineePan ? null : nomineePanNumber.trim() ? normalizePan(nomineePanNumber) : null,
        clearNomineePan,
        reason: reason.trim(),
      });
      notify.success(t('members:messages.identityUpdated'));
      onSaved(saved);
    } catch (err) {
      const apiErr = toApiError(err);
      if (apiErr.errors && Object.keys(apiErr.errors).length > 0) {
        const mapped: Record<string, string> = {};
        for (const [field, val] of Object.entries(apiErr.errors)) {
          mapped[field] = t(`members:errors.${val.code}`, val.message);
        }
        setFieldErrors(mapped);
      } else {
        notify.error(resolveErrorMessage(apiErr, t));
      }
    } finally {
      setSaving(false);
    }
  };

  return (
    <Dialog open={open} onClose={onClose} maxWidth="sm" fullWidth>
      <DialogTitle>{t('members:actions.changeIdentity')}</DialogTitle>
      <DialogContent>
        <Stack spacing={2} mt={1}>
          <Grid container spacing={2}>
            <Grid size={{ xs: 12, sm: 6 }}>
              <TextField
                fullWidth
                size="small"
                label={t('members:fields.firstName')}
                placeholder={member.firstName}
                value={firstName}
                onChange={(e) => setFirstName(e.target.value)}
              />
            </Grid>
            <Grid size={{ xs: 12, sm: 6 }}>
              <TextField
                fullWidth
                size="small"
                disabled={clearLastName}
                label={t('members:fields.lastName')}
                placeholder={member.lastName ?? ''}
                value={lastName}
                onChange={(e) => setLastName(e.target.value)}
              />
              <FormControlLabel
                control={<Checkbox size="small" checked={clearLastName} onChange={(e) => setClearLastName(e.target.checked)} />}
                label={t('members:fields.clearLastName')}
              />
            </Grid>
            <Grid size={{ xs: 12, sm: 6 }}>
              <TextField
                fullWidth
                size="small"
                type="date"
                slotProps={{ inputLabel: { shrink: true } }}
                label={t('members:fields.dateOfBirth')}
                value={dateOfBirth}
                onChange={(e) => setDateOfBirth(e.target.value)}
                error={Boolean(fieldErrors.dateOfBirth)}
                helperText={fieldErrors.dateOfBirth}
              />
            </Grid>
            <Grid size={{ xs: 12, sm: 6 }}>
              <TextField
                fullWidth
                size="small"
                label={t('members:fields.phone')}
                placeholder={member.phone ?? ''}
                value={phone}
                onChange={(e) => setPhone(e.target.value)}
                error={Boolean(fieldErrors.phone)}
                helperText={fieldErrors.phone}
              />
            </Grid>
            <Grid size={{ xs: 12, sm: 6 }}>
              <TextField
                fullWidth
                size="small"
                label={t('members:fields.aadhaarNumber')}
                placeholder={member.aadhaarNumber ?? ''}
                value={aadhaarNumber}
                onChange={(e) => setAadhaarNumber(e.target.value)}
                error={Boolean(fieldErrors.aadhaarNumber)}
                helperText={fieldErrors.aadhaarNumber}
              />
            </Grid>
            <Grid size={{ xs: 12, sm: 6 }}>
              <TextField
                fullWidth
                size="small"
                disabled={clearPan}
                label={t('members:fields.panNumber')}
                placeholder={member.panNumber ?? ''}
                value={panNumber}
                onChange={(e) => setPanNumber(e.target.value)}
                error={Boolean(fieldErrors.panNumber)}
                helperText={fieldErrors.panNumber}
              />
              <FormControlLabel
                control={<Checkbox size="small" checked={clearPan} onChange={(e) => setClearPan(e.target.checked)} />}
                label={t('members:fields.clearPan')}
              />
            </Grid>
          </Grid>

          {member.nominee && (
            <>
              <Divider />
              <Typography variant="subtitle2">{t('members:sections.nomineeIdentity')}</Typography>
              <Grid container spacing={2}>
                <Grid size={{ xs: 12, sm: 6 }}>
                  <TextField
                    fullWidth
                    size="small"
                    label={t('members:fields.nomineeAadhaar')}
                    placeholder={member.nominee.aadhaarNumber ?? ''}
                    value={nomineeAadhaarNumber}
                    onChange={(e) => setNomineeAadhaarNumber(e.target.value)}
                    error={Boolean(fieldErrors.nomineeAadhaarNumber)}
                    helperText={fieldErrors.nomineeAadhaarNumber}
                  />
                </Grid>
                <Grid size={{ xs: 12, sm: 6 }}>
                  <TextField
                    fullWidth
                    size="small"
                    disabled={clearNomineePan}
                    label={t('members:fields.nomineePan')}
                    placeholder={member.nominee.panNumber ?? ''}
                    value={nomineePanNumber}
                    onChange={(e) => setNomineePanNumber(e.target.value)}
                    error={Boolean(fieldErrors.nomineePanNumber)}
                    helperText={fieldErrors.nomineePanNumber}
                  />
                  <FormControlLabel
                    control={<Checkbox size="small" checked={clearNomineePan} onChange={(e) => setClearNomineePan(e.target.checked)} />}
                    label={t('members:fields.clearNomineePan')}
                  />
                </Grid>
              </Grid>
            </>
          )}

          <TextField
            fullWidth
            size="small"
            required
            multiline
            minRows={2}
            label={t('members:fields.reason')}
            value={reason}
            onChange={(e) => setReason(e.target.value)}
            error={Boolean(fieldErrors.reason)}
            helperText={fieldErrors.reason}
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
