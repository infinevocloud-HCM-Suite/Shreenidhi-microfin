# T-43 — Group application, documents, tele-verification with attempts

| Field | Value |
|---|---|
| Status | APPROVED |
| Phase | F3 (`docs/order-of-work.md`, F. Group loans) |
| Loan type | Group |
| Branch | `feature/T-43-group-application` (from `develop`; **start fresh**: the branch pushed on 2026-12-30 (`e5138f63`) is superseded by this spec, see §16) |
| PR | #… |
| Depends on | T-42 (MERGED), T-47 (MERGED), T-54 (MERGED), T-19 (MERGED), T-41 (MERGED), T-52 (MERGED, pattern reference) |
| Approved by / date | Owner, 2026-12-31 (first version approved 2026-12-30; revised after the review of 2026-12-31) |

## 1. Requirement
Group-loan staff create, edit/resubmit, list, inspect, document-verify and tele-verify member loan applications
from application up to the `FEE` stage, inside the core **Stage Engine** (`T-47`) and the **Loan Pipeline** screen
(`/app/pipeline`, `T-19`). Fee and disbursement follow in `T-44`.

The tables (`sn_group.member_loan_application`, `sn_group.loan_document`, `sn_group.tele_verification`) and the
`GROUP` rows in `sn_core.stage` (`APPLY`, `DOCUMENTS`, `TELE_VERIFICATION`, `FEE`, `DISBURSEMENT`) exist from
`T-54` (`V26`) and `T-07`/`T-47` (`V2`/`V4`). `T-43` builds:
- `GroupStageSubjectPort` (`StageSubjectPort` for `LoanType.GROUP`), the only writer of `current_stage`,
  `stage_status`, `status` and `rejection_reason` on `member_loan_application`;
- create, edit/resubmit, list, detail and file-link endpoints under `/api/group/applications`;
- document verification (`DOCUMENTS`) over `sn_group.loan_document`, backed by `sn_group.member_file` (T-41);
- tele-verification with attempts (`TELE_VERIFICATION`) over `sn_group.tele_verification`;
- the `loan-pipeline` menu item widened from `BUSINESS` to `BOTH` (planned in `T-19`);
- the group stage forms (Apply, Documents, Tele-verification) and the workspace switch inside `/app/pipeline`,
  with English and Kannada texts;
- the repository that closes `KNOWN_GAPS` 74 (`CentreService.removeMember` native SQL).

Users: field agents and branch staff (create and edit applications; `OWN`/`BRANCH` view), verifiers (documents,
tele-verification), branch managers and admins (full pipeline, send back, reject).

Out of scope: processing fee and disbursement (`T-44`), centre collection sheet (`T-53`), legacy copy (`T-14`).

## 2. Business rules
Money `BigDecimal` scale 2 `HALF_UP`; no interest is computed in this ticket (the quote is `T-09`'s
`GET /api/loans/quote`, the schedule is `T-44`'s); no ledger writes.

**Apply (`APPLY`)**
1. **Member eligibility.** `memberId` must exist in `sn_group.member` with `status = ACTIVE` (`MEMBER_NOT_ACTIVE`,
   409) and have a nominee in `sn_group.nominee` (`NOMINEE_REQUIRED`, 409). A `BLACKLISTED` member is simply not
   `ACTIVE` (T-41 rule 7).
2. **Centre eligibility.** The member must have an open membership (`centre_member.left_on IS NULL`) in a centre
   with `status = ACTIVE` (`MEMBER_NOT_IN_CENTRE` / `CENTRE_NOT_ACTIVE`, 409) that meets its minimum size
   (`CentreReadService.meetsMinMembers`, `CENTRE_BELOW_MIN_MEMBERS`, 409). `centreId` and `branchId` are taken from
   that membership, never from the request.
3. **Scope of the acting user (act permissions).** For `pipeline.apply.act`, `pipeline.documents.act` and
   `pipeline.tele_verification.act`: scope `ALL` → any branch; `BRANCH` → `branchId` in the user's branches;
   `OWN` → the user created the application **or** currently holds the member's centre
   (`CentreReadService.activeCentreIdsForAgent(userId)`), and on create the user must hold the centre. Checked by
   the service **before** any validation, so an unauthorised user gets `403` and nothing else (`StageEngine` repeats
   the branch check; it must never be the first place that refuses). Decided by the owner 2026-12-31.
4. **One open application per member.** At most one row in `IN_PROGRESS` or `APPROVED`
   (`OPEN_APPLICATION_EXISTS`, 409; also enforced by `uk_grp_app_in_progress_member`).
5. **Maximum active loans.** Count `sn_group.loan_account` with `borrower_id = memberId` and
   `status IN (ACTIVE, OVERDUE, NPA)`. If `product.maxActiveLoansPerPerson > 0` and the count is `>=` the limit,
   refuse (`MAX_ACTIVE_LOANS_REACHED`, 409). `0` means no limit (product default; see §4).
6. **Product and terms.** `productId` is an active `GROUP` product (`INVALID_PRODUCT`, 400); `requestedAmount` is
   whole rupees (`WHOLE_RUPEES`, 400, via `ProductCatalog`) within `[minAmount, maxAmount]`
   (`AMOUNT_OUT_OF_RANGE`, 400); `tenureMonths` in `ProductCatalog.tenuresFor(productId, amount)`
   (`INVALID_TENURE`, 400); `repaymentFrequency` in `product.allowedFrequencies` (`INVALID_FREQUENCY`, 400).
   `interestMethod` is always `FLAT`; `interestRate`, `rateBasis` and `rateOverriddenBy` come from
   `ledger.schedule.RateResolver` exactly as in `T-34` (override only with `loan.rate.override`).
   `sanctionedAmount = requestedAmount` (changed by `T-44` if ever).
7. **Mandatory documents at apply.** Every `ProductCatalog.documentsFor(productId, "APPLY")` requirement with
   `mandatory = true` needs an active `sn_group.member_file` with that `file_type` and `applies_to`
   (`APPLICANT` → `MEMBER`, `NOMINEE` → `NOMINEE`) (`MISSING_MANDATORY_DOCUMENT`, 400).
8. **Create starts the flow (one step, as `T-34`).** `POST /api/group/applications` saves the row with
   `application_number = NumberGenerator.next(APPLICATION, GROUP, branchId, today)`, `applied_on = today` (IST
   clock), copies every active `member_file` of the member and nominee into `loan_document` rows with
   `verification_status = PENDING`, writes `audit_log` `INSERT`, then calls `StageEngine.start`. The engine writes
   the `START` event and moves the row to `current_stage = DOCUMENTS`, `stage_status = PENDING`,
   `status = IN_PROGRESS`. **There is no draft and no `/submit` endpoint** (owner, 2026-12-31). The Apply tab of
   the pipeline therefore lists only applications **sent back** to `APPLY` (`stage_status = SENT_BACK`).
9. **Edit = resubmit.** `PUT /api/group/applications/{id}` is allowed only when `current_stage = APPLY` and
   `stage_status = SENT_BACK` and `status = IN_PROGRESS` (`STAGE_NOT_EDITABLE`, 409), checks `version`
   (`STALE_VERSION`, 409), re-runs rules 1–7, updates the terms, adds `loan_document` rows for member files uploaded
   since (never deletes rows; a removed `member_file` keeps its row but is shown as "removed"), writes `audit_log`
   `UPDATE`, then calls `StageEngine.complete(ref, "APPLY", remarks)` → `DOCUMENTS/PENDING`.

**Documents (`DOCUMENTS`)**
10. `POST /api/group/applications/{id}/documents/verify` (`pipeline.documents.act`) only when
    `current_stage = DOCUMENTS` and `status = IN_PROGRESS` (`STAGE_NOT_DOCUMENTS`, 409). It first adds
    `loan_document` rows for member files uploaded since the last call (same sync as rule 9).
11. Each `loan_document` carries `verification_status` (`PENDING`, `OK`, `REJECTED`), `verified_by`,
    `verified_at`, `remarks` (required for `REJECTED`, ≤ 300). Marking is by `memberFileId`; a file not belonging
    to the member → 400.
12. **Open before OK.** `GET /api/group/applications/{id}/files/{memberFileId}/link`
    (`pipeline.application.view`) issues a `FileViewLink` (`FileLinks.issue`) which writes `audit_log`
    `FILE_VIEW` on `sn_group.member_file`. A file may be marked `OK` only if the **acting user** has a `FILE_VIEW`
    row for it (`FILE_NOT_VIEWED`, **409**). The screen shows a dialog ("Open the file before marking it OK") and
    disables OK until the file was opened in this session; the server check is the rule.
13. **Decisions.**
    - `APPROVE`: every `loan_document` of an **active** file is `OK` (`DOCUMENTS_INCOMPLETE`, 409; rows of removed
      files are ignored) and every mandatory `(product, APPLY)` type has an `OK` row (`DOCUMENTS_INCOMPLETE`, 409)
      → `StageEngine.complete(ref, "DOCUMENTS", remarks)` → `TELE_VERIFICATION`.
    - `SEND_BACK`: `remarks` 5–500 → `StageEngine.sendBack(ref, "DOCUMENTS", "APPLY", remarks,
      CommandOrigin.STAGE_SERVICE)`.
    - `REJECT`: `remarks` 5–500 → `StageEngine.reject(ref, "DOCUMENTS", remarks, CommandOrigin.STAGE_SERVICE)`.
    - Generic `/api/pipeline/applications/{id}/send-back` and `/reject` are refused at `DOCUMENTS` and
      `TELE_VERIFICATION` (`allowsGenericCommands = false`), and `REJECT` is refused at `FEE` and `DISBURSEMENT`
      (for `T-44`), as `BusinessStageSubjectPort` does.

**Tele-verification (`TELE_VERIFICATION`)**
14. `POST /api/group/applications/{id}/tele-verification` (`pipeline.tele_verification.act`) only when
    `current_stage = TELE_VERIFICATION` and `status = IN_PROGRESS` (`STAGE_NOT_TELE`, 409).
15. **Insert-only call log.** An `attempt` inserts `tele_verification` with `person = MEMBER`,
    `attempt_no = count + 1`, `phone_called = member.phone` (server side; 10 digits required,
    `MEMBER_PHONE_MISSING`, 409), `call_date = today`, `called_at = now`, `called_by = user`, `result`,
    `next_call_on`, `remarks` (≤ 500). Rows are never updated or deleted.
16. `result ∈ {VERIFIED, NOT_VERIFIED, UNREACHABLE, REFUSED, CALL_BACK}`; `next_call_on` required and `>= today`
    for `UNREACHABLE` and `CALL_BACK` (400). Failed = every result except `VERIFIED`.
17. **Attempts cap.** `maxAttempts = app_setting pipeline.tele_max_attempts` (default 3, seeded `V27`).
    - `LOG_ATTEMPT` (attempt required): refused when failed attempts `>= maxAttempts` and the new result is not
      `VERIFIED` (`MAX_TELE_ATTEMPTS_REACHED`, **409**). Stage unchanged. The screen shows "Attempts exhausted:
      send back or reject" once the cap is reached.
    - `COMPLETE` (attempt optional): the latest attempt (after inserting the one sent, if any) must be `VERIFIED`
      (`TELE_NOT_VERIFIED`, 409) → `StageEngine.complete(ref, "TELE_VERIFICATION", remarks)` → `FEE`.
    - `SEND_BACK`: `remarks` 5–500, `toStage ∈ {APPLY, DOCUMENTS}` (default `DOCUMENTS`) →
      `StageEngine.sendBack(..., CommandOrigin.STAGE_SERVICE)`.
    - `REJECT`: `remarks` 5–500 → `StageEngine.reject(..., CommandOrigin.STAGE_SERVICE)`. A failed call never
      rejects by itself (§4 row 1).

**Reading**
18. **View scope** (`pipeline.application.view`): `ALL` all branches; `BRANCH` the user's branches; `OWN` created by
    the user **or** `centre_id` in `activeCentreIdsForAgent(userId)`. Applied to list, detail, documents,
    tele-verification and file link. List filters: `stage`, `stageStatus`, `status`, `branchId`, `centreId`,
    `memberId`, `q` (application number, member number, member name), `from`/`to` on `applied_on`; invalid enum
    values → 400 `VALIDATION_FAILED`, never 500. Default sort `applied_on DESC, id DESC`. The list is built with
    batch lookups (members, centres, branches by id set), not per row.
19. **PII.** Member Aadhaar and PAN are masked in the detail unless the caller holds `member.view_full_id`
    (`MemberMapper.canViewFullId`, T-41). Phone is shown in full only on the tele-verification form.
20. **Audit.** `audit_log` rows for application `INSERT`/`UPDATE` and for every `loan_document` decision
    (`UPDATE`, before/after status); stage moves are recorded by the engine (`stage_event` + `audit_log`).

## 3. Legacy behaviour (reference)
Legacy group code is `be-gl` (untested in production).

| # | Rule as the legacy app does it | Legacy code (`file:line`) | Kept? |
|---|---|---|---|
| 1 | One loan at a time: refuse if the member has an `APPLIED` or `ACTIVE` loan | `be-gl/serviceimpl/groupLoans/MemberLoanServiceImpl.java:102-110` | Changed: rule 4 (one open application) + rule 5 (product limit), see §4 |
| 2 | Terms validated against settings: whole rupees, amount range, allowed tenure, rate/basis honoured only for an admin (R-17) | `MemberLoanServiceImpl.java:113-124`; `serviceimpl/settings/LoanTermsValidator.java:123-166` | Yes, via `ProductCatalog` + `RateResolver` (rule 6) |
| 3 | Applying copies every member and nominee file into `loan_documents` as `PENDING` | `serviceimpl/groupLoans/LoanDocumentServiceImpl.java:60-104` | Yes (rule 8) |
| 4 | Per-document status `PENDING` / `VERIFIED` / `REJECTED`, verifier and time recorded | `LoanDocumentServiceImpl.java:111-140` | Yes, as `PENDING` / `OK` / `REJECTED` (rule 11) |
| 5 | Fixed required set: member photo, Aadhaar, PAN; nominee photo, Aadhaar; stage flips to `DOC_VERIFIED` automatically when all are verified | `LoanDocumentServiceImpl.java:51-57, 146-172` | Changed: required set from the product checklist; an explicit `APPROVE` moves the stage (rule 13) |
| 6 | A re-uploaded rejected file resets the document to `PENDING` | `LoanDocumentServiceImpl.java:182-240` | Kept in spirit: a new `member_file` gets a new `PENDING` row (rule 9/10) |
| 7 | Each call is a new row with `attempt_no = count + 1`, call date, caller, result, next scheduled date, remarks | `serviceimpl/groupLoans/LoanTeleverificationServiceImpl.java:78-108` | Yes (rule 15) |
| 8 | Verified → `TELE_VERIFIED` and the processing fee is created at once; success + rejected → loan `REJECTED`; no answer → `TELE_PENDING`, unlimited attempts | `LoanTeleverificationServiceImpl.java:118-150` | Changed: explicit `COMPLETE` → `FEE` (fee itself in T-44); reject only by a person; attempts capped (§4) |
| 9 | List defaults to open stages, filtered by role-based member access, search on loan id / stage / member id | `MemberLoanServiceImpl.java:240-370` | Yes, through data scope and the pipeline tabs (rule 18) |
| 10 | Reject only an `APPLIED` loan, reason required | `MemberLoanServiceImpl.java:372-395` | Yes, through `StageEngine.reject` |

## 4. Differs from legacy
| # | Legacy | New | Why (issue / decision) |
|---|---|---|---|
| 1 | A successful call with result "rejected" rejects the loan automatically | The verifier logs the call, then chooses `REJECT` (or `SEND_BACK`); nothing rejects on its own | Owner 2026-12-31; a money-free stage decision stays a human one, same as business `T-52` |
| 2 | Unlimited failed attempts | Capped by `pipeline.tele_max_attempts` (default 3) | Open question F5, `T-47`/`T-52` |
| 3 | Any existing `APPLIED`/`ACTIVE` loan blocks a new application | One **open application** always blocks; active loans block only up to `product.maxActiveLoansPerPerson` (`0` = no limit) | Owner 2026-12-31; products decision 2026-12-03 (limit lives on the product) |
| 4 | Required documents hard-coded; stage flips automatically | Checklist on the product; explicit approve after every file was opened | `T-32` checklist; owner 2026-12-30 (open-before-OK) |
| 5 | Verified call creates the processing fee | Fee is `T-44`'s stage | Pipeline split (`T-19`) |
| 6 | Separate pages per stage; status strings on the loan row | One `/app/pipeline` screen; `StageEngine` + `stage_event` | `T-19`, `T-47` |

## 5. Database
Tables exist from `T-54` (`V26`); no new table or column. One seed-only migration. Number it with the next free
`V<n>` on `origin/develop` at build time (`V40` as of 2026-12-31; re-check before the PR).

```sql
-- backend/src/main/resources/db/migration/V40__T-43_group_application_pipeline.sql
-- T-43: widen the Loan Pipeline menu item from BUSINESS to BOTH so GROUP workspace users see it (planned in T-19).
-- created_by = 1 (system user, T-07).
SET @now = CURRENT_TIMESTAMP(3);

UPDATE sn_core.menu_item
   SET loan_type  = 'BOTH',
       updated_at = @now,
       updated_by = 1
 WHERE item_key = 'loan-pipeline'
   AND loan_type <> 'BOTH';
```
Action seeds: none new. `pipeline.stage.view`, `pipeline.application.view`, `pipeline.history.view`,
`pipeline.apply.act`, `pipeline.documents.act`, `pipeline.tele_verification.act` (`V4`, `V33`) and
`loan.rate.override` (`V5`) are `BOTH` already; `member.view_full_id` is `V30`.

Data from legacy: N/A — `T-14` (merged) copies `member_loans`, `loan_documents` and `loan_televerification`
into these tables with `migrated_from` set; this ticket's code must accept such rows (`phone_called` NULL,
`current_stage` as copied).

## 6. Domain / DTOs
| Class | Package | New/Changed | Fields |
|---|---|---|---|
| `GroupApplication` | `group.applications.domain` | New | maps `member_loan_application` (all columns except the generated `in_progress_member_id`); `@Version version`; `AuditedEntity` |
| `GroupApplicationRepository` | same | New | `findByIdForUpdate`, `existsByMemberIdAndStatusIn(memberId, Set<ApplicationStatus>)`, `JpaSpecificationExecutor` |
| `GroupLoanDocument`, `GroupLoanDocumentRepository` | same | New | maps `loan_document`; `findByApplicationIdOrderByIdAsc` |
| `GroupTeleVerification`, `GroupTeleVerificationRepository` | same | New | maps `tele_verification`; `findByApplicationIdOrderByAttemptNoAsc` |
| `GroupDocStatus`, `GroupDocAction`, `GroupTeleResult` (`isFailed()`), `GroupTeleAction` | same | New | enums matching the `V26` checks |
| `GroupStageSubjectPort` | `group.applications` | New | `StageSubjectPort` for `GROUP`; `allowsGenericCommands` as rule 13 |
| `GroupApplicationService` | `group.applications` | New | `create`, `update` (resubmit), `fileLink`, `syncLoanDocuments` |
| `GroupApplicationQueryService` | `group.applications` | New | `list`, `get`, `documentsOf`, `teleOf`, `loadInViewScope`; batch lookups |
| `GroupDocumentService`, `GroupTeleVerificationService` | `group.applications` | New | rules 10–17 |
| `GroupApplicationCreateRequest` | `group.applications.api` | New | `memberId`, `productId`, `requestedAmount`, `tenureMonths`, `repaymentFrequency`, `interestRate` (optional), `loanPurpose` (≤ 200) |
| `GroupApplicationUpdateRequest` | same | New | as create without `memberId`, plus `version`, `remarks` (≤ 500, goes to the `COMPLETE` event) |
| `GroupApplicationListRow`, `GroupApplicationDetail` | same | New | row: id, number, member (id, number, name), centre (id, number, name), branch name, amount, stage, stageStatus, status, appliedOn; detail adds terms, member summary (masked ids), nominee name, documents, tele summary (attempts, failed, max), `version` |
| `GroupDocumentVerifyRequest` (`checks[]: {memberFileId, status, remarks}`, `action`, `remarks`), `GroupDocumentView` (`memberFileId`, `appliesTo`, `fileType`, `fileName`, `active`, `status`, `verifiedBy`, `verifiedAt`, `remarks`, `viewedByMe`) | same | New | |
| `GroupTeleVerificationRequest` (`action`, `attempt: {result, nextCallOn, remarks}`, `toStage`, `remarks`), `GroupTeleAttemptView`, `GroupTeleVerificationView` (`attempts[]`, `failedCount`, `maxAttempts`, `phoneMasked`) | same | New | |
| `MemberReadService` | `group.members` | Changed | add `canApply`, `hasNominee`, `phoneOf`, `activeFilesOf`, `activeFileRef`, `summariesOf(ids)` |
| `CentreService.removeMember` | `group.centres` | Changed | native SQL replaced by `GroupApplicationRepository.existsByMemberIdAndStatusIn` (closes `KNOWN_GAPS` 74) |
| `AuditLogService.viewedRowIds(schema, table, ids, userId)` | `core.audit` | New | generic; no group knowledge in `core` |

## 7. Endpoints
| Method | Path | Action (`hasAuthority`) | Request | Response | Errors |
|---|---|---|---|---|---|
| `GET` | `/api/group/applications` | `pipeline.application.view` | filters of rule 18, `page`, `size` | `Page<GroupApplicationListRow>` | 400, 403 |
| `GET` | `/api/group/applications/{id}` | `pipeline.application.view` | — | `GroupApplicationDetail` | 403, 404 |
| `POST` | `/api/group/applications` | `pipeline.apply.act` | `GroupApplicationCreateRequest` | `201 GroupApplicationDetail` (at `DOCUMENTS`) | 400, 403, 409 |
| `PUT` | `/api/group/applications/{id}` | `pipeline.apply.act` | `GroupApplicationUpdateRequest` | `GroupApplicationDetail` (at `DOCUMENTS`) | 400, 403, 404, 409 |
| `GET` | `/api/group/applications/{id}/files/{memberFileId}/link` | `pipeline.application.view` | — | `FileViewLink` (writes `FILE_VIEW`) | 403, 404 |
| `GET` | `/api/group/applications/{id}/documents` | `pipeline.application.view` | — | `List<GroupDocumentView>` | 403, 404 |
| `POST` | `/api/group/applications/{id}/documents/verify` | `pipeline.documents.act` | `GroupDocumentVerifyRequest` | `GroupApplicationDetail` | 400, 403, 404, 409 |
| `GET` | `/api/group/applications/{id}/tele-verification` | `pipeline.application.view` | — | `GroupTeleVerificationView` | 403, 404 |
| `POST` | `/api/group/applications/{id}/tele-verification` | `pipeline.tele_verification.act` | `GroupTeleVerificationRequest` | `GroupTeleVerificationView` | 400, 403, 404, 409 |

Nine endpoints; no `/submit`. Acting user from `CurrentUsers.require()`, never from the payload. Out-of-scope rows
are `404` (as `T-34`), not `403`.

## 8. Service logic
1. **Create** (`@Transactional`): scope check (rule 3, holds the centre or `BRANCH`/`ALL`) → rules 1, 2, 4, 5, 6, 7
   in that order → number → save → `loan_document` rows for every active member/nominee file → `audit_log`
   `INSERT` → `StageEngine.start(StageRef(GROUP, id))` → return detail (now `DOCUMENTS/PENDING`).
2. **Update/resubmit**: `findByIdForUpdate` → scope (rule 3) → `version` → rule 9 state check → rules 1, 2, 5, 6, 7
   → write terms → sync `loan_document` → `audit_log` `UPDATE` → `StageEngine.complete(ref, "APPLY", remarks)`.
3. **Documents verify**: `findByIdForUpdate` → scope → rule 10 → sync → apply `checks` (rule 11/12; `OK` needs a
   `FILE_VIEW` by this user) with an `audit_log` row per changed document → `action` (rule 13) → return detail.
4. **Tele-verification**: `findByIdForUpdate` → scope → rule 14 → load attempts + `maxAttempts` → validate
   `attempt` (rule 16) → cap (rule 17) → insert row → `action` → return view.
5. **Port**: `lock` = `findByIdForUpdate`; `apply` writes the four engine columns and flushes; `MANDATORY`
   propagation, as `BusinessStageSubjectPort`.
6. Every write path holds the application row lock before touching child rows; the engine re-locks the same row in
   the same transaction (allowed: same connection).

## 9. Screens
| Item | Detail |
|---|---|
| Screen | `frontend/src/features/business/pipeline/PipelinePage.tsx` chooses by `auth.workspace`: `GROUP` → `features/group/pipeline/GroupPipelineView.tsx` (same `FilterBar`, stage tabs from `GET /api/pipeline/stages`, `StageHistoryPanel`, detail drawer); forms `GroupApplyStageForm.tsx` (new application dialog with member search, and the resubmit form on the Apply tab), `GroupDocumentsStageForm.tsx`, `GroupTeleVerificationStageForm.tsx`; `groupPipelineApi.ts`, `types.ts` |
| Route + required action | `/app/pipeline` (`pipeline.application.view`); "New application" button needs `pipeline.apply.act` |
| Menu entry | `loan-pipeline`, `loan_type = 'BOTH'` after the migration |
| Texts | every string through `t()` with keys in `frontend/src/shared/i18n/en/pipeline.json` **and** `kn/pipeline.json` (namespace `pipeline`, prefix `group.`); enum labels (`stageStatus`, document status, call result) translated; the T-49 parity test must cover them |
| Replaces legacy screens | `fe-gl` member-loan apply, loan documents and tele-verification pages |

Behaviour: the Apply tab lists sent-back applications; "New application" creates and lands on Documents.
Documents tab: each file row has Open (issues the link, marks it opened in the session), OK / Reject (OK disabled
until opened; the server's `viewedByMe` pre-fills it), remarks; footer Approve / Send back / Reject. Tele tab:
attempt list, phone, new call (result, next call date, remarks), Log / Complete / Send back / Reject; cap message.
Form state re-syncs from the server after every save.

## 10. Edge cases
- Member leaves the centre or the centre closes between send-back and resubmit → resubmit re-checks rule 2, 409.
- New member file uploaded while at `DOCUMENTS` → appears as a new `PENDING` row on the next verify call / GET.
- Member file removed (`active = false`) after the row was created → row kept, shown "removed", ignored by
  `APPROVE`; a mandatory type then needs another active `OK` file.
- Two verifiers at once → row lock; the second sees the new state or `STALE` stage error (409).
- Two tabs logging calls → `uk_grp_tele_attempt` + row lock prevent duplicate `attempt_no`.
- Migrated rows (`migrated_from` set) at `TELE_VERIFICATION` with `phone_called NULL` display "—".
- Verified call followed by a failed call → `COMPLETE` refused (latest attempt counts).
- `OWN` agent who created an application for a member whose centre later moved to another agent → still sees it
  (creator), the new agent sees it too (centre).

## 11. Tests
**Backend unit** (Mockito, no Spring context)
| ID | Class/method | Given / When / Then |
|---|---|---|
| U1 | `GroupApplicationServiceTest.create_*` | one test per refusal: 403 outside scope (before any lookup), MEMBER_NOT_ACTIVE, NOMINEE_REQUIRED, MEMBER_NOT_IN_CENTRE, CENTRE_NOT_ACTIVE, CENTRE_BELOW_MIN_MEMBERS, OPEN_APPLICATION_EXISTS, MAX_ACTIVE_LOANS_REACHED, INVALID_PRODUCT, AMOUNT_OUT_OF_RANGE, INVALID_TENURE, INVALID_FREQUENCY, MISSING_MANDATORY_DOCUMENT; happy path asserts the saved entity (number, centre/branch from membership, scaled amount, rate from `RateResolver`, `sanctioned = requested`), one `loan_document` per active file, audit `INSERT`, and `stageEngine.start` called once |
| U2 | `GroupApplicationServiceTest.update_*` | STAGE_NOT_EDITABLE for `DOCUMENTS/PENDING`, `APPLY/PENDING` and `REJECTED`; STALE_VERSION; happy path calls `complete(ref, "APPLY", remarks)` and adds rows only for new files |
| U3 | `GroupDocumentServiceTest` | STAGE_NOT_DOCUMENTS; OK without FILE_VIEW → FILE_NOT_VIEWED (409); REJECTED without remarks → 400; APPROVE with a PENDING active row → DOCUMENTS_INCOMPLETE; APPROVE with a removed-file row PENDING → allowed; APPROVE missing a mandatory type → DOCUMENTS_INCOMPLETE; SEND_BACK/REJECT remarks 4 chars → 400; APPROVE → `complete`; SEND_BACK → `sendBack(..., "APPLY", STAGE_SERVICE)` |
| U4 | `GroupTeleVerificationServiceTest` | STAGE_NOT_TELE; MEMBER_PHONE_MISSING; nextCallOn missing / in the past for UNREACHABLE and CALL_BACK → 400; 3 failed then LOG_ATTEMPT failed → MAX_TELE_ATTEMPTS_REACHED (409); 3 failed then VERIFIED → allowed; COMPLETE with latest NOT_VERIFIED → TELE_NOT_VERIFIED; COMPLETE with attempt VERIFIED → `complete`; SEND_BACK default `DOCUMENTS`, explicit `APPLY`; REJECT |
| U5 | `GroupStageSubjectPortTest` | `allowsGenericCommands`: false at DOCUMENTS/TELE_VERIFICATION, false for REJECT at FEE/DISBURSEMENT, true otherwise; `apply` writes the four columns |

**Backend integration (Testcontainers)**
| ID | Call | User/action | Expected |
|---|---|---|---|
| I1 | all 9 endpoints | user without the action | 403 each |
| I2 | `POST` create | `pipeline.apply.act` (BRANCH) | 201 at `DOCUMENTS/PENDING`; `stage_event` has exactly one `START` row; `loan_document` rows = active files; `audit_log` INSERT; menu item `loan-pipeline` is `BOTH` |
| I3 | documents SEND_BACK → `PUT` resubmit | documents.act, apply.act | after send-back: `APPLY/SENT_BACK`; `PUT` → `DOCUMENTS/PENDING`, `stage_event` has `SEND_BACK` then `COMPLETE` |
| I4 | `GET link` then verify APPROVE | documents.act | `audit_log` FILE_VIEW row exists per opened file; APPROVE without opening one file → 409 FILE_NOT_VIEWED; after opening → `TELE_VERIFICATION` |
| I5 | tele attempts | tele_verification.act | three failed attempts stored with `attempt_no` 1..3 and phone; fourth failed → 409; VERIFIED (attempt 4) + COMPLETE → `FEE`; generic `/api/pipeline/.../reject` at TELE → 409 |
| I6 | list, OWN scope | centre agent (OWN) | sees an application created by someone else in a centre they hold; does **not** see one in a centre they do not hold; a BRANCH user of another branch sees neither |
| I7 | `CentreService.removeMember` | centre.manage | refused while an application is `IN_PROGRESS` (repository path) |
| I8 | list with `stageStatus=NOPE` | view | 400 |

**Playwright (`frontend/e2e/T-43-group-application.spec.ts`, mocked API as the business pipeline tests)**
| ID | User | Steps | Expected |
|---|---|---|---|
| P1 | GROUP staff | `/app/pipeline`, New application, pick member, product, amount, tenure, frequency, save | request body as specced; drawer opens on Documents with the mocked `DOCUMENTS/PENDING` row |
| P2 | verifier | Documents tab: click OK before opening → dialog, OK stays disabled; Open → OK enabled; mark all OK, Approve | verify request has `checks[]` + `APPROVE`; row moves to Tele tab |
| P3 | verifier | Tele tab: log `CALL_BACK` with a past date → field error; with tomorrow → attempt listed; mocked 3 failed → cap message, Log disabled; `VERIFIED` + Complete | request as specced; row moves to Fee tab |
| P4 | GROUP staff | switch language to Kannada on the pipeline | the group tab labels and buttons render Kannada text (no raw keys, no English defaults) |

**Manual**
| ID | Steps | Expected |
|---|---|---|
| M1 | N/A — all flows automated | — |

## 12. Rollback
Code: revert the PR. DB: `UPDATE sn_core.menu_item SET loan_type = 'BUSINESS' WHERE item_key = 'loan-pipeline';`
Data impact: none dropped; application, document, tele and `stage_event` (`GROUP`) rows created meanwhile stay.

## 13. Docs to update (docs-sync)
- [ ] `docs/base/database.md` (`member_loan_application` "table only until T-43" note)  - [ ] `docs/base/api.md`
- [ ] `docs/base/screens.md` (Loan Pipeline `BOTH`)  - [ ] `docs/KNOWN_GAPS.md` (close 74)
- [ ] `docs/architecture.md` §7 (group plugs in through `GroupStageSubjectPort`)

## 14. Assumptions
1. `StageEngine.start` moving a null stage straight past `APPLY` is the intended engine behaviour (`T-47`); the
   group flow uses it as business does and never stores `current_stage = 'APPLY'` except after a send-back.
2. Group documents use the per-document status of `loan_document`, not `T-52`'s verification rounds (T-54 §15.6).
3. Member search in the Apply dialog reuses `GET /api/group/members` (T-41) filtered to `ACTIVE`.
4. Developers start from `develop`, not from the superseded branch; pieces of it may be copied where they match
   this spec (port, entities, i18n-free forms), but the reviewer checks against this text only.

## 15. Open questions
None. Owner answers: 2026-12-30 — open-before-OK (rule 12); 2026-12-31 — create starts the flow, no draft/submit
(rule 8); OWN on act permissions = creator or centre agent (rule 3); failed call never auto-rejects (§4.1);
active-loan limit from the product (§4.3); developer rebuilds from scratch against this revision.

## 16. Revision note (2026-12-31)
Review of branch `e5138f63` found: draft design contradicting rule 7 (now rule 8), two 409s returned as 400,
`CommandOrigin.DEDICATED_ENDPOINT` named but non-existent, §11 coverage short, i18n keys missing, gap 74 not
closed, N+1 in list, enum params → 500. All are folded into this revision; the owner chose a fresh build.
