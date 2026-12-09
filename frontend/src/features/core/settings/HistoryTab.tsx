import { useCallback, useEffect, useState } from 'react';
import {
  Alert,
  Box,
  LinearProgress,
  Stack,
  Table,
  TableBody,
  TableCell,
  TableContainer,
  TableHead,
  TablePagination,
  TableRow,
} from '@mui/material';
import { useTranslation } from 'react-i18next';
import { toApiError } from '../../../shared/api/client';
import { resolveErrorMessage } from '../../../shared/api/errorMessage';
import { formatDateTime } from '../../../shared/format';
import { settingsApi, type SettingsHistoryEntry } from './api';

export function HistoryTab() {
  const { t } = useTranslation(['settings', 'errors']);
  const [entries, setEntries] = useState<SettingsHistoryEntry[]>([]);
  const [loading, setLoading] = useState(true);
  const [total, setTotal] = useState(0);
  const [page, setPage] = useState(0);
  const [errorMsg, setErrorMsg] = useState<string | null>(null);

  const load = useCallback(async (pageIndex: number) => {
    setErrorMsg(null);
    setLoading(true);
    try {
      const res = await settingsApi.listHistory(pageIndex, 20);
      setEntries(res.content);
      setTotal(res.totalElements);
    } catch (err) {
      setErrorMsg(resolveErrorMessage(toApiError(err), t));
    } finally {
      setLoading(false);
    }
  }, [t]);

  useEffect(() => {
    void load(page);
  }, [load, page]);

  return (
    <Stack spacing={2}>
      {loading && <LinearProgress />}
      {errorMsg && <Alert severity="error">{errorMsg}</Alert>}

      <TableContainer>
        <Table size="small">
          <TableHead>
            <TableRow>
              <TableCell>{t('settings:history.at')}</TableCell>
              <TableCell>{t('settings:history.user')}</TableCell>
              <TableCell>{t('settings:history.table')}</TableCell>
              <TableCell>{t('settings:history.rowId')}</TableCell>
              <TableCell>{t('settings:history.changes')}</TableCell>
            </TableRow>
          </TableHead>
          <TableBody>
            {entries.length === 0 ? (
              <TableRow>
                <TableCell colSpan={5}>{t('settings:history.empty')}</TableCell>
              </TableRow>
            ) : (
              entries.map((entry, idx) => (
                <TableRow key={`${entry.table}-${entry.rowId}-${entry.at}-${idx}`}>
                  <TableCell>{formatDateTime(entry.at)}</TableCell>
                  <TableCell>{entry.userName}</TableCell>
                  <TableCell>{entry.table}</TableCell>
                  <TableCell>{entry.rowId}</TableCell>
                  <TableCell>
                    <Box component="code" sx={{ fontSize: '0.75rem', whiteSpace: 'pre-wrap' }}>
                      {JSON.stringify({ before: entry.before, after: entry.after })}
                    </Box>
                  </TableCell>
                </TableRow>
              ))
            )}
          </TableBody>
        </Table>
      </TableContainer>

      <TablePagination
        component="div"
        count={total}
        page={page}
        rowsPerPage={20}
        rowsPerPageOptions={[20]}
        onPageChange={(_, p) => setPage(p)}
      />
    </Stack>
  );
}
