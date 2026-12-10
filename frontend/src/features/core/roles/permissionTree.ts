import type { RoleLoanType } from '../../../shared/api/types';
import type { DataScope, GrantItem, PermissionNode } from './rolesApi';

export type CheckState = 'checked' | 'indeterminate' | 'unchecked';

export function fitsLoanType(roleLoanType: RoleLoanType, permissionLoanType: RoleLoanType): boolean {
  if (roleLoanType === 'BOTH') return true;
  return permissionLoanType === 'BOTH' || permissionLoanType === roleLoanType;
}

export function isImplicitAccountCode(code: string): boolean {
  return code.startsWith('account.');
}

export function filterTreeForRole(nodes: readonly PermissionNode[], appliesTo: RoleLoanType): PermissionNode[] {
  const result: PermissionNode[] = [];
  for (const node of nodes) {
    if (isImplicitAccountCode(node.code) || !fitsLoanType(appliesTo, node.loanType)) {
      continue;
    }
    result.push({
      ...node,
      children: filterTreeForRole(node.children, appliesTo),
    });
  }
  return result;
}

export function filterTreeBySearch(nodes: readonly PermissionNode[], query: string): PermissionNode[] {
  const trimmed = query.trim().toLowerCase();
  if (!trimmed) return [...nodes];
  const result: PermissionNode[] = [];
  for (const node of nodes) {
    const filteredChildren = filterTreeBySearch(node.children, trimmed);
    const matchesSelf =
      node.label.toLowerCase().includes(trimmed) || node.code.toLowerCase().includes(trimmed);
    if (matchesSelf || filteredChildren.length > 0) {
      result.push({
        ...node,
        children: matchesSelf && filteredChildren.length === 0 ? node.children : filteredChildren,
      });
    }
  }
  return result;
}

export function flattenNodes(nodes: readonly PermissionNode[]): PermissionNode[] {
  const flat: PermissionNode[] = [];
  for (const node of nodes) {
    flat.push(node);
    flat.push(...flattenNodes(node.children));
  }
  return flat;
}

export function findAncestorCodes(nodes: readonly PermissionNode[], targetCode: string): string[] | null {
  for (const node of nodes) {
    if (node.code === targetCode) {
      return [];
    }
    const childPath = findAncestorCodes(node.children, targetCode);
    if (childPath !== null) {
      return [node.code, ...childPath];
    }
  }
  return null;
}

export function findNodeByCode(nodes: readonly PermissionNode[], targetCode: string): PermissionNode | null {
  for (const node of nodes) {
    if (node.code === targetCode) return node;
    const found = findNodeByCode(node.children, targetCode);
    if (found) return found;
  }
  return null;
}

export function collectSubtreeCodes(node: PermissionNode): string[] {
  const codes = [node.code];
  for (const child of node.children) {
    codes.push(...collectSubtreeCodes(child));
  }
  return codes;
}

export function defaultScopeForNode(node: PermissionNode | null | undefined): DataScope {
  return node?.scopeApplies ? 'BRANCH' : 'ALL';
}

export function toggleNodeGrant(
  visibleTree: readonly PermissionNode[],
  current: Record<string, DataScope>,
  targetCode: string,
  checked: boolean,
): Record<string, DataScope> {
  const next: Record<string, DataScope> = { ...current };
  if (checked) {
    const target = findNodeByCode(visibleTree, targetCode);
    if (target && !next[target.code]) {
      next[target.code] = defaultScopeForNode(target);
    }
    const ancestors = findAncestorCodes(visibleTree, targetCode) ?? [];
    for (const ancCode of ancestors) {
      if (!next[ancCode]) {
        const ancNode = findNodeByCode(visibleTree, ancCode);
        next[ancCode] = defaultScopeForNode(ancNode);
      }
    }
    return next;
  }

  const target = findNodeByCode(visibleTree, targetCode);
  const toRemove = target ? collectSubtreeCodes(target) : [targetCode];
  for (const code of toRemove) {
    delete next[code];
  }
  return next;
}

export function getNodeCheckState(
  node: PermissionNode,
  selected: Record<string, DataScope>,
): CheckState {
  const selfChecked = Boolean(selected[node.code]);
  if (node.children.length === 0) {
    return selfChecked ? 'checked' : 'unchecked';
  }
  const descendants = flattenNodes(node.children);
  const allDescChecked = descendants.every((d) => Boolean(selected[d.code]));
  const anyDescChecked = descendants.some((d) => Boolean(selected[d.code]));
  if (selfChecked && allDescChecked) {
    return 'checked';
  }
  if (selfChecked || anyDescChecked) {
    return 'indeterminate';
  }
  return 'unchecked';
}

export function countIncompatibleGrants(
  fullTree: readonly PermissionNode[],
  selected: Record<string, DataScope>,
  nextAppliesTo: RoleLoanType,
): string[] {
  const metaByCode = new Map(flattenNodes(fullTree).map((n) => [n.code, n]));
  return Object.keys(selected).filter((code) => {
    const node = metaByCode.get(code);
    return node ? !fitsLoanType(nextAppliesTo, node.loanType) : false;
  });
}

export function removeIncompatibleGrants(
  fullTree: readonly PermissionNode[],
  selected: Record<string, DataScope>,
  nextAppliesTo: RoleLoanType,
): Record<string, DataScope> {
  const toRemove = new Set(countIncompatibleGrants(fullTree, selected, nextAppliesTo));
  const next: Record<string, DataScope> = {};
  for (const [code, scope] of Object.entries(selected)) {
    if (!toRemove.has(code)) {
      next[code] = scope;
    }
  }
  return next;
}

export function toGrantPayload(
  fullTree: readonly PermissionNode[],
  selected: Record<string, DataScope>,
): GrantItem[] {
  const metaByCode = new Map(flattenNodes(fullTree).map((n) => [n.code, n]));
  return Object.entries(selected).map(([code, dataScope]) => {
    const meta = metaByCode.get(code);
    return {
      code,
      dataScope: meta && !meta.scopeApplies ? 'ALL' : dataScope,
    };
  });
}

