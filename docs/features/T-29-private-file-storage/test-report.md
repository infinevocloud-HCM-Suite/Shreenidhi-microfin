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
