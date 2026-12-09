import type { ReactNode } from 'react';
import HomeIcon from '@mui/icons-material/Home';
import TuneIcon from '@mui/icons-material/Tune';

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
  {
    key: 'loan-settings',
    labelKey: 'shell:menu.items.loanSettings',
    path: '/app/settings/loan',
    icon: <TuneIcon />,
    requiredAction: 'settings.view',
    group: 'shell:menu.groups.settings',
  },
];

export function getAllowedMenuItems(actions: readonly string[]): MenuItem[] {
  return MENU_ITEMS.filter((item) => actions.includes(item.requiredAction));
}

/** Phone bottom bar (rule 18): up to 5 entries, the rest behind "More". */
export const BOTTOM_NAV_MAX = 5;

export function splitBottomNav<T>(items: readonly T[]): { main: T[]; overflow: T[] } {
  return {
    main: items.slice(0, BOTTOM_NAV_MAX),
    overflow: items.slice(BOTTOM_NAV_MAX),
  };
}

export function getFirstAllowedPath(actions: readonly string[]): string | null {
  const first = getAllowedMenuItems(actions)[0];
  return first ? first.path : null;
}
