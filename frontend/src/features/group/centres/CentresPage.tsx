import { useCallback, useEffect, useState } from 'react';
import {
  Box,
  Button,
  Chip,
  Paper,
  Stack,
  Tab,
  Table,
  TableBody,
  TableCell,
  TableContainer,
  TableHead,
  TablePagination,
  TableRow,
  Tabs,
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
import { CentreDialog } from './CentreDialog';
import {
  centresApi,
  type CentreListRow,
  type CentreSizeRequestRow,
  type CentreStatus,
  type MeetingDay,
  type SizeRequestStatus,
} from './centresApi';

const STATUS_CHIP_COLOR: Record<CentreStatus, 'success' | 'default' | 'error'> = {
  ACTIVE: 'success',
  INACTIVE: 'default',
  CLOSED: 'error',
};

const REQ_CHIP_COLOR: Record<SizeRequestStatus, 'warning' | 'success' | 'error'> = {
  PENDING: 'warning',
  APPROVED: 'success',
  REJECTED: 'error',
};

const FILTER_FIELDS: FilterField[] = [
  { name: 'q', type: 'search', labelKey: 'centres:filters.search' },
  { name: 'branchId', type: 'branch', labelKey: 'centres:filters.branch', permission: 'centre.view' },
  {
    name: 'status',
    type: 'select',
    labelKey: 'centres:filters.status',
    options: [
      { value: 'ACTIVE', labelKey: 'centres:status.ACTIVE' },
      { value: 'INACTIVE', labelKey: 'centres:status.INACTIVE' },
      { value: 'CLOSED', labelKey: 'centres:status.CLOSED' },
    ],
  },
  {
    name: 'meetingDay',
    type: 'select',
    labelKey: 'centres:filters.meetingDay',
    options: [
      { value: 'MON', labelKey: 'centres:days.MON' },
      { value: 'TUE', labelKey: 'centres:days.TUE' },
      { value: 'WED', labelKey: 'centres:days.WED' },
      { value: 'THU', labelKey: 'centres:days.THU' },
      { value: 'FRI', labelKey: 'centres:days.FRI' },
      { value: 'SAT', labelKey: 'centres:days.SAT' },
      { value: 'SUN', labelKey: 'centres:days.SUN' },
      { value: 'DAILY', labelKey: 'centres:days.DAILY' },
    ],
  },
];

export function CentresPage() {
  const { t } = useTranslation(['centres', 'common', 'errors']);
  const navigate = useNavigate();
  const notify = useNotify();
  const { values } = useFilterParams(FILTER_FIELDS);

  const [tab, setTab] = useState<'centres' | 'requests'>('centres');
  const [rows, setRows] = useState<CentreListRow[]>([]);
  const [total, setTotal] = useState(0);
  const [page, setPage] = useState(0);
  const [rowsPerPage, setRowsPerPage] = useState(20);
  const [loading, setLoading] = useState(false);

  const [requests, setRequests] = useState<CentreSizeRequestRow[]>([]);
  const [reqTotal, setReqTotal] = useState(0);
  const [reqPage, setReqPage] = useState(0);
  const [createOpen, setCreateOpen] = useState(false);

  const qStr = typeof values.q === 'string' && values.q ? values.q : undefined;
  const branchNum = typeof values.branchId === 'string' && values.branchId ? Number(values.branchId) : undefined;
  const statusStr = typeof values.status === 'string' && values.status ? values.status : undefined;
  const dayVal = typeof values.meetingDay === 'string' && values.meetingDay
    ? (values.meetingDay as MeetingDay)
    : undefined;

  const loadCentres = useCallback(async () => {
    setLoading(true);
    try {
      const res = await centresApi.list({
        q: qStr,
        branchId: branchNum,
        status: statusStr,
        meetingDay: dayVal,
        page,
        size: rowsPerPage,
      });
      setRows(res.content);
      setTotal(res.totalElements);
    } catch (err) {
      notify.error(resolveErrorMessage(toApiError(err), t));
    } finally {
      setLoading(false);
    }
  }, [qStr, branchNum, statusStr, dayVal, page, rowsPerPage, notify, t]);

  const loadRequests = useCallback(async () => {
    try {
      const res = await centresApi.listSizeRequests({ page: reqPage, size: 20 });
      setRequests(res.content);
      setReqTotal(res.totalElements);
    } catch (err) {
      notify.error(resolveErrorMessage(toApiError(err), t));
    }
  }, [reqPage, notify, t]);

  useEffect(() => {
    if (tab === 'centres') {
      void loadCentres();
    } else {
      void loadRequests();
    }
  }, [tab, loadCentres, loadRequests]);

  return (
    <Box sx={{ p: { xs: 2, md: 3 } }}>
      <Stack direction="row" justifyContent="space-between" alignItems="center" sx={{ mb: 2 }}>
        <Typography variant="h5">{t('centres:title')}</Typography>
        <Can action="centre.create">
          <Button
            variant="contained"
            startIcon={<AddIcon />}
            onClick={() => setCreateOpen(true)}
          >
            {t('centres:newCentre')}
          </Button>
        </Can>
      </Stack>

      <Tabs value={tab} onChange={(_, v) => setTab(v)} sx={{ mb: 2 }}>
        <Tab label={t('centres:tabs.all')} value="centres" />
        <Tab label={t('centres:tabs.requests')} value="requests" />
      </Tabs>

      {tab === 'centres' ? (
        <>
          <Paper sx={{ p: 2, mb: 2 }}>
            <FilterBar fields={FILTER_FIELDS} />
          </Paper>

          <TableContainer component={Paper}>
            <Table size="small">
              <TableHead>
                <TableRow>
                  <TableCell>{t('centres:fields.centreNumber')}</TableCell>
                  <TableCell>{t('centres:fields.name')}</TableCell>
                  <TableCell>{t('centres:fields.branch')}</TableCell>
                  <TableCell>{t('centres:fields.meetingDay')}</TableCell>
                  <TableCell>{t('centres:fields.agent')}</TableCell>
                  <TableCell>{t('centres:fields.members')}</TableCell>
                  <TableCell>{t('centres:fields.status')}</TableCell>
                </TableRow>
              </TableHead>
              <TableBody>
                {rows.map((row) => (
                  <TableRow
                    key={row.id}
                    hover
                    sx={{ cursor: 'pointer' }}
                    onClick={() => navigate(`/app/group/centres/${row.id}`)}
                  >
                    <TableCell>{row.centreNumber}</TableCell>
                    <TableCell>{row.name}</TableCell>
                    <TableCell>{row.branchName}</TableCell>
                    <TableCell>
                      {row.meetingDay}
                      {row.meetingTime ? ` (${row.meetingTime.slice(0, 5)})` : ''}
                    </TableCell>
                    <TableCell>{row.currentAgentName ?? '—'}</TableCell>
                    <TableCell>
                      {row.activeMemberCount} / {row.maxMembers}
                    </TableCell>
                    <TableCell>
                      <Chip
                        size="small"
                        label={row.status}
                        color={STATUS_CHIP_COLOR[row.status]}
                      />
                    </TableCell>
                  </TableRow>
                ))}
                {!loading && rows.length === 0 && (
                  <TableRow>
                    <TableCell colSpan={7} align="center">
                      {t('centres:labels.noCentres')}
                    </TableCell>
                  </TableRow>
                )}
              </TableBody>
            </Table>
            <TablePagination
              component="div"
              count={total}
              page={page}
              onPageChange={(_, p) => setPage(p)}
              rowsPerPage={rowsPerPage}
              onRowsPerPageChange={(e) => {
                setRowsPerPage(parseInt(e.target.value, 10));
                setPage(0);
              }}
            />
          </TableContainer>
        </>
      ) : (
        <TableContainer component={Paper}>
          <Table size="small">
            <TableHead>
              <TableRow>
                <TableCell>{t('centres:fields.name')}</TableCell>
                <TableCell>{t('centres:fields.branch')}</TableCell>
                <TableCell>{t('centres:fields.size')}</TableCell>
                <TableCell>{t('centres:fields.requestedBy')}</TableCell>
                <TableCell>{t('centres:fields.reason')}</TableCell>
                <TableCell>{t('centres:fields.status')}</TableCell>
                <TableCell align="right">{t('centres:fields.actions')}</TableCell>
              </TableRow>
            </TableHead>
            <TableBody>
              {requests.map((r) => (
                <TableRow key={r.id}>
                  <TableCell
                    sx={{ cursor: 'pointer', textDecoration: 'underline' }}
                    onClick={() => navigate(`/app/group/centres/${r.centreId}`)}
                  >
                    {`${r.centreNumber} — ${r.centreName}`}
                  </TableCell>
                  <TableCell>{r.branchName}</TableCell>
                  <TableCell>{`${r.currentSize} → ${r.requestedSize}`}</TableCell>
                  <TableCell>{r.requestedByName}</TableCell>
                  <TableCell>{r.reason ?? '—'}</TableCell>
                  <TableCell>
                    <Chip size="small" label={r.status} color={REQ_CHIP_COLOR[r.status]} />
                  </TableCell>
                  <TableCell align="right">
                    {r.status === 'PENDING' && (
                      <Can action="centre.size.approve">
                        <Button
                          size="small"
                          onClick={async () => {
                            try {
                              await centresApi.approveSizeRequest(r.id, 'Approved');
                              notify.success(t('centres:messages.sizeApproved'));
                              void loadRequests();
                            } catch (err) {
                              notify.error(resolveErrorMessage(toApiError(err), t));
                            }
                          }}
                        >
                          {t('centres:actions.approve')}
                        </Button>
                      </Can>
                    )}
                  </TableCell>
                </TableRow>
              ))}
              {requests.length === 0 && (
                <TableRow>
                  <TableCell colSpan={7} align="center">
                    {t('centres:labels.noRequests')}
                  </TableCell>
                </TableRow>
              )}
            </TableBody>
          </Table>
          <TablePagination
            component="div"
            count={reqTotal}
            page={reqPage}
            onPageChange={(_, p) => setReqPage(p)}
            rowsPerPage={20}
            rowsPerPageOptions={[20]}
          />
        </TableContainer>
      )}

      <CentreDialog
        open={createOpen}
        onClose={() => setCreateOpen(false)}
        onSaved={(saved) => {
          setCreateOpen(false);
          navigate(`/app/group/centres/${saved.id}`);
        }}
      />
    </Box>
  );
}
