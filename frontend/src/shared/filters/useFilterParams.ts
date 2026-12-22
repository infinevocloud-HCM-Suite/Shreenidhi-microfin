import { useCallback, useEffect, useMemo, useRef } from 'react';
import { useLocation, useNavigate, useSearchParams } from 'react-router';
import type { FilterField, FilterValue, FilterValues } from './types';

export function fieldParamKeys(field: FilterField): string[] {
  if (field.type === 'dateRange') {
    return [field.fromName ?? 'from', field.toName ?? 'to'];
  }
  return [field.name];
}

export function allFilterKeys(fields: readonly FilterField[]): string[] {
  const keys: string[] = [];
  for (const field of fields) {
    keys.push(...fieldParamKeys(field));
  }
  return keys;
}

export function readFilterValues(
  params: URLSearchParams,
  fields: readonly FilterField[],
): FilterValues {
  const values: FilterValues = {};
  for (const field of fields) {
    if (field.type === 'dateRange') {
      const fromKey = field.fromName ?? 'from';
      const toKey = field.toName ?? 'to';
      values[fromKey] = params.get(fromKey);
      values[toKey] = params.get(toKey);
    } else if (field.type === 'select' && field.multiple) {
      const all = params.getAll(field.name).filter((v) => v !== '');
      values[field.name] = all.length > 0 ? all : [];
    } else {
      values[field.name] = params.get(field.name);
    }
  }
  return values;
}

export function applyFilterPatch(
  current: URLSearchParams,
  patch: Record<string, FilterValue | undefined>,
): URLSearchParams {
  const next = new URLSearchParams(current.toString());
  next.delete('page');

  for (const [key, rawValue] of Object.entries(patch)) {
    next.delete(key);
    if (Array.isArray(rawValue)) {
      for (const item of rawValue) {
        if (item && item.trim() !== '') {
          next.append(key, item);
        }
      }
    } else if (typeof rawValue === 'string' && rawValue.trim() !== '') {
      next.set(key, rawValue.trim());
    }
  }

  return next;
}

export function clearFilterParams(
  current: URLSearchParams,
  fields: readonly FilterField[],
): URLSearchParams {
  const next = new URLSearchParams(current.toString());
  next.delete('page');
  for (const key of allFilterKeys(fields)) {
    next.delete(key);
  }
  return next;
}

export function countActiveFilters(
  values: FilterValues,
  fields: readonly FilterField[],
  excludeSearch: boolean = false,
): number {
  let count = 0;
  for (const field of fields) {
    if (excludeSearch && field.type === 'search') continue;
    if (field.type === 'dateRange') {
      const fromVal = values[field.fromName ?? 'from'];
      const toVal = values[field.toName ?? 'to'];
      if ((typeof fromVal === 'string' && fromVal) || (typeof toVal === 'string' && toVal)) {
        count += 1;
      }
    } else {
      const val = values[field.name];
      if (Array.isArray(val) ? val.length > 0 : typeof val === 'string' && val.trim() !== '') {
        count += 1;
      }
    }
  }
  return count;
}

export function useFilterParams(fields: readonly FilterField[]) {
  const [searchParams] = useSearchParams();
  const navigate = useNavigate();
  const location = useLocation();

  const liveParamsRef = useRef<URLSearchParams>(new URLSearchParams(searchParams.toString()));
  const pendingSearchRef = useRef<string | null>(null);
  const prevLocationSearchRef = useRef<string>(location.search);

  useEffect(() => {
    if (pendingSearchRef.current !== null) {
      if (location.search === pendingSearchRef.current) {
        pendingSearchRef.current = null;
        prevLocationSearchRef.current = location.search;
      }
      return;
    }
    if (location.search !== prevLocationSearchRef.current) {
      prevLocationSearchRef.current = location.search;
      liveParamsRef.current = new URLSearchParams(location.search);
    }
  }, [location.search]);

  const commitParams = useCallback(
    (next: URLSearchParams) => {
      const encoded = next.toString();
      const nextSearch = encoded ? `?${encoded}` : '';
      liveParamsRef.current = next;
      pendingSearchRef.current = nextSearch === location.search ? null : nextSearch;
      navigate({ search: nextSearch }, { replace: true });
    },
    [location.search, navigate],
  );

  const values = useMemo(
    () => readFilterValues(searchParams, fields),
    [searchParams, fields],
  );

  const setPatch = useCallback(
    (patch: Record<string, FilterValue | undefined>) => {
      commitParams(applyFilterPatch(liveParamsRef.current, patch));
    },
    [commitParams],
  );

  const clearAll = useCallback(() => {
    commitParams(clearFilterParams(liveParamsRef.current, fields));
  }, [commitParams, fields]);

  const activeCount = useMemo(() => countActiveFilters(values, fields, false), [values, fields]);

  return {
    values,
    setPatch,
    clearAll,
    activeCount,
    searchParams,
  };
}
