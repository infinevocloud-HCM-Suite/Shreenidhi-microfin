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
import type { StateView } from '../../../shared/api/types';
import { Can } from '../auth/Can';
import { locationsApi } from './locationsApi';
import { StateDialog, type DialogMode } from './StateDialog';

interface StatesTabProps {
  onOptionsChanged: () => void;
}

export function StatesTab({ onOptionsChanged }: StatesTabProps) {
  const { t } = useTranslation(['locations', 'errors']);

  const [qInput, setQInput] = useState('');
  const [debouncedQ, setDebouncedQ] = useState('');
  const [statusFilter, setStatusFilter] = useState<'all' | 'active' | 'inactive'>('all');
  const [page, setPage] = useState(0);

  const [rows, setRows] = useState<StateView[]>([]);
  const [totalElements, setTotalElements] = useState(0);
  const [loading, setLoading] = useState(true);
  const [errorMsg, setErrorMsg] = useState<string | null>(null);

  const [dialogOpen, setDialogOpen] = useState(false);
  const [dialogMode, setDialogMode] = useState<DialogMode>('view');
  const [selected, setSelected] = useState<StateView | null>(null);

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
      const res = await locationsApi.listStates({
        q: debouncedQ || undefined,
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
  }, [debouncedQ, statusFilter, page, t]);

  useEffect(() => {
    void load();
  }, [load]);

  const hasFilters = Boolean(debouncedQ) || statusFilter !== 'all';

  return (
    <Stack spacing={2}>
      <Stack
        direction={{ xs: 'column', sm: 'row' }}
        spacing={1.5}
        alignItems={{ sm: 'center' }}
        justifyContent="space-between"
      >
        <Stack direction={{ xs: 'column', sm: 'row' }} spacing={1.5} flex={1}>
          <TextField
            size="small"
            label={t('locations:filters.searchStates')}
            value={qInput}
            onChange={(e) => setQInput(e.target.value)}
            sx={{ minWidth: { sm: 220 } }}
          />
          <FormControl size="small" sx={{ minWidth: 140 }}>
            <InputLabel id="states-status-label">{t('locations:filters.status')}</InputLabel>
            <Select
              labelId="states-status-label"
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
            {t('locations:actions.addState')}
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
              <TableCell align="right">{t('locations:table.activeRegions')}</TableCell>
              <TableCell>{t('locations:table.status')}</TableCell>
            </TableRow>
          </TableHead>
          <TableBody>
            {!loading && rows.length === 0 ? (
              <TableRow>
                <TableCell colSpan={4} align="center" sx={{ py: 4 }}>
                  <Typography variant="body2" color="text.secondary">
                    {hasFilters ? t('locations:table.emptyStatesFiltered') : t('locations:table.emptyStates')}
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
                  <TableCell align="right">{row.activeRegions}</TableCell>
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

      <StateDialog
        open={dialogOpen}
        mode={dialogMode}
        state={selected}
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
