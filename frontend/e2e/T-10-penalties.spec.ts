import { expect, test, type Page } from '@playwright/test';

const SESSION_STORAGE_KEY = 'sn.session';

function makePenaltyListResponse(overrides: Partial<Record<string, unknown>> = {}) {
  return {
    loanId: 42,
    loanNumber: 'BL-2026-0042',
    borrowerName: 'Asha Traders',
    loanStatus: 'ACTIVE',
    productName: 'Business loan (standard)',
    filter: 'ALL',
    counts: { ALL: 2, UNPAID: 2, PARTLY_PAID: 0, PAID: 0, WAIVED: 0 },
    unpaidTotal: 700,
    totalCharged: 700,
    totalPaid: 0,
    totalWaived: 0,
    canWaive: true,
    waiveLimit: 300,
    ruleType: 'MONTHLY_FLAT',
    items: [
      {
        chargeId: 101,
        installmentId: null,
        instalmentSeq: null,
        dueDate: null,
        periodKey: '2026-01',
        chargedOn: '2026-01-31',
        dpd: null,
        amount: 500,
        paid: 0,
        waived: 0,
        balance: 500,
        status: 'UNPAID',
        statusLabel: 'Unpaid',
        reason: 'Monthly penalty Jan 2026',
        waivable: false,
        waiver: null,
      },
      {
        chargeId: 102,
        installmentId: null,
        instalmentSeq: null,
        dueDate: null,
        periodKey: '2026-02',
        chargedOn: '2026-02-28',
        dpd: null,
        amount: 200,
        paid: 0,
        waived: 0,
        balance: 200,
        status: 'UNPAID',
        statusLabel: 'Unpaid',
        reason: 'Monthly penalty Feb 2026',
        waivable: true,
        waiver: null,
      },
    ],
    ...overrides,
  };
}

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
    if (actions.includes('penalty.view')) {
      items.push({
        key: 'penalties',
        kind: 'ITEM',
        labelKey: 'menu.penalties',
        label: 'Penalties',
        path: '/app/penalties',
        icon: 'report',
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

test('P1 & P2: loan number lookup, penalty list, counts, unpaid total, and filter toggles', async ({ page }) => {
  await seedSession(page, ['home.view', 'penalty.view', 'collection.view']);

  const requestedStatuses: string[] = [];
  await page.route('**/api/loans/by-number/BL-2026-0042', async (route) => {
    await route.fulfill({ json: { loanId: 42, loanNumber: 'BL-2026-0042', borrowerName: 'Asha Traders' } });
  });
  await page.route('**/api/loans/42/penalties*', async (route) => {
    const url = new URL(route.request().url());
    const status = url.searchParams.get('status') ?? 'ALL';
    requestedStatuses.push(status);
    if (status === 'WAIVED') {
      await route.fulfill({
        json: makePenaltyListResponse({ filter: 'WAIVED', items: [] }),
      });
      return;
    }
    await route.fulfill({ json: makePenaltyListResponse({ filter: status }) });
  });

  await page.goto('/app/penalties');
  await page.getByLabel('Loan Number').fill('BL-2026-0042');
  await page.getByRole('button', { name: 'Find Loan' }).click();

  const panel = page.getByTestId('penalty-list');
  await expect(panel).toBeVisible();
  await expect(panel.getByTestId('penalty-row')).toHaveCount(2);
  await expect(panel.getByTestId('penalty-row').nth(0)).toHaveAttribute('data-status', 'UNPAID');
  await expect(panel.getByTestId('penalty-row').nth(0)).toContainText('Unpaid');
  await expect(panel).toContainText('Unpaid total: ₹700');
  await expect(page.getByTestId('penalty-filter-ALL')).toContainText('All (2)');
  await expect(page.getByTestId('penalty-filter-UNPAID')).toContainText('Unpaid (2)');

  await page.getByTestId('penalty-filter-WAIVED').click();
  await expect(panel).toContainText('No penalties in "Waived".');
  expect(requestedStatuses).toContain('WAIVED');
});

test('P3, P4 & P5: waive button visibility, validation, POST payload, and 403 error handling', async ({ page }) => {
  await seedSession(page, ['home.view', 'penalty.view', 'penalty.waive']);

  let waivePayloads: Array<{ reason: string }> = [];
  let failWith403 = false;
  let getCountAfterPost = 0;
  let postDone = false;

  await page.route('**/api/loans/42/penalties*', async (route) => {
    if (route.request().method() === 'GET') {
      if (postDone) getCountAfterPost++;
      await route.fulfill({ json: makePenaltyListResponse() });
    }
  });
  await page.route('**/api/loans/42/penalties/102/waive', async (route) => {
    const body = route.request().postDataJSON() as { reason: string };
    waivePayloads.push(body);
    if (failWith403) {
      await route.fulfill({
        status: 403,
        json: { code: 'WAIVE_LIMIT_EXCEEDED', detail: 'Your limit is 150.00' },
      });
      return;
    }
    postDone = true;
    await route.fulfill({
      status: 201,
      json: {
        waiverId: 501,
        chargeId: 102,
        amount: 200,
        reason: body.reason,
        approvedBy: 9,
        approvedByName: 'Kiran Desai',
        waivedOn: '2026-03-01',
        journalEntryId: 901,
        unpaidTotalAfter: 500,
      },
    });
  });

  await page.goto('/app/penalties?loanId=42');
  const rows = page.getByTestId('penalty-row');
  await expect(rows).toHaveCount(2);
  await expect(rows.nth(0).getByRole('button', { name: 'Waive', exact: true })).toHaveCount(0);
  await expect(rows.nth(1).getByRole('button', { name: 'Waive', exact: true })).toBeVisible();

  await rows.nth(1).getByRole('button', { name: 'Waive', exact: true }).click();
  const dialog = page.getByRole('dialog');
  await expect(dialog).toContainText('₹200');
  await expect(dialog).toContainText('Your limit: ₹300');

  // P4: min 5 client-side error
  await dialog.getByLabel('Reason').fill('abc');
  await dialog.getByRole('button', { name: 'Confirm Waive' }).click();
  await expect(dialog).toContainText('Reason must be at least 5 characters.');
  expect(waivePayloads).toHaveLength(0);

  // P5: 403 server error keeps dialog open
  failWith403 = true;
  await dialog.getByLabel('Reason').fill('Medical emergency');
  await dialog.getByRole('button', { name: 'Confirm Waive' }).click();
  await expect(dialog).toContainText('Your limit is 150.00');
  await expect(dialog).toBeVisible();

  // P4: valid waive succeeds, shows toast, and reloads list
  failWith403 = false;
  waivePayloads = [];
  await dialog.getByRole('button', { name: 'Confirm Waive' }).click();
  await expect(dialog).toBeHidden();
  await expect(page.getByText('Penalty waived.')).toBeVisible();
  expect(waivePayloads).toEqual([{ reason: 'Medical emergency' }]);
  await expect.poll(() => getCountAfterPost).toBeGreaterThan(0);
});

test('PER_DAY_SLAB grouping: one grouped row with totals, nightly rows on expand, waive child row', async ({ page }) => {
  await seedSession(page, ['home.view', 'penalty.view', 'penalty.waive']);
  const waivedChildPayloads: Array<{ reason: string }> = [];

  await page.route('**/api/loans/43/penalties*', async (route) => {
    await route.fulfill({
      json: makePenaltyListResponse({
        loanId: 43,
        loanNumber: 'GL-2026-0043',
        ruleType: 'PER_DAY_SLAB',
        counts: { ALL: 3, UNPAID: 3, PARTLY_PAID: 0, PAID: 0, WAIVED: 0 },
        unpaidTotal: 20,
        totalCharged: 20,
        waiveLimit: null,
        items: [
          {
            chargeId: 201,
            installmentId: 77,
            instalmentSeq: 1,
            dueDate: '2026-01-14',
            periodKey: '2026-01-15',
            chargedOn: '2026-01-15',
            dpd: 1,
            amount: 5,
            paid: 0,
            waived: 0,
            balance: 5,
            status: 'UNPAID',
            statusLabel: 'Unpaid',
            reason: 'Late 1 days: instalment 1 due 2026-01-14',
            waivable: true,
            waiver: null,
          },
          {
            chargeId: 202,
            installmentId: 77,
            instalmentSeq: 1,
            dueDate: '2026-01-14',
            periodKey: '2026-01-16',
            chargedOn: '2026-01-16',
            dpd: 2,
            amount: 5,
            paid: 0,
            waived: 0,
            balance: 5,
            status: 'UNPAID',
            statusLabel: 'Unpaid',
            reason: 'Late 2 days: instalment 1 due 2026-01-14',
            waivable: true,
            waiver: null,
          },
          {
            chargeId: 203,
            installmentId: 77,
            instalmentSeq: 1,
            dueDate: '2026-01-14',
            periodKey: '2026-01-17',
            chargedOn: '2026-01-17',
            dpd: 3,
            amount: 10,
            paid: 0,
            waived: 0,
            balance: 10,
            status: 'UNPAID',
            statusLabel: 'Unpaid',
            reason: 'Late 3 days: instalment 1 due 2026-01-14',
            waivable: true,
            waiver: null,
          },
        ],
      }),
    });
  });

  await page.route('**/api/loans/43/penalties/201/waive', async (route) => {
    waivedChildPayloads.push(route.request().postDataJSON() as { reason: string });
    await route.fulfill({
      status: 201,
      json: {
        waiverId: 901,
        chargeId: 201,
        amount: 5,
        reason: 'Waive child row',
        approvedBy: 9,
        approvedByName: 'Kiran Desai',
        waivedOn: '2026-01-18',
        journalEntryId: 999,
        unpaidTotalAfter: 15,
      },
    });
  });

  await page.goto('/app/penalties?loanId=43');
  const panel = page.getByTestId('penalty-list');
  await expect(panel.getByTestId('penalty-row')).toHaveCount(1);
  await expect(panel.getByTestId('penalty-row').first()).toContainText('₹20');
  await expect(panel.getByTestId('penalty-row').first()).toContainText('3 nightly charges');

  await panel.getByRole('button', { name: 'expand' }).click();
  await expect(panel).toContainText('Late 1 days: instalment 1 due 2026-01-14');
  await expect(panel).toContainText('Late 3 days: instalment 1 due 2026-01-14');

  await panel.getByRole('button', { name: 'Waive', exact: true }).first().click();
  const dialog = page.getByRole('dialog');
  await dialog.getByLabel('Reason').fill('Waive child row');
  await dialog.getByRole('button', { name: 'Confirm Waive' }).click();
  await expect(dialog).toBeHidden();
  expect(waivedChildPayloads).toEqual([{ reason: 'Waive child row' }]);
});

test('P6: without penalty.waive shows no Waive buttons', async ({ page }) => {
  await seedSession(page, ['home.view', 'penalty.view']);
  await page.route('**/api/loans/42/penalties*', async (route) => {
    await route.fulfill({ json: makePenaltyListResponse({ canWaive: false, waiveLimit: null }) });
  });

  await page.goto('/app/penalties?loanId=42');
  await expect(page.getByTestId('penalty-row')).toHaveCount(2);
  await expect(page.getByRole('button', { name: 'Waive', exact: true })).toHaveCount(0);
});

test('P7: without penalty.view redirects to /unauthorized and hides menu item', async ({ page }) => {
  await seedSession(page, ['home.view']);
  await page.goto('/app/penalties');
  await expect(page).toHaveURL(/\/unauthorized$/);
  await expect(page.getByRole('link', { name: 'Penalties' })).toHaveCount(0);
});

test('P8: role form sends penaltyWaiveLimit and null when cleared', async ({ page }) => {
  await seedSession(page, ['home.view', 'role.view', 'role.edit']);
  const putBodies: Array<Record<string, unknown>> = [];

  await page.route('**/api/permissions', async (route) => {
    await route.fulfill({ json: [] });
  });
  await page.route('**/api/roles', async (route) => {
    await route.fulfill({ json: [] });
  });
  await page.route('**/api/roles/7', async (route) => {
    if (route.request().method() === 'GET') {
      await route.fulfill({
        json: {
          id: 7,
          code: 'BM',
          name: 'Branch Manager',
          description: null,
          appliesTo: 'BUSINESS',
          systemRole: false,
          singleBranch: false,
          penaltyWaiveLimit: null,
          active: true,
          grants: [],
          updatedAt: null,
        },
      });
      return;
    }
    const body = route.request().postDataJSON() as Record<string, unknown>;
    putBodies.push(body);
    await route.fulfill({
      json: {
        id: 7,
        code: 'BM',
        name: body.name,
        description: body.description,
        appliesTo: body.appliesTo,
        systemRole: false,
        singleBranch: body.singleBranch,
        penaltyWaiveLimit: body.penaltyWaiveLimit,
        active: true,
        grants: [],
        updatedAt: null,
      },
    });
  });

  await page.goto('/app/roles/7/edit');
  const limitField = page.getByLabel('Penalty waive limit (₹)');
  // typos must never save as null (= unlimited): each is rejected client-side, nothing is sent
  for (const typo of ['12.345', '-5', '-', '1.', 'abc']) {
    await limitField.fill(typo);
    await page.getByRole('button', { name: 'Save role' }).click();
    await expect(page.getByText('Enter a non-negative amount with at most 2 decimal places.')).toBeVisible();
  }
  expect(putBodies).toHaveLength(0);

  await limitField.fill('300');
  await page.getByRole('button', { name: 'Save role' }).click();
  await expect(page).toHaveURL(/\/app\/roles\/7$/);
  expect(putBodies[0]?.penaltyWaiveLimit).toBe(300);

  await page.goto('/app/roles/7/edit');
  await page.getByLabel('Penalty waive limit (₹)').fill('');
  await page.getByRole('button', { name: 'Save role' }).click();
  await expect(page).toHaveURL(/\/app\/roles\/7$/);
  expect(putBodies[1]?.penaltyWaiveLimit).toBeNull();
});

test('P9: mobile 390px layout collapses non-essential columns', async ({ page }) => {
  await page.setViewportSize({ width: 390, height: 844 });
  await seedSession(page, ['home.view', 'penalty.view', 'penalty.waive']);
  await page.route('**/api/loans/42/penalties*', async (route) => {
    await route.fulfill({ json: makePenaltyListResponse() });
  });

  await page.goto('/app/penalties?loanId=42');
  const panel = page.getByTestId('penalty-list');
  await expect(panel).toBeVisible();
  await expect(panel.getByRole('columnheader', { name: 'Due date' })).toBeVisible();
  await expect(panel.getByRole('columnheader', { name: 'Balance' })).toBeVisible();
  await expect(panel.getByRole('columnheader', { name: 'Status' })).toBeVisible();
  await expect(panel.getByRole('columnheader', { name: 'Action' })).toBeVisible();
  await expect(panel.getByRole('columnheader', { name: 'Days late' })).toBeHidden();

  const filterOverflow = await page.getByTestId('penalty-filter-ALL').evaluate((el) => {
    const scrollBox = el.closest('[class*="MuiBox-root"]');
    return scrollBox ? getComputedStyle(scrollBox).overflowX : '';
  });
  expect(filterOverflow).toBe('auto');
});
