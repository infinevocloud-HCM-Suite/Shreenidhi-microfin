import { apiClient } from '../../../shared/api/client';

export type LoanStatusValue =
  | 'ACTIVE'
  | 'OVERDUE'
  | 'NPA'
  | 'CLOSED'
  | 'FORECLOSED'
  | 'WRITTEN_OFF';

export interface StatusHistoryRow {
  fromStatus: LoanStatusValue | null;
  toStatus: LoanStatusValue;
  changedAt: string;
  changedByName: string | null;
  reason: string | null;
}

export interface StatusPanelResponse {
  loanId: number;
  loanNumber: string;
  borrowerName: string | null;
  branchName: string | null;
  productName: string;
  status: LoanStatusValue;
  statusSince: string | null;
  dpd: number;
  overdueAfterDays: number;
  npaAfterDays: number;
  outstanding: number;
  closedOn: string | null;
  canWriteOff: boolean;
  canRequestForeclosure: boolean;
  openForeclosureId: number | null;
  history: StatusHistoryRow[];
}

export interface WriteOffPreview {
  loanId: number;
  loanNumber: string;
  status: LoanStatusValue;
  dpd: number;
  principal: number;
  interest: number;
  penalty: number;
  fee: number;
  total: number;
  asOf: string;
}

export interface WriteOffResponse {
  loanId: number;
  status: LoanStatusValue;
  closedOn: string;
  chargeId: number;
  journalEntryId: number;
  principal: number;
  interest: number;
  penalty: number;
  fee: number;
  total: number;
  writtenOffByName: string | null;
}

export interface LoanLookupSummary {
  loanId: number;
  loanNumber: string;
  borrowerName: string | null;
}

export const loanStatusApi = {
  async getStatus(loanId: number): Promise<StatusPanelResponse> {
    const response = await apiClient.get<StatusPanelResponse>(`/loans/${loanId}/status`);
    return response.data;
  },

  async getWriteOffPreview(loanId: number): Promise<WriteOffPreview> {
    const response = await apiClient.get<WriteOffPreview>(`/loans/${loanId}/write-off/preview`);
    return response.data;
  },

  /** `expectedTotal` is sent as a 2-decimal string so no float rounding reaches the server's BigDecimal. */
  async writeOff(loanId: number, comment: string, expectedTotal: string): Promise<WriteOffResponse> {
    const response = await apiClient.post<WriteOffResponse>(`/loans/${loanId}/write-off`, {
      comment,
      expectedTotal,
    });
    return response.data;
  },

  async lookupLoanByNumber(loanNumber: string): Promise<LoanLookupSummary> {
    const response = await apiClient.get<LoanLookupSummary>(
      `/loans/by-number/${encodeURIComponent(loanNumber)}`,
    );
    return response.data;
  },
};
