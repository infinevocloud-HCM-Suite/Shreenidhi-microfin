# T-25 Test Report

**Branch:** `feature/T-25-shared-ui-files` (merged with `origin/develop` @ `38ff13e`)  
**Spec:** `docs/features/T-25-shared-ui-files/spec.md`  
**Date:** 2026-12-15

## Test Results

| Suite | Command | Result | Detail |
|---|---|---|---|
| Backend full (`clean verify`) | `./mvnw -B -o -Daether.syncContext.named.factory=noop clean verify` (with `JDK_JAVA_OPTIONS=-Dspring.test.context.cache.maxSize=2` for 3.7 GB local Docker Desktop) | PASS | **327 tests run, 0 failures, 0 errors, 0 skipped** (`ArchitectureTest` 21/21, `FileViewAndLinksIntegrationTest` 6/6, `MyBranchesIntegrationTest` 5/5, `FileUploadMultipartIntegrationTest` 1/1, `AuthIntegrationTest`, `EndpointSecurityTest` 2/2, unit `U1`–`U9`, all existing suites) |
| Frontend lint | `node .claude/scripts/run-tests.js --fe` | PASS | `eslint .` clean (0 errors/warnings; `no-alert: error` enabled) |
| Frontend unit (Vitest) | `node .claude/scripts/run-tests.js --fe` | PASS | **15 test files, 41 tests passed** (includes `preShrink` thresholds & larger-result fallback, `limits`, `useFilterParams`, `ConfirmProvider` single-open, `client.ts` Blob 403 & popup opt-out, `upload.ts` progress) |
| Frontend build | `node .claude/scripts/run-tests.js --fe` | PASS | `tsc -b && vite build` clean (`VITE_API_BASE_URL=http://localhost:8080/api`) |
| Playwright E2E | `npx playwright test --reporter=list` | PASS | **97 passed (0 failed)** across Chromium (`T-25` `P1`–`P17` + `P7b` + all existing specs `T-00`..`T-32`) |
| Harness check | `node .claude/scripts/check-harness.js --base origin/develop` | PASS | **0 findings** |

## Review Fixes Addressed (`ca1d262` → current)

1. `FileViewAndLinksIntegrationTest`: split `I1`–`I6` into 6 separate test methods; fixed MockMvc double URL-encoding via `URI.create(link.url())`; permitted `DispatcherType.ASYNC` in `SecurityConfig` so `StreamingResponseBody` completes; removed custom `MutableClockConfig` so the shared base Testcontainers context is reused (`0` extra containers).
2. `MyBranchesIntegrationTest`: split `I7`–`I11` into 5 separate test methods; seeded an active user login + evicted `SessionGuard`.
3. `FileUploadMultipartIntegrationTest` (`I12`): seeded an active user login (fixing `401` from `CachedSessionGuard`), set `server.tomcat.max-swallow-size: 45MB` matching `max-request-size: 40MB` so Tomcat delivers `413 FILE_TOO_LARGE`, set `hikari.maximum-pool-size=2`, and added `@DirtiesContext(AFTER_CLASS)`.
4. `AuthIntegrationTest:292` & `EndpointSecurityTest:143`: updated expected `FULL` implicit actions list (7 codes) and exempted `/api/files/view` for `FILE_LINK_INVALID` when called unsigned.
5. `FileUploadService`: sniffed first 16 bytes from `BufferedInputStream` (never calls `MultipartFile.getBytes()`), stored PDFs directly from `InputStream`, renamed re-encoded image `cleanName` to `.jpg` (`U5` asserted), and deleted stored files strictly on `STATUS_ROLLED_BACK`.
6. `FileViewController`: accepts `String exp` so non-numeric `exp` returns `403 FILE_LINK_INVALID` rather than `400`.
7. `client.ts` + `DocumentPreviewDialog.tsx` + `SharedKitPage.tsx`: added async `Blob` JSON error decoding (`await data.text()`) and per-request `suppressForbiddenNotification` opt-out used by preview link/file requests; added `P7b` Playwright test asserting inline `Document link has expired.` with 0 snackbars.
8. `DateRangeField.tsx`: passes and renders caller `labelKey` (plus optional `fromLabelKey` / `toLabelKey`) through `FilterBar` / `FilterDrawer`.
9. `upload.ts` + `P4` + `P9` + `P14` + `P16` + `preShrink.test.ts`: removed unconditional `onProgress(100)` fallback; `P14` exercises real `ProgressEvent` on `xhr.upload` + `upload.test.ts` unit test; asserted drawer closed in `P4`, 4s vs 6s distinction & close in `P9`, `"Preparing…"` in `P16`, and larger-output `preShrink` fallback in Vitest.
10. `docs/developer-setup.md`: documented `FILE_VIEW_TTL`, `FILE_MAX_IMAGE_INPUT_BYTES`, `FILE_MAX_IMAGE_STORED_BYTES`, and `FILE_MAX_PDF_BYTES`.

## Deliberate Differences from Spec

- **Migration number & `sort_order`:** Migration kept as `V15__T-25_account_branches_file_view.sql` (owner will confirm final number at merge; `origin/develop` holds `V1`–`V14`), with `sort_order` `805, 806` (`T-06` took `804`).
- **`ImageCompressor.CompressedImage.quality`:** Uses `BigDecimal` (`0.85`, `0.75`, `0.65`, `0.55`) instead of `float` to satisfy `ArchitectureTest.noFloatingPointFields`.
- **`LocationOptions.BranchOption`:** `MyBranchesService` reuses the existing `LocationOptions.BranchOption(id, code, name, regionId, branchType)` record from `T-23`.
- **`SecurityConfig` & Tomcat swallow size:** `SecurityConfig` permits `DispatcherType.ASYNC` for `StreamingResponseBody`, and `application.yml` sets `server.tomcat.max-swallow-size: 45MB` alongside `max-request-size: 40MB` so Tomcat returns `413` instead of dropping the connection on 20 MB uploads.
- **`FilterField` optional `fromLabelKey` / `toLabelKey`:** Added alongside `labelKey` on `DateRangeField` so callers can customize both labels cleanly.
- **Manual checks (`M1`, `M2`):** Real-device camera orientation upload and Android Chrome PDF `"Open"` tab remain manual verification items on mobile hardware.
