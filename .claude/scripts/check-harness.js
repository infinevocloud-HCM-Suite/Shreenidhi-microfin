#!/usr/bin/env node
// Cross-tool harness self-check (works in Claude Code, Antigravity, Cursor, CI).
// Audits branch changes against origin/develop (or --base <ref>) for the silent-failure patterns caught in review.
// Usage: node .claude/scripts/check-harness.js [--base origin/develop]
const { execSync } = require('child_process');
const fs = require('fs');
const path = require('path');

const args = process.argv.slice(2);
const baseIdx = args.indexOf('--base');
const baseRef = baseIdx >= 0 && args[baseIdx + 1] ? args[baseIdx + 1] : 'origin/develop';
const root = path.resolve(__dirname, '..', '..');

function git(cmd) {
  try {
    return execSync(`git ${cmd}`, { cwd: root, stdio: ['ignore', 'pipe', 'ignore'] }).toString().trim();
  } catch {
    return '';
  }
}

function resolveBase() {
  if (git(`rev-parse --verify ${baseRef}`)) return baseRef;
  if (git('rev-parse --verify HEAD~1')) return 'HEAD~1';
  return '';
}

const base = resolveBase();
const changedSet = new Set();
for (const cmd of [
  base ? `diff --name-only --diff-filter=AM ${base}` : '',
  'diff --name-only --diff-filter=AM',
  'diff --cached --name-only --diff-filter=AM',
  'ls-files --others --exclude-standard'
]) {
  if (!cmd) continue;
  for (const line of git(cmd).split(/\r?\n/)) {
    if (line.trim()) changedSet.add(line.trim().replace(/\\/g, '/'));
  }
}

const SELF_IGNORE = new Set([
  '.claude/scripts/check-harness.js',
  '.claude/hooks/warn-code.js'
]);

const findings = [];
const warn = (file, line, msg) => findings.push(`${file}:${line}: ${msg}`);

for (const rel of [...changedSet].sort()) {
  if (SELF_IGNORE.has(rel) || rel.startsWith('.claude/results/')) continue;
  const full = path.join(root, rel);
  if (!fs.existsSync(full) || !fs.statSync(full).isFile()) continue;
  const text = fs.readFileSync(full, 'utf8');
  const lines = text.split(/\r?\n/);

  // 1. SQL files and DB init scripts: no hardcoded user passwords, no WITH GRANT OPTION, no blanket INSERT on sn_core.*
  //    (a GRANT OPTION line is accepted only when it or the line above carries an "owner-approved" marker)
  if (/\.sql$/i.test(rel) || /^infra\/mysql-init\/.+\.sh$/.test(rel)) {
    lines.forEach((l, i) => {
      if (/^\s*(--|#)/.test(l)) return;
      // a '${VAR}' value is read from the environment at init time, not a literal password
      if (/\bIDENTIFIED\s+BY\s+'(?!\$\{)[^']*'/i.test(l)) {
        warn(rel, i + 1, 'hardcoded password in SQL (CLAUDE.md rule 8); supply via env vars in init script');
      }
      if (/\bWITH\s+GRANT\s+OPTION\b/i.test(l)) {
        const approved = /owner-approved/i.test(l) || (i > 0 && /owner-approved/i.test(lines[i - 1]));
        if (!approved) warn(rel, i + 1, 'WITH GRANT OPTION requires explicit owner approval in the spec (mark the line "owner-approved T-xx")');
      }
      if (/\bGRANT\s+[^;]*\bINSERT\b[^;]*\bON\s+sn_core\.\*/i.test(l)) {
        warn(rel, i + 1, 'schema-wide INSERT on sn_core.* lets the grantee insert into sn_core.flyway_schema_history');
      }
    });
  }

  // 2. Java main files: @Table(schema=...), fail-open denylist grants, silent SQL catches, hardcoded 'sn_app', array masking gaps
  if (/^backend\/src\/main\/java\/.+\.java$/.test(rel)) {
    lines.forEach((l, i) => {
      if (/^\s*(\/\/|\*|\/\*)/.test(l)) return;
      if (/@Table\s*\([^)]*\bschema\s*=/.test(l)) {
        warn(rel, i + 1, '@Table must use catalog = "...", never schema = "..." (Hibernate MySQL X1)');
      }
      if (/\bGRANT\s+[^"]*ON\b/i.test(l) && /'sn_app'@/.test(l)) {
        warn(rel, i + 1, "hardcoded grantee 'sn_app'@'%' in Java; read grantee/user from configuration");
      }
    });
    if (/information_schema\.tables/i.test(text) && /\bNOT\s*\(/i.test(text) && /\bGRANT\b/i.test(text)) {
      warn(rel, 1, 'grant SQL uses a denylist (NOT (...)) over information_schema.tables; use an explicit allowlist so future tables stay protected');
    }
    const silentCatch = /catch\s*\(\s*SQLException\b[^)]*\)\s*\{([\s\S]*?)\}/g;
    let m;
    while ((m = silentCatch.exec(text)) !== null) {
      const body = m[1];
      if (/\breturn\b/.test(body) && !/\b(log|logger|LOG)\b/i.test(body) && !/\bthrow\b/.test(body)) {
        const lineNo = text.slice(0, m.index).split(/\r?\n/).length;
        warn(rel, lineNo, 'SQLException catch returns silently without logging or throwing');
      }
    }
    if (/SENSITIVE_KEY|maskTree|maskNode/.test(text) && /\bObjectNode\b/.test(text) && /\bArrayNode\b/.test(text)) {
      // Check if an ArrayNode is only recursed into, missing array-of-scalars masking under a sensitive key
      if (/SENSITIVE_KEY\.matcher\([^)]+\)\.matches\(\)\s*&&\s*\(child\.isString\(\)/.test(text)) {
        warn(rel, 1, 'sensitive-key JSON masking checks scalar string/number only and skips ArrayNode elements (e.g. {"phones":["..."]})');
      }
    }
  }

  // 3. Java test files: hardcoded passwords, Testcontainers root-only, unsafe sn_core.state cleanup order
  if (/^backend\/src\/test\/java\/.+\.java$/.test(rel)) {
    lines.forEach((l, i) => {
      if (/^\s*(\/\/|\*|\/\*)/.test(l)) return;
      if (/["']change-me-[^"']*["']/.test(l)) {
        warn(rel, i + 1, 'hardcoded placeholder password in test (CLAUDE.md rule 8); read from config/env/container');
      }
      if (/new\s+DriverManagerDataSource\s*\([^;]+,\s*"[^"]+"\s*,\s*"[^"]+"/.test(l)) {
        warn(rel, i + 1, 'hardcoded username/password literal in DriverManagerDataSource; inject from env/property/container');
      }
    });
    if (/TestcontainersConfiguration\.java$/.test(rel) && /\.withUsername\s*\(\s*"root"\s*\)/.test(text)
        && !/\b(sn_app|sn_migrate|FLYWAY_USER|DB_USER)\b/.test(text)) {
      warn(rel, 1, 'TestcontainersConfiguration runs everything as root; configure sn_migrate / sn_app separation');
    }
    if (/DELETE\s+FROM\s+sn_core\.state\b/i.test(text)) {
      const missing = ['number_sequence', 'branch', 'region'].filter(t => !new RegExp(`DELETE\\s+FROM\\s+sn_core\\.${t}\\b`, 'i').test(text));
      if (missing.length) {
        warn(rel, 1, `deletes sn_core.state without first deleting child FK tables (${missing.join(', ')}) — fails if run out of order`);
      }
    }
  }

  // 4. Config / .env.example / developer-setup sync
  if (/^backend\/src\/main\/resources\/application.*\.yml$/.test(rel)) {
    lines.forEach((l, i) => {
      if (/\$\{(FLYWAY_USER|FLYWAY_PASSWORD):\$?\{?spring\.datasource\./.test(l)) {
        warn(rel, i + 1, 'silent fallback on FLYWAY_USER/FLYWAY_PASSWORD hides missing migration credentials at startup');
      }
    });
  }
}

// 5. Diff-only checks on .env.example (new lines must not set non-empty values for secret/user vars) and developer-setup.md
if (base) {
  const envDiff = git(`diff -U0 ${base} -- .env.example`);
  if (envDiff) {
    envDiff.split(/\r?\n/).forEach(l => {
      if (/^\+(?!\+\+)(FLYWAY_[A-Z0-9_]+|[A-Z0-9_]*(PASSWORD|SECRET)[A-Z0-9_]*)=.+/.test(l)) {
        warn('.env.example', 1, `new variable must have an empty value (name only): ${l.slice(1)}`);
      }
    });
  }
  const touchesFlywayCreds = [...changedSet].some(f => f === '.env.example' || /application.*\.yml$/.test(f))
    && /FLYWAY_USER|sn_migrate/.test(git(`diff ${base} -- backend/src/main/resources .env.example`));
  if (touchesFlywayCreds && !changedSet.has('docs/developer-setup.md')) {
    warn('docs/developer-setup.md', 1, 'branch changes DB users / FLYWAY_* env vars without updating docs/developer-setup.md');
  }
}

if (findings.length) {
  console.error(`HARNESS CHECK FAILED (${findings.length} finding${findings.length === 1 ? '' : 's'}):`);
  findings.forEach(f => console.error(' - ' + f));
  process.exit(1);
}
console.log('HARNESS CHECK PASS (0 findings).');
