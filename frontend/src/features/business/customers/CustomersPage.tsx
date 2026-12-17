import { useCallback, useEffect, useState } from 'react';
import {
  Box,
  Button,
  Chip,
  FormControlLabel,
  Paper,
  Stack,
  Switch,
  Table,
  TableBody,
  TableCell,
  TableContainer,
  TableHead,
  TablePagination,
  TableRow,
  Typography,
} from '@mui/material';
import AddIcon from '@mui/icons-material/Add';
import { useTranslation } from 'react-i18next';
import { useNavigate } from 'react-router';
import { useNotify } from '../../../shared/feedback/useNotify';
import { FilterBar } from '../../../shared/filters/FilterBar';
import type { FilterField } from '../../../shared/filters/types';
import { useFilterParams } from '../../../shared/filters/useFilterParams';
import { Can } from '../../core/auth/Can';
import { CustomerDialog } from './CustomerDialog';
import {
  customersApi,
  type CustomerListRow,
  type CustomerStatus,
} from './customersApi';

const STATUS_CHIP_COLOR: Record<CustomerStatus, 'success' | 'default' | 'error'> = {
  ACTIVE: 'success',
  INACTIVE: 'default',
  BLACKLISTED: 'error',
};

const FILTER_FIELDS: FilterField[] = [
  { name: 'q', type: 'search', labelKey: 'customers:filters.search' },
  { name: 'branchId', type: 'branch', labelKey: 'customers:filters.branch', permission: 'customer.view' },
  {
    name: 'status',
    type: 'select',
    labelKey: 'customers:filters.status',
    options: [
      { value: 'ACTIVE', labelKey: 'customers:status.ACTIVE' },
      { value: 'INACTIVE', labelKey: 'customers:status.INACTIVE' },
      { value: 'BLACKLISTED', labelKey: 'customers:status.BLACKLISTED' },
    ],
  },
  {
    name: 'needsReview',
    type: 'custom',
    labelKey: 'customers:filters.needsReview',
    render: ({ value, onChange }) => (
      <NeedsReviewSwitch checked={value === 'true'} onChange={(checked) => onChange(checked ? 'true' : null)} />
    ),
  },
];

function NeedsReviewSwitch({ checked, onChange }: { checked: boolean; onChange: (next: boolean) => void }) {
  const { t } = useTranslation(['customers']);
  return (
    <FormControlLabel
      control={<Switch checked={checked} onChange={(e) => onChange(e.target.checked)} />}
      label={t('customers:filters.needsReview')}
    />
  );
}

export function CustomersPage() {
  const { t } = useTranslation(['customers', 'common']);
  const navigate = useNavigate();
  const notify = useNotify();

  const { values } = useFilterParams(FILTER_FIELDS);

  const [rows, setRows] = useState<CustomerListRow[]>([]);
  const [total, setTotal] = useState(0);
  const [page, setPage] = useState(0);
  const [rowsPerPage, setRowsPerPage] = useState(20);
  const [loading, setLoading] = useState(false);
  const [createOpen, setCreateOpen] = useState(false);

  const qVal = typeof values.q === 'string' ? values.q.trim() : '';
  const branchVal = typeof values.branchId === 'string' && values.branchId ? Number(values.branchId) : null;
  const statusVal = typeof values.status === 'string' && values.status ? (values.status as CustomerStatus) : null;
  const needsReviewVal = values.needsReview === 'true';

  useEffect(() => {
    setPage(0);
  }, [qVal, branchVal, statusVal, needsReviewVal]);

  const load = useCallback(async () => {
    if (qVal.length === 1) return;
    setLoading(true);
    try {
      const res = await customersApi.list({
        q: qVal || undefined,
        branchId: branchVal,
        status: statusVal,
        needsReview: needsReviewVal ? true : null,
        page,
        size: rowsPerPage,
      });
      setRows(res.content);
      setTotal(res.totalElements);
    } catch (err) {
      notify.apiError(err);
    } finally {
      setLoading(false);
    }
  }, [qVal, branchVal, statusVal, needsReviewVal, page, rowsPerPage, notify]);

  useEffect(() => {
    load();
  }, [load]);

  return (
    <Stack spacing={3}>
      <Stack
        direction={{ xs: 'column', sm: 'row' }}
        justifyContent="space-between"
        alignItems={{ sm: 'center' }}
        spacing={2}
      >
        <Box>
          <Typography variant="h4">{t('customers:title')}</Typography>
          <Typography variant="body2" color="text.secondary">
            {t('customers:subtitle')}
          </Typography>
        </Box>
        <Can action="customer.create">
          <Button variant="contained" startIcon={<AddIcon />} onClick={() => setCreateOpen(true)}>
            {t('customers:actions.add')}
          </Button>
        </Can>
      </Stack>

      <FilterBar fields={FILTER_FIELDS} />

      <Paper variant="outlined">
        <TableContainer>
          <Table size="small">
            <TableHead>
              <TableRow>
                <TableCell>{t('customers:columns.customerNumber')}</TableCell>
                <TableCell>{t('customers:columns.name')}</TableCell>
                <TableCell>{t('customers:columns.phone')}</TableCell>
                <TableCell>{t('customers:columns.aadhaar')}</TableCell>
                <TableCell>{t('customers:columns.branch')}</TableCell>
                <TableCell>{t('customers:columns.status')}</TableCell>
                <TableCell align="right">{t('customers:columns.activeLoans')}</TableCell>
              </TableRow>
            </TableHead>
            <TableBody>
              {!loading && rows.length === 0 ? (
                <TableRow>
                  <TableCell colSpan={7} align="center" sx={{ py: 4 }}>
                    <Typography color="text.secondary">{t('customers:empty')}</Typography>
                  </TableCell>
                </TableRow>
              ) : (
                rows.map((row) => (
                  <TableRow
                    key={row.id}
                    hover
                    sx={{ cursor: 'pointer' }}
                    onClick={() => navigate(`/app/business/customers/${row.id}`)}
                  >
                    <TableCell>{row.customerNumber}</TableCell>
                    <TableCell>
                      <Stack direction="row" spacing={1} alignItems="center">
                        <span>{row.name}</span>
                        {row.needsReview && (
                          <Chip label={t('customers:badges.needsReview')} size="small" color="warning" />
                        )}
                      </Stack>
                    </TableCell>
                    <TableCell>{row.phone ?? '—'}</TableCell>
                    <TableCell>{row.aadhaarNumber ?? '—'}</TableCell>
                    <TableCell>{row.branchName}</TableCell>
                    <TableCell>
                      <Chip
                        label={t(`customers:status.${row.status}`)}
                        color={STATUS_CHIP_COLOR[row.status]}
                        size="small"
                      />
                    </TableCell>
                    <TableCell align="right">{row.activeLoans}</TableCell>
                  </TableRow>
                ))
              )}
            </TableBody>
          </Table>
        </TableContainer>
        <TablePagination
          component="div"
          count={total}
          page={page}
          onPageChange={(_, nextPage) => setPage(nextPage)}
          rowsPerPage={rowsPerPage}
          onRowsPerPageChange={(e) => {
            setRowsPerPage(parseInt(e.target.value, 10));
            setPage(0);
          }}
          rowsPerPageOptions={[10, 20, 50]}
        />
      </Paper>

      <CustomerDialog
        open={createOpen}
        mode="create"
        onClose={() => setCreateOpen(false)}
        onSaved={() => {
          setCreateOpen(false);
          notify.success(t('customers:messages.created'));
          load();
        }}
      />
    </Stack>
  );
}
