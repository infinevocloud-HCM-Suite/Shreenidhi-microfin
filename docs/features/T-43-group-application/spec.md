# T-43 — Group application, documents, tele-verification with attempts

| Field | Value |
|---|---|
| Status | APPROVED |
| Phase | F3 (`docs/order-of-work.md`, F. Group loans) |
| Loan type | Group |
| Branch | `feature/T-43-group-application` (from `develop`) |
| PR | #… |
| Depends on | T-42 (MERGED), T-47 (MERGED), T-54 (MERGED), T-19 (MERGED) |
| Approved by / date | Owner, 2026-12-30 |

## 1. Requirement
Group-loan staff need to create, edit/resubmit, list/filter, inspect, document-verify, and tele-verify group member
loan applications from initial submission up to the `FEE` stage, plugged into the core **Stage Engine** (`T-47`)
and the **Loan Pipeline** screen (`/app/pipeline`, `T-19`).

The database tables (`sn_group.member_loan_application`, `sn_group.loan_document`, `sn_group.tele_verification`)
and the `GROUP` rows in `sn_core.stage` (`APPLY`, `DOCUMENTS`, `TELE_VERIFICATION`, `FEE`, `DISBURSEMENT`) already
exist from `T-54` (`V26`) and `T-07`/`T-47` (`V2`/`V4`). `T-43` builds:
- `GroupStageSubjectPort` (`StageSubjectPort` for `LoanType.GROUP`) so `StageEngine` drives `member_loan_application`;
- group application create, edit/resubmit, submit, list/filter, and detail endpoints under `/api/group/applications`;
- document verification (`DOCUMENTS` stage) over `sn_group.loan_document` backed by `sn_group.member_file`;
- tele-verification with attempt tracking (`TELE_VERIFICATION` stage) over `sn_group.tele_verification`;
- widening `sn_core.menu_item` `loan-pipeline` from `BUSINESS` to `BOTH` (`V38`, as planned in `T-19`);
- the group pipeline stage forms (`Apply`, `Documents`, `Tele-verification`) and workspace-aware routing inside
  `/app/pipeline`.

Users: field agents and branch staff (create/edit applications, view `OWN`/`BRANCH` scope), verifiers (document and
tele-verification), branch managers and admins (full pipeline view, send-back, reject).

Out of scope: group processing fee & disbursement (`T-44`), group centre collection sheet (`T-53`), legacy group
loan migration (`T-14`).

## 2. Business rules
**Application creation, editing, and eligibility (`APPLY`)**
1. **Member eligibility:** `memberId` must exist in `sn_group.member` with `status = ACTIVE` (`MEMBER_NOT_ACTIVE`, 409).
   The member must have a nominee in `sn_group.nominee` (`NOMINEE_REQUIRED`, 409).
2. **Centre eligibility:** The member must have an active membership (`left_on IS NULL`) in a `sn_group.centre`
   whose status is `ACTIVE` (`MEMBER_NOT_IN_CENTRE`, 409; `CENTRE_NOT_ACTIVE`, 409). The centre must meet its
   minimum member count (`CentreReadService.meetsMinMembers(centreId)`, `CENTRE_BELOW_MIN_MEMBERS`, 409).
   `branchId` and `centreId` are derived server-side from the member's active centre; the caller must have
   `pipeline.apply.act` scope over `branchId` (`ScopeFilter.assertBranch`).
3. **One open application per member:** A member may have at most one application in `IN_PROGRESS` or `APPROVED`
   status (`OPEN_APPLICATION_EXISTS`, 409, enforced in service and by `V26` `uk_grp_app_in_progress_member`).
4. **Max active loans per member:** Count `sn_group.loan_account` rows for `memberId` with `status IN (ACTIVE,
   OVERDUE, NPA)`. If `product.maxActiveLoansPerPerson > 0` and `activeLoanCount >= product.maxActiveLoansPerPerson`,
   refuse (`MAX_ACTIVE_LOANS_REACHED`, 409).
5. **Product, terms, and rate:**
   - `productId` must be an active product of `LoanType.GROUP` (`INVALID_PRODUCT`, 400).
   - `requestedAmount` must be within `[product.minAmount, product.maxAmount]` (`AMOUNT_OUT_OF_RANGE`, 400).
   - `tenureMonths` must be in `ProductCatalog.tenuresFor(productId, requestedAmount)` (`INVALID_TENURE`, 400).
   - `repaymentFrequency` must be in `product.allowedFrequencies` (`INVALID_FREQUENCY`, 400).
   - `interestMethod` is always `FLAT`. `interestRate` and `rateOverriddenBy` are resolved via `RateResolver`
     (respecting `product.allowRateOverride` and `loan.rate.override` permission).
6. **Mandatory documents at apply:** Every `DocumentRequirement` returned by `ProductCatalog.documentsFor(productId,
   "APPLY")` with `mandatory = true` must have at least one active `sn_group.member_file` matching `fileType` and
   `appliesTo` (`APPLICANT` → `MemberFileAppliesTo.MEMBER`, `NOMINEE` → `MemberFileAppliesTo.NOMINEE`)
   (`MISSING_MANDATORY_DOCUMENT`, 400).
7. **Application number & draft creation:** `application_number` is generated via
   `NumberGenerator.next(NumberKind.APPLICATION, LoanType.GROUP, branchId, today)` (`<branch>/<FY>/<seq>`).
   `applied_on = today` (IST `Clock`). `POST /api/group/applications` saves a **draft with no stage**
   (`currentStage = NULL`, `stageStatus = PENDING`, `status = IN_PROGRESS`), so it appears on the `APPLY` tab
   (`currentStage IS NULL OR currentStage = 'APPLY'`) without writing a `stage_event` yet.
8. **Edit & submit (`APPLY`):**
   - `PUT /api/group/applications/{id}` (`pipeline.apply.act`) is allowed only when `status == IN_PROGRESS` and
     (`currentStage IS NULL` or `currentStage == APPLY` with `stageStatus IN (PENDING, SENT_BACK)`)
     (`STAGE_NOT_EDITABLE`, 409), checks optimistic `version` (`409 STALE_VERSION`), and re-validates rules 1–6
     (including re-running `RateResolver` on every update so clearing `interestRate` removes any prior override).
   - `POST /api/group/applications/{id}/submit` (`pipeline.apply.act`) is allowed under the same draft/`APPLY`
     condition, seeds `sn_group.loan_document` rows for all active `member_file` rows of the member/nominee if
     not yet present, and writes `START` (for a draft, via `StageEngine.start`) or `COMPLETE` (after `SEND_BACK`,
     via `StageEngine.complete`) to advance to `DOCUMENTS`.

**Document verification (`DOCUMENTS`)**
9. **Actionability:** `POST /api/group/applications/{id}/documents/verify` (`pipeline.documents.act`) is allowed
   only when `currentStage == DOCUMENTS` and `status == IN_PROGRESS`.
10. **Per-document status:** Each `sn_group.loan_document` row tracks `verification_status` (`PENDING`, `OK`,
    `REJECTED`), `verified_by`, `verified_at`, and `remarks` (required when `REJECTED`).
11. **File viewing & audit:** Opening any document in the pipeline uses
    `GET /api/group/applications/{id}/files/{memberFileId}/link` (`pipeline.application.view`), which returns a
    short-lived `FileViewLink` and writes an `audit_log` row (`FILE_VIEW`).
12. **Document decisions:**
    - `APPROVE`: every `loan_document` on the application must have been viewed by the acting user (`audit_log`
      `FILE_VIEW` on `member_file` / `loan_document` for that `memberFileId`), must be marked `OK`
      (`FILE_NOT_VIEWED`, 409 if any document marked `OK` or `APPROVE`d has not been opened first), and all
      mandatory `(productId, APPLY)` document types must have at least one `OK` `loan_document`
      (`DOCUMENTS_INCOMPLETE`, 409). Advances `DOCUMENTS → TELE_VERIFICATION` via `StageEngine.complete`.
      In the UI, clicking `OK` or `Approve` on a file not yet opened shows a popup telling the staff member
      they cannot proceed without opening the file.
    - `SEND_BACK`: requires `remarks` (5–500 chars). Calls `StageEngine.sendBack` to `APPLY` with
      `CommandOrigin.STAGE_SERVICE`.
    - `REJECT`: requires `remarks` (5–500 chars). Calls `StageEngine.reject` with `CommandOrigin.STAGE_SERVICE`.
    - Generic `/api/pipeline/applications/{id}/send-back` and `/reject` are disabled at `DOCUMENTS`.

**Tele-verification (`TELE_VERIFICATION`)**
13. **Insert-only call log:** Each call via `POST /api/group/applications/{id}/tele-verification`
    (`pipeline.tele_verification.act`) inserts a row in `sn_group.tele_verification` with `person = MEMBER`,
    `attempt_no = previousCount + 1`, `phone_called = member.phone` (server-side; member must have a 10-digit
    phone, `MEMBER_PHONE_MISSING`, 409), `call_date = today`, `called_at = now`, `called_by = currentUserId`.
14. **Call results & re-scheduling:** `result` ∈ `{VERIFIED, NOT_VERIFIED, UNREACHABLE, REFUSED, CALL_BACK}`.
    `next_call_on` is required and must be `>= today` when `result` is `UNREACHABLE` or `CALL_BACK`.
15. **Max attempts & actions:** `maxTeleAttempts` is read from `sn_core.app_setting` `pipeline.tele_max_attempts`
    (default `3`, seeded in `V27`). Failed results are `{NOT_VERIFIED, UNREACHABLE, REFUSED, CALL_BACK}`.
    - `LOG_ATTEMPT`: requires `attempt` input; refused if failed attempts already `>= maxTeleAttempts` and the new
      result is not `VERIFIED` (`MAX_TELE_ATTEMPTS_REACHED`, 409). Keeps stage at `TELE_VERIFICATION`.
    - `COMPLETE`: requires the latest attempt (or the attempt submitted with `COMPLETE`) to have `result = VERIFIED`
      (`TELE_NOT_VERIFIED`, 400). Advances `TELE_VERIFICATION → FEE` via `StageEngine.complete`.
    - `SEND_BACK`: requires `remarks` (5–500 chars); sends back to `APPLY` or `DOCUMENTS` via
      `StageEngine.sendBack(..., CommandOrigin.STAGE_SERVICE)`.
    - `REJECT`: requires `remarks` (5–500 chars); rejects via `StageEngine.reject(..., CommandOrigin.STAGE_SERVICE)`.
    - Generic `/api/pipeline/applications/{id}/send-back` and `/reject` are disabled at `TELE_VERIFICATION`.

**Scope & PII**
16. **Scope (`pipeline.application.view`):** `ALL` sees all branches; `BRANCH` sees user's branches; `OWN` sees
    applications where `createdBy == userId` OR `centreId` is currently held by `userId`
    (`CentreReadService.activeCentreIdsForAgent(userId)`).
17. **PII masking:** Member Aadhaar and PAN in application detail are masked unless the caller holds
    `member.view_full_id`.

## 3. Legacy behaviour (reference)
| # | Rule as the legacy app does it | Legacy code (`file:line`) | Kept? |
|---|---|---|---|
| 1 | Group loan application creation with member, centre, amount, rate, tenure, frequency | `be-gl` `C/groupLoans/MemberLoanController.java:20` (untested in legacy) | Yes, via `GroupApplicationService` + `StageEngine` |
| 2 | Per-document verification status (`PENDING`, `OK`, `REJECTED`) on `loan_documents` | `be-gl` `C/groupLoans/LoanDocumentController.java:12` (untested in legacy) | Yes, on `sn_group.loan_document` |
| 3 | Group tele-verification: verified → next stage; failed → `REJECTED`; no answer → back to `TELE_PENDING` with unlimited attempts | `be-gl` `C/groupLoans/LoanTeleverificationController.java:12`, `LoanTeleverificationServiceImpl.java:126,135-136,141` (untested in legacy) | Replaced by `StageEngine` + `pipeline.tele_max_attempts` cap |
| 4 | Separate legacy frontend pages for group apply, documents, tele-verification | `fe-gl` `MemberLoanController` / `LoanDocument` / `LoanTeleverification` pages (untested in legacy) | Replaced by `/app/pipeline` stage tabs |

## 4. Differs from legacy
| # | Legacy | New | Why (issue / decision) |
|---|---|---|---|
| 1 | Unlimited failed tele-verification attempts looping back to `TELE_PENDING` | Capped by `app_setting` `pipeline.tele_max_attempts` (default `3`), matching business pipeline | `docs/base/open-questions.md` F5 & `T-47` / `T-52` |
| 2 | Ad-hoc status strings on application rows | Core `StageEngine` (`sn_core.stage` + `sn_core.stage_event`) via `GroupStageSubjectPort` | `T-47` |
| 3 | Separate navigation pages per stage | Unified `/app/pipeline` screen (`T-19`) with group stage forms | `T-19` & `docs/order-of-work.md` |

## 5. Database
Tables `sn_group.member_loan_application`, `sn_group.loan_document`, and `sn_group.tele_verification` already
exist from `T-54` (`V26__T-54_remaining_target_tables.sql`). No new tables or columns are required.

```sql
-- backend/src/main/resources/db/migration/V38__T-43_group_application_pipeline.sql
-- T-43: Widen loan-pipeline menu item from BUSINESS to BOTH so GROUP workspace users see Loan Pipeline.
-- created_by = 1 (system user, T-07).

SET @now = CURRENT_TIMESTAMP(3);

UPDATE sn_core.menu_item
   SET loan_type  = 'BOTH',
       updated_at = @now,
       updated_by = 1
 WHERE item_key = 'loan-pipeline'
   AND loan_type <> 'BOTH';
```
Action seeds (`sn_core.permission`, `role_permission`): all pipeline permissions (`pipeline.stage.view`,
`pipeline.application.view`, `pipeline.history.view`, `pipeline.apply.act`, `pipeline.documents.act`,
`pipeline.tele_verification.act`, `loan.rate.override`) are already seeded as `BOTH` by `V4`, `V5`, and `V33`.

Data from legacy: N/A — migration is handled by `T-14` (already merged).

## 6. Domain / DTOs
| Class | Package | New/Changed | Fields |
|---|---|---|---|
| `GroupApplication` | `group.applications.domain` | New | Maps `sn_group.member_loan_application` (`id`, `applicationNumber`, `memberId`, `centreId`, `branchId`, `productId`, `requestedAmount`, `sanctionedAmount`, `interestRate`, `rateBasis`, `interestMethod`, `repaymentFrequency`, `rateOverriddenBy`, `tenureMonths`, `loanPurpose`, `currentStage`, `stageStatus`, `status`, `rejectionReason`, `appliedOn`, `migratedFrom`, `version`) |
| `GroupLoanDocument` | `group.applications.domain` | New | Maps `sn_group.loan_document` (`id`, `applicationId`, `memberFileId`, `verificationStatus`, `verifiedBy`, `verifiedAt`, `remarks`, `migratedFrom`, `version`) |
| `GroupTeleVerification` | `group.applications.domain` | New | Maps `sn_group.tele_verification` (`id`, `applicationId`, `person`, `phoneCalled`, `attemptNo`, `callDate`, `calledAt`, `calledBy`, `result`, `nextCallOn`, `remarks`, `migratedFrom`) |
| `GroupDocStatus`, `GroupDocAction`, `GroupTeleResult`, `GroupTeleAction` | `group.applications.domain` | New | Enums matching `V26` check constraints and stage actions |
| `GroupApplicationCreateRequest`, `GroupApplicationUpdateRequest` | `group.applications.api` | New | `memberId` (create), `productId`, `requestedAmount`, `tenureMonths`, `repaymentFrequency`, `interestRate` (optional override), `loanPurpose`, `version` (update) |
| `GroupApplicationListRow`, `GroupApplicationDetail` | `group.applications.api` | New | List projection and full detail (member summary with masked IDs, centre summary, product, terms, documents, tele-verification summary) |
| `GroupDocumentVerifyRequest`, `GroupDocumentCheckInput`, `GroupDocumentView` | `group.applications.api` | New | Per-document `OK`/`REJECTED` + overall `APPROVE`/`SEND_BACK`/`REJECT` |
| `GroupTeleVerificationRequest`, `GroupTeleAttemptInput`, `GroupTeleVerificationView` | `group.applications.api` | New | `action`, `attempt`, `toStage`, `remarks`; response includes attempts, failed count, `maxTeleAttempts` |

## 7. Endpoints
| Method | Path | Action (`hasAuthority`) | Request | Response | Errors |
|---|---|---|---|---|---|
| `GET` | `/api/group/applications` | `pipeline.application.view` | `?stage&stageStatus&status&branchId&centreId&memberId&q&from&to&page&size` | `Page<GroupApplicationListRow>` | 403 |
| `GET` | `/api/group/applications/{id}` | `pipeline.application.view` | — | `GroupApplicationDetail` | 403, 404 |
| `POST` | `/api/group/applications` | `pipeline.apply.act` | `GroupApplicationCreateRequest` | `201 GroupApplicationDetail` | 400, 403, 409 |
| `PUT` | `/api/group/applications/{id}` | `pipeline.apply.act` | `GroupApplicationUpdateRequest` | `GroupApplicationDetail` | 400, 403, 404, 409 |
| `POST` | `/api/group/applications/{id}/submit` | `pipeline.apply.act` | — | `GroupApplicationDetail` | 403, 404, 409 |
| `GET` | `/api/group/applications/{id}/files/{memberFileId}/link` | `pipeline.application.view` | — | `FileViewLink` (audits `FILE_VIEW`) | 403, 404 |
| `GET` | `/api/group/applications/{id}/documents` | `pipeline.application.view` | — | `List<GroupDocumentView>` | 403, 404 |
| `POST` | `/api/group/applications/{id}/documents/verify` | `pipeline.documents.act` | `GroupDocumentVerifyRequest` | `GroupApplicationDetail` | 400, 403, 404, 409 |
| `GET` | `/api/group/applications/{id}/tele-verification` | `pipeline.application.view` | — | `GroupTeleVerificationView` | 403, 404 |
| `POST` | `/api/group/applications/{id}/tele-verification` | `pipeline.tele_verification.act` | `GroupTeleVerificationRequest` | `GroupTeleVerificationView` | 400, 403, 404, 409 |

Acting user comes from `CurrentUsers.require()`, never from the payload.

## 8. Service logic
1. **`GroupStageSubjectPort`:** Implements `StageSubjectPort` for `LoanType.GROUP` (`sn_group.member_loan_application`).
   `allowsGenericCommands` returns `false` for `DOCUMENTS` and `TELE_VERIFICATION` (and for `REJECT` on `FEE` and
   `DISBURSEMENT`, preparing for `T-44`).
2. **Create / Update / Submit (`GroupApplicationService`):**
   - `@Transactional`: load member, verify `ACTIVE` and nominee exists; look up active `centre_member` and
     `CentreReadService.summary(centreId)` + `meetsMinMembers(centreId)`; `ScopeFilter.assertBranch`; validate
     no open application and `< maxActiveLoansPerPerson`; validate product, amount, tenure, frequency, `RateResolver`,
     and mandatory `member_file` docs.
   - Save `GroupApplication`, call `StageEngine.start`, write `audit_log` (`CREATE` / `UPDATE`).
   - On `submit`: lock application, ensure `APPLY` + `PENDING`/`SENT_BACK`, insert `loan_document` (`PENDING`) for
     any active `member_file` not yet linked, call `StageEngine.complete` → `DOCUMENTS`.
3. **Documents (`GroupDocumentService`):**
   - `@Transactional`: lock `GroupApplication`, verify `currentStage == DOCUMENTS` and `status == IN_PROGRESS`,
     upsert `loan_document` decisions (`OK` / `REJECTED`), then execute `APPROVE` (`StageEngine.complete`),
     `SEND_BACK` (`StageEngine.sendBack` to `APPLY`), or `REJECT` (`StageEngine.reject`).
4. **Tele-verification (`GroupTeleVerificationService`):**
   - `@Transactional`: lock `GroupApplication`, verify `currentStage == TELE_VERIFICATION` and `status == IN_PROGRESS`,
     load existing `tele_verification` rows and `pipeline.tele_max_attempts`, validate `GroupTeleAction` rules,
     insert new `GroupTeleVerification` row if `attempt` is present, and call `StageEngine.complete` / `sendBack` /
     `reject` as appropriate.

## 9. Screens
| Item | Detail |
|---|---|
| Screen | `frontend/src/features/business/pipeline/PipelinePage.tsx` (workspace-aware shell) + `frontend/src/features/group/pipeline/` (`groupPipelineApi.ts`, `GroupApplyStageForm.tsx`, `GroupDocumentsStageForm.tsx`, `GroupTeleVerificationStageForm.tsx`, `GroupApplicationDetailDrawer.tsx`) |
| Route + required action | `/app/pipeline` (`pipeline.application.view`) |
| Menu entry | `loan-pipeline` (`loan_type = 'BOTH'` in `V38`) |
| Replaces legacy screens | `fe-gl` separate group loan application, document verification, and tele-verification pages |

## 10. Edge cases
- Member removed from centre or centre deactivated between `APPLY` create and `submit` → `submit` re-checks active
  centre and `ACTIVE` status, returning 409.
- Member uploads a new KYC file while application is at `DOCUMENTS` or `SENT_BACK` to `APPLY` → `GET /documents`
  and `submit` include any active `member_file` not yet in `loan_document`.
- Concurrent tele-verification call from two tabs → `uk_grp_tele_attempt` + pessimistic lock on
  `member_loan_application` prevents duplicate `attempt_no`.
- `OWN`-scoped centre agent sees applications for members in centres they hold even if another staff member
  created the application.

## 11. Tests
**Backend unit**
| ID | Class/method | Given / When / Then |
|---|---|---|
| U1 | `GroupApplicationServiceTest` | Create/submit fails with 409 when member is inactive, has no nominee, not in active centre, centre below min members, open app exists, or max active loans reached; 400 when mandatory KYC doc missing |
| U2 | `GroupTeleVerificationServiceTest` | Rejects `LOG_ATTEMPT` when failed attempts `>= maxTeleAttempts`; requires `nextCallOn >= today` for `UNREACHABLE`/`CALL_BACK`; `COMPLETE` requires `VERIFIED` |
| U3 | `GroupDocumentServiceTest` | `APPROVE` fails when any `loan_document` is `PENDING`/`REJECTED` or mandatory doc missing; `REJECT` requires remarks |

**Backend integration (Testcontainers)**: including a 403 per endpoint for a user without the action
| ID | Call | User/action | Expected |
|---|---|---|---|
| I1 | All 10 endpoints | User without matching permission | `403 Forbidden` |
| I2 | `POST /api/group/applications` + `PUT` + `submit` | `pipeline.apply.act` | Creates draft with no stage, `START` written on submit, then `SEND_BACK` and `COMPLETE` after resubmit |
| I3 | `GET /files/{id}/link` + `POST /documents/verify` | `pipeline.documents.act` | Audits `FILE_VIEW`; `SEND_BACK` → `APPLY`; `APPROVE` → `TELE_VERIFICATION` |
| I4 | `POST /tele-verification` | `pipeline.tele_verification.act` | Logs attempts 1..3, blocks 4th failed attempt, `COMPLETE` with `VERIFIED` → `FEE` |
| I5 | `GET /api/group/applications` | `OWN` scope centre agent | Returns applications in held centres; hides other branches/centres |

**Playwright (`frontend/e2e/T-43-group-application.spec.ts`)**
| ID | User | Steps | Expected |
|---|---|---|---|
| P1 | Group admin/staff | Open `/app/pipeline` in `GROUP` workspace, create & submit group application | Appears in `DOCUMENTS` tab |
| P2 | Verifier | Open `DOCUMENTS` tab, preview file, mark `OK`, approve | Moves to `TELE_VERIFICATION` tab |
| P3 | Verifier | Log failed attempt (`CALL_BACK` with date), then `VERIFIED` + `COMPLETE` | Moves to `FEE` tab |

**Manual** (only what can't be automated)
| ID | Steps | Expected |
|---|---|---|
| M1 | N/A — all flows automated in JUnit + Testcontainers + Playwright | — |

## 12. Rollback
Code: revert the PR. DB: rollback SQL:
```sql
UPDATE sn_core.menu_item SET loan_type = 'BUSINESS' WHERE item_key = 'loan-pipeline';
```
Data impact: drops no tables; any `sn_group.member_loan_application`, `loan_document`, `tele_verification`, and
`sn_core.stage_event` (`loan_type = 'GROUP'`) rows created after deploy remain in place.

## 13. Docs to update (docs-sync)
- [ ] `docs/base/database.md`  - [ ] `docs/base/api.md`  - [ ] `docs/base/screens.md`
- [ ] `docs/architecture.md` (only if structure changed)  - [ ] `docs/KNOWN_GAPS.md`

## 14. Assumptions
- `T-42` is merged on `develop` and `main` (confirmed in git history; `docs/tracker.md` will be synced).
- Group `DOCUMENTS` verification follows `sn_group.loan_document` (per-document `PENDING`/`OK`/`REJECTED`, no
  round table as noted in `T-54` assumption 6) and records `FILE_VIEW` audit rows on link fetch.
- `PipelinePage.tsx` detects `workspace === 'GROUP'` and renders the group table/drawer/stage forms while
  sharing `FilterBar`, stage tabs from `GET /api/pipeline/stages`, and `StageHistoryPanel`.

## 15. Open questions
None open. Answered by owner on 2026-12-30:
1. Staff must open every file before marking `OK` / approving; clicking `OK` without opening shows a popup/error (`FILE_NOT_VIEWED`, 409).
2. Two-step create (`APPLY/PENDING` draft) + `POST /submit` (matching `T-34`).
