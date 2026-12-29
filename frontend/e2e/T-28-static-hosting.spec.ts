import { execFileSync, spawnSync } from 'node:child_process';
import fs from 'node:fs';
import http from 'node:http';
import os from 'node:os';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { expect, test } from '@playwright/test';

const thisDir = path.dirname(fileURLToPath(import.meta.url));
const frontendRoot = path.resolve(thisDir, '..');
const swaScript = path.join(frontendRoot, 'scripts', 'swa-config.mjs');

const MIME_TYPES = new Map([
  ['.html', 'text/html; charset=utf-8'],
  ['.js', 'application/javascript; charset=utf-8'],
  ['.css', 'text/css; charset=utf-8'],
  ['.svg', 'image/svg+xml'],
  ['.png', 'image/png'],
  ['.ico', 'image/x-icon'],
  ['.woff', 'font/woff'],
  ['.woff2', 'font/woff2'],
  ['.json', 'application/json; charset=utf-8'],
]);

test.describe('T-28 Static Web App hosting config', () => {
  test('P1: generates staticwebapp.config.json with SPA fallback, cache headers, and CSP', () => {
    const tempDist = fs.mkdtempSync(path.join(os.tmpdir(), 'sn-swa-p1-'));
    try {
      execFileSync(process.execPath, [swaScript, tempDist], {
        env: { ...process.env, SWA_API_ORIGIN: 'https://api.example.test' },
      });

      const cfgPath = path.join(tempDist, 'staticwebapp.config.json');
      expect(fs.existsSync(cfgPath)).toBe(true);
      const cfg = JSON.parse(fs.readFileSync(cfgPath, 'utf8'));

      expect(cfg.navigationFallback.rewrite).toBe('/index.html');
      expect(cfg.navigationFallback.exclude).toContain('/assets/*');

      const indexRoute = cfg.routes.find((r: { route: string }) => r.route === '/index.html');
      const assetsRoute = cfg.routes.find((r: { route: string }) => r.route === '/assets/*');
      expect(indexRoute?.headers['Cache-Control']).toBe('no-cache');
      expect(assetsRoute?.headers['Cache-Control']).toBe('public, max-age=31536000, immutable');

      expect(cfg.globalHeaders['Strict-Transport-Security']).toContain('max-age=31536000');
      expect(cfg.globalHeaders['X-Content-Type-Options']).toBe('nosniff');
      expect(cfg.globalHeaders['Referrer-Policy']).toBe('same-origin');
      expect(cfg.globalHeaders['Content-Security-Policy']).toContain(
        "connect-src 'self' https://api.example.test",
      );
    } finally {
      fs.rmSync(tempDist, { recursive: true, force: true });
    }
  });

  test('P2: exits non-zero naming SWA_API_ORIGIN when SWA_CONFIG=1 and origin is unset', () => {
    const tempDist = fs.mkdtempSync(path.join(os.tmpdir(), 'sn-swa-p2-'));
    try {
      const env: NodeJS.ProcessEnv = { ...process.env, SWA_CONFIG: '1' };
      delete env.SWA_API_ORIGIN;

      const result = spawnSync(process.execPath, [swaScript, tempDist], {
        env,
        encoding: 'utf8',
      });

      expect(result.status).not.toBe(0);
      expect(`${result.stdout}${result.stderr}`).toContain('SWA_API_ORIGIN');
      expect(fs.existsSync(path.join(tempDist, 'staticwebapp.config.json'))).toBe(false);
    } finally {
      fs.rmSync(tempDist, { recursive: true, force: true });
    }
  });

  test('P3: built dist loads under the template CSP with zero console CSP violations', async ({
    page,
  }) => {
    const tempDist = fs.mkdtempSync(path.join(os.tmpdir(), 'sn-swa-p3-'));
    let server: http.Server | null = null;
    try {
      execFileSync(
        process.execPath,
        [path.join(frontendRoot, 'node_modules', 'vite', 'bin', 'vite.js'), 'build', '--outDir', tempDist],
        {
          cwd: frontendRoot,
          env: { ...process.env, VITE_API_BASE_URL: 'https://api.example.test/api' },
        },
      );
      execFileSync(process.execPath, [swaScript, tempDist], {
        env: { ...process.env, SWA_CONFIG: '1', SWA_API_ORIGIN: 'https://api.example.test' },
      });

      const cfg = JSON.parse(
        fs.readFileSync(path.join(tempDist, 'staticwebapp.config.json'), 'utf8'),
      );
      const csp = cfg.globalHeaders['Content-Security-Policy'];

      server = http.createServer((req, res) => {
        const reqPath = (req.url ?? '/').split('?')[0];
        let filePath = path.join(tempDist, reqPath === '/' ? 'index.html' : reqPath);
        if (!fs.existsSync(filePath) || fs.statSync(filePath).isDirectory()) {
          filePath = path.join(tempDist, 'index.html');
        }
        const ext = path.extname(filePath);
        res.writeHead(200, {
          'Content-Type': MIME_TYPES.get(ext) ?? 'application/octet-stream',
          'Content-Security-Policy': csp,
          'X-Content-Type-Options': cfg.globalHeaders['X-Content-Type-Options'],
          'Referrer-Policy': cfg.globalHeaders['Referrer-Policy'],
        });
        fs.createReadStream(filePath).pipe(res);
      });

      await new Promise<void>((resolve) => server!.listen(0, '127.0.0.1', () => resolve()));
      const addr = server.address();
      if (!addr || typeof addr === 'string') {
        throw new Error('Unexpected server address');
      }

      const cspViolations: string[] = [];
      const pageErrors: string[] = [];
      page.on('console', (msg) => {
        if (msg.type() === 'error') {
          cspViolations.push(msg.text());
        }
      });
      page.on('pageerror', (err) => pageErrors.push(err.message));

      await page.goto(`http://127.0.0.1:${addr.port}/`);
      await expect(page.getByRole('link', { name: 'Login' })).toBeVisible();
      await page.getByRole('link', { name: 'Login' }).click();
      await expect(page.getByRole('heading', { name: 'Sign in' })).toBeVisible();
      expect(cspViolations).toEqual([]);
      expect(pageErrors).toEqual([]);
    } finally {
      await new Promise<void>((resolve) => (server ? server.close(() => resolve()) : resolve()));
      fs.rmSync(tempDist, { recursive: true, force: true });
    }
  });
});
