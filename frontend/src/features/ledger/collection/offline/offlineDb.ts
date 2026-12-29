import {
  toOwnerKey,
  type DuesSnapshot,
  type ModesSnapshot,
  type QueueOwner,
  type QueuedReceiptItem,
} from './types';

const DB_NAME = 'sn_offline_collection_v1';
const DB_VERSION = 1;
const STORE_QUEUE = 'receiptQueue';
const STORE_DUES = 'duesCache';
const STORE_MODES = 'modesCache';

export function isIndexedDbAvailable(): boolean {
  return typeof indexedDB !== 'undefined';
}

function openDb(): Promise<IDBDatabase> {
  return new Promise((resolve, reject) => {
    if (!isIndexedDbAvailable()) {
      reject(new Error('IndexedDB is not available'));
      return;
    }
    const req = indexedDB.open(DB_NAME, DB_VERSION);
    req.onupgradeneeded = () => {
      const db = req.result;
      if (!db.objectStoreNames.contains(STORE_QUEUE)) {
        const store = db.createObjectStore(STORE_QUEUE, { keyPath: 'id' });
        store.createIndex('by_owner', ['userId', 'loanType'], { unique: false });
      }
      if (!db.objectStoreNames.contains(STORE_DUES)) {
        db.createObjectStore(STORE_DUES, { keyPath: 'ownerKey' });
      }
      if (!db.objectStoreNames.contains(STORE_MODES)) {
        db.createObjectStore(STORE_MODES, { keyPath: 'ownerKey' });
      }
    };
    req.onsuccess = () => resolve(req.result);
    req.onerror = () => reject(req.error ?? new Error('Failed to open IndexedDB'));
  });
}

function withStore<T>(
  storeName: string,
  mode: IDBTransactionMode,
  run: (store: IDBObjectStore) => IDBRequest<T>,
): Promise<T> {
  return openDb().then(
    (db) =>
      new Promise<T>((resolve, reject) => {
        const tx = db.transaction(storeName, mode);
        const store = tx.objectStore(storeName);
        const req = run(store);
        req.onsuccess = () => resolve(req.result);
        req.onerror = () => reject(req.error ?? new Error('IndexedDB request failed'));
        tx.oncomplete = () => db.close();
        tx.onerror = () => db.close();
        tx.onabort = () => db.close();
      }),
  );
}

export async function putQueueItem(item: QueuedReceiptItem): Promise<void> {
  await withStore(STORE_QUEUE, 'readwrite', (store) => store.put(item));
}

export async function listQueueItems(owner: QueueOwner): Promise<QueuedReceiptItem[]> {
  return openDb().then(
    (db) =>
      new Promise<QueuedReceiptItem[]>((resolve, reject) => {
        const tx = db.transaction(STORE_QUEUE, 'readonly');
        const store = tx.objectStore(STORE_QUEUE);
        const index = store.index('by_owner');
        const req = index.getAll([owner.userId, owner.loanType]);
        req.onsuccess = () => {
          const items = (req.result as QueuedReceiptItem[]) ?? [];
          items.sort((a, b) => a.createdAt.localeCompare(b.createdAt));
          resolve(items);
        };
        req.onerror = () => reject(req.error ?? new Error('Failed to list queue items'));
        tx.oncomplete = () => db.close();
        tx.onerror = () => db.close();
      }),
  );
}

export async function deleteQueueItem(id: string): Promise<void> {
  await withStore(STORE_QUEUE, 'readwrite', (store) => store.delete(id));
}

export async function clearSyncedItems(owner: QueueOwner): Promise<void> {
  const items = await listQueueItems(owner);
  const syncedIds = items.filter((item) => item.status === 'SYNCED').map((item) => item.id);
  if (syncedIds.length === 0) return;
  await openDb().then(
    (db) =>
      new Promise<void>((resolve, reject) => {
        const tx = db.transaction(STORE_QUEUE, 'readwrite');
        const store = tx.objectStore(STORE_QUEUE);
        for (const id of syncedIds) {
          store.delete(id);
        }
        tx.oncomplete = () => {
          db.close();
          resolve();
        };
        tx.onerror = () => {
          db.close();
          reject(tx.error ?? new Error('Failed to clear synced items'));
        };
      }),
  );
}

export async function saveDuesSnapshot(owner: QueueOwner, snapshot: Omit<DuesSnapshot, 'ownerKey'>): Promise<void> {
  await withStore(STORE_DUES, 'readwrite', (store) =>
    store.put({ ownerKey: toOwnerKey(owner), ...snapshot }),
  );
}

export async function loadDuesSnapshot(owner: QueueOwner): Promise<DuesSnapshot | null> {
  const res = await withStore<DuesSnapshot | undefined>(STORE_DUES, 'readonly', (store) =>
    store.get(toOwnerKey(owner)),
  );
  return res ?? null;
}

export async function saveModesSnapshot(owner: QueueOwner, snapshot: Omit<ModesSnapshot, 'ownerKey'>): Promise<void> {
  await withStore(STORE_MODES, 'readwrite', (store) =>
    store.put({ ownerKey: toOwnerKey(owner), ...snapshot }),
  );
}

export async function loadModesSnapshot(owner: QueueOwner): Promise<ModesSnapshot | null> {
  const res = await withStore<ModesSnapshot | undefined>(STORE_MODES, 'readonly', (store) =>
    store.get(toOwnerKey(owner)),
  );
  return res ?? null;
}
