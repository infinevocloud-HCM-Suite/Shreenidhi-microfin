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
  Grid,
  InputLabel,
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
import { useNotify } from '../../../shared/feedback/useNotify';
import { useMyBranches } from '../../../shared/filters/useMyBranches';
import {
  ageOnDate,
  isValidAadhaar,
  isValidPan,
  isValidPhone,
  isValidPincode,
  normalizeAadhaar,
  normalizePan,
  normalizePhone,
  normalizePincode,
} from '../../../shared/identity/identityPatterns';
import { Can } from '../../core/auth/Can';
import {
  membersApi,
  type LookupValueOption,
  type MemberGender,
  type MemberLookupResponse,
  type MemberMaritalStatus,
  type MemberResponse,
} from './membersApi';

interface Props {
  open: boolean;
  member: MemberResponse | null;
  onClose: () => void;
  onSaved: (saved: MemberResponse) => void;
  onOpenIdentity?: () => void;
}

export function MemberDialog({ open, member, onClose, onSaved, onOpenIdentity }: Props) {
  const { t } = useTranslation(['members', 'errors', 'common']);
  const notify = useNotify();
  const isEdit = member !== null;

  const [branchId, setBranchId] = useState<string>(member ? String(member.branchId) : '');
  const [firstName, setFirstName] = useState(member?.firstName ?? '');
  const [middleName, setMiddleName] = useState(member?.middleName ?? '');
  const [lastName, setLastName] = useState(member?.lastName ?? '');
  const [fatherName, setFatherName] = useState(member?.fatherName ?? '');
  const [motherName, setMotherName] = useState(member?.motherName ?? '');
  const [spouseName, setSpouseName] = useState(member?.spouseName ?? '');
  const [gender, setGender] = useState<MemberGender | ''>(member?.gender ?? '');
  const [maritalStatus, setMaritalStatus] = useState<MemberMaritalStatus | ''>(member?.maritalStatus ?? '');
  const [religion, setReligion] = useState(member?.religion ?? '');
  const [category, setCategory] = useState(member?.category ?? '');
  const [subCaste, setSubCaste] = useState(member?.subCaste ?? '');
  const [dateOfBirth, setDateOfBirth] = useState(member?.dateOfBirth ?? '');
  const [phone, setPhone] = useState(member?.phone ?? '');
  const [aadhaarNumber, setAadhaarNumber] = useState(member?.aadhaarNumber ?? '');
  const [panNumber, setPanNumber] = useState(member?.panNumber ?? '');
  const [houseType, setHouseType] = useState(member?.houseType ?? '');
  const [presentAddressLine1, setPresentAddressLine1] = useState(member?.presentAddressLine1 ?? '');
  const [presentAddressLine2, setPresentAddressLine2] = useState(member?.presentAddressLine2 ?? '');
  const [presentPincode, setPresentPincode] = useState(member?.presentPincode ?? '');
  const [permanentAddressLine1, setPermanentAddressLine1] = useState(member?.permanentAddressLine1 ?? '');
  const [permanentAddressLine2, setPermanentAddressLine2] = useState(member?.permanentAddressLine2 ?? '');
  const [permanentPincode, setPermanentPincode] = useState(member?.permanentPincode ?? '');
  const [yearsAtAddress, setYearsAtAddress] = useState(
    member?.yearsAtAddress != null ? String(member.yearsAtAddress) : ''
  );
  const [monthlyIncome, setMonthlyIncome] = useState(
    member?.monthlyIncome != null ? String(member.monthlyIncome) : ''
  );
  const [occupation, setOccupation] = useState(member?.occupation ?? '');
  const [occupationDetails, setOccupationDetails] = useState(member?.occupationDetails ?? '');

  const [nomineeName, setNomineeName] = useState(member?.nominee?.name ?? '');
  const [nomineeRelation, setNomineeRelation] = useState(member?.nominee?.relation ?? '');
  const [nomineeRelationOther, setNomineeRelationOther] = useState(member?.nominee?.relationOther ?? '');
  const [nomineeFatherName, setNomineeFatherName] = useState(member?.nominee?.fatherName ?? '');
  const [nomineeMotherName, setNomineeMotherName] = useState(member?.nominee?.motherName ?? '');
  const [nomineeSpouseName, setNomineeSpouseName] = useState(member?.nominee?.spouseName ?? '');
  const [nomineeDob, setNomineeDob] = useState(member?.nominee?.dateOfBirth ?? '');
  const [nomineeGender, setNomineeGender] = useState<MemberGender | ''>(member?.nominee?.gender ?? '');
  const [nomineeMaritalStatus, setNomineeMaritalStatus] = useState<MemberMaritalStatus | ''>(
    member?.nominee?.maritalStatus ?? ''
  );
  const [nomineeOccupationDetails, setNomineeOccupationDetails] = useState(
    member?.nominee?.occupationDetails ?? ''
  );
  const [nomineePhone, setNomineePhone] = useState(member?.nominee?.phone ?? '');
  const [nomineeAadhaar, setNomineeAadhaar] = useState(member?.nominee?.aadhaarNumber ?? '');
  const [nomineePan, setNomineePan] = useState(member?.nominee?.panNumber ?? '');
  const [nomineeAddressLine1, setNomineeAddressLine1] = useState(member?.nominee?.addressLine1 ?? '');
  const [nomineeAddressLine2, setNomineeAddressLine2] = useState(member?.nominee?.addressLine2 ?? '');
  const [nomineePincode, setNomineePincode] = useState(member?.nominee?.pincode ?? '');

  const [occupations, setOccupations] = useState<LookupValueOption[]>([]);
  const [relations, setRelations] = useState<LookupValueOption[]>([]);
  const { branches } = useMyBranches('member.create');
  const singleBranchId = branches.length === 1 ? branches[0].id : null;
  const [lookupHit, setLookupHit] = useState<MemberLookupResponse | null>(null);
  const [fieldErrors, setFieldErrors] = useState<Record<string, string>>({});
  const [saving, setSaving] = useState(false);

  useEffect(() => {
    if (!isEdit && singleBranchId && !branchId) {
      setBranchId(String(singleBranchId));
    }
  }, [isEdit, singleBranchId, branchId]);

  useEffect(() => {
    if (!open) return;
    void membersApi.lookups('OCCUPATION').then((list) => setOccupations(list.filter((v) => v.active))).catch(() => {});
    void membersApi.lookups('RELATION').then((list) => setRelations(list.filter((v) => v.active))).catch(() => {});
  }, [open]);

  const checkLookup = async (params: { aadhaar?: string; phone?: string }) => {
    if (isEdit) return;
    try {
      const res = await membersApi.lookup(params);
      setLookupHit(res.found ? res : null);
    } catch {
      // ignore lookup error during typing
    }
  };

  const hasAadhaarConflict = Boolean(!isEdit && lookupHit?.found);

  const validate = (): Record<string, string> => {
    const errs: Record<string, string> = {};
    if (!isEdit) {
      if (!branchId) errs.branchId = t('members:errors.REQUIRED');
      if (!firstName.trim()) errs.firstName = t('members:errors.REQUIRED');
      if (!lastName.trim()) errs.lastName = t('members:errors.REQUIRED');
      if (!dateOfBirth) {
        errs.dateOfBirth = t('members:errors.REQUIRED');
      } else {
        const age = ageOnDate(dateOfBirth);
        if (age !== null && age < 18) errs.dateOfBirth = t('members:errors.UNDER_AGE');
      }
      if (!isValidPhone(phone)) errs.phone = t('members:errors.INVALID_PHONE');
      if (!isValidAadhaar(aadhaarNumber)) errs.aadhaarNumber = t('members:errors.INVALID_AADHAAR');
      if (!isValidPan(panNumber)) errs.panNumber = t('members:errors.INVALID_PAN');
      if (!presentAddressLine1.trim()) errs.presentAddressLine1 = t('members:errors.REQUIRED');
      if (!isValidPincode(presentPincode)) errs.presentPincode = t('members:errors.INVALID_PINCODE');
    } else if (presentPincode.trim() && !isValidPincode(presentPincode)) {
      errs.presentPincode = t('members:errors.INVALID_PINCODE');
    }
    if (permanentPincode.trim() && !isValidPincode(permanentPincode)) {
      errs.permanentPincode = t('members:errors.INVALID_PINCODE');
    }

    const includeNominee = !isEdit || nomineeName.trim().length > 0 || nomineeRelation.length > 0;
    if (includeNominee) {
      if (!nomineeName.trim()) errs['nominee.name'] = t('members:errors.REQUIRED');
      if (!nomineeRelation) errs['nominee.relation'] = t('members:errors.REQUIRED');
      if (!isEdit) {
        if (!nomineeDob) errs['nominee.dateOfBirth'] = t('members:errors.REQUIRED');
        if (!isValidPhone(nomineePhone)) errs['nominee.phone'] = t('members:errors.INVALID_PHONE');
        if (!isValidAadhaar(nomineeAadhaar)) {
          errs['nominee.aadhaarNumber'] = t('members:errors.INVALID_AADHAAR');
        } else if (normalizeAadhaar(nomineeAadhaar) === normalizeAadhaar(aadhaarNumber)) {
          errs['nominee.aadhaarNumber'] = t('members:errors.NOMINEE_SELF_AADHAAR');
        }
        if (nomineePan.trim() && !isValidPan(nomineePan)) {
          errs['nominee.panNumber'] = t('members:errors.INVALID_PAN');
        }
      } else if (nomineePhone.trim() && !isValidPhone(nomineePhone)) {
        errs['nominee.phone'] = t('members:errors.INVALID_PHONE');
      }
      if (nomineePincode.trim() && !isValidPincode(nomineePincode)) {
        errs['nominee.pincode'] = t('members:errors.INVALID_PINCODE');
      }
    }
    return errs;
  };

  const handleSave = async () => {
    const errs = validate();
    setFieldErrors(errs);
    if (Object.keys(errs).length > 0 || hasAadhaarConflict) return;

    setSaving(true);
    try {
      const commonMemberFields = {
        middleName: middleName.trim() || null,
        fatherName: fatherName.trim() || null,
        motherName: motherName.trim() || null,
        spouseName: spouseName.trim() || null,
        gender: gender || null,
        maritalStatus: maritalStatus || null,
        religion: religion.trim() || null,
        category: category.trim() || null,
        subCaste: subCaste.trim() || null,
        houseType: houseType.trim() || null,
        presentAddressLine2: presentAddressLine2.trim() || null,
        permanentAddressLine1: permanentAddressLine1.trim() || null,
        permanentAddressLine2: permanentAddressLine2.trim() || null,
        permanentPincode: permanentPincode.trim() ? normalizePincode(permanentPincode) : null,
        yearsAtAddress: yearsAtAddress.trim() ? Number(yearsAtAddress) : null,
        monthlyIncome: monthlyIncome.trim() || null,
        occupation: occupation || null,
        occupationDetails: occupationDetails.trim() || null,
      };

      const saved = isEdit
        ? await membersApi.update(member.id, {
            version: member.version,
            ...commonMemberFields,
            presentAddressLine1: presentAddressLine1.trim() || null,
            presentPincode: presentPincode.trim() ? normalizePincode(presentPincode) : null,
            nominee: nomineeName.trim()
              ? {
                  name: nomineeName.trim(),
                  relation: nomineeRelation,
                  relationOther: nomineeRelationOther.trim() || null,
                  fatherName: nomineeFatherName.trim() || null,
                  motherName: nomineeMotherName.trim() || null,
                  spouseName: nomineeSpouseName.trim() || null,
                  dateOfBirth: nomineeDob || null,
                  gender: nomineeGender || null,
                  maritalStatus: nomineeMaritalStatus || null,
                  occupationDetails: nomineeOccupationDetails.trim() || null,
                  phone: nomineePhone.trim() ? normalizePhone(nomineePhone) : null,
                  addressLine1: nomineeAddressLine1.trim() || null,
                  addressLine2: nomineeAddressLine2.trim() || null,
                  pincode: nomineePincode.trim() ? normalizePincode(nomineePincode) : null,
                }
              : null,
          })
        : await membersApi.create({
            branchId: Number(branchId),
            firstName: firstName.trim(),
            lastName: lastName.trim(),
            dateOfBirth,
            phone: normalizePhone(phone),
            aadhaarNumber: normalizeAadhaar(aadhaarNumber),
            panNumber: normalizePan(panNumber),
            presentAddressLine1: presentAddressLine1.trim(),
            presentPincode: normalizePincode(presentPincode),
            ...commonMemberFields,
            nominee: {
              name: nomineeName.trim(),
              relation: nomineeRelation,
              dateOfBirth: nomineeDob,
              phone: normalizePhone(nomineePhone),
              aadhaarNumber: normalizeAadhaar(nomineeAadhaar),
              relationOther: nomineeRelationOther.trim() || null,
              fatherName: nomineeFatherName.trim() || null,
              motherName: nomineeMotherName.trim() || null,
              spouseName: nomineeSpouseName.trim() || null,
              gender: nomineeGender || null,
              maritalStatus: nomineeMaritalStatus || null,
              occupationDetails: nomineeOccupationDetails.trim() || null,
              panNumber: nomineePan.trim() ? normalizePan(nomineePan) : null,
              addressLine1: nomineeAddressLine1.trim() || null,
              addressLine2: nomineeAddressLine2.trim() || null,
              pincode: nomineePincode.trim() ? normalizePincode(nomineePincode) : null,
            },
          });
      notify.success(t(isEdit ? 'members:messages.updated' : 'members:messages.created'));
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
    <Dialog open={open} onClose={onClose} maxWidth="md" fullWidth>
      <DialogTitle>{t(isEdit ? 'members:actions.edit' : 'members:actions.add')}</DialogTitle>
      <DialogContent>
        <Stack spacing={2} mt={1}>
          {lookupHit?.found &&
            lookupHit.matches.map((m, idx) => (
              <Alert
                key={`${m.memberNumber}-${idx}`}
                severity={m.member?.status === 'BLACKLISTED' ? 'error' : 'warning'}
              >
                <Stack direction="row" spacing={1} alignItems="center" flexWrap="wrap">
                  <span>
                    {t('members:lookup.alreadyMember', {
                      number: m.memberNumber,
                      branch: m.branchName,
                    })}
                  </span>
                  {m.inScope && m.member && (
                    <Button
                      size="small"
                      component={RouterLink}
                      to={`/app/group/members/${m.member.id}`}
                      onClick={onClose}
                    >
                      {t('members:lookup.viewProfile')}
                    </Button>
                  )}
                  {m.member?.status === 'BLACKLISTED' && (
                    <strong>{t('members:lookup.blacklistedWarning')}</strong>
                  )}
                </Stack>
              </Alert>
            ))}

          <Box display="flex" justifyContent="space-between" alignItems="center">
            <Typography variant="subtitle2">{t('members:sections.personal')}</Typography>
            {isEdit && onOpenIdentity && (
              <Can action="member.edit_identity">
                <Button size="small" onClick={onOpenIdentity}>
                  {t('members:actions.changeIdentity')}
                </Button>
              </Can>
            )}
          </Box>

          <Grid container spacing={2}>
            {!isEdit && (
              <Grid size={{ xs: 12, sm: 6 }}>
                <FormControl fullWidth size="small" required error={Boolean(fieldErrors.branchId)}>
                  <InputLabel>{t('members:fields.branch')}</InputLabel>
                  <Select
                    label={t('members:fields.branch')}
                    value={branchId}
                    disabled={Boolean(singleBranchId)}
                    onChange={(e) => setBranchId(e.target.value)}
                  >
                    {branches.map((b) => (
                      <MenuItem key={b.id} value={String(b.id)}>
                        {b.name}
                      </MenuItem>
                    ))}
                  </Select>
                  {fieldErrors.branchId && <FormHelperText>{fieldErrors.branchId}</FormHelperText>}
                </FormControl>
              </Grid>
            )}
            <Grid size={{ xs: 12, sm: 4 }}>
              <TextField
                fullWidth size="small" required={!isEdit} disabled={isEdit}
                label={t('members:fields.firstName')} value={firstName}
                onChange={(e) => setFirstName(e.target.value)}
                error={Boolean(fieldErrors.firstName)} helperText={fieldErrors.firstName}
              />
            </Grid>
            <Grid size={{ xs: 12, sm: 4 }}>
              <TextField
                fullWidth size="small" label={t('members:fields.middleName')}
                value={middleName} onChange={(e) => setMiddleName(e.target.value)}
              />
            </Grid>
            <Grid size={{ xs: 12, sm: 4 }}>
              <TextField
                fullWidth size="small" required={!isEdit} disabled={isEdit}
                label={t('members:fields.lastName')} value={lastName}
                onChange={(e) => setLastName(e.target.value)}
                error={Boolean(fieldErrors.lastName)} helperText={fieldErrors.lastName}
              />
            </Grid>
            <Grid size={{ xs: 12, sm: 4 }}>
              <TextField
                fullWidth size="small" required={!isEdit} disabled={isEdit}
                type="date" slotProps={{ inputLabel: { shrink: true } }}
                label={t('members:fields.dateOfBirth')} value={dateOfBirth}
                onChange={(e) => setDateOfBirth(e.target.value)}
                error={Boolean(fieldErrors.dateOfBirth)} helperText={fieldErrors.dateOfBirth}
              />
            </Grid>
            <Grid size={{ xs: 12, sm: 4 }}>
              <TextField
                fullWidth size="small" required={!isEdit} disabled={isEdit}
                label={t('members:fields.phone')} value={phone}
                onChange={(e) => setPhone(e.target.value)}
                onBlur={() => {
                  if (isValidPhone(phone)) void checkLookup({ phone: normalizePhone(phone) });
                }}
                error={Boolean(fieldErrors.phone)} helperText={fieldErrors.phone}
              />
            </Grid>
            <Grid size={{ xs: 12, sm: 4 }}>
              <TextField
                fullWidth size="small" required={!isEdit} disabled={isEdit}
                label={t('members:fields.aadhaarNumber')} value={aadhaarNumber}
                onChange={(e) => {
                  setAadhaarNumber(e.target.value);
                  if (lookupHit) setLookupHit(null);
                }}
                onBlur={() => {
                  if (isValidAadhaar(aadhaarNumber)) void checkLookup({ aadhaar: normalizeAadhaar(aadhaarNumber) });
                }}
                error={Boolean(fieldErrors.aadhaarNumber)} helperText={fieldErrors.aadhaarNumber}
              />
            </Grid>
            <Grid size={{ xs: 12, sm: 4 }}>
              <TextField
                fullWidth size="small" required={!isEdit} disabled={isEdit}
                label={t('members:fields.panNumber')} value={panNumber}
                onChange={(e) => setPanNumber(e.target.value)}
                error={Boolean(fieldErrors.panNumber)} helperText={fieldErrors.panNumber}
              />
            </Grid>
            <Grid size={{ xs: 12, sm: 4 }}>
              <FormControl fullWidth size="small">
                <InputLabel>{t('members:fields.gender')}</InputLabel>
                <Select label={t('members:fields.gender')} value={gender} onChange={(e) => setGender(e.target.value as MemberGender | '')}>
                  <MenuItem value="">—</MenuItem>
                  <MenuItem value="FEMALE">{t('members:gender.FEMALE')}</MenuItem>
                  <MenuItem value="MALE">{t('members:gender.MALE')}</MenuItem>
                  <MenuItem value="OTHER">{t('members:gender.OTHER')}</MenuItem>
                </Select>
              </FormControl>
            </Grid>
            <Grid size={{ xs: 12, sm: 4 }}>
              <FormControl fullWidth size="small">
                <InputLabel>{t('members:fields.maritalStatus')}</InputLabel>
                <Select label={t('members:fields.maritalStatus')} value={maritalStatus} onChange={(e) => setMaritalStatus(e.target.value as MemberMaritalStatus | '')}>
                  <MenuItem value="">—</MenuItem>
                  <MenuItem value="MARRIED">{t('members:maritalStatus.MARRIED')}</MenuItem>
                  <MenuItem value="SINGLE">{t('members:maritalStatus.SINGLE')}</MenuItem>
                  <MenuItem value="DIVORCED">{t('members:maritalStatus.DIVORCED')}</MenuItem>
                  <MenuItem value="WIDOWED">{t('members:maritalStatus.WIDOWED')}</MenuItem>
                </Select>
              </FormControl>
            </Grid>
          </Grid>

          <Divider />
          <Typography variant="subtitle2">{t('members:sections.family')}</Typography>
          <Grid container spacing={2}>
            <Grid size={{ xs: 12, sm: 4 }}>
              <TextField fullWidth size="small" label={t('members:fields.fatherName')} value={fatherName} onChange={(e) => setFatherName(e.target.value)} />
            </Grid>
            <Grid size={{ xs: 12, sm: 4 }}>
              <TextField fullWidth size="small" label={t('members:fields.motherName')} value={motherName} onChange={(e) => setMotherName(e.target.value)} />
            </Grid>
            <Grid size={{ xs: 12, sm: 4 }}>
              <TextField fullWidth size="small" label={t('members:fields.spouseName')} value={spouseName} onChange={(e) => setSpouseName(e.target.value)} />
            </Grid>
            <Grid size={{ xs: 12, sm: 4 }}>
              <TextField fullWidth size="small" label={t('members:fields.religion')} value={religion} onChange={(e) => setReligion(e.target.value)} />
            </Grid>
            <Grid size={{ xs: 12, sm: 4 }}>
              <TextField fullWidth size="small" label={t('members:fields.category')} value={category} onChange={(e) => setCategory(e.target.value)} />
            </Grid>
            <Grid size={{ xs: 12, sm: 4 }}>
              <TextField fullWidth size="small" label={t('members:fields.subCaste')} value={subCaste} onChange={(e) => setSubCaste(e.target.value)} />
            </Grid>
          </Grid>

          <Divider />
          <Typography variant="subtitle2">{t('members:sections.address')}</Typography>
          <Grid container spacing={2}>
            <Grid size={{ xs: 12, sm: 5 }}>
              <TextField
                fullWidth size="small" required={!isEdit}
                label={t('members:fields.presentAddressLine1')} value={presentAddressLine1}
                onChange={(e) => setPresentAddressLine1(e.target.value)}
                error={Boolean(fieldErrors.presentAddressLine1)} helperText={fieldErrors.presentAddressLine1}
              />
            </Grid>
            <Grid size={{ xs: 12, sm: 4 }}>
              <TextField fullWidth size="small" label={t('members:fields.presentAddressLine2')} value={presentAddressLine2} onChange={(e) => setPresentAddressLine2(e.target.value)} />
            </Grid>
            <Grid size={{ xs: 12, sm: 3 }}>
              <TextField
                fullWidth size="small" required={!isEdit}
                label={t('members:fields.presentPincode')} value={presentPincode}
                onChange={(e) => setPresentPincode(e.target.value)}
                error={Boolean(fieldErrors.presentPincode)} helperText={fieldErrors.presentPincode}
              />
            </Grid>
            <Grid size={{ xs: 12, sm: 5 }}>
              <TextField fullWidth size="small" label={t('members:fields.permanentAddressLine1')} value={permanentAddressLine1} onChange={(e) => setPermanentAddressLine1(e.target.value)} />
            </Grid>
            <Grid size={{ xs: 12, sm: 4 }}>
              <TextField fullWidth size="small" label={t('members:fields.permanentAddressLine2')} value={permanentAddressLine2} onChange={(e) => setPermanentAddressLine2(e.target.value)} />
            </Grid>
            <Grid size={{ xs: 12, sm: 3 }}>
              <TextField
                fullWidth size="small" label={t('members:fields.permanentPincode')} value={permanentPincode}
                onChange={(e) => setPermanentPincode(e.target.value)}
                error={Boolean(fieldErrors.permanentPincode)} helperText={fieldErrors.permanentPincode}
              />
            </Grid>
            <Grid size={{ xs: 12, sm: 4 }}>
              <TextField fullWidth size="small" label={t('members:fields.houseType')} value={houseType} onChange={(e) => setHouseType(e.target.value)} />
            </Grid>
            <Grid size={{ xs: 12, sm: 4 }}>
              <TextField fullWidth size="small" type="number" label={t('members:fields.yearsAtAddress')} value={yearsAtAddress} onChange={(e) => setYearsAtAddress(e.target.value)} />
            </Grid>
          </Grid>

          <Divider />
          <Typography variant="subtitle2">{t('members:sections.occupation')}</Typography>
          <Grid container spacing={2}>
            <Grid size={{ xs: 12, sm: 4 }}>
              <FormControl fullWidth size="small">
                <InputLabel>{t('members:fields.occupation')}</InputLabel>
                <Select label={t('members:fields.occupation')} value={occupation} onChange={(e) => setOccupation(e.target.value)}>
                  <MenuItem value="">—</MenuItem>
                  {occupations.map((o) => (
                    <MenuItem key={o.code} value={o.code}>{o.label}</MenuItem>
                  ))}
                </Select>
              </FormControl>
            </Grid>
            <Grid size={{ xs: 12, sm: 4 }}>
              <TextField fullWidth size="small" label={t('members:fields.occupationDetails')} value={occupationDetails} onChange={(e) => setOccupationDetails(e.target.value)} />
            </Grid>
            <Grid size={{ xs: 12, sm: 4 }}>
              <TextField fullWidth size="small" type="number" label={t('members:fields.monthlyIncome')} value={monthlyIncome} onChange={(e) => setMonthlyIncome(e.target.value)} />
            </Grid>
          </Grid>

          <Divider />
          <Typography variant="subtitle2">{t('members:sections.nominee')}</Typography>
          <Grid container spacing={2}>
            <Grid size={{ xs: 12, sm: 4 }}>
              <TextField
                fullWidth size="small" required={!isEdit}
                label={t('members:fields.nomineeName')} value={nomineeName}
                onChange={(e) => setNomineeName(e.target.value)}
                error={Boolean(fieldErrors['nominee.name'])} helperText={fieldErrors['nominee.name']}
              />
            </Grid>
            <Grid size={{ xs: 12, sm: 4 }}>
              <FormControl fullWidth size="small" required={!isEdit} error={Boolean(fieldErrors['nominee.relation'])}>
                <InputLabel>{t('members:fields.nomineeRelation')}</InputLabel>
                <Select label={t('members:fields.nomineeRelation')} value={nomineeRelation} onChange={(e) => setNomineeRelation(e.target.value)}>
                  {relations.map((r) => (
                    <MenuItem key={r.code} value={r.code}>{r.label}</MenuItem>
                  ))}
                </Select>
              </FormControl>
            </Grid>
            <Grid size={{ xs: 12, sm: 4 }}>
              <TextField fullWidth size="small" label={t('members:fields.nomineeRelationOther')} value={nomineeRelationOther} onChange={(e) => setNomineeRelationOther(e.target.value)} />
            </Grid>
            <Grid size={{ xs: 12, sm: 4 }}>
              <TextField
                fullWidth size="small" required={!isEdit} type="date" slotProps={{ inputLabel: { shrink: true } }}
                label={t('members:fields.nomineeDob')} value={nomineeDob}
                onChange={(e) => setNomineeDob(e.target.value)}
                error={Boolean(fieldErrors['nominee.dateOfBirth'])} helperText={fieldErrors['nominee.dateOfBirth']}
              />
            </Grid>
            <Grid size={{ xs: 12, sm: 4 }}>
              <TextField
                fullWidth size="small" required={!isEdit}
                label={t('members:fields.nomineePhone')} value={nomineePhone}
                onChange={(e) => setNomineePhone(e.target.value)}
                error={Boolean(fieldErrors['nominee.phone'])} helperText={fieldErrors['nominee.phone']}
              />
            </Grid>
            {!isEdit && (
              <>
                <Grid size={{ xs: 12, sm: 4 }}>
                  <TextField
                    fullWidth size="small" required
                    label={t('members:fields.nomineeAadhaar')} value={nomineeAadhaar}
                    onChange={(e) => setNomineeAadhaar(e.target.value)}
                    error={Boolean(fieldErrors['nominee.aadhaarNumber'])} helperText={fieldErrors['nominee.aadhaarNumber']}
                  />
                </Grid>
                <Grid size={{ xs: 12, sm: 4 }}>
                  <TextField
                    fullWidth size="small"
                    label={t('members:fields.nomineePan')} value={nomineePan}
                    onChange={(e) => setNomineePan(e.target.value)}
                    error={Boolean(fieldErrors['nominee.panNumber'])} helperText={fieldErrors['nominee.panNumber']}
                  />
                </Grid>
              </>
            )}
            <Grid size={{ xs: 12, sm: 4 }}>
              <TextField fullWidth size="small" label={t('members:fields.fatherName')} value={nomineeFatherName} onChange={(e) => setNomineeFatherName(e.target.value)} />
            </Grid>
            <Grid size={{ xs: 12, sm: 4 }}>
              <TextField fullWidth size="small" label={t('members:fields.motherName')} value={nomineeMotherName} onChange={(e) => setNomineeMotherName(e.target.value)} />
            </Grid>
            <Grid size={{ xs: 12, sm: 4 }}>
              <TextField fullWidth size="small" label={t('members:fields.spouseName')} value={nomineeSpouseName} onChange={(e) => setNomineeSpouseName(e.target.value)} />
            </Grid>
            <Grid size={{ xs: 12, sm: 4 }}>
              <FormControl fullWidth size="small">
                <InputLabel>{t('members:fields.gender')}</InputLabel>
                <Select label={t('members:fields.gender')} value={nomineeGender} onChange={(e) => setNomineeGender(e.target.value as MemberGender | '')}>
                  <MenuItem value="">—</MenuItem>
                  <MenuItem value="FEMALE">{t('members:gender.FEMALE')}</MenuItem>
                  <MenuItem value="MALE">{t('members:gender.MALE')}</MenuItem>
                  <MenuItem value="OTHER">{t('members:gender.OTHER')}</MenuItem>
                </Select>
              </FormControl>
            </Grid>
            <Grid size={{ xs: 12, sm: 4 }}>
              <FormControl fullWidth size="small">
                <InputLabel>{t('members:fields.maritalStatus')}</InputLabel>
                <Select label={t('members:fields.maritalStatus')} value={nomineeMaritalStatus} onChange={(e) => setNomineeMaritalStatus(e.target.value as MemberMaritalStatus | '')}>
                  <MenuItem value="">—</MenuItem>
                  <MenuItem value="MARRIED">{t('members:maritalStatus.MARRIED')}</MenuItem>
                  <MenuItem value="SINGLE">{t('members:maritalStatus.SINGLE')}</MenuItem>
                  <MenuItem value="DIVORCED">{t('members:maritalStatus.DIVORCED')}</MenuItem>
                  <MenuItem value="WIDOWED">{t('members:maritalStatus.WIDOWED')}</MenuItem>
                </Select>
              </FormControl>
            </Grid>
            <Grid size={{ xs: 12, sm: 4 }}>
              <TextField fullWidth size="small" label={t('members:fields.occupationDetails')} value={nomineeOccupationDetails} onChange={(e) => setNomineeOccupationDetails(e.target.value)} />
            </Grid>
            <Grid size={{ xs: 12, sm: 5 }}>
              <TextField fullWidth size="small" label={t('members:fields.nomineeAddressLine1')} value={nomineeAddressLine1} onChange={(e) => setNomineeAddressLine1(e.target.value)} />
            </Grid>
            <Grid size={{ xs: 12, sm: 4 }}>
              <TextField fullWidth size="small" label={t('members:fields.nomineeAddressLine2')} value={nomineeAddressLine2} onChange={(e) => setNomineeAddressLine2(e.target.value)} />
            </Grid>
            <Grid size={{ xs: 12, sm: 3 }}>
              <TextField
                fullWidth size="small" label={t('members:fields.nomineePincode')} value={nomineePincode}
                onChange={(e) => setNomineePincode(e.target.value)}
                error={Boolean(fieldErrors['nominee.pincode'])} helperText={fieldErrors['nominee.pincode']}
              />
            </Grid>
          </Grid>
        </Stack>
      </DialogContent>
      <DialogActions>
        <Button onClick={onClose}>{t('members:actions.cancel')}</Button>
        <Button
          variant="contained"
          disabled={saving || hasAadhaarConflict}
          onClick={() => void handleSave()}
        >
          {t('members:actions.save')}
        </Button>
      </DialogActions>
    </Dialog>
  );
}
