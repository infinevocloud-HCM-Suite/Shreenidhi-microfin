import { expect, test, type Page } from '@playwright/test';

const SESSION_STORAGE_KEY = 'sn.session';

function makeStoredAuth(preferredLanguage: 'en' | 'kn' = 'en') {
  return {
    status: 'authenticated',
    accessToken: 'test-token',
    expiresAt: '2026-12-29T21:30:00+05:30',
    user: {
      id: 7,
      username: 'asha.k',
      displayName: 'Asha K',
      workspaces: ['BUSINESS'],
      branchIds: [3],
      defaultWorkspace: 'BUSINESS',
      preferredLanguage,
    },
    workspace: 'BUSINESS',
    actions: [
      'home.view',
      'account.view',
      'account.password.change',
      'account.workspace.pick',
      'account.language.change',
      'account.logout',
      'account.menu.view',
    ],
    mustResetPassword: false,
  };
}

function makeProfile(preferredLanguage: 'en' | 'kn') {
  return {
    id: 7,
    username: 'asha.k',
    firstName: 'Asha',
    lastName: 'K',
    displayName: 'Asha K',
    email: 'asha@example.com',
    phoneMasked: '98****0001',
    employeeCode: 'EMP007',
    designation: 'Field Officer',
    workspaces: ['BUSINESS'],
    workspace: 'BUSINESS',
    defaultWorkspace: 'BUSINESS',
    preferredLanguage,
    roles: [{ code: 'OFFICER', name: 'Officer', loanType: 'BUSINESS' }],
    branches: [{ id: 3, code: 'BLR01', name: 'Bengaluru Main' }],
    lastLoginAt: '2026-12-28T10:00:00+05:30',
  };
}

async function mockCommonRoutes(page: Page, state: { language: 'en' | 'kn' }) {
  await page.route('**/api/me/menu', async (route) => {
    await route.fulfill({
      status: 200,
      contentType: 'application/json',
      body: JSON.stringify({
        items: [{ key: 'home', path: '/app/home', label: 'Home', icon: 'home', children: [] }],
        phoneBar: [{ key: 'home', path: '/app/home', label: 'Home', icon: 'home' }],
      }),
    });
  });

  await page.route('**/api/auth/me', async (route) => {
    await route.fulfill({
      status: 200,
      contentType: 'application/json',
      body: JSON.stringify(makeProfile(state.language)),
    });
  });

  await page.route('**/api/auth/language', async (route) => {
    const body = JSON.parse(route.request().postData() || '{}') as { language?: 'en' | 'kn' };
    if (body.language === 'en' || body.language === 'kn') {
      state.language = body.language;
    }
    await route.fulfill({
      status: 200,
      contentType: 'application/json',
      body: JSON.stringify(makeProfile(state.language)),
    });
  });
}

test.describe('T-49 Kannada and per-user language', () => {
  test('E1: staff switches to Kannada from topbar and PUT /api/auth/language persists it', async ({
    page,
  }) => {
    const consoleErrors: string[] = [];
    page.on('console', (msg) => {
      if (msg.type() === 'error') consoleErrors.push(msg.text());
    });
    page.on('pageerror', (err) => consoleErrors.push(err.message));

    const state: { language: 'en' | 'kn' } = { language: 'en' };
    let languagePutCount = 0;
    let lastRequestedLang: string | undefined;

    await mockCommonRoutes(page, state);
    await page.route('**/api/auth/language', async (route) => {
      languagePutCount += 1;
      const body = JSON.parse(route.request().postData() || '{}') as { language?: 'en' | 'kn' };
      lastRequestedLang = body.language;
      if (body.language === 'en' || body.language === 'kn') {
        state.language = body.language;
      }
      await route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify(makeProfile(state.language)),
      });
    });

    await page.addInitScript(
      ({ key, value }) => {
        window.localStorage.setItem(key, JSON.stringify(value));
      },
      { key: SESSION_STORAGE_KEY, value: makeStoredAuth('en') },
    );

    await page.goto('/app/home');
    await expect(page.locator('html')).toHaveAttribute('lang', 'en');

    await page.getByRole('button', { name: 'Language' }).click();
    await page.getByRole('menuitem', { name: 'ಕನ್ನಡ' }).click();

    await expect(page.locator('html')).toHaveAttribute('lang', 'kn');
    await expect(page.getByRole('heading', { name: /ಸ್ವಾಗತ/ })).toBeVisible();
    expect(languagePutCount).toBe(1);
    expect(lastRequestedLang).toBe('kn');
    expect(consoleErrors).toEqual([]);
  });

  test('E2: reload and re-login load app in persisted Kannada (kn)', async ({ page }) => {
    const state: { language: 'en' | 'kn' } = { language: 'kn' };
    await mockCommonRoutes(page, state);

    await page.route('**/api/auth/login', async (route) => {
      await route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify({
          accessToken: 'new-token',
          expiresAt: '2026-12-29T21:30:00+05:30',
          refreshToken: 'refresh-token',
          refreshExpiresAt: '2027-01-05T21:30:00+05:30',
          idleMinutes: 30,
          user: makeStoredAuth(state.language).user,
          workspace: 'BUSINESS',
          actions: makeStoredAuth(state.language).actions,
          mustResetPassword: false,
        }),
      });
    });

    await page.route('**/api/auth/logout', async (route) => {
      await route.fulfill({ status: 204 });
    });

    await page.addInitScript(
      ({ key, value }) => {
        if (!window.localStorage.getItem(key)) {
          window.localStorage.setItem(key, JSON.stringify(value));
        }
      },
      { key: SESSION_STORAGE_KEY, value: makeStoredAuth('kn') },
    );

    await page.goto('/app/home');
    await expect(page.locator('html')).toHaveAttribute('lang', 'kn');
    await page.reload();
    await expect(page.locator('html')).toHaveAttribute('lang', 'kn');
    await expect(page.getByRole('heading', { name: /ಸ್ವಾಗತ/ })).toBeVisible();

    // Log out and log back in — persisted preferredLanguage ('kn') is applied
    await page.getByRole('button', { name: 'ಖಾತೆ ಮೆನು' }).click();
    await page.getByRole('menuitem', { name: 'ಲಾಗ್ ಔಟ್' }).click();
    await expect(page).toHaveURL(/\/login$/);

    await page.getByLabel('ಬಳಕೆದಾರ ಹೆಸರು ಅಥವಾ ಇಮೇಲ್').fill('asha.k');
    await page.getByLabel('ಪಾಸ್‌ವರ್ಡ್').fill('Tulip2026river');
    await page.getByRole('button', { name: 'ಸೈನ್ ಇನ್' }).click();

    await expect(page).toHaveURL(/\/app\/home$/);
    await expect(page.locator('html')).toHaveAttribute('lang', 'kn');
    await expect(page.getByRole('heading', { name: /ಸ್ವಾಗತ/ })).toBeVisible();
  });

  test('E3: My Account language selector switches back to English and persists across reload', async ({
    page,
  }) => {
    const state: { language: 'en' | 'kn' } = { language: 'kn' };
    await mockCommonRoutes(page, state);

    await page.addInitScript(
      ({ key, value }) => {
        if (!window.localStorage.getItem(key)) {
          window.localStorage.setItem(key, JSON.stringify(value));
        }
      },
      { key: SESSION_STORAGE_KEY, value: makeStoredAuth('kn') },
    );

    await page.goto('/app/account');
    await expect(page.locator('html')).toHaveAttribute('lang', 'kn');
    await expect(page.getByRole('heading', { name: 'ನನ್ನ ಖಾತೆ' })).toBeVisible();

    await page.getByRole('combobox', { name: 'ಭಾಷೆ' }).click();
    await page.getByRole('option', { name: 'English' }).click();

    await expect(page.locator('html')).toHaveAttribute('lang', 'en');
    await expect(page.getByText('Language updated.')).toBeVisible();
    await expect(page.getByRole('heading', { name: 'My account' })).toBeVisible();

    await page.reload();
    await expect(page.locator('html')).toHaveAttribute('lang', 'en');
    await expect(page.getByRole('heading', { name: 'My account' })).toBeVisible();
  });

  test('E4: at 375px, a failed PUT /api/auth/language reverts to English with an error snackbar and no overflow', async ({
    page,
  }) => {
    await page.setViewportSize({ width: 375, height: 740 });
    const state: { language: 'en' | 'kn' } = { language: 'en' };
    await mockCommonRoutes(page, state);
    let languagePutCount = 0;
    await page.route('**/api/auth/language', async (route) => {
      languagePutCount += 1;
      await route.fulfill({
        status: 500,
        contentType: 'application/json',
        body: JSON.stringify({ code: 'INTERNAL_ERROR', message: 'boom', requestId: 'req-1' }),
      });
    });

    await page.addInitScript(
      ({ key, value }) => {
        window.localStorage.setItem(key, JSON.stringify(value));
      },
      { key: SESSION_STORAGE_KEY, value: makeStoredAuth('en') },
    );

    await page.goto('/app/home');
    await expect(page.locator('html')).toHaveAttribute('lang', 'en');

    await page.getByRole('button', { name: 'Language' }).click();
    await page.getByRole('menuitem', { name: 'ಕನ್ನಡ' }).click();

    // Optimistic switch is rolled back once the server fails
    await expect(page.getByRole('alert')).toBeVisible();
    await expect(page.locator('html')).toHaveAttribute('lang', 'en');
    await expect(page.getByRole('heading', { name: /Welcome/ })).toBeVisible();
    expect(languagePutCount).toBe(1);

    // No horizontal overflow at the phone width, in either language
    const overflowEn = await page.evaluate(
      () => document.documentElement.scrollWidth - document.documentElement.clientWidth,
    );
    expect(overflowEn).toBeLessThanOrEqual(0);

    await page.unroute('**/api/auth/language');
    await page.route('**/api/auth/language', async (route) => {
      await route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify(makeProfile('kn')),
      });
    });
    await page.getByRole('button', { name: 'Language' }).click();
    await page.getByRole('menuitem', { name: 'ಕನ್ನಡ' }).click();
    await expect(page.locator('html')).toHaveAttribute('lang', 'kn');
    await expect(page.getByRole('heading', { name: /ಸ್ವಾಗತ/ })).toBeVisible();
    const overflowKn = await page.evaluate(
      () => document.documentElement.scrollWidth - document.documentElement.clientWidth,
    );
    expect(overflowKn).toBeLessThanOrEqual(0);
  });
});
