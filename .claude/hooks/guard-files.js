// PreToolUse(Edit|Write): protect the legacy reference, secrets, and Flyway migrations already on develop.
const path = require('path');
const fs = require('fs');
const { readInput, block, repoRoot, git, norm } = require('./_lib');

const input = readInput().tool_input || {};
const file = input.file_path || input.notebook_path || '';
if (!file) process.exit(0);
const p = norm(file);

if (/shreenidhi-microfin-(bend|fend)\//.test(p) || p.includes('/shreenidhi-finance/') || p.includes('/shreenidhi-legacy-ref/')) {
  block('the legacy app is reference only; never edit it (CLAUDE.md rule 1).');
}
if (/\/\.env(\.[^/]*)?$/.test(p) && !p.endsWith('.env.example')) block('.env files hold secrets; edit .env.example instead.');
if (p.includes('/.shreenidhi-db/')) block('the DB credential folder is human-managed.');

const m = p.match(/backend\/src\/main\/resources\/db\/migration\/.+\.sql$/);
if (m && fs.existsSync(file)) {
  const rel = path.relative(repoRoot(), path.resolve(file)).replace(/\\/g, '/');
  if (git(`cat-file -e origin/develop:${rel}`) !== null) {
    block(`${rel} is already on develop; never edit it. Add a new V<n>__T-xx_<desc>.sql instead.`);
  }
}
process.exit(0);
