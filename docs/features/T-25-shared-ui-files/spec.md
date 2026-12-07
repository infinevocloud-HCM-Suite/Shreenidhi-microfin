# T-25 — Shared filter bar, document preview, message pop-ups, file upload with compression

| Field | Value |
|---|---|
| Status | APPROVED |
| Phase | A. Foundation (A11) — `docs/order-of-work.md` |
| Loan type | Both (`common`, `core`, frontend `shared`) |
| Branch | `feature/T-25-shared-ui-files` (from `develop`) |
| PR | — |
| Depends on | T-00 (spec APPROVED and on `main`; code not yet built — Assumption 1). Uses the approved specs of T-07 (`AuditLogService`, `FILE_VIEW`), T-03 (catalogue, `DataScopes`), T-01 (`ImplicitGrants`, `AccountPermissions`), T-23 (`branch` table, `BranchRepository`). Open question D2 (file types and sizes) answered by the owner 2026-12-07 (section 15) |
| Approved by / date | Owner, 2026-12-07 (approved before T-00, T-07, T-03, T-01 and T-23 are built; build waits for them. D2 and open questions 1-5 answered by the owner 2026-12-07, section 15) |

## 1. Requirement

Every list, form and document screen still to come (customers T-33, pipeline T-19, loan accounts T-21, members T-41)
needs the same four pieces. In the legacy app each screen built its own:

- **Filter pop-ups**: nine group screens each have their own `…FilterModal.jsx` (state → region → branch → centre,
  date range), and the business screens filter in other ways again.
- **Document preview**: each screen opens its own dialog with an `<img>` or `<iframe>` on a public Cloudinary URL.
- **Messages**: 46 `alert(…)` calls, a few `window.confirm`, and snackbars on nine screens.
- **File upload**: the browser shrinks business photos to 100 KB (often unreadable), group files are sent up to
  5 MB raw, and the server stores whatever arrives on Cloudinary with public links.

This ticket builds them once:

1. A **filter bar** for list screens: search, selects, branch picker, date range; values kept in the URL; a
   collapsed "Filters" button on the phone.
2. A **document preview** dialog: images (zoom, rotate) and PDFs, download, next/previous, loaded through a short-lived
   signed link that is logged as a file view.
3. **Message and confirm pop-ups**: one `notify()` (snackbar) and one `confirm()` (dialog, optional reason) for every
   screen; no more `alert`.
4. **File upload with server-side compression**: one upload field on the frontend; one `FileUploadService` on the
   backend that checks the real file type and size, fixes photo orientation, strips photo metadata (GPS), shrinks
   images to at most 1 MB and stores them through T-00's `FileStore`.

Plus the two small endpoints these need: `GET /api/files/view` (serves the signed link, T-00 rule 8 left it to this
ticket) and `GET /api/me/branches` (the caller's branches for the filter bar; T-23 open question 2 put it here).

Users: every staff member (the pieces appear on every screen). Developers of later tickets are the direct
consumers.

Not in this ticket:
- any table holding file metadata (`customer_file` T-33, `application_file` T-34/T-35, `member_file` T-41,
  `loan_document` T-42): each feature owns its table and its own upload / link endpoints;
- Azure Blob and SAS links (T-29); copying legacy Cloudinary files (T-29);
- Excel/PDF export (T-26);
- state → region cascade pickers in the filter bar (owner 2026-12-07: not in T-25; `KNOWN_GAPS.md`);
- thumbnails (Edge cases: every view is audited, so lists show type icons only).

## 2. Business rules

**File upload (backend `FileUploadService`)**

1. **Allowed types** are decided by the file's **first bytes**, never by the name or the browser's
   `Content-Type`: JPEG (`FF D8 FF`), PNG (`89 50 4E 47 0D 0A 1A 0A`), PDF (`25 50 44 46 2D`, `%PDF-`). Anything
   else → `400 FILE_TYPE_NOT_ALLOWED`. An empty file → `400 FILE_EMPTY`.
2. **Size limits** (`app.files.upload.*`, env-overridable, defaults from open question D2's suggestion):
   - image as received: at most **15 MB** (`max-image-input-bytes`, phone cameras), else `413 FILE_TOO_LARGE`;
   - image as stored: at most **1 MB** (`max-image-stored-bytes`);
   - PDF: at most **10 MB** (`max-pdf-bytes`; owner, D2, 2026-12-07) as received and stored; PDFs are **not** recompressed, else
     `413 FILE_TOO_LARGE`;
   - image pixel count at most **50 megapixels**, read from the header before decoding (`max-image-pixels`), else
     `400 IMAGE_TOO_LARGE_DIMENSIONS` (guards against decompression bombs).
   Spring multipart limits: `spring.servlet.multipart.max-file-size=15MB`, `max-request-size=40MB`. A request over
   them → `413 FILE_TOO_LARGE` through `ApiExceptionHandler` (T-00 change, section 8).
3. **Every image is re-encoded** as JPEG, whatever its size:
   1. apply the EXIF orientation (phone photos stand upright);
   2. PNG with transparency is drawn on white;
   3. scale so the longest side is at most **2000 px** (`max-image-side-px`); never scale up;
   4. write JPEG at quality 0.85, then 0.75, 0.65, 0.55 until the result is ≤ 1 MB;
   5. still too big → scale the longest side to 1400 px and try 0.75, 0.65, 0.55;
   6. still too big → `422 IMAGE_NOT_COMPRESSIBLE` ("retake the photo"; legacy message kept in meaning,
      `imageCompressor.js:76`).
   The output carries **no metadata** (no EXIF, no GPS). Stored content type is `image/jpeg`, extension `.jpg`.
4. **PDFs** are stored as received, after the type and size check. A PDF that declares encryption (`/Encrypt` in the
   trailer) is accepted; it is not opened or parsed further.
5. **File name**: the original name is kept only as metadata returned to the caller (never in the key, T-00 rule 8):
   path parts removed, control characters and `<>:"/\|?*` removed, trimmed, cut to 200 characters; empty → `file`.
   The extension is replaced to match the stored type (`photo.png` → `photo.jpg`, `scan.PDF` → `scan.pdf`).
6. **Stored through T-00's `FileStore.put`** with the caller's `FileCategory`; the key is server-made.
7. **No orphan files on rollback.** When `store(…)` is called inside a transaction, the service registers an
   after-completion hook: if the transaction rolls back, the stored key is deleted (failure to delete is logged with
   the key only, never the name). Outside a transaction the caller owns the clean-up.
8. **No customer data in logs**: logs carry key, category, sizes and duration; never the original name or content.

**Viewing a file**

9. **Links are issued by the feature, one per opening.** A feature endpoint (guarded by its own action, e.g. T-33's
   customer view) calls `FileLinks.issue(FileRef)`. That writes one `sn_core.audit_log` row with action
   `FILE_VIEW` (schema, table and row id of the feature's file row; T-07 rule, open question L5 "yes") in the same
   transaction, and returns `FileViewLink(url, fileName, contentType, expiresAt)` from `FileStore.viewLink(key, ttl)`.
   TTL = `app.files.view-ttl`, default **5 minutes**.
10. **Serving the link**: `GET /api/files/view?key=…&exp=…&sig=…` needs a logged-in `FULL` user (action
    `account.file.view`, implicit, rule 14) **and** a valid signature that is not expired. Signature check uses a
    constant-time compare. Bad or missing signature → `403 FILE_LINK_INVALID`; expired → `403 FILE_LINK_EXPIRED`;
    key not found → `404 NOT_FOUND`; key whose extension is not `.jpg`, `.png` or `.pdf` → `404 NOT_FOUND`.
11. **Response headers**: `Content-Type` from the extension (`image/jpeg`, `image/png`, `application/pdf`),
    `Content-Disposition: inline`, `X-Content-Type-Options: nosniff`, `Cache-Control: no-store`,
    `Content-Length`. The body is streamed, not loaded into memory. No audit row here (it was written at issue).
12. The signed link is useless without the login token, and the login token is useless without a fresh signed link
    (in development and tests; in production T-29 replaces the URL with a Blob SAS link that needs no token, behind
    the same `FileStore.viewLink` method).

**My branches**

13. `GET /api/me/branches?permission=<code>` returns the branches the caller may filter on **for that permission**
    (T-03 rule 11): scope `ALL` → every **active** branch whose `loan_type` is the workspace or `BOTH`; scope
    `BRANCH` or `OWN` → the active branches in `CurrentUser.branchIds`. Caller without the code → `403 FORBIDDEN`.
    Without `permission` → the branches in `CurrentUser.branchIds`. Sorted by name, then code. No paging (a few
    hundred rows at most).
14. **Two implicit account codes** (T-01 rule 9 pattern): `account.branches` and `account.file.view`, both `API`,
    parent `account.view`, granted by the token stage `FULL` only (not `PWD`, not `WS`: no workspace, so no
    branches and no files). Added to `AccountPermissions.IMPLICIT_FULL` and `ImplicitGrants.forStage(FULL)`, and to
    `ADMIN` in the migration (T-03 test I1).

**Frontend pieces** (`frontend/src/shared/…`)

15. **Filter bar** (`FilterBar`): a list of typed fields — `search` (debounced 400 ms, min 2 characters or empty),
    `select` (static options, single or multi), `branch` (options from `GET /api/me/branches?permission=<the list's
    view code>`, hidden when the user has exactly one branch and the scope is not `ALL`), `dateRange` (from/to,
    `dd-MM-yyyy` via T-00 formatter; from ≤ to, else field error; max span optional per field), `custom` (render
    prop, for e.g. group centres later).
    - Values live in the **URL query string** (`useFilterParams`), so back/forward, reload and shared links keep
      them; changing any filter resets `page` to 0.
    - Desktop (≥ `md`): fields in one wrapping row, a "Clear" button when any filter is set.
    - Phone (< `md`): search field plus a "Filters" button with a badge counting active filters; it opens a bottom
      drawer with the other fields and "Apply" / "Clear"; nothing is applied until "Apply".
    - Field labels come from i18n keys given by the caller.
16. **Document preview** (`DocumentPreviewDialog`, `useDocumentPreview()`): opened with a list of
    `{id, fileName, contentType, getLink: () => Promise<FileViewLink>}` and a start index.
    - Calls `getLink()` each time a document is shown (one audit row per view), then loads the bytes: an API-relative
      URL (`/api/…`) is fetched through the T-00 API client as a blob (token attached); an absolute URL (T-29 SAS) is
      used as is.
    - Images: fit to the dialog, zoom in/out (25 %–400 %), rotate 90° left/right (view only, not saved).
    - PDFs: desktop shows the browser's viewer in an `<iframe>` of the blob URL; phone shows a card with the name and
      an "Open" button (new tab), because mobile browsers do not render PDFs in frames.
    - Download button saves with `fileName`. Previous / next buttons and ← → keys when more than one document;
      Esc closes. Full screen on phone.
    - Errors (`FILE_LINK_EXPIRED`, `NOT_FOUND`, network) show an inline message with "Try again" (which calls
      `getLink()` again).
    - Object URLs are revoked when the document changes or the dialog closes.
17. **Messages** (`NotifyProvider`, `useNotify()`): `notify.success|info|warning|error(messageOrKey, opts?)`.
    One snackbar at a time, queued, bottom-centre on phone and bottom-left on desktop. Success/info hide after
    4 s, warning 6 s, error stays until closed and shows the last 8 characters of `requestId` when given an
    `ApiError` ("Ref: 3f9a01bc"). `notify.apiError(err)` maps `err.code` through `errors.<CODE>` (T-00 rule 15).
    T-00's forbidden snackbar (T-00 P8) moves onto this.
18. **Confirm** (`ConfirmProvider`, `useConfirm()`): `await confirm({title, message, confirmLabel?, cancelLabel?,
    destructive?, reason?: {label, required, maxLength (default 500)}})` → `{confirmed: boolean, reason?: string}`.
    Destructive → red confirm button. With `reason.required` the confirm button stays disabled until a non-blank
    reason is typed. Esc / backdrop = cancel. Only one confirm open at a time (a second call while one is open
    rejects with an error: a developer mistake).
19. **ESLint** forbids `alert`, `confirm`, `prompt` (`no-alert: error`) in `src/`.
20. **Upload field** (`FileUploadField`): label, `accept` (default JPEG, PNG, PDF), `required`, `value`
    (`File | ExistingFile | null`), `onChange`, `error`, `disabled`.
    - "Upload" opens a choice of **Camera** (`capture="environment"`) or **Files** on phone, Files only on desktop
      (as legacy `AppUploadButton.jsx:17-85`).
    - Before handing the file to the form it checks type (by extension and browser type) and size with the same
      defaults as rule 2 (`shared/files/limits.ts`); a failure shows the field error, not an alert. The server stays
      the authority.
    - Shows a local preview (image thumbnail from an object URL, PDF icon) and "Remove"; an `ExistingFile`
      (`{id, fileName, contentType, getLink}`) opens the document preview on click.
    - **Browser pre-shrink** (owner 2026-12-07, saves agents' mobile data), `shared/files/preShrink.ts`, run
      before the size check: a JPEG or PNG larger than 2 MB **or** with a longest side over 2500 px is decoded with
      `createImageBitmap(file, {imageOrientation: 'from-image'})` (orientation applied), drawn on a white canvas
      with the longest side at most 2500 px (never scaled up), and written as JPEG quality 0.9
      (`<name>.jpg`). The original is sent unchanged when the browser cannot decode it, when the result is not
      smaller than the original, or when shrinking throws. PDFs are never touched. The field shows "Preparing…"
      while it runs. The server still checks and re-encodes every image (rule 3); the browser step only saves
      data.
21. **Upload helper** (`uploadFiles(url, parts, {onProgress})` in `shared/api/upload.ts`): multipart POST through
    the T-00 client with progress (0–100) for the form's progress bar; errors become `ApiError` as usual.

## 3. Legacy behaviour (reference)

Backend paths under `be-main/src/main/java/sreenidhi/microfinanceSystem/`, frontend under `fe-main/src/`.

| # | Rule as the legacy app does it | Legacy code (`file:line`) | Kept? |
|---|---|---|---|
| 1 | Images shrunk in the browser to ≤ 100 KB: scale to 1200 px, JPEG quality from 0.90 down by 0.15; below 0.15 → error "retake the photo" | `fe-main/src/utils/imageCompressor.js:10-76` | Changed: light browser pre-shrink (2500 px, q 0.9, rule 20) only to save data; the real limit is enforced on the server, ≤ 1 MB and 2000 px (rule 3) |
| 2 | PDFs and small images pass through unchanged | `fe-main/src/utils/imageCompressor.js:13-20` | PDFs yes; images are always re-encoded (orientation, no GPS) |
| 3 | Business form fields compress every image at 100 KB | `fe-main/src/LoanApplication/BusinessDetails.jsx:36-52`, `GuarantorInfo.jsx:178`, `LoanDetails.jsx:482,526` | Changed (rule 3) |
| 4 | Group upload: JPG, PNG, PDF only; max 5 MB; type from the browser's `file.type`; errors via `alert` | `fe-main/src/GroupLoanComponents/Admin/Member/FileUploadBlock.jsx:7-47` | Types kept; type from file bytes; field error, no alert |
| 5 | Upload button offers Camera (`capture="environment"`) or Files | `fe-main/src/components/common/AppUploadButton.jsx:17-85` | Yes (rule 20) |
| 6 | Server multipart limits 5 MB per file, 15 MB per request | `be-main/src/main/resources/application.properties:27-28` | Changed: 15 MB image input (compressed after), 40 MB request |
| 7 | Server stores whatever arrives on Cloudinary under `<id>/<yyyy/MM/dd>` (group: `GroupLoans/…`), public `secure_url`; logs the original name and full result | `service/impl/CloudinaryServiceImpl.java:25-67,70-110` | No → T-00 `FileStore`, server-made keys, signed links, no names in logs |
| 8 | Preview: per-screen dialog, `<img>` for images, `<iframe>` for PDFs, type guessed from the URL ending `.pdf` or `contentType` | `fe-main/src/pages/DocumentVerification.jsx:1054-1124`; `GroupLoanComponents/Admin/Member-Loan-Applications/MemberLoanDocumentVerification/ViewLoanDocumentModal.jsx:341-390` | One dialog (rule 16); type from `contentType` |
| 9 | File views are not logged | (no code in `be-main`; T-07 legacy row 24) | Changed → `FILE_VIEW` audit row per opening (rule 9) |
| 10 | Filters: one modal per group screen with state → region → branch → centre and a date range, loading `/branches/by-region/{id}`, `/centers/by-branch/{id}` | `fe-main/src/GroupLoanComponents/Admin/Member-Loan-Applications/ApplyMemberLoan/LoanFilterModal.jsx:28-226` (and eight siblings) | One filter bar; branch picker from `/api/me/branches`; cascade later (Open question 3) |
| 11 | "My branches" list for a caller | `be-main …/controller/BusinessBranchController.java:105-110`; `service/impl/BusinessBranchServiceImpl.java:288-300` (T-23 legacy row 19) | Yes, as `GET /api/me/branches`, scope-aware (rule 13) |
| 12 | Messages through `alert(…)` (46 places), `window.confirm` (3), snackbars on 9 screens | `grep` over `fe-main/src/**/*.jsx` | No → `notify()` / `confirm()`; `no-alert` lint |

## 4. Differs from legacy

| # | Legacy | New | Why (issue / decision) |
|---|---|---|---|
| 1 | Browser compression to 100 KB, server trusts the upload | Browser pre-shrinks to 2500 px (data saving only); server checks bytes and size and compresses to ≤ 1 MB, 2000 px; PDFs up to 10 MB (legacy 5 MB) | D2 answered 2026-12-07; 100 KB makes Aadhaar/PAN scans unreadable; the server cannot trust the browser; colour bank-statement scans exceed 5 MB |
| 2 | Type from file name / browser type | Type from magic bytes | A renamed `.exe` or HTML file must not be stored or served |
| 3 | EXIF kept (Cloudinary), photos may lie sideways | Orientation applied, all metadata dropped | Privacy (GPS of the customer's house) and readability |
| 4 | Public Cloudinary URLs | Signed 5-minute links, login required, every opening audited | N3 (private storage); L5 (file views audited) |
| 5 | Nine filter modals | One filter bar, values in the URL | features L2 |
| 6 | `alert` / `window.confirm` | Snackbar and confirm dialog; `no-alert` lint | features L2; consistent UX on phones |
| 7 | Branch list = user's mapped branches, admin = all business branches | Scope of the list's own permission decides (ALL → all workspace branches) | T-03 rules 8, 11, 13 |

## 5. Database

| Schema.table | New/Changed | Columns / notes |
|---|---|---|
| `sn_core.permission` | Changed (data) | 2 rows: `account.branches`, `account.file.view` |
| `sn_core.role_permission` | Changed (data) | both granted to `ADMIN`, scope `ALL` (T-03 rule 14) |

No new tables or columns. File metadata tables belong to the feature tickets (section 1).

Version: T-00 = V1, T-07 = V2, T-32 = V3, T-03 = V4, T-01 = V5, T-04 = V6, T-05 = V7, T-24 = V8, T-06 = V9,
T-23 = V10 (all approved, none built). This ticket is **V11**. Renumber at build time if the order changes
(Assumption 2).

```sql
-- backend/src/main/resources/db/migration/V11__T-25_account_branches_file_view.sql
-- T-25: two implicit account codes (my branches, open a signed file link), granted to ADMIN as T-03 requires.
-- created_by = 1 (system user, T-07).

SET @now = CURRENT_TIMESTAMP(3);
SET @account = (SELECT id FROM sn_core.permission WHERE code = 'account.view');

INSERT INTO sn_core.permission (code, kind, parent_id, label, loan_type, sort_order, scope_applies, created_at, created_by) VALUES
 ('account.branches',  'API', @account, 'List my branches (filters)',  'BOTH', 804, 0, @now, 1),
 ('account.file.view', 'API', @account, 'Open a signed document link', 'BOTH', 805, 0, @now, 1);

INSERT INTO sn_core.role_permission (role_id, permission_id, scope, created_at, created_by)
SELECT r.id, p.id, 'ALL', @now, 1 FROM sn_core.roles r JOIN sn_core.permission p
 WHERE r.code = 'ADMIN' AND p.code IN ('account.branches', 'account.file.view')
   AND NOT EXISTS (SELECT 1 FROM sn_core.role_permission x WHERE x.role_id = r.id AND x.permission_id = p.id);
```

**Action seeds**: the two rows above. Constants in `core.auth.AccountPermissions` with `@PermissionDef` matching
the rows exactly (T-03 I2); both in the new set `IMPLICIT_FULL` (rule 14).

**Data from legacy**: N/A — no tables. Legacy Cloudinary files are copied by T-29.

## 6. Domain / DTOs

Backend, package root `com.shreenidhi.microfin`.

| Class | Package | New/Changed | Fields |
|---|---|---|---|
| `FileUploadProperties` | `common.files` | New | `@ConfigurationProperties("app.files.upload")`: `maxImageInputBytes` (15 MB), `maxImageStoredBytes` (1 MB), `maxPdfBytes` (10 MB), `maxImagePixels` (50 000 000), `maxImageSidePx` (2000), `fallbackImageSidePx` (1400) |
| `FileStoreProperties` | `common.files` | Changed (T-00) | + `viewTtl` (`Duration`, default `PT5M`) |
| `DetectedType` | `common.files` | New | enum `JPEG("image/jpeg", "jpg")`, `PNG("image/png", "png")`, `PDF("application/pdf", "pdf")` |
| `FileTypeSniffer` | `common.files` | New | `Optional<DetectedType> sniff(byte[] head)` (first 16 bytes; rule 1) |
| `ImageCompressor` | `common.files` | New | `CompressedImage compress(InputStream in, long size)` (rule 3); `record CompressedImage(byte[] jpeg, int width, int height, float quality)` |
| `FileNames` | `common.files` | New | `static String clean(String original, DetectedType type)` (rule 5) |
| `FileUploadService` | `common.files` | New | `UploadedFile store(FileCategory category, MultipartFile file)` (rules 1–8) |
| `UploadedFile` | `common.files` | New | `record(StoredFile stored, String fileName, String contentType, long sizeBytes, long originalSizeBytes, boolean compressed)` |
| `FileRef` | `core.files` | New | `record(String schema, String table, Long rowId, String storageKey, String fileName, String contentType)` |
| `FileViewLink` | `core.files` | New | `record(String url, String fileName, String contentType, OffsetDateTime expiresAt)` |
| `FileLinks` | `core.files` | New | `@Transactional FileViewLink issue(FileRef ref)` (rule 9) |
| `FileViewController` | `core.files.api` | New | section 7 |
| `LinkSignature` | `common.files` | New (extracted from T-00 `LocalFileStore`) | `String sign(String key, long exp)`, `boolean verify(String key, long exp, String sig)` (constant-time) |
| `LocalFileStore` | `common.files` | Changed (T-00) | uses `LinkSignature`; `Optional<Long> size(String key)` for `Content-Length` |
| Exceptions | `common.files` | New | `FileRejectedException(code, status)` mapped by `ApiExceptionHandler` to 400/413/422 with `code` |
| `ApiExceptionHandler` | `common.error` | Changed (T-00) | `MaxUploadSizeExceededException` → 413 `FILE_TOO_LARGE`; `FileRejectedException` → its status and code |
| `AccountPermissions` | `core.auth` | Changed (T-01) | + `ACCOUNT_BRANCHES`, `ACCOUNT_FILE_VIEW` with `@PermissionDef`; + `IMPLICIT_FULL` |
| `ImplicitGrants` | `common.security.token` | Changed (T-01) | `forStage(FULL)` adds the two codes (`ALL`) |
| `MyBranchesController` | `core.masters.api` | New | section 7 |
| `MyBranchesService` | `core.masters` | New | `List<BranchOption> forPermission(String code /* nullable */)` (rule 13) |
| `BranchRepository` | `core.masters.domain` | Changed (T-23) | + `findActiveForWorkspace(LoanType)` (exists in T-23), `findActiveByIdIn(Collection<Long>)` |
| `BranchOption` | `core.masters.api` | Reused (T-23) | `(id, code, name, regionId, branchType)` |

New dependency: `net.coobird:thumbnailator` (MIT; EXIF orientation and scaling, Assumption 3). JPEG writing with
quality uses `ImageIO` `ImageWriteParam`.

`application.yml` additions:

```yaml
spring.servlet.multipart: { max-file-size: 15MB, max-request-size: 40MB }
app.files:
  view-ttl: ${FILE_VIEW_TTL:PT5M}
  upload:
    max-image-input-bytes: ${FILE_MAX_IMAGE_INPUT_BYTES:15728640}
    max-image-stored-bytes: ${FILE_MAX_IMAGE_STORED_BYTES:1048576}
    max-pdf-bytes: ${FILE_MAX_PDF_BYTES:10485760}
    max-image-pixels: 50000000
    max-image-side-px: 2000
    fallback-image-side-px: 1400
```

Frontend, `frontend/src`

| Item | Path | Change |
|---|---|---|
| Filter bar | `shared/filters/FilterBar.tsx`, `FilterDrawer.tsx`, `fields/*.tsx`, `useFilterParams.ts`, `types.ts` | new (rule 15). `FilterField = {name, type: 'search'\|'select'\|'branch'\|'dateRange'\|'custom', labelKey, options?, multiple?, permission?, maxSpanDays?, render?}` |
| My branches | `shared/filters/useMyBranches.ts` | new: RTK Query `GET /api/me/branches?permission=` |
| Preview | `shared/files/DocumentPreviewDialog.tsx`, `useDocumentPreview.ts`, `PreviewProvider.tsx` | new (rule 16) |
| Upload | `shared/files/FileUploadField.tsx`, `limits.ts`, `preShrink.ts`, `types.ts` (`ExistingFile`, `FileViewLink`) | new (rule 20) |
| Upload helper | `shared/api/upload.ts` | new (rule 21) |
| Messages | `shared/feedback/NotifyProvider.tsx`, `useNotify.ts`, `ConfirmProvider.tsx`, `useConfirm.ts` | new (rules 17, 18); providers mounted in `app/App.tsx` |
| T-00 forbidden snackbar | `shared/api/client.ts` | changed: calls `notify.apiError` |
| Lint | `eslint.config.js` | + `no-alert: error` |
| Demo route (dev and e2e only) | `features/dev/SharedKitPage.tsx`, route `/app/dev/shared-kit` registered only when `import.meta.env.DEV` or `VITE_E2E=1` | new: hosts every piece with mocked data, for Playwright and for developers |
| i18n | `shared/i18n/en/shared.json` (filters, preview, upload, confirm, notify); `errors.json` + new codes | new keys (T-00 rule 19) |

## 7. Endpoints

| Method | Path | Action (`hasAuthority`) | Request | Response | Errors |
|---|---|---|---|---|---|
| GET | `/api/files/view` | `account.file.view` | `?key=&exp=&sig=` | 200 file bytes (rule 11) | 401; 403 `FORBIDDEN` (no FULL token), `FILE_LINK_INVALID`, `FILE_LINK_EXPIRED`; 404 `NOT_FOUND` |
| GET | `/api/me/branches` | `account.branches` | `?permission=` (optional, catalogue code) | 200 `BranchOption[]` | 400 `VALIDATION_FAILED` (bad code format); 401; 403 `FORBIDDEN` (caller lacks `permission`) |

Upload endpoints belong to the feature tickets; they call `FileUploadService.store` and return the feature's file
row. Errors those endpoints must pass through unchanged: 400 `FILE_EMPTY`, `FILE_TYPE_NOT_ALLOWED`,
`IMAGE_TOO_LARGE_DIMENSIONS`; 413 `FILE_TOO_LARGE`; 422 `IMAGE_NOT_COMPRESSIBLE`.

Acting user comes from the security context, never from the payload. `permission` only **narrows** what the caller
sees (T-03 rule 13); it is a catalogue code, not a scope.

## 8. Service logic

**`FileUploadService.store(category, file)`** (no transaction of its own):
1. `size = file.getSize()`; 0 → `FILE_EMPTY`.
2. Read the first 16 bytes; `FileTypeSniffer.sniff` → none → `FILE_TYPE_NOT_ALLOWED`.
3. PDF: `size > maxPdfBytes` → `FILE_TOO_LARGE`; else `FileStore.put(category, cleanName, "application/pdf",
   file.getInputStream(), size)`.
4. JPEG/PNG: `size > maxImageInputBytes` → `FILE_TOO_LARGE`; read width × height with an `ImageReader` on the
   header only; `> maxImagePixels` → `IMAGE_TOO_LARGE_DIMENSIONS`; `ImageCompressor.compress` (rule 3);
   `FileStore.put(category, cleanName, "image/jpeg", new ByteArrayInputStream(jpeg), jpeg.length)`.
   An image that cannot be decoded → `FILE_TYPE_NOT_ALLOWED`.
5. If `TransactionSynchronizationManager.isSynchronizationActive()` → register `afterCompletion(STATUS_ROLLED_BACK)`
   → `fileStore.delete(key)` (catch and log `key` only).
6. Log `file.stored key=… category=… in=… out=… ms=…`. Return `UploadedFile`.

**`FileLinks.issue(ref)`** — `@Transactional`:
1. `AuditLogService.record(new AuditEvent(ref.schema(), ref.table(), ref.rowId(), FILE_VIEW, null, null, null))`.
2. `uri = fileStore.viewLink(ref.storageKey(), viewTtl)`; `expiresAt = clock.now() + viewTtl`.
3. Return `FileViewLink(uri.toString(), ref.fileName(), ref.contentType(), expiresAt)`.

**`GET /api/files/view`** (`FileViewController`, no transaction):
1. Missing parameter or `!LinkSignature.verify(key, exp, sig)` → `FILE_LINK_INVALID`.
2. `exp < clock.epochSecond()` → `FILE_LINK_EXPIRED` (checked **after** the signature, so a forged link learns
   nothing).
3. Key must match T-00's key pattern and end in `.jpg|.png|.pdf`, else `NOT_FOUND`.
4. `fileStore.exists(key)` false → `NOT_FOUND`.
5. Stream `fileStore.get(key)` with the rule 11 headers (`StreamingResponseBody`).

**`MyBranchesService.forPermission(code)`** (read-only transaction):
1. `code == null` → `findActiveByIdIn(currentUser.branchIds())`.
2. `code` fails T-03's code regex → `FieldValidationException(permission, BAD_FORMAT)`.
3. `scope = currentUser.scopeOf(code)` empty → `ForbiddenException`.
4. `ALL` → `findActiveForWorkspace(currentUser.loanType())`; else `findActiveByIdIn(branchIds)` (empty set → empty
   list).
5. Map to `BranchOption`, sort by name, code.

## 9. Screens

| Item | Detail |
|---|---|
| Screen | No new business screen. Shared components under `frontend/src/shared/{filters,files,feedback}`; dev/e2e page `features/dev/SharedKitPage.tsx` |
| Route + required action | `/app/dev/shared-kit`: only in dev and e2e builds; requires `home.view` (T-00 placeholder) |
| Menu entry | None (not in the menu; reached by URL in dev/e2e) |
| Replaces legacy screens | None directly; replaces the nine `…FilterModal.jsx`, the per-screen preview dialogs, `imageCompressor.js`, `FileUploadBlock.jsx`, `AppUploadButton.jsx`, and `alert` usage as later tickets rebuild their screens |

Layout sketches (phone first):

- **Filter bar, phone**: `[🔍 Search…………] [Filters ②]` → bottom drawer: fields stacked, `[Clear] [Apply]`.
- **Filter bar, desktop**: `[🔍 Search] [Branch ▾] [Status ▾] [From – To] [Clear]` wrapping.
- **Preview**: title = file name, `n / m`; toolbar `[−] [+] [⟲] [⟳] [⬇] [✕]`; body image or PDF; `‹ ›` at the sides.
- **Upload field**: label; `[Upload]` (phone → Camera / Files sheet); thumbnail or PDF icon with name, size, `[Remove]`;
  error text under it.

## 10. Edge cases

- Phone photo 12 MB, 4000×3000, EXIF orientation 6 → stored ≤ 1 MB, 2000×1500 **portrait** (1500×2000), no EXIF.
- PNG screenshot with transparency, 300 KB → stored JPEG on white, `.jpg`, smaller or similar size.
- 12 MB "image" whose first bytes are `%PDF-` → treated as PDF → 413 (over 10 MB).
- Browser cannot decode the picked image (e.g. HEIC on desktop Chrome) → pre-shrink sends the original; the server
  answers `FILE_TYPE_NOT_ALLOWED` if it is not JPEG/PNG.
- File named `photo.jpg` that is HTML (`<html`) → `FILE_TYPE_NOT_ALLOWED`.
- JPEG header claiming 30000×30000 (900 MP) → `IMAGE_TOO_LARGE_DIMENSIONS` before decoding.
- Noisy 2000×2000 image that stays > 1 MB at 0.55 → 1400 px pass → if still > 1 MB → `IMAGE_NOT_COMPRESSIBLE`.
- Truncated JPEG (decoder fails) → `FILE_TYPE_NOT_ALLOWED`.
- Feature transaction rolls back after `store` → the stored file is deleted.
- Original name `../../etc/passwd` → `passwd.pdf` (after type check); name with only `???` → `file.jpg`.
- Signed link opened 5 min 1 s later → 403 `FILE_LINK_EXPIRED`; preview shows "Try again", which issues a new link
  (and a new audit row).
- Signed link with `key` changed → `FILE_LINK_INVALID`.
- Signed link opened by a user in token stage `WS` → 403 `FORBIDDEN`.
- `/api/me/branches?permission=x.view` when the user's only branch was deactivated → `[]`; the filter bar shows
  no branch field.
- Filter values in the URL that are no longer valid (branch id not in the list) → field shows empty; the list query
  still sends it and the server narrows (T-03 rule 13) → empty list, not an error.
- `dateRange` with from > to → field error, filter not applied.
- `confirm()` called twice at once → second promise rejects (developer error, console in dev only).
- Document list in preview with one item → no previous/next buttons.
- Thumbnails: not shown for stored files (every view is audited); the upload field shows a local thumbnail only for
  a file just picked.

## 11. Tests

**Backend unit**

| ID | Class/method | Given / When / Then |
|---|---|---|
| U1 | `FileTypeSnifferTest` | JPEG, PNG, PDF heads → type; GIF, HTML, ZIP, 3 bytes, empty → empty |
| U2 | `ImageCompressorTest` (synthetic images generated in the test) | 4000×3000 noise JPEG → ≤ 1 MB, longest side ≤ 2000; orientation-6 JPEG → output height > width; PNG with alpha → JPEG, corner pixel white; small 400×300 → not scaled up; output has no APP1/EXIF segment |
| U3 | `ImageCompressorTest` | incompressible image with `maxImageStoredBytes` set to 20 KB → `IMAGE_NOT_COMPRESSIBLE` |
| U4 | `FileNamesTest` | path parts, control chars, reserved chars removed; 300-char name → 200 + ext; ext replaced (`a.png`→`a.jpg`, `b.PDF`→`b.pdf`); blank → `file.<ext>` |
| U5 | `FileUploadServiceTest` (`LocalFileStore` on a temp dir) | PDF 4 MB → stored as is, `compressed=false`; PDF 6 MB → 413; empty → `FILE_EMPTY`; HTML named `.jpg` → `FILE_TYPE_NOT_ALLOWED`; huge header dims → `IMAGE_TOO_LARGE_DIMENSIONS`; JPEG 8 MB → `compressed=true`, `contentType=image/jpeg` |
| U6 | `FileUploadServiceTest` | inside a `TransactionTemplate` that rolls back → key no longer exists; that commits → key exists |
| U7 | `LinkSignatureTest` | sign/verify round trip; changed key/exp/sig → false |
| U8 | `ImplicitGrantsTest` (T-01, changed) | FULL → six account codes; WS → four; PWD → three |
| U9 | `AccountPermissionsTest` (T-01, changed) | `ImplicitGrants` codes = `AccountPermissions.IMPLICIT` ∪ `IMPLICIT_FULL` |

**Backend integration (Testcontainers)**: including a 403 per endpoint for a user without the action

| ID | Call | User/action | Expected |
|---|---|---|---|
| I1 | `FileLinks.issue` then `GET` the returned URL | FULL user | 200, bytes equal, headers per rule 11; one `audit_log` row `FILE_VIEW` with the ref's schema/table/row id and the user's id |
| I2 | `GET /api/files/view` with a changed `sig` | FULL user | 403 `FILE_LINK_INVALID` |
| I3 | `GET /api/files/view` after the clock moves 6 min | FULL user | 403 `FILE_LINK_EXPIRED` |
| I4 | `GET /api/files/view` signed link for a key that was deleted | FULL user | 404 |
| I5 | `GET /api/files/view` valid link | no token | 401 `UNAUTHENTICATED` |
| I6 | `GET /api/files/view` valid link | user without `account.file.view` (`@WithCurrentUser` stage WS) | 403 `FORBIDDEN` |
| I7 | `GET /api/me/branches?permission=t.list` | `t.list` scope ALL, workspace BUSINESS; branches: B1 BUSINESS, B2 BOTH, B3 GROUP, B4 BUSINESS inactive | `[B1, B2]` by name |
| I8 | same | `t.list` scope BRANCH, `branchIds={B1}` | `[B1]` |
| I9 | `GET /api/me/branches?permission=t.other` | user without `t.other` | 403 `FORBIDDEN` |
| I10 | `GET /api/me/branches?permission=Bad Code` | any FULL user | 400 `VALIDATION_FAILED` |
| I11 | `GET /api/me/branches` | user without `account.branches` | 403 |
| I12 | `POST` to a test-only multipart controller (`src/test`) calling `FileUploadService.store` with 20 MB body | FULL user | 413 `FILE_TOO_LARGE` problem body |
| I13 | `PermissionCatalogueConsistencyIT` (T-03 I2) and `PreAuthorizeRulesIT` (T-03 I3) | — | pass with the two new codes and two new controllers |

**Playwright (`frontend/e2e/T-25-shared-ui-files.spec.ts`)** — on `/app/dev/shared-kit`, API mocked with `page.route`

| ID | User | Steps | Expected |
|---|---|---|---|
| P1 | user, desktop | type "ra" in search | after debounce URL has `q=ra`, `page` removed; "Clear" visible; Clear → URL has no filters |
| P2 | user, desktop, `me/branches` mocked with 3 branches | pick branch 2, set date range | URL `branchId=2&from=…&to=…`; reload keeps the values |
| P3 | user, desktop | date from after to | field error shown, URL unchanged |
| P4 | user, phone viewport (390×844) | tap Filters, pick status, Apply | drawer closes, badge shows 1, URL has `status` |
| P5 | user, `me/branches` mocked with one branch and scope BRANCH | open page | branch field hidden |
| P6 | user | open preview with an image and a PDF (link endpoint and bytes mocked) | image shown; zoom + changes scale; rotate turns it; → shows PDF in an iframe; download saves with the given file name |
| P7 | user | preview with link mocked to return 403 `FILE_LINK_EXPIRED` then 200 | inline error, "Try again" → document shown; `getLink` called twice |
| P8 | user, phone viewport | preview a PDF | card with "Open" button, no iframe |
| P9 | user | trigger `notify.success`, then `notify.apiError` with requestId `…3f9a01bc` | success hides after 4 s; error shows i18n text and "Ref: 3f9a01bc", stays until closed |
| P10 | user | confirm with required reason | confirm disabled until reason typed; resolves `{confirmed: true, reason}` shown on the page; Esc resolves `{confirmed: false}` |
| P11 | user | upload field: pick a `.gif` | field error "type not allowed", no `onChange` |
| P12 | user | upload field: pick a 20 MB file | field error "too large" |
| P13 | user | upload field: pick a small JPEG | thumbnail, name and size shown; Remove clears it |
| P14 | user | `uploadFiles` to a mocked endpoint with a delayed response | progress bar reaches 100; mocked 413 `FILE_TOO_LARGE` → error snackbar with the i18n text |
| P15 | user | phone viewport, tap Upload | choice sheet with Camera and Files |
| P16 | user | upload field: pick a synthetic 4000×3000 PNG (generated in the test) | "Preparing…" shown; the file handed to `onChange` is `image/jpeg`, name ends `.jpg`, longest side 2500, smaller than the original |
| P17 | user | upload field: pick a 300 KB 800×600 JPEG | file handed to `onChange` is the original (not re-encoded) |

**Frontend unit (Vitest)**: `preShrink` decision rule (size/side thresholds, PDF skipped, larger result → original), `useFilterParams` (parse/serialise, page reset), `limits.ts` checks, `ConfirmProvider`
single-open rule.

**Manual** (only what can't be automated)

| ID | Steps | Expected |
|---|---|---|
| M1 | On an Android and an iPhone, Upload → Camera, take a portrait photo of a document, submit through the dev page to a dev upload endpoint (test controller in `dev` profile) | stored image upright, ≤ 1 MB, text readable at 100 % zoom |
| M2 | Open a PDF in preview on Android Chrome | "Open" shows the PDF in the system viewer |

## 12. Rollback

Code: revert the PR. DB: rollback SQL (Flyway has no automatic undo):

```sql
DELETE rp FROM sn_core.role_permission rp JOIN sn_core.permission p ON p.id = rp.permission_id
 WHERE p.code IN ('account.branches', 'account.file.view');
DELETE FROM sn_core.permission WHERE code IN ('account.branches', 'account.file.view');
DELETE FROM sn_core.flyway_schema_history WHERE version = '11';
```

Data impact: none. Files stored through `FileUploadService` stay in the store; they belong to feature rows, and no
feature uses this before T-33.

## 13. Docs to update (docs-sync)
- [x] `docs/base/database.md` — no change (no tables); note the two permission rows in the catalogue list if kept there
- [ ] `docs/base/api.md` — `/api/files/view`, `/api/me/branches`, the upload error codes
- [ ] `docs/base/screens.md` — shared components (filter bar, preview, upload field, notify/confirm)
- [ ] `docs/architecture.md` — "Files" row: upload checks and compression on the server; mark **Proposed** → built
- [ ] `docs/base/open-questions.md` — D2 answered (whatever the owner decides)
- [x] `docs/KNOWN_GAPS.md` — state/region cascade in the filter bar (added with the owner's answer, 2026-12-07)

## 14. Assumptions

1. **T-00 is built first.** This spec changes T-00 pieces (`ApiExceptionHandler`, `LocalFileStore`,
   `FileStoreProperties`, `client.ts`) and T-01 pieces (`ImplicitGrants`, `AccountPermissions`). Build waits for
   T-00, T-07, T-03, T-01 and T-23 to merge.
2. **Flyway V11**, after T-23's V10. Renumber at build time if the order changes.
3. **Thumbnailator** added as a backend dependency for EXIF orientation and scaling (small, MIT). Plain `ImageIO`
   writes the JPEG with a quality setting.
4. **Limits as the owner answered D2** (2026-12-07): JPEG/PNG/PDF only, images ≤ 1 MB stored (2000 px), PDF ≤ 10 MB,
   15 MB raw-image input.
5. **Signed link needs the login token too** (`account.file.view`), keeping CLAUDE.md rule 5 (every endpoint has an
   action) without a `permitAll` exception. The preview therefore fetches the bytes with the token and shows them
   from a blob URL.
6. **One audit row per opening**, written when the feature issues the link, not when the bytes are served (the
   serving endpoint has no table/row to name). Features must issue a link per opening, not per list row.
7. **The two account codes are implicit in stage FULL** (as T-01 rule 9 does for the four account codes), so no role
   needs them granted by hand.
8. **Upload endpoints stay in the features**; there is no generic `POST /api/files` (no orphan "uploaded but not
   attached" files, no clean-up job).
9. **No HEIC**: iOS Safari hands JPEG to a file input with `accept="image/*"`; a HEIC that still arrives is
   rejected as `FILE_TYPE_NOT_ALLOWED`.
10. **Dev/e2e demo page** `/app/dev/shared-kit` is the Playwright host, since no business screen uses the pieces yet.
11. **English strings only**; keys follow T-00 rule 19 so other languages are data.

## 15. Open questions

All answered by the owner on 2026-12-07:

| # | Question | Answer |
|---|---|---|
| 1 | D2: file types and sizes | **Larger PDFs**: JPEG, PNG, PDF; images ≤ 1 MB after server compression (2000 px longest side); 15 MB raw-image input; **PDF ≤ 10 MB** (rule 2) |
| 2 | Shrink in the browser too? | **Yes, now**: pre-shrink to 2500 px, JPEG 0.9, before upload; server still checks and compresses (rule 20) |
| 3 | State → region → branch cascade in the filter bar | **Not in T-25**: branch picker only; group screens add a `custom` field if needed (`KNOWN_GAPS.md`) |
| 4 | Signed link life | **5 minutes** (rule 9) |
| 5 | Audit on issue or on serve | **On issue**, as written (rule 9, Assumption 6) |
