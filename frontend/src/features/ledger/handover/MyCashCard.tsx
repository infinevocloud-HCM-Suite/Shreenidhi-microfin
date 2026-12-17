import { useEffect, useMemo, useState, type FormEvent } from 'react';
import {
  Alert,
  Box,
  Button,
  Card,
  CardContent,
  Chip,
  Divider,
  Grid,
  LinearProgress,
  MenuItem,
  Stack,
  Table,
  TableBody,
  TableCell,
  TableHead,
  TableRow,
  TextField,
  Typography,
} from '@mui/material';
import { useTranslation } from 'react-i18next';
import { toApiError } from '../../../shared/api/client';
import { resolveErrorMessage } from '../../../shared/api/errorMessage';
import { useNotify } from '../../../shared/feedback/useNotify';
import { useMyBranches } from '../../../shared/filters/useMyBranches';
import { formatDate, formatMoney, formatTime } from '../../../shared/format';
import { useDeclareHandoverMutation, useGetMyCashQuery } from './handoverApi';

export function MyCashCard() {
  const { t } = useTranslation(['handover', 'errors']);
  const notify = useNotify();

  const { data: myCash, isLoading, error } = useGetMyCashQuery();
  const { branches } = useMyBranches(undefined, true);
  const [declareHandover, { isLoading: submitting }] = useDeclareHandoverMutation();

  const availableBranches = useMemo(() => {
    if (branches.length > 0) {
      return branches.map((b) => ({ id: b.id, label: `${b.name} (${b.code})` }));
    }
    return (myCash?.branchIds ?? []).map((id) => ({ id, label: `#${id}` }));
  }, [branches, myCash?.branchIds]);

  const [branchId, setBranchId] = useState<number | ''>('');
  const [amountInput, setAmountInput] = useState('');
  const [remarks, setRemarks] = useState('');
  const [formError, setFormError] = useState<string | null>(null);

  useEffect(() => {
    if (!myCash) return;
    if (myCash.today?.branchId) {
      setBranchId(myCash.today.branchId);
    } else if (availableBranches.length > 0 && branchId === '') {
      setBranchId(availableBranches[0].id);
    }
    if (myCash.today?.declaredAmount !== null && myCash.today?.declaredAmount !== undefined) {
      setAmountInput(myCash.today.declaredAmount.toFixed(2));
    }
    if (myCash.today?.remarks) {
      setRemarks(myCash.today.remarks);
    }
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [myCash, availableBranches.length]);

  const effectiveBranchId =
    branchId !== ''
      ? branchId
      : (myCash?.today?.branchId ?? availableBranches[0]?.id ?? null);

  const isConfirmed = Boolean(myCash?.today && myCash.today.status !== 'OPEN');

  const limitPct = useMemo(() => {
    if (!myCash || myCash.limit <= 0) return 0;
    return Math.min(100, Math.max(0, (myCash.totalCashInHand / myCash.limit) * 100));
  }, [myCash]);

  async function handleSubmit(e: FormEvent) {
    e.preventDefault();
    setFormError(null);
    if (!effectiveBranchId) {
      setFormError(t('errors:BRANCH_INVALID'));
      return;
    }
    const trimmed = amountInput.trim();
    const num = Number(trimmed);
    if (!/^\d+(\.\d{1,2})?$/.test(trimmed) || !Number.isFinite(num) || num < 0) {
      setFormError(t('errors:VALIDATION_FAILED'));
      return;
    }
    try {
      await declareHandover({
        branchId: effectiveBranchId,
        declaredAmount: num.toFixed(2),
        remarks: remarks.trim() ? remarks.trim() : null,
      }).unwrap();
      notify.success(t('handover:myCash.declaredSuccess'));
    } catch (err) {
      setFormError(resolveErrorMessage(toApiError(err), t));
    }
  }

  return (
    <Card variant="outlined" data-testid="my-cash-card">
      <CardContent>
        <Stack spacing={2}>
          <Stack direction="row" justifyContent="space-between" alignItems="center" flexWrap="wrap" gap={1}>
            <Stack>
              <Typography variant="h6" fontWeight={600}>
                {t('handover:myCash.title')}
              </Typography>
              {myCash && (
                <Typography variant="caption" color="text.secondary">
                  {formatDate(myCash.date)}
                </Typography>
              )}
            </Stack>
            <Stack direction="row" spacing={1} alignItems="center">
              {myCash?.overLimit && (
                <Chip
                  size="small"
                  color="error"
                  label={t('handover:myCash.overLimit')}
                  data-testid="my-cash-over-limit"
                />
              )}
              {myCash?.today ? (
                <Chip
                  size="small"
                  color={
                    myCash.today.status === 'CONFIRMED'
                      ? 'success'
                      : myCash.today.status === 'SHORT'
                        ? 'warning'
                        : 'info'
                  }
                  label={t(`handover:status.${myCash.today.status}`)}
                  data-testid="my-cash-status-chip"
                />
              ) : (
                <Chip size="small" variant="outlined" label={t('handover:status.NONE')} />
              )}
            </Stack>
          </Stack>

          {isLoading && <LinearProgress />}
          {error ? <Alert severity="error">{resolveErrorMessage(toApiError(error), t)}</Alert> : null}

          {myCash && (
            <>
              <Grid container spacing={2}>
                <Grid size={{ xs: 6, sm: 3 }}>
                  <Typography variant="caption" color="text.secondary">
                    {t('handover:myCash.cashInHand')}
                  </Typography>
                  <Typography
                    variant="h6"
                    fontWeight={700}
                    color={myCash.cashInHand < 0 ? 'error.main' : 'text.primary'}
                    data-testid="my-cash-in-hand"
                  >
                    {formatMoney(myCash.cashInHand, { paise: 'always' })}
                  </Typography>
                </Grid>
                <Grid size={{ xs: 6, sm: 3 }}>
                  <Typography variant="caption" color="text.secondary">
                    {t('handover:myCash.openingBalance')}
                  </Typography>
                  <Typography
                    variant="body1"
                    fontWeight={600}
                    color={myCash.openingBalance < 0 ? 'error.main' : 'text.primary'}
                  >
                    {formatMoney(myCash.openingBalance, { paise: 'always' })}
                  </Typography>
                </Grid>
                <Grid size={{ xs: 6, sm: 3 }}>
                  <Typography variant="caption" color="text.secondary">
                    {t('handover:myCash.cashCollected')}
                  </Typography>
                  <Typography variant="body1" fontWeight={600}>
                    {formatMoney(myCash.cashCollected, { paise: 'always' })}
                  </Typography>
                </Grid>
                <Grid size={{ xs: 6, sm: 3 }}>
                  <Typography variant="caption" color="text.secondary">
                    {t('handover:myCash.declaredAmount')}
                  </Typography>
                  <Typography variant="body1" fontWeight={600} data-testid="my-cash-declared">
                    {myCash.today?.declaredAmount !== null && myCash.today?.declaredAmount !== undefined
                      ? formatMoney(myCash.today.declaredAmount, { paise: 'always' })
                      : '—'}
                  </Typography>
                </Grid>
              </Grid>

              {myCash.limit > 0 ? (
                <Box>
                  <Stack direction="row" justifyContent="space-between" mb={0.5}>
                    <Typography variant="caption" color="text.secondary">
                      {t('handover:myCash.limitLabel', {
                        total: formatMoney(myCash.totalCashInHand, { paise: 'always' }),
                        limit: formatMoney(myCash.limit, { paise: 'always' }),
                      })}
                    </Typography>
                  </Stack>
                  <LinearProgress
                    variant="determinate"
                    value={limitPct}
                    color={myCash.overLimit ? 'error' : 'primary'}
                  />
                </Box>
              ) : (
                <Typography variant="caption" color="text.secondary">
                  {t('handover:myCash.noLimit')}
                </Typography>
              )}

              <Divider />

              <Stack spacing={1}>
                <Typography variant="subtitle2" fontWeight={600}>
                  {t('handover:myCash.todayReceipts')}
                </Typography>
                {myCash.receipts.length === 0 ? (
                  <Typography variant="body2" color="text.secondary">
                    {t('handover:myCash.noReceipts')}
                  </Typography>
                ) : (
                  <Box sx={{ overflowX: 'auto' }}>
                    <Table size="small" data-testid="my-cash-receipts-table">
                      <TableHead>
                        <TableRow>
                          <TableCell>{t('handover:myCash.receiptNumber')}</TableCell>
                          <TableCell>{t('handover:myCash.loanNumber')}</TableCell>
                          <TableCell align="right">{t('handover:myCash.amount')}</TableCell>
                          <TableCell align="right">{t('handover:myCash.recordedAt')}</TableCell>
                        </TableRow>
                      </TableHead>
                      <TableBody>
                        {myCash.receipts.map((r) => (
                          <TableRow key={r.receiptId}>
                            <TableCell>{r.receiptNumber}</TableCell>
                            <TableCell>{r.loanNumber}</TableCell>
                            <TableCell
                              align="right"
                              sx={{ color: r.amount < 0 ? 'error.main' : 'inherit', fontWeight: 500 }}
                            >
                              {formatMoney(r.amount, { paise: 'always' })}
                            </TableCell>
                            <TableCell align="right">{formatTime(r.recordedAt)}</TableCell>
                          </TableRow>
                        ))}
                      </TableBody>
                    </Table>
                  </Box>
                )}
              </Stack>

              <Divider />

              {isConfirmed ? (
                <Alert severity="info">{t('handover:myCash.alreadyConfirmedNotice')}</Alert>
              ) : null}

              <Stack component="form" spacing={1.5} onSubmit={handleSubmit}>
                {formError && <Alert severity="error">{formError}</Alert>}
                <Stack direction={{ xs: 'column', sm: 'row' }} spacing={1.5}>
                  {availableBranches.length > 1 && (
                    <TextField
                      select
                      label={t('handover:myCash.branchLabel')}
                      value={effectiveBranchId ?? ''}
                      onChange={(e) => setBranchId(Number(e.target.value))}
                      disabled={isConfirmed || submitting}
                      sx={{ minWidth: 200 }}
                      size="small"
                    >
                      {availableBranches.map((b) => (
                        <MenuItem key={b.id} value={b.id}>
                          {b.label}
                        </MenuItem>
                      ))}
                    </TextField>
                  )}
                  <TextField
                    label={t('handover:myCash.amountLabel')}
                    type="number"
                    value={amountInput}
                    onChange={(e) => setAmountInput(e.target.value)}
                    disabled={isConfirmed || submitting}
                    required
                    size="small"
                    fullWidth
                    slotProps={{
                      htmlInput: {
                        min: '0',
                        max: '9999999.99',
                        step: '0.01',
                        inputMode: 'decimal',
                        'data-testid': 'declare-amount-input',
                      },
                    }}
                  />
                  <TextField
                    label={t('handover:myCash.remarksLabel')}
                    value={remarks}
                    onChange={(e) => setRemarks(e.target.value)}
                    disabled={isConfirmed || submitting}
                    size="small"
                    fullWidth
                    slotProps={{
                      htmlInput: { maxLength: 500, 'data-testid': 'declare-remarks-input' },
                    }}
                  />
                </Stack>
                <Box>
                  <Button
                    type="submit"
                    variant="contained"
                    disabled={isConfirmed || submitting}
                    data-testid="declare-submit-btn"
                  >
                    {submitting ? t('handover:myCash.submitting') : t('handover:myCash.submit')}
                  </Button>
                </Box>
              </Stack>
            </>
          )}
        </Stack>
      </CardContent>
    </Card>
  );
}
