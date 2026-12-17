'use strict';

const fs = require('fs');
const path = require('path');

function allow() {
  process.stdout.write(JSON.stringify({ decision: 'allow' }) + '\n');
  process.exit(0);
}

function deny(reason) {
  process.stdout.write(JSON.stringify({ decision: 'deny', reason }) + '\n');
  process.exit(0);
}

function isDotEnvPath(target) {
  if (!target || typeof target !== 'string') return false;
  const base = path.basename(target.trim()).toLowerCase();
  if (base === '.env.example') return false;
  return base === '.env' || base.startsWith('.env.');
}

function checkCommand(cmd) {
  if (!cmd || typeof cmd !== 'string') return null;

  if (/\bgit\s+reset\b[^\n]*--hard\b/i.test(cmd)) {
    return 'Blocked: git reset --hard is forbidden.';
  }

  if (/\bgh\s+pr\b/i.test(cmd)) {
    return 'Blocked: gh pr commands are forbidden; agents never open or merge PRs.';
  }

  if (/\bgit\s+push\b/i.test(cmd)) {
    if (/(--force\b|--force-with-lease\b|\s-f\b)/i.test(cmd)) {
      return 'Blocked: force-pushing is forbidden.';
    }
    if (/(?:^|\s|:|\/)(main|develop)(?:\s|$|;|'|")/i.test(cmd)) {
      return 'Blocked: pushing to main or develop is forbidden.';
    }
  }

  // Block shell reads of .env / .env.* (allowing .env.example)
  const envTokens = cmd.match(/(?:^|[\s"'`=])((?:[^\s"'`]*[/\\])?\.env(?:\.[^\s"'`;|&]*)?)/gi) || [];
  for (const raw of envTokens) {
    const cleaned = raw.replace(/^[\s"'`=]+/, '');
    if (isDotEnvPath(cleaned)) {
      return 'Blocked: reading or referencing .env files (except .env.example) is forbidden.';
    }
  }

  return null;
}

let input = '';
try {
  input = fs.readFileSync(0, 'utf8');
} catch {
  allow();
}

let payload;
try {
  payload = JSON.parse(input || '{}');
} catch {
  allow();
}

const toolCall = payload.toolCall || {};
const name = toolCall.name || '';
const args = toolCall.args || {};

if (name === 'read_file') {
  if (isDotEnvPath(args.Path || args.path || '')) {
    deny('Blocked: reading .env files (except .env.example) is forbidden.');
  }
  allow();
}

if (name === 'run_command') {
  const reason = checkCommand(args.CommandLine || args.command || '');
  if (reason) {
    deny(reason);
  }
  allow();
}

allow();
