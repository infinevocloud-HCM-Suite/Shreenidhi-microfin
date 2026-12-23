import { useCallback, useEffect, useState } from 'react';
import { Alert, Button, Stack, Tab, Tabs, Typography } from '@mui/material';
import { useTranslation } from 'react-i18next';
import { useSearchParams } from 'react-router';
import { useMyBranches } from '../../../shared/filters/useMyBranches';
import { useCan } from '../../core/auth/useCan';
import { collectionApi, type CollectionSummaryDto, type DueLoanRow } from './collectionApi';
import { CollectionSummaryCards } from './CollectionSummaryCards';
import { CollectSheetDialog } from './CollectSheetDialog';
import { DuesTab } from './DuesTab';
import { HistoryTab } from './HistoryTab';
import { PenaltyDrawer } from './PenaltyDrawer';

type CollectionTabKey = 'dues' | 'history';

export function CollectionPage() {
  const { t } = useTranslation(['collection']);
  const [searchParams, setSearchParams] = useSearchParams();
  const canBranches = useCan('account.branches');
  const { branches, scope } = useMyBranches('collection.view', canBranches);

  const singleBranchId =
    scope !== 'OWN' && branches.length === 1 ? String(branches[0].id) : null;

  const rawTab = searchParams.get('tab');
  const activeTab: CollectionTabKey = rawTab === 'history' ? 'history' : 'dues';

  const [summaryBranchId, setSummaryBranchId] = useState<string | null>(
    searchParams.get('branchId') || singleBranchId,
  );
  const [summaryHeldBy, setSummaryHeldBy] = useState<string | null>(
    searchParams.get('heldBy'),
  );
  const [summary, setSummary] = useState<CollectionSummaryDto | null>(null);
  const [summaryLoading, setSummaryLoading] = useState(false);
  const [summaryFailed, setSummaryFailed] = useState(false);
  const [refreshTick, setRefreshTick] = useState(0);

  const [collectRow, setCollectRow] = useState<DueLoanRow | null>(null);
  const [penaltyRow, setPenaltyRow] = useState<DueLoanRow | null>(null);

  useEffect(() => {
    let active = true;
    setSummaryLoading(true);
    collectionApi
      .summary({
        branchId: scope === 'OWN' ? null : (summaryBranchId ?? singleBranchId),
        heldBy: scope === 'OWN' ? null : summaryHeldBy,
      })
      .then((res) => {
        if (!active) return;
        setSummary(res);
        setSummaryFailed(false);
        setSummaryLoading(false);
      })
      .catch(() => {
        if (!active) return;
        // Never leave figures from an earlier filter on screen as if they were current.
        setSummary(null);
        setSummaryFailed(true);
        setSummaryLoading(false);
      });
    return () => {
      active = false;
    };
  }, [scope, summaryBranchId, summaryHeldBy, singleBranchId, refreshTick]);

  const handleScopeParamsChange = useCallback(
    (branchId: string | null, heldBy: string | null) => {
      setSummaryBranchId(branchId);
      setSummaryHeldBy(heldBy);
    },
    [],
  );

  const handleTabChange = (_: React.SyntheticEvent, nextTab: CollectionTabKey) => {
    const next = new URLSearchParams();
    if (nextTab === 'history') {
      next.set('tab', 'history');
    }
    setSearchParams(next, { replace: true });
  };

  const triggerRefresh = useCallback(() => {
    setRefreshTick((tick) => tick + 1);
  }, []);

  return (
    <Stack spacing={2.5} data-testid="collection-page">
      <Typography variant="h5" fontWeight={700}>
        {t('collection:title')}
      </Typography>

      <CollectionSummaryCards summary={summary} loading={summaryLoading} />
      {summaryFailed ? (
        <Alert
          severity="error"
          data-testid="collection-summary-error"
          action={
            <Button color="inherit" size="small" onClick={triggerRefresh} sx={{ minHeight: 44 }}>
              {t('collection:summary.retry')}
            </Button>
          }
        >
          {t('collection:summary.loadFailed')}
        </Alert>
      ) : null}

      <Tabs
        value={activeTab}
        onChange={handleTabChange}
        aria-label={t('collection:title')}
        sx={{ borderBottom: 1, borderColor: 'divider' }}
      >
        <Tab value="dues" label={t('collection:tabs.dues')} />
        <Tab value="history" label={t('collection:tabs.history')} />
      </Tabs>

      {activeTab === 'dues' ? (
        <DuesTab
          scope={scope}
          branchesCount={branches.length}
          singleBranchId={singleBranchId}
          canBranches={canBranches}
          refreshTick={refreshTick}
          onCollect={setCollectRow}
          onPenalties={setPenaltyRow}
          onScopeParamsChange={handleScopeParamsChange}
        />
      ) : (
        <HistoryTab
          scope={scope}
          branchesCount={branches.length}
          singleBranchId={singleBranchId}
          canBranches={canBranches}
          refreshTick={refreshTick}
        />
      )}

      <CollectSheetDialog
        row={collectRow}
        isOwnScope={scope === 'OWN'}
        onClose={() => setCollectRow(null)}
        onSuccess={triggerRefresh}
      />

      <PenaltyDrawer
        row={penaltyRow}
        onClose={() => setPenaltyRow(null)}
        onChanged={triggerRefresh}
      />
    </Stack>
  );
}

