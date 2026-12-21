import { createApi, type BaseQueryFn } from '@reduxjs/toolkit/query/react';
import type { AxiosRequestConfig } from 'axios';
import { apiClient, toApiError } from './client';
import type { ApiError } from './types';

export interface AxiosBaseQueryArgs {
  url: string;
  method?: AxiosRequestConfig['method'];
  params?: AxiosRequestConfig['params'];
  data?: AxiosRequestConfig['data'];
  suppressForbiddenNotification?: boolean;
}

const axiosBaseQuery: BaseQueryFn<AxiosBaseQueryArgs, unknown, ApiError> = async ({
  url,
  method = 'GET',
  params,
  data,
  suppressForbiddenNotification,
}) => {
  try {
    const response = await apiClient.request({
      url,
      method,
      params,
      data,
      suppressForbiddenNotification,
    });
    return { data: response.data };
  } catch (error) {
    return { error: toApiError(error) };
  }
};

export const baseApi = createApi({
  reducerPath: 'api',
  baseQuery: axiosBaseQuery,
  tagTypes: ['MyBranches', 'CashHandover'],
  endpoints: () => ({}),
});
