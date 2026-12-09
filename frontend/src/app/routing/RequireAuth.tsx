import { useSelector } from 'react-redux';
import { Navigate, Outlet, useLocation } from 'react-router';
import { shouldSkipReturnTo } from '../../features/core/auth/authSlice';
import type { RootState } from '../store';

export function RequireAuth() {
  const auth = useSelector((state: RootState) => state.auth);
  const location = useLocation();

  if (auth.status !== 'authenticated' || !auth.user) {
    if (shouldSkipReturnTo()) {
      return <Navigate to="/login" replace />;
    }
    const returnTo = `${location.pathname}${location.search}`;
    return <Navigate to={`/login?returnTo=${encodeURIComponent(returnTo)}`} replace />;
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
