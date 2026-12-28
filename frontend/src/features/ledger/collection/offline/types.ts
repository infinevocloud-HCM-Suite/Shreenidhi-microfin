import type { LoanType } from '../../../../shared/api/types';
import type { LookupValueDto } from '../../../core/settings/api';
import type { PostReceiptRequest, ReceiptResponse } from '../../receipts/receiptsApi';
import type { DueLoanRow } from '../collectionApi';

export type QueuedReceiptStatus = 'PENDING' | 'SYNCING' | 'SYNCED' | 'FAILED';

export interface QueueOwner {
  userId: number;
  loanType: LoanType;
}

export interface QueuedReceiptError {
  code: string;
  detail: string;
}

export interface QueuedReceiptItem {
  id: string;
  userId: number;
  loanType: LoanType;
  loanId: number;
  loanNumber: string;
  borrowerName: string | null;
  branchId: number;
  payload: PostReceiptRequest;
  status: QueuedReceiptStatus;
  createdAt: string;
  retryCount: number;
  lastError: QueuedReceiptError | null;
  syncedReceipt: ReceiptResponse | null;
}

export interface DuesSnapshot {
  ownerKey: string;
  rows: DueLoanRow[];
  cachedAt: string;
}

export interface ModesSnapshot {
  ownerKey: string;
  modes: LookupValueDto[];
  cachedAt: string;
}

export function toOwnerKey(owner: QueueOwner): string {
  return `${owner.userId}:${owner.loanType}`;
}
