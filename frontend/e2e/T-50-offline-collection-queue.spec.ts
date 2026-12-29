import { expect, test, type Page } from '@playwright/test';

const SESSION_STORAGE_KEY = 'sn.session';

function makeSummary() {
  return {
    date: '2026-12-28',
    todayEmiDue: 1000,
    overdueEarlierDue: 500,
    penaltyDue: 0,
    totalDue: 1500,
    collectedToday: 0,
    priorDayReversedTodayAmount: 0,
    reversedTodayAmount: 0,
    netMovementToday: 0,
    cashCollectedByMeToday: 0,
    loansDueCount: 1,
    loansCollectedTodayCount: 0,
    loansPendingCount: 1,
  };
}

function makeDueRow(overrides: Partial<Record<string, unknown>> = {}) {
  return {
    loanId: 101,
    loanNumber: 'BL-2026-101',
    borrowerId: 11,
    borrowerName: 'Asha Devi',
    borrowerPhone: '9845011122',
    branchId: 1,
    branchName: 'Bengaluru Main',
    loanStatus: 'OVERDUE',
    agentUserId: 7,
    agentName: 'Arjun Agent',
    instalmentAmount: 1000,
    todayEmiDue: 1000,
    overdueEarlierDue: 500,
    instalmentDue: 1500,
    instalmentOutstanding: 3000,
    penaltyDue: 0,
    bounceDue: 0,
    feeDue: 0,
    chargesDue: 0,
    totalDue: 1500,
    maxCollectible: 3000,
    overdueInstalments: 1,
    nextDueDate: '2026-12-28',
    paidToday: 0,
    collectionStatus: 'OVERDUE',
    pastTenure: false,
    endDate: '2027-06-28',
    ...overrides,
  };
}

async function seedSession(page: Page, actions: string[]) {
  await page.route('**/api/me/menu', async (route) => {
    await route.fulfill({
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
            key: 'collection',
            kind: 'GROUP',
            labelKey: 'menu.collection',
            label: 'Collection',
            path: null,
            icon: 'rupee',
            children: [
              {
                key: 'collection-screen',
                kind: 'ITEM',
                labelKey: 'menu.collection-screen',
                label: 'Collection',
                path: '/app/collection',
                icon: 'rupee',
                children: [],
              },
            ],
          },
        ],
        phoneBar: [{ key: 'home', labelKey: 'menu.home', label: 'Home', path: '/app/home', icon: 'home' }],
        landingPath: '/app/home',
      },
    });
  });

  await page.addInitScript(
    ({ key, value }) => {
      window.localStorage.setItem(key, JSON.stringify(value));
    },
    {
      key: SESSION_STORAGE_KEY,
      value: {
        status: 'authenticated',
        accessToken: 'test-token',
        user: {
          id: 7,
          username: 't50.agent',
          displayName: 'T50 Agent',
          workspaces: ['BUSINESS'],
          branchIds: [1],
        },
        workspace: 'BUSINESS',
        actions,
      },
    },
  );
}

async function mockCollectionApis(page: Page, state: { offline: boolean; duesCalls?: number } = { offline: false }) {
  await page.route('**/api/me/branches*', async (route) => {
    await route.fulfill({
      json: {
        scope: 'OWN',
        branches: [{ id: 1, code: 'B001', name: 'Bengaluru Main', regionId: 1, branchType: 'BOTH' }],
      },
    });
  });

  await page.route('**/api/collection/summary*', async (route) => {
    if (state.offline) {
      await route.abort('internetdisconnected');
      return;
    }
    await route.fulfill({ json: makeSummary() });
  });

  await page.route('**/api/collection/dues*', async (route) => {
    state.duesCalls = (state.duesCalls ?? 0) + 1;
    if (state.offline) {
      await route.abort('internetdisconnected');
      return;
    }
    await route.fulfill({
      json: {
        content: [makeDueRow()],
        totalElements: 1,
        totalPages: 1,
        number: 0,
        size: 20,
      },
    });
  });

  await page.route('**/api/lookups/PAYMENT_MODE*', async (route) => {
    if (state.offline) {
      await route.abort('internetdisconnected');
      return;
    }
    await route.fulfill({
      json: [
        { code: 'CASH', label: 'Cash', active: true, sortOrder: 1 },
        { code: 'UPI', label: 'UPI', active: true, sortOrder: 2 },
      ],
    });
  });
}

function trackErrors(page: Page): string[] {
  const errors: string[] = [];
  page.on('pageerror', (err) => errors.push(`pageerror: ${err.message}`));
  page.on('console', (msg) => {
    const text = msg.text();
    if (
      msg.type() === 'error'
      && !text.includes('status of 409')
      && !text.includes('ERR_INTERNET_DISCONNECTED')
    ) {
      errors.push(`console: ${text}`);
    }
  });
  page.on('response', (res) => {
    if (res.status() >= 500) {
      errors.push(`5xx: ${res.status()} ${res.url()}`);
    }
  });
  return errors;
}

test.describe('T-50 Offline collection queue on the phone', () => {
  test.use({ viewport: { width: 390, height: 844 } });

  test('E2E-1 & E2E-2: queue receipt offline and auto-sync when back online', async ({ page, context }) => {
    const errors = trackErrors(page);
    const networkState: { offline: boolean; duesCalls?: number } = { offline: false };
    await seedSession(page, ['home.view', 'collection.view', 'collection.record']);
    await mockCollectionApis(page, networkState);

    const postedRequestIds: string[] = [];
    await page.route('**/api/loans/101/receipts', async (route) => {
      const body = route.request().postDataJSON() as { requestId: string; amount: string };
      postedRequestIds.push(body.requestId);
      await route.fulfill({
        status: 201,
        json: {
          id: 901,
          receiptNumber: 'B001/26-27/00011',
          loanId: 101,
          loanNumber: 'BL-2026-101',
          borrowerName: 'Asha Devi',
          branchName: 'Bengaluru Main',
          receiptDate: '2026-12-28',
          recordedAt: '2026-12-28T10:05:00',
          amount: Number(body.amount),
          mode: 'CASH',
          modeLabel: 'Cash',
          reference: null,
          emiOnly: false,
          status: 'POSTED',
          collectedBy: 7,
          collectedByName: 'T50 Agent',
          recordedBy: 7,
          recordedByName: 'T50 Agent',
          penaltyApplied: 0,
          feeApplied: 0,
          interestApplied: 200,
          principalApplied: 300,
          allocations: [],
          outstandingAfter: 2500,
          instalmentDueAfter: 1000,
          chargesDueAfter: 0,
          journalEntryId: 88,
          replayed: false,
        },
      });
    });

    await page.goto('/app/collection');
    await expect(page.getByTestId('due-card-BL-2026-101')).toBeVisible();
    const duesCallsBeforeOffline = networkState.duesCalls ?? 0;

    // Go offline after dues + payment modes are cached.
    networkState.offline = true;
    await context.setOffline(true);
    await page.evaluate(() => window.dispatchEvent(new Event('offline')));

    await expect(page.getByTestId('offline-queue-banner')).toBeVisible();
    await expect(page.getByTestId('cached-dues-banner')).toBeVisible();
    await page.getByTestId('due-card-BL-2026-101').getByRole('button', { name: 'Collect' }).click();
    await expect(page.getByTestId('collect-sheet-dialog')).toBeVisible();
    await expect(page.getByTestId('offline-dues-notice')).toBeVisible();

    await page.getByTestId('receipt-amount-input').fill('500');
    await page.getByTestId('submit-receipt-btn').click();

    await expect(page.getByTestId('collect-sheet-dialog')).toBeHidden();
    await expect(page.getByTestId('due-card-queued-BL-2026-101')).toBeVisible();
    await expect(page.getByTestId('offline-queue-banner')).toContainText('1 pending');

    // Come back online: queue auto-syncs and receives server receipt number.
    networkState.offline = false;
    await context.setOffline(false);
    await page.evaluate(() => window.dispatchEvent(new Event('online')));

    await expect(page.getByTestId('offline-queue-banner')).toContainText('0 pending');
    await expect(page.getByTestId('offline-queue-banner')).toContainText('1 synced');
    // E2E-2: dues are re-fetched after a successful sync.
    await expect.poll(() => networkState.duesCalls ?? 0).toBeGreaterThan(duesCallsBeforeOffline);
    expect(postedRequestIds).toHaveLength(1);
    expect(postedRequestIds[0]).toMatch(/^[0-9a-zA-Z-]{8,64}$/);

    await page.getByTestId('offline-view-queue-btn').click();
    await expect(page.getByTestId('offline-queue-drawer')).toContainText('B001/26-27/00011');
    expect(errors).toEqual([]);
  });

  test('E2E-3: 409 CASH_LIMIT_EXCEEDED marks item FAILED, Retry reuses requestId, and Discard clears it', async ({ page, context }) => {
    const errors = trackErrors(page);
    await seedSession(page, ['home.view', 'collection.view', 'collection.record']);
    await mockCollectionApis(page);

    const postedRequestIds: string[] = [];
    await page.route('**/api/loans/101/receipts', async (route) => {
      const body = route.request().postDataJSON() as { requestId: string };
      postedRequestIds.push(body.requestId);
      await route.fulfill({
        status: 409,
        json: {
          status: 409,
          code: 'CASH_LIMIT_EXCEEDED',
          title: 'Cash limit exceeded',
          detail: 'Cash in hand limit of 5000 reached',
        },
      });
    });

    await page.goto('/app/collection');
    await expect(page.getByTestId('due-card-BL-2026-101')).toBeVisible();

    await context.setOffline(true);
    await page.evaluate(() => window.dispatchEvent(new Event('offline')));

    await page.getByTestId('due-card-BL-2026-101').getByRole('button', { name: 'Collect' }).click();
    await page.getByTestId('receipt-amount-input').fill('500');
    await page.getByTestId('submit-receipt-btn').click();

    await context.setOffline(false);
    await page.evaluate(() => window.dispatchEvent(new Event('online')));

    await expect(page.getByTestId('offline-queue-banner')).toContainText('1 failed');
    await page.getByTestId('offline-view-queue-btn').click();
    await expect(page.getByTestId('offline-queue-drawer')).toContainText('Cash in hand limit of 5000 reached');

    await page.getByRole('button', { name: 'Retry' }).click();
    await expect.poll(() => postedRequestIds.length).toBe(2);
    await expect(page.getByTestId('offline-queue-banner')).toContainText('1 failed');
    await expect(page.getByTestId('offline-queue-drawer')).toContainText('Cash in hand limit of 5000 reached');
    expect(postedRequestIds[0]).toMatch(/^[0-9a-zA-Z-]{8,64}$/);
    expect(postedRequestIds[1]).toBe(postedRequestIds[0]);

    await page.getByRole('button', { name: 'Discard' }).click();
    await page.getByRole('dialog').getByRole('button', { name: 'Discard' }).click();
    await expect(page.getByTestId('offline-queue-drawer')).toContainText('No queued receipts.');
    expect(errors).toEqual([]);
  });

  test('E2E-4: view-only user offline sees cached dues without Collect or queue-write controls', async ({ page, context }) => {
    const errors = trackErrors(page);
    const networkState = { offline: false };
    await seedSession(page, ['home.view', 'collection.view']);
    await mockCollectionApis(page, networkState);

    await page.goto('/app/collection');
    await expect(page.getByTestId('due-card-BL-2026-101')).toBeVisible();

    networkState.offline = true;
    await context.setOffline(true);
    await page.evaluate(() => window.dispatchEvent(new Event('offline')));

    await expect(page.getByTestId('offline-queue-banner')).toBeHidden();
    await expect(page.getByTestId('cached-dues-banner')).toBeVisible();
    await expect(page.getByTestId('due-card-BL-2026-101').getByRole('button', { name: 'Collect' })).toBeHidden();
    expect(errors).toEqual([]);
  });
});
