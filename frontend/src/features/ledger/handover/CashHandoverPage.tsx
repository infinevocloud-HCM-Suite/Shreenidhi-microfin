import { useState } from 'react';
import { Card, CardContent, Stack, Tab, Tabs, Typography } from '@mui/material';
import { useTranslation } from 'react-i18next';
import { useMyBranches } from '../../../shared/filters/useMyBranches';
import { Can } from '../../core/auth/Can';
import { HandoverHistoryTable } from './HandoverHistoryTable';
import { MyCashCard } from './MyCashCard';
import { ShortfallTable } from './ShortfallTable';
import { TodayAgentsTable } from './TodayAgentsTable';

type TabKey = 'today' | 'shortfalls' | 'history';

export function CashHandoverPage() {
  const { t } = useTranslation(['handover']);
  const { scope, loading: scopeLoading } = useMyBranches('cash.handover.view', true);
  const [tab, setTab] = useState<TabKey>('today');

  const isOwnOnly = scope === 'OWN';
  const showBranchTabs = !scopeLoading && scope !== null && !isOwnOnly;

  return (
    <Stack spacing={2.5}>
      <Stack>
        <Typography variant="h5" fontWeight={600}>
          {t('handover:title')}
        </Typography>
        <Typography variant="body2" color="text.secondary">
          {t('handover:subtitle')}
        </Typography>
      </Stack>

      <Can action="cash.handover.submit">
        <MyCashCard />
      </Can>

      {showBranchTabs ? (
        <Card variant="outlined">
          <Tabs
            value={tab}
            onChange={(_e, next: TabKey) => setTab(next)}
            sx={{ borderBottom: 1, borderColor: 'divider', px: 2 }}
          >
            <Tab value="today" label={t('handover:tabs.today')} data-testid="tab-today" />
            <Tab
              value="shortfalls"
              label={t('handover:tabs.shortfalls')}
              data-testid="tab-shortfalls"
            />
            <Tab value="history" label={t('handover:tabs.history')} data-testid="tab-history" />
          </Tabs>
          <CardContent>
            {tab === 'today' && <TodayAgentsTable />}
            {tab === 'shortfalls' && <ShortfallTable />}
            {tab === 'history' && <HandoverHistoryTable ownOnly={false} />}
          </CardContent>
        </Card>
      ) : (
        <Card variant="outlined">
          <CardContent>
            <Stack spacing={1.5}>
              <Typography variant="h6" fontWeight={600}>
                {t('handover:history.title')}
              </Typography>
              <HandoverHistoryTable ownOnly={true} />
            </Stack>
          </CardContent>
        </Card>
      )}
    </Stack>
  );
}
