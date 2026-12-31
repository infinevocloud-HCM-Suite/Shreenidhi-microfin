import { useCallback, useEffect, useState } from 'react';
import { Grid } from '@mui/material';
import { useTranslation } from 'react-i18next';
import { toApiError } from '../../shared/api/client';
import type { ApiError } from '../../shared/api/types';
import { formatDate, formatMoney } from '../../shared/format';
import { useCan } from '../core/auth/useCan';
import { dashboardApi, type PortfolioCards } from './dashboardApi';
import { DashboardSectionFrame } from './DashboardSectionFrame';
import { StatCard } from './StatCard';

export interface PortfolioSectionProps {
  branchId?: number;
}

export function PortfolioSection({ branchId }: PortfolioSectionProps) {
  const { t } = useTranslation(['dashboard']);
  const canLoans = useCan('loan.account.view');
  const canOverdueReport = useCan('report.overdue_emi.view');

  const [data, setData] = useState<PortfolioCards | null>(null);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<ApiError | null>(null);

  const load = useCallback(async () => {
    setLoading(true);
    setError(null);
    try {
      const res = await dashboardApi.portfolio(branchId);
      setData(res);
    } catch (err) {
      setError(toApiError(err));
    } finally {
      setLoading(false);
    }
  }, [branchId]);

  useEffect(() => {
    void load();
  }, [load]);

  const asOfText = data ? t('dashboard:portfolio.asOfSub', { date: formatDate(data.asOf) }) : undefined;

  return (
    <DashboardSectionFrame
      title={t('dashboard:sections.portfolio')}
      loading={loading && data === null}
      error={error}
      scopeEmpty={Boolean(data?.scopeEmpty)}
      scopeEmptyMessage={t('dashboard:scopeEmpty.loans')}
      skeletonCount={5}
      onRetry={() => void load()}
      testId="dashboard-section-portfolio"
    >
      {data ? (
        <>
          <Grid size={{ xs: 6, sm: 6, md: 3 }}>
            <StatCard
              testId="card-open-loans"
              label={t('dashboard:portfolio.openLoans')}
              value={String(data.activeLoans)}
              subLine={t('dashboard:portfolio.openLoansSub', {
                inTenure: data.inTenure,
                tenureOver: data.tenureOver,
              })}
              to={canLoans ? '/app/loans' : undefined}
            />
          </Grid>
          <Grid size={{ xs: 6, sm: 6, md: 3 }}>
            <StatCard
              testId="card-funds-deployed"
              label={t('dashboard:portfolio.fundsDeployed')}
              value={formatMoney(data.fundsDeployed)}
              subLine={asOfText}
            />
          </Grid>
          <Grid size={{ xs: 6, sm: 6, md: 3 }}>
            <StatCard
              testId="card-outstanding"
              label={t('dashboard:portfolio.outstanding')}
              value={formatMoney(data.outstanding)}
              subLine={t('dashboard:portfolio.outstandingSub', {
                principal: formatMoney(data.outstandingPrincipal),
                interest: formatMoney(data.outstandingInterest),
              })}
            />
          </Grid>
          <Grid size={{ xs: 6, sm: 6, md: 3 }}>
            <StatCard
              testId="card-overdue-amount"
              label={t('dashboard:portfolio.overdueAmount')}
              value={formatMoney(data.overdueAmount)}
              subLine={t('dashboard:portfolio.overdueLoansSub', { count: data.overdueLoans })}
              to={canLoans ? '/app/loans?status=OVERDUE,NPA' : undefined}
            />
          </Grid>
          <Grid size={{ xs: 6, sm: 6, md: 3 }}>
            <StatCard
              testId="card-penalty-due"
              label={t('dashboard:portfolio.penaltyDue')}
              value={formatMoney(data.penaltyDue)}
              subLine={asOfText}
              to={canOverdueReport ? '/app/reports?tab=overdue-emi' : undefined}
            />
          </Grid>
        </>
      ) : null}
    </DashboardSectionFrame>
  );
}
