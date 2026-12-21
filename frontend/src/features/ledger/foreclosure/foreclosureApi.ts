import { apiClient } from '../../../shared/api/client';
import type { PageResponse } from '../../../shared/api/types';
import type { ReceiptResponse } from '../receipts/receiptsApi';

export type ForeclosureStatus = 'REQUESTED' | 'APPROVED' | 'SETTLED' | 'REJECTED';

export interface ForeclosurePreviewResponse {
  loanId: number;
  loanNumber: string;
  borrowerName: string | null;
  branchName: string;
  productName: string;
  rebateCapPercent: number;
  quoteDate: string;
  principalOutstanding: number;
  interestDueTillDate: number;
  interestRunningPeriodEarned: number;
  interestUnpaid: number;
  unearnedInterest: number;
  rebateCap: number;
  rebate: number;
  interestCharged: number;
  penaltyOutstanding: number;
  feeOutstanding: number;
  totalOutstanding: number;
  settlementAmount: number;
}

export interface ForeclosureResponse {
  id: number;
  loanId: number;
  loanNumber: string;
  borrowerName: string | null;
  branchName: string;
  productName: string;
  status: ForeclosureStatus;
  requestedOn: string;
  requestedBy: number;
  requestedByName: string;
  requestedAt: string;
  requestRemarks: string | null;
  quoteDate: string;
  principalOutstanding: number;
  interestUnpaid: number;
  unearnedInterest: number;
  rebateComputed: number;
  rebateAmount: number;
  penaltyOutstanding: number;
  feeOutstanding: number;
  totalOutstanding: number;
  settlementAmount: number;
  rebateOverridden: boolean;
  overrideReason: string | null;
  approvedOn: string | null;
  decidedBy: number | null;
  decidedByName: string | null;
  decidedAt: string | null;
  decisionNote: string | null;
  receiptId: number | null;
  receiptNumber: string | null;
  rebateChargeId: number | null;
  settledBy: number | null;
  settledByName: string | null;
  settledAt: string | null;
  canApprove: boolean;
  canSettle: boolean;
  canWithdraw: boolean;
  expired: boolean;
  currentFigures: ForeclosurePreviewResponse | null;
}

export interface ForeclosureRow {
  id: number;
  loanId: number;
  loanNumber: string;
  borrowerName: string | null;
  branchName: string;
  status: ForeclosureStatus;
  requestedOn: string;
  requestedBy: number;
  requestedByName: string;
  requestedAt: string;
  approvedOn: string | null;
  rebateAmount: number;
  settlementAmount: number;
  expired: boolean;
  canApprove: boolean;
  canSettle: boolean;
  canWithdraw: boolean;
}

export interface SettlementResponse {
  foreclosure: ForeclosureResponse;
  receipt: ReceiptResponse;
}

export const foreclosureApi = {
  async preview(loanId: number): Promise<ForeclosurePreviewResponse> {
    const response = await apiClient.get<ForeclosurePreviewResponse>(
      `/loans/${loanId}/foreclosure/preview`,
    );
    return response.data;
  },

  async forLoan(loanId: number): Promise<ForeclosureResponse[]> {
    const response = await apiClient.get<ForeclosureResponse[]>(
      `/loans/${loanId}/foreclosures`,
    );
    return response.data;
  },

  async request(
    loanId: number,
    expectedSettlement: string,
    remarks?: string,
  ): Promise<ForeclosureResponse> {
    const response = await apiClient.post<ForeclosureResponse>(
      `/loans/${loanId}/foreclosures`,
      { expectedSettlement, remarks: remarks || null },
    );
    return response.data;
  },

  async list(
    status: string,
    page = 0,
    size = 20,
  ): Promise<PageResponse<ForeclosureRow>> {
    const response = await apiClient.get<PageResponse<ForeclosureRow>>('/foreclosures', {
      params: { status, page, size },
    });
    return response.data;
  },

  async detail(id: number): Promise<ForeclosureResponse> {
    const response = await apiClient.get<ForeclosureResponse>(`/foreclosures/${id}`);
    return response.data;
  },

  async approve(
    id: number,
    payload: {
      expectedSettlement: string;
      rebateAmount?: string | null;
      overrideReason?: string;
      note?: string;
    },
  ): Promise<ForeclosureResponse> {
    const response = await apiClient.post<ForeclosureResponse>(
      `/foreclosures/${id}/approve`,
      payload,
    );
    return response.data;
  },

  async reject(id: number, note: string): Promise<ForeclosureResponse> {
    const response = await apiClient.post<ForeclosureResponse>(
      `/foreclosures/${id}/reject`,
      { note },
    );
    return response.data;
  },

  async withdraw(id: number): Promise<ForeclosureResponse> {
    const response = await apiClient.post<ForeclosureResponse>(
      `/foreclosures/${id}/withdraw`,
    );
    return response.data;
  },

  async settle(
    id: number,
    payload: {
      requestId: string;
      amount: string;
      mode: string;
      reference?: string | null;
    },
  ): Promise<SettlementResponse> {
    const response = await apiClient.post<SettlementResponse>(
      `/foreclosures/${id}/settle`,
      payload,
    );
    return response.data;
  },
};
