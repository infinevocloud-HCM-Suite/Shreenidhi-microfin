import { useCallback, useEffect, useMemo, useState, type FormEvent } from 'react';
import ArrowBackIcon from '@mui/icons-material/ArrowBack';
import EditIcon from '@mui/icons-material/Edit';
import LockResetIcon from '@mui/icons-material/LockReset';
import {
  Alert,
  Box,
  Button,
  Card,
  CardContent,
  Checkbox,
  Chip,
  Dialog,
  DialogActions,
  DialogContent,
  DialogTitle,
  Divider,
  FormControlLabel,
  FormHelperText,
  Grid,
  LinearProgress,
  Radio,
  Stack,
  TextField,
  Typography,
} from '@mui/material';
import { useTranslation } from 'react-i18next';
import { useDispatch, useSelector } from 'react-redux';
import { useNavigate, useParams } from 'react-router';
import type { AppDispatch, RootState } from '../../../app/store';
import { toApiError } from '../../../shared/api/client';
import { resolveErrorMessage } from '../../../shared/api/errorMessage';
import type { LoanType, RoleLoanType } from '../../../shared/api/types';
import { formatDateTime } from '../../../shared/format';
import { showNotification } from '../../../shared/notifications/notificationsSlice';
import { Can } from '../auth/Can';
import { TemporaryPasswordDialog } from './TemporaryPasswordDialog';
import { UserSessionsPanel } from './UserSessionsPanel';
import {
  usersApi,
  type BranchRefItem,
  type RoleRefItem,
  type UserDetail,
  type UserEditView,
} from './usersApi';

export interface UserFormPageProps {
  mode: 'new' | 'view' | 'edit';
}

function branchFitsWorkspaces(branchType: RoleLoanType, workspaces: ReadonlySet<LoanType>): boolean {
  if (workspaces.size === 0) return false;
  if (branchType === 'BOTH') return true;
  return workspaces.has(branchType);
}

export function UserFormPage({ mode }: UserFormPageProps) {
  const { id } = useParams();
  const userId = id ? Number(id) : null;
  const navigate = useNavigate();
  const dispatch = useDispatch<AppDispatch>();
  const { t } = useTranslation(['users', 'roles', 'common', 'errors']);
  const currentUserId = useSelector((state: RootState) => state.auth.user?.id ?? null);

  const [loading, setLoading] = useState(true);
  const [saving, setSaving] = useState(false);
  const [pageError, setPageError] = useState<string | null>(null);
  const [fieldErrors, setFieldErrors] = useState<Record<string, string>>({});

  const [detail, setDetail] = useState<UserDetail | UserEditView | null>(null);
  const [availableRoles, setAvailableRoles] = useState<RoleRefItem[]>([]);
  const [availableBranches, setAvailableBranches] = useState<BranchRefItem[]>([]);

  const [firstName, setFirstName] = useState('');
  const [lastName, setLastName] = useState('');
  const [employeeCode, setEmployeeCode] = useState('');
  const [designation, setDesignation] = useState('');
  const [username, setUsername] = useState('');
  const [email, setEmail] = useState('');
  const [phone, setPhone] = useState('');
  const [roleIds, setRoleIds] = useState<number[]>([]);
  const [branchIds, setBranchIds] = useState<number[]>([]);
  const [primaryBranchId, setPrimaryBranchId] = useState<number | null>(null);

  const [tempPassword, setTempPassword] = useState<string | null>(null);
  const [tempPasswordName, setTempPasswordName] = useState('');
  const [createdUserId, setCreatedUserId] = useState<number | null>(null);
  const [resetConfirmOpen, setResetConfirmOpen] = useState(false);
  const [deactivateOpen, setDeactivateOpen] = useState(false);
  const [deactivateReason, setDeactivateReason] = useState('');
  const [activateOpen, setActivateOpen] = useState(false);

  const isView = mode === 'view';
  const isSelfEdit = mode === 'edit' && currentUserId !== null && userId !== null && currentUserId === userId;
  const accessReadOnly = isView || isSelfEdit;

  const load = useCallback(async () => {
    setLoading(true);
    setPageError(null);
    setFieldErrors({});
    try {
      if (mode === 'new') {
        const opts = await usersApi.getFormOptions();
        setAvailableRoles(opts.roles);
        setAvailableBranches(opts.branches);
        setDetail(null);
      } else if (userId !== null) {
        if (mode === 'edit') {
          const [editView, opts] = await Promise.all([
            usersApi.getUserForEdit(userId),
            usersApi.getFormOptions(),
          ]);
          setDetail(editView);
          // Merge currently assigned roles/branches with active form options so inactive historical links remain visible.
          const mergedRoles = [...opts.roles];
          for (const r of editView.roles) {
            if (!mergedRoles.some((mr) => mr.id === r.id)) {
              mergedRoles.push(r);
            }
          }
          const mergedBranches = [...opts.branches];
          for (const b of editView.branches) {
            if (!mergedBranches.some((mb) => mb.id === b.id)) {
              mergedBranches.push(b);
            }
          }
          setAvailableRoles(mergedRoles);
          setAvailableBranches(mergedBranches);
          setFirstName(editView.firstName);
          setLastName(editView.lastName ?? '');
          setEmployeeCode(editView.employeeCode ?? '');
          setDesignation(editView.designation ?? '');
          setUsername(editView.username);
          setEmail(editView.email ?? '');
          setPhone(editView.phone ?? '');
          setRoleIds(editView.roles.map((r) => r.id));
          setBranchIds(editView.branches.map((b) => b.id));
          setPrimaryBranchId(editView.primaryBranchId);
        } else {
          const viewData = await usersApi.getUser(userId);
          setDetail(viewData);
          setAvailableRoles(viewData.roles);
          setAvailableBranches(viewData.branches);
          setFirstName(viewData.firstName);
          setLastName(viewData.lastName ?? '');
          setEmployeeCode(viewData.employeeCode ?? '');
          setDesignation(viewData.designation ?? '');
          setUsername(viewData.username);
          setEmail(viewData.email ?? '');
          setPhone(viewData.phoneMasked ?? '');
          setRoleIds(viewData.roles.map((r) => r.id));
          setBranchIds(viewData.branches.map((b) => b.id));
          setPrimaryBranchId(viewData.primaryBranchId);
        }
      }
    } catch (err) {
      setPageError(resolveErrorMessage(toApiError(err), t));
    } finally {
      setLoading(false);
    }
  }, [mode, userId, t]);

  useEffect(() => {
    void load();
  }, [load]);

  const roleWorkspaces = useMemo(() => {
    const set = new Set<LoanType>();
    for (const r of availableRoles) {
      if (!roleIds.includes(r.id) || !r.active) continue;
      if (r.appliesTo === 'BUSINESS' || r.appliesTo === 'BOTH') set.add('BUSINESS');
      if (r.appliesTo === 'GROUP' || r.appliesTo === 'BOTH') set.add('GROUP');
    }
    return set;
  }, [availableRoles, roleIds]);

  const branchMismatchMessages = useMemo(() => {
    if (roleIds.length === 0 || branchIds.length === 0) return [];
    const msgs: string[] = [];
    for (const b of availableBranches) {
      if (branchIds.includes(b.id) && !branchFitsWorkspaces(b.branchType, roleWorkspaces)) {
        msgs.push(t('users:form.workspaceMismatchHint', { branch: b.name }));
      }
    }
    return msgs;
  }, [availableBranches, branchIds, roleIds.length, roleWorkspaces, t]);

  const groupedBranches = useMemo(() => {
    const groups: Record<RoleLoanType, BranchRefItem[]> = {
      BUSINESS: [],
      GROUP: [],
      BOTH: [],
    };
    for (const b of availableBranches) {
      groups[b.branchType].push(b);
    }
    return groups;
  }, [availableBranches]);

  function toggleRole(rid: number) {
    if (accessReadOnly) return;
    setRoleIds((prev) =>
      prev.includes(rid) ? prev.filter((idVal) => idVal !== rid) : [...prev, rid],
    );
  }

  function toggleBranch(bid: number) {
    if (accessReadOnly) return;
    setBranchIds((prev) => {
      const exists = prev.includes(bid);
      const next = exists ? prev.filter((idVal) => idVal !== bid) : [...prev, bid];
      if (exists && primaryBranchId === bid) {
        setPrimaryBranchId(null);
      }
      return next;
    });
  }

  async function handleSubmit(e: FormEvent) {
    e.preventDefault();
    if (isView) return;
    setPageError(null);
    setFieldErrors({});

    if (branchIds.length >= 2 && primaryBranchId === null) {
      setFieldErrors({ primaryBranchId: t('users:form.primaryBranchMissingError') });
      return;
    }

    const effectivePrimary =
      branchIds.length === 1 && primaryBranchId === null ? branchIds[0] : primaryBranchId;

    setSaving(true);
    try {
      const payloadCommon = {
        email: email.trim() || null,
        phone: phone.trim() || null,
        firstName: firstName.trim(),
        lastName: lastName.trim() || null,
        employeeCode: employeeCode.trim() || null,
        designation: designation.trim() || null,
        roleIds,
        branchIds,
        primaryBranchId: effectivePrimary,
      };
      if (mode === 'new') {
        const created = await usersApi.createUser({
          username: username.trim().toLowerCase(),
          ...payloadCommon,
        });
        setCreatedUserId(created.user.id);
        setTempPasswordName(`${created.user.firstName} ${created.user.lastName ?? ''}`.trim());
        setTempPassword(created.temporaryPassword);
      } else if (userId !== null) {
        await usersApi.updateUser(userId, payloadCommon);
        dispatch(showNotification({ severity: 'success', message: t('users:form.saved') }));
        navigate(`/app/users/${userId}`);
      }
    } catch (err) {
      const apiErr = toApiError(err);
      if (apiErr.errors && apiErr.errors.length > 0) {
        const mapped: Record<string, string> = {};
        for (const item of apiErr.errors) {
          const translated = t(`errors:${item.code}`, { defaultValue: item.message });
          mapped[item.field] = mapped[item.field] ? `${mapped[item.field]} ${translated}` : translated;
        }
        setFieldErrors(mapped);
      } else {
        setPageError(resolveErrorMessage(apiErr, t));
      }
    } finally {
      setSaving(false);
    }
  }

  async function handleResetPasswordConfirm() {
    if (userId === null || !detail) return;
    setSaving(true);
    try {
      const res = await usersApi.resetPassword(userId);
      setResetConfirmOpen(false);
      setCreatedUserId(null);
      setTempPasswordName(`${detail.firstName} ${detail.lastName ?? ''}`.trim());
      setTempPassword(res.temporaryPassword);
    } catch (err) {
      setPageError(resolveErrorMessage(toApiError(err), t));
      setResetConfirmOpen(false);
    } finally {
      setSaving(false);
    }
  }

  async function handleDeactivateSubmit() {
    if (userId === null) return;
    setSaving(true);
    setPageError(null);
    try {
      const updated = await usersApi.deactivateUser(userId, deactivateReason.trim());
      setDetail(updated);
      setDeactivateOpen(false);
      setDeactivateReason('');
      dispatch(showNotification({ severity: 'success', message: t('users:form.deactivated') }));
    } catch (err) {
      setPageError(resolveErrorMessage(toApiError(err), t));
      setDeactivateOpen(false);
    } finally {
      setSaving(false);
    }
  }

  async function handleActivateConfirm() {
    if (userId === null) return;
    setSaving(true);
    setPageError(null);
    try {
      const updated = await usersApi.activateUser(userId);
      setDetail(updated);
      setActivateOpen(false);
      dispatch(showNotification({ severity: 'success', message: t('users:form.activated') }));
    } catch (err) {
      setPageError(resolveErrorMessage(toApiError(err), t));
      setActivateOpen(false);
    } finally {
      setSaving(false);
    }
  }

  const pageTitle =
    mode === 'new'
      ? t('users:form.newTitle')
      : mode === 'edit'
        ? t('users:form.editTitle')
        : t('users:form.viewTitle');

  const displayName = `${firstName} ${lastName}`.trim();

  return (
    <Stack spacing={2.5} component="form" onSubmit={handleSubmit}>
      <Stack direction="row" justifyContent="space-between" alignItems="center" flexWrap="wrap" gap={1}>
        <Stack direction="row" alignItems="center" spacing={1} flexWrap="wrap">
          <Button startIcon={<ArrowBackIcon />} onClick={() => navigate('/app/users')}>
            {t('users:form.backToList')}
          </Button>
          <Typography variant="h5" fontWeight={600}>
            {pageTitle}
          </Typography>
          {detail && (
            <Chip
              size="small"
              color={detail.active ? 'success' : 'default'}
              label={detail.active ? t('users:status.active') : t('users:status.inactive')}
            />
          )}
          {detail?.mustResetPassword && (
            <Chip size="small" color="warning" label={t('users:status.mustReset')} />
          )}
          {detail?.lockedUntil && (
            <Chip
              size="small"
              color="error"
              label={t('users:status.lockedUntil', { time: formatDateTime(detail.lockedUntil) })}
            />
          )}
        </Stack>

        <Stack direction="row" spacing={1} flexWrap="wrap">
          {isView && detail && (
            <>
              <Can action="user.edit">
                <Button
                  variant="contained"
                  startIcon={<EditIcon />}
                  onClick={() => navigate(`/app/users/${detail.id}/edit`)}
                >
                  {t('users:form.edit')}
                </Button>
              </Can>
              <Can action="user.password.reset">
                <Button
                  variant="outlined"
                  startIcon={<LockResetIcon />}
                  onClick={() => setResetConfirmOpen(true)}
                >
                  {t('users:form.resetPassword')}
                </Button>
              </Can>
              <Can action="user.deactivate">
                <Button
                  variant="outlined"
                  color={detail.active ? 'warning' : 'success'}
                  onClick={() =>
                    detail.active ? setDeactivateOpen(true) : setActivateOpen(true)
                  }
                >
                  {detail.active ? t('users:form.deactivate') : t('users:form.activate')}
                </Button>
              </Can>
            </>
          )}
          {!isView && (
            <Button type="submit" variant="contained" disabled={saving || loading}>
              {t('users:form.save')}
            </Button>
          )}
        </Stack>
      </Stack>

      {loading && <LinearProgress />}
      {pageError && <Alert severity="error" role="alert">{pageError}</Alert>}

      <Card>
        <CardContent>
          <Stack spacing={3}>
            <Box>
              <Typography variant="subtitle1" fontWeight={600} sx={{ mb: 1.5 }}>
                {t('users:form.personSection')}
              </Typography>
              <Grid container spacing={2}>
                <Grid size={{ xs: 12, sm: 6 }}>
                  <TextField
                    label={t('users:form.firstName')}
                    value={firstName}
                    onChange={(e) => setFirstName(e.target.value)}
                    required
                    disabled={isView}
                    error={Boolean(fieldErrors.firstName)}
                    helperText={fieldErrors.firstName}
                    fullWidth
                  />
                </Grid>
                <Grid size={{ xs: 12, sm: 6 }}>
                  <TextField
                    label={t('users:form.lastName')}
                    value={lastName}
                    onChange={(e) => setLastName(e.target.value)}
                    disabled={isView}
                    error={Boolean(fieldErrors.lastName)}
                    helperText={fieldErrors.lastName}
                    fullWidth
                  />
                </Grid>
                <Grid size={{ xs: 12, sm: 6 }}>
                  <TextField
                    label={t('users:form.employeeCode')}
                    value={employeeCode}
                    onChange={(e) => setEmployeeCode(e.target.value)}
                    disabled={isView}
                    error={Boolean(fieldErrors.employeeCode)}
                    helperText={fieldErrors.employeeCode}
                    fullWidth
                  />
                </Grid>
                <Grid size={{ xs: 12, sm: 6 }}>
                  <TextField
                    label={t('users:form.designation')}
                    value={designation}
                    onChange={(e) => setDesignation(e.target.value)}
                    disabled={isView}
                    error={Boolean(fieldErrors.designation)}
                    helperText={fieldErrors.designation}
                    fullWidth
                  />
                </Grid>
              </Grid>
            </Box>

            <Divider />

            <Box>
              <Typography variant="subtitle1" fontWeight={600} sx={{ mb: 1.5 }}>
                {t('users:form.loginSection')}
              </Typography>
              <Grid container spacing={2}>
                <Grid size={{ xs: 12, sm: 4 }}>
                  <TextField
                    label={t('users:form.username')}
                    value={username}
                    onChange={(e) => setUsername(e.target.value)}
                    required
                    disabled={mode !== 'new'}
                    error={Boolean(fieldErrors.username)}
                    helperText={fieldErrors.username || (mode === 'new' ? t('users:form.usernameHelp') : undefined)}
                    fullWidth
                  />
                </Grid>
                <Grid size={{ xs: 12, sm: 4 }}>
                  <TextField
                    label={t('users:form.email')}
                    value={email}
                    onChange={(e) => setEmail(e.target.value)}
                    disabled={isView}
                    error={Boolean(fieldErrors.email)}
                    helperText={fieldErrors.email}
                    fullWidth
                  />
                </Grid>
                <Grid size={{ xs: 12, sm: 4 }}>
                  <TextField
                    label={t('users:form.phone')}
                    value={phone}
                    onChange={(e) => setPhone(e.target.value)}
                    disabled={isView}
                    error={Boolean(fieldErrors.phone)}
                    helperText={fieldErrors.phone}
                    fullWidth
                  />
                </Grid>
              </Grid>
              {isView && detail && (
                <Stack direction="row" spacing={3} sx={{ mt: 1.5 }} flexWrap="wrap">
                  <Typography variant="body2" color="text.secondary">
                    {`${t('users:form.lastLogin')}: ${formatDateTime(detail.lastLoginAt)}`}
                  </Typography>
                  {detail.workspaces.length > 0 && (
                    <Stack direction="row" spacing={0.5} alignItems="center">
                      <Typography variant="body2" color="text.secondary">
                        {`${t('users:form.workspaces')}:`}
                      </Typography>
                      {detail.workspaces.map((ws) => (
                        <Chip key={ws} size="small" label={t(`common:workspaces.${ws}`)} />
                      ))}
                    </Stack>
                  )}
                </Stack>
              )}
            </Box>

            <Divider />

            <Box>
              <Typography variant="subtitle1" fontWeight={600} sx={{ mb: 1 }}>
                {t('users:form.accessSection')}
              </Typography>

              {isSelfEdit && (
                <Alert severity="info" sx={{ mb: 2 }}>
                  {t('users:form.ownAccessHint')}
                </Alert>
              )}

              <Grid container spacing={3}>
                <Grid size={{ xs: 12, md: 6 }}>
                  <Typography variant="subtitle2" sx={{ mb: 1 }}>
                    {t('users:form.roles')}
                  </Typography>
                  {fieldErrors.roleIds && (
                    <FormHelperText error sx={{ mb: 1 }}>
                      {fieldErrors.roleIds}
                    </FormHelperText>
                  )}
                  <Stack spacing={0.5}>
                    {availableRoles.map((role) => (
                      <FormControlLabel
                        key={role.id}
                        control={
                          <Checkbox
                            checked={roleIds.includes(role.id)}
                            disabled={accessReadOnly}
                            onChange={() => toggleRole(role.id)}
                          />
                        }
                        label={
                          <Stack direction="row" spacing={1} alignItems="center">
                            <Typography variant="body2">{role.name}</Typography>
                            <Chip
                              size="small"
                              variant="outlined"
                              label={t(`roles:appliesTo.${role.appliesTo}`)}
                            />
                          </Stack>
                        }
                      />
                    ))}
                  </Stack>
                </Grid>

                <Grid size={{ xs: 12, md: 6 }}>
                  <Typography variant="subtitle2" sx={{ mb: 1 }}>
                    {t('users:form.branches')}
                  </Typography>
                  {(fieldErrors.branchIds || fieldErrors.primaryBranchId) && (
                    <FormHelperText error sx={{ mb: 1 }}>
                      {fieldErrors.primaryBranchId || fieldErrors.branchIds}
                    </FormHelperText>
                  )}
                  <Stack spacing={1.5}>
                    {(['BUSINESS', 'GROUP', 'BOTH'] as const).map((groupType) => {
                      const items = groupedBranches[groupType];
                      if (items.length === 0) return null;
                      return (
                        <Box key={groupType}>
                          <Typography variant="caption" color="text.secondary" fontWeight={600}>
                            {t(`users:form.branchGroup.${groupType}`)}
                          </Typography>
                          <Stack spacing={0.5} sx={{ mt: 0.5 }}>
                            {items.map((branch) => {
                              const checked = branchIds.includes(branch.id);
                              return (
                                <Stack
                                  key={branch.id}
                                  direction="row"
                                  alignItems="center"
                                  justifyContent="space-between"
                                >
                                  <FormControlLabel
                                    control={
                                      <Checkbox
                                        checked={checked}
                                        disabled={accessReadOnly}
                                        onChange={() => toggleBranch(branch.id)}
                                      />
                                    }
                                    label={`${branch.name} (${branch.code})`}
                                  />
                                  {checked && (
                                    <FormControlLabel
                                      control={
                                        <Radio
                                          size="small"
                                          checked={primaryBranchId === branch.id}
                                          disabled={accessReadOnly}
                                          inputProps={{ 'aria-label': `${t('users:form.primary')} ${branch.name}` }}
                                          onChange={() => setPrimaryBranchId(branch.id)}
                                        />
                                      }
                                      label={t('users:form.primary')}
                                    />
                                  )}
                                </Stack>
                              );
                            })}
                          </Stack>
                        </Box>
                      );
                    })}
                  </Stack>

                  {branchMismatchMessages.length > 0 && (
                    <Alert severity="warning" sx={{ mt: 1.5 }}>
                      {branchMismatchMessages.map((m, idx) => (
                        <Typography key={idx} variant="body2">
                          {m}
                        </Typography>
                      ))}
                    </Alert>
                  )}
                </Grid>
              </Grid>
            </Box>
          </Stack>
        </CardContent>
      </Card>

      {isView && userId !== null && <UserSessionsPanel userId={userId} />}

      <TemporaryPasswordDialog
        open={tempPassword !== null}
        displayName={tempPasswordName}
        temporaryPassword={tempPassword}
        onClose={() => {
          setTempPassword(null);
          if (createdUserId !== null) {
            const target = createdUserId;
            setCreatedUserId(null);
            navigate(`/app/users/${target}`);
          }
        }}
      />

      <Dialog open={resetConfirmOpen} onClose={() => setResetConfirmOpen(false)}>
        <DialogTitle>{t('users:form.passwordResetConfirmTitle')}</DialogTitle>
        <DialogContent>
          <Typography variant="body2">
            {t('users:form.passwordResetConfirmBody', { name: displayName })}
          </Typography>
        </DialogContent>
        <DialogActions>
          <Button onClick={() => setResetConfirmOpen(false)}>{t('common:cancel')}</Button>
          <Button variant="contained" disabled={saving} onClick={handleResetPasswordConfirm}>
            {t('common:confirm')}
          </Button>
        </DialogActions>
      </Dialog>

      <Dialog open={deactivateOpen} onClose={() => setDeactivateOpen(false)} maxWidth="xs" fullWidth>
        <DialogTitle>{t('users:form.deactivateTitle')}</DialogTitle>
        <DialogContent>
          <TextField
            autoFocus
            margin="dense"
            label={t('users:form.deactivateReason')}
            helperText={t('users:form.deactivateReasonHelp')}
            value={deactivateReason}
            onChange={(e) => setDeactivateReason(e.target.value)}
            multiline
            rows={2}
            fullWidth
          />
        </DialogContent>
        <DialogActions>
          <Button onClick={() => setDeactivateOpen(false)}>{t('common:cancel')}</Button>
          <Button
            variant="contained"
            color="warning"
            disabled={saving || deactivateReason.trim().length < 3}
            onClick={handleDeactivateSubmit}
          >
            {t('common:confirm')}
          </Button>
        </DialogActions>
      </Dialog>

      <Dialog open={activateOpen} onClose={() => setActivateOpen(false)}>
        <DialogTitle>{t('users:form.activateTitle')}</DialogTitle>
        <DialogContent>
          <Typography variant="body2">
            {t('users:form.activateBody', { name: displayName })}
          </Typography>
        </DialogContent>
        <DialogActions>
          <Button onClick={() => setActivateOpen(false)}>{t('common:cancel')}</Button>
          <Button variant="contained" color="success" disabled={saving} onClick={handleActivateConfirm}>
            {t('common:confirm')}
          </Button>
        </DialogActions>
      </Dialog>
    </Stack>
  );
}
