import { expect, test, type Page } from '@playwright/test';

const SESSION_STORAGE_KEY = 'sn.session';

function makeAuth(overrides: Partial<Record<string, unknown>> = {}) {
  return {
    status: 'authenticated',
    accessToken: 'jwt-initial',
    refreshToken: 'ref-initial',
    refreshExpiresAt: '2026-12-09T18:00:00+05:30',
    idleMinutes: 30,
    user: {
      id: 7,
      username: 'asha.k',
      displayName: 'Asha K',
      workspaces: ['BUSINESS'],
      branchIds: [3],
    },
    workspace: 'BUSINESS',
    actions: ['home.view', 'account.view', 'account.logout'],
    ...overrides,
  };
}

function makeSessionView(overrides: Partial<Record<string, unknown>> = {}) {
  return {
    accessToken: 'jwt-refreshed',
    expiresAt: '2026-12-09T18:15:00+05:30',
    refreshToken: 'ref-rotated',
    refreshExpiresAt: '2026-12-09T18:30:00+05:30',
    idleMinutes: 30,
    user: {
      id: 7,
      username: 'asha.k',
      displayName: 'Asha K',
      workspaces: ['BUSINESS'],
      branchIds: [3],
    },
    workspace: 'BUSINESS',
    actions: ['home.view', 'account.view', 'account.logout'],
    mustResetPassword: false,
    ...overrides,
  };
}

function makeProfile() {
  return {
    id: 7,
    username: 'asha.k',
    firstName: 'Asha',
    lastName: 'K',
    displayName: 'Asha K',
    email: 'asha.k@example.test',
    phoneMasked: '••••••2345',
    employeeCode: 'EMP007',
    designation: 'Field Officer',
    workspaces: ['BUSINESS'],
    workspace: 'BUSINESS',
    roles: [{ code: 'BIZ_OFFICER', name: 'Business Officer', loanType: 'BUSINESS' }],
    branches: [{ id: 3, code: 'BLR1', name: 'Bengaluru South' }],
    lastLoginAt: '2026-12-09T17:00:00',
  };
}

async function seedSession(page: Page, overrides: Partial<Record<string, unknown>> = {}) {
  const auth = makeAuth(overrides);
  await page.addInitScript(
    ({ key, value }) => {
      if (!window.localStorage.getItem(key)) {
        window.localStorage.setItem(key, JSON.stringify(value));
      }
    },
    { key: SESSION_STORAGE_KEY, value: auth },
  );
}

test.describe('T-04 session refresh, revoke, and idle timeout', () => {
  test('P1: refreshes transparently on TOKEN_EXPIRED, updates sn.session, and sends X-Client: WEB', async ({
    page,
  }) => {
    await seedSession(page);
    let initialMeCalls = 0;
    let retriedMeCalls = 0;
    let refreshCalls = 0;
    let clientHeader = '';

    await page.route('**/api/auth/me', async (route) => {
      clientHeader = route.request().headers()['x-client'] ?? '';
      const authHeader = route.request().headers().authorization;
      if (authHeader === 'Bearer jwt-initial') {
        initialMeCalls += 1;
        await route.fulfill({
          status: 401,
          contentType: 'application/problem+json',
          json: {
            type: 'about:blank',
            title: 'Unauthorized',
            status: 401,
            detail: 'Access token expired',
            code: 'TOKEN_EXPIRED',
          },
        });
        return;
      }
      retriedMeCalls += 1;
      await route.fulfill({ json: makeProfile() });
    });

    await page.route('**/api/auth/refresh', async (route) => {
      refreshCalls += 1;
      await route.fulfill({ json: makeSessionView() });
    });

    await page.goto('/app/account');
    await expect(page.getByText('EMP007')).toBeVisible();
    expect(initialMeCalls).toBeGreaterThanOrEqual(1);
    expect(retriedMeCalls).toBe(initialMeCalls);
    expect(refreshCalls).toBe(1);
    expect(clientHeader).toBe('WEB');

    const stored = await page.evaluate(
      (k) => JSON.parse(window.localStorage.getItem(k) ?? '{}') as Record<string, unknown>,
      SESSION_STORAGE_KEY,
    );
    expect(stored.accessToken).toBe('jwt-refreshed');
    expect(stored.refreshToken).toBe('ref-rotated');
  });

  test('P2: three simultaneous tabs hitting TOKEN_EXPIRED trigger only one refresh call', async ({
    context,
  }) => {
    const auth = makeAuth();
    await context.addInitScript(
      ({ key, value }) => {
        if (!window.localStorage.getItem(key)) {
          window.localStorage.setItem(key, JSON.stringify(value));
        }
      },
      { key: SESSION_STORAGE_KEY, value: auth },
    );

    let refreshCalls = 0;
    await context.route('**/api/auth/refresh', async (route) => {
      refreshCalls += 1;
      await new Promise((r) => setTimeout(r, 80));
      await route.fulfill({ json: makeSessionView() });
    });

    await context.route('**/api/auth/me', async (route) => {
      const authHeader = route.request().headers().authorization;
      if (authHeader === 'Bearer jwt-initial') {
        await route.fulfill({
          status: 401,
          contentType: 'application/problem+json',
          json: {
            type: 'about:blank',
            title: 'Unauthorized',
            status: 401,
            detail: 'Access token expired',
            code: 'TOKEN_EXPIRED',
          },
        });
        return;
      }
      await route.fulfill({ json: makeProfile() });
    });

    const p1 = await context.newPage();
    const p2 = await context.newPage();
    const p3 = await context.newPage();

    await Promise.all([p1.goto('/app/account'), p2.goto('/app/account'), p3.goto('/app/account')]);
    await expect(p1.getByText('EMP007')).toBeVisible();
    await expect(p2.getByText('EMP007')).toBeVisible();
    await expect(p3.getByText('EMP007')).toBeVisible();
    expect(refreshCalls).toBe(1);
  });

  test('P3: refresh 401 SESSION_REVOKED clears session and redirects to /login?reason=revoked', async ({
    page,
  }) => {
    await seedSession(page);

    await page.route('**/api/auth/me', async (route) => {
      await route.fulfill({
        status: 401,
        contentType: 'application/problem+json',
        json: {
          type: 'about:blank',
          title: 'Unauthorized',
          status: 401,
          detail: 'Access token expired',
          code: 'TOKEN_EXPIRED',
        },
      });
    });

    await page.route('**/api/auth/refresh', async (route) => {
      await route.fulfill({
        status: 401,
        contentType: 'application/problem+json',
        json: {
          type: 'about:blank',
          title: 'Unauthorized',
          status: 401,
          detail: 'Session ended',
          code: 'SESSION_REVOKED',
        },
      });
    });

    await page.goto('/app/account');
    await expect(page).toHaveURL(/\/login\?reason=revoked&returnTo=%2Fapp%2Faccount$/);
    await expect(
      page.getByText('You were logged out. If this was not you, tell your administrator.'),
    ).toBeVisible();
    const raw = await page.evaluate((k) => window.localStorage.getItem(k), SESSION_STORAGE_KEY);
    expect(raw).toBeNull();
  });

  test('P4: refresh 401 SESSION_EXPIRED redirects to /login?reason=expired with banner', async ({
    page,
  }) => {
    await seedSession(page);

    await page.route('**/api/auth/me', async (route) => {
      await route.fulfill({
        status: 401,
        contentType: 'application/problem+json',
        json: {
          type: 'about:blank',
          title: 'Unauthorized',
          status: 401,
          detail: 'Access token expired',
          code: 'TOKEN_EXPIRED',
        },
      });
    });

    await page.route('**/api/auth/refresh', async (route) => {
      await route.fulfill({
        status: 401,
        contentType: 'application/problem+json',
        json: {
          type: 'about:blank',
          title: 'Unauthorized',
          status: 401,
          detail: 'Session expired',
          code: 'SESSION_EXPIRED',
        },
      });
    });

    await page.goto('/app/account');
    await expect(page).toHaveURL(/\/login\?reason=expired&returnTo=%2Fapp%2Faccount$/);
    await expect(page.getByText('Your session has ended. Please log in again.')).toBeVisible();
  });

  test('P5 & P6: idle warning dialog appears at 1 min, Stay logged in resets, and logs out at 2 min', async ({
    page,
  }) => {
    await page.clock.install({ time: new Date('2026-12-09T10:00:00+05:30') });
    await seedSession(page, { idleMinutes: 2 });

    let logoutCalls = 0;
    await page.route('**/api/auth/logout', async (route) => {
      logoutCalls += 1;
      await route.fulfill({ status: 204 });
    });

    await page.goto('/app/home');
    await expect(page.getByRole('dialog')).toHaveCount(0);

    // P5: 1 min idle with idleMinutes=2 -> countdown dialog appears
    await page.clock.fastForward(60_000);
    await expect(page.getByRole('dialog')).toBeVisible();
    await expect(page.getByText('Still there?')).toBeVisible();

    await page.getByRole('button', { name: 'Stay logged in' }).click();
    await expect(page.getByRole('dialog')).toHaveCount(0);
    expect(logoutCalls).toBe(0);

    // P6: 2 min idle -> logout called, redirected with idle banner naming 2 minutes
    await page.clock.fastForward(120_000);
    await expect(page).toHaveURL(/\/login\?reason=idle&minutes=2$/);
    await expect(page.getByText('You were logged out after 2 minutes without use.')).toBeVisible();
    expect(logoutCalls).toBe(1);
  });

  test('P7: activity in Tab A keeps Tab B logged in beyond idleMinutes via shared sn.lastActivity', async ({
    context,
  }) => {
    await context.clock.install({ time: new Date('2026-12-09T10:00:00+05:30') });
    const auth = makeAuth({ idleMinutes: 2 });
    await context.addInitScript(
      ({ key, value }) => {
        if (!window.localStorage.getItem(key)) {
          window.localStorage.setItem(key, JSON.stringify(value));
        }
      },
      { key: SESSION_STORAGE_KEY, value: auth },
    );

    const tabA = await context.newPage();
    const tabB = await context.newPage();
    await tabA.goto('/app/home');
    await tabB.goto('/app/home');

    // Over 3 minutes total, keep clicking inside Tab A every 45s -> Tab B never logs out
    for (let i = 0; i < 4; i++) {
      await context.clock.fastForward(45_000);
      await tabA.mouse.click(50, 50);
    }

    await expect(tabB).toHaveURL(/\/app\/home$/);
    await expect(tabB.getByRole('dialog')).toHaveCount(0);
  });

  test('P8: Tab A refresh propagates new accessToken to Tab B via storage event', async ({
    context,
  }) => {
    const auth = makeAuth();
    await context.addInitScript(
      ({ key, value }) => {
        if (!window.localStorage.getItem(key)) {
          window.localStorage.setItem(key, JSON.stringify(value));
        }
      },
      { key: SESSION_STORAGE_KEY, value: auth },
    );

    const seenTokensOnTabB: string[] = [];
    let refreshCount = 0;

    await context.route('**/api/auth/refresh', async (route) => {
      refreshCount += 1;
      await route.fulfill({ json: makeSessionView() });
    });

    const tabA = await context.newPage();
    const tabB = await context.newPage();

    await tabA.route('**/api/auth/me', async (route) => {
      if (route.request().headers().authorization === 'Bearer jwt-initial') {
        await route.fulfill({
          status: 401,
          contentType: 'application/problem+json',
          json: {
            type: 'about:blank',
            title: 'Unauthorized',
            status: 401,
            detail: 'Access token expired',
            code: 'TOKEN_EXPIRED',
          },
        });
        return;
      }
      await route.fulfill({ json: makeProfile() });
    });

    await tabB.route('**/api/auth/me', async (route) => {
      seenTokensOnTabB.push(route.request().headers().authorization ?? '');
      await route.fulfill({ json: makeProfile() });
    });

    await tabB.goto('/app/home');
    // Tab A refreshes and writes sn.session; Tab B receives storage event and updates Redux
    await tabA.goto('/app/account');
    await expect(tabA.getByText('EMP007')).toBeVisible();
    expect(refreshCount).toBe(1);

    await tabB.getByRole('button', { name: 'Account menu' }).click();
    await tabB.getByRole('menuitem', { name: 'My account' }).click();
    await expect(tabB.getByText('EMP007')).toBeVisible();
    expect(seenTokensOnTabB).toContain('Bearer jwt-refreshed');
  });

  test('P9: logout posts to server and clears session', async ({ page }) => {
    await seedSession(page);
    let logoutCalled = false;
    await page.route('**/api/auth/logout', async (route) => {
      logoutCalled = true;
      await route.fulfill({ status: 204 });
    });

    await page.goto('/app/home');
    await page.getByLabel('Account menu').click();
    await page.getByRole('menuitem', { name: 'Log out' }).click();

    await expect(page).toHaveURL(/\/login$/);
    expect(logoutCalled).toBe(true);
    expect(await page.evaluate((k) => window.localStorage.getItem(k), SESSION_STORAGE_KEY)).toBeNull();
  });

  test('P10: direct /login?reason=idle renders banner without dialog', async ({ page }) => {
    await page.goto('/login?reason=idle');
    await expect(page.getByText('You were logged out after 30 minutes without use.')).toBeVisible();
    await expect(page.getByRole('dialog')).toHaveCount(0);
  });
});
