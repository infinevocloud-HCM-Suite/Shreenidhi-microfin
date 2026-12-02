# Tracker

Status of every target-state ticket and how each developer is doing. Rows come from
[review/07-tickets-target.md](review/07-tickets-target.md). Skills update it: `/design` (SPEC-DRAFT), approval (APPROVED,
Spec approved), `/build` (IN-BUILD, Developer, Build start), `/fix` (Fix loops), `/ship` (PR-OPEN, PR, PR opened,
Review rounds), `/docs-sync merged` (MERGED, Merged). After any change run `node .claude/scripts/tracker.js report`.

Status values: NOT-STARTED · SPEC-DRAFT · APPROVED · IN-BUILD · PR-OPEN · MERGED · BLOCKED · ABANDONED. Estimates: S = 2, M = 4, L = 8, XL = 18 working days. Dates are YYYY-MM-DD.
Working days count Monday to Saturday.

<!-- summary:start -->
## Summary _(generated 2026-12-02)_

| Status | Tickets |
| --- | --- |
| NOT-STARTED | 31 |
| **Total** | **31** |

Progress: 0 of 266 estimated days merged (0%).

| Phase | Tickets | Merged | In progress | Est. days |
| --- | --- | --- | --- | --- |
| 1. Database | 1 | 0 | 0 | 4 |
| 2. Migration | 3 | 0 | 0 | 44 |
| 3. Read-only screens | 3 | 0 | 0 | 34 |
| 4. Money logic | 4 | 0 | 0 | 34 |
| 5. Cut-over | 2 | 0 | 0 | 22 |
| 6. Screens | 4 | 0 | 0 | 30 |
| 7. Clean-up | 5 | 0 | 0 | 32 |
| Azure (parallel) | 3 | 0 | 0 | 34 |
| Login (parallel) | 6 | 0 | 0 | 32 |
<!-- summary:end -->

## Tickets

| ID | Ticket | Loan type | Priority | Phase | Size | Est. days | Depends on | Status | Developer | Reviewer | Spec approved | Build start | PR | PR opened | Merged | Fix loops | Review rounds | Notes |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| T-07 | Create the business and group schemas and the five money tables in each; audit log, job log and stage list | Both | High | 1. Database | M | 4 | Decision 8 | NOT-STARTED |  |  |  |  |  |  |  |  |  |  |
| T-09 | Schedule generator: instalment rows (daily for business, by frequency for group). Written for the migration, reused at disbursement | Both | High | 2. Migration | L | 8 | T-07; decision 3 | NOT-STARTED |  |  |  |  |  |  |  |  |  |  |
| T-13 | Migrate business loans to the money tables, rebuild them every night and reconcile loan by loan. The old tables stay the live record | Business | High | 2. Migration | XL | 18 | T-07, T-09; decision 9 | NOT-STARTED |  |  |  |  |  |  |  |  |  |  |
| T-14 | Migrate group loans to the money tables, rebuild them every night and reconcile loan by loan. The old tables stay the live record | Group | High | 2. Migration | XL | 18 | T-07, T-09; decision 9 | NOT-STARTED |  |  |  |  |  |  |  |  |  |  |
| T-21 | Loan Accounts list and loan statement for both loan types | Both | Medium | 3. Read-only screens | L | 8 | T-13, T-14 | NOT-STARTED |  |  |  |  |  |  |  |  |  |  |
| T-22 | One Dashboard | Both | Low | 3. Read-only screens | L | 8 | T-13, T-14; T-11 for the overdue figures | NOT-STARTED |  |  |  |  |  |  |  |  |  |  |
| T-26 | One report service: Loan, Daily Collection, Overdue and Agent Efficiency for both loan types; one Report Schedules screen | Both | Medium | 3. Read-only screens | XL | 18 | T-13, T-14 | NOT-STARTED |  |  |  |  |  |  |  |  |  |  |
| T-08 | Posting service: save the receipt, split it, update instalments and status in one step | Both | High | 4. Money logic | XL | 18 | T-07; tested against the migrated data | NOT-STARTED |  |  |  |  |  |  |  |  |  |  |
| T-10 | Penalty rules write charges; run once per date | Both | High | 4. Money logic | L | 8 | T-08; decision 1 | NOT-STARTED |  |  |  |  |  |  |  |  |  |  |
| T-11 | Status job for OVERDUE and NPA; closing rule | Both | Medium | 4. Money logic | M | 4 | T-08; decision 6 | NOT-STARTED |  |  |  |  |  |  |  |  |  |  |
| T-12 | Foreclosure as a receipt plus a rebate charge | Group | High | 4. Money logic | M | 4 | T-08; decision 2 | NOT-STARTED |  |  |  |  |  |  |  |  |  |  |
| T-20 | One Collection screen | Both | Medium | 5. Cut-over | XL | 18 | T-08, T-10 | NOT-STARTED |  |  |  |  |  |  |  |  |  |  |
| T-31 | Cut-over, one loan type at a time: stop the nightly rebuild, switch payments to the posting service, make the old money tables read-only | Both | High | 5. Cut-over | M | 4 | T-08, T-10, T-12, T-20 | NOT-STARTED |  |  |  |  |  |  |  |  |  |  |
| T-19 | Loan Pipeline screen with a tab per stage | Both | Medium | 6. Screens | XL | 18 | T-03, T-31 | NOT-STARTED |  |  |  |  |  |  |  |  |  |  |
| T-23 | Locations screen with State, Region and Branch tabs | Both | Low | 6. Screens | M | 4 | None | NOT-STARTED |  |  |  |  |  |  |  |  |  |  |
| T-24 | One form each for roles, users and members | Both | Low | 6. Screens | M | 4 | None | NOT-STARTED |  |  |  |  |  |  |  |  |  |  |
| T-25 | Shared filter bar, document preview and message pop-ups | Both | Low | 6. Screens | M | 4 | None | NOT-STARTED |  |  |  |  |  |  |  |  |  |  |
| T-15 | Remove the old money tables and copied fields after reconciliation | Both | Medium | 7. Clean-up | L | 8 | T-31 for both loan types; T-19 to T-26 | NOT-STARTED |  |  |  |  |  |  |  |  |  |  |
| T-16 | Numeric keys and foreign keys for group loans | Group | Medium | 7. Clean-up | L | 8 | T-31 | NOT-STARTED |  |  |  |  |  |  |  |  |  |  |
| T-17 | One style for "who did it", plus the audit log | Both | Medium | 7. Clean-up | M | 4 | T-07 | NOT-STARTED |  |  |  |  |  |  |  |  |  |  |
| T-18 | Rename misspelt columns, one collation, drop legacy tables | Both | Low | 7. Clean-up | M | 4 | None | NOT-STARTED |  |  |  |  |  |  |  |  |  |  |
| T-27 | Move the kept tables into the core, business and group schemas | Both | Low | 7. Clean-up | L | 8 | T-15 | NOT-STARTED |  |  |  |  |  |  |  |  |  |  |
| T-28 | Move hosting to Azure as it is | Both | Low | Azure (parallel) | XL | 18 | Decision 7; T-00 | NOT-STARTED |  |  |  |  |  |  |  |  |  |  |
| T-29 | Customer files in private company storage | Both | Medium | Azure (parallel) | L | 8 | T-28, or own storage | NOT-STARTED |  |  |  |  |  |  |  |  |  |  |
| T-30 | Automatic build, test and deploy with an approval step | Both | Low | Azure (parallel) | L | 8 | T-28, or today's server | NOT-STARTED |  |  |  |  |  |  |  |  |  |  |
| T-01 | One login per person, then pick a workspace | Both | High | Login (parallel) | L | 8 | Decision 4 | NOT-STARTED |  |  |  |  |  |  |  |  |  |  |
| T-02 | Token carries the loan type; stop reading loan type and role from headers (25 endpoints) | Both | High | Login (parallel) | M | 4 | T-01 | NOT-STARTED |  |  |  |  |  |  |  |  |  |  |
| T-03 | Every API checks an action; roles to actions seeded by Flyway; no role names in code | Both | High | Login (parallel) | L | 8 | None | NOT-STARTED |  |  |  |  |  |  |  |  |  |  |
| T-04 | Short-lived token with refresh; revoke on logout or deactivation | Both | High | Login (parallel) | M | 4 | T-01 | NOT-STARTED |  |  |  |  |  |  |  |  |  |  |
| T-05 | Combined roles for staff who work in both loan types | Both | Medium | Login (parallel) | M | 4 | Decision 5; T-01 | NOT-STARTED |  |  |  |  |  |  |  |  |  |  |
| T-06 | One menu built from the user's actions | Both | Medium | Login (parallel) | M | 4 | T-03 | NOT-STARTED |  |  |  |  |  |  |  |  |  |  |

## Blocked log
Every stretch a ticket could not move, and why. "Owner" is who has to act (developer, reviewer, management decision, environment).

| ID | From | To | Owner | Reason |
| --- | --- | --- | --- | --- |

## Defects after merge
Bugs found in a ticket after its PR was merged (UAT, another ticket, production).

| Defect | Ticket | Found on | Found by | Severity | Description | Fixed in |
| --- | --- | --- | --- | --- | --- | --- |

<!-- perf:start -->
## Developer performance _(generated 2026-12-02)_

Counts only merged tickets for delivery figures. Actual days = working days from Build start to Merged, minus blocked
days. On-estimate = estimated ÷ actual (100% = as estimated, above 100% = faster). Blocked days are shown separately and
are not counted against the developer. Read the figures with the ticket mix in mind: XL tickets carry more risk.

| Developer | In progress | Merged | Est. days delivered | Actual days | On-estimate | Avg fix loops | Avg review rounds | Defects after merge | Blocked days |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| _no developer assigned yet_ | | | | | | | | | |
<!-- perf:end -->
