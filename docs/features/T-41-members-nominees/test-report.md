# Test Report — T-41

## 2026-12-29 — Owner review fixes (branch `feature/T-41-members-nominees-v2`, on top of `cd41ba4`)

Review (`/review T-41`, owner decision "fix and merge") found the production code clean against the spec and
`CLAUDE.md`; the findings were test depth and three small code warnings. Fixed in this commit:

- `MemberMapper.lookupLabels` no longer swallows `RuntimeException`.
- `MemberService.updateIdentity`: rule 13 (`NOMINEE_SELF_AADHAAR`) applies to **new** values only, so a migrated
  row whose nominee Aadhaar already equals the member's can still have an unrelated identity field fixed.
- `MemberDialog`: gender and marital status default to empty (sent as `null`) instead of `FEMALE`/`MARRIED`.
- `CustomerBorrowerNamePortTest`: the two T-33 U5 tests (`detailsOf`, `matchingIds`) are restored through the
  composite port.
- `MemberIntegrationTest`: I1 asserts the 7 permission rows (kind, parent, scope flags), ADMIN grants, 6 occupation
  codes and the `members` menu row; I2/I6/I7 assert the `audit_log` rows (action, reason, masked PII) and the
  `status_*` columns; I8 adds the positive OWN case, BRANCH scope, out-of-scope `branchId` → 403 and
  `view_full_id`; I9 adds the phone multi-match (two members, `needsReview ASC, id DESC`) and `INVALID_FILTER`;
  I10 seeds a disbursed group loan with instalments and checks `loans[0]` against `PostingService.dues`
  (`totalDue` 340.38, `instalmentOutstanding` 17700.00) plus `activeLoans` on the list row; I11 adds a `MEMBER`
  upload (`nominee_id` NULL), `FILE_TYPE_NOT_ALLOWED_HERE`, `FILE_VIEW` audit after `/link`, `REASON_REQUIRED`,
  the `removed_*` columns, `FILE_ALREADY_REMOVED` and `includeRemoved`.
- `MemberServiceTest`: regression for the rule-13 change.
- Playwright `T-41-members-nominees.spec.ts`: P1 opens Members from the menu and checks status chip + paging; P2
  loads filters from the URL, checks them on the request and in the URL; P3 captures the POST body (normalised
  phone `+91 98765 43210` → `9876543210`, pincode `560 001` → `560001`); P4 inline errors for invalid phone,
  invalid Aadhaar and nominee Aadhaar == member Aadhaar with nothing posted; P6 hides Upload/Remove on the
  Documents tab; P7 captures the PUT body and asserts no identity fields; P10 uploads a NOMINEE Aadhaar scan
  (multipart `appliesTo`/`fileType` asserted), previews via the signed link, soft-removes with a reason and shows
  the removed file under "Show removed".

| Suite | Result | Detail | Time |
|---|---|---|---|
| Harness check (`node .claude/scripts/check-harness.js --base origin/develop`) | PASS | 0 findings | <1s |
| Backend compile (`mvnw -o test-compile`) | PASS | main + test sources | — |
| Backend unit (`mvnw -o test -Dtest=Member*Test,CustomerBorrowerNamePortTest`) | PASS | 13 tests, 0 failed (MemberServiceTest 7, MemberQueryServiceTest 1, MemberFileServiceTest 1, MemberBorrowerNamePortTest 1, CustomerBorrowerNamePortTest 3) | ~10s |
| Backend verify / Testcontainers (`node .claude/scripts/run-tests.js --be`) | **NOT RUN** | Docker Desktop engine hung (HTTP 500 / no answer on the engine pipe) for the whole session; `MemberIntegrationTest` with the extended I1–I11 assertions has not executed yet | — |
| Frontend lint | PASS | clean | 6s |
| Frontend type check (`tsc -b --noEmit`) | PASS | clean | — |
| Frontend build | PASS | built in 15.45s | — |
| Playwright `T-41-members-nominees.spec.ts` | PASS | 4 passed (P1–P11), 0 failed | 1.8m |
| Playwright full suite (before these fixes, developer branch head) | PASS | 168 passed, 7 skipped | 12.0m |

**Before merge:** run `node .claude/scripts/run-tests.js --be` on a healthy Docker and record the result here.

Logs: `.claude/results/2026-12-29T04-24-41-709Z/` (`fe-lint.log`, `fe-build.log`, `e2e.log`, developer head).

## Open items for the owner
- V28 numbering: `origin/develop` ends at V26 and four other open branches (T-26, T-35, T-49, T-52) each carry a
  V27; whichever merges second must renumber.
- Duplicate remote branch `T-41-menber-nominees` (same commit as the feature branch) can be deleted.
- Spec is on the branch only (marked APPROVED by owner 2026-12-24) and was not published to `main` via `/approve`.
