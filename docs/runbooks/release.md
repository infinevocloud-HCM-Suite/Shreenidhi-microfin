# Release Runbook

Covers approving releases, reading the job summary, handling failures, and running a rollback (`deploy.yml` and `rollback.yml`).

## 1. Normal Release

1. Owner confirms merging `develop` → `main`.
2. `PR checks` runs on `main`. Once green, `Deploy to production` (`deploy.yml`) starts automatically.
   - If only docs changed (no `backend/` or `frontend/` changes since the live release), `gate` stops without asking for approval.
3. `build` creates and locks `acrsnprod.azurecr.io/sn-api:git-<sha>`, builds the web bundle and unsigned APK, and writes a **Release summary** (commits, new migrations, APK `versionCode`).
4. `migrate` pauses for **Owner approval** on the `production` environment.
   - Review the **Release summary** in the workflow run.
   - Click **Review deployments** → select `production` → **Approve and deploy**.
5. After approval, the chain runs automatically:
   - `migrate`: creates MySQL backup `pre-<sha7>-<yyyyMMddHHmm>`, pins & runs `caj-flyway-prod`, verifies the Flyway log verdict.
   - `release`: creates revision `ca-sn-api-prod--r<run>-<sha7>` at **0% traffic**.
   - `health`: polls revision health and `/actuator/health/readiness`.
   - `shift`: shifts **100% traffic** to the new revision (auto-reverts on failure).
   - `verify`: confirms 100% traffic, image tag, and 3 readiness checks, then deactivates old revisions.
   - `publish`: signs the APK with Key Vault secrets, deploys the Static Web App, smoke-tests `version.json` and `/downloads/shreenidhi-finance.apk`, and creates GitHub Release `release-<yyyyMMdd-HHmm>-<sha7>`.

## 2. What Each Failure Means

| Job | Impact on production | What to do |
|---|---|---|
| `gate` / `build` | None (before approval) | Fix the issue on `develop` and merge to `main`, or re-run after fixing. |
| `migrate` (backup or Flyway) | Old revision still serves 100% traffic. If a MySQL migration failed half-way, see [release-recovery.md](release-recovery.md). | Inspect `flyway.log` artifact/summary; fix forward with a new migration. |
| `release` / `health` | New revision deactivated; old revision still serves 100%. | Check Container App logs in `log-sn-prod` / App Insights. |
| `shift` / `verify` | Traffic automatically shifted back to `prev`. | Check readiness failure in App Insights. |
| `publish` | New backend is already live (safe). | Fix the signing/SWA issue and **Re-run failed jobs** (`publish` only). |

## 3. Rollback (`rollback.yml`)

Use when a released version has a bug in production and must be reverted quickly (target: **< 5 minutes** after approval):

1. Go to **Actions → Rollback production → Run workflow**.
2. Enter `release_tag` (e.g. `release-20261218-1430-abc1234`).
3. Owner approves the `production` environment deployment.
4. The workflow activates the previous revision (or recreates it from its locked ACR image), checks readiness, shifts 100% traffic back, and restores the matching web + APK bundle from that GitHub Release.
5. **Note:** Flyway is **not** run and database changes are **not** undone.
