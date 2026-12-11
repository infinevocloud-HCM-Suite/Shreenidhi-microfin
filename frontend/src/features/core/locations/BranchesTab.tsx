import { useCallback, useEffect, useMemo, useState } from 'react';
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
import { useSearchParams } from 'react-router';
import { toApiError } from '../../../shared/api/client';
import { resolveErrorMessage } from '../../../shared/api/errorMessage';
import type {
  BranchView,
  LocationOption,
  LocationRegionOption,
  RoleLoanType,
} from '../../../shared/api/types';
import { Can } from '../auth/Can';
import { BranchDialog } from './BranchDialog';
import { locationsApi } from './locationsApi';
import type { DialogMode } from './StateDialog';

interface BranchesTabProps {
  stateOptions: LocationOption[];
  regionOptions: LocationRegionOption[];
  onOptionsChanged: () => void;
}

export function BranchesTab({
  stateOptions,
  regionOptions,
  onOptionsChanged,
}: BranchesTabProps) {
  const { t } = useTranslation(['locations', 'errors']);
  const [searchParams, setSearchParams] = useSearchParams();

  const urlQ = searchParams.get('q') ?? '';
  const stateFilter = searchParams.get('stateId') ?? '';
  const regionFilter = searchParams.get('regionId') ?? '';
  const typeFilter = (searchParams.get('branchType') ?? '') as '' | RoleLoanType;
  const statusFilter = (searchParams.get('status') ?? 'all') as 'all' | 'active' | 'inactive';
  const page = Math.max(0, Number(searchParams.get('page') ?? '0') || 0);

  const [qInput, setQInput] = useState(urlQ);
  const [rows, setRows] = useState<BranchView[]>([]);
  const [totalElements, setTotalElements] = useState(0);
  const [loading, setLoading] = useState(true);
  const [errorMsg, setErrorMsg] = useState<string | null>(null);

  const [dialogOpen, setDialogOpen] = useState(false);
  const [dialogMode, setDialogMode] = useState<DialogMode>('view');
  const [selected, setSelected] = useState<BranchView | null>(null);

  useEffect(() => {
    setQInput(urlQ);
  }, [urlQ]);

  const updateUrlParams = useCallback(
    (patch: Record<string, string | null>) => {
      const next = new URLSearchParams(searchParams);
      for (const [k, v] of Object.entries(patch)) {
        if (v === null || v === '') next.delete(k);
        else next.set(k, v);
      }
      setSearchParams(next, { replace: true });
    },
    [searchParams, setSearchParams],
  );

  useEffect(() => {
    const trimmed = qInput.trim();
    if (trimmed === urlQ) return;
    const timer = window.setTimeout(() => {
      updateUrlParams({ q: trimmed || null, page: null });
    }, 300);
    return () => window.clearTimeout(timer);
  }, [qInput, urlQ, updateUrlParams]);

  const filteredRegions = useMemo(() => {
    if (!stateFilter) return regionOptions;
    const sid = Number(stateFilter);
    return regionOptions.filter((r) => r.stateId === sid);
  }, [regionOptions, stateFilter]);

  const load = useCallback(async () => {
    setLoading(true);
    setErrorMsg(null);
    try {
      const res = await locationsApi.listBranches({
        q: urlQ || undefined,
        stateId: stateFilter ? Number(stateFilter) : undefined,
        regionId: regionFilter ? Number(regionFilter) : undefined,
        branchType: typeFilter || undefined,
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
  }, [urlQ, stateFilter, regionFilter, typeFilter, statusFilter, page, t]);

  useEffect(() => {
    void load();
  }, [load]);

  const showOpenLoans = rows.some((r) => r.openLoans !== null && r.openLoans !== undefined);
  const hasFilters =
    Boolean(urlQ) ||
    Boolean(stateFilter) ||
    Boolean(regionFilter) ||
    Boolean(typeFilter) ||
    statusFilter !== 'all';

  return (
    <Stack spacing={2}>
      <Stack
        direction={{ xs: 'column', md: 'row' }}
        spacing={1.5}
        alignItems={{ md: 'center' }}
        justifyContent="space-between"
      >
        <Stack direction={{ xs: 'column', sm: 'row' }} spacing={1.5} flex={1} flexWrap="wrap">
          <TextField
            size="small"
            label={t('locations:filters.searchBranches')}
            value={qInput}
            onChange={(e) => setQInput(e.target.value)}
            sx={{ minWidth: { sm: 200 } }}
          />
          <FormControl size="small" sx={{ minWidth: 150 }}>
            <InputLabel id="branches-state-label">{t('locations:filters.state')}</InputLabel>
            <Select
              labelId="branches-state-label"
              label={t('locations:filters.state')}
              value={stateFilter}
              onChange={(e) => {
                const nextState = e.target.value;
                const keepRegion =
                  regionFilter &&
                  (!nextState ||
                    regionOptions.some(
                      (r) => String(r.id) === regionFilter && String(r.stateId) === nextState,
                    ));
                updateUrlParams({
                  stateId: nextState || null,
                  regionId: keepRegion ? regionFilter : null,
                  page: null,
                });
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
          <FormControl size="small" sx={{ minWidth: 150 }}>
            <InputLabel id="branches-region-label">{t('locations:filters.region')}</InputLabel>
            <Select
              labelId="branches-region-label"
              label={t('locations:filters.region')}
              value={regionFilter}
              onChange={(e) =>
                updateUrlParams({ regionId: e.target.value || null, page: null })
              }
            >
              <MenuItem value="">{t('locations:filters.allRegions')}</MenuItem>
              {filteredRegions.map((r) => (
                <MenuItem key={r.id} value={String(r.id)}>
                  {r.name}
                </MenuItem>
              ))}
            </Select>
          </FormControl>
          <FormControl size="small" sx={{ minWidth: 140 }}>
            <InputLabel id="branches-type-label">{t('locations:filters.branchType')}</InputLabel>
            <Select
              labelId="branches-type-label"
              label={t('locations:filters.branchType')}
              value={typeFilter}
              onChange={(e) =>
                updateUrlParams({ branchType: e.target.value || null, page: null })
              }
            >
              <MenuItem value="">{t('locations:filters.allTypes')}</MenuItem>
              <MenuItem value="BUSINESS">{t('locations:branchTypes.BUSINESS')}</MenuItem>
              <MenuItem value="GROUP">{t('locations:branchTypes.GROUP')}</MenuItem>
              <MenuItem value="BOTH">{t('locations:branchTypes.BOTH')}</MenuItem>
            </Select>
          </FormControl>
          <FormControl size="small" sx={{ minWidth: 130 }}>
            <InputLabel id="branches-status-label">{t('locations:filters.status')}</InputLabel>
            <Select
              labelId="branches-status-label"
              label={t('locations:filters.status')}
              value={statusFilter}
              onChange={(e) =>
                updateUrlParams({
                  status: e.target.value === 'all' ? null : e.target.value,
                  page: null,
                })
              }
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
            {t('locations:actions.addBranch')}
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
              <TableCell>{t('locations:table.type')}</TableCell>
              <TableCell>{t('locations:table.region')}</TableCell>
              <TableCell>{t('locations:table.state')}</TableCell>
              <TableCell align="right">{t('locations:table.activeUsers')}</TableCell>
              {showOpenLoans && (
                <TableCell align="right">{t('locations:table.openLoans')}</TableCell>
              )}
              <TableCell>{t('locations:table.status')}</TableCell>
            </TableRow>
          </TableHead>
          <TableBody>
            {!loading && rows.length === 0 ? (
              <TableRow>
                <TableCell colSpan={showOpenLoans ? 8 : 7} align="center" sx={{ py: 4 }}>
                  <Typography variant="body2" color="text.secondary">
                    {hasFilters
                      ? t('locations:table.emptyBranchesFiltered')
                      : t('locations:table.emptyBranches')}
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
                    <Chip size="small" label={t(`locations:branchTypes.${row.branchType}`)} />
                  </TableCell>
                  <TableCell>
                    <Stack direction="row" spacing={0.75} alignItems="center">
                      <span>{row.regionName}</span>
                      {!row.regionActive && (
                        <Typography variant="caption" color="text.secondary">
                          ({t('locations:status.parentInactive')})
                        </Typography>
                      )}
                    </Stack>
                  </TableCell>
                  <TableCell>{row.stateName}</TableCell>
                  <TableCell align="right">{row.activeUsers}</TableCell>
                  {showOpenLoans && <TableCell align="right">{row.openLoans ?? 0}</TableCell>}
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
        onPageChange={(_, next) =>
          updateUrlParams({ page: next > 0 ? String(next) : null })
        }
      />

      <BranchDialog
        open={dialogOpen}
        mode={dialogMode}
        branch={selected}
        stateOptions={stateOptions}
        regionOptions={regionOptions}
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
