import { createContext } from 'react';
import type { TFunction } from 'i18next';
import { resolveErrorMessage } from '../api/errorMessage';
import type { ApiError } from '../api/types';

export function appendRequestRef(message: string, requestId?: string): string {
  const trimmed = requestId?.trim();
  if (!trimmed) return message;
  const shortRef = trimmed.slice(-8);
  return `${message} Ref: ${shortRef}`;
}

export function formatApiErrorNotification(
  apiError: ApiError,
  tFn: TFunction,
): string {
  const base = resolveErrorMessage(apiError, tFn);
  return appendRequestRef(base, apiError.requestId);
}

export interface NotifyOptions {
  requestId?: string;
}

export interface NotifyApi {
  success: (messageOrKey: string, opts?: NotifyOptions) => void;
  info: (messageOrKey: string, opts?: NotifyOptions) => void;
  warning: (messageOrKey: string, opts?: NotifyOptions) => void;
  error: (messageOrKey: string, opts?: NotifyOptions) => void;
  apiError: (error: unknown) => void;
}

export interface ConfirmReasonOptions {
  label: string;
  required?: boolean;
  maxLength?: number;
}

export interface ConfirmOptions {
  title: string;
  message: string;
  confirmLabel?: string;
  cancelLabel?: string;
  destructive?: boolean;
  reason?: ConfirmReasonOptions;
}

export interface ConfirmResult {
  confirmed: boolean;
  reason?: string;
}

export type ConfirmFn = (options: ConfirmOptions) => Promise<ConfirmResult>;

export const NotifyContext = createContext<NotifyApi | null>(null);
export const ConfirmContext = createContext<ConfirmFn | null>(null);
