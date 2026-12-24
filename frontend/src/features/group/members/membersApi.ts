import { apiClient } from '../../../shared/api/client';
import type { FileViewLink } from '../../../shared/files/types';

export type MemberGender = 'MALE' | 'FEMALE' | 'OTHER';
export type MemberMaritalStatus = 'SINGLE' | 'MARRIED' | 'DIVORCED' | 'WIDOWED';
export type MemberStatus = 'ACTIVE' | 'INACTIVE' | 'BLACKLISTED';
export type MemberFileAppliesTo = 'MEMBER' | 'NOMINEE';

export interface NomineeResponse {
  id: number;
  name: string;
  relation: string;
  relationLabel: string;
  relationOther: string | null;
  fatherName: string | null;
  motherName: string | null;
  spouseName: string | null;
  dateOfBirth: string | null;
  gender: MemberGender | null;
  maritalStatus: MemberMaritalStatus | null;
  occupationDetails: string | null;
  phone: string | null;
  aadhaarNumber: string | null;
  panNumber: string | null;
  addressLine1: string | null;
  addressLine2: string | null;
  pincode: string | null;
}

export interface NomineeCreateRequest {
  name: string;
  relation: string;
  dateOfBirth: string;
  phone: string;
  aadhaarNumber: string;
  relationOther?: string | null;
  fatherName?: string | null;
  motherName?: string | null;
  spouseName?: string | null;
  gender?: MemberGender | null;
  maritalStatus?: MemberMaritalStatus | null;
  occupationDetails?: string | null;
  panNumber?: string | null;
  addressLine1?: string | null;
  addressLine2?: string | null;
  pincode?: string | null;
}

export interface NomineeUpdateRequest {
  name: string;
  relation: string;
  relationOther?: string | null;
  fatherName?: string | null;
  motherName?: string | null;
  spouseName?: string | null;
  dateOfBirth?: string | null;
  gender?: MemberGender | null;
  maritalStatus?: MemberMaritalStatus | null;
  occupationDetails?: string | null;
  phone?: string | null;
  addressLine1?: string | null;
  addressLine2?: string | null;
  pincode?: string | null;
}

export interface MemberListRow {
  id: number;
  memberNumber: string;
  name: string;
  phone: string | null;
  aadhaarNumber: string | null;
  branchName: string;
  status: MemberStatus;
  needsReview: boolean;
  activeLoans: number;
}

export interface MemberResponse {
  id: number;
  memberNumber: string;
  firstName: string;
  middleName: string | null;
  lastName: string | null;
  name: string;
  fatherName: string | null;
  motherName: string | null;
  spouseName: string | null;
  dateOfBirth: string | null;
  gender: MemberGender | null;
  maritalStatus: MemberMaritalStatus | null;
  religion: string | null;
  category: string | null;
  subCaste: string | null;
  phone: string | null;
  aadhaarNumber: string | null;
  panNumber: string | null;
  houseType: string | null;
  presentAddressLine1: string | null;
  presentAddressLine2: string | null;
  presentPincode: string | null;
  permanentAddressLine1: string | null;
  permanentAddressLine2: string | null;
  permanentPincode: string | null;
  yearsAtAddress: number | null;
  monthlyIncome: number | null;
  occupation: string | null;
  occupationLabel: string | null;
  occupationDetails: string | null;
  branchId: number;
  branchName: string | null;
  status: MemberStatus;
  statusReason: string | null;
  needsReview: boolean;
  version: number;
  createdAt: string;
  nominee: NomineeResponse | null;
}

export interface MemberSummary {
  id: number;
  memberNumber: string;
  name: string;
  phone: string | null;
  aadhaarNumber: string | null;
  branchId: number;
  branchName: string;
  status: MemberStatus;
  activeLoans: number;
  totalLoans: number;
}

export interface MemberLookupMatch {
  inScope: boolean;
  member: MemberSummary | null;
  memberNumber: string;
  branchName: string;
}

export interface MemberLookupResponse {
  found: boolean;
  matches: MemberLookupMatch[];
}

export interface MemberFileResponse {
  id: number;
  appliesTo: MemberFileAppliesTo;
  fileType: string;
  fileTypeLabel: string;
  nomineeId: number | null;
  fileName: string;
  contentType: string;
  sizeBytes: number;
  uploadedAt: string;
  uploadedByName: string | null;
  active: boolean;
  removedAt: string | null;
  removeReason: string | null;
}

export interface MemberLoanRow {
  loanId: number;
  loanNumber: string;
  branchName: string;
  status: string;
  principal: number;
  disbursedOn: string;
  endDate: string;
  totalDue: number;
  instalmentOutstanding: number;
}

export interface MemberProfileResponse {
  member: MemberResponse;
  files: MemberFileResponse[];
  loans: MemberLoanRow[];
}

export interface PageResponse<T> {
  content: T[];
  totalElements: number;
  totalPages: number;
  number: number;
  size: number;
}

export interface MemberCreateRequest {
  branchId: number;
  firstName: string;
  middleName?: string | null;
  lastName: string;
  fatherName?: string | null;
  motherName?: string | null;
  spouseName?: string | null;
  dateOfBirth: string;
  gender?: MemberGender | null;
  maritalStatus?: MemberMaritalStatus | null;
  religion?: string | null;
  category?: string | null;
  subCaste?: string | null;
  phone: string;
  aadhaarNumber: string;
  panNumber: string;
  houseType?: string | null;
  presentAddressLine1: string;
  presentAddressLine2?: string | null;
  presentPincode: string;
  permanentAddressLine1?: string | null;
  permanentAddressLine2?: string | null;
  permanentPincode?: string | null;
  yearsAtAddress?: number | null;
  monthlyIncome?: string | null;
  occupation?: string | null;
  occupationDetails?: string | null;
  nominee: NomineeCreateRequest;
}

export interface MemberUpdateRequest {
  version: number;
  middleName?: string | null;
  fatherName?: string | null;
  motherName?: string | null;
  spouseName?: string | null;
  gender?: MemberGender | null;
  maritalStatus?: MemberMaritalStatus | null;
  religion?: string | null;
  category?: string | null;
  subCaste?: string | null;
  houseType?: string | null;
  presentAddressLine1?: string | null;
  presentAddressLine2?: string | null;
  presentPincode?: string | null;
  permanentAddressLine1?: string | null;
  permanentAddressLine2?: string | null;
  permanentPincode?: string | null;
  yearsAtAddress?: number | null;
  monthlyIncome?: string | null;
  occupation?: string | null;
  occupationDetails?: string | null;
  nominee?: NomineeUpdateRequest | null;
}

export interface MemberIdentityRequest {
  version: number;
  firstName?: string | null;
  lastName?: string | null;
  clearLastName?: boolean;
  dateOfBirth?: string | null;
  aadhaarNumber?: string | null;
  phone?: string | null;
  panNumber?: string | null;
  clearPan?: boolean;
  nomineeAadhaarNumber?: string | null;
  nomineePanNumber?: string | null;
  clearNomineePan?: boolean;
  reason: string;
}

export interface MemberStatusRequest {
  version: number;
  status: MemberStatus;
  reason: string;
}

export interface LookupValueOption {
  id: number;
  code: string;
  label: string;
  active: boolean;
}

export const membersApi = {
  async list(params: {
    q?: string;
    branchId?: number | null;
    status?: MemberStatus[];
    needsReview?: boolean;
    page: number;
    size: number;
    sort?: string;
  }): Promise<PageResponse<MemberListRow>> {
    const query = new URLSearchParams();
    if (params.q) query.set('q', params.q);
    if (params.branchId != null) query.set('branchId', String(params.branchId));
    if (params.status && params.status.length > 0) query.set('status', params.status.join(','));
    if (params.needsReview !== undefined) query.set('needsReview', String(params.needsReview));
    query.set('page', String(params.page));
    query.set('size', String(params.size));
    if (params.sort) query.set('sort', params.sort);
    const res = await apiClient.get<PageResponse<MemberListRow>>(`/api/group/members?${query.toString()}`);
    return res.data;
  },

  async get(id: number): Promise<MemberResponse> {
    const res = await apiClient.get<MemberResponse>(`/api/group/members/${id}`);
    return res.data;
  },

  async profile(id: number): Promise<MemberProfileResponse> {
    const res = await apiClient.get<MemberProfileResponse>(`/api/group/members/${id}/profile`);
    return res.data;
  },

  async lookup(params: { aadhaar?: string; phone?: string }): Promise<MemberLookupResponse> {
    const query = new URLSearchParams();
    if (params.aadhaar) query.set('aadhaar', params.aadhaar);
    if (params.phone) query.set('phone', params.phone);
    const res = await apiClient.get<MemberLookupResponse>(`/api/group/members/lookup?${query.toString()}`);
    return res.data;
  },

  async create(body: MemberCreateRequest): Promise<MemberResponse> {
    const res = await apiClient.post<MemberResponse>('/api/group/members', body);
    return res.data;
  },

  async update(id: number, body: MemberUpdateRequest): Promise<MemberResponse> {
    const res = await apiClient.put<MemberResponse>(`/api/group/members/${id}`, body);
    return res.data;
  },

  async updateIdentity(id: number, body: MemberIdentityRequest): Promise<MemberResponse> {
    const res = await apiClient.put<MemberResponse>(`/api/group/members/${id}/identity`, body);
    return res.data;
  },

  async changeStatus(id: number, body: MemberStatusRequest): Promise<MemberResponse> {
    const res = await apiClient.put<MemberResponse>(`/api/group/members/${id}/status`, body);
    return res.data;
  },

  async listFiles(id: number, includeRemoved = false): Promise<MemberFileResponse[]> {
    const res = await apiClient.get<MemberFileResponse[]>(
      `/api/group/members/${id}/files?includeRemoved=${includeRemoved}`
    );
    return res.data;
  },

  async uploadFile(
    id: number,
    file: File,
    fileType: string,
    appliesTo: MemberFileAppliesTo = 'MEMBER'
  ): Promise<MemberFileResponse> {
    const form = new FormData();
    form.append('file', file);
    form.append('fileType', fileType);
    form.append('appliesTo', appliesTo);
    const res = await apiClient.post<MemberFileResponse>(`/api/group/members/${id}/files`, form, {
      headers: { 'Content-Type': 'multipart/form-data' },
    });
    return res.data;
  },

  async fileLink(id: number, fileId: number): Promise<FileViewLink> {
    const res = await apiClient.get<FileViewLink>(`/api/group/members/${id}/files/${fileId}/link`);
    return res.data;
  },

  async removeFile(id: number, fileId: number, reason: string): Promise<MemberFileResponse> {
    const res = await apiClient.post<MemberFileResponse>(`/api/group/members/${id}/files/${fileId}/remove`, {
      reason,
    });
    return res.data;
  },

  async lookups(typeCode: string): Promise<LookupValueOption[]> {
    const res = await apiClient.get<LookupValueOption[]>(`/api/lookups/${typeCode}`);
    return res.data;
  },
};
