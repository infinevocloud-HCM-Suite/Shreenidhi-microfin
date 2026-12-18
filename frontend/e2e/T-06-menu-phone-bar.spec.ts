import { expect, test, type Page } from '@playwright/test';

const SESSION_STORAGE_KEY = 'sn.session';

const FULL_MENU = {
  workspace: 'BUSINESS',
  items: [
    {
      key: 'home',
      kind: 'ITEM',
      labelKey: 'menu.home',
      label: 'Home',
      path: '/app/home',
      icon: 'home',
      children: [],
    },
    {
      key: 'admin',
      kind: 'GROUP',
      labelKey: 'menu.admin',
      label: 'Administration',
      path: null,
      icon: 'admin',
      children: [
        {
          key: 'users',
          kind: 'ITEM',
          labelKey: 'menu.users',
          label: 'Users',
          path: '/app/users',
          icon: 'people',
          children: [],
        },
        {
          key: 'roles',
          kind: 'ITEM',
          labelKey: 'menu.roles',
          label: 'Roles',
          path: '/app/roles',
          icon: 'shield',
          children: [],
        },
      ],
    },
    {
      key: 'settings',
      kind: 'GROUP',
      labelKey: 'menu.settings',
      label: 'Settings',
      path: null,
      icon: 'tune',
      children: [
        {
          key: 'loan-settings',
          kind: 'ITEM',
          labelKey: 'menu.loan-settings',
          label: 'Loan Settings',
          path: '/app/settings/loan',
          icon: 'tune',
          children: [],
        },
      ],
    },
  ],
  phoneBar: [
    { key: 'home', labelKey: 'menu.home', label: 'Home', path: '/app/home', icon: 'home' },
  ],
  landingPath: '/app/home',
};

async function seedSession(
  page: Page,
  overrides: {
    userId?: number;
    workspaces?: Array<'BUSINESS' | 'GROUP'>;
    workspace?: 'BUSINESS' | 'GROUP' | null;
    actions?: string[];
  } = {},
) {
  const auth = {
    status: 'authenticated',
    accessToken: 'test-token',
    user: {
      id: overrides.userId ?? 7,
      username: 'asha.patel',
      displayName: 'Asha Patel',
      workspaces: overrides.workspaces ?? ['BUSINESS'],
      branchIds: [1],
    },
    workspace: overrides.workspace === undefined ? 'BUSINESS' : overrides.workspace,
    actions: overrides.actions ?? [
      'home.view',
      'role.view',
      'role.edit',
      'permission.view',
      'user.view',
      'settings.view',
      'account.view',
      'account.menu.view',
      'account.workspace.pick',
      'account.logout',
    ],
  };
  await page.addInitScript(
    ({ key, value }) => {
      window.localStorage.setItem(key, JSON.stringify(value));
    },
    { key: SESSION_STORAGE_KEY, value: auth },
  );
}

async function mockRoleAndUserBasics(page: Page) {
  await page.route('**/api/permissions**', async (route) => {
    await route.fulfill({ json: [] });
  });
  await page.route('**/api/roles**', async (route) => {
    const url = route.request().url();
    if (/\/api\/roles\/\d+\/phone-bar/.test(url)) {
      await route.fulfill({ json: { roleId: 3, itemKeys: [], options: [] } });
      return;
    }
    if (/\/api\/roles\/\d+/.test(url)) {
      await route.fulfill({
        json: {
          id: 3,
          code: 'STAFF',
          name: 'Staff',
          description: null,
          appliesTo: 'BUSINESS',
          systemRole: false,
          singleBranch: false,
          active: true,
          grants: [],
          updatedAt: null,
        },
      });
      return;
    }
    await route.fulfill({ json: [] });
  });
  await page.route('**/api/users**', async (route) => {
    await route.fulfill({
      json: { content: [], page: 0, size: 20, totalElements: 0, totalPages: 0 },
    });
  });
}

test.describe('T-06 Permission-driven menu and phone bottom bar', () => {
  test('P1, P2, P3: desktop drawer renders groups, auto-expands active group, and hides unpermitted groups', async ({
    page,
  }) => {
    await page.setViewportSize({ width: 1280, height: 800 });
    await seedSession(page);
    await mockRoleAndUserBasics(page);
    await page.route('**/api/me/menu', async (route) => {
      await route.fulfill({ json: FULL_MENU });
    });

    // P1: lands on /app/home; drawer shows Home, Administration, Settings; bottom bar hidden
    await page.goto('/app');
    await expect(page).toHaveURL(/\/app\/home$/);
    const drawer = page.getByTestId('desktop-drawer');
    await expect(drawer).toContainText('Home');
    await expect(drawer).toContainText('Administration');
    await expect(drawer).toContainText('Settings');
    await expect(page.getByTestId('mobile-bottom-bar')).toBeHidden();

    // P2: open /app/roles/3 directly -> Administration expanded, Roles highlighted
    await page.goto('/app/roles/3');
    const rolesItem = drawer.getByRole('button', { name: 'Roles' });
    await expect(rolesItem).toBeVisible();
    await expect(rolesItem).toHaveClass(/Mui-selected/);

    // P3: user with home only -> drawer shows Home only
    await page.route('**/api/me/menu', async (route) => {
      await route.fulfill({
        json: {
          workspace: 'BUSINESS',
          items: [FULL_MENU.items[0]],
          phoneBar: FULL_MENU.phoneBar,
          landingPath: '/app/home',
        },
      });
    });
    await page.goto('/app/home');
    await expect(drawer).toContainText('Home');
    await expect(drawer).not.toContainText('Administration');
    await expect(drawer).not.toContainText('Settings');
  });

  test('P4, P5, P11: phone bottom bar, More bottom sheet, and top bar title', async ({ page }) => {
    await page.setViewportSize({ width: 390, height: 844 });
    await seedSession(page);
    await mockRoleAndUserBasics(page);

    // P4: 3 items in phoneBar + desk-only Users under Administration
    await page.route('**/api/me/menu', async (route) => {
      await route.fulfill({
        json: {
          ...FULL_MENU,
          phoneBar: [
            { key: 'home', labelKey: 'menu.home', label: 'Home', path: '/app/home', icon: 'home' },
            { key: 'roles', labelKey: 'menu.roles', label: 'Roles', path: '/app/roles', icon: 'shield' },
            {
              key: 'loan-settings',
              labelKey: 'menu.loan-settings',
              label: 'Loan Settings',
              path: '/app/settings/loan',
              icon: 'tune',
            },
          ],
        },
      });
    });

    await page.goto('/app/home');
    const bar = page.getByTestId('mobile-bottom-bar');
    await expect(bar).toBeVisible();
    await expect(bar.getByRole('button', { name: 'Home' })).toBeVisible();
    await expect(bar.getByRole('button', { name: 'Roles' })).toBeVisible();
    await expect(bar.getByRole('button', { name: 'Loan Settings' })).toBeVisible();
    await expect(bar.getByRole('button', { name: 'More' })).toBeVisible();

    await bar.getByRole('button', { name: 'More' }).click();
    const sheet = page.getByTestId('more-sheet');
    await expect(sheet).toBeVisible();
    await expect(sheet).toContainText('Administration');
    await sheet.getByRole('button', { name: 'Users' }).click();
    await expect(page).toHaveURL(/\/app\/users$/);
    await expect(sheet).toBeHidden();

    // P11: phone title on /app/roles
    await page.goto('/app/roles');
    await expect(page.getByTestId('mobile-topbar-title')).toHaveText('Roles');

    // P5: phoneBar holds every item -> no More button
    await page.route('**/api/me/menu', async (route) => {
      await route.fulfill({
        json: {
          workspace: 'BUSINESS',
          items: [FULL_MENU.items[0]],
          phoneBar: FULL_MENU.phoneBar,
          landingPath: '/app/home',
        },
      });
    });
    await page.goto('/app/home');
    await expect(bar.getByRole('button', { name: 'Home' })).toBeVisible();
    await expect(bar.getByRole('button', { name: 'More' })).toHaveCount(0);
  });

  test('P6, P7, P8, P9, P10: landingPath, empty menu unauthorized, retry on 500, workspace switch reload, unknown route hidden', async ({
    page,
  }) => {
    await page.setViewportSize({ width: 1280, height: 800 });
    await mockRoleAndUserBasics(page);

    // P6: landingPath = /app/roles
    await seedSession(page);
    await page.route('**/api/me/menu', async (route) => {
      await route.fulfill({
        json: {
          ...FULL_MENU,
          landingPath: '/app/roles',
        },
      });
    });
    await page.goto('/app');
    await expect(page).toHaveURL(/\/app\/roles$/);

    // P7: empty items + null landingPath -> /unauthorized (Logout in user menu)
    await page.route('**/api/me/menu', async (route) => {
      await route.fulfill({
        json: {
          workspace: 'BUSINESS',
          items: [],
          phoneBar: [],
          landingPath: null,
        },
      });
    });
    await page.goto('/app');
    await expect(page).toHaveURL(/\/unauthorized$/);
    await expect(page.getByRole('button', { name: 'Log out' })).toBeVisible();

    // P8: 500 then 200 on Retry
    let menuCalls = 0;
    await page.route('**/api/me/menu', async (route) => {
      menuCalls += 1;
      if (menuCalls === 1) {
        await route.fulfill({ status: 500, json: { code: 'INTERNAL_ERROR' } });
      } else {
        await route.fulfill({ json: FULL_MENU });
      }
    });
    await page.goto('/app');
    await expect(page).toHaveURL(/\/app\/home$/);
    await expect(page.getByText('Menu could not be loaded')).toBeVisible();
    await page.getByRole('button', { name: 'Retry' }).click();
    await expect(page.getByTestId('desktop-drawer')).toContainText('Home');

    // P10: unknown route item dropped
    await page.route('**/api/me/menu', async (route) => {
      await route.fulfill({
        json: {
          workspace: 'BUSINESS',
          items: [
            FULL_MENU.items[0],
            {
              key: 'future',
              kind: 'ITEM',
              labelKey: 'menu.future',
              label: 'Future Screen',
              path: '/app/unknown',
              icon: 'circle',
              children: [],
            },
          ],
          phoneBar: FULL_MENU.phoneBar,
          landingPath: '/app/home',
        },
      });
    });
    await page.goto('/app/home');
    await expect(page.getByTestId('desktop-drawer')).toContainText('Home');
    await expect(page.getByTestId('desktop-drawer')).not.toContainText('Future Screen');

    // P9: workspace switch reloads menu
    await seedSession(page, { workspaces: ['BUSINESS', 'GROUP'], workspace: 'BUSINESS' });
    let bizCalls = 0;
    let grpCalls = 0;
    await page.route('**/api/auth/workspace', async (route) => {
      await route.fulfill({
        json: {
          accessToken: 'tok-grp',
          user: {
            id: 7,
            username: 'asha.patel',
            displayName: 'Asha Patel',
            workspaces: ['BUSINESS', 'GROUP'],
            branchIds: [1],
          },
          workspace: 'GROUP',
          actions: ['home.view', 'role.view', 'account.view', 'account.menu.view', 'account.workspace.pick'],
        },
      });
    });
    let currentWs: 'BUSINESS' | 'GROUP' = 'BUSINESS';
    await page.route('**/api/me/menu', async (route) => {
      if (currentWs === 'BUSINESS') {
        bizCalls += 1;
        await route.fulfill({ json: FULL_MENU });
      } else {
        grpCalls += 1;
        await route.fulfill({
          json: {
            workspace: 'GROUP',
            items: [FULL_MENU.items[0]],
            phoneBar: FULL_MENU.phoneBar,
            landingPath: '/app/home',
          },
        });
      }
    });

    await page.goto('/app/home');
    await expect(page.getByTestId('desktop-drawer')).toContainText('Administration');
    currentWs = 'GROUP';
    await page.getByRole('button', { name: 'Account menu' }).click();
    await page.getByRole('menuitem', { name: 'Switch workspace' }).click();
    await page.getByRole('button', { name: /Group/i }).click();
    await expect(page).toHaveURL(/\/app\/home$/);
    await expect(page.getByTestId('desktop-drawer')).toContainText('Home');
    await expect(page.getByTestId('desktop-drawer')).not.toContainText('Administration');
    expect(bizCalls).toBeGreaterThanOrEqual(1);
    expect(grpCalls).toBeGreaterThanOrEqual(1);
  });

  test('P12, P13, P14: role form Phone bottom bar editor, validation error, and view read-only', async ({
    page,
  }) => {
    await page.setViewportSize({ width: 1280, height: 800 });
    await page.route('**/api/me/menu', async (route) => {
      await route.fulfill({ json: FULL_MENU });
    });
    await page.route('**/api/permissions**', async (route) => {
      await route.fulfill({ json: [] });
    });
    await page.route('**/api/roles', async (route) => {
      await route.fulfill({ json: [] });
    });
    await page.route('**/api/roles/5', async (route) => {
      await route.fulfill({
        json: {
          id: 5,
          code: 'AGENT',
          name: 'Field Agent',
          description: null,
          appliesTo: 'BUSINESS',
          systemRole: false,
          singleBranch: true,
          active: true,
          grants: [
            { code: 'home.view', dataScope: 'ALL' },
            { code: 't.collect', dataScope: 'OWN' },
          ],
          updatedAt: null,
        },
      });
    });

    let putBody: { itemKeys?: string[] } | null = null;
    let shouldReject = false;
    await page.route('**/api/roles/5/phone-bar', async (route) => {
      if (route.request().method() === 'GET') {
        await route.fulfill({
          json: {
            roleId: 5,
            itemKeys: [],
            options: [
              {
                key: 'home',
                labelKey: 'menu.home',
                label: 'Home',
                icon: 'home',
                permissionCode: 'home.view',
                loanType: 'BOTH',
              },
              {
                key: 't-collect',
                labelKey: 'menu.t-collect',
                label: 'Collect',
                icon: 'wallet',
                permissionCode: 't.collect',
                loanType: 'BUSINESS',
              },
            ],
          },
        });
        return;
      }
      if (shouldReject) {
        await route.fulfill({
          status: 400,
          json: {
            status: 400,
            code: 'VALIDATION_FAILED',
            title: 'Bad Request',
            detail: 'Validation failed',
            errors: [
              {
                field: 'itemKeys',
                code: 'PHONE_BAR_NOT_GRANTED',
                message: 'Role does not grant permission for menu item: t-collect',
              },
            ],
          },
        });
        return;
      }
      putBody = route.request().postDataJSON() as { itemKeys?: string[] };
      await route.fulfill({
        json: {
          roleId: 5,
          itemKeys: putBody.itemKeys ?? [],
          options: [
            {
              key: 'home',
              labelKey: 'menu.home',
              label: 'Home',
              icon: 'home',
              permissionCode: 'home.view',
              loanType: 'BOTH',
            },
            {
              key: 't-collect',
              labelKey: 'menu.t-collect',
              label: 'Collect',
              icon: 'wallet',
              permissionCode: 't.collect',
              loanType: 'BUSINESS',
            },
          ],
        },
      });
    });

    // P12: edit role -> add Home & Collect, move Collect up, Save shortcuts
    await seedSession(page);
    await page.goto('/app/roles/5/edit');
    const card = page.getByTestId('phone-bar-card');
    await expect(card).toBeVisible();

    await card.getByRole('button', { name: 'Add shortcut' }).click();
    await card.getByRole('combobox', { name: 'Shortcut 1' }).click();
    await page.getByRole('option', { name: 'Home' }).click();

    await card.getByRole('button', { name: 'Add shortcut' }).click();
    await card.getByRole('combobox', { name: 'Shortcut 2' }).click();
    await page.getByRole('option', { name: 'Collect' }).click();

    await card.getByRole('button', { name: 'Move shortcut 2 up' }).click();
    await card.getByRole('button', { name: 'Save shortcuts' }).click();

    await expect(page.getByRole('alert')).toContainText('Phone shortcuts saved.');
    expect(putBody).toEqual({ itemKeys: ['t-collect', 'home'] });

    // P13: 400 PHONE_BAR_NOT_GRANTED listed in card error alert
    shouldReject = true;
    await card.getByRole('button', { name: 'Save shortcuts' }).click();
    await expect(card.getByRole('alert')).toContainText('Role does not grant access to this screen.');

    // P14: viewer with role.view only -> card read-only, no Save button
    await seedSession(page, { actions: ['home.view', 'role.view', 'permission.view', 'account.menu.view'] });
    await page.goto('/app/roles/5');
    await expect(card).toBeVisible();
    await expect(card.getByRole('button', { name: 'Save shortcuts' })).toHaveCount(0);
    await expect(card.getByRole('button', { name: 'Add shortcut' })).toHaveCount(0);
  });
});
