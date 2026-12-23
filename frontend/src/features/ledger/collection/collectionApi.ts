import { apiClient } from '../../../shared/api/client';
import type { PageResponse, ReceiptSummaryDto } from '../accounts/loanAccountsApi';
import type { CollectorOption } from '../receipts/RecordReceiptForm';
import type { LoanStatusValue } from '../status/loanStatusApi';

export type DueLoanStatus =
  | 'DUE'
  | 'OVERDUE'
  | 'PARTIAL'
  | 'PAID_TODAY'
  | 'NOT_DUE'
  | 'ADVANCE';

export interface CollectionSummaryDto {
  date: string;
  todayEmiDue: number;
  overdueEarlierDue: number;
  penaltyDue: number;
  totalDue: number;
  collectedToday: number;
  priorDayReversedTodayAmount: number;
  reversedTodayAmount: number;
  netMovementToday: number;
  cashCollectedByMeToday: number;
  loansDueCount: number;
  loansCollectedTodayCount: number;
  loansPendingCount: number;
}

export interface DueLoanRow {
  loanId: number;
  loanNumber: string;
  borrowerId: number;
  borrowerName: string | null;
  borrowerPhone: string | null;
  branchId: number;
  branchName: string;
  loanStatus: LoanStatusValue;
  agentUserId: number | null;
  agentName: string | null;
  instalmentAmount: number;
  todayEmiDue: number;
  overdueEarlierDue: number;
  instalmentDue: number;
  instalmentOutstanding: number;
  penaltyDue: number;
  bounceDue: number;
  feeDue: number;
  chargesDue: number;
  totalDue: number;
  maxCollectible: number;
  overdueInstalments: number;
  nextDueDate: string | null;
  paidToday: number;
  collectionStatus: DueLoanStatus;
  pastTenure: boolean;
  endDate: string;
}

export interface CollectionHistoryRow {
  loanId: number;
  loanNumber: string;
  borrowerName: string | null;
  branchName: string;
  receipt: ReceiptSummaryDto;
}

export interface DuesQueryParams {
  branchId?: string | null;
  heldBy?: string | null;
  status?: string[];
  q?: string | null;
  page?: number;
  size?: number;
  sort?: string;
}

export interface HistoryQueryParams {
  from?: string | null;
  to?: string | null;
  branchId?: string | null;
  collectedBy?: string | null;
  mode?: string | null;
  includeReversed?: boolean;
  q?: string | null;
  page?: number;
  size?: number;
}

export const collectionApi = {
  async summary(params: { branchId?: string | null; heldBy?: string | null } = {}): Promise<CollectionSummaryDto> {
    const query: Record<string, string> = {};
    if (params.branchId) query.branchId = params.branchId;
    if (params.heldBy) query.heldBy = params.heldBy;
    const response = await apiClient.get<CollectionSummaryDto>('/collection/summary', { params: query });
    return response.data;
  },

  async dues(params: DuesQueryParams = {}): Promise<PageResponse<DueLoanRow>> {
    const sp = new URLSearchParams();
    if (params.branchId) sp.set('branchId', params.branchId);
    if (params.heldBy) sp.set('heldBy', params.heldBy);
    if (params.status && params.status.length > 0) {
      params.status.forEach((s) => sp.append('status', s));
    }
    if (params.q) sp.set('q', params.q);
    if (params.page !== undefined) sp.set('page', String(params.page));
    if (params.size !== undefined) sp.set('size', String(params.size));
    if (params.sort) sp.set('sort', params.sort);
    const response = await apiClient.get<PageResponse<DueLoanRow>>('/collection/dues', { params: sp });
    return response.data;
  },

  async history(params: HistoryQueryParams = {}): Promise<PageResponse<CollectionHistoryRow>> {
    const query: Record<string, string | number | boolean> = {};
    if (params.from) query.from = params.from;
    if (params.to) query.to = params.to;
    if (params.branchId) query.branchId = params.branchId;
    if (params.collectedBy) query.collectedBy = params.collectedBy;
    if (params.mode) query.mode = params.mode;
    if (params.includeReversed !== undefined) query.includeReversed = params.includeReversed;
    if (params.q) query.q = params.q;
    if (params.page !== undefined) query.page = params.page;
    if (params.size !== undefined) query.size = params.size;
    const response = await apiClient.get<PageResponse<CollectionHistoryRow>>('/collection/history', {
      params: query,
    });
    return response.data;
  },

  async listCollectors(branchId: string | number): Promise<CollectorOption[]> {
    const response = await apiClient.get<CollectorOption[]>('/collection/filters/collectors', {
      params: { branchId: String(branchId) },
    });
    return response.data;
  },
};

