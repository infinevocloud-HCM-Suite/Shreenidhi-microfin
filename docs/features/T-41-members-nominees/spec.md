# T-41 — Members and nominees

| Field | Value |
|---|---|
| Status | MERGED |
| Phase | F1 (`docs/order-of-work.md`, group F. Group loans) |
| Loan type | Group |
| Branch | `feature/T-41-members-nominees-v2` (from `develop`) |
| PR | #117 (integration PR with T-26 and T-45 Part B, merged 2026-12-29) |
| Depends on | T-33, T-25, T-54 (all MERGED) · decision D-08 (DECIDED: no person shared across loan types) · questions I3, I6, I7, D2 |
| Approved by / date | Owner, 2026-12-29 |

## 1. Requirement
Group-loan staff need **one record per group member** with a **mandatory nominee** for new members, found by
Aadhaar or phone, that every later group-loan feature points at: centres (`centre_member`, T-42), member loan
applications (`member_loan_application`, T-43), loan accounts (`sn_group.loan_account.borrower_id`), collections,
receipts and reports.

The schema (`sn_group.member`, `sn_group.nominee`, `sn_group.member_file`, and `sn_group.loan_account.borrower_id`
FK) already exists on `develop` from **T-54** (`V26__T-54_remaining_target_tables.sql`). T-41 builds the
application layer, permissions, menu, occupation seed, and screens on top of those T-54 tables:
- server-side identity validation reusing `common.identity.IdentityRules` (Aadhaar with Verhoeff checksum, phone,
  PAN, pincode) for both member and nominee;
- create (member + mandatory nominee), edit (non-identity member and nominee fields), identity edit (member and
  nominee identity fields, by permission, with reason), status (`ACTIVE`, `INACTIVE`, `BLACKLISTED`), lookup by
  Aadhaar or phone (returning a list of matches for non-unique phone), a member profile/view with group loans, and
  KYC files (`applies_to` = `MEMBER` / `NOMINEE`) in private storage via T-25 `FileUploadService`;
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
3. PAN is **required** for new members on `POST /api/group/members` (nullable in `V26` only for migrated rows). It
   is stored trimmed and upper-cased and must match `^[A-Z]{5}[0-9]{4}[A-Z]$`. **PAN is NOT unique** across group
   members (matching legacy `be-gl` and T-54 `V26` `ix_member_pan`).
4. `present_pincode`, `permanent_pincode`, and `nominee.pincode`, when given, must be 6 digits, first digit 1–9
   (internal spaces removed). `years_at_address`, when given, must be `>= 0`. `monthly_income`, when given, is
   `BigDecimal` (scale 2, `HALF_UP`), `>= 0`.
5. All of rules 1–4 are checked **on the server** by `common.identity.IdentityRules`; the frontend runs the same
   patterns (`shared/identity/identityPatterns.ts`) only for early inline feedback.

**Creating**
6. Required to create a new member (`POST /api/group/members`): `branchId`, `firstName`, `lastName`, `dateOfBirth`,
   `phone`, `aadhaarNumber`, `panNumber`, `presentAddressLine1`, `presentPincode`, and a **mandatory `nominee`**
   (`name`, `relation`, `dateOfBirth`, `phone`, `aadhaarNumber`). Optional on member: `middleName`, `fatherName`,
   `motherName`, `spouseName`, `gender`, `maritalStatus`, `religion`, `category`, `subCaste`, `houseType`,
   `presentAddressLine2`, `permanentAddressLine1`, `permanentAddressLine2`, `permanentPincode`, `yearsAtAddress`,
   `monthlyIncome`, `occupation`, `occupationDetails`.
7. Member age on the day of creation (IST `Clock`) must be at least **18** (`UNDER_AGE`, 400). (Upper age cap for
   loan eligibility belongs to T-43.)
8. The branch must be one the user may act on for `member.create` (`ScopeFilter.assertBranch`), and must be an
   active branch of loan type `GROUP` or `BOTH` (`INACTIVE_BRANCH`, 400).
9. `member_number` comes from `NumberGenerator.next(NumberKind.MEMBER, LoanType.GROUP, branchId, today)` inside the
   create transaction: `<branch code>/<FY>/<00001>` (decision D-12). It never changes.
10. `occupation`, when given, must be an active value of lookup type `OCCUPATION` (`LookupService.exists`).
    `nominee.relation` must be an active value of lookup type `RELATION`.
11. A new member starts `ACTIVE`, `needs_review = 0`.

**Nominee rules**
12. A member has at most one nominee (`sn_group.nominee`, `uk_nominee_member`). For new members (`POST`), a nominee
    with `name`, `relation`, `dateOfBirth`, `phone`, and `aadhaarNumber` is **mandatory** (matching legacy `fe-gl`).
    In `V26`, `sn_group.nominee` remains 0..1 so migrated rows (`T-14`) without a nominee can be imported and edited
    later. Optional on nominee: `relationOther`, `fatherName`, `motherName`, `spouseName`, `gender`, `maritalStatus`,
    `occupationDetails`, `panNumber`, `addressLine1`, `addressLine2`, `pincode`.
13. `nominee.aadhaarNumber` must pass `IdentityRules.isValidAadhaar` and must **not** equal the member's own
    Aadhaar (`NOMINEE_SELF_AADHAAR`, 400). Nominee Aadhaar is **not** unique across different members.
14. `nominee.phone` must pass `IdentityRules.isValidPhone`. `nominee.dateOfBirth` must not be in the future
    (`FUTURE_DATE`, 400). When `nominee.panNumber` or `nominee.pincode` is provided, it must pass `IdentityRules`.

**Editing**
15. `PUT /{id}` (`member.edit`) changes only non-identity member fields (`middleName`, `fatherName`, `motherName`,
    `spouseName`, `gender`, `maritalStatus`, `religion`, `category`, `subCaste`, `houseType`, `presentAddressLine1/2`,
    `presentPincode`, `permanentAddressLine1/2`, `permanentPincode`, `yearsAtAddress`, `monthlyIncome`,
    `occupation`, `occupationDetails`) and non-identity nominee fields (`name`, `relation`, `relationOther`,
    `fatherName`, `motherName`, `spouseName`, `dateOfBirth`, `gender`, `maritalStatus`, `occupationDetails`, `phone`,
    `addressLine1`, `addressLine2`, `pincode`). Every `PUT /{id}` always checks `member.version` (`409 CONFLICT` on
    stale version) even when only nominee fields change.
16. **Identity fields** — member (`firstName`, `lastName`, `dateOfBirth`, `aadhaarNumber`, `phone`, `panNumber`, plus
    `clearLastName` / `clearPan` flags to clear a wrongly entered value on migrated rows) **and** nominee
    (`nomineeAadhaarNumber`, `nomineePanNumber`, `clearNomineePan`) — change only through `PUT /{id}/identity`,
    which requires `member.edit_identity` and a `reason` (5–200 characters). Rules 1–3, 7, 13–14 apply to new
    values. Each identity edit writes one `audit_log` row (`UPDATE`, before and after, reason, PII masked).
17. A successful identity edit that leaves the member with a valid Aadhaar, phone and date of birth clears
    `needs_review` (only migrated rows ever have it set).
18. Because `PUT /{id}` does not accept `nominee.aadhaarNumber` or `nominee.panNumber`, a user without
    `member.view_full_id` can edit member/nominee details cleanly without masked values failing validation.
19. `branchId` is not editable in T-41 (question B2).

**Status**
20. Status is `ACTIVE`, `INACTIVE` or `BLACKLISTED`. Any change needs `member.status` and a `reason` (5–200
    characters), sets `status_reason`, `status_changed_at`, `status_changed_by`, and writes `audit_log` (`STATUS`,
    before and after, reason). Setting the same status again is refused with `STATUS_UNCHANGED` (400).
21. Status does **not** touch existing loans, receipts or collections. `MemberReadService.canApply(id)` returns true
    only for `ACTIVE` (enforced in T-43). Lookup and the add dialog show a red "Blacklisted" warning on a hit.
22. Nothing is hard-deleted (question I9). There is no delete endpoint.

**Files (KYC for member and nominee)**
23. A `member_file` has `appliesTo` (`MEMBER` or `NOMINEE`, required per `V26` `ck_member_file_applies`) and
    `fileType` from lookup `FILE_TYPE`, limited to `PHOTO`, `AADHAAR`, `PAN`, `ADDRESS_PROOF`, `SIGNATURE`, `OTHER`
    (`BANK_STATEMENT`, `CHEQUE`, `SHOP_FRONT`, `SHOP_INSIDE` are business-only; others are refused with
    `FILE_TYPE_NOT_ALLOWED_HERE`, 400).
24. When `appliesTo = NOMINEE`, the member must have a nominee (else 400 `NOMINEE_REQUIRED`), and
    `member_file.nominee_id` is set to that nominee's id; when `appliesTo = MEMBER`, `nominee_id` is `NULL`
    (`V26` `ck_member_file_nominee`).
25. Upload goes through `FileUploadService.store(FileCategory.MEMBER_DOCUMENT, file)` inside the transaction that
    inserts the `member_file` row (JPEG, PNG, PDF; images ≤ 1 MB after server compression, 15 MB raw; PDF ≤ 10 MB;
    T-25 / question D2). At most **30 active files per member** (`MEMBER_FILE_LIMIT`, 400).
26. Upload and remove need `member.edit`. Remove is a soft remove (`active = 0`, `removed_at`, `removed_by`,
    `remove_reason` 5–200 characters); the stored object is kept. Removed files are listed only with
    `includeRemoved=true`.
27. Opening a file needs `member.view` (with the member in scope) and goes through `FileLinks.issue(new
    FileRef("sn_group", "member_file", fileId, storageKey, fileName, contentType))`, which writes the `FILE_VIEW`
    audit row and returns a 5-minute signed link (T-25 rule 9).
28. Upload writes `audit_log` (`INSERT`, table `member_file`); remove writes `UPDATE` with the reason.

**Seeing members (data scope on `member.view`)**
29. ALL: every member. BRANCH: members whose `branch_id` is one of the user's branches. OWN: in T-41 (before T-42
    creates `centre` and `centre_agent`), members the user created (`created_by = filter.userId()`), combined with
    the user's branches. Note: until T-42 lands, agents with OWN scope will only see members they created; T-42
    will extend `MemberScope.own` to include members belonging to centres held by the user.
30. Aadhaar and PAN (both member's and nominee's) are masked (`Mask.aadhaar`, `Mask.pan`: last 4 shown) in every
    response unless the user holds `member.view_full_id`. Phones are shown in full. PII never goes to logs.

**Lookup**
31. `GET /lookup` takes exactly one of `aadhaar` or `phone`, normalised and validated as rules 1–2 (invalid → 400).
    Requires `member.lookup` only (does NOT require `member.view`) and searches **all** branches in
    `sn_group.member`.
32. Because phone is not unique, `GET /lookup` returns `{found: boolean, matches: MemberLookupMatch[]}`:
    - Not found: `{found: false, matches: []}`.
    - For `aadhaar`: at most 1 match. For `phone`: up to 5 matches ordered by `needsReview ASC, id DESC`.
    - Each `MemberLookupMatch`:
      - If caller holds `member.view` and that member is in scope: `{inScope: true, member: <summary>, memberNumber, branchName}`.
      - Otherwise (caller lacks `member.view` or member is outside scope): `{inScope: false, member: null, memberNumber, branchName}`.

**Profile / View**
33. `GET /{id}/profile` returns the member (with optional nominee), active files list, and one row per group
    `loan_account` of the member, newest first: `loanId`, `loanNumber`, `branchName`, `status`, `principal`,
    `disbursedOn`, `endDate`, `totalDue`, `instalmentOutstanding` as of today from
    `PostingService.dues(LoanType.GROUP, loanId, today, null, false)`. No money is calculated in T-41 or in the
    browser. Applications in progress and centre membership are added by T-42/T-43.

**Names for other screens**
34. `group.members.MemberBorrowerNamePort` implements `BorrowerNameSource` for `LoanType.GROUP`, and
    `CompositeBorrowerNamePort` (`@Primary` in `ledger.posting`) routes `BorrowerNamePort` calls to the matching
    `BorrowerNameSource` (`CustomerBorrowerNamePort` for `BUSINESS`, `MemberBorrowerNamePort` for `GROUP`),
    resolving `KNOWN_GAPS.md` #35.

## 3. Legacy behaviour (reference)
Paths: `BE_GL` = `be-gl/src/main/java/sreenidhi/microfinanceSystem`, `FE_GL` = `fe-gl/src`.
All `be-gl` / `fe-gl` rules are marked **untested in legacy** per `docs/legacy-reference.md`.

| # | Rule as the legacy app does it | Legacy code (`file:line`) | Kept? |
|---|---|---|---|
| L1 | Member Aadhaar must not exist on another member; no phone or PAN duplicate check; members have no status | `BE_GL/serviceimpl/groupLoans/MemberServiceImpl.java:78-86,296-309` | Yes (status added per T-54) |
| L2 | Member and nominee point at each other (two unique keys); `be-gl` model allows null nominee, while `fe-gl` stepper forces nominee (`name`, `dob`, `relation`, `phone`, `aadhaar`) | `BE_GL/model/groupLoans/members/Member.java:60-62`; `BE_GL/model/groupLoans/members/Nominee.java:47-49` | Mandatory nominee on create (new members); 0..1 in DB for T-14 migration |
| L3 | `fe-gl` requires `lastName`, `panNumber`, `presentAddressLine1`, `presentPincode`, plus `PHOTO`, `PAN`, `AADHAAR` docs | `FE_GL` (`StepperMemberForm.jsx`, `docs/review/03-screens.md:54-57`) | Fields required on create; docs uploaded on profile (D9) |
| L4 | One file per member and file type, replaced on update | `BE_GL/serviceimpl/groupLoans/MemberServiceImpl.java:410-429` | Changed: soft-remove with reason (`member_file`, T-54 rule 9) |
| L5 | Member CRUD endpoints in `MemberController` | `BE_GL/controller/groupLoans/MemberController.java:18` | Yes, with `member.*` permissions (D2) |
| L6 | Aadhaar format check not normalised; client-only regexes | `FE_GL/StepperMemberForm.jsx:58-61` | Changed: `IdentityRules` + Verhoeff on server (D3) |
| L7 | Group file uploads allow raw files up to 5 MB with no server compression | `FE_GL/FileUploadBlock.jsx:7` | Changed: T-25 shared upload with server compression (D6) |
| L8 | Separate Add Member and Edit Member screens; duplicated pop-ups and filter pop-up | `docs/review/03-screens.md:54-57, 106, 111` | Changed: unified form + shared `FilterBar` and pop-ups (D7) |

## 4. Differs from legacy
| # | Legacy | New | Why (issue / decision) |
|---|---|---|---|
| D1 | Text IDs, floating-point `monthly_income`, circular member↔nominee link | `BIGINT` PK/FK, readable `member_number` (`<branch>/<FY>/<seq>`), `DECIMAL(15,2)`, one-way `nominee.member_id` | T-54 (`V26`), Decisions D-12, `CLAUDE.md` rule 2 |
| D2 | Role-based checks or unguarded endpoints | `@PreAuthorize("hasAuthority('member.*')")` + `DataScopes` | `CLAUDE.md` rule 5 |
| D3 | Client-only regexes, unnormalised Aadhaar, no Verhoeff | Server-side `IdentityRules` (normalised Aadhaar + Verhoeff, phone, PAN, pincode) | Question I3; matches T-33 |
| D4 | No identity edit separation or audit trail | `member.edit_identity` + reason + `audit_log` with masked PII | Question I7; matches T-33 |
| D5 | No member status lifecycle | `ACTIVE` / `INACTIVE` / `BLACKLISTED` with reason and audit | T-54 (`V26`); matches T-33 |
| D6 | Files overwritten on update; 5 MB raw | T-25 `FileUploadService` (`MEMBER_DOCUMENT`), `applies_to` (`MEMBER`/`NOMINEE`), soft remove, 30-file limit | Question D2; T-54 rule 9 |
| D7 | Separate Add/Edit screens, local pop-ups, filter pop-up | Unified `MemberDialog` + shared `FilterBar` + `useDocumentPreview` | `docs/review/03-screens.md:54-57, 106, 111` |
| D8 | No `BorrowerNamePort` for group loans | `MemberBorrowerNamePort` + `CompositeBorrowerNamePort` | `KNOWN_GAPS.md` #35 |
| D9 | Member KYC docs (`PHOTO`, `PAN`, `AADHAAR`) uploaded inside the add-member stepper | Member created first, KYC files uploaded on the member profile Documents tab; T-43 enforces mandatory docs at loan application | Matches T-33/T-34 pattern (`FileUploadService` binds to existing `memberId`) |

## 5. Database
Tables `sn_group.member`, `sn_group.nominee`, `sn_group.member_file`, the `sn_group.loan_account.borrower_id` FK,
and `AppGrantsFlywayCallback.MUTABLE_TABLES` already exist from **T-54 (`V26`)**. T-41 adds no tables or ALTERs.

| Schema.table | New/Changed | Columns / notes |
|---|---|---|
| `sn_core.permission`, `role_permission`, `menu_item`, `lookup_value` | Seed rows | 7 `member.*` permissions, `ADMIN` grants, menu item `members`, 6 `OCCUPATION` values |

```sql
-- backend/src/main/resources/db/migration/V30__T-41_group_member_permissions_menu.sql
-- T-41: permissions, ADMIN grants, occupation lookup values, and menu item for group members.
-- (V27 is reserved by T-35/T-52; renumber at build if needed.)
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
        UNION ALL SELECT 'member.edit_identity',  'Members: change identity details (member and nominee)',             313, 1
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
| `MemberRepository`, `NomineeRepository`, `MemberFileRepository` | `group.members.domain` | New | `findByAadhaarNumber`, `findTop5ByPhoneOrderByNeedsReviewAscIdDesc`, `findByMemberId`, `countByMemberIdAndActiveTrue`, `JpaSpecificationExecutor<Member>` |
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
| `NomineeCreateRequest` | `name` (`@NotBlank`), `relation` (`@NotBlank`), `dateOfBirth` (`@NotNull`), `phone` (`@NotBlank`), `aadhaarNumber` (`@NotBlank`), `relationOther?`, `fatherName?`, `motherName?`, `spouseName?`, `gender?`, `maritalStatus?`, `occupationDetails?`, `panNumber?`, `addressLine1?`, `addressLine2?`, `pincode?` |
| `NomineeUpdateRequest` | `name` (`@NotBlank`), `relation` (`@NotBlank`), `relationOther?`, `fatherName?`, `motherName?`, `spouseName?`, `dateOfBirth?`, `gender?`, `maritalStatus?`, `occupationDetails?`, `phone?`, `addressLine1?`, `addressLine2?`, `pincode?` |
| `NomineeResponse` | `id`, `name`, `relation`, `relationLabel`, `relationOther`, `fatherName`, `motherName`, `spouseName`, `dateOfBirth`, `gender`, `maritalStatus`, `occupationDetails`, `phone`, `aadhaarNumber` (masked unless `view_full_id`), `panNumber` (masked), `addressLine1`, `addressLine2`, `pincode` |
| `MemberCreateRequest` | `branchId` (`@NotNull`), `firstName` (`@NotBlank`), `middleName?`, `lastName` (`@NotBlank`), `fatherName?`, `motherName?`, `spouseName?`, `dateOfBirth` (`@NotNull`), `gender?`, `maritalStatus?`, `religion?`, `category?`, `subCaste?`, `phone` (`@NotBlank`), `aadhaarNumber` (`@NotBlank`), `panNumber` (`@NotBlank`), `houseType?`, `presentAddressLine1` (`@NotBlank`), `presentAddressLine2?`, `presentPincode` (`@NotBlank`), `permanentAddressLine1?`, `permanentAddressLine2?`, `permanentPincode?`, `yearsAtAddress?`, `monthlyIncome?`, `occupation?`, `occupationDetails?`, `nominee` (`@Valid @NotNull NomineeCreateRequest`) |
| `MemberUpdateRequest` | `version` (`@NotNull`), `middleName?`, `fatherName?`, `motherName?`, `spouseName?`, `gender?`, `maritalStatus?`, `religion?`, `category?`, `subCaste?`, `houseType?`, `presentAddressLine1?`, `presentAddressLine2?`, `presentPincode?`, `permanentAddressLine1?`, `permanentAddressLine2?`, `permanentPincode?`, `yearsAtAddress?`, `monthlyIncome?`, `occupation?`, `occupationDetails?`, `nominee?` (`@Valid NomineeUpdateRequest`) |
| `MemberIdentityRequest` | `version` (`@NotNull`), `firstName?`, `lastName?`, `clearLastName?`, `dateOfBirth?`, `aadhaarNumber?`, `phone?`, `panNumber?`, `clearPan?`, `nomineeAadhaarNumber?`, `nomineePanNumber?`, `clearNomineePan?`, `reason` |
| `MemberStatusRequest` | `version` (`@NotNull`), `status` (`@NotNull`), `reason` |
| `MemberResponse` | all `sn_group.member` fields (masked `aadhaarNumber`, `panNumber`), `occupationLabel`, `branchName`, `nominee` (`NomineeResponse?`) |
| `MemberListRow` | `id`, `memberNumber`, `name`, `phone`, `aadhaarNumber` (masked), `branchName`, `status`, `needsReview`, `activeLoans` |
| `MemberSummary` | `id`, `memberNumber`, `name`, `phone`, `aadhaarNumber` (masked), `branchId`, `branchName`, `status`, `activeLoans`, `totalLoans` |
| `MemberLookupMatch` | `inScope`, `member?` (`MemberSummary`), `memberNumber`, `branchName` |
| `MemberLookupResponse` | `found`, `matches` (`MemberLookupMatch[]`) |
| `MemberProfileResponse` | `member` (`MemberResponse`), `files` (`MemberFileResponse[]`), `loans` (`MemberLoanRow[]`) |
| `MemberLoanRow` | `loanId`, `loanNumber`, `branchName`, `status`, `principal`, `disbursedOn`, `endDate`, `totalDue`, `instalmentOutstanding` |
| `MemberFileResponse` | `id`, `appliesTo`, `fileType`, `fileTypeLabel`, `nomineeId?`, `fileName`, `contentType`, `sizeBytes`, `uploadedAt`, `uploadedByName`, `active`, `removedAt?`, `removeReason?` |

Audit payloads use `aadhaarNumber`, `panNumber`, `phone` (and nested `nominee` with `aadhaarNumber`, `panNumber`, `phone`), so `AuditLogService` masks them recursively.

## 7. Endpoints
Base `/api/group/members`. Acting user from `CurrentUsers.require()`, never from the payload. Every `{id}` endpoint
checks `member.view` scope (out of scope = 404 `NOT_FOUND`), except `/lookup` (rules 31–32).

| Method | Path | Action (`hasAuthority`) | Request | Response | Errors |
|---|---|---|---|---|---|
| GET | `/api/group/members` | `member.view` | `q?`, `branchId?`, `status?`, `needsReview?`, `page`, `size` (≤ 100), `sort` (`firstName`, `memberNumber`, `createdAt`) | `Page<MemberListRow>` | 400 `INVALID_FILTER`, `INVALID_PAGE_SIZE`; 403 branch outside scope |
| GET | `/{id}` | `member.view` | — | `MemberResponse` | 404 |
| POST | `` | `member.create` | `MemberCreateRequest` | 201 `MemberResponse` | 400 `VALIDATION_FAILED` (`INVALID_AADHAAR`, `INVALID_PHONE`, `INVALID_PAN`, `INVALID_PINCODE`, `UNDER_AGE`, `FUTURE_DATE`, `UNKNOWN_OCCUPATION`, `UNKNOWN_RELATION`, `NOMINEE_SELF_AADHAAR`, `INACTIVE_BRANCH`); 403; 409 `AADHAAR_EXISTS` |
| PUT | `/{id}` | `member.edit` | `MemberUpdateRequest` | `MemberResponse` | 400; 404; 409 `CONFLICT` |
| PUT | `/{id}/identity` | `member.edit_identity` | `MemberIdentityRequest` | `MemberResponse` | 400 (`NOTHING_TO_CHANGE`, `REASON_REQUIRED`, `NOMINEE_REQUIRED`, identity errors); 404; 409 `AADHAAR_EXISTS`, `CONFLICT` |
| PUT | `/{id}/status` | `member.status` | `MemberStatusRequest` | `MemberResponse` | 400 `STATUS_UNCHANGED`, `REASON_REQUIRED`; 404; 409 `CONFLICT` |
| GET | `/lookup` | `member.lookup` | `aadhaar` **or** `phone` | `MemberLookupResponse` | 400 `INVALID_AADHAAR`, `INVALID_PHONE`, `INVALID_FILTER` |
| GET | `/{id}/profile` | `member.view` | — | `MemberProfileResponse` | 404 |
| GET | `/{id}/files` | `member.view` | `includeRemoved?` | `MemberFileResponse[]` | 404 |
| POST | `/{id}/files` | `member.edit` | multipart `file`, `fileType`, `appliesTo` (`MEMBER` / `NOMINEE`, default `MEMBER`) | 201 `MemberFileResponse` | 400 `FILE_TYPE_NOT_ALLOWED_HERE`, `NOMINEE_REQUIRED`, `MEMBER_FILE_LIMIT`, T-25 codes; 413 `FILE_TOO_LARGE`; 404 |
| GET | `/{id}/files/{fileId}/link` | `member.view` | — | `FileViewLink` | 404 |
| POST | `/{id}/files/{fileId}/remove` | `member.edit` | `{reason}` | `MemberFileResponse` | 400 `REASON_REQUIRED`, `FILE_ALREADY_REMOVED`; 404 |

`reason` on `MemberIdentityRequest`, `MemberStatusRequest`, and `MemberRemoveFileRequest` is validated in the
service via `requireReason()` so missing/short reasons consistently return `400 REASON_REQUIRED`.

## 8. Service logic
1. **Create** (`MemberService.create`, `@Transactional`):
   1. `CurrentUsers.require()`; `DataScopes.filter(CREATE).assertBranch(req.branchId())`; verify branch is active and `GROUP` or `BOTH` (`INACTIVE_BRANCH`).
   2. Normalise member Aadhaar, phone, PAN, present/permanent pincodes, and nominee Aadhaar, phone, PAN, pincode via `IdentityRules`; validate all fields, age ≥ 18, `OCCUPATION` & `RELATION` lookups, and `nominee.aadhaarNumber != member.aadhaarNumber` (`FieldValidationException`).
   3. Check `findByAadhaarNumber` → `409 AADHAAR_EXISTS` with `memberNumber` and `branchName`.
   4. `member_number = numberGenerator.next(MEMBER, GROUP, branchId, AppTime.today(clock))`.
   5. Save `Member` (`status = ACTIVE`, `needsReview = false`), save `Nominee` linked to `member.id`. Map `DataIntegrityViolationException` on `uk_member_aadhaar` to `409 AADHAAR_EXISTS`.
   6. Write `audit_log` `INSERT` on `sn_group.member` (snapshot includes masked `nominee`).
2. **Update** (`MemberService.update`, `@Transactional`):
   1. Load member with `member.view` scope, assert `member.edit` scope, **always check `member.version`** (`409 CONFLICT`).
   2. Validate non-identity member fields and (if `req.nominee() != null`) non-identity nominee fields.
   3. Update member fields; if `req.nominee() != null`, update existing `Nominee` (or create one if migrated member had none). Save `Member` + `Nominee`, audit `UPDATE` (`before`/`after` of changed fields).
3. **Identity update** (`MemberService.updateIdentity`, `@Transactional`):
   1. Load member with `member.view` scope, assert `member.edit_identity` scope, validate `reason` (`requireReason`, 5–200 chars), check `member.version` (`409 CONFLICT`).
   2. Require at least one identity change or clear flag (`NOTHING_TO_CHANGE`, 400). If nominee identity fields are given and member has no nominee, throw `NOMINEE_REQUIRED` (400).
   3. Normalise & validate new member/nominee Aadhaar, phone, PAN, DOB (age ≥ 18, `nominee.aadhaarNumber != member.aadhaarNumber`). Check `findByAadhaarNumber` excluding self (`409 AADHAAR_EXISTS`).
   4. Apply changes (including `clearLastName`, `clearPan`, `clearNomineePan`); if `needsReview` is true and member now has valid Aadhaar, phone, and DOB, clear `needsReview = false`.
   5. Save `Member` (and `Nominee` if touched); write `audit_log` `UPDATE` with `reason` and masked PII.
4. **Status** (`MemberService.changeStatus`, `@Transactional`):
   1. Load member with `member.view` scope, assert `member.status` scope, validate `reason` (`requireReason`), check `member.version` (`409 CONFLICT`).
   2. Refuse same status (`STATUS_UNCHANGED`, 400).
   3. Set `status`, `statusReason`, `statusChangedAt`, `statusChangedBy` (`CurrentUsers.require().userId()`), save, write `audit_log` `STATUS` with `reason`.
5. **List** (`MemberQueryService.list`, `@Transactional(readOnly = true)`):
   1. Validate `size` (1..100) and `q` (blank or ≥ 2 chars).
   2. Build `ScopeFilter` for `member.view` (narrowed by optional `branchId` with `assertBranch`); apply `MemberScope::own` (`createdBy = userId`) + `status` + `needsReview` + `q` (`12 digits` → Aadhaar, `10 digits` → phone, contains `/` → memberNumber prefix, else `firstName`/`lastName` LIKE).
   3. Fetch page, batch-load active group loan counts (`ACTIVE`, `OVERDUE`, `NPA`) and branch names, mask Aadhaar unless `member.view_full_id`.
6. **Lookup** (`MemberQueryService.lookup`, `@Transactional(readOnly = true)`):
   1. Require exactly one of `aadhaar` or `phone`; normalise & validate (`400 INVALID_AADHAAR` / `INVALID_PHONE` / `INVALID_FILTER`).
   2. Query `findByAadhaarNumber` (0..1) or `findTop5ByPhoneOrderByNeedsReviewAscIdDesc` (0..5).
   3. For each hit, check `inScope` (caller holds `member.view` AND member matches `member.view` scope); return `{inScope: true, member: <summary>}` or `{inScope: false, member: null, memberNumber, branchName}`.
7. **Profile** (`MemberQueryService.profile`, `@Transactional(readOnly = true)`):
   1. Load member + optional nominee in `member.view` scope, load active files (`MemberFileService.list(id, false)`).
   2. Load group loans from `GroupLoanAccountRepository` (`disbursedOn DESC, id DESC`), fetch `PostingService.dues(LoanType.GROUP, loanId, today, null, false)` per loan.
8. **Files** (`MemberFileService`: `upload`, `list`, `link`, `remove`):
   1. `upload`: scope check (`EDIT`), validate `fileType` in allowed subset + `LookupService.exists("FILE_TYPE", ...)`, check `< 30` active files (`MEMBER_FILE_LIMIT`), resolve `nomineeId` when `appliesTo = NOMINEE` (`NOMINEE_REQUIRED` if no nominee), store via `FileUploadService.store(MEMBER_DOCUMENT, file)`, insert `MemberFile`, audit `INSERT`.
   2. `list`: scope check (`VIEW`), return active files (or all if `includeRemoved && hasAction(EDIT)`).
   3. `link`: scope check (`VIEW`), load file belonging to `{id}` (removed files require `EDIT`), issue 5-minute signed link via `FileLinks.issue` (`FILE_VIEW` audit).
   4. `remove`: scope check (`EDIT`), validate `reason` (`requireReason`), refuse if already inactive (`FILE_ALREADY_REMOVED`), set `active = false`, `removedAt`, `removedBy`, `removeReason`, audit `UPDATE` with `reason`.

## 9. Screens
| Item | Detail |
|---|---|
| Screen | `frontend/src/features/group/members/`: `MembersPage.tsx`, `MemberDialog.tsx` (unified add/edit with Member, Family/Address, and Nominee sections), `MemberIdentityDialog.tsx` (member + nominee identity edit with reason), `MemberStatusDialog.tsx`, `MemberProfilePage.tsx` (with error state + retry), `MemberFilesPanel.tsx` (`appliesTo` = Member / Nominee, `FILE_TYPE` options from `/api/lookups/FILE_TYPE`), `membersApi.ts`; `identityPatterns.ts` moved to `frontend/src/shared/identity/identityPatterns.ts` |
| Route + required action | `/app/group/members` → `member.view` (`fallbackLanding: false`); `/app/group/members/:id` → `member.view`. Added to `APP_ROUTES` and `APP_ROUTE_ELEMENTS` |
| Menu entry | `members` top-level item, label key `menu.members`, icon `people`, sort 310 (from V30) |
| Replaces legacy screens | `MemberManagement`, `AddMember`, `EditMember`, `ViewMember` (`docs/review/03-screens.md:54-57, 98-100`) |

i18n: `shared/i18n/en/members.json` registered in `shared/i18n/index.ts`; `menu.members` in `shell.json`.
`monthlyIncome` is formatted/sent as string to avoid JS floating-point precision loss.

## 10. Edge cases
- Migrated member (`T-14`) without a nominee → profile loads with null nominee; nominee can be added via `PUT /{id}`; uploading a file with `appliesTo = NOMINEE` before adding a nominee → `400 NOMINEE_REQUIRED`.
- New member created without required `nominee`, `lastName`, `panNumber`, `presentAddressLine1`, or `presentPincode` → `400 VALIDATION_FAILED`.
- Nominee Aadhaar equals member's own Aadhaar on create or identity edit → `400 NOMINEE_SELF_AADHAAR`.
- Two members sharing the same phone, PAN, or nominee Aadhaar → allowed; phone lookup returns both (up to 5).
- User without `member.view_full_id` edits member/nominee details via `PUT /{id}` → succeeds because nominee Aadhaar/PAN are only on `PUT /{id}/identity`.
- User with `member.lookup` but without `member.view` calls `/lookup` → `200` with `inScope: false`, `memberNumber` + `branchName` only (never `403`).
- 31st active file upload → `400 MEMBER_FILE_LIMIT`; removing one frees a slot.

## 11. Tests
**Backend unit**
| ID | Class/method | Given / When / Then |
|---|---|---|
| U1 | `MemberService.create` (mocks) | invalid fields / under-age (< 18) / wrong branch type (BUSINESS) → `FieldValidationException` |
| U2 | `MemberService.create` | nominee Aadhaar == member Aadhaar → `FieldValidationException` (`NOMINEE_SELF_AADHAAR`) |
| U3 | `MemberService.create` | Aadhaar exists → `409 AADHAAR_EXISTS` with `memberNumber` + `branchName`, no number generated |
| U4 | `MemberService.update` | nominee-only change with stale `version` → `409 CONFLICT` |
| U5 | `MemberService.updateIdentity` | no field besides reason → `400 NOTHING_TO_CHANGE`; valid change on `needs_review` member → flag cleared; `clearPan`/`clearLastName` clears fields; nominee Aadhaar/PAN update audited |
| U6 | `MemberService.changeStatus` | same status → `400 STATUS_UNCHANGED`; short/missing reason → `400 REASON_REQUIRED` |
| U7 | `MemberQueryService` mapping & lookup | without `view_full_id` → member & nominee Aadhaar/PAN masked; lookup without `member.view` → `inScope=false`; phone lookup returns up to 5 matches |
| U8 | `MemberFileService.upload` | `SHOP_FRONT` → `400 FILE_TYPE_NOT_ALLOWED_HERE`; `appliesTo=NOMINEE` without nominee → `400 NOMINEE_REQUIRED`; 30 active files → `400 MEMBER_FILE_LIMIT` |
| U9 | `MemberBorrowerNamePortTest` & `CustomerBorrowerNamePortTest` | `CompositeBorrowerNamePort` routes `BUSINESS` to `CustomerBorrowerNamePort` and `GROUP` to `MemberBorrowerNamePort` (and T-33 regression passes) |

**Backend integration (Testcontainers)**: including a 403 per endpoint for a user without the action
| ID | Call | User/action | Expected |
|---|---|---|---|
| I1 | Flyway V30 on empty DB | — | permissions, `ADMIN` grants, `OCCUPATION` seed, `members` menu item exist |
| I2 | POST create with mandatory nominee | `member.create` BRANCH | 201; `member_number` = `<code>/<FY>/00001`; `audit_log` INSERT with masked Aadhaar/PAN |
| I3 | POST create: branch outside scope, wrong branch type (BUSINESS), under-age (< 18) | `member.create` BRANCH | 403 (outside scope); 400 `INACTIVE_BRANCH` (wrong type); 400 `UNDER_AGE` |
| I4 | POST create: duplicate Aadhaar vs duplicate phone/PAN | `member.create` | duplicate Aadhaar → `409 AADHAAR_EXISTS`; duplicate phone/PAN → 201 |
| I5 | PUT edit member + nominee; stale version | `member.edit` | 200 then `409 CONFLICT` |
| I6 | PUT identity change (member + nominee) with reason; clear PAN | `member.edit_identity` | 200; `audit_log` UPDATE with reason, masked PII |
| I7 | PUT status BLACKLISTED with reason | `member.status` | 200; `audit_log` STATUS; `canApply` false |
| I8 | GET list, BRANCH & OWN scope; out-of-scope GET `/{id}` | `member.view` | OWN sees only own `created_by`; out-of-scope `/{id}` → 404 |
| I9 | GET lookup with `member.lookup` only (no `member.view`) and phone multi-match | `member.lookup` | 200 `found=true`, `matches` with `inScope=false` (only `memberNumber` + `branchName`); phone returns multiple matches |
| I10 | GET profile with group loan + `BorrowerNamePort` | `member.view` ALL | loan row with `totalDue` matching ledger; `BorrowerNamePort.nameOf(GROUP, id)` returns member name |
| I11 | POST file (`MEMBER` and `NOMINEE`), list, link, remove | `member.edit` + `member.view` | 201; `appliesTo`/`nomineeId` set; signed link + `FILE_VIEW` audit; soft remove |
| I12 | 403 for each of the 12 endpoints | user without `member.*` | 403 (including multipart `/files`) |
| I13 | `PermissionCatalogueConsistencyTest`, `MenuSeedIntegrationTest`, `CustomerIntegrationTest` | — | pass with 7 `member.*` codes, `members` menu item, and T-33 regression |

**Playwright (`frontend/e2e/T-41-members-nominees.spec.ts`)** (mocked API, all 11 cases P1–P11)
| ID | User | Steps | Expected |
|---|---|---|---|
| P1 | `member.view` | open Members from menu | list with masked Aadhaar, status chips, paging |
| P2 | `member.view` | search + branch + status + needsReview filters | request carries params; URL keeps filters |
| P3 | `member.view` + `member.create` | Add member + mandatory nominee, save | POST body has normalised values; redirects to profile |
| P4 | same | invalid Aadhaar / phone / nominee Aadhaar == member Aadhaar | inline errors, Save disabled |
| P5 | same | phone/Aadhaar lookup hit (ACTIVE vs BLACKLISTED) | "Already a member" + red Blacklisted warning; Save disabled |
| P6 | `member.view` only | open list & profile | no Add, Edit, Change identity, Change status, Upload, Remove buttons |
| P7 | `member.edit` (no `view_full_id`) | edit member/nominee details, save | PUT succeeds without sending masked Aadhaar/PAN |
| P8 | `member.edit_identity` | Change identity with reason | PUT `/identity` updates header |
| P9 | `member.status` | set BLACKLISTED with reason | red status chip |
| P10 | `member.edit` | Documents tab: upload `MEMBER` PHOTO + `NOMINEE` AADHAAR, preview, remove | `appliesTo` sent; preview works; soft remove |
| P11 | no `member.view` | navigate to `/app/group/members` | redirected to `/unauthorized` |

**Manual**
| ID | Steps | Expected |
|---|---|---|
| M1 | On a phone-size screen, add a member and upload a photo | form usable in one column; photo pre-shrunk and accepted |

## 12. Rollback
Code: revert the PR. DB (run as `sn_migrate`, then delete the V30 row from `flyway_schema_history`):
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
2. Nominee is mandatory for new members (`POST /api/group/members`), while `sn_group.nominee` remains 0..1 in `V26` for migrated rows (`T-14`).
3. Only Aadhaar is unique on `sn_group.member`; phone and PAN are non-unique (`BE_GL/serviceimpl/groupLoans/MemberServiceImpl.java:78-86,296-309`).
4. In T-41 (before T-42 implements centre-agent logic), OWN scope on `member.view` covers members created by the user (`created_by = userId`); T-42 will extend `MemberScope.own`.
5. Only `ADMIN` is seeded with the 7 `member.*` permissions; other roles are configured on the Roles screen.
6. Once this spec is approved, `feature/T-41-members-nominees` will be recreated cleanly from `develop` before building.

## 15. Open questions
None open. Approved by the owner on 2026-12-24 (V30 seeds the 6; renumbered from V28 at owner review 2026-12-29 after T-52 took V27, T-35 V28 and T-26 V29 default `OCCUPATION` values).
