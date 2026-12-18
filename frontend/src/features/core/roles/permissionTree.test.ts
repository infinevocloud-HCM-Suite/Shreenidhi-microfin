import { describe, expect, it } from 'vitest';
import {
  countIncompatibleGrants,
  filterTreeForRole,
  getNodeCheckState,
  removeIncompatibleGrants,
  toggleNodeGrant,
} from './permissionTree';
import type { DataScope, PermissionNode } from './rolesApi';

const SAMPLE_TREE: PermissionNode[] = [
  {
    code: 'account.view',
    kind: 'SCREEN',
    label: 'My account',
    loanType: 'BOTH',
    sortOrder: 800,
    scopeApplies: false,
    children: [],
  },
  {
    code: 'user.view',
    kind: 'SCREEN',
    label: 'Users',
    loanType: 'BOTH',
    sortOrder: 830,
    scopeApplies: true,
    children: [
      {
        code: 'user.edit',
        kind: 'BUTTON',
        label: 'Edit users',
        loanType: 'BOTH',
        sortOrder: 831,
        scopeApplies: true,
        children: [],
      },
      {
        code: 'user.deactivate',
        kind: 'BUTTON',
        label: 'Deactivate users',
        loanType: 'BOTH',
        sortOrder: 832,
        scopeApplies: true,
        children: [],
      },
    ],
  },
  {
    code: 'group.centre.view',
    kind: 'SCREEN',
    label: 'Centres',
    loanType: 'GROUP',
    sortOrder: 300,
    scopeApplies: true,
    children: [],
  },
];

describe('permissionTree helpers', () => {
  it('hides account.* and incompatible loan types', () => {
    const bizTree = filterTreeForRole(SAMPLE_TREE, 'BUSINESS');
    expect(bizTree.map((n) => n.code)).toEqual(['user.view']);
  });

  it('auto-ticks ancestors with default BRANCH scope when scoped child is ticked', () => {
    const next = toggleNodeGrant(SAMPLE_TREE, {}, 'user.edit', true);
    expect(next).toEqual({
      'user.view': 'BRANCH',
      'user.edit': 'BRANCH',
    });
    const userViewNode = SAMPLE_TREE[1];
    expect(getNodeCheckState(userViewNode, next)).toBe('indeterminate');
  });

  it('unticks descendants when parent is unticked', () => {
    const start: Record<string, DataScope> = {
      'user.view': 'BRANCH',
      'user.edit': 'ALL',
      'user.deactivate': 'BRANCH',
    };
    const next = toggleNodeGrant(SAMPLE_TREE, start, 'user.view', false);
    expect(next).toEqual({});
  });

  it('detects and removes incompatible permissions when appliesTo narrows', () => {
    const selected: Record<string, DataScope> = {
      'user.view': 'BRANCH',
      'group.centre.view': 'BRANCH',
    };
    expect(countIncompatibleGrants(SAMPLE_TREE, selected, 'BUSINESS')).toEqual(['group.centre.view']);
    expect(removeIncompatibleGrants(SAMPLE_TREE, selected, 'BUSINESS')).toEqual({
      'user.view': 'BRANCH',
    });
  });
});

