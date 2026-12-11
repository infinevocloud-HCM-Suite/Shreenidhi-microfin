import { useEffect, useMemo, useState, type FormEvent } from 'react';
import {
  Alert,
  Button,
  Chip,
  Dialog,
  DialogActions,
  DialogContent,
  DialogTitle,
  FormControl,
  FormControlLabel,
  FormHelperText,
  FormLabel,
  InputLabel,
  ListSubheader,
  MenuItem,
  Radio,
  RadioGroup,
  Select,
  Stack,
  TextField,
} from '@mui/material';
import { useTranslation } from 'react-i18next';
import { useDispatch, useSelector } from 'react-redux';
import type { AppDispatch, RootState } from '../../../app/store';
import type {
  BranchView,
  LocationOption,
  LocationRegionOption,
  RoleLoanType,
} from '../../../shared/api/types';
import { showNotification } from '../../../shared/notifications/notificationsSlice';
import { Can } from '../auth/Can';
import { BranchUsersPanel } from './BranchUsersPanel';
import { ConfirmLocationDialog } from './ConfirmLocationDialog';
import { locationsApi } from './locationsApi';
import {
  collapseName,
  isBranchTypeNarrowing,
  mapLocationApiError,
  normaliseCodeInput,
  validateAddress,
  validateCode,
  validateName,
  validatePhone,
  validatePrefix,
} from './locationValidation';
import type { DialogMode } from './StateDialog';

interface BranchDialogProps {
  open: boolean;
  mode: DialogMode;
  branch: BranchView | null;
  stateOptions: LocationOption[];
  regionOptions: LocationRegionOption[];
  onModeChange: (next: DialogMode) => void;
  onClose: () => void;
  onSaved: () => void;
}

export function BranchDialog({
  open,
  mode,
  branch,
  stateOptions,
  regionOptions,
  onModeChange,
  onClose,
  onSaved,
}: BranchDialogProps) {
  const { t } = useTranslation(['locations', 'errors']);
  const dispatch = useDispatch<AppDispatch>();
  const callerBranchIds = useSelector((s: RootState) => s.auth.user?.branchIds ?? []);

  const [code, setCode] = useState('');
  const [name, setName] = useState('');
  const [regionId, setRegionId] = useState<number | ''>('');
  const [branchType, setBranchType] = useState<RoleLoanType>('BOTH');
  const [address, setAddress] = useState('');
  const [phone, setPhone] = useState('');
  const [receiptPrefix, setReceiptPrefix] = useState('');
  const [fieldErrors, setFieldErrors] = useState<Record<string, string>>({});
  const [pageError, setPageError] = useState<string | null>(null);
  const [saving, setSaving] = useState(false);
  const [confirmKind, setConfirmKind] = useState<'deactivate' | 'activate' | null>(null);

  useEffect(() => {
    if (!open) return;
    setCode(branch?.code ?? '');
    setName(branch?.name ?? '');
    setRegionId(branch?.regionId ?? '');
    setBranchType(branch?.branchType ?? 'BOTH');
    setAddress(branch?.address ?? '');
    setPhone(branch?.phone ?? '');
    setReceiptPrefix(branch?.receiptPrefix ?? '');
    setFieldErrors({});
    setPageError(null);
    setConfirmKind(null);
  }, [open, branch, mode]);

  const isView = mode === 'view';
  const isNew = mode === 'new';

  const groupedRegions = useMemo(() => {
    const byState = new Map<number, LocationRegionOption[]>();
    for (const r of regionOptions) {
      const list = byState.get(r.stateId) ?? [];
      list.push(r);
      byState.set(r.stateId, list);
    }
    return stateOptions
      .map((s) => ({ state: s, regions: byState.get(s.id) ?? [] }))
      .filter((group) => group.regions.length > 0);
  }, [stateOptions, regionOptions]);

  const hasCurrentRegion =
    branch != null && regionOptions.some((r) => r.id === branch.regionId);
  const showNarrowingWarning =
    mode === 'edit' && branch != null && isBranchTypeNarrowing(branch.branchType, branchType);

  async function handleSubmit(e: FormEvent) {
    e.preventDefault();
    if (isView) return;

    const nextErrors: Record<string, string> = {};
    if (isNew) {
      const codeErr = validateCode(code, t);
      if (codeErr) nextErrors.code = codeErr;
    }
    const nameErr = validateName(name, t);
    if (nameErr) nextErrors.name = nameErr;
    if (regionId === '') nextErrors.regionId = t('locations:validation.regionRequired');
    const addrErr = validateAddress(address, t);
    if (addrErr) nextErrors.address = addrErr;
    const phoneErr = validatePhone(phone, t);
    if (phoneErr) nextErrors.phone = phoneErr;
    const prefixErr = validatePrefix(receiptPrefix, t);
    if (prefixErr) nextErrors.receiptPrefix = prefixErr;

    if (Object.keys(nextErrors).length > 0) {
      setFieldErrors(nextErrors);
      return;
    }

    setSaving(true);
    setFieldErrors({});
    setPageError(null);

    const trimmedAddress = address.trim() || null;
    const compactPhone = phone.trim() ? phone.trim().replace(/\s+/g, '') : null;
    const cleanPrefix = receiptPrefix.trim().toUpperCase() || null;

    try {
      if (isNew) {
        await locationsApi.createBranch({
          code: code.trim().toUpperCase(),
          name: collapseName(name),
          regionId: Number(regionId),
          branchType,
          address: trimmedAddress,
          phone: compactPhone,
          receiptPrefix: cleanPrefix,
        });
        dispatch(showNotification({ severity: 'success', message: t('locations:messages.branchCreated') }));
      } else if (branch) {
        await locationsApi.updateBranch(branch.id, {
          name: collapseName(name),
          regionId: Number(regionId),
          branchType,
          address: trimmedAddress,
          phone: compactPhone,
          receiptPrefix: cleanPrefix,
        });
        dispatch(showNotification({ severity: 'success', message: t('locations:messages.branchUpdated') }));
      }
      onSaved();
      onClose();
    } catch (err) {
      const mapped = mapLocationApiError(err, t);
      setFieldErrors(mapped.fieldErrors);
      setPageError(mapped.pageError);
    } finally {
      setSaving(false);
    }
  }

  async function handleStatusConfirm() {
    if (!branch || !confirmKind) return;
    setSaving(true);
    setPageError(null);
    try {
      if (confirmKind === 'deactivate') {
        await locationsApi.deactivateBranch(branch.id);
        dispatch(showNotification({ severity: 'success', message: t('locations:messages.branchDeactivated') }));
      } else {
        await locationsApi.activateBranch(branch.id);
        dispatch(showNotification({ severity: 'success', message: t('locations:messages.branchReactivated') }));
      }
      setConfirmKind(null);
      onSaved();
      onClose();
    } catch (err) {
      const mapped = mapLocationApiError(err, t);
      setPageError(mapped.pageError);
      setConfirmKind(null);
    } finally {
      setSaving(false);
    }
  }

  const deactivateMessage = useMemo(() => {
    if (!branch) return '';
    const base =
      branch.activeUsers > 0
        ? t('locations:dialogs.deactivateBranchUsers', { count: branch.activeUsers })
        : t('locations:dialogs.deactivateBranchSimple', { name: branch.name });
    return callerBranchIds.includes(branch.id)
      ? `${base} ${t('locations:dialogs.deactivateBranchSelf')}`
      : base;
  }, [branch, callerBranchIds, t]);

  const title = isNew
    ? t('locations:dialogs.newBranch')
    : isView
      ? t('locations:dialogs.viewBranch')
      : t('locations:dialogs.editBranch');

  return (
    <>
      <Dialog open={open} onClose={saving ? undefined : onClose} maxWidth="sm" fullWidth>
        <form onSubmit={handleSubmit} noValidate>
          <DialogTitle>
            <Stack direction="row" alignItems="center" justifyContent="space-between" spacing={1}>
              <span>{title}</span>
              {branch && (
                <Chip
                  size="small"
                  color={branch.active ? 'success' : 'default'}
                  label={branch.active ? t('locations:status.active') : t('locations:status.inactive')}
                />
              )}
            </Stack>
          </DialogTitle>
          <DialogContent>
            <Stack spacing={2} sx={{ mt: 0.5 }}>
              {pageError && <Alert severity="error">{pageError}</Alert>}
              <Stack direction={{ xs: 'column', sm: 'row' }} spacing={2}>
                <TextField
                  label={t('locations:fields.code')}
                  value={code}
                  onChange={(e) => {
                    setCode(normaliseCodeInput(e.target.value));
                    setFieldErrors((prev) => ({ ...prev, code: '' }));
                  }}
                  disabled={!isNew || saving}
                  required={isNew}
                  error={Boolean(fieldErrors.code)}
                  helperText={
                    fieldErrors.code ||
                    (isNew ? t('locations:fields.codeHintBranch') : t('locations:fields.codeHintImmutable'))
                  }
                  inputProps={{ maxLength: 10 }}
                  fullWidth
                />
                <TextField
                  label={t('locations:fields.name')}
                  value={name}
                  onChange={(e) => {
                    setName(e.target.value);
                    setFieldErrors((prev) => ({ ...prev, name: '' }));
                  }}
                  disabled={isView || saving}
                  required={!isView}
                  error={Boolean(fieldErrors.name)}
                  helperText={fieldErrors.name}
                  inputProps={{ maxLength: 80 }}
                  fullWidth
                />
              </Stack>

              <FormControl fullWidth error={Boolean(fieldErrors.regionId)} disabled={isView || saving}>
                <InputLabel id="branch-region-label">{t('locations:fields.region')}</InputLabel>
                <Select
                  labelId="branch-region-label"
                  label={t('locations:fields.region')}
                  value={regionId}
                  onChange={(e) => {
                    const raw = String(e.target.value);
                    setRegionId(raw === '' ? '' : Number(raw));
                    setFieldErrors((prev) => ({ ...prev, regionId: '' }));
                  }}
                >
                  {!hasCurrentRegion && branch && (
                    <MenuItem value={branch.regionId} disabled>
                      {branch.stateName} / {branch.regionName} ({t('locations:status.parentInactive')})
                    </MenuItem>
                  )}
                  {groupedRegions.flatMap((group) => [
                    <ListSubheader key={`state-${group.state.id}`}>{group.state.name}</ListSubheader>,
                    ...group.regions.map((r) => (
                      <MenuItem key={r.id} value={r.id}>
                        {r.name}
                      </MenuItem>
                    )),
                  ])}
                </Select>
                {fieldErrors.regionId && <FormHelperText>{fieldErrors.regionId}</FormHelperText>}
              </FormControl>

              <FormControl error={Boolean(fieldErrors.branchType)} disabled={isView || saving}>
                <FormLabel>{t('locations:fields.branchType')}</FormLabel>
                <RadioGroup
                  row
                  value={branchType}
                  onChange={(e) => {
                    setBranchType(e.target.value as RoleLoanType);
                    setFieldErrors((prev) => ({ ...prev, branchType: '' }));
                  }}
                >
                  <FormControlLabel
                    value="BUSINESS"
                    control={<Radio />}
                    label={t('locations:branchTypes.BUSINESS')}
                  />
                  <FormControlLabel
                    value="GROUP"
                    control={<Radio />}
                    label={t('locations:branchTypes.GROUP')}
                  />
                  <FormControlLabel
                    value="BOTH"
                    control={<Radio />}
                    label={t('locations:branchTypes.BOTH')}
                  />
                </RadioGroup>
                {fieldErrors.branchType && <FormHelperText>{fieldErrors.branchType}</FormHelperText>}
              </FormControl>

              {showNarrowingWarning && (
                <Alert severity="warning">{t('locations:dialogs.narrowTypeWarning')}</Alert>
              )}

              <TextField
                label={t('locations:fields.address')}
                value={address}
                onChange={(e) => {
                  setAddress(e.target.value);
                  setFieldErrors((prev) => ({ ...prev, address: '' }));
                }}
                disabled={isView || saving}
                error={Boolean(fieldErrors.address)}
                helperText={fieldErrors.address}
                inputProps={{ maxLength: 255 }}
                fullWidth
              />

              <Stack direction={{ xs: 'column', sm: 'row' }} spacing={2}>
                <TextField
                  label={t('locations:fields.phone')}
                  value={phone}
                  onChange={(e) => {
                    setPhone(e.target.value);
                    setFieldErrors((prev) => ({ ...prev, phone: '' }));
                  }}
                  disabled={isView || saving}
                  error={Boolean(fieldErrors.phone)}
                  helperText={fieldErrors.phone}
                  inputProps={{ maxLength: 15 }}
                  fullWidth
                />
                <TextField
                  label={t('locations:fields.receiptPrefix')}
                  value={receiptPrefix}
                  onChange={(e) => {
                    setReceiptPrefix(normaliseCodeInput(e.target.value));
                    setFieldErrors((prev) => ({ ...prev, receiptPrefix: '' }));
                  }}
                  disabled={isView || saving}
                  error={Boolean(fieldErrors.receiptPrefix)}
                  helperText={fieldErrors.receiptPrefix || t('locations:fields.receiptPrefixHint')}
                  inputProps={{ maxLength: 10 }}
                  fullWidth
                />
              </Stack>

              {isView && branch && <BranchUsersPanel branch={branch} onNavigate={onClose} />}
            </Stack>
          </DialogContent>
          <DialogActions sx={{ justifyContent: 'space-between', px: 3, pb: 2 }}>
            <div>
              {mode === 'edit' && branch && (
                <Can action="location.edit">
                  {branch.active ? (
                    <Button
                      type="button"
                      color="error"
                      onClick={() => setConfirmKind('deactivate')}
                      disabled={saving}
                    >
                      {t('locations:actions.deactivate')}
                    </Button>
                  ) : (
                    <Button
                      type="button"
                      color="primary"
                      onClick={() => setConfirmKind('activate')}
                      disabled={saving}
                    >
                      {t('locations:actions.reactivate')}
                    </Button>
                  )}
                </Can>
              )}
            </div>
            <Stack direction="row" spacing={1}>
              <Button type="button" onClick={onClose} disabled={saving}>
                {isView ? t('locations:actions.close') : t('locations:actions.cancel')}
              </Button>
              {isView ? (
                <Can action="location.edit">
                  <Button type="button" variant="contained" onClick={() => onModeChange('edit')}>
                    {t('locations:actions.edit')}
                  </Button>
                </Can>
              ) : (
                <Button type="submit" variant="contained" disabled={saving}>
                  {t('locations:actions.save')}
                </Button>
              )}
            </Stack>
          </DialogActions>
        </form>
      </Dialog>

      <ConfirmLocationDialog
        open={confirmKind !== null}
        title={
          confirmKind === 'deactivate'
            ? t('locations:dialogs.deactivateBranchTitle')
            : t('locations:dialogs.reactivateTitle')
        }
        message={
          confirmKind === 'deactivate'
            ? deactivateMessage
            : t('locations:dialogs.reactivateMessage', { name: branch?.name ?? '' })
        }
        confirmLabel={
          confirmKind === 'deactivate'
            ? t('locations:actions.deactivate')
            : t('locations:actions.reactivate')
        }
        confirmColor={confirmKind === 'deactivate' ? 'error' : 'primary'}
        busy={saving}
        onCancel={() => setConfirmKind(null)}
        onConfirm={handleStatusConfirm}
      />
    </>
  );
}
