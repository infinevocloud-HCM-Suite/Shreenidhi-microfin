import type { ReactNode } from 'react';
import HomeIcon from '@mui/icons-material/Home';

export interface MenuItem {
  key: string;
  labelKey: string;
  path: string;
  icon: ReactNode;
  requiredAction: string;
  group?: string;
}

export const MENU_ITEMS: readonly MenuItem[] = [
  {
    key: 'home',
    labelKey: 'shell:menu.items.home',
    path: '/app/home',
    icon: <HomeIcon />,
    requiredAction: 'home.view',
    group: 'shell:menu.groups.home',
  },
];

export function getAllowedMenuItems(actions: readonly string[]): MenuItem[] {
  return MENU_ITEMS.filter((item) => actions.includes(item.requiredAction));
}

export function getFirstAllowedPath(actions: readonly string[]): string | null {
  const first = getAllowedMenuItems(actions)[0];
  return first ? first.path : null;
}
