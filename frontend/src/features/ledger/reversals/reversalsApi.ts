import { apiClient } from '../../../shared/api/client';
import type { PaymentMode, ReceiptAllocationItem } from '../receipts/receiptsApi';

export interface ReversalPage {
  content: ReversalRow[];
  totalElements: number;
  number: number;
  size: number;
}

export type ReversalKind = 'CORRECTION' | 'CHEQUE_BOUNCE';
export type ReversalStatus = 'PENDING' | 'APPROVED' | 'REJECTED' | 'CANCELLED';

export interface ReversalRow {
  id: number;
  kind: ReversalKind;
  status: ReversalStatus;
  loanId: number;
  loanNumber: string;
  branchName: string;
  receiptId: number;
  receiptNumber: string;
  receiptDate: string;
  amount: number;
  mode: PaymentMode;
  reference: string | null;
  reason: string;
  requestedBy: number;
  requestedByName: string;
  requestedAt: string;
  decidedBy: number | null;
  decidedByName: string | null;
  decidedAt: string | null;
  decisionNote: string | null;
  reversalReceiptId: number | null;
  reversalReceiptNumber: string | null;
  bounceCharge: number | null;
  canDecide: boolean;
  selfApproved: boolean;
  canCancel: boolean;
}

export interface ReversalDetail extends ReversalRow {
  allocations: ReceiptAllocationItem[];
  bounceChargeIfApproved: number | null;
}

export const reversalsApi = {
  async list(params: { status?: ReversalStatus; page?: number; size?: number } = {}): Promise<ReversalPage> {
    const query: Record<string, string | number> = {};
    if (params.status) query.status = params.status;
    if (params.page !== undefined) query.page = params.page;
    if (params.size !== undefined) query.size = params.size;
    const response = await apiClient.get<ReversalPage>('/receipt-reversals', { params: query });
    return response.data;
  },

  async get(id: number): Promise<ReversalDetail> {
    const response = await apiClient.get<ReversalDetail>(`/receipt-reversals/${id}`);
    return response.data;
  },

  async request(receiptId: number, body: { kind: ReversalKind; reason: string }): Promise<ReversalRow> {
    const response = await apiClient.post<ReversalRow>(`/receipts/${receiptId}/reversal-requests`, body);
    return response.data;
  },

  async approve(id: number, note?: string): Promise<ReversalRow> {
    const response = await apiClient.post<ReversalRow>(`/receipt-reversals/${id}/approve`, note ? { note } : {});
    return response.data;
  },

  async reject(id: number, note: string): Promise<ReversalRow> {
    const response = await apiClient.post<ReversalRow>(`/receipt-reversals/${id}/reject`, { note });
    return response.data;
  },

  async cancel(id: number): Promise<ReversalRow> {
    const response = await apiClient.post<ReversalRow>(`/receipt-reversals/${id}/cancel`);
    return response.data;
  },
};
