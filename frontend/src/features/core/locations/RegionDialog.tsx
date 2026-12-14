import { useEffect, useState, type FormEvent } from 'react';
import {
  Alert,
  Button,
  Chip,
  Dialog,
  DialogActions,
  DialogContent,
  DialogTitle,
  FormControl,
  FormHelperText,
  InputLabel,
  MenuItem,
  Select,
  Stack,
  TextField,
} from '@mui/material';
import { useTranslation } from 'react-i18next';
import { useDispatch } from 'react-redux';
import type { AppDispatch } from '../../../app/store';
import type { LocationOption, RegionView } from '../../../shared/api/types';
import { showNotification } from '../../../shared/notifications/notificationsSlice';
import { Can } from '../auth/Can';
import { ConfirmLocationDialog } from './ConfirmLocationDialog';
import { locationsApi } from './locationsApi';
import {
  collapseName,
  mapLocationApiError,
  normaliseCodeInput,
  validateCode,
  validateName,
} from './locationValidation';
import type { DialogMode } from './StateDialog';

interface RegionDialogProps {
  open: boolean;
  mode: DialogMode;
  region: RegionView | null;
  stateOptions: LocationOption[];
  onModeChange: (next: DialogMode) => void;
  onClose: () => void;
  onSaved: () => void;
}

export function RegionDialog({
  open,
  mode,
  region,
  stateOptions,
  onModeChange,
  onClose,
  onSaved,
}: RegionDialogProps) {
  const { t } = useTranslation(['locations', 'errors']);
  const dispatch = useDispatch<AppDispatch>();

  const [code, setCode] = useState('');
  const [name, setName] = useState('');
  const [stateId, setStateId] = useState<number | ''>('');
  const [fieldErrors, setFieldErrors] = useState<Record<string, string>>({});
  const [pageError, setPageError] = useState<string | null>(null);
  const [saving, setSaving] = useState(false);
  const [confirmKind, setConfirmKind] = useState<'deactivate' | 'activate' | null>(null);

  useEffect(() => {
    if (!open) return;
    setCode(region?.code ?? '');
    setName(region?.name ?? '');
    setStateId(region?.stateId ?? '');
    setFieldErrors({});
    setPageError(null);
    setConfirmKind(null);
  }, [open, region, mode]);

  const isView = mode === 'view';
  const isNew = mode === 'new';

  const hasCurrentStateInOptions =
    region != null && stateOptions.some((s) => s.id === region.stateId);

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
    if (stateId === '') nextErrors.stateId = t('locations:validation.stateRequired');

    if (Object.keys(nextErrors).length > 0) {
      setFieldErrors(nextErrors);
      return;
    }

    setSaving(true);
    setFieldErrors({});
    setPageError(null);
    try {
      if (isNew) {
        await locationsApi.createRegion({
          code: code.trim().toUpperCase(),
          name: collapseName(name),
          stateId: Number(stateId),
        });
        dispatch(showNotification({ severity: 'success', message: t('locations:messages.regionCreated') }));
      } else if (region) {
        await locationsApi.updateRegion(region.id, {
          name: collapseName(name),
          stateId: Number(stateId),
        });
        dispatch(showNotification({ severity: 'success', message: t('locations:messages.regionUpdated') }));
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
    if (!region || !confirmKind) return;
    setSaving(true);
    setPageError(null);
    try {
      if (confirmKind === 'deactivate') {
        await locationsApi.deactivateRegion(region.id);
        dispatch(showNotification({ severity: 'success', message: t('locations:messages.regionDeactivated') }));
      } else {
        await locationsApi.activateRegion(region.id);
        dispatch(showNotification({ severity: 'success', message: t('locations:messages.regionReactivated') }));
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

  const title = isNew
    ? t('locations:dialogs.newRegion')
    : isView
      ? t('locations:dialogs.viewRegion')
      : t('locations:dialogs.editRegion');

  return (
    <>
      <Dialog open={open} onClose={saving ? undefined : onClose} maxWidth="xs" fullWidth>
        <form onSubmit={handleSubmit} noValidate>
          <DialogTitle>
            <Stack direction="row" alignItems="center" justifyContent="space-between" spacing={1}>
              <span>{title}</span>
              {region && (
                <Chip
                  size="small"
                  color={region.active ? 'success' : 'default'}
                  label={region.active ? t('locations:status.active') : t('locations:status.inactive')}
                />
              )}
            </Stack>
          </DialogTitle>
          <DialogContent>
            <Stack spacing={2} sx={{ mt: 0.5 }}>
              {pageError && <Alert severity="error">{pageError}</Alert>}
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
                  (isNew ? t('locations:fields.codeHintRegion') : t('locations:fields.codeHintImmutable'))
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
              <FormControl fullWidth error={Boolean(fieldErrors.stateId)} disabled={isView || saving}>
                <InputLabel id="region-state-label">{t('locations:fields.state')}</InputLabel>
                <Select
                  labelId="region-state-label"
                  label={t('locations:fields.state')}
                  value={stateId}
                  onChange={(e) => {
                    const raw = String(e.target.value);
                    setStateId(raw === '' ? '' : Number(raw));
                    setFieldErrors((prev) => ({ ...prev, stateId: '' }));
                  }}
                >
                  {!hasCurrentStateInOptions && region && (
                    <MenuItem value={region.stateId} disabled>
                      {region.stateName} ({t('locations:status.parentInactive')})
                    </MenuItem>
                  )}
                  {stateOptions.map((s) => (
                    <MenuItem key={s.id} value={s.id}>
                      {s.name}
                    </MenuItem>
                  ))}
                </Select>
                {fieldErrors.stateId && <FormHelperText>{fieldErrors.stateId}</FormHelperText>}
              </FormControl>
            </Stack>
          </DialogContent>
          <DialogActions sx={{ justifyContent: 'space-between', px: 3, pb: 2 }}>
            <div>
              {mode === 'edit' && region && (
                <Can action="location.edit">
                  {region.active ? (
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
            ? t('locations:dialogs.deactivateRegionTitle')
            : t('locations:dialogs.reactivateTitle')
        }
        warning={
          confirmKind === 'deactivate' && region && region.activeBranches > 0
            ? t('locations:dialogs.deactivateRegionBlocked')
            : null
        }
        message={
          confirmKind === 'deactivate'
            ? t('locations:dialogs.deactivateRegionMessage', { name: region?.name ?? '' })
            : t('locations:dialogs.reactivateMessage', { name: region?.name ?? '' })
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
