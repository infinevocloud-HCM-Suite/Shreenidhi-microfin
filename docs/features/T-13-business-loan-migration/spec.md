# T-13 — Copy business loans, rebuild schedules, replay receipts, and reconcile

| Field | Value |
|---|---|
| Status | APPROVED |
| Phase | D. Migration and Azure (D3) — `docs/order-of-work.md` |
| Loan type | Business (`sn_business.*` from local `sn_legacy.*`) |
| Branch | `feature/T-45-migration-tooling` (local migration prototyping branch beside `T-45` & `T-46`) |
| PR | — |
| Depends on | T-46 (APPROVED / local prototype), T-09 (`ScheduleGenerator`/`ScheduleService` MERGED), T-08 (`PostingService.replay`/`MigrationReceiptCommand` MERGED); decision 9 (DECIDED) |
| Approved by / date | Owner, 2026-12-21 |

## 1. Requirement

With `T-45` (trial settings/locations) and `T-46` (all locations, roles, merged staff, and `151` business customers)
working on `sn_legacy`, the owner needs **`T-13` (`04-loans-replay`, Business loan migration)** so every historical
and active business loan from `Dump20261218.sql` is migrated into `sn_business` accurately and reconciled loan by loan:

1. **Copy full business loan applications & stage records:** Migrate `sn_legacy.loan_applications`, `guarantors`,
   `televerification_records`, `processing_fee_records`, `shop_verification_records`, `disbursement_records`, and
   `agent_customer_assignments` into `sn_business.loan_application`, `guarantor`, `document_verification`,
   `tele_verification`, `processing_fee`, `shop_verification`, `disbursement`, and `agent_loan_assignment`.
2. **Rebuild schedules with the real calculator (`T-09`):** Create `sn_business.loan_account` for each disbursed
   loan and invoke `ScheduleService.write(LoanType.BUSINESS, ...)` (`ScheduleGenerator` + `InterestCalculator`, flat
   method, 360-day year, every calendar day per Decision 3) to generate daily `sn_business.loan_installment` rows.
3. **Carry legacy penalties & fees cleanly (`sn_business.loan_charge`):** Migrate `sn_legacy.penalty` (including
   waivers) into `sn_business.loan_charge` rows so historical receipts can allocate against penalties in
   chronological order.
4. **Replay historical receipts via `PostingService.replay` (`T-08`):** Process `sn_legacy.loan_transaction`
   (`PAYMENT_ADDED`) in chronological order using `MigrationReceiptCommand`, writing `sn_business.loan_receipt`,
   `sn_business.loan_allocation`, double-entry `sn_business.journal_entry` / `journal_line`, and instalment/balance
   updates through the single ledger write path (`CLAUDE.md` rule 7).
5. **Reconcile loan by loan (`05-compare`, Decision 9):** Compare `principal`, `total_receivable`, `total_paid`,
   `outstanding`, `penalty_total`, and `status` between `sn_legacy` and `sn_business` for every loan, flagging any
   discrepancy in `sn_legacy.migration_diff` without exposing PII and honoring saved choices in
   `sn_legacy.migration_decision`.

Out of scope for T-13:
- Group members, centres, and group loans (`T-14`).
- Customer/application Cloudinary files to private Blob Storage (`T-29`).
- Replaying individual daily `payment_collection` status ticks as separate receipts (receipts come from
  `loan_transaction` cash/digital inflows; `payment_collection` is legacy daily snapshot data).

## 2. Business rules

**Architecture & execution (`Decision E2`, `ArchitectureTest`, `CLAUDE.md` rule 7)**

1. **Offline CLI runner only (`@Profile("migration")`).** T-13 exposes **zero** HTTP controllers, `@Scheduled` jobs, or
   production Flyway migrations. Node CLI step `tools/migration/steps/04_loans_replay.js` invokes the Spring Boot
   application with `--spring.profiles.active=migration`, `spring.main.web-application-type=none`,
   `spring.task.scheduling.enabled=false`, and `spring.flyway.enabled=false`, authenticating strictly via `FLYWAY_USER`
   / `FLYWAY_PASSWORD` (refusing `sn_app` per `T-45` rule 6).
2. **One write path for money (`T-08`, `T-09`).** No SQL/script directly inserts `loan_installment`, `loan_receipt`,
   `loan_allocation`, `journal_entry`, or `journal_line`, nor mutates `loan_installment.paid_amount` or
   `loan_account.cached_outstanding`. Schedules come only from `ScheduleService.write`; disbursement GL entries come
   from `JournalService.postDisbursement`; payments come only from `PostingService.replay(LoanType.BUSINESS,
   MigrationReceiptCommand)`.
3. **PII boundary (`CLAUDE.md` rule 10).** Java SLF4J logs, Node stdout, `migration_run.counts_json`,
   `migration_diff`, and `migration_id_map` store only `APP-<id>`, `LOAN-<id>`, `CUST-<id>`, numeric counts, and
   `BigDecimal` money totals — never borrower/guarantor names, phones, Aadhaar, PAN, or addresses.
4. **Per-loan isolation & idempotency.** Each legacy loan (`loan_applications.id ASC`) runs cleanly inside its own
   atomic unit (`TransactionTemplate` / `REQUIRES_NEW`) after prerequisite stage data commits or in one unit per loan:
   - Loans already migrated (`sn_business.loan_account.migrated_from = String(appId)`) with matching checksum/replay
     markers are skipped idempotently on re-runs without duplicating receipts, charges, or schedules.
   - If `PostingService.replay` or validation rejects a dirty loan (e.g., missing customer from T-46 phone conflict,
     `AMOUNT_EXCEEDS_DUE`, `DATE_BEFORE_DISBURSEMENT`), roll back only that loan's ledger inserts, record a non-PII
     `OPEN` diff row in `sn_legacy.migration_diff`, and continue processing remaining loans.

**Stage tables & prerequisite mapping (`sn_legacy` → `sn_business`)**

5. **Applications (`sn_business.loan_application`).** For each row in `sn_legacy.loan_applications` (`ORDER BY id`):
   - Resolve `customer_id` (`migration_id_map('CUSTOMER', app.customer_id)`), `branch_id` (`migration_id_map('BRANCH',
     app.branch_id)`), and `product_id` (`sn_core.loan_product` where `code = 'BL-STD'`). If customer was quarantined in
     `T-46`, record `LOAN_PREREQ_MISSING` (`figure = 'customer_id'`) in `migration_diff` and skip application/loan.
   - Deterministic `application_number`: `APP-${branchCode}-${paddedAppId}` (max 30 U), `migrated_from = String(app.id)`.
   - Convert `DOUBLE` `loan_amount` / `existing_loan_amount` via `BigDecimal` scale 2 (`HALF_UP`), resolve
     `interest_rate` (`app.interest_rate` else `BL-STD.interest_rate`) & `rate_basis` (`MONTHLY`/`ANNUAL`),
     `tenure_months` (`app.tenure_months` else `loan_schedule.tenure` else `12`), normalize `current_stage`,
     `stage_status`, and overall `status` (`DISBURSED` when `loan_schedule`/`disbursement_records` exists; else mapped
     from stage: `REJECTED`, `APPROVED`, or `IN_PROGRESS`), `applied_on = submission_date`.
6. **Guarantors & verification records (`guarantor`, `document_verification`, `tele_verification`, `shop_verification`,
   `processing_fee`, `disbursement`, `agent_loan_assignment`).**
   - `guarantors`: normalize 10-digit Indian `phone`, 12-digit `aadhar`, optional customer link (`migration_id_map` match
     if valid), `seq_no` `1, 2, ...` per `loan_application_id`; quarantine invalid/missing required guarantor contact/Aadhaar
     rows with `GUARANTOR_HYGIENE` diff rather than failing the loan if optional or record cleanly when valid (see §15 #1).
   - `document_verification`: synthesize one `APPROVED` row (date = `submission_date`) for applications whose stage
     progressed past document verification (file bytes stay for `T-29`).
   - `televerification_records` → `tele_verification` rows (`APPLICANT`, `GUARANTOR_1`, `GUARANTOR_2` with mapped status).
   - `shop_verification_records` → `shop_verification` (boolean flags coerced to `0/1`, `result`, `remarks`, `visit_date`).
   - `processing_fee_records` → `processing_fee` (`fee_percent`, `fee_amount`, `gst_amount = 0.00`, `status = PAID`).
   - `disbursement_records` → `disbursement` linked to both `application_id` and `loan_id` (`collection_agent_user_id`
     mapped via `migration_id_map('USER', ...)` fallback `1`).
   - `agent_customer_assignments` → `agent_loan_assignment` (`PERMANENT`/`TEMPORARY`, `start_date = valid_from`,
     `end_date = COALESCE(DATE(ended_at), valid_to)`, `assigned_by`, `ended_by`, `end_reason`).

**Ledger rebuild & receipt replay (`loan_account`, `loan_installment`, `loan_charge`, `loan_receipt`, `loan_allocation`)**

7. **Loan account setup (`sn_business.loan_account`).** For each disbursed loan (`disbursement_records` or `loan_schedule`
   present):
   - Principal = `disbursement_records.disbursed_amount` (scaled `HALF_UP`, scale 2; fallback `loan_schedule.disbursed_amount`).
   - Terms: `interest_rate` from `COALESCE(loan_schedule.interest_rate_input, loan_applications.interest_rate,
     BL-STD.interest_rate)`, `rate_basis` from `COALESCE(loan_schedule.interest_basis, loan_applications.interest_basis,
     BL-STD.rate_basis)` (`MONTHLY`/`ANNUAL`), `interest_method = FLAT`, `repayment_frequency = DAILY`,
     `tenure_months = loan_schedule.tenure` (fallback `loan_applications.tenure_months`).
   - Deterministic `loan_number`: `BL-${branchCode}-${paddedLoanId}` (max 30 U), initial `status = ACTIVE`,
     `penalty_start_date` parsed from `BL-STD` `audit_log` `penaltyJobStartMonth.business` (`YYYY-MM-01`) or `disbursed_on`.
   - Call `ScheduleService.write(BUSINESS, loan.getId(), scheduleRequest)` (`skipSundays = false`, `skipHolidays = false`
     per Decision 3) and persist returned `total_interest`, `total_receivable`, `instalment_amount`, `instalment_count`,
     `start_date`, `end_date` onto `loan_account`, plus `JournalService.postDisbursement(...)`.
8. **Historical penalties & waivers (`sn_business.loan_charge`).** For each `sn_legacy.penalty` row (`ORDER BY id`):
   - Insert `charge_type = 'PENALTY'`, `period_key = COALESCE(penalty_period, 'PEN-' || id)`, `amount = penalty_amount`,
     `charged_on = COALESCE(DATE(create_date), disbursed_on)`, `reason`, `installment_id = NULL` (`V12` dropped
     `paid_amount`/`status`). Unique collisions on `(loan_id, charge_type, period_key, installment_id)` disambiguated
     by suffixing `'-' + penalty.id` when needed.
   - When `penalty.status = 'WAIVED'` (or waived amount > 0 per `penalty_history`), insert a paired negative
     `charge_type = 'WAIVER'` row (`amount = -(penalty_amount - COALESCE(paid_amount, 0))`, `approved_by` mapped or `1`,
     `charged_on = COALESCE(DATE(update_date), DATE(create_date), disbursed_on)`) so waived penalty does not block
     account closing or steal receipt allocations!
9. **Chronological receipt replay (`PostingService.replay`).** Process `sn_legacy.loan_transaction` for that loan in
   strict order `ORDER BY COALESCE(create_date, update_date), id`:
   - `PAYMENT_ADDED` (`paid_amount > 0`):
     - Check whether a matching `PAYMENT_REVERSAL` later cancels the same payment (`payment_collection_id` or same date &
       amount): flag `PAYMENT_REVERSAL` loans cleanly (`LOAN_REVERSAL_REVIEW` in `migration_diff`) rather than double-counting.
     - Clamp/check `receiptDate = DATE(create_date)` against `[disbursedOn, today]`; normalize `mode` (`CASH`, `UPI`,
       `BANK_TRANSFER`, `CHEQUE`, default `CASH`); for non-cash with blank `reference_number`, generate deterministic
       `MIG-REF-${tx.id}` (and log/disambiguate duplicate `(mode, reference)` keys safely).
     - Build `MigrationReceiptCommand(loanId, "MIG-BL-TXN-" + tx.id, amount, mode, ref, emiOnly, receiptDate,
       collectedBy, null, null, String(tx.id))` and execute `postingService.replay(LoanType.BUSINESS, cmd)`.
10. **Final status & closing (`loan_account.status`, `loan_status_history`).**
    - After replay completes, compare computed remaining balance (`DuesCalculator` via `PostingService.dues` or remaining
      allocations) and `loan_schedule.status`:
      - If remaining collectible balance is `0.00` (Decision 6 auto-close) or legacy `status` is `CLOSED`/`COMPLETED` with
        zero remaining balance → update `loan_account.status = 'CLOSED'`, `closed_on = lastReceiptDate` (or `end_date`),
        and write `sn_business.loan_status_history` (`ACTIVE` → `CLOSED`).
      - If legacy `status = 'FORECLOSED'` → update `FORECLOSED` (+ write `loan_status_history`).
      - Otherwise check whether any unpaid instalment `due_date < today` → keep `ACTIVE` (or mark `OVERDUE` per product
        grace/overdue threshold if `Dues` > 0; see §15 #4).

**Reconciliation (`05-compare` expanded for `T-13`)**

11. **Loan-by-loan comparison (`sn_legacy.migration_diff`).** For every legacy loan in `sn_legacy.loan_schedule`:
    - Compare `principal`, `total_receivable`, `total_paid` (legacy `loan_schedule.total_paid_amount` vs sum of `POSTED`
      `sn_business.loan_receipt.amount`), `outstanding` (`loan_schedule.total_outstanding_amount` vs `loan_account.cached_outstanding`),
      `penalty_net` (legacy non-waived penalties vs sum of `loan_charge` `PENALTY`+`WAIVER`), and `status`.
    - Flag differences `> ₹0.01` as `(BUSINESS, LOAN_RECONCILE, APP-<id>, <figure>)` in `sn_legacy.migration_diff`,
      honoring existing rows in `sn_legacy.migration_decision` (`status = 'RESOLVED'`).

## 3. Legacy behaviour (reference)

`D` = `Dump20261218.sql` DDL, `R` = `document-2026-12-02T14-14-33-490Z.md`.

| # | Rule as the legacy app does it | Legacy code / DDL (`file:line`) | Kept? |
|---|---|---|---|
| 1 | `loan_schedule` stores 1 summary row per loan (`total_paid_amount`, `emi_paid_amount`, `total_outstanding_amount`, `penalty_amount`, `DOUBLE` `interest_rate`, copied `customer_name`/`phone`) | `D`: `loan_schedule` | Replaced by `loan_account` + generated daily `loan_installment` rows (`T-09`); stale totals used only in `05-compare` reconciliation |
| 2 | Collections split across `payment_collection` (daily snapshot rows) and `loan_transaction` (`PAYMENT_ADDED`, `PAYMENT_REVERSAL`, `emi_applied_amount`, `penalty_applied_amount`, `emi_only`) | `D`: `loan_transaction`, `payment_collection` | Money replayed chronologically from `loan_transaction` through `PostingService.replay` (`T-08`) |
| 3 | `penalty` + `penalty_history` + `penalty_payment` track monthly penalties (`penalty_period`, `paid_amount`, `status`: `ADDED`/`PAID`/`WAIVED`) | `D`: `penalty*` | Mapped to `sn_business.loan_charge` (`PENALTY` + compensating negative `WAIVER`) |
| 4 | Business loans stay `ACTIVE` after full repayment until manually `CLOSED` | `R` (§1 High issues) | Auto-closed (`CLOSED` + `loan_status_history`) when post-replay remaining balance is `0.00` (Decision 6) |

## 4. Differs from legacy

| # | Legacy | New | Why (issue / decision) |
|---|---|---|---|
| 1 | 1 summary `loan_schedule` row recalculating daily dues | `ScheduleGenerator` writes daily `loan_installment` rows | `T-09`, `CLAUDE.md` rule 3 |
| 2 | `DOUBLE` rates/amounts & copied customer fields on applications/schedules | `DECIMAL(15,2)` / `DECIMAL(9,4)`, normalized FK links only | `T-07`, `CLAUDE.md` rule 2 |
| 3 | Stored `paid_amount` / `outstanding` mutated by 10 paths | Replayed receipts via `PostingService.replay` + immutable `loan_allocation` & `journal_entry` | `T-08`, Decisions A1 & A2 |
| 4 | Silent discrepancies between screen totals and transactions | Explicit `sn_legacy.migration_diff` loan-by-loan report + `migration_decision` carry-over | Decision 9 |

## 5. Database

**Production / app schemas:** **No new Flyway migration added by T-13.** Writes to existing `V2`/`V11`/`V12`/`V13` tables in `sn_business` and local `sn_legacy.migration_*` tables.

**Data mapping (`sn_legacy` → `sn_business`):**

| Legacy source (`sn_legacy`) | Target (`sn_business`) | Key matching & reconciliation |
|---|---|---|
| `loan_applications` | `loan_application` | `migrated_from = String(app.id)`, `application_number`, `customer_id`, `branch_id`, `BL-STD` `product_id` |
| `guarantors` | `guarantor` | Normalized phone/Aadhaar, `(application_id, seq_no)` |
| `televerification_records` / `shop_verification_records` / `processing_fee_records` / `disbursement_records` | `tele_verification`, `shop_verification`, `processing_fee`, `disbursement`, `document_verification` | 1-to-1 / multi-attempt records per `application_id` |
| `agent_customer_assignments` | `agent_loan_assignment` | `loan_id`, mapped `agent_user_id`, `PERMANENT`/`TEMPORARY`, `valid_from`..`ended_at` |
| `loan_schedule` + `disbursement_records` | `loan_account` + `loan_installment` (`ScheduleService.write`) + `journal_entry` (`DISBURSEMENT`) | `migrated_from = String(app.id)`, `BL-<branchCode>-<paddedId>`, schedule regenerated |
| `penalty` (+ `penalty_history`) | `loan_charge` (`PENALTY`, `WAIVER`) | Unique `(loan_id, charge_type, period_key, installment_id)` |
| `loan_transaction` (`PAYMENT_ADDED`) | `loan_receipt` + `loan_allocation` + `journal_entry`/`journal_line` via `PostingService.replay` | `request_id = 'MIG-BL-TXN-' + tx.id`, `migrated_from = String(tx.id)` |

## 6. Domain / DTOs (Backend CLI + Migration tool)

| Component | Path | Purpose |
|---|---|---|
| Offline Spring profile | `backend/src/main/resources/application-migration.yml` | Disables HTTP server (`web-application-type: none`), disables Flyway & `@Scheduled`, binds datasource to `FLYWAY_USER`/`FLYWAY_PASSWORD` |
| Java replay runner | `backend/src/main/java/com/shreenidhi/microfin/business/migration/BusinessLoanMigrationRunner.java` & helper service(s) | `@Profile("migration")` CLI `ApplicationRunner` migrating business loans, calling `ScheduleService`, `JournalService`, and `PostingService.replay` inside per-loan transactions |
| Node step orchestrator | `tools/migration/steps/04_loans_replay.js` | Validates preconditions, launches Java runner (`--spring.profiles.active=migration`), collects summary from `sn_legacy.migration_run` |
| Compare & preflight updates | `tools/migration/steps/02_preflight.js`, `05_compare.js`, `testdata/sample_legacy.sql`, `test/migration.test.js` | Loan preflight stats, full loan-by-loan reconciliation in `05-compare`, tests `M13–M17` |

## 7. Endpoints

**N/A** — offline `@Profile("migration")` CLI only (`Decision E2`).

## 8. Service logic (Per-loan execution)

1. `04_loans_replay.js` checks target baseline & `T-46` completion (`sn_legacy.migration_id_map` has `BRANCH` and `CUSTOMER` rows), refuses `sn_app`, and invokes `./mvnw spring-boot:run -Dspring-boot.run.profiles=migration` (or compiled test/app invocation) passing `--migration.step=business-loans`.
2. `BusinessLoanMigrationRunner` records a `migration_run` (`step_name = '04-loans-replay'`, `RUNNING`), loads lookups (`BL-STD` product terms, `migration_id_map`, existing `sn_business.loan_account.migrated_from`), and iterates `sn_legacy.loan_applications` ordered by `id`.
3. For each application: copy `loan_application` and stage records (`guarantor`, verifications, fee, disbursement); if disbursed and not already migrated:
   - Run an isolated per-loan transaction (`TransactionTemplate`):
     1. Insert `loan_account` (`status = ACTIVE`).
     2. Call `scheduleService.write(LoanType.BUSINESS, loanId, req)` + `journalService.postDisbursement(...)`.
     3. Insert `loan_charge` rows from `sn_legacy.penalty` (`PENALTY` and any `WAIVER`).
     4. Replay `sn_legacy.loan_transaction` inflows in ascending timestamp/ID order via `postingService.replay(LoanType.BUSINESS, MigrationReceiptCommand)`.
     5. Finalize `loan_account.status` (`CLOSED` / `FORECLOSED` / `ACTIVE`) + `loan_status_history`, and insert `agent_loan_assignment` + `migration_id_map('BUSINESS_LOAN', ...)`.
   - On `PostingException` / `ConflictException` / data conflict, catch per loan, roll back only that loan's ledger state, write `LOAN_REPLAY_CONFLICT` (`OPEN`) to `sn_legacy.migration_diff`, and increment `loansQuarantined`.
4. `05_compare.js` checks all migrated loans against `sn_legacy.loan_schedule`, records any figure mismatch `> ₹0.01` to `migration_diff`, respects `migration_decision`, and prints non-PII totals.

## 9. Screens

**N/A** — CLI migration tooling (`Decision E2`).

## 10. Edge cases

- **Quarantined customer from `T-46`:** Applications referencing unmigrated customers (`CUST-4`, etc. due to duplicate phone) are skipped cleanly with `LOAN_PREREQ_MISSING` in `migration_diff` without aborting valid loans.
- **Dirty `guarantors` data (missing 10-digit phone or 12-digit Aadhaar on historical applications):** Quarantining bad guarantor rows vs using clean placeholder formatting without stalling disbursement replay (see §15 #1).
- **Non-cash receipt with blank or duplicate `reference_number`:** Deterministic synthetic reference `MIG-REF-<txId>` prevents false `REFERENCE_REQUIRED` / `uk_loan_receipt_mode_reference` failures.
- **Loan with `PAYMENT_REVERSAL` or total collections exceeding `ScheduleGenerator` receivable:** Per-loan rollback + `LOAN_REPLAY_CONFLICT` diff row for owner inspection (`decide.js`).
- **Missing `BL-STD` rate override in `sn_legacy`:** Falls back `loan_schedule.interest_rate_input` → `loan_applications.interest_rate` → `BL-STD.interest_rate` (ignoring legacy `DOUBLE` annualized `loan_schedule.interest_rate` unless `interest_rate_input` & `loan_applications.interest_rate` are both null).
- **Re-runs:** Existing `sn_business.loan_account` matched by `migrated_from` skips schedule/receipt replay so receipts and journal entries are never double-posted (`MigrationReceiptCommand.requestId` also guards duplicates).

## 11. Tests

**Backend (`ArchitectureTest` + JUnit) & Migration integration suite (`tools/migration/test/migration.test.js`):**

| ID | Test | Given / When / Then |
|---|---|---|
| M13 | `business_loan_schedule_rebuild_and_receipt_replay` | Synthetic disbursed loan (`loan_schedule` + `disbursement_records` + daily `PAYMENT_ADDED` txns); `04-loans-replay` creates `loan_application`, `loan_account`, daily `loan_installment` rows (`ScheduleGenerator`), replayed `loan_receipt` + `loan_allocation` + balanced `journal_entry`/`journal_line` rows, matching `total_paid` |
| M14 | `penalties_and_waivers_replay_cleanly` | Loan with 1 open penalty and 1 waived penalty plus receipt; `PENALTY` & negative `WAIVER` `loan_charge` rows exist and receipt allocates penalty first without double-charging waived amount |
| M15 | `dirty_loan_overpay_quarantined_without_aborting_valid_loans` | One loan with payment exceeding total receivable alongside clean loans; bad loan rolls back and records `LOAN_REPLAY_CONFLICT` (`OPEN`), clean loans commit |
| M16 | `closed_loan_auto_closes_and_reruns_idempotently` | Fully repaid loan sets `loan_account.status = CLOSED` + `loan_status_history`; second run skips already-migrated loans with zero duplicate receipts/journal rows |
| M17 | `compare_reconciles_totals_and_carries_decisions` | `05-compare` compares `principal`, `total_receivable`, `total_paid`, `outstanding` (`> ₹0.01` diff creates `LOAN_RECONCILE`), and Decision-9 carry-over marks resolved |
| Arch | `ArchitectureTest` | All existing ArchUnit rules (`noPrintStreamInMain`, `noTimeNowWithoutClock`, `noFloatingPointFields`, module boundaries, `paidAmountOnlyWrittenByPosting`) pass after adding `BusinessLoanMigrationRunner` |

## 12. Rollback

- Local: Reset `sn-mysql-temp` (or `DELETE` in reverse FK order on `sn_business` test DB); revert commit on `feature/T-45-migration-tooling`.

## 13. Docs to update (docs-sync)

- [ ] `.claude/skills/migrate/SKILL.md` (document `04-loans-replay` active flow)
- [ ] `docs/tracker.md`

## 14. Assumptions

1. Prototype development runs on `feature/T-45-migration-tooling` using local `V13` tables (`loan_application`, `guarantor`, `tele_verification`, `shop_verification`, `processing_fee`, `disbursement`, `agent_loan_assignment`) already on `sn-mysql-temp`.
2. Daily calendar schedule (`skipSundays = false`, `skipHolidays = false`) matches Decision 3 for all legacy business loans.

## 15. Open questions

1. **Dirty `sn_legacy.guarantors` (optional/malformed phone or missing 12-digit Aadhaar on old loans):** Should `T-13` copy valid guarantors, skip malformed optional guarantors with a `GUARANTOR_HYGIENE` warning in `migration_diff`, and proceed with migrating the loan itself? *(Recommended: **Yes** — don't block an entire loan ledger replay because a historical guarantor row lacked a clean phone/Aadhaar.)*
2. **Legacy `PAYMENT_REVERSAL` / over-collection (`AMOUNT_EXCEEDS_DUE`) on `PostingService.replay`:** When a legacy loan has a reversed payment or slightly higher total receipts than `ScheduleGenerator`'s receivable, should `T-13` quarantine that specific loan to `LOAN_REPLAY_CONFLICT` (`OPEN` in `sn_legacy.migration_diff`) for owner review via `decide.js` while letting all clean loans replay? *(Recommended: **Yes** — never bypass `PostingService` invariant checks.)*
3. **Quarantined customers (`7` duplicate-phone customers in `T-46`):** Should loans belonging to a skipped/quarantined customer be skipped cleanly with `LOAN_PREREQ_MISSING` in `migration_diff`? *(Recommended: **Yes** — FK integrity requires a valid `sn_business.customer.id`.)*
4. **Open loan status (`ACTIVE` vs `OVERDUE`):** Keep unpaid/open migrated loans as `ACTIVE` during `T-13` so `T-11` (the overdue/NPA status job) transitions overdue loans consistently from schedule due dates? *(Recommended: **Yes** — matches Decision 6 / `T-11` ownership.)*
