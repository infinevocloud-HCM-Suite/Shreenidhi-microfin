import { apiClient } from '../../shared/api/client';

export interface PortfolioCards {
  asOf: string;
  activeLoans: number;
  inTenure: number;
  tenureOver: number;
  fundsDeployed: number;
  outstanding: number;
  outstandingPrincipal: number;
  outstandingInterest: number;
  overdueAmount: number;
  overdueLoans: number;
  penaltyDue: number;
  scopeEmpty: boolean;
}

export interface CollectionCards {
  from: string;
  to: string;
  scopeEmpty: boolean;
  expected: number;
  collected: number;
  penaltyCollected: number;
  totalCollected: number;
  efficiencyPercent: number | null;
  overdueAtEnd: number;
  loansDue: number;
  loansCollected: number;
  loansPending: number;
  receipts: number;
}

export interface StageCount {
  stageCode: string;
  stageName: string;
  count: number;
}

export interface PipelineCards {
  from: string;
  to: string;
  scopeEmpty: boolean;
  pendingByStage: StageCount[];
  submitted: number;
  rejected: number;
  disbursedCount: number;
  disbursedAmount: number;
}

export interface DashboardFilterParams {
  from?: string;
  to?: string;
  branchId?: number;
}

export const dashboardApi = {
  async portfolio(branchId?: number): Promise<PortfolioCards> {
    const res = await apiClient.get<PortfolioCards>('/dashboard/portfolio', {
      params: branchId !== undefined ? { branchId } : undefined,
      suppressForbiddenNotification: true,
    });
    return res.data;
  },

  async collection(params: DashboardFilterParams): Promise<CollectionCards> {
    const res = await apiClient.get<CollectionCards>('/dashboard/collection', {
      params: cleanParams(params),
      suppressForbiddenNotification: true,
    });
    return res.data;
  },

  async pipeline(params: DashboardFilterParams): Promise<PipelineCards> {
    const res = await apiClient.get<PipelineCards>('/dashboard/pipeline', {
      params: cleanParams(params),
      suppressForbiddenNotification: true,
    });
    return res.data;
  },
};

function cleanParams(params: DashboardFilterParams): Record<string, string | number> {
  const cleaned: Record<string, string | number> = {};
  if (params.from) cleaned.from = params.from;
  if (params.to) cleaned.to = params.to;
  if (params.branchId !== undefined) cleaned.branchId = params.branchId;
  return cleaned;
}

export function isSectionForbidden(err: { status: number; code: string } | null): boolean {
  return err !== null && err.status === 403 && err.code !== 'SCOPE_NOT_ALLOWED';
}
