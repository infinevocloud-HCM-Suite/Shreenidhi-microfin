# Test Report — T-29 (Part A: Private Azure Blob Storage)

## 2026-12-24 — Local verification before PR (Docker Desktop unavailable locally; CI verifies Testcontainers & Docker)

Scope: `T-29 Part A` on branch `feature/T-29-private-file-storage` (`BlobFileStore`, `FileStoreSupport`, conditional `LocalFileStore`, `FileStoreProperties`, `application.yml`, `containerapps.bicep`, `main.bicep`, `.env.example`, `docs/developer-setup.md`, `BlobFileStoreUnitTest`, `BlobFileStoreIntegrationTest`). Part B (`06-files` legacy copy) waits on `T-45 Part B` and `T-14`.

| Suite / Check | Result | Detail |
|---|---|---|
| Harness check (`node .claude/scripts/check-harness.js`) | PASS | `0 findings` |
| Backend unit + ArchUnit (`BlobFileStoreUnitTest`, `LocalFileStoreTest`, `FileNamesTest`, `FileUploadServiceTest`, `FileTypeSnifferTest`, `LinkSignatureTest`, `CustomerFileServiceTest`, `DevSharedKitControllerTest`, `ArchitectureTest`, `ProdStartupCheckTest`, `CorsConfigTest`, `RequestIdSpanAttributeTest`, `AppVersionFilterTest`) | PASS | `63 tests run, 0 failed, 0 errors, 0 skipped` |
| Bicep build & SARIF lint (`main.bicep` + all 14 `modules/*.bicep`, `main.bicepparam`) | PASS | `15/15` files clean (`0` errors, `0` warnings); `build-params` exit `0` |
| `infra/azure` security scan (emails, password literals, non-RBAC GUIDs) | PASS | `0` matches |
| Frontend lint / unit / build (`node .claude/scripts/run-tests.js --fe`) | PASS | Lint clean, `48/48` Vitest tests passed, Vite build `9.20s` |
| Playwright (`e2e/T-33-business-customers.spec.ts`) | PASS | `4 passed (1.3m)` |
| `BlobFileStoreIntegrationTest` (`I1`–`I5`, Testcontainers Azurite + MySQL) & full `./mvnw -B verify` | PENDING CI | Docker Desktop stopped locally (`//./pipe/dockerDesktopLinuxEngine` not found); verified via GitHub Actions `pr-checks.yml` on PR |
| Docker image build & `prod` readiness smoke check | PENDING CI | Verified via GitHub Actions `pr-checks.yml` `docker-image` job |

# Test Report — T-29 (Part B: copy of legacy files, `06-files`)

## 2026-12-29 — Owner review of PR #128 (`feature/T-29-part-b-files`, built on the T-14 Part 2 branch)

Scope: `FileMigrationCoordinator`, `FileMigrationRunner`, `MigrationFileSupport`, `MigrationFileProperties`,
`BusinessFileCopySupport` / `BusinessFileMigrationService`, `GroupFileCopySupport` / `GroupFileMigrationService`,
`tools/migration` step `06-files`, `lib/file-compare.js`, `02-preflight` and `05-compare` file parts, developer docs.
Synthetic fixtures only (loopback HTTP server, made-up bytes).

| Suite / Check | Result | Detail |
|---|---|---|
| PR #128 CI before review | FAIL (backend) | 695 run, 1 error: `FileMigrationIntegrationTest` line 220, `Boolean` cast on `customer_file.active` (TINYINT(1)); other 7 jobs green |
| Reviewer agent (spec rules 9-19, §8, CLAUDE.md) | 3 BLOCKING, 9 WARNINGS | all fixed in the review session, see below |
| `BusinessFileTypeUnitTest`, `GroupFileTypeUnitTest` | see CI | shop map: unknown or blank type now `null` (skip and list, rule 15) |
| `FileMigrationIntegrationTest` (I6-I10, rule 13, rule 14, rule 17, §8 rollback) | see CI | per-row assertions (type, size, SHA-256, `applies_to`, `guarantor_id`, `nominee_id`), new skip cases `EMPTY_FILE`, `MISSING_APPLICATION`, `UNKNOWN_FILE_TYPE`, owners stay migrated, user-removed file untouched by rule 13, no second GET on a second run |
| `tools/migration` `npm test` (`files-migration.test.js`, `migration.test.js` T-29 case with a live DB) | see CI (`migration-tooling`) | rule 12 map mirrored in `file-compare.js`, `loan_documents` fixture uses the legacy `be-gl` column names |

Fixed at review: rule 13 limited to migrated rows and never re-activates (`BusinessFileCopySupport`), 3 tries
(`max-retries` 2), unknown shop type skipped, POSIX `mvnw` profile property restored (`java-runner.js`),
rehearsal store under `tools/migration/work/files` cleared by `01-restore` (rule 18), `05-compare` counts per
table and type with migrated-only target counts (rule 19), test names follow the spec IDs, docs paragraph.

## 2026-12-30 — Second owner review of PR #128 (`/review`, reviewer agent: 0 BLOCKING, 8 WARNINGS)

Fixed in the session: `origin/develop` merged into the branch (T-14 review commits); `--step all` now runs
`06-files` (before `05-compare`, spec rule 10 note); rule 13 (newest active) runs on every run, not only when the
run copied a file; `--file-sample-limit 0` refused (Java defaulted it to 50); member / nominee type map is the
exact rule-12 table and an unknown type is skipped and listed as `UNKNOWN_FILE_TYPE` (was folded into `OTHER`);
business map trimmed to the legacy `FileType` values; `loan_documents` compare count no longer subtracts
member / nominee prerequisite skips; `removed_at` of an older legacy file is the run time, not its upload time.
Left as is: downloads are spooled through the OS temp folder and deleted in `finally` (noted, low risk).

| Suite / Check | Result | Detail |
|---|---|---|
| Backend `./mvnw verify` (Testcontainers) | see below | |
| `tools/migration` `npm test` | see below | |
