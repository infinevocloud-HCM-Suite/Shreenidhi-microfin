import { expect, test, type Page } from '@playwright/test';

const SESSION_STORAGE_KEY = 'sn.session';

function makeStoredAuth(overrides: {
  workspaces?: Array<'BUSINESS' | 'GROUP'>;
  workspace?: 'BUSINESS' | 'GROUP' | null;
  actions?: string[];
  mustResetPassword?: boolean;
} = {}) {
  return {
    status: 'authenticated',
    accessToken: 'test-token',
    expiresAt: '2026-12-05T21:30:00+05:30',
    user: {
      id: 7,
      username: 'asha.k',
      displayName: 'Asha K',
      workspaces: overrides.workspaces ?? ['BUSINESS'],
      branchIds: [3],
    },
    workspace: overrides.workspace === undefined ? 'BUSINESS' : overrides.workspace,
    actions: overrides.actions ?? [
      'home.view',
      'account.view',
      'account.password.change',
      'account.workspace.pick',
      'account.logout',
    ],
    mustResetPassword: overrides.mustResetPassword ?? false,
  };
}

async function seedSession(
  page: Page,
  overrides: Parameters<typeof makeStoredAuth>[0] = {},
) {
  const auth = makeStoredAuth(overrides);
  await page.addInitScript(
    ({ key, value }) => {
      window.localStorage.setItem(key, JSON.stringify(value));
    },
    { key: SESSION_STORAGE_KEY, value: auth },
  );
}

test.describe('T-01 login, workspace pick, password change, and account', () => {
  test('P1: login page shows "User name or email" and no loan-type radio', async ({ page }) => {
    await page.goto('/login');
    await expect(page.getByLabel('User name or email')).toBeVisible();
    await expect(page.locator('input[type="radio"]')).toHaveCount(0);
  });

  test('P2: login with mocked 401 ACCOUNT_LOCKED shows locked banner and stays on /login', async ({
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
          detail: 'Account is locked',
          code: 'ACCOUNT_LOCKED',
          requestId: 'req-p2',
        }),
      });
    });

    await page.goto('/login');
    await page.getByLabel('User name or email').fill('asha.k');
    await page.getByLabel('Password').fill('wrong-pass');
    await page.getByRole('button', { name: 'Sign in' }).click();

    await expect(page).toHaveURL(/\/login$/);
    await expect(page.getByRole('alert')).toContainText('temporarily locked');
  });

  test('P3: login with mocked 403 NO_ACCESS shows no-access banner', async ({ page }) => {
    await page.route('**/api/auth/login', async (route) => {
      await route.fulfill({
        status: 403,
        contentType: 'application/problem+json',
        body: JSON.stringify({
          type: 'about:blank',
          title: 'Forbidden',
          status: 403,
          detail: 'No active role assigned',
          code: 'NO_ACCESS',
          requestId: 'req-p3',
        }),
      });
    });

    await page.goto('/login');
    await page.getByLabel('User name or email').fill('asha.k');
    await page.getByLabel('Password').fill('secret');
    await page.getByRole('button', { name: 'Sign in' }).click();

    await expect(page).toHaveURL(/\/login$/);
    await expect(page.getByRole('alert')).toContainText('no active role assigned');
  });

  test('P4: mustResetPassword lands on /change-password and blocks /app/home', async ({ page }) => {
    await page.route('**/api/auth/login', async (route) => {
      await route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify({
          accessToken: 'tok-pwd',
          expiresAt: '2026-12-05T09:45:00+05:30',
          user: {
            id: 7,
            username: 'asha.k',
            displayName: 'Asha K',
            workspaces: ['BUSINESS'],
            branchIds: [],
          },
          workspace: null,
          actions: ['account.logout', 'account.password.change', 'account.view'],
          mustResetPassword: true,
        }),
      });
    });

    await page.goto('/login');
    await page.getByLabel('User name or email').fill('asha.k');
    await page.getByLabel('Password').fill('TempPass1234');
    await page.getByRole('button', { name: 'Sign in' }).click();

    await expect(page).toHaveURL(/\/change-password$/);
    await expect(page.getByText('Set your own password to continue')).toBeVisible();

    await page.goto('/app/home');
    await expect(page).toHaveURL(/\/change-password$/);
  });

  test('P5: mismatching confirm password shows inline error and sends no request', async ({
    page,
  }) => {
    let called = false;
    await page.route('**/api/auth/password', async (route) => {
      called = true;
      await route.abort();
    });

    await seedSession(page, { workspace: null, mustResetPassword: true });
    await page.goto('/change-password');

    await page.getByLabel('Current password').fill('TempPass1234');
    await page.getByLabel(/^New password/).fill('Cedar2026forest');
    await page.getByLabel('Confirm new password').fill('Different2026pass');
    await page.getByRole('button', { name: 'Update password' }).click();

    await expect(page.getByText('New password and confirmation do not match.')).toBeVisible();
    expect(called).toBe(false);
  });

  test('P6: server 400 PASSWORD_LENGTH and PASSWORD_LETTER_DIGIT render under New password', async ({
    page,
  }) => {
    await page.route('**/api/auth/password', async (route) => {
      await route.fulfill({
        status: 400,
        contentType: 'application/problem+json',
        body: JSON.stringify({
          type: 'about:blank',
          title: 'Bad Request',
          status: 400,
          detail: 'Validation failed',
          code: 'VALIDATION_FAILED',
          requestId: 'req-p6',
          errors: [
            { field: 'newPassword', code: 'PASSWORD_LENGTH', message: 'too short' },
            { field: 'newPassword', code: 'PASSWORD_LETTER_DIGIT', message: 'needs letter and digit' },
          ],
        }),
      });
    });

    await seedSession(page, { workspace: null, mustResetPassword: true });
    await page.goto('/change-password');

    await page.getByLabel('Current password').fill('TempPass1234');
    await page.getByLabel(/^New password/).fill('abc');
    await page.getByLabel('Confirm new password').fill('abc');
    await page.getByRole('button', { name: 'Update password' }).click();

    const errorsBox = page.getByTestId('new-password-errors');
    await expect(errorsBox).toContainText('10 to 64 characters');
    await expect(errorsBox).toContainText('at least one letter and one digit');
  });

  test('P7: password change into WS stage leads to /select-workspace and posts {choice: "GROUP"}', async ({
    page,
  }) => {
    await page.route('**/api/auth/password', async (route) => {
      await route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify({
          accessToken: 'tok-ws',
          expiresAt: '2026-12-05T21:30:00+05:30',
          user: {
            id: 7,
            username: 'asha.k',
            displayName: 'Asha K',
            workspaces: ['BUSINESS', 'GROUP'],
            branchIds: [],
          },
          workspace: null,
          actions: [
            'account.logout',
            'account.password.change',
            'account.view',
            'account.workspace.pick',
          ],
          mustResetPassword: false,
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
          accessToken: 'tok-full-grp',
          expiresAt: '2026-12-05T21:30:00+05:30',
          user: {
            id: 7,
            username: 'asha.k',
            displayName: 'Asha K',
            workspaces: ['BUSINESS', 'GROUP'],
            branchIds: [5],
          },
          workspace: 'GROUP',
          actions: ['home.view', 'account.view', 'account.password.change', 'account.workspace.pick', 'account.logout'],
          mustResetPassword: false,
        }),
      });
    });

    await seedSession(page, {
      workspaces: ['BUSINESS', 'GROUP'],
      workspace: null,
      mustResetPassword: true,
    });
    await page.goto('/change-password');

    await page.getByLabel('Current password').fill('TempPass1234');
    await page.getByLabel(/^New password/).fill('Cedar2026forest');
    await page.getByLabel('Confirm new password').fill('Cedar2026forest');
    await page.getByRole('button', { name: 'Update password' }).click();

    await expect(page).toHaveURL(/\/select-workspace$/);
    await page.getByRole('button', { name: /Group/i }).click();
    await expect(page).toHaveURL(/\/app\/home$/);
    await expect(page.getByTestId('workspace-chip')).toHaveText('Group');
    expect(pickedBody).toEqual({ choice: 'GROUP' });
  });

  test('P8: My account displays masked phone and roles, and updates password with snackbar', async ({
    page,
  }) => {
    await page.route('**/api/auth/me', async (route) => {
      await route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify({
          id: 7,
          username: 'asha.k',
          firstName: 'Asha',
          lastName: 'K',
          displayName: 'Asha K',
          email: 'asha.k@example.test',
          phoneMasked: '••••••2345',
          employeeCode: 'EMP007',
          designation: 'Branch Officer',
          workspaces: ['BUSINESS'],
          workspace: 'BUSINESS',
          roles: [{ code: 'BIZ_OFFICER', name: 'Business Officer', loanType: 'BUSINESS' }],
          branches: [{ id: 3, code: 'B001', name: 'Bengaluru Main' }],
          lastLoginAt: '2026-12-05T09:30:00+05:30',
        }),
      });
    });

    await page.route('**/api/auth/password', async (route) => {
      await route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify({
          accessToken: 'tok-refreshed',
          expiresAt: '2026-12-05T21:30:00+05:30',
          user: {
            id: 7,
            username: 'asha.k',
            displayName: 'Asha K',
            workspaces: ['BUSINESS'],
            branchIds: [3],
          },
          workspace: 'BUSINESS',
          actions: ['home.view', 'account.view', 'account.password.change', 'account.workspace.pick', 'account.logout'],
          mustResetPassword: false,
        }),
      });
    });

    await seedSession(page);
    await page.goto('/app/home');

    await page.getByRole('button', { name: 'Account menu' }).click();
    await page.getByRole('menuitem', { name: 'My account' }).click();

    await expect(page).toHaveURL(/\/app\/account$/);
    await expect(page.getByTestId('account-name')).toHaveText('Asha K');
    await expect(page.getByTestId('account-phone')).toHaveText('••••••2345');
    await expect(page.getByText('Business Officer')).toBeVisible();

    await page.getByLabel('Current password').fill('Tulip2026river');
    await page.getByLabel(/^New password/).fill('Cedar2026forest');
    await page.getByLabel('Confirm new password').fill('Cedar2026forest');
    await page.getByRole('button', { name: 'Update password' }).click();

    await expect(page).toHaveURL(/\/app\/account$/);
    await expect(page.getByRole('alert')).toContainText('Password updated.');
    const stored = await page.evaluate(
      (key) => window.localStorage.getItem(key),
      SESSION_STORAGE_KEY,
    );
    expect(stored).toContain('tok-refreshed');
  });

  test('P9: Switch workspace menu item appears only for two-workspace users', async ({ page }) => {
    await seedSession(page, { workspaces: ['BUSINESS', 'GROUP'], workspace: 'BUSINESS' });
    await page.goto('/app/home');

    await page.getByRole('button', { name: 'Account menu' }).click();
    await page.getByRole('menuitem', { name: 'Switch workspace' }).click();

    await expect(page).toHaveURL(/\/select-workspace$/);
    await expect(page.getByRole('button', { name: /Business/i })).toBeVisible();
    await expect(page.getByRole('button', { name: /Group/i })).toBeVisible();

    // Single-workspace user does not see Switch workspace in menu
    await seedSession(page, { workspaces: ['BUSINESS'], workspace: 'BUSINESS' });
    await page.goto('/app/home');
    await page.getByRole('button', { name: 'Account menu' }).click();
    await expect(page.getByRole('menuitem', { name: 'Switch workspace' })).toHaveCount(0);
  });

  test('P10: logout calls POST /api/auth/logout, clears sn.session, and navigates to /login even on 500', async ({
    page,
  }) => {
    let logoutCalls = 0;
    await page.route('**/api/auth/logout', async (route) => {
      logoutCalls += 1;
      await route.fulfill({ status: logoutCalls === 1 ? 204 : 500 });
    });

    await seedSession(page);
    await page.goto('/app/home');
    await page.getByRole('button', { name: 'Account menu' }).click();
    await page.getByRole('menuitem', { name: 'Log out' }).click();

    await expect(page).toHaveURL(/\/login$/);
    expect(logoutCalls).toBe(1);
    expect(
      await page.evaluate((key) => window.localStorage.getItem(key), SESSION_STORAGE_KEY),
    ).toBeNull();

    // Also when server returns 500
    await seedSession(page);
    await page.goto('/app/home');
    await page.getByRole('button', { name: 'Account menu' }).click();
    await page.getByRole('menuitem', { name: 'Log out' }).click();

    await expect(page).toHaveURL(/\/login$/);
    expect(logoutCalls).toBe(2);
    expect(
      await page.evaluate((key) => window.localStorage.getItem(key), SESSION_STORAGE_KEY),
    ).toBeNull();
  });
});
