import {
  Alert,
  Chip,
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
import { statusChipColor, type StatementReceiptItem } from './loanAccountsApi';

export interface StatementReceiptsTabProps {
  receipts: readonly StatementReceiptItem[];
}

export function StatementReceiptsTab({ receipts }: StatementReceiptsTabProps) {
  const { t } = useTranslation(['loans']);
  const canViewCollection = useCan('collection.view');

  if (receipts.length === 0) {
    return <Alert severity="info">{t('loans:statement.receipts.empty')}</Alert>;
  }

  return (
    <TableContainer component={Paper} variant="outlined" data-testid="statement-receipts-table">
      <Table size="small">
        <TableHead>
          <TableRow>
            <TableCell>{t('loans:statement.receipts.receiptNumber')}</TableCell>
            <TableCell>{t('loans:statement.receipts.date')}</TableCell>
            <TableCell>{t('loans:statement.receipts.mode')}</TableCell>
            <TableCell align="right">{t('loans:statement.receipts.amount')}</TableCell>
            <TableCell>{t('loans:statement.receipts.status')}</TableCell>
            <TableCell>{t('loans:statement.receipts.collectedBy')}</TableCell>
            <TableCell align="right">{t('loans:statement.receipts.outstandingAfter')}</TableCell>
            <TableCell>{t('loans:statement.receipts.details')}</TableCell>
          </TableRow>
        </TableHead>
        <TableBody>
          {receipts.map((item) => {
            const r = item.receipt;
            return (
              <TableRow key={r.id} data-testid={`statement-receipt-${r.id}`}>
                <TableCell sx={{ fontWeight: 600, whiteSpace: 'nowrap' }}>
                  {canViewCollection ? (
                    <RouterLink to={`/app/receipts/${r.id}`} data-testid={`receipt-link-${r.id}`}>
                      {r.receiptNumber}
                    </RouterLink>
                  ) : (
                    <span data-testid={`receipt-text-${r.id}`}>{r.receiptNumber}</span>
                  )}
                </TableCell>
                <TableCell sx={{ whiteSpace: 'nowrap' }}>{formatDate(r.receiptDate)}</TableCell>
                <TableCell>{r.modeLabel}</TableCell>
                <TableCell align="right" sx={{ whiteSpace: 'nowrap' }}>
                  {formatMoney(r.amount, { paise: 'always' })}
                </TableCell>
                <TableCell>
                  <Chip
                    size="small"
                    label={t(`loans:receiptStatus.${r.status}`, { defaultValue: r.status })}
                    color={r.status === 'REVERSED' ? 'error' : statusChipColor(r.status)}
                    variant="outlined"
                  />
                </TableCell>
                <TableCell>{r.collectedByName || '—'}</TableCell>
                <TableCell align="right" sx={{ whiteSpace: 'nowrap' }}>
                  {item.outstandingAfter !== null ? formatMoney(item.outstandingAfter, { paise: 'always' }) : '—'}
                </TableCell>
                <TableCell>
                  <Stack direction="row" spacing={0.5} flexWrap="wrap" alignItems="center">
                    {item.settlement ? (
                      <Chip
                        size="small"
                        color="info"
                        variant="outlined"
                        label={t('loans:statement.badges.settlement', {
                          amount: formatMoney(item.settlement.rebateAmount, { paise: 'always' }),
                        })}
                      />
                    ) : null}
                    {item.reversesReceiptNumber ? (
                      <Typography variant="caption" color="text.secondary">
                        {t('loans:statement.receipts.reverses', { num: item.reversesReceiptNumber })}
                      </Typography>
                    ) : null}
                    {item.reversedByReceiptNumber ? (
                      <Typography variant="caption" color="error.main">
                        {t('loans:statement.receipts.reversedBy', { num: item.reversedByReceiptNumber })}
                      </Typography>
                    ) : null}
                    {item.reversalReason ? (
                      <Typography variant="caption" color="text.secondary" data-testid={`reversal-reason-${r.id}`}>
                        {t('loans:statement.receipts.reversalReason', { reason: item.reversalReason })}
                      </Typography>
                    ) : null}
                  </Stack>
                </TableCell>
              </TableRow>
            );
          })}
        </TableBody>
      </Table>
    </TableContainer>
  );
}
