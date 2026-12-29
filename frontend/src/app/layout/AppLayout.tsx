import { useEffect, useMemo, useState, type ReactNode } from 'react';
import {
  AppBar,
  BottomNavigation,
  BottomNavigationAction,
  Box,
  Button,
  Chip,
  Collapse,
  Container,
  Drawer,
  IconButton,
  List,
  ListItemButton,
  ListItemIcon,
  ListItemText,
  ListSubheader,
  Menu,
  MenuItem as MuiMenuItem,
  Paper,
  Skeleton,
  Stack,
  Toolbar,
  Tooltip,
  Typography,
} from '@mui/material';
import AccountCircleIcon from '@mui/icons-material/AccountCircle';
import ExpandLessIcon from '@mui/icons-material/ExpandLess';
import ExpandMoreIcon from '@mui/icons-material/ExpandMore';
import LanguageIcon from '@mui/icons-material/Language';
import LogoutIcon from '@mui/icons-material/Logout';
import MenuIcon from '@mui/icons-material/Menu';
import PersonIcon from '@mui/icons-material/Person';
import SwapHorizIcon from '@mui/icons-material/SwapHoriz';
import { useTranslation } from 'react-i18next';
import { useDispatch, useSelector } from 'react-redux';
import { Outlet, useLocation, useNavigate } from 'react-router';
import { authApi } from '../../features/core/auth/authApi';
import { loggedOut, preferredLanguageUpdated } from '../../features/core/auth/authSlice';
import { toApiError } from '../../shared/api/client';
import { resolveErrorMessage } from '../../shared/api/errorMessage';
import { showNotification } from '../../shared/notifications/notificationsSlice';
import {
  activeGroupKey,
  activeItem,
  moreItems,
  titleFor,
} from '../../features/core/menu/menuHelpers';
import { useMenu } from '../../features/core/menu/useMenu';
import {
  SUPPORTED_LANGUAGES,
  type SupportedLanguage,
} from '../../shared/i18n';
import { IdleWarningDialog } from '../../shared/session/IdleWarningDialog';
import { useIdleLogout } from '../../shared/session/useIdleLogout';
import { iconFor } from '../menuIcons';
import type { AppDispatch, RootState } from '../store';

const DRAWER_WIDTH = 240;
const BOTTOM_BAR_HEIGHT = 56;

export function AppLayout() {
  const { t, i18n } = useTranslation(['common', 'shell']);
  const dispatch = useDispatch<AppDispatch>();
  const navigate = useNavigate();
  const location = useLocation();
  const auth = useSelector((state: RootState) => state.auth);
  const { status: menuStatus, view: menuView, retry: retryMenu } = useMenu();

  const [langAnchor, setLangAnchor] = useState<HTMLElement | null>(null);
  const [userMenuAnchor, setUserMenuAnchor] = useState<HTMLElement | null>(null);
  const [moreOpen, setMoreOpen] = useState(false);
  const [openGroups, setOpenGroups] = useState<Record<string, boolean>>({});

  const menuItems = useMemo(() => menuView?.items ?? [], [menuView]);
  const phoneBar = useMemo(() => menuView?.phoneBar ?? [], [menuView]);
  const active = useMemo(
    () => activeItem(menuItems, location.pathname),
    [menuItems, location.pathname],
  );
  const currentGroupKey = useMemo(
    () => activeGroupKey(menuItems, location.pathname),
    [menuItems, location.pathname],
  );
  const overflowItems = useMemo(
    () => moreItems(menuItems, phoneBar),
    [menuItems, phoneBar],
  );
  const overflowTopItems = useMemo(
    () => overflowItems.filter((node) => node.kind === 'ITEM'),
    [overflowItems],
  );
  const overflowGroups = useMemo(
    () => overflowItems.filter((node) => node.kind === 'GROUP'),
    [overflowItems],
  );

  useEffect(() => {
    if (currentGroupKey) {
      setOpenGroups((prev) => (prev[currentGroupKey] ? prev : { ...prev, [currentGroupKey]: true }));
    }
  }, [currentGroupKey]);

  useEffect(() => {
    setMoreOpen(false);
  }, [location.pathname]);

  const hasMultipleWorkspaces = (auth.user?.workspaces.length ?? 0) > 1;
  const workspaceLabel = auth.workspace
    ? t(`common:workspaces.${auth.workspace}`)
    : '';

  const translateLabel = (labelKey: string, defaultValue: string) =>
    t(`shell:${labelKey}`, { defaultValue });

  const mobileTitle = titleFor(
    menuItems,
    location.pathname,
    translateLabel,
    t('common:appName'),
  );

  const showMobileBar =
    menuStatus === 'ready' && (phoneBar.length > 0 || overflowItems.length > 0);
  const activeBarValue = useMemo(() => {
    if (active && phoneBar.some((item) => item.key === active.key)) {
      return active.path ?? false;
    }
    if (overflowItems.length > 0 && active) {
      return '__more__';
    }
    return false;
  }, [active, overflowItems.length, phoneBar]);

  async function handleLogout() {
    setUserMenuAnchor(null);
    try {
      await authApi.logout();
    } catch {
      // Ignore server errors during logout
    } finally {
      dispatch(loggedOut());
      navigate('/login', { replace: true });
    }
  }

  async function handleIdleTimeout(minutes: number) {
    try {
      await authApi.logout();
    } catch {
      // Ignore server errors during idle logout (rule 21)
    } finally {
      dispatch(loggedOut({ reason: 'idle', minutes }));
      navigate(`/login?reason=idle&minutes=${minutes}`, { replace: true });
    }
  }

  const idleLogout = useIdleLogout(
    auth.status === 'authenticated',
    auth.idleMinutes,
    handleIdleTimeout,
  );

  async function handleLanguageSelect(lang: SupportedLanguage) {
    setLangAnchor(null);
    const previous: SupportedLanguage = i18n.language === 'kn' ? 'kn' : 'en';
    if (previous === lang) return;
    await i18n.changeLanguage(lang);
    if (auth.status === 'authenticated') {
      try {
        const updated = await authApi.setLanguage(lang);
        dispatch(preferredLanguageUpdated(updated.preferredLanguage));
      } catch (err) {
        await i18n.changeLanguage(previous);
        dispatch(
          showNotification({
            severity: 'error',
            message: resolveErrorMessage(toApiError(err), t),
          }),
        );
      }
    }
  }

  function renderDrawerContent(): ReactNode {
    if (menuStatus === 'loading' || menuStatus === 'idle') {
      return (
        <Stack spacing={1.5} sx={{ p: 2 }} data-testid="menu-skeleton">
          {[0, 1, 2, 3, 4].map((idx) => (
            <Skeleton key={idx} variant="rounded" height={36} />
          ))}
        </Stack>
      );
    }

    if (menuStatus === 'error') {
      return (
        <Stack spacing={1.5} sx={{ p: 2 }} data-testid="menu-error">
          <Typography variant="body2" color="text.secondary">
            {t('shell:menu.loadFailed')}
          </Typography>
          <Button variant="outlined" size="small" onClick={retryMenu}>
            {t('shell:menu.retry')}
          </Button>
        </Stack>
      );
    }

    return (
      <List sx={{ overflow: 'auto', pt: 1 }}>
        {menuItems.map((node) => {
          const IconComponent = iconFor(node.icon);
          if (node.kind === 'ITEM') {
            const isSelected = active?.key === node.key;
            return (
              <ListItemButton
                key={node.key}
                selected={isSelected}
                onClick={() => node.path && navigate(node.path)}
                sx={
                  isSelected
                    ? { borderLeft: 3, borderColor: 'primary.main', pl: '13px' }
                    : undefined
                }
              >
                <ListItemIcon>
                  <IconComponent />
                </ListItemIcon>
                <ListItemText primary={translateLabel(node.labelKey, node.label)} />
              </ListItemButton>
            );
          }

          const isOpen = Boolean(openGroups[node.key]);
          return (
            <Box key={node.key}>
              <ListItemButton
                onClick={() =>
                  setOpenGroups((prev) => ({ ...prev, [node.key]: !prev[node.key] }))
                }
              >
                <ListItemIcon>
                  <IconComponent />
                </ListItemIcon>
                <ListItemText primary={translateLabel(node.labelKey, node.label)} />
                {isOpen ? <ExpandLessIcon /> : <ExpandMoreIcon />}
              </ListItemButton>
              <Collapse in={isOpen} timeout="auto" unmountOnExit>
                <List component="div" disablePadding>
                  {node.children.map((child) => {
                    const ChildIcon = iconFor(child.icon);
                    const childSelected = active?.key === child.key;
                    return (
                      <ListItemButton
                        key={child.key}
                        selected={childSelected}
                        onClick={() => child.path && navigate(child.path)}
                        sx={{
                          pl: childSelected ? '29px' : 4,
                          ...(childSelected
                            ? { borderLeft: 3, borderColor: 'primary.main' }
                            : {}),
                        }}
                      >
                        <ListItemIcon>
                          <ChildIcon />
                        </ListItemIcon>
                        <ListItemText primary={translateLabel(child.labelKey, child.label)} />
                      </ListItemButton>
                    );
                  })}
                </List>
              </Collapse>
            </Box>
          );
        })}
      </List>
    );
  }

  return (
    <Box sx={{ display: 'flex', minHeight: '100vh', bgcolor: 'background.default' }}>
      <AppBar
        position="fixed"
        className="no-print"
        sx={{
          zIndex: (theme) => theme.zIndex.drawer + 1,
          '@media print': { display: 'none' },
        }}
      >
        <Toolbar sx={{ gap: 1 }}>
          <Typography
            variant="h6"
            noWrap
            sx={{ flexGrow: 1, display: { xs: 'none', md: 'block' } }}
          >
            {t('common:appName')}
          </Typography>
          <Typography
            variant="h6"
            noWrap
            data-testid="mobile-topbar-title"
            sx={{ flexGrow: 1, display: { xs: 'block', md: 'none' } }}
          >
            {mobileTitle}
          </Typography>

          {workspaceLabel ? (
            hasMultipleWorkspaces ? (
              <Tooltip title={t('shell:topbar.switchWorkspace')}>
                <Chip
                  data-testid="workspace-chip"
                  label={workspaceLabel}
                  color="secondary"
                  size="small"
                  icon={<SwapHorizIcon />}
                  onClick={() => navigate('/select-workspace')}
                  sx={{ color: 'common.white', fontWeight: 500 }}
                />
              </Tooltip>
            ) : (
              <Chip
                data-testid="workspace-chip"
                label={workspaceLabel}
                color="secondary"
                size="small"
                sx={{ color: 'common.white', fontWeight: 500 }}
              />
            )
          ) : null}

          {auth.user?.displayName ? (
            <Typography
              variant="body2"
              noWrap
              sx={{ display: { xs: 'none', sm: 'block' }, ml: 1 }}
            >
              {auth.user.displayName}
            </Typography>
          ) : null}

          <Tooltip title={t('shell:topbar.language')}>
            <IconButton
              color="inherit"
              aria-label={t('shell:topbar.language')}
              onClick={(e) => setLangAnchor(e.currentTarget)}
            >
              <LanguageIcon />
            </IconButton>
          </Tooltip>
          <Menu
            anchorEl={langAnchor}
            open={Boolean(langAnchor)}
            onClose={() => setLangAnchor(null)}
          >
            {SUPPORTED_LANGUAGES.map((lang) => (
              <MuiMenuItem
                key={lang}
                selected={i18n.language === lang}
                onClick={() => handleLanguageSelect(lang)}
              >
                {t(`common:languages.${lang}`)}
              </MuiMenuItem>
            ))}
          </Menu>

          <Tooltip title={t('shell:topbar.accountMenu')}>
            <IconButton
              color="inherit"
              aria-label={t('shell:topbar.accountMenu')}
              onClick={(e) => setUserMenuAnchor(e.currentTarget)}
            >
              <AccountCircleIcon />
            </IconButton>
          </Tooltip>
          <Menu
            anchorEl={userMenuAnchor}
            open={Boolean(userMenuAnchor)}
            onClose={() => setUserMenuAnchor(null)}
          >
            <MuiMenuItem
              onClick={() => {
                setUserMenuAnchor(null);
                navigate('/app/account');
              }}
            >
              <ListItemIcon>
                <PersonIcon fontSize="small" />
              </ListItemIcon>
              <ListItemText>{t('shell:topbar.myAccount')}</ListItemText>
            </MuiMenuItem>
            {hasMultipleWorkspaces ? (
              <MuiMenuItem
                onClick={() => {
                  setUserMenuAnchor(null);
                  navigate('/select-workspace');
                }}
              >
                <ListItemIcon>
                  <SwapHorizIcon fontSize="small" />
                </ListItemIcon>
                <ListItemText>{t('shell:topbar.switchWorkspace')}</ListItemText>
              </MuiMenuItem>
            ) : null}
            <MuiMenuItem onClick={() => void handleLogout()}>
              <ListItemIcon>
                <LogoutIcon fontSize="small" />
              </ListItemIcon>
              <ListItemText>{t('shell:topbar.logout')}</ListItemText>
            </MuiMenuItem>
          </Menu>
        </Toolbar>
      </AppBar>

      <Box
        component="nav"
        className="no-print"
        data-testid="desktop-drawer"
        sx={{
          width: { md: DRAWER_WIDTH },
          flexShrink: { md: 0 },
          display: { xs: 'none', md: 'block' },
          '@media print': { display: 'none' },
        }}
      >
        <Drawer
          variant="permanent"
          sx={{
            '& .MuiDrawer-paper': {
              width: DRAWER_WIDTH,
              boxSizing: 'border-box',
            },
          }}
          open
        >
          <Toolbar />
          {renderDrawerContent()}
        </Drawer>
      </Box>

      <Box
        component="main"
        sx={{
          flexGrow: 1,
          width: { xs: '100%', md: `calc(100% - ${DRAWER_WIDTH}px)` },
          pb: { xs: `${BOTTOM_BAR_HEIGHT + 16}px`, md: 3 },
          '@media print': { width: '100%', pb: 0 },
        }}
      >
        <Toolbar className="no-print" sx={{ '@media print': { display: 'none' } }} />
        <Container maxWidth={false} sx={{ maxWidth: 1400, py: 3 }}>
          <Outlet />
        </Container>
      </Box>

      {showMobileBar ? (
        <Paper
          data-testid="mobile-bottom-bar"
          className="no-print"
          elevation={3}
          sx={{
            position: 'fixed',
            bottom: 0,
            left: 0,
            right: 0,
            pb: 'env(safe-area-inset-bottom)',
            display: { xs: 'block', md: 'none' },
            zIndex: (theme) => theme.zIndex.appBar,
            '@media print': { display: 'none' },
          }}
        >
          <BottomNavigation
            showLabels
            value={activeBarValue}
            sx={{ height: BOTTOM_BAR_HEIGHT }}
            onChange={(_event, newValue: string) => {
              if (newValue === '__more__') {
                setMoreOpen(true);
              } else {
                navigate(newValue);
              }
            }}
          >
            {phoneBar.map((item) => {
              const IconComponent = iconFor(item.icon);
              return (
                <BottomNavigationAction
                  key={item.key}
                  value={item.path}
                  label={translateLabel(item.labelKey, item.label)}
                  icon={<IconComponent />}
                />
              );
            })}
            {overflowItems.length > 0 ? (
              <BottomNavigationAction
                value="__more__"
                label={t('shell:menu.more')}
                icon={<MenuIcon />}
              />
            ) : null}
          </BottomNavigation>

          <Drawer
            anchor="bottom"
            open={moreOpen}
            onClose={() => setMoreOpen(false)}
            PaperProps={{
              sx: { maxHeight: '70vh' },
              'data-testid': 'more-sheet',
            }}
          >
            <List>
              {overflowTopItems.map((item) => {
                const IconComponent = iconFor(item.icon);
                return (
                  <ListItemButton
                    key={item.key}
                    selected={active?.key === item.key}
                    onClick={() => {
                      setMoreOpen(false);
                      if (item.path) navigate(item.path);
                    }}
                  >
                    <ListItemIcon>
                      <IconComponent />
                    </ListItemIcon>
                    <ListItemText primary={translateLabel(item.labelKey, item.label)} />
                  </ListItemButton>
                );
              })}
              {overflowGroups.map((group) => (
                <Box key={group.key}>
                  <ListSubheader component="div">
                    {translateLabel(group.labelKey, group.label)}
                  </ListSubheader>
                  {group.children.map((child) => {
                    const ChildIcon = iconFor(child.icon);
                    return (
                      <ListItemButton
                        key={child.key}
                        selected={active?.key === child.key}
                        onClick={() => {
                          setMoreOpen(false);
                          if (child.path) navigate(child.path);
                        }}
                      >
                        <ListItemIcon>
                          <ChildIcon />
                        </ListItemIcon>
                        <ListItemText primary={translateLabel(child.labelKey, child.label)} />
                      </ListItemButton>
                    );
                  })}
                </Box>
              ))}
            </List>
          </Drawer>
        </Paper>
      ) : null}

      <IdleWarningDialog
        open={idleLogout.warningOpen}
        secondsRemaining={idleLogout.secondsRemaining}
        onStayLoggedIn={idleLogout.stayLoggedIn}
        onLogOut={() => void handleLogout()}
      />
    </Box>
  );
}
