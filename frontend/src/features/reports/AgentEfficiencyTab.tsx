import { useCallback, useEffect, useState } from 'react';
import {
  Alert,
  FormControl,
  InputLabel,
  LinearProgress,
  MenuItem,
  Paper,
  Select,
  Stack,
  Tab,
  Table,
  TableBody,
  TableCell,
  TableContainer,
  TableFooter,
  TableHead,
  TableRow,
  Tabs,
  TextField,
} from '@mui/material';
import { useTranslation } from 'react-i18next';
import { toApiError } from '../../shared/api/client';
import { resolveErrorMessage } from '../../shared/api/errorMessage';
import { APP_TIMEZONE, dayjs, formatDate, formatMoney, formatPercent } from '../../shared/format';
import { useMyBranches } from '../../shared/filters/useMyBranches';
import { ReportExportButtons } from './ReportExportButtons';
import { reportsApi, type AgentEfficiencyResponse } from './reportsApi';

type EffSheet = 'AGENTS' | 'DAYS' | 'MISSED' | 'RECEIPTS';

export function AgentEfficiencyTab() {
  const { t } = useTranslation(['reports', 'errors']);
  const { branches, scope } = useMyBranches('report.agent_efficiency.view', true);
  const today = dayjs().tz(APP_TIMEZONE).format('YYYY-MM-DD');
  const monthStart = dayjs().tz(APP_TIMEZONE).startOf('month').format('YYYY-MM-DD');

  const [from, setFrom] = useState(monthStart);
  const [to, setTo] = useState(today);
  const [branchId, setBranchId] = useState('');
  const [sheet, setSheet] = useState<EffSheet>('AGENTS');

  const [data, setData] = useState<AgentEfficiencyResponse | null>(null);
  const [loading, setLoading] = useState(false);
  const [errorMsg, setErrorMsg] = useState<string | null>(null);

  const buildParams = useCallback(
    () => ({
      from,
      to,
      branchId: branchId || undefined,
    }),
    [from, to, branchId],
  );

  const load = useCallback(async () => {
    setLoading(true);
    setErrorMsg(null);
    try {
      const res = await reportsApi.agentEfficiency(buildParams());
      setData(res);
    } catch (err) {
      setErrorMsg(resolveErrorMessage(toApiError(err), t));
      setData(null);
    } finally {
      setLoading(false);
    }
  }, [buildParams, t]);

  useEffect(() => {
    void load();
  }, [load]);

  return (
    <Stack spacing={2} data-testid="agent-efficiency-tab">
      <Stack direction={{ xs: 'column', md: 'row' }} spacing={1.5} alignItems={{ md: 'center' }} flexWrap="wrap">
        <TextField
          type="date"
          size="small"
          label={t('reports:common.from')}
          value={from}
          onChange={(e) => setFrom(e.target.value)}
          slotProps={{ inputLabel: { shrink: true } }}
          inputProps={{ 'data-testid': 'eff-from-input' }}
        />
        <TextField
          type="date"
          size="small"
          label={t('reports:common.to')}
          value={to}
          onChange={(e) => setTo(e.target.value)}
          slotProps={{ inputLabel: { shrink: true } }}
          inputProps={{ 'data-testid': 'eff-to-input' }}
        />
        {scope !== 'OWN' && (
          <FormControl size="small" sx={{ minWidth: 180 }}>
            <InputLabel>{t('reports:common.branch')}</InputLabel>
            <Select
              label={t('reports:common.branch')}
              value={branchId}
              onChange={(e) => setBranchId(e.target.value)}
              data-testid="eff-branch-select"
            >
              <MenuItem value="">
                {scope === 'ALL' ? t('reports:common.allBranches') : t('reports:common.myBranches')}
              </MenuItem>
              {branches.map((b) => (
                <MenuItem key={b.id} value={String(b.id)}>
                  {b.name}
                </MenuItem>
              ))}
            </Select>
          </FormControl>
        )}
        <ReportExportButtons
          onExport={(fmt) => reportsApi.exportAgentEfficiency(buildParams(), fmt)}
        />
      </Stack>

      <Tabs value={sheet} onChange={(_, v: EffSheet) => setSheet(v)} variant="scrollable" scrollButtons="auto">
        <Tab value="AGENTS" label={t('reports:efficiency.sheets.agents')} />
        <Tab value="DAYS" label={t('reports:efficiency.sheets.days')} />
        <Tab value="MISSED" label={t('reports:efficiency.sheets.missed')} />
        <Tab value="RECEIPTS" label={t('reports:efficiency.sheets.receipts')} />
      </Tabs>

      {loading && <LinearProgress />}
      {errorMsg && <Alert severity="error">{errorMsg}</Alert>}

      {data && sheet === 'AGENTS' && (
        <TableContainer component={Paper} variant="outlined">
          <Table size="small">
            <TableHead>
              <TableRow>
                <TableCell>{t('reports:efficiency.columns.agent')}</TableCell>
                <TableCell align="right">{t('reports:efficiency.columns.loans')}</TableCell>
                <TableCell align="right">{t('reports:efficiency.columns.expected')}</TableCell>
                <TableCell align="right">{t('reports:efficiency.columns.collected')}</TableCell>
                <TableCell align="right">{t('reports:efficiency.columns.efficiency')}</TableCell>
                <TableCell align="right">{t('reports:efficiency.columns.advance')}</TableCell>
                <TableCell align="right">{t('reports:efficiency.columns.penaltyCollected')}</TableCell>
                <TableCell align="right">{t('reports:efficiency.columns.missedCount')}</TableCell>
                <TableCell align="right">{t('reports:efficiency.columns.missedAmount')}</TableCell>
                <TableCell align="right">{t('reports:efficiency.columns.overdue')}</TableCell>
                <TableCell align="right">{t('reports:efficiency.columns.collectedForOthers')}</TableCell>
              </TableRow>
            </TableHead>
            <TableBody>
              {data.rows.length > 0 ? (
                data.rows.map((r, idx) => (
                  <TableRow key={r.agentUserId ?? `unassigned-${idx}`} hover>
                    <TableCell>{r.agentName}</TableCell>
                    <TableCell align="right">{r.loans}</TableCell>
                    <TableCell align="right">{formatMoney(r.expected)}</TableCell>
                    <TableCell align="right">{formatMoney(r.collected)}</TableCell>
                    <TableCell align="right" data-testid={`eff-pct-${idx}`}>
                      {formatPercent(r.efficiencyPercent)}
                    </TableCell>
                    <TableCell align="right">{formatMoney(r.advance)}</TableCell>
                    <TableCell align="right">{formatMoney(r.penaltyCollected)}</TableCell>
                    <TableCell align="right">{r.missedCount}</TableCell>
                    <TableCell align="right">{formatMoney(r.missedAmount)}</TableCell>
                    <TableCell align="right">{formatMoney(r.overdue)}</TableCell>
                    <TableCell align="right">{formatMoney(r.collectedForOthers)}</TableCell>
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
            <TableFooter>
              <TableRow>
                <TableCell><strong>{data.total.agentName}</strong></TableCell>
                <TableCell align="right"><strong>{data.total.loans}</strong></TableCell>
                <TableCell align="right"><strong>{formatMoney(data.total.expected)}</strong></TableCell>
                <TableCell align="right"><strong>{formatMoney(data.total.collected)}</strong></TableCell>
                <TableCell align="right"><strong>{formatPercent(data.total.efficiencyPercent)}</strong></TableCell>
                <TableCell align="right"><strong>{formatMoney(data.total.advance)}</strong></TableCell>
                <TableCell align="right"><strong>{formatMoney(data.total.penaltyCollected)}</strong></TableCell>
                <TableCell align="right"><strong>{data.total.missedCount}</strong></TableCell>
                <TableCell align="right"><strong>{formatMoney(data.total.missedAmount)}</strong></TableCell>
                <TableCell align="right"><strong>{formatMoney(data.total.overdue)}</strong></TableCell>
                <TableCell align="right"><strong>{formatMoney(data.total.collectedForOthers)}</strong></TableCell>
              </TableRow>
            </TableFooter>
          </Table>
        </TableContainer>
      )}

      {data && sheet === 'DAYS' && (
        <TableContainer component={Paper} variant="outlined">
          <Table size="small">
            <TableHead>
              <TableRow>
                <TableCell>{t('reports:efficiency.columns.date')}</TableCell>
                <TableCell>{t('reports:efficiency.columns.agent')}</TableCell>
                <TableCell align="right">{t('reports:efficiency.columns.expected')}</TableCell>
                <TableCell align="right">{t('reports:efficiency.columns.collected')}</TableCell>
              </TableRow>
            </TableHead>
            <TableBody>
              {data.days.map((d, idx) => (
                <TableRow key={`${d.date}-${d.agentUserId ?? 'u'}-${idx}`} hover>
                  <TableCell>{formatDate(d.date)}</TableCell>
                  <TableCell>{d.agentName}</TableCell>
                  <TableCell align="right">{formatMoney(d.expected)}</TableCell>
                  <TableCell align="right">{formatMoney(d.collected)}</TableCell>
                </TableRow>
              ))}
            </TableBody>
          </Table>
        </TableContainer>
      )}

      {data && sheet === 'MISSED' && (
        <TableContainer component={Paper} variant="outlined">
          <Table size="small">
            <TableHead>
              <TableRow>
                <TableCell>{t('reports:efficiency.columns.loanNumber')}</TableCell>
                <TableCell>{t('reports:efficiency.columns.borrower')}</TableCell>
                <TableCell>{t('reports:efficiency.columns.agent')}</TableCell>
                <TableCell>{t('reports:efficiency.columns.dueDate')}</TableCell>
                <TableCell align="right">{t('reports:efficiency.columns.missedAmount')}</TableCell>
              </TableRow>
            </TableHead>
            <TableBody>
              {data.missed.map((m, idx) => (
                <TableRow key={`${m.loanNumber}-${m.dueDate}-${idx}`} hover>
                  <TableCell>{m.loanNumber}</TableCell>
                  <TableCell>{m.borrowerName}</TableCell>
                  <TableCell>{m.agentName}</TableCell>
                  <TableCell>{formatDate(m.dueDate)}</TableCell>
                  <TableCell align="right">{formatMoney(m.amount)}</TableCell>
                </TableRow>
              ))}
            </TableBody>
          </Table>
        </TableContainer>
      )}

      {data && sheet === 'RECEIPTS' && (
        <TableContainer component={Paper} variant="outlined">
          <Table size="small">
            <TableHead>
              <TableRow>
                <TableCell>{t('reports:efficiency.columns.date')}</TableCell>
                <TableCell>{t('reports:efficiency.columns.receiptNo')}</TableCell>
                <TableCell>{t('reports:efficiency.columns.loanNumber')}</TableCell>
                <TableCell>{t('reports:efficiency.columns.creditedAgent')}</TableCell>
                <TableCell>{t('reports:efficiency.columns.collectedBy')}</TableCell>
                <TableCell align="right">{t('reports:efficiency.columns.emiPart')}</TableCell>
                <TableCell align="right">{t('reports:efficiency.columns.penaltyPart')}</TableCell>
              </TableRow>
            </TableHead>
            <TableBody>
              {data.receipts.map((r) => (
                <TableRow key={r.receiptNumber} hover>
                  <TableCell>{formatDate(r.receiptDate)}</TableCell>
                  <TableCell>{r.receiptNumber}</TableCell>
                  <TableCell>{r.loanNumber}</TableCell>
                  <TableCell>{r.creditedAgentName}</TableCell>
                  <TableCell>{r.collectedByName}</TableCell>
                  <TableCell align="right">{formatMoney(r.emiPart)}</TableCell>
                  <TableCell align="right">{formatMoney(r.penaltyPart)}</TableCell>
                </TableRow>
              ))}
            </TableBody>
          </Table>
        </TableContainer>
      )}
    </Stack>
  );
}

