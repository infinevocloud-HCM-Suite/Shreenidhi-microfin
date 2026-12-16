import { apiClient } from '../../../shared/api/client';

export type PenaltyFilter = 'ALL' | 'UNPAID' | 'PARTLY_PAID' | 'PAID' | 'WAIVED';
export type PenaltyRuleType = 'MONTHLY_FLAT' | 'PER_MISSED_INSTALMENT' | 'PER_DAY_SLAB' | 'NONE';

export interface WaiverInfo {
  waiverId: number;
  amount: number;
  reason: string;
  approvedBy: number;
  approvedByName: string | null;
  waivedOn: string;
}

export interface PenaltyRow {
  chargeId: number;
  installmentId: number | null;
  instalmentSeq: number | null;
  dueDate: string | null;
  periodKey: string;
  chargedOn: string;
  dpd: number | null;
  amount: number;
  paid: number;
  waived: number;
  balance: number;
  status: Exclude<PenaltyFilter, 'ALL'>;
  statusLabel: string;
  reason: string;
  waivable: boolean;
  waiver: WaiverInfo | null;
}

export interface PenaltyListResponse {
  loanId: number;
  loanNumber: string;
  borrowerName: string | null;
  loanStatus: string;
  productName: string;
  filter: PenaltyFilter;
  counts: Record<PenaltyFilter, number>;
  unpaidTotal: number;
  totalCharged: number;
  totalPaid: number;
  totalWaived: number;
  canWaive: boolean;
  waiveLimit: number | null;
  ruleType: PenaltyRuleType;
  items: PenaltyRow[];
}

export interface WaiverResponse {
  waiverId: number;
  chargeId: number;
  amount: number;
  reason: string;
  approvedBy: number;
  approvedByName: string | null;
  waivedOn: string;
  journalEntryId: number;
  unpaidTotalAfter: number;
}

export interface LoanLookupSummary {
  loanId: number;
  loanNumber: string;
  borrowerName: string | null;
}

export const penaltiesApi = {
  async list(loanId: number, status: PenaltyFilter = 'ALL'): Promise<PenaltyListResponse> {
    const response = await apiClient.get<PenaltyListResponse>(`/loans/${loanId}/penalties`, {
      params: { status },
    });
    return response.data;
  },

  async waive(loanId: number, chargeId: number, reason: string): Promise<WaiverResponse> {
    const response = await apiClient.post<WaiverResponse>(
      `/loans/${loanId}/penalties/${chargeId}/waive`,
      { reason },
      { suppressForbiddenNotification: true },
    );
    return response.data;
  },

  async lookupLoanByNumber(loanNumber: string): Promise<LoanLookupSummary> {
    const response = await apiClient.get<LoanLookupSummary>(
      `/loans/by-number/${encodeURIComponent(loanNumber)}`,
    );
    return response.data;
  },
};
