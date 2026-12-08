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
| Database users | `sn_migrate` runs Flyway (DDL owner). `sn_app` runs the application: `SELECT, INSERT` only on `loan_allocation`, `loan_receipt`, `loan_charge` (both loan schemas), `sn_core.audit_log` and `sn_core.stage_event` (T-47); `SELECT` only on `flyway_schema_history`; `SELECT, INSERT, UPDATE, DELETE` on the other allowlisted tables. Grants are applied by `AppGrantsFlywayCallback` after each migrate (fail-closed on an unknown table); users and schemas come from `infra/mysql-init` _(T-07, PR #24, pending merge)_ |
| Indexes | Every FK column; every column used by a list filter (status, dates, branch); unique keys as listed |

Legend in the tables below: **PK** primary key · **FK→** foreign key · **U** unique · **I** indexed · ∅ nullable.

---

## sn_core: identity, permissions, masters, settings, audit

### Identity and permissions

| Table | Purpose | Columns |
|---|---|---|
| `user_login` | One login per person | `id` PK · `username` U · `email` U ∅ · `phone` ∅ · `password_hash` · `must_reset_password` TINYINT · `failed_attempts` INT · `locked_until` DATETIME ∅ · `last_login_at` ∅ · `active` |
| `users` | Staff profile | `id` PK · `login_id` FK→user_login U · `first_name` · `last_name` ∅ · `employee_code` U ∅ · `designation` ∅ · `default_workspace` (BUSINESS, GROUP) ∅ · `active` |
| `roles` | Named permission set | `id` PK · `code` U · `name` · `description` ∅ · `loan_type` (BUSINESS, GROUP, BOTH; CHECK `ck_roles_loan_type`) · `system_role` TINYINT (cannot be deleted) · `active`. Seeded: `ADMIN` (BOTH, system_role 1) holds every catalogue row with scope ALL _(T-03)_ |
| `permission` | The catalogue, registered in code (`@PermissionDef` constants in `*Permissions` classes) and seeded by Flyway; no endpoint writes it | `id` PK · `code` U (e.g. `collection.record`) · `kind` (MENU, SCREEN, BUTTON, API; CHECK `ck_permission_kind`) · `parent_id` FK→permission ∅ · `label` · `loan_type` (BUSINESS, GROUP, BOTH; CHECK `ck_permission_loan_type`) · `sort_order` INT · `scope_applies` TINYINT (whether own/branch/all is meaningful). Seeded: `home.view`, `permission.view` (V3). **Every migration that adds rows also grants them to `ADMIN`** (test I1 fails the build otherwise); `PermissionCatalogueConsistencyTest` fails when code and rows differ _(T-03)_ |
| `role_permission` | Grant with data scope | `id` PK · `role_id` FK→roles · `permission_id` FK→permission · `scope` (OWN, BRANCH, ALL; CHECK `ck_role_permission_scope`) · U(role_id, permission_id). Resolved per (user, workspace) by `GrantResolver`: widest scope wins, `scope_applies = 0` reads as ALL _(T-03)_ |
| `user_role` | Roles held by a user | `id` PK · `user_id` FK→users · `role_id` FK→roles · U(user_id, role_id) |
| `user_branch` | Branches a user may see | `id` PK · `user_id` FK→users · `branch_id` FK→branch · `primary_branch` TINYINT · U(user_id, branch_id) |
| `refresh_token` | Revocable sessions | `id` PK · `login_id` FK→user_login · `token_hash` U · `device` ∅ · `issued_at` · `expires_at` I · `revoked_at` ∅ |
| `login_audit` | Login and logout trail | `id` PK · `login_id` FK→user_login ∅ · `username_tried` · `event` (LOGIN_OK, LOGIN_FAIL, LOGOUT, LOCKED, PASSWORD_RESET) · `ip` ∅ · `at` DATETIME I |

Legacy sources: `users`, `roles`, `actions`, `role_action_mapping`, `user_role_mapping`, `user_branch_mapping`. Legacy `user`, `role` and `settings` tables are not carried.

### Locations and masters

| Table | Purpose | Columns |
|---|---|---|
| `state` | | `id` PK · `code` U · `name` · `active` |
| `region` | | `id` PK · `state_id` FK→state · `code` U · `name` · `active` |
| `branch` | | `id` PK · `region_id` FK→region · `code` U · `name` · `address` ∅ · `phone` ∅ · `loan_type` (BUSINESS, GROUP, BOTH) · `receipt_prefix` ∅ · `active` |
| `holiday` | Days with no collection (question S2) | `id` PK · `date` · `name` · `state_id` FK→state ∅ (null = all) · U(date, state_id) |
| `financial_year` | April to March | `id` PK · `code` U (e.g. `25-26`) · `start_date` · `end_date` · `current` TINYINT |
| `lookup_type` | Admin-editable lists (business type, proof type, relation, occupation, payment mode) | `id` PK · `code` U · `name` · `editable` TINYINT |
| `lookup_value` | | `id` PK · `lookup_type_id` FK→lookup_type · `code` · `label` · `sort_order` INT · `active` · U(lookup_type_id, code) |
| `number_sequence` | Readable numbers per branch and year | `id` PK · `kind` (LOAN, RECEIPT, MEMBER, CENTRE, APPLICATION) · `loan_type` · `branch_id` FK→branch · `fy_code` CHAR(5) (e.g. `25-26`, computed from the date; no FK to `financial_year`) · `next_value` BIGINT · U(kind, loan_type, branch_id, fy_code) _(T-07, PR #24, pending merge)_ |

### Loan products and settings (decided 2026-12-03)

| Table | Purpose | Columns |
|---|---|---|
| `loan_product` | A named plan per loan type; one default each at go-live | `id` PK · `loan_type` (BUSINESS, GROUP) · `code` U · `name` · `interest_rate` DECIMAL(9,4) · `rate_basis` (MONTHLY, ANNUAL) · `interest_method` (FLAT; later REDUCING) · `repayment_frequency` (DAILY, WEEKLY, FORTNIGHTLY, MONTHLY) · `min_amount` · `max_amount` · `processing_fee_percent` DECIMAL(9,4) · `fee_gst_percent` DECIMAL(9,4) ∅ · `grace_days` INT · `overdue_after_days` INT · `npa_after_days` INT · `backdate_limit_days` INT · `max_active_loans_per_person` INT · `skip_sundays` TINYINT · `skip_holidays` TINYINT · `allow_rate_override` TINYINT · `effective_from` DATE · `is_default` TINYINT · `active` |
| `loan_product_range` | Amount bands and the tenures allowed in each | `id` PK · `product_id` FK→loan_product · `min_amount` · `max_amount` · `tenures_months` VARCHAR(100) (comma list, e.g. `3,6,12`) |
| `penalty_rule` | Penalty on a product, as data not code | `id` PK · `product_id` FK→loan_product U · `rule_type` (PER_DAY_SLAB, PER_MISSED_INSTALMENT, MONTHLY_FLAT, NONE) · `grace_days` INT · `cap_amount` ∅ · `cap_percent_of_emi` DECIMAL(9,4) ∅ · `stop_at_end_date` TINYINT |
| `penalty_slab` | Slabs for PER_DAY_SLAB (legacy group: 1–7 ₹5/day, 8–30 ₹10/day, 31+ flat ₹300) | `id` PK · `penalty_rule_id` FK→penalty_rule · `from_day` INT · `to_day` INT ∅ · `amount_per_day` ∅ · `flat_amount` ∅ |
| `product_document` | Mandatory documents per product and stage (question D1) | `id` PK · `product_id` FK→loan_product · `stage_code` · `document_type` (lookup code) · `mandatory` TINYINT · `applies_to` (APPLICANT, GUARANTOR, NOMINEE, SHOP) |
| `app_setting` | Global settings not tied to a product | `id` PK · `key` U (e.g. `cash.limit_per_agent`, `number.loan_pattern`, `session.idle_minutes_office`) · `value` VARCHAR(500) · `value_type` (INT, DECIMAL, TEXT, BOOL) · `description` |

Every change to `loan_product`, `penalty_rule`, `loan_product_range` and `app_setting` writes `audit_log` (before and after), which replaces legacy `loan_settings_history`. A loan copies the product values it needs onto `loan_account` at disbursement, so later product changes do not touch existing loans.

### Pipeline, jobs, audit

| Table | Purpose | Columns |
|---|---|---|
| `stage` | Stage list per loan type (the engine's data) | `id` PK · `loan_type` CHECK(BUSINESS, GROUP) · `code` U with loan_type (APPLY, DOCUMENTS, TELE_VERIFICATION, FEE, SHOP_VERIFICATION, DISBURSEMENT) · `name` · `sort_order` INT · `send_back_barrier` TINYINT(1) (1 for FEE, DISBURSEMENT) · `permission_code` NOT NULL FK→permission.code · `active` <!-- T-47 pending merge --> _(T-47, pending merge)_ |
| `stage_event` | Insert-only history of every stage command (`SELECT, INSERT` only for `sn_app`) | `id` PK · `loan_type` · `application_id` · `seq` U(loan_type, application_id, seq) · `kind` (START, COMPLETE, SEND_BACK, REJECT) · `from_stage` ∅ · `from_status` ∅ · `to_stage` · `to_status` (PENDING, SENT_BACK, DONE, FAILED) · `application_status` (IN_PROGRESS, APPROVED, REJECTED, DISBURSED) · `at` DATETIME(3) · `by_user_id` · `remarks` VARCHAR(500) ∅ · `request_id` ∅ · I(loan_type, to_stage, at) · I(by_user_id, at) <!-- T-47 pending merge --> _(T-47, pending merge)_ |
| `audit_log` | Every change to money, status, permissions, settings, identity fields | `id` PK · `at` DATETIME(3) I · `user_id` NOT NULL (system user 1 for jobs) · `schema_name` · `table_name` · `row_id` BIGINT · `action` (INSERT, UPDATE, DELETE, POST, REVERSE, STAGE, LOGIN, FILE_VIEW) · `before_json` JSON ∅ · `after_json` JSON ∅ (PII masked) · `reason` ∅ · `request_id` ∅ · I(table_name, row_id) _(T-07, PR #24, pending merge)_ |
| `job_run_log` | One row per job per date; the unique key is the lock. Created in **T-00** (`V1__T-00_job_run_log.sql`), not T-07 | `id` PK · `job_name` VARCHAR(80) · `run_date` DATE · `status` (RUNNING, SUCCESS, FAILED) · `started_at` DATETIME(3) · `finished_at` ∅ · `rows_affected` INT ∅ · `attempts` INT default 1 (take-over counter) · `message` VARCHAR(1000) ∅ (PII-masked) · who-did-it columns (`created_by` = system user 1, no FK) · U(job_name, run_date) · I(status, started_at) _(T-00)_ |
| `report_schedule` | Which report, to whom, how often | `id` PK · `report_code` · `loan_type` · `branch_id` FK→branch ∅ · `recipients` VARCHAR(1000) · `frequency` (DAILY, WEEKLY, MONTHLY) · `run_time` TIME · `day_of_week` ∅ · `day_of_month` ∅ · `last_run_at` ∅ · `next_run_at` I · `retry_count` INT · `active` |
| `report_download_log` | Who exported what | `id` PK · `user_id` · `report_code` · `loan_type` · `format` (SCREEN, XLSX, PDF, EMAIL) · `filters_json` JSON · `at` DATETIME I |
| `notification_outbox` | Mail now; SMS or WhatsApp later without schema change | `id` PK · `channel` (EMAIL, SMS, WHATSAPP) · `to_address` · `template_code` · `payload_json` JSON · `status` (PENDING, SENT, FAILED) · `attempts` INT · `last_error` ∅ · `send_after` DATETIME I · `sent_at` ∅ |

---

## The five money tables (identical in `sn_business` and `sn_group`)

Owned by the `ledger` module. The posting service is the only writer of balances. "Loan" below means `loan_account`.

| Table | One row per | Columns |
|---|---|---|
| `loan_account` | Disbursed loan | `id` PK · `application_id` FK→(schema) application U (guards double disbursement) · `loan_number` U (readable) · `borrower_id` FK→customer / member · `branch_id` (sn_core) I · `product_id` (sn_core) · `principal` · `interest_rate` DECIMAL(9,4) · `rate_basis` · `interest_method` · `tenure_months` INT · `repayment_frequency` · `total_interest` · `total_receivable` · `instalment_amount` · `instalment_count` INT · `disbursed_on` DATE · `start_date` DATE · `end_date` DATE · `penalty_start_date` DATE ∅ (migration) · `status` (ACTIVE, OVERDUE, NPA, CLOSED, FORECLOSED, WRITTEN_OFF) I · `status_changed_at` · `closed_on` DATE ∅ · `parent_loan_id` FK→loan_account ∅ (top-up later) · `migrated_from` VARCHAR(50) ∅ (legacy id) · `cached_outstanding` ∅ (written only by posting; never read for reports) |
| `loan_installment` | Due date | `id` PK · `loan_id` FK→loan_account I · `seq_no` INT · `due_date` DATE I · `principal_due` · `interest_due` · `amount_due` (= principal + interest; the last row carries the rounding difference) · `paid_amount` · `status` (PENDING, PARTLY_PAID, PAID, OVERDUE) I · `paid_on` DATE ∅ · U(loan_id, seq_no) |
| `loan_charge` | Fee, penalty, waiver, rebate, write-off | `id` PK · `loan_id` FK→loan_account I · `charge_type` (PROCESSING_FEE, OTHER_FEE, PENALTY, WAIVER, REBATE, WRITE_OFF, BOUNCE) · `installment_id` FK→loan_installment ∅ · `period_key` VARCHAR(20) ∅ (e.g. `2026-01` or due date; with loan_id and charge_type makes one penalty per instalment per period) · `amount` (negative for WAIVER and REBATE) · `paid_amount` · `status` (OPEN, PARTLY_PAID, PAID, WAIVED, REVERSED) · `reason` ∅ · `approved_by` ∅ · `charged_on` DATE · `reverses_charge_id` FK→loan_charge ∅ · U(loan_id, charge_type, period_key, installment_id) |
| `loan_receipt` | Money received | `id` PK · `loan_id` FK→loan_account I · `receipt_number` U (readable) · `request_id` VARCHAR(64) U (idempotency from the screen) · `receipt_date` DATE I · `amount` · `mode` (CASH, UPI, BANK_TRANSFER, CHEQUE; list from lookup) · `reference` ∅ (required for non-cash; U with mode) · `emi_only` TINYINT · `collected_by` (agent user id) I · `recorded_by` (login user id) · `recorded_at` DATETIME · `status` (POSTED, PENDING_CLEARANCE, REVERSED) · `reverses_receipt_id` FK→loan_receipt ∅ · `reversal_reason` ∅ · `handover_id` FK→cash_handover ∅ · `latitude` DECIMAL(9,6) ∅ · `longitude` DECIMAL(9,6) ∅ · `migrated_from` ∅ |
| `loan_allocation` | Part of a receipt applied to one instalment or charge | `id` PK · `receipt_id` FK→loan_receipt I · `installment_id` FK→loan_installment ∅ I · `charge_id` FK→loan_charge ∅ I · `amount` · `kind` (PENALTY, INTEREST, PRINCIPAL, FEE, ADVANCE) · CHECK exactly one of installment_id / charge_id set |

Supporting money tables, also in both schemas:

| Table | Purpose | Columns |
|---|---|---|
| `cash_handover` | Agent hands the day's cash to the branch (decided 2026-12-03; screen may follow) | `id` PK · `agent_user_id` I · `branch_id` · `handover_date` DATE · `cash_collected` (sum of CASH receipts) · `cash_handed` · `shortfall` · `received_by` ∅ · `received_at` ∅ · `status` (OPEN, CONFIRMED, SHORT) · `remarks` ∅ · U(agent_user_id, handover_date) |
| `loan_status_history` | Every status change | `id` PK · `loan_id` FK→loan_account I · `from_status` ∅ · `to_status` · `changed_at` · `changed_by` · `reason` ∅ |

Figures are never stored twice: paid, outstanding, overdue and advance are sums over `loan_allocation` as of a date (rules in [review/05-reports.md](../review/05-reports.md), "One rule per figure"). `cached_outstanding` exists only to sort and filter lists.

---

## sn_business: shop and business loans

| Table | Purpose | Columns |
|---|---|---|
| `customer` | One per Aadhaar | `id` PK · `customer_number` U (readable) · `aadhaar_number` CHAR(12) U · `pan_number` CHAR(10) ∅ I · `name` · `gender` ∅ · `date_of_birth` DATE ∅ · `marital_status` ∅ · `phone` VARCHAR(10) U · `email` ∅ · `address` · `district` ∅ · `state_id` (sn_core) ∅ · `pincode` CHAR(6) ∅ · `business_name` ∅ · `business_type` (lookup) ∅ · `branch_id` (sn_core) I · `status` (ACTIVE, INACTIVE, BLACKLISTED) · `migrated_from` ∅ |
| `customer_file` | KYC and other files of the customer | `id` PK · `customer_id` FK→customer I · `file_type` (lookup: PHOTO, AADHAAR, PAN, ADDRESS_PROOF, SIGNATURE, BANK_STATEMENT, CHEQUE, OTHER) · `storage_key` (private store path) · `file_name` · `content_type` · `size_bytes` INT · `uploaded_at` |
| `loan_application` | One application; no copies of customer details | `id` PK · `application_number` U · `customer_id` FK→customer I · `branch_id` (sn_core) I · `product_id` (sn_core) · `requested_amount` · `sanctioned_amount` ∅ · `interest_rate` DECIMAL(9,4) · `rate_basis` · `rate_overridden_by` ∅ · `tenure_months` INT · `loan_purpose` ∅ · `existing_loan_amount` ∅ · `shop_address` ∅ · `years_in_business` INT ∅ · `monthly_income` ∅ · `current_stage` (stage code) I · `stage_status` (PENDING, SENT_BACK, DONE, FAILED) · `status` (IN_PROGRESS, APPROVED, REJECTED, DISBURSED) I · `rejection_reason` ∅ · `applied_on` DATE · `migrated_from` ∅ <!-- T-47 pending merge --> _(T-47, pending merge)_ |
| `guarantor` | At least one per application; may be a known customer | `id` PK · `application_id` FK→loan_application I · `seq_no` INT (1, 2) · `customer_id` FK→customer ∅ · `name` · `phone` · `aadhaar_number` CHAR(12) I · `pan_number` ∅ · `relation` (lookup) ∅ · `address` ∅ · `occupation` ∅ |
| `application_file` | Files attached to the application (guarantor KYC, shop photos) | `id` PK · `application_id` FK→loan_application I · `guarantor_id` FK→guarantor ∅ · `file_type` (lookup) · `storage_key` · `file_name` · `content_type` · `size_bytes` · `uploaded_at` |
| `document_verification` | Documents stage record | `id` PK · `application_id` FK→loan_application U · `result` (APPROVED, REJECTED, CORRECTION) · `remarks` ∅ · `verified_on` DATE · per-document results in `document_check` |
| `document_check` | | `id` PK · `verification_id` FK→document_verification · `file_id` FK→application_file / customer_file · `result` (OK, REJECTED) · `remarks` ∅ |
| `tele_verification` | One row per call | `id` PK · `application_id` FK→loan_application I · `person` (APPLICANT, GUARANTOR_1, GUARANTOR_2) · `attempt_no` INT · `call_date` DATE · `result` (VERIFIED, NOT_VERIFIED, UNREACHABLE, REFUSED, CALL_BACK) · `next_call_on` DATE ∅ · `remarks` ∅ |
| `shop_verification` | Business only | `id` PK · `application_id` FK→loan_application U · `visit_date` DATE · `address_verified` TINYINT · `activity_verified` TINYINT · `existence_verified` TINYINT · `result` (APPROVED, REJECTED) · `remarks` · `latitude` ∅ · `longitude` ∅ (photos in `application_file` with type SHOP_FRONT / SHOP_INSIDE) |
| `processing_fee` | Fee stage record; the money lives in `loan_charge` and `loan_receipt` | `id` PK · `application_id` FK→loan_application U · `fee_percent` DECIMAL(9,4) · `fee_percent_overridden_by` ∅ · `fee_amount` · `gst_amount` · `charge_id` FK→loan_charge ∅ · `receipt_id` FK→loan_receipt ∅ · `status` (DUE, PAID, WAIVED) |
| `disbursement` | Disbursement stage record | `id` PK · `application_id` FK→loan_application U · `loan_id` FK→loan_account U ∅ · `disbursed_amount` · `disbursed_on` DATE · `mode` · `reference` ∅ · `proof_file_id` FK→application_file ∅ · `collection_agent_user_id` |
| `agent_loan_assignment` | Agent-to-loan link, per loan as legacy; the record "own" scope reads | `id` PK · `loan_id` FK→loan_account I · `agent_user_id` I · `kind` (PERMANENT, TEMPORARY) · `start_date` DATE · `end_date` DATE ∅ · `reason` ∅ · `assigned_by` · `ended_by` ∅ · `end_reason` ∅ · I(agent_user_id, start_date, end_date) |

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
| `member_loan_application` | Application and terms; money lives in `loan_account` | `id` PK · `application_number` U · `member_id` FK→member I · `centre_id` FK→centre I · `branch_id` (sn_core) I · `product_id` (sn_core) · `requested_amount` · `sanctioned_amount` ∅ · `interest_rate` DECIMAL(9,4) · `rate_basis` · `rate_overridden_by` ∅ · `tenure_months` INT · `repayment_frequency` · `loan_purpose` ∅ · `current_stage` I · `stage_status` (PENDING, SENT_BACK, DONE, FAILED) · `status` (IN_PROGRESS, APPROVED, REJECTED, DISBURSED) I · `rejection_reason` ∅ · `applied_on` DATE · `migrated_from` ∅ <!-- T-47 pending merge --> _(T-47, pending merge)_ |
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
| `sn_core` | 29 | 0 |
| `sn_business` | 22 | 7 |
| `sn_group` | 21 | 7 |
| **Total** | **72** | 14 |

Legacy had 58 tables in one schema. The rise comes from products, lookups, histories and the outbox, each of which
replaces something hard-coded or missing; the ten legacy money tables shrink to seven per loan type with one shape.

<!-- T-07 pending merge -->
## Open points for the first schema spec (T-07) — resolved in T-07 _(T-07, PR #24, pending merge)_

| # | Point | Suggestion | Resolved |
|---|---|---|---|
| DB1 | Physical FKs from a loan schema to `sn_core` (same server, so MySQL allows them) or code-only checks? | Physical FKs: MySQL supports cross-database FKs on one server, and it costs nothing | **No** cross-schema FKs (simpler dumps/restores for `/migrate`); plain `BIGINT` columns checked in code |
| DB2 | JSON columns for `audit_log` before/after, or a key-value child table | JSON; MySQL 8.4 indexes and queries it well enough for audit | **JSON** |
| DB3 | `period_key` on `loan_charge` for penalty idempotency, or a separate `penalty_run_detail` table | `period_key` with a unique key; simplest | **`period_key`** with unique key |
| DB4 | Guarantor as a `customer` row (question I5) | Optional `customer_id` as drawn; fill it when the guarantor is also a customer | Open; T-33 |
| DB5 | `cached_outstanding` at all, or none | Keep for list sorting; a nightly check compares it with the allocation sum and alerts on drift | **Kept** (`DECIMAL(15,2)` ∅); drift check is T-11 |
