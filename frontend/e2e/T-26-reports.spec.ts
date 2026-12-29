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
    if (actions.includes('report.schedule.view')) {
      children.push({
        key: 'report-schedules',
        kind: 'ITEM',
        labelKey: 'menu.report-schedules',
        label: 'Report Schedules',
        path: '/app/reports/schedules',
        icon: 'schedule',
        children: [],
      });
    }
    if (actions.includes('report.download_log.view')) {
      children.push({
        key: 'report-downloads',
        kind: 'ITEM',
        labelKey: 'menu.report-downloads',
        label: 'Download Log',
        path: '/app/reports/downloads',
        icon: 'history',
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
        user: { id: 1, username: 'reports.user', fullName: 'Reports User', loanType: 'BUSINESS', mustResetPassword: false },
        actions,
      },
    });
  });

  await page.route('**/api/me', async (route) => {
    await route.fulfill({
      json: {
        user: { id: 1, username: 'reports.user', fullName: 'Reports User', loanType: 'BUSINESS', mustResetPassword: false },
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
          username: 'reports.user',
          displayName: 'Reports User',
          workspaces: ['BUSINESS'],
          branchIds,
        },
        workspace: 'BUSINESS',
        actions,
      },
    },
  );
}

test('P1: opens all 4 report tabs, filters, formats, shows dash on null efficiency, and exports XLSX/PDF', async ({ page }) => {
  await seedSession(page, [
    'home.view',
    'report.view',
    'report.loan.view',
    'report.daily_collection.view',
    'report.overdue_emi.view',
    'report.agent_efficiency.view',
    'report.export',
  ]);

  const recordedUrls: string[] = [];

  await page.route('**/api/reports/loan?*', async (route) => {
    recordedUrls.push(route.request().url());
    await route.fulfill({
      json: {
        rows: [
          {
            loanId: 1,
            loanNumber: 'B001/26/001',
            borrowerName: 'Meena Devi',
            branchName: 'Bengaluru Main',
            productName: 'Vyapar',
            disbursedOn: '2026-12-01',
            disbursed: 10000,
            paid: 2500,
            outstanding: 7500,
            penaltyCharged: 100,
            penaltyPaid: 0,
            penaltyDue: 100,
            overdue: 1000,
            advance: 0,
            daysOverdue: 5,
            status: 'ACTIVE',
            migrated: true,
          },
        ],
        page: 0,
        size: 20,
        totalRows: 1,
        totals: { disbursed: 10000, paid: 2500, outstanding: 7500, penaltyDue: 100, overdue: 1000, advance: 0 },
      },
    });
  });

  await page.route('**/api/reports/daily-collection?*', async (route) => {
    recordedUrls.push(route.request().url());
    await route.fulfill({
      json: {
        asOf: '2026-12-24',
        fundsDeployed: 10000,
        totalCollected: 2500,
        outstanding: 7500,
        expectedToday: 0,
        collectedToday: 0,
        emiPaidToday: 0,
        penaltyPaidToday: 0,
        feePaidToday: 0,
        otherPaidToday: 0,
        overdue: 1000,
        advance: 0,
        monthExpected: 2000,
        monthCollected: 1500,
        monthShortfall: 500,
        efficiencyPercent: null,
        branches: [],
      },
    });
  });

  await page.route('**/api/reports/overdue-emi?*', async (route) => {
    recordedUrls.push(route.request().url());
    await route.fulfill({
      json: {
        rows: [
          {
            loanId: 1,
            loanNumber: 'B001/26/001',
            borrowerName: 'Meena Devi',
            mobile: '9845111001',
            branchName: 'Bengaluru Main',
            agentName: 'Arjun',
            loanAmount: 10000,
            paidTillDate: 2500,
            paidThisMonth: 500,
            overdueInstalments: 1,
            overdueAmount: 1000,
            penaltyDue: 100,
            totalReceivable: 1100,
            oldestUnpaidDueDate: '2026-12-19',
            daysOverdue: 5,
            migrated: false,
          },
        ],
        page: 0,
        size: 20,
        totalRows: 1,
        totals: { overdueAmount: 1000, penaltyDue: 100, totalReceivable: 1100, loans: 1 },
      },
    });
  });

  await page.route('**/api/reports/agent-efficiency?*', async (route) => {
    recordedUrls.push(route.request().url());
    await route.fulfill({
      json: {
        from: '2026-12-01',
        to: '2026-12-24',
        rows: [
          {
            agentUserId: 7,
            agentName: 'Arjun',
            loans: 1,
            expected: 0,
            collected: 0,
            efficiencyPercent: null,
            advance: 0,
            penaltyCollected: 0,
            missedCount: 0,
            missedAmount: 0,
            overdue: 1000,
            collectedForOthers: 0,
          },
        ],
        total: {
          agentUserId: null,
          agentName: 'Total',
          loans: 1,
          expected: 0,
          collected: 0,
          efficiencyPercent: null,
          advance: 0,
          penaltyCollected: 0,
          missedCount: 0,
          missedAmount: 0,
          overdue: 1000,
          collectedForOthers: 0,
        },
        days: [],
        missed: [],
        receipts: [],
      },
    });
  });

  await page.route('**/api/reports/*/export?*', async (route) => {
    recordedUrls.push(route.request().url());
    await route.fulfill({
      status: 200,
      headers: {
        'Content-Type': 'application/octet-stream',
        'Content-Disposition': 'attachment; filename="report.xlsx"',
      },
      body: Buffer.from('PK-test'),
    });
  });

  await page.goto('/app/reports');
  await expect(page.getByText('Meena Devi')).toBeVisible();
  await expect(page.getByText('₹10,000').first()).toBeVisible();
  await expect(page.getByText('01-12-2026')).toBeVisible();

  await page.getByTestId('loan-from-input').fill('2026-11-01');
  await page.getByTestId('loan-branch-select').click();
  await page.getByRole('option', { name: 'Mysuru Branch' }).click();
  await page.getByTestId('export-xlsx-btn').click();
  await page.getByTestId('export-pdf-btn').click();

  await page.getByTestId('report-tab-daily-collection').click();
  await expect(page.getByTestId('daily-collection-tab')).toBeVisible();

  await page.getByTestId('report-tab-overdue-emi').click();
  await expect(page.getByText('9845111001')).toBeVisible();

  await page.getByTestId('report-tab-agent-efficiency').click();
  await expect(page.getByTestId('eff-pct-0')).toHaveText('—');

  expect(recordedUrls.some((u) => u.includes('/api/reports/loan?from=2026-11-01') && u.includes('branchId=2'))).toBe(true);
  expect(recordedUrls.some((u) => u.includes('/api/reports/loan/export?') && u.includes('format=XLSX'))).toBe(true);
  expect(recordedUrls.some((u) => u.includes('/api/reports/loan/export?') && u.includes('format=PDF'))).toBe(true);
});

test('P2: branch-scoped schedules hide All branches, update periods by report, handle CRUD/run-now/inline errors', async ({ page }) => {
  await seedSession(
    page,
    ['home.view', 'report.view', 'report.loan.view', 'report.schedule.view', 'report.schedule.manage'],
    'BRANCH',
    [1],
  );

  // Branch-scoped user: the report tabs offer "My branches", never "All branches" (review fix)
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
  await page.getByTestId('loan-branch-select').click();
  await expect(page.getByRole('option', { name: 'My branches' })).toBeVisible();
  await expect(page.getByRole('option', { name: 'All branches' })).toHaveCount(0);
  await page.keyboard.press('Escape');

  let schedules = [
    {
      id: 10,
      reportCode: 'DAILY_COLLECTION',
      loanType: 'BUSINESS',
      branchId: 1,
      branchName: 'Bengaluru Main',
      frequency: 'DAILY',
      runTime: '08:00',
      dayOfWeek: null,
      dayOfMonth: null,
      recipients: ['ops@shreenidhi.in'],
      period: 'RUN_DATE',
      minDaysOverdue: null,
      maxDaysOverdue: null,
      minOverdueAmount: null,
      active: true,
      lastRunAt: null,
      nextRunAt: '2026-12-25T08:00:00',
      retryCount: 0,
      version: 0,
    },
  ];

  await page.route('**/api/reports/schedules', async (route) => {
    if (route.request().method() === 'GET') {
      await route.fulfill({ json: schedules });
      return;
    }
    const body = route.request().postDataJSON() as Record<string, unknown>;
    if ((body.recipients as string[]).includes('bad@gmail.com')) {
      await route.fulfill({
        status: 400,
        json: { code: 'RECIPIENT_DOMAIN_NOT_ALLOWED', detail: 'Recipient domain gmail.com is not allowed' },
      });
      return;
    }
    if (body.reportCode === 'DAILY_COLLECTION') {
      await route.fulfill({
        status: 409,
        json: { code: 'SCHEDULE_ALREADY_EXISTS', detail: 'Already exists' },
      });
      return;
    }
    const created = {
      id: 11,
      reportCode: body.reportCode,
      loanType: 'BUSINESS',
      branchId: 1,
      branchName: 'Bengaluru Main',
      frequency: body.frequency,
      runTime: body.runTime,
      dayOfWeek: body.dayOfWeek ?? null,
      dayOfMonth: body.dayOfMonth ?? null,
      recipients: body.recipients,
      period: body.period,
      minDaysOverdue: null,
      maxDaysOverdue: null,
      minOverdueAmount: null,
      active: true,
      lastRunAt: null,
      nextRunAt: '2026-12-31T08:30:00',
      retryCount: 0,
      version: 0,
    };
    schedules = [...schedules, created as (typeof schedules)[0]];
    await route.fulfill({ status: 201, json: created });
  });

  await page.route('**/api/reports/schedules/10', async (route) => {
    const body = route.request().postDataJSON() as Record<string, unknown>;
    schedules = schedules.map((s) => (s.id === 10 ? { ...s, runTime: String(body.runTime), version: 1 } : s));
    await route.fulfill({ json: schedules[0] });
  });

  await page.route('**/api/reports/schedules/10/toggle', async (route) => {
    schedules = schedules.map((s) => (s.id === 10 ? { ...s, active: !s.active, version: s.version + 1 } : s));
    await route.fulfill({ json: schedules[0] });
  });

  await page.route('**/api/reports/schedules/10/run-now', async (route) => {
    await route.fulfill({ status: 202, json: { recipients: 1, rowCount: 3 } });
  });

  await page.goto('/app/reports/schedules');
  await expect(page.getByTestId('schedule-row-10')).toBeVisible();

  // Add monthly schedule on day 31; check All branches absent and domain/409 inline errors
  await page.getByTestId('add-schedule-btn').click();
  await page.getByTestId('schedule-branch-select').click();
  await expect(page.getByRole('option', { name: 'All branches' })).toHaveCount(0);
  await page.getByRole('option', { name: 'Bengaluru Main' }).click();

  await page.getByTestId('schedule-frequency-select').click();
  await page.getByRole('option', { name: 'Monthly' }).click();
  await page.getByTestId('schedule-dom-input').fill('31');

  await page.getByTestId('schedule-recipients-input').fill('bad@gmail.com');
  await page.getByTestId('schedule-save-btn').click();
  await expect(page.getByTestId('schedule-inline-error')).toBeVisible();

  // Duplicate schedule for same reportCode + branch triggers 409 SCHEDULE_ALREADY_EXISTS inline error
  await page.getByTestId('schedule-recipients-input').fill('ops@shreenidhi.in');
  await page.getByTestId('schedule-save-btn').click();
  await expect(page.getByTestId('schedule-inline-error')).toContainText('already exists');

  // Switching to LOAN_REPORT switches available periods
  await page.getByTestId('schedule-report-select').click();
  await page.getByRole('option', { name: 'Loan Report' }).click();
  await page.getByTestId('schedule-period-select').click();
  await expect(page.getByRole('option', { name: 'Previous Month' })).toBeVisible();
  await page.getByRole('option', { name: 'Previous Month' }).click();

  await page.getByTestId('schedule-recipients-input').fill('ops@shreenidhi.in');
  await page.getByTestId('schedule-save-btn').click();
  await expect(page.getByTestId('schedule-row-11')).toBeVisible();

  // Edit, toggle pause, and run now with confirm
  await page.getByTestId('edit-schedule-10').click();
  await page.getByTestId('schedule-runtime-input').fill('09:15');
  await page.getByTestId('schedule-save-btn').click();
  await expect(page.getByTestId('schedule-row-10')).toContainText('09:15');

  await page.getByTestId('toggle-schedule-10').click();
  await page.getByTestId('run-now-schedule-10').click();
  await page.getByRole('button', { name: 'Confirm' }).click();
  await expect(page.getByText('Queued report for 1 recipient(s) (3 rows).')).toBeVisible();
});

test('P3: Download Log filters by report and format and displays paged rows', async ({ page }) => {
  await seedSession(page, ['home.view', 'report.view', 'report.download_log.view']);

  const urls: string[] = [];
  await page.route('**/api/reports/downloads?*', async (route) => {
    urls.push(route.request().url());
    await route.fulfill({
      json: {
        content: [
          {
            id: 50,
            at: '2026-12-24T11:30:00',
            userId: 1,
            userName: 'Reports User',
            reportCode: 'LOAN_REPORT',
            loanType: 'BUSINESS',
            format: 'XLSX',
            branchId: 1,
            branchName: 'Bengaluru Main',
            rowCount: 12,
            filters: { from: '2026-12-01', to: '2026-12-24', hasSearch: false },
          },
        ],
        totalElements: 1,
        totalPages: 1,
        number: 0,
        size: 20,
      },
    });
  });

  await page.goto('/app/reports/downloads');
  await expect(page.getByText('LOAN_REPORT')).toBeVisible();

  await page.getByTestId('download-log-report-select').click();
  await page.getByRole('option', { name: 'LOAN_REPORT' }).click();
  await page.getByTestId('download-log-format-select').click();
  await page.getByRole('option', { name: 'XLSX' }).click();

  expect(urls.some((u) => u.includes('reportCode=LOAN_REPORT') && u.includes('format=XLSX'))).toBe(true);
});

test('P4: user with report.loan.view only sees one tab, no export buttons, and /unauthorized on schedules', async ({ page }) => {
  await seedSession(page, ['home.view', 'report.view', 'report.loan.view']);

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
  await expect(page.getByTestId('report-tab-daily-collection')).toHaveCount(0);
  await expect(page.getByTestId('report-tab-overdue-emi')).toHaveCount(0);
  await expect(page.getByTestId('report-tab-agent-efficiency')).toHaveCount(0);
  await expect(page.getByTestId('export-xlsx-btn')).toHaveCount(0);
  await expect(page.getByTestId('export-pdf-btn')).toHaveCount(0);

  await page.goto('/app/reports/schedules');
  await expect(page).toHaveURL(/\/unauthorized$/);
});

test('P5: Daily Collection tab navigates all 4 sub-sheets, renders dynamic month columns, and pages rows', async ({ page }) => {
  await seedSession(page, ['home.view', 'report.view', 'report.daily_collection.view']);

  const sheetRequests: string[] = [];
  await page.route('**/api/reports/daily-collection?*', async (route) => {
    await route.fulfill({
      json: {
        asOf: '2026-12-24',
        fundsDeployed: 10000,
        totalCollected: 2000,
        outstanding: 8000,
        expectedToday: 1000,
        collectedToday: 500,
        emiPaidToday: 500,
        penaltyPaidToday: 0,
        feePaidToday: 0,
        otherPaidToday: 0,
        overdue: 500,
        advance: 0,
        monthExpected: 1000,
        monthCollected: 500,
        monthShortfall: 500,
        efficiencyPercent: 50.0,
        branches: [],
      },
    });
  });

  await page.route('**/api/reports/daily-collection/sheet?*', async (route) => {
    const url = route.request().url();
    sheetRequests.push(url);
    if (url.includes('sheet=LOAN_DETAILS')) {
      await route.fulfill({
        json: {
          content: [
            {
              loanId: 1,
              loanNumber: 'B001/26/001',
              borrowerName: 'Meena Devi',
              branchName: 'Bengaluru Main',
              disbursed: 10000,
              todayEmi: 1000,
              todayPaid: 500,
              todayEmiPaid: 500,
              todayPenaltyPaid: 0,
              emiOnly: true,
              totalPaid: 2000,
              outstanding: 8000,
              overdue: 500,
              advance: 0,
              dueTillDate: 2000,
              receivedTillDate: 2000,
              totalPenaltyPaid: 0,
              totalPenaltyDue: 0,
              status: 'ACTIVE',
              lastCollectionDate: '2026-12-24',
              migrated: false,
            },
          ],
          totalElements: 25,
          totalPages: 2,
          number: url.includes('page=1') ? 1 : 0,
          size: 20,
        },
      });
      return;
    }
    const withPenalty = !url.includes('sheet=MONTHLY_DUES');
    await route.fulfill({
      json: {
        months: ['2026-11', '2026-12'],
        rows: [
          {
            loanId: 1,
            loanNumber: 'B001/26/001',
            borrowerName: 'Meena Devi',
            dues: { '2026-11': 500, '2026-12': 1000 },
            penaltyDue: withPenalty ? 100 : null,
            total: withPenalty ? 1600 : 1500,
          },
        ],
        totals: { '2026-11': 500, '2026-12': 1000 },
        penaltyDueTotal: withPenalty ? 100 : null,
        grandTotal: withPenalty ? 1600 : 1500,
        page: 0,
        size: 20,
        totalRows: 1,
      },
    });
  });

  await page.goto('/app/reports?tab=daily-collection');
  await expect(page.getByTestId('daily-collection-tab')).toBeVisible();

  await page.getByRole('tab', { name: 'Loan Details' }).click();
  await expect(page.getByTestId('daily-loan-details-table')).toContainText('Meena Devi');
  await page.getByLabel('Go to next page').click();

  await page.getByRole('tab', { name: 'Monthly Dues' }).click();
  await expect(page.getByTestId('daily-monthly-table')).toContainText('Nov-2026');
  await expect(page.getByTestId('daily-monthly-table')).toContainText('Dec-2026');

  await page.getByRole('tab', { name: 'Defaulters Till Date' }).click();
  await expect(page.getByTestId('daily-monthly-table')).toContainText('Penalty Due');

  await page.getByRole('tab', { name: 'Previous Months Defaulters' }).click();
  await expect(page.getByTestId('daily-monthly-table')).toContainText('Meena Devi');

  expect(sheetRequests.some((u) => u.includes('sheet=LOAN_DETAILS') && u.includes('page=1'))).toBe(true);
});

