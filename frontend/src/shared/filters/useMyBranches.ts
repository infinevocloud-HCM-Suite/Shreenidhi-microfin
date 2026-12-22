import { useContext, useEffect, useRef } from 'react';
import { baseApi } from '../api/baseApi';
import { NotifyContext } from '../feedback/feedbackContext';
import type { MyBranchesResponse } from './types';

export const myBranchesApi = baseApi.injectEndpoints({
  endpoints: (builder) => ({
    getMyBranches: builder.query<MyBranchesResponse, string | undefined>({
      query: (permission) => ({
        url: '/me/branches',
        params: permission ? { permission } : undefined,
        suppressForbiddenNotification: true,
      }),
      providesTags: (_result, _error, permission) => [
        { type: 'MyBranches', id: permission ?? '__DEFAULT__' },
      ],
    }),
  }),
});

export const { useGetMyBranchesQuery } = myBranchesApi;

export function useMyBranches(permission?: string, enabled: boolean = true) {
  const notify = useContext(NotifyContext);
  const { data, isFetching, error } = useGetMyBranchesQuery(permission, { skip: !enabled });
  const lastShownError = useRef<unknown>(null);

  useEffect(() => {
    if (!enabled || !error) {
      lastShownError.current = null;
      return;
    }
    if (lastShownError.current !== error) {
      lastShownError.current = error;
      notify?.apiError(error);
    }
  }, [enabled, error, notify]);

  return {
    branches: enabled && data ? data.branches : [],
    scope: enabled && data ? data.scope : null,
    loading: enabled ? isFetching : false,
    error: enabled ? (error ?? null) : null,
  };
}
