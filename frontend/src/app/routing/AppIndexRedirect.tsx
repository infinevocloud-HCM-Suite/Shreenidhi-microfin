import { LinearProgress } from '@mui/material';
import { useSelector } from 'react-redux';
import { Navigate } from 'react-router';
import { useMenu } from '../../features/core/menu/useMenu';
import { firstAllowedFallbackPath } from '../appRoutes';
import type { RootState } from '../store';

export function AppIndexRedirect() {
  const auth = useSelector((state: RootState) => state.auth);
  const { status, view } = useMenu();

  if (auth.status !== 'authenticated' || auth.workspace === null || auth.mustResetPassword) {
    return <Navigate to={firstAllowedFallbackPath(auth.actions) ?? '/unauthorized'} replace />;
  }

  if (status === 'idle' || status === 'loading') {
    return <LinearProgress />;
  }

  if (status === 'error') {
    return <Navigate to={firstAllowedFallbackPath(auth.actions) ?? '/unauthorized'} replace />;
  }

  return <Navigate to={view?.landingPath ?? '/unauthorized'} replace />;
}
