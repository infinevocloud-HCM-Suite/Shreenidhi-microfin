import type { AxiosAdapter, InternalAxiosRequestConfig } from 'axios';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { createAppStore } from '../../app/store';
import { loggedOut, sessionStarted, workspacePicked } from '../../features/core/auth/authSlice';
import { apiClient } from '../api/client';
import type { Session } from '../api/types';
import { shouldHideBranchField } from './fields/branchVisibility';
import type { BranchOption } from './types';
import { myBranchesApi } from './useMyBranches';

const SAMPLE_BRANCHES: BranchOption[] = [
  { id: 1, code: 'B1', name: 'Bengaluru South', regionId: 1, branchType: 'BUSINESS' },
];

function makeAuthState() {
  return {
    status: 'authenticated' as const,
    accessToken: 'jwt-123',
    refreshToken: null,
    refreshExpiresAt: null,
    idleMinutes: 30,
    user: {
      id: 7,
      username: 'asha',
      displayName: 'Asha',
      workspaces: ['BUSINESS' as const, 'GROUP' as const],
      branchIds: [1],
    },
    workspace: 'BUSINESS' as const,
    actions: ['account.branches', 'user.view'],
  };
}

describe('shared/filters/useMyBranches RTK Query & BranchField hide rule', () => {
  const originalAdapter = apiClient.defaults.adapter;

  afterEach(() => {
    apiClient.defaults.adapter = originalAdapter;
  });

  it('caches /api/me/branches responses per permission, exposes errors, and resets on auth change', async () => {
    const fetchSpy = vi.fn(async (config: InternalAxiosRequestConfig) => {
      if (config.params?.permission === 'fail.view') {
        throw {
          response: {
            status: 500,
            data: {
              status: 500,
              code: 'INTERNAL_ERROR',
              title: 'Internal Error',
              detail: 'DB down',
              requestId: 'req-12345678',
            },
          },
          config,
          message: 'Request failed with status code 500',
        };
      }
      return {
        data: { scope: 'ALL', branches: SAMPLE_BRANCHES },
        status: 200,
        statusText: 'OK',
        headers: {},
        config,
      };
    });
    apiClient.defaults.adapter = fetchSpy as unknown as AxiosAdapter;

    const testStore = createAppStore(makeAuthState());

    const first = await testStore.dispatch(myBranchesApi.endpoints.getMyBranches.initiate('user.view'));
    expect(first.data).toEqual({ scope: 'ALL', branches: SAMPLE_BRANCHES });
    expect(fetchSpy).toHaveBeenCalledTimes(1);

    const cached = await testStore.dispatch(myBranchesApi.endpoints.getMyBranches.initiate('user.view'));
    expect(cached.data).toEqual({ scope: 'ALL', branches: SAMPLE_BRANCHES });
    expect(fetchSpy).toHaveBeenCalledTimes(1);

    await testStore.dispatch(myBranchesApi.endpoints.getMyBranches.initiate('collection.view'));
    expect(fetchSpy).toHaveBeenCalledTimes(2);

    const failed = await testStore.dispatch(myBranchesApi.endpoints.getMyBranches.initiate('fail.view'));
    expect(failed.isError).toBe(true);
    expect(failed.error).toMatchObject({ status: 500, code: 'INTERNAL_ERROR' });

    testStore.dispatch(workspacePicked('GROUP', ['account.branches', 'user.view']));
    await testStore.dispatch(myBranchesApi.endpoints.getMyBranches.initiate('user.view'));
    expect(fetchSpy).toHaveBeenCalledTimes(4);

    testStore.dispatch(loggedOut());
    await testStore.dispatch(myBranchesApi.endpoints.getMyBranches.initiate('user.view'));
    expect(fetchSpy).toHaveBeenCalledTimes(5);
  });

  it('keeps the cache on a silent token refresh and resets it when the branches change', async () => {
    const fetchSpy = vi.fn(async (config: InternalAxiosRequestConfig) => ({
      data: { scope: 'ALL', branches: SAMPLE_BRANCHES },
      status: 200,
      statusText: 'OK',
      headers: {},
      config,
    }));
    apiClient.defaults.adapter = fetchSpy as unknown as AxiosAdapter;
    const auth = makeAuthState();
    const testStore = createAppStore(auth);

    await testStore.dispatch(myBranchesApi.endpoints.getMyBranches.initiate('user.view'));
    expect(fetchSpy).toHaveBeenCalledTimes(1);

    // Silent refresh: new token, same user, workspace, branches and actions → cache kept.
    testStore.dispatch(sessionStarted({ ...auth, accessToken: 'jwt-456' } as Session));
    await testStore.dispatch(myBranchesApi.endpoints.getMyBranches.initiate('user.view'));
    expect(fetchSpy).toHaveBeenCalledTimes(1);

    // Same user, branch list changed by an admin → cache reset.
    testStore.dispatch(
      sessionStarted({ ...auth, accessToken: 'jwt-789', user: { ...auth.user, branchIds: [1, 2] } } as Session),
    );
    await testStore.dispatch(myBranchesApi.endpoints.getMyBranches.initiate('user.view'));
    expect(fetchSpy).toHaveBeenCalledTimes(2);
  });

  it('shouldHideBranchField hides for one branch without ALL scope, and for an empty list', () => {
    expect(shouldHideBranchField(SAMPLE_BRANCHES, 'BRANCH')).toBe(true);
    expect(shouldHideBranchField(SAMPLE_BRANCHES, 'OWN')).toBe(true);
    expect(shouldHideBranchField(SAMPLE_BRANCHES, null)).toBe(true);
    expect(shouldHideBranchField(SAMPLE_BRANCHES, 'ALL')).toBe(false);
    // Spec §10: the user's only branch was deactivated → [] → no branch field.
    expect(shouldHideBranchField([], 'BRANCH')).toBe(true);
    expect(shouldHideBranchField([], 'ALL')).toBe(true);
    expect(
      shouldHideBranchField(
        [
          ...SAMPLE_BRANCHES,
          { id: 2, code: 'B2', name: 'Mysuru Main', regionId: 1, branchType: 'BUSINESS' },
        ],
        'BRANCH',
      ),
    ).toBe(false);
  });
});
