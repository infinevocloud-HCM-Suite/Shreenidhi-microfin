# T-54 — Remaining target tables (schema first)

| Field | Value |
|---|---|
| Status | MERGED |
| Phase | D. Migration and Azure (new, owner 2026-12-23) — `docs/order-of-work.md` |
| Loan type | Both (`sn_core`, `sn_business`, `sn_group`) |
| Branch | `feature/T-54-remaining-target-tables` (from `develop`) |
| PR | #100 (merged 2026-12-23) |
| Depends on | T-07, T-32, T-33, T-47 (MERGED); **T-34 (APPROVED, in build): must be merged before this ticket is built**, its `loan_application`, `guarantor` and `application_file` are referenced here. Decisions 4, 9, A1, I1 (DECIDED) |
| Approved by / date | Owner, 2026-12-23 |

## 1. Requirement

The owner wants the legacy data migration (`T-45`, `T-46`, `T-13`, `T-14`) to be rehearsed against the **real**
target database, not against tables invented for the rehearsal. Today 20 target tables do not exist yet because
their feature tickets are not built, so a full rehearsal is not possible.

This ticket creates **all remaining target tables in one Flyway file**, designed from the legacy code and the
approved specs. After it:

1. The target database has every table of `docs/base/database.md`, in production, empty until used.
2. The migration tickets can copy into the final shapes and be re-run after every later schema change.
3. Feature tickets that own these tables (`T-52`, `T-35`, `T-26`, `T-41`, `T-42`, `T-43`, `T-44`) write code only.
   Their Flyway files hold seeds (permissions, menu rows, settings) and, when a rule needs it, a small `ALTER`.

It also adds the two foreign keys from the existing group `loan_account` to `member` and
`member_loan_application`, so the group schema is complete in this one file (owner 2026-12-23).

No endpoint, screen, entity or business behaviour is added. Used by: the owner's migration session and every
developer who builds one of the tickets above.

**Scope: 20 tables.**

| Schema | Tables | Feature ticket that will use them |
|---|---|---|
| `sn_core` (2) | `report_schedule`, `report_download_log` | T-26 |
| `sn_business` (6) | `document_verification`, `document_check`, `tele_verification` | T-52 (design taken unchanged from its approved spec) |
| | `processing_fee`, `shop_verification`, `disbursement` | T-35 |
| `sn_group` (12) | `member`, `nominee`, `member_file` | T-41 |
| | `centre`, `centre_agent`, `centre_member`, `centre_size_request` | T-42 |
| | `member_loan_application`, `loan_document`, `tele_verification` | T-43 |
| | `processing_fee`, `disbursement` | T-44 |

Out of scope: `loan_application`, `guarantor`, `guarantor_lock`, `application_file` (T-34 creates them in its own
`V23`, already in build); every permission, menu row and setting; all Java entities and services.

## 2. Business rules

These are the rules the **database** enforces. Rules that need code stay with the feature ticket and are listed
in §14.

1. Every table follows the conventions of `docs/base/database.md`: `BIGINT` identity key, the four who-did-it
   columns, money `DECIMAL(15,2)`, rates `DECIMAL(9,4)`, `utf8mb4_0900_ai_ci`, no foreign key across schemas.
2. Every status or enum column has a `CHECK` with its allowed values.
3. A table that receives legacy rows has `migrated_from VARCHAR(50) NULL` with a unique key, so a re-run of the
   migration cannot copy the same legacy row twice.
4. **Business processing fee:** one row per application. `fee_amount`, `gst_amount` ≥ 0. A `PAID` row carries the
   date, mode and amount paid. The row holds the payment itself, because the fee is paid before the loan account
   exists and `loan_charge` / `loan_receipt` need a `loan_id` (`V2__T-07_core_and_ledger_tables.sql:317,358`).
   `charge_id` and `receipt_id` are filled when the fee is posted to the ledger (T-35 decides when).
5. **Shop verification:** insert-only, one row per visit round (`round_no` 1, 2, …), as `document_verification` in
   T-52. A `REJECTED` visit names its cause (`NOT_VERIFIED`, `SHOP_NOT_FOUND`, `BUSINESS_CLOSED`); an `APPROVED`
   visit has none. Remarks are required.
6. **Business disbursement:** one row per application and at most one per loan account. Amount > 0. A collection
   agent is required unless the row is migrated.
7. **Member:** Aadhaar is unique. Aadhaar, phone and date of birth are required unless the row is migrated. A
   status other than `ACTIVE` needs a reason. PAN and phone are not unique (legacy has no such rule for members).
8. **Nominee:** at most one per member (`member_id` unique). The link is one-way: `nominee.member_id`. The legacy
   two-way link is not copied.
9. **Member file:** belongs to the member or to the member's nominee (`applies_to`); a nominee file names the
   nominee. Files are never deleted, only marked removed with a reason.
10. **Centre:** `max_members` ≥ `min_members` ≥ 1; default maximum 10. Meeting day is `MON`…`SUN` or `DAILY`.
11. **Centre agent:** one current agent per centre (a row with no `end_date`); earlier rows are the history.
12. **Centre member:** a member is active in at most one centre at a time (a row with no `left_on`).
13. **Centre size request:** the requested size is larger than the size at the time of the request; one pending
    request per centre; a rejection needs remarks.
14. **Group application:** amount > 0; a member has at most one application that is `IN_PROGRESS` or `APPROVED`.
15. **Group loan document:** one row per application and member file, with its own verification status.
16. **Group tele-verification:** insert-only, one row per call, attempt numbers 1, 2, … per application.
17. **Group processing fee and disbursement:** as business, plus `other_fee_amount` on the fee, without a
    collection agent on the disbursement (the centre's agent collects).
18. **Report schedule:** one schedule per report, loan type and branch (or all branches). `WEEKLY` needs a day of
    the week, `MONTHLY` a day of the month (31 = last day).
19. **Report download log:** insert-only.
20. **Group loan account links (owner 2026-12-23):** every group `loan_account` points at a real `member`
    (`borrower_id`) and a real `member_loan_application` (`application_id`). The business side already has both
    links (`V19`, and `V23` of T-34). The existing ledger tests that create a group loan with made-up ids are
    changed to create a synthetic member and application first (§11).
21. Database rights: `sn_app` gets `SELECT, INSERT` only on the insert-only tables (rules 5, 16, 19 and the three
    T-52 tables) and `SELECT, INSERT, UPDATE, DELETE` on the others, through `AppGrantsFlywayCallback`.

## 3. Legacy behaviour (reference)

Paths are under `src/main/java/sreenidhi/microfinanceSystem/`. `be-gl` rules are **untested in legacy**.

| # | Rule as the legacy app does it | Legacy code (`file:line`) | Kept? |
|---|---|---|---|
| 1 | Business fee = loan amount × percent ÷ 100, HALF_UP to 2 decimals | `be-main/service/impl/ProcessingFeeServiceImpl.java:92-94` | Yes (T-35 computes; columns here) |
| 2 | Fee percent must be > 0 and ≤ 100; a non-default percent needs ADMIN or APPROVAL_MANAGER, and the user is stored | `be-main/service/impl/ProcessingFeeServiceImpl.java:73,126-131` | Yes: `fee_percent`, `fee_percent_overridden_by` |
| 3 | Amount paid is saved as sent, not compared with the fee; many fee rows per application; amount is `double` | `be-main/service/impl/ProcessingFeeServiceImpl.java:140`; `be-main/model/ProcessingFeeRecord.java:24` | No (rule 4) |
| 4 | Shop visit stores three yes/no checks, overall status, remarks; many rows per application | `be-main/model/ShopVerificationRecord.java:35-47` | Yes, as rounds (rule 5) |
| 5 | Shop status values: Verified, Not Verified, Shop Not Found, Business Closed (screen only) | `fe-main/src/pages/ShopVerification.jsx:492-495` | Yes: `result` + `reject_cause` |
| 6 | Shop photos are stored in their own table | `be-main/model/ShopVerificationFile.java:17-42` | No: `application_file` of T-34 (`applies_to = SHOP`) |
| 7 | Disbursement stores amount (`double`), date, method, reference, remarks, collection agent (null on old rows) | `be-main/model/DisbursementRecord.java:28-50` | Yes, as `DECIMAL` |
| 8 | Disbursement does not check the stage, the amount or a second disbursement | `be-main/service/impl/DisbursementServiceImpl.java:65-105` | No (rule 6) |
| 9 | Report schedule: one per loan type and report type; DAILY, WEEKLY (day name), MONTHLY (1–31 or LAST_DAY, capped at month length); recipients as a JSON list | `be-main/serviceimpl/reportScheduler/ReportSchedulerServiceImpl.java:55-77,323-392` | Yes (rule 18) |
| 10 | Report download log: report name, format, filters, row count, user, time | `be-main/model/report/ReportDownloadLog.java`; `be-main` migration `V13__R-02_agent_efficiency.sql:5-14` | Yes |
| 11 | Member Aadhaar must not exist on another member; no phone or PAN duplicate check; members have no status | `be-gl/serviceimpl/groupLoans/MemberServiceImpl.java:78-86,296-309` | Yes; status is new |
| 12 | Member and nominee point at each other (two unique keys); the nominee is optional | `be-gl/model/groupLoans/members/Member.java:60-62`; `Nominee.java:47-49` | No (rule 8) |
| 13 | One file per member and file type, replaced on update | `be-gl/serviceimpl/groupLoans/MemberServiceImpl.java:410-429` | No: old file is marked removed (rule 9) |
| 14 | Centre size defaults to 10 and changes only through an approved size request | `be-gl/serviceimpl/groupLoans/centers/CenterServiceImpl.java:62-63` | Yes |
| 15 | Centre agent is one text field, overwritten; no history | `be-gl/model/groupLoans/centers/Center.java:36-37` | No (rule 11) |
| 16 | A member cannot be active in a second centre (code check only); leaving sets the mapping INACTIVE | `be-gl/serviceimpl/groupLoans/centers/CenterMemberServiceImpl.java:66-81,177-192` | Yes, in the database (rule 12) |
| 17 | Size request: requested > current; only PENDING can be decided; rejection needs a reason; a second pending request is not blocked | `be-gl/serviceimpl/groupLoans/centers/CenterSizeRequestServiceImpl.java:52-56,116-118,147-158` | Yes; one pending per centre is new |
| 18 | A member with a loan in APPLIED or ACTIVE cannot apply again | `be-gl/serviceimpl/groupLoans/MemberLoanServiceImpl.java:102-111` | Yes (rule 14, application part) |
| 19 | Group loan row carries rate, basis (null = old one-time interest), fee percent, other fee, EMI, totals, frequency DAILY / WEEKLY / MONTHLY | `be-gl/model/groupLoans/MemberLoan.java:29-50` | Terms kept; money moves to `loan_account` |
| 20 | One `loan_documents` row per member and nominee file at application, status PENDING / VERIFIED / REJECTED, with the file URL copied | `be-gl/serviceimpl/groupLoans/LoanDocumentServiceImpl.java:62-107,127-136` | Yes, linked to `member_file` (rule 15) |
| 21 | Every tele-verification call adds a row; attempt = count + 1; call status and result are two fields; re-schedule date and reason | `be-gl/serviceimpl/groupLoans/LoanTeleverificationServiceImpl.java:90-106,123-143` | Yes, one result field |
| 22 | Group fee row: percent, amount, amount received, mode, reference, DUE / PAID, paid date, collector; no GST | `be-gl/model/groupLoans/LoanProcessingFee.java:22-34` | Yes |
| 23 | One disbursement per group loan (code check); date is always today | `be-gl/serviceimpl/groupLoans/LoanDisbursementServiceImpl.java:80-82,87-95` | Yes, in the database |

## 4. Differs from legacy

| # | Legacy | New | Why (issue / decision) |
|---|---|---|---|
| 1 | Text ids as links (`member_loan_id`, `center_id`, `member_id`), no foreign keys in group tables | Numeric keys and foreign keys inside each schema | `database.md` conventions; T-14 keeps the legacy id in `migrated_from` |
| 2 | Money as `double` or `decimal(38,2)` | `DECIMAL(15,2)` | `CLAUDE.md` rule 2 |
| 3 | Many fee and disbursement rows per application | One row per application | Double disbursement guard (question F7); T-13 picks the latest legacy row and lists the others |
| 4 | Fee payment and fee record are one row with no status | Status `DUE`, `PAID`, `WAIVED`; link to the ledger rows once posted | `CLAUDE.md` rule 7; `database.md` |
| 5 | Shop photos and disbursement files in their own tables | `application_file` (T-34) | One file table per schema |
| 6 | Member ↔ nominee circular link | `nominee.member_id` only | Simpler restore and copy |
| 7 | Members have no status and no branch | `status` and `branch_id` | Data scope by branch (T-03); blacklist as business customers |
| 8 | Centre agent overwritten | `centre_agent` history | Feature F5 |
| 9 | Centre membership has no dates | `joined_on`, `left_on`, `leave_reason` | History for reports |
| 10 | Two pending size requests possible | One pending request per centre | Same pattern as T-38 |
| 11 | `loan_documents` copies the file URL | Link to `member_file` | Nothing stored twice |
| 12 | Tele-verification: `call_status` + `verification_result` | One `result` (as T-52) | One vocabulary for both loan types |
| 13 | Report run log table (`report_scheduler_log`), daily mail log | Not created | `job_run_log` and `notification_outbox` already cover them |
| 14 | Stage and status as free text on the loan row | `current_stage`, `stage_status`, `status` with `CHECK` | T-47 stage engine |

## 5. Database

| Schema.table | New/Changed | Columns / notes |
|---|---|---|
| `sn_core.report_schedule` | New | report, loan type, branch ∅, recipients, frequency, time, next run |
| `sn_core.report_download_log` | New, insert-only | user, report, format, filters, row count |
| `sn_business.document_verification`, `document_check`, `tele_verification` | New, insert-only | Unchanged from the approved T-52 spec §5 |
| `sn_business.processing_fee` | New | one per application; percent, amounts, payment, ledger links |
| `sn_business.shop_verification` | New, insert-only | one per visit round |
| `sn_business.disbursement` | New | one per application and loan |
| `sn_group.member`, `nominee`, `member_file` | New | |
| `sn_group.centre`, `centre_agent`, `centre_member`, `centre_size_request` | New | |
| `sn_group.member_loan_application`, `loan_document`, `tele_verification` | New | `tele_verification` insert-only |
| `sn_group.processing_fee`, `disbursement` | New | |

> **Flyway version:** `V27`. `develop` is at `V22`; this round reserves T-34 = `V23`, T-21 = `V24`, T-20 = `V25`,
> T-52 = `V26` (seed only after this ticket, see §13). `V27` needs T-34's `V23`. If built in another order, take
> the next free number on `develop` before merge.
>
> _(corrected 2026-12-23: built and merged as `V26`, since T-21 took `V23`, T-34 `V24` and T-20 `V25`; verified in
> `backend/src/main/resources/db/migration/V26__T-54_remaining_target_tables.sql:1-2`. Read `V27` in this spec as `V26`.)_

```sql
-- backend/src/main/resources/db/migration/V26__T-54_remaining_target_tables.sql
-- T-54: the 20 target tables not created by earlier tickets (2 sn_core, 6 sn_business, 12 sn_group).
-- Tables only: no permission, menu or setting rows. Needs V23 (T-34: loan_application, guarantor,
-- application_file). No cross-schema foreign keys (database.md).

-- ===================================================================== sn_core: reports (T-26)
CREATE TABLE sn_core.report_schedule (
    id            BIGINT        NOT NULL AUTO_INCREMENT,
    report_code   VARCHAR(40)   NOT NULL,                     -- report registered in code (T-26)
    loan_type     VARCHAR(30)   NOT NULL,                     -- BUSINESS, GROUP
    branch_id     BIGINT        NULL,                         -- NULL = all branches
    branch_key    BIGINT        GENERATED ALWAYS AS (IFNULL(branch_id, 0)) STORED,
    recipients    VARCHAR(1000) NOT NULL,                     -- comma-separated e-mail addresses
    frequency     VARCHAR(30)   NOT NULL,                     -- DAILY, WEEKLY, MONTHLY
    run_time      TIME          NOT NULL,                     -- IST
    day_of_week   VARCHAR(3)    NULL,                         -- MON..SUN, WEEKLY only
    day_of_month  TINYINT       NULL,                         -- 1..31 (31 = last day), MONTHLY only
    filters_json  JSON          NULL,
    last_run_at   DATETIME(3)   NULL,
    next_run_at   DATETIME(3)   NOT NULL,
    retry_count   INT           NOT NULL DEFAULT 0,
    active        TINYINT(1)    NOT NULL DEFAULT 1,
    version       BIGINT        NOT NULL DEFAULT 0,
    created_at DATETIME(3) NOT NULL, created_by BIGINT NOT NULL, updated_at DATETIME(3) NULL, updated_by BIGINT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_report_schedule (report_code, loan_type, branch_key),
    KEY ix_report_schedule_next (active, next_run_at),
    KEY ix_report_schedule_branch (branch_id),
    CONSTRAINT fk_report_schedule_branch FOREIGN KEY (branch_id) REFERENCES sn_core.branch (id),
    CONSTRAINT ck_report_schedule_loan_type CHECK (loan_type IN ('BUSINESS', 'GROUP')),
    CONSTRAINT ck_report_schedule_frequency CHECK (frequency IN ('DAILY', 'WEEKLY', 'MONTHLY')),
    CONSTRAINT ck_report_schedule_dow CHECK (day_of_week IS NULL
        OR day_of_week IN ('MON', 'TUE', 'WED', 'THU', 'FRI', 'SAT', 'SUN')),
    CONSTRAINT ck_report_schedule_dom CHECK (day_of_month IS NULL OR day_of_month BETWEEN 1 AND 31),
    CONSTRAINT ck_report_schedule_day CHECK ((frequency = 'DAILY')
        OR (frequency = 'WEEKLY' AND day_of_week IS NOT NULL)
        OR (frequency = 'MONTHLY' AND day_of_month IS NOT NULL)),
    CONSTRAINT ck_report_schedule_active CHECK (active IN (0, 1))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE sn_core.report_download_log (
    id           BIGINT      NOT NULL AUTO_INCREMENT,
    user_id      BIGINT      NOT NULL,
    report_code  VARCHAR(40) NOT NULL,
    loan_type    VARCHAR(30) NOT NULL,                        -- BUSINESS, GROUP
    format       VARCHAR(20) NOT NULL,                        -- SCREEN, XLSX, PDF, EMAIL
    filters_json JSON        NULL,
    row_count    INT         NOT NULL DEFAULT 0,
    at           DATETIME(3) NOT NULL,
    created_at DATETIME(3) NOT NULL, created_by BIGINT NOT NULL, updated_at DATETIME(3) NULL, updated_by BIGINT NULL,
    PRIMARY KEY (id),
    KEY ix_report_download_user_at (user_id, at),
    KEY ix_report_download_report_at (report_code, at),
    CONSTRAINT ck_report_download_loan_type CHECK (loan_type IN ('BUSINESS', 'GROUP')),
    CONSTRAINT ck_report_download_format CHECK (format IN ('SCREEN', 'XLSX', 'PDF', 'EMAIL'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- ===================================================================== sn_business: T-52 tables (unchanged design)
CREATE TABLE sn_business.document_verification (
    id             BIGINT       NOT NULL AUTO_INCREMENT,
    application_id BIGINT       NOT NULL,
    round_no       INT          NOT NULL,
    result         VARCHAR(20)  NOT NULL,                         -- APPROVED, CORRECTION, REJECTED
    remarks        VARCHAR(500) NULL,
    verified_by    BIGINT       NOT NULL,
    verified_on    DATE         NOT NULL,
    verified_at    DATETIME(3)  NOT NULL,
    created_at DATETIME(3) NOT NULL, created_by BIGINT NOT NULL, updated_at DATETIME(3) NULL, updated_by BIGINT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_doc_verif_round (application_id, round_no),
    CONSTRAINT fk_doc_verif_app    FOREIGN KEY (application_id) REFERENCES sn_business.loan_application (id),
    CONSTRAINT ck_doc_verif_result CHECK (result IN ('APPROVED', 'CORRECTION', 'REJECTED')),
    CONSTRAINT ck_doc_verif_remark CHECK (result = 'APPROVED' OR remarks IS NOT NULL)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE sn_business.document_check (
    id              BIGINT       NOT NULL AUTO_INCREMENT,
    verification_id BIGINT       NOT NULL,
    file_source     VARCHAR(20)  NOT NULL,                        -- APPLICATION_FILE, CUSTOMER_FILE
    file_id         BIGINT       NOT NULL,                        -- application_file.id or customer_file.id
    result          VARCHAR(20)  NOT NULL,                        -- OK, REJECTED
    remarks         VARCHAR(300) NULL,
    created_at DATETIME(3) NOT NULL, created_by BIGINT NOT NULL, updated_at DATETIME(3) NULL, updated_by BIGINT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_doc_check_file (verification_id, file_source, file_id),
    KEY ix_doc_check_file (file_source, file_id),
    CONSTRAINT fk_doc_check_verif  FOREIGN KEY (verification_id) REFERENCES sn_business.document_verification (id),
    CONSTRAINT ck_doc_check_source CHECK (file_source IN ('APPLICATION_FILE', 'CUSTOMER_FILE')),
    CONSTRAINT ck_doc_check_result CHECK (result IN ('OK', 'REJECTED'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE sn_business.tele_verification (
    id             BIGINT       NOT NULL AUTO_INCREMENT,
    application_id BIGINT       NOT NULL,
    person         VARCHAR(20)  NOT NULL,                         -- APPLICANT, GUARANTOR_1, GUARANTOR_2
    guarantor_id   BIGINT       NULL,
    phone_called   CHAR(10)     NOT NULL,
    attempt_no     INT          NOT NULL,
    subject_key    BIGINT       GENERATED ALWAYS AS (IFNULL(guarantor_id, 0)) STORED,
    call_date      DATE         NOT NULL,
    called_at      DATETIME(3)  NOT NULL,
    called_by      BIGINT       NOT NULL,
    result         VARCHAR(20)  NOT NULL,                         -- VERIFIED, NOT_VERIFIED, UNREACHABLE, REFUSED, CALL_BACK
    next_call_on   DATE         NULL,
    remarks        VARCHAR(500) NULL,
    created_at DATETIME(3) NOT NULL, created_by BIGINT NOT NULL, updated_at DATETIME(3) NULL, updated_by BIGINT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_tele_verif_attempt (application_id, person, subject_key, attempt_no),
    KEY ix_tele_verif_subject_phone (application_id, person, subject_key, phone_called),
    KEY ix_tele_verif_guarantor (guarantor_id),
    CONSTRAINT fk_tele_verif_app       FOREIGN KEY (application_id) REFERENCES sn_business.loan_application (id),
    CONSTRAINT fk_tele_verif_guarantor FOREIGN KEY (guarantor_id)   REFERENCES sn_business.guarantor (id),
    CONSTRAINT ck_tele_verif_person    CHECK (person IN ('APPLICANT', 'GUARANTOR_1', 'GUARANTOR_2')),
    CONSTRAINT ck_tele_verif_guarantor CHECK ((person = 'APPLICANT' AND guarantor_id IS NULL)
                                           OR (person IN ('GUARANTOR_1', 'GUARANTOR_2') AND guarantor_id IS NOT NULL)),
    CONSTRAINT ck_tele_verif_result    CHECK (result IN ('VERIFIED', 'NOT_VERIFIED', 'UNREACHABLE', 'REFUSED', 'CALL_BACK')),
    CONSTRAINT ck_tele_verif_attempt   CHECK (attempt_no >= 1),
    CONSTRAINT ck_tele_verif_next_call CHECK (result NOT IN ('UNREACHABLE', 'CALL_BACK') OR next_call_on IS NOT NULL)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- ===================================================================== sn_business: fee, shop visit, disbursement (T-35)
CREATE TABLE sn_business.processing_fee (
    id                        BIGINT        NOT NULL AUTO_INCREMENT,
    application_id            BIGINT        NOT NULL,
    fee_percent               DECIMAL(9,4)  NOT NULL,
    fee_percent_overridden_by BIGINT        NULL,             -- sn_core.users.id when not the product percent
    fee_amount                DECIMAL(15,2) NOT NULL DEFAULT 0,
    gst_percent               DECIMAL(9,4)  NULL,             -- loan_product.fee_gst_percent at the time
    gst_amount                DECIMAL(15,2) NOT NULL DEFAULT 0,
    status                    VARCHAR(20)   NOT NULL DEFAULT 'DUE',   -- DUE, PAID, WAIVED
    amount_paid               DECIMAL(15,2) NOT NULL DEFAULT 0,
    paid_on                   DATE          NULL,
    payment_mode              VARCHAR(30)   NULL,             -- lookup_value.code of PAYMENT_MODE (no FK)
    payment_reference         VARCHAR(80)   NULL,
    collected_by              BIGINT        NULL,             -- sn_core.users.id
    remarks                   VARCHAR(500)  NULL,
    charge_id                 BIGINT        NULL,             -- set when posted to the ledger
    receipt_id                BIGINT        NULL,
    migrated_from             VARCHAR(50)   NULL,             -- legacy processing_fee_records.id
    version                   BIGINT        NOT NULL DEFAULT 0,
    created_at DATETIME(3) NOT NULL, created_by BIGINT NOT NULL, updated_at DATETIME(3) NULL, updated_by BIGINT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_biz_fee_app (application_id),
    UNIQUE KEY uk_biz_fee_migrated_from (migrated_from),
    KEY ix_biz_fee_status (status, paid_on),
    KEY ix_biz_fee_charge (charge_id),
    KEY ix_biz_fee_receipt (receipt_id),
    CONSTRAINT fk_biz_fee_app     FOREIGN KEY (application_id) REFERENCES sn_business.loan_application (id),
    CONSTRAINT fk_biz_fee_charge  FOREIGN KEY (charge_id)      REFERENCES sn_business.loan_charge (id),
    CONSTRAINT fk_biz_fee_receipt FOREIGN KEY (receipt_id)     REFERENCES sn_business.loan_receipt (id),
    CONSTRAINT ck_biz_fee_status  CHECK (status IN ('DUE', 'PAID', 'WAIVED')),
    CONSTRAINT ck_biz_fee_percent CHECK (fee_percent >= 0 AND fee_percent <= 100),
    CONSTRAINT ck_biz_fee_amounts CHECK (fee_amount >= 0 AND gst_amount >= 0 AND amount_paid >= 0),
    CONSTRAINT ck_biz_fee_paid    CHECK (status <> 'PAID' OR (paid_on IS NOT NULL AND payment_mode IS NOT NULL))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE sn_business.shop_verification (
    id                 BIGINT       NOT NULL AUTO_INCREMENT,
    application_id     BIGINT       NOT NULL,
    round_no           INT          NOT NULL,
    visit_date         DATE         NOT NULL,
    visited_by         BIGINT       NOT NULL,
    visited_at         DATETIME(3)  NOT NULL,
    address_verified   TINYINT(1)   NOT NULL DEFAULT 0,
    activity_verified  TINYINT(1)   NOT NULL DEFAULT 0,
    existence_verified TINYINT(1)   NOT NULL DEFAULT 0,
    result             VARCHAR(20)  NOT NULL,                 -- APPROVED, REJECTED
    reject_cause       VARCHAR(20)  NULL,                     -- NOT_VERIFIED, SHOP_NOT_FOUND, BUSINESS_CLOSED
    remarks            VARCHAR(500) NOT NULL,
    latitude           DECIMAL(9,6) NULL,
    longitude          DECIMAL(9,6) NULL,
    migrated_from      VARCHAR(50)  NULL,                     -- legacy shop_verification_records.id
    created_at DATETIME(3) NOT NULL, created_by BIGINT NOT NULL, updated_at DATETIME(3) NULL, updated_by BIGINT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_biz_shop_verif_round (application_id, round_no),
    UNIQUE KEY uk_biz_shop_verif_migrated_from (migrated_from),
    KEY ix_biz_shop_verif_date (visit_date),
    CONSTRAINT fk_biz_shop_verif_app    FOREIGN KEY (application_id) REFERENCES sn_business.loan_application (id),
    CONSTRAINT ck_biz_shop_verif_result CHECK (result IN ('APPROVED', 'REJECTED')),
    CONSTRAINT ck_biz_shop_verif_cause  CHECK ((result = 'APPROVED' AND reject_cause IS NULL)
        OR (result = 'REJECTED' AND reject_cause IS NOT NULL   -- corrected 2026-12-23: verified in V26:181-183
            AND reject_cause IN ('NOT_VERIFIED', 'SHOP_NOT_FOUND', 'BUSINESS_CLOSED'))),
    CONSTRAINT ck_biz_shop_verif_flags  CHECK (address_verified IN (0, 1) AND activity_verified IN (0, 1)
        AND existence_verified IN (0, 1)),
    CONSTRAINT ck_biz_shop_verif_round  CHECK (round_no >= 1)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE sn_business.disbursement (
    id                       BIGINT        NOT NULL AUTO_INCREMENT,
    application_id           BIGINT        NOT NULL,
    loan_id                  BIGINT        NULL,              -- the loan account this disbursement created
    disbursed_amount         DECIMAL(15,2) NOT NULL,
    disbursed_on             DATE          NOT NULL,
    mode                     VARCHAR(30)   NOT NULL,          -- lookup_value.code of PAYMENT_MODE (no FK)
    reference                VARCHAR(80)   NULL,
    remarks                  VARCHAR(500)  NULL,
    proof_file_id            BIGINT        NULL,              -- application_file.id
    collection_agent_user_id BIGINT        NULL,              -- NULL only on migrated rows
    disbursed_by             BIGINT        NOT NULL,
    migrated_from            VARCHAR(50)   NULL,              -- legacy disbursement_records.id
    version                  BIGINT        NOT NULL DEFAULT 0,
    created_at DATETIME(3) NOT NULL, created_by BIGINT NOT NULL, updated_at DATETIME(3) NULL, updated_by BIGINT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_biz_disb_app (application_id),
    UNIQUE KEY uk_biz_disb_loan (loan_id),
    UNIQUE KEY uk_biz_disb_migrated_from (migrated_from),
    KEY ix_biz_disb_date (disbursed_on),
    KEY ix_biz_disb_agent (collection_agent_user_id),
    KEY ix_biz_disb_proof (proof_file_id),
    CONSTRAINT fk_biz_disb_app    FOREIGN KEY (application_id) REFERENCES sn_business.loan_application (id),
    CONSTRAINT fk_biz_disb_loan   FOREIGN KEY (loan_id)        REFERENCES sn_business.loan_account (id),
    CONSTRAINT fk_biz_disb_proof  FOREIGN KEY (proof_file_id)  REFERENCES sn_business.application_file (id),
    CONSTRAINT ck_biz_disb_amount CHECK (disbursed_amount > 0),
    CONSTRAINT ck_biz_disb_agent  CHECK (migrated_from IS NOT NULL OR collection_agent_user_id IS NOT NULL)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- ===================================================================== sn_group: members (T-41)
CREATE TABLE sn_group.member (
    id                      BIGINT        NOT NULL AUTO_INCREMENT,
    member_number           VARCHAR(30)   NOT NULL,           -- <branch>/<FY>/<seq>, NumberKind.MEMBER
    aadhaar_number          CHAR(12)      NULL,               -- NULL only on migrated rows
    pan_number              CHAR(10)      NULL,
    first_name              VARCHAR(80)   NOT NULL,
    middle_name             VARCHAR(80)   NULL,
    last_name               VARCHAR(80)   NULL,
    father_name             VARCHAR(150)  NULL,
    mother_name             VARCHAR(150)  NULL,
    spouse_name             VARCHAR(150)  NULL,
    date_of_birth           DATE          NULL,               -- NULL only on migrated rows
    gender                  VARCHAR(10)   NULL,               -- MALE, FEMALE, OTHER
    marital_status          VARCHAR(10)   NULL,               -- SINGLE, MARRIED, DIVORCED, WIDOWED
    religion                VARCHAR(40)   NULL,
    category                VARCHAR(40)   NULL,
    sub_caste               VARCHAR(80)   NULL,
    phone                   CHAR(10)      NULL,               -- NULL only on migrated rows
    house_type              VARCHAR(40)   NULL,
    present_address_line1   VARCHAR(250)  NULL,
    present_address_line2   VARCHAR(250)  NULL,
    present_pincode         CHAR(6)       NULL,
    permanent_address_line1 VARCHAR(250)  NULL,
    permanent_address_line2 VARCHAR(250)  NULL,
    permanent_pincode       CHAR(6)       NULL,
    years_at_address        INT           NULL,
    monthly_income          DECIMAL(15,2) NULL,
    occupation              VARCHAR(40)   NULL,               -- lookup_value.code of OCCUPATION (no FK)
    occupation_details      VARCHAR(255)  NULL,
    branch_id               BIGINT        NOT NULL,           -- sn_core.branch (no cross-schema FK)
    status                  VARCHAR(12)   NOT NULL DEFAULT 'ACTIVE',
    status_reason           VARCHAR(200)  NULL,
    status_changed_at       DATETIME(3)   NULL,
    status_changed_by       BIGINT        NULL,
    needs_review            TINYINT(1)    NOT NULL DEFAULT 0, -- migrated rows with missing or invalid identity
    migrated_from           VARCHAR(50)   NULL,               -- legacy members.id
    version                 BIGINT        NOT NULL DEFAULT 0,
    created_at DATETIME(3) NOT NULL, created_by BIGINT NOT NULL, updated_at DATETIME(3) NULL, updated_by BIGINT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_member_number (member_number),
    UNIQUE KEY uk_member_aadhaar (aadhaar_number),
    UNIQUE KEY uk_member_migrated_from (migrated_from),
    KEY ix_member_phone (phone),
    KEY ix_member_pan (pan_number),
    KEY ix_member_branch_status (branch_id, status),
    KEY ix_member_name (first_name, last_name),
    KEY ix_member_created_by (created_by),
    CONSTRAINT ck_member_status         CHECK (status IN ('ACTIVE', 'INACTIVE', 'BLACKLISTED')),
    CONSTRAINT ck_member_gender         CHECK (gender IS NULL OR gender IN ('MALE', 'FEMALE', 'OTHER')),
    CONSTRAINT ck_member_marital_status CHECK (marital_status IS NULL
        OR marital_status IN ('SINGLE', 'MARRIED', 'DIVORCED', 'WIDOWED')),
    CONSTRAINT ck_member_needs_review   CHECK (needs_review IN (0, 1)),
    CONSTRAINT ck_member_income         CHECK (monthly_income IS NULL OR monthly_income >= 0),
    CONSTRAINT ck_member_identity       CHECK (migrated_from IS NOT NULL
        OR (aadhaar_number IS NOT NULL AND phone IS NOT NULL AND date_of_birth IS NOT NULL)),
    CONSTRAINT ck_member_status_reason  CHECK (status = 'ACTIVE' OR status_reason IS NOT NULL)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE sn_group.nominee (
    id                 BIGINT       NOT NULL AUTO_INCREMENT,
    member_id          BIGINT       NOT NULL,
    name               VARCHAR(150) NOT NULL,
    relation           VARCHAR(40)  NOT NULL,                 -- lookup_value.code of RELATION (no FK)
    relation_other     VARCHAR(100) NULL,
    father_name        VARCHAR(150) NULL,
    mother_name        VARCHAR(150) NULL,
    spouse_name        VARCHAR(150) NULL,
    date_of_birth      DATE         NULL,
    gender             VARCHAR(10)  NULL,
    marital_status     VARCHAR(10)  NULL,
    occupation_details VARCHAR(255) NULL,
    phone              CHAR(10)     NULL,
    aadhaar_number     CHAR(12)     NULL,
    pan_number         CHAR(10)     NULL,
    address_line1      VARCHAR(250) NULL,
    address_line2      VARCHAR(250) NULL,
    pincode            CHAR(6)      NULL,
    migrated_from      VARCHAR(50)  NULL,                     -- legacy nominees.id
    version            BIGINT       NOT NULL DEFAULT 0,
    created_at DATETIME(3) NOT NULL, created_by BIGINT NOT NULL, updated_at DATETIME(3) NULL, updated_by BIGINT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_nominee_member (member_id),
    UNIQUE KEY uk_nominee_migrated_from (migrated_from),
    KEY ix_nominee_aadhaar (aadhaar_number),
    CONSTRAINT fk_nominee_member         FOREIGN KEY (member_id) REFERENCES sn_group.member (id),
    CONSTRAINT ck_nominee_gender         CHECK (gender IS NULL OR gender IN ('MALE', 'FEMALE', 'OTHER')),
    CONSTRAINT ck_nominee_marital_status CHECK (marital_status IS NULL
        OR marital_status IN ('SINGLE', 'MARRIED', 'DIVORCED', 'WIDOWED'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE sn_group.member_file (
    id                  BIGINT       NOT NULL AUTO_INCREMENT,
    member_id           BIGINT       NOT NULL,
    nominee_id          BIGINT       NULL,
    applies_to          VARCHAR(20)  NOT NULL,                -- MEMBER, NOMINEE
    file_type           VARCHAR(40)  NOT NULL,                -- lookup_value.code of FILE_TYPE (no FK)
    storage_key         VARCHAR(255) NOT NULL,
    file_name           VARCHAR(255) NOT NULL,
    content_type        VARCHAR(50)  NOT NULL,
    size_bytes          BIGINT       NOT NULL,
    original_size_bytes BIGINT       NOT NULL,
    sha256              CHAR(64)     NOT NULL,
    uploaded_at         DATETIME(3)  NOT NULL,
    active              TINYINT(1)   NOT NULL DEFAULT 1,
    removed_at          DATETIME(3)  NULL,
    removed_by          BIGINT       NULL,
    remove_reason       VARCHAR(200) NULL,
    migrated_from       VARCHAR(50)  NULL,                    -- 'M-' + member_files.id or 'N-' + nominee_files.id (T-29)
    created_at DATETIME(3) NOT NULL, created_by BIGINT NOT NULL, updated_at DATETIME(3) NULL, updated_by BIGINT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_member_file_storage_key (storage_key),
    UNIQUE KEY uk_member_file_migrated_from (migrated_from),
    KEY ix_member_file_member (member_id, active, applies_to, file_type),
    KEY ix_member_file_nominee (nominee_id),
    CONSTRAINT fk_member_file_member  FOREIGN KEY (member_id)  REFERENCES sn_group.member (id),
    CONSTRAINT fk_member_file_nominee FOREIGN KEY (nominee_id) REFERENCES sn_group.nominee (id),
    CONSTRAINT ck_member_file_applies CHECK (applies_to IN ('MEMBER', 'NOMINEE')),
    CONSTRAINT ck_member_file_nominee CHECK ((applies_to = 'MEMBER' AND nominee_id IS NULL)
        OR (applies_to = 'NOMINEE' AND nominee_id IS NOT NULL)),
    CONSTRAINT ck_member_file_active  CHECK (active IN (0, 1)),
    CONSTRAINT ck_member_file_removed CHECK ((active = 1 AND removed_at IS NULL)
        OR (active = 0 AND removed_at IS NOT NULL AND remove_reason IS NOT NULL))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- ===================================================================== sn_group: centres (T-42)
CREATE TABLE sn_group.centre (
    id            BIGINT       NOT NULL AUTO_INCREMENT,
    centre_number VARCHAR(30)  NOT NULL,                      -- <branch>/<FY>/<seq>, NumberKind.CENTRE
    name          VARCHAR(150) NOT NULL,
    branch_id     BIGINT       NOT NULL,                      -- sn_core.branch (no cross-schema FK)
    meeting_day   VARCHAR(5)   NOT NULL,                      -- MON..SUN, DAILY
    meeting_time  TIME         NULL,
    meeting_place VARCHAR(255) NULL,
    max_members   INT          NOT NULL DEFAULT 10,
    min_members   INT          NOT NULL DEFAULT 1,
    status        VARCHAR(12)  NOT NULL DEFAULT 'ACTIVE',     -- ACTIVE, INACTIVE, CLOSED
    migrated_from VARCHAR(50)  NULL,                          -- legacy center.id
    version       BIGINT       NOT NULL DEFAULT 0,
    created_at DATETIME(3) NOT NULL, created_by BIGINT NOT NULL, updated_at DATETIME(3) NULL, updated_by BIGINT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_centre_number (centre_number),
    UNIQUE KEY uk_centre_migrated_from (migrated_from),
    KEY ix_centre_branch_status (branch_id, status),
    KEY ix_centre_name (name),
    CONSTRAINT ck_centre_meeting_day CHECK (meeting_day IN ('MON', 'TUE', 'WED', 'THU', 'FRI', 'SAT', 'SUN', 'DAILY')),
    CONSTRAINT ck_centre_status      CHECK (status IN ('ACTIVE', 'INACTIVE', 'CLOSED')),
    CONSTRAINT ck_centre_size        CHECK (min_members >= 1 AND max_members >= min_members)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE sn_group.centre_agent (
    id             BIGINT       NOT NULL AUTO_INCREMENT,
    centre_id      BIGINT       NOT NULL,
    agent_user_id  BIGINT       NOT NULL,                     -- sn_core.users (no cross-schema FK)
    start_date     DATE         NOT NULL,
    end_date       DATE         NULL,                         -- NULL = current agent
    reason         VARCHAR(200) NULL,
    open_centre_id BIGINT       GENERATED ALWAYS AS (IF(end_date IS NULL, centre_id, NULL)) STORED,
    migrated_from  VARCHAR(50)  NULL,                         -- legacy center.id (one row per centre)
    created_at DATETIME(3) NOT NULL, created_by BIGINT NOT NULL, updated_at DATETIME(3) NULL, updated_by BIGINT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_centre_agent_open (open_centre_id),
    UNIQUE KEY uk_centre_agent_migrated_from (migrated_from),
    KEY ix_centre_agent_centre (centre_id, start_date),
    KEY ix_centre_agent_agent (agent_user_id, start_date, end_date),
    CONSTRAINT fk_centre_agent_centre FOREIGN KEY (centre_id) REFERENCES sn_group.centre (id),
    CONSTRAINT ck_centre_agent_dates  CHECK (end_date IS NULL OR end_date >= start_date)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE sn_group.centre_member (
    id               BIGINT       NOT NULL AUTO_INCREMENT,
    centre_id        BIGINT       NOT NULL,
    member_id        BIGINT       NOT NULL,
    is_leader        TINYINT(1)   NOT NULL DEFAULT 0,
    joined_on        DATE         NOT NULL,
    left_on          DATE         NULL,                       -- NULL = active membership
    leave_reason     VARCHAR(200) NULL,
    active_member_id BIGINT       GENERATED ALWAYS AS (IF(left_on IS NULL, member_id, NULL)) STORED,
    migrated_from    VARCHAR(50)  NULL,                       -- legacy center_member_mapping.id
    version          BIGINT       NOT NULL DEFAULT 0,
    created_at DATETIME(3) NOT NULL, created_by BIGINT NOT NULL, updated_at DATETIME(3) NULL, updated_by BIGINT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_centre_member_active (active_member_id),
    UNIQUE KEY uk_centre_member_migrated_from (migrated_from),
    KEY ix_centre_member_centre (centre_id, left_on),
    KEY ix_centre_member_member (member_id),
    CONSTRAINT fk_centre_member_centre FOREIGN KEY (centre_id) REFERENCES sn_group.centre (id),
    CONSTRAINT fk_centre_member_member FOREIGN KEY (member_id) REFERENCES sn_group.member (id),
    CONSTRAINT ck_centre_member_leader CHECK (is_leader IN (0, 1)),
    CONSTRAINT ck_centre_member_dates  CHECK (left_on IS NULL OR left_on >= joined_on)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE sn_group.centre_size_request (
    id                BIGINT        NOT NULL AUTO_INCREMENT,
    centre_id         BIGINT        NOT NULL,
    current_size      INT           NOT NULL,                 -- centre.max_members when requested
    requested_size    INT           NOT NULL,
    reason            VARCHAR(2000) NULL,
    status            VARCHAR(12)   NOT NULL DEFAULT 'PENDING',   -- PENDING, APPROVED, REJECTED
    requested_by      BIGINT        NOT NULL,
    requested_at      DATETIME(3)   NOT NULL,
    decided_by        BIGINT        NULL,
    decided_at        DATETIME(3)   NULL,
    decision_remarks  VARCHAR(500)  NULL,
    pending_centre_id BIGINT        GENERATED ALWAYS AS (IF(status = 'PENDING', centre_id, NULL)) STORED,
    migrated_from     VARCHAR(50)   NULL,                     -- legacy center_size_request.id
    version           BIGINT        NOT NULL DEFAULT 0,
    created_at DATETIME(3) NOT NULL, created_by BIGINT NOT NULL, updated_at DATETIME(3) NULL, updated_by BIGINT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_centre_size_req_pending (pending_centre_id),
    UNIQUE KEY uk_centre_size_req_migrated_from (migrated_from),
    KEY ix_centre_size_req_centre (centre_id),
    KEY ix_centre_size_req_status (status, requested_at),
    CONSTRAINT fk_centre_size_req_centre  FOREIGN KEY (centre_id) REFERENCES sn_group.centre (id),
    CONSTRAINT ck_centre_size_req_status  CHECK (status IN ('PENDING', 'APPROVED', 'REJECTED')),
    CONSTRAINT ck_centre_size_req_size    CHECK (requested_size > current_size),
    CONSTRAINT ck_centre_size_req_decided CHECK ((status = 'PENDING' AND decided_at IS NULL)
        OR (status <> 'PENDING' AND decided_at IS NOT NULL AND decided_by IS NOT NULL)),
    CONSTRAINT ck_centre_size_req_reject  CHECK (status <> 'REJECTED' OR decision_remarks IS NOT NULL)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- ===================================================================== sn_group: application pipeline (T-43, T-44)
CREATE TABLE sn_group.member_loan_application (
    id                    BIGINT        NOT NULL AUTO_INCREMENT,
    application_number    VARCHAR(30)   NOT NULL,
    member_id             BIGINT        NOT NULL,
    centre_id             BIGINT        NOT NULL,
    branch_id             BIGINT        NOT NULL,             -- sn_core.branch (no cross-schema FK)
    product_id            BIGINT        NOT NULL,             -- sn_core.loan_product (no cross-schema FK)
    requested_amount      DECIMAL(15,2) NOT NULL,
    sanctioned_amount     DECIMAL(15,2) NULL,
    interest_rate         DECIMAL(9,4)  NOT NULL,
    rate_basis            VARCHAR(30)   NOT NULL,             -- MONTHLY, ANNUAL
    interest_method       VARCHAR(30)   NOT NULL DEFAULT 'FLAT',
    repayment_frequency   VARCHAR(30)   NOT NULL,             -- DAILY, WEEKLY, FORTNIGHTLY, MONTHLY
    rate_overridden_by    BIGINT        NULL,
    tenure_months         INT           NOT NULL,
    loan_purpose          VARCHAR(200)  NULL,
    current_stage         VARCHAR(30)   NULL,                 -- written only by the stage engine (T-47)
    stage_status          VARCHAR(20)   NOT NULL DEFAULT 'PENDING',
    status                VARCHAR(20)   NOT NULL DEFAULT 'IN_PROGRESS',
    rejection_reason      VARCHAR(500)  NULL,
    applied_on            DATE          NOT NULL,
    migrated_from         VARCHAR(50)   NULL,                 -- legacy member_loans.id
    in_progress_member_id BIGINT        GENERATED ALWAYS AS (
        CASE WHEN status IN ('IN_PROGRESS', 'APPROVED') THEN member_id ELSE NULL END
    ) STORED,
    version               BIGINT        NOT NULL DEFAULT 0,
    created_at DATETIME(3) NOT NULL, created_by BIGINT NOT NULL, updated_at DATETIME(3) NULL, updated_by BIGINT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_grp_app_number (application_number),
    UNIQUE KEY uk_grp_app_migrated_from (migrated_from),
    UNIQUE KEY uk_grp_app_in_progress_member (in_progress_member_id),
    KEY ix_grp_app_member (member_id),
    KEY ix_grp_app_centre (centre_id),
    KEY ix_grp_app_branch_stage (branch_id, current_stage, status),
    KEY ix_grp_app_status (status),
    KEY ix_grp_app_created_by (created_by),
    CONSTRAINT fk_grp_app_member     FOREIGN KEY (member_id) REFERENCES sn_group.member (id),
    CONSTRAINT fk_grp_app_centre     FOREIGN KEY (centre_id) REFERENCES sn_group.centre (id),
    CONSTRAINT ck_grp_app_rate_basis CHECK (rate_basis IN ('MONTHLY', 'ANNUAL')),
    CONSTRAINT ck_grp_app_method     CHECK (interest_method IN ('FLAT')),
    CONSTRAINT ck_grp_app_frequency  CHECK (repayment_frequency IN ('DAILY', 'WEEKLY', 'FORTNIGHTLY', 'MONTHLY')),
    CONSTRAINT ck_grp_app_stage_stat CHECK (stage_status IN ('PENDING', 'SENT_BACK', 'DONE', 'FAILED')),
    CONSTRAINT ck_grp_app_status     CHECK (status IN ('IN_PROGRESS', 'APPROVED', 'REJECTED', 'DISBURSED')),
    CONSTRAINT ck_grp_app_amounts    CHECK (requested_amount > 0 AND (sanctioned_amount IS NULL OR sanctioned_amount > 0)),
    CONSTRAINT ck_grp_app_tenure     CHECK (tenure_months >= 1)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE sn_group.loan_document (
    id                  BIGINT       NOT NULL AUTO_INCREMENT,
    application_id      BIGINT       NOT NULL,
    member_file_id      BIGINT       NOT NULL,
    verification_status VARCHAR(20)  NOT NULL DEFAULT 'PENDING',  -- PENDING, OK, REJECTED
    verified_by         BIGINT       NULL,
    verified_at         DATETIME(3)  NULL,
    remarks             VARCHAR(300) NULL,
    migrated_from       VARCHAR(50)  NULL,                    -- legacy loan_documents.id
    version             BIGINT       NOT NULL DEFAULT 0,
    created_at DATETIME(3) NOT NULL, created_by BIGINT NOT NULL, updated_at DATETIME(3) NULL, updated_by BIGINT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_loan_document_file (application_id, member_file_id),
    UNIQUE KEY uk_loan_document_migrated_from (migrated_from),
    KEY ix_loan_document_file (member_file_id),
    KEY ix_loan_document_status (application_id, verification_status),
    CONSTRAINT fk_loan_document_app      FOREIGN KEY (application_id) REFERENCES sn_group.member_loan_application (id),
    CONSTRAINT fk_loan_document_file     FOREIGN KEY (member_file_id) REFERENCES sn_group.member_file (id),
    CONSTRAINT ck_loan_document_status   CHECK (verification_status IN ('PENDING', 'OK', 'REJECTED')),
    CONSTRAINT ck_loan_document_verified CHECK (verification_status = 'PENDING'
        OR (verified_by IS NOT NULL AND verified_at IS NOT NULL)),
    CONSTRAINT ck_loan_document_remark   CHECK (verification_status <> 'REJECTED' OR remarks IS NOT NULL)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE sn_group.tele_verification (
    id             BIGINT       NOT NULL AUTO_INCREMENT,
    application_id BIGINT       NOT NULL,
    person         VARCHAR(20)  NOT NULL DEFAULT 'MEMBER',    -- MEMBER
    phone_called   CHAR(10)     NULL,                         -- NULL only on migrated rows
    attempt_no     INT          NOT NULL,
    call_date      DATE         NOT NULL,
    called_at      DATETIME(3)  NOT NULL,
    called_by      BIGINT       NOT NULL,
    result         VARCHAR(20)  NOT NULL,                     -- VERIFIED, NOT_VERIFIED, UNREACHABLE, REFUSED, CALL_BACK
    next_call_on   DATE         NULL,
    remarks        VARCHAR(500) NULL,
    migrated_from  VARCHAR(50)  NULL,                         -- legacy loan_televerification.id
    created_at DATETIME(3) NOT NULL, created_by BIGINT NOT NULL, updated_at DATETIME(3) NULL, updated_by BIGINT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_grp_tele_attempt (application_id, person, attempt_no),
    UNIQUE KEY uk_grp_tele_migrated_from (migrated_from),
    CONSTRAINT fk_grp_tele_app     FOREIGN KEY (application_id) REFERENCES sn_group.member_loan_application (id),
    CONSTRAINT ck_grp_tele_person  CHECK (person IN ('MEMBER')),
    CONSTRAINT ck_grp_tele_result  CHECK (result IN ('VERIFIED', 'NOT_VERIFIED', 'UNREACHABLE', 'REFUSED', 'CALL_BACK')),
    CONSTRAINT ck_grp_tele_attempt CHECK (attempt_no >= 1),
    CONSTRAINT ck_grp_tele_phone   CHECK (migrated_from IS NOT NULL OR phone_called IS NOT NULL),
    CONSTRAINT ck_grp_tele_next    CHECK (migrated_from IS NOT NULL
        OR result NOT IN ('UNREACHABLE', 'CALL_BACK') OR next_call_on IS NOT NULL)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE sn_group.processing_fee (
    id                        BIGINT        NOT NULL AUTO_INCREMENT,
    application_id            BIGINT        NOT NULL,
    fee_percent               DECIMAL(9,4)  NOT NULL,
    fee_percent_overridden_by BIGINT        NULL,
    fee_amount                DECIMAL(15,2) NOT NULL DEFAULT 0,
    gst_percent               DECIMAL(9,4)  NULL,
    gst_amount                DECIMAL(15,2) NOT NULL DEFAULT 0,
    other_fee_amount          DECIMAL(15,2) NOT NULL DEFAULT 0,
    status                    VARCHAR(20)   NOT NULL DEFAULT 'DUE',   -- DUE, PAID, WAIVED
    amount_paid               DECIMAL(15,2) NOT NULL DEFAULT 0,
    paid_on                   DATE          NULL,
    payment_mode              VARCHAR(30)   NULL,
    payment_reference         VARCHAR(80)   NULL,
    collected_by              BIGINT        NULL,
    remarks                   VARCHAR(500)  NULL,
    charge_id                 BIGINT        NULL,
    receipt_id                BIGINT        NULL,
    migrated_from             VARCHAR(50)   NULL,             -- legacy loan_processing_fee.id
    version                   BIGINT        NOT NULL DEFAULT 0,
    created_at DATETIME(3) NOT NULL, created_by BIGINT NOT NULL, updated_at DATETIME(3) NULL, updated_by BIGINT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_grp_fee_app (application_id),
    UNIQUE KEY uk_grp_fee_migrated_from (migrated_from),
    KEY ix_grp_fee_status (status, paid_on),
    KEY ix_grp_fee_charge (charge_id),
    KEY ix_grp_fee_receipt (receipt_id),
    CONSTRAINT fk_grp_fee_app     FOREIGN KEY (application_id) REFERENCES sn_group.member_loan_application (id),
    CONSTRAINT fk_grp_fee_charge  FOREIGN KEY (charge_id)      REFERENCES sn_group.loan_charge (id),
    CONSTRAINT fk_grp_fee_receipt FOREIGN KEY (receipt_id)     REFERENCES sn_group.loan_receipt (id),
    CONSTRAINT ck_grp_fee_status  CHECK (status IN ('DUE', 'PAID', 'WAIVED')),
    CONSTRAINT ck_grp_fee_percent CHECK (fee_percent >= 0 AND fee_percent <= 100),
    CONSTRAINT ck_grp_fee_amounts CHECK (fee_amount >= 0 AND gst_amount >= 0 AND other_fee_amount >= 0
        AND amount_paid >= 0),
    CONSTRAINT ck_grp_fee_paid    CHECK (status <> 'PAID' OR (paid_on IS NOT NULL
        AND (migrated_from IS NOT NULL OR payment_mode IS NOT NULL)))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE sn_group.disbursement (
    id               BIGINT        NOT NULL AUTO_INCREMENT,
    application_id   BIGINT        NOT NULL,
    loan_id          BIGINT        NULL,
    disbursed_amount DECIMAL(15,2) NOT NULL,
    disbursed_on     DATE          NOT NULL,
    mode             VARCHAR(30)   NOT NULL,                  -- lookup_value.code of PAYMENT_MODE (no FK)
    reference        VARCHAR(80)   NULL,
    remarks          VARCHAR(500)  NULL,
    disbursed_by     BIGINT        NOT NULL,
    migrated_from    VARCHAR(50)   NULL,                      -- legacy loan_disbursement.id
    version          BIGINT        NOT NULL DEFAULT 0,
    created_at DATETIME(3) NOT NULL, created_by BIGINT NOT NULL, updated_at DATETIME(3) NULL, updated_by BIGINT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_grp_disb_app (application_id),
    UNIQUE KEY uk_grp_disb_loan (loan_id),
    UNIQUE KEY uk_grp_disb_migrated_from (migrated_from),
    KEY ix_grp_disb_date (disbursed_on),
    CONSTRAINT fk_grp_disb_app    FOREIGN KEY (application_id) REFERENCES sn_group.member_loan_application (id),
    CONSTRAINT fk_grp_disb_loan   FOREIGN KEY (loan_id)        REFERENCES sn_group.loan_account (id),
    CONSTRAINT ck_grp_disb_amount CHECK (disbursed_amount > 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- ===================================================================== sn_business: application_file, third category
-- Disbursement proof files (owner 2026-12-23, question 5). T-34 allows GUARANTOR and SHOP only.
ALTER TABLE sn_business.application_file
    DROP CHECK ck_app_file_applies,
    DROP CHECK ck_app_file_guarantor;
ALTER TABLE sn_business.application_file
    ADD CONSTRAINT ck_app_file_applies   CHECK (applies_to IN ('GUARANTOR', 'SHOP', 'DISBURSEMENT')),
    ADD CONSTRAINT ck_app_file_guarantor CHECK ((applies_to = 'GUARANTOR' AND guarantor_id IS NOT NULL)
                                             OR (applies_to IN ('SHOP', 'DISBURSEMENT') AND guarantor_id IS NULL));

-- ===================================================================== sn_group: loan_account -> member, application
-- The two links V2 left open (V2__T-07_core_and_ledger_tables.sql:424-430). Same step as V19 (customer) and
-- V23 (loan_application) did for sn_business.loan_account.
ALTER TABLE sn_group.loan_account
    ADD CONSTRAINT fk_loan_account_borrower    FOREIGN KEY (borrower_id)    REFERENCES sn_group.member (id),
    ADD CONSTRAINT fk_loan_account_application FOREIGN KEY (application_id) REFERENCES sn_group.member_loan_application (id);
```

Action seeds: **none.** No permission, role grant, menu row or setting is added by this ticket.

Not in this file, on purpose:

- `pipeline.tele_max_attempts` setting: stays in T-52's own Flyway file.
- `FILE_TYPE` lookup values for disbursement proof files: a seed, stays with T-35.
- `ONE_TIME_LEGACY` interest method for old group loans: decided in T-14 (question 4).

### Data from legacy (for T-13, T-14, T-29)

| Legacy table (`sn_legacy`) | New table | Mapping notes | Check |
|---|---|---|---|
| `processing_fee_records` | `sn_business.processing_fee` | Latest row per application; `amount_paid` from `double` to `DECIMAL` HALF_UP; `fee_percent` null on old rows → product percent; `payment_method` text → `PAYMENT_MODE` code (`Online Payment` → `UPI`); status `PAID` | Row count per application; sum of `amount_paid`; extra legacy rows listed in `migration_diff` |
| `shop_verification_records` | `sn_business.shop_verification` | One round per legacy row, ordered by `timestamp`; `Verified` → `APPROVED`, others → `REJECTED` + cause; null agent → system user; remarks cut to 500 and flagged | Count per application |
| `disbursement_records` | `sn_business.disbursement` | Latest row per application; amount to `DECIMAL`; `collection_agent_user_id` through the user id map, null allowed | Sum of `disbursed_amount` = sum of new `loan_account.principal` |
| `televerification_records` | `sn_business.tele_verification` | As the approved T-52 spec | As T-52 |
| `report_scheduler_config` | `sn_core.report_schedule` | Not copied by default: only one report type is implemented in legacy; the admin re-creates schedules (T-26 decides) | — |
| `report_download_log` | — | Not copied (history of the old app) | — |
| `members` | `sn_group.member` | `branch_id` from the member's active centre; invalid Aadhaar / phone → `NULL` + `needs_review = 1`; free-text gender and marital status mapped or `NULL` | Count; Aadhaar duplicates listed |
| `nominees` | `sn_group.nominee` | Three name parts joined into `name`; free-text relation → `RELATION` code or `OTHER` + `relation_other` | Count = members with a nominee |
| `member_files`, `nominee_files` | `sn_group.member_file` | T-29 (file copy); `MEMBER_PHOTO` → (`MEMBER`, `PHOTO`), `NOMINEE_AADHAR` → (`NOMINEE`, `AADHAAR`), … | Count per member |
| `center` | `sn_group.centre`, `centre_agent` | `collection_day` text → `MON`…`DAILY`; `collection_time` text → `TIME` or `NULL`; `center_size` → `max_members`; lower-case status upper-cased; `agent_id` → one open `centre_agent` row from the centre's creation date | Count; centres without an agent listed |
| `center_member_mapping` | `sn_group.centre_member` | `ACTIVE` → open row; `INACTIVE` → `left_on` = `updated_at` date; `joined_on` = `updated_at` date or the centre's creation date | A member active in two centres is listed, not copied |
| `center_size_request` | `sn_group.centre_size_request` | `requested_value` text → INT; non-numeric rows listed; a second pending request per centre listed | Count |
| `member_loans` | `sn_group.member_loan_application` (+ `loan_account` in T-14) | Stage text → stage code; `APPLIED` → `IN_PROGRESS`, `REJECTED` → `REJECTED`, others → `DISBURSED`; `interest_basis` null (old one-time interest) is decided in T-14 (question 4) | Count by status |
| `loan_documents` | `sn_group.loan_document` | Matched to the member's file by person and type; `VERIFIED` → `OK` | Count per application |
| `loan_televerification` | `sn_group.tele_verification` | `SUCCESS`+`VERIFIED` → `VERIFIED`; `SUCCESS`+`REJECTED` → `REFUSED`; `NO_RESPONSE` → `UNREACHABLE`; `FAILED` → `NOT_VERIFIED` | Count per application |
| `loan_processing_fee`, `member_loans.miscellenous_fee` | `sn_group.processing_fee` | Latest row per loan; `miscellenous_fee` → `other_fee_amount` | Sum of amounts received |
| `loan_disbursement` | `sn_group.disbursement` | One per loan | Sum = sum of new group `loan_account.principal` |

## 6. Domain / DTOs

N/A — no entity, repository or DTO. Entities are added by the feature ticket that first uses each table
(`ddl-auto` stays `validate`; a table without an entity is allowed).

| Class | Package | New/Changed | Fields |
|---|---|---|---|
| `AppGrantsFlywayCallback` | `common.persistence` | Changed | `MUTABLE_TABLES`: `sn_core` + `report_schedule`; `sn_business` + `processing_fee`, `disbursement`; `sn_group` + `member`, `nominee`, `member_file`, `centre`, `centre_agent`, `centre_member`, `centre_size_request`, `member_loan_application`, `loan_document`, `processing_fee`, `disbursement`. `IMMUTABLE_TABLES`: `sn_core` + `report_download_log`; `sn_business` + `document_verification`, `document_check`, `tele_verification`, `shop_verification`; `sn_group` + `tele_verification` |

| `TestGroupApplications` | `group.applications` (under `backend/src/test`) | New, test only | `insertMember(jdbc, branchId)` and `insert(jdbc, memberId, branchId, productId)`: insert one synthetic `sn_group.member` / `member_loan_application` row by JDBC and return its id. Same pattern as T-34's `TestBusinessApplications`. Made-up names and numbers only |

## 7. Endpoints

N/A — no endpoint is added, so no action code.

## 8. Service logic

N/A — no service. The only runtime effect is that `AppGrantsFlywayCallback` grants `sn_app` its rights on the 20
new tables after the migration (it fails the start-up when a table is in neither list).

## 9. Screens

N/A — no screen, no menu entry, no Playwright test.

## 10. Edge cases

- **T-34 not merged:** `V27` fails on the missing `loan_application`. Build only after T-34 is on `develop`.
- **T-52 built before this ticket:** not allowed; T-52's spec is changed (§13) to depend on T-54.
- **Same table name in both loan schemas** (`tele_verification`, `processing_fee`, `disbursement`) with different
  columns: the schema parity test must compare only the shared money tables (test I4).
- **Production has no rows in these tables** at merge time, so the file only creates empty tables; a failed run
  leaves nothing to repair except dropping what was created (§12).
- **A database that already has group loan rows** with made-up `borrower_id` / `application_id` (a developer's
  local Docker volume): the `ALTER` fails. Production and CI have no group loan rows. Locally, recreate the
  database volume before starting the branch.
- **Copy order for T-14:** members, then group applications, then loan accounts; a loan account cannot be
  inserted before its member and application.
- **Later change of a table:** by a new Flyway file in the feature ticket, never by editing `V27` once it is on
  `develop` (`CLAUDE.md` rule 6).

## 11. Tests

**Backend unit**: none (no logic).

**Backend integration (Testcontainers)** — `RemainingTargetTablesSchemaIntegrationTest` and changes to
`CoreAndLedgerSchemaIntegrationTest`

| ID | Call | User/action | Expected |
|---|---|---|---|
| I1 | Flyway migrate on an empty database | `sn_migrate` | `V27` applied; table counts `sn_core` 34, `sn_business` 24, `sn_group` 23 (with T-34's four tables) |
| I2 | Read `information_schema` for the 20 tables | `sn_migrate` | Each has the four who-did-it columns, collation `utf8mb4_0900_ai_ci`, no `FLOAT` / `DOUBLE` column, every money column `DECIMAL(15,2)` |
| I3 | Read foreign keys of the 20 tables | `sn_migrate` | None crosses a schema |
| I4 | Column parity of `sn_business` and `sn_group` | `sn_migrate` | Compared for an explicit list of the shared money tables only; still equal |
| I5 | Grants | `sn_app` | `UPDATE` and `DELETE` refused on the six insert-only tables; allowed on the other fourteen |
| I6 | Second business `processing_fee` / `disbursement` for one application | `sn_migrate` | Duplicate-key error |
| I7 | `processing_fee` with `status = 'PAID'` and no `paid_on` | `sn_migrate` | Check violation |
| I8 | `shop_verification` `REJECTED` without a cause; `APPROVED` with a cause | `sn_migrate` | Check violation (both) |
| I9 | Two `member` rows with one Aadhaar; a non-migrated member without phone | `sn_migrate` | Duplicate-key error; check violation |
| I10 | Second `nominee` for one member | `sn_migrate` | Duplicate-key error |
| I11 | Member active in two centres; then `left_on` set on the first and a new row added | `sn_migrate` | Duplicate-key error; then success |
| I12 | Two open `centre_agent` rows for one centre | `sn_migrate` | Duplicate-key error |
| I13 | Two pending size requests for one centre; `requested_size` ≤ `current_size`; `REJECTED` without remarks | `sn_migrate` | Duplicate-key error; check violation; check violation |
| I14 | Second `IN_PROGRESS` group application for one member; a new one after the first is `REJECTED` | `sn_migrate` | Duplicate-key error; then success |
| I15 | `report_schedule` `WEEKLY` without a day; duplicate (report, loan type, all branches) | `sn_migrate` | Check violation; duplicate-key error |
| I16 | Same `migrated_from` twice in each table that has it | `sn_migrate` | Duplicate-key error |
| I17 | Application start-up with Hibernate `validate` | `sn_app` | Context starts (tables without entities are accepted) |

| I18 | Group `loan_account` with a `borrower_id` or `application_id` that does not exist | `sn_migrate` | Foreign-key violation (both) |
| I20 | `application_file` with `applies_to = 'DISBURSEMENT'` without a guarantor; the same with a guarantor; an unknown `applies_to` | `sn_migrate` | Success; check violation; check violation |
| I19 | The existing ledger suites, after their set-up uses `TestGroupApplications` | `sn_app` | All pass unchanged in what they assert |

Existing tests changed (set-up only, no assertion changes): every test that creates a group loan account now
creates the member and the application first through `TestGroupApplications` and uses the returned ids:
`CoreAndLedgerSchemaIntegrationTest`, `LedgerRepositoriesTest`, `ForeclosureIntegrationTest`,
`CashHandoverIntegrationTest`, `TrialBalanceIntegrationTest`, `PenaltyJobIntegrationTest`,
`ReceiptControllerIntegrationTest`, `ReversalControllerIntegrationTest`, `ScheduleServiceWriteIntegrationTest`,
`LoanStatusJobIntegrationTest`. The builder greps `backend/src/test` for `GroupLoanAccount` and
`sn_group.loan_account` to confirm the list. T-34 made the same change for business loans.

No 403 test: there is no endpoint.

**Playwright**: none (no screen).

**Manual**

| ID | Steps | Expected |
|---|---|---|
| M1 | Local Docker: empty database, start the backend on the branch | Flyway reaches `V27`; the app starts |
| M2 | Run the migration rehearsal (`/migrate --mode full`) from the T-45 branch after its `V23` file is removed | Business steps copy into the real tables; differences are listed, none caused by a missing table |

## 12. Rollback

Code: revert the PR. DB (Flyway has no undo), run as `sn_migrate` in this order, then delete the `V27` row from
`sn_core.flyway_schema_history`:

```sql
ALTER TABLE sn_group.loan_account DROP FOREIGN KEY fk_loan_account_borrower,
                                  DROP FOREIGN KEY fk_loan_account_application;
DROP TABLE sn_group.disbursement, sn_group.processing_fee, sn_group.tele_verification, sn_group.loan_document,
           sn_group.member_loan_application, sn_group.centre_size_request, sn_group.centre_member,
           sn_group.centre_agent, sn_group.centre, sn_group.member_file, sn_group.nominee, sn_group.member;
DROP TABLE sn_business.disbursement, sn_business.shop_verification, sn_business.processing_fee,
           sn_business.tele_verification, sn_business.document_check, sn_business.document_verification;
DROP TABLE sn_core.report_download_log, sn_core.report_schedule;
```

Data impact: none while the tables are empty. Once a feature ticket or a migration run has written rows, rollback
means losing them; take a backup first.

## 13. Docs to update (docs-sync)

- [ ] `docs/base/database.md`: the 20 tables with their final columns; the business / group pipeline rows; table count
- [ ] `docs/base/api.md`: no change  - [ ] `docs/base/screens.md`: no change
- [ ] `docs/architecture.md`: one line in the migration section (schema first, owner 2026-12-23)
- [ ] `docs/order-of-work.md`: add T-54 to phase D, before T-13
- [ ] `docs/KNOWN_GAPS.md`: tables without entities until their feature ticket is built

Changed with this draft (so no ticket creates a table twice):

- `docs/features/T-52-document-tele-verification/spec.md`: its three tables are created by T-54; its Flyway file
  keeps only the `pipeline.tele_max_attempts` setting; it depends on T-54.
- `docs/tracker.md`: T-54 row; notes on T-35, T-26, T-41, T-42, T-43, T-44, T-14, T-13, T-46, T-45 that the tables
  exist from T-54 and their Flyway files hold only seeds and small `ALTER`s.

## 14. Assumptions

1. The owner's decision of 2026-12-23 ("design the full remaining target DB", business and group) allows this spec
   to be drafted against T-34 while T-34 is approved but not merged, as was done for earlier specs.
2. T-34's tables are taken as they are on `origin/feature/T-34-business-application`; this ticket changes only
   the two checks on `application_file` (question 5).
3. Rules that need code are left to the feature ticket: one leader per centre, centre size limit, a member with an
   active loan cannot leave, nominee mandatory, age limits, Aadhaar checksum, disbursement on the meeting day,
   disbursed amount against the sanctioned amount, the maximum number of calls.
4. All legacy member and nominee fields are kept (father, mother and spouse name, religion, category, sub-caste,
   house type, permanent address), so the copy loses nothing. Confirmed by the owner (question 2).
5. Shop verification follows T-52's round model (insert-only) and not the "one row per application" outline in
   `database.md`, because a sent-back application is visited again.
6. Group document verification keeps the legacy per-document status and does not use T-52's rounds; T-43 may
   change that with its own Flyway file.
7. Group disbursement has no proof file column: legacy has none for group loans.
8. The migration branch `feature/T-45-migration-tooling` drops its own `V23__T-45_remaining_target_tables.sql` and
   is adjusted to these shapes; that is work for T-45 / T-13, not for this ticket.

## 15. Open questions

None open. The owner answered all seven on 2026-12-23:

| # | Question | Owner's answer |
|---|---|---|
| 1 | Fee is paid before the loan account exists, but the ledger rows need a loan | The payment stays on the `processing_fee` row; T-35 links the ledger rows when the loan is created. No change to the ledger tables |
| 2 | Keep all legacy member and nominee fields? | Keep all (assumption 4) |
| 3 | One leader per centre and the centre size limit: database or code? | Code only, in T-42. T-14 lists legacy centres that break the rules |
| 4 | Old group loans with one-time interest | Not added now. Decided in T-14 after counting such loans in legacy; if needed, T-14 adds the value with its own Flyway file |
| 5 | Disbursement proof file category | T-54 adds `DISBURSEMENT` to `application_file.applies_to` (the `ALTER` in §5). The `FILE_TYPE` lookup values are a seed and stay with T-35 |
| 6 | Report schedule per branch | Allowed, as drafted. Legacy schedules are copied as "all branches" |
| 7 | `WAIVED` fee status | Kept in the table. Who may waive, and with which permission, is decided in T-35 and T-44 |
