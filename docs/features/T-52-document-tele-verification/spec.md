# T-52 — Business document verification and tele-verification

| Field | Value |
|---|---|
| Status | MERGED (PR #113, 2026-12-29) |
| Phase | C. Business loans (C2) — `docs/order-of-work.md` (split out of `T-34`, owner 2026-12-22, decision D4) |
| Loan type | Business |
| Branch | `feature/T-52-document-tele-verification` (from `develop`) |
| PR | #113 (merged to `develop` and `main` 2026-12-29) |
| Depends on | `T-34` (application, guarantors, files, `BusinessStageSubjectPort`; must be MERGED), `T-47` (MERGED #28), `T-33` (MERGED #68), `T-32` (MERGED #29); decisions D4, D5 (owner 2026-12-22, **DECIDED**); open question `F5` (**decided by the owner 2026-12-22**, §15) |
| Size | **L (6 days)** |
| Approved by / date | Owner, 2026-12-22 |

> **Changed by `T-54` (approved by the owner 2026-12-23).** The three tables
> of this ticket (`document_verification`, `document_check`, `tele_verification`) are created by
> `V27__T-54_remaining_target_tables.sql` with exactly the design in §5 below, and `T-54` adds them to
> `AppGrantsFlywayCallback.IMMUTABLE_TABLES`. This ticket **depends on `T-54` (must be MERGED)**, and its own
> Flyway file holds only the `pipeline.tele_max_attempts` setting (the `CREATE TABLE` statements in §5 are not
> repeated in it). Rules, endpoints, service logic and tests are unchanged; test `I1` checks the setting and reads
> the three tables from `T-54`. Rollback (§12) removes only the setting.

## 1. Requirement

After an application is submitted (`T-34`) it sits at **Document verification**. A document verifier checks every
file the product's checklist asks for and approves, sends back for correction, or rejects. Then a tele-caller phones
the applicant and each guarantor, records every call, and completes, rejects or sends the application back.

In the legacy app neither screen has a permission check, document verification keeps no record of what was checked,
tele-verification stores one flattened row for three people with no attempt count, and both screens send the next
stage in the request body.

`T-52` delivers:
- insert-only tables `sn_business.document_verification`, `document_check`, `tele_verification` and the setting
  `pipeline.tele_max_attempts` (default 3);
- `POST /api/business/applications/{id}/documents/verify`, `POST /api/business/applications/{id}/tele-verification`,
  `GET /api/business/applications/{id}/verification` (checklist, rounds, call history);
- the rule that `T-47`'s generic `/api/pipeline/applications/{id}/reject` and `/send-back` refuse at `DOCUMENTS` and
  `TELE_VERIFICATION`, so those stages can only be left through their own endpoints, which enforce the preconditions
  (decision D5).

Users: document verifiers (`pipeline.documents.act`), tele-callers (`pipeline.tele_verification.act`), branch managers
and admins. Reading the verification summary needs `pipeline.application.view` (`T-34`).

Out of scope: the `DocumentsStageForm` and `TeleVerificationStageForm` screens (`T-19`, decision D4); application,
guarantors and files (`T-34`); fee, shop verification, disbursement (`T-35`); group tele-verification (`T-43`).

## 2. Business rules

Dates IST (`AppTime.today(clock)`); acting user from `CurrentUsers.require()`; "active subjects" are the applicant
and each **active** guarantor of the application (`T-34` rule 9). `T-34` tables and rules are referenced as
"T-34 rule n".

**Document verification (stage `DOCUMENTS`)**
1. **State, version, permission.** Allowed only when `current_stage = 'DOCUMENTS'`, `stage_status IN ('PENDING',
   'SENT_BACK')`, `status = 'IN_PROGRESS'` and the request's `version` equals `loan_application.version` (else
   `409 CONFLICT`; catches stale screens after a send-back and return). The caller needs `pipeline.documents.act` in
   scope (branch, or `created_by` for OWN) — checked by `StageEngine` (`StageEngine.java:242-267`) and repeated by the
   service before any write.
2. **What a check may point at.** Each `checks[]` entry names `fileSource` (`APPLICATION_FILE` / `CUSTOMER_FILE`, the
   `T-34` enum `ApplicationFileSource`) and `fileId`. It must be an **active** `application_file` of this application,
   or an **active** `customer_file` whose `customer_id` is this application's customer; anything else (another
   customer's file, a removed file, an unknown id) → `400 DOCUMENT_CHECK_FILE_INVALID`. One entry per file
   (duplicate → `400 VALIDATION_FAILED`). Entry `result` is `OK` or `REJECTED`; `remarks` ≤ 300.
3. **Approve needs the full checklist (`ProductCatalog.documentsFor(productId, "APPLY")`,
   `ProductCatalog.java:22,98-104`).** For `result = APPROVED`:
   - every `checks[]` entry must be `OK` (else `400 DOCUMENT_CHECK_NOT_OK`);
   - for each mandatory `APPLICANT` requirement: at least one active `customer_file` of that `documentType` for the
     customer has an `OK` entry; for each mandatory `GUARANTOR` requirement: **each active guarantor** has at least one
     active `application_file` (`applies_to = GUARANTOR`, its `guarantor_id`) of that type with an `OK` entry. An
     empty `checks[]` never satisfies a mandatory item. Otherwise `400 MANDATORY_DOCUMENTS_MISSING` (the response lists
     the missing items). `BL-STD` today asks for `PHOTO`, `AADHAAR`, `PAN`, `ADDRESS_PROOF`, `BANK_STATEMENT`,
     `CHEQUE` (applicant) and `AADHAAR` (guarantor) (`V5__T-32_loan_products_and_settings.sql:244-250`);
   - the customer must still be able to apply (`CustomerReadService.canApply`, `CustomerReadService.java:54-62`,
     else `400 CUSTOMER_NOT_ACTIVE`) and no active guarantor may be blacklisted (`isBlacklistedAadhaar`, `:64-73`,
     else `400 GUARANTOR_BLACKLISTED`).
4. **Outcomes.** Every call saves one `document_verification` row (`round_no` = previous max + 1 for the application)
   and its `document_check` rows, then:
   - `APPROVED` → `StageEngine.complete(ref, "DOCUMENTS", remarks)` → `TELE_VERIFICATION / PENDING`;
   - `CORRECTION` → `remarks` 5–500 required → `StageEngine.sendBack(ref, "DOCUMENTS", "APPLY", remarks)` →
     `APPLY / SENT_BACK` (the applicant's side edits with `T-34` rule 15);
   - `REJECTED` → `remarks` 5–500 required → `StageEngine.reject(ref, "DOCUMENTS", remarks)` → `FAILED / REJECTED`.
   `CORRECTION` and `REJECTED` are allowed even when the customer or a guarantor became blacklisted. Remarks shorter
   than 5 or longer than 500 → `400 VALIDATION_FAILED` (field `remarks`); optional on `APPROVED` (≤ 500).

**Tele-verification (stage `TELE_VERIFICATION`)**
5. **State, version, permission.** Allowed only when `current_stage = 'TELE_VERIFICATION'`, `stage_status IN
   ('PENDING', 'SENT_BACK')`, `status = 'IN_PROGRESS'`, matching `version` (else `409 CONFLICT`), with
   `pipeline.tele_verification.act` in scope.
6. **Call rows.** Each `attempts[]` entry names a `person` — `APPLICANT`, `GUARANTOR_1`, or `GUARANTOR_2` (only if an
   active guarantor with `seq_no = 2` exists; else `400 VALIDATION_FAILED`); no `person` twice in one request. The
   server writes one `tele_verification` row per entry with `guarantor_id` (`NULL` for the applicant, else the
   active guarantor's id), `phone_called` = that person's **current** phone (customer or guarantor; never taken from
   the request), `call_date = today`, `called_at = now`, `called_by = CurrentUser.userId()`, `result` in
   `{VERIFIED, NOT_VERIFIED, UNREACHABLE, REFUSED, CALL_BACK}`, `next_call_on` (required and `>= today` for
   `UNREACHABLE` / `CALL_BACK`, else `400 VALIDATION_FAILED` field `nextCallOn`), `remarks` ≤ 500.
7. **Attempt numbers and failed count (L2).** A *subject* is `(application_id, person, subject_key)` where
   `subject_key = IFNULL(guarantor_id, 0)`.
   - `attempt_no` = the subject's highest `attempt_no` + 1. It **always increases** for a subject, so the unique key
     `(application_id, person, subject_key, attempt_no)` never clashes — also after a phone change. A replaced
     guarantor has a new `guarantor_id`, so it is a new subject and starts at 1.
   - The subject's *valid attempts* are its rows whose `phone_called` equals the person's current phone.
   - `failedCount` = valid attempts with `result <> 'VERIFIED'`. A phone change therefore restarts only the failed
     count (old-phone rows stay in the history, not counted).
   - The subject's *status* = `result` of its latest valid attempt (highest `attempt_no`), or `NONE`.
8. **Max attempts (`F5`, decided).** `max = AppSettings.getLong("pipeline.tele_max_attempts")`
   (`AppSettings.java:17`), read on every request; seeded `3`. Only failed attempts count; a `VERIFIED` call is
   **always accepted**, even when `failedCount >= max`.
9. **Setting validator (S10).** `PipelineSettingsValidator implements AppSettingValidator` (`AppSettingValidator.java:4-7`)
   refuses a value `< 1` for `pipeline.tele_max_attempts` with `400 VALIDATION_FAILED` / `INVALID_SETTING` (same shape
   as `SessionSettingsValidator.java:26-35`). The INT type check is `AppSettings`'.
10. **Action matrix.** `action` is one of four values. All `attempts[]` rows of an accepted request are inserted
    before the stage call, in the same transaction; a refused request writes nothing.

| Action | Preconditions (evaluated after counting the request's own entries) | Result |
|---|---|---|
| `LOG_ATTEMPT` | `attempts[]` not empty. No entry `NOT_VERIFIED` / `REFUSED` (`400 TELE_USE_REJECT_ACTION`). For each `UNREACHABLE` / `CALL_BACK` entry: subject's `failedCount + 1 <= max` (else `400 TELE_MAX_ATTEMPTS_REACHED`). `VERIFIED` always accepted. Logging for a subject whose status is already `VERIFIED` is **allowed** (for example a re-check after a send-back); the latest valid attempt then decides its status. | Rows inserted; **no stage call**: the stage keeps its `stage_status` (`PENDING` stays `PENDING`, `SENT_BACK` stays `SENT_BACK`) (S11); `audit_log` `UPDATE` on `loan_application` with the attempt ids |
| `COMPLETE` | No entry other than `VERIFIED` (`400 TELE_NOT_ALL_VERIFIED`). Afterwards **every** active subject has status `VERIFIED` (else `400 TELE_NOT_ALL_VERIFIED`, listing who is not). `canApply` and guarantor blacklist re-checked (`400 CUSTOMER_NOT_ACTIVE` / `GUARANTOR_BLACKLISTED`). | `StageEngine.complete(ref, "TELE_VERIFICATION", remarks)` → `FEE / PENDING` |
| `REJECT` | `remarks` 5–500. Entries of any result allowed, including non-`VERIFIED` beyond `max`. Afterwards: if every active subject is `VERIFIED` → `400 TELE_CANNOT_REJECT_ALL_VERIFIED`; otherwise at least one active subject must have status `NOT_VERIFIED` / `REFUSED`, or `failedCount >= max` with status not `VERIFIED` (else `400 TELE_REJECT_NOT_ALLOWED`). | `StageEngine.reject(ref, "TELE_VERIFICATION", remarks)` → `FAILED / REJECTED` |
| `SEND_BACK` | `remarks` 5–500; `toStage` is `DOCUMENTS` or `APPLY`; `attempts[]` empty (else `400 VALIDATION_FAILED`). | `StageEngine.sendBack(ref, "TELE_VERIFICATION", toStage, remarks)` → `<toStage> / SENT_BACK` (barrier rules of `T-47` apply) |

**Generic endpoints and data**
11. **Generic reject / send-back refused at these stages (D5).** `T-47`'s `POST /api/pipeline/applications/{id}/reject`
    and `/send-back` (`PipelineController.java:51-65`) answer **`400 USE_STAGE_ENDPOINT`** when the application's
    current stage is `DOCUMENTS` or `TELE_VERIFICATION`. The check runs after the permission / scope check (`403`) and
    the stale-screen check (`409`) of `StageEngine.authorizeStageCommand` (`StageEngine.java:242-256`), so the code
    never leaks the stage to an unauthorised caller. Mechanism (§6): `StageSubjectPort` gets
    `default boolean allowsGenericCommands(String stageCode) { return true; }`; `BusinessStageSubjectPort` returns
    `false` for those two stages; `PipelineController` calls new `StageEngine` overloads that pass
    `CommandOrigin.GENERIC_ENDPOINT`. The stage services keep calling the existing `sendBack` / `reject` (origin
    `STAGE_SERVICE`). Other business stages (`APPLY` is never current for these commands; `FEE`,
    `SHOP_VERIFICATION`, `DISBURSEMENT`) and every group stage keep the generic endpoints. A send-back **from** `FEE`
    **to** `TELE_VERIFICATION` stays generic (the check is on the current stage).
12. **Insert-only history (S6).** `document_verification`, `document_check`, `tele_verification` are never updated or
    deleted by the app: they go into `AppGrantsFlywayCallback.IMMUTABLE_TABLES` `sn_business`
    (`AppGrantsFlywayCallback.java:43-46`), so `sn_app` has `SELECT, INSERT` only, like `stage_event`.
13. **Files for verifiers (L8).** Verifiers open both application and customer KYC files through `T-34`'s
    `GET /api/business/applications/{id}/files/{fileId}/link?source=APPLICATION_FILE|CUSTOMER_FILE` (`T-34` rule 17),
    which checks a customer file belongs to the application's customer. Verifiers therefore need
    `pipeline.application.view`, **not** `customer.view` (`CustomerController.java:132-133`).
14. **Verification summary.** `GET /api/business/applications/{id}/verification` (`pipeline.application.view`, in
    scope) returns: checklist items (requirement, matching active files with source, latest check result), all
    rounds with their checks, all tele rows, and per active subject `status`, `failedCount`, `attemptsLeft =
    max(0, max - failedCount)`, current phone. Phone numbers are shown in full (as `T-33` assumption 6); Aadhaar and
    PAN are not in this response.

## 3. Legacy behaviour (reference)

`J` = `be-main/src/main/java/sreenidhi/microfinanceSystem`, `F` = `fe-main/src`.

| # | Rule as the legacy app does it | Legacy code (`file:line`) | Kept? |
|---|---|---|---|
| 1 | Document verification endpoints have no permission check; no per-document checklist or verification record; edits `loan_applications` fields inline | `J/controller/DocumentVerificationController.java:11-55`; `J/service/impl/DocumentVerificationServiceImpl.java:59-89,193-241` | Changed (rules 1–4; D1, D2) |
| 2 | Tele-verification endpoint has no permission check; one flattened row with applicant / guarantor 1 / guarantor 2 names, phones and statuses; next stage and status taken from the request body | `J/controller/TeleverificationController.java:9-40`; `J/service/impl/TeleverificationServiceImpl.java:28-80` | Changed (rules 5–7, 10; D3, D4) |
| 3 | The tele screen fails the whole stage if any person is not `Verified`, including `Customer Unreachable` / `Call Back Required` | `F/pages/Televerification.jsx:237,483-514` | Changed: unreachable / call-back are logged and retried up to `max` (rule 10; D5) |
| 4 | No attempt count; no limit on calls | `J/service/impl/TeleverificationServiceImpl.java:28-80` (no attempt field) | Changed: `attempt_no`, `pipeline.tele_max_attempts` (rules 7–8) |
| 5 | Agent id for the call taken from the request body (`agentId`) | `J/service/impl/TeleverificationServiceImpl.java:33` | Changed: `called_by` from `CurrentUser` (`CLAUDE.md` rule 4) |

## 4. Differs from legacy

| # | Legacy | New | Why (issue / decision) |
|---|---|---|---|
| D1 | No record of which documents were checked | `document_verification` round + `document_check` per file, against `ProductCatalog.documentsFor(productId, "APPLY")` | `database.md`, `T-32` checklist |
| D2 | Verifier edits customer / application data inline | Corrections go back to `APPLY` (`CORRECTION` → send-back); `T-34` rule 15 edits | `T-47`, `T-33` D6 |
| D3 | One flattened tele row for three people | One row per person and call, `guarantor_id` + `phone_called` snapshot | `database.md`, L2 |
| D4 | Next stage / status from the request body | `StageEngine` decides; generic reject / send-back refused at these stages | `T-47` rule 12, D5 (owner 2026-12-22) |
| D5 | Any non-`Verified` person fails the stage at once | `UNREACHABLE` / `CALL_BACK` logged with `next_call_on`, retried up to `max` failed calls; `VERIFIED` always accepted; reject needs `NOT_VERIFIED` / `REFUSED` or `max` reached | `F5` (owner 2026-12-22) |
| D6 | No permission checks on either screen | `pipeline.documents.act`, `pipeline.tele_verification.act` with scope | `CLAUDE.md` rule 5 |

## 5. Database

| Schema.table | New/Changed | Columns / notes |
|---|---|---|
| `sn_business.document_verification` | New, insert-only | `id` · `application_id` FK→`loan_application` · `round_no` · `result` (`APPROVED`, `CORRECTION`, `REJECTED`) · `remarks` ∅ · `verified_by` · `verified_on` · `verified_at` · U(`application_id`, `round_no`) · who-did-it |
| `sn_business.document_check` | New, insert-only | `id` · `verification_id` FK→`document_verification` · `file_source` (`APPLICATION_FILE`, `CUSTOMER_FILE`) · `file_id` (no FK: two tables) · `result` (`OK`, `REJECTED`) · `remarks` ∅ · U(`verification_id`, `file_source`, `file_id`) · who-did-it |
| `sn_business.tele_verification` | New, insert-only | `id` · `application_id` FK · `person` · `guarantor_id` FK→`guarantor` ∅ · `phone_called` · `attempt_no` · `subject_key` generated · `call_date` · `called_at` · `called_by` · `result` · `next_call_on` ∅ · `remarks` ∅ · U(`application_id`, `person`, `subject_key`, `attempt_no`) · I(`application_id`, `person`, `subject_key`, `phone_called`) · who-did-it |
| `sn_core.app_setting` | Changed (seed) | `pipeline.tele_max_attempts` = `'3'` (`INT`, not nullable) |

No new permission and no menu row: `T-52` reuses `pipeline.documents.act` (sort 620) and
`pipeline.tele_verification.act` (630) from `V4__T-47_stage_engine.sql:12-13`, and `pipeline.application.view`
(602) from `T-34`. No sort or menu number is taken, so nothing can clash with `T-34` or `develop`.

> **Flyway version:** `V26` (`develop` is at `V22`; this round: T-34 = V23, T-21 = V24, T-20 = V25, T-52 = V26). If
> built out of this order, renumber to the next free `V<n>` on `develop` before merge. It needs `T-34`'s `V23`
> (`loan_application`, `guarantor`).

```sql
-- backend/src/main/resources/db/migration/V26__T-52_document_tele_verification.sql
-- T-52: document verification rounds and checks, tele-verification calls (all insert-only),
-- pipeline.tele_max_attempts setting. created_by = 1 (system user, T-07). Needs V23 (T-34).

SET @now = CURRENT_TIMESTAMP(3);

-- ===================================================================== document_verification & document_check
CREATE TABLE sn_business.document_verification (
    id             BIGINT       NOT NULL AUTO_INCREMENT,
    application_id BIGINT       NOT NULL,
    round_no       INT          NOT NULL,
    result         VARCHAR(20)  NOT NULL,                         -- APPROVED, CORRECTION, REJECTED
    remarks        VARCHAR(500) NULL,
    verified_by    BIGINT       NOT NULL,                         -- CurrentUser.userId()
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

-- ===================================================================== tele_verification
CREATE TABLE sn_business.tele_verification (
    id             BIGINT       NOT NULL AUTO_INCREMENT,
    application_id BIGINT       NOT NULL,
    person         VARCHAR(20)  NOT NULL,                         -- APPLICANT, GUARANTOR_1, GUARANTOR_2
    guarantor_id   BIGINT       NULL,                             -- active guarantor.id when person is GUARANTOR_1/2
    phone_called   CHAR(10)     NOT NULL,                         -- server snapshot of the number called
    attempt_no     INT          NOT NULL,                         -- always increases per subject (rule 7)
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

-- ===================================================================== app_setting
INSERT INTO sn_core.app_setting (setting_key, setting_value, value_type, nullable, description, created_at, created_by)
SELECT 'pipeline.tele_max_attempts', '3', 'INT', 0,
       'Failed tele-verification calls allowed per person before only VERIFIED or reject is accepted (F5)', @now, 1
 WHERE NOT EXISTS (SELECT 1 FROM sn_core.app_setting WHERE setting_key = 'pipeline.tele_max_attempts');
```

Action seeds: none (reused codes listed above). `AppGrantsFlywayCallback.IMMUTABLE_TABLES` `sn_business` adds
`document_verification`, `document_check`, `tele_verification` (rule 12).

Data from legacy (`T-13`):

| Legacy table and key columns (`sn_legacy`) | New table | Mapping notes |
|---|---|---|
| `televerification_records` (`id`, `loan_application_id`, `verification_date`, `timestamp`, `agent_id`, `applicant_overall_*`, `guarantor1_*`, `guarantor2_*`) | `tele_verification` | Unpivot into 1–3 rows (`APPLICANT`, `GUARANTOR_1`, `GUARANTOR_2`) linked to the migrated `guarantor_id`; `phone_called` = legacy contact (or current phone when blank); `attempt_no` 1..n per subject in timestamp order; `called_by` mapped from `agent_id` (system user 1 when unknown); legacy status text mapped to the five results |
| — (no legacy table) | `document_verification`, `document_check` | Migrated applications past `Document Verification` get one historical `APPROVED` round with no checks, `remarks = 'Migrated'` (`T-13` decides) |

Reconciliation: every migrated application beyond tele-verification has at least one `tele_verification` row per
person present in the legacy record.

## 6. Domain / DTOs

| Class | Package | New/Changed | Fields / notes |
|---|---|---|---|
| `DocumentVerification`, `DocumentCheck`, `TeleVerification` | `business.applications.domain` | New | `@Entity`, extend `AuditedEntity` (as insert-only `StageEvent` does, `StageEvent.java:27`); no setters used after insert |
| `DocVerificationResult`, `DocCheckResult`, `TelePerson`, `TeleCallResult`, `TeleAction` | `business.applications.domain` / `api` | New | enums matching the SQL checks; `TeleAction` = `LOG_ATTEMPT`, `COMPLETE`, `REJECT`, `SEND_BACK` |
| `DocumentVerifyRequest`, `DocumentCheckInput` | `business.applications.api` | New | `expectedStage`, `version`, `result`, `remarks`, `checks[] (fileSource, fileId, result, remarks)` |
| `TeleVerificationRequest`, `TeleAttemptInput` | `business.applications.api` | New | `expectedStage`, `version`, `action`, `remarks`, `toStage?` (SEND_BACK), `attempts[] (person, result, nextCallOn, remarks)` — no phone, no user id |
| `VerificationSummary`, `ChecklistItemView`, `DocumentRoundView`, `TeleAttemptView`, `TeleSubjectView` | `business.applications.api` | New | rule 14 |
| `DocumentVerificationService`, `TeleVerificationService`, `TeleAttemptCounter` | `business.applications` | New | §8 |
| `BusinessStageSubjectPort` (`T-34`) | `business.applications` | Changed | override `allowsGenericCommands(stage)` → `false` for `DOCUMENTS`, `TELE_VERIFICATION` |
| `BusinessApplicationController` (`T-34`) | `business.applications.api` | Changed | three endpoints (§7) |
| `StageSubjectPort` | `core.pipeline` | Changed | `default boolean allowsGenericCommands(String stageCode) { return true; }` (`StageSubjectPort.java:10-23`) |
| `CommandOrigin` | `core.pipeline` | New | enum `STAGE_SERVICE`, `GENERIC_ENDPOINT` |
| `StageEngine` | `core.pipeline` | Changed | overloads `sendBack(ref, expectedStage, toStage, reason, CommandOrigin)` and `reject(ref, expectedStage, reason, CommandOrigin)`; existing 4- / 3-argument methods (`StageEngine.java:129,166`) delegate with `STAGE_SERVICE`; with `GENERIC_ENDPOINT`, after `authorizeStageCommand`, `!port.allowsGenericCommands(current)` → `RuleViolationException("USE_STAGE_ENDPOINT", …)` |
| `PipelineController` | `core.pipeline.api` | Changed | `sendBack` / `reject` pass `CommandOrigin.GENERIC_ENDPOINT` (`PipelineController.java:56,64`) |
| `PipelineSettingsValidator` | `core.pipeline` | New | `AppSettingValidator` for `pipeline.tele_max_attempts >= 1` (rule 9) |
| `PipelineSettings` | `core.pipeline` | New | `KEY_TELE_MAX_ATTEMPTS = "pipeline.tele_max_attempts"` |
| `AppGrantsFlywayCallback` | `common.persistence` | Changed | three tables in `IMMUTABLE_TABLES` |

## 7. Endpoints

Acting user from the security context, never from the payload.

| Method | Path | Action (`hasAuthority`) | Request | Response | Errors |
|---|---|---|---|---|---|
| POST | `/api/business/applications/{id}/documents/verify` | `pipeline.documents.act` | `DocumentVerifyRequest` | `200 BusinessApplicationDetail` (`T-34`) | 400 `VALIDATION_FAILED` (remarks length, duplicate check, remarks on check > 300), `DOCUMENT_CHECK_FILE_INVALID`, `DOCUMENT_CHECK_NOT_OK`, `MANDATORY_DOCUMENTS_MISSING`, `CUSTOMER_NOT_ACTIVE`, `GUARANTOR_BLACKLISTED`, `APPLICATION_CLOSED`; 403; 404; 409 `CONFLICT` (stale `version`, wrong stage / status) |
| POST | `/api/business/applications/{id}/tele-verification` | `pipeline.tele_verification.act` | `TeleVerificationRequest` | `200 BusinessApplicationDetail` | 400 `VALIDATION_FAILED` (person not active, duplicate person, `nextCallOn`, remarks, `toStage`, attempts on SEND_BACK), `TELE_USE_REJECT_ACTION`, `TELE_MAX_ATTEMPTS_REACHED`, `TELE_NOT_ALL_VERIFIED`, `TELE_CANNOT_REJECT_ALL_VERIFIED`, `TELE_REJECT_NOT_ALLOWED`, `CUSTOMER_NOT_ACTIVE`, `GUARANTOR_BLACKLISTED`, `APPLICATION_CLOSED`, `STAGE_NOT_EARLIER` / `SEND_BACK_PAST_BARRIER` (from `StageEngine`); 403; 404; 409 `CONFLICT` |
| GET | `/api/business/applications/{id}/verification` | `pipeline.application.view` | — | `200 VerificationSummary` | 403, 404 |
| POST | `/api/pipeline/applications/{id}/send-back` *(T-47, changed)* | current stage's `pipeline.*.act` | `SendBackRequest` | `200 StageView` | adds 400 `USE_STAGE_ENDPOINT` at business `DOCUMENTS` / `TELE_VERIFICATION` |
| POST | `/api/pipeline/applications/{id}/reject` *(T-47, changed)* | current stage's `pipeline.*.act` | `RejectRequest` | `200 StageView` | adds 400 `USE_STAGE_ENDPOINT` at business `DOCUMENTS` / `TELE_VERIFICATION` |
| PUT | `/api/settings/app/{key}` *(T-32, behaviour)* | `settings.app.edit` (`SettingsController.java:60-61`) | `{value}` | `200` | `pipeline.tele_max_attempts < 1` → 400 `VALIDATION_FAILED` / `INVALID_SETTING` |

## 8. Service logic

1. **`DocumentVerificationService.verify`** (`@Transactional`):
   1. Lock the application (`BusinessApplicationReadService.lock`, `FOR UPDATE`); check action + scope, `version`,
      stage / status (rule 1).
   2. Validate `remarks` per `result`; load active `application_file` rows of the application and active
      `customer_file` rows of its customer (`CustomerReadService.activeFilesOf`, `T-34`); resolve each `checks[]`
      entry against them (rule 2).
   3. If `APPROVED`: rule 3 (all `OK`, mandatory coverage per `documentsFor(productId, "APPLY")`, `canApply`, guarantor
      blacklist).
   4. Insert `document_verification` (`round_no = max + 1`, `verified_by = userId`, `verified_on = today`,
      `verified_at = now`) and the `document_check` rows.
   5. `StageEngine.complete` / `sendBack(…, "APPLY", …)` / `reject` (rule 4). `StageEngine` writes `stage_event` and
      `audit_log` and bumps `version` through the port.
2. **`TeleVerificationService.record`** (`@Transactional`):
   1. Lock the application; check action + scope, `version`, stage / status (rule 5).
   2. Load active guarantors (`seq_no` 1, 2) and the customer's current phone; build the active subjects.
   3. Validate `attempts[]` (rule 6) and the action's own fields (`remarks`, `toStage`).
   4. `TeleAttemptCounter` loads, per subject, `max(attempt_no)` and the valid attempts (same subject and
      `phone_called = current phone`) from `tele_verification`; computes `failedCount` and status (rule 7); reads
      `max` (rule 8).
   5. Apply the request's entries in memory (each gets `attempt_no = max + 1`, raising the subject's count) and check
      the action's preconditions (rule 10). Any failure → throw before writing.
   6. Insert the rows; then `LOG_ATTEMPT` → `audit_log` `UPDATE` only; `COMPLETE` → re-checks, then
      `StageEngine.complete`; `REJECT` → `StageEngine.reject`; `SEND_BACK` → `StageEngine.sendBack`.
   Concurrency: the application row lock serialises calls for one application, so `attempt_no` cannot collide; the
   unique key is the backstop (`409 CONFLICT` via `DataIntegrityViolationException`, `ApiExceptionHandler.java:100-103`).
3. **Generic endpoints** (`StageEngine`, rule 11): `lockActiveApplication` → `authorizeStageCommand` (403, 409) →
   if origin is `GENERIC_ENDPOINT` and `!port.allowsGenericCommands(current.getCode())` → `400 USE_STAGE_ENDPOINT` →
   existing logic unchanged.
4. **Summary** (`GET …/verification`, read-only): scope check on the application; assemble rule 14 from the three
   tables, `documentsFor`, active files and active guarantors.

## 9. Screens

N/A — no screen in `T-52`. The `DocumentsStageForm` and `TeleVerificationStageForm` that call these endpoints, with
their Playwright tests, are built in `T-19` (owner 2026-12-22, decision D4); `T-52` ships the API and the summary
endpoint the forms read. No frontend file changes, so no Playwright file in this ticket (`CLAUDE.md` rule 10 applies to
`T-19`).

| Item | Detail |
|---|---|
| Screen | N/A (`T-19`: `DocumentsStageForm`, `TeleVerificationStageForm`) |
| Route + required action | N/A |
| Menu entry | N/A |
| Replaces legacy screens | `F/pages/DocumentVerification.jsx`, `F/pages/Televerification.jsx` — replaced by the `T-19` forms |

## 10. Edge cases

- Approve with `checks: []` → `400 MANDATORY_DOCUMENTS_MISSING`.
- Approve with one `REJECTED` check → `400 DOCUMENT_CHECK_NOT_OK`.
- Check pointing at another customer's `customer_file` id, or a removed file → `400 DOCUMENT_CHECK_FILE_INVALID`.
- Returning customer whose KYC is already in `customer_file` → approve without new uploads, as long as each mandatory
  item has an `OK` check.
- Two guarantors, guarantor 2 has no `AADHAAR` file → `400 MANDATORY_DOCUMENTS_MISSING` naming guarantor 2.
- Customer blacklisted after apply → `APPROVED` / `COMPLETE` → `400 CUSTOMER_NOT_ACTIVE`; `CORRECTION`, `REJECTED`,
  tele `REJECT` still work.
- Verifier submits on a stale screen after send-back → edit → return to `DOCUMENTS` → `409 CONFLICT` (version).
- Generic `POST /api/pipeline/applications/{id}/reject` at `DOCUMENTS` → `400 USE_STAGE_ENDPOINT`; same call by a user
  without `pipeline.documents.act` → `403` (not 400).
- Three `UNREACHABLE` calls for the applicant → fourth `UNREACHABLE` `LOG_ATTEMPT` → `400 TELE_MAX_ATTEMPTS_REACHED`;
  fourth call `VERIFIED` (by `LOG_ATTEMPT` or `COMPLETE`) → accepted, `attempt_no = 4`.
- Applicant phone changed by `T-33` after two failed calls → next call has `attempt_no = 3` and `failedCount` restarts
  at 0 (old-phone rows not counted).
- Guarantor replaced on resubmit (`T-34` rule 15) → new `guarantor_id`, new subject, `attempt_no = 1`.
- `LOG_ATTEMPT` while the stage is `SENT_BACK` (sent back from `FEE`) → rows saved, stage stays `SENT_BACK`.
- `LOG_ATTEMPT` `UNREACHABLE` for a subject already `VERIFIED` → saved; the subject is no longer verified until a new
  `VERIFIED` call.
- `REJECT` when every subject is `VERIFIED` → `400 TELE_CANNOT_REJECT_ALL_VERIFIED`; `REJECT` with only one
  `UNREACHABLE` under `max` and nothing refused → `400 TELE_REJECT_NOT_ALLOWED`.
- `SEND_BACK` to `DOCUMENTS` with attempts in the request → `400 VALIDATION_FAILED`.
- Setting changed to `5` while an application has 3 failed calls → two more failed calls allowed on the next request.
- `GUARANTOR_2` in `attempts[]` when only one guarantor is active → `400 VALIDATION_FAILED`.

## 11. Tests

**Backend unit**
| ID | Class/method | Given / When / Then |
|---|---|---|
| U1 | `DocumentChecklistEvaluatorTest` | mandatory applicant doc in `customer_file` + guarantor doc in `application_file`, both `OK` → satisfied; `checks: []` → missing; guarantor 2 lacks `AADHAAR` → missing (names guarantor 2); one `REJECTED` check on approve → `DOCUMENT_CHECK_NOT_OK` |
| U2 | `TeleAttemptCounterTest` | `attempt_no` = max + 1 across phones; failed count only same phone; phone change → failed 0, `attempt_no` continues; new `guarantor_id` → `attempt_no` 1; status = latest valid result |
| U3 | `TeleActionMatrixTest` | `LOG_ATTEMPT` with `REFUSED` → `TELE_USE_REJECT_ACTION`; 3 failed + `UNREACHABLE` → `TELE_MAX_ATTEMPTS_REACHED`; 3 failed + `VERIFIED` via `LOG_ATTEMPT` → ok; via `COMPLETE` with all verified → ok; `COMPLETE` with `CALL_BACK` entry → `TELE_NOT_ALL_VERIFIED`; `COMPLETE` with guarantor not yet verified → `TELE_NOT_ALL_VERIFIED`; `REJECT` all verified → `TELE_CANNOT_REJECT_ALL_VERIFIED`; `REJECT` with 1 unreachable under max → `TELE_REJECT_NOT_ALLOWED`; `REJECT` with `REFUSED` → ok; `REJECT` after max failed → ok; `UNREACHABLE` without `nextCallOn` → field error; `nextCallOn` yesterday → field error |
| U4 | `PipelineSettingsValidatorTest` | `0` → `INVALID_SETTING`; `1`, `3` → ok; other keys ignored |
| U5 | `StageEngineTest` (changed) | port with `allowsGenericCommands = false`: `GENERIC_ENDPOINT` reject → `USE_STAGE_ENDPOINT`; `STAGE_SERVICE` reject → ok; missing permission → `403` before the 400; stale `expectedStage` → `409` before the 400 |

**Backend integration (Testcontainers)** — a 403 per endpoint for a user without the action
| ID | Call | User/action | Expected |
|---|---|---|---|
| I1 | Flyway on empty DB (V23 + V26) | — | 3 tables, setting = 3; `DatabasePrivilegesIntegrationTest`: `sn_app` has `SELECT, INSERT` only on the 3 tables (no `UPDATE` / `DELETE`) |
| I2 | `verify` `APPROVED` with all mandatory items `OK` (applicant files in `customer_file`, guarantor file in `application_file`) | `pipeline.documents.act` | `200`, `TELE_VERIFICATION / PENDING`, round 1 + checks saved, `stage_event` `COMPLETE` |
| I3 | `verify` `APPROVED` with `checks: []`; with a missing guarantor 2 file; with one `REJECTED` check | `pipeline.documents.act` | `400 MANDATORY_DOCUMENTS_MISSING` ×2; `400 DOCUMENT_CHECK_NOT_OK`; nothing written |
| I4 | `verify` with a check on another customer's `customer_file`; on a removed `application_file` | `pipeline.documents.act` | `400 DOCUMENT_CHECK_FILE_INVALID` ×2 |
| I5 | `verify` `CORRECTION` (remarks 4 chars, 501 chars, 20 chars) | `pipeline.documents.act` | `400 VALIDATION_FAILED` ×2; `200` → `APPLY / SENT_BACK`, round saved |
| I6 | `verify` `REJECTED` with remarks; then any `verify` | `pipeline.documents.act` | `FAILED / REJECTED`; next call `400 APPLICATION_CLOSED` |
| I7 | `verify` stale `version` after send-back → `PUT` (`T-34`) → back at `DOCUMENTS` | `pipeline.documents.act` | `409 CONFLICT` |
| I8 | `verify` `APPROVED` after the customer is blacklisted; after a guarantor's Aadhaar is blacklisted; `CORRECTION` in the same state | `pipeline.documents.act` | `400 CUSTOMER_NOT_ACTIVE`; `400 GUARANTOR_BLACKLISTED`; `200` |
| I9 | Verifier without `customer.view` opens a customer KYC file via `T-34` link `source=CUSTOMER_FILE` | `pipeline.documents.act` + `pipeline.application.view` | `200` + `FILE_VIEW` audit |
| I10 | `tele-verification` `LOG_ATTEMPT` applicant `UNREACHABLE` ×3, 4th `UNREACHABLE`, then `COMPLETE` with applicant + guarantor `VERIFIED` | `pipeline.tele_verification.act` | rows `attempt_no` 1–3 with `guarantor_id` / `phone_called` from server; 4th → `400 TELE_MAX_ATTEMPTS_REACHED`, nothing written; `COMPLETE` → `FEE / PENDING`, applicant row `attempt_no = 4` |
| I11 | Applicant phone changed after 2 failed calls, then 3 more `UNREACHABLE` | `pipeline.tele_verification.act` | `attempt_no` 3, 4, 5 (no unique-key clash); all 3 accepted (failed count restarted); a 4th on the new phone refused |
| I12 | Guarantor replaced via send-back → `PUT` → re-approval, then calls for `GUARANTOR_1` | both actions | new subject starts at `attempt_no = 1`; old guarantor's rows remain |
| I13 | `COMPLETE` → `FEE / PENDING`, generic send-back `FEE` → `TELE_VERIFICATION` (allowed: current stage is `FEE`), then `LOG_ATTEMPT` | `pipeline.fee.act`, `pipeline.tele_verification.act` | send-back `200`; rows saved, stage still `TELE_VERIFICATION / SENT_BACK` |
| I14 | `REJECT` all verified; `REJECT` with `REFUSED` + remarks; `REJECT` with 3-char remarks | `pipeline.tele_verification.act` | `400 TELE_CANNOT_REJECT_ALL_VERIFIED`; `FAILED / REJECTED`; `400 VALIDATION_FAILED` |
| I15 | `SEND_BACK` to `DOCUMENTS`; to `APPLY`; to `FEE` | `pipeline.tele_verification.act` | `DOCUMENTS / SENT_BACK`; `APPLY / SENT_BACK`; `400 STAGE_NOT_EARLIER` |
| I16 | Stale `version` on `tele-verification` after send-back and return | `pipeline.tele_verification.act` | `409 CONFLICT` |
| I17 | Generic `POST /api/pipeline/applications/{id}/reject` and `/send-back` at `DOCUMENTS`; same at `TELE_VERIFICATION`; generic reject at a business stage the port allows (state set to `FEE`) | stage action | `400 USE_STAGE_ENDPOINT` ×4; allowed stage `200`; user without the stage action → `403` |
| I18 | `StageEngineIntegrationTest` / `StageNoGroupPortIntegrationTest` (existing, `InMemoryStageSubjectPort` default `true`) | — | unchanged, still green; the `USE_STAGE_ENDPOINT` refusal of rule 11 is covered by `DocumentTeleVerificationIntegrationTest` (generic send-back at `DOCUMENTS`) and `T-34` I17 (I18a) |
| I18a | `T-34`'s integration tests that leave `DOCUMENTS` through the generic endpoints (`T-34` I11 send-back, I17 reject) | — | switched to `documents/verify` `CORRECTION` / `REJECTED`; `T-34` I17 becomes the `USE_STAGE_ENDPOINT` case |
| I19 | `PUT` setting `pipeline.tele_max_attempts = 0`; `= 5` then 4th and 5th failed calls | settings action, tele action | `400 INVALID_SETTING`; 4th and 5th accepted, 6th refused |
| I20 | `GET …/verification` | `pipeline.application.view` BRANCH | checklist, rounds, attempts, `failedCount` / `attemptsLeft` per subject; out-of-scope → `403` |
| I21 | 403 for each of the 3 new endpoints without its action; 401 without token | unprivileged / anonymous | `403` / `401` |

**Playwright** — N/A in `T-52` (no frontend change; the stage-form suites are `T-19`'s).

**Manual** — none.

## 12. Rollback

Code: revert the PR (generic endpoints work at every stage again). DB, as `sn_migrate`, then delete the `V26` row from
`sn_core.flyway_schema_history`:
```sql
DELETE FROM sn_core.app_setting WHERE setting_key = 'pipeline.tele_max_attempts';
DROP TABLE sn_business.tele_verification;
DROP TABLE sn_business.document_check;
DROP TABLE sn_business.document_verification;
```
`stage_event` and `audit_log` rows written by these stages stay (they belong to `T-34`'s applications and are valid
history). Data impact: verification rounds and call records are lost; applications keep their current stage.
Before go-live there is no production data.

## 13. Docs to update (docs-sync)
- [ ] `docs/base/database.md`: `document_verification`, `document_check`, `tele_verification` (insert-only),
  `pipeline.tele_max_attempts`, `sn_app` immutable list
- [ ] `docs/base/api.md`: verify, tele-verification, verification summary; `USE_STAGE_ENDPOINT` on the generic pipeline endpoints
- [ ] `docs/base/screens.md`: N/A (forms in `T-19`)
- [ ] `docs/base/features.md`: E2, E3 → `T-52`
- [ ] `docs/base/open-questions.md`: F5 with the owner answer of 2026-12-22
- [ ] `docs/architecture.md` §7: stage-owned reject / send-back for `DOCUMENTS` and `TELE_VERIFICATION`
  (`StageSubjectPort.allowsGenericCommands`)
- [ ] `docs/tracker.md`: `T-52` row (Claude updates the tracker)
- [ ] `docs/KNOWN_GAPS.md`: any gap found during build

## 14. Assumptions
1. `T-34` is merged first; `T-52` uses its tables, `BusinessApplicationReadService`, `ApplicationFileSource`, the link
   endpoint with `source`, `CustomerReadService.activeFilesOf` and `BusinessApplicationDetail`.
2. The checklist stage code is `"APPLY"` (where `T-32` seeds the documents, `V5:244-250`); `SHOP_VERIFICATION`
   documents are `T-35`'s.
3. Tele-callers and verifiers are given `pipeline.application.view` with their stage action on the Roles screen
   (`T-24`); only `ADMIN` holds everything by seed.
4. `phone_called` is always the server's current phone; a tele-caller who dials another number records it in
   `remarks`.
5. `GUARANTOR_1` / `GUARANTOR_2` follow the guarantor's `seq_no`.
6. A send-back from `TELE_VERIFICATION` carries no call rows; calls are logged with `LOG_ATTEMPT` first.

## 15. Open questions

All decided by the owner on 2026-12-22.

1. **Tele-verification max attempts and the all-verified rule (`F5`).** *Decided by the owner 2026-12-22:*
   `app_setting` `pipeline.tele_max_attempts = 3` (validator `>= 1`, read with `AppSettings.getLong`); every active
   subject must be `VERIFIED` to complete; only failed attempts count; a `VERIFIED` call is always accepted.
2. **Reject and send-back at these stages (D5).** *Decided by the owner 2026-12-22:* the generic `T-47`
   `/reject` and `/send-back` refuse at `DOCUMENTS` and `TELE_VERIFICATION` with a clear code (`USE_STAGE_ENDPOINT`);
   reject / send-back only through the stage's own endpoints, which enforce the preconditions; tested per stage (I17).
3. **Split (D4).** *Decided by the owner 2026-12-22:* document and tele-verification are this ticket, depending on
   `T-34`; their forms are `T-19`'s.

**Confirmed by the owner 2026-12-22 at approval** (choices made in the revision):
- A call may be logged for a subject already VERIFIED; the latest valid call decides the status.
- The generic reject / send-back block is done with `StageSubjectPort.allowsGenericCommands` and `CommandOrigin` overloads on the T-47 `StageEngine` (core change).
