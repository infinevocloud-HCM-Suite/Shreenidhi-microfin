import { expect, test, type Page } from '@playwright/test';

const SESSION_STORAGE_KEY = 'sn.session';

function makeOfferedProduct(overrides: Partial<Record<string, unknown>> = {}) {
  return {
    id: 1,
    code: 'BL-STD',
    name: 'Business loan (standard)',
    interestRate: 1.5,
    rateBasis: 'MONTHLY',
    allowedFrequencies: ['DAILY'],
    minAmount: 1,
    maxAmount: 300000,
    processingFeePercent: 5,
    feeGstPercent: null,
    allowRateOverride: true,
    isDefault: true,
    ranges: [
      { minAmount: 1, maxAmount: 100000, tenuresMonths: [12] },
      { minAmount: 100001, maxAmount: 200000, tenuresMonths: [12, 15] },
    ],
    ...overrides,
  };
}

function makeQuoteResponse(overrides: Partial<Record<string, unknown>> = {}) {
  return {
    productId: 1,
    productCode: 'BL-STD',
    principal: 100000,
    interestRate: 1.5,
    rateBasis: 'MONTHLY',
    rateSource: 'PRODUCT',
    interestMethod: 'FLAT',
    tenureMonths: 12,
    frequency: 'DAILY',
    disbursedOn: '2026-01-15',
    startDate: '2026-01-16',
    endDate: '2027-01-15',
    totalInterest: 18000,
    totalReceivable: 118000,
    instalmentCount: 365,
    instalmentAmount: 323.29,
    lastInstalmentAmount: 322.44,
    firstDueDate: '2026-01-16',
    lastDueDate: '2027-01-15',
    ...overrides,
  };
}

async function seedSession(page: Page, actions: string[] = ['home.view', 'loan.quote']) {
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
    if (actions.includes('loan.quote')) {
      items.push({
        key: 'emi-calculator',
        kind: 'ITEM',
        labelKey: 'menu.emi-calculator',
        label: 'EMI Calculator',
        path: '/app/tools/emi-calculator',
        icon: 'calculate',
        children: [],
      });
    }
    await route.fulfill({
      json: {
        workspace: 'BUSINESS',
        items,
        phoneBar: actions.includes('home.view')
          ? [{ key: 'home', labelKey: 'menu.home', label: 'Home', path: '/app/home', icon: 'home' }]
          : [],
        landingPath: actions.includes('home.view') ? '/app/home' : '/app/tools/emi-calculator',
      },
    });
  });

  const auth = {
    status: 'authenticated',
    accessToken: 'test-token',
    user: {
      id: 9,
      username: 'kiran.desai',
      displayName: 'Kiran Desai',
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

function trackUnexpectedErrors(page: Page, options: { allowStatus400?: boolean } = {}) {
  const errors: string[] = [];
  page.on('pageerror', (err) => errors.push(`pageerror: ${err.message}`));
  page.on('console', (msg) => {
    if (msg.type() === 'error') {
      const text = msg.text();
      if (options.allowStatus400 && text.includes('status of 400')) {
        return;
      }
      errors.push(`console.error: ${text}`);
    }
  });
  page.on('response', (res) => {
    if (res.status() >= 500) {
      errors.push(`http ${res.status()} ${res.url()}`);
    }
  });
  return errors;
}

test.describe('T-09 EMI Calculator', () => {
  test('P1: renders page, preselects default product, and shows EMI Calculator menu for loan.quote', async ({ page }) => {
    const unexpected = trackUnexpectedErrors(page);
    await seedSession(page, ['home.view', 'loan.quote']);
    await page.route('**/api/products', async (route) => {
      await route.fulfill({
        json: [
          makeOfferedProduct({ id: 2, code: 'BL-ALT', name: 'Alt Product', isDefault: false }),
          makeOfferedProduct({ id: 1, code: 'BL-STD', name: 'Business loan (standard)', isDefault: true }),
        ],
      });
    });

    await page.goto('/app/tools/emi-calculator');

    await expect(page.getByRole('heading', { name: 'EMI Calculator' })).toBeVisible();
    await expect(page.getByLabel('Loan product')).toContainText('Business loan (standard) (BL-STD)');
    await expect(page.getByRole('button', { name: 'EMI Calculator' })).toBeVisible();
    expect(unexpected).toEqual([]);
  });

  test('P2: redirects to /unauthorized and hides menu entry without loan.quote', async ({ page }) => {
    const unexpected = trackUnexpectedErrors(page);
    await seedSession(page, ['home.view']);

    await page.goto('/app/tools/emi-calculator');

    await expect(page).toHaveURL(/\/unauthorized$/);
    await expect(page.getByRole('button', { name: 'EMI Calculator' })).toHaveCount(0);
    expect(unexpected).toEqual([]);
  });

  test('P3: calculates debounced quote and formats daily, total, count, and last instalment', async ({ page }) => {
    const unexpected = trackUnexpectedErrors(page);
    const quotePayloads: Array<Record<string, unknown>> = [];
    await seedSession(page, ['home.view', 'loan.quote']);

    await page.route('**/api/products', async (route) => {
      await route.fulfill({ json: [makeOfferedProduct()] });
    });
    await page.route('**/api/loans/quote', async (route) => {
      const payload = route.request().postDataJSON() as Record<string, unknown>;
      quotePayloads.push(payload);
      await route.fulfill({ json: makeQuoteResponse() });
    });

    await page.goto('/app/tools/emi-calculator');
    await page.getByLabel('Loan amount (₹)').fill('100000');

    const quoteBox = page.getByTestId('quote-box');
    await expect(quoteBox).toContainText('₹323.29');
    await expect(quoteBox).toContainText('per day');
    await expect(quoteBox).toContainText('₹1,18,000.00');
    await expect(quoteBox).toContainText('365 instalments');
    await expect(quoteBox).toContainText('₹322.44');

    expect(quotePayloads).toHaveLength(1);
    expect(quotePayloads[0]).toMatchObject({ productId: 1, amount: 100000, tenureMonths: 12 });
    expect(unexpected).toEqual([]);
  });

  test('P4: ignores out-of-order stale response via sequence guard', async ({ page }) => {
    const unexpected = trackUnexpectedErrors(page);
    await seedSession(page, ['home.view', 'loan.quote']);

    await page.route('**/api/products', async (route) => {
      await route.fulfill({ json: [makeOfferedProduct()] });
    });
    await page.route('**/api/loans/quote', async (route) => {
      const payload = route.request().postDataJSON() as Record<string, unknown>;
      if (payload.amount === 100000) {
        await new Promise((resolve) => setTimeout(resolve, 650));
        await route.fulfill({ json: makeQuoteResponse({ totalReceivable: 118000, instalmentAmount: 323.29 }) });
        return;
      }
      await route.fulfill({ json: makeQuoteResponse({ principal: 150000, totalInterest: 27000, totalReceivable: 177000, instalmentAmount: 484.93, lastInstalmentAmount: 485.48 }) });
    });

    await page.goto('/app/tools/emi-calculator');
    const amountField = page.getByLabel('Loan amount (₹)');
    await amountField.fill('100000');
    await page.waitForTimeout(450); // allow first POST to fire in-flight
    await amountField.fill('150000');

    const quoteBox = page.getByTestId('quote-box');
    await expect(quoteBox).toContainText('₹1,77,000.00');
    await page.waitForTimeout(400); // even after slow first response arrives
    await expect(quoteBox).toContainText('₹1,77,000.00');
    await expect(quoteBox).not.toContainText('₹1,18,000.00');
    expect(unexpected).toEqual([]);
  });

  test('P5: displays TENURE_NOT_ALLOWED error in quote box and clears stale figures', async ({ page }) => {
    const unexpected = trackUnexpectedErrors(page, { allowStatus400: true });
    await seedSession(page, ['home.view', 'loan.quote']);

    await page.route('**/api/products', async (route) => {
      await route.fulfill({ json: [makeOfferedProduct()] });
    });
    await page.route('**/api/loans/quote', async (route) => {
      const payload = route.request().postDataJSON() as Record<string, unknown>;
      if (payload.tenureMonths === 15) {
        await route.fulfill({
          status: 400,
          contentType: 'application/problem+json',
          json: {
            status: 400,
            code: 'TENURE_NOT_ALLOWED',
            detail: 'Tenure 15 months is not allowed for this amount',
          },
        });
        return;
      }
      await route.fulfill({ json: makeQuoteResponse() });
    });

    await page.goto('/app/tools/emi-calculator');
    await page.getByLabel('Loan amount (₹)').fill('100000');
    const quoteBox = page.getByTestId('quote-box');
    await expect(quoteBox).toContainText('₹1,18,000.00');

    await page.getByLabel('Loan amount (₹)').fill('150000');
    await page.getByRole('button', { name: '15 months' }).click();

    await expect(quoteBox.getByRole('alert')).toContainText('Selected tenure is not allowed for this loan amount.');
    await expect(quoteBox).not.toContainText('₹1,18,000.00');
    expect(unexpected).toEqual([]);
  });

  test('P6: hides rate override fields when user lacks loan.rate.override even if product allows', async ({ page }) => {
    const unexpected = trackUnexpectedErrors(page);
    await seedSession(page, ['home.view', 'loan.quote']);

    await page.route('**/api/products', async (route) => {
      await route.fulfill({ json: [makeOfferedProduct({ allowRateOverride: true })] });
    });

    await page.goto('/app/tools/emi-calculator');
    await expect(page.getByRole('heading', { name: 'EMI Calculator' })).toBeVisible();
    await expect(page.getByLabel('Interest rate (%)')).toHaveCount(0);
    await expect(page.getByLabel('Rate basis')).toHaveCount(0);
    expect(unexpected).toEqual([]);
  });

  test('P7: shows rate override fields with permission and displays Custom rate badge on OVERRIDE', async ({ page }) => {
    const unexpected = trackUnexpectedErrors(page);
    const quotePayloads: Array<Record<string, unknown>> = [];
    await seedSession(page, ['home.view', 'loan.quote', 'loan.rate.override']);

    await page.route('**/api/products', async (route) => {
      await route.fulfill({ json: [makeOfferedProduct({ allowRateOverride: true })] });
    });
    await page.route('**/api/loans/quote', async (route) => {
      const payload = route.request().postDataJSON() as Record<string, unknown>;
      quotePayloads.push(payload);
      const isOverride = payload.interestRate === 2;
      await route.fulfill({
        json: makeQuoteResponse(
          isOverride
            ? { interestRate: 2, rateSource: 'OVERRIDE', totalInterest: 24000, totalReceivable: 124000 }
            : {},
        ),
      });
    });

    await page.goto('/app/tools/emi-calculator');
    await page.getByLabel('Loan amount (₹)').fill('100000');
    await expect(page.getByLabel('Interest rate (%)')).toBeVisible();
    await page.getByLabel('Interest rate (%)').fill('2');

    const quoteBox = page.getByTestId('quote-box');
    await expect(quoteBox).toContainText('Custom rate');
    await expect(quoteBox).toContainText('₹1,24,000.00');
    expect(quotePayloads[quotePayloads.length - 1]).toMatchObject({ interestRate: 2, rateBasis: 'MONTHLY' });
    expect(unexpected).toEqual([]);
  });

  test('P8: Show instalments sends includeRows=true and renders schedule rows table', async ({ page }) => {
    const unexpected = trackUnexpectedErrors(page);
    const quotePayloads: Array<Record<string, unknown>> = [];
    await seedSession(page, ['home.view', 'loan.quote']);

    await page.route('**/api/products', async (route) => {
      await route.fulfill({ json: [makeOfferedProduct()] });
    });
    await page.route('**/api/loans/quote', async (route) => {
      const payload = route.request().postDataJSON() as Record<string, unknown>;
      quotePayloads.push(payload);
      await route.fulfill({
        json: makeQuoteResponse(
          payload.includeRows
            ? {
                rows: [
                  { seqNo: 1, dueDate: '2026-01-16', principalDue: 273.97, interestDue: 49.32, amountDue: 323.29 },
                  { seqNo: 2, dueDate: '2026-01-17', principalDue: 273.97, interestDue: 49.32, amountDue: 323.29 },
                ],
              }
            : {},
        ),
      });
    });

    await page.goto('/app/tools/emi-calculator');
    await page.getByLabel('Loan amount (₹)').fill('100000');
    await expect(page.getByTestId('quote-box')).toContainText('₹1,18,000.00');

    await page.getByRole('switch', { name: 'Show instalments' }).check();

    const table = page.getByRole('table', { name: 'Show instalments' });
    await expect(table).toBeVisible();
    await expect(table.getByRole('columnheader', { name: '#' })).toBeVisible();
    await expect(table.getByRole('columnheader', { name: 'Due date' })).toBeVisible();
    const firstDataRow = table.getByRole('row').nth(1);
    await expect(firstDataRow.getByRole('cell').nth(0)).toHaveText('1');
    await expect(table).toContainText('16-01-2026');
    await expect(table).toContainText('₹273.97');
    await expect(table).toContainText('₹49.32');
    await expect(table).toContainText('₹323.29');

    expect(quotePayloads.some((p) => p.includeRows === true)).toBe(true);
    expect(unexpected).toEqual([]);
  });
});

