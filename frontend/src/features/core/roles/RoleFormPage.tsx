import { useCallback, useEffect, useMemo, useState, type FormEvent } from 'react';
import ArrowBackIcon from '@mui/icons-material/ArrowBack';
import EditIcon from '@mui/icons-material/Edit';
import {
  Alert,
  Box,
  Button,
  Card,
  CardContent,
  Chip,
  Dialog,
  DialogActions,
  DialogContent,
  DialogTitle,
  FormControl,
  FormControlLabel,
  FormLabel,
  LinearProgress,
  Radio,
  RadioGroup,
  Stack,
  Switch,
  TextField,
  Typography,
} from '@mui/material';
import { useTranslation } from 'react-i18next';
import { useDispatch } from 'react-redux';
import { useNavigate, useParams } from 'react-router';
import type { AppDispatch } from '../../../app/store';
import { toApiError } from '../../../shared/api/client';
import { resolveErrorMessage } from '../../../shared/api/errorMessage';
import type { ApiFieldError, RoleLoanType } from '../../../shared/api/types';
import { showNotification } from '../../../shared/notifications/notificationsSlice';
import { Can } from '../auth/Can';
import { PermissionTreePicker } from './PermissionTreePicker';
import { PhoneBarEditor } from './PhoneBarEditor';
import {
  countIncompatibleGrants,
  flattenNodes,
  removeIncompatibleGrants,
  toGrantPayload,
} from './permissionTree';
import {
  rolesApi,
  type DataScope,
  type PermissionNode,
  type RoleDetail,
} from './rolesApi';

export interface RoleFormPageProps {
  mode: 'new' | 'view' | 'edit';
}

export function RoleFormPage({ mode }: RoleFormPageProps) {
  const { id } = useParams();
  const roleId = id ? Number(id) : null;
  const navigate = useNavigate();
  const dispatch = useDispatch<AppDispatch>();
  const { t } = useTranslation(['roles', 'common', 'errors']);

  const [catalogue, setCatalogue] = useState<PermissionNode[]>([]);
  const [role, setRole] = useState<RoleDetail | null>(null);
  const [activeUserCount, setActiveUserCount] = useState(0);
  const [loading, setLoading] = useState(true);
  const [saving, setSaving] = useState(false);

  const [code, setCode] = useState('');
  const [name, setName] = useState('');
  const [description, setDescription] = useState('');
  const [appliesTo, setAppliesTo] = useState<RoleLoanType>('BUSINESS');
  const [singleBranch, setSingleBranch] = useState(false);
  const [penaltyWaiveLimit, setPenaltyWaiveLimit] = useState('');
  const [grants, setGrants] = useState<Record<string, DataScope>>({});

  const [pageError, setPageError] = useState<string | null>(null);
  const [fieldErrors, setFieldErrors] = useState<Record<string, string>>({});
  const [grantErrors, setGrantErrors] = useState<ApiFieldError[]>([]);
  const [pendingAppliesTo, setPendingAppliesTo] = useState<RoleLoanType | null>(null);
  const [incompatibleCount, setIncompatibleCount] = useState(0);
  const [statusDialog, setStatusDialog] = useState<'deactivate' | 'activate' | null>(null);

  const isReadOnly = mode === 'view' || Boolean(role?.systemRole);

  const load = useCallback(async () => {
    setLoading(true);
    setPageError(null);
    try {
      const permsPromise = rolesApi.getPermissions();
      if (mode === 'new') {
        const perms = await permsPromise;
        setCatalogue(perms);
        setRole(null);
      } else if (roleId !== null) {
        const [perms, detail, list] = await Promise.all([
          permsPromise,
          rolesApi.getRole(roleId),
          rolesApi.listRoles().catch(() => []),
        ]);
        setCatalogue(perms);
        setRole(detail);
        const match = list.find((r) => r.id === roleId);
        setActiveUserCount(match?.activeUserCount ?? 0);
        setCode(detail.code);
        setName(detail.name);
        setDescription(detail.description ?? '');
        setAppliesTo(detail.appliesTo);
        setSingleBranch(detail.singleBranch);
        setPenaltyWaiveLimit(
          detail.penaltyWaiveLimit === null || detail.penaltyWaiveLimit === undefined
            ? ''
            : String(detail.penaltyWaiveLimit),
        );
        const map: Record<string, DataScope> = {};
        for (const g of detail.grants) {
          map[g.code] = g.dataScope;
        }
        setGrants(map);
      }
    } catch (err) {
      setPageError(resolveErrorMessage(toApiError(err), t));
    } finally {
      setLoading(false);
    }
  }, [mode, roleId, t]);

  useEffect(() => {
    void load();
  }, [load]);

  const highlightedCodes = useMemo(() => {
    const knownCodes = flattenNodes(catalogue).map((n) => n.code);
    const set = new Set<string>();
    for (const err of grantErrors) {
      if (knownCodes.includes(err.field)) {
        set.add(err.field);
      }
      for (const permCode of knownCodes) {
        if (err.message.includes(permCode)) {
          set.add(permCode);
        }
      }
    }
    return set;
  }, [catalogue, grantErrors]);

  function handleAppliesToChange(next: RoleLoanType) {
    if (isReadOnly || next === appliesTo) return;
    const removed = countIncompatibleGrants(catalogue, grants, next);
    if (removed.length > 0) {
      setPendingAppliesTo(next);
      setIncompatibleCount(removed.length);
      return;
    }
    setAppliesTo(next);
  }

  function confirmNarrowing() {
    if (!pendingAppliesTo) return;
    setGrants((prev) => removeIncompatibleGrants(catalogue, prev, pendingAppliesTo));
    setAppliesTo(pendingAppliesTo);
    setPendingAppliesTo(null);
    setIncompatibleCount(0);
  }

  function handleApiFailure(err: unknown) {
    const apiErr = toApiError(err);
    const nextFields: Record<string, string> = {};
    const nextGrants: ApiFieldError[] = [];
    if (apiErr.errors && apiErr.errors.length > 0) {
      for (const item of apiErr.errors) {
        const msg = t(`errors:${item.code}`, { defaultValue: item.message });
        if (item.field === 'grants' || item.code.startsWith('PERMISSION_') || item.code === 'SCOPE_NOT_APPLICABLE' || item.code === 'GRANT_EXCEEDS_OWN') {
          nextGrants.push(item);
        } else {
          nextFields[item.field] = msg;
        }
      }
      setFieldErrors(nextFields);
      setGrantErrors(nextGrants);
    } else {
      setPageError(resolveErrorMessage(apiErr, t));
    }
  }

  async function handleSubmit(e: FormEvent) {
    e.preventDefault();
    if (isReadOnly) return;
    setSaving(true);
    setPageError(null);
    setFieldErrors({});
    setGrantErrors([]);

    try {
      const grantItems = toGrantPayload(catalogue, grants);
      const descValue = description.trim() || null;
      const trimmedLimit = penaltyWaiveLimit.trim();
      if (trimmedLimit !== '' && !/^\d+(\.\d{1,2})?$/.test(trimmedLimit)) {
        setFieldErrors({ penaltyWaiveLimit: t('roles:form.penaltyWaiveLimitInvalid') });
        return;
      }
      const limitValue = trimmedLimit === '' ? null : Number(trimmedLimit);
      if (mode === 'new') {
        const created = await rolesApi.createRole({
          code: code.trim().toUpperCase(),
          name: name.trim(),
          description: descValue,
          appliesTo,
          singleBranch,
          grants: grantItems,
          penaltyWaiveLimit: limitValue,
        });
        dispatch(showNotification({ severity: 'success', message: t('roles:form.created') }));
        navigate(`/app/roles/${created.id}`);
      } else if (roleId !== null) {
        await rolesApi.updateRole(roleId, {
          name: name.trim(),
          description: descValue,
          appliesTo,
          singleBranch,
          grants: grantItems,
          penaltyWaiveLimit: limitValue,
        });
        dispatch(showNotification({ severity: 'success', message: t('roles:form.saved') }));
        navigate(`/app/roles/${roleId}`);
      }
    } catch (err) {
      handleApiFailure(err);
    } finally {
      setSaving(false);
    }
  }

  async function handleStatusConfirm() {
    if (!roleId) return;
    setSaving(true);
    setPageError(null);
    try {
      const updated =
        statusDialog === 'deactivate'
          ? await rolesApi.deactivateRole(roleId)
          : await rolesApi.activateRole(roleId);
      setRole(updated);
      dispatch(
        showNotification({
          severity: 'success',
          message: statusDialog === 'deactivate' ? t('roles:form.deactivated') : t('roles:form.activated'),
        }),
      );
      setStatusDialog(null);
    } catch (err) {
      setPageError(resolveErrorMessage(toApiError(err), t));
      setStatusDialog(null);
    } finally {
      setSaving(false);
    }
  }

  const pageTitle =
    mode === 'new'
      ? t('roles:form.newTitle')
      : mode === 'edit'
        ? t('roles:form.editTitle')
        : t('roles:form.viewTitle');

  return (
    <Stack spacing={2.5} component="form" noValidate onSubmit={handleSubmit}>
      <Stack direction="row" justifyContent="space-between" alignItems="center" flexWrap="wrap" gap={1}>
        <Stack direction="row" alignItems="center" spacing={1}>
          <Button
            startIcon={<ArrowBackIcon />}
            onClick={() => navigate('/app/roles')}
          >
            {t('roles:form.backToList')}
          </Button>
          <Typography variant="h5" fontWeight={600}>
            {pageTitle}
          </Typography>
          {role && (
            <Chip
              size="small"
              color={role.active ? 'success' : 'default'}
              label={role.active ? t('roles:status.active') : t('roles:status.inactive')}
            />
          )}
        </Stack>

        <Stack direction="row" spacing={1}>
          {mode === 'view' && role && !role.systemRole && (
            <Can action="role.edit">
              <Button
                variant="contained"
                startIcon={<EditIcon />}
                onClick={() => navigate(`/app/roles/${role.id}/edit`)}
              >
                {t('roles:form.edit')}
              </Button>
            </Can>
          )}
          {mode === 'edit' && role && !role.systemRole && (
            <Can action="role.edit">
              <Button
                variant="outlined"
                color={role.active ? 'warning' : 'success'}
                onClick={() => setStatusDialog(role.active ? 'deactivate' : 'activate')}
              >
                {role.active ? t('roles:form.deactivate') : t('roles:form.activate')}
              </Button>
            </Can>
          )}
          {!isReadOnly && (
            <Button type="submit" variant="contained" disabled={saving || loading}>
              {t('roles:form.save')}
            </Button>
          )}
        </Stack>
      </Stack>

      {loading && <LinearProgress />}
      {pageError && <Alert severity="error">{pageError}</Alert>}
      {role?.systemRole && <Alert severity="info">{t('roles:form.systemRoleHint')}</Alert>}

      <Card>
        <CardContent>
          <Stack spacing={2.5}>
            <Stack direction={{ xs: 'column', sm: 'row' }} spacing={2}>
              <TextField
                label={t('roles:form.name')}
                value={name}
                onChange={(e) => setName(e.target.value)}
                required
                disabled={isReadOnly}
                error={Boolean(fieldErrors.name)}
                helperText={fieldErrors.name}
                fullWidth
              />
              <TextField
                label={t('roles:form.code')}
                value={code}
                onChange={(e) => setCode(e.target.value.toUpperCase())}
                required
                disabled={mode !== 'new'}
                error={Boolean(fieldErrors.code)}
                helperText={fieldErrors.code || t('roles:form.codeHelp')}
                fullWidth
              />
            </Stack>

            <TextField
              label={t('roles:form.description')}
              value={description}
              onChange={(e) => setDescription(e.target.value)}
              disabled={isReadOnly}
              error={Boolean(fieldErrors.description)}
              helperText={fieldErrors.description}
              fullWidth
            />

            <Stack direction={{ xs: 'column', sm: 'row' }} spacing={3} alignItems={{ sm: 'center' }}>
              <FormControl disabled={isReadOnly}>
                <FormLabel>{t('roles:form.appliesTo')}</FormLabel>
                <RadioGroup
                  row
                  value={appliesTo}
                  onChange={(_, v) => handleAppliesToChange(v as RoleLoanType)}
                >
                  <FormControlLabel value="BUSINESS" control={<Radio />} label={t('roles:appliesTo.BUSINESS')} />
                  <FormControlLabel value="GROUP" control={<Radio />} label={t('roles:appliesTo.GROUP')} />
                  <FormControlLabel value="BOTH" control={<Radio />} label={t('roles:appliesTo.BOTH')} />
                </RadioGroup>
              </FormControl>

              <FormControlLabel
                control={
                  <Switch
                    checked={singleBranch}
                    disabled={isReadOnly}
                    onChange={(_, checked) => setSingleBranch(checked)}
                  />
                }
                label={t('roles:form.singleBranch')}
              />

              <TextField
                label={t('roles:form.penaltyWaiveLimit')}
                type="text"
                value={penaltyWaiveLimit}
                onChange={(e) => setPenaltyWaiveLimit(e.target.value)}
                disabled={isReadOnly}
                error={Boolean(fieldErrors.penaltyWaiveLimit)}
                helperText={fieldErrors.penaltyWaiveLimit || t('roles:form.penaltyWaiveLimitHelp')}
                inputProps={{ inputMode: 'decimal', 'data-testid': 'role-penalty-waive-limit' }}
                sx={{ minWidth: 240 }}
              />
            </Stack>

            <Box>
              <Typography variant="subtitle1" fontWeight={600} sx={{ mb: 1 }}>
                {t('roles:picker.title')}
              </Typography>
              <PermissionTreePicker
                catalogue={catalogue}
                appliesTo={appliesTo}
                value={grants}
                onChange={setGrants}
                readOnly={isReadOnly}
                serverErrors={grantErrors}
                highlightedCodes={highlightedCodes}
              />
            </Box>
          </Stack>
        </CardContent>
      </Card>

      {mode !== 'new' && roleId !== null && role && (
        <PhoneBarEditor
          roleId={roleId}
          savedGrantCodes={role.grants.map((g) => g.code)}
          readOnly={mode === 'view'}
        />
      )}

      <Dialog open={pendingAppliesTo !== null} onClose={() => setPendingAppliesTo(null)}>
        <DialogTitle>{t('roles:form.narrowConfirmTitle')}</DialogTitle>
        <DialogContent>
          <Typography variant="body2">
            {incompatibleCount === 1
              ? t('roles:form.narrowConfirmSingular')
              : t('roles:form.narrowConfirmBody', { count: incompatibleCount })}
          </Typography>
        </DialogContent>
        <DialogActions>
          <Button onClick={() => setPendingAppliesTo(null)}>{t('common:cancel')}</Button>
          <Button variant="contained" color="warning" onClick={confirmNarrowing}>
            {t('common:confirm')}
          </Button>
        </DialogActions>
      </Dialog>

      <Dialog open={statusDialog !== null} onClose={() => setStatusDialog(null)}>
        <DialogTitle>
          {statusDialog === 'deactivate'
            ? t('roles:form.deactivateTitle')
            : t('roles:form.activateTitle')}
        </DialogTitle>
        <DialogContent>
          <Typography variant="body2">
            {statusDialog === 'deactivate'
              ? t('roles:form.deactivateBody', { count: activeUserCount })
              : t('roles:form.activateBody')}
          </Typography>
        </DialogContent>
        <DialogActions>
          <Button onClick={() => setStatusDialog(null)}>{t('common:cancel')}</Button>
          <Button
            variant="contained"
            color={statusDialog === 'deactivate' ? 'warning' : 'success'}
            disabled={saving}
            onClick={handleStatusConfirm}
          >
            {t('common:confirm')}
          </Button>
        </DialogActions>
      </Dialog>
    </Stack>
  );
}

