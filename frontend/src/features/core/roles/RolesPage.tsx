import { useCallback, useEffect, useState } from 'react';
import AddIcon from '@mui/icons-material/Add';
import LockOutlinedIcon from '@mui/icons-material/LockOutlined';
import {
  Alert,
  Button,
  Card,
  Chip,
  LinearProgress,
  Stack,
  Table,
  TableBody,
  TableCell,
  TableContainer,
  TableHead,
  TableRow,
  Tooltip,
  Typography,
} from '@mui/material';
import { useTranslation } from 'react-i18next';
import { useNavigate } from 'react-router';
import { toApiError } from '../../../shared/api/client';
import { resolveErrorMessage } from '../../../shared/api/errorMessage';
import { Can } from '../auth/Can';
import { rolesApi, type RoleSummary } from './rolesApi';

export function RolesPage() {
  const { t } = useTranslation(['roles', 'errors', 'common']);
  const navigate = useNavigate();

  const [roles, setRoles] = useState<RoleSummary[]>([]);
  const [loading, setLoading] = useState(true);
  const [errorMsg, setErrorMsg] = useState<string | null>(null);

  const load = useCallback(async () => {
    setLoading(true);
    setErrorMsg(null);
    try {
      const data = await rolesApi.listRoles();
      setRoles(data);
    } catch (err) {
      setErrorMsg(resolveErrorMessage(toApiError(err), t));
    } finally {
      setLoading(false);
    }
  }, [t]);

  useEffect(() => {
    void load();
  }, [load]);

  return (
    <Stack spacing={2.5}>
      <Stack direction="row" justifyContent="space-between" alignItems="center" flexWrap="wrap" gap={1}>
        <Stack>
          <Typography variant="h5" fontWeight={600}>
            {t('roles:title')}
          </Typography>
          <Typography variant="body2" color="text.secondary">
            {t('roles:subtitle')}
          </Typography>
        </Stack>

        <Can action="role.edit">
          <Button
            variant="contained"
            startIcon={<AddIcon />}
            onClick={() => navigate('/app/roles/new')}
          >
            {t('roles:addRole')}
          </Button>
        </Can>
      </Stack>

      {loading && <LinearProgress />}
      {errorMsg && <Alert severity="error">{errorMsg}</Alert>}

      <Card>
        <TableContainer>
          <Table size="small">
            <TableHead>
              <TableRow>
                <TableCell>{t('roles:table.name')}</TableCell>
                <TableCell>{t('roles:table.code')}</TableCell>
                <TableCell>{t('roles:table.appliesTo')}</TableCell>
                <TableCell align="right">{t('roles:table.users')}</TableCell>
                <TableCell align="right">{t('roles:table.permissions')}</TableCell>
                <TableCell align="right">{t('roles:table.waiveLimit')}</TableCell>
                <TableCell>{t('roles:table.status')}</TableCell>
              </TableRow>
            </TableHead>
            <TableBody>
              {!loading && roles.length === 0 ? (
                <TableRow>
                  <TableCell colSpan={7}>
                    <Typography variant="body2" color="text.secondary" sx={{ py: 2, textAlign: 'center' }}>
                      {t('roles:table.empty')}
                    </Typography>
                  </TableCell>
                </TableRow>
              ) : (
                roles.map((role) => (
                  <TableRow
                    key={role.id}
                    hover
                    onClick={() => navigate(`/app/roles/${role.id}`)}
                    sx={{ cursor: 'pointer' }}
                  >
                    <TableCell>
                      <Stack direction="row" alignItems="center" spacing={0.75}>
                        {role.systemRole && (
                          <Tooltip title={t('roles:form.systemRoleBadge')}>
                            <LockOutlinedIcon fontSize="small" color="action" aria-label={t('roles:form.systemRoleBadge')} />
                          </Tooltip>
                        )}
                        <Typography variant="body2" fontWeight={500}>
                          {role.name}
                        </Typography>
                      </Stack>
                    </TableCell>
                    <TableCell>
                      <Typography variant="body2" color="text.secondary">
                        {role.code}
                      </Typography>
                    </TableCell>
                    <TableCell>
                      <Chip size="small" label={t(`roles:appliesTo.${role.appliesTo}`)} />
                    </TableCell>
                    <TableCell align="right">{role.activeUserCount}</TableCell>
                    <TableCell align="right">{role.grantCount}</TableCell>
                    <TableCell align="right">
                      {role.penaltyWaiveLimit === null || role.penaltyWaiveLimit === undefined
                        ? t('roles:table.noLimit')
                        : `₹${role.penaltyWaiveLimit.toLocaleString('en-IN', { minimumFractionDigits: 2, maximumFractionDigits: 2 })}`}
                    </TableCell>
                    <TableCell>
                      <Chip
                        size="small"
                        color={role.active ? 'success' : 'default'}
                        label={role.active ? t('roles:status.active') : t('roles:status.inactive')}
                      />
                    </TableCell>
                  </TableRow>
                ))
              )}
            </TableBody>
          </Table>
        </TableContainer>
      </Card>
    </Stack>
  );
}

