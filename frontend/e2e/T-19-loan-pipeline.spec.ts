import { expect, test, type Page } from '@playwright/test';

const SESSION_STORAGE_KEY = 'sn.session';

const STAGES = [
  { code: 'APPLY', name: 'Application', sortOrder: 1, sendBackBarrier: false, permissionCode: 'pipeline.apply.act' },
  { code: 'DOCUMENTS', name: 'Documents', sortOrder: 2, sendBackBarrier: false, permissionCode: 'pipeline.documents.act' },
  { code: 'TELE_VERIFICATION', name: 'Tele-verification', sortOrder: 3, sendBackBarrier: false, permissionCode: 'pipeline.tele_verification.act' },
  { code: 'FEE', name: 'Processing Fee', sortOrder: 4, sendBackBarrier: true, permissionCode: 'pipeline.fee.act' },
  { code: 'SHOP_VERIFICATION', name: 'Shop Verification', sortOrder: 5, sendBackBarrier: false, permissionCode: 'pipeline.shop_verification.act' },
  { code: 'DISBURSEMENT', name: 'Disbursement', sortOrder: 6, sendBackBarrier: true, permissionCode: 'pipeline.disbursement.act' },
];

const FULL_ACTIONS = [
  'account.view',
  'account.menu.view',
  'home.view',
  'pipeline.stage.view',
  'pipeline.application.view',
  'pipeline.history.view',
  'pipeline.apply.act',
  'pipeline.documents.act',
  'pipeline.tele_verification.act',
  'pipeline.fee.act',
  'pipeline.fee.waive',
  'pipeline.shop_verification.act',
  'pipeline.disbursement.act',
  'loan.quote',
  'loan.rate.override',
  'loan.override_terms',
  'product.read',
  'lookup.read',
  'customer.view',
  'customer.lookup',
  'agent_assignment.view',
];

function makeSession(actions: string[]) {
  return {
    status: 'authenticated',
    accessToken: 'test-token',
    user: {
      id: 1,
      username: 'pipeline-tester',
      displayName: 'Pipeline Tester',
      workspaces: ['BUSINESS'],
      branchIds: [1],
    },
    workspace: 'BUSINESS',
    actions,
  };
}

function makeAppDetail(overrides: Record<string, unknown> = {}) {
  return {
    id: 501,
    version: 1,
    applicationNumber: 'APP/26-27/00501',
    customerId: 10,
    customerName: 'Kavita Traders',
    customerPhone: '9876543210',
    customerAadhaar: 'XXXX-XXXX-9012',
    branchId: 1,
    branchName: 'Main Branch',
    productId: 1,
    productCode: 'BL-DEF',
    productName: 'Vyapar Daily',
    requestedAmount: 50000,
    sanctionedAmount: 50000,
    interestRate: 1.5,
    rateBasis: 'MONTHLY',
    interestMethod: 'FLAT',
    repaymentFrequency: 'DAILY',
    rateOverriddenBy: null,
    rateOverriddenByName: null,
    tenureMonths: 6,
    loanPurpose: 'Inventory',
    hasExistingLoan: false,
    existingLoanAmount: null,
    existingLoanProvider: null,
    existingLoanEndDate: null,
    shopAddress: 'MG Road',
    yearsInBusiness: 4,
    monthlyIncome: 40000,
    termsAccepted: true,
    currentStage: 'APPLY',
    stageStatus: 'PENDING',
    status: 'IN_PROGRESS',
    rejectionReason: null,
    appliedOn: '2026-12-29',
    createdBy: 1,
    createdByName: 'Pipeline Tester',
    createdAt: '2026-12-29T10:00:00',
    guarantors: [
      {
        id: 701,
        seqNo: 1,
        customerId: null,
        name: 'Suresh Kumar',
        phone: '9876500001',
        aadhaarNumber: 'XXXX-XXXX-1111',
        panNumber: null,
        relation: 'SPOUSE',
        relationLabel: 'Spouse',
        relationOther: null,
        occupation: null,
        address: 'MG Road',
      },
    ],
    applicantFiles: [],
    files: [],
    ...overrides,
  };
}

async function setupCommonMocks(page: Page, actions: string[], currentAppRef: { value: Record<string, unknown> }) {
  const consoleErrors: string[] = [];
  const serverErrors: number[] = [];

  page.on('console', (msg) => {
    if (msg.type() === 'error') consoleErrors.push(msg.text());
  });
  page.on('response', (res) => {
    if (res.status() >= 500) serverErrors.push(res.status());
  });

  await page.addInitScript(
    ({ key, session }) => {
      window.localStorage.setItem(key, JSON.stringify(session));
    },
    { key: SESSION_STORAGE_KEY, session: makeSession(actions) }
  );

  await page.route('**/api/auth/me', (route) =>
    route.fulfill({ json: makeSession(actions).user })
  );
  await page.route('**/api/auth/refresh', (route) =>
    route.fulfill({ json: makeSession(actions) })
  );
  await page.route('**/api/me/menu', (route) =>
    route.fulfill({
      json: {
        workspace: 'BUSINESS',
        items: actions.includes('pipeline.application.view')
          ? [{ key: 'loan-pipeline', kind: 'ITEM', labelKey: 'menu.loan-pipeline', label: 'Loan Pipeline', path: '/app/pipeline', icon: 'document', children: [] }]
          : [],
        phoneBar: [],
        landingPath: actions.includes('pipeline.application.view') ? '/app/pipeline' : '/app/home',
      },
    })
  );
  await page.route('**/api/me/branches*', (route) =>
    route.fulfill({
      json: {
        scope: 'ALL',
        branches: [{ id: 1, code: 'BR001', name: 'Main Branch', regionId: 1, branchType: 'BOTH' }],
      },
    })
  );
  await page.route('**/api/pipeline/stages', (route) => route.fulfill({ json: STAGES }));
  await page.route('**/api/pipeline/applications/*/history', (route) =>
    route.fulfill({
      json: [
        {
          seq: 1,
          kind: 'START',
          fromStage: null,
          fromStatus: null,
          toStage: 'APPLY',
          toStatus: 'PENDING',
          applicationStatus: 'IN_PROGRESS',
          at: '2026-12-29T10:00:00Z',
          byUserId: 1,
          byUserName: 'Pipeline Tester',
          remarks: null,
        },
      ],
    })
  );
  await page.route('**/api/business/applications?**', (route) => {
    const url = new URL(route.request().url());
    const stageFilter = url.searchParams.get('stage');
    const matchesStage = !stageFilter || stageFilter === 'ALL' || stageFilter === currentAppRef.value.currentStage;
    const content = matchesStage
      ? [
          {
            id: currentAppRef.value.id,
            applicationNumber: currentAppRef.value.applicationNumber,
            customerId: currentAppRef.value.customerId,
            customerName: currentAppRef.value.customerName,
            branchId: currentAppRef.value.branchId,
            branchName: currentAppRef.value.branchName,
            productId: currentAppRef.value.productId,
            productName: currentAppRef.value.productName,
            requestedAmount: currentAppRef.value.requestedAmount,
            tenureMonths: currentAppRef.value.tenureMonths,
            currentStage: currentAppRef.value.currentStage,
            stageStatus: currentAppRef.value.stageStatus,
            status: currentAppRef.value.status,
            appliedOn: currentAppRef.value.appliedOn,
            createdBy: 1,
            createdByName: 'Pipeline Tester',
          },
        ]
      : [];
    route.fulfill({
      json: {
        content,
        totalElements: content.length,
        totalPages: content.length > 0 ? 1 : 0,
        number: 0,
        size: 20,
      },
    });
  });
  await page.route('**/api/business/applications/501', (route) =>
    route.fulfill({ json: currentAppRef.value })
  );
  await page.route('**/api/business/applications/501/files/*/link*', (route) =>
    route.fulfill({
      json: {
        url: 'data:application/pdf;base64,JVBERi0xLjQK',
        expiresAt: '2026-12-29T11:00:00Z',
        contentType: 'application/pdf',
        fileName: 'aadhaar.pdf',
      },
    })
  );

  return { consoleErrors, serverErrors };
}

test('P1: Admin opens Loan Pipeline, verifies tabs, creates application with QuoteBox', async ({ page }) => {
  const currentAppRef = { value: makeAppDetail({ currentStage: 'DOCUMENTS' }) };
  const { consoleErrors, serverErrors } = await setupCommonMocks(page, FULL_ACTIONS, currentAppRef);

  await page.route('**/api/products', (route) =>
    route.fulfill({
      json: [
        {
          id: 1,
          code: 'BL-DEF',
          name: 'Vyapar Daily',
          interestRate: 1.5,
          rateBasis: 'MONTHLY',
          allowedFrequencies: ['DAILY', 'WEEKLY'],
          minAmount: 10000,
          maxAmount: 300000,
          processingFeePercent: 3,
          feeGstPercent: 18,
          allowRateOverride: true,
          isDefault: true,
          ranges: [{ minAmount: 10000, maxAmount: 300000, tenuresMonths: [3, 6, 12] }],
        },
      ],
    })
  );
  await page.route('**/api/lookups/RELATION', (route) =>
    route.fulfill({ json: [{ code: 'SPOUSE', label: 'Spouse', active: true }] })
  );
  await page.route('**/api/business/customers/lookup*', (route) =>
    route.fulfill({
      json: {
        found: true,
        inScope: true,
        customerNumber: 'CUST-010',
        branchName: 'Main Branch',
        customer: { id: 10, customerNumber: 'CUST-010', name: 'Kavita Traders', status: 'ACTIVE', branchId: 1 },
      },
    })
  );
  await page.route('**/api/loans/quote', (route) =>
    route.fulfill({
      json: {
        principal: 50000,
        interestRate: 1.5,
        rateBasis: 'MONTHLY',
        rateSource: 'PRODUCT',
        frequency: 'DAILY',
        instalmentCount: 180,
        instalmentAmount: 303,
        lastInstalmentAmount: 263,
        totalInterest: 4500,
        totalReceivable: 54500,
        startDate: '2026-12-30',
        endDate: '2027-06-27',
      },
    })
  );
  await page.route('**/api/business/customers/10/files*', (route) =>
    route.fulfill({
      json: [
        {
          id: 41,
          fileType: 'AADHAAR',
          fileTypeLabel: 'Aadhaar',
          fileName: 'kyc-aadhaar.pdf',
          contentType: 'application/pdf',
          sizeBytes: 1200,
          uploadedAt: '2026-12-29T09:00:00',
          uploadedByName: 'Tester',
          active: true,
          removedAt: null,
          removeReason: null,
        },
      ],
    })
  );
  await page.route('**/api/business/applications/501/verification', (route) =>
    route.fulfill({
      json: {
        applicationId: 501,
        currentStage: 'DOCUMENTS',
        stageStatus: 'PENDING',
        version: 1,
        maxTeleAttempts: 3,
        checklist: [],
        documentRounds: [],
        teleAttempts: [],
        teleSubjects: [],
      },
    })
  );
  let uploadedGuarantorFile = false;
  await page.route('**/api/business/applications/501/files', async (route) => {
    if (route.request().method() === 'POST') {
      uploadedGuarantorFile = true;
      await route.fulfill({
        status: 201,
        json: {
          id: 81,
          source: 'APPLICATION_FILE',
          guarantorId: 701,
          appliesTo: 'GUARANTOR',
          fileType: 'AADHAAR',
          fileTypeLabel: 'Aadhaar',
          fileName: 'guarantor-aadhaar.pdf',
          contentType: 'application/pdf',
          sizeBytes: 128,
          uploadedAt: '2026-12-29T10:05:00',
          uploadedByName: 'Pipeline Tester',
          active: true,
          removedAt: null,
          removeReason: null,
        },
      });
      return;
    }
    await route.fallback();
  });
  let createStatus = 0;
  await page.route('**/api/business/applications', async (route) => {
    if (route.request().method() === 'POST') {
      createStatus = 201;
      await route.fulfill({ status: 201, json: currentAppRef.value });
      return;
    }
    await route.fallback();
  });

  await page.goto('/app/pipeline');
  await expect(page.getByTestId('pipeline-page')).toBeVisible();
  for (const s of STAGES) {
    await expect(page.getByTestId(`stage-tab-${s.code}`)).toBeVisible();
  }
  const tabTestIds = await page
    .getByTestId('pipeline-stage-tabs')
    .locator('[data-testid^="stage-tab-"]')
    .evaluateAll((els) => els.map((el) => el.getAttribute('data-testid')));
  expect(tabTestIds).toEqual([...STAGES.map((s) => `stage-tab-${s.code}`), 'stage-tab-ALL']);
  await expect(page.getByTestId('pipeline-empty-state')).toBeVisible();

  await page.getByTestId('new-application-btn').click();
  await page.getByTestId('apply-customer-lookup').locator('input').fill('9876543210');
  await page.getByTestId('apply-customer-lookup-btn').click();
  await expect(page.getByText(/Kavita Traders \(CUST-010\)/)).toBeVisible();
  await expect(page.getByTestId('apply-kyc-files')).toBeVisible();
  await expect(page.getByTestId('rate-override-fields')).toBeVisible();

  // Fill requested amount and select tenure 6 months
  await page.getByLabel('Requested Amount (₹)').fill('50000');
  await page.getByLabel('Tenure (months)').click();
  await page.getByRole('option', { name: /6 months/i }).click();
  await expect(page.getByTestId('quote-box')).toBeVisible();

  // Fill guarantor 1 and attach guarantor document
  await page.getByLabel('Full Name').fill('Suresh Kumar');
  await page.getByRole('textbox', { name: 'Phone', exact: true }).fill('9876500001');
  await page.getByLabel('Aadhaar Number').fill('123412341234');
  await page.locator('input[type="file"]').first().setInputFiles({
    name: 'guarantor-aadhaar.pdf',
    mimeType: 'application/pdf',
    buffer: Buffer.from('%PDF-1.4\n%%EOF'),
  });
  await expect(page.getByText('guarantor-aadhaar.pdf')).toBeVisible();

  await page.getByTestId('submit-apply-form').click();
  await expect(page.getByTestId('application-detail-drawer')).toBeVisible();
  expect(createStatus).toBe(201);
  expect(uploadedGuarantorFile).toBe(true);
  await page.keyboard.press('Escape');
  await expect(page.getByTestId('application-detail-drawer')).toBeHidden();
  await page.getByTestId('stage-tab-DOCUMENTS').click();
  await expect(page.getByTestId('pipeline-row-501')).toBeVisible();
  expect(consoleErrors).toEqual([]);
  expect(serverErrors).toEqual([]);
});

test('P2: Verifier approves Documents and completes Tele-verification', async ({ page }) => {
  const currentAppRef = { value: makeAppDetail({ currentStage: 'DOCUMENTS' }) };
  const { consoleErrors, serverErrors } = await setupCommonMocks(page, FULL_ACTIONS, currentAppRef);

  await page.route('**/api/business/applications/501/verification', (route) =>
    route.fulfill({
      json: {
        applicationId: 501,
        currentStage: currentAppRef.value.currentStage,
        stageStatus: 'PENDING',
        version: 1,
        maxTeleAttempts: 3,
        checklist: [
          {
            documentType: 'AADHAAR',
            appliesTo: 'APPLICANT',
            mandatory: true,
            guarantorId: null,
            guarantorSeqNo: null,
            guarantorName: null,
            satisfied: true,
            files: [{ fileSource: 'CUSTOMER_FILE', fileId: 91, fileType: 'AADHAAR', fileName: 'aadhaar.pdf', contentType: 'application/pdf', uploadedAt: '2026-12-29T10:00:00' }],
          },
        ],
        documentRounds: [
          {
            id: 11,
            roundNo: 1,
            result: 'CORRECTION',
            remarks: 'Blur scan',
            verifiedByName: 'Verifier One',
            verifiedAt: '2026-12-29T09:30:00',
            checks: [],
          },
        ],
        teleAttempts: [],
        teleSubjects: [{ person: 'APPLICANT', guarantorId: null, name: 'Kavita Traders', currentPhone: '9876543210', status: 'PENDING', failedCount: 0, attemptsLeft: 3 }],
      },
    })
  );
  const historyEvents: Record<string, unknown>[] = [
    {
      seq: 1,
      kind: 'START',
      fromStage: null,
      fromStatus: null,
      toStage: 'APPLY',
      toStatus: 'PENDING',
      applicationStatus: 'IN_PROGRESS',
      at: '2026-12-29T10:00:00Z',
      byUserId: 1,
      byUserName: 'Pipeline Tester',
      remarks: null,
    },
  ];
  await page.route('**/api/pipeline/applications/501/history', (route) =>
    route.fulfill({ json: historyEvents })
  );
  await page.route('**/api/business/applications/501/documents/verify', async (route) => {
    historyEvents.push({
      seq: 2,
      kind: 'COMPLETE',
      fromStage: 'DOCUMENTS',
      fromStatus: 'PENDING',
      toStage: 'TELE_VERIFICATION',
      toStatus: 'PENDING',
      applicationStatus: 'IN_PROGRESS',
      at: '2026-12-29T10:15:00Z',
      byUserId: 1,
      byUserName: 'Pipeline Tester',
      remarks: 'Documents verified',
    });
    currentAppRef.value = makeAppDetail({ currentStage: 'TELE_VERIFICATION', version: 2 });
    await route.fulfill({ json: currentAppRef.value });
  });
  let loggedAttempt = false;
  await page.route('**/api/business/applications/501/tele-verification', async (route) => {
    const body = route.request().postDataJSON() as { action: string };
    if (body.action === 'LOG_ATTEMPT') {
      loggedAttempt = true;
      currentAppRef.value = makeAppDetail({ currentStage: 'TELE_VERIFICATION', version: 3 });
      await route.fulfill({ json: currentAppRef.value });
      return;
    }
    historyEvents.push({
      seq: 3,
      kind: 'COMPLETE',
      fromStage: 'TELE_VERIFICATION',
      fromStatus: 'PENDING',
      toStage: 'FEE',
      toStatus: 'PENDING',
      applicationStatus: 'IN_PROGRESS',
      at: '2026-12-29T10:25:00Z',
      byUserId: 1,
      byUserName: 'Pipeline Tester',
      remarks: 'Tele verified',
    });
    currentAppRef.value = makeAppDetail({ currentStage: 'FEE', version: 4 });
    await route.fulfill({ json: currentAppRef.value });
  });

  await page.route('**/api/lookups/PAYMENT_MODE', (route) =>
    route.fulfill({ json: [{ code: 'CASH', label: 'Cash', active: true }] })
  );
  await page.route('**/api/business/applications/501/fee', (route) =>
    route.fulfill({ json: { applicationId: 501, version: 3, sanctionedAmount: 50000, defaultFeePercent: 3, feePercent: 3, feePercentOverriddenBy: null, feeAmount: 1500, gstPercent: 18, gstAmount: 270, totalDue: 1770, backdateLimitDays: 3, status: 'DUE', amountPaid: null, paidOn: null, paymentMode: null, paymentReference: null, collectedBy: null, remarks: null, chargeId: null, receiptId: null } })
  );

  await page.goto('/app/pipeline?tab=DOCUMENTS&appId=501');
  await expect(page.getByTestId('documents-stage-form')).toBeVisible();
  await expect(page.getByTestId('documents-rounds-list')).toContainText('Blur scan');
  await expect(page.getByTestId('stage-history-list')).toBeVisible();
  // Preview document via DocumentPreviewDialog (triggers FILE_VIEW link endpoint)
  await page.getByTestId('documents-stage-form').getByRole('button', { name: 'Preview' }).click();
  await expect(page.getByTestId('preview-pdf-frame')).toBeVisible();
  await page.keyboard.press('Escape');
  await expect(page.getByTestId('preview-pdf-frame')).toBeHidden();
  // Generic Send Back / Reject must be hidden on DOCUMENTS
  await expect(page.getByTestId('application-detail-drawer').getByRole('button', { name: 'Send Back', exact: true })).toHaveCount(0);
  await expect(page.getByTestId('application-detail-drawer').getByRole('button', { name: 'Reject', exact: true })).toHaveCount(0);
  await page.getByTestId('submit-documents-verify').click();

  await expect(page.getByTestId('tele-stage-form')).toBeVisible();
  await expect(page.getByTestId('stage-history-list')).toContainText('DOCUMENTS → TELE_VERIFICATION');
  // Generic Send Back / Reject buttons must be hidden on TELE_VERIFICATION
  // (only the dedicated tele-send-back / tele-reject buttons inside tele-stage-form exist)
  await expect(page.getByTestId('application-detail-drawer').getByRole('button', { name: 'Reject', exact: true })).toHaveCount(0);
  await expect(page.getByTestId('tele-stage-form').getByTestId('tele-send-back')).toBeVisible();
  await expect(page.getByTestId('application-detail-drawer').getByRole('button', { name: 'Send Back', exact: true })).toHaveCount(1);
  await Promise.all([
    page.waitForResponse((r) => r.url().includes('/tele-verification') && r.request().method() === 'POST'),
    page.getByTestId('tele-log-attempt').click(),
  ]);
  expect(loggedAttempt).toBe(true);
  await page.getByTestId('tele-complete').click();
  await expect(page.getByTestId('stage-history-list')).toContainText('TELE_VERIFICATION → FEE');
  expect(consoleErrors).toEqual([]);
  expect(serverErrors).toEqual([]);
});

test('P3: Fee, Shop Verification, and Disbursement complete the loan', async ({ page }) => {
  const currentAppRef = { value: makeAppDetail({ currentStage: 'FEE' }) };
  const { consoleErrors, serverErrors } = await setupCommonMocks(page, FULL_ACTIONS, currentAppRef);

  let feeStatus: 'DUE' | 'PAID' = 'DUE';
  let shopPhotoUploaded = false;
  let proofUploaded = false;
  await page.route('**/api/lookups/PAYMENT_MODE', (route) =>
    route.fulfill({ json: [{ code: 'CASH', label: 'Cash', active: true }] })
  );
  await page.route('**/api/business/agent-assignments/eligible-agents*', (route) =>
    route.fulfill({
      json: [
        { userId: 7, name: 'Arjun Agent', heldCount: 2 },
        { userId: 8, name: 'Meera Agent', heldCount: 1 },
      ],
    })
  );
  await page.route('**/api/business/applications/501/files', async (route) => {
    if (route.request().method() === 'POST') {
      if (currentAppRef.value.currentStage === 'SHOP_VERIFICATION') {
        shopPhotoUploaded = true;
        await route.fulfill({
          status: 201,
          json: { id: 89, source: 'APPLICATION_FILE', guarantorId: null, appliesTo: 'SHOP', fileType: 'SHOP_PHOTO', fileTypeLabel: 'Shop Photo', fileName: 'shop-front.pdf', contentType: 'application/pdf', sizeBytes: 128, uploadedAt: '2026-12-29T10:10:00', uploadedByName: 'Tester', active: true, removedAt: null, removeReason: null },
        });
        return;
      }
      proofUploaded = true;
      await route.fulfill({
        status: 201,
        json: { id: 99, source: 'APPLICATION_FILE', guarantorId: null, appliesTo: 'DISBURSEMENT', fileType: 'DISBURSEMENT_PROOF', fileTypeLabel: 'Disbursement Proof', fileName: 'proof.pdf', contentType: 'application/pdf', sizeBytes: 128, uploadedAt: '2026-12-29T10:20:00', uploadedByName: 'Tester', active: true, removedAt: null, removeReason: null },
      });
      return;
    }
    await route.fallback();
  });
  await page.route('**/api/business/applications/501/fee', async (route) => {
    if (route.request().method() === 'POST') {
      feeStatus = 'PAID';
      currentAppRef.value = makeAppDetail({ currentStage: 'SHOP_VERIFICATION', version: 2 });
      await route.fulfill({ json: { applicationId: 501, version: 2, sanctionedAmount: 50000, defaultFeePercent: 3, feePercent: 3, feePercentOverriddenBy: null, feeAmount: 1500, gstPercent: 18, gstAmount: 270, totalDue: 1770, backdateLimitDays: 3, status: 'PAID', amountPaid: 1770, paidOn: '2026-12-29', paymentMode: 'CASH', paymentReference: null, collectedBy: 1, remarks: null, chargeId: null, receiptId: null } });
      return;
    }
    await route.fulfill({ json: { applicationId: 501, version: feeStatus === 'PAID' ? 2 : 1, sanctionedAmount: 50000, defaultFeePercent: 3, feePercent: 3, feePercentOverriddenBy: null, feeAmount: 1500, gstPercent: 18, gstAmount: 270, totalDue: 1770, backdateLimitDays: 3, status: feeStatus, amountPaid: feeStatus === 'PAID' ? 1770 : null, paidOn: feeStatus === 'PAID' ? '2026-12-29' : null, paymentMode: feeStatus === 'PAID' ? 'CASH' : null, paymentReference: null, collectedBy: feeStatus === 'PAID' ? 1 : null, remarks: null, chargeId: null, receiptId: null } });
  });
  await page.route('**/api/business/applications/501/shop-verification', async (route) => {
    if (route.request().method() === 'POST') {
      currentAppRef.value = makeAppDetail({ currentStage: 'DISBURSEMENT', version: 3 });
      await route.fulfill({ json: { applicationId: 501, version: 3, rounds: [], shopFiles: [] } });
      return;
    }
    await route.fulfill({
      json: {
        applicationId: 501,
        version: 2,
        rounds: [
          {
            id: 21,
            roundNo: 1,
            visitDate: '2026-12-28',
            visitedBy: 1,
            visitedByName: 'Field Officer One',
            visitedAt: '2026-12-28T11:00:00',
            addressVerified: true,
            activityVerified: true,
            existenceVerified: false,
            result: 'REJECTED',
            rejectCause: 'CLOSED_PERMANENTLY',
            remarks: 'Shutter down',
            latitude: null,
            longitude: null,
          },
        ],
        shopFiles: [{ id: 88, source: 'APPLICATION_FILE', guarantorId: null, appliesTo: 'SHOP', fileType: 'SHOP_PHOTO', fileTypeLabel: 'Shop Photo', fileName: 'shop.jpg', contentType: 'image/jpeg', sizeBytes: 1000, uploadedAt: '2026-12-29T10:00:00', uploadedByName: 'Tester', active: true, removedAt: null, removeReason: null }],
      },
    });
  });
  await page.route('**/api/business/applications/501/disbursement', async (route) => {
    if (route.request().method() === 'POST') {
      currentAppRef.value = makeAppDetail({ currentStage: 'DISBURSEMENT', stageStatus: 'DONE', status: 'DISBURSED', version: 4 });
      await route.fulfill({ json: { applicationId: 501, loanId: 901, loanNumber: 'B001/26/00901', disbursedAmount: 50000, disbursedOn: '2026-12-29', mode: 'CASH', collectionAgentUserId: 8, currentStage: 'DISBURSEMENT', stageStatus: 'DONE', status: 'DISBURSED' } });
      return;
    }
    await route.fulfill({
      json: {
        applicationId: 501,
        version: 3,
        sanctionedAmount: 50000,
        backdateLimitDays: 3,
        suggestedAgentUserId: null,
        disbursed: currentAppRef.value.status === 'DISBURSED',
        loanId: currentAppRef.value.status === 'DISBURSED' ? 901 : null,
        loanNumber: currentAppRef.value.status === 'DISBURSED' ? 'B001/26/00901' : null,
        disbursedAmount: 50000,
        disbursedOn: '2026-12-29',
        mode: 'CASH',
        reference: null,
        remarks: null,
        proofFileId: null,
        collectionAgentUserId: 8,
        disbursedBy: 1,
      },
    });
  });

  await page.goto('/app/pipeline?tab=FEE&appId=501');
  await expect(page.getByTestId('fee-stage-form')).toBeVisible();
  const minPaidOnDate = new Date();
  minPaidOnDate.setDate(minPaidOnDate.getDate() - 3);
  await expect(page.getByTestId('fee-stage-form').locator('input[type="date"]')).toHaveAttribute(
    'min',
    minPaidOnDate.toISOString().slice(0, 10)
  );
  await page.getByTestId('submit-fee-action').click();

  await expect(page.getByTestId('shop-stage-form')).toBeVisible();
  await expect(page.getByTestId('shop-stage-form')).toContainText('Field Officer One');
  // Upload shop photo
  await page.getByTestId('shop-stage-form').locator('input[type="file"]').first().setInputFiles({
    name: 'shop-front.pdf',
    mimeType: 'application/pdf',
    buffer: Buffer.from('%PDF-1.4\n%%EOF'),
  });
  await Promise.all([
    page.waitForResponse((r) => r.url().includes('/files') && r.request().method() === 'POST'),
    page.getByTestId('upload-shop-photo').click(),
  ]);
  expect(shopPhotoUploaded).toBe(true);
  // Verify the 3 flags are checked (toggle off and back on)
  await page.getByLabel('Shop address verified').uncheck();
  await page.getByLabel('Shop address verified').check();
  await page.getByLabel('Business activity matches application').check();
  await page.getByLabel('Shop exists and is operating').check();
  await page.getByLabel('Remarks').fill('Shop verified in person');
  await page.getByTestId('submit-shop-verification').click();

  await expect(page.getByTestId('disbursement-stage-form')).toBeVisible();
  await expect(page.getByTestId('disbursement-fee-status')).toContainText('PAID');
  // Upload disbursement proof and pick collection agent
  await page.getByTestId('disbursement-stage-form').locator('input[type="file"]').first().setInputFiles({
    name: 'proof.pdf',
    mimeType: 'application/pdf',
    buffer: Buffer.from('%PDF-1.4\n%%EOF'),
  });
  await page.getByTestId('upload-disbursement-proof').click();
  await expect(page.getByText('Proof #99')).toBeVisible();
  expect(proofUploaded).toBe(true);
  await page.getByTestId('disbursement-stage-form').getByLabel('Collection Agent').click();
  await page.getByRole('option', { name: /Meera Agent \(1\)/i }).click();
  await page.getByTestId('submit-disbursement').click();
  await expect(page.getByTestId('disbursed-loan-link')).toHaveAttribute('href', '/app/loans/901');
  await expect(page.getByTestId('application-detail-drawer')).toContainText('Disbursed');
  expect(consoleErrors).toEqual([]);
  expect(serverErrors).toEqual([]);
});

test('P4: View-only user sees list and details without stage action buttons', async ({ page }) => {
  const viewOnlyActions = ['account.view', 'account.menu.view', 'pipeline.stage.view', 'pipeline.application.view'];
  const currentAppRef = { value: makeAppDetail({ currentStage: 'FEE' }) };
  const { consoleErrors, serverErrors } = await setupCommonMocks(page, viewOnlyActions, currentAppRef);
  await page.route('**/api/business/applications/501/fee', (route) =>
    route.fulfill({ json: { applicationId: 501, version: 1, sanctionedAmount: 50000, defaultFeePercent: 3, feePercent: 3, feePercentOverriddenBy: null, feeAmount: 1500, gstPercent: 18, gstAmount: 270, totalDue: 1770, backdateLimitDays: 3, status: 'DUE', amountPaid: null, paidOn: null, paymentMode: null, paymentReference: null, collectedBy: null, remarks: null, chargeId: null, receiptId: null } })
  );

  await page.goto('/app/pipeline?tab=FEE&appId=501');
  await expect(page.getByTestId('pipeline-page')).toBeVisible();
  await expect(page.getByText(/XXXX-XXXX-9012/)).toBeVisible();
  await expect(page.getByTestId('new-application-btn')).toHaveCount(0);
  await expect(page.getByTestId('submit-fee-action')).toHaveCount(0);
  expect(consoleErrors).toEqual([]);
  expect(serverErrors).toEqual([]);
});

test('P5: User without pipeline.application.view is redirected to /unauthorized', async ({ page }) => {
  const noPipelineActions = ['account.view', 'account.menu.view', 'home.view'];
  const currentAppRef = { value: makeAppDetail() };
  const { consoleErrors, serverErrors } = await setupCommonMocks(page, noPipelineActions, currentAppRef);

  await page.goto('/app/pipeline');
  await expect(page).toHaveURL(/\/unauthorized/);
  expect(consoleErrors).toEqual([]);
  expect(serverErrors).toEqual([]);
});

test('P4b: View-only user opens a disbursed application without a permission error', async ({ page }) => {
  // Spec §10 "Missing stage act permission": read-only summary, no agent/lookup fetches (those need
  // agent_assignment.view / lookup.read, which this user lacks).
  const viewOnlyActions = ['account.view', 'account.menu.view', 'pipeline.stage.view', 'pipeline.application.view'];
  const currentAppRef = {
    value: makeAppDetail({ currentStage: 'DISBURSEMENT', stageStatus: 'DONE', status: 'DISBURSED', version: 4 }),
  };
  const { consoleErrors, serverErrors } = await setupCommonMocks(page, viewOnlyActions, currentAppRef);
  let forbiddenCalls = 0;
  await page.route('**/api/business/agent-assignments/eligible-agents**', (route) => {
    forbiddenCalls += 1;
    return route.fulfill({ status: 403, json: { code: 'FORBIDDEN', message: 'Forbidden' } });
  });
  await page.route('**/api/lookups/PAYMENT_MODE', (route) => {
    forbiddenCalls += 1;
    return route.fulfill({ status: 403, json: { code: 'FORBIDDEN', message: 'Forbidden' } });
  });
  await page.route('**/api/business/applications/501/fee', (route) =>
    route.fulfill({ json: { applicationId: 501, version: 2, sanctionedAmount: 50000, defaultFeePercent: 3, feePercent: 3, feePercentOverriddenBy: null, feeAmount: 1500, gstPercent: 18, gstAmount: 270, totalDue: 1770, status: 'PAID', amountPaid: 1770, paidOn: '2026-12-29', paymentMode: 'CASH', paymentReference: null, collectedBy: 1, remarks: null, chargeId: 11, receiptId: 12 } })
  );
  await page.route('**/api/business/applications/501/disbursement', (route) =>
    route.fulfill({
      json: {
        applicationId: 501,
        version: 4,
        sanctionedAmount: 50000,
        backdateLimitDays: 3,
        suggestedAgentUserId: null,
        feeStatus: 'PAID',
        disbursed: true,
        loanId: 901,
        loanNumber: 'B001/26/00901',
        disbursedAmount: 50000,
        disbursedOn: '2026-12-29',
        mode: 'CASH',
        collectionAgentUserId: 8,
        proofFileId: 99,
      },
    })
  );

  await page.goto('/app/pipeline?tab=ALL&appId=501');
  await expect(page.getByTestId('disbursement-stage-form')).toBeVisible();
  await expect(page.getByTestId('disbursed-loan-link')).toHaveAttribute('href', '/app/loans/901');
  await expect(page.getByTestId('submit-disbursement')).toHaveCount(0);
  await expect(page.getByTestId('disbursement-stage-error')).toHaveCount(0);
  await expect(page.getByTestId('drawer-stage-error')).toHaveCount(0);
  expect(forbiddenCalls).toBe(0);
  expect(consoleErrors).toEqual([]);
  expect(serverErrors).toEqual([]);
});

test('P6: Handles 409 conflict reload, clear filters on empty tab, phone layout, and hidden rate override', async ({ page }) => {
  const gatedActions = FULL_ACTIONS.filter(
    (a) => a !== 'loan.rate.override' && a !== 'pipeline.fee.waive' && a !== 'loan.override_terms'
  );
  const currentAppRef = { value: makeAppDetail({ currentStage: 'FEE', version: 1 }) };
  const { consoleErrors, serverErrors } = await setupCommonMocks(page, gatedActions, currentAppRef);

  await page.route('**/api/products', (route) =>
    route.fulfill({
      json: [
        {
          id: 1,
          code: 'BL-DEF',
          name: 'Vyapar Daily',
          interestRate: 1.5,
          rateBasis: 'MONTHLY',
          allowedFrequencies: ['DAILY'],
          minAmount: 10000,
          maxAmount: 300000,
          processingFeePercent: 3,
          feeGstPercent: 18,
          allowRateOverride: true,
          isDefault: true,
          ranges: [{ minAmount: 10000, maxAmount: 300000, tenuresMonths: [3, 6, 12] }],
        },
      ],
    })
  );
  await page.route('**/api/lookups/RELATION', (route) =>
    route.fulfill({ json: [{ code: 'SPOUSE', label: 'Spouse', active: true }] })
  );
  await page.route('**/api/lookups/PAYMENT_MODE', (route) =>
    route.fulfill({ json: [{ code: 'CASH', label: 'Cash', active: true }] })
  );
  await page.route('**/api/business/applications/501/fee', async (route) => {
    if (route.request().method() === 'POST') {
      currentAppRef.value = makeAppDetail({ currentStage: 'FEE', version: 2 });
      await route.fulfill({
        status: 409,
        json: { code: 'STALE_VERSION', message: 'Application was modified by another user.' },
      });
      return;
    }
    await route.fulfill({
      json: {
        applicationId: 501,
        version: currentAppRef.value.version,
        sanctionedAmount: 50000,
        defaultFeePercent: 3,
        feePercent: 3,
        feePercentOverriddenBy: null,
        feeAmount: 1500,
        gstPercent: 18,
        gstAmount: 270,
        totalDue: 1770,
        backdateLimitDays: 3,
        status: 'DUE',
        amountPaid: null,
        paidOn: null,
        paymentMode: null,
        paymentReference: null,
        collectedBy: null,
        remarks: null,
        chargeId: null,
        receiptId: null,
      },
    });
  });

  // 1. WAIVE and fee override gated off without permissions; 409 conflict banner + reload button
  await page.goto('/app/pipeline?tab=FEE&appId=501');
  await expect(page.getByTestId('fee-stage-form')).toBeVisible();
  await expect(page.getByTestId('fee-stage-form').getByRole('radio', { name: /Waive Fee/i })).toHaveCount(0);
  await expect(page.getByTestId('fee-stage-form').getByLabel('Fee %')).toHaveCount(0);
  await page.getByTestId('submit-fee-action').click();
  await expect(page.getByTestId('drawer-conflict-alert')).toBeVisible();
  await page.getByTestId('drawer-reload-btn').click();
  await expect(page.getByTestId('drawer-conflict-alert')).toBeHidden();
  await expect(page.getByTestId('fee-stage-form')).toBeVisible();
  // 2. Rate override fields hidden without loan.rate.override
  await page.goto('/app/pipeline?tab=FEE');
  await expect(page.getByTestId('application-detail-drawer')).toBeHidden();
  await page.getByTestId('new-application-btn').click();
  await expect(page.getByTestId('rate-override-fields')).toHaveCount(0);
  await page.getByRole('button', { name: 'Cancel' }).click();

  // 3. Empty stage tab with active filter shows Clear filters button
  await page.goto('/app/pipeline?tab=APPLY&q=nonexistent');
  await expect(page.getByTestId('pipeline-empty-state')).toBeVisible();
  await expect(page.getByTestId('clear-filters-btn')).toBeVisible();
  await page.getByTestId('clear-filters-btn').click();
  await expect(page).not.toHaveURL(/q=nonexistent/);

  // 4. Phone layout (< md) renders cards instead of table
  await page.setViewportSize({ width: 390, height: 844 });
  await page.goto('/app/pipeline?tab=FEE');
  await expect(page.getByTestId('pipeline-phone-cards')).toBeVisible();

  const unexpectedConsoleErrors = consoleErrors.filter(
    (msg) => !msg.includes('status of 409 (Conflict)')
  );
  expect(unexpectedConsoleErrors).toEqual([]);
  expect(serverErrors).toEqual([]);
});

test('P7: WAIVE disabled without remarks and stage fetch error shown in drawer', async ({ page }) => {
  const currentAppRef = { value: makeAppDetail({ currentStage: 'FEE', version: 1 }) };
  const { consoleErrors, serverErrors } = await setupCommonMocks(page, FULL_ACTIONS, currentAppRef);
  await page.route('**/api/lookups/PAYMENT_MODE', (route) =>
    route.fulfill({ json: [{ code: 'CASH', label: 'Cash', active: true }] })
  );
  await page.route('**/api/business/applications/501/fee', (route) =>
    route.fulfill({
      json: {
        applicationId: 501,
        version: 1,
        sanctionedAmount: 50000,
        defaultFeePercent: 3,
        feePercent: 3,
        feePercentOverriddenBy: null,
        feeAmount: 1500,
        gstPercent: 18,
        gstAmount: 270,
        totalDue: 1770,
        backdateLimitDays: 3,
        status: 'DUE',
        amountPaid: null,
        paidOn: null,
        paymentMode: null,
        paymentReference: null,
        collectedBy: null,
        remarks: null,
        chargeId: null,
        receiptId: null,
      },
    })
  );

  await page.goto('/app/pipeline?tab=FEE&appId=501');
  await expect(page.getByTestId('fee-stage-form')).toBeVisible();
  await page.getByTestId('fee-stage-form').getByRole('radio', { name: /Waive Fee/i }).check();
  await expect(page.getByTestId('submit-fee-action')).toBeDisabled();
  await page.getByLabel('Remarks').fill('Approved waiver');
  await expect(page.getByTestId('submit-fee-action')).toBeEnabled();

  // Stage fetch 403 error is displayed rather than silently hidden
  await page.route('**/api/business/applications/501/fee', (route) =>
    route.fulfill({ status: 403, json: { code: 'FORBIDDEN', message: 'Forbidden' } })
  );
  await page.reload();
  await expect(page.getByTestId('drawer-stage-error')).toBeVisible();

  const unexpectedConsoleErrors = consoleErrors.filter(
    (msg) => !msg.includes('status of 403 (Forbidden)')
  );
  expect(unexpectedConsoleErrors).toEqual([]);
  expect(serverErrors).toEqual([]);
});
