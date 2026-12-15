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
  penaltyWaiveLimit?: number | null;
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
  penaltyWaiveLimit: number | null;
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
  penaltyWaiveLimit: number | null;
}

export interface RoleUpdateRequest {
  name: string;
  description: string | null;
  appliesTo: RoleLoanType;
  singleBranch: boolean;
  grants: GrantItem[];
  penaltyWaiveLimit: number | null;
}

export interface PhoneBarOption {
  key: string;
  labelKey: string;
  label: string;
  icon: string;
  permissionCode: string;
  loanType: RoleLoanType;
}

export interface RolePhoneBarView {
  roleId: number;
  itemKeys: string[];
  options: PhoneBarOption[];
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

  async getPhoneBar(id: number): Promise<RolePhoneBarView> {
    const response = await apiClient.get<RolePhoneBarView>(`/roles/${id}/phone-bar`);
    return response.data;
  },

  async putPhoneBar(id: number, itemKeys: string[]): Promise<RolePhoneBarView> {
    const response = await apiClient.put<RolePhoneBarView>(`/roles/${id}/phone-bar`, { itemKeys });
    return response.data;
  },
};

