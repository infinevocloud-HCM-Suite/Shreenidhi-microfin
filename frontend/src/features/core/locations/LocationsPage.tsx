import { useCallback, useEffect, useState } from 'react';
import { Box, Paper, Stack, Tab, Tabs, Typography } from '@mui/material';
import { useTranslation } from 'react-i18next';
import { useSearchParams } from 'react-router';
import type { LocationOptions } from '../../../shared/api/types';
import { BranchesTab } from './BranchesTab';
import { locationsApi } from './locationsApi';
import { RegionsTab } from './RegionsTab';
import { StatesTab } from './StatesTab';

type LocationTab = 'states' | 'regions' | 'branches';

function parseTab(raw: string | null): LocationTab {
  if (raw === 'states' || raw === 'regions' || raw === 'branches') {
    return raw;
  }
  return 'branches';
}

export function LocationsPage() {
  const { t } = useTranslation(['locations']);
  const [searchParams, setSearchParams] = useSearchParams();
  const rawTab = searchParams.get('tab');
  const activeTab = parseTab(rawTab);

  // Keep the selected tab in the URL, including the default (spec §6: ?tab=states|regions|branches).
  useEffect(() => {
    if (rawTab !== activeTab) {
      setSearchParams(
        (prev) => {
          const next = new URLSearchParams(prev);
          next.set('tab', activeTab);
          return next;
        },
        { replace: true },
      );
    }
  }, [rawTab, activeTab, setSearchParams]);

  const [options, setOptions] = useState<LocationOptions>({
    states: [],
    regions: [],
    branches: [],
  });

  const loadOptions = useCallback(async () => {
    try {
      const data = await locationsApi.getOptions();
      setOptions(data);
    } catch {
      // Options load best-effort for dropdown pickers
    }
  }, []);

  useEffect(() => {
    void loadOptions();
  }, [loadOptions]);

  function handleTabChange(_: unknown, next: LocationTab) {
    setSearchParams({ tab: next }, { replace: true });
  }

  return (
    <Stack spacing={2}>
      <Stack>
        <Typography variant="h5" fontWeight={600}>
          {t('locations:title')}
        </Typography>
        <Typography variant="body2" color="text.secondary">
          {t('locations:subtitle')}
        </Typography>
      </Stack>

      <Paper variant="outlined">
        <Tabs
          value={activeTab}
          onChange={handleTabChange}
          variant="scrollable"
          scrollButtons="auto"
        >
          <Tab value="states" label={t('locations:tabs.states')} />
          <Tab value="regions" label={t('locations:tabs.regions')} />
          <Tab value="branches" label={t('locations:tabs.branches')} />
        </Tabs>

        <Box p={2}>
          {activeTab === 'states' && <StatesTab onOptionsChanged={() => void loadOptions()} />}
          {activeTab === 'regions' && (
            <RegionsTab
              stateOptions={options.states}
              onOptionsChanged={() => void loadOptions()}
            />
          )}
          {activeTab === 'branches' && (
            <BranchesTab
              stateOptions={options.states}
              regionOptions={options.regions}
              onOptionsChanged={() => void loadOptions()}
            />
          )}
        </Box>
      </Paper>
    </Stack>
  );
}
