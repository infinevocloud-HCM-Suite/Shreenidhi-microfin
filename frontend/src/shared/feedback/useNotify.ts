import { useContext } from 'react';
import { NotifyContext, type NotifyApi } from './feedbackContext';

export function useNotify(): NotifyApi {
  const ctx = useContext(NotifyContext);
  if (!ctx) {
    throw new Error('useNotify must be used inside NotifyProvider');
  }
  return ctx;
}
