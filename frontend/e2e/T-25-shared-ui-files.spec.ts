import { expect, test, type Page } from '@playwright/test';

const SESSION_STORAGE_KEY = 'sn.session';

// Valid 1x1 JPEG
const TINY_JPEG_BYTES = Buffer.from(
  '/9j/4AAQSkZJRgABAQEASABIAAD/2wBDAP//////////////////////////////////////////////////////////////////////////////////////wgALCAABAAEBAREA/8QAFBABAAAAAAAAAAAAAAAAAAAAAP/aAAgBAQABPxA=',
  'base64',
);

const TINY_PDF_BYTES = Buffer.from(
  '%PDF-1.4\n1 0 obj<</Type/Catalog/Pages 2 0 R>>endobj\n2 0 obj<</Type/Pages/Count 1/Kids[3 0 R]>>endobj\n3 0 obj<</Type/Page/MediaBox[0 0 200 200]/Parent 2 0 R>>endobj\nxref\n0 4\n0000000000 65535 f \n0000000009 00000 n \n0000000052 00000 n \n0000000101 00000 n \ntrailer<</Size 4/Root 1 0 R>>\nstartxref\n170\n%%EOF\n',
  'ascii',
);

async function seedAuthenticatedSession(page: Page) {
  const auth = {
    status: 'authenticated',
    accessToken: 'test-token',
    refreshToken: null,
    refreshExpiresAt: null,
    idleMinutes: 30,
    user: {
      id: 7,
      username: 'asha.k',
      displayName: 'Asha K',
      workspaces: ['BUSINESS', 'GROUP'],
      branchIds: [1, 2, 3],
      defaultWorkspace: null,
      workspaceRoles: { BUSINESS: ['Branch manager'], GROUP: ['Branch manager'] },
    },
    workspace: 'BUSINESS',
    actions: [
      'home.view',
      'account.view',
      'account.password.change',
      'account.workspace.pick',
      'account.logout',
      'account.menu.view',
      'account.branches',
      'account.file.view',
    ],
    mustResetPassword: false,
  };

  await page.addInitScript(
    ({ key, value }) => {
      window.localStorage.setItem(key, JSON.stringify(value));
    },
    { key: SESSION_STORAGE_KEY, value: auth },
  );

  await page.route('**/api/me/menu', async (route) => {
    await route.fulfill({
      status: 200,
      contentType: 'application/json',
      body: JSON.stringify({
        groups: [],
        items: [{ key: 'home', labelKey: 'menu.home', label: 'Home', path: '/app/home', icon: 'home' }],
        phoneBar: [],
      }),
    });
  });
}

async function mockThreeBranches(page: Page) {
  await page.route('**/api/me/branches*', async (route) => {
    await route.fulfill({
      status: 200,
      contentType: 'application/json',
      body: JSON.stringify({
        scope: 'ALL',
        branches: [
          { id: 1, code: 'B1', name: 'Bengaluru South', regionId: 1, branchType: 'BUSINESS' },
          { id: 2, code: 'B2', name: 'Mysuru Main', regionId: 1, branchType: 'BUSINESS' },
          { id: 3, code: 'B3', name: 'Tumakuru Hub', regionId: 1, branchType: 'BOTH' },
        ],
      }),
    });
  });
}

test.describe('T-25 shared filter bar, preview, notify, confirm, and upload', () => {
  test('P1: search updates URL with q=ra after debounce, drops page, and Clear resets filters', async ({
    page,
  }) => {
    await seedAuthenticatedSession(page);
    await mockThreeBranches(page);

    await page.goto('/app/dev/shared-kit?page=2');
    await page.getByLabel('Search').fill('ra');

    await expect(page).toHaveURL(/q=ra/);
    await expect(page).not.toHaveURL(/page=2/);

    const clearBtn = page.getByRole('button', { name: 'Clear' });
    await expect(clearBtn).toBeVisible();
    await clearBtn.click();

    await expect(page).toHaveURL(/\/app\/dev\/shared-kit$/);
  });

  test('P2: selecting branch and date range persists branchId, from, and to across reload', async ({
    page,
  }) => {
    await seedAuthenticatedSession(page);
    await mockThreeBranches(page);

    await page.goto('/app/dev/shared-kit');
    await page.getByLabel('Branch').click();
    await page.getByRole('option', { name: 'Mysuru Main' }).click();

    await page.getByLabel('From').fill('01-12-2026');
    await page.getByLabel('To').fill('10-12-2026');

    await expect(page).toHaveURL(/branchId=2/);
    await expect(page).toHaveURL(/from=2026-12-01/);
    await expect(page).toHaveURL(/to=2026-12-10/);

    await page.reload();
    await expect(page).toHaveURL(/branchId=2/);
    await expect(page).toHaveURL(/from=2026-12-01/);
    await expect(page).toHaveURL(/to=2026-12-10/);
    await expect(page.getByLabel('From')).toHaveValue('01-12-2026');
    await expect(page.getByLabel('To')).toHaveValue('10-12-2026');
  });

  test('P3: date range with From after To shows field error and leaves URL unchanged', async ({
    page,
  }) => {
    await seedAuthenticatedSession(page);
    await mockThreeBranches(page);

    await page.goto('/app/dev/shared-kit?from=2026-12-01&to=2026-12-10');
    await page.getByLabel('From').fill('15-12-2026');

    await expect(page.getByText('From date must be on or before To date.')).toBeVisible();
    await expect(page).toHaveURL(/from=2026-12-01&to=2026-12-10$/);
  });

  test('P4: phone viewport uses Filters drawer with badge and applies only on Apply', async ({
    page,
  }) => {
    await page.setViewportSize({ width: 390, height: 844 });
    await seedAuthenticatedSession(page);
    await mockThreeBranches(page);

    await page.goto('/app/dev/shared-kit');
    await page.getByRole('button', { name: 'Filters' }).click();
    await page.getByLabel('Status').click();
    await page.getByRole('option', { name: 'Active' }).click();
    await expect(page).toHaveURL(/\/app\/dev\/shared-kit$/);

    await page.getByRole('button', { name: 'Apply' }).click();
    await expect(page.getByRole('button', { name: 'Apply' })).toBeHidden();
    await expect(page).toHaveURL(/status=ACTIVE/);
    await expect(page.getByTestId('filters-badge')).toContainText('1');
  });

  test('P5: single branch with BRANCH scope hides the Branch filter field', async ({ page }) => {
    await seedAuthenticatedSession(page);
    await page.route('**/api/me/branches*', async (route) => {
      await route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify({
          scope: 'BRANCH',
          branches: [
            { id: 1, code: 'B1', name: 'Bengaluru South', regionId: 1, branchType: 'BUSINESS' },
          ],
        }),
      });
    });

    await page.goto('/app/dev/shared-kit');
    await expect(page.getByLabel('Search')).toBeVisible();
    await expect(page.getByLabel('Branch')).toHaveCount(0);
  });

  test('P5b: single branch with ALL scope keeps the Branch filter field visible', async ({ page }) => {
    await seedAuthenticatedSession(page);
    await page.route('**/api/me/branches*', async (route) => {
      await route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify({
          scope: 'ALL',
          branches: [
            { id: 1, code: 'B1', name: 'Bengaluru South', regionId: 1, branchType: 'BUSINESS' },
          ],
        }),
      });
    });

    await page.goto('/app/dev/shared-kit');
    const branchSelect = page.getByLabel('Branch');
    await expect(branchSelect).toBeVisible();
    await branchSelect.click();
    await page.getByRole('option', { name: 'Bengaluru South' }).click();
    await expect(page).toHaveURL(/branchId=1/);
  });

  test('P5c: empty branch list (only branch deactivated) hides the Branch filter field', async ({ page }) => {
    await seedAuthenticatedSession(page);
    await page.route('**/api/me/branches*', async (route) => {
      await route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify({
          scope: 'BRANCH',
          branches: [],
        }),
      });
    });

    const branchesLoaded = page.waitForResponse('**/api/me/branches*');
    await page.goto('/app/dev/shared-kit');
    await branchesLoaded;
    await expect(page.getByLabel('Search')).toBeVisible();
    await expect(page.getByLabel('Branch')).toHaveCount(0);
  });

  test('P5d: /api/me/branches failure shows error snackbar instead of hiding silently', async ({
    page,
  }) => {
    await seedAuthenticatedSession(page);
    await page.route('**/api/me/branches*', async (route) => {
      await route.fulfill({
        status: 500,
        contentType: 'application/problem+json',
        body: JSON.stringify({
          status: 500,
          code: 'INTERNAL_ERROR',
          title: 'Internal Server Error',
          detail: 'Unexpected database error',
          requestId: 'aaaa1111bbbb2222cdef',
        }),
      });
    });

    await page.goto('/app/dev/shared-kit');
    const alert = page.getByRole('alert');
    await expect(alert).toContainText('Something went wrong. Quote the request ID to support.');
    await expect(alert).toContainText('Ref: 2222cdef');
  });

  test('P6: preview shows image zoom and rotate, switches to PDF iframe, and downloads with filename', async ({
    page,
  }) => {
    await seedAuthenticatedSession(page);
    await mockThreeBranches(page);

    await page.route('**/api/dev/links/1', async (route) => {
      await route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify({
          url: '/api/files/view?key=customer_document/2026/12/11111111-1111-1111-1111-111111111111.jpg&exp=9999999999&sig=ok',
          fileName: 'shop-front.jpg',
          contentType: 'image/jpeg',
        }),
      });
    });
    await page.route('**/api/dev/links/2', async (route) => {
      await route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify({
          url: '/api/files/view?key=customer_document/2026/12/22222222-2222-2222-2222-222222222222.pdf&exp=9999999999&sig=ok',
          fileName: 'statement.pdf',
          contentType: 'application/pdf',
        }),
      });
    });
    await page.route(/\/api\/files\/view/, async (route) => {
      const url = route.request().url();
      if (url.includes('.pdf')) {
        await route.fulfill({
          status: 200,
          contentType: 'application/pdf',
          body: TINY_PDF_BYTES,
        });
      } else {
        await route.fulfill({
          status: 200,
          contentType: 'image/jpeg',
          body: TINY_JPEG_BYTES,
        });
      }
    });

    await page.goto('/app/dev/shared-kit');
    await page.getByRole('button', { name: 'Open preview' }).click();

    const img = page.getByTestId('preview-image');
    await expect(img).toBeVisible();
    const initialTransform = await img.evaluate((el) => window.getComputedStyle(el).transform);

    await page.getByRole('button', { name: 'Zoom in' }).click();
    await expect
      .poll(() => img.evaluate((el) => window.getComputedStyle(el).transform))
      .not.toBe(initialTransform);
    const zoomedTransform = await img.evaluate((el) => window.getComputedStyle(el).transform);

    await page.getByRole('button', { name: 'Rotate right' }).click();
    await expect
      .poll(() => img.evaluate((el) => window.getComputedStyle(el).transform))
      .not.toBe(zoomedTransform);

    const downloadPromise = page.waitForEvent('download');
    await page.getByRole('button', { name: 'Download' }).click();
    const download = await downloadPromise;
    expect(download.suggestedFilename()).toBe('shop-front.jpg');

    await page.keyboard.press('ArrowRight');
    await expect(page.getByTestId('preview-pdf-frame')).toBeVisible();
  });

  test('P7: expired link 403 FILE_LINK_EXPIRED shows Try again and reloads on second click', async ({
    page,
  }) => {
    await seedAuthenticatedSession(page);
    await mockThreeBranches(page);

    let linkCalls = 0;
    await page.route('**/api/dev/links/expired', async (route) => {
      linkCalls += 1;
      if (linkCalls === 1) {
        await route.fulfill({
          status: 403,
          contentType: 'application/problem+json',
          body: JSON.stringify({
            status: 403,
            code: 'FILE_LINK_EXPIRED',
            title: 'Forbidden',
            detail: 'File link has expired',
          }),
        });
      } else {
        await route.fulfill({
          status: 200,
          contentType: 'application/json',
          body: JSON.stringify({
            url: '/api/files/view?key=customer_document/2026/12/33333333-3333-3333-3333-333333333333.jpg&exp=9999999999&sig=ok',
            fileName: 'expired-doc.jpg',
            contentType: 'image/jpeg',
          }),
        });
      }
    });
    await page.route(/\/api\/files\/view/, async (route) => {
      await route.fulfill({ status: 200, contentType: 'image/jpeg', body: TINY_JPEG_BYTES });
    });

    await page.goto('/app/dev/shared-kit');
    await page.getByRole('button', { name: 'Open broken preview' }).click();

    await expect(page.getByRole('dialog').getByText('Document link has expired.')).toBeVisible();
    await page.getByRole('button', { name: 'Try again' }).click();

    await expect(page.getByTestId('preview-image')).toBeVisible();
    expect(linkCalls).toBe(2);
  });

  test('P8: phone viewport shows PDF card with Open button and no iframe', async ({ page }) => {
    await page.setViewportSize({ width: 390, height: 844 });
    await seedAuthenticatedSession(page);
    await mockThreeBranches(page);

    await page.route('**/api/dev/links/2', async (route) => {
      await route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify({
          url: '/api/files/view?key=customer_document/2026/12/22222222-2222-2222-2222-222222222222.pdf&exp=9999999999&sig=ok',
          fileName: 'statement.pdf',
          contentType: 'application/pdf',
        }),
      });
    });
    await page.route(/\/api\/files\/view/, async (route) => {
      await route.fulfill({ status: 200, contentType: 'application/pdf', body: TINY_PDF_BYTES });
    });

    await page.goto('/app/dev/shared-kit');
    await page.getByTestId('open-pdf-preview-btn').click();

    await expect(page.getByRole('button', { name: 'Open' })).toBeVisible();
    await expect(page.getByTestId('preview-pdf-frame')).toHaveCount(0);
  });

  test('P7b: preview file fetch 403 FILE_LINK_EXPIRED shows inline error and no global popup', async ({
    page,
  }) => {
    await seedAuthenticatedSession(page);
    await mockThreeBranches(page);

    await page.route('**/api/dev/links/1', async (route) => {
      await route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify({
          url: '/api/files/view?key=expired-doc.jpg&exp=1&sig=bad',
          fileName: 'shop-front.jpg',
          contentType: 'image/jpeg',
          expiresAt: '2026-12-14T10:00:00Z',
        }),
      });
    });

    await page.route('**/api/files/view*', async (route) => {
      await route.fulfill({
        status: 403,
        contentType: 'application/problem+json',
        body: JSON.stringify({
          status: 403,
          code: 'FILE_LINK_EXPIRED',
          title: 'Forbidden',
          detail: 'File link has expired',
        }),
      });
    });

    await page.goto('/app/dev/shared-kit');
    await page.getByRole('button', { name: 'Open preview' }).click();

    const dialog = page.getByRole('dialog');
    await expect(dialog.getByText('Document link has expired.')).toBeVisible();
    await expect(dialog.getByRole('button', { name: 'Try again' })).toBeVisible();
    await expect(page.locator('.MuiSnackbar-root')).toHaveCount(0);
  });

  test('P9: notify.success hides after 4s and notify.apiError shows Ref and stays until closed', async ({
    page,
  }) => {
    await seedAuthenticatedSession(page);
    await mockThreeBranches(page);

    await page.goto('/app/dev/shared-kit');
    await page.getByRole('button', { name: 'Notify success' }).click();
    await expect(page.getByRole('alert')).toContainText('Saved cleanly');
    await page.waitForTimeout(2500);
    await expect(page.getByRole('alert')).toContainText('Saved cleanly');
    await expect(page.getByRole('alert')).toBeHidden({ timeout: 2500 });

    await page.getByRole('button', { name: 'Notify API error' }).click();
    const errorAlert = page.getByRole('alert');
    await expect(errorAlert).toContainText('File exceeds the maximum allowed size.');
    await expect(errorAlert).toContainText('Ref: 3f9a01bc');

    await page.waitForTimeout(6500);
    await expect(errorAlert).toBeVisible();
    await errorAlert.getByRole('button', { name: 'Close' }).click();
    await expect(errorAlert).toBeHidden();
  });

  test('P10: confirm requires non-blank reason, resolves reason on confirm, and false on Escape', async ({
    page,
  }) => {
    await seedAuthenticatedSession(page);
    await mockThreeBranches(page);

    await page.goto('/app/dev/shared-kit');
    await page.getByRole('button', { name: 'Confirm action' }).click();

    const confirmBtn = page.getByRole('button', { name: 'Confirm' });
    await expect(confirmBtn).toBeDisabled();

    await page.getByLabel(/Reason/).fill('Blurred document');
    await expect(confirmBtn).toBeEnabled();
    await confirmBtn.click();

    await expect(page.getByTestId('confirm-result')).toContainText(
      '{"confirmed":true,"reason":"Blurred document"}',
    );

    await page.getByRole('button', { name: 'Confirm action' }).click();
    await page.keyboard.press('Escape');
    await expect(page.getByTestId('confirm-result')).toContainText('{"confirmed":false}');
  });

  test('P10b: destructive confirm shows the Confirm button in the error (red) colour', async ({ page }) => {
    await seedAuthenticatedSession(page);
    await mockThreeBranches(page);

    await page.goto('/app/dev/shared-kit');
    await page.getByRole('button', { name: 'Confirm action' }).click();

    const confirmBtn = page.getByRole('dialog').getByRole('button', { name: 'Confirm' });
    await expect(confirmBtn).toHaveClass(/MuiButton-containedError/);
  });

  test('P3b: date range longer than maxSpanDays shows the span error and leaves URL unchanged', async ({
    page,
  }) => {
    await seedAuthenticatedSession(page);
    await mockThreeBranches(page);

    await page.goto('/app/dev/shared-kit?from=2026-01-01&to=2026-01-31');
    await page.getByLabel('To').fill('15-04-2026');

    await expect(page.getByText('Date range cannot exceed 90 days.')).toBeVisible();
    // Give any debounced URL write time to happen before checking that none did.
    await page.waitForTimeout(800);
    await expect(page).toHaveURL(/from=2026-01-01&to=2026-01-31$/);
  });

  test('P6b: one-document preview hides Previous/Next, and Esc closes the preview', async ({ page }) => {
    await seedAuthenticatedSession(page);
    await mockThreeBranches(page);

    await page.route('**/api/dev/links/2', async (route) => {
      await route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify({
          url: '/api/files/view?key=customer_document/2026/12/22222222-2222-2222-2222-222222222222.pdf&exp=9999999999&sig=ok',
          fileName: 'statement.pdf',
          contentType: 'application/pdf',
        }),
      });
    });
    await page.route(/\/api\/files\/view/, async (route) => {
      await route.fulfill({ status: 200, contentType: 'application/pdf', body: TINY_PDF_BYTES });
    });

    await page.goto('/app/dev/shared-kit');
    await page.getByTestId('open-pdf-preview-btn').click();

    const dialog = page.getByRole('dialog');
    await expect(dialog.getByTestId('preview-pdf-frame')).toBeVisible();
    await expect(dialog.getByRole('button', { name: 'Previous' })).toHaveCount(0);
    await expect(dialog.getByRole('button', { name: 'Next' })).toHaveCount(0);

    await page.keyboard.press('Escape');
    await expect(page.getByRole('dialog')).toHaveCount(0);
  });

  test('P11: picking a .gif shows field type error and triggers no change', async ({ page }) => {
    await seedAuthenticatedSession(page);
    await mockThreeBranches(page);

    await page.goto('/app/dev/shared-kit');
    await page.locator('input[type="file"]').first().setInputFiles({
      name: 'anim.gif',
      mimeType: 'image/gif',
      buffer: Buffer.from('GIF89a...', 'ascii'),
    });

    await expect(page.getByText('Only JPEG, PNG, and PDF files are allowed.')).toBeVisible();
    await expect(page.getByTestId('picked-file-info')).toHaveCount(0);
  });

  test('P12: picking a 20 MB file shows size limit error', async ({ page }) => {
    await seedAuthenticatedSession(page);
    await mockThreeBranches(page);

    await page.goto('/app/dev/shared-kit');
    const bigPdf = Buffer.alloc(20 * 1024 * 1024);
    Buffer.from('%PDF-1.4\n', 'ascii').copy(bigPdf);
    await page.locator('input[type="file"]').first().setInputFiles({
      name: 'huge.pdf',
      mimeType: 'application/pdf',
      buffer: bigPdf,
    });

    await expect(page.getByText('PDF must be 10 MB or smaller.')).toBeVisible();
    await expect(page.getByTestId('picked-file-info')).toHaveCount(0);
  });

  test('P13: picking a small JPEG shows thumbnail, name, size, and Remove clears it', async ({
    page,
  }) => {
    await seedAuthenticatedSession(page);
    await mockThreeBranches(page);

    await page.goto('/app/dev/shared-kit');
    await page.locator('input[type="file"]').first().setInputFiles({
      name: 'kyc.jpg',
      mimeType: 'image/jpeg',
      buffer: TINY_JPEG_BYTES,
    });

    await expect(page.getByText('kyc.jpg', { exact: true })).toBeVisible();
    await expect(page.getByText('1 KB')).toBeVisible();
    await expect(page.locator('img[alt="kyc.jpg"]')).toBeVisible();

    await page.getByRole('button', { name: 'Remove' }).click();
    await expect(page.getByTestId('picked-file-info')).toHaveCount(0);
  });

  test('P14: uploadFiles shows progress 100 on delayed upload and maps 413 FILE_TOO_LARGE to snackbar', async ({
    page,
  }) => {
    await seedAuthenticatedSession(page);
    await mockThreeBranches(page);
    // Playwright page.route intercepts before Chromium's network socket, so emit real XHR upload ProgressEvents.
    await page.addInitScript(() => {
      const origOpen = XMLHttpRequest.prototype.open;
      const origSend = XMLHttpRequest.prototype.send;
      XMLHttpRequest.prototype.open = function (method: string, url: string | URL, ...rest: unknown[]) {
        (this as XMLHttpRequest & { _snUrl?: string })._snUrl = String(url);
        return origOpen.apply(this, [method, url, ...rest] as Parameters<typeof origOpen>);
      };
      XMLHttpRequest.prototype.send = function (body?: Document | XMLHttpRequestBodyInit | null) {
        const xhr = this as XMLHttpRequest & { _snUrl?: string };
        if (xhr._snUrl?.includes('/dev/upload') && xhr.upload) {
          window.setTimeout(() => {
            xhr.upload.dispatchEvent(
              new ProgressEvent('progress', { lengthComputable: true, loaded: 50, total: 100 }),
            );
          }, 10);
          window.setTimeout(() => {
            xhr.upload.dispatchEvent(
              new ProgressEvent('progress', { lengthComputable: true, loaded: 100, total: 100 }),
            );
            xhr.upload.dispatchEvent(
              new ProgressEvent('loadend', { lengthComputable: true, loaded: 100, total: 100 }),
            );
          }, 60);
        }
        return origSend.apply(this, [body]);
      };
    });

    let uploadCall = 0;
    await page.route('**/api/dev/upload', async (route) => {
      uploadCall += 1;
      await new Promise((resolve) => setTimeout(resolve, 300));
      if (uploadCall === 1) {
        await route.fulfill({
          status: 200,
          contentType: 'application/json',
          body: JSON.stringify({ stored: { key: 'k' } }),
        });
      } else {
        await route.fulfill({
          status: 413,
          contentType: 'application/problem+json',
          body: JSON.stringify({
            status: 413,
            code: 'FILE_TOO_LARGE',
            title: 'Payload Too Large',
            detail: 'Too large',
          }),
        });
      }
    });

    await page.goto('/app/dev/shared-kit');
    await page.locator('input[type="file"]').first().setInputFiles({
      name: 'doc.pdf',
      mimeType: 'application/pdf',
      buffer: TINY_PDF_BYTES,
    });

    await page.getByRole('button', { name: 'Send upload' }).click();
    await expect(page.getByTestId('upload-progress')).toHaveAttribute('data-value', '100');

    await page.getByRole('button', { name: 'Send upload' }).click();
    await expect(page.getByRole('alert')).toContainText('File exceeds the maximum allowed size.');
  });

  test('P15: phone viewport tapping Upload shows Camera and Files choice sheet', async ({ page }) => {
    await page.setViewportSize({ width: 390, height: 844 });
    await seedAuthenticatedSession(page);
    await mockThreeBranches(page);

    await page.goto('/app/dev/shared-kit');
    await page.getByRole('button', { name: 'Upload' }).click();

    await expect(page.getByText('Camera')).toBeVisible();
    await expect(page.getByText('Files')).toBeVisible();
  });

  test('P16: large 4000x3000 PNG triggers browser pre-shrink to <= 2500 px image/jpeg .jpg', async ({
    page,
  }) => {
    await seedAuthenticatedSession(page);
    await mockThreeBranches(page);

    await page.goto('/app/dev/shared-kit');

    // Generate a 4000x3000 noisy PNG in the browser context
    const base64Png = await page.evaluate(async () => {
      const canvas = document.createElement('canvas');
      canvas.width = 4000;
      canvas.height = 3000;
      const ctx = canvas.getContext('2d')!;
      const imgData = ctx.createImageData(4000, 3000);
      const data = imgData.data;
      let seed = 1337;
      for (let i = 0; i < data.length; i += 4) {
        seed = (seed * 1664525 + 1013904223) >>> 0;
        data[i] = seed & 255;
        data[i + 1] = (seed >>> 8) & 255;
        data[i + 2] = (seed >>> 16) & 255;
        data[i + 3] = 255;
      }
      ctx.putImageData(imgData, 0, 0);
      const blob = await new Promise<Blob>((resolve) => canvas.toBlob((b) => resolve(b!), 'image/png'));
      const buf = new Uint8Array(await blob.arrayBuffer());
      let bin = '';
      for (let i = 0; i < buf.length; i += 8192) {
        bin += String.fromCharCode(...buf.subarray(i, i + 8192));
      }
      return btoa(bin);
    });
    const pngBuffer = Buffer.from(base64Png, 'base64');

    await page.locator('input[type="file"]').first().setInputFiles({
      name: 'highres.png',
      mimeType: 'image/png',
      buffer: pngBuffer,
    });
    await expect(page.getByText('Preparing…')).toBeVisible();

    const info = page.getByTestId('picked-file-info');
    await expect(info).toContainText('highres.jpg');
    await expect(info).toContainText('image/jpeg');

    const thumb = page.locator('img[alt="highres.jpg"]');
    await expect(thumb).toBeVisible();
    const naturalDims = await thumb.evaluate((el: HTMLImageElement) => ({
      w: el.naturalWidth,
      h: el.naturalHeight,
    }));
    expect(Math.max(naturalDims.w, naturalDims.h)).toBe(2500);

    const outSizeMatch = /,\s*(\d+) B\)/.exec((await info.textContent()) ?? '');
    expect(outSizeMatch).not.toBeNull();
    expect(Number(outSizeMatch![1])).toBeLessThan(pngBuffer.length);
  });

  test('P17: 300 KB 800x600 JPEG stays under thresholds and passes through unmodified', async ({
    page,
  }) => {
    await seedAuthenticatedSession(page);
    await mockThreeBranches(page);

    await page.goto('/app/dev/shared-kit');

    const smallJpgBase64 = await page.evaluate(async () => {
      const canvas = document.createElement('canvas');
      canvas.width = 800;
      canvas.height = 600;
      const ctx = canvas.getContext('2d')!;
      const imgData = ctx.createImageData(800, 600);
      const data = imgData.data;
      let seed = 42;
      for (let i = 0; i < data.length; i += 4) {
        seed = (seed * 1664525 + 1013904223) >>> 0;
        data[i] = seed & 255;
        data[i + 1] = (seed >>> 8) & 255;
        data[i + 2] = (seed >>> 16) & 255;
        data[i + 3] = 255;
      }
      ctx.putImageData(imgData, 0, 0);
      const blob = await new Promise<Blob>((resolve) =>
        canvas.toBlob((b) => resolve(b!), 'image/jpeg', 0.8),
      );
      const buf = new Uint8Array(await blob.arrayBuffer());
      let bin = '';
      for (let i = 0; i < buf.length; i += 8192) {
        bin += String.fromCharCode(...buf.subarray(i, i + 8192));
      }
      return btoa(bin);
    });
    const jpgBuffer = Buffer.from(smallJpgBase64, 'base64');
    expect(jpgBuffer.length).toBeLessThan(2 * 1024 * 1024);

    await page.locator('input[type="file"]').first().setInputFiles({
      name: 'receipt.jpeg',
      mimeType: 'image/jpeg',
      buffer: jpgBuffer,
    });

    const info = page.getByTestId('picked-file-info');
    await expect(info).toContainText(`receipt.jpeg (image/jpeg, ${jpgBuffer.length} B)`);
  });
});
