import { expect, test, type Page } from '@playwright/test';

const SESSION_STORAGE_KEY = 'sn.session';

function makePreview(overrides: Partial<Record<string, unknown>> = {}) {
  return {
    loanId: 42,
    loanNumber: 'B001/25-26/00042',
    borrowerName: 'Asha Traders',
    branchName: 'Bengaluru Main',
    productName: 'Standard Business Loan',
    rebateCapPercent: 100,
    quoteDate: '2026-04-11',
    principalOutstanding: 9000,
    interestDueTillDate: 0,
    interestRunningPeriodEarned: 66.67,
    interestUnpaid: 1800,
    unearnedInterest: 1733.33,
    rebateCap: 1733.33,
    rebate: 1733.33,
    interestCharged: 66.67,
    penaltyOutstanding: 0,
    feeOutstanding: 0,
    totalOutstanding: 10800,
    settlementAmount: 9066.67,
    ...overrides,
  };
}

function makeForeclosureResponse(overrides: Partial<Record<string, unknown>> = {}) {
  return {
    id: 501,
    loanId: 42,
    loanNumber: 'B001/25-26/00042',
    borrowerName: 'Asha Traders',
    branchName: 'Bengaluru Main',
    productName: 'Standard Business Loan',
    status: 'REQUESTED',
    requestedOn: '2026-04-11',
    requestedBy: 1,
    requestedByName: 'Admin User',
    requestedAt: '2026-04-11T10:30:00',
    requestRemarks: 'Borrower closing early',
    quoteDate: '2026-04-11',
    principalOutstanding: 9000,
    interestUnpaid: 1800,
    unearnedInterest: 1733.33,
    rebateComputed: 1733.33,
    rebateAmount: 1733.33,
    penaltyOutstanding: 0,
    feeOutstanding: 0,
    totalOutstanding: 10800,
    settlementAmount: 9066.67,
    rebateOverridden: false,
    overrideReason: null,
    approvedOn: null,
    decidedBy: null,
    decidedByName: null,
    decidedAt: null,
    decisionNote: null,
    receiptId: null,
    receiptNumber: null,
    rebateChargeId: null,
    settledBy: null,
    settledByName: null,
    settledAt: null,
    canApprove: true,
    canSettle: false,
    canWithdraw: true,
    expired: false,
    currentFigures: makePreview(),
    ...overrides,
  };
}

function makeForeclosureRow(overrides: Partial<Record<string, unknown>> = {}) {
  return {
    id: 501,
    loanId: 42,
    loanNumber: 'B001/25-26/00042',
    borrowerName: 'Asha Traders',
    branchName: 'Bengaluru Main',
    status: 'REQUESTED',
    requestedOn: '2026-04-11',
    requestedBy: 1,
    requestedByName: 'Admin User',
    requestedAt: '2026-04-11T10:30:00',
    approvedOn: null,
    rebateAmount: 1733.33,
    settlementAmount: 9066.67,
    expired: false,
    canApprove: true,
    canSettle: false,
    canWithdraw: true,
    ...overrides,
  };
}

function makeProduct(capPercent = 100) {
  return {
    id: 1,
    loanType: 'BUSINESS',
    code: 'BL-STD',
    name: 'Standard Business Loan',
    description: null,
    interestRate: 1.5,
    rateBasis: 'MONTHLY',
    interestMethod: 'FLAT',
    allowedFrequencies: ['DAILY'],
    minAmount: 1000,
    maxAmount: 300000,
    processingFeePercent: 5,
    feeGstPercent: null,
    graceDays: 0,
    overdueAfterDays: 1,
    npaAfterDays: 90,
    backdateLimitDays: 0,
    foreclosureRebateCapPercent: capPercent,
    maxActiveLoansPerPerson: 1,
    skipSundays: false,
    skipHolidays: false,
    allowRateOverride: true,
    effectiveFrom: '2026-01-01',
    isDefault: true,
    active: true,
    version: 1,
    penalty: {
      ruleType: 'MONTHLY_FLAT',
      amount: 500,
      graceDays: 0,
      capAmount: null,
      capPercentOfEmi: null,
      stopAtEndDate: false,
      slabs: [],
    },
    ranges: [{ minAmount: 1000, maxAmount: 300000, tenuresMonths: [12] }],
    documents: [],
    updatedAt: '2026-01-01T10:00:00',
    updatedByName: 'System',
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
    if (actions.includes('foreclosure.view')) {
      items.push({
        key: 'foreclosures',
        kind: 'ITEM',
        labelKey: 'menu.foreclosures',
        label: 'Foreclosures',
        path: '/app/collection/foreclosures',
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

test.describe('T-12 Foreclosure settlement and rebate cap', () => {
  test('P1, P2, P3, P4: preview, request, approve with override, settle to receipt and FORECLOSED status', async ({ page }) => {
    const consoleErrors: string[] = [];
    page.on('console', (msg) => {
      if (msg.type() === 'error') consoleErrors.push(msg.text());
    });

    await seedSession(page, [
      'home.view',
      'collection.view',
      'loan.status.view',
      'foreclosure.view',
      'foreclosure.request',
      'foreclosure.approve',
      'foreclosure.rebate.override',
      'foreclosure.settle',
    ]);

    let statusPhase: 'ACTIVE_NO_REQ' | 'ACTIVE_REQUESTED' | 'ACTIVE_APPROVED' | 'FORECLOSED' = 'ACTIVE_NO_REQ';

    await page.route('**/api/loans/by-number/*', async (route) => {
      await route.fulfill({ json: { loanId: 42, loanNumber: 'B001/25-26/00042', borrowerName: 'Asha Traders' } });
    });

    await page.route('**/api/loans/42/status', async (route) => {
      await route.fulfill({
        json: {
          loanId: 42,
          loanNumber: 'B001/25-26/00042',
          borrowerName: 'Asha Traders',
          branchName: 'Bengaluru Main',
          productName: 'Standard Business Loan',
          status: statusPhase === 'FORECLOSED' ? 'FORECLOSED' : 'ACTIVE',
          statusSince: '2026-01-01T10:00:00',
          dpd: 0,
          overdueAfterDays: 1,
          npaAfterDays: 90,
          outstanding: statusPhase === 'FORECLOSED' ? 0 : 10800,
          closedOn: statusPhase === 'FORECLOSED' ? '2026-04-11' : null,
          canWriteOff: false,
          canRequestForeclosure: statusPhase === 'ACTIVE_NO_REQ',
          openForeclosureId:
            statusPhase === 'ACTIVE_REQUESTED' || statusPhase === 'ACTIVE_APPROVED' ? 501 : null,
          history: [],
        },
      });
    });

    await page.route('**/api/loans/42/foreclosure/preview', async (route) => {
      await route.fulfill({ json: makePreview() });
    });

    await page.route('**/api/loans/42/foreclosures', async (route) => {
      if (route.request().method() === 'POST') {
        statusPhase = 'ACTIVE_REQUESTED';
        await route.fulfill({ status: 201, json: makeForeclosureResponse() });
      }
    });

    await page.route('**/api/foreclosures?*', async (route) => {
      const url = new URL(route.request().url());
      const st = url.searchParams.get('status') ?? '';
      if (st.includes('REQUESTED') && (statusPhase === 'ACTIVE_REQUESTED' || statusPhase === 'ACTIVE_APPROVED')) {
        const row =
          statusPhase === 'ACTIVE_APPROVED'
            ? makeForeclosureRow({
                status: 'APPROVED',
                approvedOn: '2026-04-11',
                rebateAmount: 1000,
                settlementAmount: 9800,
                canApprove: false,
                canSettle: true,
                canWithdraw: false,
              })
            : makeForeclosureRow();
        await route.fulfill({
          json: { content: [row], totalElements: 1, totalPages: 1, number: 0, size: 20 },
        });
      } else {
        await route.fulfill({
          json: { content: [], totalElements: 0, totalPages: 0, number: 0, size: 20 },
        });
      }
    });

    await page.route('**/api/foreclosures/501', async (route) => {
      if (statusPhase === 'ACTIVE_APPROVED') {
        await route.fulfill({
          json: makeForeclosureResponse({
            status: 'APPROVED',
            approvedOn: '2026-04-11',
            rebateAmount: 1000,
            rebateOverridden: true,
            overrideReason: 'Reduced rebate agreed at branch',
            settlementAmount: 9800,
            canApprove: false,
            canSettle: true,
            canWithdraw: false,
          }),
        });
      } else {
        await route.fulfill({ json: makeForeclosureResponse() });
      }
    });

    await page.route('**/api/foreclosures/501/approve', async (route) => {
      statusPhase = 'ACTIVE_APPROVED';
      await route.fulfill({
        json: makeForeclosureResponse({
          status: 'APPROVED',
          approvedOn: '2026-04-11',
          rebateAmount: 1000,
          rebateOverridden: true,
          overrideReason: 'Reduced rebate agreed at branch',
          settlementAmount: 9800,
          canApprove: false,
          canSettle: true,
          canWithdraw: false,
        }),
      });
    });

    await page.route('**/api/lookups/PAYMENT_MODE', async (route) => {
      await route.fulfill({
        json: [{ id: 1, code: 'CASH', label: 'Cash', sortOrder: 1, active: true, version: 0 }],
      });
    });

    await page.route('**/api/foreclosures/501/settle', async (route) => {
      statusPhase = 'FORECLOSED';
      const settledReceipt = {
        id: 88,
        receiptNumber: 'B001/26-27/00001',
        loanId: 42,
        loanNumber: 'B001/25-26/00042',
        borrowerName: 'Asha Traders',
        branchName: 'Bengaluru Main',
        receiptDate: '2026-04-11',
        recordedAt: '2026-04-11T10:35:00',
        amount: 9800,
        mode: 'CASH',
        modeLabel: 'Cash',
        reference: null,
        emiOnly: false,
        status: 'POSTED',
        collectedBy: 1,
        collectedByName: 'Admin User',
        recordedBy: 1,
        recordedByName: 'Admin User',
        penaltyApplied: 0,
        feeApplied: 0,
        interestApplied: 800,
        principalApplied: 9000,
        allocations: [],
        outstandingAfter: 0,
        instalmentDueAfter: 0,
        chargesDueAfter: 0,
        journalEntryId: 201,
        replayed: false,
        foreclosure: { foreclosureId: 501, rebateAmount: 1000 },
      };
      await route.fulfill({
        status: 201,
        json: { foreclosure: makeForeclosureResponse({ status: 'SETTLED' }), receipt: settledReceipt },
      });
    });

    // T-48: the receipt page also loads the delivery history; keep it empty here.

    await page.route('**/api/receipts/*/messages', (route) =>

      route.fulfill({ status: 200, contentType: 'application/json', body: '[]' }),

    );

    await page.route('**/api/receipts/88', async (route) => {
      await route.fulfill({
        json: {
          id: 88,
          receiptNumber: 'B001/26-27/00001',
          loanId: 42,
          loanNumber: 'B001/25-26/00042',
          borrowerName: 'Asha Traders',
          branchName: 'Bengaluru Main',
          receiptDate: '2026-04-11',
          recordedAt: '2026-04-11T10:35:00',
          amount: 9800,
          mode: 'CASH',
          modeLabel: 'Cash',
          reference: null,
          emiOnly: false,
          status: 'POSTED',
          collectedBy: 1,
          collectedByName: 'Admin User',
          recordedBy: 1,
          recordedByName: 'Admin User',
          penaltyApplied: 0,
          feeApplied: 0,
          interestApplied: 800,
          principalApplied: 9000,
          allocations: [],
          outstandingAfter: 0,
          instalmentDueAfter: 0,
          chargesDueAfter: 0,
          journalEntryId: 201,
          replayed: false,
          foreclosure: { foreclosureId: 501, rebateAmount: 1000 },
        },
      });
    });

    // P1: Find loan -> Foreclose -> dialog figures match API preview
    await page.goto('/app/loans/status');
    await page.getByLabel('Loan number').fill('B001/25-26/00042');
    await page.getByRole('button', { name: 'Find loan' }).click();
    await expect(page.getByTestId('foreclose-button')).toBeVisible();
    await page.getByTestId('foreclose-button').click();
    await expect(page.getByTestId('foreclosure-preview-settlement')).toContainText('9,066.67');

    // P2: Submit request -> "Foreclosure open" chip -> row on Foreclosures page
    await page.getByTestId('foreclosure-submit-request').click();
    await expect(page.getByTestId('foreclosure-open-chip')).toBeVisible();

    // P2: the new request is listed on the Foreclosures page, Open tab
    await page.goto('/app/collection/foreclosures');
    await page.getByRole('tab', { name: 'Open' }).click();
    await expect(page.getByTestId('foreclosure-row-501')).toBeVisible();
    await page.goto('/app/loans/status?loanId=42');
    await expect(page.getByTestId('foreclosure-open-chip')).toBeVisible();

    await page.getByTestId('foreclosure-open-chip').click();
    await expect(page.getByTestId('foreclosure-detail-drawer')).toBeVisible();

    // P3: Approve with override 1000.00 + reason -> status "Approved today", rebate 1,000.00
    await page.getByTestId('override-rebate-input').fill('1000.00');
    await page.getByTestId('override-reason-input').fill('Reduced rebate agreed at branch');
    await page.getByTestId('foreclosure-approve-button').click();
    await expect(page.getByText('Approved today')).toBeVisible();

    // Open approved row and P4: Record settlement (CASH) -> lands on receipt page
    await page.getByTestId('foreclosure-row-501').click();
    await expect(page.getByTestId('drawer-rebate-amount')).toContainText('1,000.00');
    await page.getByTestId('foreclosure-settle-button').click();
    await expect(page).toHaveURL(/\/app\/receipts\/88/);
    await expect(page.getByTestId('receipt-foreclosure-line')).toContainText('Foreclosure settlement');
    await expect(page.getByTestId('receipt-foreclosure-line')).toContainText('1,000.00');

    // Loan status now shows FORECLOSED and ₹0.00
    await page.goto('/app/loans/status?loanId=42');
    await expect(page.getByTestId('loan-status-panel')).toContainText('Foreclosed');
    await expect(page.getByTestId('loan-status-panel')).toContainText('0.00');
    expect(consoleErrors).toEqual([]);
  });

  test('P5: user without foreclosure.view sees menu hidden and route refused', async ({ page }) => {
    await seedSession(page, ['home.view']);
    await page.goto('/app/collection/foreclosures');
    await expect(page).toHaveURL(/\/unauthorized/);
    await expect(page.getByText('Foreclosures')).toBeHidden();
  });

  test('P6 & P7: Reject validates note length inline and phone viewport shows cards', async ({ page }) => {
    await page.setViewportSize({ width: 390, height: 844 });
    await seedSession(page, ['home.view', 'foreclosure.view', 'foreclosure.approve']);

    let rejected = false;
    await page.route('**/api/foreclosures?*', async (route) => {
      const url = new URL(route.request().url());
      const st = url.searchParams.get('status') ?? '';
      if (st.includes('REQUESTED') && !rejected) {
        await route.fulfill({
          json: { content: [makeForeclosureRow()], totalElements: 1, totalPages: 1, number: 0, size: 20 },
        });
      } else if (st === 'REJECTED' && rejected) {
        await route.fulfill({
          json: {
            content: [makeForeclosureRow({ status: 'REJECTED', canApprove: false, canWithdraw: false })],
            totalElements: 1,
            totalPages: 1,
            number: 0,
            size: 20,
          },
        });
      } else {
        await route.fulfill({
          json: { content: [], totalElements: 0, totalPages: 0, number: 0, size: 20 },
        });
      }
    });
    await page.route('**/api/foreclosures/501', async (route) => {
      await route.fulfill({ json: makeForeclosureResponse() });
    });
    await page.route('**/api/foreclosures/501/reject', async (route) => {
      rejected = true;
      await route.fulfill({ json: makeForeclosureResponse({ status: 'REJECTED', canApprove: false }) });
    });

    await page.goto('/app/collection/foreclosures');
    await expect(page.getByTestId('foreclosures-phone-cards')).toBeVisible();
    await page.getByTestId('foreclosure-open-501').click();
    await page.getByTestId('foreclosure-open-reject').click();
    await page.getByTestId('foreclosure-reject-note').fill('short');
    await page.getByTestId('foreclosure-confirm-reject').click();
    await expect(page.getByText('Rejection note must be between 10 and 500 characters')).toBeVisible();

    await page.getByTestId('foreclosure-reject-note').fill('Borrower chose to continue the loan');
    await page.getByTestId('foreclosure-confirm-reject').click();
    await page.getByRole('tab', { name: 'Rejected' }).click();
    await expect(page.getByTestId('foreclosure-card-501')).toBeVisible();
  });

  test('P8: Product rebate cap 50% saves and halves preview rebate', async ({ page }) => {
    await seedSession(page, [
      'home.view',
      'settings.view',
      'settings.product.edit',
      'loan.status.view',
      'foreclosure.request',
    ]);

    let currentCap = 100;
    await page.route('**/api/settings/products?*', async (route) => {
      await route.fulfill({ json: [makeProduct(currentCap)] });
    });
    await page.route('**/api/settings/products', async (route) => {
      await route.fulfill({ json: [makeProduct(currentCap)] });
    });
    await page.route('**/api/stages', async (route) => {
      await route.fulfill({ json: [{ code: 'APPLY', name: 'Apply', sortOrder: 1 }] });
    });
    await page.route('**/api/settings/lookups', async (route) => {
      await route.fulfill({ json: [] });
    });
    await page.route('**/api/settings/products/1', async (route) => {
      const body = route.request().postDataJSON() as { foreclosureRebateCapPercent?: string };
      currentCap = Number(body.foreclosureRebateCapPercent ?? 100);
      await route.fulfill({ json: makeProduct(currentCap) });
    });
    await page.route('**/api/loans/42/status', async (route) => {
      await route.fulfill({
        json: {
          loanId: 42,
          loanNumber: 'B001/25-26/00042',
          borrowerName: 'Asha Traders',
          branchName: 'Bengaluru Main',
          productName: 'Standard Business Loan',
          status: 'ACTIVE',
          statusSince: '2026-01-01T10:00:00',
          dpd: 0,
          overdueAfterDays: 1,
          npaAfterDays: 90,
          outstanding: 10800,
          closedOn: null,
          canWriteOff: false,
          canRequestForeclosure: true,
          openForeclosureId: null,
          history: [],
        },
      });
    });
    await page.route('**/api/loans/42/foreclosure/preview', async (route) => {
      const rebate = currentCap === 50 ? 866.67 : 1733.33;
      await route.fulfill({
        json: makePreview({
          rebateCapPercent: currentCap,
          rebateCap: rebate,
          rebate,
          settlementAmount: Number((10800 - rebate).toFixed(2)),
        }),
      });
    });

    await page.goto('/app/settings/loan');
    await page.getByRole('button', { name: 'Edit' }).first().click();
    await page.getByTestId('product-rebate-cap-input').fill('50');
    await page.getByRole('button', { name: 'Save' }).click();
    // P8: saved — the update carried cap 50 and the dialog closed
    await expect.poll(() => currentCap).toBe(50);
    await expect(page.getByRole('dialog')).toBeHidden();

    await page.goto('/app/loans/status?loanId=42');
    await page.getByTestId('foreclose-button').click();
    await expect(page.getByTestId('foreclosure-preview-figures')).toContainText('866.67');
  });
});
