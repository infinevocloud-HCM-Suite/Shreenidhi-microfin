import { baseApi } from '../../../shared/api/baseApi';
import type { PageResponse } from '../../../shared/api/types';

export type HandoverStatus = 'OPEN' | 'CONFIRMED' | 'SHORT';

export interface HandoverRow {
  id: number;
  handoverDate: string;
  agentUserId: number;
  agentName: string;
  branchId: number;
  branchName: string;
  openingBalance: number;
  cashCollected: number;
  expected: number;
  declaredAmount: number | null;
  declaredAt: string | null;
  cashHanded: number;
  shortfall: number;
  status: HandoverStatus;
  receivedBy: number | null;
  receivedByName: string | null;
  receivedAt: string | null;
  remarks: string | null;
  lapsed: boolean;
}

export interface CashReceiptItem {
  receiptId: number;
  receiptNumber: string;
  loanNumber: string;
  amount: number;
  recordedAt: string;
}

export interface MyCashResponse {
  date: string;
  branchIds: number[];
  cashInHand: number;
  totalCashInHand: number;
  limit: number;
  overLimit: boolean;
  openingBalance: number;
  cashCollected: number;
  today: HandoverRow | null;
  receipts: CashReceiptItem[];
}

export interface AgentTodayRow {
  agentUserId: number;
  agentName: string;
  openingBalance: number;
  cashCollected: number;
  expected: number;
  totalCashInHand: number;
  limit: number;
  overLimit: boolean;
  handover: HandoverRow | null;
  canConfirm: boolean;
}

export interface ShortfallRow extends HandoverRow {
  cashInHandToday: number;
  daysSince: number;
}

export interface HandoverDetail {
  handover: HandoverRow;
  receipts: CashReceiptItem[];
  journalEntryId: number | null;
}

export interface DeclareRequest {
  branchId: number;
  declaredAmount: string;
  remarks: string | null;
}

export interface ConfirmRequest {
  agentUserId: number;
  branchId: number;
  expectedAmount: string;
  cashHanded: string;
  remarks: string | null;
}

export interface HistoryQuery {
  from?: string;
  to?: string;
  status?: HandoverStatus;
  branchId?: number;
  agentUserId?: number;
  page?: number;
  size?: number;
}

export const handoverApi = baseApi.injectEndpoints({
  endpoints: (builder) => ({
    getMyCash: builder.query<MyCashResponse, void>({
      query: () => ({ url: '/cash-handovers/me' }),
      providesTags: ['CashHandover'],
    }),
    declareHandover: builder.mutation<HandoverRow, DeclareRequest>({
      query: (body) => ({
        url: '/cash-handovers/me/declaration',
        method: 'PUT',
        data: body,
      }),
      invalidatesTags: ['CashHandover'],
    }),
    getTodayAgents: builder.query<AgentTodayRow[], number>({
      query: (branchId) => ({
        url: '/cash-handovers/today',
        params: { branchId },
      }),
      providesTags: ['CashHandover'],
    }),
    confirmHandover: builder.mutation<HandoverRow, ConfirmRequest>({
      query: (body) => ({
        url: '/cash-handovers/confirm',
        method: 'POST',
        data: body,
      }),
      invalidatesTags: ['CashHandover'],
    }),
    getShortfalls: builder.query<ShortfallRow[], number | undefined>({
      query: (branchId) => ({
        url: '/cash-handovers/shortfalls',
        params: branchId !== undefined ? { branchId } : undefined,
      }),
      providesTags: ['CashHandover'],
    }),
    getHandoverHistory: builder.query<PageResponse<HandoverRow>, HistoryQuery>({
      query: (params) => ({
        url: '/cash-handovers',
        params,
      }),
      providesTags: ['CashHandover'],
    }),
    getHandoverDetail: builder.query<HandoverDetail, number>({
      query: (id) => ({ url: `/cash-handovers/${id}` }),
      providesTags: (_res, _err, id) => [{ type: 'CashHandover', id }],
    }),
  }),
});

export const {
  useGetMyCashQuery,
  useDeclareHandoverMutation,
  useGetTodayAgentsQuery,
  useConfirmHandoverMutation,
  useGetShortfallsQuery,
  useGetHandoverHistoryQuery,
  useGetHandoverDetailQuery,
} = handoverApi;
