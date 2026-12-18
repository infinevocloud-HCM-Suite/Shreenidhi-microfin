# T-47 — Stage engine in core

| Field | Value |
|---|---|
| Status | MERGED |
| Phase | A. Foundation (A12) — `docs/order-of-work.md` |
| Loan type | Both (engine, stage list and history in `sn_core`; the loan modules plug in) |
| Branch | `feature/T-47-stage-engine` (from `develop`) |
| PR | [#28](https://github.com/infinevocloud-HCM-Suite/Shreenidhi-microfin/pull/28) (review fixes; the build itself was pushed to `develop` directly, `a8dcd91..5a85d48`) |
| Depends on | T-07 (APPROVED, **not yet MERGED**), T-03 (APPROVED, **not yet MERGED**); see Assumption 1. Decision A4 (DECIDED). Open question F5 (suggestion used, rule 9 and rule 11) |
| Approved by / date | Owner, 2026-12-07 (build and merge only after T-07 and T-03 are MERGED) |

## 1. Requirement

An application moves through the same steps in both loan types: apply, documents, tele-verification, processing
fee, shop verification (business only), disbursement. In legacy each stage screen writes free-text stage names and
statuses into the application, and the **next stage comes from the request body** sent by the screen
(`be-main/.../service/impl/TeleverificationServiceImpl.java:72-75`). Any client can move any application to any
stage. Nothing records who moved it or when, and business and group use different words for the same step.

This ticket builds **one stage engine in `core`**:

- The stage list is **data** (`sn_core.stage`, seeded by T-07). Each stage names the permission needed to act on
  it.
- The engine is the only code that changes an application's stage or application status. It offers **start,
  complete (move to the next stage), send back and reject**, checks the stage's permission and the data scope,
  and writes one `stage_event` row for every change.
- It publishes a `StageMoved` event inside the transaction (decision A4) and writes `audit_log` through a
  listener.
- The loan modules (`business` in T-34, `group` in T-43) own the application row and the stage forms. They plug in
  through one interface, `StageSubjectPort`, so `core` never imports `business` or `group`.

Users: developers of T-34, T-35, T-19, T-43 and T-44. Through the two generic endpoints, also the office staff who
send back or reject an application on the Loan Pipeline screen (T-19). This ticket has **no screen**.

## 2. Business rules

1. **Stages per loan type** come from `sn_core.stage` where `active = 1`, ordered by `sort_order`. Seed (T-07):
   business APPLY(10), DOCUMENTS(20), TELE_VERIFICATION(30), FEE(40), SHOP_VERIFICATION(50), DISBURSEMENT(60);
   group the same list without SHOP_VERIFICATION. The engine checks at start-up that every loan type's active list
   begins with `APPLY` and ends with `DISBURSEMENT`. If not, the context fails to start.
2. **Each stage names its permission** in `stage.permission_code`. This migration fills it and makes it
   `NOT NULL`. Codes follow the T-07 open question 2 suggestion, `pipeline.<stage lower case>.act`:
   `pipeline.apply.act`, `pipeline.documents.act`, `pipeline.tele_verification.act`, `pipeline.fee.act`,
   `pipeline.shop_verification.act` (BUSINESS only), `pipeline.disbursement.act`. A stage code shared by both loan
   types uses one permission with `loan_type BOTH`. Grants are already resolved per workspace (T-03 rule 7).
3. **Application state** (kept by the loan module on its application row, changed only by the engine):
   - `current_stage`: a stage code.
   - `stage_status`: `PENDING`, `SENT_BACK`, `DONE` or `FAILED`.
   - `status`: `IN_PROGRESS`, `APPROVED`, `REJECTED` or `DISBURSED`.

   The values come from `database.md` (`loan_application`, `member_loan_application`). `WITHDRAWN` is in the
   vocabulary but not in this engine (open question 3).
4. **Start.** `start(ref)` is called by the module inside the transaction that creates the application. The acting
   user needs `pipeline.apply.act`. APPLY counts as done on submit, as in legacy. The application goes to the
   **next active stage** after APPLY: `current_stage = DOCUMENTS`, `stage_status = PENDING`,
   `status = IN_PROGRESS`.
5. **Complete (move).** `complete(ref, stageCode, remarks)` is called by the module after it has saved that stage's
   form with a passing result. Allowed only when `current_stage = stageCode`, `stage_status` is `PENDING` or
   `SENT_BACK`, and `status` is `IN_PROGRESS` or `APPROVED`. The acting user needs that stage's permission.
   - If a next active stage exists: `current_stage = next`, `stage_status = PENDING`.
   - When the next stage is the **last** one (DISBURSEMENT), `status` becomes `APPROVED`: every check has passed
     and the loan waits for money.
   - Completing the last stage: `stage_status = DONE`, `status = DISBURSED`. This is the only way to reach
     DISBURSED. The module creates the loan account through the ledger in the same transaction (T-35/T-44).
6. **Send back.** `sendBack(ref, expectedStage, toStage, reason)` returns the application to an **earlier** active
   stage of the same loan type, `APPLY` included, so a form can be corrected. Rules:
   - It needs the **current** stage's permission (F5 suggestion: "send-back by the stage's permission").
   - `reason` is required.
   - `status` must be `IN_PROGRESS` or `APPROVED`.
   - The result is `current_stage = toStage`, `stage_status = SENT_BACK`, `status = IN_PROGRESS`.

   The stages between `toStage` and the old current stage must be done again, in order.
7. **Send-back barrier.** A stage with `send_back_barrier = 1` (seeded: FEE, DISBURSEMENT) cannot be crossed
   backwards once it is behind the application. Concretely, `toStage` must have a `sort_order` **greater than or
   equal to** that of every barrier stage whose `sort_order` is lower than the current stage's. So after the fee is
   paid, the application can be sent back only to FEE's successors, never to DOCUMENTS. This keeps a money stage
   from being done twice. Breaking the rule → 400 `SEND_BACK_PAST_BARRIER`.
8. **Reject.** `reject(ref, expectedStage, reason)` ends the application. Rules:
   - It needs the **current** stage's permission.
   - `reason` is required (legacy: required, `MemberLoanController` `@RequestParam rejectionReason`).
   - Allowed while `status` is `IN_PROGRESS` or `APPROVED`. Never after DISBURSED (legacy group rule).
   - The result is `stage_status = FAILED`, `status = REJECTED`, and the module stores the reason in
     `rejection_reason`.

   A failed tele-verification or shop verification is a rejection, as legacy counts "Televerification Failed" and
   "Shop Verification Failed" as rejected (`LoanApplicationServiceImpl.java:418-419`). The module calls `reject`
   with the failing stage as `expectedStage`.
9. **Terminal states.** `REJECTED` and `DISBURSED` accept no further command; any command → 400
   `APPLICATION_CLOSED`. A rejected application is not reopened. The customer applies again (F5 suggestion).
10. **Stale screens.** `sendBack` and `reject` carry `expectedStage`. If the locked row's `current_stage` differs
    → 409 `CONFLICT` ("the application has moved on"). `complete` carries `stageCode`, which plays the same role:
    a mismatch → 409.
11. **Permission and scope.** For every command the engine:
    - (a) reads the stage's `permission_code`; the user lacks it → 403 `FORBIDDEN`.
    - (b) gets `DataScopes.filter(code)` and checks the application's `branchId` with `ScopeFilter.assertBranch`.
      With scope `OWN` it also requires `assignedUserId = CurrentUser.userId`.
    - Out of scope → 403 `FORBIDDEN`.

    The acting user always comes from `CurrentUsers.require()` (CLAUDE.md rule 4). The loan type always comes from
    `CurrentUser.loanType()`, never from the request.
12. **One writer.** Only `StageEngine` calls `StageSubjectPort.apply(...)`. An ArchUnit rule fails the build if
    any other class calls it. The module's own code must not write `current_stage`, `stage_status` or `status`
    except from inside its `apply` implementation (checked by review; Assumption 6).
13. **History.** Every command writes exactly one `sn_core.stage_event` row in the same transaction. The row holds
    the kind, the from and to stage and status, the application status after the change, who, when (injected
    clock), the remarks or reason, and the request id. `seq` runs 1, 2, 3… per application with no gaps. Rows are
    **insert-only**: the app's database user gets only `SELECT, INSERT` on the table (decision A2 pattern).
14. **Events (A4).** After the row is written, the engine publishes
    `StageMoved(loanType, applicationId, eventId, kind, fromStage, fromStatus, toStage, toStatus, applicationStatus)`
    as a Spring application event inside the transaction. `StageAuditListener` (`@EventListener`, same
    transaction) writes `audit_log` with `action = STAGE`, `schema_name` = the module's schema, the application
    table and id, and before/after JSON of the three state fields. No outbox row is written: no notification is
    defined yet (open question 4).
15. **Locking.** Each command loads the application through `StageSubjectPort.lock(id)` (`SELECT … FOR UPDATE` in
    the module). Two users acting at once are serialised. The second sees the new state and gets 409 per rule 10.
16. **Remarks** are optional on complete. Remarks and reason are trimmed and limited to 500 characters. Reason is
    required (non-blank) on send back and reject.
17. **Inactive stages** are skipped when finding the next stage. A send-back target must be active. An application
    already sitting in a stage that is later made inactive can still be completed or rejected in that stage (edge
    cases).

## 3. Legacy behaviour (reference)

`J` = `be-main/src/main/java/sreenidhi/microfinanceSystem`, `JG` = `be-gl/src/main/java/sreenidhi/microfinanceSystem`,
`F` = `fe-main/src`. Group rules are **untested in legacy**.

| # | Rule as the legacy app does it | Legacy code (`file:line`) | Kept? |
|---|---|---|---|
| 1 | Business stage and status are free text on the application: `currentStage` ("Document Verification", "Televerification", …), `stageStatus` ("Pending", "Approved", "Rejected", "Completed", "Pending Payment") | `J/model/LoanApplication.java:66,69` | Changed: stage codes from `sn_core.stage`, fixed status values (rule 3) |
| 2 | Submitting an application sets stage "Document Verification" / "Pending" (APPLY is done on submit) | `J/service/impl/LoanApplicationServiceImpl.java:126-127` | Yes: `start` goes to the stage after APPLY (rule 4) |
| 3 | One generic update writes any stage and status given by the caller, with no check | `J/service/impl/LoanApplicationServiceImpl.java:305-314` | No: the engine computes the next stage (rule 5) |
| 4 | Tele-verification, shop verification and disbursement take the **next stage and status from the request DTO** | `J/service/impl/TeleverificationServiceImpl.java:72-75`; `J/service/impl/ShopVerificationServiceImpl.java:134-137`; `J/service/impl/DisbursementServiceImpl.java:105-108` | No: never from the request (rule 5) |
| 5 | The screen decides the next stage: tele pass → "Processing Fee" / "Pending Payment"; fail → "Application Submission" / "Televerification Failed" | `F/pages/Televerification.jsx:484-492` | Order kept as the stage list; a fail becomes `reject` (rule 8) |
| 6 | Shop verification pass → "Disbursement" / "Pending"; fail → "Application Submission" / "Shop Verification Failed" | `F/pages/ShopVerification.jsx:237-245` | Same as row 5 |
| 7 | Disbursement ends with stage "Disbursement" / "Completed" | `F/pages/Disbursement.jsx:277-278` | Yes: last stage DONE, status DISBURSED (rule 5) |
| 8 | Document verification "Approved" moves to "Televerification" / "Pending" only when the current stage is "Document Verification"; "Rejected" sets the status and the reason at any stage | `J/service/impl/DocumentVerificationServiceImpl.java:71-82` | Yes, and the stage check now applies to every command (rule 10) |
| 9 | Processing fee "Processing Fee Paid" moves to "Shop Verification" / "Pending"; any other value just stores it as the status | `J/service/impl/ProcessingFeeServiceImpl.java:159-174` | Move kept (rule 5); no free-text statuses |
| 10 | "Rejected", "Televerification Failed" and "Shop Verification Failed" all count as rejected | `J/service/impl/LoanApplicationServiceImpl.java:418-419`; `J/repository/LoanApplicationRepository.java:85` | Yes: one `REJECTED` status (rule 8) |
| 11 | Group stages `APPLY, DOC_PENDING, DOC_VERIFIED, TELE_PENDING, TELE_VERIFIED, FEE_PAID, DISBURSED` | `JG/serviceimpl/groupLoans/MemberLoanServiceImpl.java:310-317` | Mapped to the stage codes (T-07 §3 row 26) |
| 12 | Group documents verified → DOC_VERIFIED, else DOC_PENDING | `JG/serviceimpl/groupLoans/LoanDocumentServiceImpl.java:165,173` | As complete / stay PENDING |
| 13 | Group tele: verified → TELE_VERIFIED; failed → status REJECTED; no answer → back to TELE_PENDING (unlimited attempts) | `JG/serviceimpl/groupLoans/LoanTeleverificationServiceImpl.java:126,135-136,141` | Pass/fail kept (complete / reject); attempts stay in T-43 |
| 14 | Group fee paid → FEE_PAID; disbursed → DISBURSED and loan ACTIVE | `JG/serviceimpl/groupLoans/LoanProcessingFeeServiceImpl.java:100`; `JG/serviceimpl/groupLoans/LoanDisbursementServiceImpl.java:106-107` | Yes (complete; loan account by T-44) |
| 15 | Group reject: only while APPLIED, never after DISBURSED; reason required; stores who closed it and when | `JG/serviceimpl/groupLoans/MemberLoanServiceImpl.java:401-428`; `JG/controller/groupLoans/MemberLoanController.java:90-95` | Yes (rules 8, 9); who and when go to `stage_event` |
| 16 | Group reject has its own action `reject-member-loan-application` | `J/config/AdminInitializer.java:220,303` | Changed: the current stage's permission (rule 8; open question 2) |
| 17 | Business stage endpoints guarded by role names, some not at all (`DocumentVerificationController`, `TeleverificationController`, `ShopVerificationController`, `DisbursementController` have no `@PreAuthorize`) | `J/controller/ProcessingFeeController.java:28,56`; `J/controller/DocumentVerificationController.java:33` | No: a permission per stage (rule 11) |
| 18 | No stage history; only `updatedAt` on the application | `J/service/impl/LoanApplicationServiceImpl.java:313` | No: `stage_event` (rule 13) |
| 19 | No send-back: a fail goes to "Application Submission" with a failed status, which is final | `F/pages/Televerification.jsx:491-492` | Changed: real send-back (rule 6) |

## 4. Differs from legacy

| # | Legacy | New | Why (issue / decision) |
|---|---|---|---|
| 1 | Next stage sent by the screen | Engine computes it from the stage list | Any client could jump an application to Disbursement; architecture §7 |
| 2 | Free-text stage names, different in business and group | One code list per loan type in `sn_core.stage` | architecture §7; T-07 rule 12 |
| 3 | No check on most stage endpoints; role names elsewhere | Permission per stage plus branch/own scope | CLAUDE.md rule 5; T-03 |
| 4 | No history | Insert-only `stage_event`, plus `audit_log` and a `StageMoved` event | features E7; decisions A2, A4 |
| 5 | No send-back; a failed check is final | Send-back to an earlier stage with a reason, but not past a money stage | features E7; F5 suggestion |
| 6 | Group reject has its own action; business reject is the document stage's | Reject with the current stage's permission, both loan types | One rule for both types (rule 8) |
| 7 | APPROVED not used for business; group uses APPLIED | `APPROVED` once every check before disbursement has passed | Lets T-19 and reports list loans waiting for money (Assumption 4) |
| 8 | `stage_event` per loan schema in `database.md` | `sn_core.stage_event` with `loan_type` + `application_id`, no FK | `core` owns only `sn_core` (architecture §4); the engine is in `core` (Assumption 2, open question 1) |

## 5. Database

| Schema.table | New/Changed | Columns / notes |
|---|---|---|
| `sn_core.stage` | Changed | + `send_back_barrier TINYINT(1) NOT NULL DEFAULT 0` (1 for FEE, DISBURSEMENT); `permission_code` filled and made `NOT NULL`; CHECK on `loan_type` |
| `sn_core.stage_event` | New | One row per engine command; insert-only for the app user |
| `sn_core.permission` | Changed (data) | 8 rows (section "Action seeds") |
| `sn_core.role_permission` | Changed (data) | `ADMIN` × the 8 new codes, scope `ALL` |

Version: V1–V11 are taken by the approved and drafted specs T-00 … T-25 (none merged), so this ticket is **V12**.
List `backend/src/main/resources/db/migration/` at build time and renumber if needed.

> CHANGED at review (owner, 2026-12-08): built as V12, renumbered to **V4** (`V4__T-47_stage_engine.sql`) because
> develop had only V1–V3 and Flyway runs in order; the tracker reservations of the later tickets moved up by one.

```sql
-- backend/src/main/resources/db/migration/V12__T-47_stage_engine.sql
-- T-47: stage permissions and send-back barriers on sn_core.stage; insert-only stage history; pipeline catalogue rows.
-- created_by = 1 (system user, T-07).

SET @now = CURRENT_TIMESTAMP(3);

-- ------------------------------------------------------------------ catalogue (T-03 rule 1: mirrors PipelinePermissions)
INSERT INTO sn_core.permission (code, kind, parent_id, label, loan_type, sort_order, scope_applies, created_at, created_by) VALUES
 ('pipeline.stage.view',             'API', NULL, 'Read the stage list',                      'BOTH',     600, 0, @now, 1),
 ('pipeline.history.view',           'API', NULL, 'Read an application''s stage history',      'BOTH',     605, 1, @now, 1),
 ('pipeline.apply.act',              'API', NULL, 'Act on stage: Application',                'BOTH',     610, 1, @now, 1),
 ('pipeline.documents.act',          'API', NULL, 'Act on stage: Document verification',      'BOTH',     620, 1, @now, 1),
 ('pipeline.tele_verification.act',  'API', NULL, 'Act on stage: Tele-verification',          'BOTH',     630, 1, @now, 1),
 ('pipeline.fee.act',                'API', NULL, 'Act on stage: Processing fee',             'BOTH',     640, 1, @now, 1),
 ('pipeline.shop_verification.act',  'API', NULL, 'Act on stage: Shop verification',          'BUSINESS', 650, 1, @now, 1),
 ('pipeline.disbursement.act',       'API', NULL, 'Act on stage: Disbursement',               'BOTH',     660, 1, @now, 1);

INSERT INTO sn_core.role_permission (role_id, permission_id, scope, created_at, created_by)
SELECT r.id, p.id, 'ALL', @now, 1 FROM sn_core.roles r JOIN sn_core.permission p
 WHERE r.code = 'ADMIN' AND p.code IN ('pipeline.stage.view', 'pipeline.history.view', 'pipeline.apply.act',
       'pipeline.documents.act', 'pipeline.tele_verification.act', 'pipeline.fee.act',
       'pipeline.shop_verification.act', 'pipeline.disbursement.act');

-- ------------------------------------------------------------------ stage: permission per stage, barrier
ALTER TABLE sn_core.stage
    ADD COLUMN send_back_barrier TINYINT(1) NOT NULL DEFAULT 0 AFTER sort_order;

UPDATE sn_core.stage
   SET permission_code = CONCAT('pipeline.', LOWER(code), '.act'),
       send_back_barrier = CASE WHEN code IN ('FEE', 'DISBURSEMENT') THEN 1 ELSE 0 END,
       updated_at = @now, updated_by = 1;

ALTER TABLE sn_core.stage
    MODIFY permission_code VARCHAR(80) NOT NULL,
    ADD CONSTRAINT ck_stage_loan_type CHECK (loan_type IN ('BUSINESS', 'GROUP')),
    ADD CONSTRAINT fk_stage_permission FOREIGN KEY (permission_code) REFERENCES sn_core.permission (code);

-- ------------------------------------------------------------------ history (insert-only for sn_app; grant in infra/mysql-init)
CREATE TABLE sn_core.stage_event (
    id                 BIGINT       NOT NULL AUTO_INCREMENT,
    loan_type          VARCHAR(30)  NOT NULL,                  -- BUSINESS, GROUP
    application_id     BIGINT       NOT NULL,                  -- sn_business.loan_application.id / sn_group.member_loan_application.id; no FK (cross-schema)
    seq                INT          NOT NULL,                  -- 1, 2, 3 … per application
    kind               VARCHAR(20)  NOT NULL,                  -- START, COMPLETE, SEND_BACK, REJECT
    from_stage         VARCHAR(30)  NULL,                      -- NULL only for START
    from_status        VARCHAR(20)  NULL,
    to_stage           VARCHAR(30)  NOT NULL,
    to_status          VARCHAR(20)  NOT NULL,                  -- PENDING, SENT_BACK, DONE, FAILED
    application_status VARCHAR(20)  NOT NULL,                  -- IN_PROGRESS, APPROVED, REJECTED, DISBURSED (after the event)
    at                 DATETIME(3)  NOT NULL,
    by_user_id         BIGINT       NOT NULL,                  -- users.id, from CurrentUser
    remarks            VARCHAR(500) NULL,                      -- required for SEND_BACK and REJECT (service rule)
    request_id         VARCHAR(64)  NULL,
    created_at DATETIME(3) NOT NULL, created_by BIGINT NOT NULL, updated_at DATETIME(3) NULL, updated_by BIGINT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_stage_event_seq (loan_type, application_id, seq),
    KEY ix_stage_event_stage (loan_type, to_stage, at),
    KEY ix_stage_event_user (by_user_id, at),
    CONSTRAINT ck_stage_event_loan_type CHECK (loan_type IN ('BUSINESS', 'GROUP')),
    CONSTRAINT ck_stage_event_kind      CHECK (kind IN ('START', 'COMPLETE', 'SEND_BACK', 'REJECT')),
    CONSTRAINT ck_stage_event_to_status CHECK (to_status IN ('PENDING', 'SENT_BACK', 'DONE', 'FAILED')),
    CONSTRAINT ck_stage_event_app_status CHECK (application_status IN ('IN_PROGRESS', 'APPROVED', 'REJECTED', 'DISBURSED'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
```

`permission.code` is unique (T-07 `uk_permission_code`), so the FK on `stage.permission_code` is valid.

**Grants** (server set-up, as T-07 §2a A2): `infra/mysql-init/01-schemas.sql` gives `sn_app` only
`SELECT, INSERT` on `sn_core.stage_event`, the same as `audit_log`. T-28 repeats it on Azure (noted in
`KNOWN_GAPS.md` until T-28 is specced).

> CHANGED during build: grants are applied by `AppGrantsFlywayCallback` (the T-07 Option A mechanism), not
> `01-schemas.sql`; `stage_event` is in its insert-only list next to `audit_log`. Same privilege as specified.

**Action seeds** (`sn_core.permission`, `role_permission`): the 8 rows above, all granted to `ADMIN` with scope
`ALL` (T-03 rule 14). Other roles get them on the Roles screen (T-24). Parents are NULL. T-19 may re-parent them
under its screen in its own migration (Assumption 5).

**Data from legacy** (input for T-46 / T-14; nothing is copied here). Legacy `(currentStage, stageStatus)` maps to
the new state:

| Legacy business | New `current_stage` / `stage_status` / `status` |
|---|---|
| Document Verification / Pending | DOCUMENTS / PENDING / IN_PROGRESS |
| Televerification / Pending | TELE_VERIFICATION / PENDING / IN_PROGRESS |
| Processing Fee / Pending Payment | FEE / PENDING / IN_PROGRESS |
| Shop Verification / Pending | SHOP_VERIFICATION / PENDING / IN_PROGRESS |
| Disbursement / Pending | DISBURSEMENT / PENDING / APPROVED |
| Disbursement / Completed | DISBURSEMENT / DONE / DISBURSED |
| any / Rejected, Televerification Failed, Shop Verification Failed | stage before the fail / FAILED / REJECTED |

Group: DOC_PENDING → DOCUMENTS/PENDING; DOC_VERIFIED, TELE_PENDING → TELE_VERIFICATION/PENDING; TELE_VERIFIED →
FEE/PENDING; FEE_PAID → DISBURSEMENT/PENDING/APPROVED; DISBURSED → DISBURSEMENT/DONE/DISBURSED; loan status
REJECTED → FAILED/REJECTED.

Migrated applications get **one** `stage_event` row, kind `START`, `remarks = 'migrated from legacy'`, by the
system user, at the legacy `updated_at`. No history is invented. Check: the count of applications per
(stage, status) in legacy equals the count per mapped state in the new tables.

## 6. Domain / DTOs

| Class | Package | New/Changed | Fields |
|---|---|---|---|
| `Stage` | `core.pipeline.domain` | Changed (T-07) | + `boolean sendBackBarrier`; `permissionCode` non-null |
| `StageRepository` | `core.pipeline.domain` | New/Changed | `List<Stage> findByLoanTypeOrderBySortOrderAsc(LoanType)` (CHANGED during build: `Asc` suffix); `Optional<Stage> findByLoanTypeAndCode(LoanType, String)` |
| `StageEvent` | `core.pipeline.domain` | New | one field per column; extends `AuditedEntity`; enums `StageEventKind` (START, COMPLETE, SEND_BACK, REJECT), `StageStatus` (PENDING, SENT_BACK, DONE, FAILED), `ApplicationStatus` (IN_PROGRESS, APPROVED, REJECTED, DISBURSED) as `@Enumerated(STRING)` |
| `StageEventRepository` | `core.pipeline.domain` | New | `findByLoanTypeAndApplicationIdOrderBySeqAsc` (CHANGED during build: `Asc` suffix); `Optional<Integer> maxSeq(LoanType, Long applicationId)`; no update or delete methods |
| `StageStatus`, `ApplicationStatus`, `StageEventKind` | `core.pipeline` (public API) | New | enums above; T-34/T-43 entities use them for their columns |
| `StageRef` | `core.pipeline` | New | `record(LoanType loanType, Long applicationId)` |
| `StageState` | `core.pipeline` | New | `record(String currentStage, StageStatus stageStatus, ApplicationStatus status, Long branchId, Long assignedUserId)` (`currentStage` null before `start`) |
| `StageChange` | `core.pipeline` | New | `record(String currentStage, StageStatus stageStatus, ApplicationStatus status, String rejectionReason /* REJECT only */)` |
| `StageSubjectPort` | `core.pipeline` (SPI) | New | `LoanType loanType()`; `String schemaName()`, `String tableName()` (for `audit_log`); `Optional<StageState> lock(Long applicationId)` (row lock); `Optional<StageState> find(Long applicationId)` (no lock); `void apply(Long applicationId, StageChange change)`. Implemented by T-34 (`business`) and T-43 (`group`); `core` finds them as Spring beans, one per loan type, checked at start-up only when present |
| `StageEngine` | `core.pipeline` | New | `StageView start(StageRef)`; `StageView complete(StageRef, String stageCode, String remarks)`; `StageView sendBack(StageRef, String expectedStage, String toStage, String reason)`; `StageView reject(StageRef, String expectedStage, String reason)`. All `@Transactional(propagation = REQUIRED)` |
| `StageList` | `core.pipeline` | New | `List<StageInfo> active(LoanType)`; `Optional<StageInfo> next(LoanType, String code)`; `boolean isLast(...)`; validates rule 1 at start-up (`@EventListener(ApplicationReadyEvent)` → fails fast) |
| `StageMoved` | `core.pipeline` | New | `record(LoanType loanType, Long applicationId, Long eventId, StageEventKind kind, String fromStage, StageStatus fromStatus, ApplicationStatus fromApplicationStatus, String toStage, StageStatus toStatus, ApplicationStatus applicationStatus)` — **CHANGED at review:** + `fromApplicationStatus`, so the audit before-JSON (rule 14) uses the locked row's status |
| `StageAuditListener` | `core.pipeline` | New | `@EventListener` on `StageMoved` → `AuditLogService.record(...)` with `AuditAction.STAGE` |
| `PipelinePermissions` | `core.pipeline` | New | the 8 codes as `@PermissionDef` constants (T-03 rule 1), matching the seed |
| `StageInfo` | `core.pipeline.api` | New | `record(String code, String name, int sortOrder, boolean sendBackBarrier, String permissionCode)` |
| `StageView` | `core.pipeline.api` | New | `record(Long applicationId, String currentStage, StageStatus stageStatus, ApplicationStatus status)` |
| `StageEventView` | `core.pipeline.api` | New | `record(int seq, StageEventKind kind, String fromStage, StageStatus fromStatus, String toStage, StageStatus toStatus, ApplicationStatus applicationStatus, OffsetDateTime at, Long byUserId, String byUserName, String remarks)` |
| `SendBackRequest` | `core.pipeline.api` | New | `record(@NotBlank String expectedStage, @NotBlank String toStage, @NotBlank @Size(max = 500) String reason)` |
| `RejectRequest` | `core.pipeline.api` | New | `record(@NotBlank String expectedStage, @NotBlank @Size(max = 500) String reason)` |
| `PipelineController` | `core.pipeline.api` | New | section 7 |
| ArchUnit rule `onlyStageEngineAppliesStageChanges` | test | New | no class other than `StageEngine` calls `StageSubjectPort.apply` |

`AuditAction.STAGE` already exists (T-07 rule 10).

## 7. Endpoints

The four commands are **service calls** used by the loan modules' stage endpoints (T-34, T-43). Only send back,
reject and two reads are generic HTTP endpoints, because they have no stage form.

| Method | Path | Action (`hasAuthority`) | Request | Response | Errors |
|---|---|---|---|---|---|
| GET | `/api/pipeline/stages` | `pipeline.stage.view` | — | `StageInfo[]`, active stages of the user's workspace in order | 401, 403 |
| GET | `/api/pipeline/applications/{id}/history` | `pipeline.history.view` | — | `StageEventView[]` ordered by `seq` | 401, 403 (scope), 404 |
| POST | `/api/pipeline/applications/{id}/send-back` | `hasAnyAuthority` over the 6 `pipeline.*.act` codes; the engine then checks the **current** stage's code (rule 11) | `SendBackRequest` | `StageView` | 400 `VALIDATION_FAILED`, `STAGE_NOT_EARLIER`, `STAGE_UNKNOWN`, `SEND_BACK_PAST_BARRIER`, `APPLICATION_CLOSED`; 401; 403; 404; 409 `CONFLICT` |
| POST | `/api/pipeline/applications/{id}/reject` | same as send-back | `RejectRequest` | `StageView` | 400 `VALIDATION_FAILED`, `APPLICATION_CLOSED`; 401; 403; 404; 409 `CONFLICT` |

The loan type is `CurrentUser.loanType()`. `{id}` is the application id in that workspace's module. If no
`StageSubjectPort` is registered for the workspace (before T-34/T-43 are built), the two application endpoints
return 404 `NOT_FOUND`. The acting user comes from the security context, never from the payload. History of an
application outside the user's scope (rule 11 with `pipeline.history.view`) → 403.

## 8. Service logic

Common to every command, in one transaction (`REQUIRED`: joins the module's transaction when called from T-34/T-43):

1. `u = CurrentUsers.require()`. `port = ports.get(ref.loanType())` else `NotFoundException("application", id)`.
2. `state = port.lock(id)` else `NotFoundException`. Terminal (`REJECTED`, `DISBURSED`) →
   `RuleViolationException("APPLICATION_CLOSED")`.
3. `stage = stageList.get(loanType, state.currentStage)` (for `start`: APPLY). `code = stage.permissionCode`.
4. `u.hasAction(code)` else `ForbiddenException`. `f = DataScopes.filter(code)`; `f.assertBranch(state.branchId)`.
   If `f.isOwn()` and `!u.userId().equals(state.assignedUserId)` → `ForbiddenException`.
5. Compute `StageChange` (below), `port.apply(id, change)`.
6. `seq = stageEventRepository.maxSeq(loanType, id).orElse(0) + 1`. Insert `stage_event` with `at = clock`,
   `by_user_id = u.userId()`, `request_id = MDC.requestId`. The unique key on `seq` is a second guard against
   races: a clash becomes 409.
7. Publish `StageMoved`. `StageAuditListener` writes `audit_log`. Return `StageView`.

| Command | Preconditions (else) | Change |
|---|---|---|
| `start(ref)` | `state.currentStage == null` (409); permission of APPLY | `current = next(APPLY)`, `PENDING`, `IN_PROGRESS`; event `START`, from `APPLY`/null |
| `complete(ref, code, remarks)` | `state.currentStage == code` (409); `stageStatus ∈ {PENDING, SENT_BACK}` (409) | if `next(code)` exists: `current = next`, `PENDING`, status = `isLast(next) ? APPROVED : IN_PROGRESS`; else `DONE`, `DISBURSED`. Event `COMPLETE` |
| `sendBack(ref, expected, to, reason)` | `currentStage == expected` (409); `to` an active stage of the loan type (`STAGE_UNKNOWN`); `sortOrder(to) < sortOrder(current)` (`STAGE_NOT_EARLIER`); rule 7 (`SEND_BACK_PAST_BARRIER`); reason non-blank | `current = to`, `SENT_BACK`, `IN_PROGRESS`. Event `SEND_BACK`, remarks = reason |
| `reject(ref, expected, reason)` | `currentStage == expected` (409); reason non-blank | stage unchanged, `FAILED`, `REJECTED`, `rejectionReason = reason`. Event `REJECT` |

`complete` from `DISBURSEMENT` is the only path to `DISBURSED`. The calling module (T-35/T-44) must create the loan
account through the ledger in the **same** transaction, so a failed disbursement rolls the stage back too.

Reads: `stages()` → `stageList.active(u.loanType())`. `history(id)` → `port.find(id)` (404), scope check with
`pipeline.history.view` as step 4, then the events with `byUserName` from `users` (`first_name last_name`).

## 9. Screens

N/A. The engine has no screen of its own. The Loan Pipeline screen (T-19) shows a tab per stage from
`GET /api/pipeline/stages`, the history panel from `/history`, and the Send back / Reject dialogs that call the two
POST endpoints. The stage forms are T-34/T-43. No frontend file changes in this ticket, so no Playwright test
(Assumption 7).

| Item | Detail |
|---|---|
| Screen | N/A — T-19 |
| Route + required action | N/A |
| Menu entry | N/A |
| Replaces legacy screens | none directly; prepares `F/pages/Televerification.jsx`, `ShopVerification.jsx`, `Disbursement.jsx` stage moves for T-19 |

## 10. Edge cases

- Two users complete the same stage at once: the second waits on the row lock, then sees `currentStage` changed →
  409. Exactly one `stage_event` row is written.
- `complete` called by a module for a stage that is not current → 409, and the module's transaction rolls back
  (its form row too).
- Send back to the current stage or a later one → 400 `STAGE_NOT_EARLIER`. Send back to a stage of the other loan
  type (e.g. SHOP_VERIFICATION on group) or an inactive one → 400 `STAGE_UNKNOWN`.
- Application at DISBURSEMENT (status APPROVED), send back to SHOP_VERIFICATION: FEE is a barrier with a lower
  order → target 50 ≥ 40 is allowed. Send back to TELE_VERIFICATION (30 < 40) → 400 `SEND_BACK_PAST_BARRIER`.
  Status goes back to `IN_PROGRESS`.
- Application at FEE (fee not yet paid), send back to DOCUMENTS: FEE is not behind the application (its order is
  not lower than the current one) → allowed.
- Reject at DISBURSEMENT after the fee was paid: allowed. The fee refund is **not** handled here (open question 5).
- A stage made inactive while applications sit in it: they can still be completed (`next` skips inactive stages),
  sent back or rejected. It is no longer offered as a send-back target or as a tab.
- A user holding `pipeline.fee.act` with scope `OWN` on an application assigned to someone else → 403. With
  `BRANCH` on another branch → 403.
- A user in the GROUP workspace posting a business application id: the group port looks the id up in `sn_group` →
  404 (or a different group application; scope still applies). Ids are never matched across schemas.
- `reason` of 501 characters or blank → 400 `VALIDATION_FAILED`.
- No port registered for the workspace (before T-34/T-43) → 404 on application endpoints; `/stages` still works.
- A migration that leaves a loan type without APPLY first or DISBURSEMENT last → the app fails to start (rule 1).

## 11. Tests

Tests use a **test-only** `StageSubjectPort` (`InMemoryStageSubjectPort`, in `src/test`, one bean per loan type)
holding application state in a map, with `lock` backed by a `ReentrantLock` per id. No test table in `sn_business`
or `sn_group` is needed.

**Backend unit**
| ID | Class/method | Given / When / Then |
|---|---|---|
| U1 | `StageList.next` | business list → next(APPLY)=DOCUMENTS … next(SHOP_VERIFICATION)=DISBURSEMENT, next(DISBURSEMENT) empty; group next(FEE)=DISBURSEMENT |
| U2 | `StageList.next` with TELE_VERIFICATION inactive | next(DOCUMENTS)=FEE |
| U3 | `StageList` validation | list not starting with APPLY, or not ending with DISBURSEMENT → `IllegalStateException` |
| U4 | `StageEngine.sendBack` barrier | at DISBURSEMENT: to SHOP_VERIFICATION ok; to FEE ok; to TELE_VERIFICATION → `SEND_BACK_PAST_BARRIER`; at FEE: to DOCUMENTS ok |
| U5 | `StageEngine.complete` status | completing SHOP_VERIFICATION (business) or FEE (group) → status APPROVED; completing DISBURSEMENT → DONE / DISBURSED |
| U6 | `PipelinePermissions` | stage seed `permission_code` equals `pipeline.<lower(code)>.act` for every row (reads the seed list) |

**Backend integration (Testcontainers)**: including a 403 per endpoint for a user without the action
| ID | Call | User/action | Expected |
|---|---|---|---|
| I1 | Flyway V12 on an empty server | — | `stage.permission_code` NOT NULL and equals the code rule; FEE and DISBURSEMENT barrier 1, others 0; 8 permission rows; ADMIN holds all 8 with ALL; catalogue/code test (T-03 I2) passes |
| I2 | `start` → `complete` ×4 → … → DISBURSED (business) | user with all act codes, BRANCH on the app's branch | 6 `stage_event` rows (1 START + 5 COMPLETE), `seq` 1..6, states as rule 4/5; 6 `audit_log` rows action STAGE; port state DISBURSEMENT/DONE/DISBURSED |
| I3 | Same flow, group | group workspace user | no SHOP_VERIFICATION step; 5 events (1 START + 4 COMPLETE); ends DISBURSED |
| I4 | `complete(DOCUMENTS)` | user without `pipeline.documents.act` | 403; no event, state unchanged |
| I5 | `complete` | `pipeline.documents.act` BRANCH, app in another branch | 403 |
| I6 | `complete` | `pipeline.documents.act` OWN, `assignedUserId` = other user | 403; same user → ok |
| I7 | `POST /send-back {expectedStage: TELE_VERIFICATION, toStage: DOCUMENTS, reason}` | `pipeline.tele_verification.act` | 200 DOCUMENTS / SENT_BACK / IN_PROGRESS; then `complete(DOCUMENTS)` → TELE_VERIFICATION / PENDING |
| I8 | `POST /send-back` with `expectedStage` stale | as I7 | 409 `CONFLICT`; no event |
| I9 | `POST /reject {expectedStage, reason}` | current stage's code | 200 FAILED / REJECTED; port got `rejectionReason`; then `POST /send-back` → 400 `APPLICATION_CLOSED`; `complete` → 400 |
| I10 | `POST /reject` | holds only `pipeline.fee.act`, app at DOCUMENTS | 403 (passes `hasAnyAuthority`, fails the stage check) |
| I11 | `POST /send-back`, `POST /reject` | logged in, no `pipeline.*.act` | 403 each; no login → 401 each |
| I12 | `GET /api/pipeline/stages` | business user with `pipeline.stage.view` / without | 6 rows in order / 403; group user → 5 rows; no login → 401 |
| I13 | `GET /history` | with `pipeline.history.view` BRANCH in branch / other branch / without code | ordered events with `byUserName` / 403 / 403; unknown id → 404 |
| I14 | Two threads `complete(DOCUMENTS)` on one app | two users, each with `pipeline.documents.act` and `pipeline.tele_verification.act` (CHANGED at review: without the second code the loser gets 403 by rule 11, which runs before rule 10) | one 200, one 409; exactly one new event |
| I15 | Connect as `sn_app`: `UPDATE sn_core.stage_event …`, `DELETE FROM sn_core.stage_event` | — | both fail with a privilege error; `INSERT` works |
| I16 | No port for GROUP registered (test profile with business port only), `POST /reject` in GROUP | group user with code | 404 |
| I17 | Module rollback: `complete` inside a transaction that then throws | — | no `stage_event`, no `audit_log`, state unchanged |
| I18 | ArchUnit `onlyStageEngineAppliesStageChanges`, and T-03 rule 5 check on `PipelineController` | — | pass |


**Playwright (`frontend/e2e/T-47-*.spec.ts`)**
N/A — no frontend change (section 9). T-19 tests the dialogs and history panel end to end.

**Manual** (only what can't be automated)
| ID | Steps | Expected |
|---|---|---|
| M1 | None | — |

## 12. Rollback

Code: revert the PR. DB (Flyway has no undo; run by hand on a copy first):

```sql
DROP TABLE IF EXISTS sn_core.stage_event;
ALTER TABLE sn_core.stage DROP FOREIGN KEY fk_stage_permission, DROP CHECK ck_stage_loan_type,
    DROP COLUMN send_back_barrier, MODIFY permission_code VARCHAR(80) NULL;
UPDATE sn_core.stage SET permission_code = NULL;
DELETE rp FROM sn_core.role_permission rp JOIN sn_core.permission p ON p.id = rp.permission_id
 WHERE p.code LIKE 'pipeline.%';
DELETE FROM sn_core.permission WHERE code LIKE 'pipeline.%';
DELETE FROM sn_core.flyway_schema_history WHERE version = '12';
```

Data impact: none before T-34/T-43 exist (no applications). After them, dropping `stage_event` loses the stage
history. Do not roll back once applications exist.

## 13. Docs to update (docs-sync)
- [ ] `docs/base/database.md`: `stage.send_back_barrier`, `permission_code` NOT NULL; `stage_event` moves to
  `sn_core` with `loan_type`, `seq`, `kind`, `from_stage`/`to_stage`, `application_status`; remove the per-schema
  `stage_event` rows; `loan_application.stage_status` values PENDING, SENT_BACK, DONE, FAILED; status values without
  WITHDRAWN until open question 3 is answered
- [ ] `docs/base/api.md`: the 4 `/api/pipeline` endpoints
- [ ] `docs/base/screens.md`: N/A
- [ ] `docs/architecture.md` §7: engine in `core` confirmed (remove "Proposed"); `StageSubjectPort`; send-back
  barrier; §5 `stage_event` in `sn_core`
- [ ] `docs/KNOWN_GAPS.md`: Azure grant for `stage_event` (T-28); fee refund on rejection after FEE (open question 5)

## 14. Assumptions

1. **Drafted against approved, unmerged specs.** T-07 and T-03 are APPROVED, not MERGED. As for T-01, T-23 and T-25,
   the spec builds on their approved text. The build waits for their merge (/build refuses otherwise).
2. **`stage_event` lives in `sn_core`**, keyed by `(loan_type, application_id)` without a FK. `database.md` drew it
   in each loan schema with a FK to the application. But `core` owns only `sn_core` (architecture §4), and the
   application tables do not exist until T-34/T-43. `audit_log` already follows the same FK-less pattern.
3. **APPLY is done on submit** (legacy row 2). There is no draft application stage. APPLY is still a stage, so a
   send-back to APPLY lets the applicant's data be corrected with `pipeline.apply.act`.
4. **`APPROVED` means "every check passed, waiting for disbursement"**. It is set when the application enters the
   last stage. The vocabulary is `database.md`'s. Legacy business has no such status.
5. **Catalogue codes are `API` kind with no parent.** The Pipeline screen and its menu entry are T-19, which may
   re-parent these codes under its screen code in its own migration (an `UPDATE` on data, not an edit of V12).
6. **Rule 12 is half enforced by a test.** ArchUnit can stop other classes calling `port.apply`, but it cannot
   stop a module's repository from writing the three columns. T-34/T-43 specs must repeat the rule, and the
   reviewer agent checks it.
7. **No frontend in this ticket**, so no Playwright test: the screen, dialogs and stage-form registry belong to
   T-19. CLAUDE.md rule 10 applies to FE changes, and there are none.
8. **Barrier stages FEE and DISBURSEMENT** are the stages whose completion moves money (fee charge and receipt;
   disbursement). The barrier is data, so a new money stage only needs its flag set.
9. **Migration V12** follows the drafted T-25 (V11). Renumber at build time if the order changes.

## 15. Open questions

1. **Where does `stage_event` live?** Suggestion: `sn_core` (this spec). Alternative: one table per loan schema with
   a real FK to the application (as `database.md` drew it). That needs each module to write its own history row
   through the port, so the engine no longer owns the history.
2. **Reject permission.** Suggestion: the current stage's `pipeline.<stage>.act` (this spec; one rule for both
   types). Alternative: a separate `pipeline.reject` code, as legacy group's `reject-member-loan-application`, so a
   verifier can move but not reject.
3. **Withdraw** (`WITHDRAWN` is in `database.md`): is "the customer withdrew" needed in release 1? Suggestion: no.
   Use reject with a reason. Add a `WITHDRAW` command later if reports need to tell them apart.
4. **Notifications on stage moves** (e.g. SMS to the customer on approval or rejection): none in legacy. Suggestion:
   none now. The `StageMoved` event is the hook, and an outbox listener can be added by a later ticket.
5. **Rejection after the fee is paid.** Should rejecting at SHOP_VERIFICATION or DISBURSEMENT refund the processing
   fee (a reversing charge through the ledger)? Suggestion: decide in T-34 (business) and T-43 (group). The engine
   only records the rejection. Logged in `KNOWN_GAPS.md`.
6. **Admin-editable stage list** (rename, turn off a stage such as tele-verification): suggestion: not in release 1.
   Changes go through Flyway, because a stage switched off while applications sit in it needs care (edge cases).
