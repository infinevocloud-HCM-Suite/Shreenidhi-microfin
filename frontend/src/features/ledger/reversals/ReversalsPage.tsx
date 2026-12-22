import {
  Alert,
  Box,
  Button,
  Dialog,
  DialogActions,
  DialogContent,
  DialogTitle,
  LinearProgress,
  Paper,
  Snackbar,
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
  TextField,
  Typography,
} from '@mui/material';
import { useState, type FormEvent } from 'react';
import { useTranslation } from 'react-i18next';
import { useSelector } from 'react-redux';
import { useNavigate } from 'react-router';
import type { RootState } from '../../../app/store';
import { toApiError } from '../../../shared/api/client';
import { resolveErrorMessage } from '../../../shared/api/errorMessage';
import { formatDateTime, formatMoney } from '../../../shared/format';
import { receiptsApi } from '../receipts/receiptsApi';
import { ReversalDetailDrawer } from './ReversalDetailDrawer';
import { ReversalKindChip } from './ReversalKindChip';
import { reversalsApi, type ReversalRow, type ReversalStatus } from './reversalsApi';
import { useReversals } from './useReversals';

const STATUS_TABS: ReversalStatus[] = ['PENDING', 'APPROVED', 'REJECTED', 'CANCELLED'];

export function ReversalsPage() {
  const { t } = useTranslation(['ledger', 'errors']);
  const navigate = useNavigate();
  const currentUserId = useSelector((state: RootState) => state.auth.user?.id ?? null);

  const [status, setStatus] = useState<ReversalStatus>('PENDING');
  const [page, setPage] = useState(0);
  const { rows, totalElements, counts, loading, error, reload } = useReversals(status, page);

  const [receiptSearch, setReceiptSearch] = useState('');
  const [searchError, setSearchError] = useState<string | null>(null);
  const [searching, setSearching] = useState(false);

  const [selectedId, setSelectedId] = useState<number | null>(null);
  const [approveTarget, setApproveTarget] = useState<ReversalRow | null>(null);
  const [approveNote, setApproveNote] = useState('');
  const [rejectTarget, setRejectTarget] = useState<ReversalRow | null>(null);
  const [rejectNote, setRejectNote] = useState('');
  const [rejectValidation, setRejectValidation] = useState<string | null>(null);
  const [actionError, setActionError] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);
  const [toast, setToast] = useState<string | null>(null);

  const handleSearch = async (e: FormEvent) => {
    e.preventDefault();
    const trimmed = receiptSearch.trim();
    if (!trimmed) return;
    setSearchError(null);
    setSearching(true);
    try {
      const receipt = await receiptsApi.getReceiptByNumber(trimmed);
      navigate(`/app/receipts/${receipt.id}`);
    } catch (err) {
      setSearchError(resolveErrorMessage(toApiError(err), t));
    } finally {
      setSearching(false);
    }
  };

  const handleApproveConfirm = async () => {
    if (!approveTarget) return;
    setBusy(true);
    setActionError(null);
    try {
      const updated = await reversalsApi.approve(approveTarget.id, approveNote.trim() || undefined);
      setApproveTarget(null);
      setApproveNote('');
      setToast(
        t('ledger:reversal.approvedToast', {
          number: updated.reversalReceiptNumber ?? '',
        }),
      );
      await reload();
    } catch (err) {
      setActionError(resolveErrorMessage(toApiError(err), t));
    } finally {
      setBusy(false);
    }
  };

  const handleRejectConfirm = async () => {
    if (!rejectTarget) return;
    const trimmed = rejectNote.trim();
    if (trimmed.length < 10 || trimmed.length > 500) {
      setRejectValidation(t('ledger:reversal.decisionNoteLengthError'));
      return;
    }
    setRejectValidation(null);
    setBusy(true);
    setActionError(null);
    try {
      await reversalsApi.reject(rejectTarget.id, trimmed);
      setRejectTarget(null);
      setRejectNote('');
      setToast(t('ledger:reversal.rejectedToast'));
      await reload();
    } catch (err) {
      setActionError(resolveErrorMessage(toApiError(err), t));
    } finally {
      setBusy(false);
    }
  };

  const handleCancel = async (row: ReversalRow) => {
    setBusy(true);
    setActionError(null);
    try {
      await reversalsApi.cancel(row.id);
      setToast(t('ledger:reversal.cancelledToast'));
      await reload();
    } catch (err) {
      setActionError(resolveErrorMessage(toApiError(err), t));
    } finally {
      setBusy(false);
    }
  };

  return (
    <Stack spacing={2.5}>
      <Stack direction={{ xs: 'column', sm: 'row' }} justifyContent="space-between" alignItems={{ sm: 'center' }} spacing={2}>
        <Typography variant="h5" fontWeight={700}>
          {t('ledger:reversal.pageTitle')}
        </Typography>
        <Box component="form" onSubmit={(e) => void handleSearch(e)} sx={{ display: 'flex', gap: 1 }}>
          <TextField
            size="small"
            label={t('ledger:reversal.searchReceiptLabel')}
            placeholder={t('ledger:reversal.searchReceiptPlaceholder')}
            value={receiptSearch}
            onChange={(e) => setReceiptSearch(e.target.value)}
          />
          <Button type="submit" variant="outlined" disabled={searching || !receiptSearch.trim()}>
            {t('ledger:reversal.openReceipt')}
          </Button>
        </Box>
      </Stack>

      {searchError ? <Alert severity="error">{searchError}</Alert> : null}
      {error ? <Alert severity="error">{error}</Alert> : null}
      {actionError ? <Alert severity="error">{actionError}</Alert> : null}

      <Paper variant="outlined">
        <Tabs
          value={status}
          onChange={(_, next: ReversalStatus) => {
            setStatus(next);
            setPage(0);
          }}
        >
          {STATUS_TABS.map((tabStatus) => (
            <Tab
              key={tabStatus}
              value={tabStatus}
              label={`${t(`ledger:reversal.status.${tabStatus}`)} (${counts[tabStatus]})`}
            />
          ))}
        </Tabs>
        {loading && <LinearProgress />}
        <TableContainer>
          <Table size="small">
            <TableHead>
              <TableRow>
                <TableCell>{t('ledger:reversal.columns.receipt')}</TableCell>
                <TableCell>{t('ledger:reversal.columns.loan')}</TableCell>
                <TableCell>{t('ledger:reversal.columns.branch')}</TableCell>
                <TableCell align="right">{t('ledger:reversal.columns.amount')}</TableCell>
                <TableCell>{t('ledger:reversal.columns.mode')}</TableCell>
                <TableCell>{t('ledger:reversal.columns.kind')}</TableCell>
                <TableCell>{t('ledger:reversal.columns.reason')}</TableCell>
                <TableCell>{t('ledger:reversal.columns.requestedBy')}</TableCell>
                <TableCell>{t('ledger:reversal.columns.decidedBy')}</TableCell>
                <TableCell align="right">{t('ledger:reversal.columns.actions')}</TableCell>
              </TableRow>
            </TableHead>
            <TableBody>
              {rows.length === 0 && !loading ? (
                <TableRow>
                  <TableCell colSpan={10} align="center">
                    <Typography variant="body2" color="text.secondary" sx={{ py: 3 }}>
                      {t('ledger:reversal.empty')}
                    </Typography>
                  </TableCell>
                </TableRow>
              ) : (
                rows.map((row) => (
                  <TableRow
                    key={row.id}
                    hover
                    sx={{ cursor: 'pointer' }}
                    onClick={() => setSelectedId(row.id)}
                  >
                    <TableCell>{row.receiptNumber}</TableCell>
                    <TableCell>{row.loanNumber}</TableCell>
                    <TableCell>{row.branchName}</TableCell>
                    <TableCell align="right">{formatMoney(row.amount, { paise: 'always' })}</TableCell>
                    <TableCell>{row.mode}</TableCell>
                    <TableCell>
                      <ReversalKindChip kind={row.kind} />
                    </TableCell>
                    <TableCell sx={{ maxWidth: 220 }}>{row.reason}</TableCell>
                    <TableCell>
                      <Typography variant="body2">{row.requestedByName}</Typography>
                      <Typography variant="caption" color="text.secondary">
                        {formatDateTime(row.requestedAt)}
                      </Typography>
                    </TableCell>
                    <TableCell>
                      {row.decidedByName ? (
                        <>
                          <Typography variant="body2">{row.decidedByName}</Typography>
                          <Typography variant="caption" color="text.secondary">
                            {row.decidedAt ? formatDateTime(row.decidedAt) : ''}
                          </Typography>
                        </>
                      ) : (
                        '—'
                      )}
                    </TableCell>
                    <TableCell align="right" onClick={(e) => e.stopPropagation()}>
                      <Stack direction="row" spacing={1} justifyContent="flex-end">
                        {row.canDecide ? (
                          <>
                            <Button
                              size="small"
                              variant="contained"
                              color="primary"
                              disabled={busy}
                              onClick={() => {
                                setApproveTarget(row);
                                setApproveNote('');
                              }}
                            >
                              {t('ledger:reversal.approve')}
                            </Button>
                            <Button
                              size="small"
                              variant="outlined"
                              color="error"
                              disabled={busy}
                              onClick={() => {
                                setRejectTarget(row);
                                setRejectNote('');
                                setRejectValidation(null);
                              }}
                            >
                              {t('ledger:reversal.reject')}
                            </Button>
                          </>
                        ) : null}
                        {row.canCancel ? (
                          <Button
                            size="small"
                            variant="outlined"
                            disabled={busy}
                            onClick={() => void handleCancel(row)}
                          >
                            {t('ledger:reversal.cancelAction')}
                          </Button>
                        ) : null}
                      </Stack>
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
          onPageChange={(_, nextPage) => setPage(nextPage)}
          rowsPerPage={20}
          rowsPerPageOptions={[20]}
        />
      </Paper>

      <ReversalDetailDrawer requestId={selectedId} onClose={() => setSelectedId(null)} />

      <Dialog open={approveTarget !== null} onClose={() => setApproveTarget(null)} maxWidth="sm" fullWidth>
        <DialogTitle>{t('ledger:reversal.approveTitle')}</DialogTitle>
        <DialogContent>
          <Stack spacing={2} sx={{ mt: 1 }}>
            {approveTarget && currentUserId === approveTarget.requestedBy ? (
              <Alert severity="warning">{t('ledger:reversal.selfApprovalWarning')}</Alert>
            ) : null}
            <TextField
              label={t('ledger:reversal.noteOptionalLabel')}
              multiline
              minRows={2}
              fullWidth
              value={approveNote}
              onChange={(e) => setApproveNote(e.target.value)}
              inputProps={{ maxLength: 500 }}
            />
          </Stack>
        </DialogContent>
        <DialogActions>
          <Button onClick={() => setApproveTarget(null)} disabled={busy}>
            {t('ledger:reversal.cancelAction')}
          </Button>
          <Button variant="contained" onClick={() => void handleApproveConfirm()} disabled={busy}>
            {t('ledger:reversal.confirmApprove')}
          </Button>
        </DialogActions>
      </Dialog>

      <Dialog open={rejectTarget !== null} onClose={() => setRejectTarget(null)} maxWidth="sm" fullWidth>
        <DialogTitle>{t('ledger:reversal.rejectTitle')}</DialogTitle>
        <DialogContent>
          <Stack spacing={2} sx={{ mt: 1 }}>
            <TextField
              label={t('ledger:reversal.decisionNoteLabel')}
              placeholder={t('ledger:reversal.decisionNotePlaceholder')}
              multiline
              minRows={3}
              fullWidth
              value={rejectNote}
              onChange={(e) => setRejectNote(e.target.value)}
              error={Boolean(rejectValidation)}
              helperText={rejectValidation}
              inputProps={{ maxLength: 500 }}
            />
          </Stack>
        </DialogContent>
        <DialogActions>
          <Button onClick={() => setRejectTarget(null)} disabled={busy}>
            {t('ledger:reversal.cancelAction')}
          </Button>
          <Button variant="contained" color="error" onClick={() => void handleRejectConfirm()} disabled={busy}>
            {t('ledger:reversal.confirmReject')}
          </Button>
        </DialogActions>
      </Dialog>

      <Snackbar
        open={toast !== null}
        autoHideDuration={5000}
        onClose={() => setToast(null)}
        message={toast}
      />
    </Stack>
  );
}
