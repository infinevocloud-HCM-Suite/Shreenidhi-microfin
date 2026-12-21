import { useCallback, useEffect, useState } from 'react';
import { toApiError } from '../../../shared/api/client';
import { resolveErrorMessage } from '../../../shared/api/errorMessage';
import { useTranslation } from 'react-i18next';
import { reversalsApi, type ReversalRow, type ReversalStatus } from './reversalsApi';

const STATUSES: ReversalStatus[] = ['PENDING', 'APPROVED', 'REJECTED', 'CANCELLED'];

export function useReversals(status: ReversalStatus, page: number, size = 20) {
  const { t } = useTranslation(['ledger', 'errors']);
  const [rows, setRows] = useState<ReversalRow[]>([]);
  const [totalElements, setTotalElements] = useState(0);
  const [counts, setCounts] = useState<Record<ReversalStatus, number>>({
    PENDING: 0,
    APPROVED: 0,
    REJECTED: 0,
    CANCELLED: 0,
  });
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);

  const load = useCallback(async () => {
    setLoading(true);
    setError(null);
    try {
      const [currentPage, ...others] = await Promise.all([
        reversalsApi.list({ status, page, size }),
        ...STATUSES.filter((s) => s !== status).map((s) =>
          reversalsApi.list({ status: s, page: 0, size: 1 }).then((p): { s: ReversalStatus; total: number } => ({
            s,
            total: p.totalElements,
          })),
        ),
      ]);
      setRows(currentPage.content);
      setTotalElements(currentPage.totalElements);
      const nextCounts: Record<ReversalStatus, number> = {
        PENDING: 0,
        APPROVED: 0,
        REJECTED: 0,
        CANCELLED: 0,
      };
      nextCounts[status] = currentPage.totalElements;
      for (const item of others) {
        nextCounts[item.s] = item.total;
      }
      setCounts(nextCounts);
    } catch (err) {
      setError(resolveErrorMessage(toApiError(err), t));
    } finally {
      setLoading(false);
    }
  }, [status, page, size, t]);

  useEffect(() => {
    void load();
  }, [load]);

  return { rows, totalElements, counts, loading, error, reload: load };
}
