import { useSelector } from 'react-redux';
import type { RootState } from '../../../app/store';

export function hasAnyAction(
  heldActions: readonly string[],
  required: string | readonly string[],
): boolean {
  const list = Array.isArray(required) ? required : [required];
  return list.some((code) => heldActions.includes(code));
}

export function useCan(action: string | readonly string[]): boolean {
  const actions = useSelector((state: RootState) => state.auth.actions);
  return hasAnyAction(actions, action);
}
