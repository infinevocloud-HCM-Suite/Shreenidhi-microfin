import type { MenuLeaf, MenuNode } from '../../../shared/api/types';

export function filterKnownItems(
  items: readonly MenuNode[],
  isKnownPath: (path: string) => boolean,
  onUnknown?: (path: string) => void,
): MenuNode[] {
  const result: MenuNode[] = [];
  for (const node of items) {
    if (node.kind === 'ITEM') {
      if (node.path && isKnownPath(node.path)) {
        result.push(node);
      } else if (node.path) {
        onUnknown?.(node.path);
      }
    } else {
      const keptChildren = filterKnownItems(node.children ?? [], isKnownPath, onUnknown);
      if (keptChildren.length > 0) {
        result.push({ ...node, children: keptChildren });
      }
    }
  }
  return result;
}

export function filterKnownPhoneBar(
  phoneBar: readonly MenuLeaf[],
  isKnownPath: (path: string) => boolean,
): MenuLeaf[] {
  return phoneBar.filter((leaf) => isKnownPath(leaf.path));
}

export function flatten(items: readonly MenuNode[]): MenuNode[] {
  const flat: MenuNode[] = [];
  for (const node of items) {
    if (node.kind === 'ITEM') {
      flat.push(node);
    } else if (node.children?.length) {
      flat.push(...flatten(node.children));
    }
  }
  return flat;
}

function pathMatchesPrefix(pathname: string, itemPath: string): boolean {
  return pathname === itemPath || pathname.startsWith(`${itemPath}/`);
}

export function activeItem(items: readonly MenuNode[], pathname: string): MenuNode | null {
  let best: MenuNode | null = null;
  for (const node of flatten(items)) {
    if (
      node.path &&
      pathMatchesPrefix(pathname, node.path) &&
      (!best || !best.path || node.path.length > best.path.length)
    ) {
      best = node;
    }
  }
  return best;
}

export function activeGroupKey(items: readonly MenuNode[], pathname: string): string | null {
  const active = activeItem(items, pathname);
  if (!active) return null;
  for (const node of items) {
    if (node.kind === 'GROUP' && node.children.some((child) => child.key === active.key)) {
      return node.key;
    }
  }
  return null;
}

export function moreItems(items: readonly MenuNode[], phoneBar: readonly MenuLeaf[]): MenuNode[] {
  const pinnedKeys = new Set(phoneBar.map((item) => item.key));
  const result: MenuNode[] = [];
  for (const node of items) {
    if (node.kind === 'ITEM') {
      if (!pinnedKeys.has(node.key)) {
        result.push(node);
      }
    } else {
      const remainingChildren = node.children.filter((child) => !pinnedKeys.has(child.key));
      if (remainingChildren.length > 0) {
        result.push({ ...node, children: remainingChildren });
      }
    }
  }
  return result;
}

export function titleFor(
  items: readonly MenuNode[],
  pathname: string,
  translate: (labelKey: string, defaultValue: string) => string,
  fallbackTitle: string,
): string {
  const active = activeItem(items, pathname);
  if (!active) return fallbackTitle;
  return translate(active.labelKey, active.label);
}
