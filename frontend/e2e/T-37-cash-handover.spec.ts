import { expect, test, type Page } from '@playwright/test';

const SESSION_STORAGE_KEY = 'sn.session';

function makeHandoverRow(overrides: Partial<Record<string, unknown>> = {}) {
  return {
    id: 101,
    handoverDate: '2026-02-20',
    agentUserId: 10,
    agentName: 'Agent Alpha',
    branchId: 1,
    branchName: 'Branch Nine Zero One',
    openingBalance: 0,
    cashCollected: 3500,
    expected: 3500,
    declaredAmount: 3500,
    declaredAt: '2026-02-20T17:30:00',
    cashHanded: 0,
    shortfall: 0,
    status: 'OPEN',
    receivedBy: null,
    receivedByName: null,
    receivedAt: null,
    remarks: null,
    lapsed: false,
    ...overrides,
  };
}

async function seedSession(page: Page, actions: string[], userId = 10, branchIds = [1]) {
  await page.route('**/api/me/menu', async (route) => {
    const items = [];
    const phoneBar = [];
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
    if (actions.includes('cash.handover.view')) {
      items.push({
        key: 'collection',
        kind: 'GROUP',
        labelKey: 'menu.collection',
        label: 'Collection',
        path: null,
        icon: 'rupee',
        children: [
          {
            key: 'cash-handover',
            kind: 'ITEM',
            labelKey: 'menu.cash-handover',
            label: 'Cash handover',
            path: '/app/collection/cash-handover',
            icon: 'wallet',
            children: [],
          },
        ],
      });
      phoneBar.push({
        key: 'cash-handover',
        labelKey: 'menu.cash-handover',
        label: 'Cash handover',
        path: '/app/collection/cash-handover',
        icon: 'wallet',
      });
    }
    await route.fulfill({
      json: {
        workspace: 'BUSINESS',
        items,
        phoneBar,
        landingPath: '/app/home',
      },
    });
  });

  const auth = {
    status: 'authenticated',
    accessToken: 'test-token',
    user: {
      id: userId,
      username: 'test.user',
      displayName: 'Test User',
      workspaces: ['BUSINESS'],
      branchIds,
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

test.describe('T-37 Cash handover', () => {
  test('P1 & P2: agent views My cash, receipts, phone bar/menu, and declares handover', async ({ page }) => {
    const consoleErrors: string[] = [];
    page.on('console', (msg) => {
      if (msg.type() === 'error') consoleErrors.push(msg.text());
    });

    await seedSession(page, ['home.view', 'cash.handover.view', 'cash.handover.submit'], 10, [1]);

    await page.route('**/api/me/branches*', async (route) => {
      await route.fulfill({
        json: {
          scope: 'OWN',
          branches: [{ id: 1, code: 'B901', name: 'Branch Nine Zero One', regionId: 1, branchType: 'BOTH' }],
        },
      });
    });

    let declaredRow: Record<string, unknown> | null = null;
    let capturedDeclareBody: Record<string, unknown> | null = null;

    await page.route('**/api/cash-handovers/me', async (route) => {
      await route.fulfill({
        json: {
          date: '2026-02-20',
          branchIds: [1],
          cashInHand: 3500,
          totalCashInHand: 3500,
          limit: 20000,
          overLimit: false,
          openingBalance: 0,
          cashCollected: 3500,
          today: declaredRow,
          receipts: [
            {
              receiptId: 1,
              receiptNumber: 'B901/25-26/00001',
              loanNumber: 'B901/25-26/00011',
              amount: 1000,
              recordedAt: '2026-02-20T10:15:00',
            },
            {
              receiptId: 2,
              receiptNumber: 'B901/25-26/00002',
              loanNumber: 'B901/25-26/00012',
              amount: 2500,
              recordedAt: '2026-02-20T11:30:00',
            },
          ],
        },
      });
    });

    await page.route('**/api/cash-handovers/me/declaration', async (route) => {
      capturedDeclareBody = route.request().postDataJSON() as Record<string, unknown>;
      declaredRow = makeHandoverRow({ declaredAmount: 3500, status: 'OPEN', remarks: 'All notes counted' });
      await route.fulfill({ json: declaredRow });
    });

    await page.route('**/api/cash-handovers?*', async (route) => {
      await route.fulfill({
        json: { content: declaredRow ? [declaredRow] : [], totalElements: declaredRow ? 1 : 0, totalPages: 1, number: 0, size: 20 },
      });
    });

    // P1: desktop sidebar menu entry visible, then phone viewport -> phone bar + My cash
    await page.setViewportSize({ width: 1280, height: 800 });
    await page.goto('/app/home');
    const navDrawer = page.getByTestId('desktop-drawer');
    await navDrawer.getByRole('button', { name: 'Collection' }).click();
    await expect(navDrawer.getByRole('button', { name: 'Cash handover' })).toBeVisible();
    await navDrawer.getByRole('button', { name: 'Cash handover' }).click();
    await expect(page).toHaveURL(/\/app\/collection\/cash-handover$/);

    await page.setViewportSize({ width: 390, height: 844 });
    await expect(page.getByTestId('my-cash-in-hand')).toContainText('3,500.00');
    await expect(page.getByTestId('my-cash-receipts-table')).toContainText('B901/25-26/00001');
    await expect(page.getByTestId('my-cash-receipts-table')).toContainText('B901/25-26/00002');
    await expect(page.getByTestId('tab-today')).toHaveCount(0);
    await expect(page.getByTestId('tab-shortfalls')).toHaveCount(0);
    await expect(page.getByRole('button', { name: 'Cash handover' })).toBeVisible();

    // P2: declare handover -> OPEN status chip + declared amount shown
    await page.getByTestId('declare-amount-input').fill('3500');
    await page.getByTestId('declare-remarks-input').fill('All notes counted');
    await page.getByTestId('declare-submit-btn').click();

    await expect(page.getByTestId('my-cash-status-chip')).toContainText('Open');
    await expect(page.getByTestId('my-cash-declared')).toContainText('3,500.00');
    expect(capturedDeclareBody).toMatchObject({ branchId: 1, declaredAmount: '3500.00' });
    expect(consoleErrors).toEqual([]);
  });

  test('P3, P4, P5: cashier confirms SHORT with remarks guard, views Shortfalls and History drawer', async ({ page }) => {
    await seedSession(page, ['home.view', 'cash.handover.view', 'cash.handover.confirm'], 20, [1]);

    await page.route('**/api/me/branches*', async (route) => {
      await route.fulfill({
        json: {
          scope: 'BRANCH',
          branches: [
            { id: 1, code: 'B901', name: 'Branch Nine Zero One', regionId: 1, branchType: 'BOTH' },
            { id: 2, code: 'B902', name: 'Branch Nine Zero Two', regionId: 1, branchType: 'BOTH' },
          ],
        },
      });
    });

    let confirmedShort = false;
    let capturedConfirmBody: Record<string, unknown> | null = null;
    const historyUrls: string[] = [];

    await page.route('**/api/cash-handovers/today*', async (route) => {
      await route.fulfill({
        json: [
          {
            agentUserId: 10,
            agentName: 'Agent Alpha',
            openingBalance: 0,
            cashCollected: 3500,
            expected: 3500,
            totalCashInHand: confirmedShort ? 500 : 3500,
            limit: 20000,
            overLimit: false,
            handover: makeHandoverRow(
              confirmedShort
                ? {
                    cashHanded: 3000,
                    shortfall: 500,
                    status: 'SHORT',
                    receivedBy: 20,
                    receivedByName: 'Cashier One',
                    receivedAt: '2026-02-20T18:00:00',
                    remarks: 'Left 500 at home',
                  }
                : { status: 'OPEN', declaredAmount: 3500 },
            ),
            canConfirm: !confirmedShort,
          },
        ],
      });
    });

    await page.route('**/api/cash-handovers/confirm', async (route) => {
      capturedConfirmBody = route.request().postDataJSON() as Record<string, unknown>;
      confirmedShort = true;
      await route.fulfill({
        json: makeHandoverRow({
          cashHanded: 3000,
          shortfall: 500,
          status: 'SHORT',
          receivedBy: 20,
          receivedByName: 'Cashier One',
          receivedAt: '2026-02-20T18:00:00',
          remarks: 'Left 500 at home',
        }),
      });
    });

    await page.route('**/api/cash-handovers/shortfalls*', async (route) => {
      await route.fulfill({
        json: [
          {
            ...makeHandoverRow({
              cashHanded: 3000,
              shortfall: 500,
              status: 'SHORT',
              receivedBy: 20,
              receivedByName: 'Cashier One',
              receivedAt: '2026-02-20T18:00:00',
              remarks: 'Left 500 at home',
            }),
            cashInHandToday: 500,
            daysSince: 2,
          },
        ],
      });
    });

    await page.route('**/api/cash-handovers/101', async (route) => {
      await route.fulfill({
        json: {
          handover: makeHandoverRow({
            cashHanded: 3000,
            shortfall: 500,
            status: 'SHORT',
            receivedBy: 20,
            receivedByName: 'Cashier One',
            receivedAt: '2026-02-20T18:00:00',
            remarks: 'Left 500 at home',
          }),
          receipts: [
            {
              receiptId: 1,
              receiptNumber: 'B901/25-26/00001',
              loanNumber: 'B901/25-26/00011',
              amount: 3500,
              recordedAt: '2026-02-20T10:15:00',
            },
          ],
          journalEntryId: 777,
        },
      });
    });

    await page.route('**/api/cash-handovers?*', async (route) => {
      historyUrls.push(route.request().url());
      await route.fulfill({
        json: {
          content: [
            makeHandoverRow({
              cashHanded: 3000,
              shortfall: 500,
              status: 'SHORT',
              receivedBy: 20,
              receivedByName: 'Cashier One',
              receivedAt: '2026-02-20T18:00:00',
              remarks: 'Left 500 at home',
            }),
          ],
          totalElements: 1,
          totalPages: 1,
          number: 0,
          size: 20,
        },
      });
    });

    await page.goto('/app/collection/cash-handover');
    // P3: branch selector works -> switch to B902 then back to B901
    await page.getByTestId('today-branch-field').getByRole('combobox').click();
    await page.getByRole('option', { name: /Branch Nine Zero Two/ }).click();
    await page.getByTestId('today-branch-field').getByRole('combobox').click();
    await page.getByRole('option', { name: /Branch Nine Zero One/ }).click();
    await expect(page.getByTestId('today-agent-row-10')).toContainText('Agent Alpha');

    // P3: enter smaller amount without remarks -> remarks error first; then with remarks -> SHORT
    await page.getByTestId('confirm-btn-10').click();
    await page.getByTestId('confirm-cash-handed-input').fill('3000');
    await page.getByTestId('confirm-submit-btn').click();
    await expect(page.getByTestId('confirm-dialog-error')).toContainText('remarks of 5 to 500 characters');

    await page.getByTestId('confirm-remarks-input').fill('Left 500 at home');
    await page.getByTestId('confirm-submit-btn').click();

    await expect(page.getByTestId('today-agent-row-10')).toContainText('Short');
    await expect(page.getByTestId('today-agent-row-10')).toContainText('500.00');
    expect(capturedConfirmBody).toMatchObject({
      agentUserId: 10,
      branchId: 1,
      expectedAmount: '3500.00',
      cashHanded: '3000.00',
    });

    // P4: Shortfalls tab
    await page.getByTestId('tab-shortfalls').click();
    await expect(page.getByTestId('shortfall-row-10')).toContainText('Agent Alpha');
    await expect(page.getByTestId('shortfall-row-10')).toContainText('500.00');
    await expect(page.getByTestId('shortfall-row-10')).toContainText('2');

    // P5: History tab + agent filter + detail drawer
    await page.getByTestId('tab-history').click();
    await page.getByLabel('Agent').click();
    await page.getByRole('option', { name: 'Agent Alpha' }).click();
    await expect.poll(() => historyUrls.some((u) => u.includes('agentUserId=10'))).toBeTruthy();

    await page.getByTestId('history-row-101').click();
    const drawer = page.getByTestId('handover-detail-drawer');
    await expect(drawer).toBeVisible();
    await expect(drawer).toContainText('Cashier One');
    await expect(drawer).toContainText('Left 500 at home');
    await expect(drawer).toContainText('B901/25-26/00001');
  });

  test('P6: Record receipt shows Cash limit reached pop-up on 409 CASH_LIMIT_EXCEEDED', async ({ page }) => {
    await seedSession(page, ['home.view', 'collection.record', 'collection.view'], 10, [1]);

    await page.route('**/api/loans/by-number*', async (route) => {
      await route.fulfill({
        json: {
          loanId: 42,
          loanNumber: 'B901/25-26/00042',
          borrowerName: 'Asha Traders',
          branchId: 1,
          branchName: 'Branch Nine Zero One',
          status: 'ACTIVE',
          productName: 'Business loan',
          instalmentAmount: 1000,
          cachedOutstanding: 5000,
        },
      });
    });

    await page.route('**/api/loans/42/dues*', async (route) => {
      await route.fulfill({
        json: {
          loanId: 42,
          loanNumber: 'B901/25-26/00042',
          asOf: '2026-02-20',
          instalmentDue: 1000,
          instalmentOutstanding: 5000,
          chargesDue: 0,
          totalDue: 1000,
          maxCollectible: 5000,
          emiOnlyCap: 5000,
          nextDueDate: '2026-02-20',
          overdueInstalments: 1,
          plan: null,
        },
      });
    });

    await page.route('**/api/lookups/PAYMENT_MODE*', async (route) => {
      await route.fulfill({
        json: [
          { id: 1, code: 'CASH', label: 'Cash', sortOrder: 1, active: true, version: 0 },
          { id: 2, code: 'UPI', label: 'UPI', sortOrder: 2, active: true, version: 0 },
        ],
      });
    });

    await page.route('**/api/loans/42/receipts', async (route) => {
      await route.fulfill({
        status: 409,
        contentType: 'application/problem+json',
        json: {
          status: 409,
          code: 'CASH_LIMIT_EXCEEDED',
          title: 'Conflict',
          detail: 'Agent holds 4500.00; limit 5000.00; this receipt 800.00',
          held: 4500,
          limit: 5000,
          amount: 800,
        },
      });
    });

    await page.goto('/app/collection/receipt');
    await page.getByTestId('loan-number-input').fill('B901/25-26/00042');
    await page.getByTestId('find-loan-btn').click();
    await page.getByTestId('receipt-amount-input').fill('800');
    await page.getByTestId('submit-receipt-btn').click();

    await expect(page.getByRole('alert').filter({ hasText: 'Cash limit reached' }).first()).toBeVisible();
    await expect(page).toHaveURL(/\/app\/collection\/receipt/);
  });

  test('P7: Confirm reloads updated expected figure on 409 HANDOVER_EXPECTED_CHANGED', async ({ page }) => {
    await seedSession(page, ['home.view', 'cash.handover.view', 'cash.handover.confirm'], 20, [1]);

    await page.route('**/api/me/branches*', async (route) => {
      await route.fulfill({
        json: {
          scope: 'BRANCH',
          branches: [{ id: 1, code: 'B901', name: 'Branch Nine Zero One', regionId: 1, branchType: 'BOTH' }],
        },
      });
    });

    let reloaded = false;
    await page.route('**/api/cash-handovers/today*', async (route) => {
      await route.fulfill({
        json: [
          {
            agentUserId: 10,
            agentName: 'Agent Alpha',
            openingBalance: 0,
            cashCollected: reloaded ? 4200 : 3500,
            expected: reloaded ? 4200 : 3500,
            totalCashInHand: reloaded ? 4200 : 3500,
            limit: 20000,
            overLimit: false,
            handover: null,
            canConfirm: true,
          },
        ],
      });
    });

    await page.route('**/api/cash-handovers/confirm', async (route) => {
      reloaded = true;
      await route.fulfill({
        status: 409,
        contentType: 'application/problem+json',
        json: {
          status: 409,
          code: 'HANDOVER_EXPECTED_CHANGED',
          title: 'Conflict',
          detail: 'Expected cash changed while confirming; current expected is 4200.00',
          currentExpected: 4200,
        },
      });
    });

    await page.goto('/app/collection/cash-handover');
    await page.getByTestId('confirm-btn-10').click();
    await page.getByTestId('confirm-cash-handed-input').fill('3500');
    await page.getByTestId('confirm-submit-btn').click();

    await expect(page.getByTestId('confirm-dialog-error')).toContainText('Figures changed: expected is now');
    await expect(page.getByTestId('confirm-expected-value')).toContainText('4,200.00');
  });

  test('P8: user without cash.handover.view is redirected to unauthorized and sees no menu entry', async ({ page }) => {
    await seedSession(page, ['home.view'], 30, [1]);

    await page.goto('/app/collection/cash-handover');
    await expect(page).toHaveURL(/\/unauthorized/);
    await expect(page.getByText('Cash handover')).toHaveCount(0);
  });
});
