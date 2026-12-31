import { expect, test, type Page } from '@playwright/test';

const SESSION_STORAGE_KEY = 'sn.session';

function makeReceipt(overrides: Partial<Record<string, unknown>> = {}) {
  return {
    id: 7,
    receiptNumber: 'B001/25-26/00001',
    loanId: 42,
    loanNumber: 'BL-2026-0042',
    borrowerName: 'Asha Traders',
    branchName: 'Bengaluru Main',
    receiptDate: '2026-02-20',
    recordedAt: '2026-02-20T10:30:00',
    amount: 1000,
    mode: 'CASH',
    modeLabel: 'Cash',
    reference: null,
    emiOnly: false,
    status: 'POSTED',
    collectedBy: 5,
    collectedByName: 'Agent Five',
    recordedBy: 1,
    recordedByName: 'Admin User',
    penaltyApplied: 0,
    feeApplied: 0,
    interestApplied: 150,
    principalApplied: 850,
    allocations: [],
    outstandingAfter: 9000,
    instalmentDueAfter: 0,
    chargesDueAfter: 0,
    journalEntryId: 101,
    replayed: false,
    reversesReceiptId: null,
    reversesReceiptNumber: null,
    reversalReason: null,
    reversedByReceiptId: null,
    reversedByReceiptNumber: null,
    reversal: {
      canRequest: true,
      canReportBounce: false,
      pendingRequestId: null,
      blockedReason: null,
      windowEndsOn: null,
      bounceWindowEndsOn: null,
    },
    ...overrides,
  };
}

function makeReversalRow(overrides: Partial<Record<string, unknown>> = {}) {
  return {
    id: 11,
    kind: 'CORRECTION',
    status: 'PENDING',
    loanId: 42,
    loanNumber: 'BL-2026-0042',
    branchName: 'Bengaluru Main',
    receiptId: 7,
    receiptNumber: 'B001/25-26/00001',
    receiptDate: '2026-02-20',
    amount: 1000,
    mode: 'CASH',
    reference: null,
    reason: 'Posted to wrong loan',
    requestedBy: 2,
    requestedByName: 'Maker User',
    requestedAt: '2026-02-21T10:00:00',
    decidedBy: null,
    decidedByName: null,
    decidedAt: null,
    decisionNote: null,
    reversalReceiptId: null,
    reversalReceiptNumber: null,
    bounceCharge: null,
    canDecide: true,
    selfApproved: false,
    canCancel: false,
    ...overrides,
  };
}

async function seedSession(page: Page, actions: string[], userId = 1) {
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
    if (actions.includes('collection.reversal.view')) {
      items.push({
        key: 'receipt-reversals',
        kind: 'ITEM',
        labelKey: 'menu.receipt-reversals',
        label: 'Receipt reversals',
        path: '/app/collection/reversals',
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
      id: userId,
      username: `user${userId}`,
      displayName: `User ${userId}`,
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

test.describe('T-38 Receipt reversal and cheque bounce', () => {
  test('P1 & P3: CASH receipt shows Request reversal only, validates reason, and posts CORRECTION', async ({ page }) => {
    const consoleErrors: string[] = [];
    page.on('console', (msg) => {
      if (msg.type() === 'error') consoleErrors.push(msg.text());
    });

    await seedSession(page, ['home.view', 'collection.view', 'collection.reversal.request']);
    let requested = false;
    let postCount = 0;
    const capturedBodies: Array<Record<string, unknown>> = [];

    // T-48: the receipt page also loads the delivery history; keep it empty here.

    await page.route('**/api/receipts/*/messages', (route) =>

      route.fulfill({ status: 200, contentType: 'application/json', body: '[]' }),

    );

    await page.route('**/api/receipts/7', async (route) => {
      if (requested) {
        await route.fulfill({
          json: makeReceipt({
            reversal: {
              canRequest: false,
              canReportBounce: false,
              pendingRequestId: 11,
              blockedReason: 'REVERSAL_ALREADY_PENDING',
              windowEndsOn: null,
            },
          }),
        });
      } else {
        await route.fulfill({ json: makeReceipt() });
      }
    });

    await page.route('**/api/receipts/7/reversal-requests', async (route) => {
      postCount++;
      capturedBodies.push(route.request().postDataJSON() as Record<string, unknown>);
      requested = true;
      await route.fulfill({ status: 201, json: makeReversalRow() });
    });

    await page.goto('/app/receipts/7');
    await expect(page.getByRole('button', { name: 'Request reversal' })).toBeVisible();
    await expect(page.getByRole('button', { name: 'Report cheque bounce' })).toBeHidden();

    await page.getByRole('button', { name: 'Request reversal' }).click();
    await page.getByLabel('Reason').fill('short');
    await page.getByRole('button', { name: 'Submit request' }).click();
    await expect(page.getByText('Reason must be between 10 and 500 characters')).toBeVisible();
    expect(postCount).toBe(0);

    await page.getByLabel('Reason').fill('Wrong loan account posted');
    await page.getByRole('button', { name: 'Submit request' }).click();
    await expect(page.getByText('Reversal pending approval')).toBeVisible();
    expect(postCount).toBe(1);
    expect(capturedBodies[0]?.kind).toBe('CORRECTION');
    expect(consoleErrors).toEqual([]);
  });

  test('P2 & P4: CHEQUE receipt shows both buttons; blockedReason hides buttons with hint', async ({ page }) => {
    await seedSession(page, ['home.view', 'collection.view', 'collection.reversal.request']);
    // T-48: the receipt page also loads the delivery history; keep it empty here.
    await page.route('**/api/receipts/*/messages', (route) =>
      route.fulfill({ status: 200, contentType: 'application/json', body: '[]' }),
    );
    await page.route('**/api/receipts/7', async (route) => {
      await route.fulfill({
        json: makeReceipt({
          mode: 'CHEQUE',
          modeLabel: 'Cheque',
          reference: '123456',
          reversal: {
            canRequest: true,
            canReportBounce: true,
            pendingRequestId: null,
            blockedReason: null,
            windowEndsOn: null,
          },
        }),
      });
    });

    await page.goto('/app/receipts/7');
    await expect(page.getByRole('button', { name: 'Request reversal' })).toBeVisible();
    await expect(page.getByRole('button', { name: 'Report cheque bounce' })).toBeVisible();

    // T-48: the receipt page also loads the delivery history; keep it empty here.

    await page.route('**/api/receipts/*/messages', (route) =>

      route.fulfill({ status: 200, contentType: 'application/json', body: '[]' }),

    );

    await page.route('**/api/receipts/8', async (route) => {
      await route.fulfill({
        json: makeReceipt({
          id: 8,
          reversal: {
            canRequest: false,
            canReportBounce: false,
            pendingRequestId: null,
            blockedReason: 'REVERSAL_WINDOW_PASSED',
            windowEndsOn: '2026-02-27',
          },
        }),
      });
    });

    await page.goto('/app/receipts/8');
    await expect(page.getByRole('button', { name: 'Request reversal' })).toBeHidden();
    await expect(page.getByTestId('reversal-blocked-hint')).toContainText('27-02-2026');
  });

  test('P5, P6, P7 & P10: ReversalsPage approve, reject, own-request rules, and receipt search', async ({ page }) => {
    const consoleErrors: string[] = [];
    page.on('console', (msg) => {
      if (msg.type() === 'error') consoleErrors.push(msg.text());
    });

    await seedSession(page, [
      'home.view',
      'collection.view',
      'collection.reversal.view',
      'collection.reversal.approve',
    ], 1);

    let pendingRows = [makeReversalRow()];
    let rejectPosts = 0;
    let approvePosts = 0;

    await page.route('**/api/receipt-reversals*', async (route) => {
      const url = new URL(route.request().url());
      if (url.pathname === '/api/receipt-reversals') {
        const status = url.searchParams.get('status') || 'PENDING';
        const content = status === 'PENDING' ? pendingRows : [];
        await route.fulfill({
          json: { content, totalElements: content.length, number: 0, size: 20 },
        });
        return;
      }
      await route.fallback();
    });

    await page.route('**/api/receipt-reversals/11/reject', async (route) => {
      rejectPosts++;
      pendingRows = [];
      await route.fulfill({ json: makeReversalRow({ status: 'REJECTED' }) });
    });

    await page.route('**/api/receipt-reversals/11/approve', async (route) => {
      approvePosts++;
      pendingRows = [];
      await route.fulfill({
        json: makeReversalRow({
          status: 'APPROVED',
          reversalReceiptId: 99,
          reversalReceiptNumber: 'B001/25-26/00002',
        }),
      });
    });

    await page.goto('/app/collection/reversals');
    await expect(page.getByText('Pending (1)')).toBeVisible();

    // P6: reject validation then valid reject
    await page.getByRole('button', { name: 'Reject' }).click();
    await page.getByRole('button', { name: 'Confirm reject' }).click();
    await expect(page.getByText('Note must be between 10 and 500 characters')).toBeVisible();
    expect(rejectPosts).toBe(0);
    await page.getByLabel('Rejection note').fill('Receipt belongs to branch B002');
    await page.getByRole('button', { name: 'Confirm reject' }).click();
    await expect.poll(() => rejectPosts).toBe(1);
    await expect(page.getByText('Reversal request rejected')).toBeVisible();
    await expect(page.getByText('Pending (0)')).toBeVisible();

    // Restore pending row for P5 approve
    pendingRows = [makeReversalRow()];
    await page.reload();
    await expect(page.getByText('Pending (1)')).toBeVisible();

    // P5: approve
    await page.getByRole('button', { name: 'Approve' }).click();
    await page.getByRole('button', { name: 'Confirm approve' }).click();
    await expect.poll(() => approvePosts).toBe(1);
    await expect(page.getByText('Reversal approved (B001/25-26/00002)')).toBeVisible();
    await expect(page.getByText('Pending (0)')).toBeVisible();
    await expect(page.locator('tbody tr').filter({ hasText: 'B001/25-26/00001' })).toHaveCount(0);

    // P7: own request (canDecide=false, canCancel=true) then self-approval warning (canDecide=true, requestedBy=1)
    pendingRows = [
      makeReversalRow({ id: 12, requestedBy: 1, canDecide: false, canCancel: true }),
      makeReversalRow({ id: 13, requestedBy: 1, canDecide: true, canCancel: true }),
    ];
    await page.reload();
    const row12 = page.locator('tbody tr').nth(0);
    await expect(row12.getByRole('button', { name: 'Cancel' })).toBeVisible();
    await expect(row12.getByRole('button', { name: 'Approve' })).toBeHidden();

    const row13 = page.locator('tbody tr').nth(1);
    await row13.getByRole('button', { name: 'Approve' }).click();
    await expect(page.getByText('You are approving your own request; this is recorded')).toBeVisible();
    await page.getByRole('button', { name: 'Cancel' }).click();

    // P10: receipt-number search navigates to /app/receipts/7
    let byNumberUrl = '';
    await page.route('**/api/receipts/by-number*', async (route) => {
      byNumberUrl = route.request().url();
      await route.fulfill({ json: makeReceipt() });
    });
    // T-48: the receipt page also loads the delivery history; keep it empty here.
    await page.route('**/api/receipts/*/messages', (route) =>
      route.fulfill({ status: 200, contentType: 'application/json', body: '[]' }),
    );
    await page.route('**/api/receipts/7', async (route) => {
      await route.fulfill({ json: makeReceipt() });
    });
    await page.getByLabel('Receipt number').fill('B001/25-26/00001');
    await page.getByRole('button', { name: 'Open' }).click();
    await expect(page).toHaveURL(/\/app\/receipts\/7$/);
    expect(byNumberUrl).toContain('receiptNumber=B001%2F25-26%2F00001');
    expect(consoleErrors).toEqual([]);
  });

  test('P8: Reversed receipt shows REVERSED chip, Reversed by line, and print CANCELLED stamp', async ({ page }) => {
    await seedSession(page, ['home.view', 'collection.view']);
    // T-48: the receipt page also loads the delivery history; keep it empty here.
    await page.route('**/api/receipts/*/messages', (route) =>
      route.fulfill({ status: 200, contentType: 'application/json', body: '[]' }),
    );
    await page.route('**/api/receipts/7', async (route) => {
      await route.fulfill({
        json: makeReceipt({
          status: 'REVERSED',
          reversedByReceiptId: 99,
          reversedByReceiptNumber: 'B001/25-26/00002',
          reversedByReceiptDate: '2026-02-22',
          reversedByReason: 'CORRECTION: Posted to wrong loan',
          reversedByUserName: 'Branch Manager',
          reversal: null,
        }),
      });
    });

    await page.goto('/app/receipts/7');
    await expect(page.getByText('REVERSED', { exact: true })).toBeVisible();
    await expect(page.getByTestId('reversed-by-line')).toHaveText(
      'Reversed by B001/25-26/00002 on 22-02-2026: CORRECTION: Posted to wrong loan',
    );
    await page.emulateMedia({ media: 'print' });
    await expect(page.getByTestId('receipt-cancelled-stamp')).toBeVisible();
  });

  test('P9: User without collection.reversal.view is redirected to /unauthorized and menu item is absent', async ({ page }) => {
    await seedSession(page, ['home.view', 'collection.view']);
    await page.goto('/app/collection/reversals');
    await expect(page).toHaveURL(/\/unauthorized$/);
    await expect(page.getByText('Receipt reversals')).toBeHidden();
  });

  test('P11: Recording CHEQUE 123456 displays stored reference 123456/2 on receipt card', async ({ page }) => {
    await seedSession(page, ['home.view', 'collection.record', 'collection.view']);
    await page.route('**/api/lookups/PAYMENT_MODE', async (route) => {
      await route.fulfill({
        json: [
          { id: 1, code: 'CASH', label: 'Cash', sortOrder: 1, active: true, version: 0 },
          { id: 2, code: 'CHEQUE', label: 'Cheque', sortOrder: 2, active: true, version: 0 },
        ],
      });
    });
    await page.route('**/api/loans/by-number*', async (route) => {
      await route.fulfill({
        json: {
          loanId: 42,
          loanNumber: 'BL-2026-0042',
          borrowerName: 'Asha Traders',
          branchId: 1,
          branchName: 'Bengaluru Main',
          status: 'ACTIVE',
          productName: 'Business loan',
          instalmentAmount: 500,
          cachedOutstanding: 5000,
        },
      });
    });
    await page.route('**/api/loans/42/dues*', async (route) => {
      await route.fulfill({
        json: {
          loanId: 42,
          loanNumber: 'BL-2026-0042',
          asOf: '2026-02-20',
          instalmentDue: 500,
          instalmentOutstanding: 5000,
          chargesDue: 0,
          totalDue: 500,
          maxCollectible: 5000,
          emiOnlyCap: 5000,
          nextDueDate: '2026-02-20',
          overdueInstalments: 1,
          plan: null,
        },
      });
    });
    await page.route('**/api/loans/42/receipts', async (route) => {
      await route.fulfill({
        status: 201,
        json: makeReceipt({
          id: 55,
          mode: 'CHEQUE',
          modeLabel: 'Cheque',
          reference: '123456/2',
          amount: 500,
        }),
      });
    });
    // T-48: the receipt page also loads the delivery history; keep it empty here.
    await page.route('**/api/receipts/*/messages', (route) =>
      route.fulfill({ status: 200, contentType: 'application/json', body: '[]' }),
    );
    await page.route('**/api/receipts/55', async (route) => {
      await route.fulfill({
        json: makeReceipt({
          id: 55,
          mode: 'CHEQUE',
          modeLabel: 'Cheque',
          reference: '123456/2',
          amount: 500,
        }),
      });
    });

    await page.goto('/app/collection/receipt');
    await page.getByLabel(/loan number/i).fill('BL-2026-0042');
    await page.getByRole('button', { name: /find|search/i }).click();
    await page.getByLabel(/amount/i).fill('500');
    await page.getByTestId('mode-CHEQUE').click();
    await page.getByTestId('receipt-reference-input').fill('123456');
    await page.getByTestId('submit-receipt-btn').click();

    await expect(page).toHaveURL(/\/app\/receipts\/55$/);
    await expect(page.getByText('123456/2')).toBeVisible();
  });
});
