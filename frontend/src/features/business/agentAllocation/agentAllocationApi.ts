import { apiClient } from '../../../shared/api/client';

export type AssignmentKind = 'PERMANENT' | 'TEMPORARY';
export type AssignmentEndReason =
  | 'MOVED'
  | 'REMOVED'
  | 'REVERTED'
  | 'COVER_ENDED'
  | 'LOAN_CLOSED'
  | 'MIGRATED';

export type LoanFilter = 'ALL' | 'ASSIGNED' | 'UNASSIGNED' | 'TEMPORARY';

export interface AgentSummary {
  userId: number;
  name: string;
  branchNames: string[];
  heldCount: number;
  temporaryCount: number;
}

export interface AssignmentLoanRow {
  loanId: number;
  loanNumber: string;
  borrowerName: string;
  branchId: number;
  branchName: string;
  status: string;
  instalmentAmount: number;
  cachedOutstanding: number | null;
  agentUserId: number | null;
  agentName: string | null;
  kind: AssignmentKind | null;
  startDate: string | null;
  plannedEndDate: string | null;
  revertToAgentUserId: number | null;
  revertToAgentName: string | null;
}

export interface PageResponse<T> {
  content: T[];
  totalElements: number;
  totalPages: number;
  number: number;
  size: number;
}

export interface AssignmentHistoryRow {
  id: number;
  agentUserId: number;
  agentName: string;
  kind: AssignmentKind;
  startDate: string;
  endDate: string | null;
  plannedEndDate: string | null;
  revertToAgentName: string | null;
  reason: string | null;
  assignedByName: string;
  assignedAt: string;
  endedByName: string | null;
  endedAt: string | null;
  endReason: AssignmentEndReason | null;
}

export interface EligibleAgent {
  userId: number;
  name: string;
  heldCount: number;
}

export interface BatchResult {
  processed: number;
  notAssignedLoanIds: number[];
}

export interface AssignRequest {
  loanIds: number[];
  agentUserId: number;
  kind: AssignmentKind;
  plannedEndDate: string | null;
  reason?: string;
}

export interface MoveRequest {
  loanIds?: number[];
  fromAgentUserId?: number;
  toAgentUserId: number;
  kind: AssignmentKind;
  plannedEndDate: string | null;
  reason?: string;
}

export interface RemoveRequest {
  loanIds: number[];
  reason?: string;
}

export const agentAllocationApi = {
  async listAgents(branchId?: number | null): Promise<AgentSummary[]> {
    const params = branchId ? { branchId } : undefined;
    const res = await apiClient.get<AgentSummary[]>('/api/business/agent-assignments/agents', { params });
    return res.data;
  },

  async listLoans(params: {
    branchId?: number | null;
    agentUserId?: number | null;
    filter?: LoanFilter;
    q?: string;
    page?: number;
    size?: number;
  }): Promise<PageResponse<AssignmentLoanRow>> {
    const query: Record<string, unknown> = {
      filter: params.filter ?? 'ALL',
      page: params.page ?? 0,
      size: params.size ?? 50,
    };
    if (params.branchId) query.branchId = params.branchId;
    if (params.agentUserId) query.agentUserId = params.agentUserId;
    if (params.q?.trim()) query.q = params.q.trim();
    const res = await apiClient.get<PageResponse<AssignmentLoanRow>>('/api/business/agent-assignments/loans', {
      params: query,
    });
    return res.data;
  },

  async history(loanId: number): Promise<AssignmentHistoryRow[]> {
    const res = await apiClient.get<AssignmentHistoryRow[]>(
      `/api/business/agent-assignments/loans/${loanId}/history`,
    );
    return res.data;
  },

  async eligibleAgents(params: { loanId?: number; branchId?: number }): Promise<EligibleAgent[]> {
    const res = await apiClient.get<EligibleAgent[]>('/api/business/agent-assignments/eligible-agents', {
      params,
    });
    return res.data;
  },

  async assign(body: AssignRequest): Promise<BatchResult> {
    const res = await apiClient.post<BatchResult>('/api/business/agent-assignments/assign', body);
    return res.data;
  },

  async move(body: MoveRequest): Promise<BatchResult> {
    const res = await apiClient.post<BatchResult>('/api/business/agent-assignments/move', body);
    return res.data;
  },

  async remove(body: RemoveRequest): Promise<BatchResult> {
    const res = await apiClient.post<BatchResult>('/api/business/agent-assignments/remove', body);
    return res.data;
  },

  async endCover(loanId: number, reason?: string): Promise<AssignmentLoanRow> {
    const res = await apiClient.post<AssignmentLoanRow>(
      `/api/business/agent-assignments/loans/${loanId}/end-cover`,
      reason ? { reason } : {},
    );
    return res.data;
  },
};
