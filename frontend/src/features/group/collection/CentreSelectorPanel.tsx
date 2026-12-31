import { useCallback, useEffect, useState } from 'react';
import {
  Alert,
  Box,
  Button,
  Card,
  CardContent,
  Checkbox,
  FormControl,
  FormControlLabel,
  InputLabel,
  LinearProgress,
  MenuItem,
  Paper,
  Select,
  Stack,
  Table,
  TableBody,
  TableCell,
  TableContainer,
  TableHead,
  TablePagination,
  TableRow,
  TextField,
  Typography,
  useMediaQuery,
  useTheme,
} from '@mui/material';
import { useTranslation } from 'react-i18next';
import { toApiError } from '../../../shared/api/client';
import { resolveErrorMessage } from '../../../shared/api/errorMessage';
import { formatMoney } from '../../../shared/format';
import { useMyBranches } from '../../../shared/filters/useMyBranches';
import { useCan } from '../../core/auth/useCan';
import {
  centreCollectionApi,
  type CentreCollectionSummaryRow,
} from './centreCollectionApi';

interface CentreSelectorPanelProps {
  onSelectCentre: (centreId: number) => void;
}

const MEETING_DAY_OPTIONS = [
  { value: 'ALL', labelKey: 'centreCollection:filters.allDays' },
  { value: 'TODAY', labelKey: 'centreCollection:filters.today' },
  { value: 'MON', labelKey: 'centreCollection:days.MON' },
  { value: 'TUE', labelKey: 'centreCollection:days.TUE' },
  { value: 'WED', labelKey: 'centreCollection:days.WED' },
  { value: 'THU', labelKey: 'centreCollection:days.THU' },
  { value: 'FRI', labelKey: 'centreCollection:days.FRI' },
  { value: 'SAT', labelKey: 'centreCollection:days.SAT' },
  { value: 'SUN', labelKey: 'centreCollection:days.SUN' },
  { value: 'DAILY', labelKey: 'centreCollection:days.DAILY' },
];

export function CentreSelectorPanel({ onSelectCentre }: CentreSelectorPanelProps) {
  const { t } = useTranslation(['centreCollection', 'errors']);
  const theme = useTheme();
  const isPhone = useMediaQuery(theme.breakpoints.down('md'));
  const canBranches = useCan('account.branches');
  const { branches, scope } = useMyBranches('collection.centre_sheet.view', canBranches);

  const isOwn = scope === 'OWN';
  const singleBranchId = !isOwn && branches.length === 1 ? String(branches[0].id) : '';

  const [q, setQ] = useState('');
  const [branchId, setBranchId] = useState<string>('');
  const [meetingDay, setMeetingDay] = useState<string>('ALL');
  const [includeInactive, setIncludeInactive] = useState(false);
  const [page, setPage] = useState(0);
  const [size, setSize] = useState(20);

  const [rows, setRows] = useState<CentreCollectionSummaryRow[]>([]);
  const [totalElements, setTotalElements] = useState(0);
  const [loading, setLoading] = useState(false);
  const [errorMsg, setErrorMsg] = useState<string | null>(null);

  const effectiveBranchId = isOwn ? '' : branchId || singleBranchId;

  const loadCentres = useCallback(() => {
    let active = true;
    const trimmedQ = q.trim();
    if (trimmedQ.length === 1) {
      return () => {
        active = false;
      };
    }
    setLoading(true);
    setErrorMsg(null);
    centreCollectionApi
      .listCentres({
        q: trimmedQ.length >= 2 ? trimmedQ : null,
        branchId: effectiveBranchId || null,
        meetingDay,
        includeInactive,
        page,
        size,
      })
      .then((res) => {
        if (!active) return;
        setRows(res.content);
        setTotalElements(res.totalElements);
        setLoading(false);
      })
      .catch((err) => {
        if (!active) return;
        setErrorMsg(resolveErrorMessage(toApiError(err), t));
        setLoading(false);
      });
    return () => {
      active = false;
    };
  }, [q, effectiveBranchId, meetingDay, includeInactive, page, size, t]);

  useEffect(() => loadCentres(), [loadCentres]);

  return (
    <Stack spacing={2} data-testid="centre-selector-panel">
      <Paper variant="outlined" sx={{ p: 2 }}>
        <Stack direction={{ xs: 'column', sm: 'row' }} spacing={1.5} alignItems={{ sm: 'center' }} flexWrap="wrap" useFlexGap>
          <TextField
            size="small"
            label={t('centreCollection:filters.q')}
            value={q}
            onChange={(e) => {
              setQ(e.target.value);
              setPage(0);
            }}
            sx={{ minWidth: { xs: '100%', sm: 220 } }}
            inputProps={{ 'data-testid': 'centre-filter-q' }}
          />

          {!isOwn && canBranches ? (
            <FormControl size="small" sx={{ minWidth: { xs: '100%', sm: 180 } }}>
              <InputLabel id="centre-sheet-branch-label">{t('centreCollection:filters.branch')}</InputLabel>
              <Select<string>
                labelId="centre-sheet-branch-label"
                label={t('centreCollection:filters.branch')}
                value={effectiveBranchId}
                displayEmpty
                onChange={(e) => {
                  setBranchId(e.target.value);
                  setPage(0);
                }}
                inputProps={{ 'data-testid': 'centre-filter-branch' }}
              >
                {branches.length !== 1 ? (
                  <MenuItem value="">{t('centreCollection:filters.allBranches')}</MenuItem>
                ) : null}
                {branches.map((b) => (
                  <MenuItem key={b.id} value={String(b.id)}>
                    {b.name}
                  </MenuItem>
                ))}
              </Select>
            </FormControl>
          ) : null}

          <FormControl size="small" sx={{ minWidth: { xs: '100%', sm: 160 } }}>
            <InputLabel id="centre-sheet-day-label">{t('centreCollection:filters.meetingDay')}</InputLabel>
            <Select<string>
              labelId="centre-sheet-day-label"
              label={t('centreCollection:filters.meetingDay')}
              value={meetingDay}
              onChange={(e) => {
                setMeetingDay(e.target.value);
                setPage(0);
              }}
              data-testid="centre-filter-day"
            >
              {MEETING_DAY_OPTIONS.map((opt) => (
                <MenuItem key={opt.value} value={opt.value}>
                  {t(opt.labelKey)}
                </MenuItem>
              ))}
            </Select>
          </FormControl>

          <FormControlLabel
            control={
              <Checkbox
                checked={includeInactive}
                onChange={(e) => {
                  setIncludeInactive(e.target.checked);
                  setPage(0);
                }}
                data-testid="centre-filter-inactive"
              />
            }
            label={t('centreCollection:filters.includeInactive')}
          />
        </Stack>
      </Paper>

      {loading ? <LinearProgress /> : null}
      {errorMsg ? (
        <Alert
          severity="error"
          action={
            <Button color="inherit" size="small" onClick={() => loadCentres()}>
              {t('centreCollection:actions.retry')}
            </Button>
          }
        >
          {errorMsg}
        </Alert>
      ) : null}

      {isPhone ? (
        <Stack spacing={1.5} data-testid="centres-collection-card-list">
          {rows.length === 0 && !loading ? (
            <Alert severity="info">{t('centreCollection:centresList.empty')}</Alert>
          ) : (
            rows.map((row) => (
              <Card key={row.centreId} variant="outlined" data-testid={`centre-card-${row.centreId}`}>
                <CardContent sx={{ '&:last-child': { pb: 2 } }}>
                  <Stack spacing={1}>
                    <Stack direction="row" justifyContent="space-between" alignItems="flex-start" spacing={1}>
                      <Box>
                        <Typography variant="subtitle1" fontWeight={700}>
                          {row.centreName}
                        </Typography>
                        <Typography variant="caption" color="text.secondary">
                          {row.centreNumber} · {t(`centreCollection:days.${row.meetingDay}`)}
                          {row.meetingTime ? ` · ${row.meetingTime.slice(0, 5)}` : ''}
                        </Typography>
                        {row.currentAgentName ? (
                          <Typography variant="caption" color="text.secondary" display="block">
                            {row.currentAgentName}
                          </Typography>
                        ) : null}
                      </Box>
                      <Typography variant="subtitle1" fontWeight={700} color="primary">
                        {formatMoney(row.totalDue)}
                      </Typography>
                    </Stack>
                    <Typography variant="body2" color="text.secondary">
                      {t('centreCollection:centresList.loansCount', {
                        due: row.dueLoanCount,
                        collected: row.collectedTodayCount,
                        open: row.openLoanCount,
                      })}
                    </Typography>
                    <Button
                      variant="contained"
                      fullWidth
                      sx={{ minHeight: 44 }}
                      data-testid={`open-centre-${row.centreId}`}
                      onClick={() => onSelectCentre(row.centreId)}
                    >
                      {t('centreCollection:actions.openSheet')}
                    </Button>
                  </Stack>
                </CardContent>
              </Card>
            ))
          )}
        </Stack>
      ) : (
        <TableContainer component={Paper} variant="outlined">
          <Table size="small" data-testid="centres-collection-table">
            <TableHead>
              <TableRow>
                <TableCell>{t('centreCollection:centresList.columns.centre')}</TableCell>
                <TableCell>{t('centreCollection:centresList.columns.meetingDay')}</TableCell>
                <TableCell>{t('centreCollection:centresList.columns.branch')}</TableCell>
                <TableCell>{t('centreCollection:centresList.columns.agent')}</TableCell>
                <TableCell>{t('centreCollection:centresList.columns.loans')}</TableCell>
                <TableCell align="right">{t('centreCollection:centresList.columns.totalDue')}</TableCell>
                <TableCell align="right">{t('centreCollection:centresList.columns.collectedToday')}</TableCell>
                <TableCell align="right">{t('centreCollection:centresList.columns.actions')}</TableCell>
              </TableRow>
            </TableHead>
            <TableBody>
              {rows.length === 0 && !loading ? (
                <TableRow>
                  <TableCell colSpan={8}>
                    <Typography variant="body2" color="text.secondary" sx={{ py: 2, textAlign: 'center' }}>
                      {t('centreCollection:centresList.empty')}
                    </Typography>
                  </TableCell>
                </TableRow>
              ) : (
                rows.map((row) => (
                  <TableRow key={row.centreId} hover data-testid={`centre-row-${row.centreId}`}>
                    <TableCell>
                      <Typography variant="body2" fontWeight={600}>
                        {row.centreName}
                      </Typography>
                      <Typography variant="caption" color="text.secondary">
                        {row.centreNumber}
                      </Typography>
                    </TableCell>
                    <TableCell>
                      <Typography variant="body2">
                        {t(`centreCollection:days.${row.meetingDay}`)}
                      </Typography>
                      {row.meetingTime || row.meetingPlace ? (
                        <Typography variant="caption" color="text.secondary" display="block">
                          {[row.meetingTime?.slice(0, 5), row.meetingPlace].filter(Boolean).join(' · ')}
                        </Typography>
                      ) : null}
                    </TableCell>
                    <TableCell>{row.branchName}</TableCell>
                    <TableCell>{row.currentAgentName ?? '—'}</TableCell>
                    <TableCell>
                      {t('centreCollection:centresList.loansCount', {
                        due: row.dueLoanCount,
                        collected: row.collectedTodayCount,
                        open: row.openLoanCount,
                      })}
                    </TableCell>
                    <TableCell align="right">
                      <Typography variant="body2" fontWeight={700}>
                        {formatMoney(row.totalDue)}
                      </Typography>
                    </TableCell>
                    <TableCell align="right">{formatMoney(row.collectedToday)}</TableCell>
                    <TableCell align="right">
                      <Button
                        size="small"
                        variant="contained"
                        data-testid={`open-centre-${row.centreId}`}
                        onClick={() => onSelectCentre(row.centreId)}
                        sx={{ minHeight: 36 }}
                      >
                        {t('centreCollection:actions.openSheet')}
                      </Button>
                    </TableCell>
                  </TableRow>
                ))
              )}
            </TableBody>
          </Table>
        </TableContainer>
      )}

      <TablePagination
        component="div"
        count={totalElements}
        page={page}
        rowsPerPage={size}
        rowsPerPageOptions={[10, 20, 50, 100]}
        onPageChange={(_, nextPage) => setPage(nextPage)}
        onRowsPerPageChange={(e) => {
          setSize(Number(e.target.value));
          setPage(0);
        }}
      />
    </Stack>
  );
}
