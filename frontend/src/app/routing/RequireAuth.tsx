import { useSelector } from 'react-redux';
import { Navigate, Outlet, useLocation } from 'react-router';
import {
  getLoginRedirectReason,
  shouldSkipReturnTo,
} from '../../features/core/auth/authSlice';
import type { RootState } from '../store';

export function RequireAuth() {
  const auth = useSelector((state: RootState) => state.auth);
  const location = useLocation();

  if (auth.status !== 'authenticated' || !auth.user) {
    const redirectReason = getLoginRedirectReason();
    const qs = new URLSearchParams();
    if (redirectReason) {
      qs.set('reason', redirectReason.reason);
      if (redirectReason.minutes !== undefined) {
        qs.set('minutes', String(redirectReason.minutes));
      }
    }
    if (!shouldSkipReturnTo()) {
      qs.set('returnTo', `${location.pathname}${location.search}`);
    }
    const query = qs.toString();
    return <Navigate to={query ? `/login?${query}` : '/login'} replace />;
  }

  if (auth.mustResetPassword) {
    return <Navigate to="/change-password" replace />;
  }

  if (!auth.workspace) {
    if (auth.user.workspaces.length === 0) {
      return <Navigate to="/unauthorized" replace />;
    }
    if (auth.user.workspaces.length > 1) {
      const returnTo = `${location.pathname}${location.search}`;
      return (
        <Navigate to={`/select-workspace?returnTo=${encodeURIComponent(returnTo)}`} replace />
      );
    }
  }

  return <Outlet />;
}
