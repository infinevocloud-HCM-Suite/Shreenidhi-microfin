# T-28 review notes — 2026-12-08 (owner review, sent back)

Branch `feature/T-28-azure-production`, commit `5821998`. Reviewed directly on the branch (no PR). Result: **send back**.
Fix the LARGE items, rebase on `develop` (T-03 merged, 7 commits ahead), re-run every suite, add `test-report.md`, then report ready again.

## Verified OK
Bicep build/lint/params, email and GUID scans, Docker build (uid 10001, IST, Java 21, agent SHA-256, no leaked files),
backend 70/72 (the 2 failures were a stale compiled V3 on the reviewer's machine, not T-28), frontend lint/build, Playwright P1 and P2.
Spec coverage of resources, tags, alerts, probes, env vars, roles, locks and test IDs is complete. Good work on that.

## LARGE (must fix before merge)

| # | File | Problem | Spec says |
|---|---|---|---|
| 1 | `infra/azure/scripts/seed-secrets.sh:12` | `tr -dc … </dev/urandom \| head -c 48` under `set -o pipefail`: `tr` dies with SIGPIPE (rc 141) and the script aborts on the first secret. Reproduced 5/5. Read a finite chunk first, e.g. `head -c 256 /dev/urandom \| tr -dc 'A-Za-z0-9'`, then take 48 chars and assert the length | Rule 16; runbook step 3 |
| 2 | `infra/azure/modules/alerts.bicep:316-368` | `alert-sn-db-firewall-open` queries `AzureActivity`, but nothing routes the Activity Log into `log-sn-prod`; that needs a subscription-scope diagnostic setting the Bicep must not create. The alert can never fire. Propose: a documented one-off manual `az monitor diagnostic-settings create` step in the README, rule scoped to the workspace id, and a CHANGED note. Owner to confirm | Rules 1, 5, 23; M5 |
| 3 | `infra/azure/scripts/db-firewall.sh:35-55` | `open` exits right after creating the rule, so the EXIT/INT traps only undo a failed `open`; they never close the firewall at the end of the admin's session. Either make `open` hold the session and close on exit, or propose a "Differs" entry changing rule 5 and M5 | Rule 5; M5 |
| 4 | `infra/azure/modules/rbac.bicep:133-141` | GitHub identity gets built-in Contributor on `ca-sn-api-prod` | Rule 21: Container Apps Contributor (`358470bc-b998-42bd-ab17-a7e34c199c0f`) |
| 5 | `infra/azure/modules/mysql.bicep:56-60,92-100` | Entra admin uses `id-sn-app-prod`, which needs Directory Readers in the tenant; not granted or documented, so the deploy fails | Rule 14 (Entra admin = admin group); README runbook |
| 6 | `docs/features/T-28-azure-production/` | No `test-report.md`; branch is behind `develop` after T-03 | `/ship` requires the report; rebase before re-review |

## SMALL (fix in the same pass)

| # | File | Problem | Spec says |
|---|---|---|---|
| 1 | `infra/azure/modules/mysql.bicep:116,175`, `README.md:96` | Standing rule named `AllowAllWindowsAzureIps` | Rule 4: `AllowAzureServices` |
| 2 | `infra/azure/modules/containerapps.bicep:122` | HTTP is redirected; Container Apps cannot refuse. Add a CHANGED note | Rule 7, M2: "refused, not redirected" |
| 3 | `infra/azure/main.bicepparam:8` | `monthlyBudget` falls back to `0` | Rule 3: no default |
| 4 | `infra/azure/scripts/create-db-users.sh:24-31` | `snadmin` password written to a temp file; use `MYSQL_PWD` or process substitution | Rule 14: passwords never in a file |
| 5 | `infra/azure/scripts/seed-secrets.sh:19,35` | Prints `Seeded:` / `Exists:` lines | Rule 16: nothing printed (or amend the rule) |
| 6 | `infra/azure/modules/alerts.bicep:318,325` | `ResourceGroup ==` is case-sensitive; use `=~` | Rule 23 |
| 7 | `backend/src/main/resources/application-prod.yml` | `spring.flyway.user/password` dropped vs §6 yaml with no CHANGED marker (behaviour is correct) | §6 |
| 8 | `backend/src/main/resources/application.yml:51-52` | `app.cors.allowed-origins` added to base profile; not in spec, harmless. Drop or note | §6 (prod only) |
| 9 | `spec.md:497` | I2 row still says `sn_app` INSERT ok "on a test table", contradicting the SELECT-only CHANGED note | §5 CHANGED note |
| 10 | `.github/workflows/pr-checks.yml` bicep job | Only seven lint rules are errors; other warnings pass | C1: "warnings fail too" |
| 11 | `docs/tracker.md:73` | Reviewer column empty | tracker convention |

Not verified locally: shellcheck (C3, no binary here) and P3 (run was interrupted). CI will cover both once a PR exists.
