import { useCallback, useContext, useEffect, useState } from 'react';
import { Alert, Button, Stack, Tab, Tabs, Typography } from '@mui/material';
import { useTranslation } from 'react-i18next';
import { useSelector } from 'react-redux';
import { Link as RouterLink, useSearchParams } from 'react-router';
import type { RootState } from '../../../app/store';
import { NotifyContext } from '../../../shared/feedback/feedbackContext';
import { useMyBranches } from '../../../shared/filters/useMyBranches';
import { useCan } from '../../core/auth/useCan';
import type { LookupValueDto } from '../../core/settings/api';
import { receiptsApi } from '../receipts/receiptsApi';
import { useOfflineQueue } from './offline/useOfflineQueue';
import { OfflineQueueBanner } from './OfflineQueueBanner';
import { OfflineQueueDrawer } from './OfflineQueueDrawer';
import { collectionApi, type CollectionSummaryDto, type DueLoanRow } from './collectionApi';
import { CollectionSummaryCards } from './CollectionSummaryCards';
import { CollectSheetDialog } from './CollectSheetDialog';
import { DuesTab } from './DuesTab';
import { HistoryTab } from './HistoryTab';
import { PenaltyDrawer } from './PenaltyDrawer';

type CollectionTabKey = 'dues' | 'history';

export function CollectionPage() {
  const { t } = useTranslation(['collection', 'shell']);
  const notify = useContext(NotifyContext);
  const [searchParams, setSearchParams] = useSearchParams();
  const canBranches = useCan('account.branches');
  const canRecord = useCan('collection.record');
  const canCentreSheet = useCan('collection.centre_sheet.view');
  const workspace = useSelector((state: RootState) => state.auth.workspace);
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
  const [queueDrawerOpen, setQueueDrawerOpen] = useState(false);
  const [cachedModes, setCachedModes] = useState<LookupValueDto[]>([]);

  const triggerRefresh = useCallback(() => {
    setRefreshTick((tick) => tick + 1);
  }, []);

  const offlineQueue = useOfflineQueue(triggerRefresh);
  const { loadModesCache, saveModesCache } = offlineQueue;

  useEffect(() => {
    if (!canRecord) return;
    void loadModesCache().then((modes) => {
      if (modes.length > 0) setCachedModes(modes);
    });
  }, [canRecord, loadModesCache]);

  useEffect(() => {
    if (!offlineQueue.isOnline || !canRecord) return;
    let active = true;
    receiptsApi
      .listPaymentModes()
      .then((modes) => {
        if (!active || modes.length === 0) return;
        setCachedModes(modes);
        void saveModesCache(modes);
      })
      .catch(() => {
        // Ignore network errors; cachedModes from IndexedDB will be used if available.
      });
    return () => {
      active = false;
    };
  }, [offlineQueue.isOnline, canRecord, saveModesCache]);

  const handleModesLoaded = useCallback(
    (modes: LookupValueDto[]) => {
      setCachedModes(modes);
      void saveModesCache(modes);
    },
    [saveModesCache],
  );

  useEffect(() => {
    if (!offlineQueue.isOnline) {
      setSummaryFailed(false);
      setSummaryLoading(false);
      return;
    }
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
  }, [scope, summaryBranchId, summaryHeldBy, singleBranchId, refreshTick, offlineQueue.isOnline]);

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

  return (
    <Stack spacing={2.5} data-testid="collection-page">
      <Stack direction={{ xs: 'column', sm: 'row' }} justifyContent="space-between" alignItems={{ sm: 'center' }} spacing={1}>
        <Typography variant="h5" fontWeight={700}>
          {t('collection:title')}
        </Typography>
        {workspace === 'GROUP' && canCentreSheet ? (
          <Button
            component={RouterLink}
            to="/app/collection/centre-sheet"
            variant="outlined"
            data-testid="open-centre-sheet-shortcut"
            sx={{ minHeight: 44 }}
          >
            {t('shell:menu.centre-collection')}
          </Button>
        ) : null}
      </Stack>

      {canRecord ? (
        <OfflineQueueBanner
          isOnline={offlineQueue.isOnline}
          storageAvailable={offlineQueue.storageAvailable}
          pendingCount={offlineQueue.pendingCount}
          failedCount={offlineQueue.failedCount}
          syncedCount={offlineQueue.syncedCount}
          pendingTotalAmount={offlineQueue.pendingTotalAmount}
          syncing={offlineQueue.syncing}
          hasAnyItems={offlineQueue.items.length > 0}
          onSyncNow={() => void offlineQueue.syncNow()}
          onOpenDrawer={() => setQueueDrawerOpen(true)}
        />
      ) : null}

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
          isOnline={offlineQueue.isOnline}
          queuedAmountByLoanId={offlineQueue.queuedAmountByLoanId}
          saveDuesCache={offlineQueue.saveDuesCache}
          loadDuesCache={offlineQueue.loadDuesCache}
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
        isOffline={!offlineQueue.isOnline}
        cachedModes={cachedModes}
        onModesLoaded={handleModesLoaded}
        onQueueOffline={
          canRecord && offlineQueue.storageAvailable
            ? async (row, payload) => {
                await offlineQueue.enqueue({
                  loanId: row.loanId,
                  loanNumber: row.loanNumber,
                  borrowerName: row.borrowerName,
                  branchId: row.branchId,
                  payload,
                });
                notify?.success(t('collection:offline.queuedToast', { loanNumber: row.loanNumber }));
              }
            : undefined
        }
        onClose={() => setCollectRow(null)}
        onSuccess={triggerRefresh}
      />

      <PenaltyDrawer
        row={penaltyRow}
        onClose={() => setPenaltyRow(null)}
        onChanged={triggerRefresh}
      />

      <OfflineQueueDrawer
        open={queueDrawerOpen}
        isOnline={offlineQueue.isOnline}
        syncing={offlineQueue.syncing}
        items={offlineQueue.items}
        onClose={() => setQueueDrawerOpen(false)}
        onSyncNow={() => void offlineQueue.syncNow()}
        onRetry={(item) => void offlineQueue.retryItem(item)}
        onDiscard={(id) => void offlineQueue.discardItem(id)}
        onClearSynced={() => void offlineQueue.clearSynced()}
      />
    </Stack>
  );
}

