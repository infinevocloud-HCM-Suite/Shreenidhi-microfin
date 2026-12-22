# T-45 — Migration tooling and trial sample copy

| Field | Value |
|---|---|
| Status | APPROVED |
| Phase | D. Migration and Azure (D1) — `docs/order-of-work.md` |
| Loan type | Both (tooling across `sn_core`, `sn_business`, `sn_group`, and local `sn_legacy`) |
| Branch | `feature/T-45-migration-tooling` (owner's session, local) |
| PR | — |
| Depends on | T-07 (MERGED), T-32 (MERGED, for product/settings targets), T-23 (PR-OPEN/APPROVED, for location targets); decisions E2, Q9 (DECIDED) |
| Approved by / date | Owner, 2026-12-21 |

## 1. Requirement

Before any production data is moved from the legacy Shreenidhi platform into the new schemas (`sn_core`,
`sn_business`, `sn_group`), the owner needs repeatable, versioned migration tooling that can:

1. Restore a dump of the legacy production database into an isolated local schema (`sn_legacy`) without ever
   touching the live legacy database (`CLAUDE.md` rule 11, `architecture.md` §12).
2. Run preflight hygiene checks on `sn_legacy` to discover dirty legacy data early (missing region links,
   duplicate names, conflicting staff contacts, missing settings).
3. Copy data in deterministic, re-runnable steps and produce a **loan-by-loan / entity-by-entity comparison
   report** (`sn_legacy.migration_diff`) with non-PII counts and totals, preserving the owner's Decision-9
   choices across repeated runs (`order-of-work.md` lines 18–20).
4. Execute a **trial copy of a small sample of masters** (M1): overwrite the Flyway-seeded default loan
   products/settings (`BL-STD`, `GL-STD`, ranges, penalty settings, go-live dates) with the legacy `loan_settings`
   values (`T-32` §5) and copy a small sample of locations (`state`, `region`, `branch`) to prove the end-to-end
   tooling before `T-46` and `T-13` are built.

Per **Decision E2** and **Decision Q9** (`docs/decisions.md`), migration is **not** part of the deployed Spring Boot
application and has **no** nightly rebuild job. It lives in `tools/migration/`, `.claude/skills/migrate/SKILL.md`,
and `.claude/agents/migration-runner.md`, and is run locally by the owner's session (and by a named person at
go-live per Decision N7 / `T-28` §5 `db-firewall.sh open primary`).

Out of scope for T-45:
- Full copy of all locations, roles, permission mappings, staff users, and business customers (`T-46`).
- Copying business loans, rebuilding schedules, and replaying receipts through `PostingService.replay` (`T-13`,
  though T-45 reserves the step slot and CLI hook in the runner).
- Copying group members, centres, and group loans (`T-14`).
- Moving customer documents from Cloudinary to Azure Blob (`T-29`).
- Final go-live cut-over (`T-31a`, `T-31b`).

## 2. Business rules

**Architecture & isolation (`architecture.md` §12, decisions E2, Q9)**

1. **Not runtime application code.** T-45 adds zero HTTP endpoints, zero UI screens, zero `@Scheduled` jobs,
   and zero production Flyway migrations (`sn_core`, `sn_business`, `sn_group` stay untouched). All migration
   logic lives under `tools/migration/`, `.claude/skills/migrate/`, and `.claude/agents/migration-runner.md`.
2. **Local staging schema `sn_legacy` only.** The legacy dump is restored into `sn_legacy` on the local MySQL
   server. `sn_legacy` is **never** created on production, **never** scanned by `AppGrantsFlywayCallback`, and
   dump/work artifacts (`tools/migration/work/`, `*.sql.gz`, `dumps/`) are gitignored.
3. **Live legacy DB untouched.** Migration scripts never connect to the legacy production host. Read-only
   ad-hoc checks against legacy remain strictly gated by `db-ro.js` and human approval (`CLAUDE.md` rule 11).
4. **PII boundary (`migration-runner` contract).** Real customer and staff rows (names, phones, Aadhaar, PAN,
   addresses, emails) must never enter the AI conversation, git commits, or log files (`CLAUDE.md` rule 10).
   - Scripts log only step names, durations, row counts, monetary totals, and non-PII keys/codes (`legacy_key`).
   - `migration-runner` returns only the summary table and non-PII difference list, mirroring `test-runner.md`.
5. **Secrets and legacy credentials excluded.** Legacy seed users, password hashes, properties files, and API
   keys in the dump are never copied to `sn_core` and never printed.

**Database user & safety guards**

6. **Migration DB credentials.** Scripts connect using `FLYWAY_USER` / `FLYWAY_PASSWORD` (`sn_migrate` or local
   migration owner), **never** `sn_app`. The runner fails immediately if the configured DB user is `sn_app`
   (since `sn_app` lacks privileges on `sn_legacy` and lacks `UPDATE` on immutable tables such as `audit_log` and
   later `loan_receipt`). Because `infra/mysql-init/02-users.sh` grants `sn_migrate` privileges only on
   `sn_core`, `sn_business`, and `sn_group`, local `01-restore` uses `MYSQL_ROOT_PASSWORD` (if set, `--target local`
   only) to recreate `sn_legacy` and grant `ALL PRIVILEGES ON sn_legacy.*` to `FLYWAY_USER` when `FLYWAY_USER`
   cannot yet create `sn_legacy` itself.
7. **Target environment guard.** The runner defaults to `--target local` (refusing non-localhost hosts). Running
   against Azure production requires explicit `--target prod`, an interactive confirmation, verification that a
   backup exists (`T-28` / `T-30`), and is restricted to go-live (`T-31a`/`T-31b`) — `T-45` only exercises local
   `--mode trial`.

**Staging tables & Decision-9 carry-over (`database.md`, `order-of-work.md`)**

8. **Run tracking (`sn_legacy.migration_run`).** Every step execution records `run_id`, `step_name`, `mode`
   (`TRIAL` | `FULL`), `started_at`, `finished_at`, `status` (`RUNNING` | `SUCCESS` | `FAILED`), `counts_json`
   (non-PII counts/totals only), and `error_summary`.
9. **Difference report (`sn_legacy.migration_diff`).** Comparison writes one row per discrepancy with
   `(run_id, loan_type, entity_kind, legacy_key, figure, legacy_value, new_value, difference, status)`. No
   customer names, phones, Aadhaar, or PAN are stored in `migration_diff`.
10. **Persistent loan-by-loan choices (`sn_legacy.migration_decision`).** Per Decision 9 and `order-of-work.md`,
    each owner choice (`LEGACY`, `NEW`, or `MANUAL` + `reason`) is stored keyed by
    `(loan_type, entity_kind, legacy_key, figure)`. When a fresh dump is restored, `01-restore` preserves
    `migration_decision` (or restores it from a local non-PII decisions export file `tools/migration/work/decisions.json`
    before dropping/reloading `sn_legacy`) so owner decisions carry over automatically across full re-runs.

**Deterministic step pipeline (M0)**

11. **Ordered steps.** `tools/migration/migrate.js` executes numbered steps idempotently, stopping on first
    failure:
    - `01-restore`: Restores the specified dump file into `sn_legacy` (dropping/recreating only `sn_legacy`),
      streaming with `FOREIGN_KEY_CHECKS=0` (required by the legacy `members.nominee_id` ↔ `nominees.member_id`
      circular foreign key), applies `tools/migration/sql/00_staging_tables.sql` (`migration_run`,
      `migration_diff`, `migration_decision`), re-imports saved local `decisions.json` if present, and checks
      that the expected legacy tables loaded (58 tables in the current production dump).
    - `02-preflight`: Verifies target schemas (`sn_core`, `sn_business`, `sn_group`) and Flyway baseline exist,
      then runs read-only hygiene and orphan checks on `sn_legacy` — covering both physical-FK hazards
      (`branch.region_id IS NULL`, duplicate `states.state_name`, `region.region_name` per state,
      `branch.branch_name` per `(region_id, loan_type)`, duplicate `users.email`/`phone_no`, missing
      `loan_settings` rows) and **unconstrained / VARCHAR-linked orphans** (`user_role_mapping`,
      `role_action_mapping`, `loan_schedule`, `loan_transaction`, `agent_customer_assignments`, `member_loans`,
      `center_member_mapping`, `loan_emi`, `loan_collection`) plus `DOUBLE`-typed money columns — reporting
      **counts and non-PII keys/codes only**.
    - `03-trial-masters` (M1): Executes the trial master copy (rules 12–14) with `created_by = 1` / `updated_by = 1`
      (`SystemUser.ID = 1`).
    - `04-loans-replay` (placeholder in T-45): Reserved step slot that prints `SKIPPED (implemented in T-13/T-14)`
      in T-45; defines the CLI hook for invoking the backend `ScheduleGenerator` / `PostingService.replay` runner
      in `T-13` / `T-14`.
    - `05-compare`: Compares `sn_legacy` figures against `sn_core` (and later `sn_business` / `sn_group`), writes
      `sn_legacy.migration_diff`, auto-marks differences covered by `migration_decision` as `RESOLVED`, and emits
      the summary table.

**Trial sample copy rules (M1)**

12. **Loan products & settings (`T-32` §5).** Overwrites the Flyway-seeded `BL-STD` and `GL-STD` defaults in
    `sn_core.loan_product`, `sn_core.loan_product_range`, `sn_core.penalty_rule`, and `sn_core.app_setting`
    (`golive.business_date`, `golive.group_date`) from `sn_legacy.loan_settings` (matching `loan_type = 'business'`
    and `'group'` when present; if only `'business'` exists in `loan_settings`, `GL-STD` retains its seeded
    defaults and `02-preflight` logs `groupSettingsMissing: true`), `loan_amount_range`, and
    `loan_amount_range_tenure`. Writes one `sn_core.audit_log` row (`schema_name = 'sn_core'`,
    `table_name = 'loan_product'`, `action = 'SETTING'`, `user_id = 1`, `reason = 'legacy settings imported'`,
    `before_json` / `after_json` snapshot including `penalty_job_start_month`). Idempotent: re-running updates
    in place without duplicating ranges or audit rows for the same `run_id` / identical snapshot.
13. **Sample locations (`T-23` §5).** In `TRIAL` mode (`--sample-limit N`, default `5`), copies up to `N` states,
    their regions (up to `N`), and their branches (up to `N`) into `sn_core.state`, `sn_core.region`,
    `sn_core.branch`:
    - Uses `states.state_id` / `region.region_id` / `branch.branch_id` when non-null and matching
      `^[A-Z][A-Z0-9]{1,9}$`, otherwise formats `S%02d`, `R%03d`, `B%03d` from legacy numeric `id` (`T-23` §3
      row 2).
    - Any legacy business branch with `region_id IS NULL` (`T-23` §5) is routed in `TRIAL` mode to an `"Unassigned"`
      region (`code = 'R000'`) under the primary state and flagged as a `WARN` in `02-preflight`.
    - Duplicate names within the same parent (which would violate `uk_state_name`, `uk_region_state_name`,
      `uk_branch_region_name_type`) are detected in `02-preflight`, skipped with a `migration_diff` row in
      `TRIAL` mode, and must be renamed in legacy before `T-46` full copy (`T-23` §5).
14. **Re-runnability.** Every insert/update in `03-trial-masters` matches on natural unique keys (`state.code`,
    `region.code`, `branch.code`, `loan_product.code`, `app_setting.setting_key`) using `ON DUPLICATE KEY UPDATE`
    or lookup-then-upsert so repeated runs over the same dump produce identical row counts.

## 3. Legacy behaviour (reference)

`J` = `be-main/src/main/java/sreenidhi/microfinanceSystem`, `M` = `be-main/src/main/resources/db/migration`.
Table/column shapes below are verified directly against the **DDL (`CREATE TABLE` only)** of production dump
`Dump20261218.sql` (58 tables in one schema; 57 on `utf8mb4_0900_ai_ci` and `flyway_schema_history` on
`utf8mb4_general_ci`) and the system review document (`document-2026-12-02T14-14-33-490Z.md`), alongside the
citations from approved specs `T-07`, `T-23`, and `T-32`.

| # | Rule as the legacy app does it | Legacy code / DDL (`file:line`) | Kept? |
|---|---|---|---|
| 1 | Excel import endpoints (`/payment-collection/import-excel`, `/migrate-payments`, `/loan-transaction/import-excel`) load rows directly into tables, bypassing balance rules | `features.md` ("Not carried over from legacy") | No → replaced by `/migrate` + `tools/migration/` + `PostingService.replay` |
| 2 | `loan_settings` (manual PK `id`, `UNIQUE (loan_type)`): `default_interest_rate`, `default_interest_basis`, `max_loan_amount`, `processing_fee_percent`, `penalty_amount`, `grace_days`, `go_live_date`, `penalty_job_start_month`; plus `loan_amount_range` (`loan_type`, `from_amount`, `to_amount`, `sort_order`), `loan_amount_range_tenure` (`range_id` FK→`loan_amount_range`, `tenure_months`), and `loan_settings_history` | `Dump20261218.sql` DDL (`loan_settings`, `loan_amount_range`, `loan_amount_range_tenure`, `loan_settings_history`); `J/model/LoanSettings.java:93-115`; `M/V7__R-08_loan_settings.sql:19-53` | Mapped into `BL-STD` / `GL-STD`, `loan_product_range`, `penalty_rule`, `app_setting`, and one `audit_log` row (`T-32` §5) |
| 3 | `states` (`state_id`, `state_name`), `region` (`region_id`, `region_name`, `state_id` FK→`states`), `branch` (`branch_id`, `branch_name`, `manager_id`, `region_id` **nullable** FK→`region`, `loan_type` DEFAULT `'GROUP'`); no unique keys on names within parent | `Dump20261218.sql` DDL (`states`, `region`, `branch`); `J/serviceimpl/groupLoans/StateServiceImpl.java:50`; `RegionServiceImpl.java:57`; `BranchServiceImpl.java:66`; `BusinessBranchServiceImpl.java:101-114` | Mapped to immutable `code`; NULL `region_id` → `"Unassigned"` region `R000`; duplicates reported (`T-23` §5) |
| 4 | Legacy schema mixes 58 tables in one DB: `members.nominee_id` ↔ `nominees.member_id` is a circular FK; group tables (`member_loans`, `loan_emi`, `loan_collection`, `loan_penalty`, `center_member_mapping`) and RBAC/money tables (`user_role_mapping`, `role_action_mapping`, `loan_schedule`, `loan_transaction`, `agent_customer_assignments`) have no physical FKs; `user`, `role`, `settings`, `penalty_run_log`, `daily_mail_logs` are legacy duplicates/logs | `Dump20261218.sql` DDL; `document-2026-12-02T14-14-33-490Z.md` (§"Database: one schema today, three in target") | `01-restore` uses `FOREIGN_KEY_CHECKS=0`; `02-preflight` checks unconstrained/VARCHAR orphans; `user`/`role`/`settings` never copied (`architecture.md` §12) |
| 5 | Production dump has `loan_collection` (`AUTO_INCREMENT=7591`) while `loan_collection_receipt` has `AUTO_INCREMENT=2` (group receipts from `be-gl` barely present in prod yet); `business_loan_fund_transaction` is absent | `Dump20261218.sql` DDL | Recorded for `T-14` design (`02-preflight` reports row counts of both) |

## 4. Differs from legacy

| # | Legacy | New | Why (issue / decision) |
|---|---|---|---|
| 1 | System Review page proposed a nightly rebuild job inside the Spring Boot app (`T-13`/`T-14`) | Local `/migrate` skill + `migration-runner` agent + `tools/migration/` scripts | Decision E2 & Q9 (`architecture.md` §12); keeps PII/dumps out of prod & repo |
| 2 | Legacy Excel imports bypass validation and ledger invariants | `04-loans-replay` calls `ScheduleGenerator` (`T-09`) and `PostingService.replay` (`T-08`) | `CLAUDE.md` rule 7 (one write path for money) |
| 3 | No reconciliation or conflict tracking | `sn_legacy.migration_diff` + persistent `sn_legacy.migration_decision` | Decision 9 (loan-by-loan choices carry over across re-runs) |
| 4 | Legacy seed defaults differ from live production `loan_settings` (`T-32` §5) | `03-trial-masters` overwrites `BL-STD`/`GL-STD` and `app_setting` from prod dump | `T-32` §5 & open question M1 |

## 5. Database

**Production / app schemas (`sn_core`, `sn_business`, `sn_group`):** **No Flyway migration added.** `sn_core`,
`sn_business`, and `sn_group` already contain the target tables (`T-07`, `T-32`, `T-23`). Keeping staging tables
strictly inside `sn_legacy` ensures `AppGrantsFlywayCallback` (`sn_core`, `sn_business`, `sn_group` allowlist) is
unaffected and `sn_legacy` never exists on production.

**Local staging tables (`tools/migration/sql/00_staging_tables.sql`, `sn_legacy` only):**

| Schema.table | New/Changed | Columns / notes |
|---|---|---|
| `sn_legacy.migration_run` | New (local) | `id` PK, `step_name`, `mode` (`TRIAL`/`FULL`), `started_at`, `finished_at`, `status`, `counts_json`, `error_summary` |
| `sn_legacy.migration_diff` | New (local) | `id` PK, `run_id` FK→`migration_run`, `loan_type`, `entity_kind`, `legacy_key`, `figure`, `legacy_value`, `new_value`, `difference`, `status` (`OPEN`/`RESOLVED`), `chosen_source` ∅, `reason` ∅ |
| `sn_legacy.migration_decision` | New (local) | `id` PK, `loan_type`, `entity_kind`, `legacy_key`, `figure`, `chosen_source` (`LEGACY`/`NEW`/`MANUAL`), `chosen_value` ∅, `reason`, `decided_at`; `UNIQUE(loan_type, entity_kind, legacy_key, figure)` |

```sql
-- tools/migration/sql/00_staging_tables.sql (applied to local sn_legacy only; NOT a Flyway migration)
CREATE TABLE IF NOT EXISTS sn_legacy.migration_run (
    id            BIGINT        NOT NULL AUTO_INCREMENT,
    step_name     VARCHAR(60)   NOT NULL,
    mode          VARCHAR(20)   NOT NULL,
    started_at    DATETIME(3)   NOT NULL,
    finished_at   DATETIME(3)   NULL,
    status        VARCHAR(20)   NOT NULL,
    counts_json   JSON          NULL,
    error_summary VARCHAR(1000) NULL,
    PRIMARY KEY (id),
    KEY ix_migration_run_step (step_name, started_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE IF NOT EXISTS sn_legacy.migration_diff (
    id            BIGINT        NOT NULL AUTO_INCREMENT,
    run_id        BIGINT        NOT NULL,
    loan_type     VARCHAR(20)   NOT NULL,
    entity_kind   VARCHAR(40)   NOT NULL,
    legacy_key    VARCHAR(64)   NOT NULL,
    figure        VARCHAR(64)   NOT NULL,
    legacy_value  VARCHAR(255)  NULL,
    new_value     VARCHAR(255)  NULL,
    difference    VARCHAR(255)  NULL,
    status        VARCHAR(20)   NOT NULL DEFAULT 'OPEN',
    chosen_source VARCHAR(20)   NULL,
    reason        VARCHAR(500)  NULL,
    PRIMARY KEY (id),
    KEY ix_migration_diff_run (run_id, status),
    KEY ix_migration_diff_key (loan_type, entity_kind, legacy_key, figure),
    CONSTRAINT fk_migration_diff_run FOREIGN KEY (run_id) REFERENCES sn_legacy.migration_run (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE IF NOT EXISTS sn_legacy.migration_decision (
    id            BIGINT        NOT NULL AUTO_INCREMENT,
    loan_type     VARCHAR(20)   NOT NULL,
    entity_kind   VARCHAR(40)   NOT NULL,
    legacy_key    VARCHAR(64)   NOT NULL,
    figure        VARCHAR(64)   NOT NULL,
    chosen_source VARCHAR(20)   NOT NULL,
    chosen_value  VARCHAR(255)  NULL,
    reason        VARCHAR(500)  NOT NULL,
    decided_at    DATETIME(3)   NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_migration_decision (loan_type, entity_kind, legacy_key, figure)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
```

**Action seeds:** **N/A** — migration runs locally over CLI with DB credentials, not through app endpoints.

**Data from legacy (M1 trial scope in T-45):**

| Legacy table.column (`sn_legacy`) | New table.column (`sn_core`) | Reconciliation check |
|---|---|---|
| `loan_settings` (`loan_type = 'business'`): `default_interest_rate`, `default_interest_basis`, `max_loan_amount`, `processing_fee_percent`, `grace_days`, `penalty_amount` | `loan_product` (`BL-STD`): `interest_rate`, `rate_basis`, `max_amount`, `processing_fee_percent`, `grace_days`; `penalty_rule`: `grace_days`, `amount` | Every column matches `sn_legacy.loan_settings` |
| `loan_settings` (`loan_type = 'group'`, if present) | `loan_product` (`GL-STD`) | Every column matches `sn_legacy.loan_settings` (else `BL-STD` seed preserved & logged) |
| `loan_amount_range` (`loan_type`, `from_amount`, `to_amount`, `sort_order`) + `loan_amount_range_tenure` (`range_id`, `tenure_months`) | `loan_product_range` (`min_amount`, `max_amount`, `tenures_months` sorted ascending, `sort_order`) | Range count per product; tenure set per range |
| `loan_settings.go_live_date` | `app_setting` `golive.business_date` / `golive.group_date` | Exact date match |
| `loan_settings_history` (`field_name`, `old_value`, `new_value`, `changed_by`, `changed_at`) + `loan_settings.penalty_job_start_month` | One `sn_core.audit_log` row (`action = 'SETTING'`, `user_id = 1`, `reason = 'legacy settings imported'`, `after_json` carries legacy snapshot) | 1 row present after import |
| `states` (`id`, `state_id`, `state_name`, sample up to `N`) | `state` (`code` from `state_id` or `S%02d`, `name`, `active = 1`) | Sample count matches; codes unique |
| `region` (`id`, `region_id`, `region_name`, `state_id`, sample up to `N`) | `region` (`code` from `region_id` or `R%03d`, `name`, `state_id`, `active = 1`; plus `R000` `Unassigned` if needed) | Sample count matches; every region resolves `state_id` |
| `branch` (`id`, `branch_id`, `branch_name`, `loan_type`, `region_id`, sample up to `N`) | `branch` (`code` from `branch_id` or `B%03d`, `name`, `loan_type`, `region_id`, `active = 1`) | Sample count matches; every branch resolves `region_id` |

## 6. Domain / DTOs (Tooling, skill, agent, scripts)

No Java backend classes or frontend files are added by T-45. Files created in the repo:

| Artifact | Path | Purpose |
|---|---|---|
| `/migrate` skill | `.claude/skills/migrate/SKILL.md` | Orchestrates steps `01`–`05` in order, enforces safety checks (`local` vs `prod` confirmation, `db-firewall.sh` at go-live), stops to ask owner on preflight errors or open diffs |
| `migration-runner` agent | `.claude/agents/migration-runner.md` | Subagent (like `test-runner.md`) that runs `node tools/migration/migrate.js ...` and returns **only** the summary table and non-PII difference list |
| CLI step runner | `tools/migration/migrate.js` | Node.js 24 CLI (`--step`, `--mode trial\|full`, `--target local\|prod`, `--dump <path>`, `--sample-limit 5`); loads DB config from env (`DB_HOST`, `DB_PORT`, `FLYWAY_USER`, `FLYWAY_PASSWORD`), enforces safety guards |
| DB & guard helper | `tools/migration/lib/db.js` | MySQL client wrapper (`mysql2`), checks user ≠ `sn_app`, blocks non-localhost without `--target prod`, redacts any accidental sensitive keys |
| Step modules | `tools/migration/steps/01_restore.js`, `02_preflight.js`, `03_trial_masters.js`, `04_loans_placeholder.js`, `05_compare.js` | Individual idempotent steps; `01_restore` imports `00_staging_tables.sql` and preserves `decisions.json` |
| SQL & synthetic fixture | `tools/migration/sql/00_staging_tables.sql`, `tools/migration/testdata/sample_legacy.sql` | Local staging DDL + 100% synthetic legacy dump fixture for automated tests |
| Decision CLI helper | `tools/migration/decide.js` | Records/exports owner Decision-9 choices into `sn_legacy.migration_decision` and `tools/migration/work/decisions.json` |
| Git ignore rules | `.gitignore` | Ignores `tools/migration/work/`, `tools/migration/dumps/`, `*.sql.gz` |

*(Dependency choice: `mysql2` + `tools/migration/package.json` with a lockfile, or invoking `mysql` CLI / JDBC; see §15 Open question #2.)*

## 7. Endpoints

**N/A** — migration is a local CLI/skill workflow (`E2`); the deployed Spring Boot API exposes no migration endpoint.

## 8. Service logic (Runner execution flow)

1. **Startup & guardrails (`migrate.js`):**
   - Read `DB_HOST`, `DB_PORT` (default `3306`), `FLYWAY_USER`, `FLYWAY_PASSWORD`. Fail fast (exit code `2`) if
     `FLYWAY_USER` is missing or equals `DB_USER` / `sn_app`.
   - If `DB_HOST` is not `localhost` / `127.0.0.1` and `--target prod` is not set, fail fast (exit code `2`).
   - If `--target prod` is set, require `--confirm-backup <backup-id>` (non-empty) and `--mode full`.
2. **Restore (`01_restore.js`):**
   - If `sn_legacy.migration_decision` exists, export its rows (non-PII keys + reasons) to
     `tools/migration/work/decisions.json`.
   - `DROP DATABASE IF EXISTS sn_legacy; CREATE DATABASE sn_legacy CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;`
   - Stream `--dump <path>` into `sn_legacy` via MySQL client with `FOREIGN_KEY_CHECKS=0` (required for the
     circular `members` ↔ `nominees` FK) without reading rows into Node memory or stdout.
   - Apply `tools/migration/sql/00_staging_tables.sql` and re-import `decisions.json` into
     `sn_legacy.migration_decision`.
3. **Preflight (`02_preflight.js`):**
   - Insert `migration_run` (`RUNNING`).
   - Assert `sn_core.flyway_schema_history` has V1..V5+ applied and `BL-STD`/`GL-STD` exist.
   - Run hygiene and orphan checks on `sn_legacy` (`loan_settings` presence per loan type, NULL `branch.region_id`,
     duplicate state/region/branch names within parent, duplicate `users.email`/`phone_no`, orphan counts across
     unconstrained `VARCHAR`/ID tables such as `user_role_mapping`, `loan_schedule`, `member_loans`, `loan_emi`,
     `loan_collection` vs `loan_collection_receipt`) and record aggregate counts in `counts_json`.
   - Mark `migration_run` `SUCCESS` (or `FAILED` on missing baseline).
4. **Trial masters (`03_trial_masters.js`):**
   - Run inside a transaction on `sn_core`:
     - Upsert `BL-STD` and `GL-STD` fields, `penalty_rule`, `loan_product_range`, and `app_setting` go-live dates
       from `sn_legacy.loan_settings` / `loan_amount_range` / `loan_amount_range_tenure`.
     - If settings changed vs pre-import state, insert one `sn_core.audit_log` row (`action = 'SETTING'`,
       `user_id = 1`, `reason = 'legacy settings imported'`).
     - Copy up to `--sample-limit` (default `5`) states, regions (creating `R000` `Unassigned` if any sampled
       branch has `region_id IS NULL`), and branches, skipping duplicate-name conflicts and logging them to
       `sn_legacy.migration_diff`.
   - Record counts in `sn_legacy.migration_run`.
5. **Loans placeholder (`04_loans_placeholder.js`):**
   - Log `SKIPPED — loan schedule rebuild (T-09) and receipt replay (T-08) are wired in T-13 / T-14` and exit `0`.
6. **Compare (`05_compare.js`):**
   - Compare `sn_legacy` settings and sampled master counts/codes against `sn_core`.
   - For each mismatch, check `sn_legacy.migration_decision`: if a matching decision exists, insert into
     `migration_diff` with `status = 'RESOLVED'`, `chosen_source`, `reason`; else `status = 'OPEN'`.
   - Print a structured, non-PII summary report (step counts, totals, open diff count, resolved diff count).

## 9. Screens

**N/A** — T-45 has no frontend screen (`E2`).

## 10. Edge cases

- **Missing or unreadable dump file:** `01-restore` aborts before dropping `sn_legacy` (exit code `2`).
- **Missing `BL-STD` / `GL-STD` or unmigrated target DB:** `02-preflight` fails cleanly before any write to `sn_core`.
- **Running as `sn_app` instead of `sn_migrate`:** blocked at startup (rule 6).
- **Re-running `03-trial-masters` on the same dump:** updates in place by natural key; does not create duplicate
  ranges, branches, or repeated `audit_log` rows when values are unchanged.
- **Legacy `branch.region_id IS NULL`:** handled in trial mode by creating/reusing `"Unassigned"` region `R000`
  under the first state and surfacing the count in `02-preflight`.
- **Duplicate names inside parent in legacy:** skipped with an `OPEN` row in `sn_legacy.migration_diff` (never
  crashes the whole batch on `uk_branch_region_name_type` / `uk_region_state_name` / `uk_state_name`).
- **Decision-9 carry-over across dump reload:** `01-restore` backs up `migration_decision` to local
  `decisions.json` before `DROP DATABASE sn_legacy`, then restores it so prior choices survive fresh dumps.
- **Accidental remote host:** refused unless `--target prod --confirm-backup <id>` is explicitly passed.

## 11. Tests

**Migration tooling integration tests (`tools/migration/test/migration.test.js` using MySQL 8.4 / Testcontainers
or local test DB + `tools/migration/testdata/sample_legacy.sql`):**

| ID | Test | Given / When / Then |
|---|---|---|
| M1 | `refuses_app_user_and_remote_host` | Running `migrate.js` with `FLYWAY_USER=sn_app` or remote `DB_HOST` without `--target prod` exits non-zero before touching DB |
| M2 | `restore_creates_staging_and_preserves_decisions` | Given an existing `sn_legacy.migration_decision` row; run `01-restore` with `sample_legacy.sql`; `sn_legacy` tables load and the decision row survives |
| M3 | `preflight_reports_hygiene_counts_without_pii` | `sample_legacy.sql` includes 1 branch with `region_id NULL` and 1 duplicate branch name; `02-preflight` reports exact counts (`nullRegionBranches: 1`, `duplicateBranchNames: 1`) and stdout contains zero PII strings |
| M4 | `trial_copy_overwrites_settings_and_samples_masters` | Run `03-trial-masters --sample-limit 3`; `BL-STD`/`GL-STD`, ranges, `app_setting` match `sample_legacy.sql`, 1 `audit_log` SETTING row exists (`created_by = 1`), and ≤ 3 states/regions/branches are copied (`R000` created for NULL `region_id`) |
| M5 | `idempotent_rerun_produces_identical_counts` | Run `03-trial-masters` a second time; row counts in `sn_core` and `audit_log` do not increase |
| M6 | `compare_records_diffs_and_applies_decision_carryover` | Inject a difference, run `05-compare` → 1 `OPEN` row in `migration_diff`; record choice via `decide.js`, re-run `01-restore` + `05-compare` → row is `RESOLVED` with carried reason |

**Repo harness & regression checks:**
- `node .claude/scripts/check-harness.js` passes (0 findings; no secrets, no hardcoded passwords).
- Existing `backend` (`./mvnw -q verify`) and `frontend` checks remain untouched and green.

## 12. Rollback

- **Local trial (`sn_legacy`):** `DROP DATABASE IF EXISTS sn_legacy;` (zero impact on production or git).
- **Local `sn_core` trial data:** restore the pre-trial local Docker MySQL snapshot (`sn-mysql-data`) or reset local
  dev volume (`docker compose -f infra/docker-compose.yml down -v` and restart backend to re-run Flyway).
- **Code/tooling:** revert the `T-45` PR (no Flyway migrations or runtime app code exist to roll back).

## 13. Docs to update (docs-sync)

- [ ] `docs/base/database.md` (confirm `sn_legacy.migration_run`, `migration_diff`, `migration_decision` columns)
- [ ] `docs/architecture.md` (§12 if runner command/file names change)
- [ ] `docs/developer-setup.md` (how to install `tools/migration` dependencies and run a local trial)
- [ ] `docs/KNOWN_GAPS.md` (if any legacy schema anomalies are uncovered during trial)
- [ ] `docs/tracker.md`

## 14. Assumptions

1. **Node.js 24 CLI in `tools/migration/`.** Node.js 24 is already required by `docs/developer-setup.md` and used
   by `.claude/scripts/`; writing `tools/migration/` in Node.js avoids adding a separate Python/Gradle runtime and
   keeps `04_loans_placeholder.js` able to invoke a backend Java CLI runner in `T-13`/`T-14` (`./mvnw` or jar).
2. **`mysql` CLI available locally (or via `docker exec sn-mysql mysql`)** for streaming `01-restore` dumps cleanly
   without buffering large SQL dumps in Node memory.
3. **Target `sn_core` already migrated.** `T-45` assumes `sn_core` has Flyway migrations through at least `T-32`
   (`V5`) and `T-23` (`V13`) applied before `03-trial-masters` runs.
4. **Trial copy runs on a local disposable/dev DB.** Because `03-trial-masters` writes sample rows into `sn_core`,
   developers/owner run trials against the local `sn-mysql` container, never against production.

## 15. Open questions

1. **Legacy `loan_settings.penalty_job_start_month` (`varchar(7)`) and missing `group` settings row:** Verified from
   `Dump20261218.sql` DDL (`loan_settings`, `loan_amount_range`, `loan_amount_range_tenure`, `states`, `region`,
   `branch` columns are now confirmed). Should `T-45` only record `penalty_job_start_month` inside the `audit_log`
   import snapshot for `T-13` to consume on `loan_account.penalty_start_date`, or also store it in a new
   `app_setting` key? *Suggestion: keep it in the `audit_log` snapshot for now (T-45 adds no Flyway migration) and
   let `T-10`/`T-13` consume it per loan.*
2. **MySQL driver vs `mysql` CLI only:** Should `tools/migration/` use `mysql2` (`package.json` + lockfile) for
   structured queries and transactions in steps `02`–`05`, or pure `mysql` CLI calls? *Suggestion: `mysql2` for
   steps `02`–`05` (clean transactions, parameterized queries, no shell escaping issues) + `mysql` CLI solely for
   streaming the `.sql` dump in `01-restore`.*
3. **`mysql` binary on Windows vs Docker:** When running on the owner's Windows machine with `infra/docker-compose.yml`,
   should `01-restore` default to piping into `docker exec -i sn-mysql mysql` if local `mysql.exe` is not on `PATH`?
   *Suggestion: auto-detect `mysql` on `PATH`, else fall back to `docker exec -i sn-mysql mysql` when `DB_HOST` is
   `localhost`.*
