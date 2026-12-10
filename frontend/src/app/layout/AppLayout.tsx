import { useState, type ReactNode } from 'react';
import {
  AppBar,
  BottomNavigation,
  BottomNavigationAction,
  Box,
  Chip,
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
  Toolbar,
  Tooltip,
  Typography,
} from '@mui/material';
import AccountCircleIcon from '@mui/icons-material/AccountCircle';
import LanguageIcon from '@mui/icons-material/Language';
import LogoutIcon from '@mui/icons-material/Logout';
import MoreHorizIcon from '@mui/icons-material/MoreHoriz';
import PersonIcon from '@mui/icons-material/Person';
import SwapHorizIcon from '@mui/icons-material/SwapHoriz';
import { useTranslation } from 'react-i18next';
import { useDispatch, useSelector } from 'react-redux';
import { Outlet, useLocation, useNavigate } from 'react-router';
import {
  SUPPORTED_LANGUAGES,
  type SupportedLanguage,
} from '../../shared/i18n';
import { authApi } from '../../features/core/auth/authApi';
import { loggedOut } from '../../features/core/auth/authSlice';
import { IdleWarningDialog } from '../../shared/session/IdleWarningDialog';
import { useIdleLogout } from '../../shared/session/useIdleLogout';
import { getAllowedMenuItems, splitBottomNav, type MenuItem } from '../menu';
import type { AppDispatch, RootState } from '../store';

const DRAWER_WIDTH = 240;
const BOTTOM_BAR_HEIGHT = 56;

export function AppLayout() {
  const { t, i18n } = useTranslation(['common', 'shell']);
  const dispatch = useDispatch<AppDispatch>();
  const navigate = useNavigate();
  const location = useLocation();
  const auth = useSelector((state: RootState) => state.auth);

  const [langAnchor, setLangAnchor] = useState<HTMLElement | null>(null);
  const [userMenuAnchor, setUserMenuAnchor] = useState<HTMLElement | null>(null);
  const [moreAnchor, setMoreAnchor] = useState<HTMLElement | null>(null);

  const allowedItems = getAllowedMenuItems(auth.actions);
  const groupedItems = allowedItems.reduce<Array<{ group?: string; items: MenuItem[] }>>(
    (acc, item) => {
      const existing = acc.find((g) => g.group === item.group);
      if (existing) {
        existing.items.push(item);
      } else {
        acc.push({ group: item.group, items: [item] });
      }
      return acc;
    },
    [],
  );

  const hasMultipleWorkspaces = (auth.user?.workspaces.length ?? 0) > 1;
  const workspaceLabel = auth.workspace
    ? t(`common:workspaces.${auth.workspace}`)
    : '';

  const { main: mobileMainItems, overflow: mobileOverflowItems } = splitBottomNav(allowedItems);
  const activeNavPath =
    allowedItems.find((item) => location.pathname.startsWith(item.path))?.path ?? false;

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

  function handleLanguageSelect(lang: SupportedLanguage) {
    void i18n.changeLanguage(lang);
    setLangAnchor(null);
  }

  function renderDrawerContent(): ReactNode {
    return (
      <Box sx={{ overflow: 'auto', pt: 1 }}>
        {groupedItems.map((section, idx) => (
          <List
            key={section.group ?? `group-${idx}`}
            subheader={
              section.group ? (
                <ListSubheader component="div">{t(section.group)}</ListSubheader>
              ) : undefined
            }
          >
            {section.items.map((item) => (
              <ListItemButton
                key={item.key}
                selected={location.pathname.startsWith(item.path)}
                onClick={() => navigate(item.path)}
              >
                <ListItemIcon>{item.icon}</ListItemIcon>
                <ListItemText primary={t(item.labelKey)} />
              </ListItemButton>
            ))}
          </List>
        ))}
      </Box>
    );
  }

  return (
    <Box sx={{ display: 'flex', minHeight: '100vh', bgcolor: 'background.default' }}>
      <AppBar
        position="fixed"
        sx={{ zIndex: (theme) => theme.zIndex.drawer + 1 }}
      >
        <Toolbar sx={{ gap: 1 }}>
          <Typography variant="h6" noWrap sx={{ flexGrow: 1 }}>
            {t('common:appName')}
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
        data-testid="desktop-drawer"
        sx={{
          width: { md: DRAWER_WIDTH },
          flexShrink: { md: 0 },
          display: { xs: 'none', md: 'block' },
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
        }}
      >
        <Toolbar />
        <Container maxWidth={false} sx={{ maxWidth: 1400, py: 3 }}>
          <Outlet />
        </Container>
      </Box>

      <Paper
        data-testid="mobile-bottom-bar"
        elevation={3}
        sx={{
          position: 'fixed',
          bottom: 0,
          left: 0,
          right: 0,
          height: BOTTOM_BAR_HEIGHT,
          display: { xs: 'block', md: 'none' },
          zIndex: (theme) => theme.zIndex.appBar,
        }}
      >
        <BottomNavigation
          showLabels
          value={activeNavPath}
          sx={{ height: BOTTOM_BAR_HEIGHT }}
          onChange={(_event, newValue: string) => {
            if (newValue !== '__more__') {
              navigate(newValue);
            }
          }}
        >
          {mobileMainItems.map((item) => (
            <BottomNavigationAction
              key={item.key}
              value={item.path}
              label={t(item.labelKey)}
              icon={item.icon}
            />
          ))}
          {mobileOverflowItems.length > 0 ? (
            <BottomNavigationAction
              value="__more__"
              label={t('shell:menu.items.more')}
              icon={<MoreHorizIcon />}
              onClick={(e) => setMoreAnchor(e.currentTarget)}
            />
          ) : null}
        </BottomNavigation>
        <Menu
          anchorEl={moreAnchor}
          open={Boolean(moreAnchor)}
          onClose={() => setMoreAnchor(null)}
        >
          {mobileOverflowItems.map((item) => (
            <MuiMenuItem
              key={item.key}
              onClick={() => {
                setMoreAnchor(null);
                navigate(item.path);
              }}
            >
              {t(item.labelKey)}
            </MuiMenuItem>
          ))}
        </Menu>
      </Paper>

      <IdleWarningDialog
        open={idleLogout.warningOpen}
        secondsRemaining={idleLogout.secondsRemaining}
        onStayLoggedIn={idleLogout.stayLoggedIn}
        onLogOut={() => void handleLogout()}
      />
    </Box>
  );
}
