import { useCallback, useEffect, useState } from 'react';
import { useTranslation } from 'react-i18next';
import { toApiError } from '../../../shared/api/client';
import { resolveErrorMessage } from '../../../shared/api/errorMessage';
import { loanStatusApi, type StatusPanelResponse } from './loanStatusApi';

export function useLoanStatus(loanId: number | null) {
  const { t } = useTranslation(['ledger', 'errors']);
  const [data, setData] = useState<StatusPanelResponse | null>(null);
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const reload = useCallback(async () => {
    if (loanId === null) {
      setData(null);
      setError(null);
      return;
    }
    setLoading(true);
    setError(null);
    try {
      const res = await loanStatusApi.getStatus(loanId);
      setData(res);
    } catch (err) {
      setData(null);
      setError(resolveErrorMessage(toApiError(err), t));
    } finally {
      setLoading(false);
    }
  }, [loanId, t]);

  useEffect(() => {
    void reload();
  }, [reload]);

  return { data, loading, error, reload };
}
