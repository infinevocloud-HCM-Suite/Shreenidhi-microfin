# T-33 — Business customer master and profile

| Field | Value |
|---|---|
| Status | PR-OPEN |
| Phase | C1 (`docs/order-of-work.md`, group C. Business loans) |
| Loan type | Business |
| Branch | `feature/T-33-business-customer-master` (from `develop`) |
| PR | #68 |
| Depends on | T-07, T-25, T-32 (all MERGED) · decision D-08 (DECIDED: no person shared across loan types) · questions D1, D2 (answered), D4 (i18n base, T-00) |
| Approved by / date | Owner, 2026-12-17 |

## 1. Requirement
Branch staff need **one record per business customer**, found by Aadhaar or phone, that every later business
feature points at: the loan application (T-34), the loan account (`loan_account.borrower_id`), agent screens,
receipts and reports. Today the legacy app has no customer screen at all: a customer is created or overwritten
as a side effect of submitting a loan application, the server checks almost nothing, the "Customers" menu lists
loans, and KYC files hang off each application on Cloudinary.

T-33 delivers:
- the `sn_business.customer` and `sn_business.customer_file` tables, and the foreign key from `loan_account.borrower_id`;
- one server-side identity validator (Aadhaar with checksum, phone, PAN, pincode, email) in `common`, reused by T-34 (guarantors) and T-41 (members);
- create, edit, identity edit (by permission, with reason), status (active, inactive, blacklisted), lookup by Aadhaar or phone, a profile with the customer's loans, and KYC files in private storage through the T-25 file service;
- a **Customers** screen (list, add/edit dialog, profile with files and loans);
- `BorrowerNamePort` for business loans, so the agent, receipt, penalty and status screens show customer names instead of blanks.

Users: branch staff and managers (create, edit, look up), managers and admins (identity edits, status), agents
(look up and view their own customers), admins (everything, all branches).

Out of scope: the loan application and its rule "one application in progress" (T-34), guarantors (T-34),
mandatory-document checks per stage (T-34, from `ProductCatalog.documentsFor`), moving a customer to another branch
(question B2, see Known gaps), copying legacy customers (T-46) and their files (T-29), group members (T-41).

## 2. Business rules
**Identity and uniqueness**
1. One customer per Aadhaar number. Aadhaar is stored normalised: spaces and hyphens removed, 12 digits, first
   digit 2–9, **Verhoeff checksum valid**. A second customer with the same Aadhaar is refused with `AADHAAR_EXISTS`
   (409), and the response carries the existing customer's number and branch name, never their details.
2. Phone is stored normalised to 10 digits starting 6–9 (spaces, hyphens, dots, brackets and `+` removed; a leading
   `91` on 12 digits or `0` on 11 digits dropped). A phone held by another customer who is not flagged
   `needs_review` is refused with `PHONE_IN_USE` (409). A customer flagged `needs_review` does not block a phone,
   as legacy.
3. PAN is stored trimmed and upper-cased and must match `^[A-Z]{5}[0-9]{4}[A-Z]$`. PAN is **unique**: a PAN held by
   another customer is refused with `PAN_EXISTS` (409), with the existing customer's number and branch name only
   (owner, 2026-12-17; legacy allowed duplicates).
4. Pincode: 6 digits, first digit 1–9 (one space inside is removed before the check). Email: `^[^\s@]+@[^\s@]+\.[^\s@]+$`, at most 254 characters, stored lower-case.
5. All of rules 1–4 are checked **on the server** by `common.identity.IdentityRules` (pure, static, unit-tested);
   the screen runs the same patterns only to show errors early.

**Creating**
6. Required to create: branch, name, gender, marital status, date of birth, phone, address, district, state,
   pincode, Aadhaar, PAN. Optional: email (validated by rule 4 when given), business name, business type. (Legacy's
   form set, except email, which the owner made optional on 2026-12-17.)
7. Age on the day of creation (IST `Clock`) must be at least **18**. No upper limit in T-33 (question I4 belongs to T-34).
8. The branch must be one the user may act on for `customer.create` (`ScopeFilter.assertBranch`); with ALL scope
   any active branch of loan type BUSINESS or BOTH.
9. `customer_number` comes from `NumberGenerator.next(NumberKind.CUSTOMER, LoanType.BUSINESS, branchId, today)`, in
   the create transaction: `<branch code>/<FY>/<00001>` (decision D-12). It never changes, even if the branch did.
10. `business_type`, when given, must be an active value of lookup type `BUSINESS_TYPE` (`LookupService.exists`).
    `state_id` must be an active `sn_core.state`.
11. A new customer starts `ACTIVE`, `needs_review = 0`.

**Editing**
12. `customer.edit` changes only: gender, marital status, email, address, district, state, pincode, business name,
    business type. Each save sends the `version` it read; a stale version gives 409 `CONFLICT`.
13. **Identity fields** (name, date of birth, Aadhaar, phone, PAN) change only through the identity edit, which needs
    `customer.edit_identity` and a reason (5–200 characters). Rules 1–4 and 7 apply to the new values. Each identity
    edit writes one `audit_log` row (`UPDATE`, before and after, reason). A phone change needs no extra
    confirmation from the screen: the permission and the reason are the confirmation (legacy's "I confirm the
    customer changed their number" tick-box is dropped).
14. A successful identity edit that leaves the customer with a valid Aadhaar, phone and date of birth clears
    `needs_review` (only migrated rows ever have it set).
15. The branch is not editable in T-33 (question B2).

**Status**
16. Status is `ACTIVE`, `INACTIVE` or `BLACKLISTED`. Any change needs `customer.status` and a reason (5–200 characters),
    sets `status_reason`, `status_changed_at`, `status_changed_by`, and writes `audit_log` (`STATUS`, before and after,
    reason). Setting the same status again is refused with `STATUS_UNCHANGED` (400).
17. Status does **not** touch existing loans, receipts or collections. It tells T-34 whether a new application
    may start (`CustomerReadService.canApply(id)` is true only for `ACTIVE`) and whether an Aadhaar may stand as a
    guarantor (`CustomerReadService.isBlacklistedAadhaar(aadhaar)`: a BLACKLISTED customer may not be a guarantor,
    owner 2026-12-17); T-34 enforces both. Lookup and the add dialog show a red "Blacklisted" warning on a hit.
18. Nothing is hard-deleted (question I9). There is no delete endpoint.

**Files (KYC)**
19. A customer file has a type from lookup `FILE_TYPE`, limited to the customer types `PHOTO`, `AADHAAR`, `PAN`,
    `ADDRESS_PROOF`, `SIGNATURE`, `BANK_STATEMENT`, `CHEQUE`, `OTHER` (`SHOP_FRONT`, `SHOP_INSIDE` belong to the
    application, T-34). Others are refused with `FILE_TYPE_NOT_ALLOWED_HERE` (400).
20. Upload goes through `FileUploadService.store(FileCategory.CUSTOMER_DOCUMENT, file)` inside the transaction that
    inserts the `customer_file` row (JPEG, PNG, PDF; images ≤ 1 MB after server compression, 15 MB raw; PDF ≤ 10 MB;
    T-25 / question D2). Several files per type are allowed (bank statement pages, several cheques). At most
    **30 active files per customer** (`CUSTOMER_FILE_LIMIT`, 400).
21. Upload and remove need `customer.edit`. Remove is a soft remove (`active = 0`, `removed_at`, `removed_by`,
    `remove_reason` 5–200 characters); the stored object is kept. Removed files are listed only with `includeRemoved=true`.
22. Opening a file needs `customer.view` (with the customer in scope) and goes through `FileLinks.issue(new
    FileRef("sn_business", "customer_file", fileId, storageKey, fileName, contentType))`, which writes the
    `FILE_VIEW` audit row and returns a 5-minute signed link (T-25 rule 9).
23. Upload writes `audit_log` (`INSERT`, table `customer_file`, after = type, file name, size); remove writes `UPDATE`
    with the reason.

**Seeing customers (data scope on `customer.view`)**
24. ALL: every customer. BRANCH: customers whose `branch_id` is one of the user's branches. OWN: customers the user
    created (`created_by`) **or** who have a business loan whose current assignment (T-36 `agent_loan_assignment`,
    open row covering today) is held by the user. OWN is combined with the user's branches, as T-36 does.
25. Aadhaar and PAN are masked (`Mask.aadhaar`, `Mask.pan`: last 4 shown) in every response unless the user holds
    `customer.view_full_id`. Phone is shown in full (agents call customers). Names, Aadhaar, PAN and phone never go
    to logs (architecture section 4).

**Lookup (used by the Customers screen now, and by the application form in T-34)**
26. `GET /lookup` takes exactly one of `aadhaar` or `phone`, normalised and validated as rules 1–2 (invalid gives 400).
27. It searches **all** branches, so a duplicate is caught even when the customer belongs to another branch.
    - Not found: `{found: false}`.
    - Found and within the caller's `customer.view` scope: `{found: true, inScope: true, customer: <summary>}`.
    - Found outside scope: `{found: true, inScope: false, customerNumber, branchName}`, nothing else. The staff member asks that branch.
28. The summary includes `activeLoans` (count of the customer's business `loan_account` rows in `ACTIVE`, `OVERDUE`
    or `NPA`) and `totalLoans`.

**Profile**
29. `GET /{id}/profile` returns the customer, the active files list, and one row per business `loan_account` of the
    customer, newest first: loan id, loan number, branch name, status, principal, disbursed on, end date, current
    agent name (open T-36 assignment, or null), `totalDue` and `instalmentOutstanding` as of today from the ledger's
    existing read `PostingService.dues(LoanType.BUSINESS, loanId, today, null, false)`. No money is calculated in
    T-33 or in the browser. Receipts per loan are opened through the existing `GET /api/loans/{loanId}/receipts`.
30. Applications in progress are added to the profile by T-34 (there is no `loan_application` table yet).

**Names for other screens**
31. `business.customers.CustomerBorrowerNamePort implements BorrowerNamePort` returns the customer's name for
    `LoanType.BUSINESS` and `Optional.empty()` for `GROUP`. It replaces `NoBorrowerNamePort` for business (the
    fallback stays for group until T-41). It adds a batch method `namesOf(LoanType, Collection<Long>)` to
    `BorrowerNamePort` (default: loop over `nameOf`) and T-36's `AgentAssignmentQueryService` list uses it (removes
    the N+1 at `AgentAssignmentQueryService:197`).

## 3. Legacy behaviour (reference)
Paths: `BE/` = `be-main/src/main/java/sreenidhi/microfinanceSystem/`, `MIG/` = `be-main/src/main/resources/db/migration/`,
`FE/` = `fe-main/src/`, `PI` = `FE/LoanApplication/PersonalInformation.jsx`, `CSI` = `BE/serviceimpl/customer/CustomerServiceImpl.java`,
`CPSI` = `BE/serviceimpl/customer/CustomerProfileServiceImpl.java`, `LASI` = `BE/service/impl/LoanApplicationServiceImpl.java`.

| # | Rule as the legacy app does it | Legacy code (`file:line`) | Kept? |
|---|---|---|---|
| L1 | Table `customer`, one row per Aadhaar (unique, nullable), id shown as `C-<id>` | `BE/model/Customer.java:11-78`; `MIG/V2__R-09_create_customer.sql:4-28`; `CPSI:253` | Yes, with a readable number (D2) |
| L2 | Customer is found by normalised Aadhaar, or created, only inside the application submit | `LASI:94`; `CSI:141-193` | Changed (D1) |
| L3 | Aadhaar: strip spaces and hyphens, `^[2-9][0-9]{11}$`, no checksum | `BE/util/AadhaarNormalizer.java:15-24`; `CSI:126-129` | Yes + checksum (D3) |
| L4 | Phone: strip punctuation and `+`, drop `91`/`0` prefix, `^[6-9][0-9]{9}$` | `BE/util/PhoneNormalizer.java:45-59`; `CSI:131-134` | Yes |
| L5 | PAN: trim + upper-case on server; format `^[A-Z]{5}[0-9]{4}[A-Z]$` only in the browser; not unique | `CSI:235-239`; `PI:231-235`; `V2:6-27` | Format yes, now on the server; uniqueness changed (D16) |
| L6 | Email, pincode (6 digits, first not 0), age ≥ 18 and required fields checked only in the browser | `PI:166-169, 189-205, 217-221, 237-245, 523-574` | Yes, now on the server; email optional (D15) |
| L7 | Phone held by another customer (not `needs_review`) is refused: "This mobile belongs to another customer" | `BE/repository/CustomerRepository.java:22-35`; `CSI:136-139`; `PI:90-137` | Yes |
| L8 | Phone change on an existing customer needs `confirmPhoneUpdate` | `CSI:149-156`; `PI:964-992` | Changed (D5) |
| L9 | DOB is never changed once set; screen shows "Locked (from Customer Master)" | `CSI:158, 219-233`; `PI:917-931` | Changed (D5) |
| L10 | Each new application overwrites email, marital status, address, district, state, pincode, business name/type, even with blanks | `CSI:162-169` | No (D6) |
| L11 | Lookup by Aadhaar returns details incl. full PAN, loan counts, outstanding, "application in progress"; ADMIN, AGENT | `BE/controller/CustomerMasterController.java:28-37`; `CSI:41-94` | Yes, masked and scoped (D7) |
| L12 | Profile: details with Aadhaar/PAN masked to last 4, photo, branch and agent of newest loan, loans with amounts, guarantors and documents per loan; ADMIN and APPROVAL_MANAGER, branch-limited | `CPSI:130-169, 214-360`; `BE/util/MaskUtil.java:13-30`; `BE/dto/customer/CustomerProfileDTO.java:14-46` | Yes, guarantors and applications in T-34 |
| L13 | No status column; only `needs_review` (set by backfill when Aadhaar missing or invalid, never cleared) | `Customer.java:60`; `MIG/V3__R-09_backfill_customer.sql:36-52` | Changed (D8, D9) |
| L14 | No branch on the customer; branch comes from the application | `LASI:83-92`; `CPSI:281-289` | Changed (D10) |
| L15 | KYC files belong to the application (`loan_files`), on Cloudinary; images shrunk to 100 KB in the browser | `BE/model/LoanFile.java:33-34`; `BE/service/impl/CloudinaryServiceImpl.java:26-39`; `FE/utils/imageCompressor.js:10-89` | Changed (D11) |
| L16 | File types: borrower photo, Aadhaar, PAN, business proof, address proof, signature, bank statement, signed cheques | `BE/enumuration/FileType.java:4-15`; `BE/controller/LoanApplicationController.java:42-53` | Yes (lookup `FILE_TYPE`) |
| L17 | Lists fixed in the browser: gender Male/Female/Other; marital Single/Married/Divorced/Widowed; business type Retail…HomeBusiness | `PI:886-888, 907-910`; `FE/LoanApplication/BusinessDetails.jsx:124-129` | Yes (gender/marital as enums, business type as T-32 lookup) |
| L18 | Address is free text + district + state (free text) + pincode | `Customer.java:42-52`; `PI:1028-1056` | State becomes `sn_core.state` (D12) |
| L19 | "Customers" menu lists **loans** (`CustomerAccounts.jsx`); `Customers.jsx` is dead code | `FE/components/Layout/MainLayout.jsx:263-265`; `FE/pages/CustomerAccounts.jsx:48-67`; `FE/pages/Customers.jsx:1` | Changed (D13) |

## 4. Differs from legacy
| # | Legacy | New | Why (issue / decision) |
|---|---|---|---|
| D1 | Customer only created inside the application submit | Customer created and edited on its own screen; T-34's application picks an existing customer or creates one through the same `CustomerService` | Features D1/D2; one write path for customer data |
| D2 | Display id `C-<id>` | `customer_number` `<branch>/<FY>/<seq>` | Decision D-12 |
| D3 | Aadhaar format only | Format + Verhoeff checksum on the server | Question I3 (one validator, server-side); catches typing errors |
| D4 | PAN, email, pincode, age, required fields only in the browser | All on the server (`IdentityRules` + bean validation) | Question I3; legacy accepts anything from a direct API call |
| D5 | DOB locked forever; phone changed by a tick-box | Name, DOB, Aadhaar, phone, PAN changed only with `customer.edit_identity` + reason + audit row | Question I7 (suggestion adopted); legacy could never fix a wrong DOB |
| D6 | Each application overwrites contact/business fields, even with blanks | The application never writes customer fields; edits go through the customer screen | Legacy silently erased data; architecture "no copies of customer details" |
| D7 | Lookup gives full PAN, DOB to agents; only Aadhaar match | Aadhaar/PAN masked unless `customer.view_full_id`; lookup by Aadhaar or phone; outside-scope hits show only number + branch | Architecture section 4 (masking, data scope); features D1 |
| D8 | No status | `ACTIVE` / `INACTIVE` / `BLACKLISTED` with reason and audit; T-34 refuses new applications unless ACTIVE | `database.md` customer row; legacy had no way to stop lending to a customer |
| D9 | `needs_review` never cleared | Cleared by a successful identity edit (rule 14) | Legacy flag was a dead end |
| D10 | No branch on the customer | Home `branch_id` (required), used for data scope and the customer number | Architecture data scope (BRANCH) |
| D11 | Files per application, Cloudinary, 100 KB browser shrink | KYC files per customer in private storage via T-25 (server compression, 1 MB) | Question D2; architecture N3 |
| D12 | State as free text | `state_id` → `sn_core.state`; district stays free text | T-23 state master exists; districts have no master |
| D13 | "Customers" menu lists loans | Lists customers; loans are on the profile | Features D1/D2 |
| D14 | Lookup and profile by role names (ADMIN, AGENT, APPROVAL_MANAGER) | Permissions `customer.*` with data scope | CLAUDE.md rule 5 |
| D15 | Email required on the form | Email optional, validated when given | Owner 2026-12-17: many small-shop customers have no email |
| D16 | PAN not unique | PAN unique (`uk_customer_pan`), 409 `PAN_EXISTS` | Owner 2026-12-17: one PAN on two customers is a typing error or fraud |
| D17 | No status, so no blacklist | BLACKLISTED customer cannot apply or be a guarantor (guarantor check in T-34) | Owner 2026-12-17 |

## 5. Database
| Schema.table | New/Changed | Columns / notes |
|---|---|---|
| `sn_business.customer` | New | see SQL. Aadhaar, phone and DOB may be NULL **only** on migrated rows (`ck_customer_identity`); `phone_key` (generated) is unique so a phone belongs to one non-review customer |
| `sn_business.customer_file` | New | see SQL; soft remove; `storage_key` unique |
| `sn_business.loan_account` | Changed | FK `fk_loan_account_borrower (borrower_id) → customer(id)` (index `ix_loan_account_borrower` exists since V2) |
| `sn_core.permission`, `role_permission`, `menu_item` | Seed rows | 7 permissions, ADMIN grants, menu item `customers` |

`AppGrantsFlywayCallback.MUTABLE_TABLES` (`sn_business` set) gains `customer` and `customer_file`.

```sql
-- backend/src/main/resources/db/migration/V19__T-33_business_customer.sql
-- T-33: business customer master, customer files, borrower FK, permissions, menu.
-- V18 is T-11 (loan status write-off). If another migration takes V19 first, renumber at build.
SET @now = CURRENT_TIMESTAMP(3);

-- ===================================================================== customer
CREATE TABLE sn_business.customer (
    id                  BIGINT        NOT NULL AUTO_INCREMENT,
    customer_number     VARCHAR(30)   NOT NULL,                 -- <branch>/<FY>/<seq>, NumberKind.CUSTOMER
    aadhaar_number      CHAR(12)      NULL,                     -- normalised; NULL only on migrated rows
    pan_number          CHAR(10)      NULL,                     -- upper-case, unique; required by the app for new rows
    name                VARCHAR(150)  NOT NULL,
    gender              VARCHAR(10)   NULL,                     -- MALE, FEMALE, OTHER
    date_of_birth       DATE          NULL,                     -- NULL only on migrated rows
    marital_status      VARCHAR(10)   NULL,                     -- SINGLE, MARRIED, DIVORCED, WIDOWED
    phone               CHAR(10)      NULL,                     -- normalised; NULL only on migrated rows
    phone_key           CHAR(10)      GENERATED ALWAYS AS (IF(needs_review = 0, phone, NULL)) STORED,
    email               VARCHAR(254)  NULL,
    address             VARCHAR(500)  NULL,
    district            VARCHAR(100)  NULL,
    state_id            BIGINT        NULL,                     -- sn_core.state (no cross-schema FK)
    pincode             CHAR(6)       NULL,
    business_name       VARCHAR(150)  NULL,
    business_type       VARCHAR(40)   NULL,                     -- lookup_value.code of BUSINESS_TYPE (no FK)
    branch_id           BIGINT        NOT NULL,                 -- sn_core.branch (no cross-schema FK); home branch
    status              VARCHAR(12)   NOT NULL DEFAULT 'ACTIVE',
    status_reason       VARCHAR(200)  NULL,
    status_changed_at   DATETIME(3)   NULL,
    status_changed_by   BIGINT        NULL,
    needs_review        TINYINT(1)    NOT NULL DEFAULT 0,       -- migrated rows with missing or invalid identity
    migrated_from       VARCHAR(50)   NULL,                     -- legacy customer.id (T-46)
    version             BIGINT        NOT NULL DEFAULT 0,
    created_at          DATETIME(3)   NOT NULL,
    created_by          BIGINT        NOT NULL,
    updated_at          DATETIME(3)   NULL,
    updated_by          BIGINT        NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_customer_number (customer_number),
    UNIQUE KEY uk_customer_aadhaar (aadhaar_number),
    UNIQUE KEY uk_customer_phone_key (phone_key),
    UNIQUE KEY uk_customer_migrated_from (migrated_from),
    UNIQUE KEY uk_customer_pan (pan_number),
    KEY ix_customer_phone (phone),
    KEY ix_customer_branch_status (branch_id, status),
    KEY ix_customer_name (name),
    KEY ix_customer_created_by (created_by),
    CONSTRAINT ck_customer_status         CHECK (status IN ('ACTIVE', 'INACTIVE', 'BLACKLISTED')),
    CONSTRAINT ck_customer_gender         CHECK (gender IS NULL OR gender IN ('MALE', 'FEMALE', 'OTHER')),
    CONSTRAINT ck_customer_marital_status CHECK (marital_status IS NULL OR marital_status IN ('SINGLE', 'MARRIED', 'DIVORCED', 'WIDOWED')),
    CONSTRAINT ck_customer_needs_review   CHECK (needs_review IN (0, 1)),
    CONSTRAINT ck_customer_identity       CHECK (migrated_from IS NOT NULL
                                                 OR (aadhaar_number IS NOT NULL AND phone IS NOT NULL AND date_of_birth IS NOT NULL)),
    CONSTRAINT ck_customer_status_reason  CHECK (status = 'ACTIVE' OR status_reason IS NOT NULL)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- ===================================================================== customer_file
CREATE TABLE sn_business.customer_file (
    id                  BIGINT        NOT NULL AUTO_INCREMENT,
    customer_id         BIGINT        NOT NULL,
    file_type           VARCHAR(40)   NOT NULL,                 -- lookup_value.code of FILE_TYPE (customer subset)
    storage_key         VARCHAR(255)  NOT NULL,                 -- FileStore key (CUSTOMER_DOCUMENT folder)
    file_name           VARCHAR(255)  NOT NULL,                 -- original name as uploaded
    content_type        VARCHAR(50)   NOT NULL,                 -- image/jpeg, image/png, application/pdf
    size_bytes          BIGINT        NOT NULL,                 -- stored size
    original_size_bytes BIGINT        NOT NULL,                 -- size before server compression
    sha256              CHAR(64)      NOT NULL,
    uploaded_at         DATETIME(3)   NOT NULL,
    active              TINYINT(1)    NOT NULL DEFAULT 1,
    removed_at          DATETIME(3)   NULL,
    removed_by          BIGINT        NULL,
    remove_reason       VARCHAR(200)  NULL,
    migrated_from       VARCHAR(50)   NULL,                     -- legacy loan_files.id (T-29)
    created_at          DATETIME(3)   NOT NULL,
    created_by          BIGINT        NOT NULL,
    updated_at          DATETIME(3)   NULL,
    updated_by          BIGINT        NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_customer_file_storage_key (storage_key),
    UNIQUE KEY uk_customer_file_migrated_from (migrated_from),
    KEY ix_customer_file_customer (customer_id, active, file_type),
    CONSTRAINT fk_customer_file_customer FOREIGN KEY (customer_id) REFERENCES sn_business.customer (id),
    CONSTRAINT ck_customer_file_active   CHECK (active IN (0, 1)),
    CONSTRAINT ck_customer_file_removed  CHECK ((active = 1 AND removed_at IS NULL)
                                                OR (active = 0 AND removed_at IS NOT NULL AND remove_reason IS NOT NULL))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- ===================================================================== loan_account → customer
ALTER TABLE sn_business.loan_account
    ADD CONSTRAINT fk_loan_account_borrower FOREIGN KEY (borrower_id) REFERENCES sn_business.customer (id);

-- ===================================================================== permissions
INSERT INTO sn_core.permission (code, kind, parent_id, label, loan_type, sort_order, scope_applies, created_at, created_by) VALUES
 ('customer.view',   'SCREEN', NULL, 'Customers: list, profile and files',                 'BUSINESS', 300, 1, @now, 1),
 ('customer.lookup', 'API',    NULL, 'Customers: look up by Aadhaar or phone (all branches)', 'BUSINESS', 307, 0, @now, 1);
INSERT INTO sn_core.permission (code, kind, parent_id, label, loan_type, sort_order, scope_applies, created_at, created_by)
SELECT v.code, 'BUTTON', p.id, v.label, 'BUSINESS', v.sort_order, v.scope_applies, @now, 1
  FROM sn_core.permission p
  JOIN (          SELECT 'customer.create' AS code, 'Customers: add a customer' AS label, 301 AS sort_order, 1 AS scope_applies
        UNION ALL SELECT 'customer.edit',          'Customers: edit contact, address, business; upload and remove files', 302, 1
        UNION ALL SELECT 'customer.edit_identity', 'Customers: change name, date of birth, Aadhaar, phone, PAN',         303, 1
        UNION ALL SELECT 'customer.status',        'Customers: set active, inactive or blacklisted',                     304, 1
        UNION ALL SELECT 'customer.view_full_id',  'Customers: see full Aadhaar and PAN',                                305, 0
       ) v
 WHERE p.code = 'customer.view';

INSERT INTO sn_core.role_permission (role_id, permission_id, scope, created_at, created_by)
SELECT r.id, p.id, 'ALL', @now, 1
  FROM sn_core.roles r
  JOIN sn_core.permission p
 WHERE r.code = 'ADMIN'
   AND p.code IN ('customer.view', 'customer.create', 'customer.edit', 'customer.edit_identity',
                  'customer.status', 'customer.view_full_id', 'customer.lookup')
   AND NOT EXISTS (SELECT 1 FROM sn_core.role_permission x
                    WHERE x.role_id = r.id AND x.permission_id = p.id);

-- ===================================================================== menu (top level, after home)
INSERT INTO sn_core.menu_item (item_key, kind, parent_id, label_key, label, path, icon, permission_id, loan_type, sort_order, phone_bar_allowed, created_at, created_by)
SELECT 'customers', 'ITEM', NULL, 'menu.customers', 'Customers', '/app/business/customers',
       'people', p.id, 'BUSINESS', 300, 0, @now, 1
  FROM sn_core.permission p
 WHERE p.code = 'customer.view'
   AND NOT EXISTS (SELECT 1 FROM sn_core.menu_item m WHERE m.item_key = 'customers');
```

Rollback SQL is in section 12.

Action seeds: the 7 `customer.*` rows above, each also declared as a `@PermissionDef` constant in
`business.customers.CustomerPermissions` (consistency test). Only `ADMIN` is seeded (V3 rule: every new permission
goes to ADMIN); other roles get them on the Roles screen (T-24). A role that creates or edits customers also needs
`lookup.read` (business types) and `location.read` (states) for the form's lists; the Roles screen help text says so
(no automatic grant).

**Data from legacy (T-46 and T-29 do the copy; T-33 only fixes the target):**

| Legacy | New | Note |
|---|---|---|
| `customer.id` | `customer.migrated_from` | |
| `customer.aadhaar_number` | `aadhaar_number` | normalised; invalid format or checksum → `NULL` + `needs_review = 1` |
| `customer.phone` | `phone` | normalised (rule 2); unnormalisable → `NULL` + `needs_review = 1` |
| `customer.pan_number` | `pan_number` | upper-cased; bad format, or a PAN already used by another legacy customer (all but the most recently updated one keep it) → `NULL` + `needs_review = 1` |
| `customer.name`, `gender`, `marital_status`, `dob`, `email`, `address`, `district`, `pincode`, `business_name` | same-named columns (`dob` → `date_of_birth`) | gender / marital mapped to upper-case codes; unknown → `NULL` |
| `customer.state` (text) | `state_id` | matched by name to `sn_core.state`; no match → `NULL` + `needs_review = 1` |
| `customer.business_type` (text) | `business_type` | `StreetVendor` → `STREET_VENDOR`, `HomeBusiness` → `HOME_BUSINESS`, others upper-cased |
| `customer.needs_review` | `needs_review` | OR-ed with the flags above |
| branch of the customer's newest application (`loan_applications.branch_id`) | `branch_id` | |
| — | `customer_number` | generated by T-46 with `NumberGenerator` at the newest application's date |
| `loan_files` of types BORROWER_PHOTO, AADHAR, PAN, ADDRESS_PROOF, SIGNATURE, BANK_STATEMENT, SIGNED_CHEQUES, BUSINESS_PROOF of the **newest** application with that type | `customer_file` (PHOTO, AADHAAR, PAN, ADDRESS_PROOF, SIGNATURE, BANK_STATEMENT, CHEQUE, OTHER) | T-29 copies the bytes; older applications' files go to `application_file` (T-34). Legacy enum spellings to be confirmed by T-46 against `BE/enumuration/FileType.java:4-15` |

Reconciliation (T-46): count of legacy customers = count of `customer` rows with `migrated_from`; count with
`needs_review = 1` reported; every migrated `loan_account.borrower_id` resolves (the FK guarantees it).

## 6. Domain / DTOs
Package root `com.shreenidhi.microfin.business.customers` (`business` must not import `group`).

| Class | Package | New/Changed | Fields |
|---|---|---|---|
| `IdentityRules` | `common.identity` | New | static `normalizeAadhaar(String)`, `isValidAadhaar(String)` (format + Verhoeff), `normalizePhone(String)`, `isValidPhone`, `normalizePan`, `isValidPan`, `normalizePincode`, `isValidPincode`, `isValidEmail`, `ageOn(LocalDate dob, LocalDate on)`. Pure, no Spring |
| `Verhoeff` | `common.identity` | New | static `isValid(String digits)` |
| `CustomerPermissions` | `business.customers` | New | `@PermissionDef` constants: `VIEW`, `CREATE`, `EDIT`, `EDIT_IDENTITY`, `STATUS`, `VIEW_FULL_ID`, `LOOKUP` |
| `Customer` | `business.customers.domain` | New | entity on `sn_business.customer` (`@Table(catalog="sn_business")`), extends `AuditedEntity`, `@Version version`; enums `Gender`, `MaritalStatus`, `CustomerStatus` |
| `CustomerFile` | `business.customers.domain` | New | entity on `customer_file` |
| `CustomerRepository`, `CustomerFileRepository` | `business.customers.domain` | New | `findByAadhaarNumber`, `findByPhoneKey`, `findByPanNumber`, `countByCustomerIdAndActiveTrue`, `JpaSpecificationExecutor<Customer>` |
| `CustomerService` | `business.customers` | New | `create`, `update`, `updateIdentity`, `changeStatus`; the only writer of `customer` (T-34 calls `create`) |
| `CustomerQueryService` | `business.customers` | New | `list`, `get`, `profile`, `lookup` |
| `CustomerFileService` | `business.customers` | New | `upload`, `list`, `link`, `remove` |
| `CustomerReadService` | `business.customers` | New | for T-34 / T-46 / reports: `Optional<CustomerSummary> find(Long id)`, `Map<Long,String> namesOf(Collection<Long>)`, `boolean canApply(Long id)`, `boolean isBlacklistedAadhaar(String aadhaar)` |
| `CustomerScope` | `business.customers` | New | `Specification<Customer>` for OWN (rule 24), used with `ScopeSpecifications.of(filter, "branchId", CustomerScope::own)` |
| `CustomerBorrowerNamePort` | `business.customers` | New | implements `ledger.posting.BorrowerNamePort` for BUSINESS |
| `BorrowerNamePort` | `ledger.posting` | Changed | adds `default Map<Long,String> namesOf(LoanType, Collection<Long>)` |
| `NoBorrowerNamePort` | `ledger.posting` | Unchanged | still the `@Fallback`; T-33's bean wins for all types and returns empty for GROUP. T-41 turns the port into one source per loan type |
| `AgentAssignmentQueryService` | `business.agents` | Changed | uses `namesOf` for a page of rows |
| `AppGrantsFlywayCallback` | `common.persistence` | Changed | `customer`, `customer_file` in `MUTABLE_TABLES` |

Request / response records (`business.customers.api`):

| Record | Fields |
|---|---|
| `CustomerCreateRequest` | `branchId`, `name`, `gender`, `maritalStatus`, `dateOfBirth`, `phone`, `email?`, `address`, `district`, `stateId`, `pincode`, `aadhaarNumber`, `panNumber`, `businessName?`, `businessType?` (bean validation: not blank, sizes as SQL) |
| `CustomerUpdateRequest` | `version`, `gender`, `maritalStatus`, `email?`, `address`, `district`, `stateId`, `pincode`, `businessName?`, `businessType?` |
| `CustomerIdentityRequest` | `version`, `name?`, `dateOfBirth?`, `aadhaarNumber?`, `phone?`, `panNumber?`, `reason` (at least one field besides reason, else 400 `NOTHING_TO_CHANGE`) |
| `CustomerStatusRequest` | `version`, `status`, `reason` |
| `CustomerResponse` | `id`, `customerNumber`, `name`, `gender`, `maritalStatus`, `dateOfBirth`, `phone`, `email`, `address`, `district`, `stateId`, `stateName`, `pincode`, `aadhaarNumber` (masked unless `view_full_id`), `panNumber` (same), `businessName`, `businessType`, `businessTypeLabel`, `branchId`, `branchName`, `status`, `statusReason`, `needsReview`, `version`, `createdAt` |
| `CustomerListRow` | `id`, `customerNumber`, `name`, `phone`, `aadhaarNumber` (masked unless …), `branchName`, `status`, `needsReview`, `activeLoans` |
| `CustomerSummary` | `id`, `customerNumber`, `name`, `phone`, `aadhaarNumber` (masked unless …), `branchId`, `branchName`, `status`, `activeLoans`, `totalLoans` |
| `CustomerLookupResponse` | `found`, `inScope?`, `customer?` (`CustomerSummary`), `customerNumber?`, `branchName?` |
| `CustomerProfileResponse` | `customer` (`CustomerResponse`), `files` (`CustomerFileResponse[]`), `loans` (`CustomerLoanRow[]`) |
| `CustomerLoanRow` | `loanId`, `loanNumber`, `branchName`, `status`, `principal`, `disbursedOn`, `endDate`, `agentName?`, `totalDue`, `instalmentOutstanding` (money as numbers with 2 decimals) |
| `CustomerFileResponse` | `id`, `fileType`, `fileTypeLabel`, `fileName`, `contentType`, `sizeBytes`, `uploadedAt`, `uploadedByName`, `active`, `removedAt?`, `removeReason?` |

Audit payloads use the field names `aadhaarNumber`, `panNumber`, `phone`, so `AuditLogService` masks them by key.

## 7. Endpoints
Base `/api/business/customers`. Acting user from `CurrentUsers.require()`, never from the payload. Every
`{id}` endpoint loads the customer and checks it against the caller's scope on `customer.view` (out of scope = 404
`NOT_FOUND`, so existence is not leaked), except lookup (rule 27).

| Method | Path | Action (`hasAuthority`) | Request | Response | Errors |
|---|---|---|---|---|---|
| GET | `/api/business/customers` | `customer.view` | `q?` (name contains, customer number prefix, 10-digit phone exact, 12-digit Aadhaar exact; min 2 chars), `branchId?`, `status?` (default ACTIVE+INACTIVE+BLACKLISTED), `needsReview?`, `page`, `size` (≤ 100), `sort` (`name`, `customerNumber`, `createdAt`) | `Page<CustomerListRow>` | 400 `INVALID_FILTER`, `INVALID_PAGE_SIZE`; 403 branch outside scope |
| GET | `/{id}` | `customer.view` | — | `CustomerResponse` | 404 |
| POST | `` | `customer.create` | `CustomerCreateRequest` | 201 `CustomerResponse` | 400 `VALIDATION_FAILED` (field errors: `INVALID_AADHAAR`, `INVALID_PHONE`, `INVALID_PAN`, `INVALID_PINCODE`, `INVALID_EMAIL`, `UNDER_AGE`, `UNKNOWN_BUSINESS_TYPE`, `UNKNOWN_STATE`); 403 branch outside scope; 409 `AADHAAR_EXISTS`, `PHONE_IN_USE`, `PAN_EXISTS` |
| PUT | `/{id}` | `customer.edit` | `CustomerUpdateRequest` | `CustomerResponse` | 400; 404; 409 `CONFLICT` (version) |
| PUT | `/{id}/identity` | `customer.edit_identity` | `CustomerIdentityRequest` | `CustomerResponse` | 400 (as create + `NOTHING_TO_CHANGE`, `REASON_REQUIRED`); 404; 409 `AADHAAR_EXISTS`, `PHONE_IN_USE`, `PAN_EXISTS`, `CONFLICT` |
| PUT | `/{id}/status` | `customer.status` | `CustomerStatusRequest` | `CustomerResponse` | 400 `STATUS_UNCHANGED`, `REASON_REQUIRED`; 404; 409 `CONFLICT` |
| GET | `/lookup` | `customer.lookup` | `aadhaar` **or** `phone` | `CustomerLookupResponse` | 400 `INVALID_AADHAAR`, `INVALID_PHONE`, `INVALID_FILTER` (none or both given) |
| GET | `/{id}/profile` | `customer.view` | — | `CustomerProfileResponse` | 404 |
| GET | `/{id}/files` | `customer.view` | `includeRemoved?` | `CustomerFileResponse[]` | 404 |
| POST | `/{id}/files` | `customer.edit` | multipart `file`, `fileType` | 201 `CustomerFileResponse` | 400 `FILE_TYPE_NOT_ALLOWED_HERE`, `CUSTOMER_FILE_LIMIT`, T-25 codes (`FILE_EMPTY`, `FILE_TYPE_NOT_ALLOWED`, `IMAGE_TOO_LARGE_DIMENSIONS`); 413 `FILE_TOO_LARGE`; 404 |
| GET | `/{id}/files/{fileId}/link` | `customer.view` | — | `FileViewLink` (`url`, `fileName`, `contentType`, `expiresAt`) | 404 (also for a file of another customer) |
| POST | `/{id}/files/{fileId}/remove` | `customer.edit` | `{reason}` | `CustomerFileResponse` | 400 `REASON_REQUIRED`, `FILE_ALREADY_REMOVED`; 404 |

The signed link itself is served by T-25's `GET /api/files/view` (`account.file.view`, implicit).
`customer.create`, `edit`, `edit_identity` and `status` additionally check the customer's (or new customer's)
branch against the scope of **that** action (`DataScopes.filter(<action>)` + `assertBranch`; OWN on these means
customers the user may see under OWN of `customer.view`).

## 8. Service logic
**Create** (`CustomerService.create`, `@Transactional`):
1. `user = CurrentUsers.require()`; `DataScopes.filter(CREATE).assertBranch(req.branchId)`; branch must be active and BUSINESS/BOTH (`BranchReadService.activeBranchIds(List.of(BUSINESS, BOTH)).contains(branchId)`, else 400 field error `INACTIVE_BRANCH`).
2. Normalise Aadhaar, phone, PAN, pincode, email (lower-case); validate all fields; collect every field error and throw one `FieldValidationException` (not one at a time).
3. `customerRepository.findByAadhaarNumber(aadhaar)` → if present, 409 `AADHAAR_EXISTS` with `customerNumber` and `branchName` in the problem's extra properties.
4. `findByPhoneKey(phone)` → if present, 409 `PHONE_IN_USE`; `findByPanNumber(pan)` → if present, 409 `PAN_EXISTS` (same extras).
5. `customer_number = numberGenerator.next(CUSTOMER, BUSINESS, branchId, AppTime.today(clock))`.
6. Save. The unique keys stay the last guard under a race: a `DataIntegrityViolationException` on `uk_customer_aadhaar` / `uk_customer_phone_key` / `uk_customer_pan` is mapped to the same 409 codes (inspect the constraint name).
7. `auditLogService.record(new AuditEvent("sn_business", "customer", id, INSERT, null, snapshot, null))`.

**Update**: load with scope check, compare `version`, apply the allowed fields only, validate, save, audit `UPDATE` (before/after of the changed fields only).

**Identity update**: as update, plus rules 1–4 and 7 on each given field, uniqueness checks excluding this customer, audit `UPDATE` with `reason`; then rule 14 (`needs_review` → 0 when Aadhaar, phone and DOB are all present and valid).

**Status**: load, scope check on `customer.status`, version, rule 16, set the status fields, audit `STATUS` with reason.

**List** (`CustomerQueryService.list`, read-only transaction): `scope = DataScopes.filter(VIEW)`, optional `branchId`
narrows (`assertBranch` + `narrowToBranch`); `spec = ScopeSpecifications.of(scope, "branchId", CustomerScope::own)` AND filters.
`q` handling: 12 digits → Aadhaar equality after normalising; 10 digits → phone equality; contains `/` → customer
number prefix; else name `LIKE %q%` (escape `%`/`_`). `activeLoans` for the page in one grouped query on `loan_account`
(`borrower_id IN (…) AND status IN ('ACTIVE','OVERDUE','NPA')`). Branch names via `BranchReadService.namesOf`.

**OWN predicate** (`CustomerScope.own(filter, today)`): `created_by = filter.userId()` OR EXISTS (`loan_account l` JOIN
`agent_loan_assignment a` ON `a.loan_id = l.id` WHERE `l.borrower_id = customer.id` AND `a.agent_user_id = userId`
AND the row covers today: `a.start_date <= today` AND `end_date` and `planned_end_date` each NULL or `>= today`, the same
test as T-36 `BusinessOwnLoans`; rule 24, owner 2026-12-18).

**Lookup**: normalise and validate; find by Aadhaar or by `phone` (any `needs_review`); then decide `inScope` by
running the same scope spec for that id; build the response per rule 27. Never audited (read).

**Profile**: `get` + active files + loans: `BusinessLoanAccountRepository` (ledger, read-only) by `borrower_id`,
ordered `disbursed_on DESC, id DESC`; for each, `postingService.dues(BUSINESS, loanId, today, null, false)` for
`totalDue` and `instalmentOutstanding`; agent names through `StaffReadService.displayNames` of the open assignments.

**Files**: upload = scope check (`EDIT`), type check (rule 19), limit check (rule 20), `FileUploadService.store`
(inside the transaction: the stored object is deleted on rollback), insert row, audit. Link = scope check (`VIEW`),
row must belong to `{id}` and be active (removed files: link allowed only with `includeRemoved` holders of
`customer.edit`), then `FileLinks.issue`. Remove = scope check (`EDIT`), set removed fields, audit `UPDATE`.

## 9. Screens
| Item | Detail |
|---|---|
| Screen | `frontend/src/features/business/customers/`: `CustomersPage.tsx` (list), `CustomerDialog.tsx` (add / edit), `CustomerIdentityDialog.tsx`, `CustomerStatusDialog.tsx`, `CustomerProfilePage.tsx`, `CustomerFilesPanel.tsx`, `customersApi.ts`, `identityPatterns.ts` (same regexes as `IdentityRules`; Verhoeff in TS for early feedback) |
| Route + required action | `/app/business/customers` → `customer.view` (`fallbackLanding: false`); `/app/business/customers/:id` → `customer.view`. Added to `APP_ROUTES` and `APP_ROUTE_ELEMENTS` |
| Menu entry | `customers` top-level item, label key `menu.customers`, icon `people`, sort 300 (from V19) |
| Replaces legacy screens | `CustomerAccounts.jsx` (loan list called "Customers"), `CustomerReviewDialog.jsx` (profile), dead `Customers.jsx`; the customer part of `PersonalInformation.jsx` moves here (the application form in T-19/T-34 picks a customer) |

**List page**: shared `FilterBar` with `search` (`q`), `branch` (permission `customer.view`), `select` status and a
"needs review" toggle; MUI table: number, name, phone, Aadhaar (masked), branch, status chip (BLACKLISTED red,
INACTIVE grey), needs-review chip, active loans; `TablePagination`. Row click → profile. "Add customer" button in
`<Can action="customer.create">`.

**Add / edit dialog**: three sections (Personal, Address and contact, Business). Branch picker from
`useMyBranches('customer.create')`, locked when there is one branch. State list from `/api/locations/options`,
business types from `/api/lookups/BUSINESS_TYPE`. On blur of Aadhaar and phone it calls `/lookup` and shows
"Already a customer: <number> (<branch>)" with a link to the profile when in scope; Save is disabled while a hit is
shown. Edit mode shows identity fields read-only with a "Change identity details" button (`Can customer.edit_identity`).
Gender and marital lists are fixed (enum), labels from i18n.

**Profile page**: header (name, number, status chip, branch, masked Aadhaar/PAN, phone; buttons Edit, Change identity,
Change status by permission); tabs **Details**, **Documents** (`CustomerFilesPanel`: grouped by type, `FileUploadField`
per upload, preview with `useDocumentPreview` calling `/files/{fileId}/link`, remove with reason, "show removed"
toggle for `customer.edit`), **Loans** (table from the profile response; row expands to the receipts list from
`GET /api/loans/{loanId}/receipts`; money shown with the shared formatter, never computed).

i18n: `shared/i18n/en/customers.json` registered in `shared/i18n/index.ts`; `menu.customers` in the shell file; field
errors map the server codes (`INVALID_AADHAAR` etc.) to messages.

## 10. Edge cases
- Two staff create the same Aadhaar at the same moment: one wins; the other gets 409 `AADHAAR_EXISTS` from the unique key (rule 8 step 6).
- Aadhaar typed with spaces (`2345 6789 0123`) or phone as `+91 98765-43210`: normalised before checks and storage.
- Aadhaar that passes the pattern but fails Verhoeff: 400 `INVALID_AADHAAR` ("Check the Aadhaar number; it is not valid").
- Customer turns 18 today: allowed (age computed in IST on whole years).
- Phone held by a `needs_review` migrated customer: allowed for the new customer (rule 2); after the migrated customer's identity is fixed, rule 2 applies to them and the fix is refused with `PHONE_IN_USE` if the phone is now taken.
- Identity edit to the customer's own current Aadhaar, phone or PAN: not a conflict (self excluded).
- Lookup by phone finds a `needs_review` customer: returned (staff can see it is the same person and fix it).
- Customer with no loans: profile `loans` is empty, not an error.
- Branch deactivated after customers were created: customers stay visible; creating new customers there is refused.
- Agent with OWN scope opens a customer created by someone else whose loan is assigned to a different agent: 404.
- Upload of a 31st active file: 400 `CUSTOMER_FILE_LIMIT`; removing one frees a slot.
- Upload fails after the object was stored (e.g. DB error): the T-25 rollback hook deletes the object.
- Link for a removed file by a user without `customer.edit`: 404.
- Local and test file storage is `LocalFileStore`; production uploads wait for T-29 (Known gap 5).

## 11. Tests
**Backend unit**
| ID | Class/method | Given / When / Then |
|---|---|---|
| U1 | `IdentityRules.normalizeAadhaar/isValidAadhaar` | `"2345 6789-0124"` style input → digits only; a made-up number with a valid Verhoeff digit → true; same with last digit changed → false; starts with 0 or 1 → false |
| U2 | `Verhoeff.isValid` | the published test vector `236` + check digit `3` → true; `2363` with a digit swapped → false |
| U3 | `IdentityRules.normalizePhone` | `+91 98765 43210`, `09876543210`, `(98765) 43210` → `9876543210`; `5876543210` → invalid |
| U4 | `IdentityRules` PAN / pincode / email | `abcde1234f` → `ABCDE1234F` valid; `ABCD1234F` invalid; `560 001` → `560001` valid; `060001` invalid; `a@b` invalid |
| U5 | `IdentityRules.ageOn` | DOB exactly 18 years before today → 18; one day later → 17 |
| U6 | `CustomerService.create` (mocks) | all fields invalid → one `FieldValidationException` listing every field |
| U7 | `CustomerService.create` | Aadhaar found → 409 `AADHAAR_EXISTS` with number + branch name, no number generated |
| U8 | `CustomerService.updateIdentity` | no field besides reason → 400 `NOTHING_TO_CHANGE`; valid change on `needs_review` customer → flag cleared |
| U9 | `CustomerService.changeStatus` | ACTIVE → ACTIVE → 400 `STATUS_UNCHANGED`; → BLACKLISTED without reason → 400 |
| U10 | `CustomerQueryService` mapping | user without `view_full_id` → Aadhaar `•••• •••• 0124`; with it → full |
| U11 | `CustomerFileService.upload` | type `SHOP_FRONT` → 400 `FILE_TYPE_NOT_ALLOWED_HERE`; 30 active files → 400 `CUSTOMER_FILE_LIMIT` |
| U12 | `CustomerBorrowerNamePort` | BUSINESS id → name; GROUP → empty; `namesOf` returns a map for a batch in one query |

**Backend integration (Testcontainers)**: including a 403 per endpoint for a user without the action
| ID | Call | User/action | Expected |
|---|---|---|---|
| I1 | Flyway V19 on an empty DB | — | tables, keys, checks exist; `loan_account` FK present; `sn_app` has SELECT/INSERT/UPDATE/DELETE on both tables (`DatabasePrivilegesIntegrationTest`) |
| I2 | INSERT a non-migrated customer with `aadhaar_number NULL` via `sn_migrate` | — | rejected by `ck_customer_identity` |
| I3 | POST create, valid | `customer.create` BRANCH, own branch | 201; `customer_number` = `<code>/<FY>/00001`; `audit_log` INSERT row with masked Aadhaar |
| I4 | POST create, branch not in user's branches | `customer.create` BRANCH | 403 |
| I5 | POST create, duplicate Aadhaar / phone / PAN | `customer.create` | 409 `AADHAAR_EXISTS` / `PHONE_IN_USE` / `PAN_EXISTS` |
| I5b | POST create without email | `customer.create` | 201, `email` null |
| I6 | Two parallel creates, same Aadhaar | `customer.create` | one 201, one 409 `AADHAAR_EXISTS` |
| I7 | PUT edit with stale version | `customer.edit` | 409 `CONFLICT` |
| I8 | PUT edit trying to send `name` | `customer.edit` | name unchanged (not in the request record) |
| I9 | PUT identity phone change with reason | `customer.edit_identity` | 200; `audit_log` UPDATE with reason, phone masked in JSON |
| I10 | PUT status BLACKLISTED with reason | `customer.status` | 200; `audit_log` STATUS; `canApply` false; `isBlacklistedAadhaar` true |
| I11 | GET list, BRANCH scope | `customer.view` BRANCH (branch 1) | only branch-1 customers; `q` by name, phone, Aadhaar, number each find the row |
| I12 | GET list / GET `{id}`, OWN scope | agent holding an open T-36 assignment on loan L of customer C, plus a customer they created | sees C and their own; other customer → 404 |
| I13 | GET lookup by Aadhaar of a customer in another branch | `customer.lookup` + `customer.view` BRANCH | `found=true, inScope=false`, only number and branch name |
| I14 | GET profile of customer with 2 loans | `customer.view` ALL | 2 rows newest first; `totalDue` equals `GET /api/loans/{id}/dues` for the same day |
| I15 | POST file (JPEG), list, link, remove | `customer.edit` + `customer.view` | 201; listed; link opens via `/api/files/view`; `FILE_VIEW` audit row; after remove not listed unless `includeRemoved` |
| I16 | POST file over 10 MB PDF | `customer.edit` | 413 `FILE_TOO_LARGE`; no row, no stored object |
| I17 | 403 for each of the 12 endpoints | user with no `customer.*` action | 403 |
| I18 | `PermissionCatalogueConsistencyTest`, `MenuSeedIntegrationTest` | — | pass with the 7 new codes and the `customers` menu item |
| I19 | Agent allocation list after T-33 | `agent_assignment.view` | rows show customer names (port wired) |
| I20 | Existing integration tests that insert `loan_account` | — | updated to insert a customer first through a shared test helper `TestCustomers.insert(jdbc, branchId)`; cleanup deletes `customer_file`, `customer` after `loan_account`. Files to change: `AgentAssignmentIntegrationTest`, `CoreAndLedgerSchemaIntegrationTest`, `DatabasePrivilegesIntegrationTest`, `TrialBalanceIntegrationTest`, `PenaltyControllerIntegrationTest`, `PenaltyJobIntegrationTest`, `PostingConcurrencyIntegrationTest`, `ReceiptControllerIntegrationTest`, `ScheduleServiceWriteIntegrationTest`, `LoanStatusControllerIntegrationTest`, `LoanStatusJobIntegrationTest` (business rows only) |

**Playwright (`frontend/e2e/T-33-business-customers.spec.ts`)** (mocked API as in `T-36-agent-allocation.spec.ts`)
| ID | User | Steps | Expected |
|---|---|---|---|
| P1 | `customer.view` | open Customers from the menu | list with masked Aadhaar, status chips, paging |
| P2 | `customer.view` | type a name in search; pick a branch; pick status BLACKLISTED | request carries `q`, `branchId`, `status`; URL keeps filters |
| P3 | `customer.view` + `customer.create` | Add customer, fill made-up data, save | POST body has normalised values; success notice; row appears |
| P4 | same | enter an Aadhaar with a wrong check digit; phone `5…` | inline errors, Save disabled |
| P5 | same | enter an Aadhaar whose lookup returns `found, inScope` (once ACTIVE, once BLACKLISTED) | "Already a customer" with profile link, red "Blacklisted" warning for the second; Save disabled |
| P6 | same | server answers 409 `PHONE_IN_USE` | message from i18n shown on the phone field |
| P7 | `customer.view` only | open list and profile | no Add, Edit, Change identity, Change status, Upload, Remove buttons |
| P8 | `customer.edit_identity` | Change identity → phone + reason | PUT `/identity` with reason; header updates |
| P9 | `customer.status` | set BLACKLISTED without reason, then with | blocked, then red chip |
| P10 | `customer.edit` | Documents tab: upload a PNG as PHOTO, open preview, remove with reason | upload request multipart with `fileType`; preview calls `/link`; item gone, visible with "show removed" |
| P11 | `customer.view` | Loans tab, expand a loan | money values as served; receipts list from `/api/loans/{id}/receipts` |
| P12 | `customer.view_full_id` | open profile | full Aadhaar and PAN shown |
| P13 | no `customer.view` | go to `/app/business/customers` | redirected (RequireAction) |

**Manual** (only what can't be automated)
| ID | Steps | Expected |
|---|---|---|
| M1 | On a phone-size screen, add a customer and upload a photo from the camera | form usable in one column; photo pre-shrunk and accepted |

## 12. Rollback
Code: revert the PR. DB (run as `sn_migrate`, then delete the V19 row from `flyway_schema_history`):
```sql
DELETE FROM sn_core.menu_item WHERE item_key = 'customers';
DELETE rp FROM sn_core.role_permission rp JOIN sn_core.permission p ON p.id = rp.permission_id WHERE p.code LIKE 'customer.%';
DELETE FROM sn_core.permission WHERE code LIKE 'customer.%' AND parent_id IS NOT NULL;
DELETE FROM sn_core.permission WHERE code LIKE 'customer.%';
ALTER TABLE sn_business.loan_account DROP FOREIGN KEY fk_loan_account_borrower;
DROP TABLE sn_business.customer_file;
DROP TABLE sn_business.customer;
```
Data impact: customers and file rows created since the release are lost (stored file objects stay in the store);
`audit_log` rows stay. Before go-live there is no real data.

## 13. Docs to update (docs-sync)
- [ ] `docs/base/database.md`: `customer` and `customer_file` rows as built (generated `phone_key`, status fields, `needs_review`, `version`, soft-remove columns); `loan_account.borrower_id` FK; `sn_app` allowlist; DB4 stays open for T-34
- [ ] `docs/base/api.md`: the 12 `/api/business/customers` rows
- [ ] `docs/base/screens.md`: Customers list and profile
- [ ] `docs/architecture.md`: section 4 "`common.identity.IdentityRules`"; section 5 business customer note; `BorrowerNamePort` business implementation
- [ ] `docs/base/features.md`: D1, D2, D4 → T-33
- [ ] `docs/base/open-questions.md`: I3, I7 marked answered by this spec (once approved)
- [ ] `docs/KNOWN_GAPS.md`: rows 34, 35 (added with this spec); #29 note that names now exist

## 14. Assumptions
1. Required fields for a new customer are legacy's form set (rule 6) minus email; database columns stay nullable only for migrated rows.
2. Question I3 adopted as suggested: one server-side validator in `common`, with the Verhoeff checksum.
3. Question I7 adopted as suggested: `customer.edit_identity` + reason + audit row; no OTP in release 1.
4. The customer has a **home branch** (required), set at creation and not changeable in T-33; legacy derived it from the newest loan.
5. OWN scope on `customer.view` = customers the user created or whose business loan is currently assigned to them (T-36).
6. Phone stays unmasked on screens; only Aadhaar and PAN are masked (architecture section 4 names those two).
7. Customer statuses are those in `database.md`; only ACTIVE customers may start a new application (enforced in T-34).
8. KYC files belong to the customer (re-used across loans); guarantor and shop files stay on the application (T-34).
9. Limit of 30 active files per customer (not in legacy; protects storage from a stuck upload loop).
10. Gender and marital status are fixed enums (legacy fixed lists), not admin lookups; business type uses T-32's `BUSINESS_TYPE` lookup.
11. Only ADMIN is seeded with the new actions; other roles are configured on the Roles screen, which must also grant `lookup.read` and `location.read` to form users.
12. Migration V19 (V18 is T-11's); the builder renumbers if another migration lands first.
13. The 11 integration tests that insert `loan_account` rows are updated in this ticket (they break with the new FK).

## 15. Open questions
None open. Answered by the owner on 2026-12-17:
1. **Email** is optional (validated when given). Rule 6, D15.
2. **PAN** is unique; a second customer with the same PAN is refused (`PAN_EXISTS`). Rule 3, D16.
3. **Full Aadhaar/PAN** (`customer.view_full_id`) is seeded to ADMIN only; other roles get it on the Roles screen.
4. **Blacklisted** customers cannot start an application and cannot be a guarantor (T-34 enforces through
   `CustomerReadService`); lookup shows a red warning. Existing loans are untouched. Rule 17, D17.
