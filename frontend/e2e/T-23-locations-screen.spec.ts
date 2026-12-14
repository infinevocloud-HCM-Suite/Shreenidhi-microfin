import { expect, test, type Page } from '@playwright/test';

const SESSION_STORAGE_KEY = 'sn.session';

const ADMIN_ACTIONS = [
  'home.view',
  'user.view',
  'location.view',
  'location.edit',
  'location.read',
];

interface MockStateRow {
  id: number;
  code: string;
  name: string;
  active: boolean;
}

interface MockRegionRow {
  id: number;
  code: string;
  name: string;
  stateId: number;
  active: boolean;
}

interface MockBranchRow {
  id: number;
  code: string;
  name: string;
  branchType: 'BUSINESS' | 'GROUP' | 'BOTH';
  regionId: number;
  address: string | null;
  phone: string | null;
  receiptPrefix: string | null;
  active: boolean;
  activeUsers: number;
}

async function seedLocationSession(
  page: Page,
  actions: string[],
  callerBranchIds: number[] = [],
) {
  await page.route('**/api/me/menu', async (route) => {
    const adminChildren = [];
    if (actions.includes('location.view')) {
      adminChildren.push({
        key: 'locations',
        kind: 'ITEM',
        labelKey: 'menu.locations',
        label: 'Locations',
        path: '/app/locations',
        icon: 'place',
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
        landingPath: '/app/home',
      },
    });
  });

  const auth = {
    status: 'authenticated',
    accessToken: 'test-token',
    user: {
      id: 7,
      username: 'asha.patel',
      displayName: 'Asha Patel',
      workspaces: ['BUSINESS', 'GROUP'],
      branchIds: callerBranchIds,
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

async function installMockLocationsBackend(
  page: Page,
  initial?: {
    states?: MockStateRow[];
    regions?: MockRegionRow[];
    branches?: MockBranchRow[];
  },
) {
  const states: MockStateRow[] = [...(initial?.states ?? [])];
  const regions: MockRegionRow[] = [...(initial?.regions ?? [])];
  const branches: MockBranchRow[] = [...(initial?.branches ?? [])];
  let nextId = 100;

  const toStateView = (s: MockStateRow) => ({
    ...s,
    activeRegions: regions.filter((r) => r.stateId === s.id && r.active).length,
    createdAt: '2026-12-11T10:00:00+05:30',
    updatedAt: null,
  });

  const toRegionView = (r: MockRegionRow) => {
    const st = states.find((s) => s.id === r.stateId)!;
    return {
      ...r,
      stateName: st.name,
      stateActive: st.active,
      activeBranches: branches.filter((b) => b.regionId === r.id && b.active).length,
      createdAt: '2026-12-11T10:00:00+05:30',
      updatedAt: null,
    };
  };

  const toBranchView = (b: MockBranchRow) => {
    const reg = regions.find((r) => r.id === b.regionId)!;
    const st = states.find((s) => s.id === reg.stateId)!;
    return {
      ...b,
      regionName: reg.name,
      stateId: st.id,
      stateName: st.name,
      regionActive: reg.active,
      openLoans: null,
      createdAt: '2026-12-11T10:00:00+05:30',
      updatedAt: null,
    };
  };

  await page.route('**/api/locations/options', async (route) => {
    const activeStates = states.filter((s) => s.active);
    const activeStateIds = new Set(activeStates.map((s) => s.id));
    const activeRegions = regions.filter((r) => r.active && activeStateIds.has(r.stateId));
    const activeRegionIds = new Set(activeRegions.map((r) => r.id));
    const activeBranches = branches.filter(
      (b) => b.active && activeRegionIds.has(b.regionId) && b.branchType !== 'GROUP',
    );
    await route.fulfill({
      json: {
        states: activeStates.map((s) => ({ id: s.id, code: s.code, name: s.name })),
        regions: activeRegions.map((r) => ({ id: r.id, code: r.code, name: r.name, stateId: r.stateId })),
        branches: activeBranches.map((b) => ({
          id: b.id,
          code: b.code,
          name: b.name,
          regionId: b.regionId,
          branchType: b.branchType,
        })),
      },
    });
  });

  await page.route('**/api/states**', async (route) => {
    const req = route.request();
    const url = new URL(req.url());
    if (req.method() === 'GET' && url.pathname === '/api/states') {
      const q = (url.searchParams.get('q') ?? '').toLowerCase();
      const activeParam = url.searchParams.get('active');
      const filtered = states
        .filter((s) => !q || s.code.toLowerCase().includes(q) || s.name.toLowerCase().includes(q))
        .filter((s) => activeParam === null || String(s.active) === activeParam)
        .map(toStateView);
      await route.fulfill({
        json: { content: filtered, totalElements: filtered.length, totalPages: 1, number: 0, size: 20 },
      });
      return;
    }
    if (req.method() === 'POST' && url.pathname === '/api/states') {
      const body = req.postDataJSON() as { code: string; name: string };
      const code = body.code.trim().toUpperCase();
      if (states.some((s) => s.code === code)) {
        await route.fulfill({ status: 409, json: { status: 409, code: 'STATE_CODE_TAKEN', title: 'Conflict', detail: 'Code exists' } });
        return;
      }
      const created: MockStateRow = { id: ++nextId, code, name: body.name.trim(), active: true };
      states.push(created);
      await route.fulfill({ status: 201, json: toStateView(created) });
      return;
    }
    await route.fallback();
  });

  await page.route('**/api/regions**', async (route) => {
    const req = route.request();
    const url = new URL(req.url());
    if (req.method() === 'GET' && url.pathname === '/api/regions') {
      const q = (url.searchParams.get('q') ?? '').toLowerCase();
      const stateId = url.searchParams.get('stateId');
      const activeParam = url.searchParams.get('active');
      const filtered = regions
        .filter((r) => !q || r.code.toLowerCase().includes(q) || r.name.toLowerCase().includes(q))
        .filter((r) => !stateId || String(r.stateId) === stateId)
        .filter((r) => activeParam === null || String(r.active) === activeParam)
        .map(toRegionView);
      await route.fulfill({
        json: { content: filtered, totalElements: filtered.length, totalPages: 1, number: 0, size: 20 },
      });
      return;
    }
    if (req.method() === 'POST' && url.pathname === '/api/regions') {
      const body = req.postDataJSON() as { code: string; name: string; stateId: number };
      const created: MockRegionRow = {
        id: ++nextId,
        code: body.code.trim().toUpperCase(),
        name: body.name.trim(),
        stateId: body.stateId,
        active: true,
      };
      regions.push(created);
      await route.fulfill({ status: 201, json: toRegionView(created) });
      return;
    }
    const deactMatch = /^\/api\/regions\/(\d+)\/deactivate$/.exec(url.pathname);
    if (req.method() === 'POST' && deactMatch) {
      const id = Number(deactMatch[1]);
      const reg = regions.find((r) => r.id === id)!;
      if (branches.some((b) => b.regionId === id && b.active)) {
        await route.fulfill({
          status: 400,
          json: { status: 400, code: 'HAS_ACTIVE_CHILDREN', title: 'Bad Request', detail: '1 active branches' },
        });
        return;
      }
      reg.active = false;
      await route.fulfill({ status: 200, json: toRegionView(reg) });
      return;
    }
    await route.fallback();
  });

  await page.route('**/api/branches**', async (route) => {
    const req = route.request();
    const url = new URL(req.url());
    if (req.method() === 'GET' && url.pathname === '/api/branches') {
      const q = (url.searchParams.get('q') ?? '').toLowerCase();
      const stateId = url.searchParams.get('stateId');
      const regionId = url.searchParams.get('regionId');
      const branchType = url.searchParams.get('branchType');
      const activeParam = url.searchParams.get('active');
      const filtered = branches
        .map(toBranchView)
        .filter(
          (b) =>
            !q ||
            b.code.toLowerCase().includes(q) ||
            b.name.toLowerCase().includes(q) ||
            (b.receiptPrefix ?? '').toLowerCase().includes(q),
        )
        .filter((b) => !stateId || String(b.stateId) === stateId)
        .filter((b) => !regionId || String(b.regionId) === regionId)
        .filter((b) => !branchType || b.branchType === branchType)
        .filter((b) => activeParam === null || String(b.active) === activeParam);
      await route.fulfill({
        json: { content: filtered, totalElements: filtered.length, totalPages: 1, number: 0, size: 20 },
      });
      return;
    }
    if (req.method() === 'POST' && url.pathname === '/api/branches') {
      const body = req.postDataJSON() as {
        code: string;
        name: string;
        regionId: number;
        branchType: 'BUSINESS' | 'GROUP' | 'BOTH';
        address: string | null;
        phone: string | null;
        receiptPrefix: string | null;
      };
      const code = body.code.trim().toUpperCase();
      if (branches.some((b) => b.code === code)) {
        await route.fulfill({
          status: 409,
          json: { status: 409, code: 'BRANCH_CODE_TAKEN', title: 'Conflict', detail: 'Code taken' },
        });
        return;
      }
      const created: MockBranchRow = {
        id: ++nextId,
        code,
        name: body.name.trim(),
        branchType: body.branchType,
        regionId: body.regionId,
        address: body.address,
        phone: body.phone,
        receiptPrefix: body.receiptPrefix ? body.receiptPrefix.trim().toUpperCase() : null,
        active: true,
        activeUsers: 1,
      };
      branches.push(created);
      await route.fulfill({ status: 201, json: toBranchView(created) });
      return;
    }
    const deactMatch = /^\/api\/branches\/(\d+)\/deactivate$/.exec(url.pathname);
    if (req.method() === 'POST' && deactMatch) {
      const id = Number(deactMatch[1]);
      const br = branches.find((b) => b.id === id)!;
      br.active = false;
      await route.fulfill({ status: 200, json: toBranchView(br) });
      return;
    }
    await route.fallback();
  });

  await page.route('**/api/users**', async (route) => {
    await route.fulfill({
      json: {
        content: [
          {
            id: 7,
            username: 'asha.patel',
            displayName: 'Asha Patel',
            employeeCode: 'EMP-0007',
            designation: 'Manager',
            roleNames: ['Administrator'],
            primaryBranchName: 'Lakeview',
            active: true,
            lastLoginAt: null,
          },
        ],
        totalElements: 1,
        totalPages: 1,
        number: 0,
        size: 50,
      },
    });
  });
}

test.describe('T-23 Locations screen', () => {
  test('P1–P4: menu navigation and create state, region, branch', async ({ page }) => {
    await seedLocationSession(page, ADMIN_ACTIONS, [103]);
    await installMockLocationsBackend(page);

    // P1: open menu -> Locations under Administration -> /app/locations?tab=branches
    await page.goto('/app/home');
    const drawer = page.getByTestId('desktop-drawer');
    await drawer.getByRole('button', { name: 'Administration' }).click();
    await drawer.getByRole('button', { name: 'Locations' }).click();
    await expect(page).toHaveURL(/\/app\/locations\?tab=branches$/);
    await expect(page.getByRole('heading', { name: 'Locations' })).toBeVisible();

    // P2: States tab -> add TS1 "Test State North"
    await page.getByRole('tab', { name: 'States' }).click();
    await page.getByRole('button', { name: 'Add state' }).click();
    let dialog = page.getByRole('dialog');
    await dialog.getByLabel(/Code/i).fill('ts1');
    await dialog.getByLabel(/Name/i).fill('Test State North');
    await dialog.getByRole('button', { name: 'Save' }).click();
    await expect(page.getByRole('cell', { name: 'TS1' })).toBeVisible();
    await expect(page.getByRole('cell', { name: 'Test State North' })).toBeVisible();

    // P3: Regions tab -> add RG01 "Central"
    await page.getByRole('tab', { name: 'Regions' }).click();
    await page.getByRole('button', { name: 'Add region' }).click();
    dialog = page.getByRole('dialog');
    await dialog.getByLabel(/Code/i).fill('rg01');
    await dialog.getByLabel(/Name/i).fill('Central');
    await dialog.getByLabel('State', { exact: true }).click();
    await page.getByRole('option', { name: 'Test State North' }).click();
    await dialog.getByRole('button', { name: 'Save' }).click();
    await expect(page.getByRole('cell', { name: 'RG01' })).toBeVisible();
    await expect(page.getByRole('cell', { name: 'Central' })).toBeVisible();

    // P4: Branches tab -> add b901 "Lakeview", prefix lkv
    await page.getByRole('tab', { name: 'Branches' }).click();
    await page.getByRole('button', { name: 'Add branch' }).click();
    dialog = page.getByRole('dialog');
    await dialog.getByLabel(/Code/i).fill('b901');
    await dialog.getByLabel(/Name/i).fill('Lakeview');
    await dialog.getByLabel('Region', { exact: true }).click();
    await page.getByRole('option', { name: 'Central' }).click();
    await dialog.getByLabel(/Phone/i).fill('90000 00014');
    await dialog.getByLabel(/Receipt prefix/i).fill('lkv');
    await dialog.getByRole('radio', { name: 'Both' }).check();
    await expect(dialog.getByLabel(/Code/i)).toHaveValue('B901');
    await expect(dialog.getByLabel(/Receipt prefix/i)).toHaveValue('LKV');
    const createRequest = page.waitForRequest(
      (r) => r.method() === 'POST' && new URL(r.url()).pathname === '/api/branches',
    );
    await dialog.getByRole('button', { name: 'Save' }).click();
    const sent = (await createRequest).postDataJSON() as {
      code: string;
      receiptPrefix: string | null;
      branchType: string;
    };
    expect(sent.code).toBe('B901');
    expect(sent.receiptPrefix).toBe('LKV');
    expect(sent.branchType).toBe('BOTH');
    await expect(page.getByRole('cell', { name: 'B901' })).toBeVisible();
    await expect(page.getByRole('cell', { name: 'Both' })).toBeVisible();
  });

  test('P5–P6: duplicate branch code and branch view/edit with users panel', async ({ page }) => {
    await seedLocationSession(page, ADMIN_ACTIONS, [103]);
    await installMockLocationsBackend(page, {
      states: [{ id: 101, code: 'TS1', name: 'Test State North', active: true }],
      regions: [{ id: 102, code: 'RG01', name: 'Central', stateId: 101, active: true }],
      branches: [
        {
          id: 103,
          code: 'B901',
          name: 'Lakeview',
          branchType: 'BOTH',
          regionId: 102,
          address: null,
          phone: '9000000014',
          receiptPrefix: 'LKV',
          active: true,
          activeUsers: 1,
        },
      ],
    });

    await page.goto('/app/locations?tab=branches');

    // P5: duplicate branch code -> error under Code
    await page.getByRole('button', { name: 'Add branch' }).click();
    let dialog = page.getByRole('dialog');
    await dialog.getByLabel(/Code/i).fill('B901');
    await dialog.getByLabel(/Name/i).fill('Duplicate');
    await dialog.getByLabel('Region', { exact: true }).click();
    await page.getByRole('option', { name: 'Central' }).click();
    await dialog.getByRole('button', { name: 'Save' }).click();
    await expect(dialog.getByText('This code is already used.')).toBeVisible();
    await dialog.getByRole('button', { name: 'Cancel' }).click();

    // P6: open branch view -> users panel -> Edit -> Code read-only with hint
    await page.getByRole('cell', { name: 'B901' }).click();
    dialog = page.getByRole('dialog');
    await expect(dialog.getByText('Users in this branch')).toBeVisible();
    await expect(dialog.getByText('Asha Patel')).toBeVisible();
    await dialog.getByRole('button', { name: 'Edit' }).click();
    await expect(dialog.getByLabel(/Code/i)).toBeDisabled();
    await expect(dialog.getByText('Codes cannot be changed')).toBeVisible();
  });

  test('P7–P8: region child deactivation guard and branch deactivation with sign-out warning', async ({
    page,
  }) => {
    await seedLocationSession(page, ADMIN_ACTIONS, [103]);
    await installMockLocationsBackend(page, {
      states: [{ id: 101, code: 'TS1', name: 'Test State North', active: true }],
      regions: [{ id: 102, code: 'RG01', name: 'Central', stateId: 101, active: true }],
      branches: [
        {
          id: 103,
          code: 'B901',
          name: 'Lakeview',
          branchType: 'BOTH',
          regionId: 102,
          address: null,
          phone: '9000000014',
          receiptPrefix: 'LKV',
          active: true,
          activeUsers: 1,
        },
      ],
    });

    // P7: Regions tab -> deactivate Central while branch active -> warning + server error if forced
    await page.goto('/app/locations?tab=regions');
    await page.getByRole('cell', { name: 'Central' }).click();
    let dialog = page.getByRole('dialog');
    await dialog.getByRole('button', { name: 'Edit' }).click();
    await dialog.getByRole('button', { name: 'Deactivate' }).click();
    await expect(page.getByText('Branches must be deactivated first.')).toBeVisible();
    await page.getByRole('dialog').last().getByRole('button', { name: 'Deactivate' }).click();
    await expect(dialog.getByText('Deactivate active child locations first.')).toBeVisible();
    await dialog.getByRole('button', { name: 'Cancel' }).click();

    // P8: Deactivate branch -> user sign-out + self warning -> Inactive -> Active filter hides it
    await page.getByRole('tab', { name: 'Branches' }).click();
    await page.getByRole('cell', { name: 'B901' }).click();
    dialog = page.getByRole('dialog');
    await dialog.getByRole('button', { name: 'Edit' }).click();
    await dialog.getByRole('button', { name: 'Deactivate' }).click();
    await expect(page.getByText(/1 users work in this branch/i)).toBeVisible();
    await expect(page.getByText(/You will be signed out too\./i)).toBeVisible();
    await page.getByRole('dialog').last().getByRole('button', { name: 'Deactivate' }).click();
    await expect(page.getByRole('cell', { name: 'Inactive' })).toBeVisible();
    await page.getByLabel('Status', { exact: true }).click();
    await page.getByRole('option', { name: 'Active', exact: true }).click();
    await expect(page.getByRole('cell', { name: 'B901' })).toHaveCount(0);
  });

  test('P9: cascading state -> region filters and branchType kept in URL', async ({ page }) => {
    await seedLocationSession(page, ADMIN_ACTIONS);
    await installMockLocationsBackend(page, {
      states: [
        { id: 1, code: 'TS1', name: 'North State', active: true },
        { id: 2, code: 'TS2', name: 'South State', active: true },
      ],
      regions: [
        { id: 10, code: 'RG01', name: 'Central', stateId: 1, active: true },
        { id: 20, code: 'RG02', name: 'Coastal', stateId: 2, active: true },
      ],
      branches: [
        {
          id: 101,
          code: 'B901',
          name: 'Lakeview',
          branchType: 'GROUP',
          regionId: 10,
          address: null,
          phone: null,
          receiptPrefix: null,
          active: true,
          activeUsers: 0,
        },
        {
          id: 102,
          code: 'B902',
          name: 'Harbour',
          branchType: 'BUSINESS',
          regionId: 20,
          address: null,
          phone: null,
          receiptPrefix: null,
          active: true,
          activeUsers: 0,
        },
      ],
    });

    await page.goto('/app/locations?tab=branches');
    await page.getByLabel('State', { exact: true }).click();
    await page.getByRole('option', { name: 'North State' }).click();

    await page.getByLabel('Region', { exact: true }).click();
    await expect(page.getByRole('option', { name: 'Central' })).toBeVisible();
    await expect(page.getByRole('option', { name: 'Coastal' })).toHaveCount(0);
    await page.getByRole('option', { name: 'Central' }).click();

    await page.getByLabel('Branch type', { exact: true }).click();
    await page.getByRole('option', { name: 'Group' }).click();

    await expect(page).toHaveURL(/stateId=1/);
    await expect(page).toHaveURL(/regionId=10/);
    await expect(page).toHaveURL(/branchType=GROUP/);
    await expect(page.getByRole('cell', { name: 'B901' })).toBeVisible();
    await expect(page.getByRole('cell', { name: 'B902' })).toHaveCount(0);
  });

  test('P10 & P11: view-only user sees no edit buttons; user without location.view is denied', async ({
    page,
  }) => {
    await seedLocationSession(page, ['home.view', 'location.view']);
    await installMockLocationsBackend(page, {
      states: [{ id: 1, code: 'TS1', name: 'North State', active: true }],
      regions: [{ id: 10, code: 'RG01', name: 'Central', stateId: 1, active: true }],
      branches: [
        {
          id: 101,
          code: 'B901',
          name: 'Lakeview',
          branchType: 'BOTH',
          regionId: 10,
          address: null,
          phone: null,
          receiptPrefix: null,
          active: true,
          activeUsers: 0,
        },
      ],
    });

    await page.goto('/app/locations?tab=branches');
    await expect(page.getByRole('cell', { name: 'B901' })).toBeVisible();
    await expect(page.getByRole('button', { name: 'Add branch' })).toHaveCount(0);
    await page.getByRole('cell', { name: 'B901' }).click();
    await expect(page.getByRole('button', { name: 'Edit' })).toHaveCount(0);

    // P11: user without location.view
    await seedLocationSession(page, ['home.view']);
    await page.goto('/app/locations');
    await expect(page).toHaveURL(/\/unauthorized/);
    await expect(page.getByRole('button', { name: 'Locations' })).toHaveCount(0);
  });

  test('P12: phone viewport opens Locations via More without bottom-bar shortcut', async ({
    page,
  }) => {
    await page.setViewportSize({ width: 390, height: 844 });
    await seedLocationSession(page, ADMIN_ACTIONS);
    await installMockLocationsBackend(page, {
      states: [{ id: 1, code: 'TS1', name: 'North State', active: true }],
      regions: [{ id: 10, code: 'RG01', name: 'Central', stateId: 1, active: true }],
      branches: [
        {
          id: 101,
          code: 'B901',
          name: 'Lakeview',
          branchType: 'BOTH',
          regionId: 10,
          address: null,
          phone: null,
          receiptPrefix: null,
          active: true,
          activeUsers: 0,
        },
      ],
    });

    await page.goto('/app/home');
    const bottomBar = page.getByTestId('mobile-bottom-bar');
    await expect(bottomBar.getByRole('button', { name: 'Locations' })).toHaveCount(0);
    await bottomBar.getByRole('button', { name: 'More' }).click();
    const sheet = page.getByTestId('more-sheet');
    await sheet.getByRole('button', { name: 'Locations' }).click();
    await expect(page).toHaveURL(/\/app\/locations/);
    await expect(page.getByRole('cell', { name: 'B901' })).toBeVisible();

    // Table scrolls sideways on a phone instead of squeezing the columns.
    const tableBox = page.locator('.MuiTableContainer-root').first();
    const overflow = await tableBox.evaluate((el) => ({
      scroll: el.scrollWidth,
      client: el.clientWidth,
      overflowX: getComputedStyle(el).overflowX,
    }));
    expect(overflow.overflowX).toBe('auto');
    expect(overflow.scroll).toBeGreaterThan(overflow.client);
  });
});
