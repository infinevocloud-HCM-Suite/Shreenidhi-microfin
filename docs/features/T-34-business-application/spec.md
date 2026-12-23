# T-34 — Business application, guarantors and application files

| Field | Value |
|---|---|
| Status | MERGED |
| Phase | C. Business loans (C2) — `docs/order-of-work.md` |
| Loan type | Business |
| Branch | `feature/T-34-business-application` (from `develop`) |
| PR | #90 (merged 2026-12-23) |
| Depends on | `T-33` (MERGED #68), `T-47` (MERGED #28), `T-32` (MERGED #29), `T-07` (MERGED #24), `T-03` (MERGED), `T-25` (MERGED #61), `T-09` (MERGED #45); decisions `D-08`, `D-01`, `D-07`, `3`, `A4` (**DECIDED**); open questions `I2`, `I4`, `I5`, `I8`, `P7`, `DB4` (**decided by the owner 2026-12-22**, §15) |
| Size | **L (8 days)** — was XL / 18 before the split (owner 2026-12-22, D4): document and tele-verification moved to `T-52`, the four stage forms moved to `T-19` |
| Approved by / date | Owner, 2026-12-22 |

## 1. Requirement

Branch staff and field agents take a **business loan application** for an existing active customer (`T-33`), attach
1–2 guarantors and the supporting files, and hand the application to the stage engine (`T-47`), which starts it at
Document verification.

In the legacy app, submitting an application creates or overwrites customer data inline, copies 14 customer fields
onto `loan_applications`, checks nothing on guarantor identity or customer status, stores KYC files on Cloudinary,
uses free-text stage strings, and silently ignores a rate typed by a user who may not override it.

`T-34` delivers:
- `sn_business` tables `loan_application`, `guarantor`, `guarantor_lock`, `application_file`, and the missing FK
  `loan_account.application_id → loan_application.id`;
- `BusinessStageSubjectPort implements StageSubjectPort` (`LoanType.BUSINESS`) so `StageEngine` owns every
  `current_stage` / `stage_status` / `status` change, send-back, rejection and `stage_event` row;
- server rules for customer eligibility (active, identity complete), one application in progress, max active loans,
  product terms and repayment frequency, rate override through **one** rate resolver shared with `T-09`'s quote,
  guarantor identity and the active-guarantee cap, and file upload by stage;
- applicant KYC files saved to the customer (`customer_file`, `T-33` assumption 8), guarantor and shop files saved to
  the application (`application_file`);
- `applications[]` and `guarantees[]` on `T-33`'s customer profile through a port owned by `customers`, and the
  **Applications** tab on `CustomerProfilePage` (Playwright-tested).

Users: field agents and branch staff (apply, edit after send-back, upload), branch managers and admins (all of it plus
rate override), anyone with `pipeline.application.view` (list and read applications).

Out of scope:
- Document verification and tele-verification (rules, tables `document_verification`, `document_check`,
  `tele_verification`, setting `pipeline.tele_max_attempts`, the refusal of generic reject / send-back at those
  stages): **`T-52`** (owner 2026-12-22, D4).
- The stage forms (`Apply`, `Guarantors`, `Documents`, `Tele-verification`), `ApplicationFilesPanel`, the Loan Pipeline
  screen, `/app/pipeline` route and menu, `QuoteBox` wiring and the pipeline Playwright suites: **`T-19`** (D4).
- Processing fee, shop verification, disbursement, and fee refund on rejection after `FEE` (`KNOWN_GAPS #12`): `T-35`.
- Renewals and top-ups while a loan is open: `KNOWN_GAPS` (§13). Migrating legacy applications: `T-13` / `T-29`.
  Group applications: `T-43`.

## 2. Business rules

Money is `BigDecimal` (scale 2, `HALF_UP`); dates are IST (`AppTime.today(clock)`); the acting user always comes from
`CurrentUsers.require()`. Error codes are listed in §7.

**Customer, branch and product (Apply)**
1. **Customer eligible.** `customerId` must be an existing `sn_business.customer` (else `404 NOT_FOUND`), locked with
   `CustomerReadService.lock(customerId)` (S1: this is the only name used). It must have `status = ACTIVE`
   (`INACTIVE` / `BLACKLISTED` → `400 CUSTOMER_NOT_ACTIVE`), `needs_review = 0` (`400 CUSTOMER_NEEDS_REVIEW`), and a
   non-null `phone` and `aadhaar_number` (`400 CUSTOMER_KYC_INCOMPLETE`). Phone and Aadhaar are nullable only on
   migrated rows (`V19__T-33_business_customer.sql:9,15`, check `ck_customer_identity` at `:50-51`); `needs_review`
   is `:29`. The customer is fixed by staff on the customer screens (`T-33`), then the application is retried.
2. **One application in progress.** At most one `loan_application` per customer with `status IN ('IN_PROGRESS',
   'APPROVED')` (generated column + `uk_loan_app_in_progress_customer`). A second one → `409 APPLICATION_IN_PROGRESS`.
   After `REJECTED` or `DISBURSED` the customer may apply again (`F5`), subject to rule 3.
3. **Max active loans (`I2`, decided).** `activeLoans + openApplications >= ProductTerms.maxActiveLoansPerPerson()` →
   `400 MAX_ACTIVE_LOANS_REACHED`, where `activeLoans` = the customer's `sn_business.loan_account` rows in
   `ACTIVE`, `OVERDUE`, `NPA` (`CustomerReadService.ACTIVE_LOAN_STATUSES`, `CustomerReadService.java:26-27`) and
   `openApplications` = the customer's applications in `IN_PROGRESS` / `APPROVED` other than the one being edited.
   (On create, rule 2 runs first, so `openApplications` is 0 there.) `BL-STD` seeds `1`
   (`V5__T-32_loan_products_and_settings.sql:24,170`): a borrower with an open loan cannot apply again. Renewals and
   top-ups are a `KNOWN_GAPS` entry (§13).
4. **Branch.** `branchId` must be an active branch of type `BUSINESS` or `BOTH`
   (`BranchReadService.activeBranchIds`, `BranchReadService.java:49-54`), else `400 VALIDATION_FAILED` with field
   error `branchId / INACTIVE_BRANCH` (same as `T-33`, `CustomerService.java:76-79`); a group-only branch fails the
   same way. It must also be inside the caller's `pipeline.apply.act` scope (`DataScopes.filter(...).assertBranch`,
   `ScopeFilter.java:34-38`), else `403 FORBIDDEN`. `loan_application.branch_id` may differ from
   `customer.branch_id` (an in-scope agent may originate at another branch).
5. **Product and terms.** `ProductCatalog.termsOf(productId)` must be an active `BUSINESS` product (unknown, inactive
   or `GROUP` → `404 NOT_FOUND`, as the quote does, `ScheduleService.java:57-60`) whose `effectiveFrom <= today`
   (else `400 PRODUCT_NOT_EFFECTIVE`). **Decision (L1):** `ProductTerms` gets a new `LocalDate effectiveFrom`
   component (§6 Changed) filled from `LoanProduct.effectiveFrom` (`LoanProduct.java:112-113`); `T-34` does not call
   `LoanProductRepository.findOffered` (a `core.products.domain` repository is not part of the catalogue contract).
   - `requestedAmount` whole rupees (`400 WHOLE_RUPEES`) and within `[minAmount, maxAmount]`
     (`400 AMOUNT_OUT_OF_RANGE`); `tenureMonths` in `ProductCatalog.tenuresFor(productId, amount)`
     (`400 TENURE_NOT_ALLOWED`). Same codes as `T-09` (`ScheduleException.java:11-14`).
   - **Repayment frequency (L1).** `repaymentFrequency` is stored on `loan_application.repayment_frequency`
     (`T-35` copies it to `loan_account.repayment_frequency`, `NOT NULL`, `V2__T-07_core_and_ledger_tables.sql:270`).
     Omitted → `DAILY`, the same default as the quote (`ScheduleService.java:84`). It must be in
     `ProductTerms.allowedFrequencies()` (`ProductCatalog.java:32`), else `400 FREQUENCY_NOT_ALLOWED`
     (`ScheduleException.java:14`). `ProductTerms` has no default frequency; none is invented.
   - `sanctionedAmount` starts equal to `requestedAmount` (changes at sanction are `T-35`'s). `interestMethod` is
     copied from the product (`FLAT`).
6. **Interest rate through one resolver (`P7`, decided; L4).** The rate is resolved by
   `ledger.schedule.RateResolver.resolve(terms, requestedRate, requestedBasis, user)`, extracted from today's private
   `ScheduleService.resolveRate` (`ScheduleService.java:193-224`), and used by **both** this service and `T-09`'s quote:
   - `requestedRate` and `requestedBasis` both null, or equal to the product's rate (by `compareTo`) and basis → the
     product rate, `rateSource = PRODUCT`, `rate_overridden_by = NULL`. No permission is needed.
   - Otherwise it is an override: caller lacks `loan.rate.override` → `403 RATE_OVERRIDE_NOT_ALLOWED`; product has
     `allowRateOverride = false` → `400 PRODUCT_RATE_LOCKED`; basis changed without a rate → `400 RATE_REQUIRED`;
     rate `<= 0`, `> 10` (`MONTHLY`) or `> 120` (`ANNUAL`), or more than 4 decimals → `400 RATE_OUT_OF_RANGE`
     (`T-09`'s code, `ScheduleException.java:17`; the 4-decimal limit matches `ProductValidator.java:40,123`).
     Checks run in that order. On success `rate_overridden_by = CurrentUser.userId()`.
   - **`T-09` changes (§6 Changed):** the quote today silently falls back to the product rate when the caller may not
     override (`ScheduleService.java:196-198`, `T-09` spec rule 11, `T-09` spec.md:78-82). After `T-34` the quote
     returns the same `403` / `400` codes. The EMI calculator already sends rate fields only when the product allows
     override and the user holds `loan.rate.override` (`EmiCalculatorPage.tsx:121,141`), so no screen changes. The
     `T-19` apply form must hide the rate fields on the same condition.
7. **Application number and stage start.** `applicationNumber` = `NumberGenerator.next(NumberKind.APPLICATION,
   LoanType.BUSINESS, branchId, today)` (`<branchCode>/<FY>/<00001>`); `appliedOn = today`. In the same transaction
   `StageEngine.start(new StageRef(BUSINESS, id))` moves the application from `current_stage = NULL` to
   `DOCUMENTS / PENDING / IN_PROGRESS` and writes `stage_event` (`seq = 1`, `START`) and `audit_log`
   (`StageEngine.java:73-93`).
8. **Terms and extra fields.** `termsAccepted` must be `true` (`400 TERMS_NOT_ACCEPTED`). `loanPurpose` (≤ 200),
   `shopAddress` (≤ 500) and the customer's business name / type stay optional. `hasExistingLoan = true` needs
   `existingLoanAmount > 0` (field error `existingLoanAmount / REQUIRED`). **`monthlyIncome` (`>= 0`, scale ≤ 2)
   and `yearsInBusiness` (0–99) are optional, stored, shown to approvers on the application detail, and drive no
   eligibility rule** (`I8`, decided 2026-12-22).

**Guarantors (`I5`, `DB4`, decided)**
9. **Count.** 1 or 2 active guarantors (`seq_no` 1, optionally 2). 0 or more than 2 → `400 GUARANTOR_COUNT_INVALID`.
10. **Identity and lookups.** `name` (2–150), `phone`, `aadhaarNumber` and `relation` are required; `panNumber`,
    `address` (≤ 500) and **`occupation` (optional free text, ≤ 100)** are optional. `IdentityRules` normalises and
    checks Aadhaar (12 digits + Verhoeff), phone (10 digits, 6–9 first) and PAN (`AAAAA9999A`)
    (`IdentityRules.java:20-59`); failures are `400 VALIDATION_FAILED` with field errors
    `guarantors[i].aadhaarNumber / INVALID_AADHAAR`, `…phone / INVALID_PHONE`, `…panNumber / INVALID_PAN` (`T-33`'s
    codes, `CustomerService.java:91-99`). `relation` must be an **active** `RELATION` lookup value
    (`LookupService.exists`, `LookupService.java:73-75`), else `…relation / UNKNOWN_RELATION`; `relation = OTHER`
    needs `relationOther` (1–100). There is no guarantor age check: `guarantor` has no date of birth (`I4`, decided).
11. **No self-guarantee, no duplicate.** A guarantor's normalised Aadhaar equal to the applicant's raw Aadhaar →
    `400 SELF_GUARANTOR`; two active guarantors on one application with the same Aadhaar → `400 DUPLICATE_GUARANTOR`.
    The comparison uses the unmasked Aadhaar from `CustomerReadService.lock` (§6), never `CustomerSummary` (masked by
    `CustomerMapper.java:107`).
12. **Blacklisted guarantor refused.** `CustomerReadService.isBlacklistedAadhaar(aadhaar)` (`CustomerReadService.java:64-73`)
    → `400 GUARANTOR_BLACKLISTED`. An `ACTIVE` borrower of another loan may stand as guarantor, within rule 13.
13. **Active-guarantee cap = 2 (fixed constant).** `ApplicationRules.MAX_ACTIVE_GUARANTEES = 2` (owner 2026-12-22;
    `open-questions.md:122` suggested a setting — moving it to `app_setting` later is a `KNOWN_GAPS` entry, §13).
    Count, for the Aadhaar, active `guarantor` rows whose application is `IN_PROGRESS` / `APPROVED`, or `DISBURSED`
    with its `loan_account` in `ACTIVE` / `OVERDUE` / `NPA`, excluding the application being edited. `count >= 2` →
    `400 GUARANTOR_LIMIT_REACHED`. **Locking (S7):** before counting, in the same transaction and in ascending
    Aadhaar order, run `INSERT INTO sn_business.guarantor_lock (aadhaar_number, created_at, created_by) VALUES (?, ?, ?)
    ON DUPLICATE KEY UPDATE aadhaar_number = aadhaar_number` for each guarantor Aadhaar. The insert or the duplicate
    path both leave an exclusive row lock held to commit, so two applications from different customers that share a
    guarantor are serialised. No `REQUIRES_NEW`.
14. **Link to an existing customer (`DB4`, resolved).** If the Aadhaar matches a `sn_business.customer`
    (`CustomerReadService.findIdByAadhaar`, new), `guarantor.customer_id` is set to that id, else `NULL`.

**Edit after send-back**
15. **`PUT /api/business/applications/{id}`.** Allowed only when `current_stage = 'APPLY'`, `stage_status =
    'SENT_BACK'`, `status = 'IN_PROGRESS'` (else `409 CONFLICT`), with the caller's `pipeline.apply.act` in scope
    (branch, or `created_by` for OWN) and a matching `version` (else `409 CONFLICT`).
    - `customerId` and `branchId` are not in the update request (the number embeds the branch code).
    - Rate: the resolver (rule 6) runs only when `interestRate`, `rateBasis` or `productId` differ from the stored
      values; otherwise the stored rate, basis and `rate_overridden_by` are kept, even if the caller lacks
      `loan.rate.override` or the product rate has since changed.
    - Guarantors are matched by `seq_no`. Same normalised Aadhaar → update in place (keeps `guarantor.id` and its
      files). Aadhaar changed, or `seq_no = 2` dropped → the old row is soft-deactivated (`active = 0`,
      `deactivated_at`, `deactivated_by`), its active `application_file` rows are soft-removed
      (`remove_reason = 'Guarantor replaced on resubmit'`), and a new row is inserted.
    - Rules 1 and 3–14 are re-checked (the customer row is locked first), then `StageEngine.complete(ref, "APPLY",
      remarks)` → `DOCUMENTS / PENDING`.

**Files**
16. **Where files go and when (L3).** `POST /api/business/applications/{id}/files` takes `appliesTo`:
    - `APPLICANT` (`PHOTO`, `AADHAAR`, `PAN`, `ADDRESS_PROOF`, `SIGNATURE`, `BANK_STATEMENT`, `CHEQUE`, `OTHER`) → saved
      to the **customer** (`sn_business.customer_file`) through new `CustomerFileService.uploadForApplication(customerId,
      fileType, file)`, which is `upload` (`CustomerFileService.java:53-99`) without the `customer.edit` check; the
      application service has already checked the stage action below. The customer's 30-file limit applies
      (`CUSTOMER_FILE_LIMIT`, `:62-65`). Removing a customer KYC file stays on the customer profile (`customer.edit`).
    - `GUARANTOR` (`AADHAAR`, `SIGNATURE`, `PHOTO`, `OTHER`; `guarantorId` required and must be an **active**
      guarantor of this application, else `400 FILE_TYPE_NOT_ALLOWED_HERE`) and `SHOP` (`SHOP_FRONT`, `SHOP_INSIDE`,
      `OTHER`) → `sn_business.application_file`, max **30 active rows per application** (`400 APPLICATION_FILE_LIMIT`).
    - Any other type for the `appliesTo`, or a type that is not an active `FILE_TYPE` lookup →
      `400 FILE_TYPE_NOT_ALLOWED_HERE`. Legacy `BUSINESS_PROOF_FILE` maps to `OTHER`.
    - Binaries are stored with `FileUploadService.store(FileCategory.CUSTOMER_DOCUMENT | LOAN_DOCUMENT, file)` (`T-25`
      type, size and compression checks).
    - Stage gate, for upload and for `POST /files/{fileId}/remove` (application files only). The application must be
      `IN_PROGRESS` (`APPROVED`, `REJECTED`, `DISBURSED` → `400 APPLICATION_CLOSED`):

      | Current stage | Allowed `appliesTo` | Action needed (in scope) |
      |---|---|---|
      | `APPLY` | `APPLICANT`, `GUARANTOR`, `SHOP` | `pipeline.apply.act` |
      | `DOCUMENTS` | `APPLICANT`, `GUARANTOR`, `SHOP` | `pipeline.apply.act` **or** `pipeline.documents.act` |
      | `SHOP_VERIFICATION` | `SHOP` only (others → `400 STAGE_FILES_LOCKED`) | `pipeline.shop_verification.act` (stage is `T-35`'s) |
      | `TELE_VERIFICATION`, `FEE`, `DISBURSEMENT` | none | `400 STAGE_FILES_LOCKED` |

    - Remove: `reason` 5–200 characters, soft remove (`active = 0`, `removed_at`, `removed_by`, `remove_reason`).
17. **Viewing files (L8).** `GET /api/business/applications/{id}/files/{fileId}/link?source=APPLICATION_FILE|CUSTOMER_FILE`
    (default `APPLICATION_FILE`) needs `pipeline.application.view` in scope on the application.
    `APPLICATION_FILE` → the row must belong to this application; `CUSTOMER_FILE` → the `customer_file` row must
    belong to **this application's customer** (else `404`), issued through new `CustomerFileService.linkForApplication`
    (the `link` logic, `CustomerFileService.java:113-134`, without the `customer.view` scope check). Both issue
    `FileLinks.issue(...)` and write `FILE_VIEW` to `audit_log`. This lets pipeline users (for example `T-52`'s
    document verifiers) open the applicant's KYC without `customer.view` (`CustomerController.java:132-133`).

**One writer, visibility**
18. **Stage state integrity (`T-47` rule 12).** Code in `business` never sets `current_stage`, `stage_status` or
    `status` outside `BusinessStageSubjectPort.apply(...)`. `apply` updates the managed entity, so `@Version`
    increases on every stage change. `T-47`'s generic `POST /api/pipeline/applications/{id}/send-back` and `/reject`
    work on business applications at every stage once this port exists; **`T-52` then refuses them at
    `DOCUMENTS` and `TELE_VERIFICATION`** (common decision D5).
19. **Data scope and the customer profile (L7, L9).** List and detail need the new **`pipeline.application.view`**
    (`API` kind, no screen — the Pipeline screen and its codes are `T-19`'s, `T-47` spec.md:477). `ALL`: every
    application; `BRANCH`: `branch_id` in the caller's branches; `OWN`: `created_by = userId` in those branches.
    Aadhaar and PAN are masked (`Mask.aadhaar`, `Mask.pan`) unless the caller holds `customer.view_full_id`. On
    `T-33`'s `GET /api/business/customers/{id}/profile`, `applications[]` (this customer's applications) and
    `guarantees[]` (active guarantor rows whose Aadhaar equals this customer's Aadhaar, `T-33` spec.md:151 row L12)
    are filled only when the caller holds `pipeline.application.view`, filtered by its scope; otherwise both are `[]`.
    `customers` reads them through a port it owns, `CustomerApplicationsPort`, implemented in `applications`, so the
    packages do not import each other in a cycle.
20. **`loan_account.application_id` FK (S8).** The migration adds `fk_loan_account_application`. Before running it on
    any database that already has `sn_business.loan_account` rows, check `SELECT COUNT(*) FROM
    sn_business.loan_account la LEFT JOIN sn_business.loan_application a ON a.id = la.application_id WHERE a.id IS NULL`
    is 0 (production has no loans before `T-13`; a developer database with hand-made loans is wiped). **`T-13` must
    insert the `loan_application` row before its `loan_account` row.**

## 3. Legacy behaviour (reference)

`J` = `be-main/src/main/java/sreenidhi/microfinanceSystem`, `F` = `fe-main/src`.

| # | Rule as the legacy app does it | Legacy code (`file:line`) | Kept? |
|---|---|---|---|
| 1 | Submitting needs at least 1 guarantor; the form has 2 guarantor slots | `J/service/impl/LoanApplicationServiceImpl.java:74-76`; `F/LoanApplication/GuarantorInfo.jsx:32-45`; `F/LoanApplication/LoanApplication.jsx:219,360-364` | Yes (rule 9) |
| 2 | A guarantor Aadhaar may be on at most 2 active loans / applications; hard-coded `2` | `J/service/impl/LoanApplicationServiceImpl.java:96-108`; `J/repository/GuarantorRepository.java:16-28` | Yes, constant (rule 13) |
| 3 | Branch checked against the user's mapped branches; acting user from JWT | `J/service/impl/LoanApplicationServiceImpl.java:78-92` | Yes, via `DataScopes` (rule 4) |
| 4 | One in-progress application per customer; no max-active-loans check | `J/repository/LoanApplicationRepository.java:93-100`; `J/serviceimpl/customer/CustomerServiceImpl.java:145,199` | Yes + DB key (rule 2); max loans added (D9) |
| 5 | Amount > 0, whole rupees, ≤ max; tenure from the amount range; rate / basis override only for ADMIN / APPROVAL_MANAGER, otherwise silently the default; rate required when the basis changes | `J/serviceimpl/settings/LoanTermsValidator.java:94-166` (basis `:120-123`) | Changed (rules 5, 6; D3) |
| 6 | Submit goes straight to `Document Verification / Pending` | `J/service/impl/LoanApplicationServiceImpl.java:126-127` | Yes, `StageEngine.start` (rule 7) |
| 7 | Copies 14 customer fields onto `loan_applications`, creates / overwrites the customer; wizard requires business name / type / address, address proof, loan purpose, bank statement, cheques, signature; files on Cloudinary | `J/model/LoanApplication.java:20-53`; `J/service/impl/LoanApplicationServiceImpl.java:94,154-190`; `F/LoanApplication/BusinessDetails.jsx:65-79`; `F/LoanApplication/LoanDetails.jsx:157-164`; `F/LoanApplication/TermsConditions.jsx:339` | Changed (D1, D4, D10) |
| 8 | `loanAmount`, `existingLoanAmount` are `Double` | `J/model/LoanApplication.java:39,42` | No: `DECIMAL(15,2)` |
| 9 | Guarantor Aadhaar only regex-checked in the browser, no Verhoeff, no PAN, relation hard-coded in JSX | `F/LoanApplication/GuarantorInfo.jsx:19-27,80-85` | Changed (rule 10) |
| 10 | Guarantor occupation (`business`) is mandatory on the form | `F/LoanApplication/GuarantorInfo.jsx:225`; `J/model/Guarantor.java:18` | Changed: optional (D11) |
| 11 | Address-proof **type** (lookup) is required with the address-proof file | `F/LoanApplication/BusinessDetails.jsx:75-76` | Not stored (D12) |
| 12 | Existing-loan fields on `loan_applications`; business has no monthly income / years in business | `J/model/LoanApplication.java:41-46` | Kept; income / years **New**, optional (rule 8) |
| 13 | No check of customer status or missing identity before apply | `J/service/impl/LoanApplicationServiceImpl.java:94` (`findOrCreateForApplication`) | Changed (rule 1, D13) |

## 4. Differs from legacy

| # | Legacy | New | Why (issue / decision) |
|---|---|---|---|
| D1 | Copies customer fields onto the application, creates / updates the customer on submit | References `sn_business.customer(id)`; customer must exist and be `ACTIVE` | `T-33` D1, single customer master |
| D2 | Free-text stage strings set by controllers | `StageEngine` + `BusinessStageSubjectPort` | `T-47`, `architecture.md` §7 |
| D3 | Rate override by role name, unauthorised input silently ignored | One `RateResolver` for apply and quote: `loan.rate.override` + `allowRateOverride`, explicit `403` / `400` | `CLAUDE.md` rule 5, `P7` (owner 2026-12-22) |
| D4 | Cloudinary public URLs; KYC files on the application | Private `FileStore` (`T-25`), signed 5-minute links, `FILE_VIEW` audit; applicant KYC on the customer (`customer_file`), guarantor / shop files on the application | `T-25`, `T-33` assumption 8 (`T-33` spec.md:587) |
| D7 | No application number | `<branch>/<FY>/<seq>` via `NumberGenerator(APPLICATION)` | `D-12`, `T-07` |
| D8 | No Verhoeff, blacklist or self-guarantee check on guarantors | Server Verhoeff, blacklist refused, self-guarantee refused, optional `guarantor.customer_id` | `T-33` §15 Q4, `I3`, `DB4` |
| D9 | Only a second open application is blocked | Also `maxActiveLoansPerPerson` (loans + open applications); `BL-STD` = 1 blocks renewals / top-ups | `I2` (owner 2026-12-22) |
| D10 | Wizard requires business name / type / address, address proof, loan purpose, bank statement, cheques, signature before submit | Those stay optional at apply; files are checked at Document verification against `ProductCatalog.documentsFor(productId, "APPLY")` (`T-52`) | `T-33` nullable business fields, `T-32` checklist |
| D11 | Guarantor occupation mandatory (`GuarantorInfo.jsx:225`) | Optional free text `VARCHAR(100)`; `OCCUPATION` lookup is seeded empty | Owner 2026-12-22 (Q2) |
| D12 | Address-proof type required (`BusinessDetails.jsx:75-76`, lookup `ADDRESS_PROOF_TYPE`) | Not stored; the `ADDRESS_PROOF` file itself is what the verifier checks. The lookup stays seeded (`V5:199,214-216`) for a later ticket | KYC files moved to the customer (D4); `customer_file` has no sub-type column; avoids a column no rule reads |
| D13 | No customer status / identity check before apply | Refuses `INACTIVE`, `BLACKLISTED`, `needs_review`, missing phone or Aadhaar | `T-33` rule (assumption 7), L5 |

(D5 and D6 — document and tele-verification — moved to `T-52`.)

## 5. Database

New tables in `sn_business` (`utf8mb4_0900_ai_ci`, who-did-it columns on every table).

| Schema.table | New/Changed | Columns / notes |
|---|---|---|
| `sn_business.loan_application` | New | `id` · `application_number` U · `customer_id` FK · `branch_id` · `product_id` · `requested_amount` · `sanctioned_amount` ∅ · `interest_rate` · `rate_basis` · `interest_method` · `repayment_frequency` · `rate_overridden_by` ∅ · `tenure_months` · `loan_purpose` ∅ · `has_existing_loan` · `existing_loan_amount` ∅ · `existing_loan_provider` ∅ · `existing_loan_end_date` ∅ · `shop_address` ∅ · `years_in_business` ∅ · `monthly_income` ∅ · `terms_accepted` · `current_stage` ∅ · `stage_status` · `status` · `rejection_reason` ∅ · `applied_on` · `migrated_from` U ∅ · `in_progress_customer_id` generated U · `version` · who-did-it |
| `sn_business.guarantor` | New | `id` · `application_id` FK · `seq_no` · `customer_id` FK ∅ · `name` · `phone` · `aadhaar_number` · `pan_number` ∅ · `relation` · `relation_other` ∅ · `occupation` ∅ · `address` ∅ · `active` · `deactivated_at` ∅ · `deactivated_by` ∅ · `active_seq_key` / `active_aadhaar_key` generated U · who-did-it |
| `sn_business.guarantor_lock` | New | `aadhaar_number` PK · `created_at` · `created_by` (row-lock anchor, rule 13) |
| `sn_business.application_file` | New | `id` · `application_id` FK · `guarantor_id` FK ∅ · `applies_to` (`GUARANTOR`, `SHOP`) · `file_type` · `storage_key` U · `file_name` · `content_type` · `size_bytes` · `original_size_bytes` · `sha256` · `uploaded_at` · `active` · `removed_at` ∅ · `removed_by` ∅ · `remove_reason` ∅ · `migrated_from` U ∅ · who-did-it |
| `sn_business.loan_account` | Changed | `fk_loan_account_application` → `loan_application(id)` (rule 20) |
| `sn_core.permission` / `role_permission` | Changed (seed) | `pipeline.application.view` (`API`, `BOTH`, sort `602`, `scope_applies = 1`), granted to `ADMIN` (`ALL`) |

> **Flyway version:** `V23` (`develop` is at `V22__T-12_foreclosure.sql`). Order for this round: T-34 = V23, T-21 = V24,
> T-20 = V25, T-52 = V26. If built out of this order, renumber to the next free `V<n>` on `develop` before merge.

```sql
-- backend/src/main/resources/db/migration/V23__T-34_business_application.sql
-- T-34: business loan applications, guarantors, guarantor lock rows, application files,
-- loan_account.application_id FK, pipeline.application.view permission. created_by = 1 (system user, T-07).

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
    repayment_frequency     VARCHAR(30)   NOT NULL DEFAULT 'DAILY', -- DAILY, WEEKLY, FORTNIGHTLY, MONTHLY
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
    current_stage           VARCHAR(30)   NULL,                     -- written only by StageEngine via the port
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
    CONSTRAINT ck_loan_app_frequency   CHECK (repayment_frequency IN ('DAILY', 'WEEKLY', 'FORTNIGHTLY', 'MONTHLY')),
    CONSTRAINT ck_loan_app_stage_stat  CHECK (stage_status IN ('PENDING', 'SENT_BACK', 'DONE', 'FAILED')),
    CONSTRAINT ck_loan_app_status      CHECK (status IN ('IN_PROGRESS', 'APPROVED', 'REJECTED', 'DISBURSED')),
    CONSTRAINT ck_loan_app_amounts     CHECK (requested_amount > 0 AND (sanctioned_amount IS NULL OR sanctioned_amount > 0)),
    CONSTRAINT ck_loan_app_extra       CHECK ((monthly_income IS NULL OR monthly_income >= 0)
                                          AND (years_in_business IS NULL OR years_in_business BETWEEN 0 AND 99))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- ===================================================================== guarantor & guarantor_lock
CREATE TABLE sn_business.guarantor (
    id                 BIGINT       NOT NULL AUTO_INCREMENT,
    application_id     BIGINT       NOT NULL,
    seq_no             INT          NOT NULL,                         -- 1, 2
    customer_id        BIGINT       NULL,                             -- set when the Aadhaar belongs to a customer
    name               VARCHAR(150) NOT NULL,
    phone              CHAR(10)     NOT NULL,
    aadhaar_number     CHAR(12)     NOT NULL,
    pan_number         CHAR(10)     NULL,
    relation           VARCHAR(40)  NOT NULL,                         -- lookup_value.code of RELATION
    relation_other     VARCHAR(100) NULL,
    occupation         VARCHAR(100) NULL,                             -- optional free text (D11)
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

-- ===================================================================== application_file (guarantor and shop files)
CREATE TABLE sn_business.application_file (
    id                  BIGINT       NOT NULL AUTO_INCREMENT,
    application_id      BIGINT       NOT NULL,
    guarantor_id        BIGINT       NULL,
    applies_to          VARCHAR(20)  NOT NULL,                    -- GUARANTOR, SHOP (applicant KYC is customer_file)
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
    CONSTRAINT ck_app_file_applies   CHECK (applies_to IN ('GUARANTOR', 'SHOP')),
    CONSTRAINT ck_app_file_guarantor CHECK ((applies_to = 'GUARANTOR' AND guarantor_id IS NOT NULL)
                                         OR (applies_to = 'SHOP' AND guarantor_id IS NULL)),
    CONSTRAINT ck_app_file_active    CHECK (active IN (0, 1)),
    CONSTRAINT ck_app_file_removed   CHECK ((active = 1 AND removed_at IS NULL)
                                         OR (active = 0 AND removed_at IS NOT NULL AND remove_reason IS NOT NULL))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- ===================================================================== loan_account -> loan_application (rule 20)
ALTER TABLE sn_business.loan_account
    ADD CONSTRAINT fk_loan_account_application FOREIGN KEY (application_id) REFERENCES sn_business.loan_application (id);

-- ===================================================================== permission & ADMIN grant
INSERT INTO sn_core.permission (code, kind, parent_id, label, loan_type, sort_order, scope_applies, created_at, created_by)
SELECT 'pipeline.application.view', 'API', NULL, 'Applications: list and read', 'BOTH', 602, 1, @now, 1
 WHERE NOT EXISTS (SELECT 1 FROM sn_core.permission WHERE code = 'pipeline.application.view');

INSERT INTO sn_core.role_permission (role_id, permission_id, scope, created_at, created_by)
SELECT r.id, p.id, 'ALL', @now, 1
  FROM sn_core.roles r
  JOIN sn_core.permission p
 WHERE r.code = 'ADMIN'
   AND p.code = 'pipeline.application.view'
   AND NOT EXISTS (SELECT 1 FROM sn_core.role_permission x WHERE x.role_id = r.id AND x.permission_id = p.id);
```

Action seeds:
- New: `pipeline.application.view` (`API`, `BOTH`, sort `602` — free between `pipeline.stage.view` 600 and
  `pipeline.history.view` 605, `V4__T-47_stage_engine.sql:9-10`), granted to `ADMIN` (`ALL`). `API` kind, not a screen
  code (L7): `T-19` owns the Pipeline screen and may re-parent it.
- Existing, reused: `pipeline.apply.act`, `pipeline.documents.act`, `pipeline.shop_verification.act`,
  `pipeline.history.view` (`V4:9-16`), `loan.rate.override` (`V11`), `customer.view_full_id` (`V19`).
- `AppGrantsFlywayCallback.MUTABLE_TABLES` `sn_business` (`AppGrantsFlywayCallback.java:38-39`) adds
  `loan_application`, `guarantor`, `guarantor_lock`, `application_file` (`guarantor_lock` needs `UPDATE` for
  `ON DUPLICATE KEY UPDATE`).

Data from legacy (`T-13`, `T-29`):

| Legacy table and key columns (`sn_legacy`) | New table | Mapping notes |
|---|---|---|
| `loan_applications` (`id`, `customer_id`, `branch_id`, `loan_amount`, `interest_rate`, `interest_basis`, `tenure_months`, `loan_purpose`, `has_existing_loan`, `existing_loan_*`, `business_address`, `terms_accepted`, `current_stage`, `stage_status`, `rejection_reason`, `submission_date`, `created_by_user_id`) | `loan_application` | `migrated_from = id`; `customer_id` via `customer.migrated_from`; null rate / basis → `BL-STD` (`F6`); `repayment_frequency = DAILY`; legacy stage strings mapped to `T-47` codes and `status`. Inserted **before** the `loan_account` row (rule 20) |
| `guarantors` (`id`, `loan_application_id`, `name`, `phone`, `aadhar`, `relation`, `relation_other`, `business`) | `guarantor` | `seq_no` 1, 2 by id; `occupation = business`; `active = 1`; `customer_id` by normalised Aadhaar; relation mapped to `RELATION` |
| `loan_files` applicant KYC types | `customer_file` (`T-29`) | `BUSINESS_PROOF_FILE` → `OTHER` |
| `loan_files` guarantor / shop types | `application_file` (`T-29`) | binaries copied to private `FileStore`; `migrated_from = loan_files.id` |

Reconciliation: count of legacy `loan_applications` = count of `loan_application` with `migrated_from`; every
`loan_account` has its application (FK).

## 6. Domain / DTOs

| Class | Package | New/Changed | Fields / notes |
|---|---|---|---|
| `BusinessApplication` | `business.applications.domain` | New | `@Entity sn_business.loan_application`, extends `AuditedEntity`, `@Version Long version`, `repaymentFrequency` |
| `Guarantor` | `business.applications.domain` | New | `@Entity sn_business.guarantor`, extends `AuditedEntity` |
| `ApplicationFile` | `business.applications.domain` | New | `@Entity sn_business.application_file`, extends `AuditedEntity`; `appliesTo` = `DocumentAppliesTo` (`GUARANTOR`, `SHOP`) |
| `GuarantorLockRepository` | `business.applications.domain` | New | native `INSERT … ON DUPLICATE KEY UPDATE` (rule 13); no entity needed |
| `ApplicationRules` | `business.applications` | New | `MAX_ACTIVE_GUARANTEES = 2`, `MAX_ACTIVE_FILES = 30` |
| `ApplicationFileSource` | `business.applications.api` | New | enum `APPLICATION_FILE`, `CUSTOMER_FILE` (link `source`; reused by `T-52`'s `document_check.file_source`) |
| `BusinessApplicationCreateRequest`, `BusinessApplicationUpdateRequest`, `GuarantorInput` | `business.applications.api` | New | No user id. Create: `customerId`, `branchId`, `productId`, `requestedAmount`, `tenureMonths`, `repaymentFrequency?`, `interestRate?`, `rateBasis?`, `loanPurpose?`, `shopAddress?`, `hasExistingLoan`, `existingLoan*?`, `monthlyIncome?`, `yearsInBusiness?`, `termsAccepted`, `guarantors[1..2]`. Update: same without `customerId` / `branchId`, plus `version`, `remarks?` |
| `BusinessApplicationListRow`, `BusinessApplicationDetail`, `GuarantorView`, `ApplicationFileView` | `business.applications.api` | New | Detail has `version`, `repaymentFrequency`, `monthlyIncome`, `yearsInBusiness`, `rateOverriddenBy`, `guarantors`, `applicantFiles` (customer KYC, `source = CUSTOMER_FILE`), `files` (`source = APPLICATION_FILE`). Aadhaar / PAN masked unless `customer.view_full_id` |
| `ApplicationFileRemoveRequest` | `business.applications.api` | New | `reason` (5–200) |
| `BusinessApplicationService`, `BusinessApplicationQueryService`, `ApplicationFileService` | `business.applications` | New | §8 |
| `BusinessApplicationReadService` | `business.applications` | New | Read port for `T-35` / `T-52`: application + terms + `repaymentFrequency`, active guarantors, `lock(id)` |
| `BusinessStageSubjectPort` | `business.applications` | New | `StageSubjectPort` (`BUSINESS`, `"sn_business"`, `"loan_application"`); `find` passes `createdBy` as `assignedUserId` (OWN); `apply` updates the managed entity |
| `CustomerApplicationsAdapter` | `business.applications` | New | implements `CustomerApplicationsPort` (rule 19) |
| `CustomerApplicationsPort` | `business.customers` | New | `List<CustomerApplicationRow> applicationsOf(Long customerId)`, `List<CustomerGuaranteeRow> guaranteesOf(String aadhaar)` — each already filtered by the caller's `pipeline.application.view` scope |
| `CustomerApplicationRow`, `CustomerGuaranteeRow` | `business.customers.api` | New | `(id, applicationNumber, productName, requestedAmount, currentStage, stageStatus, status, appliedOn)`; `(applicationId, applicationNumber, borrowerName, seqNo, status, currentStage, appliedOn)` |
| `CustomerProfileResponse` | `business.customers.api` | Changed | add `List<CustomerApplicationRow> applications`, `List<CustomerGuaranteeRow> guarantees` (`CustomerProfileResponse.java:6-10`) |
| `CustomerQueryService.profile` | `business.customers` | Changed | fills both lists through the port when the caller holds `pipeline.application.view`, else `[]` (`CustomerQueryService.java:195-237`) |
| `CustomerReadService` | `business.customers` | Changed | add `Optional<ApplicantSnapshot> lock(Long id)` (`SELECT … FOR UPDATE`; record `ApplicantSnapshot(id, name, phone, aadhaarNumber /*unmasked, internal only*/, branchId, status, needsReview)`), `Optional<Long> findIdByAadhaar(String)`, `List<CustomerFileSummary> activeFilesOf(Long customerId)` |
| `CustomerRepository` | `business.customers.domain` | Changed | add `@Lock(PESSIMISTIC_WRITE) findByIdForUpdate(Long id)` |
| `CustomerFileService` | `business.customers` | Changed | add `uploadForApplication(customerId, fileType, file)` and `linkForApplication(customerId, fileId)` (rules 16–17); `upload` / `link` unchanged |
| `ProductCatalog.ProductTerms` | `core.products` | Changed | add last component `LocalDate effectiveFrom` (`ProductCatalog.java:24-47`); keep a 22-argument constructor (today's canonical) delegating with `LocalDate.MIN`, next to the existing 21-argument one (`:48-76`), so the four test classes that build `ProductTerms` keep compiling; `ProductCatalogImpl.termsOf` passes `p.getEffectiveFrom()` (`ProductCatalogImpl.java:27-53`) |
| `RateResolver`, `EffectiveRate` | `ledger.schedule` | New | `EffectiveRate resolve(ProductTerms, BigDecimal requestedRate, RateBasis requestedBasis, CurrentUser)`; public record `EffectiveRate(rate, basis, RateSource source)` (moved from the private record at `ScheduleService.java:226-227`) |
| `ScheduleService` | `ledger.schedule` | Changed | `preview` calls `RateResolver`; private `resolveRate` removed (`ScheduleService.java:95,193-224`) |
| `ScheduleException` | `ledger.schedule` | Changed | add `PRODUCT_RATE_LOCKED`; `RATE_OVERRIDE_NOT_ALLOWED` is thrown as `ForbiddenException("RATE_OVERRIDE_NOT_ALLOWED", …)` (`ForbiddenException.java:12-14`) |
| `PipelinePermissions` | `core.pipeline` | Changed | add `@PermissionDef(kind = API, loanType = BOTH, sortOrder = 602, scopeApplies = true) PIPELINE_APPLICATION_VIEW = "pipeline.application.view"` |
| `AppGrantsFlywayCallback` | `common.persistence` | Changed | four tables in `MUTABLE_TABLES` (§5) |

## 7. Endpoints

Base `/api/business/applications`. Acting user from the security context, never from the payload. Scope as rule 19.

| Method | Path | Action (`hasAuthority`) | Request | Response | Errors |
|---|---|---|---|---|---|
| GET | `/api/business/applications` | `pipeline.application.view` | `?stage=&stageStatus=&status=&branchId=&customerId=&q=&from=&to=&page=&size=&sort=` | `200 Page<BusinessApplicationListRow>` | 400 `INVALID_FILTER`, 403 |
| GET | `/api/business/applications/{id}` | `pipeline.application.view` | — | `200 BusinessApplicationDetail` | 403, 404 |
| POST | `/api/business/applications` | `pipeline.apply.act` | `BusinessApplicationCreateRequest` | `201 BusinessApplicationDetail` | 400 `VALIDATION_FAILED` (field errors incl. `INACTIVE_BRANCH`, `INVALID_AADHAAR`, `INVALID_PHONE`, `INVALID_PAN`, `UNKNOWN_RELATION`), `CUSTOMER_NOT_ACTIVE`, `CUSTOMER_NEEDS_REVIEW`, `CUSTOMER_KYC_INCOMPLETE`, `MAX_ACTIVE_LOANS_REACHED`, `PRODUCT_NOT_EFFECTIVE`, `WHOLE_RUPEES`, `AMOUNT_OUT_OF_RANGE`, `TENURE_NOT_ALLOWED`, `FREQUENCY_NOT_ALLOWED`, `PRODUCT_RATE_LOCKED`, `RATE_REQUIRED`, `RATE_OUT_OF_RANGE`, `TERMS_NOT_ACCEPTED`, `GUARANTOR_COUNT_INVALID`, `SELF_GUARANTOR`, `DUPLICATE_GUARANTOR`, `GUARANTOR_BLACKLISTED`, `GUARANTOR_LIMIT_REACHED`; 403 (action, branch scope, `RATE_OVERRIDE_NOT_ALLOWED`); 404 customer / product; 409 `APPLICATION_IN_PROGRESS` |
| PUT | `/api/business/applications/{id}` | `pipeline.apply.act` | `BusinessApplicationUpdateRequest` (`version`) | `200 BusinessApplicationDetail` | same 400 / 403 codes as POST (except `APPLICATION_IN_PROGRESS`); 404; 409 `CONFLICT` (stale `version` or not `APPLY / SENT_BACK`) |
| POST | `/api/business/applications/{id}/files` | `pipeline.apply.act`, `pipeline.documents.act` or `pipeline.shop_verification.act` (`hasAnyAuthority`; the service applies the stage table, rule 16) | multipart `file`, `appliesTo`, `fileType`, `guarantorId?` | `201 ApplicationFileView` | 400 `FILE_TYPE_NOT_ALLOWED_HERE`, `APPLICATION_FILE_LIMIT`, `CUSTOMER_FILE_LIMIT`, `STAGE_FILES_LOCKED`, `APPLICATION_CLOSED`; 403; 404; 413 / 415 / 503 from `FileUploadService` |
| GET | `/api/business/applications/{id}/files/{fileId}/link` | `pipeline.application.view` | `?source=APPLICATION_FILE\|CUSTOMER_FILE` | `200 FileViewLink` | 400 `INVALID_FILTER` (bad `source`), 403, 404 (file not of this application / its customer) |
| POST | `/api/business/applications/{id}/files/{fileId}/remove` | as upload | `{reason}` | `200 ApplicationFileView` | 400 `STAGE_FILES_LOCKED`, `APPLICATION_CLOSED`, `VALIDATION_FAILED`, `FILE_ALREADY_REMOVED`; 403; 404 |
| GET | `/api/business/customers/{id}/profile` *(T-33, changed)* | `customer.view` | — | `200 CustomerProfileResponse` + `applications[]`, `guarantees[]` (only with `pipeline.application.view`, in its scope) | 403, 404 |
| POST | `/api/loans/quote` *(T-09, changed)* | `loan.quote` | `QuoteRequestDto` | `200 QuoteResponse` | adds 403 `RATE_OVERRIDE_NOT_ALLOWED`, 400 `PRODUCT_RATE_LOCKED`, and 4-decimal `RATE_OUT_OF_RANGE` (rule 6) |

Works through `T-47`'s `PipelineController` once the port is registered: `GET /api/pipeline/applications/{id}/history`
(`pipeline.history.view`), `POST …/send-back`, `POST …/reject` (current stage's action; refused at `DOCUMENTS` /
`TELE_VERIFICATION` from `T-52` on).

## 8. Service logic

1. **Create** (`BusinessApplicationService.create`, `@Transactional`):
   1. Validate the request shape: branch (rule 4), product, effective date, amount, tenure, frequency (rule 5), rate
      via `RateResolver` (rule 6), terms and extra fields (rule 8), guarantor fields (rules 9–10). Field errors are
      collected into one `400 VALIDATION_FAILED`; rule codes are thrown one at a time in rule order.
   2. Lock, in this order: `CustomerReadService.lock(customerId)` (missing → 404); `guarantor_lock` rows in ascending
      Aadhaar order (rule 13); the `number_sequence` row inside `NumberGenerator`.
   3. Check rule 1 (status, `needs_review`, phone, Aadhaar), rule 2 (`APPLICATION_IN_PROGRESS`), rule 3, rules 11–13,
      and link `guarantor.customer_id` (rule 14).
   4. Save `loan_application` (`current_stage = NULL`, `rate_overridden_by` per rule 6) and `guarantor` rows
      (`active = 1`); write `audit_log` `INSERT`; call `StageEngine.start` → `DOCUMENTS / PENDING / IN_PROGRESS`.
2. **Update** (`@Transactional`): lock the customer row, then the application (`BusinessApplicationReadService.lock`,
   `FOR UPDATE`); check action + scope, `version`, `APPLY / SENT_BACK / IN_PROGRESS` (409); lock `guarantor_lock`
   rows for the incoming Aadhaars; re-check rules 1, 3–14 (resolver only if rate / basis / product changed); apply the
   guarantor matching of rule 15; `audit_log` `UPDATE`; `StageEngine.complete(ref, "APPLY", remarks)`.
3. **Upload file** (`ApplicationFileService.upload`, `@Transactional`): lock the application; status must be
   `IN_PROGRESS`; stage table of rule 16 (which action, which `appliesTo`); type check; then `APPLICANT` →
   `CustomerFileService.uploadForApplication(app.customerId, …)`; `GUARANTOR` / `SHOP` → check active guarantor and
   the 30-file limit, `FileUploadService.store(LOAN_DOCUMENT, file)`, save `application_file`, `audit_log` `INSERT`.
4. **Remove file**: same gate as upload; only `application_file` rows; soft remove with reason; `audit_log` `UPDATE`.
5. **File link**: application in `pipeline.application.view` scope; `source` decides the table (rule 17); `FILE_VIEW`
   audit is written by `FileLinks`.
6. **Profile** (`CustomerQueryService.profile`): if `CurrentUsers.require().hasAction(PIPELINE_APPLICATION_VIEW)` call
   `port.applicationsOf(id)` and, when the customer has an Aadhaar, `port.guaranteesOf(aadhaar)`; else `List.of()`.
   The adapter applies `DataScopes.filter(PIPELINE_APPLICATION_VIEW)` (branch IN, or `created_by` for OWN).
7. **`BusinessStageSubjectPort`**: `lock(id)` = `SELECT … FOR UPDATE`; `find(id)` returns
   `StageState(currentStage, stageStatus, status, branchId, createdBy)` (`StageState.java`); `apply(id, change)` sets
   only `currentStage`, `stageStatus`, `status`, `rejectionReason` on the managed entity.
8. **`RateResolver`** (rule 6): `differs = (rate != null && rate.compareTo(product.rate) != 0) || (basis != null &&
   basis != product.basis)`. Not `differs` → `PRODUCT`. Else permission (403) → product flag (400) → rate missing
   with basis change (400) → bounds and scale (400) → `OVERRIDE`.

## 9. Screens

`T-34` ships one mounted, Playwright-tested change. The stage forms are `T-19`'s (D4).

| Item | Detail |
|---|---|
| Screen | `frontend/src/features/business/customers/CustomerProfilePage.tsx`: a fourth tab **Applications** after Details / Documents / Loans (`CustomerProfilePage.tsx:168-172`) with two tables — the customer's applications (number, product, amount, stage, stage status, status, applied on) and "Guarantor for" (application number, borrower, status, applied on). The tab is shown only inside `<Can action="pipeline.application.view">`; i18n keys in `frontend/src/shared/i18n/en/customers.json`; `CustomerProfileResponse` type in `customersApi.ts:96` gets `applications`, `guarantees` |
| Route + required action | existing `/app/business/customers/:id` (`customer.view`, `appRoutes.ts:29`); tab needs `pipeline.application.view` |
| Menu entry | none (no new screen) |
| Moved to `T-19` | `ApplyStageForm` (with `T-09` `QuoteBox` / `useQuote`; rate fields hidden unless the product allows override **and** the user holds `loan.rate.override`), `GuarantorSection`, `ApplicationFilesPanel`, `DocumentsStageForm` and `TeleVerificationStageForm` (backed by `T-52`), `/app/pipeline` route and menu |
| Replaces legacy screens | applications part of legacy `CustomerProfile`; `LoanApplication.jsx` is replaced in `T-19` |

## 10. Edge cases

- Customer `INACTIVE` / `BLACKLISTED` → `400 CUSTOMER_NOT_ACTIVE`; missing → `404`; migrated customer with
  `needs_review = 1` → `400 CUSTOMER_NEEDS_REVIEW`; migrated customer without phone or Aadhaar →
  `400 CUSTOMER_KYC_INCOMPLETE`.
- Customer whose last application was `REJECTED` applies again → `201` (if rule 3 allows).
- Borrower with one `ACTIVE` loan on `BL-STD` (max 1) → `400 MAX_ACTIVE_LOANS_REACHED`.
- Two parallel creates for one customer → customer lock + unique key: one `201`, one `409 APPLICATION_IN_PROGRESS`.
- Two parallel creates by different customers sharing a guarantor already on 1 active guarantee → `guarantor_lock`
  serialises them: one `201`, one `400 GUARANTOR_LIMIT_REACHED`.
- Product with `effectiveFrom` tomorrow → `400 PRODUCT_NOT_EFFECTIVE`; inactive product → `404`.
- `repaymentFrequency = WEEKLY` on `BL-STD` (allows only `DAILY`) → `400 FREQUENCY_NOT_ALLOWED`.
- Rate equal to the product rate sent by a user without `loan.rate.override` → accepted as `PRODUCT` (not an override).
- Edit after send-back keeping guarantor 1 → same `guarantor.id`, files kept; replacing guarantor 1 or dropping 2 →
  old row inactive, its files soft-removed, new row inserted (no FK failure).
- Unchanged overridden rate on resubmit by an agent without `loan.rate.override` → `200`.
- Applicant `PHOTO` uploaded at `APPLY` lands in `customer_file`; it shows on the customer profile Documents tab and in
  `applicantFiles` of every later application of that customer.
- Upload at `TELE_VERIFICATION` → `400 STAGE_FILES_LOCKED`; upload on a `REJECTED` application →
  `400 APPLICATION_CLOSED`.
- Link with `source=CUSTOMER_FILE` for another customer's file id → `404`.
- `OWN`-scope agent opens another agent's application → `403`.
- Customer with no applications, or caller without `pipeline.application.view` → `applications: []`,
  `guarantees: []`, Applications tab hidden.

## 11. Tests

**Backend unit**
| ID | Class/method | Given / When / Then |
|---|---|---|
| U1 | `RateResolverTest` | null rate + basis → PRODUCT; rate equal to product without permission → PRODUCT; custom rate with permission + flag → OVERRIDE; without permission → `403 RATE_OVERRIDE_NOT_ALLOWED`; flag off → `400 PRODUCT_RATE_LOCKED`; basis only → `RATE_REQUIRED`; 10.5 MONTHLY / 121 ANNUAL / 0 → `RATE_OUT_OF_RANGE`; 1.23456 → `RATE_OUT_OF_RANGE` (5 decimals) |
| U2 | `ScheduleServiceTest.rateOverrideRules` (changed, `ScheduleServiceTest.java:56-92`) | no permission + rate 2 → now `403 RATE_OVERRIDE_NOT_ALLOWED` (was PRODUCT); flag off → `400 PRODUCT_RATE_LOCKED` (was PRODUCT); both → OVERRIDE |
| U3 | `BusinessApplicationTermsTest` | product `effectiveFrom` tomorrow → `PRODUCT_NOT_EFFECTIVE`; amount below min / above max → `AMOUNT_OUT_OF_RANGE`; 50000.50 → `WHOLE_RUPEES`; tenure not in range → `TENURE_NOT_ALLOWED`; frequency omitted → DAILY; WEEKLY on DAILY-only product → `FREQUENCY_NOT_ALLOWED`; `termsAccepted = false` → `TERMS_NOT_ACCEPTED`; `hasExistingLoan` without amount → field error; negative `monthlyIncome` → field error |
| U4 | `GuarantorValidatorTest` | 0 or 3 → `GUARANTOR_COUNT_INVALID`; bad Verhoeff → `INVALID_AADHAAR`; phone `5123456789` → `INVALID_PHONE`; PAN `ABCDE12345` → `INVALID_PAN`; inactive relation → `UNKNOWN_RELATION`; `OTHER` without `relationOther` → field error; self Aadhaar → `SELF_GUARANTOR`; duplicate → `DUPLICATE_GUARANTOR`; occupation blank → accepted |
| U5 | `ProductCatalogImplTest` (or existing catalogue test) | `termsOf` returns `effectiveFrom`; 22-arg constructor gives `LocalDate.MIN` |

**Backend integration (Testcontainers)** — a 403 per endpoint for a user without the action
| ID | Call | User/action | Expected |
|---|---|---|---|
| I1 | Flyway on empty DB | — | 4 tables, `fk_loan_account_application`, `pipeline.application.view` + ADMIN grant; `DatabasePrivilegesIntegrationTest` (4 mutable tables), `PermissionCatalogueConsistencyTest` (code ↔ DB) pass |
| I2 | `POST` valid (product defaults, 1 guarantor) | `pipeline.apply.act` BRANCH | `201`; number `<branch>/<FY>/00001`; `DOCUMENTS / PENDING / IN_PROGRESS`; `repayment_frequency = DAILY`; `stage_event` seq 1 `START`; `audit_log` INSERT |
| I3 | `POST` customer `INACTIVE`, `BLACKLISTED`, `needs_review = 1`, migrated without phone, without Aadhaar; missing id | `pipeline.apply.act` | `400 CUSTOMER_NOT_ACTIVE` ×2, `CUSTOMER_NEEDS_REVIEW`, `CUSTOMER_KYC_INCOMPLETE` ×2; `404` |
| I4 | `POST` second open application; customer with 1 ACTIVE loan (max 1); after `REJECTED` | `pipeline.apply.act` | `409 APPLICATION_IN_PROGRESS`; `400 MAX_ACTIVE_LOANS_REACHED`; re-apply after reject `201` |
| I5 | `POST` branch outside scope; inactive branch; GROUP-only branch | BRANCH scope user | `403`; `400` field `INACTIVE_BRANCH` ×2 |
| I6 | `POST` product future `effectiveFrom`; inactive product; GROUP product | `pipeline.apply.act` | `400 PRODUCT_NOT_EFFECTIVE`; `404`; `404` |
| I7 | `POST` with rate 2: with / without `loan.rate.override`; product flag off; basis only; rate 11 MONTHLY | — | `201` `rateOverriddenBy` set / `403 RATE_OVERRIDE_NOT_ALLOWED` / `400 PRODUCT_RATE_LOCKED` / `400 RATE_REQUIRED` / `400 RATE_OUT_OF_RANGE` |
| I8 | `POST /api/loans/quote` rate 2 without `loan.rate.override` (changed `QuoteControllerIntegrationTest.java:186-199`) | `loan.quote` | now `403 RATE_OVERRIDE_NOT_ALLOWED` (was 200 PRODUCT); with override → 200 OVERRIDE unchanged |
| I9 | `POST` guarantor already on 2 active guarantees; one of 3 prior is `REJECTED`; guarantor blacklisted; guarantor is an active borrower with 0 guarantees; guarantor Aadhaar is a customer | `pipeline.apply.act` | `400 GUARANTOR_LIMIT_REACHED`; `201`; `400 GUARANTOR_BLACKLISTED`; `201`; `guarantor.customer_id` = that customer (rule 14) |
| I10 | Parallel `POST`: (a) same customer; (b) two customers sharing a guarantor on 1 active guarantee | `pipeline.apply.act` | (a) one `201`, one `409`; (b) one `201`, one `400 GUARANTOR_LIMIT_REACHED` |
| I11 | Generic `send-back` DOCUMENTS → APPLY, then `PUT` keeping guarantor 1 and replacing guarantor 2 (with files), stale `version`, unchanged overridden rate by an agent without override, wrong stage | `pipeline.documents.act`, `pipeline.apply.act` | `200`, back at `DOCUMENTS / PENDING`; guarantor 1 id kept; old guarantor 2 `active = 0`, its files soft-removed; stale → `409`; rate kept `200`; `PUT` at `DOCUMENTS` → `409` |
| I12 | `POST /files` `APPLICANT PHOTO` at APPLY; `GUARANTOR AADHAAR` for active / inactive guarantor; `SHOP_FRONT`; `CHEQUE` as `GUARANTOR` | `pipeline.apply.act` | applicant file in `customer_file` (not `application_file`); `201`; inactive guarantor → `400 FILE_TYPE_NOT_ALLOWED_HERE`; `201`; `400 FILE_TYPE_NOT_ALLOWED_HERE` |
| I13 | 31st application file; upload / remove at `TELE_VERIFICATION`; `APPLICANT` at `SHOP_VERIFICATION`; `SHOP` at `SHOP_VERIFICATION` with `pipeline.shop_verification.act`; upload on `REJECTED` | — | `400 APPLICATION_FILE_LIMIT`; `400 STAGE_FILES_LOCKED` ×2; `201`; `400 APPLICATION_CLOSED` |
| I14 | `GET /files/{id}/link` `APPLICATION_FILE`; `CUSTOMER_FILE` of this customer by a user **without** `customer.view`; `CUSTOMER_FILE` of another customer; `POST /remove` with reason | `pipeline.application.view` | `200` + `FILE_VIEW` audit; `200`; `404`; soft-removed |
| I15 | `GET /api/business/applications` and `/{id}` with ALL / BRANCH / OWN, with and without `customer.view_full_id` | `pipeline.application.view` | scope enforced; Aadhaar / PAN masked without full-id; detail shows `monthlyIncome`, `yearsInBusiness` |
| I16 | `GET /customers/{id}/profile` with / without `pipeline.application.view`, BRANCH scope; customer who is a guarantor on another application | `customer.view` | `applications[]` and `guarantees[]` filled only with the action and in scope; else `[]` |
| I17 | `GET /api/pipeline/applications/{id}/history`, generic `reject` at DOCUMENTS | `pipeline.history.view`, `pipeline.documents.act` | port works end-to-end; `version` increases; `FAILED / REJECTED`. (`T-52` refuses generic commands at `DOCUMENTS` and moves this test and I11's send-back to its own endpoint, `T-52` I18a) |
| I18 | 403 for each of the 7 application endpoints without its action; 401 without token | unprivileged / anonymous | `403` / `401` |
| I19 | `StageEngineIntegrationTest` and the 15 integration test classes that set `loan_account.application_id` | — | `TestPortsConfig` business `InMemoryStageSubjectPort` (`StageEngineIntegrationTest.java:80-81`) replaced (`@Primary` override or group-only), so `StageEngine` does not throw "Duplicate StageSubjectPort" (`StageEngine.java:64-68`); the 15 classes (S12: counted 2026-12-22 — `grep -rl setApplicationId backend/src/test` gives 16 files, 15 of them integration tests, `PostingServiceTest` is a Mockito test and unaffected; 25 test files reference business `loan_account` in total) insert a `loan_application` through a new `TestBusinessApplications.insert(...)` helper (like `TestCustomers`) and clean application tables in reverse FK order |

**Frontend unit (Vitest)** — Applications tab formatting and `<Can action="pipeline.application.view">` gating.

**Playwright (`frontend/e2e/T-34-customer-profile-applications.spec.ts`)**
| ID | User | Steps | Expected |
|---|---|---|---|
| P1 | admin (`pipeline.application.view`) | open a synthetic customer with one application and one guarantee | Applications tab shows the application row (number, stage badge, status) and the "Guarantor for" row |
| P2 | user with `customer.view` only | open the same customer | no Applications tab; other tabs work |

**Manual** — none (stage forms are tested in `T-19`).

## 12. Rollback

Code: revert the PR (also restores the quote's old silent fallback). DB, as `sn_migrate`, then delete the `V23` row
from `sn_core.flyway_schema_history`:
```sql
DELETE rp FROM sn_core.role_permission rp JOIN sn_core.permission p ON p.id = rp.permission_id
 WHERE p.code = 'pipeline.application.view';
DELETE FROM sn_core.permission WHERE code = 'pipeline.application.view';
DELETE FROM sn_core.stage_event WHERE loan_type = 'BUSINESS';
DELETE FROM sn_core.number_sequence WHERE kind = 'APPLICATION' AND loan_type = 'BUSINESS';
DELETE FROM sn_core.audit_log WHERE schema_name = 'sn_business'
   AND table_name IN ('loan_application', 'guarantor', 'application_file');
ALTER TABLE sn_business.loan_account DROP FOREIGN KEY fk_loan_account_application;
DROP TABLE sn_business.application_file;
DROP TABLE sn_business.guarantor_lock;
DROP TABLE sn_business.guarantor;
DROP TABLE sn_business.loan_application;
```
If `T-52` (V26) is applied, roll it back first (its tables reference `loan_application`). Data impact: business
applications, guarantors, application files and their stage history are lost; applicant KYC uploaded through an
application stays in `customer_file` (valid customer data). Before go-live there is no production data.

## 13. Docs to update (docs-sync)
- [ ] `docs/base/database.md`: 4 tables, `loan_account.application_id` FK, `sn_app` allowlist; **DB4 → resolved**
  (`database.md:192`: guarantor `customer_id` filled when the Aadhaar is a customer)
- [ ] `docs/base/api.md`: `/api/business/applications` endpoints; profile `applications` / `guarantees`; quote errors
- [ ] `docs/base/screens.md`: `CustomerProfilePage` Applications tab
- [ ] `docs/base/features.md`: D3, E1 → `T-34`; E2, E3 → `T-52`; forms → `T-19`
- [ ] `docs/base/open-questions.md`: I2, I4, I5, I8, P7 with the owner answers of 2026-12-22 (I5: cap is a constant, not a setting)
- [ ] `docs/architecture.md`: `business.applications` package; `CustomerApplicationsPort` (customers owns, applications implements); `ledger.schedule.RateResolver` shared by quote and apply
- [ ] `docs/tracker.md`: T-34 row (size L / 8), new `T-52` row (Claude updates the tracker)
- [ ] `docs/KNOWN_GAPS.md`: (a) `#12` fee refund after rejection → reassign to `T-35`; (b) new: guarantor cap `2` is a constant, move to `app_setting` later; (c) new: renewals / top-ups blocked by `maxActiveLoansPerPerson = 1`, needs a product setting or renewal ticket; (d) new: address-proof type not captured (D12)
- [ ] `docs/features/T-09-schedule-interest/spec.md` is **not** edited (approved spec); `api.md` carries the new quote errors

## 14. Assumptions
1. `T-33`, `T-47`, `T-32`, `T-09`, `T-25`, `T-07`, `T-03` are merged on `develop`; the 15 integration test classes
   touched by I19 belong to merged tickets (`T-07`, `T-08`, `T-10`, `T-11`, `T-12`, `T-33`, `T-36`, `T-37`, `T-38`).
2. `sanctioned_amount = requested_amount` at apply; `T-35` may change it.
3. Returning customers reuse active `customer_file` KYC; `T-52` checks them at Document verification.
4. `occupation` is free text because `OCCUPATION` lookup is seeded empty (`V5`).
5. `pipeline.application.view` is `BOTH` so `T-43` can reuse it for group applications.
6. Only `ADMIN` is seeded with `pipeline.application.view`; other roles get it on the Roles screen (`T-24`).
7. The applicant's KYC upload through an application needs only the stage action, not `customer.edit`; removing a
   customer KYC file still needs `customer.edit` on the profile.
8. `guarantees[]` matches on Aadhaar (not on `guarantor.customer_id`), so it also finds guarantor rows written before
   the customer existed.

## 15. Open questions

All decided by the owner on 2026-12-22.

1. **Guarantor cap and self-guarantee (`I5`, `DB4`).** Cap 2, self-guarantee, active borrowers as guarantors?
   *Decided by the owner 2026-12-22:* fixed constant `2` (KNOWN_GAPS entry to move it to settings later); refuse
   `SELF_GUARANTOR`; allow active borrowers of other loans within the cap. `DB4` resolved.
2. **Guarantor occupation.** *Decided by the owner 2026-12-22:* optional free text `VARCHAR(100)`, with a "Differs
   from legacy" row (D11; legacy mandatory, `GuarantorInfo.jsx:225`).
3. **Upper age limit (`I4`).** *Decided by the owner 2026-12-22:* no maximum age; 18+ from `T-33` only; no guarantor
   age check.
4. **Rate override (`P7`).** *Decided by the owner 2026-12-22:* explicit `403 RATE_OVERRIDE_NOT_ALLOWED`, `400
   PRODUCT_RATE_LOCKED`, `400 RATE_REQUIRED` and `T-09`'s `RATE_OUT_OF_RANGE`, through one resolver shared with the
   quote; `T-34` changes the quote to the same behaviour; `T-19` hides the rate fields when not allowed.
5. **Tele-verification max attempts (`F5`).** Moved to `T-52` §15 Q1.
6. **Split.** *Decided by the owner 2026-12-22:* `T-34` = application, guarantors, application files, port, profile
   `applications[]` + `guarantees[]` + Applications tab; new `T-52` = document and tele-verification; stage forms →
   `T-19`. Ids "T-34a / T-34b" are not used.
7. **Max active loans (`I2`).** *Decided by the owner 2026-12-22:* enforce `maxActiveLoansPerPerson` counting active
   loans plus open applications; renewals / top-ups → `KNOWN_GAPS`.
8. **Fee refund after rejection (`KNOWN_GAPS #12`).** *Decided by the owner 2026-12-22:* moves to `T-35`; listed in §13.
9. **Monthly income and years in business (`I8`).** *Decided by the owner 2026-12-22:* store as optional, show to
   approvers, no eligibility rule.

**Confirmed by the owner 2026-12-22 at approval** (choices made in the revision):
- `ProductTerms` gains `effectiveFrom`; `repayment_frequency` defaults to DAILY (as the T-09 quote).
- The application file-link endpoint with `source=APPLICATION_FILE|CUSTOMER_FILE` is built in T-34; T-52 uses it.
- Address-proof type is not stored (Differs D12, KNOWN_GAPS entry).
