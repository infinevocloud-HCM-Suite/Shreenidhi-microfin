# T-32 — Loan products and settings

| Field | Value |
|---|---|
| Status | MERGED |
| Phase | A. Foundation (A3) — `docs/order-of-work.md` |
| Loan type | Both (all tables in `sn_core`) |
| Branch | `feature/T-32-loan-products-settings` (from `develop`) |
| PR | [#29](https://github.com/infinevocloud-HCM-Suite/Shreenidhi-microfin/pull/29) (merged to `develop` 2026-12-09) |
| Depends on | T-07 (MERGED 2026-12-08), T-00 (MERGED 2026-12-07), T-03 (MERGED 2026-12-08); decisions D-07, D-04, D-10, D-11, 3 (all DECIDED) |
| Approved by / date | Owner, 2026-12-04 (approved before T-00 and T-07 merged; build waits for both) |

Legacy paths: `BE` = `be-main/src/main/java/sreenidhi/microfinanceSystem`, `GL` = `be-gl/src/main/java/sreenidhi/microfinanceSystem`,
`FE` = `fe-main/src`, `FEGL` = `fe-gl/src`. Rules from `GL`/`FEGL` are **untested in legacy**.

> **CHANGED during build (2026-12-08, owner-approved):**
> 1. `RuleViolationException` keeps `T-00`'s HTTP `400 BAD_REQUEST` (`T-00` rule 3 / `ApiExceptionHandlerTest`), extended with optional `List<FieldValidationError>` so field/row errors populate `errors[]`. All `422` status references in sections 2, 7, 8, 10, and 11 map to `400` with the same `code`.
> 2. All 10 new `sn_core` tables in `V5` are added to `MUTABLE_TABLES` in `AppGrantsFlywayCallback` (`T-07` fail-closed DB grants).
> 3. Renumbered migration from `V3` to `V5` after `T-03` (`V3`) and `T-47` (`V4`) merged on `develop`; added `SettingsPermissions` (`@PermissionDef`) and `ADMIN` `role_permission` grants (`scope = 'ALL'`) in `V5`.
> 4. Read-API enums (`RateBasis`, `InterestMethod`, `RepaymentFrequency`, `PenaltyRuleType`, `DocumentAppliesTo`) live in `core.products.api` so external modules can import `ProductCatalog` without violating `productDomainEncapsulated`.
>
> **CHANGED at review (2026-12-09, owner decision):**
> 5. **Holidays are "all states" only in release 1.** The Holidays tab has no state picker and always sends `stateId = null`; the API, table and `isHoliday(date, stateId)` keep per-state support for the ticket that adds a states list endpoint (KNOWN_GAPS 13). Section 9 "add date/name/state" reads "add date/name" for now.
> 6. `GET /api/settings/holidays?year=` is bounded to 2000..2100 (`400 INVALID_YEAR`).

## 1. Requirement

Today each loan type has one row of Loan Settings (rate, basis, maximum amount, fee %, monthly penalty, grace
days, go-live date) plus a list of amount ranges with the tenures allowed in each. Everything else a loan needs
(penalty slabs for group loans, document checklist, business types, payment modes, holidays, financial years) is
hard-coded in Java or in the screens. The business decided (D-07) to replace the settings row with **loan
products**: named plans per loan type, with one default product per loan type that carries today's values so the
first release behaves like legacy.

This ticket builds:

| Area | What |
|---|---|
| Products | `loan_product`, `loan_product_range` (amount bands + tenures), `penalty_rule` + `penalty_slab`, `product_document`; one default product per loan type seeded with legacy values |
| Global settings | `app_setting` (typed key/value) seeded with the keys later tickets read |
| Calendar | `holiday` (per state or all), `financial_year` (April–March) seeded for 25-26 and 26-27 |
| Lists | `lookup_type` + `lookup_value`, seeded from the lists fixed in legacy screens |
| Read API for other modules | `ProductCatalog` (Java) and `GET` endpoints the application forms use |
| Screen | **Loan Settings** (admin): Products tab (list + product form with ranges, penalty, documents), Global settings, Holidays, Financial years, Lists, Change history |

Out of scope: the EMI **quote** (feature C4) needs the one calculator, which is T-09; T-09 adds `POST
/api/products/{id}/quote` on top of `ProductCatalog`. The penalty **job** is T-10; the schedule generator is T-09;
copying terms onto an application is T-34/T-41. Users: admins (edit), every staff role that opens an application
form (read).

## 2. Business rules

1. **A product belongs to one loan type** (`BUSINESS` or `GROUP`). All product endpoints work on the loan type of
   the caller's workspace (`CurrentUser.loanType()`); a product of the other type is `404`.
2. **Exactly one default product per loan type**, always active. Making another product the default clears the
   flag on the old one in the same transaction. The default product cannot be deactivated (`409 CONFLICT`,
   code `DEFAULT_PRODUCT`).
3. **Nothing is deleted.** Products and lookup values are retired with `active = 0`. A holiday may be removed only
   while its date is in the future (a past holiday may already have shaped schedules).
4. **Rate caps are fixed in code (regulatory), as legacy:** `interest_rate > 0`; ≤ 10 when `rate_basis = MONTHLY`,
   ≤ 120 when `ANNUAL`. `interest_method` is `FLAT` only (D-01). Rates are `DECIMAL(9,4)`, up to 4 decimals.
5. **Amounts are whole rupees**, stored `DECIMAL(15,2)` with `.00`. `0 < min_amount ≤ max_amount`.
6. **Processing fee** `0 < processing_fee_percent ≤ 100` (legacy). `fee_gst_percent` null (no GST) or `0..100`.
7. **Day counts**: `grace_days` 0–28 (legacy); `overdue_after_days ≥ 1`; `npa_after_days > overdue_after_days`;
   `backdate_limit_days ≥ 0` (0 = today only, D-10); `max_active_loans_per_person ≥ 1`.
8. **Allowed repayment frequencies** per product: a non-empty subset of `DAILY, WEEKLY, FORTNIGHTLY, MONTHLY`.
   Business products allow `DAILY` only (legacy business is daily). Group products allow any of the four.
9. **Ranges** (replaced as a whole set, as legacy), sorted by `min_amount`:
   a. at least one range; b. the first starts at the product's `min_amount`; c. each next range starts at the
   previous `max_amount + 1` (no gap, no overlap); d. each range has `max_amount ≥ min_amount`; e. the last ends
   exactly at the product's `max_amount`; f. each range has at least one tenure, every tenure 1–60 months,
   duplicates removed, stored ascending.
10. **Changing the product's `min_amount`/`max_amount`** must come with a valid range set when the stored ranges
    would break rule 9b/9e (one request, one transaction; the `PUT` accepts `ranges`). Otherwise
    `422 RULE_VIOLATION` code `RANGES_MISMATCH`.
11. **Penalty rule** (D-04), one per product: `rule_type` ∈ `MONTHLY_FLAT` (uses `amount`), `PER_MISSED_INSTALMENT`
    (uses `amount`), `PER_DAY_SLAB` (uses slabs), `NONE`. `amount ≥ 0`; `grace_days` 0–28. Slabs: `from_day ≥ 1`,
    the first starts at 1, contiguous (`next.from_day = prev.to_day + 1`), only the last may have `to_day` null
    (open-ended), each slab has exactly one of `amount_per_day` / `flat_amount`, both ≥ 0. Optional cap:
    `cap_amount ≥ 0` and/or `cap_percent_of_emi` 0–100. How the job applies the rule is T-10's; this ticket only
    stores and validates it.
12. **Document checklist** rows reference a `stage.code` of the product's loan type (T-07 seed) and a
    `lookup_value.code` of type `FILE_TYPE`; `applies_to` ∈ `APPLICANT, GUARANTOR, NOMINEE, SHOP`; `NOMINEE` only
    on group products, `GUARANTOR` and `SHOP` only on business products. Unique per (product, stage, document,
    applies_to). Replaced as a whole set.
13. **A change applies to new applications only.** No loan or application row is touched by this ticket; later
    tickets copy the terms they need at application time (architecture §5).
14. **Effective from**: a product is offered on application forms when `active = 1` and `effective_from ≤ today`
    (IST clock). The default product's `effective_from` may not be in the future.
15. **Audit**: every create/update of a product (with its ranges, penalty rule, slabs, documents as one JSON
    snapshot), app setting, holiday, financial year and lookup value writes one `audit_log` row through
    `AuditLogService.record` (`action = SETTING`, before/after JSON). This replaces `loan_settings_history`.
16. **App settings are typed**: `value_type` ∈ `INT, DECIMAL, TEXT, BOOL, DATE`; the value is validated against
    the type on save (`INT` → `Long`, `DECIMAL` → `BigDecimal`, `BOOL` → `true`/`false`, `DATE` → ISO date, or
    empty when `nullable = 1`). Keys are seeded only by Flyway; the API edits values, never creates keys.
17. **Financial years**: April 1 – March 31, `code` = `yy-yy` as `FinancialYears.fyCode` (T-07). Exactly one row has
    `current_year = 1`. Adding a year checks the dates match the code; years never overlap.
18. **Holidays**: unique per (date, state); `state_id` null = every state. Holidays are stored now and used by T-09
    only when a product has `skip_holidays = 1`; both seeded products have it `0` (decision 3).
19. **Lookup values**: `code` is upper snake case, unique per type, immutable after create (records store it);
    `label`, `sort_order` and `active` are editable. Types with `editable = 0` (`PAYMENT_MODE`, `FILE_TYPE`, whose
    codes are Java enums) allow label/sort edits but no new values and no deactivation.
20. **Acting user** for every write is `CurrentUser` (who-did-it and audit); never from the body.
21. **Optimistic lock**: products, app settings and lookup values carry `version`; a stale write → `409 CONFLICT`.

## 3. Legacy behaviour (reference)

| # | Rule as the legacy app does it | Legacy code (`file:line`) | Kept? |
|---|---|---|---|
| 1 | One settings row per loan type: rate, basis, max amount, fee %, penalty amount, grace days, go-live date, penalty start month | `BE/model/LoanSettings.java:93-115`; `be-gl/src/main/resources/db/migration/V21__GL-R-01_group_loan_settings.sql:25-45` | Changed: product table (D-07) |
| 2 | Seed values business: 1.5 %/month, max ₹3,00,000, fee 5 %, penalty ₹500, grace 0 | `be-main/src/main/resources/db/migration/V7__R-08_loan_settings.sql:19-22`; `BE/service/impl/LoanSettingsServiceImpl.java:56-66` | Yes: default business product |
| 3 | Seed values group: 1.5 %/month, max ₹3,00,000, fee 3 %, penalty 0, grace 0 | `be-gl/src/main/resources/db/migration/V21__GL-R-01_group_loan_settings.sql:43` | Yes: default group product |
| 4 | Rate > 0; monthly ≤ 10; annual ≤ 120; basis MONTHLY or ANNUAL | `BE/service/impl/LoanSettingsServiceImpl.java:89-103` | Yes (rule 4) |
| 5 | Max amount > 0; fee 0 < x ≤ 100; penalty ≥ 0; grace 0–28 | `BE/service/impl/LoanSettingsServiceImpl.java:105-120` | Yes (rules 5–7) |
| 6 | Max amount may not drop below the highest range ceiling | `BE/service/impl/LoanSettingsServiceImpl.java:122-133` | Changed: must equal the last range's ceiling (rules 9e, 10) |
| 7 | Ranges: first starts at 1, contiguous +1, to ≥ from, ≥ 1 tenure, tenure 1–60, last ends at max; whole set replaced (deletes flushed first) | `BE/service/impl/LoanSettingsServiceImpl.java:162-251` | Yes (rule 9); first starts at the product minimum |
| 8 | Seed ranges 1–1,00,000 {12}; –1,50,000 {12,15}; –2,00,000 {12,15,18}; –2,50,000 {+21}; –3,00,000 {+24}; same for group | `be-main/src/main/resources/db/migration/V7__R-08_loan_settings.sql:41-53`; `be-gl/.../V21__GL-R-01_group_loan_settings.sql:77-103` | Yes: seeded on both default products |
| 9 | History: one row per changed field, old/new as text, `changed_by` string | `BE/service/impl/LoanSettingsServiceImpl.java:335-347`; `BE/model/LoanSettingsHistory.java:148-161` | Changed: `audit_log` JSON snapshot (rule 15) |
| 10 | Grace days "as in force" at a month end, read back from history | `BE/service/impl/LoanSettingsServiceImpl.java:293-316` | No: grace is copied onto the loan's terms (T-10 reads the loan, not history) |
| 11 | Amount whole rupees, ≤ max; tenure must be one of the range containing the amount; rate override only for ADMIN/APPROVAL_MANAGER role names | `BE/serviceimpl/settings/LoanTermsValidator.java:103-155, 157-167` | Range lookup kept in `ProductCatalog.tenuresFor`; override by permission is T-34 |
| 12 | Endpoints guarded by role names (`hasRole('ADMIN')`) | `BE/controller/LoanSettingsController.java:32-68` | No → actions (CLAUDE.md rule 5) |
| 13 | Application defaults (rate, basis, max, fee, ranges) readable by ADMIN, AGENT, APPROVAL_MANAGER | `BE/controller/LoanSettingsController.java:57-61`; `BE/service/impl/LoanSettingsServiceImpl.java:266-278` | Yes → `GET /api/products` (rule 14) |
| 14 | Settings row created in Java on first read when missing | `BE/service/impl/LoanSettingsServiceImpl.java:54-69` | No → Flyway seed only |
| 15 | EMI quote endpoint on the settings controller | `BE/controller/LoanSettingsController.java:63-68`; `BE/util/EmiCalculator.java:17-66` | Moved to T-09 |
| 16 | Business penalty: one flat amount per month from settings, after month end + grace days | `be-main/src/main/java/sreenidhi/microfinanceSystem/serviceimpl/collection/PenaltyServiceImpl.java` (`applyMonthlyPenalties`, amount from `LoanSettings::getPenaltyAmount`) | Yes as data: `MONTHLY_FLAT` ₹500, grace 0 |
| 17 | Group penalty slab hard-coded: days 1–7 ₹5/day, 8–30 ₹10/day, > 30 flat ₹300 | `GL/serviceimpl/groupLoans/LoanPenaltyServiceImpl.java:151-175` (untested) | Yes as data: `PER_DAY_SLAB` seeded |
| 18 | Group repayment frequency chosen per loan: DAILY, WEEKLY, MONTHLY | `GL/enumuration/EmiFrequency.java:6`; `be-gl/src/main/resources/db/migration/V1__R-00a_baseline.sql:414` (untested) | Yes, plus FORTNIGHTLY (architecture) |
| 19 | Group key/value `settings` table (`groupCount` default 2), no permission check | `GL/serviceimpl/groupLoans/SettingsServiceImpl.java:23-60`; `GL/controller/groupLoans/SettingsController.java:60-83` | Changed: typed `app_setting`, guarded; `groupCount` not carried (Assumption 8) |
| 20 | Business types fixed in the form: Retail, Wholesale, Manufacturing, Service, StreetVendor, HomeBusiness (Hindi + English labels) | `FE/LoanApplication/BusinessDetails.jsx:124-129` | Yes → `lookup_value` BUSINESS_TYPE |
| 21 | Address proof types fixed: GST, Electricity, Rent | `FE/LoanApplication/BusinessDetails.jsx:165-167` | Yes → ADDRESS_PROOF_TYPE |
| 22 | Guarantor relations fixed: Father, Mother, Brother, Sister, Spouse, Friend, Other | `FE/LoanApplication/GuarantorInfo.jsx:19-26` | Yes → RELATION |
| 23 | Payment modes fixed in group screens: CASH, UPI, BANK_TRANSFER | `FE/GroupLoanComponents/Admin/Member-Loan-Applications/MemberLoanCollection/ViewLoanCollectionDetailsModal.jsx:44` | Yes, plus CHEQUE (T-07 `PaymentMode`) |
| 24 | Screen: three tabs (General, Amount Ranges & Tenures, Audit Trail History); range rows with a tenure picker 1–60; client-side contiguity check | `FE/pages/LoanSettings.jsx:76-77, 217-245, 494-504, 1068-1090` | Yes, as sections of the product form |
| 25 | Group screen: no penalty/grace fields; lowering the maximum saves ranges in the same call | `FEGL/pages/LoanSettings.jsx` (`groupMaxChanged`, `generalBlockedByRanges`) (untested) | Yes in spirit (rule 10), for both types |

## 4. Differs from legacy

| # | Legacy | New | Why (issue / decision) |
|---|---|---|---|
| 1 | One settings row per loan type | Many products per loan type, one default | D-07; open-questions P1 |
| 2 | No minimum amount | `min_amount` per product (seed 1) | open-questions P4 |
| 3 | Penalty: one amount (business) or slab in code (group) | `penalty_rule` + `penalty_slab` as data, with cap fields | D-04; N1, N2 |
| 4 | `loan_settings_history` per field | `audit_log` JSON snapshot | T-07 rule 10; features C3 |
| 5 | Grace "as in force" read from history | Grace copied onto the loan's terms at disbursement (T-35/T-41) | Simpler and exact; P3 |
| 6 | Seed in Java on first read | Flyway seed only | CLAUDE.md rule 6 |
| 7 | Role-name guards | Action guards (`settings.*`) | CLAUDE.md rule 5 |
| 8 | Lists fixed in screens | `lookup_type` / `lookup_value`, admin-editable | open-questions I10 |
| 9 | No holidays, no FY table | `holiday`, `financial_year` | S2, C4; decision 3 keeps `skip_*` off |
| 10 | Group key/value settings with no checks | Typed `app_setting`, keys seeded only | CLAUDE.md rules 5, 6 |
| 11 | Max amount ≥ last range ceiling | Max = last ceiling exactly; change both in one request | Removes a state legacy allowed (a max no range covers) |
| 12 | `database.md`: `loan_product.repayment_frequency` single value | `allowed_frequencies` list | Group loans pick the frequency per application (legacy row 18) |
| 13 | `database.md`: `penalty_rule` has no amount | `amount` column for MONTHLY_FLAT / PER_MISSED_INSTALMENT | Business ₹500 needs a home |
| 14 | `database.md`: `holiday.date`, `financial_year.current`, `app_setting.key`/`value` | `holiday_date`, `current_year`, `setting_key`/`setting_value` | Avoid MySQL reserved/keyword names |
| 15 | Quote at `/api/loan-settings/quote` | Moved to T-09 (`/api/products/{id}/quote`) | Needs the one calculator (T-09) |

## 5. Database

All tables in `sn_core`, who-did-it columns as T-07 rule 3, collation `utf8mb4_0900_ai_ci`.

| Schema.table | New/Changed | Columns / notes |
|---|---|---|
| `sn_core.loan_product` | New | per SQL; `version` for optimistic lock; generated `default_marker` for one default per type |
| `sn_core.loan_product_range` | New | `tenures_months` comma list (as `database.md`) |
| `sn_core.penalty_rule` | New | one per product (U `product_id`); `amount` added |
| `sn_core.penalty_slab` | New | CHECK exactly one of per-day / flat |
| `sn_core.product_document` | New | |
| `sn_core.app_setting` | New | `setting_key` U; `nullable`, `version` |
| `sn_core.holiday` | New | FK `state` (T-07); generated `state_key` for the unique key |
| `sn_core.financial_year` | New | generated `current_marker` for one current year |
| `sn_core.lookup_type`, `sn_core.lookup_value` | New | |
| `sn_core.permission` | Seed rows | 8 actions below |
| `sn_business.loan_account`, `sn_group.loan_account` | Unchanged | `product_id` stays a plain cross-schema column (T-07 rule 7) |

```sql
-- backend/src/main/resources/db/migration/V5__T-32_loan_products_and_settings.sql
-- Loan products, penalty rules, document checklist, app settings, holidays, financial years, lookup lists.
-- Seeds: one default product per loan type with the legacy seed values, ranges, penalty rules, document
-- checklist, lists, financial years, settings keys and the settings permissions. created_by = 1 (system user, T-07).

CREATE TABLE sn_core.loan_product (
    id                          BIGINT        NOT NULL AUTO_INCREMENT,
    loan_type                   VARCHAR(30)   NOT NULL,                 -- BUSINESS, GROUP
    code                        VARCHAR(30)   NOT NULL,
    name                        VARCHAR(100)  NOT NULL,
    description                 VARCHAR(500)  NULL,
    interest_rate               DECIMAL(9,4)  NOT NULL,
    rate_basis                  VARCHAR(30)   NOT NULL,                 -- MONTHLY, ANNUAL
    interest_method             VARCHAR(30)   NOT NULL DEFAULT 'FLAT',  -- FLAT
    allowed_frequencies         VARCHAR(60)   NOT NULL,                 -- comma list of DAILY, WEEKLY, FORTNIGHTLY, MONTHLY
    min_amount                  DECIMAL(15,2) NOT NULL,
    max_amount                  DECIMAL(15,2) NOT NULL,
    processing_fee_percent      DECIMAL(9,4)  NOT NULL,
    fee_gst_percent             DECIMAL(9,4)  NULL,
    grace_days                  INT           NOT NULL DEFAULT 0,
    overdue_after_days          INT           NOT NULL DEFAULT 1,
    npa_after_days              INT           NOT NULL DEFAULT 90,
    backdate_limit_days         INT           NOT NULL DEFAULT 0,
    max_active_loans_per_person INT           NOT NULL DEFAULT 1,
    skip_sundays                TINYINT(1)    NOT NULL DEFAULT 0,
    skip_holidays               TINYINT(1)    NOT NULL DEFAULT 0,
    allow_rate_override         TINYINT(1)    NOT NULL DEFAULT 1,
    effective_from              DATE          NOT NULL,
    is_default                  TINYINT(1)    NOT NULL DEFAULT 0,
    default_marker              VARCHAR(30)   GENERATED ALWAYS AS (IF(is_default = 1, loan_type, NULL)) STORED,
    active                      TINYINT(1)    NOT NULL DEFAULT 1,
    version                     BIGINT        NOT NULL DEFAULT 0,
    created_at DATETIME(3) NOT NULL, created_by BIGINT NOT NULL, updated_at DATETIME(3) NULL, updated_by BIGINT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_loan_product_code (code),
    UNIQUE KEY uk_loan_product_one_default (default_marker),          -- NULLs repeat: one default per loan type
    KEY ix_loan_product_type_active (loan_type, active),
    CONSTRAINT ck_loan_product_amounts CHECK (min_amount > 0 AND max_amount >= min_amount),
    CONSTRAINT ck_loan_product_rate CHECK (interest_rate > 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE sn_core.loan_product_range (
    id             BIGINT        NOT NULL AUTO_INCREMENT,
    product_id     BIGINT        NOT NULL,
    min_amount     DECIMAL(15,2) NOT NULL,
    max_amount     DECIMAL(15,2) NOT NULL,
    tenures_months VARCHAR(100)  NOT NULL,                              -- ascending comma list, e.g. 12,15,18
    sort_order     INT           NOT NULL,
    created_at DATETIME(3) NOT NULL, created_by BIGINT NOT NULL, updated_at DATETIME(3) NULL, updated_by BIGINT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_product_range_min (product_id, min_amount),
    CONSTRAINT fk_product_range_product FOREIGN KEY (product_id) REFERENCES sn_core.loan_product (id),
    CONSTRAINT ck_product_range_amounts CHECK (max_amount >= min_amount)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE sn_core.penalty_rule (
    id                 BIGINT        NOT NULL AUTO_INCREMENT,
    product_id         BIGINT        NOT NULL,
    rule_type          VARCHAR(30)   NOT NULL,                          -- MONTHLY_FLAT, PER_MISSED_INSTALMENT, PER_DAY_SLAB, NONE
    amount             DECIMAL(15,2) NOT NULL DEFAULT 0,                -- MONTHLY_FLAT / PER_MISSED_INSTALMENT
    grace_days         INT           NOT NULL DEFAULT 0,
    cap_amount         DECIMAL(15,2) NULL,
    cap_percent_of_emi DECIMAL(9,4)  NULL,
    stop_at_end_date   TINYINT(1)    NOT NULL DEFAULT 0,
    created_at DATETIME(3) NOT NULL, created_by BIGINT NOT NULL, updated_at DATETIME(3) NULL, updated_by BIGINT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_penalty_rule_product (product_id),
    CONSTRAINT fk_penalty_rule_product FOREIGN KEY (product_id) REFERENCES sn_core.loan_product (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE sn_core.penalty_slab (
    id              BIGINT        NOT NULL AUTO_INCREMENT,
    penalty_rule_id BIGINT        NOT NULL,
    from_day        INT           NOT NULL,
    to_day          INT           NULL,                                 -- NULL = open-ended (last slab only)
    amount_per_day  DECIMAL(15,2) NULL,
    flat_amount     DECIMAL(15,2) NULL,
    created_at DATETIME(3) NOT NULL, created_by BIGINT NOT NULL, updated_at DATETIME(3) NULL, updated_by BIGINT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_penalty_slab_from (penalty_rule_id, from_day),
    CONSTRAINT fk_penalty_slab_rule FOREIGN KEY (penalty_rule_id) REFERENCES sn_core.penalty_rule (id),
    CONSTRAINT ck_penalty_slab_one_amount CHECK ((amount_per_day IS NULL) <> (flat_amount IS NULL))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE sn_core.product_document (
    id            BIGINT      NOT NULL AUTO_INCREMENT,
    product_id    BIGINT      NOT NULL,
    stage_code    VARCHAR(30) NOT NULL,                                 -- sn_core.stage.code of the product's loan type
    document_type VARCHAR(40) NOT NULL,                                 -- lookup_value.code of type FILE_TYPE
    applies_to    VARCHAR(30) NOT NULL,                                 -- APPLICANT, GUARANTOR, NOMINEE, SHOP
    mandatory     TINYINT(1)  NOT NULL DEFAULT 1,
    created_at DATETIME(3) NOT NULL, created_by BIGINT NOT NULL, updated_at DATETIME(3) NULL, updated_by BIGINT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_product_document (product_id, stage_code, document_type, applies_to),
    CONSTRAINT fk_product_document_product FOREIGN KEY (product_id) REFERENCES sn_core.loan_product (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE sn_core.app_setting (
    id            BIGINT       NOT NULL AUTO_INCREMENT,
    setting_key   VARCHAR(80)  NOT NULL,
    setting_value VARCHAR(500) NULL,
    value_type    VARCHAR(30)  NOT NULL,                                -- INT, DECIMAL, TEXT, BOOL, DATE
    nullable      TINYINT(1)   NOT NULL DEFAULT 0,
    description   VARCHAR(300) NOT NULL,
    version       BIGINT       NOT NULL DEFAULT 0,
    created_at DATETIME(3) NOT NULL, created_by BIGINT NOT NULL, updated_at DATETIME(3) NULL, updated_by BIGINT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_app_setting_key (setting_key)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE sn_core.holiday (
    id           BIGINT       NOT NULL AUTO_INCREMENT,
    holiday_date DATE         NOT NULL,
    name         VARCHAR(100) NOT NULL,
    state_id     BIGINT       NULL,                                     -- NULL = all states
    state_key    BIGINT       GENERATED ALWAYS AS (IFNULL(state_id, 0)) STORED,
    created_at DATETIME(3) NOT NULL, created_by BIGINT NOT NULL, updated_at DATETIME(3) NULL, updated_by BIGINT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_holiday_date_state (holiday_date, state_key),         -- a NULL state would not be unique otherwise
    KEY ix_holiday_state (state_id),
    CONSTRAINT fk_holiday_state FOREIGN KEY (state_id) REFERENCES sn_core.state (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE sn_core.financial_year (
    id             BIGINT     NOT NULL AUTO_INCREMENT,
    code           CHAR(5)    NOT NULL,                                 -- 26-27
    start_date     DATE       NOT NULL,
    end_date       DATE       NOT NULL,
    current_year   TINYINT(1) NOT NULL DEFAULT 0,
    current_marker TINYINT(1) GENERATED ALWAYS AS (IF(current_year = 1, 1, NULL)) STORED,
    created_at DATETIME(3) NOT NULL, created_by BIGINT NOT NULL, updated_at DATETIME(3) NULL, updated_by BIGINT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_financial_year_code (code),
    UNIQUE KEY uk_financial_year_start (start_date),
    UNIQUE KEY uk_financial_year_current (current_marker),
    CONSTRAINT ck_financial_year_dates CHECK (end_date > start_date)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE sn_core.lookup_type (
    id       BIGINT      NOT NULL AUTO_INCREMENT,
    code     VARCHAR(40) NOT NULL,
    name     VARCHAR(80) NOT NULL,
    editable TINYINT(1)  NOT NULL DEFAULT 1,                            -- 0: values fixed by a Java enum
    created_at DATETIME(3) NOT NULL, created_by BIGINT NOT NULL, updated_at DATETIME(3) NULL, updated_by BIGINT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_lookup_type_code (code)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE sn_core.lookup_value (
    id             BIGINT       NOT NULL AUTO_INCREMENT,
    lookup_type_id BIGINT       NOT NULL,
    code           VARCHAR(40)  NOT NULL,
    label          VARCHAR(120) NOT NULL,                               -- English; other languages via i18n key lookup.<TYPE>.<CODE>
    sort_order     INT          NOT NULL DEFAULT 0,
    active         TINYINT(1)   NOT NULL DEFAULT 1,
    version        BIGINT       NOT NULL DEFAULT 0,
    created_at DATETIME(3) NOT NULL, created_by BIGINT NOT NULL, updated_at DATETIME(3) NULL, updated_by BIGINT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_lookup_value (lookup_type_id, code),
    CONSTRAINT fk_lookup_value_type FOREIGN KEY (lookup_type_id) REFERENCES sn_core.lookup_type (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- ------------------------------------------------------------------ seeds
SET @now = CURRENT_TIMESTAMP(3);

INSERT INTO sn_core.loan_product (loan_type, code, name, interest_rate, rate_basis, interest_method,
    allowed_frequencies, min_amount, max_amount, processing_fee_percent, fee_gst_percent, grace_days,
    overdue_after_days, npa_after_days, backdate_limit_days, max_active_loans_per_person, skip_sundays,
    skip_holidays, allow_rate_override, effective_from, is_default, created_at, created_by) VALUES
 ('BUSINESS', 'BL-STD', 'Business loan (standard)', 1.5000, 'MONTHLY', 'FLAT', 'DAILY',
   1.00, 300000.00, 5.0000, NULL, 0, 1, 90, 0, 1, 0, 0, 1, '2026-04-01', 1, @now, 1),
 ('GROUP',    'GL-STD', 'Group loan (standard)',    1.5000, 'MONTHLY', 'FLAT', 'DAILY,WEEKLY,MONTHLY',
   1.00, 300000.00, 3.0000, NULL, 0, 1, 90, 0, 1, 0, 0, 1, '2026-04-01', 1, @now, 1);

INSERT INTO sn_core.loan_product_range (product_id, min_amount, max_amount, tenures_months, sort_order, created_at, created_by)
SELECT p.id, r.min_amount, r.max_amount, r.tenures, r.sort_order, @now, 1
FROM sn_core.loan_product p
JOIN (SELECT           1.00 AS min_amount, 100000.00 AS max_amount, '12' AS tenures, 1 AS sort_order
      UNION ALL SELECT 100001.00, 150000.00, '12,15', 2
      UNION ALL SELECT 150001.00, 200000.00, '12,15,18', 3
      UNION ALL SELECT 200001.00, 250000.00, '12,15,18,21', 4
      UNION ALL SELECT 250001.00, 300000.00, '12,15,18,21,24', 5) r
WHERE p.code IN ('BL-STD', 'GL-STD');

INSERT INTO sn_core.penalty_rule (product_id, rule_type, amount, grace_days, stop_at_end_date, created_at, created_by)
SELECT id, 'MONTHLY_FLAT', 500.00, 0, 0, @now, 1 FROM sn_core.loan_product WHERE code = 'BL-STD';
INSERT INTO sn_core.penalty_rule (product_id, rule_type, amount, grace_days, stop_at_end_date, created_at, created_by)
SELECT id, 'PER_DAY_SLAB', 0.00, 0, 0, @now, 1 FROM sn_core.loan_product WHERE code = 'GL-STD';
INSERT INTO sn_core.penalty_slab (penalty_rule_id, from_day, to_day, amount_per_day, flat_amount, created_at, created_by)
SELECT r.id, s.from_day, s.to_day, s.per_day, s.flat, @now, 1
FROM sn_core.penalty_rule r
JOIN sn_core.loan_product p ON p.id = r.product_id AND p.code = 'GL-STD'
JOIN (SELECT 1 AS from_day, 7 AS to_day, 5.00 AS per_day, NULL AS flat
      UNION ALL SELECT 8, 30, 10.00, NULL
      UNION ALL SELECT 31, NULL, NULL, 300.00) s;

INSERT INTO sn_core.lookup_type (code, name, editable, created_at, created_by) VALUES
 ('BUSINESS_TYPE',      'Business type',      1, @now, 1),
 ('ADDRESS_PROOF_TYPE', 'Address proof type', 1, @now, 1),
 ('RELATION',           'Relation',           1, @now, 1),
 ('OCCUPATION',         'Occupation',         1, @now, 1),
 ('PAYMENT_MODE',       'Payment mode',       0, @now, 1),
 ('FILE_TYPE',          'Document type',      0, @now, 1);

INSERT INTO sn_core.lookup_value (lookup_type_id, code, label, sort_order, created_at, created_by)
SELECT t.id, v.code, v.label, v.sort_order, @now, 1
FROM sn_core.lookup_type t JOIN (
          SELECT 'BUSINESS_TYPE' AS type_code, 'RETAIL' AS code, 'Retail' AS label, 1 AS sort_order
UNION ALL SELECT 'BUSINESS_TYPE', 'WHOLESALE', 'Wholesale', 2
UNION ALL SELECT 'BUSINESS_TYPE', 'MANUFACTURING', 'Manufacturing', 3
UNION ALL SELECT 'BUSINESS_TYPE', 'SERVICE', 'Service', 4
UNION ALL SELECT 'BUSINESS_TYPE', 'STREET_VENDOR', 'Street Vendor', 5
UNION ALL SELECT 'BUSINESS_TYPE', 'HOME_BUSINESS', 'Home Business', 6
UNION ALL SELECT 'ADDRESS_PROOF_TYPE', 'GST', 'GST Certificate', 1
UNION ALL SELECT 'ADDRESS_PROOF_TYPE', 'ELECTRICITY', 'Electricity Bill', 2
UNION ALL SELECT 'ADDRESS_PROOF_TYPE', 'RENT', 'Rent Agreement', 3
UNION ALL SELECT 'RELATION', 'FATHER', 'Father', 1
UNION ALL SELECT 'RELATION', 'MOTHER', 'Mother', 2
UNION ALL SELECT 'RELATION', 'BROTHER', 'Brother', 3
UNION ALL SELECT 'RELATION', 'SISTER', 'Sister', 4
UNION ALL SELECT 'RELATION', 'SPOUSE', 'Spouse', 5
UNION ALL SELECT 'RELATION', 'FRIEND', 'Friend', 6
UNION ALL SELECT 'RELATION', 'OTHER', 'Other', 7
UNION ALL SELECT 'PAYMENT_MODE', 'CASH', 'Cash', 1
UNION ALL SELECT 'PAYMENT_MODE', 'UPI', 'UPI', 2
UNION ALL SELECT 'PAYMENT_MODE', 'BANK_TRANSFER', 'Bank transfer', 3
UNION ALL SELECT 'PAYMENT_MODE', 'CHEQUE', 'Cheque', 4
UNION ALL SELECT 'FILE_TYPE', 'PHOTO', 'Photo', 1
UNION ALL SELECT 'FILE_TYPE', 'AADHAAR', 'Aadhaar', 2
UNION ALL SELECT 'FILE_TYPE', 'PAN', 'PAN', 3
UNION ALL SELECT 'FILE_TYPE', 'ADDRESS_PROOF', 'Address proof', 4
UNION ALL SELECT 'FILE_TYPE', 'SIGNATURE', 'Signature', 5
UNION ALL SELECT 'FILE_TYPE', 'BANK_STATEMENT', 'Bank statement (6 months)', 6
UNION ALL SELECT 'FILE_TYPE', 'CHEQUE', 'Signed cheque', 7
UNION ALL SELECT 'FILE_TYPE', 'SHOP_FRONT', 'Shop front photo', 8
UNION ALL SELECT 'FILE_TYPE', 'SHOP_INSIDE', 'Shop inside photo', 9
UNION ALL SELECT 'FILE_TYPE', 'OTHER', 'Other', 10
) v ON v.type_code = t.code;
-- OCCUPATION is created empty: legacy has no list (Open question 4).

INSERT INTO sn_core.product_document (product_id, stage_code, document_type, applies_to, mandatory, created_at, created_by)
SELECT p.id, d.stage_code, d.doc, d.applies_to, 1, @now, 1
FROM sn_core.loan_product p JOIN (
          SELECT 'BL-STD' AS code, 'APPLY' AS stage_code, 'PHOTO' AS doc, 'APPLICANT' AS applies_to
UNION ALL SELECT 'BL-STD', 'APPLY', 'AADHAAR', 'APPLICANT'
UNION ALL SELECT 'BL-STD', 'APPLY', 'PAN', 'APPLICANT'
UNION ALL SELECT 'BL-STD', 'APPLY', 'ADDRESS_PROOF', 'APPLICANT'
UNION ALL SELECT 'BL-STD', 'APPLY', 'BANK_STATEMENT', 'APPLICANT'
UNION ALL SELECT 'BL-STD', 'APPLY', 'CHEQUE', 'APPLICANT'
UNION ALL SELECT 'BL-STD', 'APPLY', 'AADHAAR', 'GUARANTOR'
UNION ALL SELECT 'BL-STD', 'SHOP_VERIFICATION', 'SHOP_FRONT', 'SHOP'
UNION ALL SELECT 'GL-STD', 'APPLY', 'AADHAAR', 'APPLICANT'
UNION ALL SELECT 'GL-STD', 'APPLY', 'AADHAAR', 'NOMINEE'
) d ON d.code = p.code;

INSERT INTO sn_core.financial_year (code, start_date, end_date, current_year, created_at, created_by) VALUES
 ('25-26', '2025-04-01', '2026-03-31', 0, @now, 1),
 ('26-27', '2026-04-01', '2027-03-31', 1, @now, 1);

INSERT INTO sn_core.app_setting (setting_key, setting_value, value_type, nullable, description, created_at, created_by) VALUES
 ('cash.limit_per_agent', '0.00', 'DECIMAL', 0, 'Cash an agent may hold before handover; 0 = no limit (D-11)', @now, 1),
 ('golive.business_date', NULL,   'DATE',    1, 'Business go-live date (legacy loan_settings.go_live_date)', @now, 1),
 ('golive.group_date',    NULL,   'DATE',    1, 'Group go-live date (legacy Agent Efficiency go-live date)', @now, 1);

INSERT INTO sn_core.permission (code, kind, parent_id, label, loan_type, sort_order, scope_applies, created_at, created_by) VALUES
 ('settings.view',          'SCREEN', NULL, 'Loan Settings: view',                          'BOTH', 900, 0, @now, 1),
 ('settings.product.edit',  'API',    NULL, 'Loan Settings: add and edit products',         'BOTH', 901, 0, @now, 1),
 ('settings.app.edit',      'API',    NULL, 'Loan Settings: edit global settings',          'BOTH', 902, 0, @now, 1),
 ('settings.calendar.edit', 'API',    NULL, 'Loan Settings: holidays and financial years',  'BOTH', 903, 0, @now, 1),
 ('settings.lookup.edit',   'API',    NULL, 'Loan Settings: edit lists',                    'BOTH', 904, 0, @now, 1),
 ('settings.history.view',  'API',    NULL, 'Loan Settings: change history',                'BOTH', 905, 0, @now, 1),
 ('product.read',           'API',    NULL, 'Read offered products (application forms)',    'BOTH', 906, 0, @now, 1),
 ('lookup.read',            'API',    NULL, 'Read lists (all forms)',                       'BOTH', 907, 0, @now, 1);
UPDATE sn_core.permission c
JOIN (SELECT id FROM sn_core.permission WHERE code = 'settings.view') p
   SET c.parent_id = p.id
 WHERE c.code LIKE 'settings.%' AND c.code <> 'settings.view';

INSERT INTO sn_core.role_permission (role_id, permission_id, scope, created_at, created_by)
SELECT r.id, p.id, 'ALL', @now, 1
  FROM sn_core.roles r JOIN sn_core.permission p
 WHERE r.code = 'ADMIN'
   AND p.code IN ('settings.view', 'settings.product.edit', 'settings.app.edit', 'settings.calendar.edit',
                  'settings.lookup.edit', 'settings.history.view', 'product.read', 'lookup.read')
   AND NOT EXISTS (SELECT 1 FROM sn_core.role_permission x WHERE x.role_id = r.id AND x.permission_id = p.id);
```

**Action seeds:** the 8 rows above go into `sn_core.permission` (T-07's catalogue table; Assumption 3), mirrored by
`SettingsPermissions` (`@PermissionDef`, T-03 catalogue rule). Because T-03 merged first, V5 also grants all 8 to
T-03's `ADMIN` role with scope `ALL` (`INSERT INTO sn_core.role_permission … SELECT … WHERE NOT EXISTS`, header
note 3). Other roles get `product.read` / `lookup.read` through T-24 (Open question 1).

**Data from legacy** (input for T-45 migration tooling; nothing is run here):

| Legacy table.column | New table.column | Reconciliation check |
|---|---|---|
| `loan_settings` (`loan_type='business'`): rate, basis, `max_loan_amount`, `processing_fee_percent`, `grace_days` | `loan_product` BL-STD: `interest_rate`, `rate_basis`, `max_amount`, `processing_fee_percent`, `grace_days` and `penalty_rule.grace_days` | values equal |
| `loan_settings.penalty_amount` (business) | `penalty_rule.amount` (BL-STD) | equal |
| `loan_settings` (`loan_type='group'`) | `loan_product` GL-STD | values equal |
| `loan_amount_range` + `loan_amount_range_tenure` by `loan_type` | `loan_product_range` (tenures joined ascending) | count per type; tenure set per range |
| `loan_settings.go_live_date` | `app_setting` `golive.business_date` / `golive.group_date` | equal |
| `loan_settings_history` | not copied row by row; one `audit_log` SETTING row "legacy settings imported" holding the legacy JSON | 1 row |
| group `settings` (`groupCount`) | not carried (Assumption 8) | — |

The seed carries the **legacy seed values**; T-45 overwrites them with the production values at cut-over.

## 6. Domain / DTOs

Packages `com.shreenidhi.microfin.core.products` (products) and `core.settings` (app settings, calendar, lists).
Entities extend `AuditedEntity`, `@Table(catalog = "sn_core", name = …)` (T-07 Assumption 2). Money is `BigDecimal`.

| Class | Package | New/Changed | Fields |
|---|---|---|---|
| `LoanProduct` | `core.products.domain` | New | per columns; `allowedFrequencies` `Set<RepaymentFrequency>` via `FrequencySetConverter`; `@Version version`; `@OneToMany(cascade ALL, orphanRemoval) ranges, documents`; `@OneToOne(cascade ALL) penaltyRule`; `defaultMarker` `insertable=false, updatable=false` |
| `LoanProductRange` | `core.products.domain` | New | `minAmount`, `maxAmount`; `tenures` `List<Integer>` via `IntListConverter`; `sortOrder` |
| `PenaltyRule`, `PenaltySlab` | `core.products.domain` | New | per columns; `PenaltyRuleType` enum in `core.products.api` (header note 4) |
| `ProductDocument` | `core.products.domain` | New | per columns; `DocumentAppliesTo` enum in `core.products.api` (header note 4) |
| `LoanProductRepository` | `core.products.domain` | New | `findByLoanTypeOrderByName`, `findByIdAndLoanType`, `@Lock(PESSIMISTIC_WRITE) findDefaultForUpdate(loanType)`, `findOffered(loanType, today)` |
| `ProductRequest` (record) | `core.products.api` | New | `code, name, description, interestRate, rateBasis, allowedFrequencies, minAmount, maxAmount, processingFeePercent, feeGstPercent, graceDays, overdueAfterDays, npaAfterDays, backdateLimitDays, maxActiveLoansPerPerson, skipSundays, skipHolidays, allowRateOverride, effectiveFrom, isDefault, active, version, penalty: PenaltyRuleDto, ranges: List<RangeDto> (nullable on PUT), documents: List<DocumentDto> (nullable on PUT)`; Bean Validation for single-field limits |
| `RangeDto`, `PenaltyRuleDto`, `SlabDto`, `DocumentDto` | `core.products.api` | New | mirror the tables |
| `ProductResponse` | `core.products.api` | New | all fields + `id, loanType, updatedAt, updatedByName` |
| `OfferedProduct` | `core.products.api` | New | `id, code, name, interestRate, rateBasis, allowedFrequencies, minAmount, maxAmount, processingFeePercent, feeGstPercent, allowRateOverride, isDefault, ranges` |
| `ProductValidator` | `core.products` | New | rules 4–12 in one place; throws `RuleViolationException(code, detail)` with `errors[]` per field/row |
| `ProductService` | `core.products` | New | list, get, create, update, replaceRanges, replaceDocuments (section 8) |
| `ProductCatalog` (interface) + `ProductCatalogImpl` | `core.products` | New | read-only API for other modules: `ProductTerms termsOf(Long productId)`; `List<Integer> tenuresFor(Long productId, BigDecimal amount)`; `PenaltyRuleView penaltyRuleOf(Long productId)`; `List<DocumentRequirement> documentsFor(Long productId, String stageCode)` |
| `ProductController`, `OfferedProductController` | `core.products.api` | New | section 7 |
| `AppSetting`, `ValueType` | `core.settings.domain` | New | per columns, `@Version` |
| `AppSettings` (interface) + impl | `core.settings` | New | `long getLong(key)`, `BigDecimal getDecimal(key)`, `Optional<LocalDate> getDate(key)`, `String getText(key)`, `boolean getBool(key)`; `AppSettingDto update(key, value, version)` |
| `Holiday`, `FinancialYear`, `LookupType`, `LookupValue` | `core.settings.domain` | New | per columns |
| `CalendarService` | `core.settings` | New | holidays list/add/remove; `boolean isHoliday(LocalDate, Long stateId)`; financial years list/add/setCurrent |
| `LookupService` | `core.settings` | New | `values(typeCode, includeInactive)`, `add`, `update`; `boolean exists(typeCode, code)` (for T-33/T-34 validation) |
| `SettingsHistoryService` | `core.settings` | New | pages `audit_log` where `action = SETTING` and `table_name` is one of this ticket's tables |
| `SettingsController`, `LookupController` | `core.settings.api` | New | section 7 |
| `HolidayDto`, `FinancialYearDto`, `AppSettingDto`, `LookupTypeDto`, `LookupValueDto`, `SettingsHistoryEntry` | `core.settings.api` | New | as section 7 |

`ledger`, `business` and `group` use `core.products.ProductCatalog`, `AppSettings`, `CalendarService` and
`LookupService` only, never the entities. ArchUnit rule added: classes in `..core.products.domain..` and
`..core.settings.domain..` are accessed only from `..core.products..` / `..core.settings..`.

## 7. Endpoints

Workspace loan type = `CurrentUser.loanType()`. Errors use the T-00 problem format. A product of the other loan
type is `404`.

| Method | Path | Action (`hasAuthority`) | Request | Response | Errors |
|---|---|---|---|---|---|
| GET | `/api/settings/products` | `settings.view` | `?includeInactive=true` | `ProductResponse[]` | |
| GET | `/api/settings/products/{id}` | `settings.view` | | `ProductResponse` | 404 |
| POST | `/api/settings/products` | `settings.product.edit` | `ProductRequest` (ranges and penalty required) | 201 `ProductResponse` | 400, 409 code taken, 422 rule code |
| PUT | `/api/settings/products/{id}` | `settings.product.edit` | `ProductRequest` (`ranges` / `documents` null = unchanged) | `ProductResponse` | 400, 404, 409 version / `DEFAULT_PRODUCT`, 422 |
| PUT | `/api/settings/products/{id}/ranges` | `settings.product.edit` | `{version, ranges: RangeDto[]}` | `ProductResponse` | 404, 409, 422 |
| PUT | `/api/settings/products/{id}/documents` | `settings.product.edit` | `{version, documents: DocumentDto[]}` | `ProductResponse` | 404, 409, 422 |
| GET | `/api/products` | `product.read` | | `OfferedProduct[]` (offered today, default first) | |
| GET | `/api/settings/app` | `settings.view` | | `AppSettingDto[]` `{key, value, valueType, nullable, description, version}` | |
| PUT | `/api/settings/app/{key}` | `settings.app.edit` | `{value, version}` | `AppSettingDto` | 404 key, 409, 422 `INVALID_VALUE` |
| GET | `/api/settings/holidays` | `settings.view` | `?year=2026` | `HolidayDto[]` | |
| POST | `/api/settings/holidays` | `settings.calendar.edit` | `{date, name, stateId?}` | 201 `HolidayDto` | 409 duplicate, 404 state |
| DELETE | `/api/settings/holidays/{id}` | `settings.calendar.edit` | | 204 | 404, 422 `HOLIDAY_IN_PAST` |
| GET | `/api/settings/financial-years` | `settings.view` | | `FinancialYearDto[]` | |
| POST | `/api/settings/financial-years` | `settings.calendar.edit` | `{code, startDate, endDate}` | 201 `FinancialYearDto` | 409, 422 `FY_DATES` |
| PUT | `/api/settings/financial-years/{id}/current` | `settings.calendar.edit` | | `FinancialYearDto` | 404 |
| GET | `/api/lookups/{typeCode}` | `lookup.read` | `?includeInactive=false` | `LookupValueDto[]` | 404 type |
| GET | `/api/settings/lookups` | `settings.view` | | `LookupTypeDto[]` with values | |
| POST | `/api/settings/lookups/{typeCode}/values` | `settings.lookup.edit` | `{code, label, sortOrder}` | 201 `LookupValueDto` | 404, 409, 422 `LOOKUP_NOT_EDITABLE` |
| PUT | `/api/settings/lookups/{typeCode}/values/{id}` | `settings.lookup.edit` | `{label, sortOrder, active, version}` | `LookupValueDto` | 404, 409, 422 `LOOKUP_NOT_EDITABLE` (deactivate on a fixed type) |
| GET | `/api/settings/history` | `settings.history.view` | `?table=&rowId=&page=0&size=20` | page of `{at, userName, table, rowId, before, after}` | |

Acting user comes from the security context, never from the payload. No endpoint takes a `loanType` parameter.

## 8. Service logic

**`ProductService.create(req)`** — `@Transactional`:
1. `loanType = currentUser.loanType()`; `ProductValidator.validate(loanType, req, req.ranges())` (rules 4–12;
   document stage codes checked against the `stage` rows of `loanType`, document types with
   `LookupService.exists("FILE_TYPE", code)`).
2. If `req.isDefault`: `findDefaultForUpdate(loanType)` (`SELECT … FOR UPDATE`), set it `is_default = 0`, flush,
   then save the new one with `is_default = 1` (the unique `default_marker` is the backstop). A new default must
   be active with `effective_from ≤ today`.
3. Save product, ranges (`sort_order` 1..n), penalty rule + slabs, documents.
4. `auditLog.record(new AuditEvent("sn_core", "loan_product", id, SETTING, null, snapshot(product), null))`.

**`update(id, req)`** — `@Transactional`: load with `findByIdAndLoanType` else 404; `req.version ≠ version` →
`ConflictException`; `req.active = false` on the default → `409 DEFAULT_PRODUCT`; `req.isDefault = false` on the
current default → `422 DEFAULT_REQUIRED` (make another product the default instead); `before = snapshot`; when
`ranges` is null, validate the stored ranges against the new min/max (rule 10), else validate the new set; replace
children by clear + flush + insert (as legacy, because of the unique keys); if `isDefault` turns on, step 2 above;
save; audit with before and after.

**`replaceRanges` / `replaceDocuments`**: same version check, validation, clear + flush + insert, audit.

**`ProductCatalog.tenuresFor(productId, amount)`**: amount with paise → `RuleViolationException("WHOLE_RUPEES")`;
returns the tenures of the range with `min ≤ amount ≤ max`, else `RuleViolationException("AMOUNT_OUT_OF_RANGE")`.

**`AppSettings.update(key, value, version)`**: key not seeded → 404; parse by `value_type` (rule 16) else
`422 INVALID_VALUE`; version check; save; audit. Reads go to the database each time (no long-lived cache, so an
edit is visible at once on every app node).

**`CalendarService.addFinancialYear`**: `code == FinancialYears.fyCode(startDate)`, `startDate` is April 1,
`endDate` is March 31 of the next year, else `422 FY_DATES`. `setCurrent(id)`: clear the old current, flush, set
the new one, audit.

**`CalendarService.removeHoliday(id)`**: `holiday_date ≤ today` → `422 HOLIDAY_IN_PAST`; else delete and audit
(`action = SETTING`, after null). This is the only hard delete in the ticket (rule 3).

No stage or loan status values change in this ticket. No money moves; the ledger is not touched.

## 9. Screens

| Item | Detail |
|---|---|
| Screen | `frontend/src/features/core/settings/LoanSettingsPage.tsx` with tabs: **Products** (`ProductsTab.tsx`: name, code, rate, amount band, Default chip, Active chip), **Global** (`AppSettingsTab.tsx`: one row per key, typed input), **Holidays** (`HolidaysTab.tsx`: year picker, add date/name/state, delete for future dates only), **Financial years** (`FinancialYearsTab.tsx`: list, add, make current), **Lists** (`LookupsTab.tsx`: type picker, values table, add/edit; fixed types show a lock and no Add), **History** (`HistoryTab.tsx`, shown only with `settings.history.view`) |
| Product form | `ProductFormDialog.tsx` (one form for add / edit / view). Sections: **Terms** (rate, basis, frequencies, min, max, fee %, GST %), **Days and limits** (grace, overdue, NPA, back-dating, max active loans; skip Sundays / skip holidays switches with the decision-3 hint), **Amount ranges** (rows as legacy, tenure chips with a 1–60 picker, live contiguity check showing the row in error), **Penalty** (rule type; amount, or slab table; cap), **Documents** (stage × document × applies-to rows). Money and rates are typed and sent as strings; shown through the T-00 formatter (₹ Indian grouping). One Save per form |
| Route + required action | `/app/settings/loan` — `settings.view`. Edit buttons behind `<Can action="settings.product.edit">`, `settings.app.edit`, `settings.calendar.edit`, `settings.lookup.edit` |
| Menu entry | `loan-settings` in group "Settings", `requiredAction: 'settings.view'` (registry `app/menu.ts`, T-00) |
| i18n | `src/shared/i18n/en/settings.json`; list labels by key `lookup.<TYPE>.<CODE>` with the server label as fallback |
| Replaces legacy screens | `FE/pages/LoanSettings.jsx`, `FEGL/pages/LoanSettings.jsx` |

## 10. Edge cases

- Two admins edit the same product: the second save has an old `version` → 409; the form reloads and shows a banner.
- Two products made default at the same moment: the row lock serialises them; the unique `default_marker` is the backstop.
- Admin lowers `max_amount` from 3,00,000 to 2,00,000 without new ranges → 422 `RANGES_MISMATCH`; with ranges
  ending at 2,00,000 in the same request → saved in one transaction.
- Range set with a tenure 0 or 61, an empty tenure list, a gap (1–1,00,000 then 1,00,002–…) or an overlap → 422
  with the row number in `errors[]`.
- `PER_DAY_SLAB` with no slabs, two open-ended slabs, a slab with both amounts, a first slab not starting at day 1 → 422.
- `tenuresFor` with ₹1,50,000.50 → 422 `WHOLE_RUPEES`.
- A lookup value used by old records is deactivated: allowed; it leaves the forms but old records still show its
  label (screens read with `includeInactive=true` when rendering a stored code).
- Adding a value to `PAYMENT_MODE` → 422 `LOOKUP_NOT_EDITABLE`.
- Same date added as a holiday for "all states" and for one state: both allowed (different `state_key`); T-09
  treats either as a holiday.
- `cash.limit_per_agent` = `abc` → 422 `INVALID_VALUE`; `golive.business_date` = empty → stored NULL.
- Group workspace admin requests a business product by id → 404.
- Product `code` reused across loan types → 409 (codes are unique overall).

## 11. Tests

**Backend unit**
| ID | Class/method | Given / When / Then |
|---|---|---|
| U1 | `ProductValidatorTest` rate caps | MONTHLY 10.0000 ok, 10.0001 → `RATE_CAP`; ANNUAL 120 ok, 120.01 fails; 0 fails |
| U2 | `ProductValidatorTest` ranges | the legacy seed set is valid; gap, overlap, first ≠ min, last ≠ max, tenure 0 / 61, empty tenures, `max < min` each fail with the row index; duplicate tenures are collapsed and sorted |
| U3 | `ProductValidatorTest` penalty | MONTHLY_FLAT amount −1 fails; slabs 1–7 / 8–30 / 31–open valid; 1–7 / 9–30 (gap) fails; two open-ended fail; both amounts fail; first slab from day 2 fails |
| U4 | `ProductValidatorTest` days, fee, type | grace 29 fails; NPA ≤ overdue fails; fee 0 and 100.01 fail, 100 ok; business with WEEKLY fails; NOMINEE document on business fails; SHOP on group fails |
| U5 | `AppSettingsImplTest` | INT "12" ok, "1.5" fails; BOOL "yes" fails; DATE "" with nullable → null, without nullable fails |
| U6 | `ProductCatalogImplTest.tenuresFor` | 1,00,000 → [12]; 1,00,001 → [12, 15]; 3,00,001 → `AMOUNT_OUT_OF_RANGE`; 500.50 → `WHOLE_RUPEES` |
| U7 | `ArchitectureTest` | `..core.products.domain..` and `..core.settings.domain..` accessed only from their own module; new controllers guarded (existing rule) |

**Backend integration (Testcontainers)**: including a 403 per endpoint for a user without the action
| ID | Call | User/action | Expected |
|---|---|---|---|
| I1 | Flyway V1..V5 on empty MySQL | — | applies; `ddl-auto=validate` passes; 2 products, 10 ranges, 2 penalty rules, 3 slabs, 10 documents, 6 lookup types, 30 values, 2 FYs (26-27 current), 3 settings, 8 permissions with 5 children of `settings.view` granted to `ADMIN` |
| I2 | `GET /api/settings/products` | BUSINESS user, `settings.view` | only BL-STD; rate `1.5000`, max `300000.00`, 5 ranges, penalty MONTHLY_FLAT `500.00` |
| I3 | same | GROUP user | only GL-STD with 3 slabs and frequencies DAILY, WEEKLY, MONTHLY |
| I4 | `POST /api/settings/products` valid "BL-GOLD" | `settings.product.edit`, user 7 | 201; `created_by = 7`; one `audit_log` row, action SETTING, after JSON with ranges |
| I5 | `POST` with `isDefault=true` | same | old default cleared; exactly one default for BUSINESS |
| I6 | `PUT /{BL-STD}` with `active=false` | same | 409 `DEFAULT_PRODUCT` |
| I7 | `PUT /{id}` with a stale version | same | 409 `CONFLICT`; nothing written, no audit row |
| I8 | `PUT /{id}` max 2,00,000 without ranges / with matching ranges | same | 422 `RANGES_MISMATCH` / 200 with 3 ranges |
| I9 | `GET /api/settings/products/{GL-STD id}` | BUSINESS user | 404 |
| I10 | `GET /api/products` | `product.read` | offered products only (future `effective_from` and inactive excluded), default first |
| I11 | `PUT /api/settings/app/cash.limit_per_agent` `{"value":"5000.00"}`; then `PUT /api/settings/app/unknown.key` | `settings.app.edit` | 200 and an audit row; then 404 |
| I12 | holidays: add 2027-01-26 all states; add again → 409; delete a past holiday → 422 | `settings.calendar.edit` (clock fixed 2026-12-04) | as stated |
| I13 | FY add `27-28` 2027-04-01..2028-03-31 ok; `28-29` starting 2028-01-01 → 422 `FY_DATES`; make 27-28 current → 26-27 not current | same | as stated |
| I14 | lists: add BUSINESS_TYPE `TAILOR`; add PAYMENT_MODE `CARD` → 422; deactivate `TAILOR`; `GET /api/lookups/BUSINESS_TYPE` | `settings.lookup.edit` / `lookup.read` | `TAILOR` not in the read list |
| I15 | `GET /api/settings/history?table=loan_product&rowId=…` after I4 | `settings.history.view` | one entry with the user's name |
| I16 | **every endpoint in section 7** | user without its action; then no token; then a user holding every *other* action | 403 `FORBIDDEN`; 401 `UNAUTHENTICATED`; 403 (parameterised over the endpoint table) |
| I17 | `PUT /{id}/ranges` then `PUT /{id}/documents` (real stage + FILE_TYPE rows) | `settings.product.edit` | 200 each, `version` increases each time, a writer with the old version → 409; unknown stage + NOMINEE on business → 400 `INVALID_DOCUMENT` with 2 `errors[]`; 3 audit rows |
| I18 | GROUP: `POST` PER_DAY_SLAB 3 slabs; `PUT` with 2 slabs; `amount = -1`; `active` omitted | same | 3 then 2 `penalty_slab` rows; 400 `INVALID_PENALTY`; 400 |
| I19 | add 2027-08-15, `GET ?year=2027`, `DELETE` it; `GET ?year=1000000000` | `settings.calendar.edit` | 204, row gone, audit row with `after_json` null; 400 `INVALID_YEAR` |

**Playwright (`frontend/e2e/T-32-loan-settings.spec.ts`)**: API mocked with `page.route`, synthetic data only
| ID | User | Steps | Expected |
|---|---|---|---|
| P1 | admin with all `settings.*` | open `/app/settings/loan` | Products tab lists "Business loan (standard)" with the Default chip; rate `1.5 % / month`, max `₹3,00,000` |
| P2 | same | open the product, Amount ranges, change row 2 "from" to 1,00,002 | inline error on row 2 (gap after row 1); Save disabled |
| P3 | same | add a product with valid ranges and MONTHLY_FLAT ₹300, save | `POST` body has amounts as strings, no `loanType`, no user id; dialog closes; list shows the new row |
| P4 | same | edit penalty: PER_DAY_SLAB with 3 slabs, save | `PUT` body carries the slabs as entered |
| P5 | same | Holidays tab: add 26-01-2027 "Republic Day"; mocked 409 on a repeat | row added; second time an error banner from `errors.CONFLICT` |
| P6 | same | Lists tab, PAYMENT_MODE | Add button absent, lock icon shown |
| P7 | user with `settings.view` only | open the page | no Add / Edit buttons; History tab hidden |
| P8 | user without `settings.view` | go to `/app/settings/loan` | redirected to `/unauthorized`; menu has no Loan Settings |
| P9 | admin, phone viewport | open the product form | form full screen, sections stacked, Save visible |
| P10 | admin | edit a product; mocked `PUT` → 409 then `GET` returns the other admin's version | banner shown, Name field shows the server value (stale edit gone); second Save sends the new `version` |

**Manual** (only what can't be automated)
| ID | Steps | Expected |
|---|---|---|
| M1 | Owner compares the seeded BL-STD / GL-STD with the production `loan_settings` values (read-only `db-ro.js`, approved query) | differences listed for T-45 to overwrite at cut-over |

## 12. Rollback

Code: revert the PR. DB (Flyway has no undo; by hand, on a non-production copy only):
```sql
DELETE rp FROM sn_core.role_permission rp JOIN sn_core.permission p ON p.id = rp.permission_id
 WHERE p.code LIKE 'settings.%' OR p.code IN ('product.read', 'lookup.read');
DELETE FROM sn_core.permission WHERE code LIKE 'settings.%' AND code <> 'settings.view';
DELETE FROM sn_core.permission WHERE code IN ('settings.view', 'product.read', 'lookup.read');
DROP TABLE IF EXISTS sn_core.lookup_value, sn_core.lookup_type, sn_core.financial_year, sn_core.holiday,
  sn_core.app_setting, sn_core.product_document, sn_core.penalty_slab, sn_core.penalty_rule,
  sn_core.loan_product_range, sn_core.loan_product;
DELETE FROM sn_core.flyway_schema_history WHERE version = '5';
```
Data impact: none until T-34 / T-41 store `product_id` on applications; after that a rollback needs those
tickets rolled back first. Any `role_permission` rows granting these codes (T-03/T-24) must be deleted first.

## 13. Docs to update (docs-sync)
- [ ] `docs/base/database.md` — products section: `allowed_frequencies`, `penalty_rule.amount`, renamed columns
  (`holiday_date`, `current_year`, `setting_key` / `setting_value`), `version` and generated marker columns
- [ ] `docs/base/api.md` — section 7  - [ ] `docs/base/screens.md` — Loan Settings
- [ ] `docs/architecture.md` (only if structure changed) — none expected  - [ ] `docs/KNOWN_GAPS.md` — none so far
- [ ] `docs/order-of-work.md` — C4 (quote) listed under T-09, not T-32

## 14. Assumptions

1. **T-07 and T-00 were APPROVED but not MERGED when this spec was written** (both merged before the build
   started). V5 follows V1..V4; it needs the `state` and `permission` tables, `stage` seed, `AuditedEntity`,
   `AuditLogService`, `FinancialYears`.
2. **Migration version V5.** Renumbered at build time after `T-03` (`V3`) and `T-47` (`V4`) shipped on `develop`.
3. **Catalogue rows and the ADMIN grant here.** This ticket inserts its own 8 codes so its endpoints can be
   guarded, and grants them to T-03's `ADMIN` role (T-03 merged first). Code style `area.thing.verb` follows
   `database.md` (`collection.record`). Grants to other roles wait for T-24 (Open question 1).
4. **Seed values are the legacy seed values** (V7 / V21), not production values; T-45 copies the real ones.
5. **Group default allows DAILY, WEEKLY, MONTHLY** (legacy enum); FORTNIGHTLY is offered for new group products.
6. **Group default penalty = the legacy hard-coded slab**, although the legacy group settings row says penalty 0:
   the slab is what group code actually charges (untested in legacy). T-10 decides how to apply it.
7. **Document checklist seed** follows open-questions D1 (business: photo, Aadhaar, PAN, address proof, bank
   statement, cheque, guarantor Aadhaar, shop photo; group: member and nominee Aadhaar), on T-07's stage codes
   APPLY and SHOP_VERIFICATION.
8. **Legacy group `groupCount` is not carried**: centre size belongs to the group centre tickets, which add their
   own `app_setting` key.
9. **`effective_from` is an "offered from" date**, not versioned terms: editing a product changes it for new
   applications at once; "new loans only" (P3) holds because loans copy their terms.
10. **The quote (C4) moves to T-09**, which owns the one calculator; T-32 gives T-09 `ProductCatalog`.
11. **`tenures_months` stays a comma list** as in `database.md`, mapped to `List<Integer>` by a converter and
    validated in code; no child table.
12. **Generated columns** (`default_marker`, `state_key`, `current_marker`) enforce "one default", "one current
    year" and "one holiday per date and state" because MySQL 8.4 has no partial unique index.
13. **No readable-number pattern setting yet**: T-07 fixed `<branch>/<FY>/<5 digits>` in code; a pattern key is
    added only when someone needs to change it.

## 15. Open questions

1. **Who gets the settings actions at go-live?** Suggestion: T-03's admin role gets all 8; `product.read` and
   `lookup.read` go to every staff role in T-24's seeds.
2. **Products per branch** (P2): global for release 1 in this spec. Confirm.
3. **Policy or regulatory caps** (P4): this spec keeps the legacy caps in code (10 %/month, 120 %/year, grace 0–28,
   tenure 1–60). Should any be editable?
4. **Occupation list** for group members: legacy has none, so the type is created empty. Provide values, or leave
   to admins?
5. **GST on the processing fee** (P8): `fee_gst_percent` is empty on both defaults (no GST, as legacy). Confirm.
6. **Overdue and NPA days** (N5): seeded 1 and 90 from the suggestion; not yet in `decisions.md`.
