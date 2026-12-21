import CloseIcon from '@mui/icons-material/Close';
import {
  Alert,
  Box,
  Chip,
  Divider,
  Drawer,
  IconButton,
  LinearProgress,
  Stack,
  Table,
  TableBody,
  TableCell,
  TableHead,
  TableRow,
  Typography,
} from '@mui/material';
import { useTranslation } from 'react-i18next';
import { toApiError } from '../../../shared/api/client';
import { resolveErrorMessage } from '../../../shared/api/errorMessage';
import { formatDate, formatDateTime, formatMoney, formatTime } from '../../../shared/format';
import { useGetHandoverDetailQuery } from './handoverApi';

interface HandoverDetailDrawerProps {
  handoverId: number | null;
  onClose: () => void;
}

export function HandoverDetailDrawer({ handoverId, onClose }: HandoverDetailDrawerProps) {
  const { t } = useTranslation(['handover', 'errors']);
  const { data, isFetching, error } = useGetHandoverDetailQuery(handoverId ?? 0, {
    skip: handoverId === null,
  });

  const h = data?.handover;

  return (
    <Drawer
      anchor="right"
      open={handoverId !== null}
      onClose={onClose}
      slotProps={{ paper: { sx: { width: { xs: '100%', sm: 440 }, p: 2.5 } } }}
    >
      <Stack spacing={2} data-testid="handover-detail-drawer">
        <Stack direction="row" justifyContent="space-between" alignItems="center">
          <Typography variant="h6" fontWeight={600}>
            {t('handover:detail.title')}
          </Typography>
          <IconButton onClick={onClose} aria-label="close">
            <CloseIcon />
          </IconButton>
        </Stack>

        {isFetching && <LinearProgress />}
        {error ? <Alert severity="error">{resolveErrorMessage(toApiError(error), t)}</Alert> : null}

        {h && data && (
          <>
            <Stack spacing={1} sx={{ bgcolor: 'action.hover', p: 1.5, borderRadius: 1 }}>
              <DetailLine label={t('handover:detail.agent')} value={h.agentName} />
              <DetailLine label={t('handover:detail.branch')} value={h.branchName} />
              <DetailLine label={t('handover:detail.date')} value={formatDate(h.handoverDate)} />
              <Stack direction="row" justifyContent="space-between" alignItems="center">
                <Typography variant="body2" color="text.secondary">
                  {t('handover:detail.status')}
                </Typography>
                <Chip
                  size="small"
                  color={
                    h.status === 'CONFIRMED'
                      ? 'success'
                      : h.status === 'SHORT'
                        ? 'warning'
                        : 'info'
                  }
                  label={t(`handover:status.${h.status}`)}
                />
              </Stack>
              <Divider />
              <DetailLine
                label={t('handover:detail.opening')}
                value={formatMoney(h.openingBalance, { paise: 'always' })}
              />
              <DetailLine
                label={t('handover:detail.collected')}
                value={formatMoney(h.cashCollected, { paise: 'always' })}
              />
              <DetailLine
                label={t('handover:detail.expected')}
                value={formatMoney(h.expected, { paise: 'always' })}
              />
              <DetailLine
                label={t('handover:detail.declared')}
                value={
                  h.declaredAmount !== null
                    ? formatMoney(h.declaredAmount, { paise: 'always' })
                    : '—'
                }
              />
              {h.declaredAt && (
                <DetailLine
                  label={t('handover:detail.declaredAt')}
                  value={formatDateTime(h.declaredAt)}
                />
              )}
              <DetailLine
                label={t('handover:detail.handed')}
                value={formatMoney(h.cashHanded, { paise: 'always' })}
              />
              <DetailLine
                label={t('handover:detail.shortfall')}
                value={formatMoney(h.shortfall, { paise: 'always' })}
              />
              {h.receivedByName && (
                <DetailLine label={t('handover:detail.receivedBy')} value={h.receivedByName} />
              )}
              {h.receivedAt && (
                <DetailLine
                  label={t('handover:detail.receivedAt')}
                  value={formatDateTime(h.receivedAt)}
                />
              )}
              {h.remarks && <DetailLine label={t('handover:detail.remarks')} value={h.remarks} />}
              {data.journalEntryId !== null && (
                <DetailLine
                  label={t('handover:detail.journalEntryId')}
                  value={String(data.journalEntryId)}
                />
              )}
            </Stack>

            <Divider />

            <Stack spacing={1}>
              <Typography variant="subtitle2" fontWeight={600}>
                {t('handover:detail.receiptsTitle')}
              </Typography>
              {data.receipts.length === 0 ? (
                <Typography variant="body2" color="text.secondary">
                  {t('handover:detail.noReceipts')}
                </Typography>
              ) : (
                <Box sx={{ overflowX: 'auto' }}>
                  <Table size="small" data-testid="detail-receipts-table">
                    <TableHead>
                      <TableRow>
                        <TableCell>{t('handover:myCash.receiptNumber')}</TableCell>
                        <TableCell>{t('handover:myCash.loanNumber')}</TableCell>
                        <TableCell align="right">{t('handover:myCash.amount')}</TableCell>
                        <TableCell align="right">{t('handover:myCash.recordedAt')}</TableCell>
                      </TableRow>
                    </TableHead>
                    <TableBody>
                      {data.receipts.map((r) => (
                        <TableRow key={r.receiptId}>
                          <TableCell>{r.receiptNumber}</TableCell>
                          <TableCell>{r.loanNumber}</TableCell>
                          <TableCell
                            align="right"
                            sx={{ color: r.amount < 0 ? 'error.main' : 'inherit' }}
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
          </>
        )}
      </Stack>
    </Drawer>
  );
}

function DetailLine({ label, value }: { label: string; value: string }) {
  return (
    <Stack direction="row" justifyContent="space-between" spacing={2}>
      <Typography variant="body2" color="text.secondary">
        {label}
      </Typography>
      <Typography variant="body2" fontWeight={500} textAlign="right">
        {value}
      </Typography>
    </Stack>
  );
}
