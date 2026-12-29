import { toApiError } from '../../../../shared/api/client';
import type { PostReceiptRequest, ReceiptResponse } from '../../receipts/receiptsApi';
import type { QueueOwner, QueuedReceiptItem } from './types';

export interface SyncQueueDeps {
  owner: QueueOwner;
  loadItems: (owner: QueueOwner) => Promise<QueuedReceiptItem[]>;
  saveItem: (item: QueuedReceiptItem) => Promise<void>;
  postReceipt: (loanId: number, payload: PostReceiptRequest) => Promise<ReceiptResponse>;
  onProgress?: () => void;
}

export interface SyncQueueResult {
  syncedCount: number;
  failedCount: number;
  stoppedByNetwork: boolean;
}

/**
 * Processes all PENDING queue items for `(userId, loanType)` sequentially in FIFO order.
 * Stops immediately on network / 5xx errors so transient outages do not burn retries;
 * marks 4xx business/validation errors as FAILED and continues to remaining items.
 */
export async function syncPendingReceipts(deps: SyncQueueDeps): Promise<SyncQueueResult> {
  const all = await deps.loadItems(deps.owner);
  const owned = all.filter(
    (item) => item.userId === deps.owner.userId && item.loanType === deps.owner.loanType,
  );

  // Recover any stale SYNCING items left behind if the app closed or unmounted mid-request.
  let recoveredStale = false;
  for (let i = 0; i < owned.length; i += 1) {
    if (owned[i].status === 'SYNCING') {
      const resetItem: QueuedReceiptItem = { ...owned[i], status: 'PENDING' };
      await deps.saveItem(resetItem);
      owned[i] = resetItem;
      recoveredStale = true;
    }
  }
  if (recoveredStale) {
    deps.onProgress?.();
  }

  const pending = owned
    .filter((item) => item.status === 'PENDING')
    .sort((a, b) => a.createdAt.localeCompare(b.createdAt));

  let syncedCount = 0;
  let failedCount = 0;
  let stoppedByNetwork = false;

  for (const item of pending) {
    const syncingItem: QueuedReceiptItem = {
      ...item,
      status: 'SYNCING',
    };
    await deps.saveItem(syncingItem);
    deps.onProgress?.();

    try {
      const receipt = await deps.postReceipt(item.loanId, item.payload);
      await deps.saveItem({
        ...syncingItem,
        status: 'SYNCED',
        lastError: null,
        syncedReceipt: receipt,
      });
      syncedCount += 1;
      deps.onProgress?.();
    } catch (err) {
      const apiErr = toApiError(err);
      if (apiErr.status === 401) {
        await deps.saveItem({
          ...syncingItem,
          status: 'PENDING',
        });
        stoppedByNetwork = true;
        deps.onProgress?.();
        break;
      }
      const isTransient = apiErr.status === 0 || apiErr.status >= 500;
      if (isTransient) {
        await deps.saveItem({
          ...syncingItem,
          status: 'PENDING',
          retryCount: item.retryCount + 1,
          lastError: { code: apiErr.code, detail: apiErr.detail },
        });
        stoppedByNetwork = true;
        deps.onProgress?.();
        break;
      }

      await deps.saveItem({
        ...syncingItem,
        status: 'FAILED',
        lastError: { code: apiErr.code, detail: apiErr.detail },
      });
      failedCount += 1;
      deps.onProgress?.();
    }
  }

  return { syncedCount, failedCount, stoppedByNetwork };
}
