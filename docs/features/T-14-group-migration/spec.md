# T-14 — Group migration: centres, members, group loans, comparison

| Field | Value |
|---|---|
| Status | MERGED — Part 1 PR #115 (2026-12-29: `03b-group-masters`, `--loan-type`, N1-N3/N5/N6); Part 2 PR #125 (2026-12-30: `04b-group-loans-replay`, preflight and compare group parts, G1-G11, N4) |
| Phase | F. Group loans — `docs/order-of-work.md` |
| Loan type | Group |
| Branch | `feature/T-14-group-migration` |
| PR | Part 1: [#115](https://github.com/infinevocloud-HCM-Suite/Shreenidhi-microfin/pull/115) merged 2026-12-29; Part 2: [#125](https://github.com/infinevocloud-HCM-Suite/Shreenidhi-microfin/pull/125) merged 2026-12-30 |
| Depends on | **T-45 and T-54 merged** (both APPROVED, not merged). T-07, T-08, T-09, T-10, T-12, T-32 (MERGED). Decisions 3, 6, 9, E2, N7, Q9 (DECIDED). Not needed: T-41 to T-44 |
| Approved by / date | Owner, 2026-12-23 |

> Group rules in the legacy app (`be-gl`) were **never tested in production use**. This spec copies the data as it
> is and lists what does not fit; it does not repair legacy group rules.

## 1. Requirement

The owner wants the group-loan data moved from the legacy database into the new one, once, with the same proof as
for business loans (`T-45`): a full rehearsal on a local copy and a comparison report that lists every difference.

T-14 adds only the group part to the T-45 tooling. Locations, roles and staff are already copied by T-45. All
group tables already exist from T-54.

Copied here: group loan settings, centres and their agent, members, nominees, centre membership, centre size
requests, group applications, tele-verification calls, processing fee, disbursement, loan accounts, schedules,
penalties, receipts, foreclosures.

Used by: the owner's session (rehearsals, local) and a named person at go-live (decision N7). No screen, no
endpoint. Out of scope: member and nominee files and the `loan_document` rows that point at them (`T-29`), the
go-live run itself (`T-31a`), any group screen or rule (`T-41` to `T-44`).

## 2. Business rules

**Same ground rules as T-45**

1. Rules 1 to 10 of `T-45` §2 apply unchanged: migration is tooling, not application code; no endpoint, screen,
   job or Flyway file; local `sn_legacy` only; no personal data in logs, reports, staging tables, fixtures, commits
   or chat; migration database user only; steps can be re-run without double rows (`migrated_from`,
   `migration_id_map`); a bad row is skipped and listed in `migration_diff`; **nothing is guessed for money or
   dates**; owner decisions are kept in `migration_decision`.
2. The only application code is under the `migration` Spring profile, in a new package `group.migration`. It does
   not import `business.migration` (the `business` and `group` packages never import each other). Code both need
   is moved to a neutral package in the same PR; `ArchitectureTest` must pass.
3. Two steps are added to the T-45 runner: `03b-group-masters` (after `03-masters`) and `04b-group-loans-replay`
   (after `04-loans-replay`). `01-restore`, `02-preflight` and `05-compare` are extended, not copied. A new option
   `--loan-type business|group|all` (default `all`) selects what runs.

**Group masters (`03b-group-masters`)**

4. Group loan settings: the seeded `GL-STD` product, its ranges and its penalty rule are overwritten from the
   legacy group loan settings; one `audit_log` row records it. Group branches are already copied by T-45 (same
   legacy `branch` table).
5. Copy order, each in its own transaction: centres → centre agent → members → nominees → centre membership →
   centre size requests. Field mapping is the table in `T-54` §5 ("Data from legacy"); it is not repeated here.
6. Centre: one open `centre_agent` row from the centre's creation date when the legacy agent maps to a migrated
   user; a centre without an agent is copied and listed.
7. Member: `branch_id` comes from the member's active centre. An invalid Aadhaar or phone is stored as `NULL` with
   `needs_review = 1` (T-54). A member whose Aadhaar is already used by another member is skipped and listed, and
   so are that member's loans. A member with no centre at all is skipped and listed.
8. Centre membership: a member active in two centres is listed and neither row is copied as active.
9. Legacy centres that break the new rules (more members than the size, no leader) are copied and listed; the
   rules themselves are code in `T-42` (owner, `T-54` question 3).

**Group applications and loans (`04b-group-loans-replay`)**

10. Every legacy `member_loans` row becomes one `member_loan_application` with `migrated_from` = legacy id and
    `application_number` = the legacy loan number. Status: `APPLIED` → `IN_PROGRESS`, `REJECTED` → `REJECTED`,
    all others → `DISBURSED`. `sanctioned_amount` = the legacy loan amount for a disbursed loan.
11. `current_stage` is set only when a stage with that code exists for group loans in the stage tables (`T-47`).
    Otherwise it stays `NULL` and the application is listed as "stage not set" (owner, §15 answer 3).
12. Tele-verification, processing fee and disbursement rows go into the T-54 group tables by the `T-54` §5
    mapping: one row per legacy call; the latest fee row per loan; one disbursement per loan.
13. **Money has one write path (`CLAUDE.md` rule 7).** For each disbursed loan, in one transaction per loan:

    | Step | Legacy source | Written through |
    |---|---|---|
    | Loan account | `member_loans`, `loan_disbursement` | Loan account with `borrower_id` = member, `application_id` = application (T-54 rule 20) |
    | Schedule | Terms of the loan; first due date = due date of legacy instalment 1 | `ScheduleService.write(GROUP, …)`: flat, 360-day, legacy frequency, no Sunday or holiday skipping |
    | Disbursement | `loan_disbursement` | `JournalService.postDisbursement` |
    | Penalty | `loan_penalty` row: final amount, dated at its creation | `PenaltyService.replayCharge` (from T-45), loan type `GROUP` |
    | Waiver | `loan_penalty` with status `WAIVED`; foreclosure `penalty_waived_amount` | `PenaltyService.replayWaiver` (from T-45) |
    | Payment | `loan_collection_receipt`: total amount, date, mode, collector, "EMI only" flag | `PostingService.replay(GROUP, …)` |
    | Foreclosure | `loan_foreclosure`: settlement date, settlement amount, rebate, mode, approver | `ForeclosureService.replay(GROUP, …)` |

    Events are replayed in date order. No script or migration class inserts or updates a schedule, receipt,
    allocation, charge or journal row itself.
14. The legacy schedule rows (`loan_emi`) are **not copied**. They are only compared: number of instalments, last
    due date, total receivable. A mismatch is listed for the owner (decision 9), the loan is still migrated.
15. A loan is skipped and listed, never guessed, when: amount, rate, tenure, frequency or disbursement date is
    missing; no disbursement row exists for a loan that is not `APPLIED` or `REJECTED`; its member or centre was
    skipped; or a ledger method rejects it (then only that loan is rolled back).
16. Old loans with no interest basis (legacy "one-time interest" = amount × rate ÷ 100, whatever the tenure):
    `02-preflight` counts them. The loan is migrated as `ANNUAL` with rate × 12 ÷ tenure, or as `MONTHLY` with
    rate ÷ tenure, whichever reproduces the stored interest to the paisa through `InterestCalculator.flat`
    (`LegacyFlatInterest`, shared with T-45); the legacy rate is listed as a `RESOLVED` line `RATE_BASIS_DERIVED`.
    Any other is skipped and listed (owner, §15 answer 1; amended by the owner 2026-12-30 after the 2026-12-16 dump
    showed all 353 loans one-time: 324 at 12 months, 29 at 18 months).
17. After replay: outstanding 0 → `CLOSED` (decision 6); legacy `FORECLOSED` → `FORECLOSED` through rule 13;
    others stay `ACTIVE`, and the nightly status job marks overdue loans on its first run.

**Proof (`05-compare`, group part)**

18. Lists every mismatch above ₹0.01:
    - counts per table against legacy (centres, members, nominees, memberships, size requests, applications by
      status, loans, receipts, penalties, foreclosures);
    - per loan: principal, total receivable, number of instalments, total paid, EMI part and penalty part of the
      payments, outstanding, net penalty, status;
    - whole group book: sum of principal, receipts and outstanding; journal debits = credits.
19. **Ready for go-live** (group): as `T-45` rule 22, for `--loan-type group`. The report is saved next to this
    spec as `rehearsal-report.md` (counts and totals only).

## 3. Legacy behaviour (reference)

`G` = `be-gl/src/main/java/sreenidhi/microfinanceSystem`. **Untested in legacy.**

| # | Rule as the legacy app does it | Legacy code (`file:line`) | Kept? |
|---|---|---|---|
| 1 | Interest = amount × monthly rate × tenure ÷ 100, HALF_UP; annual rate ÷ 12; empty basis is read as monthly | `G/util/EmiCalculator.java:26-41` | Yes (new flat schedule) |
| 2 | Loan row stores rate, basis (`NULL` = old one-time interest), fee percent, other fee, interest, total payable, frequency | `G/model/groupLoans/MemberLoan.java:29-50` | Terms copied; totals only compared |
| 3 | A member with an `APPLIED` or `ACTIVE` loan cannot apply again | `G/serviceimpl/groupLoans/MemberLoanServiceImpl.java:100-110` | Enforced by T-54; a second open loan is listed |
| 4 | Disbursement: one per loan, date is always the day it is entered, then the schedule is created and the loan is `ACTIVE` | `G/serviceimpl/groupLoans/LoanDisbursementServiceImpl.java:80-107` | Yes |
| 5 | First due date: next day for daily, else the next centre meeting day; then every day, week or month until disbursement date + tenure | `G/serviceimpl/groupLoans/LoanEmiServiceImpl.java:83-105` | First due date kept; the rest comes from the new schedule |
| 6 | Each instalment = total ÷ count, rounded; no correction on the last one | `G/serviceimpl/groupLoans/LoanEmiServiceImpl.java:118-127` | No: new schedule; difference compared (rule 14) |
| 7 | A payment pays open penalties first, oldest first, then instalments; "EMI only" skips penalties | `G/serviceimpl/groupLoans/LoanCollectionServiceImpl.java:219-239,253-285` | Replayed with the flag; split compared |
| 8 | One receipt per payment with EMI part and penalty part | `G/model/groupLoans/LoanCollectionReceipt.java:23-30` | Yes |
| 9 | Loan becomes `COMPLETED` when all instalments are paid | `G/serviceimpl/groupLoans/LoanCollectionServiceImpl.java:341-352` | `CLOSED` after replay |
| 10 | Penalty per overdue instalment by days late: ₹5 a day for days 1–7, then ₹10 a day to day 30, then a higher slab; the open row is recalculated each day; a new row after `PAID` or `WAIVED` | `G/serviceimpl/groupLoans/LoanPenaltyServiceImpl.java:55-126,159-175` | Final amount per row replayed |
| 11 | Penalty waiver stores who, why and when | `G/serviceimpl/groupLoans/LoanPenaltyServiceImpl.java:179-197` | Yes |
| 12 | Foreclosure: settlement = outstanding + penalty − waived penalty − rebate; penalties waived, instalments marked paid, loan `FORECLOSED` | `G/serviceimpl/groupLoans/LoanForeclosureServiceImpl.java:146-163,228-291` | Yes, through foreclosure replay |
| 13 | No payment reversal exists for group loans | `G/model/groupLoans/LoanCollection.java:11-32` (no reversal type) | Nothing to replay |
| 14 | Centre: meeting day and time as text, one agent as text, size | `G/model/groupLoans/centers/Center.java:30-43` | Mapped by T-54 §5 |

Member, nominee, centre membership, size request, document, tele-verification and fee rules: see `T-54` §3 rows
11 to 23.

## 4. Differs from legacy

| # | Legacy | New | Why (issue / decision) |
|---|---|---|---|
| 1 | Stored instalment rows and totals | Schedule and totals come from the ledger; legacy figures only compared | `CLAUDE.md` rule 7; decision 9 |
| 2 | Equal rounded instalments, sum may differ from the total | Ledger schedule adds up exactly | Ledger rule (`T-07`) |
| 3 | Penalty row changes every day | One charge per legacy row, with its final amount | Ledger charges are not rewritten |
| 4 | Fully paid loan is `COMPLETED` | `CLOSED` | Decision 6 |
| 5 | Text ids as links | Numeric keys; legacy id in `migrated_from` | `T-54` |
| 6 | Schedule rows copied nowhere else | `loan_emi` not copied | Rule 14 |
| 7 | Member active in two centres in legacy | Both rows are dropped (neither copied as active) and listed as `MEMBER_DOUBLE_ACTIVE_CENTRE` | Rule 8 (`uk_centre_member_active`) |
| 8 | `APPLIED` / `REJECTED` loan with no rate, tenure, frequency or interest basis | Application still copied (rule 10) with the `GL-STD` product terms as placeholders and listed as `TERMS_DEFAULTED`; no money is derived from them | Rule 10; listed under rule 1 (owner review 2026-12-29) |
| 9 | One-time interest (no basis) on every legacy loan, 12- and 18-month tenures | `ANNUAL` with rate × 12 ÷ tenure when it reproduces the stored interest exactly; the shown rate differs from legacy for 18-month loans (15 % flat → 10 % annual), the money does not | Owner 2026-12-30; rule 16 |

## 5. Database

**No Flyway file.** No change to `sn_core`, `sn_business`, `sn_group` structure.

Staging tables: the four `sn_legacy.migration_*` tables of T-45, unchanged. Group rows carry loan type `GROUP`.

Action seeds: none.

### Data from legacy

| Legacy table | New table | Check |
|---|---|---|
| Group rows of the loan settings tables | `sn_core.loan_product` (`GL-STD`), `loan_product_range`, `penalty_rule` | Values equal |
| `center` | `sn_group.centre`, `centre_agent` | Count; no-agent centres listed |
| `members` | `sn_group.member` | Count = legacy − listed |
| `nominees` | `sn_group.nominee` | Count |
| `center_member_mapping` | `sn_group.centre_member` | Count; double-active listed |
| `center_size_request` | `sn_group.centre_size_request` | Count |
| `member_loans` | `sn_group.member_loan_application`, `loan_account` | Count by status |
| `loan_televerification` | `sn_group.tele_verification` | Count per application |
| `loan_processing_fee`, `member_loans.miscellenous_fee` | `sn_group.processing_fee` | Sum received |
| `loan_disbursement` | `sn_group.disbursement`, journal | Sum = sum of principal |
| `loan_penalty` | `sn_group.loan_charge` | Net penalty per loan |
| `loan_collection_receipt` (and `loan_collection` without a receipt) | `sn_group.loan_receipt`, `loan_allocation`, journal | Sum; count; EMI / penalty split |
| `loan_foreclosure` | Foreclosure rows of the ledger | Count; settlement sum |
| `loan_emi` | Not copied (rule 14) | Compared |
| `member_files`, `nominee_files`, `loan_documents` | `T-29` | — |
| `settings` (group key / value) | Not copied; values listed in the report by key name | — |

## 6. Domain / DTOs

| Class / file | Package / path | New/Changed | Notes |
|---|---|---|---|
| `03b-group-masters`, `04b-group-loans-replay` | `tools/migration/steps/` | New | Follow §2 |
| Runner, `02-preflight`, `05-compare` | `tools/migration/` | Changed | `--loan-type`; group counts and checks |
| `sample_legacy.sql` | `tools/migration/testdata/` | Extended | Made-up group rows for every case in §11 |
| `GroupLoanMigrationRunner`, `GroupLoanMigrationService` | `group.migration` | New | `@Profile("migration")`; money only through ledger services; no class over ~400 lines |
| `PenaltyService.replayCharge` / `replayWaiver` | `ledger.penalty` | From T-45 | Must accept loan type `GROUP`; a test is added here |

## 7. Endpoints

N/A — no endpoint, so no action code.

## 8. Service logic

1. `02-preflight` (group part): check the T-54 group tables exist; count members, centres, loans by status, loans
   without interest basis, collections without a receipt, members with a bad or duplicate Aadhaar.
2. `03b-group-masters`: rule 4, then rule 5 in order.
3. `04b-group-loans-replay`: start the backend with the `migration` profile; for each legacy loan in id order copy
   the application and its pipeline rows; if disbursed and not yet migrated, run rule 13 in one transaction; on a
   rejection roll back that loan only and write a `migration_diff` line.
4. `05-compare` (group part): rule 18.

## 9. Screens

N/A — no screen.

## 10. Edge cases

- Legacy has no group rows at all: every group step ends "0 rows", not failed.
- T-54 tables missing in the target: `02-preflight` stops with the list.
- Member skipped: its loans are listed as "member missing", not failed.
- Legacy agent, collector or approver id that maps to no migrated user: the system user is used and the row is
  listed.
- `loan_collection` rows with no receipt: each is replayed as one payment of its amount on its date.
- Payment dated before the disbursement date, or payments above the receivable: that loan is rolled back and listed.
- Foreclosure row for a loan that is not `FORECLOSED` in legacy: listed, loan migrated without it.
- Centre meeting day text that is not a weekday or `DAILY`: the day cannot be left empty, so the centre is skipped
  and listed, together with its memberships and loans.
- Second run on the same dump: no new rows, same report.

## 11. Tests

**Backend integration (Testcontainers)** — made-up data only

| ID | Case | Expected |
|---|---|---|
| G1 | Weekly loan: disbursement and on-time payments | Schedule, receipts, allocations, balanced journal; totals equal the fixture |
| G2 | Daily and monthly loans | First due date as in the fixture; frequency kept |
| G3 | Loan with an open penalty, a paid penalty and a waived penalty | Charges and waiver present; net penalty equals the fixture |
| G4 | Payment with "EMI only" while a penalty is open | Penalty untouched; EMI part equals the fixture |
| G5 | Foreclosed loan with rebate and waived penalty | `FORECLOSED`, outstanding 0, rebate and waiver recorded |
| G6 | Fully paid loan | `CLOSED` |
| G7 | Loan without disbursement row, and loan without rate | Skipped and listed; nothing guessed |
| G8 | Loan without interest basis: one that fits the monthly formula, one that does not | First migrated, second skipped and listed |
| G9 | Second run | No duplicate row in any table |
| G10 | `replayCharge` / `replayWaiver` with loan type `GROUP` | Rows in `sn_group` only |
| G11 | Start-up without the `migration` profile | Group migration classes not loaded; `ArchitectureTest` passes |

**Tooling tests** (`tools/migration/test`, Node, MySQL container, run in the PR checks)

| ID | Case | Expected |
|---|---|---|
| N1 | Centres: bad meeting day, no agent | First skipped and listed, second copied and listed |
| N2 | Members: bad Aadhaar, duplicate Aadhaar, no centre | Flagged; skipped and listed; skipped and listed |
| N3 | Member active in two centres | Listed, no active row copied |
| N4 | Applications: `APPLIED`, `REJECTED`, disbursed | Statuses mapped; stage empty and listed when the code is unknown |
| N5 | `--loan-type group` on a target without business loans | Runs; business steps not started |
| N6 | Search of logs, staging tables and report for fixture names and phones | None found |

**Playwright**: none (no screen).

**Manual**

| ID | Steps | Expected |
|---|---|---|
| R1 | Local Docker, target after a full T-45 run, `--loan-type group --mode full` on a full legacy copy | No failed step; report saved |
| R2 | Run R1 again | Same counts, no new rows |
| R3 | Owner records decisions for open differences; run `05-compare` | No `OPEN` line left |

## 12. Rollback

Code: revert the PR. Data: rehearsals run on a local database that is recreated. In production (`T-31a`) the
rollback is the backup taken before the run.

## 13. Docs to update (docs-sync)

- [ ] `docs/architecture.md` §12: group migration uses the same runner and the ledger replay methods
- [ ] `docs/order-of-work.md`: T-14 depends on T-45 and T-54, not on T-42 and T-44
- [ ] `docs/developer-setup.md`: `--loan-type` option
- [ ] `docs/KNOWN_GAPS.md`: differences accepted by owner decision, by kind and count only
- [ ] `docs/base/database.md`, `api.md`, `screens.md`: no change

## 14. Assumptions

1. The owner's assignment of 2026-12-23 allows this spec to be drafted while T-45 and T-54 are approved but not
   merged, as was done for T-54 and T-45. It is built only after both are merged.
2. Staff, roles and all branches (business and group) are already in the target from T-45.
3. `PenaltyService.replayCharge` / `replayWaiver` (T-45) take the loan type, like `PostingService.replay`.
4. A legacy penalty is replayed once, with its final amount, dated at its creation. Day-by-day growth is not
   rebuilt.
5. `loan_document` rows need `member_file` rows, so they are copied with the files in T-29 (owner, §15 answer 2).
6. The loan account number follows the scheme T-45 uses for business loans.
7. The new flat schedule may give a different number of instalments or last amount than legacy; that is a listed
   difference for the owner, not an error.
8. The full legacy copy stays on the rehearsal machine and is never committed, uploaded or pasted.

## 15. Open questions

None open. The owner approved the drafted options on 2026-12-23:

| # | Question | Owner's answer |
|---|---|---|
| 1 | Old loans with one-time interest (no interest basis) | Those that fit the monthly formula are migrated; the rest are skipped and listed. No new interest method, no Flyway file |
| 2 | Group loan document rows | Copied in T-29, with the files |
| 3 | Applications still in the pipeline | Copied now; the stage stays empty and is listed when the group stage code does not exist yet |
