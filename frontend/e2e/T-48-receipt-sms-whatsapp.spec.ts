import { expect, test, type Page } from '@playwright/test';

const SESSION_STORAGE_KEY = 'sn.session';

function makeReceipt(overrides: Partial<Record<string, unknown>> = {}) {
  return {
    id: 7,
    receiptNumber: 'B001/25-26/00001',
    loanId: 42,
    loanNumber: 'B001/25-26/00101',
    borrowerName: 'Synthetic Customer',
    branchName: 'Bengaluru Main',
    receiptDate: '2026-02-20',
    recordedAt: '2026-02-20T10:30:00',
    amount: 1000,
    mode: 'CASH',
    modeLabel: 'Cash',
    reference: null,
    emiOnly: false,
    status: 'POSTED',
    collectedBy: 9,
    collectedByName: 'Agent One',
    recordedBy: 9,
    recordedByName: 'Agent One',
    penaltyApplied: 0,
    feeApplied: 0,
    interestApplied: 150,
    principalApplied: 850,
    allocations: [],
    outstandingAfter: 10500,
    instalmentDueAfter: 0,
    chargesDueAfter: 0,
    journalEntryId: 99,
    replayed: false,
    ...overrides,
  };
}

async function seedSession(page: Page, actions: string[]) {
  await page.route('**/api/me/menu', (route) =>
    route.fulfill({
      status: 200,
      contentType: 'application/json',
      body: JSON.stringify({
        workspace: 'BUSINESS',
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
        phoneBar: [],
        landingPath: '/app/home',
      }),
    }),
  );

  const auth = {
    status: 'authenticated',
    accessToken: 'synthetic-token',
    user: {
      id: 9,
      username: 't48.user',
      displayName: 'T48 User',
      workspaces: ['BUSINESS'],
      branchIds: [1],
    },
    workspace: 'BUSINESS',
    actions,
  };

  await page.addInitScript(
    ({ key, session }) => {
      window.localStorage.setItem(key, JSON.stringify(session));
    },
    { key: SESSION_STORAGE_KEY, session: auth },
  );
}

test('E1 & E2 & E4: ADMIN sends WhatsApp receipt, sees delivery history, hits cooldown, and print hides controls', async ({ page }) => {
  await seedSession(page, ['collection.view', 'collection.receipt.send']);

  const postedPayloads: unknown[] = [];
  const messages: Record<string, unknown>[] = [];

  await page.route('**/api/receipts/7', (route) =>
    route.fulfill({
      status: 200,
      contentType: 'application/json',
      body: JSON.stringify(makeReceipt()),
    }),
  );

  await page.route('**/api/receipts/7/messages', async (route) => {
    if (route.request().method() === 'GET') {
      await route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify(messages),
      });
      return;
    }
    const body = route.request().postDataJSON() as { channel: string; language: string };
    postedPayloads.push(body);
    if (messages.length === 0) {
      const created = {
        id: 101,
        channel: body.channel,
        maskedRecipient: '******3210',
        templateCode: 'receipt-posted',
        language: body.language,
        status: 'PENDING',
        attempts: 0,
        lastError: null,
        sendAfter: '2026-02-20T10:31:00',
        sentAt: null,
        createdAt: '2026-02-20T10:31:00',
      };
      messages.push(created);
      await route.fulfill({
        status: 202,
        contentType: 'application/json',
        body: JSON.stringify(created),
      });
      return;
    }
    await route.fulfill({
      status: 409,
      contentType: 'application/json',
      body: JSON.stringify({
        code: 'MESSAGE_COOLDOWN_ACTIVE',
        detail: 'Queued recently',
      }),
    });
  });

  await page.goto('/app/receipts/7');
  await expect(page.getByTestId('receipt-number')).toHaveText('B001/25-26/00001');

  // E4: Send button toolbar and delivery history panel are hidden on print
  await expect(page.getByTestId('receipt-messages-panel')).toHaveClass(/no-print/);
  const toolbarHasNoPrint = await page
    .getByTestId('send-receipt-button')
    .evaluate((el) => Boolean(el.closest('.no-print')));
  expect(toolbarHasNoPrint).toBe(true);

  // E1: Open dialog and send WhatsApp receipt in English
  await page.getByTestId('send-receipt-button').click();
  await expect(page.getByTestId('send-receipt-preview')).toContainText('B001/25-26/00001');
  // Exercise the controls: SMS then back to WhatsApp, Kannada then back to English.
  await page.getByRole('radio', { name: 'SMS' }).check();
  await page.getByRole('radio', { name: 'WhatsApp' }).check();
  await page.getByRole('combobox').click();
  await page.getByRole('option', { name: 'ಕನ್ನಡ (Kannada)' }).click();
  await expect(page.getByTestId('send-receipt-preview')).toContainText('ರಶೀದಿ');
  await page.getByRole('combobox').click();
  await page.getByRole('option', { name: 'English' }).click();
  await expect(page.getByTestId('send-receipt-preview')).toContainText('Receipt');
  await page.getByTestId('send-receipt-submit').click();

  await expect(page.getByText('WHATSAPP receipt queued for delivery.')).toBeVisible();
  await expect(page.getByTestId('receipt-message-row-101')).toContainText('WHATSAPP');
  await expect(page.getByTestId('receipt-message-row-101')).toContainText('******3210');
  await expect(page.getByTestId('receipt-message-row-101')).toContainText('PENDING');
  expect(postedPayloads[0]).toEqual({ channel: 'WHATSAPP', language: 'en' });

  // E2: Immediate resend hits 409 cooldown and shows error inside dialog
  await page.getByTestId('send-receipt-button').click();
  await page.getByTestId('send-receipt-submit').click();
  await expect(page.getByTestId('send-receipt-error')).toContainText('60 seconds');
});

test('E3: user with collection.view only sees delivery history without Send button', async ({ page }) => {
  await seedSession(page, ['collection.view']);

  await page.route('**/api/receipts/7', (route) =>
    route.fulfill({
      status: 200,
      contentType: 'application/json',
      body: JSON.stringify(makeReceipt()),
    }),
  );

  await page.route('**/api/receipts/7/messages', (route) =>
    route.fulfill({
      status: 200,
      contentType: 'application/json',
      body: JSON.stringify([]),
    }),
  );

  await page.goto('/app/receipts/7');
  await expect(page.getByTestId('receipt-number')).toHaveText('B001/25-26/00001');
  await expect(page.getByTestId('receipt-messages-panel')).toBeVisible();
  await expect(page.getByTestId('send-receipt-button')).toHaveCount(0);
});
