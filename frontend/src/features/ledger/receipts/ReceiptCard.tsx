import { Box, Card, CardContent, Chip, Divider, Grid, Stack, Typography } from '@mui/material';
import { useTranslation } from 'react-i18next';
import { amountInWords, formatDate, formatDateTime, formatMoney } from '../../../shared/format';
import type { ReceiptResponse } from './receiptsApi';

export interface ReceiptCardProps {
  receipt: ReceiptResponse;
}

export function ReceiptCard({ receipt }: ReceiptCardProps) {
  const { t } = useTranslation('ledger');

  return (
    <Card
      variant="outlined"
      data-testid="receipt-card"
      className="receipt-print-sheet"
      sx={{ maxWidth: 640, mx: 'auto', position: 'relative' }}
    >
      {receipt.status === 'REVERSED' ? (
        <Box className="receipt-cancelled-stamp" data-testid="receipt-cancelled-stamp">
          CANCELLED
        </Box>
      ) : null}
      <CardContent>
        <Stack spacing={2}>
          <Stack direction="row" justifyContent="space-between" alignItems="flex-start" spacing={2}>
            <Box>
              <Typography variant="h6" fontWeight={700}>
                {t('receipt.companyName')}
              </Typography>
              <Typography variant="body2" color="text.secondary">
                {receipt.branchName}
              </Typography>
            </Box>
            <Stack alignItems="flex-end" spacing={0.5}>
              <Typography variant="subtitle1" fontWeight={600}>
                {t('receipt.title')}
              </Typography>
              <Chip
                size="small"
                label={receipt.status}
                color={receipt.status === 'REVERSED' ? 'error' : 'success'}
                variant="outlined"
              />
            </Stack>
          </Stack>

          <Divider />

          {receipt.status === 'REVERSED' && receipt.reversedByReceiptNumber ? (
            <Typography variant="body2" color="error" fontWeight={600} data-testid="reversed-by-line">
              {t('reversal.reversedByLine', {
                number: receipt.reversedByReceiptNumber,
                date: receipt.reversedByReceiptDate ? formatDate(receipt.reversedByReceiptDate) : '',
                reason: receipt.reversedByReason ?? '',
              })}
            </Typography>
          ) : null}
          {receipt.reversesReceiptId && receipt.reversesReceiptNumber ? (
            <Typography variant="body2" color="text.secondary" fontWeight={600} data-testid="reversal-of-line">
              {t('reversal.reversalOfLine', {
                number: receipt.reversesReceiptNumber,
                reason: receipt.reversalReason ?? '',
              })}
            </Typography>
          ) : null}
          {receipt.foreclosure ? (
            <Box
              sx={{ p: 1.25, bgcolor: 'success.50', border: '1px solid', borderColor: 'success.main', borderRadius: 1 }}
              data-testid="receipt-foreclosure-line"
            >
              <Typography variant="body2" fontWeight={600} color="success.dark">
                {t('foreclosure.receiptSettlementLine', {
                  rebate: formatMoney(receipt.foreclosure.rebateAmount, { paise: 'always' }),
                })}
              </Typography>
              <Typography variant="caption" color="text.secondary">
                {t('foreclosure.receiptLoanClosedLine')}
              </Typography>
            </Box>
          ) : null}

          <Grid container spacing={1.5}>
            <Grid size={{ xs: 6 }}>
              <Typography variant="caption" color="text.secondary">
                {t('receipt.receiptNumber')}
              </Typography>
              <Typography variant="body1" fontWeight={600} data-testid="receipt-number">
                {receipt.receiptNumber}
              </Typography>
            </Grid>
            <Grid size={{ xs: 6 }}>
              <Typography variant="caption" color="text.secondary">
                {t('receipt.date')}
              </Typography>
              <Typography variant="body1">{formatDate(receipt.receiptDate)}</Typography>
            </Grid>
            <Grid size={{ xs: 6 }}>
              <Typography variant="caption" color="text.secondary">
                {t('receipt.loanNumber')}
              </Typography>
              <Typography variant="body1" fontWeight={500}>
                {receipt.loanNumber}
              </Typography>
            </Grid>
            {receipt.borrowerName ? (
              <Grid size={{ xs: 6 }}>
                <Typography variant="caption" color="text.secondary">
                  {t('receipt.borrower')}
                </Typography>
                <Typography variant="body1">{receipt.borrowerName}</Typography>
              </Grid>
            ) : null}
          </Grid>

          <Box
            sx={{
              p: 1.5,
              bgcolor: 'action.hover',
              borderRadius: 1,
            }}
          >
            <Typography variant="caption" color="text.secondary">
              {t('receipt.amount')}
            </Typography>
            <Typography variant="h5" fontWeight={700} data-testid="receipt-amount">
              {formatMoney(receipt.amount, { paise: 'always' })}
            </Typography>
            <Typography variant="body2" color="text.secondary" data-testid="receipt-amount-words">
              {amountInWords(receipt.amount)}
            </Typography>
          </Box>

          <Grid container spacing={1.5}>
            <Grid size={{ xs: 6 }}>
              <Typography variant="caption" color="text.secondary">
                {t('receipt.mode')}
              </Typography>
              <Typography variant="body2">
                {receipt.modeLabel || receipt.mode}
                {receipt.reference ? ` · ${receipt.reference}` : ''}
              </Typography>
            </Grid>
            <Grid size={{ xs: 6 }}>
              <Typography variant="caption" color="text.secondary">
                {t('receipt.recordedAt')}
              </Typography>
              <Typography variant="body2">{formatDateTime(receipt.recordedAt)}</Typography>
            </Grid>
            {receipt.emiOnly ? (
              <Grid size={{ xs: 12 }}>
                <Chip size="small" label={t('receipt.emiOnlyTag')} color="info" variant="outlined" />
              </Grid>
            ) : null}
          </Grid>

          <Divider />

          <Box>
            <Typography variant="subtitle2" fontWeight={600} gutterBottom>
              {t('receipt.splitTitle')}
            </Typography>
            <Grid container spacing={1}>
              <Grid size={{ xs: 6, sm: 3 }}>
                <Typography variant="caption" color="text.secondary">
                  {t('receipt.penalty')}
                </Typography>
                <Typography variant="body2" fontWeight={600}>
                  {formatMoney(receipt.penaltyApplied, { paise: 'always' })}
                </Typography>
              </Grid>
              <Grid size={{ xs: 6, sm: 3 }}>
                <Typography variant="caption" color="text.secondary">
                  {t('receipt.fee')}
                </Typography>
                <Typography variant="body2" fontWeight={600}>
                  {formatMoney(receipt.feeApplied, { paise: 'always' })}
                </Typography>
              </Grid>
              <Grid size={{ xs: 6, sm: 3 }}>
                <Typography variant="caption" color="text.secondary">
                  {t('receipt.interest')}
                </Typography>
                <Typography variant="body2" fontWeight={600}>
                  {formatMoney(receipt.interestApplied, { paise: 'always' })}
                </Typography>
              </Grid>
              <Grid size={{ xs: 6, sm: 3 }}>
                <Typography variant="caption" color="text.secondary">
                  {t('receipt.principal')}
                </Typography>
                <Typography variant="body2" fontWeight={600}>
                  {formatMoney(receipt.principalApplied, { paise: 'always' })}
                </Typography>
              </Grid>
            </Grid>
          </Box>

          <Divider />

          <Grid container spacing={1.5}>
            <Grid size={{ xs: 12, sm: 4 }}>
              <Typography variant="caption" color="text.secondary">
                {t('receipt.outstandingAfter')}
              </Typography>
              <Typography variant="body1" fontWeight={600} data-testid="receipt-outstanding-after">
                {formatMoney(receipt.outstandingAfter, { paise: 'always' })}
              </Typography>
            </Grid>
            <Grid size={{ xs: 6, sm: 4 }}>
              <Typography variant="caption" color="text.secondary">
                {t('receipt.collectedBy')}
              </Typography>
              <Typography variant="body2">{receipt.collectedByName || `#${receipt.collectedBy}`}</Typography>
            </Grid>
            <Grid size={{ xs: 6, sm: 4 }}>
              <Typography variant="caption" color="text.secondary">
                {t('receipt.recordedBy')}
              </Typography>
              <Typography variant="body2">{receipt.recordedByName || `#${receipt.recordedBy}`}</Typography>
            </Grid>
          </Grid>

          <Divider />

          <Stack spacing={2} data-testid="receipt-footer">
            <Stack spacing={0.25}>
              <Typography variant="caption" color="text.secondary">
                {t('receipt.footer.registration')}
              </Typography>
              <Typography variant="caption" color="text.secondary">
                {t('receipt.footer.note')}
              </Typography>
            </Stack>
            <Box sx={{ pt: 2, display: 'flex', justifyContent: 'flex-end' }}>
              <Box sx={{ width: 200, textAlign: 'center', borderTop: '1px solid', borderColor: 'divider', pt: 0.5 }}>
                <Typography variant="caption" color="text.secondary">
                  {t('receipt.signatureLine')}
                </Typography>
              </Box>
            </Box>
          </Stack>
        </Stack>
      </CardContent>
    </Card>
  );
}
