import { execFileSync } from 'node:child_process';
import { mkdtempSync, readFileSync, rmSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { fileURLToPath } from 'node:url';
import path from 'node:path';
import { expect, test, type Page } from '@playwright/test';

// T-30 — release pipeline frontend pieces (spec §11 P1–P7).

const SESSION_STORAGE_KEY = 'sn.session';
const WEB_WITH_LINK = 'http://127.0.0.1:5174';

const PROBLEM_426 = {
  type: 'about:blank',
  status: 426,
  title: 'App update required',
  code: 'APP_UPDATE_REQUIRED',
  detail: 'This app version is no longer supported.',
  minVersionCode: 1042,
  downloadUrl: 'https://web.example.test/downloads/shreenidhi-finance.apk',
  requestId: 'e2e-426',
};

async function seedSession(page: Page) {
  await page.addInitScript(
    ([key, value]) => {
      // seed once: this script runs again on every navigation, and P5 asserts the app removed the key
      if (!window.localStorage.getItem('e2e-seeded')) {
        window.localStorage.setItem('e2e-seeded', '1');
        window.localStorage.setItem(key as string, JSON.stringify(value));
      }
    },
    [
      SESSION_STORAGE_KEY,
      {
        status: 'authenticated',
        accessToken: 'test-token',
        refreshToken: 'refresh-token',
        user: {
          id: 7,
          username: 'asha.k',
          displayName: 'Asha K',
          workspaces: ['BUSINESS'],
          branchIds: [3],
        },
        workspace: 'BUSINESS',
        actions: ['home.view'],
      },
    ] as const,
  );
}

test.describe('web build (P1, P2)', () => {

  test('P1: login page with VITE_SHOW_APK_LINK=1 shows the download link', async ({ page }, testInfo) => {
    test.skip(testInfo.project.name !== 'chromium', 'web flavors run in chromium');
    await page.goto(`${WEB_WITH_LINK}/login`);
    const link = page.getByRole('link', { name: 'Download the Android app' });
    await expect(link).toBeVisible();
    await expect(link).toHaveAttribute('href', '/downloads/shreenidhi-finance.apk');
  });

  test('P2: login page without the flag has no download link', async ({ page }, testInfo) => {
    test.skip(testInfo.project.name !== 'chromium', 'web flavors run in chromium');
    await page.goto('/login');
    await expect(page.getByRole('button', { name: 'Sign in' })).toBeVisible();
    await expect(page.getByRole('link', { name: 'Download the Android app' })).toHaveCount(0);
  });
});

test.describe('app build (P3–P5)', () => {

  test('P3: login request carries X-Client APP and X-App-Version; no download link', async ({ page }, testInfo) => {
    test.skip(testInfo.project.name !== 'app', 'app flavor runs in the app project');
    let clientHeader: string | undefined;
    let versionHeader: string | undefined;
    await page.route('**/api/auth/login', async (route) => {
      clientHeader = route.request().headers()['x-client'];
      versionHeader = route.request().headers()['x-app-version'];
      await route.fulfill({
        status: 401,
        contentType: 'application/problem+json',
        body: JSON.stringify({
          type: 'about:blank',
          status: 401,
          title: 'Unauthorized',
          code: 'BAD_CREDENTIALS',
          detail: 'Wrong user name or password.',
          requestId: 'e2e-401',
        }),
      });
    });
    await page.goto('/login');
    await expect(page.getByRole('link', { name: 'Download the Android app' })).toHaveCount(0);
    await page.getByLabel(/user name or email/i).fill('asha.k');
    await page.getByLabel(/^password/i).fill('secret-pass-1');
    await page.getByRole('button', { name: 'Sign in' }).click();
    await expect.poll(() => clientHeader).toBe('APP');
    expect(versionHeader).toBe('1042');
  });

  test('P4: 426 on login routes to /update-required with the download button, no session', async ({ page }, testInfo) => {
    test.skip(testInfo.project.name !== 'app', 'app flavor runs in the app project');
    await page.route('**/api/auth/login', (route) =>
      route.fulfill({
        status: 426,
        contentType: 'application/problem+json',
        body: JSON.stringify(PROBLEM_426),
      }),
    );
    await page.goto('/login');
    await page.getByLabel(/user name or email/i).fill('asha.k');
    await page.getByLabel(/^password/i).fill('secret-pass-1');
    await page.getByRole('button', { name: 'Sign in' }).click();
    await page.waitForURL('**/update-required');
    await expect(page.getByRole('heading', { name: 'Update required' })).toBeVisible();
    const button = page.getByRole('link', { name: 'Download the update' });
    await expect(button).toBeVisible();
    await expect(button).toHaveAttribute('href', PROBLEM_426.downloadUrl);
    const stored = await page.evaluate((key) => window.localStorage.getItem(key), SESSION_STORAGE_KEY);
    expect(stored).toBeNull();
  });

  test('P5: a later 426 clears the session and shows /update-required', async ({ page }, testInfo) => {
    test.skip(testInfo.project.name !== 'app', 'app flavor runs in the app project');
    await seedSession(page);
    await page.route('**/api/me/menu', (route) =>
      route.fulfill({
        status: 426,
        contentType: 'application/problem+json',
        body: JSON.stringify(PROBLEM_426),
      }),
    );
    await page.goto('/app/home');
    await page.waitForURL('**/update-required');
    await expect(page.getByRole('heading', { name: 'Update required' })).toBeVisible();
    const stored = await page.evaluate((key) => window.localStorage.getItem(key), SESSION_STORAGE_KEY);
    expect(stored).toBeNull();
  });
});

test.describe('build scripts (P6, P7)', () => {

  const frontendRoot = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..');

  test('P6: version-file.mjs and swa-config.mjs render the release files', async ({ browserName }, testInfo) => {
    test.skip(Boolean(browserName) && testInfo.project.name !== 'chromium', 'node-side checks run once');
    const work = mkdtempSync(path.join(tmpdir(), 'sn-p6-'));
    const dist = path.join(work, 'dist');
    execFileSync(
      'node',
      [path.join(frontendRoot, 'scripts', 'swa-config.mjs'), dist],
      {
        cwd: work,
        env: { ...process.env, SWA_CONFIG: '1', SWA_API_ORIGIN: 'https://api.example.test' },
        stdio: 'pipe',
      },
    );
    execFileSync('node', [path.join(frontendRoot, 'scripts', 'version-file.mjs')], {
      cwd: work,
      env: { ...process.env, SN_VERSION: 'abc123' },
      stdio: 'pipe',
    });

    const version = JSON.parse(readFileSync(path.join(dist, 'version.json'), 'utf8'));
    expect(version.version).toBe('abc123');
    expect(typeof version.builtAt).toBe('string');

    const swa = JSON.parse(readFileSync(path.join(dist, 'staticwebapp.config.json'), 'utf8'));
    expect(swa.navigationFallback.exclude).toEqual(
      expect.arrayContaining(['/downloads/*', '/version.json']),
    );
    expect(swa.mimeTypes['.apk']).toBe('application/vnd.android.package-archive');
    const downloads = swa.routes.find((r: { route: string }) => r.route === '/downloads/*');
    expect(downloads.headers['Cache-Control']).toBe('no-cache');
    expect(downloads.headers['Content-Disposition']).toBe('attachment');
    const versionRoute = swa.routes.find((r: { route: string }) => r.route === '/version.json');
    expect(versionRoute.headers['Cache-Control']).toBe('no-cache');
    rmSync(work, { recursive: true, force: true });
  });

  test('P7: app build without VITE_APP_VERSION_CODE fails naming the variable', async ({ browserName }, testInfo) => {
    test.skip(Boolean(browserName) && testInfo.project.name !== 'chromium', 'node-side checks run once');
    const out = mkdtempSync(path.join(tmpdir(), 'sn-p7-'));
    let failed = false;
    let message = '';
    try {
      execFileSync('npx', ['vite', 'build', '--outDir', out], {
        cwd: frontendRoot,
        shell: process.platform === 'win32',
        env: {
          ...process.env,
          VITE_API_BASE_URL: 'https://api.example.test/api',
          VITE_CLIENT_KIND: 'APP',
          VITE_APP_VERSION_CODE: '',
        },
        stdio: 'pipe',
      });
    } catch (err) {
      failed = true;
      const e = err as { stderr?: Buffer; stdout?: Buffer; message?: string };
      message = `${e.stderr?.toString() ?? ''}${e.stdout?.toString() ?? ''}${e.message ?? ''}`;
    }
    expect(failed).toBe(true);
    expect(message).toContain('VITE_APP_VERSION_CODE');
    rmSync(out, { recursive: true, force: true });
  });
});
