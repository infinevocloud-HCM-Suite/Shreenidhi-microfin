import { useCallback, useEffect, useMemo } from 'react';
import { useDispatch, useSelector } from 'react-redux';
import { matchRoute } from '../../../app/appRoutes';
import type { AppDispatch, RootState } from '../../../app/store';
import type { MenuView } from '../../../shared/api/types';
import { log } from '../../../shared/log';
import { filterKnownItems, filterKnownPhoneBar, flatten } from './menuHelpers';
import { buildMenuSessionKey, loadMenu } from './menuSlice';

export function useMenu(): {
  status: 'idle' | 'loading' | 'ready' | 'error';
  view: MenuView | null;
  retry: () => void;
} {
  const dispatch = useDispatch<AppDispatch>();
  const auth = useSelector((state: RootState) => state.auth);
  const menu = useSelector((state: RootState) => state.menu);

  const canLoad =
    auth.status === 'authenticated' &&
    auth.workspace !== null &&
    !auth.mustResetPassword;

  const sessionKey = useMemo(
    () => (canLoad ? buildMenuSessionKey(auth.user?.id, auth.workspace, auth.actions) : null),
    [canLoad, auth.user?.id, auth.workspace, auth.actions],
  );

  useEffect(() => {
    if (sessionKey && menu.loadedFor !== sessionKey && menu.status !== 'loading') {
      void dispatch(loadMenu(sessionKey));
    }
  }, [dispatch, menu.loadedFor, menu.status, sessionKey]);

  const retry = useCallback(() => {
    if (sessionKey) {
      void dispatch(loadMenu(sessionKey));
    }
  }, [dispatch, sessionKey]);

  const filteredView = useMemo<MenuView | null>(() => {
    if (!menu.view) return null;
    const isKnown = (path: string) => Boolean(matchRoute(path));
    const items = filterKnownItems(menu.view.items, isKnown, (unknownPath) => {
      log.warn(`Ignoring menu item with unregistered route: ${unknownPath}`);
    });
    const phoneBar = filterKnownPhoneBar(menu.view.phoneBar, isKnown);
    const flatItems = flatten(items);
    const landingPath =
      menu.view.landingPath && isKnown(menu.view.landingPath)
        ? menu.view.landingPath
        : phoneBar[0]?.path ?? flatItems[0]?.path ?? null;
    return {
      ...menu.view,
      items,
      phoneBar,
      landingPath,
    };
  }, [menu.view]);

  return {
    status: menu.status,
    view: filteredView,
    retry,
  };
}
