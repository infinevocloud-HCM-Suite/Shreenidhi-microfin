import { describe, expect, it } from 'vitest';
import {
  applyFilterPatch,
  clearFilterParams,
  countActiveFilters,
  readFilterValues,
} from './useFilterParams';
import type { FilterField } from './types';

const FIELDS: FilterField[] = [
  { name: 'q', type: 'search', labelKey: 'shared:filters.search' },
  { name: 'branchId', type: 'branch', labelKey: 'shared:filters.branch' },
  { name: 'status', type: 'select', labelKey: 'shared:devKit.status', multiple: true },
  { name: 'dateRange', type: 'dateRange', labelKey: 'shared:filters.from' },
];

describe('shared/filters/useFilterParams', () => {
  it('parses, resets page on change, counts active filters, and clears filter keys', () => {
    const initial = new URLSearchParams('q=ra&status=ACTIVE&status=CLOSED&page=3&sort=name');
    const parsed = readFilterValues(initial, FIELDS);
    expect(parsed).toEqual({
      q: 'ra',
      branchId: null,
      status: ['ACTIVE', 'CLOSED'],
      from: null,
      to: null,
    });
    expect(countActiveFilters(parsed, FIELDS, false)).toBe(2);
    expect(countActiveFilters(parsed, FIELDS, true)).toBe(1);

    const patched = applyFilterPatch(initial, { branchId: '2', q: '' });
    expect(patched.has('page')).toBe(false);
    expect(patched.has('q')).toBe(false);
    expect(patched.get('branchId')).toBe('2');
    expect(patched.get('sort')).toBe('name');

    const cleared = clearFilterParams(patched, FIELDS);
    expect(cleared.toString()).toBe('sort=name');
  });
});
