import { createBrowserRouter, Navigate } from 'react-router';
import { AccountPage } from '../features/core/account/AccountPage';
import { ChangePasswordPage } from '../features/core/auth/ChangePasswordPage';
import { LoginPage } from '../features/core/auth/LoginPage';
import { SelectWorkspacePage } from '../features/core/auth/SelectWorkspacePage';
import { HomePage } from '../features/core/home/HomePage';
import { RoleFormPage } from '../features/core/roles/RoleFormPage';
import { RolesPage } from '../features/core/roles/RolesPage';
import { LoanSettingsPage } from '../features/core/settings/LoanSettingsPage';
import { UserFormPage } from '../features/core/users/UserFormPage';
import { UsersPage } from '../features/core/users/UsersPage';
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
            path: 'roles',
            element: (
              <RequireAction action="role.view">
                <RolesPage />
              </RequireAction>
            ),
          },
          {
            path: 'roles/new',
            element: (
              <RequireAction action="role.edit">
                <RoleFormPage mode="new" />
              </RequireAction>
            ),
          },
          {
            path: 'roles/:id',
            element: (
              <RequireAction action="role.view">
                <RoleFormPage mode="view" />
              </RequireAction>
            ),
          },
          {
            path: 'roles/:id/edit',
            element: (
              <RequireAction action="role.edit">
                <RoleFormPage mode="edit" />
              </RequireAction>
            ),
          },
          {
            path: 'users',
            element: (
              <RequireAction action="user.view">
                <UsersPage />
              </RequireAction>
            ),
          },
          {
            path: 'users/new',
            element: (
              <RequireAction action="user.edit">
                <UserFormPage mode="new" />
              </RequireAction>
            ),
          },
          {
            path: 'users/:id',
            element: (
              <RequireAction action="user.view">
                <UserFormPage mode="view" />
              </RequireAction>
            ),
          },
          {
            path: 'users/:id/edit',
            element: (
              <RequireAction action="user.edit">
                <UserFormPage mode="edit" />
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
