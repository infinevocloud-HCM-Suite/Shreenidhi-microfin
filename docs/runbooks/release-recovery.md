# Release Recovery Runbook (Half-Applied Flyway Migration)

MySQL DDL statements (`CREATE TABLE`, `ALTER TABLE`, etc.) are **not transactional**. If `caj-flyway-prod` fails partway through a migration script:

1. **Do not panic — production traffic is untouched.** `release` has not run; the previous backend revision is still serving 100% traffic.
2. **Inspect the failure:**
   - Download the `flyway-log` artifact or read the `migrate` job summary in GitHub Actions.
   - Check `flyway_schema_history` on `mysql-sn-prod` (read-only via `db-firewall.sh open replica` or primary if needed by an HCM admin) to see which statements applied before the error.
3. **Preferred fix — Fix forward:**
   - Write a new migration script `V<n>__T-xx_fix_<desc>.sql` on `develop` that completes or repairs the schema state (remembering the expand-then-contract rule so the currently live revision keeps working).
   - Merge to `main` and run a new release.
4. **Last resort — Restore from `pre-<sha7>` backup:**
   - Every `migrate` run creates an on-demand backup named `pre-<sha7>-<yyyyMMddHHmm>` before running Flyway.
   - An HCM admin restores `pre-<sha7>-...` to a new MySQL Flexible Server, verifies `flyway_schema_history` and data integrity, and swaps/cuts over per Azure procedures.
