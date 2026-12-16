import { expect, test, type Page } from '@playwright/test';

const SESSION_STORAGE_KEY = 'sn.session';

async function seedSession(page: Page, actions: string[]) {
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
    if (actions.includes('agent_assignment.view')) {
      items.push({
        key: 'agent-allocation',
        kind: 'ITEM',
        labelKey: 'menu.agent-allocation',
        label: 'Agent allocation',
        path: '/app/business/agent-allocation',
        icon: 'people',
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

  await page.route('**/api/auth/me', (route) =>
    route.fulfill({
      json: {
        id: 9,
        username: 'mgr.one',
        displayName: 'Manager One',
        branches: [{ id: 1, code: 'B01', name: 'Branch One' }],
      },
    }),
  );

  const auth = {
    status: 'authenticated',
    accessToken: 'test-token',
    user: {
      id: 9,
      username: 'mgr.one',
      displayName: 'Manager One',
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

const AGENTS = [
  { userId: 21, name: 'Agent Alpha', branchNames: ['Branch One'], heldCount: 2, temporaryCount: 0 },
  { userId: 22, name: 'Agent Beta', branchNames: ['Branch One'], heldCount: 1, temporaryCount: 1 },
];

const POOL_LOANS = [
  {
    loanId: 101,
    loanNumber: 'BL-001',
    borrowerName: 'Asha Traders',
    branchId: 1,
    branchName: 'Branch One',
    status: 'ACTIVE',
    instalmentAmount: 1000,
    cachedOutstanding: 11000,
    agentUserId: null,
    agentName: null,
    kind: null,
    startDate: null,
    plannedEndDate: null,
    revertToAgentUserId: null,
    revertToAgentName: null,
  },
  {
    loanId: 102,
    loanNumber: 'BL-002',
    borrowerName: 'Bala Stores',
    branchId: 1,
    branchName: 'Branch One',
    status: 'ACTIVE',
    instalmentAmount: 1200,
    cachedOutstanding: 14000,
    agentUserId: null,
    agentName: null,
    kind: null,
    startDate: null,
    plannedEndDate: null,
    revertToAgentUserId: null,
    revertToAgentName: null,
  },
];

const AGENT_LOANS = [
  {
    loanId: 103,
    loanNumber: 'BL-003',
    borrowerName: 'Chitra Textiles',
    branchId: 1,
    branchName: 'Branch One',
    status: 'ACTIVE',
    instalmentAmount: 1500,
    cachedOutstanding: 18000,
    agentUserId: 21,
    agentName: 'Agent Alpha',
    kind: 'PERMANENT',
    startDate: '2026-12-01',
    plannedEndDate: null,
    revertToAgentUserId: null,
    revertToAgentName: null,
  },
  {
    loanId: 104,
    loanNumber: 'BL-004',
    borrowerName: 'Deepa Dairy',
    branchId: 1,
    branchName: 'Branch One',
    status: 'ACTIVE',
    instalmentAmount: 2000,
    cachedOutstanding: 22000,
    agentUserId: 21,
    agentName: 'Agent Alpha',
    kind: 'TEMPORARY',
    startDate: '2026-12-10',
    plannedEndDate: '2026-12-25',
    revertToAgentUserId: 22,
    revertToAgentName: 'Agent Beta',
  },
];

test('P1 & P2: menu entry, counts, assign 2 pool loans permanently, and list refreshes', async ({ page }) => {
  await seedSession(page, ['home.view', 'agent_assignment.view', 'agent_assignment.manage']);

  let assignedDone = false;
  let capturedAssign: Record<string, unknown> | null = null;
  await page.route('**/api/business/agent-assignments/agents*', (route) => route.fulfill({ json: AGENTS }));
  await page.route('**/api/business/agent-assignments/loans?*', (route) => {
    const url = new URL(route.request().url());
    const filter = url.searchParams.get('filter');
    if (filter === 'UNASSIGNED') {
      const content = assignedDone ? [] : POOL_LOANS;
      return route.fulfill({
        json: { content, totalElements: content.length, totalPages: 1, number: 0, size: 50 },
      });
    }
    return route.fulfill({
      json: { content: AGENT_LOANS, totalElements: 2, totalPages: 1, number: 0, size: 50 },
    });
  });
  await page.route('**/api/business/agent-assignments/eligible-agents*', (route) =>
    route.fulfill({
      json: [
        { userId: 21, name: 'Agent Alpha', heldCount: 2 },
        { userId: 22, name: 'Agent Beta', heldCount: 1 },
      ],
    }),
  );
  await page.route('**/api/business/agent-assignments/assign', async (route) => {
    capturedAssign = route.request().postDataJSON() as Record<string, unknown>;
    assignedDone = true;
    await route.fulfill({ json: { processed: 2, notAssignedLoanIds: [] } });
  });

  await page.goto('/app/business/agent-allocation');
  await expect(page.locator('nav').getByText('Agent allocation')).toBeVisible();
  await expect(page.getByText('Unassigned (2)')).toBeVisible();
  await expect(page.getByText('Agent Alpha')).toBeVisible();

  const checkboxes = page.locator('tbody input[type="checkbox"]');
  await checkboxes.nth(0).check();
  await checkboxes.nth(1).check();
  await page.getByRole('button', { name: 'Assign to agent' }).click();

  await page.getByRole('combobox', { name: 'Agent' }).click();
  await page.getByRole('option', { name: /Agent Alpha/ }).click();
  await Promise.all([
    page.waitForResponse((r) => r.url().includes('/api/business/agent-assignments/assign') && r.status() === 200),
    page.getByRole('button', { name: /Confirm/ }).click(),
  ]);

  await expect(page.getByText('Assigned 2 loan(s).')).toBeVisible();
  await expect(page.getByText('Unassigned (0)')).toBeVisible();
  expect(capturedAssign).toEqual({
    loanIds: [101, 102],
    agentUserId: 21,
    kind: 'PERMANENT',
    plannedEndDate: null,
  });
});

test('P3, P4, P5, P6, P7: move temporary validation, end cover confirm, remove to pool, and history', async ({
  page,
}) => {
  await seedSession(page, ['home.view', 'agent_assignment.view', 'agent_assignment.manage']);

  let capturedMove: Record<string, unknown> | null = null;
  let capturedEndCover = false;
  let capturedRemove: Record<string, unknown> | null = null;

  await page.route('**/api/business/agent-assignments/agents*', (route) => route.fulfill({ json: AGENTS }));
  await page.route('**/api/business/agent-assignments/loans?*', (route) => {
    const url = new URL(route.request().url());
    const filter = url.searchParams.get('filter');
    if (filter === 'UNASSIGNED') {
      return route.fulfill({
        json: { content: POOL_LOANS, totalElements: 2, totalPages: 1, number: 0, size: 50 },
      });
    }
    return route.fulfill({
      json: { content: AGENT_LOANS, totalElements: 2, totalPages: 1, number: 0, size: 50 },
    });
  });
  await page.route('**/api/business/agent-assignments/eligible-agents*', (route) =>
    route.fulfill({ json: [{ userId: 22, name: 'Agent Beta', heldCount: 1 }] }),
  );
  await page.route('**/api/business/agent-assignments/move', async (route) => {
    capturedMove = route.request().postDataJSON() as Record<string, unknown>;
    await route.fulfill({ json: { processed: 1, notAssignedLoanIds: [] } });
  });
  await page.route('**/api/business/agent-assignments/loans/104/end-cover', async (route) => {
    capturedEndCover = true;
    await route.fulfill({ json: { ...AGENT_LOANS[1], kind: 'PERMANENT', agentUserId: 22, agentName: 'Agent Beta' } });
  });
  await page.route('**/api/business/agent-assignments/remove', async (route) => {
    capturedRemove = route.request().postDataJSON() as Record<string, unknown>;
    await route.fulfill({ json: { processed: 1, notAssignedLoanIds: [] } });
  });
  await page.route('**/api/business/agent-assignments/loans/103/history', (route) =>
    route.fulfill({
      json: [
        {
          id: 2,
          agentUserId: 21,
          agentName: 'Agent Alpha',
          kind: 'PERMANENT',
          startDate: '2026-12-10',
          endDate: null,
          plannedEndDate: null,
          revertToAgentName: null,
          reason: 'Latest',
          assignedByName: 'Manager One',
          assignedAt: '2026-12-10T10:00:00',
          endedByName: null,
          endedAt: null,
          endReason: null,
        },
        {
          id: 1,
          agentUserId: 22,
          agentName: 'Agent Beta',
          kind: 'PERMANENT',
          startDate: '2026-12-01',
          endDate: '2026-12-09',
          plannedEndDate: null,
          revertToAgentName: null,
          reason: 'Initial',
          assignedByName: 'Manager One',
          assignedAt: '2026-12-01T10:00:00',
          endedByName: 'Manager One',
          endedAt: '2026-12-10T09:59:00',
          endReason: 'MOVED',
        },
      ],
    }),
  );

  await page.goto('/app/business/agent-allocation');
  await page.getByText('Agent Alpha').click();
  await expect(page.getByText('BL-003')).toBeVisible();
  await expect(page.getByText('Temporary until 25-12-2026 → reverts to Agent Beta')).toBeVisible();

  // P3 & P4: Move temporary validation then valid date
  await page.locator('tbody input[type="checkbox"]').nth(0).check();
  await page.getByRole('button', { name: 'Move selected' }).click();
  await page.getByRole('combobox', { name: 'Agent' }).click();
  await page.getByRole('option', { name: /Agent Beta/ }).click();
  await page.getByLabel('Temporary cover').check();
  await expect(page.getByRole('button', { name: /Confirm/ })).toBeDisabled();
  await expect(page.getByText('End date is required (DD-MM-YYYY)')).toBeVisible();

  await page.getByLabel('Cover end date (DD-MM-YYYY)').fill('31-12-2026');
  await Promise.all([
    page.waitForResponse((r) => r.url().includes('/api/business/agent-assignments/move') && r.status() === 200),
    page.getByRole('button', { name: /Confirm/ }).click(),
  ]);
  expect(capturedMove).toEqual({
    loanIds: [103],
    toAgentUserId: 22,
    kind: 'TEMPORARY',
    plannedEndDate: '2026-12-31',
  });

  // P5: End cover with confirm dialog
  await page.getByRole('button', { name: 'End cover' }).click();
  await expect(page.getByText('End temporary cover on BL-004 now?')).toBeVisible();
  await Promise.all([
    page.waitForResponse((r) => r.url().includes('/api/business/agent-assignments/loans/104/end-cover') && r.status() === 200),
    page.getByRole('button', { name: 'Confirm' }).click(),
  ]);
  await expect(page.getByText('Ended cover on BL-004.')).toBeVisible();
  expect(capturedEndCover).toBe(true);

  // P6: Remove to pool
  await page.locator('tbody input[type="checkbox"]').nth(0).check();
  await page.getByRole('button', { name: 'Remove to pool' }).click();
  await Promise.all([
    page.waitForResponse((r) => r.url().includes('/api/business/agent-assignments/remove') && r.status() === 200),
    page.getByRole('button', { name: 'Confirm' }).click(),
  ]);
  expect(capturedRemove).toEqual({ loanIds: [103] });

  // P7: History newest first
  await page.getByRole('button', { name: 'History' }).first().click();
  await expect(page.getByText('Assignment history — BL-003')).toBeVisible();
  const historyRows = page.locator('[role="dialog"] tbody tr');
  await expect(historyRows).toHaveCount(2);
  await expect(historyRows.nth(0)).toContainText('Latest');
  await expect(historyRows.nth(1)).toContainText('Initial');
});

test('P8, P9, P10: viewer hides all manage buttons, 409 shows refresh message, unauthorized hides screen', async ({
  page,
}) => {
  // P8: view-only user
  await seedSession(page, ['home.view', 'agent_assignment.view']);
  await page.route('**/api/business/agent-assignments/agents*', (route) => route.fulfill({ json: AGENTS }));
  await page.route('**/api/business/agent-assignments/loans?*', (route) =>
    route.fulfill({ json: { content: AGENT_LOANS, totalElements: 2, totalPages: 1, number: 0, size: 50 } }),
  );
  await page.goto('/app/business/agent-allocation');
  await expect(page.getByRole('button', { name: 'Assign to agent' })).toHaveCount(0);
  await page.getByText('Agent Alpha').click();
  await expect(page.getByText('BL-003')).toBeVisible();
  await expect(page.getByRole('button', { name: 'Move selected' })).toHaveCount(0);
  await expect(page.getByRole('button', { name: 'Move all' })).toHaveCount(0);
  await expect(page.getByRole('button', { name: 'Remove to pool' })).toHaveCount(0);
  await expect(page.getByRole('button', { name: 'End cover' })).toHaveCount(0);

  // P9: 409 conflict asks user to refresh
  await seedSession(page, ['home.view', 'agent_assignment.view', 'agent_assignment.manage']);
  await page.route('**/api/business/agent-assignments/eligible-agents*', (route) =>
    route.fulfill({ json: [{ userId: 21, name: 'Agent Alpha', heldCount: 2 }] }),
  );
  await page.route('**/api/business/agent-assignments/assign', (route) =>
    route.fulfill({
      status: 409,
      json: { code: 'CONCURRENT_CHANGE', detail: 'Assigned by someone else just now; refresh' },
    }),
  );
  await page.goto('/app/business/agent-allocation');
  await page.locator('tbody input[type="checkbox"]').first().check();
  await page.getByRole('button', { name: 'Assign to agent' }).click();
  await page.getByRole('combobox', { name: 'Agent' }).click();
  await page.getByRole('option', { name: /Agent Alpha/ }).click();
  await page.getByRole('button', { name: /Confirm/ }).click();
  await expect(page.getByText(/Please refresh the list/)).toBeVisible();

  // P10: user without agent_assignment.view sees unauthorized and no menu entry
  await seedSession(page, ['home.view']);
  await page.goto('/app/business/agent-allocation');
  await expect(page).toHaveURL(/\/unauthorized/);
  await expect(page.locator('nav').getByText('Agent allocation')).toHaveCount(0);
});
