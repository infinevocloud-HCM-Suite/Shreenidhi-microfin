import { apiClient, toApiErrorAsync } from '../../shared/api/client';

export type ExportFormat = 'XLSX' | 'PDF';
export type ReportCode =
  | 'LOAN_REPORT'
  | 'DAILY_COLLECTION'
  | 'OVERDUE_EMI'
  | 'AGENT_EFFICIENCY'
  | 'LOAN_ACCOUNTS'
  | 'LOAN_STATEMENT'
  | 'PERIOD_DUE'
  | 'AUDITOR_JOURNAL'
  | 'AUDITOR_TRIAL_BALANCE'
  | 'AUDITOR_LOAN_STATEMENTS';

export interface AuditorExportSummary {
  from: string;
  to: string;
  asOf: string;
  journalLineCount: number;
  trialBalanceAccountCount: number;
  trialBalanceBalanced: boolean;
  trialBalanceDifference: number;
  loanCount: number;
  receiptCount: number;
  chargeCount: number;
}

export type SchedulableReportCode =
  | 'LOAN_REPORT'
  | 'DAILY_COLLECTION'
  | 'OVERDUE_EMI'
  | 'AGENT_EFFICIENCY';

export type ScheduleFrequency = 'DAILY' | 'WEEKLY' | 'MONTHLY';
export type SchedulePeriod =
  | 'RUN_DATE'
  | 'PREVIOUS_DAY'
  | 'MONTH_TO_DATE'
  | 'PREVIOUS_MONTH'
  | 'PREVIOUS_7_DAYS';

export type DailyCollectionSheetKey =
  | 'LOAN_DETAILS'
  | 'MONTHLY_DUES'
  | 'DEFAULTERS_TILL_DATE'
  | 'PREVIOUS_MONTHS';

export interface LoanReportRow {
  loanId: number;
  loanNumber: string;
  borrowerName: string;
  branchName: string;
  productName: string;
  disbursedOn: string;
  disbursed: number;
  paid: number;
  outstanding: number;
  penaltyCharged: number;
  penaltyPaid: number;
  penaltyDue: number;
  overdue: number;
  advance: number;
  daysOverdue: number;
  status: string;
  migrated: boolean;
}

export interface LoanReportResponse {
  rows: LoanReportRow[];
  page: number;
  size: number;
  totalRows: number;
  totals: {
    disbursed: number;
    paid: number;
    outstanding: number;
    penaltyDue: number;
    overdue: number;
    advance: number;
  };
}

export interface BranchDailySummary {
  branchId: number;
  branchName: string;
  fundsDeployed: number;
  totalCollected: number;
  outstanding: number;
  expectedToday: number;
  collectedToday: number;
  emiPaidToday: number;
  penaltyPaidToday: number;
  feePaidToday: number;
  otherPaidToday: number;
  overdue: number;
  advance: number;
  monthExpected: number;
  monthCollected: number;
  monthShortfall: number;
  efficiencyPercent: number | null;
}

export interface DailySummary {
  asOf: string;
  fundsDeployed: number;
  totalCollected: number;
  outstanding: number;
  expectedToday: number;
  collectedToday: number;
  emiPaidToday: number;
  penaltyPaidToday: number;
  feePaidToday: number;
  otherPaidToday: number;
  overdue: number;
  advance: number;
  monthExpected: number;
  monthCollected: number;
  monthShortfall: number;
  efficiencyPercent: number | null;
  branches: BranchDailySummary[];
}

export interface DailyLoanRow {
  loanId: number;
  loanNumber: string;
  borrowerName: string;
  branchName: string;
  disbursed: number;
  todayEmi: number;
  todayPaid: number;
  todayEmiPaid: number;
  todayPenaltyPaid: number;
  emiOnly: boolean;
  totalPaid: number;
  outstanding: number;
  overdue: number;
  advance: number;
  dueTillDate: number;
  receivedTillDate: number;
  totalPenaltyPaid: number;
  totalPenaltyDue: number;
  status: string;
  lastCollectionDate: string | null;
  migrated: boolean;
}

export interface MonthlyDuesSheet {
  months: string[];
  rows: Array<{
    loanId: number;
    loanNumber: string;
    borrowerName: string;
    dues: Record<string, number>;
    penaltyDue: number | null;
    total: number;
  }>;
  totals: Record<string, number>;
  penaltyDueTotal: number | null;
  grandTotal: number;
  page: number;
  size: number;
  totalRows: number;
}

export interface PageResponse<T> {
  content: T[];
  totalElements: number;
  totalPages: number;
  number: number;
  size: number;
}

export interface OverdueEmiRow {
  loanId: number;
  loanNumber: string;
  borrowerName: string;
  mobile: string;
  branchName: string;
  agentName: string;
  loanAmount: number;
  paidTillDate: number;
  paidThisMonth: number;
  overdueInstalments: number;
  overdueAmount: number;
  penaltyDue: number;
  totalReceivable: number;
  oldestUnpaidDueDate: string;
  daysOverdue: number;
  migrated: boolean;
}

export interface OverdueEmiResponse {
  rows: OverdueEmiRow[];
  page: number;
  size: number;
  totalRows: number;
  totals: {
    overdueAmount: number;
    penaltyDue: number;
    totalReceivable: number;
    loans: number;
  };
}

export type PeriodDueStatus = 'ALL' | 'UNPAID' | 'OVERDUE' | 'PAID';

export interface PeriodDueRow {
  installmentId: number;
  loanId: number;
  loanNumber: string;
  seqNo: number;
  dueDate: string;
  borrowerName: string;
  mobile: string;
  branchName: string;
  agentName: string;
  principalDue: number;
  interestDue: number;
  amountDue: number;
  paidAmount: number;
  balanceDue: number;
  status: string;
  migrated: boolean;
}

export interface PeriodDueResponse {
  from: string;
  to: string;
  rows: PeriodDueRow[];
  page: number;
  size: number;
  totalRows: number;
  totals: {
    instalments: number;
    loans: number;
    principalDue: number;
    interestDue: number;
    amountDue: number;
    paidAmount: number;
    balanceDue: number;
  };
}

export interface AgentEfficiencyRow {
  agentUserId: number | null;
  agentName: string;
  loans: number;
  expected: number;
  collected: number;
  efficiencyPercent: number | null;
  advance: number;
  penaltyCollected: number;
  missedCount: number;
  missedAmount: number;
  overdue: number;
  collectedForOthers: number;
}

export interface AgentEfficiencyResponse {
  from: string;
  to: string;
  rows: AgentEfficiencyRow[];
  total: AgentEfficiencyRow;
  days: Array<{
    date: string;
    agentUserId: number | null;
    agentName: string;
    expected: number;
    collected: number;
  }>;
  missed: Array<{
    loanNumber: string;
    borrowerName: string;
    agentUserId: number | null;
    agentName: string;
    dueDate: string;
    amount: number;
  }>;
  receipts: Array<{
    receiptDate: string;
    receiptNumber: string;
    loanNumber: string;
    creditedAgentUserId: number | null;
    creditedAgentName: string;
    collectedBy: number | null;
    collectedByName: string;
    emiPart: number;
    penaltyPart: number;
  }>;
}

export interface ReportScheduleDto {
  id: number;
  reportCode: SchedulableReportCode;
  loanType: 'BUSINESS' | 'GROUP';
  branchId: number | null;
  branchName: string;
  frequency: ScheduleFrequency;
  runTime: string;
  dayOfWeek: string | null;
  dayOfMonth: number | null;
  recipients: string[];
  period: SchedulePeriod;
  minDaysOverdue: number | null;
  maxDaysOverdue: number | null;
  minOverdueAmount: number | null;
  active: boolean;
  lastRunAt: string | null;
  nextRunAt: string;
  retryCount: number;
  version: number;
}

export interface ReportScheduleRequest {
  reportCode: SchedulableReportCode;
  branchId: number | null;
  frequency: ScheduleFrequency;
  runTime: string;
  dayOfWeek?: string | null;
  dayOfMonth?: number | null;
  recipients: string[];
  period: SchedulePeriod;
  minDaysOverdue?: number | null;
  maxDaysOverdue?: number | null;
  minOverdueAmount?: number | null;
  active?: boolean;
  version?: number;
}

export interface DownloadLogRow {
  id: number;
  at: string;
  userId: number;
  userName: string;
  reportCode: ReportCode;
  loanType: 'BUSINESS' | 'GROUP';
  format: 'SCREEN' | 'XLSX' | 'PDF' | 'EMAIL';
  branchId: number | null;
  branchName: string | null;
  rowCount: number;
  filters: Record<string, unknown>;
}

function toParams(obj: Record<string, unknown>): URLSearchParams {
  const sp = new URLSearchParams();
  for (const [k, v] of Object.entries(obj)) {
    if (v !== undefined && v !== null && v !== '') {
      sp.set(k, String(v));
    }
  }
  return sp;
}

function extractFilename(disposition: string | undefined, fallback: string): string {
  if (!disposition) return fallback;
  const match = /filename="([^"]+)"/.exec(disposition);
  return match?.[1] || fallback;
}

function triggerBlobDownload(blob: Blob, filename: string): void {
  const url = URL.createObjectURL(blob);
  const a = document.createElement('a');
  a.href = url;
  a.download = filename;
  document.body.appendChild(a);
  a.click();
  a.remove();
  URL.revokeObjectURL(url);
}

async function downloadReport(
  path: string,
  params: Record<string, unknown>,
  format: ExportFormat,
  fallbackBase: string,
): Promise<void> {
  const sp = toParams({ ...params, format });
  try {
    const response = await apiClient.get<Blob>(`${path}?${sp.toString()}`, {
      responseType: 'blob',
    });
    const filename = extractFilename(
      response.headers['content-disposition'],
      `${fallbackBase}.${format.toLowerCase()}`,
    );
    triggerBlobDownload(response.data, filename);
  } catch (err) {
    throw await toApiErrorAsync(err);
  }
}

export const reportsApi = {
  async loanReport(params: Record<string, unknown>): Promise<LoanReportResponse> {
    const { data } = await apiClient.get<LoanReportResponse>(`/reports/loan?${toParams(params).toString()}`);
    return data;
  },

  exportLoanReport(params: Record<string, unknown>, format: ExportFormat): Promise<void> {
    return downloadReport('/reports/loan/export', params, format, 'loan-report');
  },

  async dailySummary(params: Record<string, unknown>): Promise<DailySummary> {
    const { data } = await apiClient.get<DailySummary>(`/reports/daily-collection?${toParams(params).toString()}`);
    return data;
  },

  async dailySheet<T>(
    sheet: DailyCollectionSheetKey,
    params: Record<string, unknown>,
  ): Promise<T> {
    const sp = toParams({ ...params, sheet });
    const { data } = await apiClient.get<T>(`/reports/daily-collection/sheet?${sp.toString()}`);
    return data;
  },

  exportDailyCollection(params: Record<string, unknown>, format: ExportFormat): Promise<void> {
    return downloadReport('/reports/daily-collection/export', params, format, 'daily-collection');
  },

  async overdueEmi(params: Record<string, unknown>): Promise<OverdueEmiResponse> {
    const { data } = await apiClient.get<OverdueEmiResponse>(`/reports/overdue-emi?${toParams(params).toString()}`);
    return data;
  },

  exportOverdueEmi(params: Record<string, unknown>, format: ExportFormat): Promise<void> {
    return downloadReport('/reports/overdue-emi/export', params, format, 'overdue-emi');
  },

  async periodDue(params: Record<string, unknown>): Promise<PeriodDueResponse> {
    const { data } = await apiClient.get<PeriodDueResponse>(`/reports/period-due?${toParams(params).toString()}`);
    return data;
  },

  exportPeriodDue(params: Record<string, unknown>, format: ExportFormat): Promise<void> {
    return downloadReport('/reports/period-due/export', params, format, 'period-due');
  },

  async agentEfficiency(params: Record<string, unknown>): Promise<AgentEfficiencyResponse> {
    const { data } = await apiClient.get<AgentEfficiencyResponse>(
      `/reports/agent-efficiency?${toParams(params).toString()}`,
    );
    return data;
  },

  exportAgentEfficiency(params: Record<string, unknown>, format: ExportFormat): Promise<void> {
    return downloadReport('/reports/agent-efficiency/export', params, format, 'agent-efficiency');
  },

  async listSchedules(params: Record<string, unknown> = {}): Promise<ReportScheduleDto[]> {
    const sp = toParams(params);
    const suffix = sp.toString() ? `?${sp.toString()}` : '';
    const { data } = await apiClient.get<ReportScheduleDto[]>(`/reports/schedules${suffix}`);
    return data;
  },

  async createSchedule(payload: ReportScheduleRequest): Promise<ReportScheduleDto> {
    const { data } = await apiClient.post<ReportScheduleDto>('/reports/schedules', payload);
    return data;
  },

  async updateSchedule(id: number, payload: ReportScheduleRequest): Promise<ReportScheduleDto> {
    const { data } = await apiClient.put<ReportScheduleDto>(`/reports/schedules/${id}`, payload);
    return data;
  },

  async toggleSchedule(id: number, version: number): Promise<ReportScheduleDto> {
    const { data } = await apiClient.post<ReportScheduleDto>(`/reports/schedules/${id}/toggle`, { version });
    return data;
  },

  async runScheduleNow(id: number): Promise<{ recipients: number; rowCount: number }> {
    const { data } = await apiClient.post<{ recipients: number; rowCount: number }>(
      `/reports/schedules/${id}/run-now`,
    );
    return data;
  },

  async downloadLog(params: Record<string, unknown>): Promise<PageResponse<DownloadLogRow>> {
    const { data } = await apiClient.get<PageResponse<DownloadLogRow>>(
      `/reports/downloads?${toParams(params).toString()}`,
    );
    return data;
  },

  async auditorSummary(params: Record<string, unknown>): Promise<AuditorExportSummary> {
    const { data } = await apiClient.get<AuditorExportSummary>(
      `/reports/auditor/summary?${toParams(params).toString()}`,
    );
    return data;
  },

  exportAuditorJournal(params: Record<string, unknown>, format: ExportFormat): Promise<void> {
    return downloadReport('/reports/auditor/journal/export', params, format, 'auditor-journal');
  },

  exportAuditorTrialBalance(params: Record<string, unknown>, format: ExportFormat): Promise<void> {
    return downloadReport('/reports/auditor/trial-balance/export', params, format, 'auditor-trial-balance');
  },

  exportAuditorLoanStatements(params: Record<string, unknown>, format: ExportFormat): Promise<void> {
    return downloadReport('/reports/auditor/loan-statements/export', params, format, 'auditor-loan-statements');
  },
};

