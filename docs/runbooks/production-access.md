# Production data access runbook (`O5`)

Support access to production data is **read-only**, **approved per check**, and restricted to the **read replica** (`mysql-sn-prod-replica`).

## Policy

1. **Approval:** Every check must be approved beforehand. Only an HCM Suite admin (holding Contributor/Owner on the subscription) can open the MySQL firewall.
2. **Replica only:** Always use `db-firewall.sh open replica` and MySQL user `sn_report` (`SELECT, SHOW VIEW` only). **Never** open `primary` or use `snadmin` / `sn_migrate` / `sn_app` for support queries.
3. **Audit trail:**
   - Azure Activity Log records every firewall rule create and delete (`admin-yyyyMMddHHmm`).
   - MySQL `audit_log_enabled=ON` (`CONNECTION`) logs every connection to Log Analytics (`log-sn-prod`).
   - Any `admin-*` rule left open > 12 hours triggers `alert-sn-db-firewall-open`.

## Procedure

1. Open the replica firewall for your current IP in **Terminal 1** (keep this terminal open while working — closing it or pressing Enter / `Ctrl+C` deletes the session rule automatically):
   ```bash
   ./infra/azure/scripts/db-firewall.sh open replica
   ```
2. From **Terminal 2**, read the `sn_report` password from Key Vault (never print it to screen/logs) and connect over TLS (`--ssl-mode=REQUIRED`) to `mysql-sn-prod-replica.mysql.database.azure.com` as `sn_report`.
3. Run only the approved read-only check. Never copy real customer PII out of the database.
4. Return to Terminal 1 and press Enter or `Ctrl+C` to close the firewall immediately (run `close` if an interrupted rule remains) and verify `status` exits `0`:
   ```bash
   ./infra/azure/scripts/db-firewall.sh status
   ```
