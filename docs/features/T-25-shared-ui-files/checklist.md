# T-25 Spec Checklist

| item | spec line | code file:line | test file:line | done |
|---|---|---|---|---|
| **Rule 1:** Allowed types sniffed from first 16 bytes only (`JPEG` `FF D8 FF`, `PNG` `89 50 4E 47 0D 0A 1A 0A`, `PDF` `%PDF-`); empty → `400 FILE_EMPTY`; other → `400 FILE_TYPE_NOT_ALLOWED` | spec §2 L55–57, §8 L320–321 | | | |
| **Rule 2:** Size limits (`app.files.upload.*`): image ≤ 15 MB (`413 FILE_TOO_LARGE`), stored ≤ 1 MB, PDF ≤ 10 MB (`413 FILE_TOO_LARGE`, no recompress), pixels ≤ 50 MP before decode (`400 IMAGE_TOO_LARGE_DIMENSIONS`); Spring multipart `15MB`/`40MB` → `413 FILE_TOO_LARGE` in `ApiExceptionHandler` | spec §2 L58–66, §6 L261–262, L276–286 | | | |
| **Rule 3:** Re-encode every image as JPEG (`.jpg`, `image/jpeg`): EXIF orientation upright, PNG alpha on white, max side 2000 px (never scale up), quality `0.85 → 0.75 → 0.65 → 0.55` to ≤ 1 MB, fallback 1400 px (`0.75 → 0.65 → 0.55`), else `422 IMAGE_NOT_COMPRESSIBLE`; strip EXIF/metadata | spec §2 L67–75, §8 L324–327 | | | |
| **Rule 4:** PDFs stored as received after type and size check (encrypted `/Encrypt` PDF accepted, not opened/parsed) | spec §2 L76–77, §8 L322–323 | | | |
| **Rule 5:** Clean original name for caller metadata only: strip path, control chars & `<>:"/\|?*`, trim, ≤ 200 chars, empty → `file`, replace ext to match stored type | spec §2 L78–80 | | | |
| **Rule 6:** Stored via `FileStore.put` with caller's `FileCategory`; server-made key; `UploadedFile` metadata returned | spec §2 L81, §6 L254 | | | |
| **Rule 7:** No orphan files on rollback: register `afterCompletion(STATUS_ROLLED_BACK)` → `fileStore.delete(key)` when transaction synchronization is active (catch & log key only) | spec §2 L82–84, §8 L328–329 | | | |
| **Rule 8:** Safe logging: logs carry key, category, sizes, duration (`file.stored key=... category=... in=... out=... ms=...`), never original name or file content | spec §2 L85, §8 L330 | | | |
| **Rule 9:** `FileLinks.issue(FileRef)` (`@Transactional`): records one `sn_core.audit_log` row with action `FILE_VIEW` (ref schema, table, rowId) and returns `FileViewLink(url, fileName, contentType, expiresAt)` using `app.files.view-ttl` (default `PT5M`) | spec §2 L89–93, §6 L255–257, §8 L332–335 | | | |
| **Rule 10 & 12:** `GET /api/files/view?key=&exp=&sig=` (`@PreAuthorize("hasAuthority('account.file.view')")`): constant-time `LinkSignature.verify` first → `403 FILE_LINK_INVALID`, expired (`exp < epochSecond`) → `403 FILE_LINK_EXPIRED`, invalid T-00 key or non-`.jpg/.png/.pdf` ext → `404 NOT_FOUND`, missing file → `404 NOT_FOUND` | spec §2 L94–97, L101–103, §6 L258–260, §7 L307, §8 L337–343 | | | |
| **Rule 11:** Serve headers & streaming: `Content-Type` (`image/jpeg`, `image/png`, `application/pdf`), `Content-Disposition: inline`, `X-Content-Type-Options: nosniff`, `Cache-Control: no-store`, `Content-Length` (via `FileStore.size`), streamed via `StreamingResponseBody`; no extra audit row | spec §2 L98–100, §6 L260, §8 L343 | | | |
| **Rule 13:** `GET /api/me/branches?permission=` (`@PreAuthorize("hasAuthority('account.branches')")`): null → `currentUser.branchIds()` active; invalid format → `400 VALIDATION_FAILED`; caller lacks `permission` → `403 FORBIDDEN`; `ALL` → active workspace/BOTH branches (`findActiveForWorkspace`); `BRANCH`/`OWN` → active in `currentUser.branchIds()`; sorted by name then code | spec §2 L107–111, §6 L265–268, §7 L308, §8 L345–351 | | | |
| **Rule 14:** Two implicit `FULL`-only codes in `AccountPermissions` (`ACCOUNT_BRANCHES`, `ACCOUNT_FILE_VIEW`, `IMPLICIT_FULL`) and `ImplicitGrants.forStage(FULL)` + `V15` migration + `ADMIN` grants *(sortOrder 805/806 since T-06 took 804)* | spec §2 L112–115, §5 L226–234, §6 L263–264 | | | |
| **Migration (`V15`):** `V15__T-25_account_branches_file_view.sql` inserts `account.branches` & `account.file.view` (`API`, parent `account.view`, `BOTH`) and grants to `ADMIN` `ALL` *(renumbered V11→V15 after V12–V14 on develop)* | spec §5 L218–234, §14 L490 | | | |
| **Dependency:** `net.coobird:thumbnailator` added to `backend/pom.xml`; `application.yml` `spring.servlet.multipart` (`15MB`/`40MB`) and `app.files.*` config | spec §6 L270–286, §14 L491 | | | |
| **Rule 15 (FE FilterBar):** `shared/filters/` (`FilterBar`, `FilterDrawer`, `fields/*`, `useFilterParams`, `useMyBranches`, `types.ts`): `search` (400 ms debounce, min 2 chars or empty), `select`, `branch` (hidden if 1 branch and scope ≠ ALL), `dateRange` (`dd-MM-yyyy`, from ≤ to error, optional `maxSpanDays`), `custom`; URL sync resets `page`; desktop row + Clear; phone drawer + Filters badge + Apply/Clear; i18n keys | spec §2 L119–129, §6 L292–293 | | | |
| **Rule 16 (FE Preview):** `shared/files/` (`DocumentPreviewDialog`, `useDocumentPreview`, `PreviewProvider`): calls `getLink()` per view, fetches `/api/…` as blob via `apiClient` or uses absolute URL directly, image zoom 25%–400% + rotate 90°, PDF iframe (desktop) / Open card (phone), download `fileName`, prev/next + keyboard `←`/`→`/`Esc`, full-screen mobile, inline error + Try again, object URL cleanup | spec §2 L130–142, §6 L294 | | | |
| **Rule 17 (FE Notify):** `NotifyProvider` + `useNotify()` (`success|info|warning|error|apiError`): single queued snackbar, bottom-center phone / bottom-left desktop, 4s / 6s / sticky error, last 8 chars `Ref: <8>` for `ApiError`, T-00 `client.ts` 403 snackbar routed through it | spec §2 L143–147, §6 L297–298 | | | |
| **Rule 18 & 19 (FE Confirm & ESLint):** `ConfirmProvider` + `useConfirm()` (destructive red confirm, optional `reason` with `required` & `maxLength` default 500, Esc/backdrop cancel, reject if second open); `no-alert: error` in `frontend/eslint.config.js` | spec §2 L148–153, §6 L297, L299 | | | |
| **Rule 20 & 21 (FE Upload & Helper & Demo):** `FileUploadField` + `limits.ts` + `preShrink.ts` (phone Camera/Files vs desktop Files, client type & limit checks, local preview + Remove, `ExistingFile` click opens preview, >2 MB or >2500 px pre-shrink JPEG 0.9 / white canvas / "Preparing…"); `uploadFiles` in `shared/api/upload.ts`; `SharedKitPage.tsx` at `/app/dev/shared-kit` (DEV or `VITE_E2E=1`); `shared.json` + `errors.json` i18n keys | spec §2 L154–172, §6 L295–301, §9 L357–359 | | | |
| **U1:** `FileTypeSnifferTest` — JPEG, PNG, PDF heads → type; GIF, HTML, ZIP, 3 bytes, empty → empty | spec §11 L403 | | | |
| **U2:** `ImageCompressorTest` — 4000×3000 noise → ≤ 1 MB & ≤ 2000 px; orientation-6 → portrait (`height > width`); PNG alpha → white corner JPEG; 400×300 → not upscaled; no APP1/EXIF segment | spec §11 L404 | | | |
| **U3:** `ImageCompressorTest` — incompressible image with `maxImageStoredBytes = 20 KB` → `IMAGE_NOT_COMPRESSIBLE` | spec §11 L405 | | | |
| **U4:** `FileNamesTest` — strip path/control/reserved, cut 300 chars to 200 + ext, replace ext (`a.png→a.jpg`, `b.PDF→b.pdf`), blank → `file.<ext>` | spec §11 L406 | | | |
| **U5:** `FileUploadServiceTest` — PDF 4 MB stored (`compressed=false`); PDF 11 MB (over 10 MB limit) → `413`; empty → `FILE_EMPTY`; HTML `.jpg` → `FILE_TYPE_NOT_ALLOWED`; huge pixels → `IMAGE_TOO_LARGE_DIMENSIONS`; JPEG 8 MB → `compressed=true`, `image/jpeg` | spec §11 L407 | | | |
| **U6:** `FileUploadServiceTest` — `TransactionTemplate` rollback → key deleted; commit → key exists | spec §11 L408 | | | |
| **U7:** `LinkSignatureTest` — sign/verify round trip; tampered key/exp/sig → false | spec §11 L409 | | | |
| **U8:** `ImplicitGrantsTest` — `FULL` → 7 account codes *(incl. `account.menu.view` from T-06)*; `WS` → 4; `PWD` → 3 | spec §11 L410 | | | |
| **U9:** `AccountPermissionsTest` — `ImplicitGrants.FULL_CODES` = `IMPLICIT` ∪ `IMPLICIT_FULL` | spec §11 L411 | | | |
| **I1:** `FileLinks.issue` + `GET /api/files/view` — FULL user → 200, bytes match, rule 11 headers, 1 `audit_log` row `FILE_VIEW` with ref schema/table/rowId & userId | spec §11 L417 | | | |
| **I2:** `GET /api/files/view` with tampered `sig` → `403 FILE_LINK_INVALID` | spec §11 L418 | | | |
| **I3:** `GET /api/files/view` after clock +6 min → `403 FILE_LINK_EXPIRED` | spec §11 L419 | | | |
| **I4:** `GET /api/files/view` valid link for deleted key → `404` | spec §11 L420 | | | |
| **I5:** `GET /api/files/view` valid link, no token → `401 UNAUTHENTICATED` | spec §11 L421 | | | |
| **I6:** `GET /api/files/view` valid link, `WS` stage user (no `account.file.view`) → `403 FORBIDDEN` | spec §11 L422 | | | |
| **I7:** `GET /api/me/branches?permission=t.list` — `ALL` scope, `BUSINESS` workspace (`B1 BUSINESS`, `B2 BOTH`, `B3 GROUP`, `B4 BUSINESS inactive`) → `[B1, B2]` sorted by name | spec §11 L423 | | | |
| **I8:** `GET /api/me/branches?permission=t.list` — `BRANCH` scope, `branchIds={B1}` → `[B1]` | spec §11 L424 | | | |
| **I9:** `GET /api/me/branches?permission=t.other` — caller without `t.other` → `403 FORBIDDEN` | spec §11 L425 | | | |
| **I10:** `GET /api/me/branches?permission=Bad Code` → `400 VALIDATION_FAILED` | spec §11 L426 | | | |
| **I11:** `GET /api/me/branches` without `account.branches` (stage `WS`) → `403 FORBIDDEN` | spec §11 L427 | | | |
| **I12:** `POST` to test multipart controller with 20 MB body → `413 FILE_TOO_LARGE` problem body | spec §11 L428 | | | |
| **I13:** `PermissionCatalogueConsistencyIT` & `PreAuthorizeRulesIT` pass with new codes & controllers | spec §11 L429 | | | |
| **P1:** Desktop `FilterBar` search `"ra"` → debounce URL `q=ra`, `page` removed; Clear visible → clears URL | spec §11 L435 | | | |
| **P2:** Desktop `FilterBar` pick branch 2 + date range → URL `branchId=2&from=…&to=…`; reload keeps values | spec §11 L436 | | | |
| **P3:** Desktop `FilterBar` `from > to` → field error shown, URL unchanged | spec §11 L437 | | | |
| **P4:** Phone (390×844) tap Filters, pick status, Apply → drawer closes, badge `1`, URL has `status` | spec §11 L438 | | | |
| **P5:** `me/branches` 1 branch + `BRANCH` scope → branch field hidden | spec §11 L439 | | | |
| **P6:** Preview image & PDF → image shown, zoom+ scales, rotate turns, `→` shows PDF `<iframe>`, download uses `fileName` | spec §11 L440 | | | |
| **P7:** Preview link 403 `FILE_LINK_EXPIRED` then 200 → inline error, "Try again" loads document, `getLink` called twice | spec §11 L441 | | | |
| **P8:** Phone PDF preview → card with "Open" button, no `<iframe>` | spec §11 L442 | | | |
| **P9:** `notify.success` hides after 4 s; `notify.apiError` with `…3f9a01bc` shows i18n text + `"Ref: 3f9a01bc"`, stays until closed | spec §11 L443 | | | |
| **P10:** `confirm` required reason → button disabled until typed, resolves `{confirmed: true, reason}`; `Esc` resolves `{confirmed: false}` | spec §11 L444 | | | |
| **P11:** Upload `.gif` → field error "type not allowed", no `onChange` | spec §11 L445 | | | |
| **P12:** Upload 20 MB file → field error "too large" | spec §11 L446 | | | |
| **P13:** Upload small JPEG → thumbnail, name, size shown; Remove clears | spec §11 L447 | | | |
| **P14:** `uploadFiles` delayed response → progress 100; 413 `FILE_TOO_LARGE` → error snackbar i18n text | spec §11 L448 | | | |
| **P15:** Phone tap Upload → choice sheet with Camera & Files | spec §11 L449 | | | |
| **P16:** Upload synthetic 4000×3000 PNG → `"Preparing…"` shown, `onChange` receives `image/jpeg` `.jpg`, longest side 2500, smaller than original | spec §11 L450 | | | |
| **P17:** Upload 300 KB 800×600 JPEG → `onChange` receives original unmodified | spec §11 L451 | | | |
| **FE Unit (Vitest):** `preShrink` decision rule, `useFilterParams` parse/serialise & page reset, `limits.ts` checks, `ConfirmProvider` single-open rule | spec §11 L453–454 | | | |
| **Manual M1 & M2:** Device camera upright upload & Android Chrome PDF "Open" *(manual steps documented for owner/QA, cannot automate)* | spec §11 L460–461 | — | — | manual |
