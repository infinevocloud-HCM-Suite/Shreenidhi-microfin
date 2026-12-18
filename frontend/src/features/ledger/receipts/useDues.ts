import { useEffect, useRef, useState } from 'react';
import { toApiError } from '../../../shared/api/client';
import type { ApiError } from '../../../shared/api/types';
import { receiptsApi, type DuesResponse } from './receiptsApi';

export const DUES_DEBOUNCE_MS = 300;

export interface DuesQuery {
  loanId: number | null;
  asOf?: string;
  amount?: number;
  emiOnly?: boolean;
}

export interface UseDuesResult {
  dues: DuesResponse | null;
  loading: boolean;
  error: ApiError | null;
}

export function useDues(
  query: DuesQuery,
  fetcher: (
    loanId: number,
    params: { asOf?: string; amount?: number; emiOnly?: boolean },
  ) => Promise<DuesResponse> = receiptsApi.getDues,
  debounceMs: number = DUES_DEBOUNCE_MS,
): UseDuesResult {
  const [dues, setDues] = useState<DuesResponse | null>(null);
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState<ApiError | null>(null);
  const seqRef = useRef(0);

  const key = query.loanId
    ? JSON.stringify({
        loanId: query.loanId,
        asOf: query.asOf || undefined,
        amount: query.amount !== undefined && query.amount > 0 ? query.amount : undefined,
        emiOnly: query.emiOnly ?? false,
      })
    : null;

  useEffect(() => {
    const seq = ++seqRef.current;
    if (!key) {
      setDues(null);
      setError(null);
      setLoading(false);
      return;
    }

    const parsed = JSON.parse(key) as {
      loanId: number;
      asOf?: string;
      amount?: number;
      emiOnly?: boolean;
    };

    setLoading(true);
    const delay = parsed.amount !== undefined ? debounceMs : 0;
    const timer = setTimeout(() => {
      fetcher(parsed.loanId, {
        asOf: parsed.asOf,
        amount: parsed.amount,
        emiOnly: parsed.emiOnly,
      })
        .then((res) => {
          if (seq !== seqRef.current) return;
          setDues(res);
          setError(null);
          setLoading(false);
        })
        .catch((err) => {
          if (seq !== seqRef.current) return;
          setError(toApiError(err));
          setLoading(false);
        });
    }, delay);

    return () => {
      clearTimeout(timer);
    };
  }, [key, fetcher, debounceMs]);

  return { dues, loading, error };
}
