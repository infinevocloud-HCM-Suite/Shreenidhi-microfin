import type { ReactNode } from 'react';
import type { RoleLoanType } from '../api/types';

export interface FilterOption {
  value: string;
  labelKey?: string;
  label?: string;
}

export type DataScope = 'ALL' | 'BRANCH' | 'OWN';

export interface BranchOption {
  id: number;
  code: string;
  name: string;
  regionId: number;
  branchType: RoleLoanType;
}

export interface MyBranchesResponse {
  scope: DataScope;
  branches: BranchOption[];
}

export interface CustomFieldRenderProps {
  value: string | string[] | null;
  onChange: (next: string | string[] | null) => void;
}

export interface FilterField {
  name: string;
  type: 'search' | 'select' | 'branch' | 'dateRange' | 'custom';
  labelKey: string;
  options?: FilterOption[];
  multiple?: boolean;
  permission?: string;
  maxSpanDays?: number;
  fromName?: string;
  toName?: string;
  fromLabelKey?: string;
  toLabelKey?: string;
  render?: (props: CustomFieldRenderProps) => ReactNode;
}

export type FilterValue = string | string[] | null;
export type FilterValues = Record<string, FilterValue>;
