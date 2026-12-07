import { useSelector } from 'react-redux';
import { Navigate } from 'react-router';
import { getFirstAllowedPath } from '../menu';
import type { RootState } from '../store';

export function AppIndexRedirect() {
  const actions = useSelector((state: RootState) => state.auth.actions);
  const target = getFirstAllowedPath(actions);
  return <Navigate to={target ?? '/unauthorized'} replace />;
}
