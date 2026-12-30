import { expect, test, type Page } from '@playwright/test';

const SESSION_STORAGE_KEY = 'sn.session';

async function seedSession(
  page: Page,
  actions: string[],
  scope: 'ALL' | 'BRANCH' | 'OWN' = 'ALL',
  branchIds = [1, 2],
) {
  await page.route('**/api/me/menu', async (route) => {
    const children = [];
    if (actions.includes('report.view')) {
      children.push({
        key: 'reports-hub',
        kind: 'ITEM',
        labelKey: 'menu.reports-hub',
        label: 'Reports',
        path: '/app/reports',
        icon: 'report',
        children: [],
      });
    }
    await route.fulfill({
      json: {
        workspace: 'BUSINESS',
        items: [
          { key: 'home', kind: 'ITEM', labelKey: 'menu.home', label: 'Home', path: '/app/home', icon: 'home', children: [] },
          ...(children.length > 0
            ? [{ key: 'reports', kind: 'GROUP', labelKey: 'menu.reports', label: 'Reports', path: null, icon: 'report', children }]
            : []),
        ],
        phoneBar: [{ key: 'home', labelKey: 'menu.home', label: 'Home', path: '/app/home', icon: 'home' }],
        landingPath: '/app/home',
      },
    });
  });

  await page.route('**/api/me/branches*', async (route) => {
    await route.fulfill({
      json: {
        scope,
        branches: [
          { id: 1, code: 'B001', name: 'Bengaluru Main', regionId: 1, branchType: 'BOTH' },
          ...(scope === 'ALL' ? [{ id: 2, code: 'B002', name: 'Mysuru Branch', regionId: 1, branchType: 'BOTH' }] : []),
        ],
      },
    });
  });

  await page.route('**/api/auth/refresh', async (route) => {
    await route.fulfill({
      json: {
        accessToken: 'e2e-token',
        expiresInSeconds: 900,
        user: { id: 1, username: 't55.user', fullName: 'T55 User', loanType: 'BUSINESS', mustResetPassword: false },
        actions,
      },
    });
  });

  await page.route('**/api/me', async (route) => {
    await route.fulfill({
      json: {
        user: { id: 1, username: 't55.user', fullName: 'T55 User', loanType: 'BUSINESS', mustResetPassword: false },
        actions,
        branchIds,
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
        accessToken: 'e2e-token',
        user: {
          id: 1,
          username: 't55.user',
          displayName: 'T55 User',
          workspaces: ['BUSINESS'],
          branchIds,
        },
        workspace: 'BUSINESS',
        actions,
      },
    },
  );
}

const SAMPLE_RESPONSE = {
  from: '2026-12-29',
  to: '2027-01-04',
  page: 0,
  size: 20,
  totalRows: 2,
  rows: [
    {
      installmentId: 101,
      loanId: 1,
      loanNumber: 'B001/55/001',
      seqNo: 2,
      dueDate: '2026-12-30',
      borrowerName: 'Meena Devi',
      mobile: '9845111001',
      branchName: 'Bengaluru Main',
      agentName: 'Arjun One',
      principalDue: 800,
      interestDue: 200,
      amountDue: 1000,
      paidAmount: 400,
      balanceDue: 600,
      status: 'PARTLY_PAID',
      migrated: true,
    },
    {
      installmentId: 102,
      loanId: 2,
      loanNumber: 'B002/55/004',
      seqNo: 1,
      dueDate: '2027-01-02',
      borrowerName: 'Sita Verma',
      mobile: '9845111003',
      branchName: 'Mysuru Branch',
      agentName: 'Bala Two',
      principalDue: 1000,
      interestDue: 200,
      amountDue: 1200,
      paidAmount: 0,
      balanceDue: 1200,
      status: 'PENDING',
      migrated: false,
    },
  ],
  totals: {
    instalments: 2,
    loans: 2,
    principalDue: 1800,
    interestDue: 400,
    amountDue: 2200,
    paidAmount: 400,
    balanceDue: 1800,
  },
};

test('E1: ADMIN views Period Due List, filters by status, checks totals, and exports XLSX', async ({ page }) => {
  const consoleErrors: string[] = [];
  const serverErrors: number[] = [];
  page.on('console', (msg) => {
    if (msg.type() === 'error') consoleErrors.push(msg.text());
  });
  page.on('response', (res) => {
    if (res.status() >= 500) serverErrors.push(res.status());
  });

  const seenUrls: string[] = [];
  await seedSession(page, ['home.view', 'report.view', 'report.period_due.view', 'report.export'], 'ALL');

  await page.route('**/api/reports/period-due?*', async (route) => {
    seenUrls.push(route.request().url());
    await route.fulfill({ json: SAMPLE_RESPONSE });
  });

  let exportCalled = false;
  await page.route('**/api/reports/period-due/export?*', async (route) => {
    exportCalled = true;
    await route.fulfill({
      status: 200,
      headers: {
        'Content-Type': 'application/vnd.openxmlformats-officedocument.spreadsheetml.sheet',
        'Content-Disposition': 'attachment; filename="period-due.xlsx"',
      },
      body: Buffer.from('PK\x03\x04mock-xlsx'),
    });
  });

  await page.goto('/app/reports?tab=period-due');
  await expect(page.getByTestId('period-due-tab')).toBeVisible();
  await expect(page.getByText('B001/55/001')).toBeVisible();
  await expect(page.getByText('Meena Devi')).toBeVisible();
  const totalsRow = page.getByTestId('period-due-totals-row');
  await expect(totalsRow).toContainText('2 instalments, 2 loans');
  await expect(totalsRow).toContainText('₹1,800');
  await expect(totalsRow).toContainText('₹400');
  await expect(totalsRow).toContainText('₹2,200');

  await page.getByTestId('period-due-from-input').fill('2026-12-29');
  await page.getByTestId('period-due-to-input').fill('2027-01-05');
  await page.getByTestId('period-due-status-select').click();
  await page.getByRole('option', { name: 'Unpaid' }).click();

  await expect
    .poll(() =>
      seenUrls.some(
        (u) => u.includes('from=2026-12-29') && u.includes('to=2027-01-05') && u.includes('status=UNPAID'),
      ),
    )
    .toBe(true);

  const downloadPromise = page.waitForEvent('download');
  await page.getByTestId('export-xlsx-btn').click();
  const download = await downloadPromise;
  expect(download.suggestedFilename()).toBe('period-due.xlsx');
  expect(exportCalled).toBe(true);
  expect(consoleErrors).toEqual([]);
  expect(serverErrors).toEqual([]);
});

test('E2: user without report.period_due.view does not see Period Due List tab', async ({ page }) => {
  await seedSession(page, ['home.view', 'report.view', 'report.loan.view'], 'ALL');
  await page.route('**/api/reports/loan?*', async (route) => {
    await route.fulfill({
      json: {
        rows: [],
        page: 0,
        size: 20,
        totalRows: 0,
        totals: { disbursed: 0, paid: 0, outstanding: 0, penaltyDue: 0, overdue: 0, advance: 0 },
      },
    });
  });

  await page.goto('/app/reports');
  await expect(page.getByTestId('report-tab-loan')).toBeVisible();
  await expect(page.getByTestId('report-tab-period-due')).toHaveCount(0);
});

test('E3: OWN-scoped user does not see branch selector and renders scoped rows', async ({ page }) => {
  await seedSession(page, ['home.view', 'report.view', 'report.period_due.view'], 'OWN', [1]);
  await page.route('**/api/reports/period-due?*', async (route) => {
    await route.fulfill({
      json: {
        ...SAMPLE_RESPONSE,
        totalRows: 1,
        rows: [SAMPLE_RESPONSE.rows[0]],
        totals: {
          instalments: 1,
          loans: 1,
          principalDue: 800,
          interestDue: 200,
          amountDue: 1000,
          paidAmount: 400,
          balanceDue: 600,
        },
      },
    });
  });

  await page.goto('/app/reports?tab=period-due');
  await expect(page.getByTestId('period-due-tab')).toBeVisible();
  await expect(page.getByTestId('period-due-branch-select')).toHaveCount(0);
  await expect(page.getByText('B001/55/001')).toBeVisible();
});
