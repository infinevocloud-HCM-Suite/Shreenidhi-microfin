import { apiClient } from '../../../shared/api/client';
import type {
  BranchView,
  LocationOptions,
  PageResponse,
  RegionView,
  RoleLoanType,
  StateView,
} from '../../../shared/api/types';

export interface StateRequest {
  code: string;
  name: string;
}

export interface StateUpdateRequest {
  name: string;
}

export interface RegionRequest {
  code: string;
  name: string;
  stateId: number;
}

export interface RegionUpdateRequest {
  name: string;
  stateId: number;
}

export interface BranchRequest {
  code: string;
  name: string;
  regionId: number;
  branchType: RoleLoanType;
  address: string | null;
  phone: string | null;
  receiptPrefix: string | null;
}

export interface BranchUpdateRequest {
  name: string;
  regionId: number;
  branchType: RoleLoanType;
  address: string | null;
  phone: string | null;
  receiptPrefix: string | null;
}

export interface StateListParams {
  q?: string;
  active?: boolean;
  page?: number;
  size?: number;
}

export interface RegionListParams {
  q?: string;
  stateId?: number;
  active?: boolean;
  page?: number;
  size?: number;
}

export interface BranchListParams {
  q?: string;
  stateId?: number;
  regionId?: number;
  branchType?: RoleLoanType;
  active?: boolean;
  page?: number;
  size?: number;
}

export const locationsApi = {
  async getOptions(): Promise<LocationOptions> {
    const res = await apiClient.get<LocationOptions>('/locations/options');
    return res.data;
  },

  async listStates(params: StateListParams): Promise<PageResponse<StateView>> {
    const res = await apiClient.get<PageResponse<StateView>>('/states', { params });
    return res.data;
  },

  async getState(id: number): Promise<StateView> {
    const res = await apiClient.get<StateView>(`/states/${id}`);
    return res.data;
  },

  async createState(payload: StateRequest): Promise<StateView> {
    const res = await apiClient.post<StateView>('/states', payload);
    return res.data;
  },

  async updateState(id: number, payload: StateUpdateRequest): Promise<StateView> {
    const res = await apiClient.put<StateView>(`/states/${id}`, payload);
    return res.data;
  },

  async deactivateState(id: number): Promise<StateView> {
    const res = await apiClient.post<StateView>(`/states/${id}/deactivate`);
    return res.data;
  },

  async activateState(id: number): Promise<StateView> {
    const res = await apiClient.post<StateView>(`/states/${id}/activate`);
    return res.data;
  },

  async listRegions(params: RegionListParams): Promise<PageResponse<RegionView>> {
    const res = await apiClient.get<PageResponse<RegionView>>('/regions', { params });
    return res.data;
  },

  async getRegion(id: number): Promise<RegionView> {
    const res = await apiClient.get<RegionView>(`/regions/${id}`);
    return res.data;
  },

  async createRegion(payload: RegionRequest): Promise<RegionView> {
    const res = await apiClient.post<RegionView>('/regions', payload);
    return res.data;
  },

  async updateRegion(id: number, payload: RegionUpdateRequest): Promise<RegionView> {
    const res = await apiClient.put<RegionView>(`/regions/${id}`, payload);
    return res.data;
  },

  async deactivateRegion(id: number): Promise<RegionView> {
    const res = await apiClient.post<RegionView>(`/regions/${id}/deactivate`);
    return res.data;
  },

  async activateRegion(id: number): Promise<RegionView> {
    const res = await apiClient.post<RegionView>(`/regions/${id}/activate`);
    return res.data;
  },

  async listBranches(params: BranchListParams): Promise<PageResponse<BranchView>> {
    const res = await apiClient.get<PageResponse<BranchView>>('/branches', { params });
    return res.data;
  },

  async getBranch(id: number): Promise<BranchView> {
    const res = await apiClient.get<BranchView>(`/branches/${id}`);
    return res.data;
  },

  async createBranch(payload: BranchRequest): Promise<BranchView> {
    const res = await apiClient.post<BranchView>('/branches', payload);
    return res.data;
  },

  async updateBranch(id: number, payload: BranchUpdateRequest): Promise<BranchView> {
    const res = await apiClient.put<BranchView>(`/branches/${id}`, payload);
    return res.data;
  },

  async deactivateBranch(id: number): Promise<BranchView> {
    const res = await apiClient.post<BranchView>(`/branches/${id}/deactivate`);
    return res.data;
  },

  async activateBranch(id: number): Promise<BranchView> {
    const res = await apiClient.post<BranchView>(`/branches/${id}/activate`);
    return res.data;
  },
};
