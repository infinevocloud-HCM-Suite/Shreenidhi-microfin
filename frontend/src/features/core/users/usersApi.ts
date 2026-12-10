import { apiClient } from '../../../shared/api/client';
import type { LoanType, RoleLoanType } from '../../../shared/api/types';

export interface RoleRefItem {
  id: number;
  code: string;
  name: string;
  appliesTo: RoleLoanType;
  active: boolean;
}

export interface BranchRefItem {
  id: number;
  code: string;
  name: string;
  branchType: RoleLoanType;
  active: boolean;
  primary: boolean;
}

export interface UserSummary {
  id: number;
  username: string;
  displayName: string;
  employeeCode: string | null;
  designation: string | null;
  roleNames: string[];
  primaryBranchName: string | null;
  active: boolean;
  lastLoginAt: string | null;
}

export interface PageResponse<T> {
  content: T[];
  totalElements: number;
  totalPages: number;
  number: number;
  size: number;
}

export interface UserDetail {
  id: number;
  username: string;
  email: string | null;
  phoneMasked: string | null;
  firstName: string;
  lastName: string | null;
  employeeCode: string | null;
  designation: string | null;
  active: boolean;
  mustResetPassword: boolean;
  lockedUntil: string | null;
  lastLoginAt: string | null;
  roles: RoleRefItem[];
  branches: BranchRefItem[];
  primaryBranchId: number | null;
  workspaces: LoanType[];
}

export interface UserEditView {
  id: number;
  username: string;
  email: string | null;
  phone: string | null;
  firstName: string;
  lastName: string | null;
  employeeCode: string | null;
  designation: string | null;
  active: boolean;
  mustResetPassword: boolean;
  lockedUntil: string | null;
  lastLoginAt: string | null;
  roles: RoleRefItem[];
  branches: BranchRefItem[];
  primaryBranchId: number | null;
  workspaces: LoanType[];
}

export interface UserCreateRequest {
  username: string;
  email: string | null;
  phone: string | null;
  firstName: string;
  lastName: string | null;
  employeeCode: string | null;
  designation: string | null;
  roleIds: number[];
  branchIds: number[];
  primaryBranchId: number | null;
}

export interface UserUpdateRequest {
  email: string | null;
  phone: string | null;
  firstName: string;
  lastName: string | null;
  employeeCode: string | null;
  designation: string | null;
  roleIds: number[];
  branchIds: number[];
  primaryBranchId: number | null;
}

export interface UserCreated {
  user: UserDetail;
  temporaryPassword: string;
}

export interface UserFormOptions {
  roles: RoleRefItem[];
  branches: BranchRefItem[];
}

export interface SessionInfo {
  sessionId: string;
  clientKind: 'WEB' | 'APP';
  device: string | null;
  ip: string | null;
  startedAt: string;
  lastActiveAt: string;
  expiresAt: string;
  workspace: LoanType | null;
}

export interface TemporaryPasswordView {
  temporaryPassword: string;
}

export interface UserListParams {
  q?: string;
  branchId?: number;
  roleId?: number;
  active?: boolean;
  page: number;
  size: number;
}

export const usersApi = {
  async listUsers(params: UserListParams): Promise<PageResponse<UserSummary>> {
    const query: Record<string, string | number | boolean> = {
      page: params.page,
      size: params.size,
    };
    if (params.q && params.q.trim().length >= 2) {
      query.q = params.q.trim();
    }
    if (params.branchId !== undefined) {
      query.branchId = params.branchId;
    }
    if (params.roleId !== undefined) {
      query.roleId = params.roleId;
    }
    if (params.active !== undefined) {
      query.active = params.active;
    }
    const response = await apiClient.get<PageResponse<UserSummary>>('/users', { params: query });
    return response.data;
  },

  async getUser(id: number): Promise<UserDetail> {
    const response = await apiClient.get<UserDetail>(`/users/${id}`);
    return response.data;
  },

  async getUserForEdit(id: number): Promise<UserEditView> {
    const response = await apiClient.get<UserEditView>(`/users/${id}/edit`);
    return response.data;
  },

  async getFormOptions(): Promise<UserFormOptions> {
    const response = await apiClient.get<UserFormOptions>('/users/form-options');
    return response.data;
  },

  async createUser(body: UserCreateRequest): Promise<UserCreated> {
    const response = await apiClient.post<UserCreated>('/users', body);
    return response.data;
  },

  async updateUser(id: number, body: UserUpdateRequest): Promise<UserDetail> {
    const response = await apiClient.put<UserDetail>(`/users/${id}`, body);
    return response.data;
  },

  async deactivateUser(id: number, reason: string): Promise<UserDetail> {
    const response = await apiClient.post<UserDetail>(`/users/${id}/deactivate`, { reason });
    return response.data;
  },

  async activateUser(id: number): Promise<UserDetail> {
    const response = await apiClient.post<UserDetail>(`/users/${id}/activate`);
    return response.data;
  },

  async resetPassword(id: number): Promise<TemporaryPasswordView> {
    const response = await apiClient.post<TemporaryPasswordView>(`/users/${id}/password-reset`);
    return response.data;
  },

  async listSessions(id: number): Promise<SessionInfo[]> {
    const response = await apiClient.get<SessionInfo[]>(`/users/${id}/sessions`);
    return response.data;
  },

  async endSession(id: number, sessionId: string): Promise<void> {
    await apiClient.delete(`/users/${id}/sessions/${sessionId}`);
  },

  async endAllSessions(id: number): Promise<void> {
    await apiClient.delete(`/users/${id}/sessions`);
  },
};

