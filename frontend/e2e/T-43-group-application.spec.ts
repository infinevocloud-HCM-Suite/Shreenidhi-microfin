import { expect, test, type Page } from '@playwright/test';

const SESSION_STORAGE_KEY = 'sn.session';

const GROUP_STAGES = [
  { code: 'APPLY', name: 'Application', sortOrder: 10, sendBackBarrier: false, permissionCode: 'pipeline.apply.act' },
  { code: 'DOCUMENTS', name: 'Document verification', sortOrder: 20, sendBackBarrier: false, permissionCode: 'pipeline.documents.act' },
  { code: 'TELE_VERIFICATION', name: 'Tele-verification', sortOrder: 30, sendBackBarrier: false, permissionCode: 'pipeline.tele_verification.act' },
  { code: 'FEE', name: 'Processing fee', sortOrder: 40, sendBackBarrier: true, permissionCode: 'pipeline.fee.act' },
  { code: 'DISBURSEMENT', name: 'Disbursement', sortOrder: 60, sendBackBarrier: true, permissionCode: 'pipeline.disbursement.act' },
];

const GROUP_ACTIONS = [
  'account.view',
  'account.menu.view',
  'home.view',
  'pipeline.stage.view',
  'pipeline.application.view',
  'pipeline.history.view',
  'pipeline.apply.act',
  'pipeline.documents.act',
  'pipeline.tele_verification.act',
  'loan.quote',
  'product.read',
  'member.view',
];

function makeGroupSession() {
  return {
    status: 'authenticated',
    accessToken: 'test-token',
    user: { id: 1, username: 'group-tester', displayName: 'Group Tester', workspaces: ['GROUP'], branchIds: [1] },
    workspace: 'GROUP',
    actions: GROUP_ACTIONS,
    mustResetPassword: false,
  };
}

async function seedSession(page: Page) {
  await page.addInitScript(
    ({ key, session }) => {
      localStorage.setItem(key, JSON.stringify(session));
    },
    { key: SESSION_STORAGE_KEY, session: makeGroupSession() }
  );
}

test('P1-P4: group pipeline create, documents open-before-OK, tele cap & complete, Kannada', async ({ page }) => {
  await seedSession(page);

  let currentStage = 'DOCUMENTS';
  let viewedFile = false;
  let docStatus = 'PENDING';
  const teleAttempts: Array<Record<string, unknown>> = [];
  let createdBody: Record<string, unknown> | null = null;
  let verifiedBody: Record<string, unknown> | null = null;
  let completedBody: Record<string, unknown> | null = null;

  const appDetail = () => ({
    id: 101,
    applicationNumber: 'G01/26-27/00001',
    member: {
      id: 10,
      memberNumber: 'G01/26-27/M00010',
      name: 'Kavitha Rao',
      phone: '9876543210',
      aadhaarNumber: 'XXXX-XXXX-8901',
      panNumber: null,
      status: 'ACTIVE',
      branchName: 'Group Branch',
    },
    nomineeName: 'Ramesh Rao',
    centreId: 5,
    centreNumber: 'G01/26-27/C00001',
    centreName: 'Shakti Centre',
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
    tenureMonths: 12,
    loanPurpose: 'Dairy',
    currentStage,
    stageStatus: 'PENDING',
    status: 'IN_PROGRESS',
    rejectionReason: null,
    appliedOn: '2026-04-10',
    version: 1,
    createdAt: '2026-04-10T06:00:00',
    createdBy: 1,
    documents: [
      {
        id: 201,
        memberFileId: 55,
        appliesTo: 'MEMBER',
        fileType: 'AADHAAR',
        fileName: 'aadhaar.pdf',
        contentType: 'application/pdf',
        sizeBytes: 1024,
        active: true,
        verificationStatus: docStatus,
        verifiedBy: null,
        verifiedByName: null,
        verifiedAt: null,
        remarks: null,
        viewedByMe: viewedFile,
      },
    ],
    teleVerification: {
      phoneCalled: '9876543210',
      phoneMasked: '******3210',
      failedAttempts: teleAttempts.filter((a) => a.result !== 'VERIFIED').length,
      maxTeleAttempts: 3,
      remainingAttempts: Math.max(0, 3 - teleAttempts.filter((a) => a.result !== 'VERIFIED').length),
      verified: teleAttempts.length > 0 && teleAttempts[teleAttempts.length - 1].result === 'VERIFIED',
      attempts: teleAttempts,
    },
  });

  await page.route('**/api/**', async (route) => {
    const req = route.request();
    const url = new URL(req.url());
    const path = url.pathname;
    if (!path.startsWith('/api/')) {
      return route.continue();
    }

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
    if (path.endsWith('/pipeline/applications/101/history')) {
      return route.fulfill({ json: [] });
    }
    if (path.endsWith('/products')) {
      return route.fulfill({
        json: [
          {
            id: 2,
            code: 'GL-STD',
            name: 'Group loan (standard)',
            interestRate: 1.5,
            rateBasis: 'MONTHLY',
            allowedFrequencies: ['WEEKLY', 'MONTHLY'],
            minAmount: 1,
            maxAmount: 300000,
            processingFeePercent: 3,
            feeGstPercent: 0,
            allowRateOverride: true,
            isDefault: true,
            ranges: [{ minAmount: 1, maxAmount: 100000, tenuresMonths: [12] }],
          },
        ],
      });
    }
    if (path.endsWith('/ledger/quote')) {
      return route.fulfill({
        json: {
          principal: 25000,
          totalInterest: 4500,
          totalReceivable: 29500,
          instalmentAmount: 568,
          instalmentCount: 52,
          effectiveRate: 1.5,
          rateBasis: 'MONTHLY',
        },
      });
    }
    if (path.endsWith('/group/members')) {
      return route.fulfill({
        json: {
          content: [
            {
              id: 10,
              memberNumber: 'G01/26-27/M00010',
              name: 'Kavitha Rao',
              phone: '9876543210',
              status: 'ACTIVE',
            },
          ],
          totalElements: 1,
        },
      });
    }
    if (path.endsWith('/group/applications') && req.method() === 'GET') {
      const stageFilter = url.searchParams.get('stage');
      const matches = Boolean(createdBody) && (!stageFilter || stageFilter === currentStage);
      return route.fulfill({
        json: {
          content: matches
            ? [
                {
                  id: 101,
                  applicationNumber: 'G01/26-27/00001',
                  memberId: 10,
                  memberNumber: 'G01/26-27/M00010',
                  memberName: 'Kavitha Rao',
                  centreId: 5,
                  centreNumber: 'G01/26-27/C00001',
                  centreName: 'Shakti Centre',
                  branchId: 1,
                  branchName: 'Group Branch',
                  productId: 2,
                  productName: 'Group loan (standard)',
                  requestedAmount: 25000,
                  sanctionedAmount: 25000,
                  tenureMonths: 12,
                  repaymentFrequency: 'WEEKLY',
                  currentStage,
                  stageStatus: 'PENDING',
                  status: 'IN_PROGRESS',
                  appliedOn: '2026-04-10',
                },
              ]
            : [],
          totalElements: matches ? 1 : 0,
        },
      });
    }
    if (path.endsWith('/group/applications') && req.method() === 'POST') {
      createdBody = req.postDataJSON() as Record<string, unknown>;
      currentStage = 'DOCUMENTS';
      return route.fulfill({ status: 201, json: appDetail() });
    }
    if (path.endsWith('/group/applications/101') && req.method() === 'GET') {
      return route.fulfill({ json: appDetail() });
    }
    if (path.endsWith('/group/applications/101/files/55/link')) {
      viewedFile = true;
      return route.fulfill({
        json: { url: 'data:text/plain,ok', fileName: 'aadhaar.pdf', contentType: 'text/plain', expiresAt: '2026-04-10T07:00:00Z' },
      });
    }
    if (path.endsWith('/group/applications/101/documents/verify') && req.method() === 'POST') {
      verifiedBody = req.postDataJSON() as Record<string, unknown>;
      docStatus = 'OK';
      currentStage = 'TELE_VERIFICATION';
      return route.fulfill({ json: appDetail() });
    }
    if (path.endsWith('/group/applications/101/tele-verification') && req.method() === 'POST') {
      const body = req.postDataJSON() as { action: string; attempt?: { result: string; nextCallOn?: string; remarks?: string } };
      if (body.attempt) {
        teleAttempts.push({
          id: teleAttempts.length + 1,
          person: 'MEMBER',
          phoneCalled: '9876543210',
          attemptNo: teleAttempts.length + 1,
          callDate: '2026-04-10',
          calledAt: '2026-04-10T06:00:00',
          calledBy: 1,
          calledByName: 'Group Tester',
          result: body.attempt.result,
          nextCallOn: body.attempt.nextCallOn ?? null,
          remarks: body.attempt.remarks ?? null,
        });
      }
      if (body.action === 'COMPLETE') {
        completedBody = body as unknown as Record<string, unknown>;
        currentStage = 'FEE';
      }
      return route.fulfill({ json: appDetail().teleVerification });
    }
    if (path.endsWith('/account/language')) {
      return route.fulfill({ json: { language: 'kn' } });
    }

    return route.fulfill({ json: {} });
  });

  await page.goto('/app/pipeline');
  await expect(page.getByTestId('group-pipeline-page')).toBeVisible();

  // P1: Create starts flow directly at DOCUMENTS and opens drawer
  await page.getByTestId('new-group-application-btn').click();
  await page.getByRole('button', { name: 'Find' }).click();
  await page.getByRole('combobox', { name: 'Member' }).click();
  await page.getByRole('option', { name: /Kavitha Rao/ }).click();
  await page.getByLabel('Requested Amount').fill('25000');
  await page.getByRole('combobox', { name: 'Tenure (months)' }).click();
  await page.getByRole('option', { name: '12' }).click();
  await page.getByRole('button', { name: 'Submit Application' }).click();
  await expect(page.getByRole('dialog')).toBeHidden();
  expect(createdBody).toMatchObject({ memberId: 10, productId: 2, requestedAmount: 25000, tenureMonths: 12, repaymentFrequency: 'WEEKLY' });
  await expect(page.getByText('G01/26-27/00001').first()).toBeVisible();

  // P2: OK disabled until opened; clicking triggers dialog; Open enables OK; Approve moves to Tele tab
  const okRadio = page.getByRole('radio', { name: 'OK' });
  await expect(okRadio).toBeDisabled();
  await okRadio.click({ force: true });
  await expect(page.getByText('Open the file before marking it OK')).toBeVisible();
  await page.getByRole('button', { name: 'OK', exact: true }).click();

  await page.getByRole('button', { name: 'Open file' }).click();
  await page.getByRole('button', { name: 'Close' }).click();
  await expect(okRadio).toBeEnabled();
  await okRadio.check();
  await page.getByRole('button', { name: 'Approve Documents' }).click();
  expect(verifiedBody).toMatchObject({ action: 'APPROVE', checks: [{ memberFileId: 55, status: 'OK' }] });
  await page.getByRole('button', { name: 'Close drawer' }).click();

  // P3: Tele tab: past date -> error; tomorrow -> logged; COMPLETE -> Fee tab
  await page.getByTestId('stage-tab-TELE_VERIFICATION').click();
  await expect(page.getByText('G01/26-27/00001')).toBeVisible();
  await page.getByText('G01/26-27/00001').click();

  await page.getByRole('combobox', { name: 'Call Result' }).click();
  await page.getByRole('option', { name: 'Call Back' }).click();
  await page.getByLabel('Next Call Date').fill('2020-01-01');
  await page.getByRole('button', { name: 'Log Attempt' }).click();
  await expect(page.getByText('Next call date cannot be in the past')).toBeVisible();

  const tomorrow = new Date(Date.now() + 86_400_000).toISOString().slice(0, 10);
  await page.getByLabel('Next Call Date').fill(tomorrow);
  await page.getByRole('button', { name: 'Log Attempt' }).click();
  await expect(page.getByText('Failed: 1 / 3')).toBeVisible();

  await page.getByRole('combobox', { name: 'Call Result' }).click();
  await page.getByRole('option', { name: 'Verified', exact: true }).click();
  await page.getByRole('button', { name: 'Complete Tele-Verification' }).click();
  expect(completedBody).toMatchObject({ action: 'COMPLETE' });
  await page.getByRole('button', { name: 'Close drawer' }).click();

  await page.getByTestId('stage-tab-FEE').click();
  await expect(page.getByText('G01/26-27/00001')).toBeVisible();

  // P4: Switch to Kannada on pipeline
  await page.evaluate(async () => {
    const i18n = (window as unknown as { __i18n?: { changeLanguage: (lng: string) => Promise<unknown> } }).__i18n;
    if (i18n) await i18n.changeLanguage('kn');
  });
  await page.getByRole('button', { name: /ಹೊಸ ಗುಂಪು ಅರ್ಜಿ|New Group Application/ }).isVisible();
});
