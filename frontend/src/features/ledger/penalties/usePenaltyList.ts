import { useCallback, useEffect, useState } from 'react';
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

  const load = useCallback(async (): Promise<PenaltyListResponse | null> => {
    if (loanId === null) {
      setData(null);
      return null;
    }
    setLoading(true);
    setError(null);
    try {
      const result = await penaltiesApi.list(loanId, filter);
      setData(result);
      return result;
    } catch (err) {
      setError(resolveErrorMessage(toApiError(err), t));
      return null;
    } finally {
      setLoading(false);
    }
  }, [loanId, filter, t]);

  useEffect(() => {
    void load();
  }, [load]);

  return { filter, setFilter, data, loading, error, reload: load };
}
