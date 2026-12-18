import { useEffect, useRef, useState } from 'react';
import { toApiError } from '../../../shared/api/client';
import type { ApiError } from '../../../shared/api/types';
import { quoteApi, type OfferedProduct, type QuoteRequest, type QuoteResponse } from './quoteApi';

export const QUOTE_DEBOUNCE_MS = 400;

export function resolveTenuresForAmount(
  product: OfferedProduct | null | undefined,
  amount: number | null | undefined,
): number[] {
  if (!product || !product.ranges.length) return [];
  if (amount !== null && amount !== undefined && Number.isFinite(amount) && amount > 0) {
    const matched = product.ranges.find(
      (r) => amount >= Number(r.minAmount) && amount <= Number(r.maxAmount),
    );
    if (matched) {
      return [...matched.tenuresMonths];
    }
  }
  const unique = new Set<number>();
  for (const range of product.ranges) {
    for (const tenure of range.tenuresMonths) {
      unique.add(tenure);
    }
  }
  return [...unique].sort((a, b) => a - b);
}

export interface UseQuoteResult {
  quote: QuoteResponse | null;
  loading: boolean;
  error: ApiError | null;
}

export function useQuote(
  request: QuoteRequest | null,
  fetcher: (body: QuoteRequest) => Promise<QuoteResponse> = quoteApi.quote,
  debounceMs: number = QUOTE_DEBOUNCE_MS,
): UseQuoteResult {
  const [quote, setQuote] = useState<QuoteResponse | null>(null);
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState<ApiError | null>(null);
  const seqRef = useRef(0);
  const serialized = request ? JSON.stringify(request) : null;

  useEffect(() => {
    const seq = ++seqRef.current;
    if (!serialized) {
      setQuote(null);
      setError(null);
      setLoading(false);
      return;
    }

    const parsed = JSON.parse(serialized) as QuoteRequest;
    setLoading(true);
    const timer = setTimeout(() => {
      fetcher(parsed)
        .then((res) => {
          if (seq !== seqRef.current) return;
          setQuote(res);
          setError(null);
          setLoading(false);
        })
        .catch((err) => {
          if (seq !== seqRef.current) return;
          setQuote(null);
          setError(toApiError(err));
          setLoading(false);
        });
    }, debounceMs);

    return () => {
      clearTimeout(timer);
    };
  }, [serialized, fetcher, debounceMs]);

  return { quote, loading, error };
}

