import { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import { useSelector } from 'react-redux';
import type { RootState } from '../../../../app/store';
import type { LookupValueDto } from '../../../core/settings/api';
import { receiptsApi, type PostReceiptRequest } from '../../receipts/receiptsApi';
import type { DueLoanRow } from '../collectionApi';
import {
  clearSyncedItems,
  deleteQueueItem,
  isIndexedDbAvailable,
  listQueueItems,
  loadDuesSnapshot,
  loadModesSnapshot,
  putQueueItem,
  saveDuesSnapshot,
  saveModesSnapshot,
} from './offlineDb';
import { syncPendingReceipts, type SyncQueueResult } from './syncQueue';
import type { DuesSnapshot, QueueOwner, QueuedReceiptItem } from './types';

export interface EnqueueReceiptInput {
  loanId: number;
  loanNumber: string;
  borrowerName: string | null;
  branchId: number;
  payload: PostReceiptRequest;
}

export interface OfflineQueueState {
  isOnline: boolean;
  storageAvailable: boolean;
  items: QueuedReceiptItem[];
  pendingCount: number;
  failedCount: number;
  syncedCount: number;
  pendingTotalAmount: number;
  syncing: boolean;
  queuedAmountByLoanId: Map<number, number>;
  enqueue: (input: EnqueueReceiptInput) => Promise<QueuedReceiptItem>;
  syncNow: () => Promise<SyncQueueResult | null>;
  retryItem: (item: QueuedReceiptItem) => Promise<void>;
  discardItem: (id: string) => Promise<void>;
  clearSynced: () => Promise<void>;
  saveDuesCache: (rows: DueLoanRow[]) => Promise<void>;
  loadDuesCache: () => Promise<DuesSnapshot | null>;
  saveModesCache: (modes: LookupValueDto[]) => Promise<void>;
  loadModesCache: () => Promise<LookupValueDto[]>;
}

export function useOfflineQueue(onSyncedAny?: () => void): OfflineQueueState {
  const userId = useSelector((state: RootState) => state.auth.user?.id ?? null);
  const loanType = useSelector((state: RootState) => state.auth.workspace);
  const [storageAvailable, setStorageAvailable] = useState<boolean>(() => isIndexedDbAvailable());

  const owner = useMemo<QueueOwner | null>(
    () => (userId !== null && loanType !== null ? { userId, loanType } : null),
    [userId, loanType],
  );

  const [isOnline, setIsOnline] = useState<boolean>(() =>
    typeof navigator !== 'undefined' ? navigator.onLine : true,
  );
  const [items, setItems] = useState<QueuedReceiptItem[]>([]);
  const [syncing, setSyncing] = useState(false);

  const syncingRef = useRef(false);
  // Set when an item is enqueued or retried while a pass is running, so the pass runs once more.
  const enqueuedDuringSyncRef = useRef(false);
  const onSyncedAnyRef = useRef(onSyncedAny);
  onSyncedAnyRef.current = onSyncedAny;

  const refreshItems = useCallback(async () => {
    if (!owner || !storageAvailable) {
      setItems([]);
      return;
    }
    try {
      const list = await listQueueItems(owner);
      setItems(list);
    } catch {
      setStorageAvailable(false);
      setItems([]);
    }
  }, [owner, storageAvailable]);

  useEffect(() => {
    const handleOnline = () => setIsOnline(true);
    const handleOffline = () => setIsOnline(false);
    window.addEventListener('online', handleOnline);
    window.addEventListener('offline', handleOffline);
    return () => {
      window.removeEventListener('online', handleOnline);
      window.removeEventListener('offline', handleOffline);
    };
  }, []);

  useEffect(() => {
    void refreshItems();
  }, [refreshItems]);

  const syncNow = useCallback(async (): Promise<SyncQueueResult | null> => {
    if (!owner || !storageAvailable || syncingRef.current) return null;
    if (typeof navigator !== 'undefined' && !navigator.onLine) return null;

    syncingRef.current = true;
    setSyncing(true);
    try {
      let result: SyncQueueResult;
      do {
        enqueuedDuringSyncRef.current = false;
        result = await syncPendingReceipts({
          owner,
          loadItems: listQueueItems,
          saveItem: putQueueItem,
          postReceipt: receiptsApi.postReceipt,
          onProgress: () => {
            void refreshItems();
          },
        });
      } while (enqueuedDuringSyncRef.current && !result.stoppedByNetwork);
      await refreshItems();
      if (result.syncedCount > 0) {
        onSyncedAnyRef.current?.();
      }
      return result;
    } finally {
      syncingRef.current = false;
      setSyncing(false);
    }
  }, [owner, storageAvailable, refreshItems]);

  // SYNCING counts as pending so items left mid-request by an app kill are recovered on reload.
  const hasPending = items.some((i) => i.status === 'PENDING' || i.status === 'SYNCING');
  useEffect(() => {
    if (isOnline && hasPending && !syncingRef.current) {
      void syncNow();
    }
  }, [isOnline, hasPending, syncNow]);

  const enqueue = useCallback(
    async (input: EnqueueReceiptInput): Promise<QueuedReceiptItem> => {
      if (!owner || !storageAvailable) {
        throw new Error('Offline queue is unavailable');
      }
      const item: QueuedReceiptItem = {
        id: input.payload.requestId,
        userId: owner.userId,
        loanType: owner.loanType,
        loanId: input.loanId,
        loanNumber: input.loanNumber,
        borrowerName: input.borrowerName,
        branchId: input.branchId,
        payload: input.payload,
        status: 'PENDING',
        createdAt: new Date().toISOString(),
        retryCount: 0,
        lastError: null,
        syncedReceipt: null,
      };
      await putQueueItem(item);
      if (syncingRef.current) enqueuedDuringSyncRef.current = true;
      await refreshItems();
      return item;
    },
    [owner, storageAvailable, refreshItems],
  );

  const retryItem = useCallback(
    async (item: QueuedReceiptItem) => {
      if (!owner || !storageAvailable) return;
      await putQueueItem({
        ...item,
        status: 'PENDING',
        lastError: null,
      });
      if (syncingRef.current) enqueuedDuringSyncRef.current = true;
      await refreshItems();
      if (typeof navigator === 'undefined' || navigator.onLine) {
        await syncNow();
      }
    },
    [owner, storageAvailable, refreshItems, syncNow],
  );

  const discardItem = useCallback(
    async (id: string) => {
      if (!storageAvailable) return;
      await deleteQueueItem(id);
      await refreshItems();
    },
    [storageAvailable, refreshItems],
  );

  const clearSynced = useCallback(async () => {
    if (!owner || !storageAvailable) return;
    await clearSyncedItems(owner);
    await refreshItems();
  }, [owner, storageAvailable, refreshItems]);

  const saveDuesCache = useCallback(
    async (rows: DueLoanRow[]) => {
      if (!owner || !storageAvailable) return;
      try {
        await saveDuesSnapshot(owner, { rows, cachedAt: new Date().toISOString() });
      } catch {
        // Ignore storage quota errors when caching dues snapshot.
      }
    },
    [owner, storageAvailable],
  );

  const loadDuesCache = useCallback(async (): Promise<DuesSnapshot | null> => {
    if (!owner || !storageAvailable) return null;
    try {
      return await loadDuesSnapshot(owner);
    } catch {
      return null;
    }
  }, [owner, storageAvailable]);

  const saveModesCache = useCallback(
    async (modes: LookupValueDto[]) => {
      if (!owner || !storageAvailable) return;
      try {
        await saveModesSnapshot(owner, { modes, cachedAt: new Date().toISOString() });
      } catch {
        // Ignore storage quota errors when caching modes.
      }
    },
    [owner, storageAvailable],
  );

  const loadModesCache = useCallback(async (): Promise<LookupValueDto[]> => {
    if (!owner || !storageAvailable) return [];
    try {
      const snap = await loadModesSnapshot(owner);
      return snap?.modes ?? [];
    } catch {
      return [];
    }
  }, [owner, storageAvailable]);

  const pendingItems = useMemo(
    () => items.filter((i) => i.status === 'PENDING' || i.status === 'SYNCING'),
    [items],
  );
  const failedCount = useMemo(() => items.filter((i) => i.status === 'FAILED').length, [items]);
  const syncedCount = useMemo(() => items.filter((i) => i.status === 'SYNCED').length, [items]);
  // Spec rule 5: banner amount covers PENDING (incl. SYNCING) + FAILED items.
  const unsyncedItems = useMemo(
    () => items.filter((i) => i.status !== 'SYNCED'),
    [items],
  );
  const pendingTotalAmount = useMemo(
    () =>
      unsyncedItems.reduce(
        (sumPaise, i) => sumPaise + Math.round((Number(i.payload.amount) || 0) * 100),
        0,
      ) / 100,
    [unsyncedItems],
  );

  const queuedAmountByLoanId = useMemo(() => {
    const paiseMap = new Map<number, number>();
    for (const item of items) {
      if (item.status === 'PENDING' || item.status === 'SYNCING' || item.status === 'FAILED') {
        const prev = paiseMap.get(item.loanId) ?? 0;
        paiseMap.set(item.loanId, prev + Math.round((Number(item.payload.amount) || 0) * 100));
      }
    }
    const map = new Map<number, number>();
    for (const [loanId, paise] of paiseMap) {
      map.set(loanId, paise / 100);
    }
    return map;
  }, [items]);

  return {
    isOnline,
    storageAvailable,
    items,
    pendingCount: pendingItems.length,
    failedCount,
    syncedCount,
    pendingTotalAmount,
    syncing,
    queuedAmountByLoanId,
    enqueue,
    syncNow,
    retryItem,
    discardItem,
    clearSynced,
    saveDuesCache,
    loadDuesCache,
    saveModesCache,
    loadModesCache,
  };
}
