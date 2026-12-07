import type { ReactNode } from 'react';
import { useCan } from './useCan';

export interface CanProps {
  action: string | readonly string[];
  fallback?: ReactNode;
  children: ReactNode;
}

export function Can({ action, fallback = null, children }: CanProps) {
  const allowed = useCan(action);
  return allowed ? <>{children}</> : <>{fallback}</>;
}
