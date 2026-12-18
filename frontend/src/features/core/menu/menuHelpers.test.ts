import { describe, expect, it } from 'vitest';
import { matchRoute } from '../../../app/appRoutes';
import type { MenuLeaf, MenuNode } from '../../../shared/api/types';
import { loggedOut, workspacePicked } from '../auth/authSlice';
import {
  activeGroupKey,
  activeItem,
  filterKnownItems,
  moreItems,
  titleFor,
} from './menuHelpers';
import menuReducer from './menuSlice';

const TREE: MenuNode[] = [
  {
    key: 'home',
    kind: 'ITEM',
    labelKey: 'menu.home',
    label: 'Home',
    path: '/app/home',
    icon: 'home',
    children: [],
  },
  {
    key: 'admin',
    kind: 'GROUP',
    labelKey: 'menu.admin',
    label: 'Administration',
    path: null,
    icon: 'admin',
    children: [
      {
        key: 'users',
        kind: 'ITEM',
        labelKey: 'menu.users',
        label: 'Users',
        path: '/app/users',
        icon: 'people',
        children: [],
      },
      {
        key: 'roles',
        kind: 'ITEM',
        labelKey: 'menu.roles',
        label: 'Roles',
        path: '/app/roles',
        icon: 'shield',
        children: [],
      },
    ],
  },
];

describe('T-06 menuHelpers', () => {
  it('finds longest prefix activeItem and activeGroupKey without partial segment false positives', () => {
    expect(activeItem(TREE, '/app/roles/5/edit')?.key).toBe('roles');
    expect(activeItem(TREE, '/app/users')?.key).toBe('users');
    expect(activeItem(TREE, '/app/user-other')).toBeNull();
    expect(activeGroupKey(TREE, '/app/roles/5/edit')).toBe('admin');
    expect(activeGroupKey(TREE, '/app/home')).toBeNull();
  });

  it('moreItems excludes phoneBar items and drops empty groups', () => {
    const phoneBar: MenuLeaf[] = [
      { key: 'home', labelKey: 'menu.home', label: 'Home', path: '/app/home', icon: 'home' },
      { key: 'users', labelKey: 'menu.users', label: 'Users', path: '/app/users', icon: 'people' },
      { key: 'roles', labelKey: 'menu.roles', label: 'Roles', path: '/app/roles', icon: 'shield' },
    ];
    expect(moreItems(TREE, phoneBar)).toEqual([]);

    const partialBar: MenuLeaf[] = [
      { key: 'home', labelKey: 'menu.home', label: 'Home', path: '/app/home', icon: 'home' },
    ];
    const remaining = moreItems(TREE, partialBar);
    expect(remaining.map((n) => n.key)).toEqual(['admin']);
    expect(remaining[0].children.map((c) => c.key)).toEqual(['users', 'roles']);
  });

  it('titleFor resolves translated active item label or falls back', () => {
    const tr = (k: string, d: string) => (k === 'menu.roles' ? 'Roles (tr)' : d);
    expect(titleFor(TREE, '/app/roles/5', tr, 'Shreenidhi Finance')).toBe('Roles (tr)');
    expect(titleFor(TREE, '/app/other', tr, 'Shreenidhi Finance')).toBe('Shreenidhi Finance');
  });

  it('drops items with unregistered routes and prunes empty groups', () => {
    const withUnknown: MenuNode[] = [
      ...TREE,
      {
        key: 'unknown-group',
        kind: 'GROUP',
        labelKey: 'menu.unknown-group',
        label: 'Future',
        path: null,
        icon: 'circle',
        children: [
          {
            key: 'unknown-item',
            kind: 'ITEM',
            labelKey: 'menu.unknown-item',
            label: 'Unknown',
            path: '/app/unknown',
            icon: 'circle',
            children: [],
          },
        ],
      },
    ];
    const warned: string[] = [];
    const filtered = filterKnownItems(
      withUnknown,
      (path) => Boolean(matchRoute(path)),
      (path) => warned.push(path),
    );
    expect(filtered.map((n) => n.key)).toEqual(['home', 'admin']);
    expect(warned).toEqual(['/app/unknown']);
  });

  it('clears menuSlice state on workspacePicked and loggedOut', () => {
    const populated = {
      status: 'ready' as const,
      loadedFor: '7|BUSINESS|account.menu.view',
      view: { workspace: 'BUSINESS' as const, items: TREE, phoneBar: [], landingPath: '/app/home' },
    };
    expect(menuReducer(populated, workspacePicked('GROUP', ['home.view']))).toEqual({
      status: 'idle',
      view: null,
      loadedFor: null,
    });
    expect(menuReducer(populated, loggedOut())).toEqual({
      status: 'idle',
      view: null,
      loadedFor: null,
    });
  });
});
