import { useCallback, useEffect, useState } from 'react';
import {
  Alert,
  Button,
  LinearProgress,
  Stack,
  Table,
  TableBody,
  TableCell,
  TableContainer,
  TableHead,
  TableRow,
  TextField,
} from '@mui/material';
import { useTranslation } from 'react-i18next';
import { toApiError } from '../../../shared/api/client';
import { resolveErrorMessage } from '../../../shared/api/errorMessage';
import { Can } from '../auth/Can';
import { useCan } from '../auth/useCan';
import { settingsApi, type AppSettingDto } from './api';

export function AppSettingsTab() {
  const { t } = useTranslation(['settings', 'errors']);
  const canEdit = useCan('settings.app.edit');

  const [rows, setRows] = useState<AppSettingDto[]>([]);
  const [loading, setLoading] = useState(true);
  const [drafts, setDrafts] = useState<Record<string, string>>({});
  const [errorMsg, setErrorMsg] = useState<string | null>(null);
  const [savedMsg, setSavedMsg] = useState<string | null>(null);

  const load = useCallback(async () => {
    setErrorMsg(null);
    setLoading(true);
    try {
      const data = await settingsApi.listAppSettings();
      setRows(data);
      const nextDrafts: Record<string, string> = {};
      data.forEach((s) => {
        nextDrafts[s.key] = s.value ?? '';
      });
      setDrafts(nextDrafts);
    } catch (err) {
      setErrorMsg(resolveErrorMessage(toApiError(err), t));
    } finally {
      setLoading(false);
    }
  }, [t]);

  useEffect(() => {
    void load();
  }, [load]);

  const handleSave = async (row: AppSettingDto) => {
    setErrorMsg(null);
    setSavedMsg(null);
    try {
      const raw = (drafts[row.key] ?? '').trim();
      await settingsApi.updateAppSetting(row.key, raw === '' ? null : raw, row.version);
      setSavedMsg(t('settings:global.saved'));
      await load();
    } catch (err) {
      const apiErr = toApiError(err);
      setErrorMsg(apiErr.detail || resolveErrorMessage(apiErr, t));
    }
  };

  return (
    <Stack spacing={2}>
      {loading && <LinearProgress />}
      {errorMsg && <Alert severity="error">{errorMsg}</Alert>}
      {savedMsg && <Alert severity="success">{savedMsg}</Alert>}

      <TableContainer>
        <Table size="small">
          <TableHead>
            <TableRow>
              <TableCell>{t('settings:global.key')}</TableCell>
              <TableCell>{t('settings:global.type')}</TableCell>
              <TableCell>{t('settings:global.description')}</TableCell>
              <TableCell>{t('settings:global.value')}</TableCell>
              <TableCell align="right" />
            </TableRow>
          </TableHead>
          <TableBody>
            {rows.map((row) => (
              <TableRow key={row.key}>
                <TableCell>{row.key}</TableCell>
                <TableCell>{row.valueType}</TableCell>
                <TableCell>{row.description}</TableCell>
                <TableCell>
                  <TextField
                    size="small"
                    type={row.valueType === 'DATE' ? 'date' : 'text'}
                    value={drafts[row.key] ?? ''}
                    disabled={!canEdit}
                    onChange={(e) =>
                      setDrafts((prev) => ({ ...prev, [row.key]: e.target.value }))
                    }
                  />
                </TableCell>
                <TableCell align="right">
                  <Can action="settings.app.edit">
                    <Button size="small" onClick={() => void handleSave(row)}>
                      {t('settings:actions.save')}
                    </Button>
                  </Can>
                </TableCell>
              </TableRow>
            ))}
          </TableBody>
        </Table>
      </TableContainer>
    </Stack>
  );
}
