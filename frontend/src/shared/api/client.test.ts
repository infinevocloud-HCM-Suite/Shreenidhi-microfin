import axios, { AxiosHeaders, type InternalAxiosRequestConfig } from 'axios';
import { describe, expect, it, vi } from 'vitest';
import { createAppStore } from '../../app/store';
import { attachApiInterceptors, toApiError } from './client';
import type { ApiError } from './types';

function makeAuthState() {
  return {
    status: 'authenticated' as const,
    accessToken: 'jwt-123',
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
});
