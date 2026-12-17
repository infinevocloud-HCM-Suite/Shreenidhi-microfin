import { expect, test, type Page } from '@playwright/test';

const SESSION_STORAGE_KEY = 'sn.session';

function makeStatusPanel(overrides: Partial<Record<string, unknown>> = {}) {
  return {
    loanId: 42,
    loanNumber: 'BL-2026-0042',
    borrowerName: 'Asha Traders',
    branchName: 'Bengaluru Main',
    productName: 'Business loan (standard)',
    status: 'OVERDUE',
    statusSince: '2026-03-06T01:00:00',
    dpd: 5,
    overdueAfterDays: 1,
    npaAfterDays: 90,
    outstanding: 1065,
    closedOn: null,
    canWriteOff: true,
    history: [
      {
        fromStatus: 'ACTIVE',
        toStatus: 'OVERDUE',
        changedAt: '2026-03-06T01:00:00',
        changedByName: 'System',
        reason: 'DPD 1 (overdue after 1, NPA after 90)',
      },
    ],
    ...overrides,
  };
}

function makePreview(overrides: Partial<Record<string, unknown>> = {}) {
  return {
    loanId: 42,
    loanNumber: 'BL-2026-0042',
    status: 'OVERDUE',
    dpd: 5,
    principal: 800,
    interest: 160,
    penalty: 75,
    fee: 30,
    total: 1065,
    asOf: '2026-03-10',
    ...overrides,
  };
}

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
    if (actions.includes('loan.status.view')) {
      items.push({
        key: 'loan-status',
        kind: 'ITEM',
        labelKey: 'menu.loan-status',
        label: 'Loan status',
        path: '/app/loans/status',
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
      id: 1,
      username: 'admin',
      displayName: 'Admin User',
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

test.describe('T-11 Loan status and write-off', () => {
  test('P1 & P3: admin searches OVERDUE loan, views panel and completes write-off', async ({ page }) => {
    const consoleErrors: string[] = [];
    page.on('console', (msg) => {
      if (msg.type() === 'error') consoleErrors.push(msg.text());
    });

    await seedSession(page, ['home.view', 'collection.view', 'loan.status.view', 'loan.write_off']);

    let writtenOff = false;
    let capturedPayload: Record<string, unknown> | null = null;

    await page.route('**/api/loans/by-number/*', async (route) => {
      await route.fulfill({ json: { loanId: 42, loanNumber: 'BL-2026-0042', borrowerName: 'Asha Traders' } });
    });

    await page.route('**/api/loans/42/status', async (route) => {
      if (writtenOff) {
        await route.fulfill({
          json: makeStatusPanel({
            status: 'WRITTEN_OFF',
            outstanding: 0,
            closedOn: '2026-03-10',
            canWriteOff: false,
            history: [
              {
                fromStatus: 'OVERDUE',
                toStatus: 'WRITTEN_OFF',
                changedAt: '2026-03-10T10:00:00',
                changedByName: 'Admin User',
                reason: 'Borrower absconded after field visit',
              },
              ...makeStatusPanel().history,
            ],
          }),
        });
      } else {
        await route.fulfill({ json: makeStatusPanel() });
      }
    });

    await page.route('**/api/loans/42/write-off/preview', async (route) => {
      await route.fulfill({ json: makePreview() });
    });

    await page.route('**/api/loans/42/write-off', async (route) => {
      capturedPayload = route.request().postDataJSON() as Record<string, unknown>;
      writtenOff = true;
      await route.fulfill({
        status: 201,
        json: {
          loanId: 42,
          status: 'WRITTEN_OFF',
          closedOn: '2026-03-10',
          chargeId: 501,
          journalEntryId: 901,
          principal: 800,
          interest: 160,
          penalty: 75,
          fee: 30,
          total: 1065,
          writtenOffByName: 'Admin User',
        },
      });
    });

    await page.goto('/app/loans/status');
    await page.getByLabel('Loan Number').fill('BL-2026-0042');
    await page.getByRole('button', { name: 'Find Loan' }).click();

    const panel = page.getByTestId('loan-status-panel');
    await expect(panel).toBeVisible();
    await expect(panel.getByText('Overdue', { exact: true }).first()).toBeVisible();
    await expect(panel.getByText('DPD 5 · overdue after 1 · NPA after 90')).toBeVisible();
    await expect(panel.getByText('DPD 1 (overdue after 1, NPA after 90)')).toBeVisible();

    const writeOffBtn = page.getByRole('button', { name: 'Write off' });
    await expect(writeOffBtn).toBeVisible();
    await writeOffBtn.click();

    const dialog = page.getByRole('dialog');
    await expect(dialog.getByTestId('write-off-total')).toContainText('1,065.00');
    const confirmBtn = dialog.getByRole('button', { name: 'Confirm Write Off' });
    await expect(confirmBtn).toBeDisabled();

    await dialog.getByLabel('Comment').fill('Too short');
    await expect(confirmBtn).toBeDisabled();

    await dialog.getByLabel('Comment').fill('Borrower absconded after field visit');
    await expect(confirmBtn).toBeDisabled();

    await dialog.getByLabel('I have checked the amount').check();
    await expect(confirmBtn).toBeEnabled();
    await confirmBtn.click();

    await expect(dialog).toBeHidden();
    await expect(panel.getByText('Written off', { exact: true }).first()).toBeVisible();
    await expect(panel.getByText('Borrower absconded after field visit')).toBeVisible();
    await expect(page.getByRole('button', { name: 'Write off' })).toHaveCount(0);
    expect(capturedPayload).toEqual({
      comment: 'Borrower absconded after field visit',
      expectedTotal: '1065.00',
    });
    expect(consoleErrors).toEqual([]);
  });

  test('P2: user with loan.status.view only does not see Write off button', async ({ page }) => {
    await seedSession(page, ['home.view', 'loan.status.view']);
    await page.route('**/api/loans/42/status', async (route) => {
      await route.fulfill({ json: makeStatusPanel({ canWriteOff: false }) });
    });

    await page.goto('/app/loans/status?loanId=42');
    await expect(page.getByTestId('loan-status-panel')).toBeVisible();
    await expect(page.getByRole('button', { name: 'Write off' })).toHaveCount(0);
  });

  test('P4: WRITE_OFF_AMOUNT_CHANGED reloads preview and keeps dialog open', async ({ page }) => {
    await seedSession(page, ['home.view', 'loan.status.view', 'loan.write_off']);
    await page.route('**/api/loans/42/status', async (route) => {
      await route.fulfill({ json: makeStatusPanel() });
    });

    let previewCalls = 0;
    await page.route('**/api/loans/42/write-off/preview', async (route) => {
      previewCalls += 1;
      await route.fulfill({
        json: previewCalls === 1 ? makePreview() : makePreview({ penalty: 100, total: 1090 }),
      });
    });

    await page.route('**/api/loans/42/write-off', async (route) => {
      await route.fulfill({
        status: 409,
        json: {
          code: 'WRITE_OFF_AMOUNT_CHANGED',
          detail: 'Write-off amount changed; current total is 1090.00',
        },
      });
    });

    await page.goto('/app/loans/status?loanId=42');
    await page.getByRole('button', { name: 'Write off' }).click();

    const dialog = page.getByRole('dialog');
    await expect(dialog.getByTestId('write-off-total')).toContainText('1,065.00');
    await dialog.getByLabel('Comment').fill('Borrower absconded after field visit');
    await dialog.getByLabel('I have checked the amount').check();
    await dialog.getByRole('button', { name: 'Confirm Write Off' }).click();

    await expect(dialog).toBeVisible();
    await expect(dialog.getByText('The amount changed; check it again')).toBeVisible();
    await expect(dialog.getByTestId('write-off-total')).toContainText('1,090.00');
  });

  test('P5: user without collection.view loads panel via ?loanId without search box', async ({ page }) => {
    await seedSession(page, ['home.view', 'loan.status.view']);
    await page.route('**/api/loans/42/status', async (route) => {
      await route.fulfill({ json: makeStatusPanel({ canWriteOff: false }) });
    });

    await page.goto('/app/loans/status?loanId=42');
    await expect(page.getByTestId('loan-status-panel')).toBeVisible();
    await expect(page.getByLabel('Loan Number')).toHaveCount(0);
  });

  test('P6: phone viewport collapses history columns and opens full-screen dialog', async ({ page }) => {
    await page.setViewportSize({ width: 390, height: 844 });
    await seedSession(page, ['home.view', 'loan.status.view', 'loan.write_off']);
    await page.route('**/api/loans/42/status', async (route) => {
      await route.fulfill({ json: makeStatusPanel() });
    });
    await page.route('**/api/loans/42/write-off/preview', async (route) => {
      await route.fulfill({ json: makePreview() });
    });

    await page.goto('/app/loans/status?loanId=42');
    const table = page.getByTestId('status-history-table');
    await expect(table).toBeVisible();
    await expect(table.getByRole('columnheader', { name: 'From' })).toHaveCount(0);
    await expect(table.getByRole('columnheader', { name: 'By' })).toHaveCount(0);
    await expect(table.getByRole('columnheader', { name: 'When' })).toBeVisible();
    await expect(table.getByRole('columnheader', { name: 'To' })).toBeVisible();
    await expect(table.getByRole('columnheader', { name: 'Reason' })).toBeVisible();

    await page.getByRole('button', { name: 'Write off' }).click();
    const dialog = page.getByRole('dialog');
    await expect(dialog).toBeVisible();
    const box = await dialog.boundingBox();
    expect(box?.width).toBeGreaterThanOrEqual(380);
  });

  test('P7: user without loan.status.view does not see menu item and is redirected', async ({ page }) => {
    await seedSession(page, ['home.view']);
    await page.goto('/app/loans/status');
    await expect(page).toHaveURL(/\/unauthorized/);
    await expect(page.getByRole('link', { name: 'Loan status' })).toHaveCount(0);
  });
});
