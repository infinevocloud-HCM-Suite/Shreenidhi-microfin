import { useState } from 'react';
import { Box, Paper, Stack, Tab, Tabs, Typography } from '@mui/material';
import { useTranslation } from 'react-i18next';
import { useCan } from '../auth/useCan';
import { AppSettingsTab } from './AppSettingsTab';
import { FinancialYearsTab } from './FinancialYearsTab';
import { HistoryTab } from './HistoryTab';
import { HolidaysTab } from './HolidaysTab';
import { LookupsTab } from './LookupsTab';
import { ProductsTab } from './ProductsTab';

type TabKey = 'products' | 'global' | 'holidays' | 'financialYears' | 'lists' | 'history';

export function LoanSettingsPage() {
  const { t } = useTranslation(['settings']);
  const canHistory = useCan('settings.history.view');
  const [tab, setTab] = useState<TabKey>('products');

  const activeTab: TabKey = tab === 'history' && !canHistory ? 'products' : tab;

  return (
    <Stack spacing={2}>
      <Typography variant="h5" fontWeight={600}>
        {t('settings:title')}
      </Typography>

      <Paper variant="outlined">
        <Tabs
          value={activeTab}
          onChange={(_, v: TabKey) => setTab(v)}
          variant="scrollable"
          scrollButtons="auto"
        >
          <Tab value="products" label={t('settings:tabs.products')} />
          <Tab value="global" label={t('settings:tabs.global')} />
          <Tab value="holidays" label={t('settings:tabs.holidays')} />
          <Tab value="financialYears" label={t('settings:tabs.financialYears')} />
          <Tab value="lists" label={t('settings:tabs.lists')} />
          {canHistory && <Tab value="history" label={t('settings:tabs.history')} />}
        </Tabs>

        <Box p={2}>
          {activeTab === 'products' && <ProductsTab />}
          {activeTab === 'global' && <AppSettingsTab />}
          {activeTab === 'holidays' && <HolidaysTab />}
          {activeTab === 'financialYears' && <FinancialYearsTab />}
          {activeTab === 'lists' && <LookupsTab />}
          {activeTab === 'history' && canHistory && <HistoryTab />}
        </Box>
      </Paper>
    </Stack>
  );
}
