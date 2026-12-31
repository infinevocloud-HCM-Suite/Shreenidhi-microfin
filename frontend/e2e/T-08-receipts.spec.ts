import { expect, test, type Page } from '@playwright/test';

const SESSION_STORAGE_KEY = 'sn.session';

const PAYMENT_MODES = [
  { id: 1, code: 'CASH', label: 'Cash', sortOrder: 1, active: true, version: 0 },
  { id: 2, code: 'UPI', label: 'UPI', sortOrder: 2, active: true, version: 0 },
  { id: 3, code: 'BANK_TRANSFER', label: 'Bank transfer', sortOrder: 3, active: true, version: 0 },
  { id: 4, code: 'CHEQUE', label: 'Cheque', sortOrder: 4, active: true, version: 0 },
];

function makeLoanLookup(overrides: Partial<Record<string, unknown>> = {}) {
  return {
    loanId: 42,
    loanNumber: 'B001/25-26/00101',
    borrowerName: 'Ramesh Traders',
    branchId: 1,
    branchName: 'Bengaluru Main',
    status: 'ACTIVE',
    productName: 'Business loan (standard)',
    instalmentAmount: 323.29,
    cachedOutstanding: 108000,
    ...overrides,
  };
}

function makeDuesResponse(overrides: Partial<Record<string, unknown>> = {}) {
  return {
    loanId: 42,
    loanNumber: 'B001/25-26/00101',
    asOf: '2026-02-20',
    instalmentDue: 1839.74,
    instalmentOutstanding: 108245.5,
    chargesDue: 50,
    totalDue: 1889.74,
    maxCollectible: 108295.5,
    emiOnlyCap: 108245.5,
    nextDueDate: '2026-02-20',
    overdueInstalments: 5,
    plan: null,
    ...overrides,
  };
}

function makeReceiptResponse(overrides: Partial<Record<string, unknown>> = {}) {
  return {
    id: 7,
    receiptNumber: 'B001/25-26/00001',
    loanId: 42,
    loanNumber: 'B001/25-26/00101',
    borrowerName: 'Ramesh Traders',
    branchName: 'Bengaluru Main',
    receiptDate: '2026-02-20',
    recordedAt: '2026-02-20T10:30:00',
    amount: 1000,
    mode: 'CASH',
    modeLabel: 'Cash',
    reference: null,
    emiOnly: false,
    status: 'POSTED',
    collectedBy: 9,
    collectedByName: 'Kiran Desai',
    recordedBy: 9,
    recordedByName: 'Kiran Desai',
    penaltyApplied: 50,
    feeApplied: 0,
    interestApplied: 147.96,
    principalApplied: 802.04,
    allocations: [],
    outstandingAfter: 107295.5,
    instalmentDueAfter: 889.74,
    chargesDueAfter: 0,
    journalEntryId: 99,
    replayed: false,
    ...overrides,
  };
}

function makeTrialBalance(overrides: Partial<Record<string, unknown>> = {}) {
  const rows = [
    { accountCode: '1010', name: 'Cash in hand (agents)', type: 'ASSET', debit: 1500, credit: 0, balance: 1500 },
    { accountCode: '1020', name: 'Bank', type: 'ASSET', debit: 0, credit: 125000, balance: -125000 },
    { accountCode: '1100', name: 'Loan receivable', type: 'ASSET', debit: 147500, credit: 1450, balance: 146050 },
    { accountCode: '1120', name: 'Penalty receivable', type: 'ASSET', debit: 50, credit: 50, balance: 0 },
    { accountCode: '1130', name: 'Fee receivable', type: 'ASSET', debit: 0, credit: 0, balance: 0 },
    { accountCode: '2100', name: 'Unearned interest', type: 'LIABILITY', debit: 197.28, credit: 22500, balance: 22302.72 },
    { accountCode: '2900', name: 'Suspense', type: 'LIABILITY', debit: 0, credit: 0, balance: 0 },
    { accountCode: '4010', name: 'Interest income', type: 'INCOME', debit: 0, credit: 197.28, balance: 197.28 },
    { accountCode: '4020', name: 'Penalty income', type: 'INCOME', debit: 0, credit: 50, balance: 50 },
    { accountCode: '4030', name: 'Fee income', type: 'INCOME', debit: 0, credit: 0, balance: 0 },
    { accountCode: '5010', name: 'Write-off expense', type: 'EXPENSE', debit: 0, credit: 0, balance: 0 },
  ];
  return {
    asOf: '2026-02-20',
    loanType: null,
    rows,
    totalDebit: 149247.28,
    totalCredit: 149247.28,
    ...overrides,
  };
}

async function seedSession(
  page: Page,
  actions: string[],
  workspaces: Array<'BUSINESS' | 'GROUP'> = ['BUSINESS'],
) {
  await page.route('**/api/me/menu', async (route) => {
    await route.fulfill({
      json: {
        workspace: workspaces[0],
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
        ],
        phoneBar: [],
        landingPath: '/app/home',
      },
    });
  });

  await page.route('**/api/lookups/PAYMENT_MODE', async (route) => {
    await route.fulfill({ json: PAYMENT_MODES });
  });

  const auth = {
    status: 'authenticated',
    accessToken: 'test-token',
    user: {
      id: 9,
      username: 'kiran.desai',
      displayName: 'Kiran Desai',
      workspaces,
      branchIds: [1],
    },
    workspace: workspaces[0],
    actions,
  };

  await page.addInitScript(
    ({ key, value }) => {
      window.localStorage.setItem(key, JSON.stringify(value));
    },
    { key: SESSION_STORAGE_KEY, value: auth },
  );
}

function trackUnexpectedErrors(page: Page, options: { allowStatuses?: number[] } = {}) {
  const errors: string[] = [];
  page.on('pageerror', (err) => errors.push(`pageerror: ${err.message}`));
  page.on('console', (msg) => {
    if (msg.type() === 'error') {
      const text = msg.text();
      if (options.allowStatuses?.some((s) => text.includes(`status of ${s}`))) {
        return;
      }
      errors.push(`console.error: ${text}`);
    }
  });
  page.on('response', (res) => {
    const status = res.status();
    if (status >= 500 && !(options.allowStatuses ?? []).includes(status)) {
      errors.push(`http ${status} ${res.url()}`);
    }
  });
  return errors;
}

async function searchSampleLoan(page: Page) {
  await page.goto('/app/collection/receipt');
  await page.getByTestId('loan-number-input').fill('B001/25-26/00101');
  await page.getByTestId('find-loan-btn').click();
}

test.describe('T-08 Collection receipts and trial balance', () => {
  test('P1 & P2: looks up loan, shows dues panel, and debounces allocation split preview', async ({ page }) => {
    const unexpected = trackUnexpectedErrors(page);
    const lookupNumbers: string[] = [];
    const duesCalls: Array<{ amount: string | null; emiOnly: string | null }> = [];

    await seedSession(page, ['collection.record', 'collection.view', 'lookup.read']);
    await page.route('**/api/loans/by-number*', async (route) => {
      const url = new URL(route.request().url());
      lookupNumbers.push(url.searchParams.get('loanNumber') ?? '');
      await route.fulfill({ json: makeLoanLookup() });
    });
    await page.route('**/api/loans/42/dues*', async (route) => {
      const url = new URL(route.request().url());
      const amountParam = url.searchParams.get('amount');
      duesCalls.push({ amount: amountParam, emiOnly: url.searchParams.get('emiOnly') });
      const plan =
        amountParam === '1000'
          ? {
              allocations: [],
              penaltyApplied: 50,
              feeApplied: 0,
              interestApplied: 147.96,
              principalApplied: 802.04,
            }
          : null;
      await route.fulfill({ json: makeDuesResponse({ plan }) });
    });

    await searchSampleLoan(page);

    const duesPanel = page.getByTestId('dues-panel');
    await expect(duesPanel).toBeVisible();
    await expect(page.getByTestId('dues-instalment-due')).toContainText('₹1,839.74');
    await expect(page.getByTestId('dues-charges-due')).toContainText('₹50.00');
    await expect(page.getByTestId('dues-max-collectible')).toContainText('₹1,08,295.50');
    await expect(page.getByTestId('dues-next-due-date')).toContainText('20-02-2026');

    await page.getByTestId('receipt-amount-input').fill('1000');
    const preview = page.getByTestId('allocation-preview');
    await expect(preview).toBeVisible();
    await expect(preview).toContainText('₹50.00');
    await expect(preview).toContainText('₹147.96');
    await expect(preview).toContainText('₹802.04');

    expect(lookupNumbers).toEqual(['B001/25-26/00101']);
    expect(duesCalls.some((c) => c.amount === '1000')).toBe(true);
    expect(unexpected).toEqual([]);
  });

  test('P3: requires reference for UPI client-side without calling POST', async ({ page }) => {
    const unexpected = trackUnexpectedErrors(page);
    let postCalled = false;

    await seedSession(page, ['collection.record', 'collection.view', 'lookup.read']);
    await page.route('**/api/loans/by-number*', async (route) => {
      await route.fulfill({ json: makeLoanLookup() });
    });
    await page.route('**/api/loans/42/dues*', async (route) => {
      await route.fulfill({ json: makeDuesResponse() });
    });
    await page.route('**/api/loans/42/receipts', async (route) => {
      postCalled = true;
      await route.fulfill({ status: 201, json: makeReceiptResponse() });
    });

    await searchSampleLoan(page);
    await page.getByTestId('receipt-amount-input').fill('1000');
    await page.getByTestId('mode-UPI').click();
    await page.getByTestId('submit-receipt-btn').click();

    await expect(page.getByTestId('receipt-submit-error')).toContainText('Reference is required');
    expect(postCalled).toBe(false);
    expect(unexpected).toEqual([]);
  });

  test('P4: posts CASH receipt with valid requestId and navigates to receipt page', async ({ page }) => {
    const unexpected = trackUnexpectedErrors(page);
    const postedBodies: Array<Record<string, unknown>> = [];

    await seedSession(page, ['collection.record', 'collection.view', 'lookup.read']);
    await page.route('**/api/loans/by-number*', async (route) => {
      await route.fulfill({ json: makeLoanLookup() });
    });
    await page.route('**/api/loans/42/dues*', async (route) => {
      await route.fulfill({ json: makeDuesResponse() });
    });
    await page.route('**/api/loans/42/receipts', async (route) => {
      postedBodies.push(route.request().postDataJSON() as Record<string, unknown>);
      await route.fulfill({ status: 201, json: makeReceiptResponse() });
    });
    // T-48: the receipt page also loads the delivery history; keep it empty here.
    await page.route('**/api/receipts/*/messages', (route) =>
      route.fulfill({ status: 200, contentType: 'application/json', body: '[]' }),
    );
    await page.route('**/api/receipts/7', async (route) => {
      await route.fulfill({ json: makeReceiptResponse() });
    });

    await searchSampleLoan(page);
    await page.getByTestId('receipt-amount-input').fill('1000');
    await page.getByTestId('submit-receipt-btn').click();

    await expect(page).toHaveURL(/\/app\/receipts\/7$/);
    const card = page.getByTestId('receipt-card');
    await expect(card).toBeVisible();
    await expect(card).toContainText('B001/25-26/00001');
    await expect(card).toContainText('₹1,000.00');
    await expect(card).toContainText('One thousand rupees only');
    await expect(card).toContainText('₹50.00');
    await expect(card).toContainText('₹147.96');
    await expect(card).toContainText('₹802.04');
    await expect(card).toContainText('₹1,07,295.50');
    await expect(card).toContainText('Kiran Desai');

    expect(postedBodies).toHaveLength(1);
    expect(String(postedBodies[0].requestId)).toMatch(/^[A-Za-z0-9-]{8,64}$/);
    // Amount goes to the server as the decimal text typed, never a JS float
    expect(postedBodies[0].amount).toBe('1000');
    expect(unexpected).toEqual([]);
  });

  test('P5: reuses exact same requestId on retry after 500 and navigates on replay 200', async ({ page }) => {
    const unexpected = trackUnexpectedErrors(page, { allowStatuses: [500] });
    const postedRequestIds: string[] = [];
    let attempt = 0;

    await seedSession(page, ['collection.record', 'collection.view', 'lookup.read']);
    await page.route('**/api/loans/by-number*', async (route) => {
      await route.fulfill({ json: makeLoanLookup() });
    });
    await page.route('**/api/loans/42/dues*', async (route) => {
      await route.fulfill({ json: makeDuesResponse() });
    });
    await page.route('**/api/loans/42/receipts', async (route) => {
      attempt++;
      const payload = route.request().postDataJSON() as Record<string, unknown>;
      postedRequestIds.push(String(payload.requestId));
      if (attempt === 1) {
        await route.fulfill({
          status: 500,
          json: { status: 500, code: 'INTERNAL_ERROR', title: 'Error', detail: 'Temporary error' },
        });
        return;
      }
      await route.fulfill({ status: 200, json: makeReceiptResponse({ replayed: true }) });
    });
    // T-48: the receipt page also loads the delivery history; keep it empty here.
    await page.route('**/api/receipts/*/messages', (route) =>
      route.fulfill({ status: 200, contentType: 'application/json', body: '[]' }),
    );
    await page.route('**/api/receipts/7', async (route) => {
      await route.fulfill({ json: makeReceiptResponse() });
    });

    await searchSampleLoan(page);
    await page.getByTestId('receipt-amount-input').fill('1000');
    await page.getByTestId('submit-receipt-btn').click();

    await expect(page.getByTestId('receipt-submit-error')).toBeVisible();
    await expect(page.getByTestId('submit-receipt-btn')).toHaveText('Retry');
    await page.getByTestId('submit-receipt-btn').click();

    await expect(page).toHaveURL(/\/app\/receipts\/7$/);
    expect(postedRequestIds).toHaveLength(2);
    expect(postedRequestIds[0]).toBe(postedRequestIds[1]);
    expect(unexpected).toEqual([]);
  });

  test('P6 & P12: receipt page prints with A5 print stylesheet, registration footer, and signature line', async ({ page }) => {
    const unexpected = trackUnexpectedErrors(page);
    await page.addInitScript(() => {
      (window as unknown as { __printCalls: number }).__printCalls = 0;
      window.print = () => {
        (window as unknown as { __printCalls: number }).__printCalls += 1;
      };
    });

    await seedSession(page, ['collection.view']);
    // T-48: the receipt page also loads the delivery history; keep it empty here.
    await page.route('**/api/receipts/*/messages', (route) =>
      route.fulfill({ status: 200, contentType: 'application/json', body: '[]' }),
    );
    await page.route('**/api/receipts/7', async (route) => {
      await route.fulfill({ json: makeReceiptResponse() });
    });

    await page.goto('/app/receipts/7');

    const card = page.getByTestId('receipt-card');
    await expect(card).toBeVisible();
    await expect(card).toHaveClass(/receipt-print-sheet/);

    const footer = page.getByTestId('receipt-footer');
    await expect(footer).toContainText('NBFC Registration');
    await expect(footer).toContainText('Collector Signature');

    await page.getByRole('button', { name: 'Print Receipt' }).click();
    const printCalls = await page.evaluate(() => (window as unknown as { __printCalls: number }).__printCalls);
    expect(printCalls).toBe(1);

    // Print view: action buttons hidden, receipt sheet and footer still shown
    await page.emulateMedia({ media: 'print' });
    await expect(page.getByRole('button', { name: 'Print Receipt' })).toBeHidden();
    await expect(card).toBeVisible();
    await expect(footer).toBeVisible();
    await page.emulateMedia({ media: 'screen' });
    expect(unexpected).toEqual([]);
  });

  test('P7: hides optional controls when user lacks emi_only, backdate, and record_for_other', async ({ page }) => {
    const unexpected = trackUnexpectedErrors(page);
    await seedSession(page, ['collection.record', 'collection.view', 'lookup.read']);
    await page.route('**/api/loans/by-number*', async (route) => {
      await route.fulfill({ json: makeLoanLookup() });
    });
    await page.route('**/api/loans/42/dues*', async (route) => {
      await route.fulfill({ json: makeDuesResponse() });
    });

    await searchSampleLoan(page);

    await expect(page.getByTestId('emi-only-toggle')).toHaveCount(0);
    await expect(page.getByTestId('receipt-date-input')).toHaveCount(0);
    await expect(page.getByTestId('collected-by-select')).toHaveCount(0);
    expect(unexpected).toEqual([]);
  });

  test('P8: shows optional controls when permitted, validates backdate reason, and sends emiOnly=true preview', async ({ page }) => {
    const unexpected = trackUnexpectedErrors(page);
    const emiOnlyParams: string[] = [];

    await seedSession(page, [
      'collection.record',
      'collection.view',
      'lookup.read',
      'collection.emi_only',
      'collection.backdate',
      'collection.record_for_other',
    ]);
    await page.route('**/api/loans/by-number*', async (route) => {
      await route.fulfill({ json: makeLoanLookup() });
    });
    await page.route('**/api/loans/42/dues*', async (route) => {
      const url = new URL(route.request().url());
      emiOnlyParams.push(url.searchParams.get('emiOnly') ?? 'false');
      await route.fulfill({ json: makeDuesResponse() });
    });

    await searchSampleLoan(page);

    await expect(page.getByTestId('emi-only-toggle')).toBeVisible();
    await expect(page.getByTestId('receipt-date-input')).toBeVisible();
    await expect(page.getByTestId('collected-by-select')).toBeVisible();

    const dateInput = page.getByTestId('receipt-date-input');
    const maxDate = await dateInput.getAttribute('max');
    const todayIst = new Intl.DateTimeFormat('en-CA', { timeZone: 'Asia/Kolkata' }).format(new Date());
    expect(maxDate).toBe(todayIst);

    const maxParts = (maxDate ?? '2026-02-20').split('-').map(Number);
    const yesterdayUtc = new Date(Date.UTC(maxParts[0], maxParts[1] - 1, maxParts[2] - 1));
    const yesterdayStr = yesterdayUtc.toISOString().slice(0, 10);

    await dateInput.fill(yesterdayStr);
    await expect(page.getByTestId('backdate-reason-input')).toBeVisible();

    await page.getByTestId('receipt-amount-input').fill('500');
    await page.getByTestId('emi-only-toggle').click();
    await expect.poll(() => emiOnlyParams.includes('true')).toBe(true);
    expect(unexpected).toEqual([]);
  });

  test('P13: shows an error and blocks submit when payment modes cannot be loaded', async ({ page }) => {
    const unexpected = trackUnexpectedErrors(page, { allowStatuses: [500] });
    await seedSession(page, ['collection.record', 'collection.view', 'lookup.read']);
    await page.route('**/api/lookups/PAYMENT_MODE', async (route) => {
      await route.fulfill({
        status: 500,
        json: { status: 500, code: 'INTERNAL_ERROR', title: 'Error', detail: 'Temporary error' },
      });
    });
    await page.route('**/api/loans/by-number*', async (route) => {
      await route.fulfill({ json: makeLoanLookup() });
    });
    await page.route('**/api/loans/42/dues*', async (route) => {
      await route.fulfill({ json: makeDuesResponse() });
    });

    await searchSampleLoan(page);

    await expect(page.getByTestId('receipt-modes-error')).toBeVisible();
    await expect(page.getByTestId('mode-CASH')).toHaveCount(0);
    await expect(page.getByTestId('submit-receipt-btn')).toBeDisabled();
    expect(unexpected).toEqual([]);
  });

  test('P9: redirects to /unauthorized when user lacks collection.view', async ({ page }) => {
    const unexpected = trackUnexpectedErrors(page);
    await seedSession(page, ['home.view']);

    await page.goto('/app/receipts/7');
    await expect(page).toHaveURL(/\/unauthorized$/);
    expect(unexpected).toEqual([]);
  });

  test('P10: renders trial balance with 11 accounts, balanced chip, and re-queries on date change', async ({ page }) => {
    const unexpected = trackUnexpectedErrors(page);
    const queriedDates: string[] = [];
    const queriedBooks: string[] = [];

    await seedSession(page, ['ledger.trial_balance.view'], ['BUSINESS', 'GROUP']);
    await page.route('**/api/ledger/trial-balance*', async (route) => {
      const url = new URL(route.request().url());
      const asOf = url.searchParams.get('asOf') ?? '';
      queriedDates.push(asOf);
      queriedBooks.push(url.searchParams.get('book') ?? '');
      await route.fulfill({ json: makeTrialBalance({ asOf }) });
    });

    await page.goto('/app/ledger/trial-balance');

    await expect(page.getByTestId('trial-balance-row')).toHaveCount(11);
    await expect(page.getByTestId('balanced-chip')).toContainText('Balanced');
    await expect(page.getByTestId('trial-balance-total-debit')).toContainText('₹1,49,247.28');
    await expect(page.getByTestId('trial-balance-total-credit')).toContainText('₹1,49,247.28');

    await page.getByTestId('trial-balance-as-of').fill('2026-02-19');
    await expect.poll(() => queriedDates.includes('2026-02-19')).toBe(true);
    expect(queriedBooks.every((b) => b.length > 0)).toBe(true);
    expect(unexpected).toEqual([]);
  });

  test('P11: shows AMOUNT_EXCEEDS_DUE detail, keeps page, and focuses amount field', async ({ page }) => {
    const unexpected = trackUnexpectedErrors(page, { allowStatuses: [400] });

    await seedSession(page, ['collection.record', 'collection.view', 'lookup.read']);
    await page.route('**/api/loans/by-number*', async (route) => {
      await route.fulfill({ json: makeLoanLookup() });
    });
    await page.route('**/api/loans/42/dues*', async (route) => {
      await route.fulfill({ json: makeDuesResponse() });
    });
    await page.route('**/api/loans/42/receipts', async (route) => {
      await route.fulfill({
        status: 400,
        json: {
          status: 400,
          code: 'AMOUNT_EXCEEDS_DUE',
          title: 'Bad Request',
          detail: 'Amount exceeds max collectible cap of 108295.50',
        },
      });
    });

    await searchSampleLoan(page);
    await page.getByTestId('receipt-amount-input').fill('999999');
    await page.getByTestId('submit-receipt-btn').click();

    await expect(page.getByTestId('receipt-submit-error')).toContainText(
      'Amount exceeds max collectible cap of 108295.50',
    );
    await expect(page).toHaveURL(/\/app\/collection\/receipt$/);
    await expect(page.getByTestId('receipt-amount-input')).toBeFocused();
    expect(unexpected).toEqual([]);
  });
});
