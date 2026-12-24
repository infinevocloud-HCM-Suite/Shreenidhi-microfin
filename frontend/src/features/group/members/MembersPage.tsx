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
import { toApiError } from '../../../shared/api/client';
import { resolveErrorMessage } from '../../../shared/api/errorMessage';
import { useNotify } from '../../../shared/feedback/useNotify';
import { FilterBar } from '../../../shared/filters/FilterBar';
import type { FilterField } from '../../../shared/filters/types';
import { useFilterParams } from '../../../shared/filters/useFilterParams';
import { Can } from '../../core/auth/Can';
import { MemberDialog } from './MemberDialog';
import { membersApi, type MemberListRow, type MemberStatus } from './membersApi';

const STATUS_CHIP_COLOR: Record<MemberStatus, 'success' | 'default' | 'error'> = {
  ACTIVE: 'success',
  INACTIVE: 'default',
  BLACKLISTED: 'error',
};

const FILTER_FIELDS: FilterField[] = [
  { name: 'q', type: 'search', labelKey: 'members:filters.search' },
  { name: 'branchId', type: 'branch', labelKey: 'members:filters.branch', permission: 'member.view' },
  {
    name: 'status',
    type: 'select',
    labelKey: 'members:filters.status',
    options: [
      { value: 'ACTIVE', labelKey: 'members:status.ACTIVE' },
      { value: 'INACTIVE', labelKey: 'members:status.INACTIVE' },
      { value: 'BLACKLISTED', labelKey: 'members:status.BLACKLISTED' },
    ],
  },
  {
    name: 'needsReview',
    type: 'custom',
    labelKey: 'members:filters.needsReview',
    render: ({ value, onChange }) => (
      <NeedsReviewSwitch checked={value === 'true'} onChange={(checked) => onChange(checked ? 'true' : null)} />
    ),
  },
];

function NeedsReviewSwitch({ checked, onChange }: { checked: boolean; onChange: (next: boolean) => void }) {
  const { t } = useTranslation(['members']);
  return (
    <FormControlLabel
      control={<Switch checked={checked} onChange={(e) => onChange(e.target.checked)} />}
      label={t('members:filters.needsReview')}
    />
  );
}

export function MembersPage() {
  const { t } = useTranslation(['members', 'common', 'errors']);
  const navigate = useNavigate();
  const notify = useNotify();

  const { values } = useFilterParams(FILTER_FIELDS);

  const [rows, setRows] = useState<MemberListRow[]>([]);
  const [total, setTotal] = useState(0);
  const [page, setPage] = useState(0);
  const [rowsPerPage, setRowsPerPage] = useState(20);
  const [loading, setLoading] = useState(false);
  const [createOpen, setCreateOpen] = useState(false);

  const qVal = typeof values.q === 'string' ? values.q.trim() : '';
  const branchVal = typeof values.branchId === 'string' && values.branchId ? Number(values.branchId) : null;
  const statusVal = typeof values.status === 'string' && values.status ? (values.status as MemberStatus) : null;
  const needsReviewVal = values.needsReview === 'true';

  const load = useCallback(async () => {
    setLoading(true);
    try {
      const data = await membersApi.list({
        q: qVal.length >= 2 ? qVal : undefined,
        branchId: branchVal,
        status: statusVal ? [statusVal] : undefined,
        needsReview: needsReviewVal ? true : undefined,
        page,
        size: rowsPerPage,
      });
      setRows(data.content);
      setTotal(data.totalElements);
    } catch (err) {
      notify.error(resolveErrorMessage(toApiError(err), t));
    } finally {
      setLoading(false);
    }
  }, [qVal, branchVal, statusVal, needsReviewVal, page, rowsPerPage, notify, t]);

  useEffect(() => {
    void load();
  }, [load]);

  useEffect(() => {
    setPage(0);
  }, [qVal, branchVal, statusVal, needsReviewVal]);

  return (
    <Box>
      <Stack direction="row" justifyContent="space-between" alignItems="center" mb={2} flexWrap="wrap" gap={1}>
        <Box>
          <Typography variant="h5" fontWeight={600}>
            {t('members:title')}
          </Typography>
          <Typography variant="body2" color="text.secondary">
            {t('members:subtitle')}
          </Typography>
        </Box>
        <Can action="member.create">
          <Button variant="contained" startIcon={<AddIcon />} onClick={() => setCreateOpen(true)}>
            {t('members:actions.add')}
          </Button>
        </Can>
      </Stack>

      <Box mb={2}>
        <FilterBar fields={FILTER_FIELDS} />
      </Box>

      <Paper variant="outlined">
        <TableContainer>
          <Table size="small">
            <TableHead>
              <TableRow>
                <TableCell>{t('members:columns.memberNumber')}</TableCell>
                <TableCell>{t('members:columns.name')}</TableCell>
                <TableCell>{t('members:columns.phone')}</TableCell>
                <TableCell>{t('members:columns.aadhaar')}</TableCell>
                <TableCell>{t('members:columns.branch')}</TableCell>
                <TableCell>{t('members:columns.status')}</TableCell>
                <TableCell align="right">{t('members:columns.activeLoans')}</TableCell>
              </TableRow>
            </TableHead>
            <TableBody>
              {rows.length === 0 ? (
                <TableRow>
                  <TableCell colSpan={7} align="center" sx={{ py: 4 }}>
                    <Typography color="text.secondary">
                      {loading ? t('common:loading', 'Loading...') : t('members:empty')}
                    </Typography>
                  </TableCell>
                </TableRow>
              ) : (
                rows.map((row) => (
                  <TableRow
                    key={row.id}
                    hover
                    sx={{ cursor: 'pointer' }}
                    onClick={() => navigate(`/app/group/members/${row.id}`)}
                  >
                    <TableCell>{row.memberNumber}</TableCell>
                    <TableCell>
                      <Stack direction="row" spacing={1} alignItems="center">
                        <span>{row.name}</span>
                        {row.needsReview && (
                          <Chip size="small" color="warning" label={t('members:badges.needsReview')} />
                        )}
                      </Stack>
                    </TableCell>
                    <TableCell>{row.phone ?? '—'}</TableCell>
                    <TableCell>{row.aadhaarNumber ?? '—'}</TableCell>
                    <TableCell>{row.branchName}</TableCell>
                    <TableCell>
                      <Chip
                        size="small"
                        color={STATUS_CHIP_COLOR[row.status]}
                        label={t(`members:status.${row.status}`)}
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
          onPageChange={(_, next) => setPage(next)}
          rowsPerPage={rowsPerPage}
          onRowsPerPageChange={(e) => {
            setRowsPerPage(Number(e.target.value));
            setPage(0);
          }}
          rowsPerPageOptions={[10, 20, 50]}
        />
      </Paper>

      {createOpen && (
        <MemberDialog
          open={createOpen}
          member={null}
          onClose={() => setCreateOpen(false)}
          onSaved={(saved) => {
            setCreateOpen(false);
            navigate(`/app/group/members/${saved.id}`);
          }}
        />
      )}
    </Box>
  );
}
