import { Alert, Box, Card, CardContent, Chip, CircularProgress, Divider, Stack, Typography } from '@mui/material';
import { useTranslation } from 'react-i18next';
import { resolveErrorMessage } from '../../../shared/api/errorMessage';
import type { ApiError } from '../../../shared/api/types';
import { formatDate, formatMoney } from '../../../shared/format';
import type { QuoteResponse } from './quoteApi';

export interface QuoteBoxProps {
  quote: QuoteResponse | null;
  loading: boolean;
  error: ApiError | null;
}

export function QuoteBox({ quote, loading, error }: QuoteBoxProps) {
  const { t } = useTranslation(['quote', 'errors']);

  return (
    <Card variant="outlined" data-testid="quote-box">
      <CardContent>
        <Stack spacing={2}>
          <Stack direction="row" justifyContent="space-between" alignItems="center" flexWrap="wrap" gap={1}>
            <Typography variant="subtitle1" fontWeight={600}>
              {t('quote:quoteBox.title')}
            </Typography>
            <Stack direction="row" spacing={1} alignItems="center">
              {quote?.rateSource === 'OVERRIDE' && (
                <Chip size="small" color="warning" label={t('quote:quoteBox.customRate')} />
              )}
              {loading && <CircularProgress size={18} aria-label={t('quote:quoteBox.calculating')} />}
            </Stack>
          </Stack>

          {error && (
            <Alert severity="error" role="alert">
              {resolveErrorMessage(error, t)}
            </Alert>
          )}

          {!error && !quote && (
            <Typography variant="body2" color="text.secondary">
              {loading ? t('quote:quoteBox.calculating') : t('quote:quoteBox.enterInputs')}
            </Typography>
          )}

          {!error && quote && (
            <>
              <Box>
                <Typography variant="h4" fontWeight={700} color="primary.main">
                  {formatMoney(quote.instalmentAmount, { paise: 'always' })}{' '}
                  <Typography component="span" variant="body1" color="text.secondary">
                    {t(`quote:quoteBox.perUnit.${quote.frequency}`)}
                  </Typography>
                </Typography>
                <Typography variant="body2" color="text.secondary">
                  {t('quote:quoteBox.countValue', { count: quote.instalmentCount })} ·{' '}
                  {t('quote:quoteBox.lastInstalment')}:{' '}
                  {formatMoney(quote.lastInstalmentAmount, { paise: 'always' })}
                </Typography>
              </Box>

              <Divider />

              <Stack
                direction={{ xs: 'column', sm: 'row' }}
                spacing={2}
                justifyContent="space-between"
                flexWrap="wrap"
              >
                <SummaryItem label={t('quote:quoteBox.principal')} value={formatMoney(quote.principal, { paise: 'always' })} />
                <SummaryItem label={t('quote:quoteBox.interest')} value={formatMoney(quote.totalInterest, { paise: 'always' })} />
                <SummaryItem label={t('quote:quoteBox.total')} value={formatMoney(quote.totalReceivable, { paise: 'always' })} />
                <SummaryItem
                  label={t('quote:quoteBox.rate')}
                  value={`${quote.interestRate}% (${t(`quote:rateBases.${quote.rateBasis}`)})`}
                />
                <SummaryItem
                  label={t('quote:quoteBox.scheduleWindow')}
                  value={`${formatDate(quote.startDate)} → ${formatDate(quote.endDate)}`}
                />
              </Stack>
            </>
          )}
        </Stack>
      </CardContent>
    </Card>
  );
}

function SummaryItem({ label, value }: { label: string; value: string }) {
  return (
    <Box>
      <Typography variant="caption" color="text.secondary" display="block">
        {label}
      </Typography>
      <Typography variant="body2" fontWeight={600}>
        {value}
      </Typography>
    </Box>
  );
}

