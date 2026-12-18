# T-25 Test Report

**Branch:** `feature/T-25-shared-ui-files` (merged with `origin/develop` @ `7ccf8fd`)  
**Spec:** `docs/features/T-25-shared-ui-files/spec.md`  
**Date:** 2026-12-16

## Owner review run (2026-12-16, after `develop` @ `07ea5a4` merged in and the review fixes)

| Suite | Result | Detail |
|---|---|---|
| Backend full (`clean` then `verify`, `JDK_JAVA_OPTIONS=-Dspring.test.context.cache.maxSize=2`) | PASS after one test fix | 393 tests: 392 passed, 1 error in `DevSharedKitControllerTest` (expired dev link now signed for the logged-in user; the unit test had no security context). Test fixed; that class plus `MyBranchesIntegrationTest`, `FileViewAndLinksIntegrationTest`, `ArchitectureTest` re-run green |
| Frontend lint, typecheck, build | PASS | clean |
| Vitest | PASS | 16 files, 45 tests |
| Playwright | PASS | full run 113 passed; T-25 file re-run after P3b/P5c tightening: 24 passed |
| Harness check (`--base origin/develop`) | PASS | 0 findings |

Developer run before the owner review:
## Test Results

| Suite | Command | Result | Detail |
|---|---|---|---|
| Backend full (`clean verify`) | `./mvnw -B -o -Daether.syncContext.named.factory=noop clean verify` (with `JDK_JAVA_OPTIONS=-Dspring.test.context.cache.maxSize=2` for 3.7 GB local Docker Desktop) | PASS | **355 tests run, 0 failures, 0 errors, 0 skipped** (`ArchitectureTest` 23/23, `MyBranchesIntegrationTest` 6/6 incl. `i8b` non-branch-scoped check, `DataScopesTest`, `DevSharedKitControllerTest` 2/2, `FileViewAndLinksIntegrationTest` 6/6, `FileUploadMultipartIntegrationTest` 1/1, `AuthIntegrationTest`, `EndpointSecurityTest`, `PreAuthorizeRulesTest`, `PermissionCatalogueConsistencyTest`, all existing suites incl. `T-10`) |
| Frontend lint | `npm run lint` | PASS | `eslint .` clean (**0 errors, 0 warnings**; `no-alert: error` enabled) |
| Frontend unit (Vitest) | `npm test` | PASS | **16 test files, 43 tests passed** (incl. `useMyBranches.test.ts` RTK Query caching/error/auth-reset & `shouldHideBranchField` visibility checks, `preShrink`, `limits`, `useFilterParams`, `ConfirmProvider`, `client.ts`, `upload.ts`) |
| Frontend build | `VITE_API_BASE_URL=http://localhost:8080/api npm run build` | PASS | `tsc -b && vite build` clean |
| Playwright E2E | `npx playwright test --reporter=list` | PASS | **107 passed (0 failed)** across Chromium (`T-25` `P1`–`P17` + `P5b`, `P5c`, `P5d`, `P7b`, plus all existing specs `T-00`..`T-32` incl. `T-10`) |
| Harness check | `node .claude/scripts/check-harness.js --base origin/develop` | PASS | **0 findings** |

## Rework Items Addressed (`008983c` → current)

1. **Branch scope on `/api/me/branches` (`MyBranchesService` + `DataScopes`):** Added `DataScopes.isBranchScoped(code)` reading `@PermissionDef.scopeApplies`. When a permission code is not branch-scoped (e.g. `account.view`, `role.view`), `MyBranchesService.forPermission` returns `DataScope.BRANCH` with only `currentUser.branchIds()`, never `ALL`. Covered by `MyBranchesIntegrationTest.i8bNonBranchScopedPermissionReturnsAssignedBranchesEvenWhenGrantedAll` and `DataScopesTest`.
2. **Branch field hide rule (`BranchField` + `MyBranchesResponse`):** Changed `GET /api/me/branches` to return `{ scope, branches }` (`MyBranchesResponse`). Updated `BranchField` (`shouldHideBranchField` in `branchVisibility.ts`) to hide only when `branches.length === 1 && scope !== 'ALL'`. Added Playwright cases `P5` (`1` branch + `BRANCH` → hidden), `P5b` (`1` branch + `ALL` → visible), and `P5c` (`0` branches → visible).
3. **`useMyBranches` via RTK Query:** Added Axios-backed `baseApi.ts`, wired `baseApi.reducer` + `baseApi.middleware` + auth-change cache reset into `store.ts`, replaced the `useEffect` in `useMyBranches.ts` with `baseApi.injectEndpoints` (`useGetMyBranchesQuery`), and surfaced errors via `notify.apiError(error)` instead of returning an empty list silently (`P5d`, `useMyBranches.test.ts`). Also updated `penaltiesApi.waive` to pass `suppressForbiddenNotification: true` so `WaiveDialog` inline 403 handling does not queue a sticky global 403 snackbar ahead of the waive success toast (`T-10`).
4. **Dev-only endpoints (`DevSharedKitController`):** Added `@Profile("dev")` `DevSharedKitController` (`@PreAuthorize("hasAuthority('home.view')")`) exposing `GET /api/dev/links/{id}` (`1`, `2`, `expired`) and `POST /api/dev/upload` backed by `FileLinks`, `FileStore`, `LinkSignature`, and `FileUploadService`, plus `DevSharedKitControllerTest`. Switched `SharedKitPage` branch filter field permission to catalogue code `user.view` so `/app/dev/shared-kit` loads cleanly in live dev mode.
5. **Develop merge & `V16` migration:** Merged `origin/develop` (`7ccf8fd`, resolving `docs/tracker.md`) and renamed `V15__T-25_account_branches_file_view.sql` to `V16__T-25_account_branches_file_view.sql` (since `T-10` took `V15`).

## Deliberate Differences from Spec

- **Migration number & `sort_order`:** Renumbered to `V17__T-25_account_branches_file_view.sql` (`origin/develop` holds `V1`–`V16`; T-10 took V15, T-36 took V16), with `sort_order` `805, 806` (`T-06` took `804`).
- **`GET /api/me/branches` response & non-branch-scoped permission guard:** Returns `{ scope, branches }` (`MyBranchesResponse`) instead of a bare array so `BranchField` knows `scope`, and restricts non-branch-scoped permissions (`scopeApplies = false`) to `BRANCH` + `currentUser.branchIds()` (spec §2 rule 13, §7, §8 updated in the owner review, §16).
- **`DevSharedKitController` (`@Profile("dev")`):** Added `GET /api/dev/links/{id}` and `POST /api/dev/upload` (`home.view`) to back `/app/dev/shared-kit` and manual `M1`/`M2` checks in `dev` profile.
- **`ImageCompressor.CompressedImage.quality`:** Uses `BigDecimal` (`0.85`, `0.75`, `0.65`, `0.55`) instead of `float` to satisfy `ArchitectureTest.noFloatingPointFields`.
- **`LocationOptions.BranchOption`:** `MyBranchesService` reuses the existing `LocationOptions.BranchOption(id, code, name, regionId, branchType)` record from `T-23`.
- **`SecurityConfig` & Tomcat swallow size:** (superseded in the owner review: `AccessTokenFilter` now authenticates the ASYNC dispatch and the `permitAll` is gone, spec §16) and `application.yml` sets `server.tomcat.max-swallow-size: 45MB` alongside `max-request-size: 40MB` so Tomcat returns `413` instead of dropping the connection on 20 MB uploads.
- **`FilterField` optional `fromLabelKey` / `toLabelKey`:** Added alongside `labelKey` on `DateRangeField` so callers can customize both labels cleanly.
- **Manual checks (`M1`, `M2`):** Real-device camera orientation upload and Android Chrome PDF `"Open"` tab remain manual verification items on mobile hardware.
