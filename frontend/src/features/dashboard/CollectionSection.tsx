import { useCallback, useEffect, useState } from 'react';
import { Button, Grid } from '@mui/material';
import { useTranslation } from 'react-i18next';
import { Link as RouterLink } from 'react-router';
import { toApiError } from '../../shared/api/client';
import type { ApiError } from '../../shared/api/types';
import { formatDate, formatMoney, formatPercent } from '../../shared/format';
import { useCan } from '../core/auth/useCan';
import { dashboardApi, type CollectionCards } from './dashboardApi';
import { DashboardSectionFrame } from './DashboardSectionFrame';
import { StatCard } from './StatCard';

export interface CollectionSectionProps {
  from?: string;
  to?: string;
  branchId?: number;
  enabled?: boolean;
}

export function CollectionSection({
  from,
  to,
  branchId,
  enabled = true,
}: CollectionSectionProps) {
  const { t } = useTranslation(['dashboard']);
  const canCollectionScreen = useCan('collection.view');

  const [data, setData] = useState<CollectionCards | null>(null);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<ApiError | null>(null);

  const load = useCallback(async () => {
    setLoading(true);
    setError(null);
    try {
      const res = await dashboardApi.collection({ from, to, branchId });
      setData(res);
    } catch (err) {
      setError(toApiError(err));
    } finally {
      setLoading(false);
    }
  }, [from, to, branchId]);

  useEffect(() => {
    if (!enabled) return;
    void load();
  }, [enabled, load]);

  const periodSub = data
    ? data.from === data.to
      ? formatDate(data.from)
      : t('dashboard:periodLabel', { from: formatDate(data.from), to: formatDate(data.to) })
    : undefined;

  const otherCollected = data
    ? Math.max(0, Number((data.totalCollected - data.collected - data.penaltyCollected).toFixed(2)))
    : 0;

  return (
    <DashboardSectionFrame
      title={t('dashboard:sections.collection')}
      headerAction={
        canCollectionScreen && data && !data.scopeEmpty && !error ? (
          <Button
            component={RouterLink}
            to="/app/collection"
            size="small"
            sx={{ minHeight: 44 }}
            data-testid="collection-section-link"
          >
            {t('dashboard:sections.collectionLink')}
          </Button>
        ) : null
      }
      loading={enabled && loading && data === null}
      notice={enabled ? undefined : t('dashboard:invalidRange')}
      error={error}
      scopeEmpty={Boolean(data?.scopeEmpty)}
      scopeEmptyMessage={t('dashboard:scopeEmpty.loans')}
      skeletonCount={6}
      onRetry={() => void load()}
      testId="dashboard-section-collection"
    >
      {data ? (
        <>
          <Grid size={{ xs: 6, sm: 6, md: 3 }}>
            <StatCard
              testId="card-expected"
              label={t('dashboard:collection.expected')}
              value={formatMoney(data.expected)}
              subLine={periodSub}
            />
          </Grid>
          <Grid size={{ xs: 6, sm: 6, md: 3 }}>
            <StatCard
              testId="card-collected"
              label={t('dashboard:collection.collected')}
              value={formatMoney(data.collected)}
              subLine={t('dashboard:collection.collectedSub', {
                penalty: formatMoney(data.penaltyCollected),
                other: formatMoney(otherCollected),
              })}
            />
          </Grid>
          <Grid size={{ xs: 6, sm: 6, md: 3 }}>
            <StatCard
              testId="card-efficiency"
              label={t('dashboard:collection.efficiency')}
              value={formatPercent(data.efficiencyPercent)}
              subLine={periodSub}
            />
          </Grid>
          <Grid size={{ xs: 6, sm: 6, md: 3 }}>
            <StatCard
              testId="card-overdue-at-end"
              label={t('dashboard:collection.overdueAtEnd')}
              value={formatMoney(data.overdueAtEnd)}
              subLine={periodSub}
            />
          </Grid>
          <Grid size={{ xs: 6, sm: 6, md: 3 }}>
            <StatCard
              testId="card-loans-dcp"
              label={t('dashboard:collection.loansDcp')}
              value={`${data.loansDue} / ${data.loansCollected} / ${data.loansPending}`}
              subLine={periodSub}
              to={canCollectionScreen ? '/app/collection' : undefined}
            />
          </Grid>
          <Grid size={{ xs: 6, sm: 6, md: 3 }}>
            <StatCard
              testId="card-receipts"
              label={t('dashboard:collection.receipts')}
              value={String(data.receipts)}
              subLine={periodSub}
              to={canCollectionScreen ? '/app/collection' : undefined}
            />
          </Grid>
        </>
      ) : null}
    </DashboardSectionFrame>
  );
}
