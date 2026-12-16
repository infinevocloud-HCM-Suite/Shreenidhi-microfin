import type { BranchOption, DataScope } from '../types';

export function shouldHideBranchField(
  branches: readonly BranchOption[],
  scope?: DataScope | null,
): boolean {
  return branches.length === 1 && scope !== 'ALL';
}
