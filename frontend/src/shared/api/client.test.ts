import axios, { AxiosHeaders, type InternalAxiosRequestConfig } from 'axios';
import { describe, expect, it, vi } from 'vitest';
import { createAppStore } from '../../app/store';
import { SESSION_STORAGE_KEY } from '../../features/core/auth/authSlice';
import { attachApiInterceptors, toApiError } from './client';
import { runSingleFlightRefresh } from './refresh';
import type { ApiError, Session } from './types';

function makeAuthState(refreshToken: string | null = 'ref-1') {
  return {
    status: 'authenticated' as const,
    accessToken: 'jwt-123',
    refreshToken,
    refreshExpiresAt: '2026-12-05T10:30:00+05:30',
    idleMinutes: 30,
    user: {
      id: 7,
      username: 'asha',
      displayName: 'Asha',
      workspaces: ['BUSINESS' as const],
      branchIds: [3],
    },
    workspace: 'BUSINESS' as const,
    actions: ['home.view'],
  };
}

describe('apiClient interceptors and error mapping', () => {
  it('adds Bearer token, X-Request-Id, and Accept-Language on outgoing requests', async () => {
    const testStore = createAppStore(makeAuthState());
    let capturedHeaders: Record<string, unknown> = {};

    const instance = attachApiInterceptors(
      axios.create({
        baseURL: 'http://localhost:8080/api',
        adapter: async (config: InternalAxiosRequestConfig) => {
          capturedHeaders = config.headers.toJSON();
          return {
            data: { ok: true },
            status: 200,
            statusText: 'OK',
            headers: {},
            config,
          };
        },
      }),
      () => ({
        getStore: () => testStore,
        onUnauthorized: vi.fn(),
        getCurrentPath: () => '/app/home',
      }),
    );

    await instance.get('/test/ping');
    expect(capturedHeaders.Authorization).toBe('Bearer jwt-123');
    expect(capturedHeaders['X-Client']).toBe('WEB');
    expect(typeof capturedHeaders['X-Request-Id']).toBe('string');
    expect(capturedHeaders['Accept-Language']).toBe('en');
  });

  it('maps problem details, non-JSON responses, and network failures', () => {
    const problemErr = toApiError({
      message: 'Request failed with status code 400',
      response: {
        status: 400,
        data: {
          title: 'Bad Request',
          status: 400,
          detail: 'Validation failed',
          code: 'VALIDATION_FAILED',
          requestId: 'req-1',
          errors: [{ field: 'amount', code: 'NOT_NULL', message: 'must not be null' }],
        },
      },
    });
    expect(problemErr).toEqual({
      status: 400,
      code: 'VALIDATION_FAILED',
      title: 'Bad Request',
      detail: 'Validation failed',
      requestId: 'req-1',
      errors: [{ field: 'amount', code: 'NOT_NULL', message: 'must not be null' }],
    });

    const nonJsonErr = toApiError({
      message: 'Bad Gateway',
      response: { status: 502, data: '<html>502</html>' },
    });
    expect(nonJsonErr.status).toBe(502);
    expect(nonJsonErr.code).toBe('INTERNAL_ERROR');

    const networkErr = toApiError({ message: 'Network Error' });
    expect(networkErr.status).toBe(0);
    expect(networkErr.code).toBe('NETWORK');
  });

  it('keeps non-standard problem fields in properties (T-37 currentExpected, held, limit)', () => {
    const conflict = toApiError({
      message: 'Request failed with status code 409',
      response: {
        status: 409,
        data: {
          type: 'about:blank',
          title: 'Conflict',
          status: 409,
          detail: 'Agent holds 4500.00; limit 5000.00; this receipt 800.00',
          code: 'CASH_LIMIT_EXCEEDED',
          instance: '/api/loans/1/receipts',
          requestId: 'req-2',
          held: 4500.0,
          limit: 5000.0,
          amount: 800.0,
        },
      },
    });
    expect(conflict.code).toBe('CASH_LIMIT_EXCEEDED');
    expect(conflict.properties).toEqual({ held: 4500.0, limit: 5000.0, amount: 800.0 });

    const plain = toApiError({
      message: 'Request failed with status code 404',
      response: { status: 404, data: { title: 'Not Found', status: 404, code: 'NOT_FOUND' } },
    });
    expect(plain.properties).toBeUndefined();
  });

  it('clears session and redirects on 401 outside auth endpoints, and shows snackbar on 403', async () => {
    const testStore = createAppStore(makeAuthState());
    const onUnauthorized = vi.fn();

    const createInstance = (status: number, code: string) =>
      attachApiInterceptors(
        axios.create({
          baseURL: 'http://localhost:8080/api',
          adapter: async (config: InternalAxiosRequestConfig) => {
            throw new axios.AxiosError(
              'Error',
              'ERR_BAD_REQUEST',
              config,
              undefined,
              {
                status,
                statusText: 'Error',
                headers: new AxiosHeaders(),
                config,
                data: { status, code, title: code, detail: code },
              },
            );
          },
        }),
        () => ({
          getStore: () => testStore,
          onUnauthorized,
          getCurrentPath: () => '/app/home',
        }),
      );

    await expect(createInstance(403, 'FORBIDDEN').get('/test/ping')).rejects.toMatchObject({
      status: 403,
      code: 'FORBIDDEN',
    } satisfies Partial<ApiError>);
    expect(testStore.getState().auth.status).toBe('authenticated');
    expect(testStore.getState().notifications.current?.severity).toBe('error');
    expect(onUnauthorized).not.toHaveBeenCalled();

    await expect(createInstance(401, 'UNAUTHENTICATED').post('/auth/login')).rejects.toMatchObject({
      status: 401,
    });
    expect(onUnauthorized).not.toHaveBeenCalled();

    await expect(createInstance(401, 'UNAUTHENTICATED').get('/test/ping')).rejects.toMatchObject({
      status: 401,
      code: 'UNAUTHENTICATED',
    });
    expect(testStore.getState().auth.status).toBe('anonymous');
    expect(onUnauthorized).toHaveBeenCalledWith('/app/home');
  });

  it('runs a single refresh on concurrent TOKEN_EXPIRED 401s and retries all requests once', async () => {
    const testStore = createAppStore(makeAuthState('ref-old'));
    const onUnauthorized = vi.fn();
    let refreshCount = 0;

    const refreshSession = vi.fn(async (): Promise<Session> => {
      refreshCount += 1;
      await new Promise((resolve) => setTimeout(resolve, 15));
      return {
        ...makeAuthState('ref-new'),
        accessToken: 'jwt-new',
        user: makeAuthState().user,
      };
    });

    const instance = attachApiInterceptors(
      axios.create({
        baseURL: 'http://localhost:8080/api',
        adapter: async (config: InternalAxiosRequestConfig) => {
          const authHeader = String(config.headers.Authorization ?? '');
          if (authHeader === 'Bearer jwt-123') {
            throw new axios.AxiosError(
              'Expired',
              'ERR_BAD_REQUEST',
              config,
              undefined,
              {
                status: 401,
                statusText: 'Unauthorized',
                headers: new AxiosHeaders(),
                config,
                data: { status: 401, code: 'TOKEN_EXPIRED', title: 'Unauthorized', detail: 'Expired' },
              },
            );
          }
          return {
            data: { ok: config.url, token: authHeader },
            status: 200,
            statusText: 'OK',
            headers: {},
            config,
          };
        },
      }),
      () => ({
        getStore: () => testStore,
        onUnauthorized,
        getCurrentPath: () => '/app/home',
        refreshSession,
      }),
    );

    const results = await Promise.all([
      instance.get('/one'),
      instance.get('/two'),
      instance.get('/three'),
    ]);

    expect(refreshCount).toBe(1);
    expect(results.map((r) => r.data.token)).toEqual([
      'Bearer jwt-new',
      'Bearer jwt-new',
      'Bearer jwt-new',
    ]);
    expect(testStore.getState().auth.refreshToken).toBe('ref-new');
    expect(onUnauthorized).not.toHaveBeenCalled();
  });

  it('redirects with revoked reason when refresh returns SESSION_REVOKED and handles REFRESH_RACE via storage', async () => {
    const testStore = createAppStore(makeAuthState('ref-race'));
    const fakeStorageData: Record<string, string> = {
      [SESSION_STORAGE_KEY]: JSON.stringify(makeAuthState('ref-winner')),
    };
    fakeStorageData[SESSION_STORAGE_KEY] = JSON.stringify({
      ...makeAuthState('ref-winner'),
      accessToken: 'jwt-winner',
    });

    const newToken = await runSingleFlightRefresh(
      testStore,
      'ref-race',
      async () => {
        throw {
          status: 409,
          code: 'REFRESH_RACE',
          title: 'Conflict',
          detail: 'Race',
        } satisfies ApiError;
      },
      { getItem: (k: string) => fakeStorageData[k] ?? null },
    );
    expect(newToken).toBe('jwt-winner');

    const failStore = createAppStore(makeAuthState('ref-bad'));
    const onUnauthorized = vi.fn();
    const failInstance = attachApiInterceptors(
      axios.create({
        baseURL: 'http://localhost:8080/api',
        adapter: async (config: InternalAxiosRequestConfig) => {
          throw new axios.AxiosError(
            'Expired',
            'ERR_BAD_REQUEST',
            config,
            undefined,
            {
              status: 401,
              statusText: 'Unauthorized',
              headers: new AxiosHeaders(),
              config,
              data: { status: 401, code: 'TOKEN_EXPIRED', title: 'Unauthorized', detail: 'Expired' },
            },
          );
        },
      }),
      () => ({
        getStore: () => failStore,
        onUnauthorized,
        getCurrentPath: () => '/app/account',
        refreshSession: async () => {
          throw {
            status: 401,
            code: 'SESSION_REVOKED',
            title: 'Unauthorized',
            detail: 'Revoked',
          } satisfies ApiError;
        },
      }),
    );

    await expect(failInstance.get('/test/ping')).rejects.toMatchObject({ code: 'SESSION_REVOKED' });
    expect(failStore.getState().auth.status).toBe('anonymous');
    expect(onUnauthorized).toHaveBeenCalledWith('/app/account', 'revoked');
  });

  it('decodes Blob problem bodies on 403 and skips global popup when suppressForbiddenNotification is set', async () => {
    const testStore = createAppStore(makeAuthState('ref-1'));
    const blobProblem = new Blob(
      [
        JSON.stringify({
          status: 403,
          code: 'FILE_LINK_EXPIRED',
          title: 'Forbidden',
          detail: 'File link has expired',
        }),
      ],
      { type: 'application/problem+json' },
    );

    const instance = attachApiInterceptors(
      axios.create({
        baseURL: 'http://localhost:8080/api',
        adapter: async (config: InternalAxiosRequestConfig) => {
          throw new axios.AxiosError(
            'Forbidden',
            'ERR_BAD_REQUEST',
            config,
            undefined,
            {
              status: 403,
              statusText: 'Forbidden',
              headers: new AxiosHeaders(),
              config,
              data: blobProblem,
            },
          );
        },
      }),
      () => ({
        getStore: () => testStore,
        onUnauthorized: vi.fn(),
        getCurrentPath: () => '/app/home',
      }),
    );

    await expect(
      instance.get('/files/view', {
        responseType: 'blob',
        suppressForbiddenNotification: true,
      }),
    ).rejects.toMatchObject({
      status: 403,
      code: 'FILE_LINK_EXPIRED',
    });
    expect(testStore.getState().notifications.current).toBeNull();
  });
});
