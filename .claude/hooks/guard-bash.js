// PreToolUse(Bash|PowerShell): stop commands that break the branch / secret / DB rules in CLAUDE.md.
const { readInput, block, git } = require('./_lib');

const input = readInput();
const cmd = ((input.tool_input || {}).command || '').replace(/\s+/g, ' ');
const PROTECTED = ['main', 'master', 'develop'];

// The branch that matters is the one of the folder the command runs in (a worktree can be on a feature branch
// while the project folder is on develop): `git -C <dir>`, else a leading `cd <dir> &&`, else the session cwd.
// A folder that is not a git checkout is skipped; the last resort is the project folder (strict).
const toNativePath = p => (process.platform === 'win32' ? p.replace(/^\/([a-zA-Z])\//, '$1:/') : p);
function explicitDir(sub) {
  const q = '(?:"([^"]+)"|\'([^\']+)\'|(\\S+))';
  // -C counts only when it is attached to the sub-command being checked (not text inside a message)
  const m = new RegExp(`\\bgit\\s+-C\\s+${q}\\s+${sub}\\b`).exec(cmd) || new RegExp(`^\\s*cd\\s+${q}\\s*(?:&&|;)`).exec(cmd);
  return m ? toNativePath(m[1] || m[2] || m[3]) : undefined;
}
const branchIn = dir => (dir ? git('rev-parse --abbrev-ref HEAD', dir) : null);
const currentBranch = sub =>
  branchIn(explicitDir(sub)) || branchIn(input.cwd && toNativePath(input.cwd)) || git('rev-parse --abbrev-ref HEAD');

// Merging and pushing to protected branches is allowed only after the owner confirms in the session
// (CLAUDE.md, Branches). Claude marks that confirmation by prefixing the command with OWNER_OK=1.
const ownerOk = /^(\S+\s*&&\s*)?OWNER_OK=1\s/.test(cmd) || /\bOWNER_OK=1\s+(gh|git)\b/.test(cmd);

if (/\bgh pr merge\b/.test(cmd) && !ownerOk) block('merging needs the owner\'s confirmation in the session; then prefix the command with OWNER_OK=1.');

// `git <sub>` also in the form `git -C <dir> <sub>`, so -C cannot slip past the rules below.
const GIT = '\\bgit\\s+(?:-C\\s+(?:"[^"]+"|\'[^\']+\'|\\S+)\\s+)?';
const gitSub = sub => new RegExp(`${GIT}${sub}\\b`);

if (gitSub('push').test(cmd)) {
  if (/(--force\b|--force-with-lease|\s-f\b|\s\+\S)/.test(cmd)) block('force-push is not allowed.');
  for (const b of PROTECTED) {
    if (new RegExp(`${GIT}push\\b.*(\\s|:)${b}(\\s|$)`).test(cmd) && !ownerOk) {
      block(`push to "${b}" needs the owner's confirmation in the session; then prefix the command with OWNER_OK=1. Normal work: push feature/T-xx-* and open a PR to develop.`);
    }
  }
  const cur = currentBranch('push');
  if (cur && PROTECTED.includes(cur) && !/\bfeature\//.test(cmd) && !ownerOk) block(`you are on "${cur}"; push only feature branches.`);
}

if (gitSub('commit').test(cmd)) {
  const cur = currentBranch('commit');
  if (cur && PROTECTED.includes(cur)) block(`do not commit on "${cur}"; create feature/T-xx-<slug> from origin/develop.`);
  if (/--no-verify\b/.test(cmd)) block('--no-verify is not allowed.');
}

if (/\bgh pr create\b/.test(cmd) && !/--base[ =]develop\b/.test(cmd)) block('PRs must target develop (--base develop).');
if (/ddl-auto[=: ]+(update|create)/.test(cmd)) block('ddl-auto stays validate; use a Flyway migration.');
for (const seg of cmd.split(/[|;&]+/)) {
  if (/\b(cat|type|more|less|head|tail|Get-Content|gc|sed|awk|grep)\b[^|;&]*\.env(\.\w+)?(\s|$|["'])/i.test(seg)
      && !/\.env\.example/.test(seg)) {
    block('.env files hold secrets; do not read them.');
  }
}
if (/profiles(\.active)?=\S*(prod|nonprod|uat)/.test(cmd)) block('never run against remote profiles; use dev + the local DB.');

process.exit(0);
