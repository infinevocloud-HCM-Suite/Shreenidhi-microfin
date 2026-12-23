import { expect, test, type Page } from '@playwright/test';

const SESSION_STORAGE_KEY = 'sn.session';

function makeSummary(overrides: Partial<Record<string, unknown>> = {}) {
  return {
    date: '2026-12-22',
    todayEmiDue: 1500,
    overdueEarlierDue: 800,
    penaltyDue: 150,
    totalDue: 2450,
    collectedToday: 500,
    priorDayReversedTodayAmount: 0,
    reversedTodayAmount: 0,
    netMovementToday: 500,
    cashCollectedByMeToday: 350,
    loansDueCount: 2,
    loansCollectedTodayCount: 1,
    loansPendingCount: 1,
    ...overrides,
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
    overdueEarlierDue: 800,
    instalmentDue: 1800,
    instalmentOutstanding: 3000,
    penaltyDue: 150,
    bounceDue: 0,
    feeDue: 0,
    chargesDue: 150,
    totalDue: 1950,
    maxCollectible: 3150,
    overdueInstalments: 1,
    nextDueDate: '2026-12-22',
    paidToday: 0,
    collectionStatus: 'OVERDUE',
    pastTenure: false,
    endDate: '2027-06-22',
    ...overrides,
  };
}

function makeHistoryRow(overrides: Partial<Record<string, unknown>> = {}) {
  const receiptOverrides = (overrides.receipt as Record<string, unknown> | undefined) ?? {};
  return {
    loanId: 101,
    loanNumber: 'BL-2026-101',
    borrowerName: 'Asha Devi',
    branchName: 'Bengaluru Main',
    ...overrides,
    receipt: {
      id: 901,
      receiptNumber: 'RCP-2026-0901',
      receiptDate: '2026-12-22',
      recordedAt: '2026-12-22T10:30:00',
      amount: 500,
      mode: 'CASH',
      modeLabel: 'Cash',
      reference: null,
      emiOnly: false,
      status: 'POSTED',
      collectedBy: 7,
      collectedByName: 'Arjun Agent',
      recordedBy: 7,
      recordedByName: 'Arjun Agent',
      penaltyApplied: 50,
      feeApplied: 0,
      interestApplied: 100,
      principalApplied: 350,
      reversal: false,
      ...receiptOverrides,
    },
  };
}

async function seedSession(
  page: Page,
  actions: string[],
  options: { workspace?: 'BUSINESS' | 'GROUP'; branchIds?: number[] } = {},
) {
  const workspace = options.workspace ?? 'BUSINESS';
  const branchIds = options.branchIds ?? [1];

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
    if (actions.includes('collection.view')) {
      items.push({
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
      });
    }
    await route.fulfill({
      json: {
        workspace,
        items,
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
          username: 't20.e2e',
          displayName: 'T20 Agent',
          workspaces: [workspace],
          branchIds,
        },
        workspace,
        actions,
      },
    },
  );
}

async function mockBranches(
  page: Page,
  scope: 'ALL' | 'BRANCH' | 'OWN',
  branches = [
    { id: 1, code: 'B001', name: 'Bengaluru Main', regionId: 1, branchType: 'BOTH' },
    { id: 2, code: 'B002', name: 'Mysuru Branch', regionId: 1, branchType: 'BOTH' },
  ],
) {
  await page.route('**/api/me/branches*', async (route) => {
    await route.fulfill({ json: { scope, branches } });
  });
}

function trackErrors(page: Page): string[] {
  const errors: string[] = [];
  page.on('pageerror', (err) => errors.push(`pageerror: ${err.message}`));
  page.on('console', (msg) => {
    if (msg.type() === 'error' && !msg.text().includes('status of 409')) {
      errors.push(`console: ${msg.text()}`);
    }
  });
  page.on('response', (res) => {
    if (res.status() >= 500) {
      errors.push(`5xx: ${res.status()} ${res.url()}`);
    }
  });
  return errors;
}

test.describe('T-20 Collection Screen', () => {
  test('P1 & P2: desktop summary, default dues, filters, multi/one-branch collectors, history, and URL persistence', async ({
    page,
  }) => {
    const errors = trackErrors(page);
    await page.setViewportSize({ width: 1280, height: 800 });
    await seedSession(page, [
      'home.view',
      'collection.view',
      'collection.record',
      'penalty.view',
      'lookup.read',
      'account.branches',
    ]);
    await mockBranches(page, 'ALL');

    const duesRequests: string[] = [];
    const historyRequests: string[] = [];
    const collectorRequests: string[] = [];

    const openRow = makeDueRow({ loanId: 101, loanNumber: 'BL-OPEN-1', totalDue: 1950 });
    const closedPaidRow = makeDueRow({
      loanId: 102,
      loanNumber: 'BL-CLOSED-2',
      loanStatus: 'CLOSED',
      totalDue: 0,
      todayEmiDue: 0,
      overdueEarlierDue: 0,
      penaltyDue: 0,
      paidToday: 500,
      collectionStatus: 'PAID_TODAY',
    });

    await page.route('**/api/collection/summary*', async (route) => {
      await route.fulfill({ json: makeSummary() });
    });
    await page.route('**/api/collection/dues*', async (route) => {
      const url = new URL(route.request().url());
      duesRequests.push(url.search);
      await route.fulfill({
        json: {
          content: [openRow, closedPaidRow],
          totalElements: 2,
          totalPages: 1,
          number: 0,
          size: 20,
        },
      });
    });
    await page.route('**/api/collection/history*', async (route) => {
      const url = new URL(route.request().url());
      historyRequests.push(url.search);
      await route.fulfill({
        json: {
          content: [makeHistoryRow()],
          totalElements: 1,
          totalPages: 1,
          number: 0,
          size: 20,
        },
      });
    });
    await page.route('**/api/collection/filters/collectors*', async (route) => {
      collectorRequests.push(route.request().url());
      await route.fulfill({
        json: [{ id: 7, label: 'Arjun Agent' }, { id: 8, label: 'Bala Collector' }],
      });
    });
    await page.route('**/api/lookups/PAYMENT_MODE', async (route) => {
      await route.fulfill({
        json: [
          { id: 1, code: 'CASH', label: 'Cash', sortOrder: 1, active: true, version: 0 },
          { id: 2, code: 'UPI', label: 'UPI', sortOrder: 2, active: true, version: 0 },
        ],
      });
    });
    await page.route('**/api/receipts/901', async (route) => {
      await route.fulfill({
        json: {
          ...makeHistoryRow().receipt,
          loanId: 101,
          loanNumber: 'BL-OPEN-1',
          borrowerName: 'Asha Devi',
          branchName: 'Bengaluru Main',
          allocations: [],
          outstandingAfter: 1000,
          instalmentDueAfter: 1000,
          chargesDueAfter: 0,
          journalEntryId: 1,
          replayed: false,
        },
      });
    });

    await page.goto('/app/home');
    await page.getByRole('button', { name: 'Collection' }).first().click();
    await page.getByRole('button', { name: 'Collection' }).nth(1).click();
    await expect(page).toHaveURL(/\/app\/collection/);

    // P1: summary cards & counts + default dues request (no status param) + Collect hidden on CLOSED row
    await expect(page.getByText('Cash collected by me today')).toBeVisible();
    await expect(page.getByTestId('summary-cashByMeToday')).toContainText('₹350');
    await expect(page.getByTestId('summary-loansDueCount')).toHaveText('2');
    await expect(page.getByTestId('summary-loansCollectedCount')).toHaveText('1');
    await expect(page.getByTestId('summary-loansPendingCount')).toHaveText('1');
    expect(duesRequests[0]).not.toContain('status=');
    expect(duesRequests[0]).not.toContain('sort=loanNumber');
    // Reversal figures (rule 8) are on screen
    await expect(page.getByTestId('summary-priorDayReversed')).toContainText('₹0');
    await expect(page.getByTestId('summary-netMovement')).toContainText('₹500');
    // Rows keep the server order (totalDue desc): 1,950 before 0
    const dueRows = page.locator('[data-testid^="due-row-"]');
    await expect(dueRows).toHaveCount(2);
    await expect(dueRows.nth(0)).toHaveAttribute('data-testid', 'due-row-BL-OPEN-1');
    await expect(dueRows.nth(1)).toHaveAttribute('data-testid', 'due-row-BL-CLOSED-2');

    const openRowLoc = page.getByTestId('due-row-BL-OPEN-1');
    await expect(openRowLoc.getByRole('button', { name: 'Collect' })).toBeVisible();
    const closedRowLoc = page.getByTestId('due-row-BL-CLOSED-2');
    await expect(closedRowLoc.getByRole('button', { name: 'Collect' })).toHaveCount(0);

    // P2: Held by disabled until a branch is picked (multi-branch)
    const heldBySelect = page.getByLabel('Held by');
    await expect(heldBySelect).toHaveAttribute('aria-disabled', 'true');

    await page.getByLabel('Branch').click();
    await page.getByRole('option', { name: 'Bengaluru Main' }).click();
    await expect(heldBySelect).not.toHaveAttribute('aria-disabled', 'true');
    await heldBySelect.click();
    await page.getByRole('option', { name: 'Arjun Agent' }).click();
    await expect(page).toHaveURL(/heldBy=7/);
    // heldBy and branchId go on the Dues request itself, not only into the URL
    await expect.poll(() => duesRequests.some((q) => q.includes('heldBy=7') && q.includes('branchId=1'))).toBe(true);
    expect(duesRequests.some((q) => q.includes('collectedBy='))).toBe(false);

    // Search
    const search = page.getByLabel('Loan # / customer / phone');
    await search.fill('asha');
    await search.press('Enter');
    await expect.poll(() => duesRequests.some((q) => q.includes('q=asha') && q.includes('heldBy=7'))).toBe(true);
    await search.fill('');
    await search.press('Enter');
    await expect(page).not.toHaveURL(/q=asha/);

    // Status = ALL, then DUE + OVERDUE
    await page.getByLabel('Status').click();
    const allOpt = page.getByRole('option', { name: 'All statuses', exact: true });
    await allOpt.click();
    await expect(allOpt).toHaveAttribute('aria-selected', 'true');
    await expect.poll(() => duesRequests.some((q) => q.includes('status=ALL'))).toBe(true);
    await allOpt.click();
    await expect(allOpt).toHaveAttribute('aria-selected', 'false');
    const dueOpt = page.getByRole('option', { name: 'Due', exact: true });
    await dueOpt.click();
    await expect(dueOpt).toHaveAttribute('aria-selected', 'true');
    const overdueOpt = page.getByRole('option', { name: 'Overdue', exact: true });
    await overdueOpt.click();
    await expect(overdueOpt).toHaveAttribute('aria-selected', 'true');
    await page.keyboard.press('Escape');
    await expect(page).toHaveURL(/status=DUE/);
    await expect(page).toHaveURL(/status=OVERDUE/);
    await expect.poll(() => {
      const last = duesRequests[duesRequests.length - 1];
      return last.includes('DUE') && last.includes('OVERDUE') && !last.includes('ALL') && last.includes('heldBy=7');
    }).toBe(true);

    // Reload keeps filters in URL
    await page.reload();
    await expect(page).toHaveURL(/branchId=1/);
    await expect(page).toHaveURL(/heldBy=7/);

    // Switch to History tab
    await page.getByRole('tab', { name: 'History' }).click();
    await expect(page).toHaveURL(/tab=history/);
    await expect(page.getByLabel('Collected by')).toBeVisible();
    await page.getByLabel('Branch').click();
    await page.getByRole('option', { name: 'Bengaluru Main' }).click();
    await page.getByLabel('Collected by').click();
    await page.getByRole('option', { name: 'Bala Collector' }).click();
    await expect(page).toHaveURL(/collectedBy=8/);
    await page.getByLabel('Mode').click();
    await page.getByRole('option', { name: 'Cash', exact: true }).click();
    await expect(page).toHaveURL(/mode=CASH/);
    await page.getByLabel('Include reversed').click();
    await expect(page).toHaveURL(/includeReversed=false/);
    await page.getByRole('textbox', { name: 'From', exact: true }).fill('01-12-2026');
    await page.getByRole('textbox', { name: 'To', exact: true }).fill('22-12-2026');
    await expect.poll(() => historyRequests.some((q) =>
      q.includes('collectedBy=8') && q.includes('mode=CASH') && q.includes('includeReversed=false')
      && q.includes('from=2026-12-01') && q.includes('to=2026-12-22'))).toBe(true);

    // History receipt link navigates to /app/receipts/901
    await page.getByRole('link', { name: 'RCP-2026-0901' }).click();
    await expect(page).toHaveURL(/\/app\/receipts\/901/);

    // One-branch auto-enable collectors on Dues
    await mockBranches(page, 'BRANCH', [
      { id: 1, code: 'B001', name: 'Bengaluru Main', regionId: 1, branchType: 'BOTH' },
    ]);
    await page.goto('/app/collection');
    await expect(page.getByLabel('Held by')).not.toHaveAttribute('aria-disabled', 'true');
    expect(collectorRequests.some((u) => u.includes('branchId=1'))).toBe(true);
    expect(errors).toEqual([]);
  });

  test('P3 & P4: Collect sheet (409 CASH_LIMIT_EXCEEDED + success ReceiptCard) and Penalties drawer waive refresh', async ({
    page,
  }) => {
    const errors = trackErrors(page);
    await page.setViewportSize({ width: 1280, height: 800 });
    await seedSession(page, [
      'home.view',
      'collection.view',
      'collection.record',
      'penalty.view',
      'penalty.waive',
      'lookup.read',
      'account.branches',
    ]);
    await mockBranches(page, 'BRANCH', [
      { id: 1, code: 'B001', name: 'Bengaluru Main', regionId: 1, branchType: 'BOTH' },
    ]);

    let summaryCalls = 0;
    let duesCalls = 0;
    let attempt = 0;
    let postedRequestId: string | null = null;
    let waivedCalled = false;

    await page.route('**/api/collection/summary*', async (route) => {
      summaryCalls++;
      await route.fulfill({ json: makeSummary({ collectedToday: summaryCalls > 1 ? 1500 : 500 }) });
    });
    await page.route('**/api/collection/dues*', async (route) => {
      duesCalls++;
      await route.fulfill({
        json: {
          content: [makeDueRow({ loanId: 101, loanNumber: 'BL-2026-101', totalDue: 1950 })],
          totalElements: 1,
          totalPages: 1,
          number: 0,
          size: 20,
        },
      });
    });
    await page.route('**/api/loans/101/dues*', async (route) => {
      await route.fulfill({
        json: {
          loanId: 101,
          loanNumber: 'BL-2026-101',
          asOf: '2026-12-22',
          instalmentDue: 1800,
          instalmentOutstanding: 3000,
          chargesDue: 150,
          totalDue: 1950,
          maxCollectible: 3150,
          emiOnlyCap: 3000,
          nextDueDate: '2026-12-22',
          overdueInstalments: 1,
          plan: null,
        },
      });
    });
    await page.route('**/api/lookups/PAYMENT_MODE', async (route) => {
      await route.fulfill({
        json: [{ id: 1, code: 'CASH', label: 'Cash', sortOrder: 1, active: true, version: 0 }],
      });
    });
    await page.route('**/api/collection/filters/collectors*', async (route) => {
      await route.fulfill({ json: [] });
    });
    await page.route('**/api/loans/101/receipts', async (route) => {
      attempt++;
      const body = route.request().postDataJSON() as { requestId?: string };
      postedRequestId = body.requestId ?? null;
      if (attempt === 1) {
        await route.fulfill({
          status: 409,
          json: {
            code: 'CASH_LIMIT_EXCEEDED',
            message: 'Cash limit exceeded',
            detail: 'Cash limit exceeded for today',
          },
        });
        return;
      }
      await route.fulfill({
        status: 201,
        json: {
          id: 950,
          receiptNumber: 'RCP-2026-0950',
          loanId: 101,
          loanNumber: 'BL-2026-101',
          borrowerName: 'Asha Devi',
          branchName: 'Bengaluru Main',
          receiptDate: '2026-12-22',
          recordedAt: '2026-12-22T12:00:00',
          amount: 1000,
          mode: 'CASH',
          modeLabel: 'Cash',
          reference: null,
          emiOnly: false,
          status: 'POSTED',
          collectedBy: 7,
          collectedByName: 'T20 Agent',
          recordedBy: 7,
          recordedByName: 'T20 Agent',
          penaltyApplied: 150,
          feeApplied: 0,
          interestApplied: 150,
          principalApplied: 700,
          allocations: [],
          outstandingAfter: 2150,
          instalmentDueAfter: 2150,
          chargesDueAfter: 0,
          journalEntryId: 50,
          replayed: false,
        },
      });
    });
    await page.route('**/api/loans/101/penalties*', async (route) => {
      await route.fulfill({
        json: {
          loanId: 101,
          loanNumber: 'BL-2026-101',
          borrowerName: 'Asha Devi',
          loanStatus: 'OVERDUE',
          productName: 'Vyapar Plus',
          filter: 'ALL',
          counts: {
            ALL: waivedCalled ? 0 : 1,
            UNPAID: waivedCalled ? 0 : 1,
            PARTLY_PAID: 0,
            PAID: 0,
            WAIVED: waivedCalled ? 1 : 0,
          },
          unpaidTotal: waivedCalled ? 0 : 150,
          totalCharged: 150,
          totalPaid: 0,
          totalWaived: waivedCalled ? 150 : 0,
          canWaive: true,
          waiveLimit: null,
          ruleType: 'PER_MISSED_INSTALMENT',
          items: waivedCalled
            ? []
            : [
                {
                  chargeId: 501,
                  installmentId: 1,
                  instalmentSeq: 1,
                  dueDate: '2026-12-01',
                  dpd: 21,
                  periodKey: '2026-12',
                  chargedOn: '2026-12-02',
                  amount: 150,
                  paid: 0,
                  waived: 0,
                  balance: 150,
                  status: 'UNPAID',
                  statusLabel: 'Unpaid',
                  reason: 'Late fee',
                  waivable: true,
                  waiver: null,
                },
              ],
        },
      });
    });
    await page.route('**/api/loans/101/penalties/501/waive', async (route) => {
      waivedCalled = true;
      await route.fulfill({
        json: {
          waiverId: 801,
          chargeId: 501,
          amount: 150,
          reason: 'Customer paid full EMI on settlement promise',
          approvedBy: 7,
          approvedByName: 'T20 Agent',
          waivedOn: '2026-12-22',
          journalEntryId: 90,
          unpaidTotalAfter: 0,
        },
      });
    });

    await page.goto('/app/collection');

    // P3: Collect -> 409 retains input -> retry -> ReceiptCard & refreshes dues/summary
    await page.getByTestId('due-row-BL-2026-101').getByRole('button', { name: 'Collect' }).click();
    const dialog = page.getByTestId('collect-sheet-dialog');
    await expect(dialog).toBeVisible();
    const amtInput = dialog.getByLabel(/Amount/i);
    await amtInput.fill('1000');
    await dialog.getByRole('button', { name: /Record receipt|Submit/i }).click();
    await expect(dialog.getByText(/Cash limit reached/i)).toBeVisible();
    await expect(amtInput).toHaveValue('1000');

    const prevDuesCalls = duesCalls;
    const prevSummaryCalls = summaryCalls;
    await dialog.getByRole('button', { name: /Record receipt|Submit/i }).click();
    expect(postedRequestId).toBeTruthy();
    await expect(dialog.getByTestId('receipt-card')).toBeVisible();
    await expect(dialog.getByText('RCP-2026-0950')).toBeVisible();
    expect(duesCalls).toBeGreaterThan(prevDuesCalls);
    expect(summaryCalls).toBeGreaterThan(prevSummaryCalls);
    await dialog.getByRole('button', { name: 'Done' }).click();

    // P4: Penalties drawer -> waive -> refreshes dues & summary
    await page.getByTestId('due-row-BL-2026-101').getByRole('button', { name: 'Penalties' }).click();
    const drawer = page.getByTestId('penalty-drawer');
    await expect(drawer).toBeVisible();
    const waiveBtn = drawer.getByRole('button', { name: 'Waive', exact: true });
    await expect(waiveBtn).toBeVisible();
    const beforeWaiveDues = duesCalls;
    const beforeWaiveSummary = summaryCalls;
    await waiveBtn.click();
    const reasonField = page.getByLabel(/Reason/i);
    await reasonField.fill('Customer paid full EMI on settlement promise');
    await page.getByRole('button', { name: /Confirm waive|Waive penalty|Submit/i }).click();
    await expect.poll(() => waivedCalled).toBe(true);
    await expect.poll(() => duesCalls).toBeGreaterThan(beforeWaiveDues);
    await expect.poll(() => summaryCalls).toBeGreaterThan(beforeWaiveSummary);
    expect(errors).toEqual([]);
  });

  test('P5: phone 390x844 OWN layout renders cards, hides Branch/people filters, tel: link, and full-screen Collect', async ({
    page,
  }) => {
    const errors = trackErrors(page);
    await page.setViewportSize({ width: 390, height: 844 });
    await seedSession(page, ['home.view', 'collection.view', 'collection.record', 'account.branches']);
    await mockBranches(page, 'OWN');

    await page.route('**/api/collection/summary*', async (route) => {
      await route.fulfill({ json: makeSummary() });
    });
    await page.route('**/api/collection/dues*', async (route) => {
      await route.fulfill({
        json: {
          content: [
            makeDueRow({ loanId: 101, loanNumber: 'BL-PHONE-1', borrowerPhone: '9845011122' }),
            makeDueRow({ loanId: 102, loanNumber: 'BL-NOPHONE', borrowerPhone: null }),
          ],
          totalElements: 2,
          totalPages: 1,
          number: 0,
          size: 20,
        },
      });
    });
    await page.route('**/api/collection/history*', async (route) => {
      await route.fulfill({
        json: {
          content: [makeHistoryRow()],
          totalElements: 1,
          totalPages: 1,
          number: 0,
          size: 20,
        },
      });
    });
    await page.route('**/api/loans/101/dues*', async (route) => {
      await route.fulfill({
        json: {
          loanId: 101,
          loanNumber: 'BL-PHONE-1',
          asOf: '2026-12-22',
          instalmentDue: 1800,
          instalmentOutstanding: 3000,
          chargesDue: 150,
          totalDue: 1950,
          maxCollectible: 3150,
          emiOnlyCap: 3000,
          nextDueDate: '2026-12-22',
          overdueInstalments: 1,
          plan: null,
        },
      });
    });
    await page.route('**/api/lookups/PAYMENT_MODE', async (route) => {
      await route.fulfill({ json: [{ id: 1, code: 'CASH', label: 'Cash', sortOrder: 1, active: true, version: 0 }] });
    });

    await page.goto('/app/collection');
    await expect(page.getByTestId('dues-card-list')).toBeVisible();
    await expect(page.getByTestId('dues-table')).toHaveCount(0);
    // Rule 14: one compact summary strip, no taller than a single card row
    const strip = page.getByTestId('collection-summary-strip');
    await expect(strip).toBeVisible();
    expect((await strip.boundingBox())!.height).toBeLessThan(80);
    await expect(page.getByLabel('Branch')).toHaveCount(0);
    await expect(page.getByLabel('Held by')).toHaveCount(0);

    const phoneCard = page.getByTestId('due-card-BL-PHONE-1');
    await expect(phoneCard.locator('a[href="tel:9845011122"]')).toBeVisible();
    await expect(page.getByTestId('due-card-BL-NOPHONE').locator('a[href^="tel:"]')).toHaveCount(0);

    // Full-screen collect sheet opens on phone
    await phoneCard.getByRole('button', { name: 'Collect' }).click();
    await expect(page.getByTestId('collect-sheet-dialog')).toBeVisible();
    const sheetBox = await page.locator('.MuiDialog-paperFullScreen').boundingBox();
    expect(sheetBox!.width).toBe(390);
    expect(sheetBox!.height).toBe(844);
    await page.getByTestId('collect-sheet-dialog').getByRole('button', { name: 'Close' }).click();

    // History card list on phone, Collected by hidden for OWN
    await page.getByRole('tab', { name: 'History' }).click();
    await expect(page.getByTestId('history-card-list')).toBeVisible();
    await expect(page.getByTestId('history-table')).toHaveCount(0);
    await expect(page.getByLabel('Branch')).toHaveCount(0);
    await expect(page.getByLabel('Collected by')).toHaveCount(0);
    await expect(page.getByTestId('history-card-list').getByText('Posted')).toBeVisible();
    expect(errors).toEqual([]);
  });

  test('P6, P7 & P8: permission hiding, GROUP workspace filter visibility, and unauthorized guard', async ({
    page,
  }) => {
    const errors = trackErrors(page);
    await page.setViewportSize({ width: 1280, height: 800 });

    // P6: collection.view only (no collection.record, penalty.view, lookup.read)
    await seedSession(page, ['home.view', 'collection.view', 'account.branches']);
    await mockBranches(page, 'ALL');
    await page.route('**/api/collection/summary*', async (route) => route.fulfill({ json: makeSummary() }));
    await page.route('**/api/collection/dues*', async (route) =>
      route.fulfill({ json: { content: [makeDueRow()], totalElements: 1, totalPages: 1, number: 0, size: 20 } }));
    await page.route('**/api/collection/history*', async (route) =>
      route.fulfill({ json: { content: [makeHistoryRow()], totalElements: 1, totalPages: 1, number: 0, size: 20 } }));
    await page.route('**/api/collection/filters/collectors*', async (route) => route.fulfill({ json: [] }));

    await page.goto('/app/collection');
    await expect(page.getByRole('button', { name: 'Collect' })).toHaveCount(0);
    await expect(page.getByRole('button', { name: 'Penalties' })).toHaveCount(0);
    await page.getByRole('tab', { name: 'History' }).click();
    await expect(page.getByLabel('Mode')).toHaveCount(0);
    await expect(page.getByRole('link', { name: 'RCP-2026-0901' })).toBeVisible();

    // P7: GROUP workspace hides "Held by" on Dues, shows "Collected by" on History, borrower shows "—"
    await seedSession(page, ['home.view', 'collection.view', 'account.branches'], { workspace: 'GROUP' });
    await page.route('**/api/collection/dues*', async (route) =>
      route.fulfill({
        json: {
          content: [makeDueRow({ loanNumber: 'GL-101', borrowerName: null, borrowerPhone: null, agentName: null })],
          totalElements: 1,
          totalPages: 1,
          number: 0,
          size: 20,
        },
      }));
    await page.goto('/app/collection');
    await expect(page.getByLabel('Held by')).toHaveCount(0);
    await expect(page.getByTestId('due-row-GL-101')).toContainText('—');
    await page.getByRole('tab', { name: 'History' }).click();
    await expect(page.getByLabel('Collected by')).toBeVisible();

    // P8: missing collection.view redirects to /unauthorized
    await seedSession(page, ['home.view']);
    await page.goto('/app/collection');
    await expect(page).toHaveURL(/\/unauthorized/);
    expect(errors).toEqual([]);
  });

  test('Summary load failure shows an error with Retry instead of silent dashes', async ({ page }) => {
    await page.setViewportSize({ width: 1280, height: 800 });
    await seedSession(page, ['home.view', 'collection.view', 'account.branches']);
    await mockBranches(page, 'ALL');
    let failing = true;
    await page.route('**/api/collection/summary*', async (route) => {
      if (failing) {
        await route.fulfill({ status: 500, json: { code: 'INTERNAL_ERROR', message: 'boom' } });
      } else {
        await route.fulfill({ json: makeSummary() });
      }
    });
    await page.route('**/api/collection/dues*', async (route) =>
      route.fulfill({ json: { content: [makeDueRow()], totalElements: 1, totalPages: 1, number: 0, size: 20 } }));
    await page.route('**/api/collection/filters/collectors*', async (route) => route.fulfill({ json: [] }));

    await page.goto('/app/collection');
    const alert = page.getByTestId('collection-summary-error');
    await expect(alert).toContainText('Could not load the summary figures.');
    await expect(page.getByTestId('summary-totalDue')).toHaveText('—');
    // The due list still works without the summary
    await expect(page.getByTestId('due-row-BL-2026-101')).toBeVisible();

    failing = false;
    await alert.getByRole('button', { name: 'Retry' }).click();
    await expect(alert).toHaveCount(0);
    await expect(page.getByTestId('summary-totalDue')).toContainText('₹2,450');
  });
});
