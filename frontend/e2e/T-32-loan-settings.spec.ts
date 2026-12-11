import { expect, test, type Page } from '@playwright/test';

const SESSION_STORAGE_KEY = 'sn.session';

const ALL_SETTINGS_ACTIONS = [
  'home.view',
  'settings.view',
  'settings.product.edit',
  'settings.app.edit',
  'settings.calendar.edit',
  'settings.lookup.edit',
  'settings.history.view',
];

function makeProduct(overrides: Partial<Record<string, unknown>> = {}) {
  return {
    id: 1,
    loanType: 'BUSINESS',
    code: 'BL-STD',
    name: 'Business loan (standard)',
    description: null,
    interestRate: 1.5,
    rateBasis: 'MONTHLY',
    interestMethod: 'FLAT',
    allowedFrequencies: ['DAILY'],
    minAmount: 1,
    maxAmount: 300000,
    processingFeePercent: 5,
    feeGstPercent: null,
    graceDays: 0,
    overdueAfterDays: 1,
    npaAfterDays: 90,
    backdateLimitDays: 0,
    maxActiveLoansPerPerson: 1,
    skipSundays: false,
    skipHolidays: false,
    allowRateOverride: true,
    effectiveFrom: '2026-04-01',
    isDefault: true,
    active: true,
    version: 0,
    penalty: {
      ruleType: 'MONTHLY_FLAT',
      amount: 500,
      graceDays: 0,
      capAmount: null,
      capPercentOfEmi: null,
      stopAtEndDate: false,
      slabs: [],
    },
    ranges: [
      { minAmount: 1, maxAmount: 100000, tenuresMonths: [12] },
      { minAmount: 100001, maxAmount: 300000, tenuresMonths: [12, 15] },
    ],
    documents: [],
    updatedAt: '2026-12-07T10:00:00',
    updatedByName: 'System',
    ...overrides,
  };
}

async function seedSession(page: Page, actions: string[] = ALL_SETTINGS_ACTIONS) {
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
    if (actions.includes('settings.view')) {
      items.push({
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

async function mockBaseApis(page: Page) {
  const products = [makeProduct()];
  const holidays: Array<{ id: number; date: string; name: string; stateId: null; stateName: null }> = [];
  let nextHolidayId = 1;

  await page.route('**/api/settings/products**', async (route) => {
    const req = route.request();
    const url = req.url();
    if (req.method() === 'GET' && /\/api\/settings\/products(\?|$)/.test(url)) {
      await route.fulfill({ json: products });
      return;
    }
    if (req.method() === 'POST') {
      const body = req.postDataJSON() as Record<string, unknown>;
      const created = makeProduct({
        id: products.length + 1,
        code: body.code,
        name: body.name,
        interestRate: Number(body.interestRate),
        minAmount: Number(body.minAmount),
        maxAmount: Number(body.maxAmount),
        isDefault: Boolean(body.isDefault),
      });
      products.push(created);
      await route.fulfill({ status: 201, json: created });
      return;
    }
    if (req.method() === 'PUT') {
      const body = req.postDataJSON() as Record<string, unknown>;
      const updated = makeProduct({ ...body, id: 1 });
      products[0] = updated;
      await route.fulfill({ json: updated });
      return;
    }
    await route.fulfill({ status: 404, json: {} });
  });

  await page.route('**/api/settings/app', async (route) => {
    await route.fulfill({
      json: [
        {
          key: 'cash.limit_per_agent',
          value: '0.00',
          valueType: 'DECIMAL',
          nullable: false,
          description: 'Cash limit',
          version: 0,
        },
      ],
    });
  });

  await page.route('**/api/settings/holidays**', async (route) => {
    const req = route.request();
    if (req.method() === 'GET') {
      await route.fulfill({ json: holidays });
      return;
    }
    if (req.method() === 'POST') {
      const body = req.postDataJSON() as { date: string; name: string };
      if (holidays.some((h) => h.date === body.date)) {
        await route.fulfill({
          status: 409,
          contentType: 'application/problem+json',
          json: {
            type: 'about:blank',
            title: 'Conflict',
            status: 409,
            detail: 'Holiday already exists',
            code: 'CONFLICT',
            requestId: 'req-dup',
          },
        });
        return;
      }
      const created = { id: nextHolidayId++, date: body.date, name: body.name, stateId: null, stateName: null };
      holidays.push(created);
      await route.fulfill({ status: 201, json: created });
      return;
    }
    await route.fulfill({ status: 204 });
  });

  await page.route('**/api/settings/financial-years**', async (route) => {
    await route.fulfill({
      json: [
        { id: 1, code: '26-27', startDate: '2026-04-01', endDate: '2027-03-31', currentYear: true },
      ],
    });
  });

  await page.route('**/api/settings/lookups**', async (route) => {
    await route.fulfill({
      json: [
        {
          id: 1,
          code: 'BUSINESS_TYPE',
          name: 'Business type',
          editable: true,
          values: [{ id: 1, code: 'RETAIL', label: 'Retail', sortOrder: 1, active: true, version: 0 }],
        },
        {
          id: 2,
          code: 'PAYMENT_MODE',
          name: 'Payment mode',
          editable: false,
          values: [{ id: 2, code: 'CASH', label: 'Cash', sortOrder: 1, active: true, version: 0 }],
        },
        {
          id: 3,
          code: 'FILE_TYPE',
          name: 'Document types',
          editable: true,
          values: [
            { id: 3, code: 'AADHAAR', label: 'Aadhaar', sortOrder: 1, active: true, version: 0 },
            { id: 4, code: 'SHOP_FRONT', label: 'Shop front photo', sortOrder: 2, active: true, version: 0 },
          ],
        },
      ],
    });
  });

  await page.route('**/api/pipeline/stages**', async (route) => {
    await route.fulfill({
      json: [
        { code: 'APPLY', name: 'Application', sortOrder: 10, sendBackBarrier: false, permissionCode: 'pipeline.apply.act' },
        { code: 'SHOP_VERIFICATION', name: 'Shop verification', sortOrder: 50, sendBackBarrier: false, permissionCode: 'pipeline.shop_verification.act' },
      ],
    });
  });

  await page.route('**/api/settings/history**', async (route) => {
    await route.fulfill({
      json: { content: [], totalElements: 0, totalPages: 0, number: 0, size: 20 },
    });
  });
}

test.describe('T-32 Loan Settings UI', () => {
  test('P1: lists Business loan (standard) with Default chip, rate, and ₹3,00,000 max', async ({
    page,
  }) => {
    await seedSession(page);
    await mockBaseApis(page);

    await page.goto('/app/settings/loan');
    await expect(page.getByText('Business loan (standard)')).toBeVisible();
    await expect(page.getByText('Default')).toBeVisible();
    await expect(page.getByText('1.5 % / month')).toBeVisible();
    await expect(page.getByText('₹1 – ₹3,00,000')).toBeVisible();
  });

  test('P2: inline gap error on range row 2 disables Save', async ({ page }) => {
    await seedSession(page);
    await mockBaseApis(page);

    await page.goto('/app/settings/loan');
    await page.getByRole('button', { name: 'Edit' }).click();

    await page.getByTestId('range-1-min').fill('100002');
    await expect(page.getByTestId('range-row-1')).toContainText('Gap or overlap after previous row');
    await expect(page.getByRole('button', { name: 'Save' })).toBeDisabled();
  });

  test('P3: add product sends amounts as strings with no loanType or userId', async ({ page }) => {
    await seedSession(page);
    await mockBaseApis(page);

    await page.goto('/app/settings/loan');
    await page.getByRole('button', { name: 'Add product' }).click();

    const dialog = page.getByRole('dialog');
    await dialog.getByLabel('Code').fill('BL-GOLD');
    await dialog.getByLabel('Name').fill('Business gold');
    await dialog.getByLabel('Amount (₹)', { exact: true }).fill('300');

    // Add a document checklist row via dropdowns
    await dialog.getByRole('button', { name: 'Add row' }).last().click();
    await dialog.getByTestId('doc-0-stage').click();
    await page.getByRole('option', { name: 'Shop verification (SHOP_VERIFICATION)' }).click();
    await dialog.getByTestId('doc-0-type').click();
    await page.getByRole('option', { name: 'Shop front photo (SHOP_FRONT)' }).click();

    const [postReq] = await Promise.all([
      page.waitForRequest(
        (req) => req.url().endsWith('/api/settings/products') && req.method() === 'POST',
      ),
      dialog.getByRole('button', { name: 'Save' }).click(),
    ]);
    const capturedPost = postReq.postDataJSON() as Record<string, unknown>;

    await expect(dialog).toBeHidden();
    await expect(page.getByText('Business gold')).toBeVisible();
    expect(typeof capturedPost.minAmount).toBe('string');
    expect(typeof capturedPost.maxAmount).toBe('string');
    expect(typeof capturedPost.interestRate).toBe('string');
    expect(capturedPost).not.toHaveProperty('loanType');
    expect(capturedPost).not.toHaveProperty('userId');
    expect(capturedPost.documents).toEqual([
      {
        stageCode: 'SHOP_VERIFICATION',
        documentType: 'SHOP_FRONT',
        appliesTo: 'APPLICANT',
        mandatory: true,
      },
    ]);
  });

  test('P4: edit penalty to PER_DAY_SLAB with 3 slabs sends slabs in PUT body', async ({ page }) => {
    await seedSession(page);
    await mockBaseApis(page);

    await page.goto('/app/settings/loan');
    await page.getByRole('button', { name: 'Edit' }).click();

    const dialog = page.getByRole('dialog');
    await dialog.getByText('MONTHLY_FLAT').click();
    await page.getByRole('option', { name: 'PER_DAY_SLAB' }).click();

    const addButtons = dialog.getByRole('button', { name: 'Add row' });
    // Second "Add row" button belongs to Penalty section
    await addButtons.nth(1).click();
    await addButtons.nth(1).click();
    await addButtons.nth(1).click();

    await dialog.getByTestId('slab-0-from').fill('1');
    await dialog.getByTestId('slab-0-to').fill('7');
    await dialog.getByTestId('slab-0-per-day').fill('5');

    await dialog.getByTestId('slab-1-from').fill('8');
    await dialog.getByTestId('slab-1-to').fill('30');
    await dialog.getByTestId('slab-1-per-day').fill('10');

    await dialog.getByTestId('slab-2-from').fill('31');
    await dialog.getByTestId('slab-2-flat').fill('300');

    const [putReq] = await Promise.all([
      page.waitForRequest(
        (req) => /\/api\/settings\/products\/\d+$/.test(req.url()) && req.method() === 'PUT',
      ),
      dialog.getByRole('button', { name: 'Save' }).click(),
    ]);
    await expect(dialog).toBeHidden();

    const capturedPut = putReq.postDataJSON() as {
      penalty: { ruleType: string; slabs: unknown[] };
    };
    expect(capturedPut.penalty.ruleType).toBe('PER_DAY_SLAB');
    expect(capturedPut.penalty.slabs).toEqual([
      { fromDay: 1, toDay: 7, amountPerDay: '5', flatAmount: null },
      { fromDay: 8, toDay: 30, amountPerDay: '10', flatAmount: null },
      { fromDay: 31, toDay: null, amountPerDay: null, flatAmount: '300' },
    ]);
  });

  test('P10: a 409 on save reloads the form from the server and the retry carries the new version', async ({
    page,
  }) => {
    await seedSession(page);
    await mockBaseApis(page);

    // Another admin renamed the product and bumped the version meanwhile
    const fresh = makeProduct({ name: 'Business loan (renamed by Ravi)', version: 1 });
    let putCount = 0;
    await page.route('**/api/settings/products/1', async (route) => {
      const req = route.request();
      if (req.method() === 'GET') {
        await route.fulfill({ json: fresh });
        return;
      }
      if (req.method() === 'PUT') {
        putCount += 1;
        if (putCount === 1) {
          await route.fulfill({
            status: 409,
            contentType: 'application/problem+json',
            json: { status: 409, code: 'CONFLICT', detail: 'Product has changed; reload and try again' },
          });
          return;
        }
        await route.fulfill({ json: makeProduct({ ...(req.postDataJSON() as object), id: 1, version: 2 }) });
        return;
      }
      await route.fallback();
    });

    await page.goto('/app/settings/loan');
    await page.getByRole('button', { name: 'Edit' }).click();
    const dialog = page.getByRole('dialog');
    await dialog.getByLabel('Name').fill('My stale edit');
    await dialog.getByRole('button', { name: 'Save' }).click();

    // Form reloaded: banner shown, stale value gone, server value in the field (spec §10)
    await expect(dialog.getByTestId('product-conflict-notice')).toBeVisible();
    await expect(dialog.getByLabel('Name')).toHaveValue('Business loan (renamed by Ravi)');

    const [retry] = await Promise.all([
      page.waitForRequest((req) => req.url().endsWith('/api/settings/products/1') && req.method() === 'PUT'),
      dialog.getByRole('button', { name: 'Save' }).click(),
    ]);
    expect((retry.postDataJSON() as { version: number }).version).toBe(1);
    await expect(dialog).toBeHidden();
  });

  test('P5: Holidays tab adds holiday and shows errors.CONFLICT banner on duplicate', async ({
    page,
  }) => {
    await seedSession(page);
    await mockBaseApis(page);

    await page.goto('/app/settings/loan');
    await page.getByRole('tab', { name: 'Holidays' }).click();

    await page.getByLabel('Date').fill('2027-01-26');
    await page.getByLabel('Holiday name').fill('Republic Day');
    await page.getByRole('button', { name: 'Add' }).click();
    await expect(page.getByText('26-01-2027')).toBeVisible();

    await page.getByLabel('Date').fill('2027-01-26');
    await page.getByLabel('Holiday name').fill('Republic Day');
    await page.getByRole('button', { name: 'Add' }).click();
    await expect(page.getByRole('alert')).toContainText(
      'This record changed or already exists. Please review and try again.',
    );
  });

  test('P6: Lists tab shows lock icon and hides Add button on PAYMENT_MODE', async ({ page }) => {
    await seedSession(page);
    await mockBaseApis(page);

    await page.goto('/app/settings/loan');
    await page.getByRole('tab', { name: 'Lists' }).click();

    await expect(page.getByTestId('lookup-lock-PAYMENT_MODE')).toBeVisible();
    await page.getByText('Payment mode').click();
    await expect(page.getByTestId('selected-lookup-lock')).toBeVisible();
    await expect(page.getByRole('button', { name: 'Add item' })).toHaveCount(0);
  });

  test('P7: user with settings.view only sees no Add/Edit buttons and no History tab', async ({
    page,
  }) => {
    await seedSession(page, ['home.view', 'settings.view']);
    await mockBaseApis(page);

    await page.goto('/app/settings/loan');
    await expect(page.getByRole('button', { name: 'Add product' })).toHaveCount(0);
    await expect(page.getByRole('button', { name: 'Edit' })).toHaveCount(0);
    await expect(page.getByRole('button', { name: 'View' })).toBeVisible();
    await expect(page.getByRole('tab', { name: 'History' })).toHaveCount(0);
  });

  test('P8: user without settings.view redirects to /unauthorized and hides menu entry', async ({
    page,
  }) => {
    await seedSession(page, ['home.view']);
    await mockBaseApis(page);

    await page.goto('/app/settings/loan');
    await expect(page).toHaveURL(/\/unauthorized$/);
    await expect(page.getByText('Loan Settings')).toHaveCount(0);
  });

  test('P9: phone viewport shows full-screen product dialog with Save visible', async ({ page }) => {
    await page.setViewportSize({ width: 390, height: 844 });
    await seedSession(page);
    await mockBaseApis(page);

    await page.goto('/app/settings/loan');
    await page.getByRole('button', { name: 'Edit' }).click();

    const dialog = page.getByRole('dialog');
    await expect(dialog).toBeVisible();
    const box = await dialog.boundingBox();
    expect(box?.width).toBeGreaterThanOrEqual(380);
    await expect(dialog.getByRole('button', { name: 'Save' })).toBeVisible();
  });
});
