import { expect, test, type Page } from '@playwright/test';

const SESSION_STORAGE_KEY = 'sn.session';

function makeLoanRow(overrides: Partial<Record<string, unknown>> = {}) {
  return {
    loanId: 101,
    loanNumber: 'B001/26/00101',
    borrowerId: 11,
    borrowerNumber: 'CUST-001',
    borrowerName: 'Ananya Rao',
    borrowerPhone: '9876500111',
    branchId: 1,
    branchName: 'Bengaluru Main',
    productId: 5,
    productName: 'Vyapar Plus',
    agentUserId: 7,
    agentName: 'Arjun Agent',
    principal: 10000,
    interestRate: 1.5,
    rateBasis: 'MONTHLY',
    tenureMonths: 12,
    repaymentFrequency: 'MONTHLY',
    instalmentAmount: 1000,
    disbursedOn: '2026-10-15',
    endDate: '2027-10-15',
    closedOn: null,
    status: 'OVERDUE',
    instalmentOutstanding: 5000,
    overdueAmount: 2000,
    notYetDueAmount: 3000,
    penaltyOutstanding: 150,
    bounceOutstanding: 0,
    feeOutstanding: 0,
    chargesOutstanding: 150,
    totalOutstanding: 5150,
    totalCollected: 5000,
    totalRebated: 0,
    totalWrittenOff: 0,
    dpd: 12,
    ...overrides,
  };
}

function makeStatement(overrides: {
  summary?: Partial<Record<string, unknown>>;
  schedule?: unknown[];
  receipts?: unknown[];
  charges?: unknown[];
  statusHistory?: unknown[];
} = {}) {
  return {
    summary: {
      loanId: 101,
      loanNumber: 'B001/26/00101',
      loanType: 'BUSINESS',
      branchId: 1,
      branchName: 'Bengaluru Main',
      productId: 5,
      productName: 'Vyapar Plus',
      borrowerId: 11,
      borrowerNumber: 'CUST-001',
      borrowerName: 'Ananya Rao',
      borrowerPhone: '9876500111',
      agentUserId: 7,
      agentName: 'Arjun Agent',
      status: 'OVERDUE',
      statusChangedAt: '2026-12-10T10:00:00',
      disbursedOn: '2026-10-15',
      startDate: '2026-11-15',
      endDate: '2027-10-15',
      closedOn: null,
      tenureMonths: 12,
      repaymentFrequency: 'MONTHLY',
      interestRate: 1.5,
      rateBasis: 'MONTHLY',
      interestMethod: 'FLAT',
      instalmentAmount: 1000,
      instalmentCount: 2,
      dpd: 12,
      pastTenure: false,
      principal: 10000,
      totalInterest: 1800,
      totalReceivable: 11800,
      instalmentPaid: 5000,
      instalmentOutstanding: 5000,
      overdueAmount: 2000,
      notYetDueAmount: 3000,
      dueTodayAmount: 0,
      penaltyCharged: 150,
      penaltyPaid: 0,
      penaltyWaived: 0,
      penaltyOutstanding: 150,
      bounceCharged: 250,
      bouncePaid: 250,
      bounceOutstanding: 0,
      feeCharged: 0,
      feePaid: 0,
      feeOutstanding: 0,
      chargesOutstanding: 150,
      totalCollected: 5250,
      totalRebated: 0,
      totalWrittenOff: 0,
      totalOutstanding: 5150,
      ...(overrides.summary ?? {}),
    },
    schedule: overrides.schedule ?? [
      {
        installmentId: 501,
        seqNo: 1,
        dueDate: '2026-11-15',
        principalDue: 850,
        interestDue: 150,
        amountDue: 1000,
        paidAmount: 600,
        balance: 400,
        status: 'PARTLY_PAID',
        derivedStatus: 'PARTLY_PAID',
        paidOn: null,
        allocations: [
          {
            receiptId: 901,
            receiptNumber: 'RCP-2026-00901',
            receiptDate: '2026-11-16',
            kind: 'PRINCIPAL',
            amount: 600,
            receiptReversed: false,
          },
        ],
        charges: [
          {
            chargeId: 701,
            chargeType: 'PENALTY',
            chargedOn: '2026-11-20',
            installmentId: 501,
            installmentSeqNo: 1,
            periodKey: '2026-11',
            amount: 150,
            paidAmount: 0,
            balance: 150,
            derivedStatus: 'UNPAID',
            reason: 'Late payment',
            approvedByName: null,
            reversesChargeId: null,
            allocations: [],
          },
        ],
      },
      {
        installmentId: 502,
        seqNo: 2,
        dueDate: '2027-01-15',
        principalDue: 850,
        interestDue: 150,
        amountDue: 1000,
        paidAmount: 0,
        balance: 1000,
        status: 'PENDING',
        derivedStatus: 'PENDING',
        paidOn: null,
        allocations: [],
        charges: [],
      },
    ],
    receipts: overrides.receipts ?? [
      {
        receipt: {
          id: 901,
          receiptNumber: 'RCP-2026-00901',
          receiptDate: '2026-11-16',
          recordedAt: '2026-11-16T11:30:00',
          amount: 600,
          mode: 'CASH',
          modeLabel: 'Cash',
          reference: null,
          emiOnly: false,
          status: 'POSTED',
          collectedBy: 7,
          collectedByName: 'Arjun Agent',
          recordedBy: 1,
          recordedByName: 'Admin',
          penaltyApplied: 0,
          feeApplied: 0,
          interestApplied: 0,
          principalApplied: 600,
          reversal: false,
        },
        outstandingAfter: 5150,
        reversesReceiptNumber: null,
        reversedByReceiptNumber: null,
        reversalReason: null,
        settlement: null,
        allocations: [],
      },
      {
        receipt: {
          id: 902,
          receiptNumber: 'RCP-2026-00902',
          receiptDate: '2026-11-10',
          recordedAt: '2026-11-10T10:00:00',
          amount: 300,
          mode: 'CASH',
          modeLabel: 'Cash',
          reference: null,
          emiOnly: false,
          status: 'REVERSED',
          collectedBy: 7,
          collectedByName: 'Arjun Agent',
          recordedBy: 1,
          recordedByName: 'Admin',
          penaltyApplied: 0,
          feeApplied: 0,
          interestApplied: 0,
          principalApplied: 300,
          reversal: false,
        },
        outstandingAfter: 5450,
        reversesReceiptNumber: null,
        reversedByReceiptNumber: 'RCP-2026-00903',
        reversalReason: 'Wrong loan selected',
        settlement: null,
        allocations: [],
      },
    ],
    charges: overrides.charges ?? [
      {
        chargeId: 701,
        chargeType: 'PENALTY',
        chargedOn: '2026-11-20',
        installmentId: 501,
        installmentSeqNo: 1,
        periodKey: '2026-11',
        amount: 150,
        paidAmount: 0,
        balance: 150,
        derivedStatus: 'UNPAID',
        reason: 'Late payment',
        approvedByName: null,
        reversesChargeId: null,
        allocations: [],
      },
      {
        chargeId: 702,
        chargeType: 'BOUNCE',
        chargedOn: '2026-11-25',
        installmentId: null,
        installmentSeqNo: null,
        periodKey: null,
        amount: 250,
        paidAmount: 250,
        balance: 0,
        derivedStatus: 'PAID',
        reason: 'Cheque bounce',
        approvedByName: 'Manager One',
        reversesChargeId: null,
        allocations: [
          {
            receiptId: 905,
            receiptNumber: 'RCP-2026-00905',
            receiptDate: '2026-11-26',
            kind: 'PENALTY',
            amount: 250,
            receiptReversed: false,
          },
        ],
      },
    ],
    statusHistory: overrides.statusHistory ?? [
      {
        fromStatus: 'ACTIVE',
        toStatus: 'OVERDUE',
        changedAt: '2026-12-10T10:00:00',
        changedByName: 'System',
        reason: 'Instalment past due',
      },
    ],
  };
}

async function seedSession(page: Page, actions: string[], branchIds = [1]) {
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
    if (actions.includes('loan.account.view')) {
      items.push({
        key: 'loan-accounts',
        kind: 'ITEM',
        labelKey: 'menu.loan-accounts',
        label: 'Loan Accounts',
        path: '/app/loans',
        icon: 'document',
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
          id: 1,
          username: 't21.e2e',
          displayName: 'T21 Tester',
          workspaces: ['BUSINESS'],
          branchIds,
        },
        workspace: 'BUSINESS',
        actions,
      },
    },
  );
}

async function mockBranches(page: Page, scope: 'ALL' | 'BRANCH' | 'OWN') {
  await page.route('**/api/me/branches*', async (route) => {
    await route.fulfill({
      json: {
        scope,
        branches: [
          { id: 1, code: 'B001', name: 'Bengaluru Main', regionId: 1, branchType: 'BOTH' },
          { id: 2, code: 'B002', name: 'Mysuru Branch', regionId: 1, branchType: 'BOTH' },
        ],
      },
    });
  });
}

test.describe('T-21 Loan Accounts & Statement', () => {
  test('P1, P2: desktop list renders formatting, filter-options, filters in URL, and reset', async ({ page }) => {
    await page.setViewportSize({ width: 1280, height: 800 });
    await seedSession(page, ['home.view', 'loan.account.view', 'loan.account.export']);
    await mockBranches(page, 'ALL');

    const requestedQueries: string[] = [];
    await page.route('**/api/loans/filter-options', async (route) => {
      await route.fulfill({
        json: {
          products: [
            { id: 5, name: 'Vyapar Plus', active: true },
            { id: 6, name: 'Old Shop Loan', active: false },
          ],
          statuses: ['ACTIVE', 'OVERDUE', 'NPA', 'CLOSED', 'FORECLOSED', 'WRITTEN_OFF'],
        },
      });
    });
    await page.route('**/api/loans?*', async (route) => {
      requestedQueries.push(route.request().url());
      await route.fulfill({
        json: {
          content: [makeLoanRow()],
          totalElements: 1,
          totalPages: 1,
          number: 0,
          size: 20,
        },
      });
    });

    await page.goto('/app/home');
    await page.getByRole('button', { name: 'Loan Accounts' }).click();
    await expect(page).toHaveURL(/\/app\/loans/);

    await expect(page.getByTestId('loans-table')).toBeVisible();
    await expect(page.getByTestId('loan-row-101')).toContainText('B001/26/00101');
    await expect(page.getByTestId('loan-row-101')).toContainText('₹10,000.00');
    await expect(page.getByTestId('loan-row-101')).toContainText('15-10-2026');
    await expect(page.getByTestId('loan-row-101')).toContainText('12');
    await expect(page.getByTestId('loan-row-101')).toContainText('Overdue');
    await expect(page.locator('body')).not.toContainText('loans:');

    // Search + Status + Branch + Product + Date range + Clear
    const searchInput = page.getByLabel('Search');
    await searchInput.fill('Ananya');
    await searchInput.press('Enter');
    await expect(page).toHaveURL(/q=Ananya/);

    await page.getByLabel('Status').click();
    await page.getByRole('option', { name: 'Overdue' }).click();
    await page.keyboard.press('Escape');
    await expect(page).toHaveURL(/statuses=OVERDUE/);

    await page.getByLabel('Branch').click();
    await page.getByRole('option', { name: /Bengaluru Main/ }).click();
    await expect(page).toHaveURL(/branchId=1/);

    await page.getByLabel('Product').click();
    await page.getByRole('option', { name: /Vyapar Plus/ }).click();
    await expect(page).toHaveURL(/productId=5/);

    await page.getByLabel('Disbursed from').fill('01-10-2026');
    await page.getByLabel('Disbursed to').fill('31-12-2026');
    await expect(page).toHaveURL(/disbursedFrom=2026-10-01/);
    await expect(page).toHaveURL(/disbursedTo=2026-12-31/);

    await page.getByLabel('Closed from').fill('01-11-2026');
    await page.getByLabel('Closed to').fill('30-11-2026');
    await expect(page).toHaveURL(/closedFrom=2026-11-01/);
    await expect(page).toHaveURL(/closedTo=2026-11-30/);

    await expect.poll(() =>
      requestedQueries.some(
        (u) =>
          u.includes('q=Ananya') &&
          u.includes('statuses=OVERDUE') &&
          u.includes('branchId=1') &&
          u.includes('productId=5') &&
          u.includes('disbursedFrom=2026-10-01') &&
          u.includes('disbursedTo=2026-12-31') &&
          u.includes('closedFrom=2026-11-01') &&
          u.includes('closedTo=2026-11-30'),
      ),
    ).toBe(true);

    await page.getByRole('button', { name: 'Clear' }).click();
    await expect(page).not.toHaveURL(/q=Ananya/);
    await expect(page).not.toHaveURL(/statuses=OVERDUE/);
    await expect(page).not.toHaveURL(/branchId=1/);
    await expect(page).not.toHaveURL(/productId=5/);
    await expect(page).not.toHaveURL(/disbursedFrom=/);
    await expect(page).not.toHaveURL(/closedFrom=/);
  });

  test('P3: list export downloads blob and shows alert on 400 EXPORT_LIMIT_EXCEEDED', async ({ page }) => {
    await page.setViewportSize({ width: 1280, height: 800 });
    await seedSession(page, ['home.view', 'loan.account.view', 'loan.account.export']);
    await mockBranches(page, 'ALL');

    await page.route('**/api/loans/filter-options', async (route) => {
      await route.fulfill({ json: { products: [], statuses: ['ACTIVE'] } });
    });
    await page.route('**/api/loans?*', async (route) => {
      await route.fulfill({
        json: { content: [makeLoanRow()], totalElements: 1, totalPages: 1, number: 0, size: 20 },
      });
    });

    let exportCalls = 0;
    const exportUrls: string[] = [];
    await page.route('**/api/loans/export?*', async (route) => {
      exportCalls += 1;
      exportUrls.push(route.request().url());
      if (exportCalls === 1) {
        await route.fulfill({
          status: 200,
          headers: {
            'Content-Type': 'application/vnd.openxmlformats-officedocument.spreadsheetml.sheet',
            'Content-Disposition': 'attachment; filename="loan-accounts.xlsx"',
          },
          body: Buffer.from('PK\x03\x04dummy-xlsx'),
        });
      } else {
        await route.fulfill({
          status: 400,
          contentType: 'application/json',
          body: JSON.stringify({
            status: 400,
            code: 'EXPORT_LIMIT_EXCEEDED',
            title: 'Too many rows',
            detail: 'More than 5,000 rows',
          }),
        });
      }
    });

    await page.goto('/app/loans');
    const [download] = await Promise.all([
      page.waitForEvent('download'),
      page.getByTestId('export-xlsx-btn').click(),
    ]);
    expect(download.suggestedFilename()).toBe('loan-accounts.xlsx');
    expect(exportUrls[0]).toContain('format=XLSX');

    await page.getByTestId('export-pdf-btn').click();
    await expect(page.getByTestId('export-error-alert')).toContainText('5,000');
  });

  test('P4: statement expand rows, tabs, collect prefill, receipt link, export PDF, and /app/loans/status route order', async ({ page }) => {
    await page.setViewportSize({ width: 1280, height: 800 });
    await seedSession(page, [
      'home.view',
      'loan.account.view',
      'loan.account.export',
      'collection.view',
      'collection.record',
      'penalty.view',
      'loan.status.view',
    ]);
    await mockBranches(page, 'ALL');

    await page.route('**/api/loans/101/statement', async (route) => {
      await route.fulfill({ json: makeStatement() });
    });
    await page.route('**/api/loans/101/statement/export?*', async (route) => {
      await route.fulfill({
        status: 200,
        headers: {
          'Content-Type': 'application/pdf',
          'Content-Disposition': 'attachment; filename="statement-B001-26-00101.pdf"',
        },
        body: Buffer.from('%PDF-1.4\ndummy'),
      });
    });

    await page.goto('/app/loans/101');
    await expect(page.getByTestId('loan-statement-page')).toBeVisible();
    await expect(page.getByTestId('kpi-total-due')).toContainText('Overdue: ₹2,000.00');
    await expect(page.getByTestId('kpi-total-due')).toContainText('Not yet due: ₹3,000.00');
    await expect(page.getByTestId('loan-level-charges-block')).toContainText('Cheque Bounce');
    // Rule 7.2: a charge's own allocations are listed under it
    await expect(page.getByTestId('charge-allocations-702')).toContainText('RCP-2026-00905');
    await expect(page.getByTestId('charge-allocations-702')).toContainText('₹250.00');

    // Expand instalment row #1
    await page.getByTestId('expand-inst-1').click();
    await expect(page.getByTestId('inst-detail-1')).toContainText('RCP-2026-00901');
    await expect(page.getByTestId('inst-detail-1')).toContainText('16-11-2026');
    await expect(page.getByTestId('inst-detail-1')).toContainText('₹600.00');
    await expect(page.getByTestId('inst-detail-1')).toContainText('Penalty');

    // Tabs + receipt link
    await page.getByTestId('tab-receipts').click();
    await expect(page.getByTestId('receipt-link-901')).toBeVisible();
    await expect(page.getByTestId('statement-receipts-table')).toContainText('Posted');
    await expect(page.getByTestId('statement-receipts-table')).toContainText('Reversed');
    await expect(page.getByTestId('statement-receipts-table')).not.toContainText('POSTED');
    await expect(page.getByTestId('reversal-reason-902')).toContainText('Wrong loan selected');
    await page.getByTestId('tab-charges').click();
    await expect(page.getByTestId('statement-charges-table')).toContainText('Cheque bounce');
    await page.getByTestId('tab-status-history').click();
    await expect(page.getByTestId('statement-history-table')).toContainText('Instalment past due');

    // Export PDF from statement
    const [pdfDl] = await Promise.all([
      page.waitForEvent('download'),
      page.getByTestId('statement-export-pdf-btn').click(),
    ]);
    expect(pdfDl.suggestedFilename()).toBe('statement-B001-26-00101.pdf');

    // Collect button prefills RecordReceiptPage
    await page.route('**/api/loans/by-number?*', async (route) => {
      await route.fulfill({
        json: {
          loanId: 101,
          loanNumber: 'B001/26/00101',
          borrowerName: 'Ananya Rao',
          branchId: 1,
          branchName: 'Bengaluru Main',
          status: 'OVERDUE',
          productName: 'Vyapar Plus',
          instalmentAmount: 1000,
          cachedOutstanding: 5150,
        },
      });
    });
    await page.route('**/api/loans/101/dues*', async (route) => {
      await route.fulfill({
        json: {
          loanId: 101,
          asOf: '2026-12-22',
          instalmentDue: 2000,
          instalmentOutstanding: 5000,
          chargesDue: 150,
          totalDue: 2150,
          maxCollectible: 5150,
          previewAllocations: [],
        },
      });
    });

    await page.getByTestId('statement-collect-btn').click();
    await expect(page).toHaveURL(/\/app\/collection\/receipt\?loanNumber=/);
    await expect(page.getByTestId('dues-panel')).toContainText('B001/26/00101');

    // Receipt link works when clicked from statement & /app/loans/status matches before /app/loans/:loanId
    await page.route('**/api/receipts/901', async (route) => {
      await route.fulfill({
        json: {
          id: 901,
          receiptNumber: 'RCP-2026-00901',
          loanId: 101,
          loanNumber: 'B001/26/00101',
          borrowerName: 'Ananya Rao',
          branchName: 'Bengaluru Main',
          receiptDate: '2026-11-16',
          recordedAt: '2026-11-16T11:30:00',
          amount: 600,
          mode: 'CASH',
          modeLabel: 'Cash',
          reference: null,
          emiOnly: false,
          status: 'POSTED',
          collectedBy: 7,
          collectedByName: 'Arjun Agent',
          recordedBy: 1,
          recordedByName: 'Admin',
          penaltyApplied: 0,
          feeApplied: 0,
          interestApplied: 0,
          principalApplied: 600,
          allocations: [],
          outstandingAfter: 5150,
          instalmentDueAfter: 5000,
          chargesDueAfter: 150,
          journalEntryId: 10,
          replayed: false,
        },
      });
    });
    await page.goto('/app/loans/101');
    await page.getByTestId('tab-receipts').click();
    await page.getByTestId('receipt-link-901').click();
    await expect(page).toHaveURL(/\/app\/receipts\/901/);

    await page.goto('/app/loans/status');
    await expect(page).toHaveURL(/\/app\/loans\/status/);
    await expect(page.getByRole('heading', { name: /Loan status/i })).toBeVisible();
  });

  test('P5: view-only user sees no Export/Collect/Penalties/Status buttons and receipt number is plain text', async ({ page }) => {
    await page.setViewportSize({ width: 1280, height: 800 });
    await seedSession(page, ['home.view', 'loan.account.view']);
    await mockBranches(page, 'ALL');

    await page.route('**/api/loans/filter-options', async (route) => {
      await route.fulfill({ json: { products: [], statuses: ['OVERDUE'] } });
    });
    await page.route('**/api/loans?*', async (route) => {
      await route.fulfill({
        json: { content: [makeLoanRow()], totalElements: 1, totalPages: 1, number: 0, size: 20 },
      });
    });
    await page.route('**/api/loans/101/statement', async (route) => {
      await route.fulfill({ json: makeStatement() });
    });

    await page.goto('/app/loans');
    await expect(page.getByTestId('export-xlsx-btn')).toHaveCount(0);
    await expect(page.getByTestId('export-pdf-btn')).toHaveCount(0);

    await page.goto('/app/loans/101');
    await expect(page.getByTestId('statement-collect-btn')).toHaveCount(0);
    await expect(page.getByTestId('statement-penalties-btn')).toHaveCount(0);
    await expect(page.getByTestId('statement-status-btn')).toHaveCount(0);
    await expect(page.getByTestId('statement-export-xlsx-btn')).toHaveCount(0);
    await expect(page.getByTestId('statement-export-pdf-btn')).toHaveCount(0);

    await page.getByTestId('tab-receipts').click();
    await expect(page.getByTestId('receipt-link-901')).toHaveCount(0);
    await expect(page.getByTestId('receipt-text-901')).toContainText('RCP-2026-00901');
    await page.getByTestId('tab-charges').click();
    await expect(page.getByTestId('statement-charges-table')).toBeVisible();
    await page.getByTestId('tab-status-history').click();
    await expect(page.getByTestId('statement-history-table')).toBeVisible();
  });

  test('P6: OWN phone view renders cards, hides branch filter, and expands instalment rows', async ({ page }) => {
    await page.setViewportSize({ width: 390, height: 844 });
    await seedSession(page, ['home.view', 'loan.account.view'], [1, 2]);
    await mockBranches(page, 'OWN');

    await page.route('**/api/loans/filter-options', async (route) => {
      await route.fulfill({ json: { products: [], statuses: ['ACTIVE', 'OVERDUE'] } });
    });
    await page.route('**/api/loans?*', async (route) => {
      await route.fulfill({
        json: { content: [makeLoanRow()], totalElements: 1, totalPages: 1, number: 0, size: 20 },
      });
    });
    await page.route('**/api/loans/101/statement', async (route) => {
      await route.fulfill({ json: makeStatement() });
    });

    await page.goto('/app/loans');
    await expect(page.getByTestId('loans-cards')).toBeVisible();
    await expect(page.getByTestId('loans-table')).toHaveCount(0);
    await page.getByRole('button', { name: /Filters/i }).click();
    await expect(page.getByLabel('Branch')).toHaveCount(0);

    await page.goto('/app/loans/101');
    await expect(page.getByTestId('loan-statement-page')).toBeVisible();
    await page.getByTestId('expand-inst-1').click();
    await expect(page.getByTestId('inst-detail-1')).toBeVisible();
  });

  test('P7: user without loan.account.view is redirected to /unauthorized', async ({ page }) => {
    await page.setViewportSize({ width: 1280, height: 800 });
    await seedSession(page, ['home.view']);
    await page.goto('/app/loans');
    await expect(page).toHaveURL(/\/unauthorized/);
    await page.goto('/app/loans/1');
    await expect(page).toHaveURL(/\/unauthorized/);
  });

  test('P8: non-numeric loan id goes to /not-found without calling the statement API', async ({ page }) => {
    await page.setViewportSize({ width: 1280, height: 800 });
    await seedSession(page, ['home.view', 'loan.account.view']);
    let statementCalls = 0;
    await page.route('**/api/loans/*/statement', async (route) => {
      statementCalls += 1;
      await route.fulfill({ status: 400, json: { code: 'BAD_REQUEST' } });
    });
    await page.goto('/app/loans/abc');
    await expect(page).toHaveURL(/\/not-found/);
    expect(statementCalls).toBe(0);
  });

  test('P9: WRITTEN_OFF statement shows ₹0.00 outstanding, Written off badge and rows', async ({ page }) => {
    await page.setViewportSize({ width: 1280, height: 800 });
    await seedSession(page, ['home.view', 'loan.account.view']);
    await page.route('**/api/loans/202/statement', async (route) => {
      await route.fulfill({
        json: makeStatement({
          summary: {
            loanId: 202,
            loanNumber: 'B001/26/00202',
            status: 'WRITTEN_OFF',
            dpd: 0,
            instalmentOutstanding: 0,
            overdueAmount: 0,
            notYetDueAmount: 0,
            chargesOutstanding: 0,
            penaltyOutstanding: 0,
            totalOutstanding: 0,
            totalWrittenOff: 400,
          },
          schedule: [
            {
              installmentId: 801,
              seqNo: 1,
              dueDate: '2026-08-15',
              principalDue: 1000,
              interestDue: 0,
              amountDue: 1000,
              paidAmount: 600,
              balance: 400,
              status: 'OVERDUE',
              derivedStatus: 'WRITTEN_OFF',
              paidOn: null,
              allocations: [],
              charges: [],
            },
          ],
        }),
      });
    });

    await page.goto('/app/loans/202');
    await expect(page.getByTestId('kpi-total-outstanding')).toContainText('₹0.00');
    await expect(page.getByTestId('written-off-badge')).toContainText('Written off: ₹400.00');
    await expect(page.getByTestId('schedule-row-1')).toContainText('Written off');
  });

  test('filter-options failure shows a warning and the list still loads', async ({ page }) => {
    await page.setViewportSize({ width: 1280, height: 800 });
    await seedSession(page, ['home.view', 'loan.account.view']);
    await mockBranches(page, 'ALL');
    await page.route('**/api/loans/filter-options', async (route) => {
      await route.fulfill({ status: 500, json: { code: 'INTERNAL_ERROR' } });
    });
    await page.route('**/api/loans?*', async (route) => {
      await route.fulfill({
        json: { content: [makeLoanRow()], totalElements: 1, totalPages: 1, number: 0, size: 20 },
      });
    });

    await page.goto('/app/loans');
    await expect(page.getByTestId('filter-options-error-alert')).toBeVisible();
    await expect(page.getByTestId('loan-row-101')).toContainText('B001/26/00101');
  });
});
