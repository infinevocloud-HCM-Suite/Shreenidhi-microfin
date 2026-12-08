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
import { formatDate, toApiDate } from '../../../shared/format';
import { APP_TIMEZONE, dayjs } from '../../../shared/format/date';
import { Can } from '../auth/Can';
import { settingsApi, type HolidayDto } from './api';

export function HolidaysTab() {
  const { t } = useTranslation(['settings', 'errors']);
  const [year, setYear] = useState(() => String(dayjs().tz(APP_TIMEZONE).year()));
  const [holidays, setHolidays] = useState<HolidayDto[]>([]);
  const [loading, setLoading] = useState(true);
  const [date, setDate] = useState('');
  const [name, setName] = useState('');
  const [errorMsg, setErrorMsg] = useState<string | null>(null);

  const load = useCallback(async () => {
    setErrorMsg(null);
    setLoading(true);
    const parsedYear = Number(year);
    try {
      const data = await settingsApi.listHolidays(
        Number.isInteger(parsedYear) && parsedYear > 1900 ? parsedYear : undefined,
      );
      setHolidays(data);
    } catch (err) {
      setErrorMsg(resolveErrorMessage(toApiError(err), t));
    } finally {
      setLoading(false);
    }
  }, [year, t]);

  useEffect(() => {
    void load();
  }, [load]);

  const handleAdd = async () => {
    setErrorMsg(null);
    try {
      await settingsApi.addHoliday({ date: date.trim(), name: name.trim(), stateId: null });
      setDate('');
      setName('');
      await load();
    } catch (err) {
      setErrorMsg(resolveErrorMessage(toApiError(err), t));
    }
  };

  const handleDelete = async (id: number) => {
    setErrorMsg(null);
    try {
      await settingsApi.deleteHoliday(id);
      await load();
    } catch (err) {
      setErrorMsg(resolveErrorMessage(toApiError(err), t));
    }
  };

  const todayIso = toApiDate(new Date()) ?? '';

  return (
    <Stack spacing={2}>
      {loading && <LinearProgress />}
      {errorMsg && <Alert severity="error">{errorMsg}</Alert>}

      <Stack direction="row" spacing={2} alignItems="center" flexWrap="wrap" useFlexGap>
        <TextField
          size="small"
          label={t('settings:holidays.year')}
          value={year}
          onChange={(e) => setYear(e.target.value)}
          sx={{ width: 120 }}
        />
        <Can action="settings.calendar.edit">
          <TextField
            size="small"
            type="date"
            label={t('settings:holidays.date')}
            value={date}
            slotProps={{ inputLabel: { shrink: true } }}
            onChange={(e) => setDate(e.target.value)}
          />
          <TextField
            size="small"
            label={t('settings:holidays.name')}
            value={name}
            onChange={(e) => setName(e.target.value)}
          />
          <Button
            variant="contained"
            disabled={!date.trim() || !name.trim()}
            onClick={() => void handleAdd()}
          >
            {t('settings:actions.add')}
          </Button>
        </Can>
      </Stack>

      <TableContainer>
        <Table size="small">
          <TableHead>
            <TableRow>
              <TableCell>{t('settings:holidays.date')}</TableCell>
              <TableCell>{t('settings:holidays.name')}</TableCell>
              <TableCell>{t('settings:holidays.state')}</TableCell>
              <TableCell align="right" />
            </TableRow>
          </TableHead>
          <TableBody>
            {holidays.length === 0 ? (
              <TableRow>
                <TableCell colSpan={4}>{t('settings:holidays.empty')}</TableCell>
              </TableRow>
            ) : (
              holidays.map((h) => (
                <TableRow key={h.id}>
                  <TableCell>{formatDate(h.date)}</TableCell>
                  <TableCell>{h.name}</TableCell>
                  <TableCell>{h.stateName ?? t('settings:holidays.allStates')}</TableCell>
                  <TableCell align="right">
                    <Can action="settings.calendar.edit">
                      <Button
                        size="small"
                        color="error"
                        disabled={h.date <= todayIso}
                        onClick={() => void handleDelete(h.id)}
                      >
                        {t('settings:actions.delete')}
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
  );
}
