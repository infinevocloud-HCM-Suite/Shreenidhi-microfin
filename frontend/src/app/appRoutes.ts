import { matchPath } from 'react-router';

export interface AppRouteEntry {
  path: string;
  requiredAction: string;
  /** Landing-eligible root screen paths in T-00 fallback order (when /api/me/menu fails). */
  fallbackLanding?: boolean;
}

export const APP_ROUTES: readonly AppRouteEntry[] = [
  { path: '/app/home', requiredAction: 'home.view', fallbackLanding: true },
  { path: '/app/users', requiredAction: 'user.view', fallbackLanding: true },
  { path: '/app/users/new', requiredAction: 'user.edit' },
  { path: '/app/users/:id', requiredAction: 'user.view' },
  { path: '/app/users/:id/edit', requiredAction: 'user.edit' },
  { path: '/app/roles', requiredAction: 'role.view', fallbackLanding: true },
  { path: '/app/roles/new', requiredAction: 'role.edit' },
  { path: '/app/roles/:id', requiredAction: 'role.view' },
  { path: '/app/roles/:id/edit', requiredAction: 'role.edit' },
  { path: '/app/locations', requiredAction: 'location.view', fallbackLanding: true },
  { path: '/app/settings/loan', requiredAction: 'settings.view', fallbackLanding: true },
  { path: '/app/tools/emi-calculator', requiredAction: 'loan.quote', fallbackLanding: true },
  { path: '/app/collection', requiredAction: 'collection.view', fallbackLanding: true },
  { path: '/app/collection/centre-sheet', requiredAction: 'collection.centre_sheet.view', fallbackLanding: true },
  { path: '/app/collection/receipt', requiredAction: 'collection.record', fallbackLanding: true },
  { path: '/app/collection/cash-handover', requiredAction: 'cash.handover.view', fallbackLanding: true },
  { path: '/app/collection/reversals', requiredAction: 'collection.reversal.view', fallbackLanding: true },
  { path: '/app/collection/foreclosures', requiredAction: 'foreclosure.view', fallbackLanding: true },
  { path: '/app/business/agent-allocation', requiredAction: 'agent_assignment.view', fallbackLanding: true },
  { path: '/app/business/customers', requiredAction: 'customer.view', fallbackLanding: false },
  { path: '/app/business/customers/:id', requiredAction: 'customer.view' },
  { path: '/app/pipeline', requiredAction: 'pipeline.application.view', fallbackLanding: true },
  { path: '/app/group/members', requiredAction: 'member.view', fallbackLanding: false },
  { path: '/app/group/members/:id', requiredAction: 'member.view' },
  { path: '/app/group/centres', requiredAction: 'centre.view', fallbackLanding: false },
  { path: '/app/group/centres/:id', requiredAction: 'centre.view' },
  { path: '/app/penalties', requiredAction: 'penalty.view', fallbackLanding: true },
  { path: '/app/loans/status', requiredAction: 'loan.status.view', fallbackLanding: true },
  { path: '/app/loans', requiredAction: 'loan.account.view', fallbackLanding: true },
  { path: '/app/loans/:loanId', requiredAction: 'loan.account.view' },
  { path: '/app/receipts/:id', requiredAction: 'collection.view' },
  { path: '/app/ledger/trial-balance', requiredAction: 'ledger.trial_balance.view', fallbackLanding: true },
  { path: '/app/reports', requiredAction: 'report.view', fallbackLanding: true },
  { path: '/app/reports/schedules', requiredAction: 'report.schedule.view', fallbackLanding: true },
  { path: '/app/reports/downloads', requiredAction: 'report.download_log.view', fallbackLanding: true },
  { path: '/app/reports/auditor-export', requiredAction: 'report.auditor.export', fallbackLanding: true },
  { path: '/app/account', requiredAction: 'account.view' },
  ...(import.meta.env.DEV || import.meta.env.VITE_E2E === '1'
    ? [{ path: '/app/dev/shared-kit', requiredAction: 'home.view' }]
    : []),
];

export function matchRoute(pathname: string): AppRouteEntry | null {
  for (const route of APP_ROUTES) {
    if (matchPath({ path: route.path, end: true }, pathname)) {
      return route;
    }
  }
  return null;
}

export function firstAllowedFallbackPath(actions: readonly string[]): string | null {
  for (const route of APP_ROUTES) {
    if (route.fallbackLanding && actions.includes(route.requiredAction)) {
      return route.path;
    }
  }
  return null;
}
