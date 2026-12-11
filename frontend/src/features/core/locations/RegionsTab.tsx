import { useCallback, useEffect, useState } from 'react';
import AddIcon from '@mui/icons-material/Add';
import {
  Alert,
  Button,
  Chip,
  FormControl,
  InputLabel,
  LinearProgress,
  MenuItem,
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
} from '@mui/material';
import { useTranslation } from 'react-i18next';
import { toApiError } from '../../../shared/api/client';
import { resolveErrorMessage } from '../../../shared/api/errorMessage';
import type { LocationOption, RegionView } from '../../../shared/api/types';
import { Can } from '../auth/Can';
import { locationsApi } from './locationsApi';
import { RegionDialog } from './RegionDialog';
import type { DialogMode } from './StateDialog';

interface RegionsTabProps {
  stateOptions: LocationOption[];
  onOptionsChanged: () => void;
}

export function RegionsTab({ stateOptions, onOptionsChanged }: RegionsTabProps) {
  const { t } = useTranslation(['locations', 'errors']);

  const [qInput, setQInput] = useState('');
  const [debouncedQ, setDebouncedQ] = useState('');
  const [stateFilter, setStateFilter] = useState<string>('');
  const [statusFilter, setStatusFilter] = useState<'all' | 'active' | 'inactive'>('all');
  const [page, setPage] = useState(0);

  const [rows, setRows] = useState<RegionView[]>([]);
  const [totalElements, setTotalElements] = useState(0);
  const [loading, setLoading] = useState(true);
  const [errorMsg, setErrorMsg] = useState<string | null>(null);

  const [dialogOpen, setDialogOpen] = useState(false);
  const [dialogMode, setDialogMode] = useState<DialogMode>('view');
  const [selected, setSelected] = useState<RegionView | null>(null);

  useEffect(() => {
    const timer = window.setTimeout(() => {
      setDebouncedQ(qInput.trim());
      setPage(0);
    }, 300);
    return () => window.clearTimeout(timer);
  }, [qInput]);

  const load = useCallback(async () => {
    setLoading(true);
    setErrorMsg(null);
    try {
      const res = await locationsApi.listRegions({
        q: debouncedQ || undefined,
        stateId: stateFilter ? Number(stateFilter) : undefined,
        active: statusFilter === 'all' ? undefined : statusFilter === 'active',
        page,
        size: 20,
      });
      setRows(res.content);
      setTotalElements(res.totalElements);
    } catch (err) {
      setErrorMsg(resolveErrorMessage(toApiError(err), t));
    } finally {
      setLoading(false);
    }
  }, [debouncedQ, stateFilter, statusFilter, page, t]);

  useEffect(() => {
    void load();
  }, [load]);

  const hasFilters = Boolean(debouncedQ) || Boolean(stateFilter) || statusFilter !== 'all';

  return (
    <Stack spacing={2}>
      <Stack
        direction={{ xs: 'column', sm: 'row' }}
        spacing={1.5}
        alignItems={{ sm: 'center' }}
        justifyContent="space-between"
      >
        <Stack direction={{ xs: 'column', sm: 'row' }} spacing={1.5} flex={1} flexWrap="wrap">
          <TextField
            size="small"
            label={t('locations:filters.searchRegions')}
            value={qInput}
            onChange={(e) => setQInput(e.target.value)}
            sx={{ minWidth: { sm: 200 } }}
          />
          <FormControl size="small" sx={{ minWidth: 160 }}>
            <InputLabel id="regions-state-filter-label">{t('locations:filters.state')}</InputLabel>
            <Select
              labelId="regions-state-filter-label"
              label={t('locations:filters.state')}
              value={stateFilter}
              onChange={(e) => {
                setStateFilter(e.target.value);
                setPage(0);
              }}
            >
              <MenuItem value="">{t('locations:filters.allStates')}</MenuItem>
              {stateOptions.map((s) => (
                <MenuItem key={s.id} value={String(s.id)}>
                  {s.name}
                </MenuItem>
              ))}
            </Select>
          </FormControl>
          <FormControl size="small" sx={{ minWidth: 140 }}>
            <InputLabel id="regions-status-label">{t('locations:filters.status')}</InputLabel>
            <Select
              labelId="regions-status-label"
              label={t('locations:filters.status')}
              value={statusFilter}
              onChange={(e) => {
                setStatusFilter(e.target.value as 'all' | 'active' | 'inactive');
                setPage(0);
              }}
            >
              <MenuItem value="all">{t('locations:filters.statusAll')}</MenuItem>
              <MenuItem value="active">{t('locations:filters.statusActive')}</MenuItem>
              <MenuItem value="inactive">{t('locations:filters.statusInactive')}</MenuItem>
            </Select>
          </FormControl>
        </Stack>

        <Can action="location.edit">
          <Button
            variant="contained"
            startIcon={<AddIcon />}
            onClick={() => {
              setSelected(null);
              setDialogMode('new');
              setDialogOpen(true);
            }}
          >
            {t('locations:actions.addRegion')}
          </Button>
        </Can>
      </Stack>

      {loading && <LinearProgress />}
      {errorMsg && <Alert severity="error">{errorMsg}</Alert>}

      <TableContainer sx={{ overflowX: 'auto' }}>
        <Table size="small">
          <TableHead>
            <TableRow>
              <TableCell>{t('locations:table.code')}</TableCell>
              <TableCell>{t('locations:table.name')}</TableCell>
              <TableCell>{t('locations:table.state')}</TableCell>
              <TableCell align="right">{t('locations:table.activeBranches')}</TableCell>
              <TableCell>{t('locations:table.status')}</TableCell>
            </TableRow>
          </TableHead>
          <TableBody>
            {!loading && rows.length === 0 ? (
              <TableRow>
                <TableCell colSpan={5} align="center" sx={{ py: 4 }}>
                  <Typography variant="body2" color="text.secondary">
                    {hasFilters ? t('locations:table.emptyRegionsFiltered') : t('locations:table.emptyRegions')}
                  </Typography>
                </TableCell>
              </TableRow>
            ) : (
              rows.map((row) => (
                <TableRow
                  key={row.id}
                  hover
                  sx={{ cursor: 'pointer' }}
                  onClick={() => {
                    setSelected(row);
                    setDialogMode('view');
                    setDialogOpen(true);
                  }}
                >
                  <TableCell>{row.code}</TableCell>
                  <TableCell>{row.name}</TableCell>
                  <TableCell>
                    <Stack direction="row" spacing={0.75} alignItems="center">
                      <span>{row.stateName}</span>
                      {!row.stateActive && (
                        <Typography variant="caption" color="text.secondary">
                          ({t('locations:status.parentInactive')})
                        </Typography>
                      )}
                    </Stack>
                  </TableCell>
                  <TableCell align="right">{row.activeBranches}</TableCell>
                  <TableCell>
                    <Chip
                      size="small"
                      color={row.active ? 'success' : 'default'}
                      label={row.active ? t('locations:status.active') : t('locations:status.inactive')}
                    />
                  </TableCell>
                </TableRow>
              ))
            )}
          </TableBody>
        </Table>
      </TableContainer>

      <TablePagination
        component="div"
        count={totalElements}
        page={page}
        rowsPerPage={20}
        rowsPerPageOptions={[20]}
        onPageChange={(_, next) => setPage(next)}
      />

      <RegionDialog
        open={dialogOpen}
        mode={dialogMode}
        region={selected}
        stateOptions={stateOptions}
        onModeChange={setDialogMode}
        onClose={() => setDialogOpen(false)}
        onSaved={() => {
          void load();
          onOptionsChanged();
        }}
      />
    </Stack>
  );
}
