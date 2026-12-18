import { useCallback, useEffect, useState } from 'react';
import AddIcon from '@mui/icons-material/Add';
import {
  Alert,
  Button,
  Card,
  Chip,
  FormControl,
  InputLabel,
  LinearProgress,
  MenuItem,
  Select,
  Stack,
  Table,
  TableBody,
  TableCell,
  TableContainer,
  TableHead,
  TablePagination,
  TableRow,
  TextField,
  Typography,
} from '@mui/material';
import { useTranslation } from 'react-i18next';
import { useNavigate } from 'react-router';
import { toApiError } from '../../../shared/api/client';
import { resolveErrorMessage } from '../../../shared/api/errorMessage';
import { formatDateTime } from '../../../shared/format';
import { Can } from '../auth/Can';
import { useCan } from '../auth/useCan';
import { rolesApi } from '../roles/rolesApi';
import {
  usersApi,
  type BranchRefItem,
  type RoleRefItem,
  type UserSummary,
} from './usersApi';

export function UsersPage() {
  const { t } = useTranslation(['users', 'errors']);
  const navigate = useNavigate();
  const canEdit = useCan('user.edit');
  const canViewRoles = useCan('role.view');

  const [rows, setRows] = useState<UserSummary[]>([]);
  const [totalElements, setTotalElements] = useState(0);
  const [page, setPage] = useState(0);
  const [size, setSize] = useState(20);
  const [loading, setLoading] = useState(true);
  const [errorMsg, setErrorMsg] = useState<string | null>(null);

  const [q, setQ] = useState('');
  const [branchId, setBranchId] = useState<string>('');
  const [roleId, setRoleId] = useState<string>('');
  const [statusFilter, setStatusFilter] = useState<string>('');

  const [branches, setBranches] = useState<BranchRefItem[]>([]);
  const [roles, setRoles] = useState<RoleRefItem[]>([]);

  useEffect(() => {
    let mounted = true;
    async function loadFilters() {
      if (canEdit) {
        try {
          const opts = await usersApi.getFormOptions();
          if (mounted) {
            setBranches(opts.branches ?? []);
            setRoles(opts.roles ?? []);
          }
          return;
        } catch {
          // Fall through cleanly if unavailable
        }
      }
      if (canViewRoles) {
        try {
          const roleList = await rolesApi.listRoles();
          if (mounted) {
            setRoles(
              roleList.map((r) => ({
                id: r.id,
                code: r.code,
                name: r.name,
                appliesTo: r.appliesTo,
                active: r.active,
              })),
            );
          }
        } catch {
          // Ignore optional filter error
        }
      }
    }
    void loadFilters();
    return () => {
      mounted = false;
    };
  }, [canEdit, canViewRoles]);

  const loadUsers = useCallback(async () => {
    setLoading(true);
    setErrorMsg(null);
    try {
      const data = await usersApi.listUsers({
        q: q.trim().length >= 2 ? q.trim() : undefined,
        branchId: branchId ? Number(branchId) : undefined,
        roleId: roleId ? Number(roleId) : undefined,
        active:
          statusFilter === 'true'
            ? true
            : statusFilter === 'false'
              ? false
              : undefined,
        page,
        size,
      });
      setRows(data.content ?? []);
      setTotalElements(data.totalElements ?? 0);
    } catch (err) {
      setErrorMsg(resolveErrorMessage(toApiError(err), t));
    } finally {
      setLoading(false);
    }
  }, [q, branchId, roleId, statusFilter, page, size, t]);

  useEffect(() => {
    void loadUsers();
  }, [loadUsers]);

  return (
    <Stack spacing={2.5}>
      <Stack direction="row" justifyContent="space-between" alignItems="center" flexWrap="wrap" gap={1}>
        <Stack>
          <Typography variant="h5" fontWeight={600}>
            {t('users:title')}
          </Typography>
          <Typography variant="body2" color="text.secondary">
            {t('users:subtitle')}
          </Typography>
        </Stack>

        <Can action="user.edit">
          <Button
            variant="contained"
            startIcon={<AddIcon />}
            onClick={() => navigate('/app/users/new')}
          >
            {t('users:addUser')}
          </Button>
        </Can>
      </Stack>

      <Card sx={{ p: 2 }}>
        <Stack direction={{ xs: 'column', md: 'row' }} spacing={2}>
          <TextField
            size="small"
            label={t('users:filters.search')}
            value={q}
            onChange={(e) => {
              setQ(e.target.value);
              setPage(0);
            }}
            sx={{ flex: 2 }}
          />

          <FormControl size="small" sx={{ minWidth: 180 }}>
            <InputLabel id="users-filter-branch-label">{t('users:filters.branch')}</InputLabel>
            <Select
              labelId="users-filter-branch-label"
              label={t('users:filters.branch')}
              value={branchId}
              onChange={(e) => {
                setBranchId(e.target.value);
                setPage(0);
              }}
            >
              <MenuItem value="">{t('users:filters.allBranches')}</MenuItem>
              {branches.map((b) => (
                <MenuItem key={b.id} value={String(b.id)}>
                  {b.name}
                </MenuItem>
              ))}
            </Select>
          </FormControl>

          <FormControl size="small" sx={{ minWidth: 180 }}>
            <InputLabel id="users-filter-role-label">{t('users:filters.role')}</InputLabel>
            <Select
              labelId="users-filter-role-label"
              label={t('users:filters.role')}
              value={roleId}
              onChange={(e) => {
                setRoleId(e.target.value);
                setPage(0);
              }}
            >
              <MenuItem value="">{t('users:filters.allRoles')}</MenuItem>
              {roles.map((r) => (
                <MenuItem key={r.id} value={String(r.id)}>
                  {r.name}
                </MenuItem>
              ))}
            </Select>
          </FormControl>

          <FormControl size="small" sx={{ minWidth: 150 }}>
            <InputLabel id="users-filter-status-label">{t('users:filters.status')}</InputLabel>
            <Select
              labelId="users-filter-status-label"
              label={t('users:filters.status')}
              value={statusFilter}
              onChange={(e) => {
                setStatusFilter(e.target.value);
                setPage(0);
              }}
            >
              <MenuItem value="">{t('users:filters.allStatuses')}</MenuItem>
              <MenuItem value="true">{t('users:status.active')}</MenuItem>
              <MenuItem value="false">{t('users:status.inactive')}</MenuItem>
            </Select>
          </FormControl>
        </Stack>
      </Card>

      {loading && <LinearProgress />}
      {errorMsg && <Alert severity="error">{errorMsg}</Alert>}

      <Card>
        <TableContainer>
          <Table size="small">
            <TableHead>
              <TableRow>
                <TableCell>{t('users:table.name')}</TableCell>
                <TableCell>{t('users:table.username')}</TableCell>
                <TableCell>{t('users:table.employeeCode')}</TableCell>
                <TableCell>{t('users:table.designation')}</TableCell>
                <TableCell>{t('users:table.roles')}</TableCell>
                <TableCell>{t('users:table.primaryBranch')}</TableCell>
                <TableCell>{t('users:table.status')}</TableCell>
                <TableCell>{t('users:table.lastLogin')}</TableCell>
              </TableRow>
            </TableHead>
            <TableBody>
              {!loading && rows.length === 0 ? (
                <TableRow>
                  <TableCell colSpan={8}>
                    <Typography variant="body2" color="text.secondary" sx={{ py: 2, textAlign: 'center' }}>
                      {t('users:table.empty')}
                    </Typography>
                  </TableCell>
                </TableRow>
              ) : (
                rows.map((u) => (
                  <TableRow
                    key={u.id}
                    hover
                    sx={{ cursor: 'pointer' }}
                    onClick={() => navigate(`/app/users/${u.id}`)}
                  >
                    <TableCell>
                      <Typography variant="body2" fontWeight={500}>
                        {u.displayName}
                      </Typography>
                    </TableCell>
                    <TableCell>{u.username}</TableCell>
                    <TableCell>{u.employeeCode ?? '—'}</TableCell>
                    <TableCell>{u.designation ?? '—'}</TableCell>
                    <TableCell>
                      <Stack direction="row" spacing={0.5} flexWrap="wrap" useFlexGap>
                        {u.roleNames.map((rn) => (
                          <Chip key={rn} size="small" label={rn} variant="outlined" />
                        ))}
                      </Stack>
                    </TableCell>
                    <TableCell>{u.primaryBranchName ?? '—'}</TableCell>
                    <TableCell>
                      <Chip
                        size="small"
                        color={u.active ? 'success' : 'default'}
                        label={u.active ? t('users:status.active') : t('users:status.inactive')}
                      />
                    </TableCell>
                    <TableCell>{formatDateTime(u.lastLoginAt)}</TableCell>
                  </TableRow>
                ))
              )}
            </TableBody>
          </Table>
        </TableContainer>

        <TablePagination
          component="div"
          count={totalElements}
          page={page}
          onPageChange={(_, nextPage) => setPage(nextPage)}
          rowsPerPage={size}
          onRowsPerPageChange={(e) => {
            setSize(Number(e.target.value));
            setPage(0);
          }}
          rowsPerPageOptions={[10, 20, 50]}
        />
      </Card>
    </Stack>
  );
}

