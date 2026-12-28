import { expect, test, type Page } from '@playwright/test';

// T-57 — public landing page before login (spec §11 P1–P4, plus app shell redirect rule 3).

const SESSION_STORAGE_KEY = 'sn.session';

async function seedAuthenticatedSession(page: Page) {
  await page.addInitScript(
    ([key, value]) => {
      window.localStorage.setItem(key as string, JSON.stringify(value));
    },
    [
      SESSION_STORAGE_KEY,
      {
        status: 'authenticated',
        accessToken: 'test-token',
        expiresAt: '2026-12-31T23:59:59+05:30',
        user: {
          id: 7,
          username: 'asha.k',
          displayName: 'Asha K',
          workspaces: ['BUSINESS'],
          branchIds: [1],
        },
        workspace: 'BUSINESS',
        actions: ['home.view', 'account.view', 'account.menu.view', 'account.branches'],
        mustResetPassword: false,
      },
    ] as const,
  );
}

function isBackendApiRequest(rawUrl: string): boolean {
  const url = new URL(rawUrl);
  return url.port === '8080' || url.pathname.startsWith('/api/');
}

test.describe('T-57 public landing page (P1–P4)', () => {
  test('P1: anonymous user on / sees company name, Login and Download app, with zero console errors or API calls', async ({
    page,
  }, testInfo) => {
    test.skip(testInfo.project.name !== 'chromium', 'web flavor runs in chromium');

    const consoleErrors: string[] = [];
    const pageErrors: string[] = [];
    const apiRequests: string[] = [];
    page.on('console', (msg) => {
      if (msg.type() === 'error') consoleErrors.push(msg.text());
    });
    page.on('pageerror', (err) => pageErrors.push(err.message));
    page.on('request', (req) => {
      if (isBackendApiRequest(req.url())) apiRequests.push(req.url());
    });

    await page.goto('/');
    await expect(page).toHaveURL(/\/$/);
    await expect(page.getByText('Shreenidhi Finance').first()).toBeVisible();
    await expect(page.getByRole('link', { name: 'Login' })).toBeVisible();
    await expect(page.getByRole('link', { name: 'Download app' })).toBeVisible();
    expect(consoleErrors).toEqual([]);
    expect(pageErrors).toEqual([]);
    expect(apiRequests).toEqual([]);
  });

  test('P2: clicking Login navigates to the /login form', async ({ page }, testInfo) => {
    test.skip(testInfo.project.name !== 'chromium', 'web flavor runs in chromium');

    await page.goto('/');
    await page.getByRole('link', { name: 'Login' }).click();
    await expect(page).toHaveURL(/\/login$/);
    await expect(page.getByRole('heading', { name: 'Sign in' })).toBeVisible();
  });

  test('P3: Download app links to /downloads/shreenidhi-finance.apk', async ({ page }, testInfo) => {
    test.skip(testInfo.project.name !== 'chromium', 'web flavor runs in chromium');

    await page.goto('/');
    const downloadLink = page.getByRole('link', { name: 'Download app' });
    await expect(downloadLink).toHaveAttribute('href', '/downloads/shreenidhi-finance.apk');
  });

  test('P4: signed-in user opening / sees landing page then Login forwards to /app', async ({
    page,
  }, testInfo) => {
    test.skip(testInfo.project.name !== 'chromium', 'web flavor runs in chromium');

    await seedAuthenticatedSession(page);
    await page.route('**/api/me/menu', (route) =>
      route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify({
          items: [{ kind: 'ITEM', code: 'home', label: 'Home', path: '/app/home' }],
          phoneBar: [],
        }),
      }),
    );

    const apiRequestsOnLanding: string[] = [];
    page.on('request', (req) => {
      if (isBackendApiRequest(req.url())) apiRequestsOnLanding.push(req.url());
    });

    await page.goto('/');
    await expect(page).toHaveURL(/\/$/);
    await expect(page.getByRole('link', { name: 'Login' })).toBeVisible();
    expect(apiRequestsOnLanding).toEqual([]);

    await page.getByRole('link', { name: 'Login' }).click();
    await expect(page).toHaveURL(/\/app\/home$/);
  });
});

test.describe('T-57 Android app flavor', () => {
  test('app flavor on / skips the landing page and goes straight to /app -> /login', async ({
    page,
  }, testInfo) => {
    test.skip(testInfo.project.name !== 'app', 'app flavor runs in the app project');

    await page.goto('/');
    await expect(page).toHaveURL(/\/login\?returnTo=%2Fapp$/);
    await expect(page.getByRole('heading', { name: 'Sign in' })).toBeVisible();
    await expect(page.getByRole('link', { name: 'Download app' })).toHaveCount(0);
  });
});
