import { expect, test, type Page } from '@playwright/test';

const SESSION_STORAGE_KEY = 'sn.session';

function makeStoredAuth(overrides: {
  workspaces?: Array<'BUSINESS' | 'GROUP'>;
  workspace?: 'BUSINESS' | 'GROUP' | null;
  actions?: string[];
} = {}) {
  return {
    status: 'authenticated',
    accessToken: 'test-token',
    user: {
      id: 7,
      username: 'asha.k',
      displayName: 'Asha K',
      workspaces: overrides.workspaces ?? ['BUSINESS'],
      branchIds: [3],
    },
    workspace: overrides.workspace === undefined ? 'BUSINESS' : overrides.workspace,
    actions: overrides.actions ?? ['home.view'],
  };
}

async function seedSession(
  page: Page,
  overrides: Parameters<typeof makeStoredAuth>[0] = {},
) {
  const auth = makeStoredAuth(overrides);
  await page.route('**/api/me/menu', async (route) => {
    const actions = auth.actions ?? [];
    const items = actions.includes('home.view')
      ? [
          {
            key: 'home',
            kind: 'ITEM',
            labelKey: 'menu.home',
            label: 'Home',
            path: '/app/home',
            icon: 'home',
            children: [],
          },
        ]
      : [];
    const phoneBar = actions.includes('home.view')
      ? [{ key: 'home', labelKey: 'menu.home', label: 'Home', path: '/app/home', icon: 'home' }]
      : [];
    await route.fulfill({
      json: {
        workspace: auth.workspace ?? 'BUSINESS',
        items,
        phoneBar,
        landingPath: items.length > 0 ? '/app/home' : null,
      },
    });
  });
  await page.addInitScript(
    ({ key, value }) => {
      window.localStorage.setItem(key, JSON.stringify(value));
    },
    { key: SESSION_STORAGE_KEY, value: auth },
  );
}

test.describe('T-00 shared frontend shell', () => {
  test('P1: anonymous user opening /app/home redirects to /login?returnTo=/app/home', async ({
    page,
  }) => {
    await page.goto('/app/home');
    await expect(page).toHaveURL(/\/login\?returnTo=%2Fapp%2Fhome$/);
    await expect(page.getByRole('heading', { name: 'Sign in' })).toBeVisible();
  });

  test('P2: login with mocked 401 BAD_CREDENTIALS shows i18n error banner and stays on /login', async ({
    page,
  }) => {
    await page.route('**/api/auth/login', async (route) => {
      await route.fulfill({
        status: 401,
        contentType: 'application/problem+json',
        body: JSON.stringify({
          type: 'about:blank',
          title: 'Unauthorized',
          status: 401,
          detail: 'Bad credentials',
          code: 'BAD_CREDENTIALS',
          requestId: 'req-p2',
        }),
      });
    });

    await page.goto('/login');
    await page.getByLabel('User name or email').fill('asha.k');
    await page.getByLabel('Password').fill('wrong-pass');
    await page.getByRole('button', { name: 'Sign in' }).click();

    await expect(page).toHaveURL(/\/login/);
    await expect(page.getByRole('alert')).toContainText('Invalid username or password.');
  });

  test('P3: user with both workspaces lands on /select-workspace and picks Business', async ({
    page,
  }) => {
    await page.route('**/api/auth/login', async (route) => {
      await route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify({
          accessToken: 'tok-ws',
          user: {
            id: 7,
            username: 'asha.k',
            displayName: 'Asha K',
            workspaces: ['BUSINESS', 'GROUP'],
            branchIds: [3],
          },
          workspace: null,
          actions: [],
        }),
      });
    });

    let pickedBody: { choice?: string } | null = null;
    await page.route('**/api/auth/workspace', async (route) => {
      pickedBody = route.request().postDataJSON() as { choice?: string };
      await route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify({
          accessToken: 'tok-full',
          user: {
            id: 7,
            username: 'asha.k',
            displayName: 'Asha K',
            workspaces: ['BUSINESS', 'GROUP'],
            branchIds: [3],
          },
          workspace: 'BUSINESS',
          actions: ['home.view'],
        }),
      });
    });

    await page.goto('/login');
    await page.getByLabel('User name or email').fill('asha.k');
    await page.getByLabel('Password').fill('secret');
    await page.getByRole('button', { name: 'Sign in' }).click();

    await expect(page).toHaveURL(/\/select-workspace/);
    await page.getByRole('button', { name: /Business/i }).click();

    await expect(page).toHaveURL(/\/app\/home$/);
    await expect(page.getByTestId('workspace-chip')).toHaveText('Business');
    expect(pickedBody).toEqual({ choice: 'BUSINESS' });
  });

  test('P4: user with one workspace goes straight to /app/home without /select-workspace', async ({
    page,
  }) => {
    await page.route('**/api/auth/login', async (route) => {
      await route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify({
          accessToken: 'tok-single',
          user: {
            id: 8,
            username: 'single',
            displayName: 'Single User',
            workspaces: ['GROUP'],
            branchIds: [2],
          },
          workspace: 'GROUP',
          actions: ['home.view'],
        }),
      });
    });

    await page.goto('/login');
    await page.getByLabel('User name or email').fill('single');
    await page.getByLabel('Password').fill('secret');
    await page.getByRole('button', { name: 'Sign in' }).click();

    await expect(page).toHaveURL(/\/app\/home$/);
    await expect(page.getByTestId('workspace-chip')).toHaveText('Group');
  });

  test('P5: user without home.view lands on /unauthorized and menu hides Home', async ({
    page,
  }) => {
    await page.route('**/api/auth/login', async (route) => {
      await route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify({
          accessToken: 'tok-no-home',
          user: {
            id: 9,
            username: 'limited',
            displayName: 'Limited User',
            workspaces: ['BUSINESS'],
            branchIds: [1],
          },
          workspace: 'BUSINESS',
          actions: [],
        }),
      });
    });

    await page.goto('/login');
    await page.getByLabel('User name or email').fill('limited');
    await page.getByLabel('Password').fill('secret');
    await page.getByRole('button', { name: 'Sign in' }).click();

    await expect(page).toHaveURL(/\/unauthorized$/);
    await expect(page.getByRole('heading', { name: 'Access denied' })).toBeVisible();

    await seedSession(page, { actions: [] });
    await page.goto('/app/home');
    await expect(page).toHaveURL(/\/unauthorized$/);
    // No Home entry anywhere for this user; menu filtering is unit-tested in features/core/menu/menuHelpers.test.ts.
    await expect(page.getByRole('link', { name: 'Home' })).toHaveCount(0);
    await expect(page.getByRole('button', { name: 'Home' })).toHaveCount(0);
  });

  test('P6: Home page displays formatted amount and date and Home menu entry', async ({
    page,
  }) => {
    const consoleErrors: string[] = [];
    page.on('console', (msg) => {
      if (msg.type() === 'error') consoleErrors.push(msg.text());
    });

    await seedSession(page, { actions: ['home.view', 'dashboard.portfolio.view'] });
    await page.route('**/api/me/branches**', async (route) => {
      await route.fulfill({ json: { scope: 'BRANCH', branches: [{ id: 3, code: 'BR03', name: 'Main', active: true }] } });
    });
    await page.route('**/api/dashboard/portfolio**', async (route) => {
      await route.fulfill({
        json: {
          asOf: '2026-12-31',
          activeLoans: 1,
          inTenure: 1,
          tenureOver: 0,
          fundsDeployed: 100000.5,
          outstanding: 100000.5,
          outstandingPrincipal: 90000,
          outstandingInterest: 10000.5,
          overdueAmount: 0,
          overdueLoans: 0,
          penaltyDue: 0,
          scopeEmpty: false,
        },
      });
    });
    await page.goto('/app/home');

    await expect(page.getByTestId('card-funds-deployed-value')).toHaveText('₹1,00,000.50');
    await expect(page.getByTestId('card-funds-deployed-sub')).toContainText('31-12-2026');
    await expect(page.getByTestId('desktop-drawer')).toContainText('Home');
    expect(consoleErrors).toEqual([]);
  });

  test('P7: 401 from /api/dashboard/portfolio clears session and redirects to /login?returnTo=/app/home', async ({
    page,
  }) => {
    await seedSession(page, { actions: ['home.view', 'dashboard.portfolio.view'] });
    await page.route('**/api/me/branches**', async (route) => {
      await route.fulfill({ json: { scope: 'OWN', branches: [] } });
    });
    await page.route('**/api/dashboard/portfolio**', async (route) => {
      await route.fulfill({
        status: 401,
        contentType: 'application/problem+json',
        body: JSON.stringify({
          type: 'about:blank',
          title: 'Unauthorized',
          status: 401,
          detail: 'Token invalid',
          code: 'UNAUTHENTICATED',
          requestId: 'req-p7',
        }),
      });
    });

    await page.goto('/app/home');

    await expect(page).toHaveURL(/\/login\?returnTo=%2Fapp%2Fhome$/);
    const stored = await page.evaluate(
      (key) => window.localStorage.getItem(key),
      SESSION_STORAGE_KEY,
    );
    expect(stored).toBeNull();
  });

  test('P8: 403 problem response shows forbidden snackbar and stays on page', async ({
    page,
  }) => {
    await seedSession(page, { actions: ['home.view', 'dashboard.portfolio.view'] });
    await page.route('**/api/me/branches**', async (route) => {
      await route.fulfill({
        status: 403,
        contentType: 'application/problem+json',
        body: JSON.stringify({
          type: 'about:blank',
          title: 'Forbidden',
          status: 403,
          detail: 'Forbidden',
          code: 'FORBIDDEN',
          requestId: 'req-p8',
        }),
      });
    });
    await page.route('**/api/dashboard/portfolio**', async (route) => {
      await route.fulfill({
        json: {
          asOf: '2026-12-31',
          activeLoans: 0,
          inTenure: 0,
          tenureOver: 0,
          fundsDeployed: 0,
          outstanding: 0,
          outstandingPrincipal: 0,
          outstandingInterest: 0,
          overdueAmount: 0,
          overdueLoans: 0,
          penaltyDue: 0,
          scopeEmpty: true,
        },
      });
    });

    await page.goto('/app/home');

    await expect(page).toHaveURL(/\/app\/home$/);
    await expect(page.getByRole('alert').filter({
      hasText: 'You do not have permission to perform this action.',
    })).toBeVisible();
  });

  test('P9: reloading the page restores session from localStorage', async ({ page }) => {
    await seedSession(page, { actions: ['home.view'] });
    await page.goto('/app/home');
    await expect(page.getByText('Welcome, Asha K')).toBeVisible();

    await page.reload();
    await expect(page).toHaveURL(/\/app\/home$/);
    await expect(page.getByText('Welcome, Asha K')).toBeVisible();
  });

  test('P10: responsive layout shows bottom bar on phone (390x844) and drawer on desktop (1280x800)', async ({
    page,
  }) => {
    await seedSession(page, { actions: ['home.view'] });

    await page.setViewportSize({ width: 390, height: 844 });
    await page.goto('/app/home');
    await expect(page.getByTestId('mobile-bottom-bar')).toBeVisible();
    await expect(page.getByTestId('desktop-drawer')).toBeHidden();

    await page.setViewportSize({ width: 1280, height: 800 });
    await expect(page.getByTestId('desktop-drawer')).toBeVisible();
    await expect(page.getByTestId('mobile-bottom-bar')).toBeHidden();
  });

  test('P11: logout removes sn.session and navigates to /login', async ({ page }) => {
    await page.route('**/api/auth/logout', async (route) => {
      await route.fulfill({ status: 204 });
    });

    await seedSession(page, { actions: ['home.view', 'account.view', 'account.logout'] });
    await page.goto('/app/home');
    await page.getByRole('button', { name: 'Account menu' }).click();
    await page.getByRole('menuitem', { name: 'Log out' }).click();

    await expect(page).toHaveURL(/\/login$/);
    const stored = await page.evaluate(
      (key) => window.localStorage.getItem(key),
      SESSION_STORAGE_KEY,
    );
    expect(stored).toBeNull();
  });

  test('P12: language menu lists English and sets document lang="en"', async ({ page }) => {
    await seedSession(page, { actions: ['home.view'] });
    await page.goto('/app/home');

    await page.getByRole('button', { name: 'Language' }).click();
    await expect(page.getByRole('menuitem', { name: 'English' })).toBeVisible();
    await page.getByRole('menuitem', { name: 'English' }).click();

    const htmlLang = await page.evaluate(() => document.documentElement.lang);
    expect(htmlLang).toBe('en');
  });
});
