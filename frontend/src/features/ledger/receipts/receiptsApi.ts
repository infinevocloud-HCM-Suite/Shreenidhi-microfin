import { apiClient } from '../../../shared/api/client';
import type { LoanType } from '../../../shared/api/types';
import type { LookupValueDto } from '../../core/settings/api';

export type PaymentMode = 'CASH' | 'UPI' | 'BANK_TRANSFER' | 'CHEQUE';
export type ReceiptStatus = 'POSTED' | 'PENDING_CLEARANCE' | 'REVERSED';
export type AllocationKind = 'PENALTY' | 'INTEREST' | 'PRINCIPAL' | 'FEE' | 'ADVANCE';
export type ChargeType = 'PROCESSING_FEE' | 'OTHER_FEE' | 'PENALTY' | 'WAIVER' | 'REBATE' | 'WRITE_OFF' | 'BOUNCE';
export type AccountType = 'ASSET' | 'LIABILITY' | 'INCOME' | 'EXPENSE';
export type MessageChannel = 'SMS' | 'WHATSAPP';
export type MessageStatus = 'PENDING' | 'SENT' | 'FAILED';

export interface ReceiptMessageDto {
  id: number;
  channel: MessageChannel;
  maskedRecipient: string;
  templateCode: string;
  language: string;
  status: MessageStatus;
  attempts: number;
  lastError: string | null;
  sendAfter: string;
  sentAt: string | null;
  createdAt: string;
}

export interface SendReceiptMessageRequest {
  channel: MessageChannel;
  language: 'en' | 'kn';
}

export interface LoanLookup {
  loanId: number;
  loanNumber: string;
  borrowerName: string | null;
  branchId: number;
  branchName: string;
  status: string;
  productName: string;
  instalmentAmount: number;
  cachedOutstanding: number | null;
}

export interface PlannedAllocation {
  targetKind: 'INSTALMENT' | 'CHARGE';
  targetId: number;
  kind: AllocationKind;
  amount: number;
}

export interface AllocationPlan {
  allocations: PlannedAllocation[];
  penaltyApplied: number;
  feeApplied: number;
  interestApplied: number;
  principalApplied: number;
}

export interface DuesResponse {
  loanId: number;
  loanNumber: string;
  asOf: string;
  instalmentDue: number;
  instalmentOutstanding: number;
  chargesDue: number;
  totalDue: number;
  maxCollectible: number;
  emiOnlyCap: number;
  nextDueDate: string | null;
  overdueInstalments: number;
  plan: AllocationPlan | null;
}

export interface ReceiptAllocationItem {
  kind: AllocationKind;
  instalmentSeq: number | null;
  dueDate: string | null;
  chargeType: ChargeType | null;
  amount: number;
}

export interface ReceiptResponse {
  id: number;
  receiptNumber: string;
  loanId: number;
  loanNumber: string;
  borrowerName: string | null;
  branchName: string;
  receiptDate: string;
  recordedAt: string;
  amount: number;
  mode: PaymentMode;
  modeLabel: string;
  reference: string | null;
  emiOnly: boolean;
  status: ReceiptStatus;
  collectedBy: number;
  collectedByName: string;
  recordedBy: number;
  recordedByName: string;
  penaltyApplied: number;
  feeApplied: number;
  interestApplied: number;
  principalApplied: number;
  allocations: ReceiptAllocationItem[];
  outstandingAfter: number;
  instalmentDueAfter: number;
  chargesDueAfter: number;
  journalEntryId: number | null;
  replayed: boolean;
  reversesReceiptId?: number | null;
  reversesReceiptNumber?: string | null;
  reversalReason?: string | null;
  reversedByReceiptId?: number | null;
  reversedByReceiptNumber?: string | null;
  reversedByReceiptDate?: string | null;
  reversedByReason?: string | null;
  reversedByUserId?: number | null;
  reversedByUserName?: string | null;
  reversal?: ReversalOptions | null;
  foreclosure?: {
    foreclosureId: number;
    rebateAmount: number;
  } | null;
}

export interface ReversalOptions {
  canRequest: boolean;
  canReportBounce: boolean;
  pendingRequestId: number | null;
  blockedReason: string | null;
  windowEndsOn: string | null;
  bounceWindowEndsOn: string | null;
}

export interface PostReceiptRequest {
  requestId: string;
  /** Decimal string as typed (e.g. "1000.50"); sent as text so no float rounding reaches the server. */
  amount: string;
  mode: string;
  reference?: string | null;
  emiOnly?: boolean;
  receiptDate?: string | null;
  reason?: string | null;
  collectedBy?: number | null;
}

export interface TrialBalanceRow {
  accountCode: string;
  name: string;
  type: AccountType;
  debit: number;
  credit: number;
  balance: number;
}

export interface TrialBalance {
  asOf: string;
  loanType: LoanType | null;
  rows: TrialBalanceRow[];
  totalDebit: number;
  totalCredit: number;
}

export const receiptsApi = {
  async findLoanByNumber(loanNumber: string): Promise<LoanLookup> {
    const response = await apiClient.get<LoanLookup>('/loans/by-number', {
      params: { loanNumber },
    });
    return response.data;
  },

  async getDues(
    loanId: number,
    params: { asOf?: string; amount?: number; emiOnly?: boolean } = {},
  ): Promise<DuesResponse> {
    const query: Record<string, string | number | boolean> = {};
    if (params.asOf) query.asOf = params.asOf;
    if (params.amount !== undefined) query.amount = params.amount;
    if (params.emiOnly !== undefined) query.emiOnly = params.emiOnly;
    const response = await apiClient.get<DuesResponse>(`/loans/${loanId}/dues`, { params: query });
    return response.data;
  },

  async postReceipt(loanId: number, body: PostReceiptRequest): Promise<ReceiptResponse> {
    const response = await apiClient.post<ReceiptResponse>(`/loans/${loanId}/receipts`, body);
    return response.data;
  },

  async getReceipt(id: number): Promise<ReceiptResponse> {
    const response = await apiClient.get<ReceiptResponse>(`/receipts/${id}`);
    return response.data;
  },

  async getReceiptByNumber(receiptNumber: string): Promise<ReceiptResponse> {
    const response = await apiClient.get<ReceiptResponse>('/receipts/by-number', {
      params: { receiptNumber },
    });
    return response.data;
  },

  async listPaymentModes(): Promise<LookupValueDto[]> {
    const response = await apiClient.get<LookupValueDto[]>('/lookups/PAYMENT_MODE');
    return response.data;
  },

  async getTrialBalance(params: {
    asOf?: string;
    book?: LoanType | 'BOTH';
  } = {}): Promise<TrialBalance> {
    const query: Record<string, string> = {};
    if (params.asOf) query.asOf = params.asOf;
    if (params.book) query.book = params.book;
    const response = await apiClient.get<TrialBalance>('/ledger/trial-balance', { params: query });
    return response.data;
  },

  async listMessages(receiptId: number): Promise<ReceiptMessageDto[]> {
    const response = await apiClient.get<ReceiptMessageDto[]>(`/receipts/${receiptId}/messages`);
    return response.data;
  },

  async sendMessage(receiptId: number, body: SendReceiptMessageRequest): Promise<ReceiptMessageDto> {
    const response = await apiClient.post<ReceiptMessageDto>(`/receipts/${receiptId}/messages`, body);
    return response.data;
  },
};
