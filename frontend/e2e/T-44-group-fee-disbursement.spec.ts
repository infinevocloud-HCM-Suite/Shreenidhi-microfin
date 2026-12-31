import { expect, test, type Page } from '@playwright/test';

const SESSION_STORAGE_KEY = 'sn.session';

const GROUP_STAGES = [
  { code: 'APPLY', name: 'Application', sortOrder: 10, sendBackBarrier: false, permissionCode: 'pipeline.apply.act' },
  { code: 'DOCUMENTS', name: 'Document verification', sortOrder: 20, sendBackBarrier: false, permissionCode: 'pipeline.documents.act' },
  { code: 'TELE_VERIFICATION', name: 'Tele-verification', sortOrder: 30, sendBackBarrier: false, permissionCode: 'pipeline.tele_verification.act' },
  { code: 'FEE', name: 'Processing fee', sortOrder: 40, sendBackBarrier: true, permissionCode: 'pipeline.fee.act' },
  { code: 'DISBURSEMENT', name: 'Disbursement', sortOrder: 60, sendBackBarrier: true, permissionCode: 'pipeline.disbursement.act' },
];

async function seedSession(page: Page, actions: string[]) {
  const session = {
    status: 'authenticated',
    accessToken: 'test-token',
    user: { id: 1, username: 'group-tester', displayName: 'Group Tester', workspaces: ['GROUP'], branchIds: [1] },
    workspace: 'GROUP',
    actions,
    mustResetPassword: false,
  };
  await page.addInitScript(
    ({ key, payload }) => {
      localStorage.setItem(key, JSON.stringify(payload));
    },
    { key: SESSION_STORAGE_KEY, payload: session }
  );
}

interface MockState {
  currentStage: 'FEE' | 'DISBURSEMENT';
  stageStatus: 'PENDING' | 'DONE';
  status: 'IN_PROGRESS' | 'APPROVED' | 'DISBURSED';
  feeStatus: 'DUE' | 'PAID' | 'WAIVED';
  disbursed: boolean;
  feePosts: Array<Record<string, unknown>>;
  disbPosts: Array<Record<string, unknown>>;
}

async function setupRoutes(page: Page, state: MockState) {
  await page.route('**/api/**', async (route) => {
    const req = route.request();
    const url = new URL(req.url());
    const path = url.pathname;
    if (!path.startsWith('/api/')) return route.continue();

    if (path.endsWith('/auth/me')) {
      return route.fulfill({
        json: {
          id: 1,
          username: 'group-tester',
          displayName: 'Group Tester',
          branches: [{ id: 1, code: 'G01', name: 'Group Branch' }],
        },
      });
    }
    if (path.endsWith('/me/menu')) {
      return route.fulfill({
        json: {
          workspace: 'GROUP',
          items: [
            { key: 'home', kind: 'ITEM', labelKey: 'menu.home', label: 'Home', path: '/app/home', icon: 'home', children: [] },
            { key: 'loan-pipeline', kind: 'ITEM', labelKey: 'menu.loan-pipeline', label: 'Loan Pipeline', path: '/app/pipeline', icon: 'document', children: [] },
          ],
          phoneBar: [],
          landingPath: '/app/home',
        },
      });
    }
    if (path.endsWith('/me/branches')) {
      return route.fulfill({
        json: {
          scope: 'ALL',
          branches: [{ id: 1, code: 'G01', name: 'Group Branch', regionId: 1, branchType: 'GROUP' }],
        },
      });
    }
    if (path.endsWith('/pipeline/stages')) {
      return route.fulfill({ json: GROUP_STAGES });
    }
    if (path.endsWith('/lookups/PAYMENT_MODE')) {
      return route.fulfill({
        json: [
          { code: 'CASH', label: 'Cash', active: true },
          { code: 'BANK_TRANSFER', label: 'Bank Transfer', active: true },
        ],
      });
    }
    if (path.endsWith('/pipeline/applications/101/history')) {
      return route.fulfill({ json: [] });
    }
    if (path.endsWith('/group/applications') && req.method() === 'GET') {
      return route.fulfill({
        json: {
          content: [
            {
              id: 101,
              applicationNumber: 'G01/26-27/00001',
              memberId: 10,
              memberNumber: 'G01/26-27/M00010',
              memberName: 'Lakshmi Devi',
              memberPhone: '9876543211',
              centreId: 5,
              centreName: 'Wednesday Centre',
              branchId: 1,
              branchName: 'Group Branch',
              productId: 2,
              productName: 'Group loan (standard)',
              requestedAmount: 25000,
              sanctionedAmount: 25000,
              tenureMonths: 6,
              repaymentFrequency: 'WEEKLY',
              currentStage: state.currentStage,
              stageStatus: state.stageStatus,
              status: state.status,
              appliedOn: '2026-12-23',
            },
          ],
          totalElements: 1,
        },
      });
    }
    if (path.endsWith('/group/applications/101') && req.method() === 'GET') {
      return route.fulfill({
        json: {
          id: 101,
          applicationNumber: 'G01/26-27/00001',
          member: {
            id: 10,
            memberNumber: 'G01/26-27/M00010',
            name: 'Lakshmi Devi',
            phone: '9876543211',
            aadhaarNumber: 'XXXX-XXXX-8901',
            panNumber: null,
            status: 'ACTIVE',
            branchName: 'Group Branch',
          },
          centreId: 5,
          centreNumber: 'G01/26-27/00001',
          centreName: 'Wednesday Centre',
          branchId: 1,
          branchName: 'Group Branch',
          productId: 2,
          productCode: 'GL-STD',
          productName: 'Group loan (standard)',
          requestedAmount: 25000,
          sanctionedAmount: 25000,
          interestRate: 1.5,
          rateBasis: 'MONTHLY',
          interestMethod: 'FLAT',
          repaymentFrequency: 'WEEKLY',
          rateOverriddenBy: null,
          tenureMonths: 6,
          loanPurpose: 'Dairy',
          currentStage: state.currentStage,
          stageStatus: state.stageStatus,
          status: state.status,
          rejectionReason: null,
          appliedOn: '2026-12-23',
          version: 1,
          createdAt: '2026-12-23T06:00:00',
          createdBy: 1,
          documents: [],
          teleVerification: {
            phoneCalled: '9876543211',
            failedAttempts: 0,
            maxTeleAttempts: 3,
            remainingAttempts: 3,
            verified: true,
            attempts: [],
          },
        },
      });
    }
    if (path.endsWith('/group/applications/101/fee') && req.method() === 'GET') {
      return route.fulfill({
        json: {
          applicationId: 101,
          version: 1,
          sanctionedAmount: 25000,
          defaultFeePercent: 1,
          feePercent: 1,
          feePercentOverriddenBy: null,
          feeAmount: 250,
          gstPercent: 18,
          gstAmount: 45,
          otherFeeAmount: 0,
          totalDue: 295,
          backdateLimitDays: 3,
          status: state.feeStatus,
          amountPaid: state.feeStatus === 'PAID' ? 295 : 0,
          paidOn: state.feeStatus === 'PAID' ? '2026-12-23' : null,
          paymentMode: state.feeStatus === 'PAID' ? 'CASH' : null,
          paymentReference: null,
          collectedBy: state.feeStatus === 'DUE' ? null : 1,
          remarks: state.feeStatus === 'WAIVED' ? 'Approved hardship waiver' : null,
          chargeId: null,
          receiptId: null,
        },
      });
    }
    if (path.endsWith('/group/applications/101/fee') && req.method() === 'POST') {
      const body = JSON.parse(req.postData() ?? '{}') as Record<string, unknown>;
      state.feePosts.push(body);
      state.feeStatus = body.action === 'WAIVE' ? 'WAIVED' : 'PAID';
      state.currentStage = 'DISBURSEMENT';
      state.stageStatus = 'PENDING';
      state.status = 'APPROVED';
      return route.fulfill({
        json: {
          applicationId: 101,
          version: 2,
          sanctionedAmount: 25000,
          defaultFeePercent: 1,
          feePercent: 1,
          feePercentOverriddenBy: null,
          feeAmount: 250,
          gstPercent: 18,
          gstAmount: 45,
          otherFeeAmount: 0,
          totalDue: 295,
          backdateLimitDays: 3,
          status: state.feeStatus,
          amountPaid: state.feeStatus === 'PAID' ? 295 : 0,
          paidOn: '2026-12-23',
          paymentMode: state.feeStatus === 'PAID' ? 'CASH' : null,
          paymentReference: null,
          collectedBy: 1,
          remarks: body.remarks ?? null,
          chargeId: null,
          receiptId: null,
        },
      });
    }
    if (path.endsWith('/group/applications/101/disbursement') && req.method() === 'GET') {
      return route.fulfill({
        json: {
          applicationId: 101,
          version: 2,
          sanctionedAmount: 25000,
          backdateLimitDays: 3,
          centreId: 5,
          centreName: 'Wednesday Centre',
          centreMeetingDay: 'WED',
          centreAgentUserId: 77,
          centreAgentName: 'Sita Agent',
          repaymentFrequency: 'WEEKLY',
          defaultFirstDueDate: '2026-12-30',
          disbursed: state.disbursed,
          loanId: state.disbursed ? 901 : null,
          loanNumber: state.disbursed ? 'G01/26-27/L0001' : null,
          disbursedAmount: state.disbursed ? 25000 : null,
          disbursedOn: state.disbursed ? '2026-12-23' : null,
          firstDueDate: state.disbursed ? '2026-12-30' : null,
          mode: state.disbursed ? 'CASH' : null,
          reference: null,
          remarks: state.disbursed ? 'Disbursed cleanly' : null,
          disbursedBy: state.disbursed ? 1 : null,
        },
      });
    }
    if (path.endsWith('/group/applications/101/disbursement') && req.method() === 'POST') {
      const body = JSON.parse(req.postData() ?? '{}') as Record<string, unknown>;
      state.disbPosts.push(body);
      state.disbursed = true;
      state.stageStatus = 'DONE';
      state.status = 'DISBURSED';
      return route.fulfill({
        json: {
          applicationId: 101,
          loanId: 901,
          loanNumber: 'G01/26-27/L0001',
          disbursedAmount: 25000,
          disbursedOn: '2026-12-23',
          firstDueDate: '2026-12-30',
          mode: 'CASH',
          centreAgentUserId: 77,
          currentStage: 'DISBURSEMENT',
          stageStatus: 'DONE',
          status: 'DISBURSED',
        },
      });
    }

    return route.fulfill({ status: 404, json: { code: 'NOT_FOUND', message: `Unhandled ${path}` } });
  });
}

test('P1: group staff validates amount mismatch then pays exact processing fee to advance to DISBURSEMENT', async ({ page }) => {
  const state: MockState = {
    currentStage: 'FEE',
    stageStatus: 'PENDING',
    status: 'IN_PROGRESS',
    feeStatus: 'DUE',
    disbursed: false,
    feePosts: [],
    disbPosts: [],
  };
  await seedSession(page, [
    'account.view',
    'account.menu.view',
    'pipeline.stage.view',
    'pipeline.application.view',
    'pipeline.history.view',
    'pipeline.fee.act',
  ]);
  await setupRoutes(page, state);

  await page.goto('/app/pipeline');
  await page.getByText('G01/26-27/00001').click();

  await expect(page.getByText('Processing Fee', { exact: true })).toBeVisible();
  // Without pipeline.fee.waive or loan.override_terms, Waive radio & Other Fee input are hidden
  await expect(page.getByLabel('Waive Fee')).toHaveCount(0);
  await expect(page.getByLabel('Other Fee (₹)')).toHaveCount(0);

  const amountField = page.getByLabel('Amount Paid (₹)');
  await amountField.fill('100');
  await expect(page.getByText('Amount paid must exactly match total due.')).toBeVisible();
  await expect(page.getByRole('button', { name: 'Record Fee Payment' })).toBeDisabled();

  await amountField.fill('295');
  await expect(page.getByRole('button', { name: 'Record Fee Payment' })).toBeEnabled();
  await page.getByRole('button', { name: 'Record Fee Payment' }).click();

  await expect.poll(() => state.feePosts.length).toBe(1);
  expect(state.feePosts[0].action).toBe('PAY');
  expect(state.feePosts[0].amountPaid).toBe(295);
  await expect(page.getByText('Centre Meeting Day:')).toBeVisible();
});

test('P2: approver sees override inputs, waives fee with remarks, and moves stage to DISBURSEMENT', async ({ page }) => {
  const state: MockState = {
    currentStage: 'FEE',
    stageStatus: 'PENDING',
    status: 'IN_PROGRESS',
    feeStatus: 'DUE',
    disbursed: false,
    feePosts: [],
    disbPosts: [],
  };
  await seedSession(page, [
    'account.view',
    'account.menu.view',
    'pipeline.stage.view',
    'pipeline.application.view',
    'pipeline.fee.act',
    'pipeline.fee.waive',
    'loan.override_terms',
  ]);
  await setupRoutes(page, state);

  await page.goto('/app/pipeline');
  await page.getByText('G01/26-27/00001').click();

  await expect(page.getByLabel('Other Fee (₹)')).toBeVisible();
  await page.getByLabel('Other Fee (₹)').fill('100');
  await expect(page.getByText(/Total Due:\s*₹395/)).toBeVisible();
  await page.getByLabel('Waive Fee').check();
  await page.getByLabel('Remarks').fill('Approved hardship waiver');
  await page.getByRole('button', { name: 'Waive Fee' }).click();

  await expect.poll(() => state.feePosts.length).toBe(1);
  expect(state.feePosts[0].action).toBe('WAIVE');
  expect(state.feePosts[0].remarks).toBe('Approved hardship waiver');
  await expect(page.getByText('Centre Meeting Day:')).toBeVisible();
});

test('P3: disbursement officer reviews centre meeting day and first due date, disburses, and sees loan link', async ({ page }) => {
  const state: MockState = {
    currentStage: 'DISBURSEMENT',
    stageStatus: 'PENDING',
    status: 'IN_PROGRESS',
    feeStatus: 'PAID',
    disbursed: false,
    feePosts: [],
    disbPosts: [],
  };
  await seedSession(page, [
    'account.view',
    'account.menu.view',
    'pipeline.stage.view',
    'pipeline.application.view',
    'pipeline.disbursement.act',
  ]);
  await setupRoutes(page, state);

  await page.goto('/app/pipeline');
  await page.getByText('G01/26-27/00001').click();

  await expect(page.getByText('WED (Wednesday Centre)')).toBeVisible();
  await expect(page.getByText('Sita Agent')).toBeVisible();
  await expect(page.getByLabel('First Due Date')).toHaveValue('2026-12-30');

  await page.getByRole('button', { name: 'Disburse Loan' }).click();

  await expect.poll(() => state.disbPosts.length).toBe(1);
  expect(state.disbPosts[0].firstDueDate).toBe('2026-12-30');
  const loanLink = page.getByRole('link', { name: 'G01/26-27/L0001' });
  await expect(loanLink).toBeVisible();
  await expect(loanLink).toHaveAttribute('href', '/app/loans/901');
});

test('P4: view-only user sees FEE and DISBURSEMENT summaries with all action buttons hidden', async ({ page }) => {
  const state: MockState = {
    currentStage: 'DISBURSEMENT',
    stageStatus: 'PENDING',
    status: 'IN_PROGRESS',
    feeStatus: 'PAID',
    disbursed: false,
    feePosts: [],
    disbPosts: [],
  };
  await seedSession(page, [
    'account.view',
    'account.menu.view',
    'pipeline.stage.view',
    'pipeline.application.view',
  ]);
  await setupRoutes(page, state);

  await page.goto('/app/pipeline');
  await page.getByText('G01/26-27/00001').click();

  await expect(page.getByText('Processing Fee', { exact: true })).toBeVisible();
  await expect(page.getByText('WED (Wednesday Centre)')).toBeVisible();
  await expect(page.getByRole('button', { name: 'Record Fee Payment' })).toHaveCount(0);
  await expect(page.getByRole('button', { name: 'Waive Fee' })).toHaveCount(0);
  await expect(page.getByRole('button', { name: 'Disburse Loan' })).toHaveCount(0);
});

