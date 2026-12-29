import { useCallback, useEffect, useState } from 'react';
import AddIcon from '@mui/icons-material/Add';
import PlayArrowIcon from '@mui/icons-material/PlayArrow';
import {
  Alert,
  Button,
  Chip,
  LinearProgress,
  Paper,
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
import { toApiError } from '../../shared/api/client';
import { resolveErrorMessage } from '../../shared/api/errorMessage';
import { useConfirm } from '../../shared/feedback/useConfirm';
import { useNotify } from '../../shared/feedback/useNotify';
import { formatDateTime } from '../../shared/format';
import { useMyBranches } from '../../shared/filters/useMyBranches';
import { Can } from '../core/auth/Can';
import { ScheduleDialog } from './ScheduleDialog';
import { reportsApi, type ReportScheduleDto } from './reportsApi';

export function ReportSchedulesPage() {
  const { t } = useTranslation(['reports', 'errors']);
  const notify = useNotify();
  const confirm = useConfirm();
  const { branches, scope } = useMyBranches('report.schedule.view', true);

  const [rows, setRows] = useState<ReportScheduleDto[]>([]);
  const [loading, setLoading] = useState(true);
  const [errorMsg, setErrorMsg] = useState<string | null>(null);
  const [dialogOpen, setDialogOpen] = useState(false);
  const [editing, setEditing] = useState<ReportScheduleDto | null>(null);

  const load = useCallback(async () => {
    setLoading(true);
    setErrorMsg(null);
    try {
      const data = await reportsApi.listSchedules();
      setRows(data);
    } catch (err) {
      setErrorMsg(resolveErrorMessage(toApiError(err), t));
      setRows([]);
    } finally {
      setLoading(false);
    }
  }, [t]);

  useEffect(() => {
    void load();
  }, [load]);

  async function handleToggle(row: ReportScheduleDto) {
    try {
      await reportsApi.toggleSchedule(row.id, row.version);
      notify.success(t('reports:schedules.toggleSuccess'));
      await load();
    } catch (err) {
      notify.error(resolveErrorMessage(toApiError(err), t));
    }
  }

  async function handleRunNow(row: ReportScheduleDto) {
    const res = await confirm({
      title: t('reports:schedules.runNowTitle'),
      message: t('reports:schedules.runNowConfirm', {
        report: t(`reports:schedules.reportNames.${row.reportCode}`),
        count: row.recipients.length,
      }),
    });
    if (!res.confirmed) return;

    try {
      const out = await reportsApi.runScheduleNow(row.id);
      if (out.recipients === 0) {
        notify.info(t('reports:schedules.runNowEmpty'));
      } else {
        notify.success(
          t('reports:schedules.runNowSent', { recipients: out.recipients, rows: out.rowCount }),
        );
      }
      await load();
    } catch (err) {
      notify.error(resolveErrorMessage(toApiError(err), t));
    }
  }

  return (
    <Stack spacing={2.5} data-testid="report-schedules-page">
      <Stack direction="row" justifyContent="space-between" alignItems="center">
        <Typography variant="h5" fontWeight={700}>
          {t('reports:schedules.title')}
        </Typography>
        <Can action="report.schedule.manage">
          <Button
            variant="contained"
            startIcon={<AddIcon />}
            onClick={() => {
              setEditing(null);
              setDialogOpen(true);
            }}
            data-testid="add-schedule-btn"
          >
            {t('reports:schedules.add')}
          </Button>
        </Can>
      </Stack>

      {loading && <LinearProgress />}
      {errorMsg && <Alert severity="error">{errorMsg}</Alert>}

      <TableContainer component={Paper} variant="outlined">
        <Table size="small">
          <TableHead>
            <TableRow>
              <TableCell>{t('reports:schedules.report')}</TableCell>
              <TableCell>{t('reports:schedules.branch')}</TableCell>
              <TableCell>{t('reports:schedules.frequency')}</TableCell>
              <TableCell>{t('reports:schedules.runTime')}</TableCell>
              <TableCell>{t('reports:schedules.period')}</TableCell>
              <TableCell>{t('reports:schedules.recipients')}</TableCell>
              <TableCell>{t('reports:schedules.active')}</TableCell>
              <TableCell>{t('reports:schedules.nextRunAt')}</TableCell>
              <TableCell>{t('reports:schedules.lastRunAt')}</TableCell>
              <TableCell align="right">{t('reports:schedules.retries')}</TableCell>
              <TableCell>{t('reports:schedules.actions')}</TableCell>
            </TableRow>
          </TableHead>
          <TableBody>
            {rows.length > 0 ? (
              rows.map((r) => (
                <TableRow key={r.id} hover data-testid={`schedule-row-${r.id}`}>
                  <TableCell>{t(`reports:schedules.reportNames.${r.reportCode}`)}</TableCell>
                  <TableCell>{r.branchName}</TableCell>
                  <TableCell>{t(`reports:schedules.frequencies.${r.frequency}`)}</TableCell>
                  <TableCell>{r.runTime}</TableCell>
                  <TableCell>{t(`reports:schedules.periods.${r.period}`)}</TableCell>
                  <TableCell>{r.recipients.join(', ')}</TableCell>
                  <TableCell>
                    <Chip
                      size="small"
                      color={r.active ? 'success' : 'default'}
                      label={r.active ? t('reports:common.yes') : t('reports:common.no')}
                    />
                  </TableCell>
                  <TableCell>{formatDateTime(r.nextRunAt)}</TableCell>
                  <TableCell>{formatDateTime(r.lastRunAt)}</TableCell>
                  <TableCell align="right">{r.retryCount}</TableCell>
                  <TableCell>
                    <Can action="report.schedule.manage">
                      <Stack direction="row" spacing={1}>
                        <Button
                          size="small"
                          onClick={() => {
                            setEditing(r);
                            setDialogOpen(true);
                          }}
                          data-testid={`edit-schedule-${r.id}`}
                        >
                          {t('reports:schedules.edit')}
                        </Button>
                        <Button
                          size="small"
                          onClick={() => void handleToggle(r)}
                          data-testid={`toggle-schedule-${r.id}`}
                        >
                          {r.active ? t('reports:schedules.pause') : t('reports:schedules.activate')}
                        </Button>
                        <Button
                          size="small"
                          startIcon={<PlayArrowIcon />}
                          onClick={() => void handleRunNow(r)}
                          data-testid={`run-now-schedule-${r.id}`}
                        >
                          {t('reports:schedules.runNow')}
                        </Button>
                      </Stack>
                    </Can>
                  </TableCell>
                </TableRow>
              ))
            ) : (
              <TableRow>
                <TableCell colSpan={11} align="center">
                  {t('reports:common.noRows')}
                </TableCell>
              </TableRow>
            )}
          </TableBody>
        </Table>
      </TableContainer>

      <ScheduleDialog
        open={dialogOpen}
        initial={editing}
        branches={branches}
        scope={scope}
        onClose={() => setDialogOpen(false)}
        onSaved={() => {
          notify.success(t('reports:schedules.saveSuccess'));
          void load();
        }}
      />
    </Stack>
  );
}

