import { expect, test, type Page } from '@playwright/test';

const SESSION_STORAGE_KEY = 'sn.session';

async function seedSession(page: Page, actions: string[]) {
  await page.route('**/api/me/menu', async (route) => {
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
    if (actions.includes('customer.view')) {
      items.push({
        key: 'customers',
        kind: 'ITEM',
        labelKey: 'menu.customers',
        label: 'Customers',
        path: '/app/business/customers',
        icon: 'people',
        children: [],
      });
    }
    await route.fulfill({
      json: {
        workspace: 'BUSINESS',
        items,
        phoneBar: [{ key: 'home', labelKey: 'menu.home', label: 'Home', path: '/app/home', icon: 'home' }],
        landingPath: '/app/home',
      },
    });
  });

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
        branches: [
          { id: 1, code: 'B01', name: 'Branch One', regionId: 1, branchType: 'BUSINESS' },
          { id: 2, code: 'B02', name: 'Branch Two', regionId: 1, branchType: 'BUSINESS' },
        ],
      },
    }),
  );

  await page.route('**/api/locations/options', (route) =>
    route.fulfill({
      json: {
        states: [{ id: 1, code: 'KA', name: 'Karnataka' }],
      },
    }),
  );

  await page.route('**/api/lookups/BUSINESS_TYPE', (route) =>
    route.fulfill({
      json: [{ id: 1, code: 'RETAIL', label: 'Retail', active: true }],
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
      branchIds: [1, 2],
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

const SAMPLE_CUSTOMER = {
  id: 101,
  customerNumber: 'B01/26-27/00001',
  name: 'Ramesh Kumar',
  gender: 'MALE',
  maritalStatus: 'MARRIED',
  dateOfBirth: '1990-05-10',
  phone: '9876543210',
  email: 'ramesh@example.com',
  address: '12 MG Road',
  district: 'Bengaluru',
  stateId: 1,
  stateName: 'Karnataka',
  pincode: '560001',
  aadhaarNumber: '•••• •••• 0124',
  panNumber: '••••••234F',
  businessName: 'Ramesh Kirana',
  businessType: 'RETAIL',
  businessTypeLabel: 'Retail',
  branchId: 1,
  branchName: 'Branch One',
  status: 'ACTIVE',
  statusReason: null,
  needsReview: false,
  version: 0,
  createdAt: '2026-12-17T06:00:00Z',
};

test.describe('T-33 Business Customers', () => {
  test('P1, P2, P7: list, filters, URL sync, and view-only hides write buttons', async ({ page }) => {
    await seedSession(page, ['home.view', 'customer.view']);

    const listQueries: string[] = [];
    await page.route('**/api/business/customers?*', async (route) => {
      const url = new URL(route.request().url());
      listQueries.push(url.search);
      await route.fulfill({
        json: {
          content: [
            {
              id: 101,
              customerNumber: 'B01/26-27/00001',
              name: 'Ramesh Kumar',
              phone: '9876543210',
              aadhaarNumber: '•••• •••• 0124',
              branchName: 'Branch One',
              status: 'ACTIVE',
              needsReview: false,
              activeLoans: 1,
            },
          ],
          totalElements: 1,
          totalPages: 1,
          number: 0,
          size: 20,
        },
      });
    });

    await page.route('**/api/business/customers/101/profile', (route) =>
      route.fulfill({
        json: {
          customer: SAMPLE_CUSTOMER,
          files: [
            {
              id: 55,
              fileType: 'PHOTO',
              fileTypeLabel: 'Borrower photo',
              fileName: 'photo.png',
              contentType: 'image/png',
              sizeBytes: 1200,
              uploadedAt: '2026-12-17T06:10:00Z',
              uploadedByName: 'Staff One',
              active: true,
              removedAt: null,
              removeReason: null,
            },
          ],
          loans: [],
        },
      }),
    );

    await page.goto('/app/home');
    await page.getByText('Customers', { exact: true }).first().click();
    await expect(page).toHaveURL(/\/app\/business\/customers/);
    await expect(page.getByText('B01/26-27/00001')).toBeVisible();
    await expect(page.getByText('•••• •••• 0124')).toBeVisible();
    // P1: status chip and paging
    await expect(page.getByRole('cell', { name: 'Active' })).toBeVisible();
    await expect(page.getByText('1–1 of 1')).toBeVisible();

    // P7: no Add button for view-only on list
    await expect(page.getByRole('button', { name: 'Add customer' })).toHaveCount(0);

    // P2: search + branch + status filters update URL and query
    await page.getByLabel('Search by name, number, phone, or Aadhaar').fill('Ramesh');
    await page.getByLabel('Branch').click();
    await page.getByRole('option', { name: 'Branch Two' }).click();
    await page.getByLabel('Status').click();
    await page.getByRole('option', { name: 'Blacklisted' }).click();

    await expect(page).toHaveURL(/q=Ramesh/);
    await expect(page).toHaveURL(/branchId=2/);
    await expect(page).toHaveURL(/status=BLACKLISTED/);
    await expect.poll(() =>
      listQueries.some(
        (q) => q.includes('q=Ramesh') && q.includes('branchId=2') && q.includes('status=BLACKLISTED'),
      ),
    ).toBe(true);

    // P7: open profile with customer.view only -> no write buttons
    await page.goto('/app/business/customers/101');
    await expect(page.getByRole('heading', { name: 'Ramesh Kumar' })).toBeVisible();
    await expect(page.getByRole('button', { name: 'Edit details' })).toHaveCount(0);
    await expect(page.getByRole('button', { name: 'Change identity details' })).toHaveCount(0);
    await expect(page.getByRole('button', { name: 'Change status' })).toHaveCount(0);
    await page.getByRole('tab', { name: 'Documents' }).click();
    await expect(page.getByText('photo.png')).toBeVisible();
    await expect(page.getByRole('button', { name: 'Upload file' })).toHaveCount(0);
    await expect(page.getByRole('button', { name: 'Remove' })).toHaveCount(0);
  });

  test('P3, P4, P5, P6: create customer validation, lookup warning, and 409 phone error', async ({ page }) => {
    await seedSession(page, ['home.view', 'customer.view', 'customer.create']);

    let listRows: Array<Record<string, unknown>> = [];
    await page.route('**/api/business/customers?*', (route) =>
      route.fulfill({
        json: {
          content: listRows,
          totalElements: listRows.length,
          totalPages: listRows.length > 0 ? 1 : 0,
          number: 0,
          size: 20,
        },
      }),
    );

    let lookupMode: 'none' | 'active' | 'blacklisted' = 'none';
    await page.route('**/api/business/customers/lookup**', (route) => {
      if (lookupMode === 'none') {
        return route.fulfill({ json: { found: false, inScope: null, customer: null, customerNumber: null, branchName: null } });
      }
      return route.fulfill({
        json: {
          found: true,
          inScope: true,
          customer: {
            id: 201,
            customerNumber: 'B01/26-27/00099',
            name: 'Existing Person',
            phone: '9876543210',
            aadhaarNumber: '•••• •••• 0124',
            branchId: 1,
            branchName: 'Branch One',
            status: lookupMode === 'blacklisted' ? 'BLACKLISTED' : 'ACTIVE',
            activeLoans: 0,
            totalLoans: 0,
          },
          customerNumber: 'B01/26-27/00099',
          branchName: 'Branch One',
        },
      });
    });

    let postCalls = 0;
    const postBodies: Array<Record<string, unknown>> = [];
    await page.route('**/api/business/customers', async (route) => {
      if (route.request().method() !== 'POST') return route.fallback();
      postCalls += 1;
      postBodies.push(route.request().postDataJSON() as Record<string, unknown>);
      if (postCalls === 1) {
        return route.fulfill({
          status: 409,
          contentType: 'application/problem+json',
          json: { code: 'PHONE_IN_USE', detail: 'Phone already in use' },
        });
      }
      listRows = [
        {
          id: SAMPLE_CUSTOMER.id,
          customerNumber: SAMPLE_CUSTOMER.customerNumber,
          name: SAMPLE_CUSTOMER.name,
          phone: SAMPLE_CUSTOMER.phone,
          aadhaarNumber: SAMPLE_CUSTOMER.aadhaarNumber,
          branchName: SAMPLE_CUSTOMER.branchName,
          status: SAMPLE_CUSTOMER.status,
          needsReview: false,
          activeLoans: 0,
        },
      ];
      return route.fulfill({ status: 201, json: SAMPLE_CUSTOMER });
    });

    await page.goto('/app/business/customers');
    await page.getByRole('button', { name: 'Add customer' }).click();

    const dialog = page.getByRole('dialog');
    // P4: invalid Aadhaar check digit & phone starting with 5
    await dialog.getByLabel('Aadhaar number').fill('234567890125');
    await dialog.getByLabel('Aadhaar number').blur();
    await expect(dialog.getByText('Check the Aadhaar number; it is not valid')).toBeVisible();

    await dialog.getByLabel('Mobile number').fill('5876543210');
    await dialog.getByLabel('Mobile number').blur();
    await expect(dialog.getByText(/10-digit mobile number/)).toBeVisible();
    await expect(dialog.getByRole('button', { name: 'Save' })).toBeDisabled();

    // P5: lookup hit (ACTIVE then BLACKLISTED)
    lookupMode = 'active';
    await dialog.getByLabel('Aadhaar number').fill('2345 6789 0124');
    await dialog.getByLabel('Aadhaar number').blur();
    await expect(dialog.getByText(/Already a customer: B01\/26-27\/00099/)).toBeVisible();
    await expect(dialog.getByRole('link', { name: 'Open profile' })).toBeVisible();
    await expect(dialog.getByRole('button', { name: 'Save' })).toBeDisabled();

    lookupMode = 'blacklisted';
    await dialog.getByLabel('Aadhaar number').focus();
    await dialog.getByLabel('Aadhaar number').blur();
    await expect(dialog.getByText(/BLACKLISTED/)).toBeVisible();

    // Clear lookup hit & fill valid form -> P6 (409 PHONE_IN_USE) then P3 (201)
    lookupMode = 'none';
    await dialog.getByLabel('Aadhaar number').focus();
    await dialog.getByLabel('Aadhaar number').blur();
    await dialog.getByLabel('Home branch').click();
    await page.getByRole('option', { name: 'Branch One' }).click();
    await dialog.getByLabel('Full name').fill('Ramesh Kumar');
    await dialog.getByLabel('Gender').click();
    await page.getByRole('option', { name: 'Male', exact: true }).click();
    await dialog.getByLabel('Marital status').click();
    await page.getByRole('option', { name: 'Married' }).click();
    await dialog.getByLabel('Date of birth').fill('1990-05-10');
    await dialog.getByLabel('PAN number').fill('abcde1234f');
    await dialog.getByLabel('Mobile number').fill('+91 98765-43210');
    await dialog.getByLabel('Address').fill('12 MG Road');
    await dialog.getByLabel('District').fill('Bengaluru');
    await dialog.getByLabel('State').click();
    await page.getByRole('option', { name: 'Karnataka' }).click();
    await dialog.getByLabel('Pincode').fill('560 001');

    // First save -> 409 PHONE_IN_USE
    await dialog.getByRole('button', { name: 'Save' }).click();
    await expect(dialog.getByText('Mobile number already in use by another customer')).toBeVisible();

    // Second save -> 201 and new row appears in list
    await dialog.getByRole('button', { name: 'Save' }).click();
    await expect(page.getByText('Customer created')).toBeVisible();
    await expect(page.getByRole('cell', { name: 'Ramesh Kumar' })).toBeVisible();
    const lastPostBody = postBodies[postBodies.length - 1];
    expect(lastPostBody?.aadhaarNumber).toBe('234567890124');
    expect(lastPostBody?.phone).toBe('9876543210');
    expect(lastPostBody?.panNumber).toBe('ABCDE1234F');
    expect(lastPostBody?.pincode).toBe('560001');
  });

  test('P8, P9, P10, P11, P12: profile tabs, identity, status, files, loans, full ID', async ({ page }) => {
    await seedSession(page, [
      'home.view',
      'customer.view',
      'customer.edit',
      'customer.edit_identity',
      'customer.status',
      'customer.view_full_id',
    ]);

    const fullCustomer = {
      ...SAMPLE_CUSTOMER,
      aadhaarNumber: '234567890124',
      panNumber: 'ABCDE1234F',
    };
    const fileRow: {
      id: number;
      fileType: string;
      fileTypeLabel: string;
      fileName: string;
      contentType: string;
      sizeBytes: number;
      uploadedAt: string;
      uploadedByName: string;
      active: boolean;
      removedAt: string | null;
      removeReason: string | null;
    } = {
      id: 55,
      fileType: 'PHOTO',
      fileTypeLabel: 'Borrower photo',
      fileName: 'photo.png',
      contentType: 'image/png',
      sizeBytes: 1200,
      uploadedAt: '2026-12-17T06:10:00Z',
      uploadedByName: 'Staff One',
      active: true,
      removedAt: null,
      removeReason: null,
    };
    let filesState = [fileRow];

    await page.route('**/api/business/customers/101/profile', (route) =>
      route.fulfill({
        json: {
          customer: fullCustomer,
          files: [],
          loans: [
            {
              loanId: 77,
              loanNumber: 'B01/26-27/00001',
              branchName: 'Branch One',
              status: 'ACTIVE',
              principal: 50000,
              disbursedOn: '2026-01-15',
              endDate: '2027-01-15',
              agentName: 'Agent Alpha',
              totalDue: 12500.5,
              instalmentOutstanding: 2500.0,
            },
          ],
        },
      }),
    );

    const identityBodies: Array<Record<string, unknown>> = [];
    await page.route('**/api/business/customers/101/identity', async (route) => {
      identityBodies.push(route.request().postDataJSON() as Record<string, unknown>);
      await route.fulfill({
        json: { ...fullCustomer, phone: '9876500001', version: 1 },
      });
    });

    const statusBodies: Array<Record<string, unknown>> = [];
    await page.route('**/api/business/customers/101/status', async (route) => {
      statusBodies.push(route.request().postDataJSON() as Record<string, unknown>);
      await route.fulfill({
        json: { ...fullCustomer, phone: '9876500001', status: 'BLACKLISTED', version: 2 },
      });
    });

    const uploadPayloads: string[] = [];
    let linkCalled = false;
    await page.route('**/api/business/customers/101/files**', async (route) => {
      const req = route.request();
      const url = new URL(req.url());
      if (req.method() === 'POST' && url.pathname.endsWith('/files')) {
        const buf = req.postDataBuffer();
        uploadPayloads.push(buf ? buf.toString('utf8') : '');
        filesState = [fileRow];
        return route.fulfill({ status: 201, json: fileRow });
      }
      if (req.method() === 'GET' && url.pathname.endsWith('/files')) {
        const inc = url.searchParams.get('includeRemoved') === 'true';
        return route.fulfill({ json: inc ? filesState : filesState.filter((f) => f.active) });
      }
      if (req.method() === 'GET' && url.pathname.endsWith('/link')) {
        linkCalled = true;
        return route.fulfill({
          json: {
            url: '/api/files/view?k=test',
            fileName: 'photo.png',
            contentType: 'image/png',
          },
        });
      }
      if (req.method() === 'POST' && url.pathname.endsWith('/remove')) {
        filesState = [{ ...fileRow, active: false, removeReason: 'Blurry photo' }];
        return route.fulfill({ json: filesState[0] });
      }
      return route.fallback();
    });

    await page.route('**/api/files/view**', (route) =>
      route.fulfill({ status: 200, contentType: 'image/png', body: Buffer.from([137, 80, 78, 71]) }),
    );

    await page.route('**/api/loans/77/receipts', (route) =>
      route.fulfill({
        json: [
          {
            id: 901,
            receiptNumber: 'R-001',
            receiptDate: '2026-02-15',
            amount: 1000,
            mode: 'CASH',
            status: 'POSTED',
          },
        ],
      }),
    );

    await page.goto('/app/business/customers/101');
    // P12: full Aadhaar & PAN visible
    await expect(page.getByText(/234567890124/)).toBeVisible();
    await expect(page.getByText(/ABCDE1234F/)).toBeVisible();

    // P8: identity change
    await page.getByRole('button', { name: 'Change identity details' }).click();
    const idDialog = page.getByRole('dialog');
    await idDialog.getByLabel('Mobile number').fill('9876500001');
    await idDialog.getByLabel('Reason (5–200 characters)').fill('Changed mobile SIM');
    await idDialog.getByRole('button', { name: 'Save' }).click();
    await expect(page.getByText(/9876500001/)).toBeVisible();
    expect(identityBodies[0]?.reason).toBe('Changed mobile SIM');

    // P9: status change blocked without reason, then select BLACKLISTED and save
    await page.getByRole('button', { name: 'Change status' }).click();
    const statusDialog = page.getByRole('dialog');
    await statusDialog.getByRole('button', { name: 'Save' }).click();
    await expect(statusDialog.getByText(/5 and 200/)).toBeVisible();
    await statusDialog.getByLabel('New status').click();
    await page.getByRole('option', { name: 'Blacklisted' }).click();
    await statusDialog.getByLabel('Reason (5–200 characters)').fill('Confirmed fraud case');
    await statusDialog.getByRole('button', { name: 'Save' }).click();
    await expect(page.locator('#root').getByText('Blacklisted')).toBeVisible();
    expect(statusBodies[0]).toMatchObject({ status: 'BLACKLISTED', reason: 'Confirmed fraud case' });

    // P10: Documents tab upload, preview, remove, show removed
    await page.getByRole('tab', { name: 'Documents' }).click();
    const fileInput = page.locator('input[type="file"]').first();
    await fileInput.setInputFiles({
      name: 'photo.png',
      mimeType: 'image/png',
      buffer: Buffer.from([137, 80, 78, 71, 13, 10, 26, 10]),
    });
    await page.getByRole('button', { name: 'Upload file' }).click();
    await expect(page.getByText('photo.png')).toBeVisible();
    expect(uploadPayloads[0]).toContain('name="fileType"');
    expect(uploadPayloads[0]).toContain('PHOTO');

    await page.getByRole('button', { name: 'View' }).click();
    await expect(page.getByRole('dialog')).toBeVisible();
    expect(linkCalled).toBe(true);
    await page.keyboard.press('Escape');

    await page.getByRole('button', { name: 'Remove' }).click();
    const removeDialog = page.getByRole('dialog');
    await removeDialog.getByLabel('Reason (5–200 characters)').fill('Blurry photo');
    await removeDialog.getByRole('button', { name: 'Remove' }).click();
    await expect(page.getByText('No KYC documents uploaded yet')).toBeVisible();

    await page.getByLabel('Show removed files').click();
    await expect(page.getByText('photo.png')).toBeVisible();

    // P11: Loans tab & expand receipts + money values as served
    await page.getByRole('tab', { name: 'Loans' }).click();
    await expect(page.getByRole('cell', { name: 'B01/26-27/00001' })).toBeVisible();
    await expect(page.getByRole('cell', { name: /50,000/ })).toBeVisible();
    await expect(page.getByRole('cell', { name: /12,500\.50/ })).toBeVisible();
    await page.getByRole('button', { name: 'Receipts' }).click();
    await expect(page.getByText('R-001')).toBeVisible();
  });

  test('P13: user without customer.view is redirected', async ({ page }) => {
    await seedSession(page, ['home.view']);
    await page.goto('/app/business/customers');
    await expect(page).not.toHaveURL(/\/app\/business\/customers$/);
  });
});
