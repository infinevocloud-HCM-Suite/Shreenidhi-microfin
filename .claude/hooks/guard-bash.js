// PreToolUse(Bash|PowerShell): stop commands that break the branch / secret / DB rules in CLAUDE.md.
const { readInput, block, git } = require('./_lib');

const cmd = ((readInput().tool_input || {}).command || '').replace(/\s+/g, ' ');
const PROTECTED = ['main', 'master', 'develop'];
const currentBranch = () => git('rev-parse --abbrev-ref HEAD');

// Merging and pushing to protected branches is allowed only after the owner confirms in the session
// (CLAUDE.md, Branches). Claude marks that confirmation by prefixing the command with OWNER_OK=1.
const ownerOk = /^(\S+\s*&&\s*)?OWNER_OK=1\s/.test(cmd) || /\bOWNER_OK=1\s+(gh|git)\b/.test(cmd);

if (/\bgh pr merge\b/.test(cmd) && !ownerOk) block('merging needs the owner\'s confirmation in the session; then prefix the command with OWNER_OK=1.');

if (/\bgit push\b/.test(cmd)) {
  if (/(--force\b|--force-with-lease|\s-f\b|\s\+\S)/.test(cmd)) block('force-push is not allowed.');
  for (const b of PROTECTED) {
    if (new RegExp(`\\bgit push\\b.*(\\s|:)${b}(\\s|$)`).test(cmd) && !ownerOk) {
      block(`push to "${b}" needs the owner's confirmation in the session; then prefix the command with OWNER_OK=1. Normal work: push feature/T-xx-* and open a PR to develop.`);
    }
  }
  const cur = currentBranch();
  if (cur && PROTECTED.includes(cur) && !/\bfeature\//.test(cmd) && !ownerOk) block(`you are on "${cur}"; push only feature branches.`);
}

if (/\bgit commit\b/.test(cmd)) {
  const cur = currentBranch();
  if (cur && PROTECTED.includes(cur)) block(`do not commit on "${cur}"; create feature/T-xx-<slug> from origin/develop.`);
  if (/--no-verify\b/.test(cmd)) block('--no-verify is not allowed.');
}

if (/\bgh pr create\b/.test(cmd) && !/--base[ =]develop\b/.test(cmd)) block('PRs must target develop (--base develop).');
if (/ddl-auto[=: ]+(update|create)/.test(cmd)) block('ddl-auto stays validate; use a Flyway migration.');
if (/\b(cat|type|more|less|head|tail|Get-Content|gc|sed|awk|grep)\b[^|;&]*\.env(\.\w+)?(\s|$|["'])/i.test(cmd)
    && !/\.env\.example/.test(cmd)) {
  block('.env files hold secrets; do not read them.');
}
if (/profiles(\.active)?=\S*(prod|nonprod|uat)/.test(cmd)) block('never run against remote profiles; use dev + the local DB.');

process.exit(0);
