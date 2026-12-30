# T-53 — Group Centre Collection Sheet Test Report

Branch: `feature/T-53-centre-collection-sheet`
Date: `2026-12-30`

## Results

| Layer | Command / Suite | Result |
|---|---|---|
| Harness | `node .claude/scripts/check-harness.js` | PASS (0 findings) |
| Backend compile & ArchUnit | `./mvnw -o test "-Dtest=ArchitectureTest,PermissionCatalogueScannerTest,AccountPermissionsTest,LocationPermissionsTest,GroupLoanOwnershipUnitTest,CentreCollectionFilterUnitTest"` | PASS (40/40: ArchitectureTest 31/31, Permission scanners 4/4, GroupLoanOwnershipUnitTest 3/3, CentreCollectionFilterUnitTest 2/2) |
| Backend integration (Testcontainers) | `CentreCollectionControllerIntegrationTest` (`I1–I9`), `PermissionCatalogueConsistencyTest`, `EndpointSecurityTest`, `MenuSeedIntegrationTest` | **Compiled (`test-compile` up to date); NOT executed locally** — Docker Desktop daemon (`dockerDesktopLinuxEngine`) is not running on this Windows machine; awaits Docker / GitHub Actions `pr-checks.yml` |
| Frontend lint | `npm run lint` (`eslint .`) | PASS (0 errors, 0 warnings) |
| Frontend unit (Vitest) | `npx vitest run` | PASS (21 files, 60/60 tests — incl. `centreCollectionUtils.test.ts` 3/3 and `i18n.test.ts` `en`/`kn` parity 2/2) |
| Frontend production build | `VITE_API_BASE_URL=https://api.example.test npm run build` | PASS (`tsc -b` + `vite build`, 1624 modules) |
| Playwright E2E (targeted) | `npx playwright test e2e/T-53-centre-collection-sheet.spec.ts e2e/T-20-collection-screen.spec.ts e2e/T-42-centres.spec.ts --reporter=list` | PASS (10/10: `T-53` 3/3 `P1–P6`, `T-20` 5/5, `T-42` 2/2) |
| Playwright E2E (full suite) | `npx playwright test --reporter=list` | 216 passed, 12 skipped (`T-30`/`T-57` project-flavor splits), 1 existing async timing flake in untouched `e2e/T-20-collection-screen.spec.ts:597` (`duesCalls` checked synchronously right after `ReceiptCard` mount; `T-20` passed 5/5 in targeted run above) |

## Notes & Deliberate Choices
- `GroupLoanOwnershipUnitTest` passes `(null, null)` for `EntityManager` / `StaffReadService` on null/empty guard checks and pure interval sweep tests instead of using Mockito's `byte-buddy-agent` attach (which hung in the local Windows sandbox).
- `docs/features/T-53-centre-collection-sheet/spec.md` is marked `DRAFT` and `docs/tracker.md` reflects `IN-BUILD` (`Spec approved` blank) per user instruction for combined spec + code review before approval/merge.
- Existing `T-20` `DuesTab.tsx` `isGroup` toggle (`Held by` hidden in `GROUP` workspace on `/app/collection`) was preserved so `T-20` `P7` remains intact while backend `GroupLoanOwnership` enables `H4` `OWN` scope and `heldBy` resolution across `Collection`, `Dashboard`, `Period Due List`, and `Reports`.
