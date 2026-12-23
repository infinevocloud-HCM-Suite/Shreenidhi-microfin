import { Fragment, useState } from 'react';
import KeyboardArrowDownIcon from '@mui/icons-material/KeyboardArrowDown';
import KeyboardArrowUpIcon from '@mui/icons-material/KeyboardArrowUp';
import {
  Box,
  Chip,
  Collapse,
  IconButton,
  Paper,
  Stack,
  Table,
  TableBody,
  TableCell,
  TableContainer,
  TableHead,
  TableRow,
  Typography,
} from '@mui/material';
import { useTranslation } from 'react-i18next';
import { Link as RouterLink } from 'react-router';
import { formatDate, formatMoney } from '../../../shared/format';
import { useCan } from '../../core/auth/useCan';
import { statusChipColor, type ChargeRow, type ScheduleRow } from './loanAccountsApi';

export interface StatementScheduleTabProps {
  schedule: readonly ScheduleRow[];
  charges: readonly ChargeRow[];
}

export function StatementScheduleTab({ schedule, charges }: StatementScheduleTabProps) {
  const { t } = useTranslation(['loans']);
  const canViewCollection = useCan('collection.view');
  const [expanded, setExpanded] = useState<Record<number, boolean>>({});

  const loanLevelCharges = charges.filter((c) => c.installmentId === null);

  const toggle = (id: number) => {
    setExpanded((prev) => ({ ...prev, [id]: !prev[id] }));
  };

  return (
    <Stack spacing={2.5}>
      <TableContainer component={Paper} variant="outlined" data-testid="statement-schedule-table">
        <Table size="small">
          <TableHead>
            <TableRow>
              <TableCell width={40} />
              <TableCell>{t('loans:statement.schedule.seq')}</TableCell>
              <TableCell>{t('loans:statement.schedule.dueDate')}</TableCell>
              <TableCell align="right">{t('loans:statement.schedule.principal')}</TableCell>
              <TableCell align="right">{t('loans:statement.schedule.interest')}</TableCell>
              <TableCell align="right">{t('loans:statement.schedule.amountDue')}</TableCell>
              <TableCell align="right">{t('loans:statement.schedule.paid')}</TableCell>
              <TableCell align="right">{t('loans:statement.schedule.balance')}</TableCell>
              <TableCell>{t('loans:statement.schedule.status')}</TableCell>
              <TableCell>{t('loans:statement.schedule.paidOn')}</TableCell>
            </TableRow>
          </TableHead>
          <TableBody>
            {schedule.map((row) => {
              const isOpen = Boolean(expanded[row.installmentId]);
              return (
                <Fragment key={row.installmentId}>
                  <TableRow hover data-testid={`schedule-row-${row.seqNo}`}>
                    <TableCell>
                      <IconButton
                        size="small"
                        onClick={() => toggle(row.installmentId)}
                        aria-label={isOpen ? t('loans:statement.schedule.collapse') : t('loans:statement.schedule.expand')}
                        data-testid={`expand-inst-${row.seqNo}`}
                      >
                        {isOpen ? <KeyboardArrowUpIcon fontSize="small" /> : <KeyboardArrowDownIcon fontSize="small" />}
                      </IconButton>
                    </TableCell>
                    <TableCell>{row.seqNo}</TableCell>
                    <TableCell sx={{ whiteSpace: 'nowrap' }}>{formatDate(row.dueDate)}</TableCell>
                    <TableCell align="right" sx={{ whiteSpace: 'nowrap' }}>
                      {formatMoney(row.principalDue, { paise: 'always' })}
                    </TableCell>
                    <TableCell align="right" sx={{ whiteSpace: 'nowrap' }}>
                      {formatMoney(row.interestDue, { paise: 'always' })}
                    </TableCell>
                    <TableCell align="right" sx={{ whiteSpace: 'nowrap' }}>
                      {formatMoney(row.amountDue, { paise: 'always' })}
                    </TableCell>
                    <TableCell align="right" sx={{ whiteSpace: 'nowrap' }}>
                      {formatMoney(row.paidAmount, { paise: 'always' })}
                    </TableCell>
                    <TableCell align="right" sx={{ whiteSpace: 'nowrap', fontWeight: 600 }}>
                      {formatMoney(row.balance, { paise: 'always' })}
                    </TableCell>
                    <TableCell>
                      <Chip
                        size="small"
                        label={t(`loans:status.${row.derivedStatus}`, { defaultValue: row.derivedStatus })}
                        color={statusChipColor(row.derivedStatus)}
                        variant="outlined"
                      />
                    </TableCell>
                    <TableCell sx={{ whiteSpace: 'nowrap' }}>
                      {row.paidOn ? formatDate(row.paidOn) : '—'}
                    </TableCell>
                  </TableRow>
                  <TableRow>
                    <TableCell colSpan={10} sx={{ py: 0, borderBottom: isOpen ? undefined : 'none' }}>
                      <Collapse in={isOpen} timeout="auto" unmountOnExit>
                        <Box sx={{ py: 1.5, px: 2, bgcolor: 'action.hover' }} data-testid={`inst-detail-${row.seqNo}`}>
                          <Stack spacing={1.5}>
                            <Stack spacing={0.5}>
                              <Typography variant="caption" fontWeight={700}>
                                {t('loans:statement.schedule.allocationsHeading')}
                              </Typography>
                              {row.allocations.length === 0 ? (
                                <Typography variant="caption" color="text.secondary">
                                  {t('loans:statement.schedule.noAllocations')}
                                </Typography>
                              ) : (
                                <Table size="small">
                                  <TableHead>
                                    <TableRow>
                                      <TableCell>{t('loans:statement.schedule.receiptNo')}</TableCell>
                                      <TableCell>{t('loans:statement.schedule.receiptDate')}</TableCell>
                                      <TableCell>{t('loans:statement.schedule.kind')}</TableCell>
                                      <TableCell align="right">{t('loans:statement.schedule.amount')}</TableCell>
                                    </TableRow>
                                  </TableHead>
                                  <TableBody>
                                    {row.allocations.map((alloc, idx) => (
                                      <TableRow key={`${alloc.receiptId}-${alloc.kind}-${idx}`}>
                                        <TableCell>
                                          <Stack direction="row" spacing={1} alignItems="center">
                                            {canViewCollection ? (
                                              <RouterLink to={`/app/receipts/${alloc.receiptId}`}>
                                                {alloc.receiptNumber}
                                              </RouterLink>
                                            ) : (
                                              <span>{alloc.receiptNumber}</span>
                                            )}
                                            {alloc.receiptReversed ? (
                                              <Chip size="small" label={t('loans:statement.badges.reversed')} color="error" variant="outlined" />
                                            ) : null}
                                          </Stack>
                                        </TableCell>
                                        <TableCell>{formatDate(alloc.receiptDate)}</TableCell>
                                        <TableCell>{t(`loans:allocationKind.${alloc.kind}`, { defaultValue: alloc.kind })}</TableCell>
                                        <TableCell align="right">{formatMoney(alloc.amount, { paise: 'always' })}</TableCell>
                                      </TableRow>
                                    ))}
                                  </TableBody>
                                </Table>
                              )}
                            </Stack>

                            <Stack spacing={0.5}>
                              <Typography variant="caption" fontWeight={700}>
                                {t('loans:statement.schedule.linkedChargesHeading')}
                              </Typography>
                              {row.charges.length === 0 ? (
                                <Typography variant="caption" color="text.secondary">
                                  {t('loans:statement.schedule.noLinkedCharges')}
                                </Typography>
                              ) : (
                                <Table size="small">
                                  <TableHead>
                                    <TableRow>
                                      <TableCell>{t('loans:statement.charges.type')}</TableCell>
                                      <TableCell>{t('loans:statement.charges.chargedOn')}</TableCell>
                                      <TableCell align="right">{t('loans:statement.charges.amount')}</TableCell>
                                      <TableCell align="right">{t('loans:statement.charges.paid')}</TableCell>
                                      <TableCell align="right">{t('loans:statement.charges.balance')}</TableCell>
                                      <TableCell>{t('loans:statement.charges.status')}</TableCell>
                                    </TableRow>
                                  </TableHead>
                                  <TableBody>
                                    {row.charges.flatMap((ch) => [
                                      <TableRow key={ch.chargeId}>
                                        <TableCell>{t(`loans:chargeType.${ch.chargeType}`, { defaultValue: ch.chargeType })}</TableCell>
                                        <TableCell>{formatDate(ch.chargedOn)}</TableCell>
                                        <TableCell align="right">{formatMoney(ch.amount, { paise: 'always' })}</TableCell>
                                        <TableCell align="right">{formatMoney(ch.paidAmount, { paise: 'always' })}</TableCell>
                                        <TableCell align="right">{formatMoney(ch.balance, { paise: 'always' })}</TableCell>
                                        <TableCell>
                                          <Chip
                                            size="small"
                                            label={t(`loans:status.${ch.derivedStatus}`, { defaultValue: ch.derivedStatus })}
                                            color={statusChipColor(ch.derivedStatus)}
                                            variant="outlined"
                                          />
                                        </TableCell>
                                      </TableRow>,
                                      <ChargeAllocationsRow key={`${ch.chargeId}-alloc`} charge={ch} colSpan={6} />,
                                    ])}
                                  </TableBody>
                                </Table>
                              )}
                            </Stack>
                          </Stack>
                        </Box>
                      </Collapse>
                    </TableCell>
                  </TableRow>
                </Fragment>
              );
            })}
          </TableBody>
        </Table>
      </TableContainer>

      <Paper variant="outlined" sx={{ p: 2 }} data-testid="loan-level-charges-block">
        <Typography variant="subtitle2" fontWeight={700} gutterBottom>
          {t('loans:statement.schedule.loanLevelHeading')}
        </Typography>
        {loanLevelCharges.length === 0 ? (
          <Typography variant="body2" color="text.secondary">
            {t('loans:statement.schedule.noLoanLevelCharges')}
          </Typography>
        ) : (
          <TableContainer>
            <Table size="small">
              <TableHead>
                <TableRow>
                  <TableCell>{t('loans:statement.charges.type')}</TableCell>
                  <TableCell>{t('loans:statement.charges.chargedOn')}</TableCell>
                  <TableCell align="right">{t('loans:statement.charges.amount')}</TableCell>
                  <TableCell align="right">{t('loans:statement.charges.paid')}</TableCell>
                  <TableCell align="right">{t('loans:statement.charges.balance')}</TableCell>
                  <TableCell>{t('loans:statement.charges.status')}</TableCell>
                  <TableCell>{t('loans:statement.charges.reason')}</TableCell>
                </TableRow>
              </TableHead>
              <TableBody>
                {loanLevelCharges.flatMap((ch) => [
                  <TableRow key={ch.chargeId}>
                    <TableCell>{t(`loans:chargeType.${ch.chargeType}`, { defaultValue: ch.chargeType })}</TableCell>
                    <TableCell>{formatDate(ch.chargedOn)}</TableCell>
                    <TableCell align="right">{formatMoney(ch.amount, { paise: 'always' })}</TableCell>
                    <TableCell align="right">{formatMoney(ch.paidAmount, { paise: 'always' })}</TableCell>
                    <TableCell align="right">{formatMoney(ch.balance, { paise: 'always' })}</TableCell>
                    <TableCell>
                      <Chip
                        size="small"
                        label={t(`loans:status.${ch.derivedStatus}`, { defaultValue: ch.derivedStatus })}
                        color={statusChipColor(ch.derivedStatus)}
                        variant="outlined"
                      />
                    </TableCell>
                    <TableCell>{ch.reason || '—'}</TableCell>
                  </TableRow>,
                  <ChargeAllocationsRow key={`${ch.chargeId}-alloc`} charge={ch} colSpan={7} />,
                ])}
              </TableBody>
            </Table>
          </TableContainer>
        )}
      </Paper>
    </Stack>
  );
}

/** The receipts allocated to one charge, shown under its row (spec rule 7.2: each charge with its own allocations). */
function ChargeAllocationsRow({ charge, colSpan }: { charge: ChargeRow; colSpan: number }) {
  const { t } = useTranslation(['loans']);
  if (charge.allocations.length === 0) {
    return null;
  }
  return (
    <TableRow data-testid={`charge-allocations-${charge.chargeId}`}>
      <TableCell colSpan={colSpan} sx={{ pl: 4, py: 0.5 }}>
        {charge.allocations.map((alloc, idx) => (
          <Typography key={`${alloc.receiptId}-${idx}`} variant="caption" display="block" color="text.secondary">
            {t('loans:statement.schedule.chargeAllocation', {
              receipt: alloc.receiptNumber,
              date: formatDate(alloc.receiptDate),
              amount: formatMoney(alloc.amount, { paise: 'always' }),
            })}
            {alloc.receiptReversed ? ` (${t('loans:receiptStatus.REVERSED')})` : ''}
          </Typography>
        ))}
      </TableCell>
    </TableRow>
  );
}
