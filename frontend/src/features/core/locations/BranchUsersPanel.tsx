import { useEffect, useState } from 'react';
import {
  Alert,
  Box,
  Button,
  Chip,
  Divider,
  LinearProgress,
  List,
  ListItemButton,
  ListItemText,
  Stack,
  Typography,
} from '@mui/material';
import { useTranslation } from 'react-i18next';
import { useNavigate } from 'react-router';
import { toApiError } from '../../../shared/api/client';
import { resolveErrorMessage } from '../../../shared/api/errorMessage';
import type { BranchView } from '../../../shared/api/types';
import { Can } from '../auth/Can';
import { usersApi, type UserSummary } from '../users/usersApi';

interface BranchUsersPanelProps {
  branch: BranchView;
  onNavigate?: () => void;
}

// The user list is loaded only when the caller holds user.view: <Can> mounts the inner panel, so no
// request is sent (and refused with 403) for callers who cannot see users.
export function BranchUsersPanel(props: BranchUsersPanelProps) {
  return (
    <Can action="user.view">
      <BranchUsersList {...props} />
    </Can>
  );
}

function BranchUsersList({ branch, onNavigate }: BranchUsersPanelProps) {
  const { t } = useTranslation(['locations', 'errors']);
  const navigate = useNavigate();

  const [users, setUsers] = useState<UserSummary[]>([]);
  const [total, setTotal] = useState(0);
  const [loading, setLoading] = useState(true);
  const [errorMsg, setErrorMsg] = useState<string | null>(null);

  useEffect(() => {
    let mounted = true;
    async function load() {
      setLoading(true);
      setErrorMsg(null);
      try {
        const res = await usersApi.listUsers({ branchId: branch.id, page: 0, size: 50 });
        if (mounted) {
          setUsers(res.content);
          setTotal(res.totalElements);
        }
      } catch (err) {
        if (mounted) {
          setErrorMsg(resolveErrorMessage(toApiError(err), t));
        }
      } finally {
        if (mounted) setLoading(false);
      }
    }
    void load();
    return () => {
      mounted = false;
    };
  }, [branch.id, t]);

  return (
    <>
      <Divider sx={{ my: 1 }} />
      <Stack spacing={1}>
        <Stack direction="row" justifyContent="space-between" alignItems="center">
          <Typography variant="subtitle2" fontWeight={600}>
            {t('locations:usersPanel.title')}
          </Typography>
          <Button
            size="small"
            onClick={() => {
              onNavigate?.();
              navigate(`/app/users?branchId=${branch.id}`);
            }}
          >
            {t('locations:usersPanel.openInUsers')}
          </Button>
        </Stack>

        {loading && <LinearProgress />}
        {errorMsg && <Alert severity="error">{errorMsg}</Alert>}

        {!loading && !errorMsg && users.length === 0 && (
          <Typography variant="body2" color="text.secondary">
            {t('locations:usersPanel.empty')}
          </Typography>
        )}

        {!loading && !errorMsg && users.length > 0 && (
          <Box sx={{ maxHeight: 220, overflowY: 'auto', border: 1, borderColor: 'divider', borderRadius: 1 }}>
            <List dense disablePadding>
              {users.map((u) => (
                <ListItemButton
                  key={u.id}
                  onClick={() => {
                    onNavigate?.();
                    navigate(`/app/users/${u.id}`);
                  }}
                >
                  <ListItemText
                    primary={
                      <Stack direction="row" alignItems="center" spacing={1}>
                        <span>{u.displayName}</span>
                        {u.primaryBranchName === branch.name && (
                          <Chip size="small" label={t('locations:usersPanel.primary')} />
                        )}
                      </Stack>
                    }
                    secondary={`${u.username} · ${u.roleNames.join(', ')}`}
                  />
                </ListItemButton>
              ))}
            </List>
          </Box>
        )}

        {total > 50 && (
          <Typography variant="caption" color="text.secondary">
            {t('locations:usersPanel.showingFirst', { count: 50 })}
          </Typography>
        )}
      </Stack>
    </>
  );
}
