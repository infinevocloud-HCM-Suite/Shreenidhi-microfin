# T-34 — Business application, guarantors, documents, tele-verification: rules and stage forms

| Field | Value |
|---|---|
| Status | DRAFT |
| Phase | C. Business loans (C2) — `docs/order-of-work.md` |
| Loan type | Business |
| Branch | `feature/T-34-business-application` (from `develop`) |
| PR | #… |
| Depends on | `T-33` (MERGED #68), `T-47` (MERGED #28), `T-32` (MERGED #29), `T-07` (MERGED #24), `T-25` (MERGED #61), `T-09` (MERGED #45), `T-36` (MERGED #59), `T-11` (MERGED #66), `T-38` (MERGED #73), `T-37` (MERGED #75); decisions `D-08`, `D-01`, `D-07`, `3`, `A4` (**DECIDED**); open questions `F5`, `I2`, `I4`, `I5`, `I8`, `P7`, `DB4` (**OPEN** — see §15) |
| Approved by / date | |

## 1. Requirement

Branch staff and field agents need to take a **business loan application** for an existing active customer (`T-33`), attach 1–2 guarantors and supporting documents, run **document verification**, and record **tele-verification** calls — all advancing through the core stage engine (`T-47`).

In the legacy app, submitting an application creates or overwrites customer data inline, copies 14 customer fields onto `loan_applications`, checks nothing on guarantor identity or customer status, stores KYC files on Cloudinary, uses free-text stage strings, lets document/tele-verification screens pass the next stage in the request body with no `@PreAuthorize` checks, and has no attempt tracking for tele-verification.

`T-34` delivers:
- `sn_business` tables: `loan_application`, `guarantor`, `guarantor_lock`, `application_file`, `document_verification`, `document_check`, `tele_verification`, and the missing FK `loan_account.application_id → loan_application.id`;
- `BusinessStageSubjectPort implements StageSubjectPort` (`LoanType.BUSINESS`) so `StageEngine` (`T-47`) owns all `current_stage` / `stage_status` / `status` transitions, send-backs, rejections, and `stage_event` history;
- Server-side rules for active customer eligibility, one in-progress application per customer, product terms/ranges/tenure validation, rate override by permission (`loan.rate.override`), guarantor identity & active-guarantee caps, product document checklist verification (`ProductCatalog.documentsFor`), and tele-verification call attempts;
- `CustomerApplicationRow` in `T-33`'s `GET /api/business/customers/{id}/profile` and the `Applications` tab on `CustomerProfilePage` (fulfilling T-33 §2 rule 30);
- Backend APIs and application service logic (`T-34`); reusable React stage forms (`Apply`, `Documents`, `Tele-verification`, `Guarantors`) and `/app/pipeline` route ship in `T-19` where they are mounted and Playwright-tested (§9, §15 Q6).

Users: field agents and branch staff (apply, upload files), document verifiers (verify/send-back/reject), tele-callers (log calls, verify/reject), branch managers and admins (all stages, rate override).

> **Proposed split (OWNER DECISION PENDING):** `XL / 18 days` is large for a single PR. Reviewer-recommended split: **`T-34a`** (application create/edit, guarantors, files, `BusinessStageSubjectPort`, customer profile `applications[]`, and `CustomerProfilePage` Applications tab + Playwright), **`T-34b`** (document verification and tele-verification), and **stage-form FE moved to `T-19`** (resolves Q6).

Out of scope: processing fee, shop verification, disbursement, and fee refund on post-`FEE` rejection (`T-35`, see `KNOWN_GAPS #12` / Q8); the Loan Pipeline screen, mounted stage forms (`Apply`, `Documents`, `Tele-verification`, `Guarantors`), stage tabs, filter bar, `QuoteBox` application wiring, and end-to-end pipeline Playwright tests (`T-19`); migrating legacy applications (`T-13`); group loan applications (`T-43`).

## 2. Business rules

All money values use `BigDecimal` (scale 2, `HALF_UP`, whole rupees where stated). All dates use IST (`AppTime.today(clock)`). Acting user always comes from `CurrentUsers.require()`.

**Customer, branch, and product eligibility (Apply)**
1. **Active customer required.** `customerId` must belong to an existing `sn_business.customer` with `status = ACTIVE`. Call `CustomerReadService.lockActiveCustomer(customerId)` / `find(customerId)` first so a missing customer returns `404 NOT_FOUND`, while an `INACTIVE` or `BLACKLISTED` customer (`canApply == false`) returns `400 CUSTOMER_NOT_ACTIVE`.
2. **One application in progress.** A customer may have at most one `loan_application` whose `status` is `IN_PROGRESS` or `APPROVED` (`uk_loan_app_in_progress_customer`). A second application while one is open → 409 `APPLICATION_IN_PROGRESS`. Once an application is `REJECTED` or `DISBURSED`, the customer may apply again (`F5`).
3. **Max active loans per person (`I2`, §15 Q7).** Read `ProductTerms.maxActiveLoansPerPerson()` from `ProductCatalog.termsOf(productId)`. Count the customer's `sn_business.loan_account` rows in `ACTIVE`, `OVERDUE`, or `NPA`. If `activeLoans >= maxActiveLoansPerPerson` → `400 MAX_ACTIVE_LOANS_REACHED`. *(Differs from legacy §4 D9: `BL-STD` seeds `1`, blocking concurrent active borrowers and renewals/top-ups until policy changes.)*
4. **Branch scope & validity.** `branchId` must be an active branch of type `BUSINESS` or `BOTH` (`BranchReadService.activeBranchIds`) and within `DataScopes.filter(PipelinePermissions.PIPELINE_APPLY_ACT)` (`assertBranch`). `loan_application.branch_id` may differ from `customer.branch_id` when an authorised agent/staff member originates the application at another in-scope branch.
5. **Product & terms.** `productId` must be an active `BUSINESS` product whose `effectiveFrom <= today` (`ProductCatalog.termsOf(productId)`, else `400 PRODUCT_NOT_EFFECTIVE`):
   - `requestedAmount` must be positive whole rupees (`ProductValidator.isWholeRupees`) within `[product.minAmount, product.maxAmount]`, and `tenureMonths` must be in `ProductCatalog.tenuresFor(productId, requestedAmount)`. Otherwise `400 AMOUNT_OUT_OF_RANGE` / `TENURE_NOT_ALLOWED`.
   - `sanctionedAmount` is initially set equal to `requestedAmount` (adjustments at sanction/disbursement belong to `T-35` if needed). `repaymentFrequency` uses the product's default frequency (`DAILY` for business products, read/passed for `T-35` `loan_account` creation); `core.products.api.RateBasis` / `RepaymentFrequency` map via `LedgerEnums` (`KNOWN_GAPS #14`, `#19`).
   - **Interest rate & basis (`P7`, §15 Q4):** If `interestRate` and `rateBasis` are omitted (or match the product defaults), the product's `interestRate` and `rateBasis` are stored with `rateOverriddenBy = null`. If either differs from the product defaults:
     - Caller must hold `LoanPermissions.LOAN_RATE_OVERRIDE` (`loan.rate.override`), else `403 RATE_OVERRIDE_NOT_ALLOWED`.
     - Product must have `allowRateOverride = true`, else `400 PRODUCT_RATE_LOCKED`.
     - If `rateBasis` changes without an explicit `interestRate`, return `400 RATE_REQUIRED` (matching `T-09` rule 11 and legacy `LoanTermsValidator.java:120-123`).
     - `interestRate > 0` and `<= 10` (`MONTHLY`) or `<= 120` (`ANNUAL`), max 4 decimals (same bounds as `ProductValidator`).
     - `rateOverriddenBy` is stamped with `CurrentUser.userId()`.
   - `interestMethod` is copied from `product.interestMethod()` (`FLAT`).
6. **Application number & stage start.** `applicationNumber` is generated via `NumberGenerator.next(NumberKind.APPLICATION, LoanType.BUSINESS, branchId, today)` (`<branchCode>/<FY>/<00001>`). `appliedOn = today`. In the same transaction, `StageEngine.start(new StageRef(BUSINESS, app.getId()))` moves the application from `null` to `DOCUMENTS / PENDING / IN_PROGRESS` (writing `stage_event` `seq = 1`, `START`, and `audit_log`).
7. **Terms accepted & existing loan info.** `termsAccepted` must be `true` (`400 TERMS_NOT_ACCEPTED`). `loanPurpose`, `shopAddress`, and customer's `businessName`/`businessType` (`T-33`) remain optional at `APPLY`. If `hasExistingLoan = true`, `existingLoanAmount > 0` is required. `monthlyIncome` (`>= 0`) and `yearsInBusiness` (`>= 0`) are optional New fields stored for review without blocking (`I8`).

**Guarantors (D3, I5)**
8. **Count & sequence.** Every business application requires **1 or 2 active guarantors** (`seq_no` `1` and optionally `2`, `active = 1`). `0` or `> 2` → 400 `GUARANTOR_COUNT_INVALID`.
9. **Identity & lookups.** For each guarantor: `name`, `phone`, `aadhaarNumber`, and `relation` are required; `panNumber` (optional), `occupation` (optional, free text `VARCHAR(100)`, §15 Q2), and `address` (optional). No `date_of_birth` column exists on `guarantor` (matching legacy `Guarantor.java`), so guarantor age `>= 18` is not server-enforced (§15 Q3).
   - `IdentityRules` normalises and validates `aadhaarNumber` (12 digits + Verhoeff), `phone` (10 digits starting 6–9), and optional `panNumber` (`AAAAA9999A`). Invalid → `400 FieldValidationException`.
   - `relation` must be an active `lookup_value` of type `RELATION` (`LookupService.exists`). When `relation = 'OTHER'`, `relationOther` is required (non-blank, `<= 100` chars).
10. **Cannot self-guarantee or duplicate.** A guarantor's normalised `aadhaarNumber` must not equal the applicant customer's `aadhaarNumber` (400 `SELF_GUARANTOR`), and two active guarantors on the same application must not share an `aadhaarNumber` (400 `DUPLICATE_GUARANTOR`).
11. **Blacklisted guarantor refused (`T-33` rule 17).** If `CustomerReadService.isBlacklistedAadhaar(aadhaarNumber)` is `true` → 400 `GUARANTOR_BLACKLISTED`.
12. **Active guarantee cap & locking (I5).** Before counting, lock the `sn_business.guarantor_lock` row(s) for all normalised guarantor Aadhaar numbers (`SELECT ... FOR UPDATE` in lexicographical order of `aadhaar_number`, ensuring the lock row exists first via `REQUIRES_NEW`), so concurrent applications from *different* customers cannot exceed the cap. Count active guaranteed exposures for `aadhaarNumber` across `sn_business.guarantor g JOIN sn_business.loan_application a` where `g.active = 1` and (`a.status IN ('IN_PROGRESS', 'APPROVED')` **or** (`a.status = 'DISBURSED'` and the linked `sn_business.loan_account` has `status IN ('ACTIVE', 'OVERDUE', 'NPA')`)). If `count >= 2` (excluding the current application on edit) → 400 `GUARANTOR_LIMIT_REACHED`.
13. **Link to existing customer (`DB4`).** If `aadhaarNumber` matches an existing `sn_business.customer` (`CustomerReadService.findIdByAadhaar`), `guarantor.customerId` is populated with that customer's `id`; otherwise `null`.

**Files & edits while in APPLY / SENT_BACK**
14. **Edit on send-back (`PUT /api/business/applications/{id}`).**
    - Allowed only when `currentStage = 'APPLY'`, `stageStatus = 'SENT_BACK'`, and `status = 'IN_PROGRESS'`, by a user holding `pipeline.apply.act` in branch/own scope, with matching `version` (else 409 `CONFLICT`).
    - `customerId` and `branchId` are **immutable** (not accepted in `BusinessApplicationUpdateRequest`; `application_number` embeds `<branchCode>`).
    - **Unchanged rate/basis:** Check `loan.rate.override` (`403 RATE_OVERRIDE_NOT_ALLOWED`), `product.allowRateOverride` (`400 PRODUCT_RATE_LOCKED`), and product rate bounds **only when `interestRate` or `rateBasis` differs from the application's stored values** (or `productId` changes). If unchanged, keep stored `interestRate`, `rateBasis`, and `rateOverriddenBy` even if a manager overrode the rate earlier or the product default has since changed.
    - **Guarantor replacement without breaking FKs:** Match incoming guarantors by `seq_no` (`1`, `2`): if the active guarantor at `seq_no` has the same normalised `aadhaarNumber`, update that row in place (preserving `guarantor.id` and its files). If the `aadhaarNumber` changed or `seq_no = 2` was removed, soft-deactivate the old guarantor (`active = 0`, `deactivated_at = now`, `deactivated_by = userId`), auto-soft-remove any active `application_file` rows linked to that old `guarantor_id` (`remove_reason = 'Guarantor replaced on resubmit'`), and insert the new active guarantor row.
    - Re-validates rules 3–13, then calls `StageEngine.complete(ref, "APPLY", remarks)` → `DOCUMENTS / PENDING`.
15. **Application files & stage gating.** Files attached to an application (`APPLICANT`, `GUARANTOR`, `SHOP`) are validated against active `FILE_TYPE` lookups (legacy `FileType.BUSINESS_PROOF_FILE` maps to `OTHER`):
    - `APPLICANT`: `PHOTO`, `AADHAAR`, `PAN`, `ADDRESS_PROOF`, `SIGNATURE`, `BANK_STATEMENT`, `CHEQUE`, `OTHER`.
    - `GUARANTOR`: `AADHAAR`, `SIGNATURE`, `PHOTO`, `OTHER` (with `guarantorId` required and belonging to an **active** guarantor of the application).
    - `SHOP`: `SHOP_FRONT`, `SHOP_INSIDE`, `OTHER`.
    - **Stage × action restriction (upload and remove):** Both `POST /files` and `POST /files/{fileId}/remove` require `status = IN_PROGRESS` (`APPROVED`, `REJECTED`, `DISBURSED` → `400 APPLICATION_CLOSED`; note `StageEngine` sets `APPROVED` only when entering `DISBURSEMENT`, so at `SHOP_VERIFICATION` `status` is still `IN_PROGRESS`):

      | Current stage (`status = IN_PROGRESS`) | Allowed `appliesTo` | Required permission (`hasAuthority` + branch/own scope) |
      |---|---|---|
      | `APPLY` | `APPLICANT`, `GUARANTOR`, `SHOP` | `pipeline.apply.act` |
      | `DOCUMENTS` | `APPLICANT`, `GUARANTOR`, `SHOP` | `pipeline.apply.act` **or** `pipeline.documents.act` |
      | `SHOP_VERIFICATION` | `SHOP` only (`APPLICANT`/`GUARANTOR` → `400 STAGE_FILES_LOCKED`) | `pipeline.shop_verification.act` (stage owned by `T-35`) |
      | Any other stage (`TELE_VERIFICATION`, `FEE`, `DISBURSEMENT`) | None | Refused with `400 STAGE_FILES_LOCKED` |

    - Stored via `FileUploadService.store(FileCategory.LOAN_DOCUMENT, file)` (`T-25` compression/type/size checks). Max **30 active files per application**.
    - Soft remove (`active = 0`, `removeReason` 5–200 chars); view links issued via `FileLinks.issue(new FileRef("sn_business", "application_file", ...))`, logging `FILE_VIEW` in `audit_log`.

**Document verification (Stage `DOCUMENTS`)**
16. **State, version, permission & blacklist recheck.** Allowed only when `currentStage = 'DOCUMENTS'` and `stageStatus IN ('PENDING', 'SENT_BACK')`, with matching `version` (else 409 `CONFLICT`, catching stale screens even if sent back to `APPLY` and returned to `DOCUMENTS`). Requires `pipeline.documents.act` in scope. Before `APPROVED` completes, recheck `CustomerReadService.canApply(customerId)` (else 400 `CUSTOMER_NOT_ACTIVE`) and `CustomerReadService.isBlacklistedAadhaar` for every active guarantor (else 400 `GUARANTOR_BLACKLISTED`); `CORRECTION` and `REJECTED` remain allowed.
17. **Mandatory checklist check (`ProductCatalog.documentsFor`).** Read `ProductCatalog.documentsFor(app.productId(), "APPLY")`:
    - Every entry in `checks[]` must reference an active file of this customer (`CUSTOMER_FILE`) or application (`APPLICATION_FILE`). When `result = APPROVED`, every entry in `checks[]` must have `result = OK` (else 400 `DOCUMENT_CHECK_NOT_OK`).
    - **Explicit `OK` check required per mandatory item:** When `result = APPROVED`, for **every** mandatory `DocumentRequirement` (`mandatory = true`):
      - `appliesTo = APPLICANT`: at least one active `customer_file` or `application_file` (`applies_to = 'APPLICANT'`) of `documentType` must exist **and have an `OK` entry in `checks[]`** (an empty `checks: []` is refused).
      - `appliesTo = GUARANTOR`: for **each active guarantor**, at least one active `application_file` (`applies_to = 'GUARANTOR'`, `guarantor_id = g.id`) of `documentType` must exist **and have an `OK` entry in `checks[]`**.
      - Otherwise → 400 `MANDATORY_DOCUMENTS_MISSING`.
    - On `APPROVED` pass: saves `document_verification` + `document_check` rows and calls `StageEngine.complete(ref, "DOCUMENTS", remarks)` → `TELE_VERIFICATION / PENDING`.
    - On `CORRECTION`: `remarks` required (5–500 chars); saves verification round and calls `StageEngine.sendBack(ref, "DOCUMENTS", "APPLY", remarks)`.
    - On `REJECTED`: `remarks` required (5–500 chars); saves verification round and calls `StageEngine.reject(ref, "DOCUMENTS", remarks)`.

**Tele-verification (Stage `TELE_VERIFICATION`)**
18. **State, version, permission & blacklist recheck.** Allowed only when `currentStage = 'TELE_VERIFICATION'` and `stageStatus IN ('PENDING', 'SENT_BACK')`, with matching `version` (else 409 `CONFLICT`). Requires `pipeline.tele_verification.act` in scope. Before `COMPLETE`, recheck `canApply(customerId)` and `isBlacklistedAadhaar` for all active guarantors.
19. **Per-person call records (bound to `guarantor_id` & `phone_called`).** Each submission logs `tele_verification` row(s) for active subjects (`APPLICANT`, `GUARANTOR_1`, and `GUARANTOR_2` when active `seq_no = 2` exists; no duplicate `person` in one request):
    - Stores `guarantor_id` (`NULL` for `APPLICANT`; active `guarantor.id` for `GUARANTOR_1` / `GUARANTOR_2`), `phone_called` (snapshotted from the current customer / guarantor `phone`), `call_date = today`, `called_at = now`, `called_by = CurrentUser.userId()`, `result` in `{VERIFIED, NOT_VERIFIED, UNREACHABLE, REFUSED, CALL_BACK}`, `next_call_on` (required `>= today` when `UNREACHABLE` or `CALL_BACK`), and `remarks`.
    - **Which attempts count after resubmission / phone edit:** Only attempts whose `guarantor_id` matches the **current active** guarantor at that `seq_no` (or `NULL` for `APPLICANT`) **and** whose `phone_called` equals that person's **current** `phone` count toward `VERIFIED` status and `attempt_no` / `pipeline.tele_max_attempts`. A replaced guarantor or a customer whose phone changed starts fresh at `attempt_no = 1`.
20. **Tele-verification action matrix (`action × results × failed attempts`, `max = pipeline.tele_max_attempts`, default `3`, §15 Q5):**
    Only **failed** (`!= VERIFIED`) attempts count toward `max`; a `VERIFIED` call is **always accepted** (through either `LOG_ATTEMPT` or `COMPLETE`) even if `max` failed attempts already exist (`attempt_no` keeps incrementing sequentially).

| Action | Allowed `attempts[]` results & preconditions | Stage transition & result |
|---|---|---|
| `LOG_ATTEMPT` | `attempts[]` non-empty; **no** entry may be `NOT_VERIFIED` or `REFUSED` (`400 TELE_USE_REJECT_ACTION`); for any non-`VERIFIED` entry (`UNREACHABLE`, `CALL_BACK`), `priorFailedCount + 1 <= max` (else `400 TELE_MAX_ATTEMPTS_REACHED`); a `VERIFIED` entry is always accepted; `nextCallOn >= today` required for `UNREACHABLE` / `CALL_BACK` | Inserts `tele_verification` row(s); stays `TELE_VERIFICATION / PENDING`; writes `audit_log` (`UPDATE`) |
| `COMPLETE` | **No** entry in `attempts[]` may be non-`VERIFIED` (`400 TELE_NOT_ALL_VERIFIED`); a `VERIFIED` entry is always accepted even when prior failed attempts equal `max`; after applying `attempts[]`, **every** active subject (`APPLICANT`, `GUARANTOR_1`, and `GUARANTOR_2` if active) has latest valid attempt `result = VERIFIED` | Inserts any `attempts[]` row(s); calls `StageEngine.complete(ref, "TELE_VERIFICATION", remarks)` → `FEE / PENDING` |
| `REJECT` | `remarks` required (5–500 chars); **cannot** reject when every active subject has latest valid attempt `result = VERIFIED` (`400 TELE_CANNOT_REJECT_ALL_VERIFIED`); requires at least one valid attempt/entry with `NOT_VERIFIED`/`REFUSED` or at least one active subject having reached `max` failed attempts without `VERIFIED`; rejecting a non-`VERIFIED` entry beyond `max` is allowed with `REJECT` | Inserts any `attempts[]` row(s); calls `StageEngine.reject(ref, "TELE_VERIFICATION", remarks)` → `FAILED / REJECTED` |

**One writer & visibility**
21. **Stage state integrity (`T-47` rule 12) & generic pipeline endpoints.** Application code in `business` never sets `current_stage`, `stage_status`, or `status` outside `BusinessStageSubjectPort.apply(...)`. Generic `PipelineController` `POST /api/pipeline/applications/{id}/send-back` and `POST /api/pipeline/applications/{id}/reject` (`T-47`) work on business applications for any active stage (including sending back from `TELE_VERIFICATION` to `DOCUMENTS` or `APPLY`), enforcing `StageEngine` rules (`1–500` char reason, barriers, `stage_event` + `audit_log`, and `@Version` bump in `BusinessStageSubjectPort.apply`). By design (`T-47`), generic `/reject` and `/send-back` do **not** enforce `T-34`'s rule 20 `TELE_VERIFICATION` reject preconditions or `5–500` remark minimum, and write no `document_verification` / `tele_verification` rows. Processing fee refund on rejection after `FEE` (`KNOWN_GAPS #12`) is out of scope for `T-34` and assigned to `T-35` (§15 Q8).
22. **Data scope (`pipeline.view` & customer profile).** `ALL`: all applications. `BRANCH`: applications whose `branch_id` is in the caller's branches. `OWN`: applications created by `CurrentUser.userId()` (`created_by = userId`) within their branches (`ScopeSpecifications.of`). Aadhaar and PAN on customer/guarantor summaries are masked (`Mask.aadhaar`, `Mask.pan`) unless the caller holds `customer.view_full_id`. On `T-33`'s `GET /api/business/customers/{id}/profile`, `applications[]` is populated **only** if the caller holds `pipeline.view` and is filtered by `DataScopes.filter(PipelinePermissions.PIPELINE_VIEW)` (empty `[]` if the caller lacks `pipeline.view` or the applications fall outside `pipeline.view` scope).

## 3. Legacy behaviour (reference)

`J` = `be-main/src/main/java/sreenidhi/microfinanceSystem`, `F` = `fe-main/src`.

| # | Rule as the legacy app does it | Legacy code (`file:line`) | Kept? |
|---|---|---|---|
| 1 | Submitting an application requires at least 1 guarantor; max 2 guarantors on form | `J/service/impl/LoanApplicationServiceImpl.java:74-76`; `F/LoanApplication/GuarantorInfo.jsx:32-45` (`guarantor1*` / `guarantor2*` props); `F/LoanApplication/LoanApplication.jsx:219,360-364` | Yes (rule 8) |
| 2 | Guarantor Aadhaar allowed on at most 2 active loans or in-progress applications (rejected/failed excluded) | `J/service/impl/LoanApplicationServiceImpl.java:96-108`; `J/repository/GuarantorRepository.java:16-28` | Yes (rule 12) |
| 3 | Branch access checked against user's mapped branches (`canUseBranch`); acting user from JWT | `J/service/impl/LoanApplicationServiceImpl.java:78-92` | Yes, via `DataScopes` (rule 4) |
| 4 | Only one in-progress application per customer (`existsInProgressByCustomerId`, excludes rejected/failed/`Disbursement`+`Completed`); **no** `maxActiveLoans` check | `J/repository/LoanApplicationRepository.java:93-100`; `J/serviceimpl/customer/CustomerServiceImpl.java:145,199` | In-progress check yes + DB unique key (rule 2); `maxActiveLoans` added (§4 D9) |
| 5 | Loan terms: amount > 0, whole rupees, `<= maxLoanAmount`; tenure allowed for amount range; rate/basis override only by ADMIN/APPROVAL_MANAGER, else silently uses Settings defaults (`10%` monthly / `120%` annual caps); rate required if basis changed | `J/serviceimpl/settings/LoanTermsValidator.java:94-166` (basis check `:120-123`) | Changed: product-driven via `ProductCatalog`, permission `loan.rate.override`, explicit 403/400 (rule 5) |
| 6 | Submits directly into `Document Verification` / `Pending` (`APPLY` counted as done) | `J/service/impl/LoanApplicationServiceImpl.java:126-127` | Yes, via `StageEngine.start` (rule 6) |
| 7 | Copies 14 customer fields onto `loan_applications`, creates/overwrites `customer` inline, requires business name/type/address + address proof + loan purpose + bank statement + signed cheques + applicant signature in Apply wizard (`BUSINESS_PROOF_FILE` allowed); stores files on Cloudinary | `J/model/LoanApplication.java:20-53`; `J/service/impl/LoanApplicationServiceImpl.java:94,154-190`; `F/LoanApplication/BusinessDetails.jsx:65-79`; `LoanDetails.jsx:157-164`; `TermsConditions.jsx:339` | Changed: references `T-33` `customer_id`, private `FileStore`; fields/docs checked per §4 D10 |
| 8 | `LoanApplication.loanAmount` and `existingLoanAmount` stored as `Double` | `J/model/LoanApplication.java:39,42` | No: `DECIMAL(15,2)` / `BigDecimal` |
| 9 | Document verification has no `@PreAuthorize`, no per-document checklist or verification record table, and overwrites `loan_applications` fields inline | `J/controller/DocumentVerificationController.java:11-55`; `J/service/impl/DocumentVerificationServiceImpl.java:59-89,193-241` | Changed: `pipeline.documents.act`, `document_verification` + `document_check`, product checklist, edits via `APPLY` send-back (rules 14, 16, 17) |
| 10 | Televerification has no `@PreAuthorize`, flattens customer/guarantor1/guarantor2 names/phones into one row, takes `newCurrentStage`/`newStageStatus` from DTO, fails entire stage if any person != `Verified` (incl. `Customer Unreachable` / `Call Back Required`) | `J/controller/TeleverificationController.java:9-40`; `J/service/impl/TeleverificationServiceImpl.java:28-80`; `F/pages/Televerification.jsx:237,483-514` | Changed: `pipeline.tele_verification.act`, normalised per-person rows with `attempt_no`, `LOG_ATTEMPT` keeps `PENDING`, `StageEngine` transitions (rules 18–20) |
| 11 | Guarantor `aadhar` only regex-checked in browser (`^[2-9]\d{11}$`), no Verhoeff, no PAN, `relation` hard-coded in JSX | `F/LoanApplication/GuarantorInfo.jsx:19-27,80-85` | Changed: server `IdentityRules` + Verhoeff, optional PAN, `RELATION` lookup (rule 9) |
| 12 | `hasExistingLoan`, `existingLoanAmount`, `existingLoanProvider`, `existingLoanEndDate` stored on `loan_applications`; legacy business has no `monthly_income` or `years_in_business` (`monthly_income` exists only on group `MemberRequest`) | `J/model/LoanApplication.java:41-46` | Existing-loan fields kept; `monthly_income` & `years_in_business` are **New** for business (rule 7) |

## 4. Differs from legacy

| # | Legacy | New | Why (issue / decision) |
|---|---|---|---|
| D1 | Copies customer fields onto `loan_applications` and creates/updates `customer` on submit | References `sn_business.customer(id)`; customer must exist and be `ACTIVE` (new customer created via `T-33` `POST /api/business/customers`) | `T-33` D1, `database.md`: single customer master, no stale copies |
| D2 | Free-text `currentStage` / `stageStatus` set by controller DTOs | `StageEngine` (`T-47`) + `BusinessStageSubjectPort` | `T-47`, `architecture.md` §7: server-enforced pipeline & audit |
| D3 | Rate override checks role names (`ADMIN`, `APPROVAL_MANAGER`) and silently ignores unauthorised input | Checks `loan.rate.override` + `product.allowRateOverride`; returns 403/400 (`RATE_REQUIRED` if basis changes without rate) | `CLAUDE.md` rule 5, `T-03`, `T-09`, `P7` |
| D4 | Cloudinary public URLs, browser-only 100 KB shrink | `FileUploadService` (`T-25`) + `FileLinks` signed 5-min URLs + `FILE_VIEW` audit | `T-25`, `T-33`, `architecture.md` §3 |
| D5 | No `document_verification` / `document_check` tables; Document Verification edits customer/app inline | Normalised `document_verification` + `document_check` against `ProductCatalog.documentsFor`; corrections go via `SEND_BACK` to `APPLY` | `database.md`, `T-32`, `T-47` |
| D6 | Flattened `televerification_records` with customer/guarantor name copies, no attempt tracking, and stage fails immediately on any non-Verified status (incl. Unreachable / Call Back) | Normalised `tele_verification` per `(application_id, person, subject_key, attempt_no)`, `called_by` from `CurrentUser`; `LOG_ATTEMPT` keeps stage `PENDING` until `COMPLETE` or `REJECT` | `database.md`, `CLAUDE.md` rule 4, `F5` (§15 Q5) |
| D7 | No `application_number`; `loan_applications.id` shown directly | `<branch>/<FY>/<seq>` via `NumberGenerator(APPLICATION)` | `D-12`, `T-07` |
| D8 | Guarantor has no Verhoeff checksum, no blacklist check, no self-guarantee guard | Server Verhoeff, `isBlacklistedAadhaar` refused, self-guarantee refused, optional `guarantor.customer_id` link | `T-33` §15 Q4, `I3`, `DB4` |
| D9 | Blocks only a second open application (`Disbursement`+`Completed` excluded); active borrowers can apply again with no active-loan limit | Enforces `product.maxActiveLoansPerPerson` (`BL-STD` seeds `1`), blocking concurrent active loans (including renewals/top-ups unless product limit/renewal policy changes) | `T-32` (`V5` seed), `I2` (§15 Q7) |
| D10 | Apply wizard requires business name/type/address, address proof type/file, loan purpose, bank statement, signed cheques, and applicant signature before submit (`BUSINESS_PROOF_FILE` accepted) | Customer `businessName`/`businessType` (`T-33`), `loanPurpose`, and `shopAddress` stay optional at `APPLY`; files are validated at `DOCUMENTS` approval against `ProductCatalog.documentsFor(productId, "APPLY")` (`SIGNATURE` not required unless seeded in `BL-STD`; legacy `BUSINESS_PROOF_FILE` maps to `OTHER`) | `T-33` nullable business fields + `T-32` product checklist (`V5`) |

## 5. Database

All new tables live in `sn_business` (UTF-8mb4, `utf8mb4_0900_ai_ci`, who-did-it columns on every table).

| Schema.table | New/Changed | Columns / notes |
|---|---|---|
| `sn_business.loan_application` | New | `id` PK · `application_number` U · `customer_id` FK→`customer` · `branch_id` · `product_id` · `requested_amount` · `sanctioned_amount` ∅ · `interest_rate` · `rate_basis` · `interest_method` · `rate_overridden_by` ∅ · `tenure_months` · `loan_purpose` ∅ · `has_existing_loan` · `existing_loan_amount` ∅ · `existing_loan_provider` ∅ · `existing_loan_end_date` ∅ · `shop_address` ∅ · `years_in_business` ∅ · `monthly_income` ∅ · `terms_accepted` · `current_stage` ∅ · `stage_status` · `status` · `rejection_reason` ∅ · `applied_on` · `migrated_from` U ∅ · `in_progress_customer_id` generated U · `version` · who-did-it |
| `sn_business.guarantor` | New | `id` PK · `application_id` FK→`loan_application` · `seq_no` (1, 2) · `customer_id` FK→`customer` ∅ · `name` · `phone` · `aadhaar_number` · `pan_number` ∅ · `relation` · `relation_other` ∅ · `occupation` ∅ · `address` ∅ · `active` · `deactivated_at` ∅ · `deactivated_by` ∅ · `active_seq_key` generated U · `active_aadhaar_key` generated U · I(`aadhaar_number`) · who-did-it |
| `sn_business.guarantor_lock` | New | `aadhaar_number` CHAR(12) PK · `created_at` · `created_by` (row-lock anchor preventing concurrent cap races across different customers) |
| `sn_business.application_file` | New | `id` PK · `application_id` FK→`loan_application` · `guarantor_id` FK→`guarantor` ∅ · `applies_to` (`APPLICANT`, `GUARANTOR`, `SHOP`) · `file_type` · `storage_key` U · `file_name` · `content_type` · `size_bytes` · `original_size_bytes` · `sha256` · `uploaded_at` · `active` · `removed_at` ∅ · `removed_by` ∅ · `remove_reason` ∅ · `migrated_from` U ∅ · who-did-it |
| `sn_business.document_verification` | New | `id` PK · `application_id` FK→`loan_application` · `round_no` · `result` (`APPROVED`, `CORRECTION`, `REJECTED`) · `remarks` ∅ · `verified_by` · `verified_on` · `verified_at` · U(`application_id`, `round_no`) · who-did-it |
| `sn_business.document_check` | New | `id` PK · `verification_id` FK→`document_verification` · `file_source` (`CUSTOMER_FILE`, `APPLICATION_FILE`) · `file_id` · `result` (`OK`, `REJECTED`) · `remarks` ∅ · U(`verification_id`, `file_source`, `file_id`) · who-did-it |
| `sn_business.tele_verification` | New | `id` PK · `application_id` FK→`loan_application` · `person` (`APPLICANT`, `GUARANTOR_1`, `GUARANTOR_2`) · `guarantor_id` FK→`guarantor` ∅ · `phone_called` CHAR(10) · `attempt_no` · `subject_key` generated (`IFNULL(guarantor_id, 0)`) · `call_date` · `called_at` · `called_by` · `result` (`VERIFIED`, `NOT_VERIFIED`, `UNREACHABLE`, `REFUSED`, `CALL_BACK`) · `next_call_on` ∅ · `remarks` ∅ · U(`application_id`, `person`, `subject_key`, `attempt_no`) · who-did-it |
| `sn_business.loan_account` | Changed | Add `CONSTRAINT fk_loan_account_application FOREIGN KEY (application_id) REFERENCES sn_business.loan_application (id)` |
| `sn_core.app_setting` | Changed (seed) | Add `pipeline.tele_max_attempts` (`INT`, `'3'`) |
| `sn_core.permission` | Changed (seed) | Add `pipeline.view` (`SCREEN`, `BOTH`, sort `595`, `scope_applies = 1`) and grant to `ADMIN` |

> **Flyway version note:** Drafted as `V23` (`develop` already has `V21__T-37_cash_handover.sql` merged in PR #75, and `T-12` claims `V22`). Renumber to the next free `V<n>` at `/build` time if merge order changes.

```sql
-- backend/src/main/resources/db/migration/V23__T-34_business_application.sql
-- T-34: business loan applications, guarantors, application files, document verification, tele-verification,
-- loan_account.application_id FK, pipeline.view permission, and pipeline.tele_max_attempts setting.
-- created_by = 1 (system user, T-07).

SET @now = CURRENT_TIMESTAMP(3);

-- ===================================================================== loan_application
CREATE TABLE sn_business.loan_application (
    id                      BIGINT        NOT NULL AUTO_INCREMENT,
    application_number      VARCHAR(30)   NOT NULL,
    customer_id             BIGINT        NOT NULL,
    branch_id               BIGINT        NOT NULL,                 -- sn_core.branch (no cross-schema FK)
    product_id              BIGINT        NOT NULL,                 -- sn_core.loan_product (no cross-schema FK)
    requested_amount        DECIMAL(15,2) NOT NULL,
    sanctioned_amount       DECIMAL(15,2) NULL,
    interest_rate           DECIMAL(9,4)  NOT NULL,
    rate_basis              VARCHAR(30)   NOT NULL,                 -- MONTHLY, ANNUAL
    interest_method         VARCHAR(30)   NOT NULL DEFAULT 'FLAT',
    rate_overridden_by      BIGINT        NULL,                     -- sn_core.users.id when overridden
    tenure_months           INT           NOT NULL,
    loan_purpose            VARCHAR(200)  NULL,
    has_existing_loan       TINYINT(1)    NOT NULL DEFAULT 0,
    existing_loan_amount    DECIMAL(15,2) NULL,
    existing_loan_provider  VARCHAR(150)  NULL,
    existing_loan_end_date  DATE          NULL,
    shop_address            VARCHAR(500)  NULL,
    years_in_business       INT           NULL,
    monthly_income          DECIMAL(15,2) NULL,
    terms_accepted          TINYINT(1)    NOT NULL DEFAULT 0,
    current_stage           VARCHAR(30)   NULL,                     -- managed solely by StageEngine via StageSubjectPort
    stage_status            VARCHAR(20)   NOT NULL DEFAULT 'PENDING',
    status                  VARCHAR(20)   NOT NULL DEFAULT 'IN_PROGRESS',
    rejection_reason        VARCHAR(500)  NULL,
    applied_on              DATE          NOT NULL,
    migrated_from           VARCHAR(50)   NULL,
    in_progress_customer_id BIGINT        GENERATED ALWAYS AS (
        CASE WHEN status IN ('IN_PROGRESS', 'APPROVED') THEN customer_id ELSE NULL END
    ) STORED,
    version                 BIGINT        NOT NULL DEFAULT 0,
    created_at DATETIME(3) NOT NULL, created_by BIGINT NOT NULL, updated_at DATETIME(3) NULL, updated_by BIGINT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_loan_app_number (application_number),
    UNIQUE KEY uk_loan_app_migrated_from (migrated_from),
    UNIQUE KEY uk_loan_app_in_progress_customer (in_progress_customer_id),
    KEY ix_loan_app_customer (customer_id),
    KEY ix_loan_app_branch_stage (branch_id, current_stage, status),
    KEY ix_loan_app_status (status),
    KEY ix_loan_app_created_by (created_by),
    CONSTRAINT fk_loan_app_customer    FOREIGN KEY (customer_id) REFERENCES sn_business.customer (id),
    CONSTRAINT ck_loan_app_rate_basis  CHECK (rate_basis IN ('MONTHLY', 'ANNUAL')),
    CONSTRAINT ck_loan_app_method      CHECK (interest_method IN ('FLAT')),
    CONSTRAINT ck_loan_app_stage_stat  CHECK (stage_status IN ('PENDING', 'SENT_BACK', 'DONE', 'FAILED')),
    CONSTRAINT ck_loan_app_status      CHECK (status IN ('IN_PROGRESS', 'APPROVED', 'REJECTED', 'DISBURSED')),
    CONSTRAINT ck_loan_app_amounts     CHECK (requested_amount > 0 AND (sanctioned_amount IS NULL OR sanctioned_amount > 0))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- ===================================================================== guarantor & guarantor_lock
CREATE TABLE sn_business.guarantor (
    id                 BIGINT       NOT NULL AUTO_INCREMENT,
    application_id     BIGINT       NOT NULL,
    seq_no             INT          NOT NULL,                         -- 1, 2
    customer_id        BIGINT       NULL,                             -- linked sn_business.customer if Aadhaar matches
    name               VARCHAR(150) NOT NULL,
    phone              CHAR(10)     NOT NULL,
    aadhaar_number     CHAR(12)     NOT NULL,
    pan_number         CHAR(10)     NULL,
    relation           VARCHAR(40)  NOT NULL,                         -- lookup_value.code of RELATION
    relation_other     VARCHAR(100) NULL,
    occupation         VARCHAR(100) NULL,
    address            VARCHAR(500) NULL,
    active             TINYINT(1)   NOT NULL DEFAULT 1,
    deactivated_at     DATETIME(3)  NULL,
    deactivated_by     BIGINT       NULL,
    active_seq_key     INT          GENERATED ALWAYS AS (IF(active = 1, seq_no, NULL)) STORED,
    active_aadhaar_key CHAR(12)     GENERATED ALWAYS AS (IF(active = 1, aadhaar_number, NULL)) STORED,
    created_at DATETIME(3) NOT NULL, created_by BIGINT NOT NULL, updated_at DATETIME(3) NULL, updated_by BIGINT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_guarantor_app_seq (application_id, active_seq_key),
    UNIQUE KEY uk_guarantor_app_aadhaar (application_id, active_aadhaar_key),
    KEY ix_guarantor_aadhaar (aadhaar_number, active),
    KEY ix_guarantor_customer (customer_id),
    CONSTRAINT fk_guarantor_app      FOREIGN KEY (application_id) REFERENCES sn_business.loan_application (id),
    CONSTRAINT fk_guarantor_customer FOREIGN KEY (customer_id)    REFERENCES sn_business.customer (id),
    CONSTRAINT ck_guarantor_seq      CHECK (seq_no IN (1, 2)),
    CONSTRAINT ck_guarantor_active   CHECK (active IN (0, 1)),
    CONSTRAINT ck_guarantor_deact    CHECK ((active = 1 AND deactivated_at IS NULL)
                                         OR (active = 0 AND deactivated_at IS NOT NULL))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE sn_business.guarantor_lock (
    aadhaar_number CHAR(12)    NOT NULL,
    created_at     DATETIME(3) NOT NULL,
    created_by     BIGINT      NOT NULL,
    PRIMARY KEY (aadhaar_number)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- ===================================================================== application_file
CREATE TABLE sn_business.application_file (
    id                  BIGINT       NOT NULL AUTO_INCREMENT,
    application_id      BIGINT       NOT NULL,
    guarantor_id        BIGINT       NULL,
    applies_to          VARCHAR(20)  NOT NULL,                    -- APPLICANT, GUARANTOR, SHOP
    file_type           VARCHAR(40)  NOT NULL,                    -- lookup_value.code of FILE_TYPE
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
    migrated_from       VARCHAR(50)  NULL,
    created_at DATETIME(3) NOT NULL, created_by BIGINT NOT NULL, updated_at DATETIME(3) NULL, updated_by BIGINT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_app_file_storage_key (storage_key),
    UNIQUE KEY uk_app_file_migrated_from (migrated_from),
    KEY ix_app_file_app (application_id, active, applies_to, file_type),
    KEY ix_app_file_guarantor (guarantor_id),
    CONSTRAINT fk_app_file_app       FOREIGN KEY (application_id) REFERENCES sn_business.loan_application (id),
    CONSTRAINT fk_app_file_guarantor FOREIGN KEY (guarantor_id)   REFERENCES sn_business.guarantor (id),
    CONSTRAINT ck_app_file_applies   CHECK (applies_to IN ('APPLICANT', 'GUARANTOR', 'SHOP')),
    CONSTRAINT ck_app_file_guarantor CHECK ((applies_to = 'GUARANTOR' AND guarantor_id IS NOT NULL)
                                         OR (applies_to <> 'GUARANTOR' AND guarantor_id IS NULL)),
    CONSTRAINT ck_app_file_active    CHECK (active IN (0, 1)),
    CONSTRAINT ck_app_file_removed   CHECK ((active = 1 AND removed_at IS NULL)
                                         OR (active = 0 AND removed_at IS NOT NULL AND remove_reason IS NOT NULL))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- ===================================================================== document_verification & document_check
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
    CONSTRAINT ck_doc_verif_result CHECK (result IN ('APPROVED', 'CORRECTION', 'REJECTED'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE sn_business.document_check (
    id              BIGINT       NOT NULL AUTO_INCREMENT,
    verification_id BIGINT       NOT NULL,
    file_source     VARCHAR(20)  NOT NULL,                        -- CUSTOMER_FILE, APPLICATION_FILE
    file_id         BIGINT       NOT NULL,
    result          VARCHAR(20)  NOT NULL,                        -- OK, REJECTED
    remarks         VARCHAR(300) NULL,
    created_at DATETIME(3) NOT NULL, created_by BIGINT NOT NULL, updated_at DATETIME(3) NULL, updated_by BIGINT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_doc_check_file (verification_id, file_source, file_id),
    CONSTRAINT fk_doc_check_verif  FOREIGN KEY (verification_id) REFERENCES sn_business.document_verification (id),
    CONSTRAINT ck_doc_check_source CHECK (file_source IN ('CUSTOMER_FILE', 'APPLICATION_FILE')),
    CONSTRAINT ck_doc_check_result CHECK (result IN ('OK', 'REJECTED'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- ===================================================================== tele_verification
CREATE TABLE sn_business.tele_verification (
    id             BIGINT       NOT NULL AUTO_INCREMENT,
    application_id BIGINT       NOT NULL,
    person         VARCHAR(20)  NOT NULL,                         -- APPLICANT, GUARANTOR_1, GUARANTOR_2
    guarantor_id   BIGINT       NULL,                             -- active guarantor.id when person is GUARANTOR_1/2
    phone_called   CHAR(10)     NOT NULL,                         -- snapshot of phone number called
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
    KEY ix_tele_verif_app (application_id),
    KEY ix_tele_verif_guarantor (guarantor_id),
    CONSTRAINT fk_tele_verif_app       FOREIGN KEY (application_id) REFERENCES sn_business.loan_application (id),
    CONSTRAINT fk_tele_verif_guarantor FOREIGN KEY (guarantor_id)   REFERENCES sn_business.guarantor (id),
    CONSTRAINT ck_tele_verif_person    CHECK (person IN ('APPLICANT', 'GUARANTOR_1', 'GUARANTOR_2')),
    CONSTRAINT ck_tele_verif_guarantor CHECK ((person = 'APPLICANT' AND guarantor_id IS NULL)
                                           OR (person IN ('GUARANTOR_1', 'GUARANTOR_2') AND guarantor_id IS NOT NULL)),
    CONSTRAINT ck_tele_verif_result    CHECK (result IN ('VERIFIED', 'NOT_VERIFIED', 'UNREACHABLE', 'REFUSED', 'CALL_BACK'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- ===================================================================== loan_account -> loan_application
ALTER TABLE sn_business.loan_account
    ADD CONSTRAINT fk_loan_account_application FOREIGN KEY (application_id) REFERENCES sn_business.loan_application (id);

-- ===================================================================== app_setting
INSERT INTO sn_core.app_setting (setting_key, setting_value, value_type, nullable, description, created_at, created_by)
SELECT 'pipeline.tele_max_attempts', '3', 'INT', 0,
       'Maximum tele-verification call attempts per person before rejection (F5)', @now, 1
 WHERE NOT EXISTS (SELECT 1 FROM sn_core.app_setting WHERE setting_key = 'pipeline.tele_max_attempts');

-- ===================================================================== permission & ADMIN grant
INSERT INTO sn_core.permission (code, kind, parent_id, label, loan_type, sort_order, scope_applies, created_at, created_by)
SELECT 'pipeline.view', 'SCREEN', NULL, 'Loan Pipeline: list and view applications', 'BOTH', 595, 1, @now, 1
 WHERE NOT EXISTS (SELECT 1 FROM sn_core.permission WHERE code = 'pipeline.view');

INSERT INTO sn_core.role_permission (role_id, permission_id, scope, created_at, created_by)
SELECT r.id, p.id, 'ALL', @now, 1
  FROM sn_core.roles r
  JOIN sn_core.permission p
 WHERE r.code = 'ADMIN'
   AND p.code = 'pipeline.view'
   AND NOT EXISTS (SELECT 1 FROM sn_core.role_permission x WHERE x.role_id = r.id AND x.permission_id = p.id);
```

Action seeds (`sn_core.permission`, `role_permission`):
- `pipeline.view` (`SCREEN`, `BOTH`, `sort_order = 595`, `scope_applies = 1`) — added here and granted to `ADMIN` (`ALL`).
- Existing from `T-47` (`V4`): `pipeline.stage.view`, `pipeline.history.view`, `pipeline.apply.act`, `pipeline.documents.act`, `pipeline.tele_verification.act`, `pipeline.fee.act`, `pipeline.shop_verification.act`, `pipeline.disbursement.act`.
- Existing from `T-09` (`V11`): `loan.rate.override`.
- `AppGrantsFlywayCallback.MUTABLE_TABLES` (`sn_business`) adds: `"loan_application"`, `"guarantor"`, `"guarantor_lock"`, `"application_file"`, `"document_verification"`, `"document_check"`, `"tele_verification"`.

Data from legacy (`T-13` business migration):

| Legacy table & key columns (`sn_legacy`) | New table (`sn_business`) | Mapping notes |
|---|---|---|
| `loan_applications` (`id`, `customer_id`, `branch_id`, `loan_amount`, `interest_rate`, `interest_basis`, `tenure_months`, `loan_purpose`, `has_existing_loan`, `existing_loan_*`, `business_address`, `terms_accepted`, `current_stage`, `stage_status`, `rejection_reason`, `submission_date`, `created_by_user_id`) | `loan_application` | `migrated_from = loan_applications.id`; map `customer_id` via `customer.migrated_from`, `interest_rate`/`interest_basis` default to `BL-STD` if null (`F6`), legacy `current_stage`/`stage_status` mapped to `T-47` stage codes & `status` |
| `guarantors` (`id`, `loan_application_id`, `name`, `phone`, `aadhar`, `relation`, `relation_other`, `business`) | `guarantor` | `seq_no` `1, 2` in id order; `occupation = business`; `active = 1`; `customer_id` resolved by normalised Aadhaar when present; `relation` mapped to `RELATION` lookup |
| `loan_files` (`id`, `loan_application_id`, `file_type`, `file_name`, `content_type`, `public_id`/`file_url`) | `application_file` (or `customer_file` for applicant KYC, `T-29`) | `BUSINESS_PROOF_FILE` maps to `OTHER`; `T-29` downloads binaries into private `FileStore` (`sha256`, `size_bytes`, `migrated_from`) |
| `televerification_records` (`id`, `loan_application_id`, `verification_date`, `timestamp`, `agent_id`, `applicant_overall_*`, `guarantor1_*`, `guarantor2_*`) | `tele_verification` | Unpivots flattened columns into 1–3 rows (`APPLICANT`, `GUARANTOR_1`, `GUARANTOR_2`) linked to current `guarantor_id` & `phone` (`attempt_no = 1..n`) |

*(Legacy has no `document_verification` / `document_check` table; migrated approved applications get a historical verification round or bypass checklist per `T-13`.)*

## 6. Domain / DTOs

| Class | Package | New/Changed | Fields |
|---|---|---|---|
| `BusinessApplication` | `business.applications.domain` | New | `@Entity` `sn_business.loan_application`, extends `AuditedEntity`, `@Version Long version` |
| `Guarantor` | `business.applications.domain` | New | `@Entity` `sn_business.guarantor`, extends `AuditedEntity`, `active`, `deactivatedAt`, `deactivatedBy` |
| `GuarantorLock` | `business.applications.domain` | New | `@Entity` `sn_business.guarantor_lock` (`aadhaarNumber` PK, `createdAt`, `createdBy`) |
| `ApplicationFile` | `business.applications.domain` | New | `@Entity` `sn_business.application_file`, extends `AuditedEntity`, `DocumentAppliesTo` |
| `DocumentVerification` | `business.applications.domain` | New | `@Entity` `sn_business.document_verification`, extends `AuditedEntity` |
| `DocumentCheck` | `business.applications.domain` | New | `@Entity` `sn_business.document_check`, extends `AuditedEntity` |
| `TeleVerification` | `business.applications.domain` | New | `@Entity` `sn_business.tele_verification`, extends `AuditedEntity` |
| `DocVerificationResult`, `DocCheckResult`, `FileSource`, `TelePerson`, `TeleCallResult` | `business.applications.domain` | New | Enums matching §5 SQL `CHECK` constraints (`RateBasis`/`RepaymentFrequency` map via `LedgerEnums`, `KNOWN_GAPS #14`) |
| `BusinessApplicationCreateRequest`, `BusinessApplicationUpdateRequest`, `GuarantorInput` | `business.applications.api` | New | Request records (no user id; `version` on update; `customerId` and `branchId` on create only, omitted on update; `GuarantorInput` list 1–2) |
| `BusinessApplicationListRow`, `BusinessApplicationDetail`, `GuarantorView`, `ApplicationFileView`, `DocumentChecklistItemView`, `DocumentVerificationRoundView`, `TeleVerificationAttemptView` | `business.applications.api` | New | Response records (`version` on detail; `guarantorId` + `phoneCalled` on `TeleVerificationAttemptView`; Aadhaar/PAN masked unless `customer.view_full_id`) |
| `DocumentVerifyRequest`, `DocumentCheckInput` | `business.applications.api` | New | `expectedStage`, `version`, `result`, `remarks`, `checks[]` |
| `TeleVerificationRequest`, `TeleAttemptInput` | `business.applications.api` | New | `expectedStage`, `version`, `action` (`COMPLETE` / `LOG_ATTEMPT` / `REJECT`), `remarks`, `attempts[]` |
| `ApplicationFileRemoveRequest` | `business.applications.api` | New | `reason` (5–200 chars) |
| `BusinessApplicationReadService` | `business.applications` | New | Read port for `T-35` (load application + terms + product default `repaymentFrequency`) |
| `BusinessStageSubjectPort` | `business.applications` | New | Implements `StageSubjectPort` (`LoanType.BUSINESS`, `"sn_business"`, `"loan_application"`); `find` passes `createdBy` as `StageState.assignedUserId` for `OWN` scope; `apply` updates managed entity so `@Version` bumps on every stage change |
| `CustomerReadService` | `business.customers` | Changed | Add `Optional<CustomerSummary> lock(Long id)` (`SELECT … FOR UPDATE` on `sn_business.customer`), `List<CustomerFileSummary> activeFilesOf(Long customerId)`, and `Optional<Long> findIdByAadhaar(String aadhaar)` alongside `find`, `canApply`, `isBlacklistedAadhaar` |
| `PipelinePermissions` | `core.pipeline` | Changed | Add `@PermissionDef PIPELINE_VIEW = "pipeline.view"` |
| `CustomerProfileResponse`, `CustomerApplicationRow` | `business.customers.api` | Changed | Add `List<CustomerApplicationRow> applications` to `CustomerProfileResponse` (T-33 rule 30) |

## 7. Endpoints

Base path `/api/business/applications`. All responses enforce scope (`ALL`, `BRANCH`, `OWN` = `created_by`).

| Method | Path | Action (`hasAuthority`) | Request | Response | Errors |
|---|---|---|---|---|---|
| GET | `/api/business/applications` | `pipeline.view` | `?stage=&stageStatus=&status=&branchId=&customerId=&q=&from=&to=&page=&size=&sort=` | `200 Page<BusinessApplicationListRow>` | 400 `INVALID_FILTER`, 403 |
| GET | `/api/business/applications/{id}` | `pipeline.view` | — | `200 BusinessApplicationDetail` | 403, 404 |
| POST | `/api/business/applications` | `pipeline.apply.act` | `BusinessApplicationCreateRequest` | `201 BusinessApplicationDetail` | 400 validation / `CUSTOMER_NOT_ACTIVE` / `MAX_ACTIVE_LOANS_REACHED` / `PRODUCT_RATE_LOCKED` / `GUARANTOR_*`, 403 `RATE_OVERRIDE_NOT_ALLOWED` / branch scope, 409 `APPLICATION_IN_PROGRESS` |
| PUT | `/api/business/applications/{id}` | `pipeline.apply.act` | `BusinessApplicationUpdateRequest` (`version`) | `200 BusinessApplicationDetail` | 400, 403, 404, 409 `CONFLICT` (stale `version` or not `APPLY`/`SENT_BACK`) |
| POST | `/api/business/applications/{id}/files` | `pipeline.apply.act` (`APPLY`/`DOCUMENTS`), `pipeline.documents.act` (`DOCUMENTS`), or `pipeline.shop_verification.act` (`SHOP_VERIFICATION`, `SHOP` only) | multipart `file`, `appliesTo`, `fileType`, `guarantorId?` | `201 ApplicationFileView` | 400 `FILE_TYPE_NOT_ALLOWED_HERE` / `APPLICATION_FILE_LIMIT` / `STAGE_FILES_LOCKED` / `APPLICATION_CLOSED`, 403, 404, 413/422/503 (`FileUploadService`) |
| GET | `/api/business/applications/{id}/files/{fileId}/link` | `pipeline.view` | — | `200 FileViewLink` | 403, 404 |
| POST | `/api/business/applications/{id}/files/{fileId}/remove` | `pipeline.apply.act` (`APPLY`/`DOCUMENTS`), `pipeline.documents.act` (`DOCUMENTS`), or `pipeline.shop_verification.act` (`SHOP_VERIFICATION`, `SHOP` only) | `{reason}` | `200 ApplicationFileView` | 400 `STAGE_FILES_LOCKED` / `APPLICATION_CLOSED` / `VALIDATION_FAILED`, 403, 404 |
| POST | `/api/business/applications/{id}/documents/verify` | `pipeline.documents.act` | `DocumentVerifyRequest` (`expectedStage`, `version`) | `200 BusinessApplicationDetail` | 400 `MANDATORY_DOCUMENTS_MISSING` / `DOCUMENT_CHECK_NOT_OK` / `CUSTOMER_NOT_ACTIVE` / `GUARANTOR_BLACKLISTED` / `APPLICATION_CLOSED`, 403, 404, 409 `CONFLICT` |
| POST | `/api/business/applications/{id}/tele-verification` | `pipeline.tele_verification.act` | `TeleVerificationRequest` (`expectedStage`, `version`) | `200 BusinessApplicationDetail` | 400 `TELE_NOT_ALL_VERIFIED` / `TELE_USE_REJECT_ACTION` / `TELE_CANNOT_REJECT_ALL_VERIFIED` / `TELE_MAX_ATTEMPTS_REACHED` / `CUSTOMER_NOT_ACTIVE` / `GUARANTOR_BLACKLISTED` / `APPLICATION_CLOSED`, 403, 404, 409 `CONFLICT` |
| GET | `/api/business/customers/{id}/profile` *(existing T-33)* | `customer.view` (`applications[]` gated by `pipeline.view` + its scope) | — | `200 CustomerProfileResponse` (now includes `applications[]`) | 403, 404 |

Also works out-of-the-box via `T-47`'s `PipelineController` once `BusinessStageSubjectPort` is registered:
- `GET /api/pipeline/applications/{id}/history` (`pipeline.history.view`)
- `POST /api/pipeline/applications/{id}/send-back` (current stage's `pipeline.*.act`)
- `POST /api/pipeline/applications/{id}/reject` (current stage's `pipeline.*.act`)

## 8. Service logic

1. **Apply (`create`):** `@Transactional` — assert `pipeline.apply.act` + `branchId` scope; verify active `BUSINESS`/`BOTH` branch; validate inputs & guarantors (rules 5, 7, 8–11) including `product.effectiveFrom <= today` and `RATE_REQUIRED` on basis change without rate; lock in deterministic order:
   1. `CustomerReadService.lock(customerId)` (`SELECT … FOR UPDATE` on `sn_business.customer`; missing → `404 NOT_FOUND`),
   2. `sn_business.guarantor_lock` rows for all normalised guarantor Aadhaars sorted lexicographically (`REQUIRES_NEW` ensure row exists, then `SELECT … FOR UPDATE ORDER BY aadhaar_number`),
   3. `NumberGenerator` (`branch` → `number_sequence`);
   check `canApply` (`ACTIVE`), `inProgress` uniqueness, `maxActiveLoansPerPerson`, active guarantee cap `count < 2` (rule 12), link `guarantor.customerId` via `CustomerReadService.findIdByAadhaar`; save `loan_application` (`current_stage = null`) and `guarantor` rows (`active = 1`); call `StageEngine.start(StageRef(BUSINESS, app.id))` (sets `DOCUMENTS / PENDING / IN_PROGRESS`); write `audit_log` (`INSERT`).
2. **Edit & resubmit (`update`):** `@Transactional` — lock `loan_application` (`FOR UPDATE`), verify `pipeline.apply.act` + scope, check `version` (`409 CONFLICT`), verify `currentStage == APPLY && stageStatus == SENT_BACK && status == IN_PROGRESS` (else `409`); lock sorted `guarantor_lock` rows for all incoming active Aadhaars; re-validate rules 3–13 (checking `loan.rate.override` / `allowRateOverride` **only** when `interestRate` or `rateBasis` changed from stored values); update or soft-deactivate replaced guarantors (auto-soft-removing active files of replaced guarantors); call `StageEngine.complete(ref, "APPLY", remarks)` → `DOCUMENTS / PENDING`; write `audit_log` (`UPDATE`).
3. **Document verification (`verifyDocuments`):** `@Transactional` — lock `loan_application` (`FOR UPDATE`); verify `pipeline.documents.act` + scope, `version` match (`409`), and `currentStage == DOCUMENTS && stageStatus IN (PENDING, SENT_BACK)` (`409`); load active customer files via `CustomerReadService.activeFilesOf(customerId)` and active `application_file` rows; verify each `checks[]` entry refers to an active file of this customer (`CUSTOMER_FILE`) or application (`APPLICATION_FILE`); save `document_verification` (`round_no = max + 1`) + `document_check` rows; branch by `result`:
   - `APPROVED`: recheck `canApply(customerId)` and `isBlacklistedAadhaar` for active guarantors; check every `checks[]` entry is `OK`; check every mandatory `ProductCatalog.documentsFor(productId, "APPLY")` item has an active file **and** an explicit `OK` entry in `checks[]` (for every active guarantor when `GUARANTOR`); then `StageEngine.complete(ref, "DOCUMENTS", remarks)` → `TELE_VERIFICATION / PENDING`.
   - `CORRECTION`: require `remarks` (5–500 chars), call `StageEngine.sendBack(ref, "DOCUMENTS", "APPLY", remarks)`.
   - `REJECTED`: require `remarks` (5–500 chars), call `StageEngine.reject(ref, "DOCUMENTS", remarks)`.
4. **Tele-verification (`recordTeleVerification`):** `@Transactional` — lock `loan_application` (`FOR UPDATE`); verify `pipeline.tele_verification.act` + scope, `version` match (`409`), and `currentStage == TELE_VERIFICATION && stageStatus IN (PENDING, SENT_BACK)` (`409`); load current active guarantors (`seq_no` `1`, `2`) and customer `phone`; validate `attempts[]` (`person` valid for active guarantors, no duplicate `person`, `nextCallOn >= today` required for `UNREACHABLE`/`CALL_BACK`); compute `attempt_no` per `(application_id, person, guarantor_id, phone_called)` as valid prior count + 1 and failed count as prior valid `result != VERIFIED`; enforce the **Action Matrix** (rule 20: a `VERIFIED` call is always accepted; non-`VERIFIED` calls stop once failed count reaches `max`); insert `tele_verification` rows with `guarantor_id` & `phone_called`; branch by `action`:
   - `COMPLETE`: recheck `canApply(customerId)` and `isBlacklistedAadhaar` for active guarantors; call `StageEngine.complete(ref, "TELE_VERIFICATION", remarks)` → `FEE / PENDING`.
   - `LOG_ATTEMPT`: stay in `TELE_VERIFICATION / PENDING`; write `audit_log` (`UPDATE`).
   - `REJECT`: require `remarks` (5–500 chars); call `StageEngine.reject(ref, "TELE_VERIFICATION", remarks)`.
5. **`BusinessStageSubjectPort`:** `lock(id)` uses `SELECT … FOR UPDATE`; `find(id)` reads `StageState(currentStage, stageStatus, status, branchId, createdBy)` (passing `createdBy` as `assignedUserId` so `StageEngine` enforces `OWN` scope); `apply(id, change)` updates only `currentStage`, `stageStatus`, `status`, and `rejectionReason` on the JPA-managed `BusinessApplication` entity so `@Version` increments on every stage transition (including generic `StageEngine.sendBack` / `reject`).

## 9. Screens

Per `CLAUDE.md` rule 10 and §15 Q6 (`OWNER DECISION PENDING`), `T-34` delivers only mounted, Playwright-tested UI changes (`CustomerProfilePage` Applications tab) plus the shared `applicationsApi.ts` types/hooks. The 4 pipeline stage forms (`ApplyStageForm`, `GuarantorSection`, `DocumentsStageForm`, `TeleVerificationStageForm` — embedding `T-09` `QuoteBox` + `useQuote` and `T-33 D1` create-customer flow) move to `T-19` where `/app/pipeline` mounts and Playwright-tests them end-to-end.

| Item | Detail |
|---|---|
| `CustomerProfilePage` (`T-33`) | Add `Applications` section/tab rendering `applications[]` (application number, product, requested amount, current stage, stage status, status, applied date) gated on `pipeline.view` + i18n keys in `frontend/src/shared/i18n/en/customers.json` |
| Moved to `T-19` (Q6) | `ApplyStageForm.tsx` (using `T-09` `QuoteBox`/`useQuote` & `T-33` `POST /api/business/customers`), `GuarantorSection.tsx`, `DocumentsStageForm.tsx`, `TeleVerificationStageForm.tsx`, `ApplicationFilesPanel.tsx`, and `/app/pipeline` route + menu entry |
| Replaces legacy screens | Profile `Applications` portion of `CustomerProfile`; `LoanApplication.jsx`, `DocumentVerification.jsx`, `Televerification.jsx` move with stage forms to `T-19` |

## 10. Edge cases

- Customer has an `INACTIVE` or `BLACKLISTED` status → `400 CUSTOMER_NOT_ACTIVE` (`404` if missing).
- Customer has a previously `REJECTED` or `DISBURSED` application → allowed to apply again (if `activeLoans < maxActiveLoansPerPerson`).
- Two parallel `POST /api/business/applications` for the same customer → customer lock + `uk_loan_app_in_progress_customer` allow one `201` and return `409 APPLICATION_IN_PROGRESS` for the second.
- Application sent back to `APPLY` after editing: editing without changing guarantor 1 preserves `guarantor.id` and its `application_file` rows; replacing guarantor 1 or dropping guarantor 2 soft-deactivates the old guarantor (`active = 0`), auto-soft-removes its active files (preserving FK integrity), and resets tele-verification attempt counts for the new `guarantor_id` (attempts on the old guarantor or old phone no longer count).
- Returning customer already has `PHOTO`, `AADHAAR`, `PAN`, `ADDRESS_PROOF` in `sn_business.customer_file` (`T-33`): `DOCUMENTS` checklist sees them automatically without re-uploading, **provided** `checks[]` marks each mandatory item `OK`.
- Caller lacks `loan.rate.override` and sends custom rate/basis → `403 RATE_OVERRIDE_NOT_ALLOWED`; changing `rateBasis` without an explicit `interestRate` → `400 RATE_REQUIRED`; resubmitting an unchanged rate/basis on `APPLY` send-back succeeds even without `loan.rate.override`.
- Uploading or removing `APPLICANT`/`GUARANTOR` files while in `TELE_VERIFICATION` → `400 STAGE_FILES_LOCKED`; uploading/removing any file on `APPROVED`/`REJECTED`/`DISBURSED` → `400 APPLICATION_CLOSED`.
- Customer or active guarantor blacklisted after apply → `DOCUMENTS` `APPROVED` or `TELE_VERIFICATION` `COMPLETE` fails with `400 CUSTOMER_NOT_ACTIVE` / `400 GUARANTOR_BLACKLISTED`; send-back or reject still succeeds.
- Stage command (`verify` or `tele-verification`) submitted concurrently or against a stale screen after send-back → edit → re-entry to the same stage → `version` mismatch returns `409 CONFLICT`.
- User holds `pipeline.apply.act` with `OWN` scope and opens another agent's application → `403`/`404`.
- `TELE_VERIFICATION` after 3 failed attempts (`UNREACHABLE`/`CALL_BACK`): a 4th non-`VERIFIED` `LOG_ATTEMPT` returns `400 TELE_MAX_ATTEMPTS_REACHED`, whereas a `VERIFIED` call via `LOG_ATTEMPT` or `COMPLETE` is **accepted** (Attempt 4 `VERIFIED`), and `REJECT` with `NOT_VERIFIED`/`REFUSED` + remarks is allowed; `REJECT` when all subjects are `VERIFIED` → `400 TELE_CANNOT_REJECT_ALL_VERIFIED`.
- `CustomerProfilePage` when customer has 0 applications (or caller lacks `pipeline.view`) → empty `applications: []`, no error.

## 11. Tests

**Backend unit**
| ID | Class/method | Given / When / Then |
|---|---|---|
| U1 | `BusinessApplicationTermsValidator` | Valid amount/tenure with product defaults → passes, `rateOverriddenBy = null`; custom rate with `loan.rate.override` & `allowRateOverride=true` → `rateOverriddenBy = userId`; basis change without rate → `400 RATE_REQUIRED`; without permission → `403 RATE_OVERRIDE_NOT_ALLOWED`; `allowRateOverride=false` → `400 PRODUCT_RATE_LOCKED` |
| U2 | `GuarantorValidator` | 0 or 3 guarantors → 400; self-Aadhaar → `SELF_GUARANTOR`; duplicate Aadhaar → `DUPLICATE_GUARANTOR`; blacklisted → `GUARANTOR_BLACKLISTED`; `OTHER` without `relationOther` → validation error |
| U3 | `DocumentChecklistEvaluator` | Mandatory `APPLICANT` doc in `customer_file` + `GUARANTOR` doc in `application_file` with `OK` checks → satisfied; empty `checks: []` when mandatory docs exist → `400 MANDATORY_DOCUMENTS_MISSING`; missing guarantor 2 `AADHAAR` → 400 |
| U4 | `TeleVerificationOutcomeTest` | Action matrix: `LOG_ATTEMPT` with `REFUSED` → `TELE_USE_REJECT_ACTION`; `REJECT` when all `VERIFIED` → `TELE_CANNOT_REJECT_ALL_VERIFIED`; 3 failed attempts followed by 4th `UNREACHABLE` on `LOG_ATTEMPT` → `TELE_MAX_ATTEMPTS_REACHED`; 3 failed attempts followed by `VERIFIED` via `COMPLETE` → ok; `UNREACHABLE` without `nextCallOn` → 400 |

**Backend integration (Testcontainers)**: including a 403 per endpoint for a user without the action
| ID | Call | User/action | Expected |
|---|---|---|---|
| I1 | Flyway migration on empty DB | — | All 7 `sn_business` tables (incl. `guarantor_lock`), `fk_loan_account_application`, `pipeline.view` + ADMIN grant, `pipeline.tele_max_attempts` exist; `AppGrantsFlywayCallback` grants `sn_app` privileges (`DatabasePrivilegesIntegrationTest`, `PermissionCatalogueConsistencyTest`) |
| I2 | `POST /api/business/applications` valid (defaults + 1 guarantor) | `pipeline.apply.act` BRANCH | `201`; `applicationNumber` `<branch>/<FY>/00001`; `currentStage = DOCUMENTS`, `stageStatus = PENDING`, `status = IN_PROGRESS`; `stage_event` `seq=1` `START`; `audit_log` INSERT |
| I3 | `POST` rate override & `PUT` resubmission with unchanged overridden rate | with vs without `loan.rate.override` | `201` with `rateOverriddenBy` set / `403 RATE_OVERRIDE_NOT_ALLOWED`; basis change without rate → `400 RATE_REQUIRED`; agent without `loan.rate.override` can `PUT` unchanged overridden rate on send-back (`200`) |
| I4 | `POST` ineligible customer (`INACTIVE`/`BLACKLISTED`) & duplicate in-progress & `maxActiveLoans`; missing customer; post-apply blacklist | `pipeline.apply.act`, `pipeline.documents.act` | Missing customer → `404 NOT_FOUND`; `400 CUSTOMER_NOT_ACTIVE` / `409 APPLICATION_IN_PROGRESS` / `400 MAX_ACTIVE_LOANS_REACHED`; customer/guarantor blacklisted after apply blocks `APPROVED` (`400`) |
| I5 | `POST` guarantor Aadhaar already on 2 active loans/apps; 3rd rejected app doesn't count | `pipeline.apply.act` | `400 GUARANTOR_LIMIT_REACHED` for 2 active; `201` when 1 of prior 3 was `REJECTED` |
| I6 | Two parallel `POST /api/business/applications`: (a) same customer, (b) two different customers sharing a guarantor already on 1 active loan | `pipeline.apply.act` | (a) one `201`, one `409 APPLICATION_IN_PROGRESS`; (b) one `201`, one `400 GUARANTOR_LIMIT_REACHED` (never 3 active guarantees) |
| I7 | `POST /files`, `GET /files/{id}/link`, `POST /files/{id}/remove` | `pipeline.apply.act`, `pipeline.view` | `201` compressed/stored; `200` signed link + `FILE_VIEW` audit; soft-removed with reason; `APPLICANT`/`GUARANTOR` file upload/remove in `TELE_VERIFICATION` → `400 STAGE_FILES_LOCKED`; on `REJECTED` → `400 APPLICATION_CLOSED` |
| I8 | `POST /documents/verify` (`APPROVED` with empty `checks[]` or missing doc, `CORRECTION` → edit `PUT` replacing guarantor with files → `APPROVED`) | `pipeline.documents.act`, `pipeline.apply.act` | Empty `checks[]` / missing doc → `400 MANDATORY_DOCUMENTS_MISSING`; `CORRECTION` sends back to `APPLY / SENT_BACK`; `PUT` replaces guarantor cleanly (old `guarantor.active = 0`, old files soft-removed, no FK failure) & moves to `DOCUMENTS / PENDING`; stale `version` → `409`; `APPROVED` moves to `TELE_VERIFICATION / PENDING` |
| I9 | `POST /tele-verification` (`LOG_ATTEMPT` ×3 failed → 4th failed blocked, 4th `VERIFIED` `COMPLETE` accepted; replaced guarantor attempt reset; stale `version`; `REJECT`) | `pipeline.tele_verification.act` | `guarantor_id` + `phone_called` recorded; replaced guarantor or phone-changed customer starts at `attempt_no = 1`; 4th failed `LOG_ATTEMPT` → `400 TELE_MAX_ATTEMPTS_REACHED`; `COMPLETE` with `VERIFIED` after 3 failed attempts moves to `FEE / PENDING`, `status = IN_PROGRESS`; stale `version` after send-back/return → `409`; `REJECT` moves to `FAILED / REJECTED` |
| I10 | `GET /api/pipeline/applications/{id}/history`, `send-back` from `TELE_VERIFICATION` → `DOCUMENTS` / `APPLY`, `reject` | `pipeline.history.view` + stage actions | Business `StageSubjectPort` works end-to-end with `StageEngine`, increments `@Version` (no `document_verification` / `tele_verification` row written; generic `reject` skips tele rule 20 preconditions per `T-47`) |
| I11 | `GET /api/business/applications` & `/{id}` (`ALL` / `BRANCH` / `OWN` + masking) | `pipeline.view` (with & without `customer.view_full_id`) | Scope enforced; Aadhaar/PAN masked without `customer.view_full_id` |
| I12 | `GET /api/business/customers/{id}/profile` | `customer.view` with vs without `pipeline.view` (BRANCH/OWN) | Returns `applications[]` only when caller holds `pipeline.view` and within `pipeline.view` scope |
| I13 | 403 for all 10 endpoints without required action (+ profile `applications[]` hidden without `pipeline.view`); 401 without token | unprivileged user / anon | `403` / `401` |
| I14 | `StageEngineIntegrationTest` + ~15 integration tests inserting `sn_business.loan_account` | — | Remove/scope `TestPortsConfig.businessStagePort` (`InMemoryStageSubjectPort`) in `StageEngineIntegrationTest` so `StageEngine` doesn't throw `"Duplicate StageSubjectPort for loanType BUSINESS"`; update ~15 `loan_account` integration test classes to insert a `loan_application` via shared `TestBusinessApplications.insert(...)` helper and clean up `sn_business` application tables in reverse FK order |

**Frontend unit & Playwright**
- **Vitest:** unit tests for `CustomerProfilePage` Applications tab formatting & permission gating (`<Can action="pipeline.view">`).
- **Playwright (`frontend/e2e/T-34-customer-profile-applications.spec.ts`):** `CustomerProfilePage` shows the `Applications` tab with status/stage badges when caller holds `pipeline.view`, hides/omits it when lacking `pipeline.view` (P1–P2); stage-form Playwright suites ship with `/app/pipeline` in `T-19` (§15 Q6).

**Manual**
| ID | Steps | Expected |
|---|---|---|
| M1 | None (form layout and camera upload verified when mounted in `T-19`) | — |

## 12. Rollback

Code: revert the PR. DB (run as `sn_migrate`, then delete the migration row from `sn_core.flyway_schema_history`):
```sql
DELETE rp FROM sn_core.role_permission rp JOIN sn_core.permission p ON p.id = rp.permission_id WHERE p.code = 'pipeline.view';
DELETE FROM sn_core.permission WHERE code = 'pipeline.view';
DELETE FROM sn_core.app_setting WHERE setting_key = 'pipeline.tele_max_attempts';
ALTER TABLE sn_business.loan_account DROP FOREIGN KEY fk_loan_account_application;
DROP TABLE sn_business.tele_verification;
DROP TABLE sn_business.document_check;
DROP TABLE sn_business.document_verification;
DROP TABLE sn_business.application_file;
DROP TABLE sn_business.guarantor_lock;
DROP TABLE sn_business.guarantor;
DROP TABLE sn_business.loan_application;
```
Data impact: drops business applications, guarantors, application files, and verification records created after the release (before go-live there is no production data).

## 13. Docs to update (docs-sync)
- [ ] `docs/base/database.md`: `loan_application`, `guarantor`, `guarantor_lock`, `application_file`, `document_verification`, `document_check`, `tele_verification`, `loan_account.application_id` FK, `pipeline.tele_max_attempts`, `sn_app` allowlist, DB4 resolved
- [ ] `docs/base/api.md`: `/api/business/applications` endpoints + `CustomerProfileResponse.applications`
- [ ] `docs/base/screens.md`: `CustomerProfilePage` Applications tab (stage forms moved to `T-19`)
- [ ] `docs/base/features.md`: D3, E1, E2, E3, E7 → `T-34` (or `T-34a`/`T-34b`/`T-19` per split)
- [ ] `docs/base/open-questions.md`: I2, I4, I5, I8, P7, F5 updated with owner answers
- [ ] `docs/KNOWN_GAPS.md`: update `#12` (assign fee refund on rejection after `FEE` to `T-35` if Q8 accepted) + any non-blocking gaps found during build

## 14. Assumptions
1. `T-33`, `T-47`, `T-09`, `T-36`, `T-11`, `T-38`, and `T-37` are `MERGED` on `develop` / `main`; this spec builds directly on `CustomerReadService`, `CustomerProfileResponse`, `StageEngine`, and `StageSubjectPort`.
2. `sanctioned_amount` defaults to `requested_amount` on application submit; `repayment_frequency` uses the product's default (`DAILY`); sanction adjustments belong to `T-35`.
3. Returning customers reuse active KYC files in `sn_business.customer_file` for `APPLICANT` mandatory document checks alongside `application_file` rows.
4. `occupation` on `guarantor` is nullable free text (`VARCHAR(100)`) because `sn_core.lookup_type = 'OCCUPATION'` was seeded empty in `T-32` (§15 Q2).
5. `T-34` builds only the `CustomerProfilePage` Applications tab (with Playwright) on the frontend; the reusable stage forms (`Apply`, `Guarantor`, `Documents`, `Tele-verification`, `QuoteBox` wiring) and `/app/pipeline` route move to `T-19` (§15 Q6).
6. Migration is drafted as `V23` (`V21` is `T-37` on `develop`, `V22` claimed by `T-12`); renumber to the next free version at `/build` time if merge order changes.
7. `StageEngineIntegrationTest` and ~15 integration test classes that insert `sn_business.loan_account` will be updated with a `TestBusinessApplications` helper (mirroring `T-33`'s `TestCustomers`).
8. Only `ADMIN` is seeded with `pipeline.view` in this migration (matching `T-33` Assumption 11 and `T-47`); field agents, document verifiers, and tele-callers must be granted `pipeline.view` and their respective `pipeline.*.act` permissions via the Roles screen (`T-24`).

## 15. Open questions

> **OWNER DECISION PENDING:** Recommended answers from spec review are written below; each stays open until the owner confirms.

1. **Guarantor active-guarantee limit & self-guaranteeing (`I5`, `DB4`):** Legacy limits a guarantor Aadhaar to **2** active/in-progress loans and `T-33` blocks blacklisted customers. Confirm:
   - Keep the cap at **2** active loans + in-progress applications (fixed constant)?
   - Disallow the applicant from guaranteeing their own loan (`SELF_GUARANTOR`)?
   - Allow an active borrower of another loan to stand as a guarantor as long as they are `ACTIVE` and under the 2-guarantee cap?
   *Recommended answer:* Fixed constant `2`, refuse `SELF_GUARANTOR`, allow active borrowers within the cap; mark `DB4` resolved once confirmed.
2. **Guarantor `occupation` field (`OCCUPATION` lookup):** `V5` created lookup type `OCCUPATION` with no values. Keep `guarantor.occupation` nullable free text (`VARCHAR(100)`) in `T-34`?
   *Recommended answer:* Keep nullable free text `VARCHAR(100)`, matching legacy `Guarantor.business`.
3. **Borrower & guarantor upper age limit (`I4`):** `T-33` enforces age `>= 18` at customer creation. Open question `I4` suggests `18–65` at loan maturity for borrowers. Should `T-34` enforce a hard max age?
   *Recommended answer:* Keep `>= 18` only (enforced by `T-33` for borrowers); no guarantor age check because `guarantor` has no `date_of_birth` column.
4. **Rate override behaviour (`P7`):** Legacy silently ignores rate/basis sent by non-admin users, and rejects a basis change missing a rate (`LoanTermsValidator.java:120-123`). Confirm returning explicit `403 RATE_OVERRIDE_NOT_ALLOWED` / `400 PRODUCT_RATE_LOCKED` / `400 RATE_REQUIRED`?
   *Recommended answer:* Yes — explicit `403` / `400`, plus `400 RATE_REQUIRED` when the basis changes without an explicit rate.
5. **Tele-verification max attempts (`F5`) & multi-guarantor rule:** Confirm adding `app_setting` `pipeline.tele_max_attempts = 3`, requiring **all** active subjects (`APPLICANT`, `GUARANTOR_1`, and `GUARANTOR_2` if present) `VERIFIED`, and counting **failed attempts only** toward `max` so a `VERIFIED` call is always accepted (even after 3 failed attempts)?
   *Recommended answer:* Yes to `pipeline.tele_max_attempts = 3`, requiring all listed subjects `VERIFIED`, and counting **failed attempts only** toward `max`.
6. **Frontend scope split (`T-34` vs `T-19`) & backend split (`T-34a` / `T-34b`):** `CLAUDE.md` rule 10 requires Playwright tests for every frontend change, and `XL / 18 days` is too large for one PR. Confirm:
   - Keeping only `CustomerProfilePage` Applications tab (with Playwright) in `T-34` and moving the stage forms to `T-19`?
   - Splitting backend into **`T-34a`** (application, guarantors, files, `BusinessStageSubjectPort`, customer profile `applications[]` + Applications tab) and **`T-34b`** (document verification + tele-verification)?
   *Recommended answer:* Yes — move stage forms to `T-19` (fixes rule 10 Playwright gap) and split backend into `T-34a` and `T-34b`.
7. **Max active loans & renewals/top-ups (`I2`):** `BL-STD` seeds `max_active_loans_per_person = 1` (`V5` line 171), whereas legacy blocks only a second in-progress application and allows an `ACTIVE` borrower to apply again. Confirm enforcing `maxActiveLoansPerPerson` in `T-34` (which blocks renewals/top-ups while a loan is open unless settings or a renewal ticket allow it)?
   *Recommended answer:* Yes — enforce `product.maxActiveLoansPerPerson` in `T-34`; handle renewals/top-ups later via product setting or a dedicated ticket.
8. **Fee refund on rejection after `FEE` (`KNOWN_GAPS #12`):** Gap #12 is currently assigned to `T-34`, but `T-35` implements the `FEE` stage and receipt posting. Should fee refund/reversal on post-`FEE` rejection move to `T-35`?
   *Recommended answer:* Yes — assign `KNOWN_GAPS #12` handling to `T-35` and update `KNOWN_GAPS.md`.
