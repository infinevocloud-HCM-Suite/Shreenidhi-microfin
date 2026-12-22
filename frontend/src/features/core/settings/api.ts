import { apiClient } from '../../../shared/api/client';

export type RateBasis = 'MONTHLY' | 'ANNUAL';
export type RepaymentFrequency = 'DAILY' | 'WEEKLY' | 'FORTNIGHTLY' | 'MONTHLY';
export type PenaltyRuleType = 'MONTHLY_FLAT' | 'PER_MISSED_INSTALMENT' | 'PER_DAY_SLAB' | 'NONE';
export type DocumentAppliesTo = 'APPLICANT' | 'GUARANTOR' | 'NOMINEE' | 'SHOP';
export type ValueType = 'INT' | 'DECIMAL' | 'TEXT' | 'BOOL' | 'DATE';

export interface ProductRangeDto {
  minAmount: number | string;
  maxAmount: number | string;
  tenuresMonths: number[];
}

export interface PenaltySlabDto {
  fromDay: number;
  toDay: number | null;
  amountPerDay: number | string | null;
  flatAmount: number | string | null;
}

export interface PenaltyRuleDto {
  ruleType: PenaltyRuleType;
  amount: number | string | null;
  graceDays: number;
  capAmount: number | string | null;
  capPercentOfEmi: number | string | null;
  stopAtEndDate: boolean;
  slabs: PenaltySlabDto[];
}

export interface ProductDocumentDto {
  stageCode: string;
  documentType: string;
  appliesTo: DocumentAppliesTo;
  mandatory: boolean;
}

export interface ProductResponse {
  id: number;
  loanType: 'BUSINESS' | 'GROUP';
  code: string;
  name: string;
  description: string | null;
  interestRate: number;
  rateBasis: RateBasis;
  interestMethod: 'FLAT';
  allowedFrequencies: RepaymentFrequency[];
  minAmount: number;
  maxAmount: number;
  processingFeePercent: number;
  feeGstPercent: number | null;
  graceDays: number;
  overdueAfterDays: number;
  npaAfterDays: number;
  backdateLimitDays: number;
  foreclosureRebateCapPercent: number;
  maxActiveLoansPerPerson: number;
  skipSundays: boolean;
  skipHolidays: boolean;
  allowRateOverride: boolean;
  effectiveFrom: string;
  isDefault: boolean;
  active: boolean;
  version: number;
  penalty: PenaltyRuleDto;
  ranges: ProductRangeDto[];
  documents: ProductDocumentDto[];
  updatedAt: string;
  updatedByName: string | null;
}

export interface ProductWritePayload {
  code: string;
  name: string;
  description: string | null;
  interestRate: string;
  rateBasis: RateBasis;
  interestMethod: 'FLAT';
  allowedFrequencies: RepaymentFrequency[];
  minAmount: string;
  maxAmount: string;
  processingFeePercent: string;
  feeGstPercent: string | null;
  graceDays: number;
  overdueAfterDays: number;
  npaAfterDays: number;
  backdateLimitDays: number;
  foreclosureRebateCapPercent?: string;
  maxActiveLoansPerPerson: number;
  skipSundays: boolean;
  skipHolidays: boolean;
  allowRateOverride: boolean;
  effectiveFrom: string;
  isDefault: boolean;
  active: boolean;
  version?: number;
  penalty: {
    ruleType: PenaltyRuleType;
    amount: string | null;
    graceDays: number;
    capAmount: string | null;
    capPercentOfEmi: string | null;
    stopAtEndDate: boolean;
    slabs: Array<{
      fromDay: number;
      toDay: number | null;
      amountPerDay: string | null;
      flatAmount: string | null;
    }>;
  };
  ranges: Array<{
    minAmount: string;
    maxAmount: string;
    tenuresMonths: number[];
  }>;
  documents: ProductDocumentDto[];
}

export interface AppSettingDto {
  key: string;
  value: string | null;
  valueType: ValueType;
  nullable: boolean;
  description: string;
  version: number;
}

export interface HolidayDto {
  id: number;
  date: string;
  name: string;
  stateId: number | null;
  stateName: string | null;
}

export interface FinancialYearDto {
  id: number;
  code: string;
  startDate: string;
  endDate: string;
  currentYear: boolean;
}

export interface LookupValueDto {
  id: number;
  code: string;
  label: string;
  sortOrder: number;
  active: boolean;
  version: number;
}

export interface LookupTypeDto {
  id: number;
  code: string;
  name: string;
  editable: boolean;
  values: LookupValueDto[];
}

export interface StageInfo {
  code: string;
  name: string;
  sortOrder: number;
  sendBackBarrier: boolean;
  permissionCode: string;
}

export interface SettingsHistoryEntry {
  at: string;
  userName: string;
  table: string;
  rowId: number;
  before: unknown;
  after: unknown;
}

export interface PageResponse<T> {
  content: T[];
  totalElements: number;
  totalPages: number;
  number: number;
  size: number;
}

export const settingsApi = {
  listProducts: (includeInactive = true) =>
    apiClient
      .get<ProductResponse[]>('/settings/products', { params: { includeInactive } })
      .then((r) => r.data),

  getProduct: (id: number) =>
    apiClient.get<ProductResponse>(`/settings/products/${id}`).then((r) => r.data),

  createProduct: (payload: ProductWritePayload) =>
    apiClient.post<ProductResponse>('/settings/products', payload).then((r) => r.data),

  updateProduct: (id: number, payload: ProductWritePayload) =>
    apiClient.put<ProductResponse>(`/settings/products/${id}`, payload).then((r) => r.data),

  listAppSettings: () =>
    apiClient.get<AppSettingDto[]>('/settings/app').then((r) => r.data),

  updateAppSetting: (key: string, value: string | null, version: number) =>
    apiClient
      .put<AppSettingDto>(`/settings/app/${encodeURIComponent(key)}`, { value, version })
      .then((r) => r.data),

  listHolidays: (year?: number) =>
    apiClient
      .get<HolidayDto[]>('/settings/holidays', { params: year ? { year } : undefined })
      .then((r) => r.data),

  addHoliday: (payload: { date: string; name: string; stateId: number | null }) =>
    apiClient.post<HolidayDto>('/settings/holidays', payload).then((r) => r.data),

  deleteHoliday: (id: number) =>
    apiClient.delete(`/settings/holidays/${id}`).then(() => undefined),

  listFinancialYears: () =>
    apiClient.get<FinancialYearDto[]>('/settings/financial-years').then((r) => r.data),

  addFinancialYear: (payload: { code: string; startDate: string; endDate: string }) =>
    apiClient.post<FinancialYearDto>('/settings/financial-years', payload).then((r) => r.data),

  setCurrentFinancialYear: (id: number) =>
    apiClient
      .put<FinancialYearDto>(`/settings/financial-years/${id}/current`)
      .then((r) => r.data),

  listLookups: () =>
    apiClient.get<LookupTypeDto[]>('/settings/lookups').then((r) => r.data),

  addLookupValue: (
    typeCode: string,
    payload: { code: string; label: string; sortOrder: number },
  ) =>
    apiClient
      .post<LookupValueDto>(`/settings/lookups/${encodeURIComponent(typeCode)}/values`, payload)
      .then((r) => r.data),

  updateLookupValue: (
    typeCode: string,
    id: number,
    payload: { label: string; sortOrder: number; active: boolean; version: number },
  ) =>
    apiClient
      .put<LookupValueDto>(
        `/settings/lookups/${encodeURIComponent(typeCode)}/values/${id}`,
        payload,
      )
      .then((r) => r.data),

  listHistory: (page = 0, size = 20) =>
    apiClient
      .get<PageResponse<SettingsHistoryEntry>>('/settings/history', { params: { page, size } })
      .then((r) => r.data),

  listStages: () =>
    apiClient.get<StageInfo[]>('/pipeline/stages').then((r) => r.data),
};
