# T-41 — Members and nominees

| Field | Value |
|---|---|
| Status | DRAFT |
| Phase | F1 (`docs/order-of-work.md`, group F. Group loans) |
| Loan type | Group |
| Branch | `feature/T-41-members-nominees` (from `develop`) |
| PR | #… |
| Depends on | T-33, T-25, T-54 (all MERGED) · decision D-08 (DECIDED: no person shared across loan types) · questions I3, I6, I7, D2, D4 |
| Approved by / date | |

## 1. Requirement
Group-loan staff need **one record per group member** (with an **optional** nominee), found by Aadhaar or phone,
that every later group-loan feature points at: centres (`centre_member`, T-42), member loan applications
(`member_loan_application`, T-43), loan accounts (`sn_group.loan_account.borrower_id`), collections, receipts and
reports.

The schema (`sn_group.member`, `sn_group.nominee`, `sn_group.member_file`, and `sn_group.loan_account.borrower_id`
FK) already exists on `develop` from **T-54** (`V26__T-54_remaining_target_tables.sql`). T-41 builds the
application layer, permissions, menu, occupation seed, and screens on top of those T-54 tables:
- server-side identity validation reusing `common.identity.IdentityRules` (Aadhaar with Verhoeff checksum, phone,
  optional PAN, pincode) for both member and nominee;
- create, edit (member profile + optional nominee), identity edit (by permission, with reason), status (`ACTIVE`,
  `INACTIVE`, `BLACKLISTED`), lookup by Aadhaar or phone, a member profile/view with group loans, and KYC files for
  both member and nominee (`applies_to` = `MEMBER` / `NOMINEE`) in private storage via T-25 `FileUploadService`;
- a **Members** screen (list, unified add/edit form, member view with nominee details, files and loans);
- `MemberBorrowerNamePort` + `CompositeBorrowerNamePort` (`KNOWN_GAPS.md` #35), so `BorrowerNamePort` resolves both
  `BUSINESS` and `GROUP` borrower names without `business` and `group` importing each other;
- moving `identityPatterns.ts` to `frontend/src/shared/identity/identityPatterns.ts` so `group` does not import
  from `business`.

Users: branch staff and managers (create, edit, look up), managers and admins (identity edits, status), agents
(look up and view members within scope), admins (everything, all branches).

Out of scope: centres, centre membership, leader and size requests (T-42), group loan application and
tele-verification (T-43), group disbursement (T-44), copying legacy members and loans (T-14), moving a member to
another branch (question B2).

## 2. Business rules
**Identity and uniqueness**
1. One member per Aadhaar number (`sn_group.member`, separate from `sn_business.customer`, decision D-08). Aadhaar
   is stored normalised: spaces and hyphens removed, 12 digits, first digit 2–9, **Verhoeff checksum valid**. A
   second member with the same Aadhaar is refused with `AADHAAR_EXISTS` (409), carrying the existing member's
   `memberNumber` and `branchName`, never their personal details.
2. Phone is stored normalised to 10 digits starting 6–9 (spaces, hyphens, dots, brackets and `+` removed; leading
   `91` on 12 digits or `0` on 11 digits dropped). **Phone is NOT unique** across group members (matching legacy
   `be-gl` and T-54 `V26` `ix_member_phone`).
3. PAN is **optional** for group members (`pan_number` nullable). When given, it is stored trimmed and upper-cased
   and must match `^[A-Z]{5}[0-9]{4}[A-Z]$`. **PAN is NOT unique** across group members (matching legacy `be-gl`
   and T-54 `V26` `ix_member_pan`).
4. `present_pincode`, `permanent_pincode`, and `nominee.pincode`, when given, must be 6 digits, first digit 1–9
   (internal spaces removed). `years_at_address`, when given, must be `>= 0`. `monthly_income`, when given, is
   `BigDecimal` (scale 2, `HALF_UP`), `>= 0`.
5. All of rules 1–4 are checked **on the server** by `common.identity.IdentityRules`; the frontend runs the same
   patterns (`shared/identity/identityPatterns.ts`) only for early inline feedback.

**Creating**
6. Required to create a member (`V26` `ck_member_identity` + form rules): `branchId`, `firstName`, `dateOfBirth`,
   `phone`, `aadhaarNumber`. Optional on member: `middleName`, `lastName`, `fatherName`, `motherName`, `spouseName`,
   `gender`, `maritalStatus`, `religion`, `category`, `subCaste`, `panNumber`, `houseType`,
   `presentAddressLine1`, `presentAddressLine2`, `presentPincode`, `permanentAddressLine1`, `permanentAddressLine2`,
   `permanentPincode`, `yearsAtAddress`, `monthlyIncome`, `occupation`, `occupationDetails`, and `nominee`
   (optional).
7. Member age on the day of creation (IST `Clock`) must be at least **18**. (Upper age cap for loan eligibility
   belongs to T-43.)
8. The branch must be one the user may act on for `member.create` (`ScopeFilter.assertBranch`), and must be an
   active branch of loan type `GROUP` or `BOTH`.
9. `member_number` comes from `NumberGenerator.next(NumberKind.MEMBER, LoanType.GROUP, branchId, today)` inside the
   create transaction: `<branch code>/<FY>/<00001>` (decision D-12). It never changes.
10. `occupation`, when given, must be an active value of lookup type `OCCUPATION` (`LookupService.exists`).
    `nominee.relation`, when a nominee is provided, must be an active value of lookup type `RELATION`.
11. A new member starts `ACTIVE`, `needs_review = 0`.

**Nominee rules (optional 0..1)**
12. A member has **at most one nominee** (`sn_group.nominee`, `uk_nominee_member`). Nominee is **optional** on
    create and edit (matching legacy `be-gl/model/groupLoans/members/Member.java:60-62` and T-54 rule 8). When
    provided, `nominee.name` and `nominee.relation` are required; all other nominee fields (`relationOther`,
    `fatherName`, `motherName`, `spouseName`, `dateOfBirth`, `gender`, `maritalStatus`, `occupationDetails`,
    `phone`, `aadhaarNumber`, `panNumber`, `addressLine1`, `addressLine2`, `pincode`) are optional.
13. When `nominee.aadhaarNumber` is provided, it must pass `IdentityRules.isValidAadhaar` and must **not** equal the
    member's own Aadhaar (`NOMINEE_SELF_AADHAAR`, 400). Nominee Aadhaar is **not** unique across different members.
14. When `nominee.phone`, `nominee.panNumber`, or `nominee.pincode` is provided, it must pass `IdentityRules`. When
    `nominee.dateOfBirth` is provided, it must not be in the future.
15. On `PUT /{id}` (`member.edit`), providing `nominee` creates or updates the member's nominee; omitting `nominee`
    leaves an existing nominee untouched. Every `PUT /{id}` always checks `member.version` (`409 CONFLICT` on stale
    version) even when only nominee fields change.

**Editing**
16. `member.edit` changes only non-identity member fields (`middleName`, `fatherName`, `motherName`, `spouseName`,
    `gender`, `maritalStatus`, `religion`, `category`, `subCaste`, `houseType`, `presentAddressLine1/2`,
    `presentPincode`, `permanentAddressLine1/2`, `permanentPincode`, `yearsAtAddress`, `monthlyIncome`,
    `occupation`, `occupationDetails`) and optional `nominee` fields. Each save sends `version`; stale version →
    409 `CONFLICT`.
17. **Identity fields** (`firstName`, `lastName`, `dateOfBirth`, `aadhaarNumber`, `phone`, `panNumber`) change only
    through `PUT /{id}/identity`, which requires `member.edit_identity` and a `reason` (5–200 characters). Rules
    1–3, 7, and 13 apply to the new values. Each identity edit writes one `audit_log` row (`UPDATE`, before and
    after, reason).
18. A successful identity edit that leaves the member with a valid Aadhaar, phone and date of birth clears
    `needs_review` (only migrated rows ever have it set).
19. In the edit UI (`MemberDialog`), nominee `aadhaarNumber` and `panNumber` are only editable/submitted when the
    user holds `member.view_full_id` or types a new value; if left untouched/masked, the server preserves the
    existing values so users without `member.view_full_id` can save edits cleanly.
20. `branchId` is not editable in T-41 (question B2).

**Status**
21. Status is `ACTIVE`, `INACTIVE` or `BLACKLISTED`. Any change needs `member.status` and a `reason` (5–200
    characters), sets `status_reason`, `status_changed_at`, `status_changed_by`, and writes `audit_log` (`STATUS`,
    before and after, reason). Setting the same status again is refused with `STATUS_UNCHANGED` (400).
22. Status does **not** touch existing loans, receipts or collections. `MemberReadService.canApply(id)` returns true
    only for `ACTIVE` (enforced in T-43). Lookup and the add dialog show a red "Blacklisted" warning on a hit.
23. Nothing is hard-deleted (question I9). There is no delete endpoint.

**Files (KYC for member and nominee)**
24. A `member_file` has `appliesTo` (`MEMBER` or `NOMINEE`, required per `V26` `ck_member_file_applies`) and
    `fileType` from lookup `FILE_TYPE`, limited to `PHOTO`, `AADHAAR`, `PAN`, `ADDRESS_PROOF`, `SIGNATURE`, `OTHER`
    (`BANK_STATEMENT`, `CHEQUE`, `SHOP_FRONT`, `SHOP_INSIDE` are business-only; others are refused with
    `FILE_TYPE_NOT_ALLOWED_HERE`, 400).
25. When `appliesTo = NOMINEE`, the member must have a nominee (else 400 `NOMINEE_REQUIRED`), and
    `member_file.nominee_id` is set to that nominee's id; when `appliesTo = MEMBER`, `nominee_id` is `NULL`
    (`V26` `ck_member_file_nominee`).
26. Upload goes through `FileUploadService.store(FileCategory.MEMBER_DOCUMENT, file)` inside the transaction that
    inserts the `member_file` row (JPEG, PNG, PDF; images ≤ 1 MB after server compression, 15 MB raw; PDF ≤ 10 MB;
    T-25 / question D2). At most **30 active files per member** (`MEMBER_FILE_LIMIT`, 400).
27. Upload and remove need `member.edit`. Remove is a soft remove (`active = 0`, `removed_at`, `removed_by`,
    `remove_reason` 5–200 characters); the stored object is kept. Removed files are listed only with
    `includeRemoved=true`.
28. Opening a file needs `member.view` (with the member in scope) and goes through `FileLinks.issue(new
    FileRef("sn_group", "member_file", fileId, storageKey, fileName, contentType))`, which writes the `FILE_VIEW`
    audit row and returns a 5-minute signed link (T-25 rule 9).
29. Upload writes `audit_log` (`INSERT`, table `member_file`); remove writes `UPDATE` with the reason.

**Seeing members (data scope on `member.view`)**
30. ALL: every member. BRANCH: members whose `branch_id` is one of the user's branches. OWN: in T-41 (before T-42
    creates `centre` logic), members the user created (`created_by = filter.userId()`), combined with the user's
    branches. T-42 will extend `MemberScope.own` to also include members belonging to centres held by the user.
31. Aadhaar and PAN (both member's and nominee's) are masked (`Mask.aadhaar`, `Mask.pan`: last 4 shown) in every
    response unless the user holds `member.view_full_id`. Phones are shown in full. PII never goes to logs.

**Lookup**
32. `GET /lookup` takes exactly one of `aadhaar` or `phone`, normalised and validated as rules 1–2 (invalid → 400).
    For `phone` (which is not unique), returns the first matching active/newest member.
33. Requires `member.lookup` only (does NOT require `member.view`). Searches **all** branches in `sn_group.member`:
    - Not found: `{found: false}`.
    - Found and caller holds `member.view` with the member in scope: `{found: true, inScope: true, member: <summary>}`.
    - Found, caller lacks `member.view` or member is outside scope: `{found: true, inScope: false, memberNumber, branchName}`, nothing else.

**Profile / View**
34. `GET /{id}/profile` returns the member (with optional nominee), active files list, and one row per group
    `loan_account` of the member, newest first: `loanId`, `loanNumber`, `branchName`, `status`, `principal`,
    `disbursedOn`, `endDate`, `totalDue`, `instalmentOutstanding` as of today from
    `PostingService.dues(LoanType.GROUP, loanId, today, null, false)`. No money is calculated in T-41 or in the
    browser. Applications in progress and centre membership are added by T-42/T-43.

**Names for other screens**
35. `group.members.MemberBorrowerNamePort` implements `BorrowerNameSource` for `LoanType.GROUP`, and
    `CompositeBorrowerNamePort` (`@Primary` in `ledger.posting`) routes `BorrowerNamePort` calls to the matching
    `BorrowerNameSource` (`CustomerBorrowerNamePort` for `BUSINESS`, `MemberBorrowerNamePort` for `GROUP`),
    resolving `KNOWN_GAPS.md` #35.

## 3. Legacy behaviour (reference)
All `be-gl` / `fe-gl` rules are marked **untested in legacy** per `docs/legacy-reference.md`.

| # | Rule as the legacy app does it | Legacy code (`file:line`) | Kept? |
|---|---|---|---|
| L1 | Member Aadhaar must not exist on another member; no phone or PAN duplicate check; members have no status | `be-gl/serviceimpl/groupLoans/MemberServiceImpl.java:78-86,296-309` | Yes (status added per T-54) |
| L2 | Member and nominee point at each other (two unique keys); nominee is optional; full family/address/demographic fields | `be-gl/model/groupLoans/members/Member.java:60-62`; `Nominee.java:47-49` | Optional nominee yes; one-way FK `nominee.member_id` (T-54 rule 8) |
| L3 | One file per member and file type, replaced on update | `be-gl/serviceimpl/groupLoans/MemberServiceImpl.java:410-429` | Changed: soft-remove with reason (`member_file`, T-54 rule 9) |
| L4 | Member CRUD endpoints in `MemberController` | `be-gl/controller/groupLoans/MemberController.java:18` | Yes, with `member.*` permissions (D2) |
| L5 | Aadhaar format check not normalised; client-only regexes | `fe-gl/StepperMemberForm.jsx:58-61` | Changed: `IdentityRules` + Verhoeff on server (D3) |
| L6 | Group file uploads allow raw files up to 5 MB with no server compression | `fe-gl/FileUploadBlock.jsx:7` | Changed: T-25 shared upload with server compression (D7) |
| L7 | Separate Add Member and Edit Member screens; duplicated pop-ups and filter pop-up | `docs/review/03-screens.md:54-57, 106, 111` | Changed: unified form + shared `FilterBar` and pop-ups (D8) |

## 4. Differs from legacy
| # | Legacy | New | Why (issue / decision) |
|---|---|---|---|
| D1 | Text IDs, floating-point `monthly_income`, circular member↔nominee link | `BIGINT` PK/FK, readable `member_number` (`<branch>/<FY>/<seq>`), `DECIMAL(15,2)`, one-way `nominee.member_id` | T-54 (`V26`), Decisions D-12, `CLAUDE.md` rule 2 |
| D2 | Role-based checks or unguarded endpoints | `@PreAuthorize("hasAuthority('member.*')")` + `DataScopes` | `CLAUDE.md` rule 5 |
| D3 | Client-only regexes, unnormalised Aadhaar, no Verhoeff | Server-side `IdentityRules` (normalised Aadhaar + Verhoeff, phone, optional PAN, pincode) | Question I3; matches T-33 |
| D4 | No identity edit separation or audit trail | `member.edit_identity` + reason + `audit_log` with masked PII | Question I7; matches T-33 |
| D5 | No member status lifecycle | `ACTIVE` / `INACTIVE` / `BLACKLISTED` with reason and audit | T-54 (`V26`); matches T-33 |
| D6 | Files overwritten on update; 5 MB raw | T-25 `FileUploadService` (`MEMBER_DOCUMENT`), `applies_to` (`MEMBER`/`NOMINEE`), soft remove, 30-file limit | Question D2; T-54 rule 9 |
| D7 | Separate Add/Edit screens, local pop-ups, filter pop-up | Unified `MemberDialog` + shared `FilterBar` + `useDocumentPreview` | `docs/review/03-screens.md:54-57, 106, 111` |
| D8 | No `BorrowerNamePort` for group loans | `MemberBorrowerNamePort` + `CompositeBorrowerNamePort` | `KNOWN_GAPS.md` #35 |

## 5. Database
Tables `sn_group.member`, `sn_group.nominee`, `sn_group.member_file`, the `sn_group.loan_account.borrower_id` FK,
and `AppGrantsFlywayCallback.MUTABLE_TABLES` already exist from **T-54 (`V26`)**. T-41 adds no tables or ALTERs.

| Schema.table | New/Changed | Columns / notes |
|---|---|---|
| `sn_core.permission`, `role_permission`, `menu_item`, `lookup_value` | Seed rows | 7 `member.*` permissions, `ADMIN` grants, menu item `members`, 6 `OCCUPATION` values |

```sql
-- backend/src/main/resources/db/migration/V27__T-41_group_member_permissions_menu.sql
-- T-41: permissions, ADMIN grants, occupation lookup values, and menu item for group members.
-- Tables sn_group.member, nominee, member_file and loan_account FK already exist from V26 (T-54).
SET @now = CURRENT_TIMESTAMP(3);

-- ===================================================================== permissions
INSERT INTO sn_core.permission (code, kind, parent_id, label, loan_type, sort_order, scope_applies, created_at, created_by) VALUES
 ('member.view',   'SCREEN', NULL, 'Members: list, profile and files',                 'GROUP', 310, 1, @now, 1),
 ('member.lookup', 'API',    NULL, 'Members: look up by Aadhaar or phone (all branches)', 'GROUP', 317, 0, @now, 1);
INSERT INTO sn_core.permission (code, kind, parent_id, label, loan_type, sort_order, scope_applies, created_at, created_by)
SELECT v.code, 'BUTTON', p.id, v.label, 'GROUP', v.sort_order, v.scope_applies, @now, 1
  FROM sn_core.permission p
  JOIN (          SELECT 'member.create' AS code, 'Members: add a member and nominee' AS label, 311 AS sort_order, 1 AS scope_applies
        UNION ALL SELECT 'member.edit',           'Members: edit profile, nominee, and files',                         312, 1
        UNION ALL SELECT 'member.edit_identity',  'Members: change name, date of birth, Aadhaar, phone, PAN',          313, 1
        UNION ALL SELECT 'member.status',         'Members: set active, inactive or blacklisted',                      314, 1
        UNION ALL SELECT 'member.view_full_id',   'Members: see full Aadhaar and PAN',                                 315, 0
       ) v
 WHERE p.code = 'member.view';

INSERT INTO sn_core.role_permission (role_id, permission_id, scope, created_at, created_by)
SELECT r.id, p.id, 'ALL', @now, 1
  FROM sn_core.roles r
  JOIN sn_core.permission p
 WHERE r.code = 'ADMIN'
   AND p.code IN ('member.view', 'member.create', 'member.edit', 'member.edit_identity',
                  'member.status', 'member.view_full_id', 'member.lookup')
   AND NOT EXISTS (SELECT 1 FROM sn_core.role_permission x
                    WHERE x.role_id = r.id AND x.permission_id = p.id);

-- ===================================================================== occupation lookup seed
INSERT INTO sn_core.lookup_value (lookup_type_id, code, label, sort_order, created_at, created_by)
SELECT t.id, v.code, v.label, v.sort_order, @now, 1
  FROM sn_core.lookup_type t
  JOIN (          SELECT 'AGRICULTURE' AS code, 'Agriculture' AS label, 1 AS sort_order
        UNION ALL SELECT 'TAILORING',           'Tailoring',            2
        UNION ALL SELECT 'TRADING',             'Trading',              3
        UNION ALL SELECT 'DAIRY',               'Dairy',                4
        UNION ALL SELECT 'LABOUR',              'Labour',               5
        UNION ALL SELECT 'OTHER',               'Other',                6
       ) v
 WHERE t.code = 'OCCUPATION'
   AND NOT EXISTS (SELECT 1 FROM sn_core.lookup_value x
                    WHERE x.lookup_type_id = t.id AND x.code = v.code);

-- ===================================================================== menu (top level, after home)
INSERT INTO sn_core.menu_item (item_key, kind, parent_id, label_key, label, path, icon, permission_id, loan_type, sort_order, phone_bar_allowed, created_at, created_by)
SELECT 'members', 'ITEM', NULL, 'menu.members', 'Members', '/app/group/members',
       'people', p.id, 'GROUP', 310, 0, @now, 1
  FROM sn_core.permission p
 WHERE p.code = 'member.view'
   AND NOT EXISTS (SELECT 1 FROM sn_core.menu_item m WHERE m.item_key = 'members');
```

Rollback SQL is in section 12.

Action seeds: the 7 `member.*` rows above, each declared as a `@PermissionDef` constant in
`group.members.MemberPermissions`. Only `ADMIN` is seeded. Form users also need `lookup.read`.

Data from legacy: handled by **T-14** (spec already approved on `develop`).

## 6. Domain / DTOs
Package root `com.shreenidhi.microfin.group.members` (`group` must not import `business`).

| Class | Package | New/Changed | Fields |
|---|---|---|---|
| `MemberPermissions` | `group.members` | New | `@PermissionDef` constants: `VIEW`, `CREATE`, `EDIT`, `EDIT_IDENTITY`, `STATUS`, `VIEW_FULL_ID`, `LOOKUP` |
| `Member` | `group.members.domain` | New | entity on `sn_group.member` (`V26` columns), extends `AuditedEntity`, `@Version version`; `Gender`, `MaritalStatus`, `MemberStatus` |
| `Nominee` | `group.members.domain` | New | entity on `sn_group.nominee` (`V26` columns), extends `AuditedEntity`, `@Version version` |
| `MemberFile` | `group.members.domain` | New | entity on `sn_group.member_file` (`V26` columns including `appliesTo`, `nomineeId`), extends `AuditedEntity` |
| `MemberRepository`, `NomineeRepository`, `MemberFileRepository` | `group.members.domain` | New | `findByAadhaarNumber`, `findByPhoneOrderByNeedsReviewAscIdDesc`, `findByMemberId`, `countByMemberIdAndActiveTrue`, `JpaSpecificationExecutor<Member>` |
| `MemberService` | `group.members` | New | `create`, `update`, `updateIdentity`, `changeStatus` |
| `MemberQueryService` | `group.members` | New | `list`, `get`, `profile`, `lookup` |
| `MemberFileService` | `group.members` | New | `upload`, `list`, `link`, `remove` |
| `MemberReadService` | `group.members` | New | `Optional<MemberSummary> find(Long id)`, `Map<Long,String> namesOf(Collection<Long>)`, `boolean canApply(Long id)` |
| `MemberScope` | `group.members` | New | `Specification<Member>` for OWN (`createdBy = userId`; T-42 adds `centre_agent`) |
| `BorrowerNameSource` | `ledger.posting` | New | `LoanType supports()`, `Optional<String> nameOf(Long borrowerId)`, `Map<Long,String> namesOf(Collection<Long> borrowerIds)` |
| `CompositeBorrowerNamePort` | `ledger.posting` | New | `@Primary` `BorrowerNamePort` delegating to `List<BorrowerNameSource>` by `LoanType` |
| `CustomerBorrowerNamePort` | `business.customers` | Changed | implements `BorrowerNameSource` (`supports() = BUSINESS`) |
| `MemberBorrowerNamePort` | `group.members` | New | implements `BorrowerNameSource` (`supports() = GROUP`) |
| `GroupLoanAccountRepository` | `ledger.domain.group` | Changed | adds `findByBorrowerIdOrderByDisbursedOnDescIdDesc`, `countByBorrowerId`, `countByBorrowerIdAndStatusIn`, `countGroupedByBorrowerIdInAndStatusIn` |

Request / response records (`group.members.api`):

| Record | Fields |
|---|---|
| `NomineeRequest` | `name` (`@NotBlank`), `relation` (`@NotBlank`), `relationOther?`, `fatherName?`, `motherName?`, `spouseName?`, `dateOfBirth?`, `gender?`, `maritalStatus?`, `occupationDetails?`, `phone?`, `aadhaarNumber?`, `panNumber?`, `addressLine1?`, `addressLine2?`, `pincode?` |
| `NomineeResponse` | `id`, `name`, `relation`, `relationLabel`, `relationOther`, `fatherName`, `motherName`, `spouseName`, `dateOfBirth`, `gender`, `maritalStatus`, `occupationDetails`, `phone`, `aadhaarNumber` (masked unless `view_full_id`), `panNumber` (masked), `addressLine1`, `addressLine2`, `pincode` |
| `MemberCreateRequest` | `branchId` (`@NotNull`), `firstName` (`@NotBlank`), `middleName?`, `lastName?`, `fatherName?`, `motherName?`, `spouseName?`, `dateOfBirth` (`@NotNull`), `gender?`, `maritalStatus?`, `religion?`, `category?`, `subCaste?`, `phone` (`@NotBlank`), `aadhaarNumber` (`@NotBlank`), `panNumber?`, `houseType?`, `presentAddressLine1?`, `presentAddressLine2?`, `presentPincode?`, `permanentAddressLine1?`, `permanentAddressLine2?`, `permanentPincode?`, `yearsAtAddress?`, `monthlyIncome?`, `occupation?`, `occupationDetails?`, `nominee?` (`@Valid`) |
| `MemberUpdateRequest` | `version` (`@NotNull`), `middleName?`, `fatherName?`, `motherName?`, `spouseName?`, `gender?`, `maritalStatus?`, `religion?`, `category?`, `subCaste?`, `houseType?`, `presentAddressLine1?`, `presentAddressLine2?`, `presentPincode?`, `permanentAddressLine1?`, `permanentAddressLine2?`, `permanentPincode?`, `yearsAtAddress?`, `monthlyIncome?`, `occupation?`, `occupationDetails?`, `nominee?` (`@Valid`) |
| `MemberIdentityRequest` | `version` (`@NotNull`), `firstName?`, `lastName?`, `dateOfBirth?`, `aadhaarNumber?`, `phone?`, `panNumber?`, `reason` |
| `MemberStatusRequest` | `version` (`@NotNull`), `status` (`@NotNull`), `reason` |
| `MemberResponse` | all `sn_group.member` fields (masked `aadhaarNumber`, `panNumber`), `occupationLabel`, `branchName`, `nominee` (`NomineeResponse?`) |
| `MemberListRow` | `id`, `memberNumber`, `name`, `phone`, `aadhaarNumber` (masked), `branchName`, `status`, `needsReview`, `activeLoans` |
| `MemberSummary` | `id`, `memberNumber`, `name`, `phone`, `aadhaarNumber` (masked), `branchId`, `branchName`, `status`, `activeLoans`, `totalLoans` |
| `MemberLookupResponse` | `found`, `inScope?`, `member?`, `memberNumber?`, `branchName?` |
| `MemberProfileResponse` | `member` (`MemberResponse`), `files` (`MemberFileResponse[]`), `loans` (`MemberLoanRow[]`) |
| `MemberLoanRow` | `loanId`, `loanNumber`, `branchName`, `status`, `principal`, `disbursedOn`, `endDate`, `totalDue`, `instalmentOutstanding` |
| `MemberFileResponse` | `id`, `appliesTo`, `fileType`, `fileTypeLabel`, `nomineeId?`, `fileName`, `contentType`, `sizeBytes`, `uploadedAt`, `uploadedByName`, `active`, `removedAt?`, `removeReason?` |

Audit payloads use `aadhaarNumber`, `panNumber`, `phone` (and nested `nominee` with `aadhaarNumber`, `panNumber`, `phone`), so `AuditLogService` masks them recursively.

## 7. Endpoints
Base `/api/group/members`. Acting user from `CurrentUsers.require()`, never from the payload. Every `{id}` endpoint
checks `member.view` scope (out of scope = 404 `NOT_FOUND`), except `/lookup` (rule 33).

| Method | Path | Action (`hasAuthority`) | Request | Response | Errors |
|---|---|---|---|---|---|
| GET | `/api/group/members` | `member.view` | `q?`, `branchId?`, `status?`, `needsReview?`, `page`, `size` (≤ 100), `sort` (`firstName`, `memberNumber`, `createdAt`) | `Page<MemberListRow>` | 400 `INVALID_FILTER`, `INVALID_PAGE_SIZE`; 403 branch outside scope |
| GET | `/{id}` | `member.view` | — | `MemberResponse` | 404 |
| POST | `` | `member.create` | `MemberCreateRequest` | 201 `MemberResponse` | 400 `VALIDATION_FAILED` (`INVALID_AADHAAR`, `INVALID_PHONE`, `INVALID_PAN`, `INVALID_PINCODE`, `UNDER_AGE`, `FUTURE_DATE`, `UNKNOWN_OCCUPATION`, `UNKNOWN_RELATION`, `NOMINEE_SELF_AADHAAR`, `INACTIVE_BRANCH`); 403; 409 `AADHAAR_EXISTS` |
| PUT | `/{id}` | `member.edit` | `MemberUpdateRequest` | `MemberResponse` | 400; 404; 409 `CONFLICT` |
| PUT | `/{id}/identity` | `member.edit_identity` | `MemberIdentityRequest` | `MemberResponse` | 400 (`NOTHING_TO_CHANGE`, `REASON_REQUIRED`, identity errors); 404; 409 `AADHAAR_EXISTS`, `CONFLICT` |
| PUT | `/{id}/status` | `member.status` | `MemberStatusRequest` | `MemberResponse` | 400 `STATUS_UNCHANGED`, `REASON_REQUIRED`; 404; 409 `CONFLICT` |
| GET | `/lookup` | `member.lookup` | `aadhaar` **or** `phone` | `MemberLookupResponse` | 400 `INVALID_AADHAAR`, `INVALID_PHONE`, `INVALID_FILTER` |
| GET | `/{id}/profile` | `member.view` | — | `MemberProfileResponse` | 404 |
| GET | `/{id}/files` | `member.view` | `includeRemoved?` | `MemberFileResponse[]` | 404 |
| POST | `/{id}/files` | `member.edit` | multipart `file`, `fileType`, `appliesTo` (`MEMBER` / `NOMINEE`, default `MEMBER`) | 201 `MemberFileResponse` | 400 `FILE_TYPE_NOT_ALLOWED_HERE`, `NOMINEE_REQUIRED`, `MEMBER_FILE_LIMIT`, T-25 codes; 413 `FILE_TOO_LARGE`; 404 |
| GET | `/{id}/files/{fileId}/link` | `member.view` | — | `FileViewLink` | 404 |
| POST | `/{id}/files/{fileId}/remove` | `member.edit` | `{reason}` | `MemberFileResponse` | 400 `REASON_REQUIRED`, `FILE_ALREADY_REMOVED`; 404 |

Note: `reason` on `MemberIdentityRequest`, `MemberStatusRequest`, and `MemberRemoveFileRequest` is validated in
the service via `requireReason()` so missing/short reasons consistently return `400 REASON_REQUIRED`.

## 8. Service logic
**Create** (`MemberService.create`, `@Transactional`):
1. `CurrentUsers.require()`; `DataScopes.filter(CREATE).assertBranch(req.branchId())`; verify branch is active and `GROUP` or `BOTH`.
2. Normalise member Aadhaar, phone, PAN, present/permanent pincodes, and (if nominee present) nominee Aadhaar, phone, PAN, pincode via `IdentityRules`; validate all fields (collecting all errors into `FieldValidationException`).
3. Check `findByAadhaarNumber` → `409 AADHAAR_EXISTS` with `memberNumber` and `branchName`.
4. `member_number = numberGenerator.next(MEMBER, GROUP, branchId, AppTime.today(clock))`.
5. Save `Member`, and if `req.nominee() != null`, save `Nominee` linked to `member.id`. Map `DataIntegrityViolationException` on `uk_member_aadhaar` to `409 AADHAAR_EXISTS`.
6. Write `audit_log` `INSERT` on `sn_group.member` (snapshot includes optional masked `nominee`).

**Update** (`MemberService.update`, `@Transactional`):
1. Load member with `member.view` scope, check `member.edit` scope, **always check `member.version`** (`409 CONFLICT`).
2. Validate non-identity member fields and (if `req.nominee() != null`) nominee fields; if `req.nominee()` is provided and `nominee.aadhaarNumber` / `panNumber` is null while caller lacks `member.view_full_id`, preserve the existing nominee's Aadhaar/PAN.
3. Create or update `Nominee`, save `Member`, audit `UPDATE` (`before`/`after`).

**Identity update / Status / List / Lookup / Profile / Files**:
- `lookup` checks `member.lookup` only; evaluates `inScope = CurrentUsers.require().hasAction(MemberPermissions.VIEW) && memberInViewScope`.
- `MemberFileService.upload` sets `appliesTo` (`MEMBER`/`NOMINEE`) and `nomineeId` (`null` for `MEMBER`, `nominee.id` for `NOMINEE`; `400 NOMINEE_REQUIRED` if `NOMINEE` and member has no nominee).

## 9. Screens
| Item | Detail |
|---|---|
| Screen | `frontend/src/features/group/members/`: `MembersPage.tsx`, `MemberDialog.tsx` (unified add/edit with collapsible/tabbed Member, Family/Address, and optional Nominee sections), `MemberIdentityDialog.tsx`, `MemberStatusDialog.tsx`, `MemberProfilePage.tsx` (with error state + retry), `MemberFilesPanel.tsx` (`appliesTo` = Member / Nominee), `membersApi.ts`; `identityPatterns.ts` moved to `frontend/src/shared/identity/identityPatterns.ts` |
| Route + required action | `/app/group/members` → `member.view` (`fallbackLanding: false`); `/app/group/members/:id` → `member.view`. Added to `APP_ROUTES` and `APP_ROUTE_ELEMENTS` |
| Menu entry | `members` top-level item, label key `menu.members`, icon `people`, sort 310 (from V27) |
| Replaces legacy screens | `MemberManagement`, `AddMember`, `EditMember`, `ViewMember` (`docs/review/03-screens.md:54-57, 98-100`) |

i18n: `shared/i18n/en/members.json` registered in `shared/i18n/index.ts`; `menu.members` in `shell.json`.
`monthlyIncome` is formatted/sent as string to avoid JS floating-point precision loss.

## 10. Edge cases
- Member created without a nominee → allowed; nominee can be added later via `PUT /{id}`.
- File upload with `appliesTo = NOMINEE` when member has no nominee → 400 `NOMINEE_REQUIRED`.
- Nominee Aadhaar equals member's own Aadhaar on create, edit, or identity edit → 400 `NOMINEE_SELF_AADHAAR`.
- Two members sharing the same phone, PAN, or nominee Aadhaar → allowed.
- User without `member.view_full_id` edits a member who has a nominee with masked Aadhaar/PAN → save succeeds without overwriting masked values.
- User with `member.lookup` but without `member.view` calls `/lookup` → `found: true, inScope: false`, returns `memberNumber` + `branchName` only (never 403).
- 31st active file upload → 400 `MEMBER_FILE_LIMIT`; removing one frees a slot.

## 11. Tests
**Backend unit**
| ID | Class/method | Given / When / Then |
|---|---|---|
| U1 | `MemberService.create` (mocks) | invalid fields → `FieldValidationException` listing every field |
| U2 | `MemberService.create` | nominee optional (null succeeds); nominee Aadhaar == member Aadhaar → 400 `NOMINEE_SELF_AADHAAR` |
| U3 | `MemberService.create` | Aadhaar exists → 409 `AADHAAR_EXISTS` with `memberNumber` + `branchName`, no number generated |
| U4 | `MemberService.update` | nominee-only change with stale `version` → 409 `CONFLICT` |
| U5 | `MemberService.updateIdentity` | no field besides reason → 400 `NOTHING_TO_CHANGE`; valid change on `needs_review` member → flag cleared |
| U6 | `MemberService.changeStatus` | same status → 400 `STATUS_UNCHANGED`; short/missing reason → 400 `REASON_REQUIRED` |
| U7 | `MemberQueryService` mapping & lookup | without `view_full_id` → member & nominee Aadhaar/PAN masked; lookup without `member.view` → `inScope=false` |
| U8 | `MemberFileService.upload` | `SHOP_FRONT` → 400 `FILE_TYPE_NOT_ALLOWED_HERE`; `appliesTo=NOMINEE` without nominee → 400 `NOMINEE_REQUIRED`; 30 active files → 400 `MEMBER_FILE_LIMIT` |
| U9 | `CompositeBorrowerNamePort` | routes `BUSINESS` to `CustomerBorrowerNamePort` and `GROUP` to `MemberBorrowerNamePort` |

**Backend integration (Testcontainers)**: including a 403 per endpoint for a user without the action
| ID | Call | User/action | Expected |
|---|---|---|---|
| I1 | Flyway V27 on empty DB | — | permissions, `ADMIN` grants, `OCCUPATION` seed, `members` menu item exist |
| I2 | POST create (with and without nominee) | `member.create` BRANCH | 201; `member_number` = `<code>/<FY>/00001`; `audit_log` INSERT with masked Aadhaar/PAN |
| I3 | POST create, branch outside scope | `member.create` BRANCH | 403 |
| I4 | POST create, duplicate Aadhaar vs duplicate phone/PAN | `member.create` | duplicate Aadhaar → 409 `AADHAAR_EXISTS`; duplicate phone/PAN → 201 |
| I5 | PUT edit member + nominee; stale version | `member.edit` | 200 then 409 `CONFLICT` |
| I6 | PUT identity change with reason | `member.edit_identity` | 200; `audit_log` UPDATE with reason, masked PII |
| I7 | PUT status BLACKLISTED with reason | `member.status` | 200; `audit_log` STATUS; `canApply` false |
| I8 | GET list, BRANCH & OWN scope; out-of-scope GET `/{id}` | `member.view` | OWN sees only own `created_by`; out-of-scope `/{id}` → 404 |
| I9 | GET lookup with `member.lookup` only (no `member.view`) and out-of-scope | `member.lookup` | 200 `found=true, inScope=false`, only `memberNumber` + `branchName` |
| I10 | GET profile with group loan | `member.view` ALL | loan row with `totalDue` matching ledger |
| I11 | POST file (`MEMBER` and `NOMINEE`), list, link, remove | `member.edit` + `member.view` | 201; `appliesTo`/`nomineeId` set; signed link + `FILE_VIEW` audit; soft remove |
| I12 | 403 for each of the 12 endpoints | user without `member.*` | 403 (including multipart `/files`) |
| I13 | `PermissionCatalogueConsistencyTest`, `MenuSeedIntegrationTest` | — | pass with 7 `member.*` codes and `members` menu item |

**Playwright (`frontend/e2e/T-41-members-nominees.spec.ts`)** (mocked API, all 11 cases P1–P11)
| ID | User | Steps | Expected |
|---|---|---|---|
| P1 | `member.view` | open Members from menu | list with masked Aadhaar, status chips, paging |
| P2 | `member.view` | search + branch + status + needsReview filters | request carries params; URL keeps filters |
| P3 | `member.view` + `member.create` | Add member (with optional nominee), save | POST body has normalised values; redirects to profile |
| P4 | same | invalid Aadhaar / phone / nominee Aadhaar == member Aadhaar | inline errors, Save disabled |
| P5 | same | Aadhaar lookup hit (ACTIVE vs BLACKLISTED) | "Already a member" + red Blacklisted warning; Save disabled |
| P6 | `member.view` only | open list & profile | no Add, Edit, Change identity, Change status, Upload, Remove buttons |
| P7 | `member.edit` (no `view_full_id`) | edit member with masked nominee Aadhaar, save | PUT succeeds without sending masked Aadhaar |
| P8 | `member.edit_identity` | Change identity with reason | PUT `/identity` updates header |
| P9 | `member.status` | set BLACKLISTED with reason | red status chip |
| P10 | `member.edit` | Documents tab: upload `MEMBER` PHOTO + `NOMINEE` AADHAAR, preview, remove | `appliesTo` sent; preview works; soft remove |
| P11 | no `member.view` | navigate to `/app/group/members` | redirected to `/unauthorized` |

**Manual**
| ID | Steps | Expected |
|---|---|---|
| M1 | On a phone-size screen, add a member and upload a photo | form usable in one column; photo pre-shrunk and accepted |

## 12. Rollback
Code: revert the PR. DB (run as `sn_migrate`, then delete the V27 row from `flyway_schema_history`):
```sql
DELETE FROM sn_core.menu_item WHERE item_key = 'members';
DELETE lv FROM sn_core.lookup_value lv JOIN sn_core.lookup_type lt ON lt.id = lv.lookup_type_id
 WHERE lt.code = 'OCCUPATION' AND lv.code IN ('AGRICULTURE', 'TAILORING', 'TRADING', 'DAIRY', 'LABOUR', 'OTHER');
DELETE rp FROM sn_core.role_permission rp JOIN sn_core.permission p ON p.id = rp.permission_id WHERE p.code LIKE 'member.%';
DELETE FROM sn_core.permission WHERE code LIKE 'member.%' AND parent_id IS NOT NULL;
DELETE FROM sn_core.permission WHERE code LIKE 'member.%';
```

## 13. Docs to update (docs-sync)
- [ ] `docs/base/api.md`: the 12 `/api/group/members` rows
- [ ] `docs/base/screens.md`: Members list, form and profile
- [ ] `docs/architecture.md`: `CompositeBorrowerNamePort` + `MemberBorrowerNamePort`
- [ ] `docs/base/features.md`: F1 → T-41
- [ ] `docs/KNOWN_GAPS.md`: remove #35 (`BorrowerNamePort` for group)

## 14. Assumptions
1. Schema (`sn_group.member`, `sn_group.nominee`, `sn_group.member_file`, `loan_account` FK) and `AppGrantsFlywayCallback` allowlist are already delivered by T-54 (`V26`).
2. `nominee` is optional (0..1 per member), matching `be-gl` (`Member.java:60-62`, `Nominee.java:47-49`) and T-54 rule 8.
3. Only Aadhaar is unique on `sn_group.member`; phone and PAN are non-unique (`be-gl` `MemberServiceImpl.java:78-86,296-309`).
4. In T-41 (before T-42 implements centre-agent logic), OWN scope on `member.view` covers members created by the user; T-42 will extend `MemberScope.own`.
5. Only `ADMIN` is seeded with the 7 `member.*` permissions; other roles are configured on the Roles screen.

## 15. Open questions
1. **Default `OCCUPATION` lookup seed in V27**: V5 created `OCCUPATION` empty (`editable = 1`). Should V27 seed default values (`AGRICULTURE`, `TAILORING`, `TRADING`, `DAIRY`, `LABOUR`, `OTHER`)?
2. **Form required fields vs DB nullable columns**: `V26` `ck_member_identity` requires `aadhaar_number`, `phone`, `date_of_birth` (plus `first_name` `NOT NULL`). Should `lastName` and `panNumber` remain optional on the member form (matching `V26`), or required in the UI?
3. **Nominee `dateOfBirth` / `phone` / `aadhaarNumber`**: `V26` allows all of them to be `NULL` (only `name` and `relation` are `NOT NULL`). Confirm they remain optional when a nominee is entered?
