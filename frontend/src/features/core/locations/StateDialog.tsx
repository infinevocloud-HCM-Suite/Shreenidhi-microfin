import { useEffect, useState, type FormEvent } from 'react';
import {
  Alert,
  Button,
  Chip,
  Dialog,
  DialogActions,
  DialogContent,
  DialogTitle,
  Stack,
  TextField,
} from '@mui/material';
import { useTranslation } from 'react-i18next';
import { useDispatch } from 'react-redux';
import type { AppDispatch } from '../../../app/store';
import type { StateView } from '../../../shared/api/types';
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

export type DialogMode = 'new' | 'edit' | 'view';

interface StateDialogProps {
  open: boolean;
  mode: DialogMode;
  state: StateView | null;
  onModeChange: (next: DialogMode) => void;
  onClose: () => void;
  onSaved: () => void;
}

export function StateDialog({
  open,
  mode,
  state,
  onModeChange,
  onClose,
  onSaved,
}: StateDialogProps) {
  const { t } = useTranslation(['locations', 'errors']);
  const dispatch = useDispatch<AppDispatch>();

  const [code, setCode] = useState('');
  const [name, setName] = useState('');
  const [fieldErrors, setFieldErrors] = useState<Record<string, string>>({});
  const [pageError, setPageError] = useState<string | null>(null);
  const [saving, setSaving] = useState(false);
  const [confirmKind, setConfirmKind] = useState<'deactivate' | 'activate' | null>(null);

  useEffect(() => {
    if (!open) return;
    setCode(state?.code ?? '');
    setName(state?.name ?? '');
    setFieldErrors({});
    setPageError(null);
    setConfirmKind(null);
  }, [open, state, mode]);

  const isView = mode === 'view';
  const isNew = mode === 'new';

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

    if (Object.keys(nextErrors).length > 0) {
      setFieldErrors(nextErrors);
      return;
    }

    setSaving(true);
    setFieldErrors({});
    setPageError(null);
    try {
      if (isNew) {
        await locationsApi.createState({
          code: code.trim().toUpperCase(),
          name: collapseName(name),
        });
        dispatch(showNotification({ severity: 'success', message: t('locations:messages.stateCreated') }));
      } else if (state) {
        await locationsApi.updateState(state.id, { name: collapseName(name) });
        dispatch(showNotification({ severity: 'success', message: t('locations:messages.stateUpdated') }));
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
    if (!state || !confirmKind) return;
    setSaving(true);
    setPageError(null);
    try {
      if (confirmKind === 'deactivate') {
        await locationsApi.deactivateState(state.id);
        dispatch(showNotification({ severity: 'success', message: t('locations:messages.stateDeactivated') }));
      } else {
        await locationsApi.activateState(state.id);
        dispatch(showNotification({ severity: 'success', message: t('locations:messages.stateReactivated') }));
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
    ? t('locations:dialogs.newState')
    : isView
      ? t('locations:dialogs.viewState')
      : t('locations:dialogs.editState');

  return (
    <>
      <Dialog open={open} onClose={saving ? undefined : onClose} maxWidth="xs" fullWidth>
        <form onSubmit={handleSubmit} noValidate>
          <DialogTitle>
            <Stack direction="row" alignItems="center" justifyContent="space-between" spacing={1}>
              <span>{title}</span>
              {state && (
                <Chip
                  size="small"
                  color={state.active ? 'success' : 'default'}
                  label={state.active ? t('locations:status.active') : t('locations:status.inactive')}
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
                  (isNew ? t('locations:fields.codeHintState') : t('locations:fields.codeHintImmutable'))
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
          </DialogContent>
          <DialogActions sx={{ justifyContent: 'space-between', px: 3, pb: 2 }}>
            <div>
              {mode === 'edit' && state && (
                <Can action="location.edit">
                  {state.active ? (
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
            ? t('locations:dialogs.deactivateStateTitle')
            : t('locations:dialogs.reactivateTitle')
        }
        warning={
          confirmKind === 'deactivate' && state && state.activeRegions > 0
            ? t('locations:dialogs.deactivateStateBlocked')
            : null
        }
        message={
          confirmKind === 'deactivate'
            ? t('locations:dialogs.deactivateStateMessage', { name: state?.name ?? '' })
            : t('locations:dialogs.reactivateMessage', { name: state?.name ?? '' })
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
