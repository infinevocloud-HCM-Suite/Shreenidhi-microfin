import { useEffect, useState } from 'react';
import { apiClient } from '../api/client';
import type { BranchOption } from './types';

export function useMyBranches(permission?: string, enabled: boolean = true) {
  const [branches, setBranches] = useState<BranchOption[]>([]);
  const [loading, setLoading] = useState(enabled);

  useEffect(() => {
    if (!enabled) {
      setBranches([]);
      setLoading(false);
      return;
    }
    let active = true;
    setLoading(true);

    async function fetchBranches() {
      try {
        const params = permission ? { permission } : undefined;
        const response = await apiClient.get<BranchOption[]>('/me/branches', { params });
        if (active) {
          setBranches(Array.isArray(response.data) ? response.data : []);
        }
      } catch {
        if (active) {
          setBranches([]);
        }
      } finally {
        if (active) {
          setLoading(false);
        }
      }
    }

    void fetchBranches();
    return () => {
      active = false;
    };
  }, [permission, enabled]);

  return { branches, loading };
}
