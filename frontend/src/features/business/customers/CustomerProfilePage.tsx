import { Fragment, useCallback, useEffect, useState } from 'react';
import {
  Alert,
  Box,
  Button,
  Chip,
  Collapse,
  Paper,
  Stack,
  Tab,
  Table,
  TableBody,
  TableCell,
  TableContainer,
  TableHead,
  TableRow,
  Tabs,
  Typography,
} from '@mui/material';
import ArrowBackIcon from '@mui/icons-material/ArrowBack';
import { useTranslation } from 'react-i18next';
import { useNavigate, useParams } from 'react-router';
import { useNotify } from '../../../shared/feedback/useNotify';
import { formatDate, formatMoney } from '../../../shared/format';
import { Can } from '../../core/auth/Can';
import { useCan } from '../../core/auth/useCan';
import { CustomerDialog } from './CustomerDialog';
import { CustomerFilesPanel } from './CustomerFilesPanel';
import { CustomerIdentityDialog } from './CustomerIdentityDialog';
import { CustomerStatusDialog } from './CustomerStatusDialog';
import {
  customersApi,
  type CustomerProfileResponse,
  type CustomerResponse,
  type CustomerStatus,
  type LoanReceiptSummary,
} from './customersApi';

const STATUS_CHIP_COLOR: Record<CustomerStatus, 'success' | 'default' | 'error'> = {
  ACTIVE: 'success',
  INACTIVE: 'default',
  BLACKLISTED: 'error',
};

export function CustomerProfilePage() {
  const { id } = useParams();
  const customerId = Number(id);
  const navigate = useNavigate();
  const { t } = useTranslation(['customers', 'common']);
  const canViewApplications = useCan('pipeline.application.view');
  const notify = useNotify();

  const [profile, setProfile] = useState<CustomerProfileResponse | null>(null);
  const [loading, setLoading] = useState(true);
  const [tab, setTab] = useState(0);

  const [editOpen, setEditOpen] = useState(false);
  const [identityOpen, setIdentityOpen] = useState(false);
  const [statusOpen, setStatusOpen] = useState(false);

  const [expandedLoanId, setExpandedLoanId] = useState<number | null>(null);
  const [receiptsByLoan, setReceiptsByLoan] = useState<Record<number, LoanReceiptSummary[]>>({});

  const load = useCallback(async () => {
    if (!Number.isFinite(customerId)) return;
    setLoading(true);
    try {
      const data = await customersApi.profile(customerId);
      setProfile(data);
    } catch (err) {
      notify.apiError(err);
    } finally {
      setLoading(false);
    }
  }, [customerId, notify]);

  useEffect(() => {
    load();
  }, [load]);

  function handleCustomerUpdated(updated: CustomerResponse) {
    setProfile((prev) => (prev ? { ...prev, customer: updated } : prev));
  }

  async function handleToggleReceipts(loanId: number) {
    if (expandedLoanId === loanId) {
      setExpandedLoanId(null);
      return;
    }
    setExpandedLoanId(loanId);
    if (!receiptsByLoan[loanId]) {
      try {
        const list = await customersApi.getLoanReceipts(loanId);
        setReceiptsByLoan((prev) => ({ ...prev, [loanId]: list }));
      } catch (err) {
        notify.apiError(err);
      }
    }
  }

  if (loading && !profile) {
    return <Typography color="text.secondary">{t('common:loading')}</Typography>;
  }
  if (!profile) {
    return <Alert severity="error">{t('customers:empty')}</Alert>;
  }

  const c = profile.customer;

  return (
    <Stack spacing={3}>
      <Box>
        <Button startIcon={<ArrowBackIcon />} onClick={() => navigate('/app/business/customers')}>
          {t('customers:actions.backToList')}
        </Button>
      </Box>

      <Paper variant="outlined" sx={{ p: 2.5 }}>
        <Stack
          direction={{ xs: 'column', md: 'row' }}
          justifyContent="space-between"
          alignItems={{ md: 'flex-start' }}
          spacing={2}
        >
          <Stack spacing={1}>
            <Stack direction="row" spacing={1.5} alignItems="center" flexWrap="wrap">
              <Typography variant="h4">{c.name}</Typography>
              <Chip label={c.customerNumber} variant="outlined" size="small" />
              <Chip
                label={t(`customers:status.${c.status}`)}
                color={STATUS_CHIP_COLOR[c.status]}
                size="small"
              />
              {c.needsReview && (
                <Chip label={t('customers:badges.needsReview')} color="warning" size="small" />
              )}
            </Stack>
            <Typography variant="body2" color="text.secondary">
              {c.branchName} · {t('customers:fields.phone')}: {c.phone ?? '—'} ·{' '}
              {t('customers:fields.aadhaar')}: {c.aadhaarNumber ?? '—'} ·{' '}
              {t('customers:fields.pan')}: {c.panNumber ?? '—'}
            </Typography>
            {c.statusReason && (
              <Typography variant="caption" color="text.secondary">
                {c.statusReason}
              </Typography>
            )}
          </Stack>

          <Stack direction="row" spacing={1} flexWrap="wrap">
            <Can action="customer.edit">
              <Button variant="outlined" onClick={() => setEditOpen(true)}>
                {t('customers:actions.edit')}
              </Button>
            </Can>
            <Can action="customer.edit_identity">
              <Button variant="outlined" onClick={() => setIdentityOpen(true)}>
                {t('customers:actions.changeIdentity')}
              </Button>
            </Can>
            <Can action="customer.status">
              <Button variant="outlined" onClick={() => setStatusOpen(true)}>
                {t('customers:actions.changeStatus')}
              </Button>
            </Can>
          </Stack>
        </Stack>
      </Paper>

      <Tabs value={tab} onChange={(_, next) => setTab(next)}>
        <Tab label={t('customers:profile.tabs.details')} />
        <Tab label={t('customers:profile.tabs.documents')} />
        <Tab label={t('customers:profile.tabs.loans')} />
        {canViewApplications && <Tab label={t('customers:profile.tabs.applications')} />}
      </Tabs>

      {tab === 0 && (
        <Paper variant="outlined" sx={{ p: 2.5 }}>
          <Box sx={{ display: 'grid', gridTemplateColumns: { xs: '1fr', sm: '1fr 1fr' }, gap: 2 }}>
            <DetailRow label={t('customers:fields.gender')} value={c.gender ? t(`customers:gender.${c.gender}`) : '—'} />
            <DetailRow label={t('customers:fields.maritalStatus')} value={c.maritalStatus ? t(`customers:maritalStatus.${c.maritalStatus}`) : '—'} />
            <DetailRow label={t('customers:fields.dateOfBirth')} value={c.dateOfBirth ? formatDate(c.dateOfBirth) : '—'} />
            <DetailRow label={t('customers:fields.email')} value={c.email ?? '—'} />
            <DetailRow label={t('customers:fields.address')} value={c.address ?? '—'} />
            <DetailRow label={t('customers:fields.district')} value={c.district ?? '—'} />
            <DetailRow label={t('customers:fields.state')} value={c.stateName ?? '—'} />
            <DetailRow label={t('customers:fields.pincode')} value={c.pincode ?? '—'} />
            <DetailRow label={t('customers:fields.businessName')} value={c.businessName ?? '—'} />
            <DetailRow label={t('customers:fields.businessType')} value={c.businessTypeLabel ?? c.businessType ?? '—'} />
          </Box>
        </Paper>
      )}

      {tab === 1 && <CustomerFilesPanel customerId={c.id} initialFiles={profile.files} />}

      {tab === 2 && (
        <Paper variant="outlined">
          <TableContainer>
            <Table size="small">
              <TableHead>
                <TableRow>
                  <TableCell>{t('customers:profile.loanColumns.loanNumber')}</TableCell>
                  <TableCell>{t('customers:profile.loanColumns.branch')}</TableCell>
                  <TableCell>{t('customers:profile.loanColumns.status')}</TableCell>
                  <TableCell align="right">{t('customers:profile.loanColumns.principal')}</TableCell>
                  <TableCell>{t('customers:profile.loanColumns.disbursedOn')}</TableCell>
                  <TableCell>{t('customers:profile.loanColumns.endDate')}</TableCell>
                  <TableCell>{t('customers:profile.loanColumns.agent')}</TableCell>
                  <TableCell align="right">{t('customers:profile.loanColumns.totalDue')}</TableCell>
                  <TableCell align="right">{t('customers:profile.loanColumns.instalmentOutstanding')}</TableCell>
                  <TableCell />
                </TableRow>
              </TableHead>
              <TableBody>
                {profile.loans.length === 0 ? (
                  <TableRow>
                    <TableCell colSpan={10} align="center" sx={{ py: 4 }}>
                      <Typography color="text.secondary">{t('customers:profile.noLoans')}</Typography>
                    </TableCell>
                  </TableRow>
                ) : (
                  profile.loans.map((loan) => {
                    const expanded = expandedLoanId === loan.loanId;
                    const receipts = receiptsByLoan[loan.loanId];
                    return (
                      <Fragment key={loan.loanId}>
                        <TableRow>
                          <TableCell>{loan.loanNumber}</TableCell>
                          <TableCell>{loan.branchName}</TableCell>
                          <TableCell>{loan.status}</TableCell>
                          <TableCell align="right">{formatMoney(loan.principal)}</TableCell>
                          <TableCell>{formatDate(loan.disbursedOn)}</TableCell>
                          <TableCell>{formatDate(loan.endDate)}</TableCell>
                          <TableCell>{loan.agentName ?? '—'}</TableCell>
                          <TableCell align="right">{formatMoney(loan.totalDue)}</TableCell>
                          <TableCell align="right">{formatMoney(loan.instalmentOutstanding)}</TableCell>
                          <TableCell align="right">
                            <Button size="small" onClick={() => handleToggleReceipts(loan.loanId)}>
                              {t('customers:actions.viewReceipts')}
                            </Button>
                          </TableCell>
                        </TableRow>
                        <TableRow>
                          <TableCell colSpan={10} sx={{ py: 0, border: 0 }}>
                            <Collapse in={expanded} unmountOnExit>
                              <Box sx={{ p: 2, bgcolor: 'action.hover' }}>
                                {!receipts ? (
                                  <Typography variant="body2">{t('common:loading')}</Typography>
                                ) : receipts.length === 0 ? (
                                  <Typography variant="body2" color="text.secondary">
                                    {t('customers:profile.noReceipts')}
                                  </Typography>
                                ) : (
                                  <Table size="small">
                                    <TableHead>
                                      <TableRow>
                                        <TableCell>{t('customers:profile.receiptColumns.receiptNumber')}</TableCell>
                                        <TableCell>{t('customers:profile.receiptColumns.date')}</TableCell>
                                        <TableCell align="right">{t('customers:profile.receiptColumns.amount')}</TableCell>
                                        <TableCell>{t('customers:profile.receiptColumns.mode')}</TableCell>
                                        <TableCell>{t('customers:profile.receiptColumns.status')}</TableCell>
                                      </TableRow>
                                    </TableHead>
                                    <TableBody>
                                      {receipts.map((r) => (
                                        <TableRow key={r.id}>
                                          <TableCell>{r.receiptNumber}</TableCell>
                                          <TableCell>{formatDate(r.receiptDate)}</TableCell>
                                          <TableCell align="right">{formatMoney(r.amount)}</TableCell>
                                          <TableCell>{r.mode}</TableCell>
                                          <TableCell>{r.status}</TableCell>
                                        </TableRow>
                                      ))}
                                    </TableBody>
                                  </Table>
                                )}
                              </Box>
                            </Collapse>
                          </TableCell>
                        </TableRow>
                      </Fragment>
                    );
                  })
                )}
              </TableBody>
            </Table>
          </TableContainer>
        </Paper>
      )}

      {tab === 3 && (
        <Can action="pipeline.application.view">
          <Stack spacing={2.5}>
            <Paper variant="outlined">
              <Box sx={{ px: 2, py: 1.5, borderBottom: 1, borderColor: 'divider' }}>
                <Typography variant="subtitle2">{t('customers:profile.applicationsTitle')}</Typography>
              </Box>
              <TableContainer>
                <Table size="small">
                  <TableHead>
                    <TableRow>
                      <TableCell>{t('customers:profile.applicationColumns.applicationNumber')}</TableCell>
                      <TableCell>{t('customers:profile.applicationColumns.product')}</TableCell>
                      <TableCell align="right">{t('customers:profile.applicationColumns.amount')}</TableCell>
                      <TableCell>{t('customers:profile.applicationColumns.stage')}</TableCell>
                      <TableCell>{t('customers:profile.applicationColumns.stageStatus')}</TableCell>
                      <TableCell>{t('customers:profile.applicationColumns.status')}</TableCell>
                      <TableCell>{t('customers:profile.applicationColumns.appliedOn')}</TableCell>
                    </TableRow>
                  </TableHead>
                  <TableBody>
                    {(profile.applications ?? []).length === 0 ? (
                      <TableRow>
                        <TableCell colSpan={7} align="center" sx={{ py: 3 }}>
                          <Typography color="text.secondary">{t('customers:profile.noApplications')}</Typography>
                        </TableCell>
                      </TableRow>
                    ) : (
                      profile.applications.map((app) => (
                        <TableRow key={app.id}>
                          <TableCell>{app.applicationNumber}</TableCell>
                          <TableCell>{app.productName}</TableCell>
                          <TableCell align="right">{formatMoney(app.requestedAmount)}</TableCell>
                          <TableCell>
                            <Chip size="small" label={app.currentStage ?? '—'} variant="outlined" />
                          </TableCell>
                          <TableCell>{app.stageStatus}</TableCell>
                          <TableCell>
                            <Chip size="small" label={app.status} />
                          </TableCell>
                          <TableCell>{formatDate(app.appliedOn)}</TableCell>
                        </TableRow>
                      ))
                    )}
                  </TableBody>
                </Table>
              </TableContainer>
            </Paper>

            <Paper variant="outlined">
              <Box sx={{ px: 2, py: 1.5, borderBottom: 1, borderColor: 'divider' }}>
                <Typography variant="subtitle2">{t('customers:profile.guaranteesTitle')}</Typography>
              </Box>
              <TableContainer>
                <Table size="small">
                  <TableHead>
                    <TableRow>
                      <TableCell>{t('customers:profile.guaranteeColumns.applicationNumber')}</TableCell>
                      <TableCell>{t('customers:profile.guaranteeColumns.borrower')}</TableCell>
                      <TableCell>{t('customers:profile.guaranteeColumns.status')}</TableCell>
                      <TableCell>{t('customers:profile.guaranteeColumns.appliedOn')}</TableCell>
                    </TableRow>
                  </TableHead>
                  <TableBody>
                    {(profile.guarantees ?? []).length === 0 ? (
                      <TableRow>
                        <TableCell colSpan={4} align="center" sx={{ py: 3 }}>
                          <Typography color="text.secondary">{t('customers:profile.noGuarantees')}</Typography>
                        </TableCell>
                      </TableRow>
                    ) : (
                      profile.guarantees.map((g) => (
                        <TableRow key={`${g.applicationId}-${g.seqNo}`}>
                          <TableCell>{g.applicationNumber}</TableCell>
                          <TableCell>{g.borrowerName}</TableCell>
                          <TableCell>
                            <Chip size="small" label={g.status} />
                          </TableCell>
                          <TableCell>{formatDate(g.appliedOn)}</TableCell>
                        </TableRow>
                      ))
                    )}
                  </TableBody>
                </Table>
              </TableContainer>
            </Paper>
          </Stack>
        </Can>
      )}

      <CustomerDialog
        open={editOpen}
        mode="edit"
        customer={c}
        onClose={() => setEditOpen(false)}
        onSaved={(updated) => {
          setEditOpen(false);
          handleCustomerUpdated(updated);
          notify.success(t('customers:messages.updated'));
        }}
        onOpenIdentity={() => {
          setEditOpen(false);
          setIdentityOpen(true);
        }}
      />

      <CustomerIdentityDialog
        open={identityOpen}
        customer={c}
        onClose={() => setIdentityOpen(false)}
        onSaved={(updated) => {
          setIdentityOpen(false);
          handleCustomerUpdated(updated);
          notify.success(t('customers:messages.identityUpdated'));
        }}
      />

      <CustomerStatusDialog
        open={statusOpen}
        customer={c}
        onClose={() => setStatusOpen(false)}
        onSaved={(updated) => {
          setStatusOpen(false);
          handleCustomerUpdated(updated);
          notify.success(t('customers:messages.statusUpdated'));
        }}
      />
    </Stack>
  );
}

function DetailRow({ label, value }: { label: string; value: string }) {
  return (
    <Box>
      <Typography variant="caption" color="text.secondary">
        {label}
      </Typography>
      <Typography variant="body2">{value}</Typography>
    </Box>
  );
}
