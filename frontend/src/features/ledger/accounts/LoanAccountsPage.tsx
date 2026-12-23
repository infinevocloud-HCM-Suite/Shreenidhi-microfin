import { useCallback, useEffect, useMemo, useState } from 'react';
import DownloadIcon from '@mui/icons-material/Download';
import {
  Alert,
  Button,
  FormControl,
  InputLabel,
  LinearProgress,
  MenuItem,
  Select,
  Stack,
  TablePagination,
  Typography,
  useMediaQuery,
  useTheme,
} from '@mui/material';
import { useTranslation } from 'react-i18next';
import { useNavigate, useSearchParams } from 'react-router';
import { toApiError } from '../../../shared/api/client';
import { resolveErrorMessage } from '../../../shared/api/errorMessage';
import { FilterBar } from '../../../shared/filters/FilterBar';
import type { FilterField } from '../../../shared/filters/types';
import { useFilterParams } from '../../../shared/filters/useFilterParams';
import { useMyBranches } from '../../../shared/filters/useMyBranches';
import { Can } from '../../core/auth/Can';
import { LoanAccountCard } from './LoanAccountCard';
import {
  loanAccountsApi,
  type ExportFormat,
  type LoanAccountRow,
  type LoanFilterOptionsDto,
} from './loanAccountsApi';
import { LoanAccountsTable } from './LoanAccountsTable';

const DEFAULT_SORT = 'disbursedOn,desc';

const SORT_OPTIONS = [
  { value: 'disbursedOn,desc', labelKey: 'loans:list.sorts.disbursedOnDesc' },
  { value: 'disbursedOn,asc', labelKey: 'loans:list.sorts.disbursedOnAsc' },
  { value: 'loanNumber,asc', labelKey: 'loans:list.sorts.loanNumberAsc' },
  { value: 'loanNumber,desc', labelKey: 'loans:list.sorts.loanNumberDesc' },
  { value: 'principal,desc', labelKey: 'loans:list.sorts.principalDesc' },
  { value: 'principal,asc', labelKey: 'loans:list.sorts.principalAsc' },
  { value: 'endDate,asc', labelKey: 'loans:list.sorts.endDateAsc' },
  { value: 'endDate,desc', labelKey: 'loans:list.sorts.endDateDesc' },
  { value: 'closedOn,desc', labelKey: 'loans:list.sorts.closedOnDesc' },
  { value: 'closedOn,asc', labelKey: 'loans:list.sorts.closedOnAsc' },
] as const;

export function LoanAccountsPage() {
  const { t } = useTranslation(['loans', 'errors']);
  const theme = useTheme();
  const isPhone = useMediaQuery(theme.breakpoints.down('md'));
  const navigate = useNavigate();
  const [searchParams, setSearchParams] = useSearchParams();

  const { scope } = useMyBranches('loan.account.view', true);
  const [options, setOptions] = useState<LoanFilterOptionsDto | null>(null);
  const [optionsFailed, setOptionsFailed] = useState(false);

  useEffect(() => {
    let active = true;
    loanAccountsApi.filterOptions()
      .then((res) => {
        if (active) setOptions(res);
      })
      .catch(() => {
        if (active) setOptionsFailed(true);
      });
    return () => {
      active = false;
    };
  }, []);

  const filterFields = useMemo<FilterField[]>(() => {
    const statusOptions = (options?.statuses ?? ['ACTIVE', 'OVERDUE', 'NPA', 'CLOSED', 'FORECLOSED', 'WRITTEN_OFF'])
      .map((s) => ({ value: s, label: t(`loans:status.${s}`, { defaultValue: s }) }));
    const productOptions = (options?.products ?? []).map((p) => ({
      value: String(p.id),
      label: p.active ? p.name : `${p.name}${t('loans:list.filters.inactiveSuffix')}`,
    }));

    const fields: FilterField[] = [
      { name: 'q', type: 'search', labelKey: 'loans:list.filters.q' },
    ];
    if (scope !== 'OWN') {
      fields.push({
        name: 'branchId',
        type: 'branch',
        labelKey: 'loans:list.filters.branchId',
        permission: 'loan.account.view',
      });
    }
    fields.push(
      {
        name: 'statuses',
        type: 'select',
        labelKey: 'loans:list.filters.statuses',
        multiple: true,
        options: statusOptions,
      },
      {
        name: 'productId',
        type: 'select',
        labelKey: 'loans:list.filters.productId',
        options: productOptions,
      },
      {
        name: 'disbursedRange',
        type: 'dateRange',
        labelKey: 'loans:list.filters.disbursedRange',
        fromName: 'disbursedFrom',
        toName: 'disbursedTo',
        fromLabelKey: 'loans:list.filters.disbursedFrom',
        toLabelKey: 'loans:list.filters.disbursedTo',
      },
      {
        name: 'closedRange',
        type: 'dateRange',
        labelKey: 'loans:list.filters.closedRange',
        fromName: 'closedFrom',
        toName: 'closedTo',
        fromLabelKey: 'loans:list.filters.closedFrom',
        toLabelKey: 'loans:list.filters.closedTo',
      },
    );
    return fields;
  }, [options, scope, t]);

  const { values } = useFilterParams(filterFields);

  const page = Math.max(0, Number(searchParams.get('page') ?? 0) || 0);
  const rawSize = Number(searchParams.get('size') ?? 20) || 20;
  const size = [10, 20, 50, 100].includes(rawSize) ? rawSize : 20;
  const sort = searchParams.get('sort') || DEFAULT_SORT;

  const queryParams = useMemo(() => ({
    q: typeof values.q === 'string' ? values.q : undefined,
    branchId: scope !== 'OWN' && typeof values.branchId === 'string' ? values.branchId : undefined,
    statuses: Array.isArray(values.statuses) ? values.statuses : undefined,
    productId: typeof values.productId === 'string' ? values.productId : undefined,
    disbursedFrom: typeof values.disbursedFrom === 'string' ? values.disbursedFrom : undefined,
    disbursedTo: typeof values.disbursedTo === 'string' ? values.disbursedTo : undefined,
    closedFrom: typeof values.closedFrom === 'string' ? values.closedFrom : undefined,
    closedTo: typeof values.closedTo === 'string' ? values.closedTo : undefined,
    page,
    size,
    sort,
  }), [values, scope, page, size, sort]);

  const [rows, setRows] = useState<LoanAccountRow[]>([]);
  const [totalElements, setTotalElements] = useState(0);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const [exportError, setExportError] = useState<string | null>(null);
  const [exporting, setExporting] = useState<ExportFormat | null>(null);

  const fetchList = useCallback(async () => {
    setLoading(true);
    setError(null);
    try {
      const res = await loanAccountsApi.list(queryParams);
      setRows(res.content);
      setTotalElements(res.totalElements);
    } catch (err) {
      setError(resolveErrorMessage(toApiError(err), t));
    } finally {
      setLoading(false);
    }
  }, [queryParams, t]);

  useEffect(() => {
    void fetchList();
  }, [fetchList]);

  const handleSortChange = (nextSort: string) => {
    const next = new URLSearchParams(searchParams.toString());
    next.set('sort', nextSort);
    next.delete('page');
    setSearchParams(next);
  };

  const handleExport = async (format: ExportFormat) => {
    setExporting(format);
    setExportError(null);
    try {
      await loanAccountsApi.exportList(queryParams, format);
    } catch (err) {
      const apiErr = err as { code?: string };
      if (apiErr?.code === 'EXPORT_LIMIT_EXCEEDED') {
        setExportError(t('loans:errors.EXPORT_LIMIT_EXCEEDED'));
      } else {
        setExportError(resolveErrorMessage(toApiError(err), t));
      }
    } finally {
      setExporting(null);
    }
  };

  return (
    <Stack spacing={2}>
      <Stack direction={{ xs: 'column', sm: 'row' }} justifyContent="space-between" alignItems={{ sm: 'center' }} spacing={1.5}>
        <Stack>
          <Typography variant="h5" fontWeight={600}>
            {t('loans:list.title')}
          </Typography>
          <Typography variant="body2" color="text.secondary">
            {t('loans:list.subtitle')}
          </Typography>
        </Stack>

        <Can action="loan.account.export">
          <Stack direction="row" spacing={1} flexWrap="wrap">
            <Button
              variant="outlined"
              size="small"
              startIcon={<DownloadIcon />}
              disabled={exporting !== null}
              onClick={() => void handleExport('XLSX')}
              data-testid="export-xlsx-btn"
            >
              {exporting === 'XLSX' ? t('loans:list.exporting') : t('loans:list.exportExcel')}
            </Button>
            <Button
              variant="outlined"
              size="small"
              startIcon={<DownloadIcon />}
              disabled={exporting !== null}
              onClick={() => void handleExport('PDF')}
              data-testid="export-pdf-btn"
            >
              {exporting === 'PDF' ? t('loans:list.exporting') : t('loans:list.exportPdf')}
            </Button>
          </Stack>
        </Can>
      </Stack>

      <FilterBar fields={filterFields} />

      <Stack direction={{ xs: 'column', sm: 'row' }} justifyContent="space-between" alignItems={{ sm: 'center' }} spacing={1}>
        <Typography variant="caption" color="text.secondary">
          {t('loans:list.searchHint')}
        </Typography>

        <FormControl size="small" sx={{ minWidth: 220 }}>
          <InputLabel id="loans-sort-label">{t('loans:list.sortLabel')}</InputLabel>
          <Select
            labelId="loans-sort-label"
            label={t('loans:list.sortLabel')}
            value={sort}
            onChange={(e) => handleSortChange(e.target.value)}
            data-testid="loans-sort-select"
          >
            {SORT_OPTIONS.map((opt) => (
              <MenuItem key={opt.value} value={opt.value}>
                {t(opt.labelKey)}
              </MenuItem>
            ))}
          </Select>
        </FormControl>
      </Stack>

      {optionsFailed ? (
        <Alert severity="warning" data-testid="filter-options-error-alert">{t('loans:list.filterOptionsError')}</Alert>
      ) : null}
      {exportError ? <Alert severity="error" data-testid="export-error-alert">{exportError}</Alert> : null}
      {error ? <Alert severity="error">{error}</Alert> : null}
      {loading ? <LinearProgress /> : null}

      {!loading && rows.length === 0 ? (
        <Alert severity="info">{t('loans:list.empty')}</Alert>
      ) : null}

      {rows.length > 0 ? (
        isPhone ? (
          <Stack spacing={1.5} data-testid="loans-cards">
            {rows.map((row) => (
              <LoanAccountCard
                key={row.loanId}
                row={row}
                onSelect={(id) => navigate(`/app/loans/${id}`)}
              />
            ))}
          </Stack>
        ) : (
          <LoanAccountsTable
            rows={rows}
            onSelect={(id) => navigate(`/app/loans/${id}`)}
          />
        )
      ) : null}

      <TablePagination
        component="div"
        count={totalElements}
        page={page}
        rowsPerPage={size}
        rowsPerPageOptions={[10, 20, 50, 100]}
        onPageChange={(_, nextPage) => {
          const next = new URLSearchParams(searchParams.toString());
          next.set('page', String(nextPage));
          setSearchParams(next);
        }}
        onRowsPerPageChange={(e) => {
          const next = new URLSearchParams(searchParams.toString());
          next.set('size', e.target.value);
          next.delete('page');
          setSearchParams(next);
        }}
      />
    </Stack>
  );
}
