import { useMemo } from 'react';
import { Alert, Stack, Tab, Tabs, Typography } from '@mui/material';
import { useTranslation } from 'react-i18next';
import { useSearchParams } from 'react-router';
import { useCan } from '../core/auth/useCan';
import { AgentEfficiencyTab } from './AgentEfficiencyTab';
import { DailyCollectionTab } from './DailyCollectionTab';
import { LoanReportTab } from './LoanReportTab';
import { OverdueEmiTab } from './OverdueEmiTab';
import { PeriodDueTab } from './PeriodDueTab';

type ReportTabKey = 'loan' | 'daily-collection' | 'overdue-emi' | 'agent-efficiency' | 'period-due';

export function ReportsPage() {
  const { t } = useTranslation(['reports', 'errors']);
  const [searchParams, setSearchParams] = useSearchParams();

  const canLoan = useCan('report.loan.view');
  const canDaily = useCan('report.daily_collection.view');
  const canOverdue = useCan('report.overdue_emi.view');
  const canEfficiency = useCan('report.agent_efficiency.view');
  const canPeriodDue = useCan('report.period_due.view');

  const visibleTabs = useMemo(() => {
    const list: Array<{ key: ReportTabKey; label: string }> = [];
    if (canLoan) list.push({ key: 'loan', label: t('reports:tabs.loan') });
    if (canDaily) list.push({ key: 'daily-collection', label: t('reports:tabs.dailyCollection') });
    if (canOverdue) list.push({ key: 'overdue-emi', label: t('reports:tabs.overdueEmi') });
    if (canEfficiency) list.push({ key: 'agent-efficiency', label: t('reports:tabs.agentEfficiency') });
    if (canPeriodDue) list.push({ key: 'period-due', label: t('reports:tabs.periodDue') });
    return list;
  }, [canLoan, canDaily, canOverdue, canEfficiency, canPeriodDue, t]);

  const requested = searchParams.get('tab') as ReportTabKey | null;
  const activeTab: ReportTabKey | null = visibleTabs.some((tab) => tab.key === requested)
    ? requested
    : (visibleTabs[0]?.key ?? null);

  return (
    <Stack spacing={2.5} data-testid="reports-page">
      <Typography variant="h5" fontWeight={700}>
        {t('reports:title')}
      </Typography>

      {visibleTabs.length === 0 ? (
        <Alert severity="info">{t('errors:FORBIDDEN')}</Alert>
      ) : (
        <>
          <Tabs
            value={activeTab}
            onChange={(_, next: ReportTabKey) => setSearchParams({ tab: next }, { replace: true })}
            variant="scrollable"
            scrollButtons="auto"
            data-testid="reports-main-tabs"
          >
            {visibleTabs.map((tab) => (
              <Tab key={tab.key} value={tab.key} label={tab.label} data-testid={`report-tab-${tab.key}`} />
            ))}
          </Tabs>

          {activeTab === 'loan' && <LoanReportTab />}
          {activeTab === 'daily-collection' && <DailyCollectionTab />}
          {activeTab === 'overdue-emi' && <OverdueEmiTab />}
          {activeTab === 'agent-efficiency' && <AgentEfficiencyTab />}
          {activeTab === 'period-due' && <PeriodDueTab />}
        </>
      )}
    </Stack>
  );
}

