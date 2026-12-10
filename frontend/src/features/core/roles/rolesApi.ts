import { apiClient } from '../../../shared/api/client';
import type { RoleLoanType } from '../../../shared/api/types';

export type PermissionKind = 'MENU' | 'SCREEN' | 'BUTTON' | 'API';
export type DataScope = 'OWN' | 'BRANCH' | 'ALL';

export interface PermissionNode {
  code: string;
  kind: PermissionKind;
  label: string;
  loanType: RoleLoanType;
  sortOrder: number;
  scopeApplies: boolean;
  children: PermissionNode[];
}

export interface GrantItem {
  code: string;
  dataScope: DataScope;
}

export interface RoleSummary {
  id: number;
  code: string;
  name: string;
  appliesTo: RoleLoanType;
  systemRole: boolean;
  singleBranch: boolean;
  active: boolean;
  activeUserCount: number;
  grantCount: number;
}

export interface RoleDetail {
  id: number;
  code: string;
  name: string;
  description: string | null;
  appliesTo: RoleLoanType;
  systemRole: boolean;
  singleBranch: boolean;
  active: boolean;
  grants: GrantItem[];
  updatedAt: string | null;
}

export interface RoleCreateRequest {
  code: string;
  name: string;
  description: string | null;
  appliesTo: RoleLoanType;
  singleBranch: boolean;
  grants: GrantItem[];
}

export interface RoleUpdateRequest {
  name: string;
  description: string | null;
  appliesTo: RoleLoanType;
  singleBranch: boolean;
  grants: GrantItem[];
}

export const rolesApi = {
  async listRoles(): Promise<RoleSummary[]> {
    const response = await apiClient.get<RoleSummary[]>('/roles');
    return response.data;
  },

  async getRole(id: number): Promise<RoleDetail> {
    const response = await apiClient.get<RoleDetail>(`/roles/${id}`);
    return response.data;
  },

  async createRole(body: RoleCreateRequest): Promise<RoleDetail> {
    const response = await apiClient.post<RoleDetail>('/roles', body);
    return response.data;
  },

  async updateRole(id: number, body: RoleUpdateRequest): Promise<RoleDetail> {
    const response = await apiClient.put<RoleDetail>(`/roles/${id}`, body);
    return response.data;
  },

  async deactivateRole(id: number): Promise<RoleDetail> {
    const response = await apiClient.post<RoleDetail>(`/roles/${id}/deactivate`);
    return response.data;
  },

  async activateRole(id: number): Promise<RoleDetail> {
    const response = await apiClient.post<RoleDetail>(`/roles/${id}/activate`);
    return response.data;
  },

  async getPermissions(): Promise<PermissionNode[]> {
    const response = await apiClient.get<PermissionNode[]>('/permissions');
    return response.data;
  },
};

