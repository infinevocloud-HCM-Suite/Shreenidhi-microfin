import { describe, expect, it, vi } from 'vitest';
import type { ReceiptResponse } from '../../receipts/receiptsApi';
import { syncPendingReceipts } from './syncQueue';
import type { QueueOwner, QueuedReceiptItem } from './types';

function makeItem(overrides: Partial<QueuedReceiptItem> = {}): QueuedReceiptItem {
  const id = overrides.id ?? 'req-11111111';
  return {
    id,
    userId: 1,
    loanType: 'BUSINESS',
    loanId: 101,
    loanNumber: 'BL-2026-101',
    borrowerName: 'Asha Devi',
    branchId: 1,
    payload: {
      requestId: id,
      amount: '500',
      mode: 'CASH',
      reference: null,
      emiOnly: false,
      receiptDate: null,
      reason: null,
      collectedBy: null,
    },
    status: 'PENDING',
    createdAt: '2026-12-28T10:00:00.000Z',
    retryCount: 0,
    lastError: null,
    syncedReceipt: null,
    ...overrides,
  };
}

function makeReceipt(receiptNumber: string): ReceiptResponse {
  return {
    id: 900,
    receiptNumber,
    loanId: 101,
    loanNumber: 'BL-2026-101',
    borrowerName: 'Asha Devi',
    branchName: 'Bengaluru Main',
    receiptDate: '2026-12-28',
    recordedAt: '2026-12-28T10:05:00',
    amount: 500,
    mode: 'CASH',
    modeLabel: 'Cash',
    reference: null,
    emiOnly: false,
    status: 'POSTED',
    collectedBy: 1,
    collectedByName: 'Arjun Agent',
    recordedBy: 1,
    recordedByName: 'Arjun Agent',
    penaltyApplied: 0,
    feeApplied: 0,
    interestApplied: 100,
    principalApplied: 400,
    allocations: [],
    outstandingAfter: 1000,
    instalmentDueAfter: 500,
    chargesDueAfter: 0,
    journalEntryId: 50,
    replayed: false,
  };
}

describe('syncPendingReceipts', () => {
  it('FE-U1: scopes by (userId, loanType) and posts PENDING items in FIFO order', async () => {
    const owner: QueueOwner = { userId: 1, loanType: 'BUSINESS' };
    const store = new Map<string, QueuedReceiptItem>([
      ['req-b', makeItem({ id: 'req-b', createdAt: '2026-12-28T10:02:00.000Z' })],
      ['req-a', makeItem({ id: 'req-a', createdAt: '2026-12-28T10:01:00.000Z' })],
      ['req-other-user', makeItem({ id: 'req-other-user', userId: 2, createdAt: '2026-12-28T09:00:00.000Z' })],
    ]);

    const postedOrder: string[] = [];
    const postReceipt = vi.fn(async (_loanId: number, payload: { requestId: string }) => {
      postedOrder.push(payload.requestId);
      return makeReceipt(`RCP-${payload.requestId}`);
    });

    const result = await syncPendingReceipts({
      owner,
      loadItems: async (o) => [...store.values()].filter((i) => i.userId === o.userId && i.loanType === o.loanType),
      saveItem: async (item) => {
        store.set(item.id, item);
      },
      postReceipt,
    });

    expect(result).toEqual({ syncedCount: 2, failedCount: 0, stoppedByNetwork: false });
    expect(postedOrder).toEqual(['req-a', 'req-b']);
    expect(store.get('req-a')?.status).toBe('SYNCED');
    expect(store.get('req-b')?.status).toBe('SYNCED');
    expect(store.get('req-other-user')?.status).toBe('PENDING');
  });

  it('FE-U2: marks 409 CASH_LIMIT_EXCEEDED as FAILED and continues to next item', async () => {
    const owner: QueueOwner = { userId: 1, loanType: 'BUSINESS' };
    const store = new Map<string, QueuedReceiptItem>([
      ['req-1', makeItem({ id: 'req-1', createdAt: '2026-12-28T10:01:00.000Z' })],
      ['req-2', makeItem({ id: 'req-2', createdAt: '2026-12-28T10:02:00.000Z' })],
    ]);

    const postReceipt = vi.fn(async (_loanId: number, payload: { requestId: string }) => {
      if (payload.requestId === 'req-1') {
        throw {
          status: 409,
          code: 'CASH_LIMIT_EXCEEDED',
          title: 'Cash limit exceeded',
          detail: 'Cash in hand limit reached',
        };
      }
      return makeReceipt('RCP-2');
    });

    const result = await syncPendingReceipts({
      owner,
      loadItems: async () => [...store.values()],
      saveItem: async (item) => {
        store.set(item.id, item);
      },
      postReceipt,
    });

    expect(result).toEqual({ syncedCount: 1, failedCount: 1, stoppedByNetwork: false });
    expect(store.get('req-1')?.status).toBe('FAILED');
    expect(store.get('req-1')?.lastError?.code).toBe('CASH_LIMIT_EXCEEDED');
    expect(store.get('req-2')?.status).toBe('SYNCED');
  });

  it('FE-U3: keeps PENDING with incremented retryCount on network error and stops pass', async () => {
    const owner: QueueOwner = { userId: 1, loanType: 'BUSINESS' };
    const store = new Map<string, QueuedReceiptItem>([
      ['req-1', makeItem({ id: 'req-1', createdAt: '2026-12-28T10:01:00.000Z' })],
      ['req-2', makeItem({ id: 'req-2', createdAt: '2026-12-28T10:02:00.000Z' })],
    ]);

    const postReceipt = vi.fn(async () => {
      throw {
        status: 0,
        code: 'NETWORK_ERROR',
        title: 'Network error',
        detail: 'Network request failed',
      };
    });

    const result = await syncPendingReceipts({
      owner,
      loadItems: async () => [...store.values()],
      saveItem: async (item) => {
        store.set(item.id, item);
      },
      postReceipt,
    });

    expect(result).toEqual({ syncedCount: 0, failedCount: 0, stoppedByNetwork: true });
    expect(postReceipt).toHaveBeenCalledTimes(1);
    expect(store.get('req-1')?.status).toBe('PENDING');
    expect(store.get('req-1')?.retryCount).toBe(1);
    expect(store.get('req-2')?.status).toBe('PENDING');
    expect(store.get('req-2')?.retryCount).toBe(0);
  });

  it('FE-U4: keeps PENDING without burning retries on 401 UNAUTHORIZED and stops pass', async () => {
    const owner: QueueOwner = { userId: 1, loanType: 'BUSINESS' };
    const store = new Map<string, QueuedReceiptItem>([
      ['req-1', makeItem({ id: 'req-1', createdAt: '2026-12-28T10:01:00.000Z' })],
      ['req-2', makeItem({ id: 'req-2', createdAt: '2026-12-28T10:02:00.000Z' })],
    ]);

    const postReceipt = vi.fn(async () => {
      throw {
        status: 401,
        code: 'UNAUTHORIZED',
        title: 'Unauthorized',
        detail: 'Session expired',
      };
    });

    const result = await syncPendingReceipts({
      owner,
      loadItems: async () => [...store.values()],
      saveItem: async (item) => {
        store.set(item.id, item);
      },
      postReceipt,
    });

    expect(result).toEqual({ syncedCount: 0, failedCount: 0, stoppedByNetwork: true });
    expect(postReceipt).toHaveBeenCalledTimes(1);
    expect(store.get('req-1')?.status).toBe('PENDING');
    expect(store.get('req-1')?.retryCount).toBe(0);
    expect(store.get('req-2')?.status).toBe('PENDING');
  });

  it('FE-U5: resets stale SYNCING items to PENDING at start of pass and replays with same requestId', async () => {
    const owner: QueueOwner = { userId: 1, loanType: 'BUSINESS' };
    const store = new Map<string, QueuedReceiptItem>([
      ['req-stale', makeItem({ id: 'req-stale', status: 'SYNCING', createdAt: '2026-12-28T10:00:00.000Z' })],
      ['req-next', makeItem({ id: 'req-next', status: 'PENDING', createdAt: '2026-12-28T10:01:00.000Z' })],
    ]);

    const postedOrder: string[] = [];
    const postReceipt = vi.fn(async (_loanId: number, payload: { requestId: string }) => {
      postedOrder.push(payload.requestId);
      return makeReceipt(`RCP-${payload.requestId}`);
    });

    const result = await syncPendingReceipts({
      owner,
      loadItems: async () => [...store.values()],
      saveItem: async (item) => {
        store.set(item.id, item);
      },
      postReceipt,
    });

    expect(result).toEqual({ syncedCount: 2, failedCount: 0, stoppedByNetwork: false });
    expect(postedOrder).toEqual(['req-stale', 'req-next']);
    expect(store.get('req-stale')?.status).toBe('SYNCED');
    expect(store.get('req-next')?.status).toBe('SYNCED');
  });
});
