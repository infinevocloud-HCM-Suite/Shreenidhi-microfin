import { expect, test, type Page } from '@playwright/test';

const SESSION_STORAGE_KEY = 'sn.session';
const ALL_DASHBOARD_ACTIONS = [
  'home.view',
  'dashboard.portfolio.view',
  'dashboard.collection.view',
  'dashboard.pipeline.view',
];

async function seedDashboardUser(
  page: Page,
  actions: string[],
  workspace: 'BUSINESS' | 'GROUP' = 'BUSINESS',
) {
  const auth = {
    status: 'authenticated',
    accessToken: 'test-token',
    user: {
      id: 7,
      username: 'asha.k',
      displayName: 'Asha K',
      workspaces: [workspace],
      branchIds: [1],
    },
    workspace,
    actions,
  };

  await page.route('**/api/me/menu', async (route) => {
    await route.fulfill({
      json: {
        workspace,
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
        ],
        phoneBar: [
          { key: 'home', labelKey: 'menu.home', label: 'Home', path: '/app/home', icon: 'home' },
        ],
        landingPath: '/app/home',
      },
    });
  });

  await page.addInitScript(
    ({ key, value }) => {
      window.localStorage.setItem(key, JSON.stringify(value));
    },
    { key: SESSION_STORAGE_KEY, value: auth },
  );
}

function makePortfolioPayload(overrides: Record<string, unknown> = {}) {
  return {
    asOf: '2026-12-29',
    activeLoans: 12,
    inTenure: 9,
    tenureOver: 3,
    fundsDeployed: 100000,
    outstanding: 85000,
    outstandingPrincipal: 75000,
    outstandingInterest: 10000,
    overdueAmount: 5000,
    overdueLoans: 2,
    penaltyDue: 250,
    scopeEmpty: false,
    ...overrides,
  };
}

function makeCollectionPayload(overrides: Record<string, unknown> = {}) {
  return {
    from: '2026-12-29',
    to: '2026-12-29',
    scopeEmpty: false,
    expected: 12000,
    collected: 9000,
    penaltyCollected: 500,
    totalCollected: 9800,
    efficiencyPercent: 75,
    overdueAtEnd: 3000,
    loansDue: 10,
    loansCollected: 7,
    loansPending: 3,
    receipts: 8,
    ...overrides,
  };
}

function makePipelinePayload(overrides: Record<string, unknown> = {}) {
  return {
    from: '2026-12-29',
    to: '2026-12-29',
    scopeEmpty: false,
    pendingByStage: [
      { stageCode: 'REGISTRATION', stageName: 'Registration', count: 2 },
      { stageCode: 'DOCUMENTS', stageName: 'Documents', count: 3 },
      { stageCode: 'FEE', stageName: 'Fee', count: 1 },
    ],
    submitted: 5,
    rejected: 1,
    disbursedCount: 4,
    disbursedAmount: 200000,
    ...overrides,
  };
}

test.describe('T-22 dashboard screen', () => {
  test('P1: home.view only shows greeting and no-figures message without dashboard API requests', async ({
    page,
  }) => {
    const dashboardCalls: string[] = [];
    await seedDashboardUser(page, ['home.view', 'loan.account.view']);
    await page.route('**/api/dashboard/**', async (route) => {
      dashboardCalls.push(route.request().url());
      await route.fulfill({ json: {} });
    });

    await page.goto('/app/home');

    await expect(page.getByRole('heading', { name: 'Welcome, Asha K' })).toBeVisible();
    await expect(page.getByTestId('dashboard-no-sections')).toContainText(
      'Your role has no dashboard figures.',
    );
    await expect(page.getByRole('link', { name: 'loans' })).toBeVisible();
    await expect(page.getByTestId('period-today')).toHaveCount(0);
    expect(dashboardCalls).toEqual([]);
  });

  test('P2: all three actions show three sections, formatted portfolio amount, null efficiency dash, and "now" sub-line', async ({
    page,
  }) => {
    await seedDashboardUser(page, ALL_DASHBOARD_ACTIONS);
    await page.route('**/api/me/branches**', async (route) => {
      await route.fulfill({
        json: { scope: 'BRANCH', branches: [{ id: 1, code: 'BR1', name: 'Main', active: true }] },
      });
    });
    await page.route('**/api/dashboard/portfolio**', async (route) => {
      await route.fulfill({ json: makePortfolioPayload() });
    });
    await page.route('**/api/dashboard/collection**', async (route) => {
      await route.fulfill({ json: makeCollectionPayload({ expected: 0, efficiencyPercent: null }) });
    });
    await page.route('**/api/dashboard/pipeline**', async (route) => {
      await route.fulfill({ json: makePipelinePayload() });
    });

    await page.goto('/app/home');

    await expect(page.getByTestId('dashboard-section-portfolio')).toBeVisible();
    await expect(page.getByTestId('dashboard-section-collection')).toBeVisible();
    await expect(page.getByTestId('dashboard-section-pipeline')).toBeVisible();
    await expect(page.getByTestId('card-funds-deployed-value')).toHaveText('₹1,00,000');
    await expect(page.getByTestId('card-efficiency-value')).toHaveText('—');
    await expect(page.getByTestId('card-pending-DOCUMENTS-sub')).toHaveText('now');
  });

  test('P3: collection-only user sees only Collection + filters; Today default, This month sets 1st, Custom shows pickers', async ({
    page,
  }) => {
    const collectionUrls: string[] = [];
    await seedDashboardUser(page, ['home.view', 'dashboard.collection.view']);
    await page.route('**/api/me/branches**', async (route) => {
      await route.fulfill({
        json: { scope: 'BRANCH', branches: [{ id: 1, code: 'BR1', name: 'Main', active: true }] },
      });
    });
    await page.route('**/api/dashboard/collection**', async (route) => {
      collectionUrls.push(route.request().url());
      await route.fulfill({ json: makeCollectionPayload() });
    });

    await page.goto('/app/home');

    await expect(page.getByTestId('dashboard-section-collection')).toBeVisible();
    await expect(page.getByTestId('card-expected-value')).toBeVisible();
    await expect(page.getByTestId('dashboard-section-portfolio')).toHaveCount(0);
    await expect(page.getByTestId('dashboard-section-pipeline')).toHaveCount(0);
    await expect(page.getByTestId('period-today')).toHaveAttribute('aria-pressed', 'true');

    collectionUrls.length = 0;
    await page.getByTestId('period-month').click();
    await expect(page).toHaveURL(/period=month/);
    await expect.poll(() => collectionUrls.length).toBeGreaterThanOrEqual(1);
    const monthRequest = new URL(collectionUrls[collectionUrls.length - 1]);
    expect(monthRequest.searchParams.get('from')).toMatch(/^\d{4}-\d{2}-01$/);

    await page.getByTestId('period-custom').click();
    await expect(page).toHaveURL(/period=custom/);
    await expect(page.getByTestId('filter-from')).toBeVisible();
    await expect(page.getByTestId('filter-to')).toBeVisible();
  });

  test('P4: ALL scope with 2 branches shows branch picker, filters all sections, and persists across reload', async ({
    page,
  }) => {
    const requests: string[] = [];
    await seedDashboardUser(page, ALL_DASHBOARD_ACTIONS);
    await page.route('**/api/me/branches**', async (route) => {
      await route.fulfill({
        json: {
          scope: 'ALL',
          branches: [
            { id: 1, code: 'BR1', name: 'Bengaluru Main', active: true },
            { id: 2, code: 'BR2', name: 'Mysuru', active: true },
          ],
        },
      });
    });
    await page.route('**/api/dashboard/**', async (route) => {
      requests.push(route.request().url());
      const url = route.request().url();
      if (url.includes('/portfolio')) {
        await route.fulfill({ json: makePortfolioPayload() });
      } else if (url.includes('/collection')) {
        await route.fulfill({ json: makeCollectionPayload() });
      } else {
        await route.fulfill({ json: makePipelinePayload() });
      }
    });

    await page.goto('/app/home');
    await expect(page.getByTestId('dashboard-branch-select')).toBeVisible();

    requests.length = 0;
    await page.getByTestId('dashboard-branch-select').click();
    await page.getByRole('option', { name: 'Mysuru' }).click();

    await expect(page).toHaveURL(/branchId=2/);
    await expect
      .poll(() => new Set(requests.filter((u) => u.includes('branchId=2')).map((u) => new URL(u).pathname)).size)
      .toBe(3);

    requests.length = 0;
    await page.reload();
    await expect(page).toHaveURL(/branchId=2/);
    await expect
      .poll(() => new Set(requests.filter((u) => u.includes('branchId=2')).map((u) => new URL(u).pathname)).size)
      .toBe(3);
  });

  test('P5: scopeEmpty responses render role scope messages per section', async ({ page }) => {
    await seedDashboardUser(page, ALL_DASHBOARD_ACTIONS);
    await page.route('**/api/me/branches**', async (route) => {
      await route.fulfill({ json: { scope: 'OWN', branches: [] } });
    });
    await page.route('**/api/dashboard/portfolio**', async (route) => {
      await route.fulfill({ json: makePortfolioPayload({ scopeEmpty: true }) });
    });
    await page.route('**/api/dashboard/collection**', async (route) => {
      await route.fulfill({ json: makeCollectionPayload({ scopeEmpty: true }) });
    });
    await page.route('**/api/dashboard/pipeline**', async (route) => {
      await route.fulfill({ json: makePipelinePayload({ scopeEmpty: true }) });
    });

    await page.goto('/app/home');

    await expect(page.getByTestId('dashboard-section-portfolio')).toContainText(
      'No loans in your scope',
    );
    await expect(page.getByTestId('dashboard-section-collection')).toContainText(
      'No loans in your scope',
    );
    await expect(page.getByTestId('dashboard-section-pipeline')).toContainText(
      'No applications in your scope',
    );
  });

  test('P6: portfolio 500 error shows section Retry while other sections render; 403 hides section; Retry recovers', async ({
    page,
  }) => {
    let portfolioCalls = 0;
    await seedDashboardUser(page, ALL_DASHBOARD_ACTIONS);
    await page.route('**/api/me/branches**', async (route) => {
      await route.fulfill({ json: { scope: 'OWN', branches: [] } });
    });
    await page.route('**/api/dashboard/portfolio**', async (route) => {
      portfolioCalls += 1;
      if (portfolioCalls === 1) {
        await route.fulfill({
          status: 500,
          contentType: 'application/problem+json',
          body: JSON.stringify({
            type: 'about:blank',
            title: 'Internal Server Error',
            status: 500,
            detail: 'Query timeout',
            code: 'INTERNAL_ERROR',
            requestId: 'req-500',
          }),
        });
        return;
      }
      await route.fulfill({ json: makePortfolioPayload() });
    });
    await page.route('**/api/dashboard/collection**', async (route) => {
      await route.fulfill({ json: makeCollectionPayload() });
    });
    await page.route('**/api/dashboard/pipeline**', async (route) => {
      await route.fulfill({
        status: 403,
        contentType: 'application/problem+json',
        body: JSON.stringify({
          type: 'about:blank',
          title: 'Forbidden',
          status: 403,
          detail: 'Denied',
          code: 'FORBIDDEN',
          requestId: 'req-403-pipe',
        }),
      });
    });

    await page.goto('/app/home');

    await expect(page.getByTestId('dashboard-section-portfolio-retry')).toBeVisible();
    await expect(page.getByTestId('card-expected-value')).toBeVisible();
    await expect(page.getByTestId('dashboard-section-pipeline')).toHaveCount(0);

    await page.getByTestId('dashboard-section-portfolio-retry').click();
    await expect(page.getByTestId('card-funds-deployed-value')).toHaveText('₹1,00,000');
  });

  test('P7: card links navigate when actions held and are plain without those actions', async ({
    page,
  }) => {
    await seedDashboardUser(page, [
      ...ALL_DASHBOARD_ACTIONS,
      'loan.account.view',
      'collection.view',
      'report.view',
      'report.overdue_emi.view',
    ]);
    await page.route('**/api/me/branches**', async (route) => {
      await route.fulfill({ json: { scope: 'OWN', branches: [] } });
    });
    await page.route('**/api/dashboard/portfolio**', async (route) => {
      await route.fulfill({ json: makePortfolioPayload() });
    });
    await page.route('**/api/dashboard/collection**', async (route) => {
      await route.fulfill({ json: makeCollectionPayload() });
    });
    await page.route('**/api/dashboard/pipeline**', async (route) => {
      await route.fulfill({ json: makePipelinePayload() });
    });

    await page.goto('/app/home');
    await page.getByTestId('card-overdue-amount').locator('a').click();
    await expect(page).toHaveURL(/\/app\/loans\?status=OVERDUE,NPA$/);

    await page.goto('/app/home');
    await page.getByTestId('card-penalty-due').locator('a').click();
    await expect(page).toHaveURL(/\/app\/reports\?tab=overdue-emi$/);

    await page.goto('/app/home');
    await page.getByTestId('collection-section-link').click();
    await expect(page).toHaveURL(/\/app\/collection$/);

    await seedDashboardUser(page, ALL_DASHBOARD_ACTIONS);
    await page.goto('/app/home');
    await expect(page.getByTestId('card-overdue-amount').locator('a')).toHaveCount(0);
    await expect(page.getByTestId('card-penalty-due').locator('a')).toHaveCount(0);
    await expect(page.getByTestId('collection-section-link')).toHaveCount(0);
  });

  test('P8: phone viewport shows two cards per row, filters in drawer, and Home in bottom bar', async ({
    page,
  }) => {
    await seedDashboardUser(page, ALL_DASHBOARD_ACTIONS);
    await page.route('**/api/me/branches**', async (route) => {
      await route.fulfill({ json: { scope: 'OWN', branches: [] } });
    });
    await page.route('**/api/dashboard/portfolio**', async (route) => {
      await route.fulfill({ json: makePortfolioPayload() });
    });
    await page.route('**/api/dashboard/collection**', async (route) => {
      await route.fulfill({ json: makeCollectionPayload() });
    });
    await page.route('**/api/dashboard/pipeline**', async (route) => {
      await route.fulfill({ json: makePipelinePayload() });
    });

    await page.setViewportSize({ width: 390, height: 844 });
    await page.goto('/app/home');

    const card1 = await page.getByTestId('card-open-loans').boundingBox();
    const card2 = await page.getByTestId('card-funds-deployed').boundingBox();
    const card3 = await page.getByTestId('card-outstanding').boundingBox();
    expect(card1).not.toBeNull();
    expect(card2).not.toBeNull();
    expect(card3).not.toBeNull();
    expect(Math.abs(card1!.y - card2!.y)).toBeLessThanOrEqual(4);
    expect(card3!.y).toBeGreaterThan(card1!.y + 20);

    await expect(page.getByTestId('period-today')).toHaveCount(0);
    await page.getByTestId('dashboard-filters-button').click();
    await expect(page.getByTestId('dashboard-filters-drawer')).toBeVisible();
    await expect(page.getByTestId('period-today')).toBeVisible();

    await expect(page.getByTestId('mobile-bottom-bar')).toContainText('Home');
  });
  test('P9: custom period with an incomplete range shows a notice instead of loading the period sections', async ({
    page,
  }) => {
    const calls: string[] = [];
    await seedDashboardUser(page, ALL_DASHBOARD_ACTIONS);
    await page.route('**/api/me/branches**', async (route) => {
      await route.fulfill({ json: { scope: 'ALL', branches: [] } });
    });
    await page.route('**/api/dashboard/portfolio**', async (route) => {
      await route.fulfill({ json: makePortfolioPayload() });
    });
    await page.route('**/api/dashboard/collection**', async (route) => {
      calls.push(route.request().url());
      await route.fulfill({ json: makeCollectionPayload() });
    });
    await page.route('**/api/dashboard/pipeline**', async (route) => {
      calls.push(route.request().url());
      await route.fulfill({ json: makePipelinePayload() });
    });

    await page.goto('/app/home?period=custom&from=2026-12-20');

    await expect(page.getByTestId('card-open-loans-value')).toBeVisible();
    await expect(page.getByTestId('dashboard-section-collection-notice')).toContainText(
      'Choose a valid From and To date',
    );
    await expect(page.getByTestId('dashboard-section-pipeline-notice')).toBeVisible();
    await expect(page.getByTestId('dashboard-section-collection-skeleton')).toHaveCount(0);
    expect(calls).toEqual([]);
  });

  test('P10: home.view-only landing links use the menu label', async ({ page }) => {
    await seedDashboardUser(page, ['home.view', 'loan.account.view']);
    await page.route('**/api/me/menu', async (route) => {
      await route.fulfill({
        json: {
          workspace: 'BUSINESS',
          items: [
            { key: 'home', kind: 'ITEM', labelKey: 'menu.home', label: 'Home', path: '/app/home', icon: 'home', children: [] },
            { key: 'loans', kind: 'ITEM', labelKey: 'menu.loans', label: 'Loan accounts', path: '/app/loans', icon: 'loans', children: [] },
          ],
          phoneBar: [],
          landingPath: '/app/home',
        },
      });
    });

    await page.goto('/app/home');

    await expect(page.getByTestId('dashboard-no-sections')).toBeVisible();
    await expect(page.getByRole('link', { name: 'Loan accounts' })).toBeVisible();
    await expect(page.getByRole('link', { name: 'loans', exact: true })).toHaveCount(0);
  });
});
