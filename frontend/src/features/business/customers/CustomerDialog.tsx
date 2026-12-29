import { useEffect, useState } from 'react';
import {
  Alert,
  Box,
  Button,
  Dialog,
  DialogActions,
  DialogContent,
  DialogTitle,
  Divider,
  FormControl,
  FormHelperText,
  InputLabel,
  Link,
  MenuItem,
  Select,
  Stack,
  TextField,
  Typography,
} from '@mui/material';
import { useTranslation } from 'react-i18next';
import { Link as RouterLink } from 'react-router';
import { toApiError } from '../../../shared/api/client';
import { resolveErrorMessage } from '../../../shared/api/errorMessage';
import { useMyBranches } from '../../../shared/filters/useMyBranches';
import { Can } from '../../core/auth/Can';
import {
  customersApi,
  type CustomerLookupResponse,
  type CustomerResponse,
  type Gender,
  type LookupValueOption,
  type MaritalStatus,
  type StateOption,
} from './customersApi';
import {
  ageOnDate,
  isValidAadhaar,
  isValidEmail,
  isValidPan,
  isValidPhone,
  isValidPincode,
  normalizeAadhaar,
  normalizeEmail,
  normalizePan,
  normalizePhone,
  normalizePincode,
} from '../../../shared/identity/identityPatterns';

interface Props {
  open: boolean;
  mode: 'create' | 'edit';
  customer?: CustomerResponse;
  onClose: () => void;
  onSaved: (customer: CustomerResponse) => void;
  onOpenIdentity?: () => void;
}

const GENDERS: Gender[] = ['MALE', 'FEMALE', 'OTHER'];
const MARITAL_STATUSES: MaritalStatus[] = ['SINGLE', 'MARRIED', 'DIVORCED', 'WIDOWED'];

export function CustomerDialog({
  open,
  mode,
  customer,
  onClose,
  onSaved,
  onOpenIdentity,
}: Props) {
  const { t } = useTranslation(['customers', 'errors']);
  const { branches } = useMyBranches('customer.create', open && mode === 'create');

  const [states, setStates] = useState<StateOption[]>([]);
  const [businessTypes, setBusinessTypes] = useState<LookupValueOption[]>([]);

  const [branchId, setBranchId] = useState<number | ''>('');
  const [name, setName] = useState('');
  const [gender, setGender] = useState<Gender | ''>('');
  const [maritalStatus, setMaritalStatus] = useState<MaritalStatus | ''>('');
  const [dateOfBirth, setDateOfBirth] = useState('');
  const [aadhaarNumber, setAadhaarNumber] = useState('');
  const [panNumber, setPanNumber] = useState('');
  const [phone, setPhone] = useState('');
  const [email, setEmail] = useState('');
  const [address, setAddress] = useState('');
  const [district, setDistrict] = useState('');
  const [stateId, setStateId] = useState<number | ''>('');
  const [pincode, setPincode] = useState('');
  const [businessName, setBusinessName] = useState('');
  const [businessType, setBusinessType] = useState('');

  const [aadhaarHit, setAadhaarHit] = useState<CustomerLookupResponse | null>(null);
  const [phoneHit, setPhoneHit] = useState<CustomerLookupResponse | null>(null);
  const [aadhaarBlurError, setAadhaarBlurError] = useState(false);
  const [phoneBlurError, setPhoneBlurError] = useState(false);
  const [fieldErrors, setFieldErrors] = useState<Record<string, string>>({});
  const [serverError, setServerError] = useState<string | null>(null);
  const [saving, setSaving] = useState(false);

  useEffect(() => {
    if (!open) return;
    let active = true;
    Promise.all([customersApi.getStates(), customersApi.getBusinessTypes()])
      .then(([st, bt]) => {
        if (!active) return;
        setStates(st);
        setBusinessTypes(bt);
      })
      .catch((err) => {
        if (!active) return;
        setServerError(resolveErrorMessage(toApiError(err), t));
      });
    return () => {
      active = false;
    };
  }, [open, t]);

  useEffect(() => {
    if (!open) return;
    setFieldErrors({});
    setServerError(null);
    setAadhaarHit(null);
    setPhoneHit(null);
    setAadhaarBlurError(false);
    setPhoneBlurError(false);
    if (mode === 'edit' && customer) {
      setBranchId(customer.branchId);
      setName(customer.name);
      setGender(customer.gender ?? '');
      setMaritalStatus(customer.maritalStatus ?? '');
      setDateOfBirth(customer.dateOfBirth ?? '');
      setAadhaarNumber(customer.aadhaarNumber ?? '');
      setPanNumber(customer.panNumber ?? '');
      setPhone(customer.phone ?? '');
      setEmail(customer.email ?? '');
      setAddress(customer.address ?? '');
      setDistrict(customer.district ?? '');
      setStateId(customer.stateId ?? '');
      setPincode(customer.pincode ?? '');
      setBusinessName(customer.businessName ?? '');
      setBusinessType(customer.businessType ?? '');
    } else {
      setBranchId(branches.length === 1 ? branches[0].id : '');
      setName('');
      setGender('');
      setMaritalStatus('');
      setDateOfBirth('');
      setAadhaarNumber('');
      setPanNumber('');
      setPhone('');
      setEmail('');
      setAddress('');
      setDistrict('');
      setStateId('');
      setPincode('');
      setBusinessName('');
      setBusinessType('');
    }
  }, [open, mode, customer, branches]);

  async function handleAadhaarBlur() {
    if (mode !== 'create') return;
    const norm = normalizeAadhaar(aadhaarNumber);
    if (!norm) {
      setAadhaarHit(null);
      setAadhaarBlurError(false);
      return;
    }
    if (!isValidAadhaar(norm)) {
      setFieldErrors((prev) => ({ ...prev, aadhaarNumber: t('customers:validation.INVALID_AADHAAR') }));
      setAadhaarHit(null);
      setAadhaarBlurError(true);
      return;
    }
    setAadhaarBlurError(false);
    setFieldErrors((prev) => {
      const next = { ...prev };
      delete next.aadhaarNumber;
      return next;
    });
    try {
      const res = await customersApi.lookup({ aadhaar: norm });
      setAadhaarHit(res.found ? res : null);
    } catch (err) {
      setAadhaarHit(null);
      setServerError(resolveErrorMessage(toApiError(err), t));
    }
  }

  async function handlePhoneBlur() {
    if (mode !== 'create') return;
    const norm = normalizePhone(phone);
    if (!norm) {
      setPhoneHit(null);
      setPhoneBlurError(false);
      return;
    }
    if (!isValidPhone(norm)) {
      setFieldErrors((prev) => ({ ...prev, phone: t('customers:validation.INVALID_PHONE') }));
      setPhoneHit(null);
      setPhoneBlurError(true);
      return;
    }
    setPhoneBlurError(false);
    setFieldErrors((prev) => {
      const next = { ...prev };
      delete next.phone;
      return next;
    });
    try {
      const res = await customersApi.lookup({ phone: norm });
      setPhoneHit(res.found ? res : null);
    } catch (err) {
      setPhoneHit(null);
      setServerError(resolveErrorMessage(toApiError(err), t));
    }
  }

  function validate(): boolean {
    const errors: Record<string, string> = {};
    if (mode === 'create') {
      if (!branchId) errors.branchId = t('customers:validation.required');
      if (!name.trim()) errors.name = t('customers:validation.required');
      if (!dateOfBirth) {
        errors.dateOfBirth = t('customers:validation.required');
      } else {
        const age = ageOnDate(dateOfBirth);
        if (age == null || age < 18) errors.dateOfBirth = t('customers:validation.UNDER_AGE');
      }
      if (!isValidAadhaar(aadhaarNumber)) {
        errors.aadhaarNumber = t('customers:validation.INVALID_AADHAAR');
      }
      if (!isValidPhone(phone)) {
        errors.phone = t('customers:validation.INVALID_PHONE');
      }
      if (!isValidPan(panNumber)) {
        errors.panNumber = t('customers:validation.INVALID_PAN');
      }
    }

    if (!gender) errors.gender = t('customers:validation.required');
    if (!maritalStatus) errors.maritalStatus = t('customers:validation.required');
    if (!address.trim()) errors.address = t('customers:validation.required');
    if (!district.trim()) errors.district = t('customers:validation.required');
    if (!stateId) errors.stateId = t('customers:validation.required');
    if (!isValidPincode(pincode)) errors.pincode = t('customers:validation.INVALID_PINCODE');
    if (email.trim() && !isValidEmail(email)) {
      errors.email = t('customers:validation.INVALID_EMAIL');
    }

    setFieldErrors(errors);
    return Object.keys(errors).length === 0;
  }

  async function handleSubmit() {
    setServerError(null);
    if (!validate()) return;

    setSaving(true);
    try {
      let saved: CustomerResponse;
      if (mode === 'create') {
        saved = await customersApi.create({
          branchId: Number(branchId),
          name: name.trim(),
          gender: gender as Gender,
          maritalStatus: maritalStatus as MaritalStatus,
          dateOfBirth,
          phone: normalizePhone(phone),
          email: email.trim() ? normalizeEmail(email) : null,
          address: address.trim(),
          district: district.trim(),
          stateId: Number(stateId),
          pincode: normalizePincode(pincode),
          aadhaarNumber: normalizeAadhaar(aadhaarNumber),
          panNumber: normalizePan(panNumber),
          businessName: businessName.trim() || null,
          businessType: businessType || null,
        });
      } else if (customer) {
        saved = await customersApi.update(customer.id, {
          version: customer.version,
          gender: gender as Gender,
          maritalStatus: maritalStatus as MaritalStatus,
          email: email.trim() ? normalizeEmail(email) : null,
          address: address.trim(),
          district: district.trim(),
          stateId: Number(stateId),
          pincode: normalizePincode(pincode),
          businessName: businessName.trim() || null,
          businessType: businessType || null,
        });
      } else {
        return;
      }
      onSaved(saved);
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

  const lookupHit = aadhaarHit ?? phoneHit;
  const saveDisabled = saving || (mode === 'create' && (Boolean(lookupHit) || aadhaarBlurError || phoneBlurError));

  function renderLookupBanner(hit: CustomerLookupResponse) {
    const number = hit.customer?.customerNumber ?? hit.customerNumber ?? '';
    const branch = hit.customer?.branchName ?? hit.branchName ?? '';
    const isBlacklisted = hit.customer?.status === 'BLACKLISTED';
    return (
      <Stack spacing={1}>
        <Alert severity="warning">
          {t('customers:lookup.alreadyCustomer', { customerNumber: number, branchName: branch })}{' '}
          {hit.inScope && hit.customer && (
            <Link component={RouterLink} to={`/app/business/customers/${hit.customer.id}`} onClick={onClose}>
              {t('customers:lookup.viewProfile')}
            </Link>
          )}
        </Alert>
        {isBlacklisted && <Alert severity="error">{t('customers:lookup.blacklistedWarning')}</Alert>}
      </Stack>
    );
  }

  return (
    <Dialog open={open} onClose={saving ? undefined : onClose} maxWidth="md" fullWidth>
      <DialogTitle>
        {mode === 'create' ? t('customers:dialogs.createTitle') : t('customers:dialogs.editTitle')}
      </DialogTitle>
      <DialogContent>
        <Stack spacing={2.5} sx={{ mt: 1 }}>
          {serverError && <Alert severity="error">{serverError}</Alert>}
          {lookupHit && renderLookupBanner(lookupHit)}

          <Typography variant="subtitle2" color="text.secondary">
            {t('customers:sections.personal')}
          </Typography>
          <Box sx={{ display: 'grid', gridTemplateColumns: { xs: '1fr', sm: '1fr 1fr' }, gap: 2 }}>
            {mode === 'create' && (
              <FormControl fullWidth error={Boolean(fieldErrors.branchId)}>
                <InputLabel id="cust-branch-label">{t('customers:fields.branch')}</InputLabel>
                <Select
                  labelId="cust-branch-label"
                  label={t('customers:fields.branch')}
                  value={branchId}
                  disabled={branches.length === 1}
                  onChange={(e) => setBranchId(Number(e.target.value))}
                >
                  {branches.map((b) => (
                    <MenuItem key={b.id} value={b.id}>
                      {b.name}
                    </MenuItem>
                  ))}
                </Select>
                {fieldErrors.branchId && <FormHelperText>{fieldErrors.branchId}</FormHelperText>}
              </FormControl>
            )}

            <TextField
              label={t('customers:fields.name')}
              value={name}
              onChange={(e) => setName(e.target.value)}
              disabled={mode === 'edit'}
              required
              error={Boolean(fieldErrors.name)}
              helperText={fieldErrors.name}
              fullWidth
            />

            <FormControl fullWidth error={Boolean(fieldErrors.gender)}>
              <InputLabel id="cust-gender-label">{t('customers:fields.gender')}</InputLabel>
              <Select
                labelId="cust-gender-label"
                label={t('customers:fields.gender')}
                value={gender}
                onChange={(e) => setGender(e.target.value as Gender)}
              >
                {GENDERS.map((g) => (
                  <MenuItem key={g} value={g}>
                    {t(`customers:gender.${g}`)}
                  </MenuItem>
                ))}
              </Select>
              {fieldErrors.gender && <FormHelperText>{fieldErrors.gender}</FormHelperText>}
            </FormControl>

            <FormControl fullWidth error={Boolean(fieldErrors.maritalStatus)}>
              <InputLabel id="cust-marital-label">{t('customers:fields.maritalStatus')}</InputLabel>
              <Select
                labelId="cust-marital-label"
                label={t('customers:fields.maritalStatus')}
                value={maritalStatus}
                onChange={(e) => setMaritalStatus(e.target.value as MaritalStatus)}
              >
                {MARITAL_STATUSES.map((m) => (
                  <MenuItem key={m} value={m}>
                    {t(`customers:maritalStatus.${m}`)}
                  </MenuItem>
                ))}
              </Select>
              {fieldErrors.maritalStatus && <FormHelperText>{fieldErrors.maritalStatus}</FormHelperText>}
            </FormControl>

            <TextField
              label={t('customers:fields.dateOfBirth')}
              type="date"
              value={dateOfBirth}
              onChange={(e) => setDateOfBirth(e.target.value)}
              disabled={mode === 'edit'}
              InputLabelProps={{ shrink: true }}
              required
              error={Boolean(fieldErrors.dateOfBirth)}
              helperText={fieldErrors.dateOfBirth}
              fullWidth
            />

            <TextField
              label={t('customers:fields.aadhaar')}
              value={aadhaarNumber}
              onChange={(e) => setAadhaarNumber(e.target.value)}
              onBlur={handleAadhaarBlur}
              disabled={mode === 'edit'}
              required
              error={Boolean(fieldErrors.aadhaarNumber)}
              helperText={fieldErrors.aadhaarNumber}
              fullWidth
            />

            <TextField
              label={t('customers:fields.pan')}
              value={panNumber}
              onChange={(e) => setPanNumber(e.target.value)}
              disabled={mode === 'edit'}
              required
              error={Boolean(fieldErrors.panNumber)}
              helperText={fieldErrors.panNumber}
              fullWidth
            />
          </Box>

          {mode === 'edit' && onOpenIdentity && (
            <Can action="customer.edit_identity">
              <Box>
                <Button size="small" onClick={onOpenIdentity}>
                  {t('customers:actions.changeIdentity')}
                </Button>
              </Box>
            </Can>
          )}

          <Divider />
          <Typography variant="subtitle2" color="text.secondary">
            {t('customers:sections.contact')}
          </Typography>
          <Box sx={{ display: 'grid', gridTemplateColumns: { xs: '1fr', sm: '1fr 1fr' }, gap: 2 }}>
            <TextField
              label={t('customers:fields.phone')}
              value={phone}
              onChange={(e) => setPhone(e.target.value)}
              onBlur={handlePhoneBlur}
              disabled={mode === 'edit'}
              required
              error={Boolean(fieldErrors.phone)}
              helperText={fieldErrors.phone}
              fullWidth
            />

            <TextField
              label={t('customers:fields.email')}
              value={email}
              onChange={(e) => setEmail(e.target.value)}
              error={Boolean(fieldErrors.email)}
              helperText={fieldErrors.email}
              fullWidth
            />

            <TextField
              label={t('customers:fields.address')}
              value={address}
              onChange={(e) => setAddress(e.target.value)}
              required
              error={Boolean(fieldErrors.address)}
              helperText={fieldErrors.address}
              fullWidth
              sx={{ gridColumn: { sm: '1 / -1' } }}
            />

            <TextField
              label={t('customers:fields.district')}
              value={district}
              onChange={(e) => setDistrict(e.target.value)}
              required
              error={Boolean(fieldErrors.district)}
              helperText={fieldErrors.district}
              fullWidth
            />

            <FormControl fullWidth error={Boolean(fieldErrors.stateId)}>
              <InputLabel id="cust-state-label">{t('customers:fields.state')}</InputLabel>
              <Select
                labelId="cust-state-label"
                label={t('customers:fields.state')}
                value={stateId}
                onChange={(e) => setStateId(Number(e.target.value))}
              >
                {states.map((s) => (
                  <MenuItem key={s.id} value={s.id}>
                    {s.name}
                  </MenuItem>
                ))}
              </Select>
              {fieldErrors.stateId && <FormHelperText>{fieldErrors.stateId}</FormHelperText>}
            </FormControl>

            <TextField
              label={t('customers:fields.pincode')}
              value={pincode}
              onChange={(e) => setPincode(e.target.value)}
              required
              error={Boolean(fieldErrors.pincode)}
              helperText={fieldErrors.pincode}
              fullWidth
            />
          </Box>

          <Divider />
          <Typography variant="subtitle2" color="text.secondary">
            {t('customers:sections.business')}
          </Typography>
          <Box sx={{ display: 'grid', gridTemplateColumns: { xs: '1fr', sm: '1fr 1fr' }, gap: 2 }}>
            <TextField
              label={t('customers:fields.businessName')}
              value={businessName}
              onChange={(e) => setBusinessName(e.target.value)}
              fullWidth
            />

            <FormControl fullWidth>
              <InputLabel id="cust-btype-label">{t('customers:fields.businessType')}</InputLabel>
              <Select
                labelId="cust-btype-label"
                label={t('customers:fields.businessType')}
                value={businessType}
                onChange={(e) => setBusinessType(e.target.value)}
              >
                <MenuItem value="">—</MenuItem>
                {businessTypes.map((bt) => (
                  <MenuItem key={bt.code} value={bt.code}>
                    {bt.label}
                  </MenuItem>
                ))}
              </Select>
            </FormControl>
          </Box>
        </Stack>
      </DialogContent>
      <DialogActions>
        <Button onClick={onClose} disabled={saving}>
          {t('customers:actions.cancel')}
        </Button>
        <Button variant="contained" onClick={handleSubmit} disabled={saveDisabled}>
          {t('customers:actions.save')}
        </Button>
      </DialogActions>
    </Dialog>
  );
}
