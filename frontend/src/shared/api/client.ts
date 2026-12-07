import axios, { AxiosError, type AxiosInstance } from 'axios';
import i18n from '../i18n';
import { store, type AppStore } from '../../app/store';
import { loggedOut } from '../../features/core/auth/authSlice';
import { showNotification } from '../notifications/notificationsSlice';
import { resolveErrorMessage } from './errorMessage';
import type { ApiError, ApiFieldError } from './types';

const DEFAULT_DEV_API_BASE_URL = 'http://localhost:8080/api';

function resolveBaseUrl(): string {
  const envUrl = import.meta.env.VITE_API_BASE_URL;
  return envUrl && envUrl.trim() ? envUrl.trim() : DEFAULT_DEV_API_BASE_URL;
}

function generateRequestId(): string {
  if (typeof crypto !== 'undefined' && typeof crypto.randomUUID === 'function') {
    return crypto.randomUUID();
  }
  return `${Date.now().toString(36)}-${Math.random().toString(36).slice(2, 10)}`;
}

function defaultCodeForStatus(status: number): string {
  if (status === 400) return 'VALIDATION_FAILED';
  if (status === 401) return 'UNAUTHENTICATED';
  if (status === 403) return 'FORBIDDEN';
  if (status === 404) return 'NOT_FOUND';
  if (status === 409) return 'CONFLICT';
  if (status >= 500) return 'INTERNAL_ERROR';
  return 'UNKNOWN';
}

function isAuthEndpoint(url: string | undefined): boolean {
  if (!url) return false;
  return (
    url.includes('/auth/login') ||
    url.includes('/auth/workspace') ||
    url.includes('/auth/logout')
  );
}

export function isApiError(value: unknown): value is ApiError {
  if (!value || typeof value !== 'object') return false;
  const v = value as Record<string, unknown>;
  return (
    typeof v.status === 'number' &&
    typeof v.code === 'string' &&
    typeof v.title === 'string' &&
    typeof v.detail === 'string'
  );
}

export function toApiError(error: unknown): ApiError {
  if (isApiError(error)) return error;

  const axiosError = error as AxiosError<Record<string, unknown>>;
  if (!axiosError?.response) {
    return {
      status: 0,
      code: 'NETWORK',
      title: 'Network error',
      detail: 'Unable to reach the server.',
    };
  }

  const { status, data } = axiosError.response;
  const body = data && typeof data === 'object' ? data : null;
  const code =
    body && typeof body.code === 'string' && body.code.trim()
      ? body.code.trim()
      : defaultCodeForStatus(status);
  const title =
    body && typeof body.title === 'string' && body.title.trim()
      ? body.title
      : axiosError.message || 'Request failed';
  const detail =
    body && typeof body.detail === 'string' && body.detail.trim()
      ? body.detail
      : title;
  const requestId =
    body && typeof body.requestId === 'string' ? body.requestId : undefined;

  let errors: ApiFieldError[] | undefined;
  if (body && Array.isArray(body.errors)) {
    errors = body.errors
      .filter((item): item is Record<string, unknown> => Boolean(item && typeof item === 'object'))
      .map((item) => ({
        field: typeof item.field === 'string' ? item.field : '',
        code: typeof item.code === 'string' ? item.code : 'INVALID',
        message: typeof item.message === 'string' ? item.message : '',
      }));
  }

  return { status, code, title, detail, errors, requestId };
}

export interface ApiClientHooks {
  getStore: () => AppStore;
  onUnauthorized: (returnTo: string) => void;
  getCurrentPath: () => string;
}

const defaultHooks: ApiClientHooks = {
  getStore: () => store,
  onUnauthorized: (returnTo: string) => {
    if (typeof window !== 'undefined') {
      const target = `/login?returnTo=${encodeURIComponent(returnTo)}`;
      window.location.assign(target);
    }
  },
  getCurrentPath: () =>
    typeof window !== 'undefined'
      ? `${window.location.pathname}${window.location.search}`
      : '/',
};

let clientHooks: ApiClientHooks = { ...defaultHooks };

export function setApiClientHooks(overrides: Partial<ApiClientHooks>): void {
  clientHooks = { ...clientHooks, ...overrides };
}

export function attachApiInterceptors(
  instance: AxiosInstance,
  hooksResolver: () => ApiClientHooks = () => clientHooks,
): AxiosInstance {
  instance.interceptors.request.use((config) => {
    const { auth } = hooksResolver().getStore().getState();
    config.headers = config.headers ?? {};

    if (auth.status === 'authenticated' && auth.accessToken) {
      config.headers.Authorization = `Bearer ${auth.accessToken}`;
    }
    if (!config.headers['X-Request-Id']) {
      config.headers['X-Request-Id'] = generateRequestId();
    }
    config.headers['Accept-Language'] = i18n.language || 'en';
    return config;
  });

  instance.interceptors.response.use(
    (response) => response,
    (rawError) => {
      const apiError = toApiError(rawError);
      const hooks = hooksResolver();
      const requestUrl = (rawError as AxiosError | undefined)?.config?.url;
      const currentPath = hooks.getCurrentPath();

      if (apiError.status === 401 && !isAuthEndpoint(requestUrl)) {
        hooks.getStore().dispatch(loggedOut({ preserveReturnTo: true }));
        if (!currentPath.startsWith('/login')) {
          hooks.onUnauthorized(currentPath);
        }
      } else if (apiError.status === 403 && !isAuthEndpoint(requestUrl)) {
        hooks.getStore().dispatch(
          showNotification({
            severity: 'error',
            message: resolveErrorMessage(apiError, i18n.t.bind(i18n)),
          }),
        );
      }

      return Promise.reject(apiError);
    },
  );

  return instance;
}

export const apiClient = attachApiInterceptors(
  axios.create({
    baseURL: resolveBaseUrl(),
    headers: {
      'Content-Type': 'application/json',
    },
  }),
);
