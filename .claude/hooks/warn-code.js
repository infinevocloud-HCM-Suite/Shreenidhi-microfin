// PostToolUse(Edit|Write): warn on CLAUDE.md, DB, security, and review-caught smells in edited files.
const fs = require('fs');
const { readInput, warn, norm } = require('./_lib');

const file = (readInput().tool_input || {}).file_path || '';
const p = norm(file);
if (!fs.existsSync(file)) process.exit(0);

const text = fs.readFileSync(file, 'utf8');
const lines = text.split(/\r?\n/);
const hits = [];

if (/backend\/src\/main\/java\/.+\.java$/.test(p)) {
  const classLine = lines.findIndex(l => /\b(class|interface|record)\b/.test(l));
  const classGuarded = /@PreAuthorize/.test(lines.slice(0, classLine + 1).join('\n'));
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
    if (/@Table\s*\([^)]*\bschema\s*=/.test(l)) {
      hits.push(`${at} @Table must use catalog = "...", never schema = "..." (Hibernate MySQL X1)`);
    }
    if (/\bGRANT\s+[^"]*ON\b/i.test(l) && /'sn_app'@/.test(l)) {
      hits.push(`${at} hardcoded grantee 'sn_app'@'%'; read grantee/user from configuration`);
    }
  });
  if (/information_schema\.tables/i.test(text) && /\bNOT\s*\(/i.test(text) && /\bGRANT\b/i.test(text)) {
    hits.push('grant query uses a denylist (NOT (...)) over information_schema.tables; use an explicit allowlist');
  }
  if (/catch\s*\(\s*SQLException\b[^)]*\)\s*\{[^}]*\breturn\b(?![^}]*\b(?:log|logger|LOG|throw)\b)/i.test(text)) {
    hits.push('SQLException catch returns silently without logging or throwing');
  }
} else if (/backend\/src\/test\/java\/.+\.java$/.test(p)) {
  lines.forEach((l, i) => {
    if (/^\s*(\/\/|\*|\/\*)/.test(l)) return;
    if (/["']change-me-[^"']*["']/.test(l)) {
      hits.push(`line ${i + 1}: hardcoded credential literal in test (CLAUDE.md rule 8); read from env/config`);
    }
  });
} else if (/\.sql$/i.test(p)) {
  lines.forEach((l, i) => {
    if (/^\s*--/.test(l)) return;
    if (/\bIDENTIFIED\s+BY\s+'(?!\$\{)[^']*'/i.test(l)) {
      hits.push(`line ${i + 1}: hardcoded password in SQL (CLAUDE.md rule 8); use env vars in init script`);
    }
    if (/\bWITH\s+GRANT\s+OPTION\b/i.test(l)) {
      hits.push(`line ${i + 1}: WITH GRANT OPTION requires explicit owner spec approval`);
    }
  });
} else if (/application.*\.yml$/i.test(p)) {
  lines.forEach((l, i) => {
    if (/\$\{(FLYWAY_USER|FLYWAY_PASSWORD):\$?\{?spring\.datasource\./.test(l)) {
      hits.push(`line ${i + 1}: silent fallback on FLYWAY_USER/FLYWAY_PASSWORD masks missing migration credentials`);
    }
  });
}

if (hits.length) warn(`${file}\n  ` + hits.join('\n  '));
process.exit(0);
