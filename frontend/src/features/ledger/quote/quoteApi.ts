import { apiClient } from '../../../shared/api/client';
import type { RateBasis, RepaymentFrequency } from '../../core/settings/api';

export type RateSource = 'PRODUCT' | 'OVERRIDE';
export type InterestMethod = 'FLAT';

export interface ProductRangeDto {
  minAmount: number | string;
  maxAmount: number | string;
  tenuresMonths: number[];
}

export interface OfferedProduct {
  id: number;
  code: string;
  name: string;
  interestRate: number;
  rateBasis: RateBasis;
  allowedFrequencies: RepaymentFrequency[];
  minAmount: number;
  maxAmount: number;
  processingFeePercent: number;
  feeGstPercent: number | null;
  allowRateOverride: boolean;
  isDefault: boolean;
  ranges: ProductRangeDto[];
}

export interface QuoteRequest {
  productId: number;
  amount: number;
  tenureMonths: number;
  frequency?: RepaymentFrequency;
  interestRate?: number;
  rateBasis?: RateBasis;
  disbursedOn?: string;
  firstDueDate?: string;
  stateId?: number;
  includeRows?: boolean;
}

export interface ScheduleRow {
  seqNo: number;
  dueDate: string;
  principalDue: number;
  interestDue: number;
  amountDue: number;
}

export interface QuoteResponse {
  productId: number;
  productCode: string;
  principal: number;
  interestRate: number;
  rateBasis: RateBasis;
  rateSource: RateSource;
  interestMethod: InterestMethod;
  tenureMonths: number;
  frequency: RepaymentFrequency;
  disbursedOn: string;
  startDate: string;
  endDate: string;
  totalInterest: number;
  totalReceivable: number;
  instalmentCount: number;
  instalmentAmount: number;
  lastInstalmentAmount: number;
  firstDueDate: string;
  lastDueDate: string;
  rows?: ScheduleRow[];
}

export const quoteApi = {
  async listOfferedProducts(): Promise<OfferedProduct[]> {
    const response = await apiClient.get<OfferedProduct[]>('/products');
    return response.data;
  },

  async quote(body: QuoteRequest): Promise<QuoteResponse> {
    const response = await apiClient.post<QuoteResponse>('/loans/quote', body);
    return response.data;
  },
};

