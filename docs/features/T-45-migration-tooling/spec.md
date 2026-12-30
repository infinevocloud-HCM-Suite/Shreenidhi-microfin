# T-45 — Business migration: tooling, masters, people and business loans (combined)

| Field | Value |
|---|---|
| Status | MERGED — Part A PR #99 (2026-12-23), Part B PR #117 (2026-12-29) |
| Phase | D. Migration and Azure (D1 to D3) — `docs/order-of-work.md` |
| Loan type | Business (masters and staff are shared with Group) |
| Branch | `feature/T-45-migration-tooling` (exists, pushed by the developer; continues) |
| PR | #99 (Part A, merged 2026-12-23); #117 (Part B, integration PR with T-26 and T-41, merged 2026-12-29) |
| Depends on | T-07, T-23, T-32, T-33, T-36, T-08, T-09, T-10, T-12, T-38 (MERGED). **Part B needs T-34 and T-54 merged** (both APPROVED). Decisions 3, 4, 6, 9, E2, N7, Q9 (DECIDED) |
| Approved by / date | Owner, 2026-12-23 |

> **This spec replaces three drafts** that exist only on `feature/T-45-migration-tooling` and were never approved
> through `/approve`: `T-45` (tooling), `T-46` (masters and people) and `T-13` (business loans). Owner decision
> 2026-12-23: the migration is a one-time activity, so one short spec covers it. `T-46` and `T-13` are closed in
> the tracker as "merged into T-45". Group members and loans stay in `T-14`, customer files in `T-29`.

## 1. Requirement

The owner wants to move all business data from the legacy database into the new one, once, and be sure before
go-live that it works. "Sure" means: the same run has been rehearsed on a full legacy copy on a local machine,
and a comparison report shows that loan counts, receipts and balances match legacy, with every difference listed.

The work has two parts, so the developer can start now:

- **Part A (can be finished now):** the tooling, the copy of masters (locations, loan settings, roles), staff
  users and business customers, and the comparison report for them. Needs nothing that is not merged.
- **Part B (after T-34 and T-54 are on `develop`):** business applications and their pipeline records, loan
  accounts, schedules, penalties, receipts, reversals, foreclosures, agent assignments, and the loan-by-loan
  comparison.

Used by: the owner's session (rehearsals, local) and a named person at go-live (decision N7). No screen, no
endpoint. Out of scope: group data (`T-14`), customer files (`T-29`), the go-live run itself (`T-31a`).

## 2. Business rules

**Where it runs and what it may touch**

1. Migration is not part of the running application (decision E2). It is the `/migrate` skill, the
   `migration-runner` agent and the scripts in `tools/migration/`. It adds **no endpoint, no screen, no scheduled
   job and no Flyway file**. Target tables come only from the Flyway files on `develop` (after `T-54`: all of them).
   The file `V23__T-45_remaining_target_tables.sql` on the branch is deleted.
2. The legacy dump is restored into a local schema `sn_legacy`. That schema never exists in production. The dump,
   the `tools/migration/work/` folder and any export are git-ignored. Scripts never connect to the live legacy
   database (`CLAUDE.md` rule 11).
3. **No customer or staff data leaves the database.** Logs, reports, the staging tables, test fixtures, commits,
   PR text and the AI conversation carry only step names, counts, money totals and coded keys (`CUST-205`,
   `APP-91`). The test fixture is 100% made up (`CLAUDE.md` rule 10).
4. Scripts connect as the migration database user, never as `sn_app`, and refuse to start otherwise. Legacy
   passwords are never copied: every migrated login gets an unusable password and must reset it.
5. Default target is the local database. A non-local host is refused unless `--target prod` is given with a
   backup id and `--mode full`; that path is only for `T-31a`.
6. **The only application code allowed** is one `migration` Spring profile and the classes in
   `business.migration`, active only under that profile (no web server, no jobs, no Flyway). Nothing in the normal
   runtime configuration changes: the edits to `SecurityConfig`, the scheduling configuration and
   `CoreAndLedgerSchemaIntegrationTest` now on the branch are reverted.

**Steps and re-runs**

7. Steps run in this order and stop at the first failure: `01-restore` → `02-preflight` → `03-masters` →
   `04-loans-replay` → `05-compare`. `--mode trial` copies a small sample; `--mode full` copies everything.
8. Every step can be run again on the same dump and gives the same rows: target rows are matched by natural key or
   `migrated_from`, never inserted twice. `sn_legacy.migration_id_map` keeps legacy id → new id.
9. A bad row never stops the good rows. It is skipped, and one line is written to `sn_legacy.migration_diff` with
   a coded reason. **Nothing is ever guessed for money or dates:** a loan with no amount, no disbursement date or
   no rate is skipped and listed (the branch today falls back to the product minimum and to today's date; that is
   removed). A missing interest basis is derived only when a basis reproduces the stored one-time interest exactly
   (§4 row 7, owner 2026-12-30); otherwise the loan is skipped and listed.
10. The owner's choice for a listed difference (`LEGACY`, `NEW` or `MANUAL` with a reason) is stored in
    `sn_legacy.migration_decision` and survives a fresh restore (decision 9).

**Part A: masters, staff, customers**

11. Loan settings: the seeded `BL-STD` product, its ranges, its penalty rule and the go-live date are overwritten
    from legacy `loan_settings`, `loan_amount_range`, `loan_amount_range_tenure`; one `audit_log` row records it.
12. Locations: all states, regions and branches. A branch without a region goes to a region `R000` "Unassigned"
    unless the owner recorded a region for it. A duplicate name under the same parent is skipped and listed.
13. Roles: legacy roles are copied; the seeded `ADMIN` role is never changed. Grants are created only through a
    fixed crosswalk file (legacy action → new permission code), only for permissions that exist, and only where
    the role's loan type fits the permission's. The migration never creates a permission.
14. Staff: one login per person (decision 4). Legacy rows with the same e-mail or the same valid phone are merged
    into one login with all their roles and branches. Two rows that agree on one and conflict on the other are
    not merged and are listed. Every legacy user id maps to the new user.
15. Business customers: Aadhaar (12 digits) and phone (10 digits) are cleaned and must be unique; the branch comes
    from the customer's applications. A customer that breaks a rule is skipped and listed, and its loans are then
    skipped and listed too.

**Part B: applications and loans**

16. Applications go into T-34's `loan_application` and `guarantor`, with `migrated_from` = legacy application id.
    Pipeline records go into the `T-54` tables using the mapping in `T-54` §5 ("Data from legacy"): the latest fee
    row and the latest disbursement row per application (others listed), one shop-visit round per legacy row, one
    tele-verification row per legacy call. Stage rows that legacy does not have are not invented, except one
    `document_verification` round marked as migrated for an application that passed that stage.
17. **Money has one write path (`CLAUDE.md` rule 7).** For each disbursed loan, in one transaction per loan:
    the loan account is created; the schedule comes from `ScheduleService.write` (flat, 360-day, every calendar
    day, decision 3); the disbursement journal from `JournalService.postDisbursement`; then every legacy money
    event is replayed in date order through the ledger's own replay methods:

    | Legacy event | Replayed through |
    |---|---|
    | `loan_transaction` `PAYMENT_ADDED` | `PostingService.replay` |
    | `loan_transaction` `PAYMENT_REVERSAL` | `ReversalPostingService.replay` |
    | `penalty` row; waived penalty | new `PenaltyService.replayCharge` / `replayWaiver` (§6) |
    | Foreclosed loan | `ForeclosureService.replay` (settlement and rebate) |

    No script or migration class inserts or updates a schedule, receipt, allocation, charge or journal row itself.
18. A loan with a reversal or a foreclosure is **migrated, not set aside** (the branch today sets it aside or
    copies only the status). A loan is skipped only when a replay method rejects it; then only that loan is rolled
    back and listed.
19. After replay: outstanding 0 → `CLOSED` (decision 6); legacy foreclosed → `FORECLOSED` through rule 17; all
    others stay `ACTIVE`, and the nightly status job (`T-11`) marks overdue loans on its first run.
20. Agent assignments go into `agent_loan_assignment` (`T-36`) with their dates and kind.

**Proof**

21. `05-compare` checks, and lists every mismatch above ₹0.01:
    - counts per table against legacy (states, regions, branches, roles, users, customers, applications, loans,
      receipts, penalties);
    - per loan: principal, total receivable, total paid, outstanding, net penalty, status;
    - whole book: sum of principal, sum of receipts, sum of outstanding; journal debits = credits.
22. **Ready for go-live** means: a `--mode full` run on a full legacy copy ends with no failed step, and every
    line in `migration_diff` is either matched or carries an owner decision. The run report (counts and totals
    only) is saved next to this spec as `rehearsal-report.md`.

## 3. Legacy behaviour (reference)

`J` = `be-main/src/main/java/sreenidhi/microfinanceSystem`. Table shapes were read from the `CREATE TABLE`
statements of the legacy dump (structure only, no rows).

| # | Rule as the legacy app does it | Legacy code (`file:line`) | Kept? |
|---|---|---|---|
| 1 | Money events are `loan_transaction` rows of type `PAYMENT_ADDED` or `PAYMENT_REVERSAL` | `J/enumuration/TransactionType.java:5-6`; `J/model/collection/LoanTransaction.java:16` | Yes, replayed (rule 17) |
| 2 | One summary row per loan holds paid and outstanding totals | `J/model/collection/LoanSchedule.java:15` | No: used only as the comparison figure |
| 3 | Penalties are rows with a period, paid amount and status (incl. waived) | `J/model/collection/Penalty.java:14`; `J/controller/collection/PenaltyController.java:75` | Yes, as charges and waivers |
| 4 | Loan status includes `FORECLOSED`; there is no business foreclosure record (only group loans have `loan_foreclosure`), so the settlement is the last `PAYMENT_ADDED` row | `J/enumuration/LoanStatus.java:9`; `J/serviceimpl/customer/CustomerProfileServiceImpl.java:356` | Yes: the last payment is replayed as the settlement and the ledger's outstanding at that date minus it is the rebate (review 2026-12-29) |
| 5 | Fee: many rows per application, amount as `double` | `J/service/impl/ProcessingFeeServiceImpl.java:140`; `J/model/ProcessingFeeRecord.java:24` | Latest row; others listed |
| 6 | Shop visit: many rows per application | `J/model/ShopVerificationRecord.java:35-47` | Yes, as rounds |
| 7 | Disbursement: amount `double`, agent null on old rows, no guard against a second one | `J/model/DisbursementRecord.java:28-50`; `J/service/impl/DisbursementServiceImpl.java:65-105` | Latest row; others listed |
| 8 | Customers have no branch and phone is not unique | `J/model/Customer.java:12` | Branch from applications; duplicates listed |
| 9 | Staff have one account per loan type | `J/model/Users.java:7` | No: merged (rule 14) |
| 10 | Agent is assigned to a customer | `J/model/AgentCustomerAssignment.java:11` | Mapped to the customer's loans |

## 4. Differs from legacy

| # | Legacy | New | Why (issue / decision) |
|---|---|---|---|
| 1 | Excel imports write balances directly | Replay through the ledger | `CLAUDE.md` rule 7 |
| 2 | Stored totals per loan | Totals come from replayed receipts; legacy totals only compared | Decision 9 |
| 3 | Two logins for staff in both loan types | One login, combined roles | Decision 4 |
| 4 | Passwords carried | Unusable password, forced reset | `CLAUDE.md` rule 8 |
| 5 | Fully paid loan stays active | Closed after replay | Decision 6 |
| 6 | Three draft specs, own table file on the branch | One spec; tables only from Flyway on `develop` | Owner 2026-12-23; `T-54` |
| 7 | Business loans with no interest basis charge a one-time interest = amount × rate ÷ 100, whatever the tenure (252 of 267 schedules in the 2026-12-16 dump) | Migrated as `ANNUAL` with rate × 12 ÷ tenure (or `MONTHLY` with rate ÷ tenure) only when `InterestCalculator.flat` reproduces the stored interest to the paisa (`LegacyFlatInterest`); the legacy rate is listed as a `RESOLVED` line `RATE_BASIS_DERIVED`. No match → skipped and listed as before | Owner 2026-12-30: the displayed rate changes for 15-month loans (20 % flat → 16 % annual), the money does not |

## 5. Database

**No Flyway file.** No change to `sn_core`, `sn_business`, `sn_group` structure.

Local staging tables only, in `tools/migration/sql/00_staging_tables.sql` (already on the branch, kept as is):

| Schema.table | New/Changed | Columns / notes |
|---|---|---|
| `sn_legacy.migration_run` | Local | step, mode, start, end, status, counts (JSON), error summary |
| `sn_legacy.migration_diff` | Local | run, loan type, entity kind, coded legacy key, figure, legacy value, new value, difference, status `OPEN` / `RESOLVED`, chosen source, reason |
| `sn_legacy.migration_decision` | Local | unique (loan type, entity kind, legacy key, figure); chosen source, value, reason, date |
| `sn_legacy.migration_id_map` | Local | unique (entity kind, legacy id) → target schema, table, id |

None of the four may hold a name, phone, Aadhaar, PAN, e-mail or address.

Action seeds: none.

### Data from legacy

| Legacy table | New table | Check |
|---|---|---|
| `loan_settings`, `loan_amount_range`, `loan_amount_range_tenure` | `sn_core.loan_product`, `loan_product_range`, `penalty_rule`, `app_setting` | Values equal |
| `states`, `region`, `branch` | `sn_core.state`, `region`, `branch` | Counts; skipped rows listed |
| `roles`, `actions`, `role_action_mapping` | `sn_core.roles`, `role_permission` | Counts; unmapped actions counted |
| `users`, `user_role_mapping`, `user_branch_mapping` | `sn_core.user_login`, `users`, `user_role`, `user_branch` | Persons = legacy rows − merged rows; conflicts listed |
| `customer` | `sn_business.customer` | Count = legacy − listed |
| `loan_applications`, `guarantors` | `sn_business.loan_application`, `guarantor` (T-34) | Count by status |
| `televerification_records`, `processing_fee_records`, `shop_verification_records`, `disbursement_records` | `sn_business.tele_verification`, `processing_fee`, `shop_verification`, `disbursement`, `document_verification` (T-54) | Per `T-54` §5 |
| `loan_schedule`, `disbursement_records` | `sn_business.loan_account`, `loan_installment`, journal | Per loan (rule 21) |
| `penalty`, `penalty_history` | `sn_business.loan_charge` | Net penalty per loan |
| `loan_transaction` | `sn_business.loan_receipt`, `loan_allocation`, journal; reversal rows | Sum of receipts; count |
| `agent_customer_assignments` | `sn_business.agent_loan_assignment` | Count |

Not copied: legacy logs, report scheduler logs, mail logs, legacy Flyway history, password columns, files (`T-29`).

## 6. Domain / DTOs

| Class / file | Package / path | New/Changed | Notes |
|---|---|---|---|
| `/migrate` skill, `migration-runner` agent | `.claude/skills/migrate/`, `.claude/agents/` | On branch, kept | Agent returns only the summary table |
| Step runner and steps `01`–`05`, `decide.js` | `tools/migration/` | On branch, changed | Steps follow §2; `03` covers trial and full |
| `permission-crosswalk.js` | `tools/migration/lib/` | On branch, kept | Reviewed line by line in `/review` |
| `sample_legacy.sql` | `tools/migration/testdata/` | On branch, extended | Made-up rows for every case in §11 |
| `application-migration.yml` | `backend/src/main/resources/` | On branch, kept | No web, no jobs, no Flyway |
| `BusinessLoanMigrationRunner`, `BusinessLoanMigrationService` | `business.migration` | On branch, changed | `@Profile("migration")`; split so no class is over ~400 lines; uses only ledger services for money |
| `PenaltyService.replayCharge`, `replayWaiver` | `ledger.penalty` | **New methods** | Write one legacy penalty or waiver through the same code path as `chargeLoan` / `waive`, with the legacy date, period and `migrated_from`; same pattern as `PostingService.replay` |
| `V23__T-45_remaining_target_tables.sql` | `db/migration` | **Deleted** | Replaced by T-34 and T-54 |

## 7. Endpoints

N/A — no endpoint, so no action code.

## 8. Service logic

1. `01-restore`: save decisions to a local file, drop and recreate `sn_legacy`, stream the dump in, create the
   staging tables, load the decisions back.
2. `02-preflight`: check that the target is at the expected Flyway version and that the tables Part B needs exist
   (otherwise stop with a clear message); count the dirty legacy rows per kind.
3. `03-masters`: settings → locations → roles and grants → staff → customers, each in its own transaction.
4. `04-loans-replay`: start the backend with the `migration` profile; for each application in id order copy the
   application and pipeline rows, then, if disbursed and not yet migrated, run rule 17 in one transaction; on a
   rejection roll back that loan only and write a `migration_diff` line.
5. `05-compare`: rule 21; mark differences that have a decision as `RESOLVED`; print the summary.

## 9. Screens

N/A — no screen.

## 10. Edge cases

- Dump file missing or unreadable: stop before dropping `sn_legacy`.
- Part B run before T-34 / T-54 are in the target: `02-preflight` stops with the list of missing tables.
- Customer skipped in Part A: its applications are listed as "customer missing", not failed.
- Non-cash receipt without a reference, or a duplicate reference: a fixed reference from the legacy id is used.
- Receipts add up to more than the loan's receivable: that loan is rolled back and listed.
- Reversal with no matching payment: that loan is rolled back and listed.
- Second run on the same dump: no new rows, same report.
- Local database already holds rows from an older rehearsal with different table shapes: recreate the volume.

## 11. Tests

**Backend unit**: `PenaltyService.replayCharge` / `replayWaiver` (amount, date, period, no second insert for one
legacy id).

**Backend integration (Testcontainers)** — made-up data only

| ID | Case | Expected |
|---|---|---|
| I1 | Clean loan: disbursement and daily payments | Schedule, receipts, allocations, balanced journal; totals equal the fixture |
| I2 | Loan with one open and one waived penalty | Charge and waiver present; payment allocates correctly |
| I3 | Loan with a payment and its reversal | Receipt reversed through the ledger; outstanding as if never paid |
| I4 | Foreclosed loan | Status `FORECLOSED`, outstanding 0, rebate recorded |
| I5 | Fully paid loan | `CLOSED` with status history |
| I6 | Overpaid loan next to clean loans | Only that loan rolled back and listed |
| I7 | Loan without amount or disbursement date | Skipped and listed; nothing guessed |
| I8 | Second run | No duplicate row in any table |
| I9 | Start-up without the `migration` profile | Migration classes are not loaded; `ArchitectureTest` passes |

**Tooling tests** (`tools/migration/test`, Node, against a MySQL container)

| ID | Case | Expected |
|---|---|---|
| M1 | Restore and preflight on the fixture | Staging tables exist; counts reported |
| M2 | Masters: branch without region, duplicate name | `R000` used; duplicate listed |
| M3 | Staff: same e-mail in both loan types; conflicting phone | One login with both roles; conflict listed |
| M4 | Customers: bad Aadhaar, duplicate phone, no application | Skipped and listed |
| M5 | Compare with a saved decision, then restore again | Difference `RESOLVED`; decision survives |
| M6 | Run as `sn_app`; run against a non-local host | Refused |
| M7 | Search of logs, staging tables and report for fixture names and phones | None found |

**CI:** the tooling tests run in the PR checks with a MySQL service (today they are skipped without a local
login, and the PR checks never ran on the branch).

**Playwright**: none (no screen).

**Manual**

| ID | Steps | Expected |
|---|---|---|
| R1 | Local Docker, empty target, `--mode full` on a full legacy copy | No failed step; report saved |
| R2 | Run R1 a second time | Same counts, no new rows |
| R3 | Owner reads the open differences and records decisions; run `05-compare` | No `OPEN` line left |

## 12. Rollback

Code: revert the PR (nothing runs in the application without the `migration` profile). Data: rehearsals run on a
local database that is recreated. In production (`T-31a`) the rollback is the backup taken before the run.

## 13. Docs to update (docs-sync)

- [ ] `docs/architecture.md` §12: one spec for business migration; replay methods used
- [ ] `docs/order-of-work.md`: D1 to D3 become one row (T-45); T-46 and T-13 folded in
- [ ] `docs/developer-setup.md`: how to run a rehearsal locally
- [ ] `docs/KNOWN_GAPS.md`: differences accepted by owner decision, by kind and count only
- [ ] `docs/base/database.md`, `api.md`, `screens.md`: no change

## 14. Assumptions

1. The branch `feature/T-45-migration-tooling` stays the base; the developer rebases it on `develop` and changes it
   to this spec. The three draft specs on the branch are removed in favour of this file.
2. Part A is reviewed and can merge on its own before Part B, so the branch does not grow further.
3. `PenaltyService.replayCharge` / `replayWaiver` are the only change to merged ledger code, apart from `chargeLoan` and
   `waive` sharing their write helpers with them (same code path, review 2026-12-29). `loan_charge` has no `migrated_from`
   column and this ticket adds no Flyway file, so the legacy penalty id is carried as a `[MIG:<id>]` tag at the end of the
   charge reason; replay is idempotent on that tag (owner accepted 2026-12-29).
4. Migrated application and loan numbers keep the scheme on the branch (built from branch code and legacy id).
5. The full legacy copy stays on the machine that runs the rehearsal and is never committed, uploaded or pasted.
6. `T-14` (group) reuses the same runner and adds its own steps; `T-29` copies the files.
7. Rule 9 applied to Part B (review 2026-12-29): a penalty, payment or agent assignment without a date, and a loan without a
   rate basis, are skipped and listed; a fee row without percent or amount is skipped and listed; a verification call, shop
   visit or fee payment without a date keeps the application date and is listed as `DATE_DEFAULTED`; a staff reference that
   is not in the id map becomes the system user and is listed as `MISSING_STAFF`. Scheduling is off under the `migration`
   profile (`SchedulingConfig`). `--mode trial` runs masters only; loans need `--mode full`.

## 15. Open questions

None open. The owner answered all five on 2026-12-23:

| # | Question | Owner's answer |
|---|---|---|
| 1 | Staff merge | Merge automatically when e-mail or phone match and nothing conflicts; every merge is listed in the report |
| 2 | Agents | "One branch only" for a role whose legacy name contains "agent"; the report lists those roles |
| 3 | Customers with a bad or duplicate Aadhaar or phone | Skipped with their loans and listed; the owner decides each one before go-live |
| 4 | Legacy penalty start month | Kept only in the audit row; no setting |
| 5 | Part A merge | Part A may be reviewed and merged before Part B, as a separate PR on this ticket |
