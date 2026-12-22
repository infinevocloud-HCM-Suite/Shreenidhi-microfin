# Monthly MySQL restore test (`T-28`)

Verify every month that backups of `mysql-sn-prod` can be restored cleanly and contain an intact Flyway history (decision `O5`).

## Steps (run by an HCM Suite admin)

1. Pick a recent timestamp within the 35-day retention window (e.g., 2 hours ago in UTC).
2. Restore to a temporary server in `rg-sn-prod` (Central India):
   ```bash
   RESTORE_NAME="mysql-sn-prod-restore-$(date +%Y%m%d)"
   az mysql flexible-server restore \
     --resource-group rg-sn-prod \
     --name "$RESTORE_NAME" \
     --source-server mysql-sn-prod \
     --restore-time "<YYYY-MM-DDTHH:MM:SSZ>"
   ```
3. Temporarily open firewall for your IP on `$RESTORE_NAME`, connect over TLS as `sn_report` (or `snadmin`), and verify:
   - `SHOW DATABASES;` includes `sn_core`, `sn_business`, `sn_group`.
   - `SELECT COUNT(*), MAX(installed_rank) FROM sn_core.flyway_schema_history;` matches the live primary `mysql-sn-prod` at the restore point (no replica until `T-26`).
   - `SELECT @@time_zone;` returns `+05:30`.
4. Delete the temporary restored server immediately:
   ```bash
   az mysql flexible-server delete --resource-group rg-sn-prod --name "$RESTORE_NAME" --yes
   ```
5. Record the date, restore timestamp, total duration (minutes), and pass/fail result in the log below (never record customer data or secrets).

## Restore test log

| Date | Restore point (UTC) | Duration (min) | Checks OK | Notes |
|---|---|---|---|---|
| — | — | — | Pending | First run at initial production build |
