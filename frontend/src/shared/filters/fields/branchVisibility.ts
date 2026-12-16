import type { BranchOption, DataScope } from '../types';

export function shouldHideBranchField(
  branches: readonly BranchOption[],
  scope?: DataScope | null,
): boolean {
  // Spec rule 15 (one branch, scope not ALL) and §10 edge case (only branch deactivated → [] → no field).
  return branches.length === 0 || (branches.length === 1 && scope !== 'ALL');
}
