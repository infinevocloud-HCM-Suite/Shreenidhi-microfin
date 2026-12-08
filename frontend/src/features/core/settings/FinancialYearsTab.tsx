import { useCallback, useEffect, useState } from 'react';
import {
  Alert,
  Button,
  Chip,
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
import { formatDate } from '../../../shared/format';
import { Can } from '../auth/Can';
import { settingsApi, type FinancialYearDto } from './api';

export function FinancialYearsTab() {
  const { t } = useTranslation(['settings', 'errors']);
  const [items, setItems] = useState<FinancialYearDto[]>([]);
  const [loading, setLoading] = useState(true);
  const [code, setCode] = useState('');
  const [startDate, setStartDate] = useState('');
  const [endDate, setEndDate] = useState('');
  const [errorMsg, setErrorMsg] = useState<string | null>(null);

  const load = useCallback(async () => {
    setErrorMsg(null);
    setLoading(true);
    try {
      setItems(await settingsApi.listFinancialYears());
    } catch (err) {
      setErrorMsg(resolveErrorMessage(toApiError(err), t));
    } finally {
      setLoading(false);
    }
  }, [t]);

  useEffect(() => {
    void load();
  }, [load]);

  const handleAdd = async () => {
    setErrorMsg(null);
    try {
      await settingsApi.addFinancialYear({
        code: code.trim(),
        startDate: startDate.trim(),
        endDate: endDate.trim(),
      });
      setCode('');
      setStartDate('');
      setEndDate('');
      await load();
    } catch (err) {
      const apiErr = toApiError(err);
      setErrorMsg(apiErr.detail || resolveErrorMessage(apiErr, t));
    }
  };

  const handleMakeCurrent = async (id: number) => {
    setErrorMsg(null);
    try {
      await settingsApi.setCurrentFinancialYear(id);
      await load();
    } catch (err) {
      setErrorMsg(resolveErrorMessage(toApiError(err), t));
    }
  };

  return (
    <Stack spacing={2}>
      {loading && <LinearProgress />}
      {errorMsg && <Alert severity="error">{errorMsg}</Alert>}

      <Can action="settings.calendar.edit">
        <Stack direction="row" spacing={2} alignItems="center" flexWrap="wrap" useFlexGap>
          <TextField
            size="small"
            label={t('settings:financialYears.code')}
            value={code}
            onChange={(e) => setCode(e.target.value)}
          />
          <TextField
            size="small"
            type="date"
            label={t('settings:financialYears.startDate')}
            value={startDate}
            slotProps={{ inputLabel: { shrink: true } }}
            onChange={(e) => setStartDate(e.target.value)}
          />
          <TextField
            size="small"
            type="date"
            label={t('settings:financialYears.endDate')}
            value={endDate}
            slotProps={{ inputLabel: { shrink: true } }}
            onChange={(e) => setEndDate(e.target.value)}
          />
          <Button
            variant="contained"
            disabled={!code.trim() || !startDate.trim() || !endDate.trim()}
            onClick={() => void handleAdd()}
          >
            {t('settings:actions.add')}
          </Button>
        </Stack>
      </Can>

      <TableContainer>
        <Table size="small">
          <TableHead>
            <TableRow>
              <TableCell>{t('settings:financialYears.code')}</TableCell>
              <TableCell>{t('settings:financialYears.startDate')}</TableCell>
              <TableCell>{t('settings:financialYears.endDate')}</TableCell>
              <TableCell>{t('settings:financialYears.current')}</TableCell>
              <TableCell align="right" />
            </TableRow>
          </TableHead>
          <TableBody>
            {items.map((fy) => (
              <TableRow key={fy.id}>
                <TableCell>{fy.code}</TableCell>
                <TableCell>{formatDate(fy.startDate)}</TableCell>
                <TableCell>{formatDate(fy.endDate)}</TableCell>
                <TableCell>
                  {fy.currentYear && (
                    <Chip
                      size="small"
                      color="primary"
                      label={t('settings:financialYears.current')}
                    />
                  )}
                </TableCell>
                <TableCell align="right">
                  {!fy.currentYear && (
                    <Can action="settings.calendar.edit">
                      <Button size="small" onClick={() => void handleMakeCurrent(fy.id)}>
                        {t('settings:actions.makeCurrent')}
                      </Button>
                    </Can>
                  )}
                </TableCell>
              </TableRow>
            ))}
          </TableBody>
        </Table>
      </TableContainer>
    </Stack>
  );
}
