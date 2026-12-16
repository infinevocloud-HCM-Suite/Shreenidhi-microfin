import { useCallback, useEffect, useRef, useState } from 'react';
import { useTranslation } from 'react-i18next';
import { toApiError } from '../../../shared/api/client';
import { resolveErrorMessage } from '../../../shared/api/errorMessage';
import {
  penaltiesApi,
  type PenaltyFilter,
  type PenaltyListResponse,
} from './penaltiesApi';

export function usePenaltyList(loanId: number | null, initialFilter: PenaltyFilter = 'ALL') {
  const { t } = useTranslation(['errors']);
  const [filter, setFilter] = useState<PenaltyFilter>(initialFilter);
  const [data, setData] = useState<PenaltyListResponse | null>(null);
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState<string | null>(null);
  // Only the latest request may update state: a slow answer for an earlier filter is dropped.
  const requestSeq = useRef(0);

  const load = useCallback(async (): Promise<PenaltyListResponse | null> => {
    if (loanId === null) {
      setData(null);
      return null;
    }
    const seq = ++requestSeq.current;
    setLoading(true);
    setError(null);
    try {
      const result = await penaltiesApi.list(loanId, filter);
      if (seq !== requestSeq.current) return null;
      setData(result);
      return result;
    } catch (err) {
      if (seq !== requestSeq.current) return null;
      setData(null);
      setError(resolveErrorMessage(toApiError(err), t));
      return null;
    } finally {
      if (seq === requestSeq.current) setLoading(false);
    }
  }, [loanId, filter, t]);

  useEffect(() => {
    void load();
  }, [load]);

  return { filter, setFilter, data, loading, error, reload: load };
}
