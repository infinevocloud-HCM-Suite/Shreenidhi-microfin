import { apiClient } from '../../../shared/api/client';
import type { LookupValueDto } from '../../core/settings/api';
import type { DueLoanStatus } from '../../ledger/collection/collectionApi';
import type { LoanStatus, PageResponse } from '../../ledger/accounts/loanAccountsApi';
import type { ReceiptResponse } from '../../ledger/receipts/receiptsApi';
import type { CentreStatus, MeetingDay, StaffRef } from '../centres/centresApi';

export interface CentreCollectionSummaryRow {
  centreId: number;
  centreNumber: string;
  centreName: string;
  branchId: number;
  branchName: string;
  meetingDay: MeetingDay;
  meetingTime: string | null;
  meetingPlace: string | null;
  status: CentreStatus;
  currentAgentUserId: number | null;
  currentAgentName: string | null;
  activeMemberCount: number;
  openLoanCount: number;
  dueLoanCount: number;
  collectedTodayCount: number;
  todayEmiDue: number;
  overdueEarlierDue: number;
  penaltyDue: number;
  totalDue: number;
  collectedToday: number;
}

export interface CentreCollectionLoanRow {
  loanId: number;
  loanNumber: string;
  borrowerId: number;
  borrowerName: string | null;
  borrowerPhone: string | null;
  leader: boolean;
  loanStatus: LoanStatus;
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
}

export interface CentreCollectionSheetResponse {
  date: string;
  centreId: number;
  centreNumber: string;
  centreName: string;
  branchId: number;
  branchName: string;
  meetingDay: MeetingDay;
  meetingTime: string | null;
  meetingPlace: string | null;
  status: CentreStatus;
  currentAgentUserId: number | null;
  currentAgentName: string | null;
  activeMemberCount: number;
  todayEmiDue: number;
  overdueEarlierDue: number;
  penaltyDue: number;
  chargesDue: number;
  totalDue: number;
  collectedToday: number;
  cashCollectedByMeToday: number;
  openLoanCount: number;
  loansDueCount: number;
  loansCollectedTodayCount: number;
  loansPendingCount: number;
  paymentModes: LookupValueDto[];
  collectors: StaffRef[];
  rows: CentreCollectionLoanRow[];
}

export interface CentreCollectionItemRequest {
  loanId: number;
  requestId: string;
  amount: string;
  mode: string;
  reference?: string | null;
  emiOnly?: boolean;
}

export interface CentreCollectionRequest {
  receiptDate?: string | null;
  reason?: string | null;
  collectedBy?: number | null;
  items: CentreCollectionItemRequest[];
}

export interface CentreCollectionSubmitResponse {
  centreId: number;
  centreNumber: string;
  centreName: string;
  receiptDate: string;
  collectedCount: number;
  totalCollectedAmount: number;
  replayed: boolean;
  receipts: ReceiptResponse[];
}

export const centreCollectionApi = {
  async listCentres(params: {
    q?: string | null;
    branchId?: string | number | null;
    meetingDay?: string | null;
    includeInactive?: boolean;
    page?: number;
    size?: number;
  } = {}): Promise<PageResponse<CentreCollectionSummaryRow>> {
    const query: Record<string, string | number | boolean> = {};
    if (params.q) query.q = params.q;
    if (params.branchId !== null && params.branchId !== undefined && params.branchId !== '') {
      query.branchId = params.branchId;
    }
    if (params.meetingDay && params.meetingDay !== 'ALL') {
      query.meetingDay = params.meetingDay;
    }
    if (params.includeInactive) query.includeInactive = true;
    if (params.page !== undefined) query.page = params.page;
    if (params.size !== undefined) query.size = params.size;
    const { data } = await apiClient.get<PageResponse<CentreCollectionSummaryRow>>(
      '/group/centre-collections',
      { params: query },
    );
    return data;
  },

  async getSheet(centreId: number): Promise<CentreCollectionSheetResponse> {
    const { data } = await apiClient.get<CentreCollectionSheetResponse>(
      `/group/centre-collections/${centreId}`,
    );
    return data;
  },

  async submitCollection(
    centreId: number,
    body: CentreCollectionRequest,
  ): Promise<CentreCollectionSubmitResponse> {
    const { data } = await apiClient.post<CentreCollectionSubmitResponse>(
      `/group/centre-collections/${centreId}`,
      body,
    );
    return data;
  },
};
