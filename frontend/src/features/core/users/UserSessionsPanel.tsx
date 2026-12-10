import { useCallback, useEffect, useState } from 'react';
import {
  Alert,
  Button,
  Card,
  CardContent,
  Chip,
  LinearProgress,
  Stack,
  Table,
  TableBody,
  TableCell,
  TableContainer,
  TableHead,
  TableRow,
  Typography,
} from '@mui/material';
import { useTranslation } from 'react-i18next';
import { useDispatch } from 'react-redux';
import type { AppDispatch } from '../../../app/store';
import { toApiError } from '../../../shared/api/client';
import { resolveErrorMessage } from '../../../shared/api/errorMessage';
import { formatDateTime } from '../../../shared/format';
import { showNotification } from '../../../shared/notifications/notificationsSlice';
import { Can } from '../auth/Can';
import { usersApi, type SessionInfo } from './usersApi';

export interface UserSessionsPanelProps {
  userId: number;
}

export function UserSessionsPanel({ userId }: UserSessionsPanelProps) {
  const { t } = useTranslation(['users', 'errors', 'common']);
  const dispatch = useDispatch<AppDispatch>();

  const [sessions, setSessions] = useState<SessionInfo[]>([]);
  const [loading, setLoading] = useState(true);
  const [busy, setBusy] = useState(false);
  const [errorMsg, setErrorMsg] = useState<string | null>(null);

  const loadSessions = useCallback(async () => {
    setLoading(true);
    setErrorMsg(null);
    try {
      const data = await usersApi.listSessions(userId);
      setSessions(data);
    } catch (err) {
      setErrorMsg(resolveErrorMessage(toApiError(err), t));
    } finally {
      setLoading(false);
    }
  }, [userId, t]);

  useEffect(() => {
    void loadSessions();
  }, [loadSessions]);

  async function handleEndOne(sessionId: string) {
    setBusy(true);
    try {
      await usersApi.endSession(userId, sessionId);
      dispatch(showNotification({ severity: 'success', message: t('users:sessions.ended') }));
      await loadSessions();
    } catch (err) {
      setErrorMsg(resolveErrorMessage(toApiError(err), t));
    } finally {
      setBusy(false);
    }
  }

  async function handleEndAll() {
    setBusy(true);
    try {
      await usersApi.endAllSessions(userId);
      dispatch(showNotification({ severity: 'success', message: t('users:sessions.endedAll') }));
      await loadSessions();
    } catch (err) {
      setErrorMsg(resolveErrorMessage(toApiError(err), t));
    } finally {
      setBusy(false);
    }
  }

  return (
    <Can action="user.session.view">
      <Card>
        <CardContent>
          <Stack spacing={2}>
            <Stack direction="row" justifyContent="space-between" alignItems="center">
              <Typography variant="subtitle1" fontWeight={600}>
                {t('users:sessions.title')}
              </Typography>
              <Can action="user.session.end">
                <Button
                  size="small"
                  variant="outlined"
                  color="warning"
                  disabled={busy || loading || sessions.length === 0}
                  onClick={handleEndAll}
                >
                  {t('users:sessions.endAll')}
                </Button>
              </Can>
            </Stack>

            {loading && <LinearProgress />}
            {errorMsg && <Alert severity="error">{errorMsg}</Alert>}

            <TableContainer>
              <Table size="small">
                <TableHead>
                  <TableRow>
                    <TableCell>{t('users:sessions.client')}</TableCell>
                    <TableCell>{t('users:sessions.device')}</TableCell>
                    <TableCell>{t('users:sessions.ip')}</TableCell>
                    <TableCell>{t('users:sessions.workspace')}</TableCell>
                    <TableCell>{t('users:sessions.startedAt')}</TableCell>
                    <TableCell>{t('users:sessions.lastActiveAt')}</TableCell>
                    <TableCell>{t('users:sessions.expiresAt')}</TableCell>
                    <TableCell align="right" />
                  </TableRow>
                </TableHead>
                <TableBody>
                  {!loading && sessions.length === 0 ? (
                    <TableRow>
                      <TableCell colSpan={8}>
                        <Typography variant="body2" color="text.secondary">
                          {t('users:sessions.empty')}
                        </Typography>
                      </TableCell>
                    </TableRow>
                  ) : (
                    sessions.map((s) => (
                      <TableRow key={s.sessionId}>
                        <TableCell>
                          <Chip size="small" label={s.clientKind} />
                        </TableCell>
                        <TableCell>{s.device ?? '—'}</TableCell>
                        <TableCell>{s.ip ?? '—'}</TableCell>
                        <TableCell>
                          {s.workspace ? t(`common:workspaces.${s.workspace}`) : '—'}
                        </TableCell>
                        <TableCell>{formatDateTime(s.startedAt)}</TableCell>
                        <TableCell>{formatDateTime(s.lastActiveAt)}</TableCell>
                        <TableCell>{formatDateTime(s.expiresAt)}</TableCell>
                        <TableCell align="right">
                          <Can action="user.session.end">
                            <Button
                              size="small"
                              color="warning"
                              disabled={busy}
                              onClick={() => handleEndOne(s.sessionId)}
                            >
                              {t('users:sessions.end')}
                            </Button>
                          </Can>
                        </TableCell>
                      </TableRow>
                    ))
                  )}
                </TableBody>
              </Table>
            </TableContainer>
          </Stack>
        </CardContent>
      </Card>
    </Can>
  );
}

