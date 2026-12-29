import { expect, test, type Page } from '@playwright/test';

const SESSION_STORAGE_KEY = 'sn.session';

async function seedSession(page: Page, actions: string[]) {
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
    if (actions.includes('report.auditor.export')) {
      children.push({
        key: 'auditor-export',
        kind: 'ITEM',
        labelKey: 'menu.auditor-export',
        label: 'Auditor Export',
        path: '/app/reports/auditor-export',
        icon: 'download',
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

  await page.route('**/api/auth/refresh', async (route) => {
    await route.fulfill({
      json: {
        accessToken: 'e2e-token',
        expiresInSeconds: 900,
        user: { id: 1, username: 'auditor.user', fullName: 'Auditor User', loanType: 'BUSINESS', mustResetPassword: false },
        actions,
      },
    });
  });

  await page.route('**/api/me', async (route) => {
    await route.fulfill({
      json: {
        user: { id: 1, username: 'auditor.user', fullName: 'Auditor User', loanType: 'BUSINESS', mustResetPassword: false },
        actions,
        branchIds: [1],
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
          username: 'auditor.user',
          displayName: 'Auditor User',
          workspaces: ['BUSINESS'],
          branchIds: [1],
        },
        workspace: 'BUSINESS',
        actions,
      },
    },
  );
}

test('P1 & P2: ADMIN opens Auditor Export, sees counts/balanced chip, and downloads XLSX/PDF', async ({ page }) => {
  const consoleErrors: string[] = [];
  const serverErrors: number[] = [];
  const exportUrls: string[] = [];

  page.on('console', (msg) => {
    if (msg.type() === 'error') consoleErrors.push(msg.text());
  });
  page.on('response', (res) => {
    if (res.status() >= 500) serverErrors.push(res.status());
  });

  await seedSession(page, ['home.view', 'report.view', 'report.auditor.export']);

  await page.route('**/api/reports/auditor/summary*', async (route) => {
    await route.fulfill({
      json: {
        from: '2026-12-01',
        to: '2026-12-29',
        asOf: '2026-12-29',
        journalLineCount: 42,
        trialBalanceAccountCount: 12,
        trialBalanceBalanced: true,
        trialBalanceDifference: 0,
        loanCount: 8,
        receiptCount: 15,
        chargeCount: 3,
      },
    });
  });

  await page.route('**/api/reports/auditor/**/export*', async (route) => {
    exportUrls.push(route.request().url());
    await route.fulfill({
      status: 200,
      headers: {
        'Content-Type': route.request().url().includes('format=PDF')
          ? 'application/pdf'
          : 'application/vnd.openxmlformats-officedocument.spreadsheetml.sheet',
        'Content-Disposition': 'attachment; filename="auditor-export.bin"',
      },
      body: 'stub-export-bytes',
    });
  });

  await page.goto('/app/reports/auditor-export');

  await expect(page.getByTestId('auditor-export-page')).toBeVisible();
  await expect(page.getByTestId('auditor-card-journal')).toBeVisible();
  await expect(page.getByTestId('auditor-card-trial-balance')).toBeVisible();
  await expect(page.getByTestId('auditor-card-loan-statements')).toBeVisible();
  await expect(page.getByTestId('auditor-journal-count')).toContainText('42');
  await expect(page.getByTestId('auditor-tb-balance-chip')).toContainText('Balanced');
  await expect(page.getByTestId('auditor-pack-count')).toContainText('8 loans');

  await page.getByTestId('auditor-journal-export-xlsx').click();
  await page.getByTestId('auditor-journal-export-pdf').click();
  await page.getByTestId('auditor-tb-export-xlsx').click();
  await page.getByTestId('auditor-pack-export-xlsx').click();

  await expect.poll(() => exportUrls.length).toBe(4);
  expect(exportUrls.some((u) => u.includes('/journal/export') && u.includes('format=XLSX'))).toBe(true);
  expect(exportUrls.some((u) => u.includes('/journal/export') && u.includes('format=PDF'))).toBe(true);
  expect(exportUrls.some((u) => u.includes('/trial-balance/export') && u.includes('format=XLSX'))).toBe(true);
  expect(exportUrls.some((u) => u.includes('/loan-statements/export') && u.includes('format=XLSX'))).toBe(true);
  expect(consoleErrors).toEqual([]);
  expect(serverErrors).toEqual([]);
});

test('P3: non-admin without report.auditor.export sees Access denied', async ({ page }) => {
  await seedSession(page, ['home.view', 'report.view']);

  await page.goto('/app/reports/auditor-export');

  await expect(page.getByText('Access denied')).toBeVisible();
  await expect(page.getByTestId('auditor-export-page')).toHaveCount(0);
});
