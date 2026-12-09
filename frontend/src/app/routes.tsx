import { createBrowserRouter, Navigate } from 'react-router';
import { AccountPage } from '../features/core/account/AccountPage';
import { ChangePasswordPage } from '../features/core/auth/ChangePasswordPage';
import { LoginPage } from '../features/core/auth/LoginPage';
import { SelectWorkspacePage } from '../features/core/auth/SelectWorkspacePage';
import { HomePage } from '../features/core/home/HomePage';
import { LoanSettingsPage } from '../features/core/settings/LoanSettingsPage';
import { NotFoundPage } from '../shared/pages/NotFoundPage';
import { UnauthorizedPage } from '../shared/pages/UnauthorizedPage';
import { AppLayout } from './layout/AppLayout';
import { AppIndexRedirect } from './routing/AppIndexRedirect';
import { RequireAction } from './routing/RequireAction';
import { RequireAuth } from './routing/RequireAuth';

export const router = createBrowserRouter([
  {
    path: '/',
    element: <Navigate to="/app" replace />,
  },
  {
    path: '/login',
    element: <LoginPage />,
  },
  {
    path: '/select-workspace',
    element: <SelectWorkspacePage />,
  },
  {
    path: '/change-password',
    element: <ChangePasswordPage />,
  },
  {
    path: '/unauthorized',
    element: <UnauthorizedPage />,
  },
  {
    path: '/not-found',
    element: <NotFoundPage />,
  },
  {
    path: '/app',
    element: <RequireAuth />,
    children: [
      {
        element: <AppLayout />,
        children: [
          {
            index: true,
            element: <AppIndexRedirect />,
          },
          {
            path: 'home',
            element: (
              <RequireAction action="home.view">
                <HomePage />
              </RequireAction>
            ),
          },
          {
            path: 'account',
            element: (
              <RequireAction action="account.view">
                <AccountPage />
              </RequireAction>
            ),
          },
          {
            path: 'settings/loan',
            element: (
              <RequireAction action="settings.view">
                <LoanSettingsPage />
              </RequireAction>
            ),
          },
          {
            path: '*',
            element: <Navigate to="/not-found" replace />,
          },
        ],
      },
    ],
  },
  {
    path: '*',
    element: <NotFoundPage />,
  },
]);
