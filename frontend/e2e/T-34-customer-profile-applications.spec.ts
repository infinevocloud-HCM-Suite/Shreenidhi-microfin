import { expect, test, type Page } from '@playwright/test';

const SESSION_STORAGE_KEY = 'sn.session';

async function seedSession(page: Page, actions: string[]) {
  await page.route('**/api/me/menu', (route) =>
    route.fulfill({
      json: {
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
            key: 'customers',
            kind: 'ITEM',
            labelKey: 'menu.customers',
            label: 'Customers',
            path: '/app/business/customers',
            icon: 'people',
            children: [],
          },
        ],
        phoneBar: [{ key: 'home', labelKey: 'menu.home', label: 'Home', path: '/app/home', icon: 'home' }],
        landingPath: '/app/home',
      },
    }),
  );

  await page.route('**/api/auth/me', (route) =>
    route.fulfill({
      json: {
        id: 9,
        username: 'staff.one',
        displayName: 'Staff One',
        branches: [{ id: 1, code: 'B01', name: 'Branch One' }],
      },
    }),
  );

  await page.route('**/api/me/branches**', (route) =>
    route.fulfill({
      json: {
        scope: 'ALL',
        branches: [{ id: 1, code: 'B01', name: 'Branch One', regionId: 1, branchType: 'BUSINESS' }],
      },
    }),
  );

  await page.route('**/api/locations/options', (route) =>
    route.fulfill({ json: { states: [{ id: 1, code: 'KA', name: 'Karnataka' }] } }),
  );

  await page.route('**/api/lookups/BUSINESS_TYPE', (route) =>
    route.fulfill({ json: [{ id: 1, code: 'RETAIL', label: 'Retail', active: true }] }),
  );

  const hasAppView = actions.includes('pipeline.application.view');
  await page.route('**/api/business/customers/42/profile', (route) =>
    route.fulfill({
      json: {
        customer: {
          id: 42,
          version: 0,
          customerNumber: 'B01/26-27/00042',
          branchId: 1,
          branchName: 'Branch One',
          name: 'Suresh Shetty',
          gender: 'MALE',
          maritalStatus: 'MARRIED',
          dateOfBirth: '1990-01-15',
          phone: '9876543210',
          email: null,
          address: '12 MG Road',
          district: 'Bengaluru',
          stateId: 1,
          stateName: 'Karnataka',
          pincode: '560001',
          aadhaarNumber: 'XXXX-XXXX-7779',
          panNumber: 'ABXXXXX34F',
          businessName: 'Shetty Traders',
          businessType: 'RETAIL',
          businessTypeLabel: 'Retail',
          status: 'ACTIVE',
          statusReason: null,
          needsReview: false,
          createdAt: '2026-12-20T10:00:00',
          updatedAt: null,
        },
        files: [],
        loans: [],
        applications: hasAppView
          ? [
              {
                id: 101,
                applicationNumber: 'B01/26-27/00001',
                productName: 'Business Standard',
                requestedAmount: 50000,
                currentStage: 'DOCUMENTS',
                stageStatus: 'PENDING',
                status: 'IN_PROGRESS',
                appliedOn: '2026-12-22',
              },
            ]
          : [],
        guarantees: hasAppView
          ? [
              {
                applicationId: 102,
                applicationNumber: 'B01/26-27/00002',
                borrowerName: 'Ramesh Rao',
                seqNo: 1,
                status: 'IN_PROGRESS',
                currentStage: 'DOCUMENTS',
                appliedOn: '2026-12-21',
              },
            ]
          : [],
      },
    }),
  );

  const auth = {
    status: 'authenticated',
    accessToken: 'test-token',
    user: {
      id: 9,
      username: 'staff.one',
      displayName: 'Staff One',
      workspaces: ['BUSINESS'],
      branchIds: [1],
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

test.describe('T-34 CustomerProfilePage Applications tab', () => {
  test('P1: user with pipeline.application.view sees Applications and Guarantor for rows', async ({ page }) => {
    const consoleErrors: string[] = [];
    const serverErrors: number[] = [];
    page.on('console', (msg) => {
      if (msg.type() === 'error') consoleErrors.push(msg.text());
    });
    page.on('response', (res) => {
      if (res.status() >= 500) serverErrors.push(res.status());
    });

    await seedSession(page, ['home.view', 'customer.view', 'pipeline.application.view']);
    await page.goto('/app/business/customers/42');

    const appsTab = page.getByRole('tab', { name: 'Applications' });
    await expect(appsTab).toBeVisible();
    await appsTab.click();

    await expect(page.getByText('B01/26-27/00001')).toBeVisible();
    await expect(page.getByText('DOCUMENTS', { exact: true })).toBeVisible();
    await expect(page.getByText('B01/26-27/00002')).toBeVisible();
    await expect(page.getByText('Ramesh Rao')).toBeVisible();

    expect(consoleErrors).toEqual([]);
    expect(serverErrors).toEqual([]);
  });

  test('P2: user with customer.view only does not see Applications tab; other tabs work', async ({ page }) => {
    const consoleErrors: string[] = [];
    const serverErrors: number[] = [];
    page.on('console', (msg) => {
      if (msg.type() === 'error') consoleErrors.push(msg.text());
    });
    page.on('response', (res) => {
      if (res.status() >= 500) serverErrors.push(res.status());
    });

    await seedSession(page, ['home.view', 'customer.view']);
    await page.goto('/app/business/customers/42');

    await expect(page.getByRole('tab', { name: 'Details' })).toBeVisible();
    await expect(page.getByRole('tab', { name: 'Applications' })).toHaveCount(0);

    await page.getByRole('tab', { name: 'Loans' }).click();
    await expect(page.getByText('No business loans yet')).toBeVisible();

    expect(consoleErrors).toEqual([]);
    expect(serverErrors).toEqual([]);
  });
});
