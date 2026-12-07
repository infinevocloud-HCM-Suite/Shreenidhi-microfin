#!/usr/bin/env node
// Ticket tracker for docs/tracker.md.
//   node .claude/scripts/tracker.js init     create docs/tracker.md from docs/review/07-tickets-target.md (refuses to overwrite)
//   node .claude/scripts/tracker.js report   recompute the Summary and Developer performance sections
//   node .claude/scripts/tracker.js set T-07 Status=IN-BUILD Developer=@name "Build start=2026-12-03"
// Tables are plain Markdown; people and skills may edit cells by hand. The report rewrites only the marked sections.
const fs = require('fs');
const path = require('path');

const root = path.resolve(__dirname, '..', '..');
const TRACKER = path.join(root, 'docs', 'tracker.md');
const SOURCE = path.join(root, 'docs', 'review', '07-tickets-target.md');
const EST = { S: 2, M: 4, L: 8, XL: 18 }; // days; matches the size totals on the review page
const STATUSES = ['NOT-STARTED', 'SPEC-DRAFT', 'APPROVED', 'IN-BUILD', 'PR-OPEN', 'MERGED', 'BLOCKED', 'ABANDONED'];
const COLS = ['ID', 'Ticket', 'Loan type', 'Priority', 'Phase', 'Size', 'Est. days', 'Depends on', 'Status', 'Developer',
  'Reviewer', 'Spec approved', 'Build start', 'PR', 'PR opened', 'Merged', 'Fix loops', 'Review rounds', 'Notes'];

const clean = s => s.replace(/\*\*\[([^\]]*)\]\*\*/g, '$1').replace(/<br>/g, '; ').replace(/`/g, '').replace(/\s+/g, ' ').trim();
const cells = line => line.trim().replace(/^\||\|$/g, '').split('|').map(c => c.trim());
const row = arr => `| ${arr.join(' | ')} |`;

function readTable(md, heading) {
  const lines = md.split(/\r?\n/);
  const start = lines.findIndex(l => l.startsWith('## ') && l.includes(heading));
  if (start < 0) throw new Error(`section "${heading}" not found`);
  const hdr = lines.findIndex((l, i) => i > start && l.startsWith('|'));
  const head = cells(lines[hdr]);
  const rows = [];
  for (let i = hdr + 2; i < lines.length && lines[i].startsWith('|'); i++) {
    const c = cells(lines[i]); rows.push(Object.fromEntries(head.map((h, j) => [h, c[j] ?? ''])));
  }
  return { head, rows, from: hdr, to: hdr + 2 + rows.length, lines };
}

function writeTable(md, heading, head, rows) {
  const t = readTable(md, heading);
  const body = [row(head), row(head.map(() => '---')), ...rows.map(r => row(head.map(h => r[h] ?? '')))];
  return [...t.lines.slice(0, t.from), ...body, ...t.lines.slice(t.to)].join('\n');
}

const weekdays = (a, b) => { // working days from a to b inclusive (Mon–Sat; Sunday off)
  let d = new Date(a), n = 0; const end = new Date(b);
  if (isNaN(d) || isNaN(end) || end < d) return null;
  for (; d <= end; d.setDate(d.getDate() + 1)) if (d.getDay() !== 0) n++;
  return n;
};
const today = () => new Date().toISOString().slice(0, 10);
const num = s => (s === '' || s == null || isNaN(+s) ? 0 : +s);

function init() {
  if (fs.existsSync(TRACKER)) { console.error('docs/tracker.md exists; not overwriting.'); process.exit(1); }
  const src = fs.readFileSync(SOURCE, 'utf8').split(/\r?\n/);
  const hdr = src.findIndex(l => l.startsWith('| ID | Ticket |'));
  const head = cells(src[hdr]);
  const tickets = [];
  for (let i = hdr + 2; i < src.length && src[i].startsWith('| T-'); i++) {
    const c = Object.fromEntries(head.map((h, j) => [h, clean(cells(src[i])[j] || '')]));
    tickets.push({ ID: c.ID, Ticket: c.Ticket, 'Loan type': c['Loan type'], Priority: c.Priority, Phase: c.Phase, Size: c.Size,
      'Est. days': String(EST[c.Size] ?? ''), 'Depends on': c['Depends on'], Status: 'NOT-STARTED' });
  }
  tickets.sort((a, b) => a.Phase.localeCompare(b.Phase, 'en', { numeric: true }) || a.ID.localeCompare(b.ID, 'en', { numeric: true }));
  const md = `# Tracker

Status of every target-state ticket and how each developer is doing. Rows come from
[review/07-tickets-target.md](review/07-tickets-target.md). Skills update it: \`/design\` (SPEC-DRAFT), approval (APPROVED,
Spec approved), \`/build\` (IN-BUILD, Developer, Build start), \`/fix\` (Fix loops), \`/ship\` (PR-OPEN, PR, PR opened,
Review rounds), \`/docs-sync merged\` (MERGED, Merged). After any change run \`node .claude/scripts/tracker.js report\`.

Status values: ${STATUSES.join(' · ')}. Estimates: S = 2, M = 4, L = 8, XL = 18 working days. Dates are YYYY-MM-DD.
Working days count Monday to Saturday.

<!-- summary:start -->
<!-- summary:end -->

## Tickets

${row(COLS)}
${row(COLS.map(() => '---'))}
${tickets.map(t => row(COLS.map(c => t[c] ?? ''))).join('\n')}

## Blocked log
Every stretch a ticket could not move, and why. "Owner" is who has to act (developer, reviewer, management decision, environment).

| ID | From | To | Owner | Reason |
| --- | --- | --- | --- | --- |

## Defects after merge
Bugs found in a ticket after its PR was merged (UAT, another ticket, production).

| Defect | Ticket | Found on | Found by | Severity | Description | Fixed in |
| --- | --- | --- | --- | --- | --- | --- |

<!-- perf:start -->
<!-- perf:end -->
`;
  fs.writeFileSync(TRACKER, md);
  report();
  console.log(`docs/tracker.md created with ${tickets.length} tickets.`);
}

function replaceBetween(md, tag, content) {
  return md.replace(new RegExp(`<!-- ${tag}:start -->[\\s\\S]*?<!-- ${tag}:end -->`), `<!-- ${tag}:start -->\n${content}\n<!-- ${tag}:end -->`);
}

function report() {
  let md = fs.readFileSync(TRACKER, 'utf8');
  const tickets = readTable(md, 'Tickets').rows;
  let blocked = []; let defects = [];
  try { blocked = readTable(md, 'Blocked log').rows.filter(r => r.ID); } catch {}
  try { defects = readTable(md, 'Defects after merge').rows.filter(r => r.Ticket); } catch {}

  const blockedDays = id => blocked.filter(b => b.ID === id).reduce((s, b) => s + (weekdays(b.From, b.To || today()) || 0), 0);
  const count = s => tickets.filter(t => t.Status === s).length;
  const estAll = tickets.reduce((s, t) => s + num(t['Est. days']), 0);
  const estDone = tickets.filter(t => t.Status === 'MERGED').reduce((s, t) => s + num(t['Est. days']), 0);
  const phases = [...new Set(tickets.map(t => t.Phase))];
  const summary = `## Summary _(generated ${today()})_

| Status | Tickets |
| --- | --- |
${STATUSES.filter(s => count(s)).map(s => `| ${s} | ${count(s)} |`).join('\n')}
| **Total** | **${tickets.length}** |

Progress: ${estDone} of ${estAll} estimated days merged (${estAll ? Math.round((100 * estDone) / estAll) : 0}%).

| Phase | Tickets | Merged | In progress | Est. days |
| --- | --- | --- | --- | --- |
${phases.map(p => { const ts = tickets.filter(t => t.Phase === p);
    return `| ${p} | ${ts.length} | ${ts.filter(t => t.Status === 'MERGED').length} | ${ts.filter(t => ['SPEC-DRAFT', 'APPROVED', 'IN-BUILD', 'PR-OPEN', 'BLOCKED'].includes(t.Status)).length} | ${ts.reduce((s, t) => s + num(t['Est. days']), 0)} |`; }).join('\n')}`;

  // A shared ticket names several people: "Sayeed (BE) + Sarthak (FE)" counts for each of them.
  const devNames = t => (t.Developer || '').split(/[+,]/).map(s => s.replace(/\([^)]*\)/g, '').trim()).filter(Boolean);
  const devs = [...new Set(tickets.flatMap(devNames))].sort();
  const perfRows = devs.map(d => {
    const mine = tickets.filter(t => devNames(t).includes(d));
    const done = mine.filter(t => t.Status === 'MERGED' && t['Build start'] && t.Merged);
    const est = done.reduce((s, t) => s + num(t['Est. days']), 0);
    const bl = done.reduce((s, t) => s + blockedDays(t.ID), 0);
    const actual = done.reduce((s, t) => s + (weekdays(t['Build start'], t.Merged) || 0), 0) - bl;
    const avg = (f) => (done.length ? (done.reduce((s, t) => s + num(t[f]), 0) / done.length).toFixed(1) : '-');
    const bugs = defects.filter(x => mine.some(t => t.ID === x.Ticket)).length;
    return [d, mine.filter(t => !['MERGED', 'ABANDONED', 'NOT-STARTED'].includes(t.Status)).length, done.length, est,
      done.length ? actual : '-', done.length && actual > 0 ? `${Math.round((100 * est) / actual)}%` : '-',
      avg('Fix loops'), avg('Review rounds'), bugs, mine.reduce((s, t) => s + blockedDays(t.ID), 0)];
  });
  const perf = `## Developer performance _(generated ${today()})_

Counts only merged tickets for delivery figures. Actual days = working days from Build start to Merged, minus blocked
days. On-estimate = estimated ÷ actual (100% = as estimated, above 100% = faster). Blocked days are shown separately and
are not counted against the developer. Read the figures with the ticket mix in mind: XL tickets carry more risk.

| Developer | In progress | Merged | Est. days delivered | Actual days | On-estimate | Avg fix loops | Avg review rounds | Defects after merge | Blocked days |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
${perfRows.length ? perfRows.map(r => row(r)).join('\n') : '| _no developer assigned yet_ | | | | | | | | | |'}`;

  md = replaceBetween(replaceBetween(md, 'summary', summary), 'perf', perf);
  fs.writeFileSync(TRACKER, md);
  console.log('tracker report updated.');
}

function set(id, pairs) {
  let md = fs.readFileSync(TRACKER, 'utf8');
  const t = readTable(md, 'Tickets');
  const r = t.rows.find(x => x.ID === id);
  if (!r) { console.error(`${id} not in tracker`); process.exit(1); }
  for (const p of pairs) {
    const i = p.indexOf('='); const k = p.slice(0, i), v = p.slice(i + 1);
    if (!t.head.includes(k)) { console.error(`unknown column "${k}"`); process.exit(1); }
    if (k === 'Status' && !STATUSES.includes(v)) { console.error(`status must be one of ${STATUSES.join(', ')}`); process.exit(1); }
    r[k] = v;
  }
  fs.writeFileSync(TRACKER, writeTable(md, 'Tickets', t.head, t.rows));
  report();
}

const [cmd, ...rest] = process.argv.slice(2);
if (cmd === 'init') init();
else if (cmd === 'report') report();
else if (cmd === 'set' && rest.length > 1) set(rest[0], rest.slice(1));
else { console.log('usage: tracker.js init | report | set T-xx Column=value ...'); process.exit(1); }
