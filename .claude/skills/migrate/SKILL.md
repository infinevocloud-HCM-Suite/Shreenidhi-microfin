---
name: migrate
description: Run and reconcile data migration from a locally restored legacy production dump (`sn_legacy`) into `sn_core`, `sn_business`, and `sn_group` using `tools/migration/`. Enforces PII isolation via the `migration-runner` agent, DB/environment safety guards, legacy dependency order, and Decision-9 carry-over. Use when the owner runs /migrate.
---

# /migrate [--mode trial|full] [--target local|prod] [--step <name>] [--dump <path>]

Local, deterministic migration workflow (`docs/architecture.md` §12, decisions `E2`, `Q9`, `N7`, `9`). Migration is **never** part of the deployed Spring Boot app and **never** runs automatically on a schedule.

## 0. Non-negotiable Rules & Safety Guards

1. **PII & secret isolation (`CLAUDE.md` rules 8, 10, `architecture.md` §12):**
   - Never run ad-hoc `SELECT` queries on `sn_legacy` customer/staff/loan rows into this conversation.
   - Delegate all script execution to the **`migration-runner`** agent (`.claude/agents/migration-runner.md`), which returns **only** step status, row counts, aggregate monetary totals, and non-PII `sn_legacy.migration_diff` rows.
   - Never copy legacy seed users (`user`, `role`), legacy password hashes (`users.password`), or properties/credentials from the dump.
   - Never commit dump files (`*.sql`, `*.sql.gz`), `sn_legacy` exports, or `tools/migration/work/` outputs.
2. **Database user & target host guards (`T-45` §2 rules 6–7):**
   - Scripts must connect with `FLYWAY_USER` / `FLYWAY_PASSWORD` (`sn_migrate` or local owner), **never** `sn_app` (which lacks `sn_legacy` access and cannot write immutable tables like `audit_log` or `loan_receipt`).
   - Default target is `--target local` (`localhost` / `127.0.0.1`). Any non-localhost host requires explicit `--target prod --confirm-backup <backup-id>` and `--mode full` (go-live `T-31a`/`T-31b` only; on Azure production also open/close firewall with `db-firewall.sh` per `T-28`).
   - Never write to or alter the live legacy database (`CLAUDE.md` rule 11).
3. **One write path for money (`CLAUDE.md` rule 7):**
   - Schedules are rebuilt via `ScheduleGenerator` (`T-09`); historical payments are replayed chronologically via `PostingService.replay` (`T-08`). Never copy stale legacy totals (`loan_schedule` balances, `payment_collection`, `loan_emi` paid flags) directly.

## 1. Legacy Source Reference (Verified 58-Table Structure)

Derived from `Dump20261218.sql` DDL and `document-2026-12-02T14-14-33-490Z.md`:

### A. Legacy Table Groups & Target Mapping

| Legacy group (58 tables in 1 schema) | Legacy tables | Target & owning ticket |
|---|---|---|
| **Settings & calendar** | `loan_settings` (manual PK `id`, `UNIQUE(loan_type)`), `loan_amount_range`, `loan_amount_range_tenure`, `loan_settings_history` | **T-45 Part A** (`03-masters` / `03-trial-masters`) → `sn_core.loan_product` (`BL-STD`/`GL-STD`), `loan_product_range`, `penalty_rule`, `app_setting` (`golive.*`), `audit_log` |
| **Locations** | `states`, `region`, `branch` (`region_id` **nullable**) | **T-45 Part A** → `sn_core.state`, `region`, `branch` |
| **Identity & RBAC** | `users` (`user_id = '10000+id'`), `roles`, `actions`, `role_action_mapping`, `user_role_mapping`, `user_branch_mapping` | **T-45 Part A** → `sn_core.user_login`, `users`, `roles`, `role_permission`, `user_role`, `user_branch` |
| **Business customers & pipeline** | `customer`, `loan_applications`, `guarantors`, `televerification_records`, `processing_fee_records`, `shop_verification_records`, `disbursement_records`, `agent_customer_assignments` | **T-45 Part A** (`customer`) & **T-45 Part B** (after `T-34`/`T-54`) → `sn_business.*` |
| **Business money (rebuilt/replayed)** | `loan_schedule`, `payment_collection`, `loan_transaction`, `penalty`, `penalty_payment`, `penalty_history` | **T-45 Part B** (after `T-34`/`T-54`) → `sn_business.loan_account`, `loan_installment` (rebuilt), `loan_receipt` + `loan_allocation` (replayed), `loan_charge` |
| **Group members, centres & pipeline** | `members` ↔ `nominees` (**circular FK**), `center`, `center_member_mapping`, `center_size_request`, `member_loans`, `loan_documents`, `loan_televerification`, `loan_processing_fee`, `loan_disbursement` | **T-14** → `sn_group.*` |
| **Group money (rebuilt/replayed)** | `loan_emi`, `loan_collection`, `loan_collection_receipt`, `loan_penalty`, `loan_foreclosure` *(note: prod `loan_collection` holds history while `loan_collection_receipt` is near-empty)* | **T-14** → `sn_group.loan_account`, `loan_installment`, `loan_receipt`, `loan_allocation`, `loan_charge`, `foreclosure` |
| **Customer files** | `loan_files`, `shop_verification_files`, `disbursement_files`, `member_files`, `nominee_files`, `loan_documents` | **T-29** → private Blob `FileStore` + file tables |
| **Dropped / not migrated** | `user`, `role`, `settings`, `penalty_run_log`, `report_scheduler_log`, `daily_mail_logs`, `flyway_schema_history` *(collation `utf8mb4_general_ci`; all other 57 tables `utf8mb4_0900_ai_ci`)* | **Never copied** |

### B. Dependency Order & Known Legacy Hazards

- **Physical FK order:** `states` → `region` → `branch` → (`user_branch_mapping`, `loan_applications`, `center`); `loan_amount_range` → `loan_amount_range_tenure`; `customer` → `loan_applications` → (`guarantors`, `loan_files`, `televerification_records`, `processing_fee_records`, `shop_verification_records` → `shop_verification_files`, `disbursement_records`, `disbursement_files`); `members` ↔ `nominees` (circular FK); `email_schedule_config` → `email_schedule_recipients`.
- **Unconstrained / `VARCHAR`-linked tables (orphan risk — must check in `02-preflight`):** `user_role_mapping`, `role_action_mapping`, `loan_schedule`, `payment_collection`, `loan_transaction`, `penalty*`, `agent_customer_assignments`, and all `member_loan_id` / `member_id` / `center_id` group tables.
- **Schema mismatches handled by steps:**
  1. `branch.region_id IS NULL` → route to `"Unassigned"` region `R000` in trial / report in preflight.
  2. Duplicate names inside parent (`states`, `region`, `branch`) → blocked by new unique keys (`uk_state_name`, `uk_region_state_name`, `uk_branch_region_name_type`); report in `02-preflight` and fix in legacy before full copy.
  3. Duplicate `users.email` / `users.phone_no` across distinct people → report counts/ids in `02-preflight`.
  4. `DOUBLE` fields (`loan_applications.loan_amount`, `existing_loan_amount`, `processing_fee_records.amount_paid`, `disbursement_records.disbursed_amount`, `loan_schedule.interest_rate`, `agent_customer_assignments.loan_amount`, `members.monthly_income`) → convert to `DECIMAL(15,2)` / `DECIMAL(9,4)` with `HALF_UP`.

## 2. Ordered Migration Steps

Run via **`migration-runner`** (`node tools/migration/migrate.js ...`). Stop on any non-zero exit or blocking preflight error.

1. **`01-restore` (`--dump <path>`):**
   - Back up `sn_legacy.migration_decision` (non-PII Decision-9 keys + reasons) to `tools/migration/work/decisions.json`.
   - Recreate `sn_legacy` (`utf8mb4_0900_ai_ci`) and stream `<path>` with `FOREIGN_KEY_CHECKS=0` (required for `members` ↔ `nominees`).
   - Apply `tools/migration/sql/00_staging_tables.sql` (`migration_run`, `migration_diff`, `migration_decision`, `migration_id_map`) and restore `decisions.json`.
2. **`02-preflight`:**
   - Verify target `sn_core.flyway_schema_history` version, `BL-STD`/`GL-STD` seed presence, and report missing Part B tables (`T-34` / `T-54`; pass `--require-part-b` to stop if any are missing).
   - Run hygiene & orphan checks across physical FKs, unconstrained `VARCHAR`/ID tables, `users` duplicates, and `customer` hygiene; output counts and non-PII keys only.
   - **Gate:** If blocking duplicates or unmapped orphans exist in `full` mode, stop and list them for owner cleanup before copying.
3. **`03-trial-masters` (`--mode trial`) / `03-masters` (`--mode full`, T-45 Part A):**
   - `--mode trial`: Overwrite `BL-STD`/`GL-STD`, `loan_product_range`, `penalty_rule`, and `app_setting` (`golive.*`) from `sn_legacy.loan_settings` / `loan_amount_range*`; write 1 `sn_core.audit_log` row (`action = 'SETTING'`, `user_id = 1`, snapshot includes `penalty_job_start_month`); copy up to `--sample-limit` (default `5`) `states` → `region` → `branch`.
   - `--mode full`: Copy all `states` → `region` → `branch` (respecting `BRANCH_REGION` decisions or `R000` `'Unassigned'`), `roles` → `role_permission` (crosswalk checked against `permission` and `T-05` fit, `ADMIN` preserved, agent roles flagged single-branch and listed), merged `user_login` (`password_hash = '!'`, `must_reset_password = 1`) + `users` + `user_role` + `user_branch` (merged groups listed by coded key), and `sn_business.customer` (deriving `branch_id` from `loan_applications`, skipping dirty/duplicate/no-application rows into `migration_diff`), recording non-PII mappings in `sn_legacy.migration_id_map`.
4. **`04-loans-replay` (T-45 Part B, after `T-34`/`T-54`; `T-14` group loans separate):**
   - `--mode trial`: Logs `SKIPPED` cleanly.
   - `--mode full`: Stops cleanly if `T-34`/`T-54` target tables are missing. Otherwise invokes the offline `@Profile("migration")` Java runner (`BusinessLoanMigrationRunner`, zero web endpoints) using `ScheduleService.write` (`T-09`), `JournalService.postDisbursement`, and ledger replay methods, skipping/rolling back invalid loans per-loan into `sn_legacy.migration_diff`.
   - `T-14` (future): Replays `sn_group` members, centres, and group loans.
5. **`05-compare`:**
   - Compare `sn_legacy` settings, table counts (states, regions, branches, roles, users, customers), and (once `04-loans-replay` has run) loan-by-loan figures against `sn_core`/`sn_business`/`sn_group`.
   - Write discrepancies to `sn_legacy.migration_diff`; auto-resolve rows matching `sn_legacy.migration_decision`.
   - **Gate (Decision 9):** If `OPEN` rows remain in `migration_diff`, stop and present the non-PII difference list to the owner; record choices via `node tools/migration/decide.js` and re-run `05-compare` (or full pipeline) until clean.

## 3. Reporting Format (Return to Owner)

Relay only the `migration-runner` output:
- Run ID, mode (`TRIAL` / `FULL`), target (`local` / `prod`), and step status table (`PASS` / `SKIPPED` / `FAIL`).
- Preflight hygiene counts (non-PII).
- Entity counts & monetary totals (`legacy` vs `new`).
- `migration_diff` summary (`OPEN` vs `RESOLVED` count, plus non-PII `legacy_key`, `figure`, `legacy_value`, `new_value`, `difference` for open items).
