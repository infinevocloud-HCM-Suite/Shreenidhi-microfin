import { useCallback, useEffect, useState } from 'react';
import { Grid } from '@mui/material';
import { useTranslation } from 'react-i18next';
import { toApiError } from '../../shared/api/client';
import type { ApiError } from '../../shared/api/types';
import { formatDate, formatMoney } from '../../shared/format';
import { dashboardApi, type PipelineCards } from './dashboardApi';
import { DashboardSectionFrame } from './DashboardSectionFrame';
import { StatCard } from './StatCard';

export interface PipelineSectionProps {
  from?: string;
  to?: string;
  branchId?: number;
  enabled?: boolean;
}

export function PipelineSection({
  from,
  to,
  branchId,
  enabled = true,
}: PipelineSectionProps) {
  const { t } = useTranslation(['dashboard']);

  const [data, setData] = useState<PipelineCards | null>(null);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<ApiError | null>(null);

  const load = useCallback(async () => {
    setLoading(true);
    setError(null);
    try {
      const res = await dashboardApi.pipeline({ from, to, branchId });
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

  return (
    <DashboardSectionFrame
      title={t('dashboard:sections.pipeline')}
      loading={enabled && loading && data === null}
      notice={enabled ? undefined : t('dashboard:invalidRange')}
      error={error}
      scopeEmpty={Boolean(data?.scopeEmpty)}
      scopeEmptyMessage={t('dashboard:scopeEmpty.applications')}
      skeletonCount={6}
      onRetry={() => void load()}
      testId="dashboard-section-pipeline"
    >
      {data ? (
        <>
          {data.pendingByStage.map((stage) => (
            <Grid key={stage.stageCode} size={{ xs: 6, sm: 6, md: 3 }}>
              <StatCard
                testId={`card-pending-${stage.stageCode}`}
                label={t('dashboard:pipeline.pendingStage', { stage: stage.stageName })}
                value={String(stage.count)}
                subLine={t('dashboard:now')}
              />
            </Grid>
          ))}
          <Grid size={{ xs: 6, sm: 6, md: 3 }}>
            <StatCard
              testId="card-submitted"
              label={t('dashboard:pipeline.submitted')}
              value={String(data.submitted)}
              subLine={periodSub}
            />
          </Grid>
          <Grid size={{ xs: 6, sm: 6, md: 3 }}>
            <StatCard
              testId="card-disbursed"
              label={t('dashboard:pipeline.disbursed')}
              value={String(data.disbursedCount)}
              subLine={t('dashboard:pipeline.disbursedSub', {
                amount: formatMoney(data.disbursedAmount),
                period: periodSub ?? '',
              })}
            />
          </Grid>
          <Grid size={{ xs: 6, sm: 6, md: 3 }}>
            <StatCard
              testId="card-rejected"
              label={t('dashboard:pipeline.rejected')}
              value={String(data.rejected)}
              subLine={periodSub}
            />
          </Grid>
        </>
      ) : null}
    </DashboardSectionFrame>
  );
}
