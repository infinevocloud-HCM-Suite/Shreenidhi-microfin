'use strict';

// Antigravity PreToolUse guard hook.
// Working directory is `.agents/` (where hooks.json resides).
// Must ALWAYS exit 0 and print valid camelCase JSON on stdout.

const fs = require('fs');
const path = require('path');
const { execSync } = require('child_process');

function reply(obj) {
  process.stdout.write(JSON.stringify(obj) + '\n');
  process.exit(0);
}

function allow() {
  reply({ decision: 'allow' });
}

function deny(reason) {
  reply({ decision: 'deny', reason });
}

function isProtectedEnvPath(targetPath) {
  if (!targetPath || typeof targetPath !== 'string') return false;
  const norm = targetPath.trim().replace(/\\/g, '/');
  const base = path.posix.basename(norm);
  if (/^\.env\.example$/i.test(base)) return false;
  return /^\.env(\..+)?$/i.test(base);
}

function stripQuotedCommitMessages(cmd) {
  // Strip commit message text on `git commit` so commit descriptions mentioning flags are not blocked.
  if (!/\bgit\b(?:\s+-C\s+(?:"[^"]+"|'[^']+'|\S+))*\s+commit\b/i.test(cmd)) {
    return cmd;
  }
  return cmd.replace(/(^|\s)(-m|--message)(?:=|\s+)("(?:\\.|[^"\\])*"|'[^']*')/g, '$1$2 <msg>');
}

function currentBranch(cwd) {
  try {
    return execSync('git rev-parse --abbrev-ref HEAD', {
      cwd: cwd || process.cwd(),
      stdio: ['ignore', 'pipe', 'ignore']
    })
      .toString()
      .trim();
  } catch {
    return '';
  }
}

function checkShellCommand(rawCmd, cwd) {
  const cmd = rawCmd.replace(/\s+/g, ' ').trim();
  if (!cmd) return null;
  const scrubbed = stripQuotedCommitMessages(cmd);

  if (/\breset\s+--hard\b/i.test(scrubbed)) {
    return 'Blocked by .agents/hooks.json: "reset --hard" is prohibited.';
  }

  if (/(--force\b|--force-with-lease\b)/i.test(scrubbed)) {
    return 'Blocked by .agents/hooks.json: "--force" is prohibited.';
  }

  if (/\bgh\s+pr\b/i.test(scrubbed)) {
    return 'Blocked by .agents/hooks.json: Antigravity agents never open, view, or merge PRs ("gh pr" is disabled).';
  }

  const gitPushPattern = /\bgit\b(?:\s+-C\s+(?:"[^"]+"|'[^']+'|\S+))*\s+push\b([^;&|\n]*)/gi;
  let m;
  while ((m = gitPushPattern.exec(scrubbed)) !== null) {
    const pushArgs = m[1] || '';
    if (/(^|\s)(-f|--force\b|--force-with-lease\b)(\s|$)/i.test(pushArgs)) {
      return 'Blocked by .agents/hooks.json: force-pushing is prohibited.';
    }
    if (/(^|\s|:|\/)(refs\/heads\/)?(main|master|develop)(\s|$)/i.test(pushArgs) || /\s\+\S+/.test(pushArgs)) {
      return 'Blocked by .agents/hooks.json: pushing to protected branch (main/master/develop) is prohibited; push only feature/T-xx-<slug>.';
    }
    const hasExplicitSafeBranch = /\b(feature|harness|spec)\/\S+/i.test(pushArgs);
    const branch = currentBranch(cwd);
    if (!hasExplicitSafeBranch && /^(main|master|develop)$/i.test(branch)) {
      return `Blocked by .agents/hooks.json: current branch is "${branch}"; push only feature/T-xx-<slug>.`;
    }
  }

  // Block shell reads of .env or .env.* (allowing .env.example and docker compose --env-file .env)
  const sanitizedForEnvRead = scrubbed.replace(/--env-file(?:=|\s+)(?:"[^"]+"|'[^']+'|\S+)/gi, '');
  const envMatches = [...sanitizedForEnvRead.matchAll(/(?:^|[\s"'=:/\\<])(\.env(?:\.[A-Za-z0-9_-]+)?)(?=$|[\s"'|;&>,)])/gi)]
    .map(match => match[1])
    .filter(token => !/^\.env\.example$/i.test(token));
  if (
    envMatches.length > 0 &&
    /\b(cat|type|more|less|head|tail|nl|sed|awk|grep|rg|findstr|Select-String|Get-Content|gc|ReadAllText|ReadAllLines|jq|source|python|python3|node|base64)\b|<\s*(?:"[^"]*"|'[^']*')?\.env/i.test(
      sanitizedForEnvRead
    )
  ) {
    return 'Blocked by .agents/hooks.json: reading .env* files is prohibited (read .env.example instead).';
  }

  return null;
}

try {
  const raw = fs.readFileSync(0, 'utf8');
  const payload = JSON.parse(raw || '{}');
  const toolName = ((payload.toolCall && payload.toolCall.name) || payload.tool_name || '').toLowerCase();
  const args = (payload.toolCall && payload.toolCall.args) || payload.tool_input || {};

  const targetPath = args.Path || args.AbsolutePath || args.path || args.file_path || args.TargetFile || '';
  if ((toolName === 'read_file' || toolName === 'view_file' || toolName === 'read' || targetPath) && isProtectedEnvPath(targetPath)) {
    deny('Blocked by .agents/hooks.json: reading .env* files is prohibited (read .env.example instead).');
  }

  const rawCmd = args.CommandLine || args.command || args.cmd || '';
  if (rawCmd && (toolName === 'run_command' || toolName === 'bash' || toolName === 'powershell' || !toolName || args.CommandLine || args.command)) {
    const denial = checkShellCommand(rawCmd, payload.cwd);
    if (denial) {
      deny(denial);
    }
  }

  allow();
} catch (err) {
  allow();
}
