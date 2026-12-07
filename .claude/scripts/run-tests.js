#!/usr/bin/env node
// Runs the test suites and prints a short summary table. Full logs go to .claude/results/<timestamp>/.
// Usage: node .claude/scripts/run-tests.js [--be] [--fe] [--e2e]     (no flags = all)
const { spawnSync } = require('child_process');
const fs = require('fs');
const path = require('path');

const root = path.resolve(__dirname, '..', '..');
const args = process.argv.slice(2);
const all = !args.some(a => ['--be', '--fe', '--e2e'].includes(a));
const want = f => all || args.includes(f);
const runDir = path.join(root, '.claude', 'results', new Date().toISOString().replace(/[:.]/g, '-'));
fs.mkdirSync(runDir, { recursive: true });
const win = process.platform === 'win32';
const rows = [];

function run(name, log, cwd, cmd, cmdArgs, summarise, extraEnv = {}) {
  const t0 = Date.now();
  const env = { ...process.env, ...extraEnv };
  const r = spawnSync(cmd, cmdArgs, { cwd, env, shell: win, encoding: 'utf8', maxBuffer: 64 * 1024 * 1024 });
  const out = (r.stdout || '') + (r.stderr || '');
  fs.writeFileSync(path.join(runDir, log), out);
  const secs = Math.round((Date.now() - t0) / 1000);
  rows.push([name, r.status === 0 ? 'PASS' : 'FAIL', summarise(out, r.status), `${secs}s`]);
  return out;
}
const skip = (name, why) => rows.push([name, 'SKIP', why, '-']);

if (want('--be')) {
  run('Backend verify', 'be.log', path.join(root, 'backend'), win ? path.join(root, 'backend', 'mvnw.cmd') : './mvnw', ['-B', 'verify'], out => {
    const t = [...out.matchAll(/Tests run: (\d+), Failures: (\d+), Errors: (\d+), Skipped: (\d+)\s*$/gm)].pop();
    const docker = /Could not find a valid Docker environment/.test(out) ? ' (Docker not running?)' : '';
    return t ? `${t[1]} tests, ${t[2]} failed, ${t[3]} errors, ${t[4]} skipped${docker}` : `see be.log${docker}`;
  });
}

const fe = path.join(root, 'frontend');
const hasFe = fs.existsSync(path.join(fe, 'package.json'));
if (want('--fe')) {
  if (!hasFe) skip('Frontend lint/build', 'frontend/ not created yet');
  else if (!fs.existsSync(path.join(fe, 'node_modules'))) skip('Frontend lint/build', 'run: cd frontend && npm ci');
  else {
    run('Frontend lint', 'fe-lint.log', fe, 'npm', ['run', 'lint'], o => (o.match(/(\d+) problems?/) || ['', '0'])[0] || 'clean');
    run('Frontend unit', 'fe-unit.log', fe, 'npm', ['run', 'test'], o => {
      const plain = o.replace(/\x1b\[[0-9;]*m/g, '');
      const t = /^\s*Tests\s+(.+)$/m.exec(plain);
      return t ? `Tests ${t[1].trim()}` : 'see fe-unit.log';
    }, { FORCE_COLOR: '0' });
    // Same value as CI (pr-checks.yml): the Vite build refuses to run without it (spec T-00 rule 14).
    run('Frontend build', 'fe-build.log', fe, 'npm', ['run', 'build'], o => (/built in [\d.]+m?s/.exec(o) || ['see fe-build.log'])[0],
      { VITE_API_BASE_URL: process.env.VITE_API_BASE_URL || 'http://localhost:8080/api' });
  }
}
if (want('--e2e')) {
  if (!hasFe || !fs.existsSync(path.join(fe, 'playwright.config.ts'))) skip('Playwright e2e', 'not set up yet');
  else run('Playwright e2e', 'e2e.log', fe, 'npx', ['playwright', 'test', '--reporter=line'], o => {
    const p = /(\d+) passed/.exec(o), f = /(\d+) failed/.exec(o);
    return `${p ? p[1] : 0} passed, ${f ? f[1] : 0} failed`;
  });
}

const w = [0, 1, 2, 3].map(i => Math.max(...[['Suite', 'Result', 'Detail', 'Time'], ...rows].map(r => String(r[i]).length)));
const line = r => '| ' + r.map((c, i) => String(c).padEnd(w[i])).join(' | ') + ' |';
console.log([line(['Suite', 'Result', 'Detail', 'Time']), '|' + w.map(n => '-'.repeat(n + 2)).join('|') + '|', ...rows.map(line)].join('\n'));
console.log(`Logs: ${path.relative(root, runDir)}`);
process.exit(rows.some(r => r[1] === 'FAIL') ? 1 : 0);
