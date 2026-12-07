// Shared helpers for hooks. A hook blocks (Pre) or reports back (Post) by exiting 2 with a message on stderr.
const { execSync } = require('child_process');
const path = require('path');
const fs = require('fs');

function readInput() {
  try { return JSON.parse(fs.readFileSync(0, 'utf8') || '{}'); } catch { return {}; }
}
function block(reason) { process.stderr.write(`BLOCKED by harness: ${reason}\n`); process.exit(2); }
function warn(msg) { process.stderr.write(`HARNESS WARNING: ${msg}\n`); process.exit(2); }
function repoRoot() { return process.env.CLAUDE_PROJECT_DIR || process.cwd(); }
function git(args, cwd) {
  try { return execSync(`git ${args}`, { cwd: cwd || repoRoot(), stdio: ['ignore', 'pipe', 'ignore'] }).toString().trim(); }
  catch { return null; }
}
const norm = p => path.resolve(p || '').replace(/\\/g, '/').toLowerCase();

module.exports = { readInput, block, warn, repoRoot, git, norm };
