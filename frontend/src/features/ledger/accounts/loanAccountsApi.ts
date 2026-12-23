import { apiClient, toApiErrorAsync } from '../../../shared/api/client';
import type { LoanType } from '../../../shared/api/types';

export type ExportFormat = 'XLSX' | 'PDF';
export type LoanStatus = 'ACTIVE' | 'OVERDUE' | 'NPA' | 'CLOSED' | 'FORECLOSED' | 'WRITTEN_OFF';

export type RateBasis = 'MONTHLY' | 'ANNUAL' | 'PER_MONTH' | 'PER_ANNUM';
export type RepaymentFrequency = 'DAILY' | 'WEEKLY' | 'MONTHLY';
export type InterestMethod = 'FLAT' | 'REDUCING';
export type ChargeType =
  | 'PENALTY'
  | 'BOUNCE'
  | 'PROCESSING_FEE'
  | 'OTHER_FEE'
  | 'WAIVER'
  | 'REBATE'
  | 'WRITE_OFF';

const STATUS_COLOR: Record<string, 'success' | 'warning' | 'error' | 'default' | 'info' | 'primary'> = {
  ACTIVE: 'success',
  OVERDUE: 'warning',
  NPA: 'error',
  CLOSED: 'default',
  FORECLOSED: 'info',
  WRITTEN_OFF: 'error',
  PAID: 'success',
  PARTLY_PAID: 'warning',
  DUE: 'info',
  PENDING: 'default',
  REBATED: 'info',
  CREDIT: 'info',
  WAIVED: 'default',
  UNPAID: 'warning',
};

export function statusChipColor(status: string): 'success' | 'warning' | 'error' | 'default' | 'info' | 'primary' {
  return STATUS_COLOR[status] ?? 'default';
}
export type AllocationKind = 'PRINCIPAL' | 'INTEREST' | 'PENALTY' | 'FEE' | 'ADVANCE';

export interface PageResponse<T> {
  content: T[];
  totalElements: number;
  totalPages: number;
  number: number;
  size: number;
}

export interface LoanAccountRow {
  loanId: number;
  loanNumber: string;
  borrowerId: number;
  borrowerNumber: string | null;
  borrowerName: string | null;
  borrowerPhone: string | null;
  branchId: number;
  branchName: string;
  productId: number;
  productName: string;
  agentUserId: number | null;
  agentName: string | null;
  principal: number;
  interestRate: number;
  rateBasis: RateBasis;
  tenureMonths: number;
  repaymentFrequency: RepaymentFrequency;
  instalmentAmount: number;
  disbursedOn: string;
  endDate: string;
  closedOn: string | null;
  status: LoanStatus;
  instalmentOutstanding: number;
  overdueAmount: number;
  notYetDueAmount: number;
  penaltyOutstanding: number;
  bounceOutstanding: number;
  feeOutstanding: number;
  chargesOutstanding: number;
  totalOutstanding: number;
  totalCollected: number;
  totalRebated: number;
  totalWrittenOff: number;
  dpd: number;
}

export interface ProductOption {
  id: number;
  name: string;
  active: boolean;
}

export interface LoanFilterOptionsDto {
  products: ProductOption[];
  statuses: LoanStatus[];
}

export interface ScheduleAllocation {
  receiptId: number;
  receiptNumber: string;
  receiptDate: string;
  kind: AllocationKind;
  amount: number;
  receiptReversed: boolean;
}

export interface ChargeRow {
  chargeId: number;
  chargeType: ChargeType;
  chargedOn: string;
  installmentId: number | null;
  installmentSeqNo: number | null;
  periodKey: string | null;
  amount: number;
  paidAmount: number;
  balance: number;
  derivedStatus: string;
  reason: string | null;
  approvedByName: string | null;
  reversesChargeId: number | null;
  allocations: ScheduleAllocation[];
}

export interface ScheduleRow {
  installmentId: number;
  seqNo: number;
  dueDate: string;
  principalDue: number;
  interestDue: number;
  amountDue: number;
  paidAmount: number;
  balance: number;
  status: string;
  derivedStatus: string;
  paidOn: string | null;
  allocations: ScheduleAllocation[];
  charges: ChargeRow[];
}

export interface ReceiptSummaryDto {
  id: number;
  receiptNumber: string;
  receiptDate: string;
  recordedAt: string;
  amount: number;
  mode: string;
  modeLabel: string;
  reference: string | null;
  emiOnly: boolean;
  status: string;
  collectedBy: number;
  collectedByName: string;
  recordedBy: number;
  recordedByName: string;
  penaltyApplied: number;
  feeApplied: number;
  interestApplied: number;
  principalApplied: number;
  reversal: boolean;
}

export interface StatementReceiptItem {
  receipt: ReceiptSummaryDto;
  outstandingAfter: number | null;
  reversesReceiptNumber: string | null;
  reversedByReceiptNumber: string | null;
  reversalReason: string | null;
  settlement: { foreclosureId: number; rebateAmount: number } | null;
  allocations: Array<{
    kind: AllocationKind;
    instalmentSeq: number | null;
    dueDate: string | null;
    chargeType: ChargeType | null;
    amount: number;
  }>;
}

export interface StatusHistoryRow {
  fromStatus: LoanStatus | null;
  toStatus: LoanStatus;
  changedAt: string;
  changedByName: string | null;
  reason: string | null;
}

export interface LoanStatementSummary {
  loanId: number;
  loanNumber: string;
  loanType: LoanType;
  branchId: number;
  branchName: string;
  productId: number;
  productName: string;
  borrowerId: number;
  borrowerNumber: string | null;
  borrowerName: string | null;
  borrowerPhone: string | null;
  agentUserId: number | null;
  agentName: string | null;
  status: LoanStatus;
  statusChangedAt: string;
  disbursedOn: string;
  startDate: string;
  endDate: string;
  closedOn: string | null;
  tenureMonths: number;
  repaymentFrequency: RepaymentFrequency;
  interestRate: number;
  rateBasis: RateBasis;
  interestMethod: InterestMethod;
  instalmentAmount: number;
  instalmentCount: number;
  dpd: number;
  pastTenure: boolean;
  principal: number;
  totalInterest: number;
  totalReceivable: number;
  instalmentPaid: number;
  instalmentOutstanding: number;
  overdueAmount: number;
  notYetDueAmount: number;
  dueTodayAmount: number;
  penaltyCharged: number;
  penaltyPaid: number;
  penaltyWaived: number;
  penaltyOutstanding: number;
  bounceCharged: number;
  bouncePaid: number;
  bounceOutstanding: number;
  feeCharged: number;
  feePaid: number;
  feeOutstanding: number;
  chargesOutstanding: number;
  totalCollected: number;
  totalRebated: number;
  totalWrittenOff: number;
  totalOutstanding: number;
}

export interface LoanStatementResponse {
  summary: LoanStatementSummary;
  schedule: ScheduleRow[];
  receipts: StatementReceiptItem[];
  charges: ChargeRow[];
  statusHistory: StatusHistoryRow[];
}

export interface LoanListParams {
  q?: string;
  branchId?: string;
  statuses?: string[];
  productId?: string;
  disbursedFrom?: string;
  disbursedTo?: string;
  closedFrom?: string;
  closedTo?: string;
  page?: number;
  size?: number;
  sort?: string;
}

function toQueryParams(params: LoanListParams): URLSearchParams {
  const sp = new URLSearchParams();
  if (params.q && params.q.trim()) sp.set('q', params.q.trim());
  if (params.branchId) sp.set('branchId', params.branchId);
  if (params.statuses && params.statuses.length > 0) {
    sp.set('statuses', params.statuses.join(','));
  }
  if (params.productId) sp.set('productId', params.productId);
  if (params.disbursedFrom) sp.set('disbursedFrom', params.disbursedFrom);
  if (params.disbursedTo) sp.set('disbursedTo', params.disbursedTo);
  if (params.closedFrom) sp.set('closedFrom', params.closedFrom);
  if (params.closedTo) sp.set('closedTo', params.closedTo);
  if (params.page !== undefined) sp.set('page', String(params.page));
  if (params.size !== undefined) sp.set('size', String(params.size));
  if (params.sort) sp.set('sort', params.sort);
  return sp;
}

function extractFilename(disposition: string | undefined, fallback: string): string {
  if (!disposition) return fallback;
  const match = /filename="([^"]+)"/.exec(disposition);
  return match?.[1] || fallback;
}

function triggerBlobDownload(blob: Blob, filename: string): void {
  const url = URL.createObjectURL(blob);
  const a = document.createElement('a');
  a.href = url;
  a.download = filename;
  document.body.appendChild(a);
  a.click();
  a.remove();
  URL.revokeObjectURL(url);
}

export const loanAccountsApi = {
  async list(params: LoanListParams): Promise<PageResponse<LoanAccountRow>> {
    const sp = toQueryParams(params);
    const { data } = await apiClient.get<PageResponse<LoanAccountRow>>(`/loans?${sp.toString()}`);
    return data;
  },

  async filterOptions(): Promise<LoanFilterOptionsDto> {
    const { data } = await apiClient.get<LoanFilterOptionsDto>('/loans/filter-options');
    return data;
  },

  async statement(loanId: number): Promise<LoanStatementResponse> {
    const { data } = await apiClient.get<LoanStatementResponse>(`/loans/${loanId}/statement`);
    return data;
  },

  async exportList(params: LoanListParams, format: ExportFormat): Promise<void> {
    const sp = toQueryParams(params);
    sp.set('format', format);
    try {
      const response = await apiClient.get<Blob>(`/loans/export?${sp.toString()}`, {
        responseType: 'blob',
      });
      const fallback = `loan-accounts.${format.toLowerCase()}`;
      const filename = extractFilename(response.headers['content-disposition'], fallback);
      triggerBlobDownload(response.data, filename);
    } catch (err) {
      throw await toApiErrorAsync(err);
    }
  },

  async exportStatement(loanId: number, loanNumber: string, format: ExportFormat): Promise<void> {
    try {
      const response = await apiClient.get<Blob>(`/loans/${loanId}/statement/export?format=${format}`, {
        responseType: 'blob',
      });
      const fallback = `statement-${loanNumber.replace(/[/\\"' ]/g, '-')}.${format.toLowerCase()}`;
      const filename = extractFilename(response.headers['content-disposition'], fallback);
      triggerBlobDownload(response.data, filename);
    } catch (err) {
      throw await toApiErrorAsync(err);
    }
  },
};
