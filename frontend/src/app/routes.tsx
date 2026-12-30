import type { ReactNode } from 'react';
import { createBrowserRouter, Navigate, type RouteObject } from 'react-router';
import { AccountPage } from '../features/core/account/AccountPage';
import { ChangePasswordPage } from '../features/core/auth/ChangePasswordPage';
import { ForgotPasswordPage } from '../features/core/auth/ForgotPasswordPage';
import { LoginPage } from '../features/core/auth/LoginPage';
import { ResetPasswordPage } from '../features/core/auth/ResetPasswordPage';
import { SelectWorkspacePage } from '../features/core/auth/SelectWorkspacePage';
import { DashboardPage } from '../features/dashboard/DashboardPage';
import { LandingPage } from '../features/core/home/LandingPage';
import { LocationsPage } from '../features/core/locations/LocationsPage';
import { SharedKitPage } from '../features/dev/SharedKitPage';
import { RoleFormPage } from '../features/core/roles/RoleFormPage';
import { RolesPage } from '../features/core/roles/RolesPage';
import { LoanSettingsPage } from '../features/core/settings/LoanSettingsPage';
import { EmiCalculatorPage } from '../features/ledger/quote/EmiCalculatorPage';
import { AgentAllocationPage } from '../features/business/agentAllocation/AgentAllocationPage';
import { CustomerProfilePage } from '../features/business/customers/CustomerProfilePage';
import { CustomersPage } from '../features/business/customers/CustomersPage';
import { PipelinePage } from '../features/business/pipeline/PipelinePage';
import { MemberProfilePage } from '../features/group/members/MemberProfilePage';
import { MembersPage } from '../features/group/members/MembersPage';
import { CentreDetailPage } from '../features/group/centres/CentreDetailPage';
import { CentresPage } from '../features/group/centres/CentresPage';
import { CentreCollectionPage } from '../features/group/collection/CentreCollectionPage';
import { PenaltiesPage } from '../features/ledger/penalties/PenaltiesPage';
import { LoanAccountsPage } from '../features/ledger/accounts/LoanAccountsPage';
import { LoanStatementPage } from '../features/ledger/accounts/LoanStatementPage';
import { LoanStatusPage } from '../features/ledger/status/LoanStatusPage';
import { TrialBalancePage } from '../features/ledger/journal/TrialBalancePage';
import { ReportsPage } from '../features/reports/ReportsPage';
import { ReportSchedulesPage } from '../features/reports/ReportSchedulesPage';
import { DownloadLogPage } from '../features/reports/DownloadLogPage';
import { AuditorExportPage } from '../features/reports/AuditorExportPage';
import { ReceiptPage } from '../features/ledger/receipts/ReceiptPage';
import { CollectionPage } from '../features/ledger/collection/CollectionPage';
import { RecordReceiptPage } from '../features/ledger/receipts/RecordReceiptPage';
import { CashHandoverPage } from '../features/ledger/handover/CashHandoverPage';
import { ForeclosuresPage } from '../features/ledger/foreclosure/ForeclosuresPage';
import { ReversalsPage } from '../features/ledger/reversals/ReversalsPage';
import { UserFormPage } from '../features/core/users/UserFormPage';
import { UsersPage } from '../features/core/users/UsersPage';
import { NotFoundPage } from '../shared/pages/NotFoundPage';
import { UnauthorizedPage } from '../shared/pages/UnauthorizedPage';
import { UpdateRequiredPage } from '../features/core/app/UpdateRequiredPage';
import { APP_ROUTES } from './appRoutes';
import { AppLayout } from './layout/AppLayout';
import { AppIndexRedirect } from './routing/AppIndexRedirect';
import { isAppShell } from './routing/isAppShell';
import { RequireAction } from './routing/RequireAction';
import { RequireAuth } from './routing/RequireAuth';

const APP_ROUTE_ELEMENTS: Record<string, ReactNode> = {
  '/app/home': <DashboardPage />,
  '/app/account': <AccountPage />,
  '/app/roles': <RolesPage />,
  '/app/roles/new': <RoleFormPage mode="new" />,
  '/app/roles/:id': <RoleFormPage mode="view" />,
  '/app/roles/:id/edit': <RoleFormPage mode="edit" />,
  '/app/users': <UsersPage />,
  '/app/users/new': <UserFormPage mode="new" />,
  '/app/users/:id': <UserFormPage mode="view" />,
  '/app/users/:id/edit': <UserFormPage mode="edit" />,
  '/app/locations': <LocationsPage />,
  '/app/settings/loan': <LoanSettingsPage />,
  '/app/tools/emi-calculator': <EmiCalculatorPage />,
  '/app/collection': <CollectionPage />,
  '/app/collection/centre-sheet': <CentreCollectionPage />,
  '/app/collection/receipt': <RecordReceiptPage />,
  '/app/collection/cash-handover': <CashHandoverPage />,
  '/app/collection/reversals': <ReversalsPage />,
  '/app/collection/foreclosures': <ForeclosuresPage />,
  '/app/business/agent-allocation': <AgentAllocationPage />,
  '/app/business/customers': <CustomersPage />,
  '/app/business/customers/:id': <CustomerProfilePage />,
  '/app/pipeline': <PipelinePage />,
  '/app/group/members': <MembersPage />,
  '/app/group/members/:id': <MemberProfilePage />,
  '/app/group/centres': <CentresPage />,
  '/app/group/centres/:id': <CentreDetailPage />,
  '/app/penalties': <PenaltiesPage />,
  '/app/loans/status': <LoanStatusPage />,
  '/app/loans': <LoanAccountsPage />,
  '/app/loans/:loanId': <LoanStatementPage />,
  '/app/receipts/:id': <ReceiptPage />,
  '/app/ledger/trial-balance': <TrialBalancePage />,
  '/app/reports': <ReportsPage />,
  '/app/reports/schedules': <ReportSchedulesPage />,
  '/app/reports/downloads': <DownloadLogPage />,
  '/app/reports/auditor-export': <AuditorExportPage />,
  ...(import.meta.env.DEV || import.meta.env.VITE_E2E === '1'
    ? { '/app/dev/shared-kit': <SharedKitPage /> }
    : {}),
};

const appChildRoutes: RouteObject[] = [
  {
    index: true,
    element: <AppIndexRedirect />,
  },
  ...APP_ROUTES.map((entry) => ({
    path: entry.path.replace(/^\/app\//, ''),
    element: (
      <RequireAction action={entry.requiredAction}>
        {APP_ROUTE_ELEMENTS[entry.path]}
      </RequireAction>
    ),
  })),
  {
    path: '*',
    element: <Navigate to="/not-found" replace />,
  },
];

export const router = createBrowserRouter([
  {
    path: '/',
    element: isAppShell() ? <Navigate to="/app" replace /> : <LandingPage />,
  },
  {
    path: '/login',
    element: <LoginPage />,
  },
  {
    path: '/forgot-password',
    element: <ForgotPasswordPage />,
  },
  {
    path: '/reset-password',
    element: <ResetPasswordPage />,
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
    path: '/update-required',
    element: <UpdateRequiredPage />,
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
        children: appChildRoutes,
      },
    ],
  },
  {
    path: '*',
    element: <NotFoundPage />,
  },
]);
