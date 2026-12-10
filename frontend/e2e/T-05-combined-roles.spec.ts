import { expect, test, type Page } from '@playwright/test';

const SESSION_STORAGE_KEY = 'sn.session';

function makeStoredAuth(
  overrides: {
    workspaces?: Array<'BUSINESS' | 'GROUP'>;
    workspace?: 'BUSINESS' | 'GROUP' | null;
    defaultWorkspace?: 'BUSINESS' | 'GROUP' | null;
    workspaceRoles?: Partial<Record<'BUSINESS' | 'GROUP', string[]>>;
  } = {},
) {
  return {
    status: 'authenticated',
    accessToken: 'test-token',
    expiresAt: '2026-12-09T21:30:00+05:30',
    user: {
      id: 7,
      username: 'asha.k',
      displayName: 'Asha K',
      workspaces: overrides.workspaces ?? ['BUSINESS', 'GROUP'],
      branchIds: [3],
      defaultWorkspace: overrides.defaultWorkspace === undefined ? null : overrides.defaultWorkspace,
      workspaceRoles: overrides.workspaceRoles ?? {
        BUSINESS: ['Branch manager'],
        GROUP: ['Branch manager', 'Field officer'],
      },
    },
    workspace: overrides.workspace === undefined ? null : overrides.workspace,
    actions: [
      'home.view',
      'account.view',
      'account.password.change',
      'account.workspace.pick',
      'account.logout',
    ],
    mustResetPassword: false,
  };
}

async function seedSession(page: Page, overrides: Parameters<typeof makeStoredAuth>[0] = {}) {
  const auth = makeStoredAuth(overrides);
  await page.addInitScript(
    ({ key, value }) => {
      window.localStorage.setItem(key, JSON.stringify(value));
    },
    { key: SESSION_STORAGE_KEY, value: auth },
  );
}

test.describe('T-05 combined roles and default workspace', () => {
  test('P1: workspace page shows "As: ..." roles per card and checkbox unticked', async ({
    page,
  }) => {
    await seedSession(page, { workspace: null, defaultWorkspace: null });
    await page.goto('/select-workspace');

    await expect(page.getByTestId('workspace-roles-BUSINESS')).toHaveText('As: Branch manager');
    await expect(page.getByTestId('workspace-roles-GROUP')).toHaveText(
      'As: Branch manager, Field officer',
    );
    await expect(page.getByRole('checkbox', { name: 'Always start here' })).not.toBeChecked();
  });

  test('P2: ticking Always start here and picking Group posts workspace then puts default-workspace', async ({
    page,
  }) => {
    const calls: Array<{ url: string; body: unknown }> = [];

    await page.route('**/api/auth/workspace', async (route) => {
      calls.push({ url: 'POST /api/auth/workspace', body: route.request().postDataJSON() });
      await route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify({
          accessToken: 'tok-full-grp',
          expiresAt: '2026-12-09T21:30:00+05:30',
          user: {
            id: 7,
            username: 'asha.k',
            displayName: 'Asha K',
            workspaces: ['BUSINESS', 'GROUP'],
            branchIds: [3],
            defaultWorkspace: 'GROUP',
            workspaceRoles: {
              BUSINESS: ['Branch manager'],
              GROUP: ['Branch manager', 'Field officer'],
            },
          },
          workspace: 'GROUP',
          actions: ['home.view', 'account.view', 'account.workspace.pick', 'account.logout'],
          mustResetPassword: false,
        }),
      });
    });

    await page.route('**/api/auth/default-workspace', async (route) => {
      calls.push({
        url: 'PUT /api/auth/default-workspace',
        body: route.request().postDataJSON(),
      });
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
          designation: 'Branch manager',
          workspaces: ['BUSINESS', 'GROUP'],
          workspace: 'GROUP',
          defaultWorkspace: 'GROUP',
          roles: [
            { code: 'BM', name: 'Branch manager', loanType: 'BOTH' },
            { code: 'FO', name: 'Field officer', loanType: 'GROUP' },
          ],
          branches: [{ id: 3, code: 'B001', name: 'Bengaluru Main' }],
          lastLoginAt: '2026-12-09T09:30:00+05:30',
        }),
      });
    });

    await seedSession(page, { workspace: null, defaultWorkspace: null });
    await page.goto('/select-workspace');

    await page.getByRole('checkbox', { name: 'Always start here' }).check();
    await page.getByRole('button', { name: /Group/i }).click();

    await expect(page).toHaveURL(/\/app\/home$/);
    await expect(page.getByTestId('workspace-chip')).toHaveText('Group');
    expect(calls).toEqual([
      { url: 'POST /api/auth/workspace', body: { choice: 'GROUP' } },
      { url: 'PUT /api/auth/default-workspace', body: { choice: 'GROUP' } },
    ]);
  });

  test('P3: failure on PUT default-workspace shows snackbar and still enters the app', async ({
    page,
  }) => {
    await page.route('**/api/auth/workspace', async (route) => {
      await route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify({
          accessToken: 'tok-full-biz',
          expiresAt: '2026-12-09T21:30:00+05:30',
          user: {
            id: 7,
            username: 'asha.k',
            displayName: 'Asha K',
            workspaces: ['BUSINESS', 'GROUP'],
            branchIds: [3],
            defaultWorkspace: null,
            workspaceRoles: {
              BUSINESS: ['Branch manager'],
              GROUP: ['Branch manager', 'Field officer'],
            },
          },
          workspace: 'BUSINESS',
          actions: ['home.view', 'account.view', 'account.workspace.pick', 'account.logout'],
          mustResetPassword: false,
        }),
      });
    });

    await page.route('**/api/auth/default-workspace', async (route) => {
      await route.fulfill({ status: 500, contentType: 'application/json', body: '{}' });
    });

    await seedSession(page, { workspace: null, defaultWorkspace: null });
    await page.goto('/select-workspace');

    await page.getByRole('checkbox', { name: 'Always start here' }).check();
    await page.getByRole('button', { name: /Business/i }).click();

    await expect(page).toHaveURL(/\/app\/home$/);
    await expect(page.getByRole('alert')).toContainText('Could not save your start workspace');
  });

  test('P4: My account groups BOTH roles under Business and Group and clears Start in to Ask each time', async ({
    page,
  }) => {
    let putBody: { choice?: string | null } | null = null;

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
          designation: 'Branch manager',
          workspaces: ['BUSINESS', 'GROUP'],
          workspace: 'GROUP',
          defaultWorkspace: 'GROUP',
          roles: [
            { code: 'BM', name: 'Branch manager', loanType: 'BOTH' },
            { code: 'FO', name: 'Field officer', loanType: 'GROUP' },
          ],
          branches: [{ id: 3, code: 'B001', name: 'Bengaluru Main' }],
          lastLoginAt: '2026-12-09T09:30:00+05:30',
        }),
      });
    });

    await page.route('**/api/auth/default-workspace', async (route) => {
      putBody = route.request().postDataJSON() as { choice?: string | null };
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
          designation: 'Branch manager',
          workspaces: ['BUSINESS', 'GROUP'],
          workspace: 'GROUP',
          defaultWorkspace: null,
          roles: [
            { code: 'BM', name: 'Branch manager', loanType: 'BOTH' },
            { code: 'FO', name: 'Field officer', loanType: 'GROUP' },
          ],
          branches: [{ id: 3, code: 'B001', name: 'Bengaluru Main' }],
          lastLoginAt: '2026-12-09T09:30:00+05:30',
        }),
      });
    });

    await seedSession(page, { workspace: 'GROUP', defaultWorkspace: 'GROUP' });
    await page.goto('/app/account');

    await expect(page.getByTestId('account-roles-BUSINESS')).toContainText('Business');
    await expect(page.getByTestId('account-roles-BUSINESS')).toContainText('Branch manager');
    await expect(page.getByTestId('account-roles-GROUP')).toContainText('Group');
    await expect(page.getByTestId('account-roles-GROUP')).toContainText('Branch manager');
    await expect(page.getByTestId('account-roles-GROUP')).toContainText('Field officer');

    await page.getByLabel('Start in').click();
    await page.getByRole('option', { name: 'Ask each time' }).click();

    await expect(page.getByRole('alert')).toContainText('Start workspace updated.');
    expect(putBody).toEqual({ choice: null });
  });

  test('P5: My account hides Start in select for single-workspace users', async ({ page }) => {
    await page.route('**/api/auth/me', async (route) => {
      await route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify({
          id: 8,
          username: 'ravi.s',
          firstName: 'Ravi',
          lastName: 'S',
          displayName: 'Ravi S',
          email: null,
          phoneMasked: '••••••1111',
          employeeCode: null,
          designation: null,
          workspaces: ['BUSINESS'],
          workspace: 'BUSINESS',
          defaultWorkspace: null,
          roles: [{ code: 'BIZ', name: 'Business Officer', loanType: 'BUSINESS' }],
          branches: [{ id: 3, code: 'B001', name: 'Bengaluru Main' }],
          lastLoginAt: '2026-12-09T09:30:00+05:30',
        }),
      });
    });

    await seedSession(page, {
      workspaces: ['BUSINESS'],
      workspace: 'BUSINESS',
      workspaceRoles: { BUSINESS: ['Business Officer'] },
    });
    await page.goto('/app/account');

    await expect(page.getByTestId('account-roles-BUSINESS')).toContainText('Business Officer');
    await expect(page.getByLabel('Start in')).toHaveCount(0);
  });

  test('P6: login returning FULL session with default enters app directly and keeps Switch workspace', async ({
    page,
  }) => {
    await page.route('**/api/auth/login', async (route) => {
      await route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify({
          accessToken: 'tok-default-grp',
          expiresAt: '2026-12-09T21:30:00+05:30',
          user: {
            id: 7,
            username: 'asha.k',
            displayName: 'Asha K',
            workspaces: ['BUSINESS', 'GROUP'],
            branchIds: [3],
            defaultWorkspace: 'GROUP',
            workspaceRoles: {
              BUSINESS: ['Branch manager'],
              GROUP: ['Branch manager', 'Field officer'],
            },
          },
          workspace: 'GROUP',
          actions: ['home.view', 'account.view', 'account.workspace.pick', 'account.logout'],
          mustResetPassword: false,
        }),
      });
    });

    await page.goto('/login');
    await page.getByLabel('User name or email').fill('asha.k');
    await page.getByLabel('Password').fill('Tulip2026river');
    await page.getByRole('button', { name: 'Sign in' }).click();

    await expect(page).toHaveURL(/\/app\/home$/);
    await expect(page.getByTestId('workspace-chip')).toHaveText('Group');
    await page.getByRole('button', { name: 'Account menu' }).click();
    await expect(page.getByRole('menuitem', { name: 'Switch workspace' })).toBeVisible();
  });
});
