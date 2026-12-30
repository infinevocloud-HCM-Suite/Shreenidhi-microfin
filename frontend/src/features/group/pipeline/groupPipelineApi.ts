import { apiClient } from '../../../shared/api/client';
import type { PageResponse } from '../../../shared/api/types';
import type { FileViewLink } from '../../../shared/files/types';
import type { ApplicationListParams, ProductOption } from '../../business/pipeline/pipelineApi';
import type {
  GroupApplicationCreateRequest,
  GroupApplicationDetail,
  GroupApplicationListRow,
  GroupApplicationUpdateRequest,
  GroupDocumentVerifyRequest,
  GroupDocumentView,
  GroupDisbursementRequest,
  GroupDisbursementResponse,
  GroupDisbursementView,
  GroupFeeActionRequest,
  GroupFeeView,
  GroupTeleVerificationRequest,
  GroupTeleVerificationView,
} from './types';

export const groupPipelineApi = {
  async list(params: ApplicationListParams): Promise<PageResponse<GroupApplicationListRow>> {
    const res = await apiClient.get<PageResponse<GroupApplicationListRow>>('/group/applications', {
      params,
    });
    return res.data;
  },

  async get(id: number): Promise<GroupApplicationDetail> {
    const res = await apiClient.get<GroupApplicationDetail>(`/group/applications/${id}`);
    return res.data;
  },

  async create(body: GroupApplicationCreateRequest): Promise<GroupApplicationDetail> {
    const res = await apiClient.post<GroupApplicationDetail>('/group/applications', body);
    return res.data;
  },

  async update(id: number, body: GroupApplicationUpdateRequest): Promise<GroupApplicationDetail> {
    const res = await apiClient.put<GroupApplicationDetail>(`/group/applications/${id}`, body);
    return res.data;
  },

  async submit(id: number): Promise<GroupApplicationDetail> {
    const res = await apiClient.post<GroupApplicationDetail>(`/group/applications/${id}/submit`);
    return res.data;
  },

  async fileLink(applicationId: number, memberFileId: number): Promise<FileViewLink> {
    const res = await apiClient.get<FileViewLink>(
      `/group/applications/${applicationId}/files/${memberFileId}/link`
    );
    return res.data;
  },

  async documents(applicationId: number): Promise<GroupDocumentView[]> {
    const res = await apiClient.get<GroupDocumentView[]>(
      `/group/applications/${applicationId}/documents`
    );
    return res.data;
  },

  async verifyDocuments(
    applicationId: number,
    body: GroupDocumentVerifyRequest
  ): Promise<GroupApplicationDetail> {
    const res = await apiClient.post<GroupApplicationDetail>(
      `/group/applications/${applicationId}/documents/verify`,
      body
    );
    return res.data;
  },

  async getTeleVerification(applicationId: number): Promise<GroupTeleVerificationView> {
    const res = await apiClient.get<GroupTeleVerificationView>(
      `/group/applications/${applicationId}/tele-verification`
    );
    return res.data;
  },

  async actTeleVerification(
    applicationId: number,
    body: GroupTeleVerificationRequest
  ): Promise<GroupTeleVerificationView> {
    const res = await apiClient.post<GroupTeleVerificationView>(
      `/group/applications/${applicationId}/tele-verification`,
      body
    );
    return res.data;
  },

  async products(): Promise<ProductOption[]> {
    const res = await apiClient.get<ProductOption[]>('/products', {
      params: { loanType: 'GROUP', active: true },
    });
    return res.data;
  },

  async getFee(applicationId: number): Promise<GroupFeeView> {
    const res = await apiClient.get<GroupFeeView>(`/group/applications/${applicationId}/fee`);
    return res.data;
  },

  async actFee(applicationId: number, body: GroupFeeActionRequest): Promise<GroupFeeView> {
    const res = await apiClient.post<GroupFeeView>(`/group/applications/${applicationId}/fee`, body);
    return res.data;
  },

  async getDisbursement(applicationId: number): Promise<GroupDisbursementView> {
    const res = await apiClient.get<GroupDisbursementView>(
      `/group/applications/${applicationId}/disbursement`
    );
    return res.data;
  },

  async disburse(
    applicationId: number,
    body: GroupDisbursementRequest
  ): Promise<GroupDisbursementResponse> {
    const res = await apiClient.post<GroupDisbursementResponse>(
      `/group/applications/${applicationId}/disbursement`,
      body
    );
    return res.data;
  },
};
