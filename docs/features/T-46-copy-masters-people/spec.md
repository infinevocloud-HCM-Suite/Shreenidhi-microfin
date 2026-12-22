# T-46 — Copy masters and people (locations, roles, staff users, business customers)

| Field | Value |
|---|---|
| Status | APPROVED |
| Phase | D. Migration and Azure (D2) — `docs/order-of-work.md` |
| Loan type | Both (`sn_core` masters/identity + `sn_business.customer`; `sn_group.member` is `T-14`) |
| Branch | `feature/T-45-migration-tooling` (local migration prototyping branch, beside `T-45`) |
| PR | — |
| Depends on | T-45 (APPROVED / local prototype), T-23 (location constraints), T-24 (user/role constraints), T-33 (business customer schema — prototyped locally in `V13`); decisions 4, 5, E2, Q9 (DECIDED) |
| Approved by / date | Owner, 2026-12-21 |

## 1. Requirement

With the migration runner, staging tables (`sn_legacy`), preflight gate, and `M1` product/sample trial copy built
in `T-45`, the owner needs **`M2` full copy of masters and people** (`order-of-work.md` D2) so the target database
holds all real non-money master and identity records from the legacy dump before `T-13` replays business loans:

1. **All locations (`sn_core.state`, `region`, `branch`):** Copy every legacy state, region, and branch (not just the
   `--sample-limit` slice from `T-45`), routing any `branch.region_id IS NULL` row deterministically and preserving
   `sn_core` unique name and code rules (`T-23`).
2. **Product & setting sync reuse:** Apply legacy `loan_settings`, `loan_amount_range`, and
   `loan_amount_range_tenure` (`T-45` rule 12) so full runs remain single-command reproducible.
3. **Custom roles & mapped permissions (`sn_core.roles`, `role_permission`):** Copy legacy `sn_legacy.roles` into
   `sn_core.roles` and grant any target `sn_core.permission` codes available in Flyway via an explicit legacy-action
   crosswalk while enforcing `T-05` role/permission loan-type fit and never altering the Flyway-seeded `ADMIN` system
   role (`T-03` rule 14).
4. **Staff logins, merged people, roles & branches (`sn_core.user_login`, `users`, `user_role`, `user_branch`):**
   Convert legacy `sn_legacy.users`, `user_role_mapping`, and `user_branch_mapping` into `sn_core`'s one-login-per-person
   model (Decision 4, `T-01`, `T-05`), merging duplicate staff accounts across Business & Group into one login with
   combined `user_role` and `user_branch` links, setting `password_hash = '!'` and `must_reset_password = 1`, and
   recording a non-PII legacy-to-target ID map in `sn_legacy.migration_id_map`.
5. **Business customers (`sn_business.customer`):** Copy legacy `sn_legacy.customer` rows into `sn_business.customer`,
   resolving mandatory `branch_id` from linked `sn_legacy.loan_applications`, normalizing phones/Aadhaar/PAN/state,
   enforcing `uk_customer_aadhaar` and `uk_customer_phone`, and flagging dirty/incomplete rows to
   `sn_legacy.migration_diff` without halting clean rows.
6. **Non-PII verification & Decision-9 carry-over:** Verify legacy vs. target counts and conflicts in `05-compare`
   while preserving the PII boundary (`CLAUDE.md` rule 10, `migration-runner.md`, `/migrate` skill).

Out of scope for T-46:
- Group members, nominees, and centres (`T-14`).
- Customer document files migration from Cloudinary to private Blob Storage (`T-29`).
- Business loan applications, disbursements, schedules, receipts, and agent assignments (`T-13`).
- Creating new `sn_core.permission` rows (catalogue changes remain Flyway-only per `T-03` rule 4).

## 2. Business rules

**Scope, mode & pipeline wiring (`T-45` & `/migrate` skill)**

1. **Step integration (`tools/migration/migrate.js`).** Extend `tools/migration/migrate.js` with `03-masters`
   (or `--mode full` behavior):
   - In `--mode trial` (T-45), `03-trial-masters` continues copying `loan_settings` + `--sample-limit` locations only.
   - In `--mode full` (T-46), `03-masters` runs inside `--step all --mode full` (or `--step 03-masters --mode full`),
     replacing the sample location slice with full copy of **Settings → Locations → Roles & Grants → Users & Links →
     Business Customers** in strict dependency order, while `04-loans-replay` remains a `SKIPPED` slot until `T-13`/`T-14`.
2. **Idempotent re-runs & mapping (`sn_legacy.migration_id_map`).** Store every copied row's `(entity_kind, legacy_id,
   legacy_code, target_schema, target_table, target_id)` in a new local-only staging table `sn_legacy.migration_id_map`
   (contains numeric IDs and system codes only — **zero PII**). Re-running `03-masters --mode full` over the same
   dump upserts target rows and preserves existing `id`s and `audit_log` rows without duplicating records.
3. **PII isolation (`CLAUDE.md` rule 10).** Scripts, `migration_run.counts_json`, `migration_diff`, `migration_id_map`,
   and CLI stdout must **never** contain real customer/staff names, emails, phones, Aadhaar numbers, PAN numbers, or
   addresses. Any conflict row uses coded `legacy_key` (`USR-12`, `CUST-205`, `LOC-B003`) and coded reason values
   (`MISSING_AADHAAR`, `INVALID_PHONE`, `DUPLICATE_EMAIL_CONFLICT`).
4. **System actor (`SystemUser.ID = 1`).** All target inserts/updates use `created_by = 1` / `updated_by = 1`, and
   never read from legacy `users.password` (`user_login.password_hash = '!'`, `must_reset_password = 1`).
5. **Legacy noise excluded.** Legacy tables `user`, `role`, `settings`, `penalty_run_log`, `report_scheduler_log`,
   `daily_mail_logs`, and `flyway_schema_history` are never read for migration inserts.

**Locations (`sn_core.state`, `sn_core.region`, `sn_core.branch`)**

6. **Full locations & settings sync.** Sync `BL-STD`, `GL-STD`, ranges, penalty rules, and `app_setting` using `T-45`
   rule 12, then upsert **all** rows from `sn_legacy.states` → `sn_legacy.region` → `sn_legacy.branch` matching on
   `code` (`formatLocationCode` from `T-45`).
7. **Null-region branches (`branch.region_id IS NULL`).** Before falling back to `"Unassigned"` (`code = 'R000'`),
   check `sn_legacy.migration_decision` for `(loan_type = 'CORE', entity_kind = 'BRANCH_REGION', legacy_key = branch.code,
   figure = 'region_code')` (`chosen_source = 'MANUAL'`, `chosen_value = '<region_code>'`):
   - If a valid target region code decision exists, link the branch to that region.
   - Otherwise, reuse/create `'R000'` (`'Unassigned'`) under the first active state and link the branch there.
8. **Unique name parity (`T-23` §5).** Even if `uk_state_name`, `uk_region_state_name`, or `uk_branch_region_name_type`
   are not yet applied on older local schemas, `03-masters` checks name uniqueness within parent (case-insensitive trimmed
   name + `loan_type` for branches). On collision, skip the colliding row, log `OPEN` in `sn_legacy.migration_diff`, and
   do not abort clean rows.

**Roles & permission grants (`sn_core.roles`, `sn_core.role_permission`)**

9. **Role mapping (`sn_legacy.roles` → `sn_core.roles`).** For each row in `sn_legacy.roles`:
   - Normalize `loan_type` (`'business'` → `'BUSINESS'`, `'group'` → `'GROUP'`, `'both'` → `'BOTH'`).
   - Derive immutable role `code` (`UPPER` snake/alphanumeric up to 40 chars, prefixed `BL_` / `GL_` when needed to avoid
     name collisions across loan types, e.g., `BL_BRANCH_MANAGER`, `GL_AGENT`; reserved code `'ADMIN'` is mapped directly
     to the seeded `system_role = 1` `'ADMIN'` role without overwriting its `loan_type = 'BOTH'` or `system_role = 1`).
   - Check `(name, loan_type)` uniqueness (`uk_roles_name_type`, `V9`). Set `single_branch = 1` when `role_name` matches
     the legacy agent role (`LOWER(role_name) LIKE '%agent%'`, configurable in crosswalk table; see §15 #2) so `T-24`
     enforces single-branch behavior for agents without putting role names in backend runtime code.
10. **Permission crosswalk (`sn_legacy.role_action_mapping` + `actions` → `sn_core.role_permission`).**
    - `T-46` **never** writes to `sn_core.permission`.
    - Map `(actions.action_name, role_action_mapping.loan_type)` through an explicit versioned crosswalk
      (`tools/migration/lib/permission-crosswalk.js`) producing `{ code, scope }`.
    - Insert into `sn_core.role_permission` only when:
      1. `permission.code` exists in `sn_core.permission` (so `T-46` works safely both before and after future Phase C/F
         Flyway migrations seed their permissions), and
      2. `fits(role.loan_type, permission.loan_type)` holds (`T-05` rule 1: `BOTH` fits all; `BUSINESS` fits
         `BUSINESS`/`BOTH`; `GROUP` fits `GROUP`/`BOTH`).
    - Unmapped legacy actions or not-yet-seeded target permissions are counted in `counts_json.unmappedRoleGrants`
      (non-fatal); `ADMIN` grants are never deleted or downgraded (`T-03` rule 14).

**Staff users, deduplication & branch links (`sn_core.user_login`, `users`, `user_role`, `user_branch`)**

11. **Consolidating legacy `users` into one person per login (`T-01`, `T-05`, Decision 4).**
    - Normalize `email = LOWER(TRIM(email))` (null if empty) and `phone = last 10 digits matching ^[6-9]\d{9}$`
      (null if malformed; log invalid phone format to `migration_diff` without raw phone digits).
    - Group legacy `sn_legacy.users` rows belonging to the same person: rows sharing non-null `email` **or** non-null
      normalized `phone`:
      - If a group has conflicting identifiers (e.g., two rows share `email` cleanly, or match `phone` cleanly, vs
        a partial conflict where Row A & Row B match on `email` with *different valid phones*), record an `OPEN`
        `USER_IDENTITY_CONFLICT` row in `sn_legacy.migration_diff` (respecting `migration_decision` if the owner chose
        `LEGACY`/`MANUAL`), and fall back safely or skip the ambiguous merge until resolved.
      - When accounts merge (`BUSINESS` + `GROUP`, same person), pick canonical `username` (lowercase sanitized, max 60
        chars, never `'system'`, suffix `_<id>` only if needed to satisfy `uk_user_login_username`), primary `first_name` /
        `last_name`, and primary `employee_code` (from `users.user_id`, max 20 chars).
      - Store **every** merged legacy `users.id` (and `users.user_id`) in `sn_legacy.migration_id_map` pointing to the
        single target `sn_core.users.id` so historical loan lookups (`T-13`/`T-14`) resolve both legacy IDs to the one
        target person.
      - Security defaults: `user_login.password_hash = '!'`, `must_reset_password = 1`, `active = 1`.
      - `users.default_workspace`: `NULL` for combined multi-workspace staff (ask at login per `T-05` rule 6), or
        preserved as `NULL` so `T-01`/`T-05` picks the single workspace automatically when only one exists.
12. **Combined `user_role` and `user_branch` links (`T-05` rule 4, `T-24`).**
    - Union all valid legacy `user_role_mapping` roles onto `sn_core.user_role` for the merged `users.id` (ignoring orphans
      flagged in preflight or logging to `migration_diff`).
    - Union all valid legacy `user_branch_mapping` rows onto `sn_core.user_branch` where target `branch.loan_type` fits at
      least one of the user's workspaces (`T-05` rule 4: `branch.loan_type === 'BOTH'` or in `{workspaces}`). Out-of-workspace
      or unknown branch links are skipped and recorded as `OPEN` in `sn_legacy.migration_diff` (`USER_BRANCH_MISMATCH`).
    - Mark one deterministic `primary_branch = 1` (lowest mapped branch ID for the user). If the user holds a
      `single_branch = 1` role and has > 1 mapped branch in the same loan type, record `USER_SINGLE_BRANCH_CONFLICT` in
      `migration_diff` (keep the lowest/primary branch unless overridden in `migration_decision`).

**Business customers (`sn_business.customer`)**

13. **Required target keys & normalization (`V13` `sn_business.customer`).** For each row in `sn_legacy.customer`:
    - Resolve `branch_id` (mandatory `NOT NULL` in `sn_business.customer`): check `source_application_id` →
      `sn_legacy.loan_applications.branch_id`; if null, fall back to the most recent `sn_legacy.loan_applications` row
      (`ORDER BY id DESC LIMIT 1`) where `customer_id = legacy_customer.id` and `branch_id IS NOT NULL`, then map via
      `migration_id_map`. If still unresolved, skip insert and record `OPEN` `migration_diff` (`figure = 'branch_id'`,
      `MISSING_BRANCH`).
    - `customer_number` (max 30 U): deterministic `CUS-<legacy_id padded 6 digits>` (or `migrated_from` lookup) so repeated
      runs match the exact same customer.
    - `aadhaar_number` (exact 12 digits `^\d{12}$` after stripping spaces/hyphens, unique `uk_customer_aadhaar`): if missing,
      non-12-digit, or duplicate across legacy rows, skip insert and record `OPEN` `migration_diff` (`figure = 'aadhaar_number'`,
      `INVALID_OR_DUPLICATE`).
    - `phone` (exact 10 digits `^[6-9]\d{9}$` after stripping `+91`/`0`/non-digits, unique `uk_customer_phone`): if missing,
      invalid, or colliding with an already-migrated customer, skip insert and record `OPEN` `migration_diff`
      (`figure = 'phone'`, `INVALID_OR_DUPLICATE`).
    - `name` (`VARCHAR(120) NOT NULL`) & `address` (`VARCHAR(500) NOT NULL`): trim and enforce non-empty; if missing in
      legacy, skip and log `OPEN` `migration_diff` (`MISSING_REQUIRED_TEXT`). Truncate cleanly only if > target length
      (and record length truncation count).
    - `pan_number` (`CHAR(10) NULL`), `pincode` (`CHAR(6) NULL`), `email` (`VARCHAR(120) NULL`), `gender`, `date_of_birth`,
      `marital_status`, `district`, `business_name`, `business_type`: normalize/validate format cleanly (`NULL` if optional
      field is blank/malformed; track non-PII hygiene counters).
    - `state_id`: case-insensitive match of trimmed `sn_legacy.customer.state` against `sn_core.state.name` (`NULL` if no
      exact match).
    - `status`: `'ACTIVE'` (or `'INACTIVE'` if flagged `needs_review = 1`? Default `'ACTIVE'`; `needs_review` recorded in
      preflight counter / `migration_diff` note if non-zero — see §15 #4).
    - `migrated_from = String(legacy_customer.id)` and `sn_legacy.migration_id_map` row (`entity_kind = 'CUSTOMER'`).

**Verification (`02-preflight` & `05-compare`)**

14. **Expanded preflight (`02-preflight`) & comparison (`05-compare`).**
    - `02-preflight` adds non-PII checks for `T-46`: `users` invalid/missing phone/email counts, cross-loan-type
      merge candidate pairs, `customer` missing Aadhaar / invalid or duplicate phone / missing application branch link /
      `needs_review = 1` counts.
    - `05-compare` in `--mode full` checks counts and invariants across **all 4 domains** (locations, roles/grants,
      staff logins/users/roles/branches, business customers), records any missing/skipped/conflicting entities in
      `sn_legacy.migration_diff` (auto-resolving rows covered by `sn_legacy.migration_decision`), and emits a consolidated
      non-PII summary table.

## 3. Legacy behaviour (reference)

`J` = `be-main/src/main/java/sreenidhi/microfinanceSystem`, `D` = `Dump20261218.sql` DDL (`sn_legacy`).

| # | Rule as the legacy app does it | Legacy code / DDL (`file:line`) | Kept? |
|---|---|---|---|
| 1 | `states`, `region`, `branch` allow nullable `branch.region_id` (5 rows in `Dump20261218.sql`) and no uniqueness on names within parent | `D`: `states`, `region`, `branch` | Mapped all to `code`; NULL `region_id` → `R000` `'Unassigned'` (or `migration_decision`); duplicate names flagged |
| 2 | `roles` (`role_name`, `loan_type`, `UNIQUE(role_name, loan_type)`), `actions` (`action_name`, `loan_type`), `role_action_mapping` (`role_id`, `action_id`, `loan_type`, no FKs) | `D`: `roles`, `actions`, `role_action_mapping`; `document-2026-12-02T14-14-33-490Z.md` | Copied to `sn_core.roles` + mapped `role_permission` via crosswalk (checked against `permission` + `T-05` fit); `role` seed table dropped |
| 3 | `users` stores `loan_type` per row, bcrypt/plaintext/hashed `password`, nullable `phone_no`, required `email`, `user_id` (`10000+id`), separate accounts for same staff across Business & Group (`duplicateUserEmails: 4`, `duplicateUserPhones: 4` in prod dump) | `D`: `users`, `user_role_mapping`, `user_branch_mapping`; `J/serviceimpl/UsersServiceImpl.java:50-97` | Merged into 1 `sn_core.user_login` (`password_hash = '!'`, `must_reset_password = 1`) + `sn_core.users` + union of `user_role` & `user_branch`; `user` seed table dropped |
| 4 | `customer` holds `aadhaar_number` (`varchar(12) NULL`), `phone` (`varchar(15) NULL`, non-unique index), text `state`, `needs_review`, `source_application_id`, and **no `branch_id` column** | `D`: `customer`, `loan_applications` (`branch_id`, `customer_id`); `V13` (`sn_business.customer`) | Copied to `sn_business.customer`; `branch_id` derived from `loan_applications`; strict unique `aadhaar_number` (12) and `phone` (10) enforced |

## 4. Differs from legacy

| # | Legacy | New | Why (issue / decision) |
|---|---|---|---|
| 1 | Two separate user logins for Business vs Group staff | Merged into 1 `user_login` + 1 `users` row + combined `user_role` / `user_branch` | Decision 4 & 5 (`T-01`, `T-05`) |
| 2 | Legacy passwords carried or hardcoded seed passwords active | `password_hash = '!'`, `must_reset_password = 1`; admin resets / bootstrap sets credentials | `CLAUDE.md` rule 8 & `T-01` |
| 3 | `branch.region_id` nullable; no `uk_*_name` check | Every branch requires a region (`R000` `'Unassigned'` fallback); name collisions blocked | `T-07` schema & `T-23` §5 |
| 4 | Unconstrained `user_role_mapping` / `role_action_mapping` | Validated FKs, `T-05` role/permission & branch/workspace fit | `T-03`, `T-05`, `T-24` |
| 5 | `customer.branch_id` absent; loose phone/Aadhaar length & duplicate phones allowed | `branch_id` derived from `loan_applications` (`NOT NULL`); strict unique `CHAR(12)` Aadhaar & `VARCHAR(10)` phone; dirty rows reported via `migration_diff` | `T-33` / `V13` `sn_business.customer` constraints & Decision 9 |

## 5. Database

**Production / app schemas (`sn_core`, `sn_business`, `sn_group`):** **No new Flyway migration added by T-46.** Target
tables come from existing `V2..V12` migrations (`sn_core` identity, permissions, locations, product settings) plus `V13`
(`sn_business.customer` on the local prototyping branch; `T-33` in production roadmap).

**Local staging addition (`tools/migration/sql/00_staging_tables.sql`, `sn_legacy` only):**

| Schema.table | New/Changed | Columns / notes |
|---|---|---|
| `sn_legacy.migration_id_map` | New (local) | `id` PK, `entity_kind` (`STATE`/`REGION`/`BRANCH`/`ROLE`/`USER`/`CUSTOMER`), `legacy_id` BIGINT, `legacy_code` VARCHAR(64) ∅, `target_schema` VARCHAR(30), `target_table` VARCHAR(64), `target_id` BIGINT, `updated_at` DATETIME(3); `UNIQUE(entity_kind, legacy_id)` — **zero PII** |

```sql
-- Append to tools/migration/sql/00_staging_tables.sql (local sn_legacy only; NOT Flyway)
CREATE TABLE IF NOT EXISTS sn_legacy.migration_id_map (
    id            BIGINT      NOT NULL AUTO_INCREMENT,
    entity_kind   VARCHAR(30) NOT NULL,
    legacy_id     BIGINT      NOT NULL,
    legacy_code   VARCHAR(64) NULL,
    target_schema VARCHAR(30) NOT NULL,
    target_table  VARCHAR(64) NOT NULL,
    target_id     BIGINT      NOT NULL,
    updated_at    DATETIME(3) NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_migration_id_map (entity_kind, legacy_id),
    KEY ix_migration_id_map_target (target_schema, target_table, target_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
```

**Data mapping (`sn_legacy` → `sn_core` & `sn_business`):**

| Legacy source (`sn_legacy`) | Target (`sn_core` / `sn_business`) | Key matching & reconciliation check |
|---|---|---|
| `states` (all) → `region` (all) → `branch` (all) | `sn_core.state`, `region`, `branch` | Match on normalized `code`; count & duplicate checks in `05-compare` |
| `roles` (`loan_type` ∈ `{business, group, both}`) | `sn_core.roles` (`code`, `name`, `description`, `loan_type`, `single_branch`, `active = 1`) | Match `'ADMIN'` by `code = 'ADMIN'`; custom roles by `(name, loan_type)` / `code` |
| `role_action_mapping` + `actions` | `sn_core.role_permission` (`role_id`, `permission_id`, `scope`) | Crosswalk mapped + `permission` present + `fits(role.loan_type, perm.loan_type)` |
| `users` (`email`, `phone_no`, `first_name`, `last_name`, `username`, `user_id`, `loan_type`) | `sn_core.user_login` (`password_hash = '!'`, `must_reset_password = 1`) + `sn_core.users` (`employee_code`, `default_workspace = NULL`) | Deduped by `email` / normalized 10-digit `phone`; all legacy `users.id` mapped in `migration_id_map` |
| `user_role_mapping` (valid rows) | `sn_core.user_role` (`user_id`, `role_id`) | Union across merged accounts; count & mismatch check in `05-compare` |
| `user_branch_mapping` (valid rows fitting workspace) | `sn_core.user_branch` (`user_id`, `branch_id`, `primary_branch`) | Union matching workspace; conflict check for `single_branch` roles |
| `customer` + `loan_applications.branch_id` | `sn_business.customer` (`customer_number`, `aadhaar_number`, `pan_number`, `name`, `phone`, `address`, `state_id`, `branch_id`, `migrated_from`) | Match on `migrated_from`; non-PII count reconciliation + conflict diff rows |

## 6. Domain / DTOs (Tooling & scripts)

Files added/updated in `tools/migration/`:

| Artifact | Path | Purpose |
|---|---|---|
| Full master/people step | `tools/migration/steps/03_masters.js` | Runs in `--mode full` (with shared sync helpers factored cleanly out of `03_trial_masters.js`) |
| Location/settings shared helper | `tools/migration/lib/masters-sync.js` | Shared functions for product settings sync and location copy (`T-45` trial limit vs `T-46` full) |
| Permission crosswalk | `tools/migration/lib/permission-crosswalk.js` | Explicit mapping from legacy `actions.action_name` to target `sn_core.permission.code` & `scope` |
| Customer/user normalizers | `tools/migration/lib/normalize.js` | Pure, unit-tested helpers for Indian 10-digit phone, 12-digit Aadhaar, 10-char PAN, 6-digit pincode, safe username/role-code generation (zero PII logging) |
| CLI, preflight, compare, tests | `tools/migration/migrate.js`, `02_preflight.js`, `05_compare.js`, `sql/00_staging_tables.sql`, `testdata/sample_legacy.sql`, `test/migration.test.js` | Wire `--step 03-masters` / `--mode full`, expand preflight hygiene + diff comparison + automated integration tests (`M7–M12`) |

## 7. Endpoints

**N/A** — T-46 adds no HTTP endpoints (`E2`).

## 8. Service logic (Full `03-masters` pipeline)

1. **`02-preflight` (extended):**
   - Existing `T-45` checks plus `T-46` non-PII checks: `usersInvalidPhones`, `usersMissingEmail`, `usersMergeCandidates`,
     `customerMissingAadhaar`, `customerDuplicateAadhaar`, `customerInvalidPhones`, `customerDuplicatePhones`,
     `customerMissingBranchLink`, `customerNeedsReview`.
2. **`03-masters` transaction per domain (`conn` transaction inside each major group or single atomic transaction):**
   - **Step 1 (Settings & Locations):** Execute product/go-live sync and copy all `states`, `region` (`R000` `'Unassigned'`
     or `BRANCH_REGION` decision), `branch`, writing `sn_legacy.migration_id_map`.
   - **Step 2 (Roles & Grants):** Map `sn_legacy.roles` → `sn_core.roles` and grant mapped permissions into
     `sn_core.role_permission` respecting `T-05` `fits(...)`. Record `ROLE` in `migration_id_map`.
   - **Step 3 (Staff Users, Mergers & Links):** Cluster `sn_legacy.users` by email/phone, flag ambiguous identity splits
     to `sn_legacy.migration_diff`, insert/upsert `user_login` (`password_hash = '!'`, `must_reset_password = 1`) + `users`,
     record all merged legacy IDs in `migration_id_map`, and upsert `user_role` + `user_branch` enforcing `T-05` workspace
     fit and `single_branch` conflict logging.
   - **Step 4 (Business Customers):** Resolve `branch_id` via `source_application_id` or latest `loan_applications`,
     validate/normalize `aadhaar_number`, `phone`, `name`, `address`, `state_id`, upsert `sn_business.customer` keyed by
     `migrated_from` (handling `uk_customer_aadhaar`/`uk_customer_phone` conflicts gracefully via `migration_diff`), and
     write `migration_id_map`.
3. **`05-compare` (`--mode full`):**
   - Compare legacy totals vs target row counts + `migration_id_map` coverage for states, regions, branches, roles, users,
     and customers; preserve/apply `sn_legacy.migration_decision` carry-over; report `OPEN` vs `RESOLVED` diffs without
     PII.

## 9. Screens

**N/A** — T-46 has no frontend screen (`E2`).

## 10. Edge cases

- **Merged staff with >1 branch and `single_branch = 1` role:** Keep deterministic primary branch (or `migration_decision`),
  log `USER_SINGLE_BRANCH_CONFLICT` (`OPEN`), do not silently drop audit visibility.
- **Duplicate `users` email or phone where one account has an empty phone vs non-empty phone:** Safe merge using the
  non-empty phone; conflict diff raised only when **two distinct valid** phones or two distinct valid emails clash on the
  same cluster.
- **Legacy `customer` without `loan_applications` (`branch_id` unknown):** Skipped and logged to `migration_diff` (`figure = 'branch_id'`) so no FK/NOT NULL error aborts clean rows.
- **Legacy `customer` with `+91` prefix, spaces, or duplicate phone across 2 customer rows:** Stripped/normalized to 10
  digits; first clean/canonical row (or `migration_decision` winner) loads, colliding row logs `CUSTOMER_CONFLICT` (`OPEN`)
  with zero phone digits printed.
- **Target `sn_business.customer` absent (if run against `main`/`develop` before `T-33` merges):** `02-preflight`
  checks if `sn_business.customer` exists; in `--mode full` without `sn_business.customer`, `03-masters` fails cleanly
  with a clear message before partially committing customer step.
- **Target `sn_core.permission` lacks future Phase C/F codes:** `03-masters` inserts roles + grants for all currently
  seeded matching permissions and counts unmapped future actions cleanly in `counts_json`.

## 11. Tests

**Unit + Testcontainers/local MySQL 8.4 integration tests (`tools/migration/test/migration.test.js`):**

| ID | Test | Given / When / Then |
|---|---|---|
| M7 | `normalizers_handle_indian_phones_aadhaar_and_codes` | Given messy `+91 98765-43210`, `09876543210`, `1234 5678 9012`, invalid short strings; normalization produces exact 10-digit/12-digit formats or `null`, and code builders stay within column lengths |
| M8 | `full_locations_respects_branch_region_decision_and_unassigned` | Given a branch with `region_id NULL` and an owner `BRANCH_REGION` decision for another `NULL`-region branch; `03-masters` places one under decided region and one under `R000` `Unassigned` |
| M9 | `roles_and_crosswalk_enforce_fit_and_leave_admin_intact` | Given legacy Business & Group roles mapped to mixed actions; `03-masters` creates roles, grants only matching & `T-05`-fitting permissions, never modifies `ADMIN`, and skips unseeded actions cleanly |
| M10 | `users_merge_dual_accounts_set_sentinel_password_and_combine_links` | Given 2 synthetic `sn_legacy.users` rows (1 BUSINESS, 1 GROUP) sharing email/phone; `03-masters` creates 1 `user_login` (`password_hash = '!'`, `must_reset_password = 1`), 1 `users`, unions roles & branches, and maps both legacy IDs in `migration_id_map` |
| M11 | `customers_derive_branch_and_quarantine_dirty_rows_without_pii` | Given synthetic clean customers (resolving `branch_id` from `loan_applications`) + 1 duplicate phone + 1 missing Aadhaar; clean rows copy to `sn_business.customer`, dirty rows record `OPEN` non-PII `migration_diff` rows, stdout contains zero PII strings |
| M12 | `full_masters_idempotent_rerun_and_compare_clean` | Running `03-masters` + `05-compare` twice produces identical counts across all `sn_core` / `sn_business` tables and preserves `migration_decision` resolutions across `01-restore` |

**Repo harness & regression checks:**
- `node .claude/scripts/check-harness.js` passes (0 findings; zero hardcoded secrets or passwords).
- Existing `M1–M6` synthetic tests in `tools/migration/test/migration.test.js` continue passing.

## 12. Rollback

- **Local trial DB (`sn_legacy`, `sn_core`, `sn_business`):** Reset `sn-mysql-temp` (or `docker compose down -v` and re-apply Flyway baseline). Because migration scripts are local tooling (`E2`), no production application deployment or Flyway rollback is needed.
- **Code/scripts:** Revert the `T-46` commit(s) on `feature/T-45-migration-tooling`.

## 13. Docs to update (docs-sync)

- [ ] `.claude/skills/migrate/SKILL.md` (document `--mode full` / `03-masters` & `migration_id_map`)
- [ ] `docs/base/database.md` (note `sn_legacy.migration_id_map` in local staging section)
- [ ] `docs/tracker.md`

## 14. Assumptions

1. Prototype development runs on `feature/T-45-migration-tooling` using local `V13` (`sn_business.customer` already present in `sn-mysql-temp`), as requested by the owner. Before creating a clean PR into `develop`, `T-46` merges only after `T-33` lands `sn_business.customer` on `develop` (and without carrying local-only `V13`).
2. `03-masters` preserves `id = 1` (`system` user) and `ADMIN` role untouched.
3. Customer document files (`loan_files`, `shop_verification_files`, `disbursement_files`) remain in Cloudinary until `T-29` (`sn_business.customer_file` is left empty by `T-46`).

## 15. Open questions

1. **Duplicate staff emails/phones (`duplicateUserEmails: 4`, `duplicateUserPhones: 4` in prod dump):** Should `T-46`
   automatically **merge** accounts sharing a normalized `email` or `phone` into one `sn_core.user_login` with
   combined `user_role` and `user_branch` links whenever there is no contradictory identity conflict (and only log
   ambiguous splits as `USER_IDENTITY_CONFLICT` in `migration_diff`)?
   *Suggestion: **Yes** — automatic clean merge matches `T-01`/`T-05` Decision 4 & 5, while logging any ambiguous split to `migration_diff`.*
2. **`roles.single_branch` detection:** Should `T-46` set `sn_core.roles.single_branch = 1` whenever the legacy role
   name contains `agent` (case-insensitive) unless overridden via `migration_decision`?
   *Suggestion: **Yes** — preserves `T-24` single-branch rule for agents as data without hardcoding role names in Java.*
3. **`nullRegionBranches: 5` handling in `--mode full`:** Keep routing branches with `region_id IS NULL` to
   `'R000'` (`'Unassigned'`) unless an explicit `BRANCH_REGION` decision exists in `sn_legacy.migration_decision` (so
   admins assign real regions later in `T-23`), or block `--mode full` until every branch has a decision?
   *Suggestion: **Route to `'R000'` `'Unassigned'` by default** (non-blocking), overriding automatically if a `BRANCH_REGION` decision is recorded.*
4. **Dirty `sn_legacy.customer` rows (`needs_review = 1`, missing/duplicate Aadhaar/phone, missing branch link):** Should
   `T-46` copy all valid rows and quarantine invalid/duplicate rows into `sn_legacy.migration_diff` (`OPEN` for
   `decide.js` / legacy cleanup), and map `needs_review = 1` clean customers as `ACTIVE` with an informational count in
   preflight?
   *Suggestion: **Yes** — copy valid rows (setting `status = 'ACTIVE'`), quarantine missing/duplicate unique keys into `migration_diff` without halting clean rows.*
