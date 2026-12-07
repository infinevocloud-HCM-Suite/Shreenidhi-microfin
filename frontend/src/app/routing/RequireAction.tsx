import type { ReactNode } from 'react';
import { Navigate, Outlet } from 'react-router';
import { useCan } from '../../features/core/auth/useCan';

export interface RequireActionProps {
  action: string | readonly string[];
  children?: ReactNode;
}

export function RequireAction({ action, children }: RequireActionProps) {
  const allowed = useCan(action);
  if (!allowed) {
    return <Navigate to="/unauthorized" replace />;
  }
  return children ? <>{children}</> : <Outlet />;
}
