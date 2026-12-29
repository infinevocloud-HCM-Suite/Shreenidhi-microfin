import { apiClient } from '../../../shared/api/client';
import type { FileViewLink } from '../../../shared/files/types';
import type { PageResponse } from '../../../shared/api/types';
import type {
  ApplicationFileSource,
  ApplicationFileView,
  ApplicationStatus,
  BusinessApplicationCreateRequest,
  BusinessApplicationDetail,
  BusinessApplicationListRow,
  BusinessApplicationUpdateRequest,
  DisbursementRequest,
  DisbursementResponse,
  DisbursementView,
  DocumentAppliesTo,
  DocumentVerifyRequest,
  FeeActionRequest,
  FeeView,
  ShopVerificationRequest,
  ShopVerificationView,
  StageEventView,
  StageInfo,
  StageStatus,
  StageView,
  TeleVerificationRequest,
  VerificationSummary,
} from './types';

export interface ApplicationListParams {
  stage?: string;
  stageStatus?: StageStatus;
  status?: ApplicationStatus;
  branchId?: number;
  customerId?: number;
  q?: string;
  from?: string;
  to?: string;
  page?: number;
  size?: number;
  sort?: string;
}

export interface ProductOption {
  id: number;
  code: string;
  name: string;
  active: boolean;
  defaultProduct: boolean;
  minAmount: number;
  maxAmount: number;
  interestRate: number;
  rateBasis: 'MONTHLY' | 'ANNUAL';
  allowRateOverride: boolean;
  repaymentFrequencies: Array<'DAILY' | 'WEEKLY' | 'FORTNIGHTLY' | 'MONTHLY'>;
  ranges: Array<{
    minAmount: number;
    maxAmount: number;
    allowedTenuresMonths: number[];
  }>;
}

export interface LookupValueDto {
  code: string;
  label: string;
  active: boolean;
}

export interface EligibleAgentDto {
  userId: number;
  username: string;
  displayName: string;
  branchId: number;
  branchName: string;
  activeLoansCount: number;
}

export const pipelineApi = {
  async stages(): Promise<StageInfo[]> {
    const res = await apiClient.get<StageInfo[]>('/pipeline/stages');
    return res.data;
  },

  async list(params: ApplicationListParams): Promise<PageResponse<BusinessApplicationListRow>> {
    const res = await apiClient.get<PageResponse<BusinessApplicationListRow>>('/business/applications', {
      params,
    });
    return res.data;
  },

  async get(id: number): Promise<BusinessApplicationDetail> {
    const res = await apiClient.get<BusinessApplicationDetail>(`/business/applications/${id}`);
    return res.data;
  },

  async create(req: BusinessApplicationCreateRequest): Promise<BusinessApplicationDetail> {
    const res = await apiClient.post<BusinessApplicationDetail>('/business/applications', req);
    return res.data;
  },

  async update(id: number, req: BusinessApplicationUpdateRequest): Promise<BusinessApplicationDetail> {
    const res = await apiClient.put<BusinessApplicationDetail>(`/business/applications/${id}`, req);
    return res.data;
  },

  async history(id: number): Promise<StageEventView[]> {
    const res = await apiClient.get<StageEventView[]>(`/pipeline/applications/${id}/history`);
    return res.data;
  },

  async sendBack(
    id: number,
    req: { expectedStage: string; toStage: string; reason: string }
  ): Promise<StageView> {
    const res = await apiClient.post<StageView>(`/pipeline/applications/${id}/send-back`, req);
    return res.data;
  },

  async reject(
    id: number,
    req: { expectedStage: string; reason: string }
  ): Promise<StageView> {
    const res = await apiClient.post<StageView>(`/pipeline/applications/${id}/reject`, req);
    return res.data;
  },

  async uploadFile(
    id: number,
    appliesTo: DocumentAppliesTo,
    fileType: string,
    file: File,
    guarantorId?: number
  ): Promise<ApplicationFileView> {
    const form = new FormData();
    form.append('appliesTo', appliesTo);
    form.append('fileType', fileType);
    if (guarantorId != null) {
      form.append('guarantorId', String(guarantorId));
    }
    form.append('file', file);
    const res = await apiClient.post<ApplicationFileView>(`/business/applications/${id}/files`, form, {
      headers: { 'Content-Type': 'multipart/form-data' },
    });
    return res.data;
  },

  async fileLink(
    id: number,
    fileId: number,
    source: ApplicationFileSource = 'APPLICATION_FILE'
  ): Promise<FileViewLink> {
    const res = await apiClient.get<FileViewLink>(`/business/applications/${id}/files/${fileId}/link`, {
      params: { source },
    });
    return res.data;
  },

  async removeFile(id: number, fileId: number, reason: string): Promise<ApplicationFileView> {
    const res = await apiClient.post<ApplicationFileView>(
      `/business/applications/${id}/files/${fileId}/remove`,
      { reason }
    );
    return res.data;
  },

  async getVerification(id: number): Promise<VerificationSummary> {
    const res = await apiClient.get<VerificationSummary>(`/business/applications/${id}/verification`);
    return res.data;
  },

  async verifyDocuments(id: number, req: DocumentVerifyRequest): Promise<BusinessApplicationDetail> {
    const res = await apiClient.post<BusinessApplicationDetail>(
      `/business/applications/${id}/documents/verify`,
      req
    );
    return res.data;
  },

  async recordTeleVerification(id: number, req: TeleVerificationRequest): Promise<VerificationSummary> {
    const res = await apiClient.post<VerificationSummary>(
      `/business/applications/${id}/tele-verification`,
      req
    );
    return res.data;
  },

  async getFee(id: number): Promise<FeeView> {
    const res = await apiClient.get<FeeView>(`/business/applications/${id}/fee`);
    return res.data;
  },

  async actFee(id: number, req: FeeActionRequest): Promise<FeeView> {
    const res = await apiClient.post<FeeView>(`/business/applications/${id}/fee`, req);
    return res.data;
  },

  async getShopVerification(id: number): Promise<ShopVerificationView> {
    const res = await apiClient.get<ShopVerificationView>(
      `/business/applications/${id}/shop-verification`
    );
    return res.data;
  },

  async recordShopVerification(
    id: number,
    req: ShopVerificationRequest
  ): Promise<ShopVerificationView> {
    const res = await apiClient.post<ShopVerificationView>(
      `/business/applications/${id}/shop-verification`,
      req
    );
    return res.data;
  },

  async getDisbursement(id: number): Promise<DisbursementView> {
    const res = await apiClient.get<DisbursementView>(`/business/applications/${id}/disbursement`);
    return res.data;
  },

  async disburse(id: number, req: DisbursementRequest): Promise<DisbursementResponse> {
    const res = await apiClient.post<DisbursementResponse>(
      `/business/applications/${id}/disbursement`,
      req
    );
    return res.data;
  },

  async listProducts(): Promise<ProductOption[]> {
    const res = await apiClient.get<ProductOption[]>('/settings/products', {
      params: { includeInactive: false },
    });
    return res.data;
  },

  async lookupValues(typeCode: string): Promise<LookupValueDto[]> {
    const res = await apiClient.get<LookupValueDto[]>(`/lookups/${typeCode}`);
    return res.data.filter((v) => v.active);
  },

  async eligibleAgents(branchId: number): Promise<EligibleAgentDto[]> {
    const res = await apiClient.get<EligibleAgentDto[]>('/business/agent-assignments/eligible-agents', {
      params: { branchId },
    });
    return res.data;
  },
};
