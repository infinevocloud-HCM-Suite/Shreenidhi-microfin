import { expect, test, type Page } from '@playwright/test';

const SESSION_STORAGE_KEY = 'sn.session';

function makeCentreSummary(overrides: Partial<Record<string, unknown>> = {}) {
  return {
    centreId: 10,
    centreNumber: 'G01/26-27/C0010',
    centreName: 'Shakti Pragati Kendra',
    branchId: 1,
    branchName: 'Group Main Branch',
    meetingDay: 'WED',
    meetingTime: '09:30:00',
    meetingPlace: 'Temple Hall',
    status: 'ACTIVE',
    currentAgentUserId: 7,
    currentAgentName: 'Asha Collector',
    activeMemberCount: 3,
    openLoanCount: 2,
    dueLoanCount: 2,
    collectedTodayCount: 0,
    todayEmiDue: 1000,
    overdueEarlierDue: 300,
    penaltyDue: 40,
    totalDue: 1340,
    collectedToday: 0,
    ...overrides,
  };
}

function makeSheetRow(overrides: Partial<Record<string, unknown>> = {}) {
  return {
    loanId: 101,
    loanNumber: 'GL-2026-101',
    borrowerId: 11,
    borrowerName: 'Kamala Bai',
    borrowerPhone: '9845011122',
    leader: true,
    loanStatus: 'ACTIVE',
    instalmentAmount: 500,
    todayEmiDue: 500,
    overdueEarlierDue: 0,
    instalmentDue: 500,
    instalmentOutstanding: 2000,
    penaltyDue: 0,
    bounceDue: 0,
    feeDue: 0,
    chargesDue: 0,
    totalDue: 500,
    maxCollectible: 2000,
    overdueInstalments: 0,
    nextDueDate: '2026-12-30',
    paidToday: 0,
    collectionStatus: 'DUE',
    pastTenure: false,
    ...overrides,
  };
}

function makeSheet(overrides: Partial<Record<string, unknown>> = {}) {
  return {
    date: '2026-12-30',
    centreId: 10,
    centreNumber: 'G01/26-27/C0010',
    centreName: 'Shakti Pragati Kendra',
    branchId: 1,
    branchName: 'Group Main Branch',
    meetingDay: 'WED',
    meetingTime: '09:30:00',
    meetingPlace: 'Temple Hall',
    status: 'ACTIVE',
    currentAgentUserId: 7,
    currentAgentName: 'Asha Collector',
    activeMemberCount: 3,
    todayEmiDue: 1000,
    overdueEarlierDue: 300,
    penaltyDue: 40,
    chargesDue: 40,
    totalDue: 1340,
    collectedToday: 0,
    cashCollectedByMeToday: 400,
    openLoanCount: 2,
    loansDueCount: 2,
    loansCollectedTodayCount: 0,
    loansPendingCount: 2,
    paymentModes: [
      { id: 1, code: 'CASH', label: 'Cash', sortOrder: 1, active: true },
      { id: 2, code: 'UPI', label: 'UPI', sortOrder: 2, active: true },
    ],
    collectors: [
      { id: 7, displayName: 'Asha Collector' },
      { id: 8, displayName: 'Ravi Backup' },
    ],
    rows: [
      makeSheetRow(),
      makeSheetRow({
        loanId: 102,
        loanNumber: 'GL-2026-102',
        borrowerId: 12,
        borrowerName: 'Lakshmi Devi',
        borrowerPhone: '9845022233',
        leader: false,
        loanStatus: 'OVERDUE',
        todayEmiDue: 500,
        overdueEarlierDue: 300,
        instalmentDue: 800,
        penaltyDue: 40,
        chargesDue: 40,
        totalDue: 840,
        maxCollectible: 2840,
        overdueInstalments: 1,
        collectionStatus: 'OVERDUE',
      }),
    ],
    ...overrides,
  };
}

function trackErrors(page: Page): string[] {
  const errors: string[] = [];
  page.on('console', (msg) => {
    if (msg.type() === 'error' && !msg.text().includes('status of 409')) {
      errors.push(`console: ${msg.text()}`);
    }
  });
  page.on('pageerror', (err) => errors.push(`pageerror: ${String(err)}`));
  page.on('response', (res) => {
    if (res.status() >= 500) {
      errors.push(`5xx: ${res.status()} ${res.url()}`);
    }
  });
  return errors;
}

async function seedSession(
  page: Page,
  actions: string[],
  options: {
    workspace?: 'BUSINESS' | 'GROUP';
    scope?: 'ALL' | 'BRANCH' | 'OWN';
    lang?: 'en' | 'kn';
  } = {},
) {
  const workspace = options.workspace ?? 'GROUP';
  const scope = options.scope ?? 'OWN';
  const lang = options.lang ?? 'en';

  await page.route('**/api/me/menu', async (route) => {
    interface MenuItemStub {
      key: string;
      kind: 'ITEM' | 'GROUP';
      labelKey: string;
      label: string;
      path: string | null;
      icon: string;
      children: MenuItemStub[];
    }
    const collectionChildren: MenuItemStub[] = [];
    if (actions.includes('collection.centre_sheet.view')) {
      collectionChildren.push({
        key: 'centre-collection',
        kind: 'ITEM',
        labelKey: 'menu.centre-collection',
        label: 'Centre collection',
        path: '/app/collection/centre-sheet',
        icon: 'rupee',
        children: [],
      });
    }
    const items: MenuItemStub[] = [
      {
        key: 'home',
        kind: 'ITEM',
        labelKey: 'menu.home',
        label: 'Home',
        path: '/app/home',
        icon: 'home',
        children: [],
      },
    ];
    if (collectionChildren.length > 0) {
      items.push({
        key: 'collection',
        kind: 'GROUP',
        labelKey: 'menu.collection',
        label: 'Collection',
        path: null,
        icon: 'rupee',
        children: collectionChildren,
      });
    }
    await route.fulfill({
      json: {
        workspace,
        items,
        phoneBar: [
          { key: 'home', labelKey: 'menu.home', label: 'Home', path: '/app/home', icon: 'home' },
        ],
        landingPath: '/app/home',
      },
    });
  });

  await page.route('**/api/me/branches**', async (route) => {
    await route.fulfill({
      json: {
        scope,
        branches: [
          { id: 1, code: 'G01', name: 'Group Main Branch', regionId: 1, branchType: 'GROUP' },
          ...(scope === 'ALL'
            ? [{ id: 2, code: 'G02', name: 'Group North Branch', regionId: 1, branchType: 'GROUP' }]
            : []),
        ],
      },
    });
  });

  const auth = {
    status: 'authenticated',
    accessToken: 'e2e-token',
    user: {
      id: 7,
      username: 'asha.collector',
      displayName: 'Asha Collector',
      workspaces: ['GROUP', 'BUSINESS'],
      branchIds: [1],
      preferredLanguage: lang,
    },
    workspace,
    actions,
  };

  await page.addInitScript(
    ({ key, value, language }) => {
      window.localStorage.setItem(key, JSON.stringify(value));
      window.localStorage.setItem('sn.lang', language);
    },
    { key: SESSION_STORAGE_KEY, value: auth, language: lang },
  );
}

test.describe('T-53 Group Centre Collection Sheet', () => {
  test('P1: OWN collector opens centre sheet, fills today due, mixes modes, and posts receipts', async ({
    page,
  }) => {
    const errors = trackErrors(page);
    await page.setViewportSize({ width: 1280, height: 800 });
    await seedSession(page, [
      'home.view',
      'collection.centre_sheet.view',
      'collection.record',
      'account.branches',
    ], { scope: 'OWN' });

    await page.route('**/api/group/centre-collections?*', async (route) => {
      await route.fulfill({
        json: { content: [makeCentreSummary()], totalElements: 1, totalPages: 1, number: 0, size: 20 },
      });
    });

    let postedPayload: Record<string, unknown> | null = null;
    await page.route('**/api/group/centre-collections/10', async (route) => {
      if (route.request().method() === 'GET') {
        await route.fulfill({ json: makeSheet() });
        return;
      }
      postedPayload = route.request().postDataJSON() as Record<string, unknown>;
      await route.fulfill({
        status: 201,
        json: {
          centreId: 10,
          centreNumber: 'G01/26-27/C0010',
          centreName: 'Shakti Pragati Kendra',
          receiptDate: '2026-12-30',
          collectedCount: 2,
          totalCollectedAmount: 1340,
          replayed: false,
          receipts: [
            {
              id: 501,
              receiptNumber: 'G01/26-27/R0501',
              loanId: 101,
              loanNumber: 'GL-2026-101',
              borrowerName: 'Kamala Bai',
              branchName: 'Group Main Branch',
              receiptDate: '2026-12-30',
              recordedAt: '2026-12-30T10:15:00',
              amount: 500,
              mode: 'CASH',
              modeLabel: 'Cash',
              reference: null,
              emiOnly: false,
              status: 'POSTED',
              collectedBy: 7,
              collectedByName: 'Asha Collector',
              recordedBy: 7,
              recordedByName: 'Asha Collector',
              penaltyApplied: 0,
              feeApplied: 0,
              interestApplied: 0,
              principalApplied: 500,
              allocations: [],
              outstandingAfter: 1500,
              instalmentDueAfter: 0,
              chargesDueAfter: 0,
              journalEntryId: 901,
              replayed: false,
            },
            {
              id: 502,
              receiptNumber: 'G01/26-27/R0502',
              loanId: 102,
              loanNumber: 'GL-2026-102',
              borrowerName: 'Lakshmi Devi',
              branchName: 'Group Main Branch',
              receiptDate: '2026-12-30',
              recordedAt: '2026-12-30T10:15:00',
              amount: 840,
              mode: 'UPI',
              modeLabel: 'UPI',
              reference: 'UTR-CENTRE-1',
              emiOnly: false,
              status: 'POSTED',
              collectedBy: 7,
              collectedByName: 'Asha Collector',
              recordedBy: 7,
              recordedByName: 'Asha Collector',
              penaltyApplied: 40,
              feeApplied: 0,
              interestApplied: 0,
              principalApplied: 800,
              allocations: [],
              outstandingAfter: 2000,
              instalmentDueAfter: 0,
              chargesDueAfter: 0,
              journalEntryId: 902,
              replayed: false,
            },
          ],
        },
      });
    });

    await page.goto('/app/collection/centre-sheet');
    // OWN scope hides Branch filter
    await expect(page.getByTestId('centre-filter-branch')).toHaveCount(0);
    await expect(page.getByTestId('centre-row-10')).toContainText('Shakti Pragati Kendra');

    await page.getByTestId('open-centre-10').click();
    await expect(page).toHaveURL(/centreId=10/);
    await expect(page.getByTestId('centre-sheet-heading')).toContainText('Shakti Pragati Kendra');
    await expect(page.getByTestId('leader-badge-101')).toBeVisible();

    await page.getByTestId('fill-today-due-btn').click();
    await expect(page.getByTestId('batch-selected-summary')).toContainText('2 loans selected');
    await expect(page.getByTestId('batch-selected-summary')).toContainText('1,340');

    // Switch row 102 to UPI and supply reference
    await page.getByTestId('row-mode-102').click();
    await page.getByRole('option', { name: 'UPI' }).click();
    await page.getByTestId('row-ref-102').fill('UTR-CENTRE-1');

    await page.getByTestId('submit-centre-collection-btn').click();

    await expect(page.getByTestId('centre-submit-result')).toContainText('2 receipts posted');
    await expect(page.getByTestId('posted-receipt-link-G01/26-27/R0501')).toBeVisible();
    await expect(page.getByTestId('posted-receipt-link-G01/26-27/R0502')).toBeVisible();

    expect(postedPayload).not.toBeNull();
    const items = (postedPayload as unknown as { items: Array<Record<string, unknown>> }).items;
    expect(items).toHaveLength(2);
    expect(items[0].loanId).toBe(101);
    expect(items[0].amount).toBe('500.00');
    expect(items[0].mode).toBe('CASH');
    expect(items[1].loanId).toBe(102);
    expect(items[1].amount).toBe('840.00');
    expect(items[1].mode).toBe('UPI');
    expect(items[1].reference).toBe('UTR-CENTRE-1');
    expect(items[0].requestId).not.toBe(items[1].requestId);
    expect(errors).toEqual([]);
  });

  test('P2 & P3: BRANCH backdate/collector/emiOnly options and atomic row error highlight', async ({
    page,
  }) => {
    const errors = trackErrors(page);
    await page.setViewportSize({ width: 1280, height: 800 });
    await seedSession(page, [
      'home.view',
      'collection.centre_sheet.view',
      'collection.record',
      'collection.emi_only',
      'collection.backdate',
      'collection.record_for_other',
      'account.branches',
    ], { scope: 'BRANCH' });

    let attempt = 0;
    let capturedBody: Record<string, unknown> | null = null;
    await page.route('**/api/group/centre-collections/10', async (route) => {
      if (route.request().method() === 'GET') {
        await route.fulfill({ json: makeSheet() });
        return;
      }
      attempt += 1;
      capturedBody = route.request().postDataJSON() as Record<string, unknown>;
      if (attempt === 1) {
        await route.fulfill({
          status: 409,
          contentType: 'application/problem+json',
          json: {
            code: 'CASH_LIMIT_EXCEEDED',
            detail: 'Cash limit reached',
            loanId: 102,
            loanNumber: 'GL-2026-102',
            held: 900,
            limit: 1000,
          },
        });
        return;
      }
      await route.fulfill({
        status: 201,
        json: {
          centreId: 10,
          centreNumber: 'G01/26-27/C0010',
          centreName: 'Shakti Pragati Kendra',
          receiptDate: '2026-12-29',
          collectedCount: 1,
          totalCollectedAmount: 500,
          replayed: false,
          receipts: [
            {
              id: 505,
              receiptNumber: 'G01/26-27/R0505',
              loanId: 102,
              loanNumber: 'GL-2026-102',
              borrowerName: 'Lakshmi Devi',
              branchName: 'Group Main Branch',
              receiptDate: '2026-12-29',
              recordedAt: '2026-12-30T10:20:00',
              amount: 500,
              mode: 'UPI',
              modeLabel: 'UPI',
              reference: 'UTR-FIX-1',
              emiOnly: true,
              status: 'POSTED',
              collectedBy: 8,
              collectedByName: 'Ravi Backup',
              recordedBy: 7,
              recordedByName: 'Asha Collector',
              penaltyApplied: 0,
              feeApplied: 0,
              interestApplied: 0,
              principalApplied: 500,
              allocations: [],
              outstandingAfter: 2300,
              instalmentDueAfter: 300,
              chargesDueAfter: 40,
              journalEntryId: 905,
              replayed: false,
            },
          ],
        },
      });
    });

    await page.goto('/app/collection/centre-sheet?centreId=10');
    await page.getByTestId('batch-receipt-date').fill('2026-12-29');
    await page.getByTestId('batch-backdate-reason').fill('Missed centre upload due to network');
    await page.getByTestId('batch-collected-by').click();
    await page.getByRole('option', { name: 'Ravi Backup' }).click();

    await page.getByTestId('row-amount-102').fill('500');
    await page.getByTestId('row-emi-only-102').click();

    // Attempt 1 fails on row 102 -> row highlighted + amount preserved
    await page.getByTestId('submit-centre-collection-btn').click();
    await expect(page.getByTestId('centre-submit-error')).toContainText('GL-2026-102');
    await expect(page.getByTestId('sheet-row-102')).toHaveAttribute('data-row-error', 'true');
    await expect(page.getByTestId('row-amount-102')).toHaveValue('500');

    // Switch row 102 to UPI and resubmit
    await page.getByTestId('row-mode-102').click();
    await page.getByRole('option', { name: 'UPI' }).click();
    await page.getByTestId('row-ref-102').fill('UTR-FIX-1');
    await page.getByTestId('submit-centre-collection-btn').click();

    await expect(page.getByTestId('centre-submit-result')).toContainText('1 receipts posted');
    expect(capturedBody).toMatchObject({
      receiptDate: '2026-12-29',
      reason: 'Missed centre upload due to network',
      collectedBy: 8,
    });
    expect(errors).toEqual([]);
  });

  test('P4, P5 & P6: view-only/unauthorized guards, phone card layout, and Kannada locale', async ({
    page,
  }) => {
    const errors = trackErrors(page);

    // P4a: View-only user hides inputs & submit
    await page.setViewportSize({ width: 1280, height: 800 });
    await seedSession(page, ['home.view', 'collection.centre_sheet.view']);
    await page.route('**/api/group/centre-collections/10', async (route) => {
      await route.fulfill({ json: makeSheet() });
    });
    await page.goto('/app/collection/centre-sheet?centreId=10');
    await expect(page.getByTestId('centre-view-only-notice')).toBeVisible();
    await expect(page.getByTestId('submit-centre-collection-btn')).toHaveCount(0);
    await expect(page.getByTestId('row-amount-101')).toHaveCount(0);

    // P4b: Missing permission redirects to /unauthorized
    await seedSession(page, ['home.view']);
    await page.goto('/app/collection/centre-sheet');
    await expect(page).toHaveURL(/\/unauthorized/);

    // P4c: BUSINESS workspace shows the workspace notice and no centre finder or sheet
    await seedSession(
      page,
      ['home.view', 'collection.centre_sheet.view', 'collection.record'],
      { workspace: 'BUSINESS' },
    );
    await page.goto('/app/collection/centre-sheet?centreId=10');
    await expect(page.getByTestId('centre-workspace-warning')).toBeVisible();
    await expect(page.getByTestId('submit-centre-collection-btn')).toHaveCount(0);
    await expect(page.getByTestId('centre-sheet-card-list')).toHaveCount(0);

    // P5 & P6: Phone viewport (390x844) + Kannada locale renders mobile card layout without overflow
    await page.setViewportSize({ width: 390, height: 844 });
    await seedSession(
      page,
      ['home.view', 'collection.centre_sheet.view', 'collection.record'],
      { lang: 'kn' },
    );
    await page.route('**/api/group/centre-collections/10', async (route) => {
      await route.fulfill({ json: makeSheet() });
    });
    await page.goto('/app/collection/centre-sheet?centreId=10');
    await expect(page.getByTestId('centre-sheet-card-list')).toBeVisible();
    await expect(page.getByTestId('centre-sheet-table')).toHaveCount(0);
    await expect(page.getByTestId('centre-collection-page')).toContainText('ಕೇಂದ್ರ ವಸೂಲಾತಿ');
    // P6: labels and chips in Kannada (leader badge, submit button)
    await expect(page.getByTestId('centre-sheet-card-list')).toContainText('ನಾಯಕ');
    await expect(page.getByTestId('submit-centre-collection-btn')).toHaveText('ವಸೂಲಾತಿ ಸಲ್ಲಿಸಿ');

    // P5: tap targets at least 44px high (submit button and a row amount input)
    for (const testId of ['submit-centre-collection-btn', 'row-amount-101']) {
      const box = await page.getByTestId(testId).boundingBox();
      expect(box, testId).not.toBeNull();
      expect(box!.height, testId).toBeGreaterThanOrEqual(44);
    }

    const overflowPx = await page.evaluate(
      () => document.documentElement.scrollWidth - window.innerWidth,
    );
    expect(overflowPx).toBeLessThanOrEqual(1);
    expect(errors).toEqual([]);
  });
});
