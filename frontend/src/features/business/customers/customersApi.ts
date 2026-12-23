import { apiClient } from '../../../shared/api/client';
import type { FileViewLink } from '../../../shared/files/types';

export type Gender = 'MALE' | 'FEMALE' | 'OTHER';
export type MaritalStatus = 'SINGLE' | 'MARRIED' | 'DIVORCED' | 'WIDOWED';
export type CustomerStatus = 'ACTIVE' | 'INACTIVE' | 'BLACKLISTED';

export interface CustomerListRow {
  id: number;
  customerNumber: string;
  name: string;
  phone: string | null;
  aadhaarNumber: string | null;
  branchName: string;
  status: CustomerStatus;
  needsReview: boolean;
  activeLoans: number;
}

export interface CustomerResponse {
  id: number;
  customerNumber: string;
  name: string;
  gender: Gender | null;
  maritalStatus: MaritalStatus | null;
  dateOfBirth: string | null;
  phone: string | null;
  email: string | null;
  address: string | null;
  district: string | null;
  stateId: number | null;
  stateName: string | null;
  pincode: string | null;
  aadhaarNumber: string | null;
  panNumber: string | null;
  businessName: string | null;
  businessType: string | null;
  businessTypeLabel: string | null;
  branchId: number;
  branchName: string | null;
  status: CustomerStatus;
  statusReason: string | null;
  needsReview: boolean;
  version: number;
  createdAt: string;
}

export interface CustomerSummary {
  id: number;
  customerNumber: string;
  name: string;
  phone: string | null;
  aadhaarNumber: string | null;
  branchId: number;
  branchName: string;
  status: CustomerStatus;
  activeLoans: number;
  totalLoans: number;
}

export interface CustomerLookupResponse {
  found: boolean;
  inScope: boolean | null;
  customer: CustomerSummary | null;
  customerNumber: string | null;
  branchName: string | null;
}

export interface CustomerFileResponse {
  id: number;
  fileType: string;
  fileTypeLabel: string;
  fileName: string;
  contentType: string;
  sizeBytes: number;
  uploadedAt: string;
  uploadedByName: string;
  active: boolean;
  removedAt: string | null;
  removeReason: string | null;
}

export interface CustomerLoanRow {
  loanId: number;
  loanNumber: string;
  branchName: string;
  status: string;
  principal: number;
  disbursedOn: string;
  endDate: string;
  agentName: string | null;
  totalDue: number;
  instalmentOutstanding: number;
}

export interface CustomerApplicationRow {
  id: number;
  applicationNumber: string;
  productName: string;
  requestedAmount: number;
  currentStage: string | null;
  stageStatus: string;
  status: string;
  appliedOn: string;
}

export interface CustomerGuaranteeRow {
  applicationId: number;
  applicationNumber: string;
  borrowerName: string;
  seqNo: number;
  status: string;
  currentStage: string | null;
  appliedOn: string;
}

export interface CustomerProfileResponse {
  customer: CustomerResponse;
  files: CustomerFileResponse[];
  loans: CustomerLoanRow[];
  applications: CustomerApplicationRow[];
  guarantees: CustomerGuaranteeRow[];
}

export interface PageResponse<T> {
  content: T[];
  totalElements: number;
  totalPages: number;
  number: number;
  size: number;
}

export interface CustomerCreateRequest {
  branchId: number;
  name: string;
  gender: Gender;
  maritalStatus: MaritalStatus;
  dateOfBirth: string;
  phone: string;
  email: string | null;
  address: string;
  district: string;
  stateId: number;
  pincode: string;
  aadhaarNumber: string;
  panNumber: string;
  businessName: string | null;
  businessType: string | null;
}

export interface CustomerUpdateRequest {
  version: number;
  gender: Gender;
  maritalStatus: MaritalStatus;
  email: string | null;
  address: string;
  district: string;
  stateId: number;
  pincode: string;
  businessName: string | null;
  businessType: string | null;
}

export interface CustomerIdentityRequest {
  version: number;
  name?: string | null;
  dateOfBirth?: string | null;
  aadhaarNumber?: string | null;
  phone?: string | null;
  panNumber?: string | null;
  reason: string;
}

export interface CustomerStatusRequest {
  version: number;
  status: CustomerStatus;
  reason: string;
}

export interface StateOption {
  id: number;
  code: string;
  name: string;
}

export interface LookupValueOption {
  id: number;
  code: string;
  label: string;
  active: boolean;
}

export interface LoanReceiptSummary {
  id: number;
  receiptNumber: string;
  receiptDate: string;
  amount: number;
  mode: string;
  status: string;
}

export const CUSTOMER_FILE_TYPES = [
  'PHOTO',
  'AADHAAR',
  'PAN',
  'ADDRESS_PROOF',
  'SIGNATURE',
  'BANK_STATEMENT',
  'CHEQUE',
  'OTHER',
] as const;

export const customersApi = {
  async list(params: {
    q?: string;
    branchId?: number | null;
    status?: CustomerStatus | null;
    needsReview?: boolean | null;
    page?: number;
    size?: number;
    sort?: string;
  }): Promise<PageResponse<CustomerListRow>> {
    const query: Record<string, string | number | boolean> = {
      page: params.page ?? 0,
      size: params.size ?? 20,
      sort: params.sort ?? 'name',
    };
    if (params.q) query.q = params.q;
    if (params.branchId != null) query.branchId = params.branchId;
    if (params.status) query.status = params.status;
    if (params.needsReview != null) query.needsReview = params.needsReview;
    const res = await apiClient.get<PageResponse<CustomerListRow>>('/business/customers', { params: query });
    return res.data;
  },

  async get(id: number): Promise<CustomerResponse> {
    const res = await apiClient.get<CustomerResponse>(`/business/customers/${id}`);
    return res.data;
  },

  async create(payload: CustomerCreateRequest): Promise<CustomerResponse> {
    const res = await apiClient.post<CustomerResponse>('/business/customers', payload);
    return res.data;
  },

  async update(id: number, payload: CustomerUpdateRequest): Promise<CustomerResponse> {
    const res = await apiClient.put<CustomerResponse>(`/business/customers/${id}`, payload);
    return res.data;
  },

  async updateIdentity(id: number, payload: CustomerIdentityRequest): Promise<CustomerResponse> {
    const res = await apiClient.put<CustomerResponse>(`/business/customers/${id}/identity`, payload);
    return res.data;
  },

  async changeStatus(id: number, payload: CustomerStatusRequest): Promise<CustomerResponse> {
    const res = await apiClient.put<CustomerResponse>(`/business/customers/${id}/status`, payload);
    return res.data;
  },

  async lookup(params: { aadhaar?: string; phone?: string }): Promise<CustomerLookupResponse> {
    const res = await apiClient.get<CustomerLookupResponse>('/business/customers/lookup', { params });
    return res.data;
  },

  async profile(id: number): Promise<CustomerProfileResponse> {
    const res = await apiClient.get<CustomerProfileResponse>(`/business/customers/${id}/profile`);
    return res.data;
  },

  async listFiles(id: number, includeRemoved: boolean): Promise<CustomerFileResponse[]> {
    const res = await apiClient.get<CustomerFileResponse[]>(`/business/customers/${id}/files`, {
      params: { includeRemoved },
    });
    return res.data;
  },

  async uploadFile(id: number, fileType: string, file: File): Promise<CustomerFileResponse> {
    const form = new FormData();
    form.append('fileType', fileType);
    form.append('file', file);
    const res = await apiClient.post<CustomerFileResponse>(`/business/customers/${id}/files`, form, {
      headers: { 'Content-Type': 'multipart/form-data' },
    });
    return res.data;
  },

  async fileLink(id: number, fileId: number): Promise<FileViewLink> {
    const res = await apiClient.get<FileViewLink>(`/business/customers/${id}/files/${fileId}/link`);
    return res.data;
  },

  async removeFile(id: number, fileId: number, reason: string): Promise<CustomerFileResponse> {
    const res = await apiClient.post<CustomerFileResponse>(
      `/business/customers/${id}/files/${fileId}/remove`,
      { reason }
    );
    return res.data;
  },

  async getStates(): Promise<StateOption[]> {
    const res = await apiClient.get<{ states: StateOption[] }>('/locations/options');
    return res.data.states ?? [];
  },

  async getBusinessTypes(): Promise<LookupValueOption[]> {
    const res = await apiClient.get<LookupValueOption[]>('/lookups/BUSINESS_TYPE');
    return res.data ?? [];
  },

  async getLoanReceipts(loanId: number): Promise<LoanReceiptSummary[]> {
    const res = await apiClient.get<LoanReceiptSummary[]>(`/loans/${loanId}/receipts`);
    return res.data ?? [];
  },
};
