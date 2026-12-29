import { useEffect, useMemo, useState } from 'react';
import {
  Alert,
  Button,
  Dialog,
  DialogActions,
  DialogContent,
  DialogTitle,
  FormControl,
  FormControlLabel,
  InputLabel,
  MenuItem,
  Select,
  Stack,
  Switch,
  TextField,
} from '@mui/material';
import { useTranslation } from 'react-i18next';
import { toApiError } from '../../shared/api/client';
import { resolveErrorMessage } from '../../shared/api/errorMessage';
import type { BranchOption, DataScope } from '../../shared/filters/types';
import {
  reportsApi,
  type ReportScheduleDto,
  type SchedulableReportCode,
  type ScheduleFrequency,
  type SchedulePeriod,
} from './reportsApi';

const REPORT_CODES: SchedulableReportCode[] = [
  'LOAN_REPORT',
  'DAILY_COLLECTION',
  'OVERDUE_EMI',
  'AGENT_EFFICIENCY',
];

const WEEKDAYS = ['MON', 'TUE', 'WED', 'THU', 'FRI', 'SAT', 'SUN'] as const;

function allowedPeriodsFor(reportCode: SchedulableReportCode): SchedulePeriod[] {
  if (reportCode === 'DAILY_COLLECTION' || reportCode === 'OVERDUE_EMI') {
    return ['RUN_DATE', 'PREVIOUS_DAY'];
  }
  return ['MONTH_TO_DATE', 'PREVIOUS_MONTH', 'PREVIOUS_7_DAYS'];
}

interface ScheduleDialogProps {
  open: boolean;
  initial: ReportScheduleDto | null;
  branches: BranchOption[];
  scope: DataScope | null;
  onClose: () => void;
  onSaved: () => void;
}

export function ScheduleDialog({
  open,
  initial,
  branches,
  scope,
  onClose,
  onSaved,
}: ScheduleDialogProps) {
  const { t } = useTranslation(['reports', 'errors', 'common']);

  const [reportCode, setReportCode] = useState<SchedulableReportCode>('DAILY_COLLECTION');
  const [branchId, setBranchId] = useState('');
  const [frequency, setFrequency] = useState<ScheduleFrequency>('DAILY');
  const [runTime, setRunTime] = useState('08:30');
  const [dayOfWeek, setDayOfWeek] = useState('MON');
  const [dayOfMonth, setDayOfMonth] = useState('31');
  const [period, setPeriod] = useState<SchedulePeriod>('RUN_DATE');
  const [recipientsText, setRecipientsText] = useState('');
  const [minDaysOverdue, setMinDaysOverdue] = useState('');
  const [maxDaysOverdue, setMaxDaysOverdue] = useState('');
  const [minOverdueAmount, setMinOverdueAmount] = useState('');
  const [active, setActive] = useState(true);

  const [saving, setSaving] = useState(false);
  const [inlineError, setInlineError] = useState<string | null>(null);

  const allowedPeriods = useMemo(() => allowedPeriodsFor(reportCode), [reportCode]);

  useEffect(() => {
    if (!open) return;
    setInlineError(null);
    if (initial) {
      setReportCode(initial.reportCode);
      setBranchId(initial.branchId !== null ? String(initial.branchId) : '');
      setFrequency(initial.frequency);
      setRunTime(initial.runTime);
      setDayOfWeek(initial.dayOfWeek ?? 'MON');
      setDayOfMonth(initial.dayOfMonth !== null ? String(initial.dayOfMonth) : '31');
      setPeriod(initial.period);
      setRecipientsText(initial.recipients.join(', '));
      setMinDaysOverdue(initial.minDaysOverdue !== null ? String(initial.minDaysOverdue) : '');
      setMaxDaysOverdue(initial.maxDaysOverdue !== null ? String(initial.maxDaysOverdue) : '');
      setMinOverdueAmount(initial.minOverdueAmount !== null ? String(initial.minOverdueAmount) : '');
      setActive(initial.active);
    } else {
      setReportCode('DAILY_COLLECTION');
      setBranchId(scope === 'ALL' ? '' : (branches[0] ? String(branches[0].id) : ''));
      setFrequency('DAILY');
      setRunTime('08:30');
      setDayOfWeek('MON');
      setDayOfMonth('31');
      setPeriod('RUN_DATE');
      setRecipientsText('');
      setMinDaysOverdue('');
      setMaxDaysOverdue('');
      setMinOverdueAmount('');
      setActive(true);
    }
  }, [open, initial, scope, branches]);

  function handleReportChange(next: SchedulableReportCode) {
    setReportCode(next);
    const allowed = allowedPeriodsFor(next);
    if (!allowed.includes(period)) {
      setPeriod(allowed[0]);
    }
  }

  async function handleSubmit() {
    setSaving(true);
    setInlineError(null);
    const recipients = recipientsText
      .split(',')
      .map((s) => s.trim())
      .filter((s) => s.length > 0);

    try {
      const payload = {
        reportCode,
        branchId: branchId ? Number(branchId) : null,
        frequency,
        runTime,
        dayOfWeek: frequency === 'WEEKLY' ? dayOfWeek : null,
        dayOfMonth: frequency === 'MONTHLY' ? Number(dayOfMonth) : null,
        recipients,
        period,
        minDaysOverdue: reportCode === 'OVERDUE_EMI' && minDaysOverdue ? Number(minDaysOverdue) : null,
        maxDaysOverdue: reportCode === 'OVERDUE_EMI' && maxDaysOverdue ? Number(maxDaysOverdue) : null,
        minOverdueAmount: reportCode === 'OVERDUE_EMI' && minOverdueAmount ? Number(minOverdueAmount) : null,
        active,
        ...(initial ? { version: initial.version } : {}),
      };
      if (initial) {
        await reportsApi.updateSchedule(initial.id, payload);
      } else {
        await reportsApi.createSchedule(payload);
      }
      onSaved();
      onClose();
    } catch (err) {
      const apiErr = toApiError(err);
      setInlineError(resolveErrorMessage(apiErr, t));
    } finally {
      setSaving(false);
    }
  }

  return (
    <Dialog open={open} onClose={onClose} maxWidth="sm" fullWidth data-testid="schedule-dialog">
      <DialogTitle>
        {initial ? t('reports:schedules.editTitle') : t('reports:schedules.createTitle')}
      </DialogTitle>
      <DialogContent>
        <Stack spacing={2} sx={{ mt: 1 }}>
          {inlineError && (
            <Alert severity="error" data-testid="schedule-inline-error">
              {inlineError}
            </Alert>
          )}

          <FormControl size="small" fullWidth>
            <InputLabel>{t('reports:schedules.report')}</InputLabel>
            <Select
              label={t('reports:schedules.report')}
              value={reportCode}
              onChange={(e) => handleReportChange(e.target.value as SchedulableReportCode)}
              data-testid="schedule-report-select"
            >
              {REPORT_CODES.map((code) => (
                <MenuItem key={code} value={code}>
                  {t(`reports:schedules.reportNames.${code}`)}
                </MenuItem>
              ))}
            </Select>
          </FormControl>

          <FormControl size="small" fullWidth>
            <InputLabel>{t('reports:schedules.branch')}</InputLabel>
            <Select
              label={t('reports:schedules.branch')}
              value={branchId}
              onChange={(e) => setBranchId(e.target.value)}
              data-testid="schedule-branch-select"
            >
              {scope === 'ALL' && (
                <MenuItem value="">{t('reports:common.allBranches')}</MenuItem>
              )}
              {branches.map((b) => (
                <MenuItem key={b.id} value={String(b.id)}>
                  {b.name}
                </MenuItem>
              ))}
            </Select>
          </FormControl>

          <Stack direction={{ xs: 'column', sm: 'row' }} spacing={1.5}>
            <FormControl size="small" fullWidth>
              <InputLabel>{t('reports:schedules.frequency')}</InputLabel>
              <Select
                label={t('reports:schedules.frequency')}
                value={frequency}
                onChange={(e) => setFrequency(e.target.value as ScheduleFrequency)}
                data-testid="schedule-frequency-select"
              >
                {(['DAILY', 'WEEKLY', 'MONTHLY'] as ScheduleFrequency[]).map((f) => (
                  <MenuItem key={f} value={f}>
                    {t(`reports:schedules.frequencies.${f}`)}
                  </MenuItem>
                ))}
              </Select>
            </FormControl>

            <TextField
              type="time"
              size="small"
              fullWidth
              label={t('reports:schedules.runTime')}
              value={runTime}
              onChange={(e) => setRunTime(e.target.value)}
              slotProps={{ inputLabel: { shrink: true } }}
              inputProps={{ 'data-testid': 'schedule-runtime-input' }}
            />
          </Stack>

          {frequency === 'WEEKLY' && (
            <FormControl size="small" fullWidth>
              <InputLabel>{t('reports:schedules.dayOfWeek')}</InputLabel>
              <Select
                label={t('reports:schedules.dayOfWeek')}
                value={dayOfWeek}
                onChange={(e) => setDayOfWeek(e.target.value)}
                data-testid="schedule-dow-select"
              >
                {WEEKDAYS.map((d) => (
                  <MenuItem key={d} value={d}>
                    {d}
                  </MenuItem>
                ))}
              </Select>
            </FormControl>
          )}

          {frequency === 'MONTHLY' && (
            <TextField
              type="number"
              size="small"
              fullWidth
              label={t('reports:schedules.dayOfMonth')}
              value={dayOfMonth}
              onChange={(e) => setDayOfMonth(e.target.value)}
              inputProps={{ min: 1, max: 31, 'data-testid': 'schedule-dom-input' }}
            />
          )}

          <FormControl size="small" fullWidth>
            <InputLabel>{t('reports:schedules.period')}</InputLabel>
            <Select
              label={t('reports:schedules.period')}
              value={period}
              onChange={(e) => setPeriod(e.target.value as SchedulePeriod)}
              data-testid="schedule-period-select"
            >
              {allowedPeriods.map((p) => (
                <MenuItem key={p} value={p}>
                  {t(`reports:schedules.periods.${p}`)}
                </MenuItem>
              ))}
            </Select>
          </FormControl>

          {reportCode === 'OVERDUE_EMI' && (
            <Stack direction={{ xs: 'column', sm: 'row' }} spacing={1.5}>
              <TextField
                type="number"
                size="small"
                fullWidth
                label={t('reports:schedules.minDaysOverdue')}
                value={minDaysOverdue}
                onChange={(e) => setMinDaysOverdue(e.target.value)}
                inputProps={{ min: 1 }}
              />
              <TextField
                type="number"
                size="small"
                fullWidth
                label={t('reports:schedules.maxDaysOverdue')}
                value={maxDaysOverdue}
                onChange={(e) => setMaxDaysOverdue(e.target.value)}
                inputProps={{ min: 1 }}
              />
              <TextField
                type="number"
                size="small"
                fullWidth
                label={t('reports:schedules.minOverdueAmount')}
                value={minOverdueAmount}
                onChange={(e) => setMinOverdueAmount(e.target.value)}
                inputProps={{ min: 0 }}
              />
            </Stack>
          )}

          <TextField
            size="small"
            fullWidth
            multiline
            minRows={2}
            label={t('reports:schedules.recipients')}
            value={recipientsText}
            onChange={(e) => setRecipientsText(e.target.value)}
            inputProps={{ 'data-testid': 'schedule-recipients-input' }}
          />

          <FormControlLabel
            control={<Switch checked={active} onChange={(e) => setActive(e.target.checked)} />}
            label={t('reports:schedules.active')}
          />
        </Stack>
      </DialogContent>
      <DialogActions>
        <Button onClick={onClose}>{t('common:cancel', { defaultValue: 'Cancel' })}</Button>
        <Button
          variant="contained"
          disabled={saving}
          onClick={() => void handleSubmit()}
          data-testid="schedule-save-btn"
        >
          {t('common:save', { defaultValue: 'Save' })}
        </Button>
      </DialogActions>
    </Dialog>
  );
}

