import { Box, Card, CardContent, Grid, Skeleton, Stack, Typography, useMediaQuery, useTheme } from '@mui/material';
import { useTranslation } from 'react-i18next';
import { formatMoney } from '../../../shared/format';
import type { CollectionSummaryDto } from './collectionApi';

interface CollectionSummaryCardsProps {
  summary: CollectionSummaryDto | null;
  loading: boolean;
}

export function CollectionSummaryCards({ summary, loading }: CollectionSummaryCardsProps) {
  const { t } = useTranslation(['collection']);
  const theme = useTheme();
  const isPhone = useMediaQuery(theme.breakpoints.down('md'));

  const items = [
    {
      key: 'todayEmiDue',
      label: t('collection:summary.todayEmiDue'),
      value: summary ? formatMoney(summary.todayEmiDue) : '—',
    },
    {
      key: 'overdueEarlierDue',
      label: t('collection:summary.overdueEarlierDue'),
      value: summary ? formatMoney(summary.overdueEarlierDue) : '—',
    },
    {
      key: 'penaltyDue',
      label: t('collection:summary.penaltyDue'),
      value: summary ? formatMoney(summary.penaltyDue) : '—',
    },
    {
      key: 'totalDue',
      label: t('collection:summary.totalDue'),
      value: summary ? formatMoney(summary.totalDue) : '—',
      emphasize: true,
    },
    {
      key: 'collectedToday',
      label: t('collection:summary.collectedToday'),
      value: summary ? formatMoney(summary.collectedToday) : '—',
    },
    {
      key: 'priorDayReversed',
      label: t('collection:summary.priorDayReversed'),
      value: summary ? formatMoney(summary.priorDayReversedTodayAmount) : '—',
    },
    {
      key: 'netMovement',
      label: t('collection:summary.netMovement'),
      value: summary ? formatMoney(summary.netMovementToday) : '—',
    },
    {
      key: 'cashByMeToday',
      label: t('collection:summary.cashByMeToday'),
      value: summary ? formatMoney(summary.cashCollectedByMeToday) : '—',
    },
    {
      key: 'loansDueCount',
      label: t('collection:summary.loansDueCount'),
      value: summary ? String(summary.loansDueCount) : '—',
    },
    {
      key: 'loansCollectedCount',
      label: t('collection:summary.loansCollectedCount'),
      value: summary ? String(summary.loansCollectedTodayCount) : '—',
    },
    {
      key: 'loansPendingCount',
      label: t('collection:summary.loansPendingCount'),
      value: summary ? String(summary.loansPendingCount) : '—',
    },
  ];

  if (isPhone) {
    // Rule 14: one compact strip on a phone; the figures scroll sideways so the due list stays on the first screen.
    return (
      <Card variant="outlined" data-testid="collection-summary-strip">
        <Stack
          direction="row"
          spacing={2}
          data-testid="collection-summary-cards"
          sx={{ overflowX: 'auto', px: 1.5, py: 1, WebkitOverflowScrolling: 'touch' }}
        >
          {items.map((item) => (
            <Box key={item.key} sx={{ flex: '0 0 auto', minWidth: 96 }}>
              <Typography variant="caption" color="text.secondary" display="block" noWrap>
                {item.label}
              </Typography>
              {loading && !summary ? (
                <Skeleton width={64} height={22} />
              ) : (
                <Typography
                  variant="body2"
                  fontWeight={700}
                  color={item.emphasize ? 'primary' : undefined}
                  noWrap
                  data-testid={`summary-${item.key}`}
                >
                  {item.value}
                </Typography>
              )}
            </Box>
          ))}
        </Stack>
      </Card>
    );
  }

  return (
    <Grid container spacing={1.5} data-testid="collection-summary-cards">
      {items.map((item) => (
        <Grid key={item.key} size={{ xs: 6, sm: 4, md: 3, lg: 2 }}>
          <Card variant="outlined" sx={{ height: '100%' }}>
            <CardContent sx={{ py: 1.25, px: 1.5, '&:last-child': { pb: 1.25 } }}>
              <Typography variant="caption" color="text.secondary" display="block">
                {item.label}
              </Typography>
              {loading && !summary ? (
                <Skeleton width="70%" height={28} />
              ) : (
                <Typography
                  variant={item.emphasize ? 'h6' : 'subtitle1'}
                  fontWeight={700}
                  data-testid={`summary-${item.key}`}
                >
                  {item.value}
                </Typography>
              )}
            </CardContent>
          </Card>
        </Grid>
      ))}
    </Grid>
  );
}

