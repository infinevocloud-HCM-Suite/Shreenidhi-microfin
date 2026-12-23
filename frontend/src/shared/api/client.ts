import axios, { AxiosError, type AxiosInstance, type InternalAxiosRequestConfig } from 'axios';

declare module 'axios' {
  export interface AxiosRequestConfig {
    suppressForbiddenNotification?: boolean;
  }
}
import i18n from '../i18n';
import { store, type AppStore } from '../../app/store';
import { loggedOut } from '../../features/core/auth/authSlice';
import { showNotification } from '../notifications/notificationsSlice';
import { formatApiErrorNotification } from '../feedback/feedbackContext';
import { runSingleFlightRefresh, type RefreshFn } from './refresh';
import type { ApiError, ApiFieldError, Session } from './types';

const DEFAULT_DEV_API_BASE_URL = 'http://localhost:8080/api';

export function resolveApiBaseUrl(): string {
  const envUrl = import.meta.env.VITE_API_BASE_URL;
  return envUrl && envUrl.trim() ? envUrl.trim() : DEFAULT_DEV_API_BASE_URL;
}

export function resolveClientKind(): 'WEB' | 'APP' {
  return import.meta.env.VITE_CLIENT_KIND === 'APP' ? 'APP' : 'WEB';
}

/** App build's versionCode (T-30 rule 24); the app build fails without it (vite.config.ts). */
export function resolveAppVersionCode(): string | undefined {
  const code = import.meta.env.VITE_APP_VERSION_CODE;
  return resolveClientKind() === 'APP' && code && String(code).trim() ? String(code).trim() : undefined;
}

export const UPDATE_REQUIRED_STORAGE_KEY = 'sn.updateRequired';

/** Stores the 426 body for /update-required and clears the session (T-30 rule 24). */
export function rememberUpdateRequired(apiError: ApiError): void {
  if (typeof sessionStorage === 'undefined') return;
  const props = apiError.properties ?? {};
  sessionStorage.setItem(
    UPDATE_REQUIRED_STORAGE_KEY,
    JSON.stringify({
      minVersionCode: props.minVersionCode ?? null,
      downloadUrl: typeof props.downloadUrl === 'string' ? props.downloadUrl : '',
    }),
  );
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
    url.includes('/auth/password') ||
    url.includes('/auth/logout') ||
    url.includes('/auth/refresh')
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

function toApiErrorFromBody(
  status: number,
  body: Record<string, unknown> | null,
  fallbackMessage: string,
): ApiError {
  const code =
    body && typeof body.code === 'string' && body.code.trim()
      ? body.code.trim()
      : defaultCodeForStatus(status);
  const title =
    body && typeof body.title === 'string' && body.title.trim()
      ? body.title
      : fallbackMessage || 'Request failed';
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

  const STANDARD_PROBLEM_KEYS = new Set([
    'status',
    'type',
    'title',
    'detail',
    'code',
    'instance',
    'errors',
    'requestId',
  ]);
  let properties: Record<string, unknown> | undefined;
  if (body) {
    for (const [k, v] of Object.entries(body)) {
      if (!STANDARD_PROBLEM_KEYS.has(k) && v !== undefined) {
        if (!properties) properties = {};
        properties[k] = v;
      }
    }
  }

  return { status, code, title, detail, errors, requestId, properties };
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
  return toApiErrorFromBody(status, body, axiosError.message);
}

export async function toApiErrorAsync(error: unknown): Promise<ApiError> {
  if (isApiError(error)) return error;

  const axiosError = error as AxiosError<unknown>;
  if (!axiosError?.response) {
    return toApiError(error);
  }

  const { status, data } = axiosError.response;
  if (data && typeof (data as Blob).text === 'function') {
    try {
      const text = await (data as Blob).text();
      const parsed: unknown = text.trim() ? JSON.parse(text) : null;
      const body =
        parsed && typeof parsed === 'object' ? (parsed as Record<string, unknown>) : null;
      return toApiErrorFromBody(status, body, axiosError.message);
    } catch {
      return toApiErrorFromBody(status, null, axiosError.message);
    }
  }

  return toApiError(error);
}

export type LogoutReason = 'idle' | 'expired' | 'revoked';

export interface ApiClientHooks {
  getStore: () => AppStore;
  onUnauthorized: (returnTo: string, reason?: LogoutReason) => void;
  getCurrentPath: () => string;
  refreshSession?: RefreshFn;
}

const rawAuthClient = axios.create({
  baseURL: resolveApiBaseUrl(),
  headers: {
    'Content-Type': 'application/json',
  },
});

export async function callRefreshEndpoint(refreshToken: string): Promise<Session> {
  try {
    const response = await rawAuthClient.post<Session>(
      '/auth/refresh',
      { refreshToken },
      {
        headers: {
          'X-Client': resolveClientKind(),
          'X-Request-Id': generateRequestId(),
          'Accept-Language': i18n.language || 'en',
        },
      },
    );
    return response.data;
  } catch (err) {
    throw toApiError(err);
  }
}

const defaultHooks: ApiClientHooks = {
  getStore: () => store,
  onUnauthorized: (returnTo: string, reason?: LogoutReason) => {
    if (typeof window !== 'undefined') {
      const qs = new URLSearchParams();
      if (reason) qs.set('reason', reason);
      qs.set('returnTo', returnTo);
      window.location.assign(`/login?${qs.toString()}`);
    }
  },
  getCurrentPath: () =>
    typeof window !== 'undefined'
      ? `${window.location.pathname}${window.location.search}`
      : '/',
  refreshSession: callRefreshEndpoint,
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
      (config as InternalAxiosRequestConfig & { _sentRefreshToken?: string | null })._sentRefreshToken =
        auth.refreshToken ?? null;
    }
    if (!config.headers['X-Request-Id']) {
      config.headers['X-Request-Id'] = generateRequestId();
    }
    config.headers['X-Client'] = resolveClientKind();
    const appVersion = resolveAppVersionCode();
    if (appVersion) {
      config.headers['X-App-Version'] = appVersion;
    }
    config.headers['Accept-Language'] = i18n.language || 'en';
    return config;
  });

  instance.interceptors.response.use(
    (response) => response,
    async (rawError) => {
      const apiError = await toApiErrorAsync(rawError);
      const hooks = hooksResolver();
      const axiosError = rawError as AxiosError | undefined;
      const originalConfig = axiosError?.config as
        | (InternalAxiosRequestConfig & { _retried?: boolean; _sentRefreshToken?: string | null })
        | undefined;
      const requestUrl = originalConfig?.url;
      const currentPath = hooks.getCurrentPath();

      // T-30 rule 24: any 426 APP_UPDATE_REQUIRED clears the session and routes to /update-required.
      if (apiError.status === 426 && apiError.code === 'APP_UPDATE_REQUIRED') {
        rememberUpdateRequired(apiError);
        hooks.getStore().dispatch(loggedOut({}));
        if (typeof window !== 'undefined' && !currentPath.startsWith('/update-required')) {
          window.location.assign('/update-required');
        }
        return Promise.reject(apiError);
      }

      if (apiError.status === 401 && !isAuthEndpoint(requestUrl)) {
        const appStore = hooks.getStore();
        const heldRefresh = originalConfig?._sentRefreshToken ?? appStore.getState().auth.refreshToken;
        if (
          apiError.code === 'TOKEN_EXPIRED' &&
          originalConfig &&
          !originalConfig._retried &&
          heldRefresh
        ) {
          try {
            const newAccess = await runSingleFlightRefresh(
              appStore,
              heldRefresh,
              hooks.refreshSession ?? callRefreshEndpoint,
            );
            originalConfig._retried = true;
            originalConfig.headers = originalConfig.headers ?? {};
            originalConfig.headers.Authorization = `Bearer ${newAccess}`;
            return instance(originalConfig);
          } catch (refreshErr) {
            const refreshApiErr = toApiError(refreshErr);
            const reason: LogoutReason =
              refreshApiErr.code === 'SESSION_REVOKED' ? 'revoked' : 'expired';
            appStore.dispatch(loggedOut({ preserveReturnTo: true, reason }));
            if (!currentPath.startsWith('/login')) {
              hooks.onUnauthorized(currentPath, reason);
            }
            return Promise.reject(refreshApiErr);
          }
        }

        const reason: LogoutReason | undefined =
          apiError.code === 'SESSION_REVOKED'
            ? 'revoked'
            : apiError.code === 'SESSION_EXPIRED'
              ? 'expired'
              : undefined;
        appStore.dispatch(loggedOut({ preserveReturnTo: true, reason }));
        if (!currentPath.startsWith('/login')) {
          if (reason) {
            hooks.onUnauthorized(currentPath, reason);
          } else {
            hooks.onUnauthorized(currentPath);
          }
        }
      } else if (
        apiError.status === 403 &&
        !isAuthEndpoint(requestUrl) &&
        !originalConfig?.suppressForbiddenNotification
      ) {
        hooks.getStore().dispatch(
          showNotification({
            severity: 'error',
            message: formatApiErrorNotification(apiError, i18n.t.bind(i18n)),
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
    baseURL: resolveApiBaseUrl(),
    headers: {
      'Content-Type': 'application/json',
    },
  }),
);
