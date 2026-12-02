// PostToolUse(Edit|Write): report (not block) money / interest / identity / RBAC smells in Java main code.
const fs = require('fs');
const { readInput, warn, norm } = require('./_lib');

const file = (readInput().tool_input || {}).file_path || '';
const p = norm(file);
if (!/backend\/src\/main\/java\/.+\.java$/.test(p) || !fs.existsSync(file)) process.exit(0);

const lines = fs.readFileSync(file, 'utf8').split(/\r?\n/);
const classLine = lines.findIndex(l => /\b(class|interface|record)\b/.test(l));
const classGuarded = /@PreAuthorize/.test(lines.slice(0, classLine + 1).join('\n'));
const hits = [];

lines.forEach((l, i) => {
  if (/^\s*(\/\/|\*|\/\*)/.test(l)) return;
  const at = `line ${i + 1}:`;
  if (/\b(double|float|Double|Float)\b/.test(l)) hits.push(`${at} double/float; money and rates must be BigDecimal`);
  if (/\b365\b/.test(l)) hits.push(`${at} 365; interest uses a 360-day year (Money.DAYS_IN_YEAR)`);
  if (/@(RequestParam|RequestBody|PathVariable)\b.*\b(userId|agentId|createdBy|updatedBy|actingUser)\b/.test(l)) {
    hits.push(`${at} acting user taken from the request; use CurrentUser from the security context`);
  }
  if (!p.includes('/ledger/') && /\.(set|add|subtract)\w*(Balance|PaidAmount|Outstanding)\w*\(/.test(l)) {
    hits.push(`${at} balance changed outside ledger/; only the posting service may change money`);
  }
  if (/@(Get|Post|Put|Delete|Patch|Request)Mapping/.test(l) && i > classLine) {
    const before = lines.slice(Math.max(0, i - 5), i + 1).join('\n');
    if (!classGuarded && !/@PreAuthorize/.test(before)) hits.push(`${at} endpoint without @PreAuthorize("hasAuthority('ACTION')")`);
  }
});

if (hits.length) warn(`${file}\n  ` + hits.join('\n  '));
process.exit(0);
