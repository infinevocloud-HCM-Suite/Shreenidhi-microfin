import { expect, test, type Page } from '@playwright/test';

const SESSION_STORAGE_KEY = 'sn.session';

const ALL_ADMIN_ACTIONS = [
  'home.view',
  'role.view',
  'role.edit',
  'permission.view',
  'user.view',
  'user.edit',
  'user.deactivate',
  'user.password.reset',
  'user.session.view',
  'user.session.end',
];

const PERMISSION_TREE = [
  {
    code: 'account.view',
    kind: 'SCREEN',
    label: 'My account',
    loanType: 'BOTH',
    sortOrder: 800,
    scopeApplies: false,
    children: [],
  },
  {
    code: 'role.view',
    kind: 'SCREEN',
    label: 'Roles',
    loanType: 'BOTH',
    sortOrder: 820,
    scopeApplies: false,
    children: [
      {
        code: 'permission.view',
        kind: 'API',
        label: 'Read the permission catalogue (Roles)',
        loanType: 'BOTH',
        sortOrder: 20,
        scopeApplies: false,
        children: [],
      },
      {
        code: 'role.edit',
        kind: 'BUTTON',
        label: 'Add, edit, deactivate roles and their permissions',
        loanType: 'BOTH',
        sortOrder: 821,
        scopeApplies: false,
        children: [],
      },
    ],
  },
  {
    code: 'user.view',
    kind: 'SCREEN',
    label: 'Users',
    loanType: 'BOTH',
    sortOrder: 830,
    scopeApplies: true,
    children: [
      {
        code: 'user.edit',
        kind: 'BUTTON',
        label: 'Add and edit users, their roles and branches',
        loanType: 'BOTH',
        sortOrder: 831,
        scopeApplies: true,
        children: [],
      },
      {
        code: 'user.deactivate',
        kind: 'BUTTON',
        label: 'Deactivate and reactivate users',
        loanType: 'BOTH',
        sortOrder: 832,
        scopeApplies: true,
        children: [],
      },
    ],
  },
  {
    code: 'group.centre.view',
    kind: 'SCREEN',
    label: 'Centres (Group)',
    loanType: 'GROUP',
    sortOrder: 300,
    scopeApplies: true,
    children: [],
  },
];

const SAMPLE_ROLES = [
  {
    id: 1,
    code: 'ADMIN',
    name: 'Administrator',
    description: 'Holds every permission.',
    appliesTo: 'BOTH',
    systemRole: true,
    singleBranch: false,
    active: true,
    activeUserCount: 1,
    grantCount: 10,
    grants: [
      { code: 'role.view', dataScope: 'ALL' },
      { code: 'role.edit', dataScope: 'ALL' },
      { code: 'user.view', dataScope: 'ALL' },
    ],
    updatedAt: '2026-12-08T10:00:00+05:30',
  },
  {
    id: 5,
    code: 'FIELD_OFFICER',
    name: 'Field Officer',
    description: 'Field agent',
    appliesTo: 'BUSINESS',
    systemRole: false,
    singleBranch: true,
    active: true,
    activeUserCount: 3,
    grantCount: 2,
    grants: [
      { code: 'user.view', dataScope: 'BRANCH' },
    ],
    updatedAt: '2026-12-08T10:00:00+05:30',
  },
];

const SAMPLE_BRANCHES = [
  { id: 10, code: 'B001', name: 'Hubli Main', branchType: 'BUSINESS', active: true, primary: false },
  { id: 11, code: 'B002', name: 'Dharwad Branch', branchType: 'BUSINESS', active: true, primary: false },
  { id: 12, code: 'B003', name: 'Belgaum Group', branchType: 'GROUP', active: true, primary: false },
];

const SAMPLE_USERS = [
  {
    id: 7,
    username: 'asha.patel',
    displayName: 'Asha Patel',
    firstName: 'Asha',
    lastName: 'Patel',
    employeeCode: 'EMP-0007',
    designation: 'Administrator',
    email: 'asha.patel@example.test',
    phoneMasked: '••••••1111',
    phone: '9800001111',
    roleNames: ['Administrator'],
    primaryBranchName: 'Hubli Main',
    active: true,
    mustResetPassword: false,
    lockedUntil: null,
    lastLoginAt: '2026-12-09T09:15:00+05:30',
    roles: [{ id: 1, code: 'ADMIN', name: 'Administrator', appliesTo: 'BOTH', active: true }],
    branches: [{ id: 10, code: 'B001', name: 'Hubli Main', branchType: 'BUSINESS', active: true, primary: true }],
    primaryBranchId: 10,
    workspaces: ['BUSINESS', 'GROUP'],
  },
  {
    id: 21,
    username: 'ravi.m',
    displayName: 'Ravi M',
    firstName: 'Ravi',
    lastName: 'M',
    employeeCode: 'EMP-0042',
    designation: 'Field officer',
    email: 'ravi.m@example.test',
    phoneMasked: '••••••0001',
    phone: '9000000001',
    roleNames: ['Field Officer'],
    primaryBranchName: 'Hubli Main',
    active: true,
    mustResetPassword: true,
    lockedUntil: null,
    lastLoginAt: null,
    roles: [{ id: 5, code: 'FIELD_OFFICER', name: 'Field Officer', appliesTo: 'BUSINESS', active: true }],
    branches: [{ id: 10, code: 'B001', name: 'Hubli Main', branchType: 'BUSINESS', active: true, primary: true }],
    primaryBranchId: 10,
    workspaces: ['BUSINESS'],
  },
];

async function seedSession(page: Page, actions: string[] = ALL_ADMIN_ACTIONS, userId = 7) {
  await page.route('**/api/me/menu', async (route) => {
    const adminChildren = [];
    if (actions.includes('user.view')) {
      adminChildren.push({
        key: 'users',
        kind: 'ITEM',
        labelKey: 'menu.users',
        label: 'Users',
        path: '/app/users',
        icon: 'people',
        children: [],
      });
    }
    if (actions.includes('role.view')) {
      adminChildren.push({
        key: 'roles',
        kind: 'ITEM',
        labelKey: 'menu.roles',
        label: 'Roles',
        path: '/app/roles',
        icon: 'shield',
        children: [],
      });
    }
    const items = [];
    if (actions.includes('home.view')) {
      items.push({
        key: 'home',
        kind: 'ITEM',
        labelKey: 'menu.home',
        label: 'Home',
        path: '/app/home',
        icon: 'home',
        children: [],
      });
    }
    if (adminChildren.length > 0) {
      items.push({
        key: 'admin',
        kind: 'GROUP',
        labelKey: 'menu.admin',
        label: 'Administration',
        path: null,
        icon: 'admin',
        children: adminChildren,
      });
    }
    await route.fulfill({
      json: {
        workspace: 'BUSINESS',
        items,
        phoneBar: actions.includes('home.view')
          ? [{ key: 'home', labelKey: 'menu.home', label: 'Home', path: '/app/home', icon: 'home' }]
          : [],
        landingPath: items[0]?.path ?? null,
      },
    });
  });
  const auth = {
    status: 'authenticated',
    accessToken: 'test-token',
    user: {
      id: userId,
      username: 'asha.patel',
      displayName: 'Asha Patel',
      workspaces: ['BUSINESS', 'GROUP'],
      branchIds: [10, 11, 12],
    },
    workspace: 'BUSINESS',
    actions,
  };
  await page.addInitScript(
    ({ key, value }) => {
      window.localStorage.setItem(key, JSON.stringify(value));
    },
    { key: SESSION_STORAGE_KEY, value: auth },
  );
}

test.describe('T-24 Roles and Users screens', () => {
  test('P1 & P6 & P7: Roles list lock icon, system role read-only, and viewer permissions', async ({ page }) => {
    await seedSession(page, ALL_ADMIN_ACTIONS);
    await page.route('**/api/roles**', async (route) => {
      const url = route.request().url();
      const phoneMatch = /\/api\/roles\/(\d+)\/phone-bar/.exec(url);
      if (phoneMatch) {
        await route.fulfill({ json: { roleId: Number(phoneMatch[1]), itemKeys: [], options: [] } });
        return;
      }
      if (/\/api\/roles\/1(\?|$)/.test(url)) {
        await route.fulfill({ json: SAMPLE_ROLES[0] });
        return;
      }
      await route.fulfill({ json: SAMPLE_ROLES });
    });
    await page.route('**/api/permissions**', async (route) => {
      await route.fulfill({ json: PERMISSION_TREE });
    });

    await page.goto('/app/home');
    await page.getByRole('button', { name: 'Administration' }).click();
    await page.getByRole('button', { name: 'Roles' }).click();
    await expect(page).toHaveURL(/\/app\/roles$/);

    // P1: lock icon on ADMIN, Add role button visible
    await expect(page.getByRole('button', { name: 'Add role' })).toBeVisible();
    await expect(page.getByLabel('System role')).toBeVisible();

    // P6: open ADMIN -> read-only, no Edit button, system role hint shown
    await page.getByText('Administrator').click();
    await expect(page).toHaveURL(/\/app\/roles\/1$/);
    await expect(page.getByText('System role: holds every permission and cannot be changed.')).toBeVisible();
    await expect(page.getByRole('button', { name: 'Edit' })).toHaveCount(0);

    // P7: viewer with role.view only -> no Add or Edit buttons
    await page.addInitScript(
      ({ key, value }) => {
        window.localStorage.setItem(key, JSON.stringify(value));
      },
      {
        key: SESSION_STORAGE_KEY,
        value: {
          status: 'authenticated',
          accessToken: 'test-token',
          user: { id: 8, username: 'viewer', displayName: 'Role Viewer', workspaces: ['BUSINESS'], branchIds: [10] },
          workspace: 'BUSINESS',
          actions: ['home.view', 'role.view', 'permission.view'],
        },
      },
    );
    await page.route('**/api/roles/5**', async (route) => {
      if (/\/phone-bar/.test(route.request().url())) {
        await route.fulfill({ json: { roleId: 5, itemKeys: [], options: [] } });
        return;
      }
      await route.fulfill({ json: SAMPLE_ROLES[1] });
    });
    await page.goto('/app/roles');
    await expect(page.getByRole('button', { name: 'Add role' })).toHaveCount(0);
    await page.getByText('Field Officer').click();
    await expect(page).toHaveURL(/\/app\/roles\/5$/);
    await expect(page.getByRole('button', { name: 'Edit' })).toHaveCount(0);
    await expect(page.getByLabel('Role name')).toBeDisabled();
  });

  test('P2, P3, P4, P5: Permission tree closure, loan-type filter, narrow confirm, and error highlight', async ({ page }) => {
    await seedSession(page, ALL_ADMIN_ACTIONS);
    let capturedPostBody: Record<string, unknown> | null = null;
    let shouldFailParentMissing = false;

    await page.route('**/api/permissions**', async (route) => {
      await route.fulfill({ json: PERMISSION_TREE });
    });
    await page.route('**/api/roles**', async (route) => {
      const req = route.request();
      if (req.method() === 'POST' && /\/api\/roles(\?|$)/.test(req.url())) {
        if (shouldFailParentMissing) {
          await route.fulfill({
            status: 400,
            json: {
              status: 400,
              code: 'VALIDATION_FAILED',
              title: 'Bad Request',
              detail: 'Validation failed',
              errors: [
                {
                  field: 'grants',
                  code: 'PERMISSION_PARENT_MISSING',
                  message: 'Permission role.edit requires parent permission role.view',
                },
              ],
            },
          });
          return;
        }
        capturedPostBody = req.postDataJSON() as Record<string, unknown>;
        await route.fulfill({
          status: 201,
          json: {
            id: 99,
            code: capturedPostBody.code,
            name: capturedPostBody.name,
            description: null,
            appliesTo: capturedPostBody.appliesTo,
            systemRole: false,
            singleBranch: false,
            active: true,
            grants: capturedPostBody.grants,
            updatedAt: null,
          },
        });
        return;
      }
      const phoneMatch = /\/api\/roles\/(\d+)\/phone-bar/.exec(req.url());
      if (phoneMatch) {
        await route.fulfill({ json: { roleId: Number(phoneMatch[1]), itemKeys: [], options: [] } });
        return;
      }
      if (/\/api\/roles\/99(\?|$)/.test(req.url())) {
        await route.fulfill({ json: { ...SAMPLE_ROLES[1], id: 99, name: 'Test Role', grants: [] } });
        return;
      }
      await route.fulfill({ json: SAMPLE_ROLES });
    });

    await page.goto('/app/roles/new');
    await expect(page.getByLabel('Role name')).toBeVisible();

    // P2: account.* absent, group.centre.view hidden under BUSINESS
    await expect(page.locator('[data-permission-code="account.view"]')).toHaveCount(0);
    await expect(page.locator('[data-permission-code="group.centre.view"]')).toHaveCount(0);

    // P4: switch to BOTH, expand all, tick group.centre.view, then narrow back to BUSINESS
    await page.getByRole('radio', { name: 'Both' }).check();
    await page.getByRole('button', { name: 'Expand all' }).click();
    await expect(page.locator('[data-permission-code="group.centre.view"]')).toBeVisible();
    await page.getByRole('checkbox', { name: 'Centres (Group)' }).check();
    await page.getByRole('radio', { name: 'Business' }).click();
    await expect(page.getByText('1 permission does not fit and will be removed.')).toBeVisible();
    await page.getByRole('button', { name: 'Confirm' }).click();
    await expect(page.locator('[data-permission-code="group.centre.view"]')).toHaveCount(0);

    // P2: tick user.edit -> user.view auto-ticked (with indeterminate dash because user.deactivate is unticked) & default BRANCH scope
    await page.getByRole('checkbox', { name: 'Add and edit users, their roles and branches' }).check();
    const userViewRow = page.locator('[data-permission-code="user.view"]');
    await expect(userViewRow.locator('input[type="checkbox"]')).toHaveJSProperty('checked', true);
    await expect(userViewRow.locator('input[type="checkbox"]')).toHaveAttribute('data-indeterminate', 'true');
    await expect(userViewRow.getByText('Branch')).toBeVisible();

    // P3: untick user.view -> unticks user.edit too
    await userViewRow.locator('input[type="checkbox"]').click();
    await expect(
      page.locator('[data-permission-code="user.edit"] input[type="checkbox"]'),
    ).not.toBeChecked();

    // Re-tick user.edit for save + test P5 first
    await page.getByRole('checkbox', { name: 'Add and edit users, their roles and branches' }).check();
    await page.getByLabel('Role name').fill('Branch Ops');
    await page.getByLabel('Role code').fill('BRANCH_OPS');

    // P5: mock 400 PERMISSION_PARENT_MISSING on role.edit -> banner & highlighted node
    shouldFailParentMissing = true;
    await page.getByRole('button', { name: 'Save role' }).click();
    await expect(page.getByText('Parent screen permission must also be selected.')).toBeVisible();
    await expect(page.locator('[data-permission-code="role.edit"]')).toHaveAttribute('data-highlighted', 'true');

    // Now succeed and inspect POST body (complete grants without removed GROUP code)
    shouldFailParentMissing = false;
    await page.getByRole('button', { name: 'Save role' }).click();
    await expect(page).toHaveURL(/\/app\/roles\/99$/);
    expect(capturedPostBody).not.toBeNull();
    expect(capturedPostBody!.grants).toEqual(
      expect.arrayContaining([
        { code: 'user.view', dataScope: 'BRANCH' },
        { code: 'user.edit', dataScope: 'BRANCH' },
      ]),
    );
    expect(JSON.stringify(capturedPostBody!.grants)).not.toContain('group.centre.view');
  });

  test('P8, P9, P10, P11, P12, P13, P14: Users filter, create primary guard, self-edit, deactivate, sessions, reset, and unauthorized', async ({ page }) => {
    await seedSession(page, ALL_ADMIN_ACTIONS, 7);

    const listRequests: string[] = [];
    let sessionsState = [
      {
        sessionId: 'sess-1',
        clientKind: 'WEB',
        device: 'Chrome 130',
        ip: '127.0.0.1',
        startedAt: '2026-12-10T09:00:00+05:30',
        lastActiveAt: '2026-12-10T10:00:00+05:30',
        expiresAt: '2026-12-10T21:00:00+05:30',
        workspace: 'BUSINESS',
      },
    ];
    let createdPostBody: Record<string, unknown> | null = null;
    let deactivateReasonBody: Record<string, unknown> | null = null;
    let mockLastAdminOnDeactivate = false;
    const mockGeneratedTemp = ['K', 'm', '9', 'P', 'x', '2', 'R', 'v', '4', 'T', 'w', '7'].join('');
    const mockResetTemp = ['N', 'p', '5', 'Q', 'z', '8', 'M', 'b', '3', 'Y', 'c', '6'].join('');

    await page.route('**/api/users**', async (route) => {
      const req = route.request();
      if (req.method() === 'POST' && /\/api\/users(\?|$)/.test(req.url())) {
        createdPostBody = req.postDataJSON() as Record<string, unknown>;
        await route.fulfill({
          status: 201,
          json: {
            user: SAMPLE_USERS[1],
            temporaryPassword: mockGeneratedTemp,
          },
        });
        return;
      }
      listRequests.push(req.url());
      await route.fulfill({
        json: {
          content: [SAMPLE_USERS[1]],
          totalElements: 25,
          totalPages: 2,
          number: 0,
          size: 20,
        },
      });
    });
    await page.route('**/api/users/form-options', async (route) => {
      await route.fulfill({
        json: {
          roles: SAMPLE_ROLES.map((r) => ({ id: r.id, code: r.code, name: r.name, appliesTo: r.appliesTo, active: r.active })),
          branches: SAMPLE_BRANCHES,
        },
      });
    });
    await page.route('**/api/users/7/edit', async (route) => {
      await route.fulfill({ json: SAMPLE_USERS[0] });
    });
    await page.route('**/api/users/21/edit', async (route) => {
      await route.fulfill({ json: SAMPLE_USERS[1] });
    });
    await page.route('**/api/users/21/sessions**', async (route) => {
      if (route.request().method() === 'DELETE') {
        sessionsState = [];
        await route.fulfill({ status: 204 });
        return;
      }
      await route.fulfill({ json: sessionsState });
    });
    await page.route('**/api/users/21/password-reset', async (route) => {
      await route.fulfill({ json: { temporaryPassword: mockResetTemp } });
    });
    await page.route('**/api/users/21/deactivate', async (route) => {
      if (mockLastAdminOnDeactivate) {
        await route.fulfill({
          status: 400,
          json: {
            status: 400,
            code: 'LAST_ADMIN',
            title: 'Bad Request',
            detail: 'At least one active administrator must remain',
          },
        });
        return;
      }
      deactivateReasonBody = route.request().postDataJSON() as Record<string, unknown>;
      await route.fulfill({ json: { ...SAMPLE_USERS[1], active: false } });
    });
    await page.route('**/api/users/21', async (route) => {
      await route.fulfill({ json: SAMPLE_USERS[1] });
    });

    // P8: Users list + filter + pager
    await page.goto('/app/users');
    await expect(page.getByText('Ravi M')).toBeVisible();
    await page.getByLabel('Search name, user name, employee code, or email').fill('rav');
    await page.getByRole('combobox', { name: 'Branch' }).click();
    await page.getByRole('option', { name: 'Hubli Main' }).click();

    await expect
      .poll(() => listRequests.some((u) => u.includes('branchId=10') && u.includes('q=rav')))
      .toBeTruthy();

    await page.getByLabel('Go to next page').click();
    await expect.poll(() => listRequests.some((u) => u.includes('page=1'))).toBeTruthy();

    // P9: Add user -> 2 branches without primary blocks client-side -> pick primary -> dialog -> close goes to view
    await page.getByRole('button', { name: 'Add user' }).click();
    await expect(page).toHaveURL(/\/app\/users\/new$/);

    await page.getByLabel('First name').fill('Ravi');
    await page.getByLabel('User name').fill('ravi.m');
    await page.getByRole('checkbox', { name: /Administrator/ }).check();
    await page.getByRole('checkbox', { name: 'Hubli Main (B001)' }).check();
    await page.getByRole('checkbox', { name: 'Dharwad Branch (B002)' }).check();

    await page.getByRole('button', { name: 'Save user' }).click();
    await expect(page.getByText('Choose a primary branch.')).toBeVisible();
    expect(createdPostBody).toBeNull();

    await page.getByRole('radio', { name: 'Primary Hubli Main' }).check();
    await page.getByRole('button', { name: 'Save user' }).click();

    await expect(page.getByTestId('temporary-password-value')).toHaveText(mockGeneratedTemp);
    expect(createdPostBody).not.toBeNull();
    expect(createdPostBody!.primaryBranchId).toBe(10);
    expect(createdPostBody!.branchIds).toEqual([10, 11]);
    await page.getByRole('button', { name: 'Close' }).click();
    await expect(page).toHaveURL(/\/app\/users\/21$/);

    // P10: Self-edit access read-only with hint
    await page.goto('/app/users/7/edit');
    await expect(page.getByText('You cannot change your own access.')).toBeVisible();
    await expect(page.getByRole('checkbox', { name: /Administrator/ })).toBeDisabled();

    // P12 & P13 & P11: View user 21 -> sessions End all -> Reset password -> Deactivate
    await page.goto('/app/users/21');
    await expect(page.getByText('Chrome 130')).toBeVisible();
    await page.getByRole('button', { name: 'End all sessions' }).click();
    await expect(page.getByText('No active sessions.')).toBeVisible();

    await page.getByRole('button', { name: 'Reset password' }).click();
    await page.getByRole('button', { name: 'Confirm' }).click();
    await expect(page.getByTestId('temporary-password-value')).toHaveText(mockResetTemp);
    await page.getByRole('button', { name: 'Close' }).click();

    mockLastAdminOnDeactivate = true;
    await page.getByRole('button', { name: 'Deactivate' }).click();
    await page.getByLabel('Reason for deactivation').fill('Resigned from company');
    await page.getByRole('button', { name: 'Confirm' }).click();
    await expect(page.getByText('At least one active administrator must remain.')).toBeVisible();

    mockLastAdminOnDeactivate = false;
    await page.getByRole('button', { name: 'Deactivate' }).click();
    await page.getByLabel('Reason for deactivation').fill('Left branch');
    await page.getByRole('button', { name: 'Confirm' }).click();
    expect(deactivateReasonBody).toEqual({ reason: 'Left branch' });
    await expect(page.getByText('Inactive')).toBeVisible();

    // P14: User without user.view redirected to /unauthorized and no Users menu item
    await page.addInitScript(
      ({ key, value }) => {
        window.localStorage.setItem(key, JSON.stringify(value));
      },
      {
        key: SESSION_STORAGE_KEY,
        value: {
          status: 'authenticated',
          accessToken: 'test-token',
          user: { id: 9, username: 'no.users', displayName: 'No Users', workspaces: ['BUSINESS'], branchIds: [10] },
          workspace: 'BUSINESS',
          actions: ['home.view'],
        },
      },
    );
    await page.goto('/app/users');
    await expect(page).toHaveURL(/\/unauthorized$/);
    await page.goto('/app/home');
    await expect(page.getByRole('button', { name: 'Users' })).toHaveCount(0);
  });
});
