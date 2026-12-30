import { apiClient } from '../../../shared/api/client';

export type MeetingDay = 'MON' | 'TUE' | 'WED' | 'THU' | 'FRI' | 'SAT' | 'SUN' | 'DAILY';
export type CentreStatus = 'ACTIVE' | 'INACTIVE' | 'CLOSED';
export type SizeRequestStatus = 'PENDING' | 'APPROVED' | 'REJECTED';

export interface PageResponse<T> {
  content: T[];
  totalElements: number;
  totalPages: number;
  number: number;
  size: number;
}

export interface StaffRef {
  id: number;
  displayName: string;
}

export interface CentreListRow {
  id: number;
  centreNumber: string;
  name: string;
  branchId: number;
  branchName: string;
  meetingDay: MeetingDay;
  meetingTime: string | null;
  meetingPlace: string | null;
  minMembers: number;
  maxMembers: number;
  activeMemberCount: number;
  currentAgentUserId: number | null;
  currentAgentName: string | null;
  status: CentreStatus;
  version: number;
}

export interface CentreMemberRow {
  centreMemberId: number;
  memberId: number;
  memberNumber: string;
  fullName: string;
  phone: string | null;
  memberStatus: string | null;
  leader: boolean;
  joinedOn: string;
}

export interface CentreAgentHistoryRow {
  id: number;
  agentUserId: number;
  agentName: string;
  startDate: string;
  endDate: string | null;
  reason: string | null;
}

export interface CentreSizeRequestRow {
  id: number;
  centreId: number;
  centreNumber: string;
  centreName: string;
  branchId: number | null;
  branchName: string;
  currentSize: number;
  requestedSize: number;
  reason: string | null;
  status: SizeRequestStatus;
  requestedBy: number;
  requestedByName: string;
  requestedAt: string;
  decidedBy: number | null;
  decidedByName: string | null;
  decidedAt: string | null;
  decisionRemarks: string | null;
}

export interface CentreDetailResponse {
  id: number;
  centreNumber: string;
  name: string;
  branchId: number;
  branchName: string;
  meetingDay: MeetingDay;
  meetingTime: string | null;
  meetingPlace: string | null;
  minMembers: number;
  maxMembers: number;
  activeMemberCount: number;
  currentAgentUserId: number | null;
  currentAgentName: string | null;
  status: CentreStatus;
  version: number;
  members: CentreMemberRow[];
  agentHistory: CentreAgentHistoryRow[];
  sizeRequests: CentreSizeRequestRow[];
}

export interface CentreCreateRequest {
  branchId: number;
  name: string;
  meetingDay: MeetingDay;
  meetingTime?: string | null;
  meetingPlace?: string | null;
  agentUserId: number;
  minMembers?: number | null;
  maxMembers?: number | null;
}

export interface CentreUpdateRequest {
  name: string;
  meetingDay: MeetingDay;
  meetingTime?: string | null;
  meetingPlace?: string | null;
  minMembers?: number | null;
  version: number;
}

export const centresApi = {
  async list(params: {
    q?: string;
    branchId?: number;
    status?: string;
    meetingDay?: MeetingDay;
    agentUserId?: number;
    page?: number;
    size?: number;
    sort?: string;
  }): Promise<PageResponse<CentreListRow>> {
    const { data } = await apiClient.get<PageResponse<CentreListRow>>('/api/group/centres', { params });
    return data;
  },

  async get(id: number): Promise<CentreDetailResponse> {
    const { data } = await apiClient.get<CentreDetailResponse>(`/api/group/centres/${id}`);
    return data;
  },

  async eligibleAgents(branchId: number): Promise<StaffRef[]> {
    const { data } = await apiClient.get<StaffRef[]>('/api/group/centres/eligible-agents', {
      params: { branchId },
    });
    return data;
  },

  async create(body: CentreCreateRequest): Promise<CentreDetailResponse> {
    const { data } = await apiClient.post<CentreDetailResponse>('/api/group/centres', body);
    return data;
  },

  async update(id: number, body: CentreUpdateRequest): Promise<CentreDetailResponse> {
    const { data } = await apiClient.put<CentreDetailResponse>(`/api/group/centres/${id}`, body);
    return data;
  },

  async changeStatus(id: number, status: CentreStatus, reason?: string): Promise<CentreDetailResponse> {
    const { data } = await apiClient.put<CentreDetailResponse>(`/api/group/centres/${id}/status`, {
      status,
      reason: reason || null,
    });
    return data;
  },

  async changeAgent(id: number, agentUserId: number, reason: string): Promise<CentreDetailResponse> {
    const { data } = await apiClient.post<CentreDetailResponse>(`/api/group/centres/${id}/agent`, {
      agentUserId,
      reason,
    });
    return data;
  },

  async addMember(id: number, memberId: number): Promise<CentreDetailResponse> {
    const { data } = await apiClient.post<CentreDetailResponse>(`/api/group/centres/${id}/members`, {
      memberId,
    });
    return data;
  },

  async removeMember(id: number, memberId: number, reason: string): Promise<CentreDetailResponse> {
    const { data } = await apiClient.post<CentreDetailResponse>(
      `/api/group/centres/${id}/members/${memberId}/remove`,
      { reason },
    );
    return data;
  },

  async setLeader(id: number, memberId: number | null): Promise<CentreDetailResponse> {
    const { data } = await apiClient.put<CentreDetailResponse>(`/api/group/centres/${id}/leader`, {
      memberId,
    });
    return data;
  },

  async listSizeRequests(params: {
    mineOnly?: boolean;
    status?: SizeRequestStatus;
    branchId?: number;
    centreId?: number;
    page?: number;
    size?: number;
  }): Promise<PageResponse<CentreSizeRequestRow>> {
    const { data } = await apiClient.get<PageResponse<CentreSizeRequestRow>>(
      '/api/group/centre-size-requests',
      { params },
    );
    return data;
  },

  async requestSizeIncrease(
    id: number,
    requestedSize: number,
    reason: string,
  ): Promise<CentreSizeRequestRow> {
    const { data } = await apiClient.post<CentreSizeRequestRow>(
      `/api/group/centres/${id}/size-requests`,
      { requestedSize, reason },
    );
    return data;
  },

  async approveSizeRequest(requestId: number, remarks?: string): Promise<CentreSizeRequestRow> {
    const { data } = await apiClient.post<CentreSizeRequestRow>(
      `/api/group/centre-size-requests/${requestId}/approve`,
      { remarks: remarks || null },
    );
    return data;
  },

  async rejectSizeRequest(requestId: number, remarks: string): Promise<CentreSizeRequestRow> {
    const { data } = await apiClient.post<CentreSizeRequestRow>(
      `/api/group/centre-size-requests/${requestId}/reject`,
      { remarks },
    );
    return data;
  },
};
