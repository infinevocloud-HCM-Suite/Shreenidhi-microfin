# Database design

> **Status: DRAFT, awaiting approval** (written 2026-12-03). Built from [architecture.md](../architecture.md),
> [features.md](features.md), the decisions in [open-questions.md](open-questions.md) and the legacy entities
> described in [review/04-loan-life-cycle.md](../review/04-loan-life-cycle.md) and
> [review/02-design-detail.md](../review/02-design-detail.md). Column names are proposals until each ticket's spec
> fixes them; the spec's Flyway script is the final word, and `/docs-sync` updates this file from it.

## Conventions (every table)

| Rule | Detail |
|---|---|
| Keys | `id BIGINT AUTO_INCREMENT PRIMARY KEY`. Every reference is a numeric foreign key. Readable numbers (loan number, receipt number, member number) are display columns, unique, never used as keys |
| Who did it | `created_at DATETIME(3) NOT NULL`, `created_by BIGINT NOT NULL`, `updated_at DATETIME(3)`, `updated_by BIGINT`. Filled by JPA auditing from `CurrentUser`; jobs use the system user (id 1). Not listed per table below |
| Money | `DECIMAL(15,2) NOT NULL DEFAULT 0`. Rates `DECIMAL(9,4)`. Never float |
| Dates | `DATE` for business dates (due, receipt, disbursement); `DATETIME(3)` for timestamps. All in IST; the server and JDBC connection are set to `Asia/Kolkata` |
| Status columns | `VARCHAR(30)` holding an enum name written in the Java enum; values are listed per table |
| Soft delete | `active TINYINT(1) NOT NULL DEFAULT 1` where a row can be retired (users, roles, products, branches, lookups). Nothing is hard-deleted |
| Names | lower snake_case; schema `sn_core`, `sn_business`, `sn_group`; collation `utf8mb4_0900_ai_ci` |
| Cross-schema | A loan schema may reference `sn_core` by id (no physical FK across schemas; checked in code). `sn_core` never references a loan schema. `sn_business` and `sn_group` never reference each other |
| Flyway | One folder, `V<n>__T-xx_<desc>.sql`, each statement names its schema; history table `sn_core.flyway_schema_history` |
| Database users | `sn_migrate` runs Flyway (DDL owner). `sn_app` runs the application: `SELECT, INSERT` only on `loan_allocation`, `loan_receipt`, `loan_charge` (both loan schemas), `sn_core.audit_log` and `sn_core.stage_event` (T-47); `SELECT` only on `flyway_schema_history`; `SELECT, INSERT, UPDATE, DELETE` on the other allowlisted tables (the 10 T-32 tables `loan_product`, `loan_product_range`, `penalty_rule`, `penalty_slab`, `product_document`, `app_setting`, `holiday`, `financial_year`, `lookup_type`, `lookup_value` were added to the allowlist _(T-32)_, `menu_item`, `role_phone_bar` _(T-06)_, and `agent_loan_assignment` _(T-36)_). Grants are applied by `AppGrantsFlywayCallback` after each migrate (fail-closed on an unknown table); users and schemas come from `infra/mysql-init` _(T-07)_ |
| Indexes | Every FK column; every column used by a list filter (status, dates, branch); unique keys as listed |

Legend in the tables below: **PK** primary key · **FK→** foreign key · **U** unique · **I** indexed · ∅ nullable.

---

## sn_core: identity, permissions, masters, settings, audit

### Identity and permissions

| Table | Purpose | Columns |
|---|---|---|
| `user_login` | One login per person | `id` PK · `username` U · `email` U ∅ · `phone` U ∅ (`uk_user_login_phone` V9 _(T-24)_) · `password_hash` (BCrypt 12; `!` for id 1 and migrated staff) · `must_reset_password` TINYINT · `failed_attempts` INT · `locked_until` DATETIME ∅ · `last_login_at` ∅ · `sessions_valid_after` DATETIME(3) ∅ (cut-off: tokens issued before it are refused, whole seconds; set by `SessionRevoker.revokeAll` on admin reset, admin end-all, own password change, T-24 deactivation) _(T-04)_ · `active`. Login id = `username`, or `email` when it contains `@` (case-insensitive). Lockout: 5 failures → `locked_until = now + 15 min`, counter 0 (row locked `FOR UPDATE`); a successful login or admin reset clears both. No users are seeded by Flyway: `FirstAdminBootstrap` creates one admin from `APP_BOOTSTRAP_ADMIN_*` when no active `system_role = 1` holder exists (`must_reset_password = 1`, one `user_role` per active system role, `audit_log` INSERT) _(T-01)_ |
| `users` | Staff profile | `id` PK · `login_id` FK→user_login U · `first_name` · `last_name` ∅ · `employee_code` U ∅ · `designation` ∅ · `default_workspace` (BUSINESS, GROUP; CHECK `ck_users_default_workspace` _(T-05)_) ∅ (`NULL` = ask each time; effective only when the user holds two workspaces and the stored value fits _(T-05)_) · `active` |
| `roles` | Named permission set | `id` PK · `code` U · `name` (U with `loan_type`, `uk_roles_name_type` V9 _(T-24)_) · `description` ∅ · `loan_type` (BUSINESS, GROUP, BOTH; CHECK `ck_roles_loan_type`) · `system_role` TINYINT (cannot be deleted) · `single_branch` TINYINT (`0` default; V9 _(T-24)_: `1` restricts active holders to one active branch per loan type) · `penalty_waive_limit` DECIMAL(15,2) ∅ (largest balance a holder of `penalty.waive` may waive; null = unlimited; the caller's limit is the largest over their active roles holding the action, any null = unlimited) _(T-10)_ · `active`. Seeded: `ADMIN` (BOTH, system_role 1) holds every catalogue row with scope ALL _(T-03)_ |
| `permission` | The catalogue, registered in code (`@PermissionDef` constants in `*Permissions` classes) and seeded by Flyway; no endpoint writes it | `id` PK · `code` U (e.g. `collection.record`) · `kind` (MENU, SCREEN, BUTTON, API; CHECK `ck_permission_kind`) · `parent_id` FK→permission ∅ · `label` · `loan_type` (BUSINESS, GROUP, BOTH; CHECK `ck_permission_loan_type`) · `sort_order` INT · `scope_applies` TINYINT (whether own/branch/all is meaningful). Seeded: `home.view`, `permission.view` (V3); `account.view` (SCREEN) with children `account.password.change`, `account.workspace.pick`, `account.logout` (API), and `user.password.reset` (API), all BOTH, `scope_applies 0` (V6; the `account.*` codes are implicit for every logged-in person from the token stage, only `user.password.reset` is a real grant) _(T-01)_; `role.view` (SCREEN, `scope_applies 0`), `role.edit` (BUTTON, child of `role.view`, `scope_applies 0`), `user.view` (SCREEN, `scope_applies 1`), `user.edit` (BUTTON, child of `user.view`, `scope_applies 1`), `user.deactivate` (BUTTON, child of `user.view`, `scope_applies 1`), re-parenting `permission.view` → `role.view` and `user.password.reset`, `user.session.view`, `user.session.end` → `user.view` (V9 _(T-24)_); `account.menu.view` (API, parent `account.view`, `BOTH`, `scope_applies 0`, implicit in `FULL` stage only) (V10 _(T-06)_). **Every migration that adds rows also grants them to `ADMIN`** (test I1 fails the build otherwise); `PermissionCatalogueConsistencyTest` fails when code and rows differ _(T-03)_ |
| `menu_item` | Server-side navigation tree (Flyway-only) _(T-06)_ | `id` PK · `item_key` U · `kind` (GROUP, ITEM; CHECK `ck_menu_item_kind`) · `parent_id` FK→menu_item ∅ · `label_key` · `label` · `path` ∅ (CHECK `GROUP` null or `ITEM` `/app/%`) · `icon` · `permission_id` FK→permission ∅ · `loan_type` (BUSINESS, GROUP, BOTH; CHECK `ck_menu_item_loan_type`) · `sort_order` INT · `phone_bar_allowed` TINYINT(1) · U(path, loan_type). Seeded in V10: `home`, `admin` (`users`, `roles`), `settings` (`loan-settings`); V15 adds `penalties` under `collection` (`penalty.view`) _(T-10)_; V18 adds `loan-status` under `collection` (`/app/loans/status`, `loan.status.view`, sort 403) _(T-11)_ |
| `role_phone_bar` | Per-role pinned phone bottom-bar shortcuts _(T-06)_ | `id` PK · `role_id` FK→roles · `menu_item_id` FK→menu_item · `slot` TINYINT (1..4; CHECK `ck_role_phone_bar_slot`) · U(role_id, slot) · U(role_id, menu_item_id) |
| `role_permission` | Grant with data scope | `id` PK · `role_id` FK→roles · `permission_id` FK→permission · `scope` (OWN, BRANCH, ALL; CHECK `ck_role_permission_scope`) · U(role_id, permission_id). Resolved per (user, workspace) by `GrantResolver`: widest scope wins, `scope_applies = 0` reads as ALL _(T-03)_. V6 grants the 5 T-01 rows to `ADMIN` scope ALL _(T-01)_ |
| `user_role` | Roles held by a user | `id` PK · `user_id` FK→users · `role_id` FK→roles · U(user_id, role_id) |
| `user_branch` | Branches a user may see | `id` PK · `user_id` FK→users · `branch_id` FK→branch · `primary_branch` TINYINT · U(user_id, branch_id) |
| `refresh_token` | Revocable sessions: one row per issued refresh token, a **session** = a `family_id` | `id` PK · `login_id` FK→user_login · `family_id` CHAR(36) I (= JWT `sid`) · `client_kind` (WEB, APP; CHECK `ck_refresh_token_client`) · `workspace` ∅ (BUSINESS, GROUP; CHECK) · `token_hash` U (SHA-256 hex of a 43-char base64url value; the value is never stored) · `device` ∅ (User-Agent cut to 120) · `issued_at` · `session_started_at` DATETIME(3) · `expires_at` = min(issued + idle, started + `session.max_hours`) · `revoked_at` ∅ · `revoke_reason` ∅ (ROTATED, LOGOUT, SESSION_LIMIT, REUSE, PASSWORD_CHANGED, PASSWORD_RESET, ADMIN_ENDED, DEACTIVATED, ACCESS_CHANGED; CHECK, and `(revoked_at IS NULL) = (revoke_reason IS NULL)`) · `ip` ∅ · index `(login_id, revoked_at, expires_at)`. Rotated on every refresh, workspace pick and password change; purged 30 days after expiry by job `refresh-token-purge` (02:30 IST) _(T-04, V7)_ |
| `login_audit` | Login and logout trail | `id` PK · `login_id` FK→user_login ∅ (NULL for an unknown login id) · `username_tried` (input cut to 60) · `event` (LOGIN_OK, LOGIN_FAIL, LOGOUT, LOCKED, PASSWORD_RESET, and SESSION_ENDED, TOKEN_REUSE _(T-04, V7)_; CHECK `ck_login_audit_event`) · `ip` ∅ (`getRemoteAddr`, forward headers) · `at` DATETIME I. Written by `LoginAuditWriter` for every login, failure, lock (5th failure writes LOGIN_FAIL then LOCKED), logout, own password change and admin reset _(T-01)_ |

Legacy sources: `users`, `roles`, `actions`, `role_action_mapping`, `user_role_mapping`, `user_branch_mapping`. Legacy `user`, `role` and `settings` tables are not carried.

### Locations and masters

| Table | Purpose | Columns |
|---|---|---|
| `state` | | `id` PK · `code` U · `name` U (`uk_state_name`) · `active` _(T-23)_ |
| `region` | | `id` PK · `state_id` FK→state · `code` U · `name` · `active` · U(state_id, name) `uk_region_state_name` _(T-23)_ |
| `branch` | | `id` PK · `region_id` FK→region · `code` U · `name` · `address` ∅ · `phone` ∅ · `loan_type` (BUSINESS, GROUP, BOTH; CHECK `ck_branch_loan_type`) · `receipt_prefix` ∅ U (`uk_branch_receipt_prefix`) · `active` · U(region_id, name, loan_type) `uk_branch_region_name_type` _(T-23)_ |
| `holiday` | Days with no collection (question S2); used by T-09 only when a product has `skip_holidays = 1` | `id` PK · `holiday_date` DATE · `name` VARCHAR(100) · `state_id` FK→state ∅ (null = all states; the Holidays tab always sends null in release 1, KNOWN_GAPS 13) · `state_key` BIGINT generated `IFNULL(state_id, 0)` · U(holiday_date, state_key) · I(state_id) · who-did-it _(T-32)_ |
| `financial_year` | April to March; exactly one current year | `id` PK · `code` CHAR(5) U (e.g. `25-26`) · `start_date` DATE U · `end_date` DATE · `current_year` TINYINT · `current_marker` TINYINT generated `IF(current_year = 1, 1, NULL)` U · CHECK `end_date > start_date` · who-did-it. Seed `25-26`, `26-27` (current) _(T-32)_ |
| `lookup_type` | Admin-editable lists | `id` PK · `code` VARCHAR(40) U · `name` VARCHAR(80) · `editable` TINYINT (0 = codes fixed by a Java enum: no new values, no deactivation) · who-did-it. Seed `BUSINESS_TYPE`, `ADDRESS_PROOF_TYPE`, `RELATION`, `OCCUPATION` (empty), `PAYMENT_MODE` (fixed), `FILE_TYPE` (fixed) _(T-32)_ |
| `lookup_value` | | `id` PK · `lookup_type_id` FK→lookup_type · `code` VARCHAR(40) (upper snake case, immutable) · `label` VARCHAR(120) · `sort_order` INT · `active` TINYINT · `version` BIGINT (optimistic lock) · U(lookup_type_id, code) · who-did-it _(T-32)_ |
| `number_sequence` | Readable numbers per branch and year | `id` PK · `kind` (LOAN, RECEIPT, MEMBER, CENTRE, APPLICATION) · `loan_type` · `branch_id` FK→branch · `fy_code` CHAR(5) (e.g. `25-26`, computed from the date; no FK to `financial_year`) · `next_value` BIGINT · U(kind, loan_type, branch_id, fy_code) _(T-07)_ |

### Loan products and settings (decided 2026-12-03; built by T-32, V5)

| Table | Purpose | Columns |
|---|---|---|
| `loan_product` | A named plan per loan type; one default each at go-live | `id` PK · `loan_type` (BUSINESS, GROUP) · `code` U · `name` · `interest_rate` DECIMAL(9,4) · `rate_basis` (MONTHLY, ANNUAL) · `description` VARCHAR(500) ∅ · `interest_method` (FLAT; later REDUCING) · `allowed_frequencies` VARCHAR(60) (comma list of DAILY, WEEKLY, FORTNIGHTLY, MONTHLY; business = DAILY only) · `min_amount` · `max_amount` · `processing_fee_percent` DECIMAL(9,4) · `fee_gst_percent` DECIMAL(9,4) ∅ · `grace_days` INT · `overdue_after_days` INT · `npa_after_days` INT · `backdate_limit_days` INT · `max_active_loans_per_person` INT · `skip_sundays` TINYINT · `skip_holidays` TINYINT · `allow_rate_override` TINYINT · `effective_from` DATE · `is_default` TINYINT · `default_marker` VARCHAR(30) generated `IF(is_default = 1, loan_type, NULL)` U (one default per loan type) · `active` · `version` BIGINT (optimistic lock) · I(loan_type, active) · CHECK `min_amount > 0 AND max_amount >= min_amount`, `interest_rate > 0` · who-did-it. Seed `BL-STD`, `GL-STD` with the legacy seed values _(T-32)_ |
| `loan_product_range` | Amount bands and the tenures allowed in each; replaced as a whole set | `id` PK · `product_id` FK→loan_product · `min_amount` · `max_amount` · `tenures_months` VARCHAR(100) (ascending comma list, e.g. `12,15,18`) · `sort_order` INT · U(product_id, min_amount) · CHECK `max_amount >= min_amount` · who-did-it _(T-32)_ |
| `penalty_rule` | Penalty on a product, as data not code | `id` PK · `product_id` FK→loan_product U · `rule_type` (PER_DAY_SLAB, PER_MISSED_INSTALMENT, MONTHLY_FLAT, NONE) · `amount` DECIMAL(15,2) (MONTHLY_FLAT / PER_MISSED_INSTALMENT; default 0) · `grace_days` INT · `cap_amount` ∅ · `cap_percent_of_emi` DECIMAL(9,4) ∅ · `stop_at_end_date` TINYINT · who-did-it _(T-32)_ |
| `penalty_slab` | Slabs for PER_DAY_SLAB (legacy group: 1–7 ₹5/day, 8–30 ₹10/day, 31+ flat ₹300) | `id` PK · `penalty_rule_id` FK→penalty_rule · `from_day` INT · `to_day` INT ∅ (null = open-ended, last slab only) · `amount_per_day` ∅ · `flat_amount` ∅ · U(penalty_rule_id, from_day) · CHECK exactly one of `amount_per_day` / `flat_amount` · who-did-it _(T-32)_ |
| `product_document` | Mandatory documents per product and stage (question D1); replaced as a whole set | `id` PK · `product_id` FK→loan_product · `stage_code` VARCHAR(30) (`stage.code` of the product's loan type, no FK) · `document_type` VARCHAR(40) (`lookup_value.code` of type FILE_TYPE, no FK) · `applies_to` (APPLICANT, GUARANTOR, NOMINEE, SHOP; NOMINEE group only, GUARANTOR / SHOP business only) · `mandatory` TINYINT · U(product_id, stage_code, document_type, applies_to) · who-did-it _(T-32)_ |
| `app_setting` | Global settings not tied to a product; keys seeded only by Flyway, values edited by the API | `id` PK · `setting_key` VARCHAR(80) U · `setting_value` VARCHAR(500) ∅ · `value_type` (INT, DECIMAL, TEXT, BOOL, DATE) · `nullable` TINYINT · `description` VARCHAR(300) · `version` BIGINT (optimistic lock) · who-did-it. Seed `cash.limit_per_agent` (DECIMAL, `0.00`), `golive.business_date`, `golive.group_date` (DATE, null) _(T-32)_; `session.idle_minutes_office` 30 (5–240), `session.idle_minutes_app` 720 (30–1440), `session.max_hours` 12 (1–24), `session.max_active` 2 (1–5), ranges enforced by `SessionSettingsValidator` through the `AppSettingValidator` hook _(T-04, V7)_ |

Every change to `loan_product` (one JSON snapshot with ranges, penalty rule, slabs and documents), `app_setting`, `holiday`, `financial_year` and `lookup_value` writes `audit_log` (`action = SETTING`, before and after), which replaces legacy `loan_settings_history`; the only hard delete is a future holiday. Renamed from the draft to avoid MySQL keywords: `holiday_date`, `current_year`, `setting_key` / `setting_value`. V5 also seeds 8 permissions (`settings.view` + 5 children, `product.read`, `lookup.read`) granted to `ADMIN` _(T-32)_. A loan copies the product values it needs onto `loan_account` at disbursement, so later product changes do not touch existing loans.

### Pipeline, jobs, audit

| Table | Purpose | Columns |
|---|---|---|
| `stage` | Stage list per loan type (the engine's data) | `id` PK · `loan_type` CHECK(BUSINESS, GROUP) · `code` U with loan_type (APPLY, DOCUMENTS, TELE_VERIFICATION, FEE, SHOP_VERIFICATION, DISBURSEMENT) · `name` · `sort_order` INT · `send_back_barrier` TINYINT(1) (1 for FEE, DISBURSEMENT) · `permission_code` NOT NULL FK→permission.code · `active` _(T-47)_ |
| `stage_event` | Insert-only history of every stage command (`SELECT, INSERT` only for `sn_app`) | `id` PK · `loan_type` · `application_id` · `seq` U(loan_type, application_id, seq) · `kind` (START, COMPLETE, SEND_BACK, REJECT) · `from_stage` ∅ · `from_status` ∅ · `to_stage` · `to_status` (PENDING, SENT_BACK, DONE, FAILED) · `application_status` (IN_PROGRESS, APPROVED, REJECTED, DISBURSED) · `at` DATETIME(3) · `by_user_id` · `remarks` VARCHAR(500) ∅ · `request_id` ∅ · I(loan_type, to_stage, at) · I(by_user_id, at) _(T-47)_ |
| `audit_log` | Every change to money, status, permissions, settings, identity fields | `id` PK · `at` DATETIME(3) I · `user_id` NOT NULL (system user 1 for jobs) · `schema_name` · `table_name` · `row_id` BIGINT · `action` (INSERT, UPDATE, DELETE, POST, REVERSE, STAGE, LOGIN, FILE_VIEW) · `before_json` JSON ∅ · `after_json` JSON ∅ (PII masked) · `reason` ∅ · `request_id` ∅ · I(table_name, row_id) _(T-07)_ |
| `job_run_log` | One row per job per date; the unique key is the lock. Created in **T-00** (`V1__T-00_job_run_log.sql`), not T-07 | `id` PK · `job_name` VARCHAR(80) · `run_date` DATE · `status` (RUNNING, SUCCESS, FAILED) · `started_at` DATETIME(3) · `finished_at` ∅ · `rows_affected` INT ∅ · `attempts` INT default 1 (take-over counter) · `message` VARCHAR(1000) ∅ (PII-masked) · who-did-it columns (`created_by` = system user 1, no FK) · U(job_name, run_date) · I(status, started_at) _(T-00)_. Jobs: `penalty-charge` (00:30 IST; failed loan ids only in the log, KNOWN_GAPS 28) _(T-10)_; `loan-status` (01:00 IST; OVERDUE / NPA / safety-net close, `rows_affected` = status changes; failed loans logged by id and exception class) _(T-11)_ |
| `report_schedule` | Which report, to whom, how often | `id` PK · `report_code` · `loan_type` · `branch_id` FK→branch ∅ · `recipients` VARCHAR(1000) · `frequency` (DAILY, WEEKLY, MONTHLY) · `run_time` TIME · `day_of_week` ∅ · `day_of_month` ∅ · `last_run_at` ∅ · `next_run_at` I · `retry_count` INT · `active` |
| `report_download_log` | Who exported what | `id` PK · `user_id` · `report_code` · `loan_type` · `format` (SCREEN, XLSX, PDF, EMAIL) · `filters_json` JSON · `at` DATETIME I |
| `notification_outbox` | Mail now; SMS or WhatsApp later without schema change | `id` PK · `channel` (EMAIL, SMS, WHATSAPP) · `to_address` · `template_code` · `payload_json` JSON · `status` (PENDING, SENT, FAILED) · `attempts` INT · `last_error` ∅ · `send_after` DATETIME I · `sent_at` ∅ |

### Chart of accounts _(T-08)_

| Table | Purpose | Columns |
|---|---|---|
| `ledger_account` | Accounts the journal posts to; seeded by V12, the app only reads it (`sn_app` SELECT, INSERT; listed in `AppGrantsFlywayCallback.IMMUTABLE_TABLES`) | `id` PK · `code` U (`uk_ledger_account_code`) · `name` · `account_type` (ASSET, LIABILITY, INCOME, EXPENSE; CHECK `ck_ledger_account_type`) · `active`. Seeds: 1010 Cash in hand (agents), 1020 Bank, 1100 Loan receivable, 1120 Penalty receivable, 1130 Fee receivable, 2100 Unearned interest, 2900 Suspense, 4010 Interest income, 4020 Penalty income, 4030 Fee income, 5010 Write-off expense _(T-08)_ |

---

## The five money tables (identical in `sn_business` and `sn_group`)

Owned by the `ledger` module. The posting service is the only writer of balances. "Loan" below means `loan_account`.

| Table | One row per | Columns |
|---|---|---|
| `loan_account` | Disbursed loan | `id` PK · `application_id` FK→(schema) application U (guards double disbursement) · `loan_number` U (readable) · `borrower_id` FK→customer / member (business FK `fk_loan_account_borrower`, V19 _(T-33)_) · `branch_id` (sn_core) I · `product_id` (sn_core) · `principal` · `interest_rate` DECIMAL(9,4) · `rate_basis` · `interest_method` · `tenure_months` INT · `repayment_frequency` · `total_interest` · `total_receivable` · `instalment_amount` · `instalment_count` INT · `disbursed_on` DATE · `start_date` DATE · `end_date` DATE · `penalty_start_date` DATE ∅ (migration) · `status` (ACTIVE, OVERDUE, NPA, CLOSED, FORECLOSED, WRITTEN_OFF) I · `status_changed_at` · `closed_on` DATE ∅ (set when the status becomes CLOSED or WRITTEN_OFF: receipt date, waiver / write-off date, or the last receipt date when the nightly job closes a zero-balance loan _(T-11)_) · `parent_loan_id` FK→loan_account ∅ (top-up later) · `migrated_from` VARCHAR(50) ∅ (legacy id) · `cached_outstanding` ∅ (written only by posting; never read for reports; set to 0 by write-off; the `loan-status` job logs drift against the computed outstanding at WARN, KNOWN_GAPS 36 _(T-11)_) |
| `loan_installment` | Due date; rows written by `ScheduleService.write` _(T-09)_ | `id` PK · `loan_id` FK→loan_account I · `seq_no` INT · `due_date` DATE I · `principal_due` · `interest_due` · `amount_due` (= principal + interest; the last row carries the rounding difference) · `paid_amount` · `status` (PENDING, PARTLY_PAID, PAID, OVERDUE) I · `paid_on` DATE ∅ · U(loan_id, seq_no) |
| `loan_charge` | Fee, penalty, waiver, rebate, write-off | `id` PK · `loan_id` FK→loan_account I · `charge_type` (PROCESSING_FEE, OTHER_FEE, PENALTY, WAIVER, REBATE, WRITE_OFF, BOUNCE) · `installment_id` FK→loan_installment ∅ · `period_key` VARCHAR(20) ∅ (e.g. `2026-01` or due date; with loan_id and charge_type makes one penalty per instalment per period) · `amount` (negative for WAIVER and REBATE) · `reason` ∅ · `approved_by` ∅ · `charged_on` DATE · `reverses_charge_id` FK→loan_charge ∅ · U(loan_id, charge_type, period_key, installment_id) · I(loan_id) `ix_loan_charge_loan`. `paid_amount` and `status` dropped by V12: balance = amount − Σ allocations, reversed / waived = named by another row's `reverses_charge_id` (A2) _(T-08)_. Written by the penalty job: `PENALTY` rows (`installment_id` null and `period_key` `YYYY-MM` for MONTHLY_FLAT; due date for PER_MISSED_INSTALMENT; run date for PER_DAY_SLAB deltas), `created_by` = system user; a waiver is a `WAIVER` row of −balance with `reverses_charge_id` = the penalty and `approved_by` = the caller _(T-10)_. Write-off: one `WRITE_OFF` row of −total (`installment_id`, `period_key`, `reverses_charge_id` null, `reason` = comment, `approved_by` = caller) with a WRITE_OFF journal entry _(T-11)_ |
| `loan_receipt` | Money received | `id` PK · `loan_id` FK→loan_account I · `receipt_number` U (readable) · `request_id` VARCHAR(64) U (idempotency from the screen) · `receipt_date` DATE I · `amount` · `mode` (CASH, UPI, BANK_TRANSFER, CHEQUE; list from lookup) · `reference` ∅ (required for non-cash; U with mode) · `emi_only` TINYINT · `collected_by` (agent user id) I · `recorded_by` (login user id) · `recorded_at` DATETIME · `status` (POSTED, PENDING_CLEARANCE, REVERSED) · `reverses_receipt_id` FK→loan_receipt ∅ · `reversal_reason` ∅ · `handover_id` FK→cash_handover ∅ · `latitude` DECIMAL(9,6) ∅ · `longitude` DECIMAL(9,6) ∅ · `migrated_from` ∅ · `outstanding_after` · `instalment_due_after` · `charges_due_after` (DECIMAL(15,2) NOT NULL, V14: the balance this receipt left, written once at insert; the receipt page and a replay show these) _(T-08)_ |
| `loan_allocation` | Part of a receipt applied to one instalment or charge | `id` PK · `receipt_id` FK→loan_receipt I · `installment_id` FK→loan_installment ∅ I · `charge_id` FK→loan_charge ∅ I · `amount` · `kind` (PENALTY, INTEREST, PRINCIPAL, FEE, ADVANCE) · CHECK exactly one of installment_id / charge_id set |

Supporting money tables, also in both schemas:

| Table | Purpose | Columns |
|---|---|---|
| `cash_handover` | Agent hands the day's cash to the branch (decided 2026-12-03; screen may follow) | `id` PK · `agent_user_id` I · `branch_id` · `handover_date` DATE · `cash_collected` (sum of CASH receipts) · `cash_handed` · `shortfall` · `received_by` ∅ · `received_at` ∅ · `status` (OPEN, CONFIRMED, SHORT) · `remarks` ∅ · U(agent_user_id, handover_date) |
| `loan_status_history` | Every status change | `id` PK · `loan_id` FK→loan_account I · `from_status` ∅ · `to_status` · `changed_at` · `changed_by` · `reason` ∅. Written only by `LoanStatusService.changeStatus`: the `loan-status` job (`changed_by` = system user 1, reason `DPD <n> (overdue after <o>, NPA after <p>)`), the receipt / waiver listeners (`changed_by` = recorder / waiver user, `Fully paid by receipt <no>` / `Fully paid after penalty waiver`) and write-off (reason = comment); one row per change, none when unchanged; read newest first (`changed_at desc, id desc`) _(T-11)_ |
| `journal_entry` | One balanced double-entry posting (decision A1); insert-only | `id` PK · `entry_date` DATE I · `entry_type` (RECEIPT, DISBURSEMENT, CHARGE, WAIVER, REBATE, REVERSAL, WRITE_OFF; CHECK) · `loan_id` FK→loan_account · `source_table` · `source_id` · `description` ∅ · `request_id` ∅ · `reversal_of_entry_id` FK→journal_entry ∅ · `posted_at` DATETIME(3) · U(source_table, source_id, entry_type) · I(loan_id, entry_date) _(T-08)_ |
| `journal_line` | Debit or credit line of an entry; insert-only | `id` PK · `entry_id` FK→journal_entry · `line_no` INT · U(entry_id, line_no) · `account_id` (sn_core.ledger_account, no cross-schema FK) I · `direction` (DEBIT, CREDIT) · `amount` DECIMAL(15,2) CHECK > 0 · `agent_user_id` ∅ I (CASH_IN_HAND sub-ledger per agent) · `memo` ∅ _(T-08)_ |

Figures are never stored twice: paid, outstanding, overdue and advance are sums over `loan_allocation` as of a date (rules in [review/05-reports.md](../review/05-reports.md), "One rule per figure"). `cached_outstanding` exists only to sort and filter lists.

---

## sn_business: shop and business loans

| Table | Purpose | Columns |
|---|---|---|
| `customer` | One per Aadhaar; home branch fixed in T-33 _(T-33)_ | `id` PK · `customer_number` VARCHAR(30) U (`<branch>/<FY>/<seq>`, `NumberKind.CUSTOMER`) · `aadhaar_number` CHAR(12) U ∅ (NULL only on migrated rows) · `pan_number` CHAR(10) U ∅ (upper-case; required by the app for new rows) · `name` VARCHAR(150) I · `gender` ∅ (MALE, FEMALE, OTHER; CHECK) · `date_of_birth` DATE ∅ · `marital_status` ∅ (SINGLE, MARRIED, DIVORCED, WIDOWED; CHECK) · `phone` CHAR(10) ∅ I · `phone_key` CHAR(10) generated (`phone` when `needs_review = 0`) U · `email` VARCHAR(254) ∅ · `address` VARCHAR(500) ∅ · `district` ∅ · `state_id` (sn_core) ∅ · `pincode` CHAR(6) ∅ · `business_name` ∅ · `business_type` (lookup `BUSINESS_TYPE`) ∅ · `branch_id` (sn_core) · `status` (ACTIVE, INACTIVE, BLACKLISTED; CHECK) · `status_reason` ∅ (CHECK: set unless ACTIVE) · `status_changed_at` ∅ · `status_changed_by` ∅ · `needs_review` TINYINT · `migrated_from` U ∅ · `version` · I (`branch_id`, `status`), I `created_by`; CHECK `ck_customer_identity` (Aadhaar, phone and date of birth required unless migrated). Written only by `CustomerService` (audit `CREATE`/`UPDATE`/`STATUS`); duplicate Aadhaar / phone / PAN → 409 by constraint name |
| `customer_file` | KYC and other files of the customer _(T-33)_ | `id` PK · `customer_id` FK→customer · `file_type` (lookup `FILE_TYPE`, customer subset) · `storage_key` U (FileStore, `CUSTOMER_DOCUMENT` folder) · `file_name` · `content_type` (image/jpeg, image/png, application/pdf) · `size_bytes` BIGINT · `original_size_bytes` BIGINT · `sha256` CHAR(64) · `uploaded_at` · `active` TINYINT · `removed_at` ∅ · `removed_by` ∅ · `remove_reason` ∅ (CHECK: removed rows carry time and reason) · `migrated_from` U ∅ · I (`customer_id`, `active`, `file_type`). Soft remove only; at most 30 active files per customer (`CUSTOMER_FILE_LIMIT`; see KNOWN_GAPS 37) |
| `loan_application` | One application; no copies of customer details | `id` PK · `application_number` U · `customer_id` FK→customer I · `branch_id` (sn_core) I · `product_id` (sn_core) · `requested_amount` · `sanctioned_amount` ∅ · `interest_rate` DECIMAL(9,4) · `rate_basis` · `rate_overridden_by` ∅ · `tenure_months` INT · `loan_purpose` ∅ · `existing_loan_amount` ∅ · `shop_address` ∅ · `years_in_business` INT ∅ · `monthly_income` ∅ · `current_stage` (stage code) I · `stage_status` (PENDING, SENT_BACK, DONE, FAILED) · `status` (IN_PROGRESS, APPROVED, REJECTED, DISBURSED) I · `rejection_reason` ∅ · `applied_on` DATE · `migrated_from` ∅ _(T-47)_ |
| `guarantor` | At least one per application; may be a known customer | `id` PK · `application_id` FK→loan_application I · `seq_no` INT (1, 2) · `customer_id` FK→customer ∅ · `name` · `phone` · `aadhaar_number` CHAR(12) I · `pan_number` ∅ · `relation` (lookup) ∅ · `address` ∅ · `occupation` ∅ |
| `application_file` | Files attached to the application (guarantor KYC, shop photos) | `id` PK · `application_id` FK→loan_application I · `guarantor_id` FK→guarantor ∅ · `file_type` (lookup) · `storage_key` · `file_name` · `content_type` · `size_bytes` · `uploaded_at` |
| `document_verification` | Documents stage record | `id` PK · `application_id` FK→loan_application U · `result` (APPROVED, REJECTED, CORRECTION) · `remarks` ∅ · `verified_on` DATE · per-document results in `document_check` |
| `document_check` | | `id` PK · `verification_id` FK→document_verification · `file_id` FK→application_file / customer_file · `result` (OK, REJECTED) · `remarks` ∅ |
| `tele_verification` | One row per call | `id` PK · `application_id` FK→loan_application I · `person` (APPLICANT, GUARANTOR_1, GUARANTOR_2) · `attempt_no` INT · `call_date` DATE · `result` (VERIFIED, NOT_VERIFIED, UNREACHABLE, REFUSED, CALL_BACK) · `next_call_on` DATE ∅ · `remarks` ∅ |
| `shop_verification` | Business only | `id` PK · `application_id` FK→loan_application U · `visit_date` DATE · `address_verified` TINYINT · `activity_verified` TINYINT · `existence_verified` TINYINT · `result` (APPROVED, REJECTED) · `remarks` · `latitude` ∅ · `longitude` ∅ (photos in `application_file` with type SHOP_FRONT / SHOP_INSIDE) |
| `processing_fee` | Fee stage record; the money lives in `loan_charge` and `loan_receipt` | `id` PK · `application_id` FK→loan_application U · `fee_percent` DECIMAL(9,4) · `fee_percent_overridden_by` ∅ · `fee_amount` · `gst_amount` · `charge_id` FK→loan_charge ∅ · `receipt_id` FK→loan_receipt ∅ · `status` (DUE, PAID, WAIVED) |
| `disbursement` | Disbursement stage record | `id` PK · `application_id` FK→loan_application U · `loan_id` FK→loan_account U ∅ · `disbursed_amount` · `disbursed_on` DATE · `mode` · `reference` ∅ · `proof_file_id` FK→application_file ∅ · `collection_agent_user_id` |
| `agent_loan_assignment` | Agent-to-loan link, per loan as legacy; the record the OWN scope reads _(T-36)_ | `id` PK · `loan_id` FK→loan_account · `agent_user_id` (sn_core.users, no FK) · `kind` (PERMANENT, TEMPORARY; CHECK) · `start_date` DATE · `end_date` DATE ∅ (last day counted; `start_date − 1` = never counted) · `planned_end_date` DATE ∅ (TEMPORARY only) · `revert_to_agent_user_id` ∅ (TEMPORARY only; null = back to the pool) · `reason` VARCHAR(200) ∅ · `ended_at` DATETIME(3) ∅ · `ended_by` ∅ · `end_reason` ∅ (MOVED, REMOVED, REVERTED, COVER_ENDED, LOAN_CLOSED, MIGRATED) · `open_loan_id` generated `IF(ended_at IS NULL, loan_id, NULL)` U (`uk_agent_loan_assignment_open`: one current row per loan) · `migrated_from` VARCHAR(50) ∅ · who-did-it (`created_by` = assigned by) · I(loan_id, start_date) · I(agent_user_id, start_date, end_date) · I(kind, ended_at, planned_end_date) · CHECKs `ck_agent_loan_assignment_kind`, `_planned`, `_ended`, `_end_date`, `_end_reason`. V16; `sn_app` SELECT, INSERT, UPDATE, DELETE (rows are ended by UPDATE) _(T-36)_ |

Removed from legacy: `loan_schedule`, `payment_collection`, `loan_transaction`, `penalty`, `penalty_history`, `penalty_payment` (replaced by the five money tables); `business_loan_fund_transaction`; all copied customer fields on applications.

---

## sn_group: centre-based group loans

| Table | Purpose | Columns |
|---|---|---|
| `member` | Group member | `id` PK · `member_number` U (readable) · `aadhaar_number` CHAR(12) U · `pan_number` ∅ · `first_name` · `last_name` ∅ · `gender` ∅ · `date_of_birth` DATE ∅ · `phone` VARCHAR(10) I · `address` ∅ · `pincode` ∅ · `monthly_income` ∅ · `occupation` (lookup) ∅ · `branch_id` (sn_core) I · `status` (ACTIVE, INACTIVE, BLACKLISTED) · `migrated_from` ∅ |
| `nominee` | One per member (mandatory) | `id` PK · `member_id` FK→member U · `name` · `relation` (lookup) · `date_of_birth` ∅ · `phone` ∅ · `aadhaar_number` CHAR(12) ∅ |
| `member_file` | KYC files of member and nominee | `id` PK · `member_id` FK→member I · `nominee_id` FK→nominee ∅ · `file_type` (lookup) · `storage_key` · `file_name` · `content_type` · `size_bytes` · `uploaded_at` |
| `centre` | | `id` PK · `centre_number` U (readable) · `name` · `branch_id` (sn_core) I · `meeting_day` (MON…SUN, DAILY) · `meeting_time` TIME ∅ · `meeting_place` ∅ · `max_members` INT · `min_members` INT · `status` (ACTIVE, INACTIVE, CLOSED) · `migrated_from` ∅ |
| `centre_agent` | Which agent held the centre when (feature F5) | `id` PK · `centre_id` FK→centre I · `agent_user_id` I · `start_date` DATE · `end_date` DATE ∅ · `reason` ∅ |
| `centre_member` | Membership with history | `id` PK · `centre_id` FK→centre I · `member_id` FK→member I · `is_leader` TINYINT · `joined_on` DATE · `left_on` DATE ∅ · `leave_reason` ∅ · one active row per member (checked in code) |
| `centre_size_request` | Ask for a bigger centre | `id` PK · `centre_id` FK→centre · `requested_size` INT · `reason` ∅ · `status` (PENDING, APPROVED, REJECTED) · `decided_by` ∅ · `decided_at` ∅ · `decision_remarks` ∅ |
| `member_loan_application` | Application and terms; money lives in `loan_account` | `id` PK · `application_number` U · `member_id` FK→member I · `centre_id` FK→centre I · `branch_id` (sn_core) I · `product_id` (sn_core) · `requested_amount` · `sanctioned_amount` ∅ · `interest_rate` DECIMAL(9,4) · `rate_basis` · `rate_overridden_by` ∅ · `tenure_months` INT · `repayment_frequency` · `loan_purpose` ∅ · `current_stage` I · `stage_status` (PENDING, SENT_BACK, DONE, FAILED) · `status` (IN_PROGRESS, APPROVED, REJECTED, DISBURSED) I · `rejection_reason` ∅ · `applied_on` DATE · `migrated_from` ∅ _(T-47)_ |
| `loan_document` | Files attached to the application | `id` PK · `application_id` FK→member_loan_application I · `file_type` (lookup) · `storage_key` · `file_name` · `content_type` · `size_bytes` · `verification_status` (PENDING, OK, REJECTED) · `verified_by` ∅ · `verified_at` ∅ · `remarks` ∅ |
| `tele_verification` | One row per call, with attempts and re-scheduling | as `sn_business.tele_verification`, `person` = MEMBER |
| `processing_fee` | Fee record; money in the ledger | as `sn_business.processing_fee` plus `other_fee_amount` ∅ |
| `disbursement` | | as `sn_business.disbursement` without `collection_agent_user_id` (the centre's agent collects) |
| `foreclosure` | Approval record; settlement is a receipt, rebate a charge | `id` PK · `loan_id` FK→loan_account U · `requested_on` DATE · `outstanding_at_request` · `penalty_at_request` · `rebate_amount` · `waiver_amount` · `settlement_amount` · `approved_by` ∅ · `approved_at` ∅ · `status` (REQUESTED, APPROVED, SETTLED, REJECTED) · `receipt_id` FK→loan_receipt ∅ · `rebate_charge_id` FK→loan_charge ∅ · `remarks` ∅ |

Removed from legacy: `loan_emi`, `loan_collection`, `loan_collection_receipt`, `loan_penalty`, money columns on `member_loans`, text ids (`member_loan_id`, `center_id` as VARCHAR), `region_id` / `state_id` copies on loans and centres, group `settings`.

---

## Migration staging (local only, never on production or in the repo)

`sn_legacy`: a restored dump of the legacy database, read-only, on the machine that runs the `/migrate` skill.
Each migrated row keeps the legacy id in `migrated_from` so the loan-by-loan comparison can join back. The
comparison output is a table `sn_legacy.migration_diff` (loan, figure, legacy value, new value, difference) that
the `migration-runner` agent reads; it holds no names or identity numbers.

---

## Table count

| Schema | Tables | Of which money |
|---|---|---|
| `sn_core` | 30 | 0 |
| `sn_business` | 24 | 9 |
| `sn_group` | 23 | 9 |
| **Total** | **77** | 18 |

Legacy had 58 tables in one schema. The rise comes from products, lookups, histories and the outbox, each of which
replaces something hard-coded or missing; the ten legacy money tables shrink to seven per loan type with one shape.

## Open points for the first schema spec (T-07) — resolved in T-07 _(T-07)_

| # | Point | Suggestion | Resolved |
|---|---|---|---|
| DB1 | Physical FKs from a loan schema to `sn_core` (same server, so MySQL allows them) or code-only checks? | Physical FKs: MySQL supports cross-database FKs on one server, and it costs nothing | **No** cross-schema FKs (simpler dumps/restores for `/migrate`); plain `BIGINT` columns checked in code |
| DB2 | JSON columns for `audit_log` before/after, or a key-value child table | JSON; MySQL 8.4 indexes and queries it well enough for audit | **JSON** |
| DB3 | `period_key` on `loan_charge` for penalty idempotency, or a separate `penalty_run_detail` table | `period_key` with a unique key; simplest | **`period_key`** with unique key |
| DB4 | Guarantor as a `customer` row (question I5) | Optional `customer_id` as drawn; fill it when the guarantor is also a customer | Open; T-33 |
| DB5 | `cached_outstanding` at all, or none | Keep for list sorting; a nightly check compares it with the allocation sum and alerts on drift | **Kept** (`DECIMAL(15,2)` ∅); drift check is T-11 |
