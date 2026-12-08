# Changelog

One line per merged ticket: date · ticket · title · PR · tables · endpoints. Newest first.

| Date | Ticket | Title | PR | Tables | Endpoints |
|---|---|---|---|---|---|
| 2026-12-08 | T-03 | Permission catalogue (`@PermissionDef` + Flyway seed), `@PreAuthorize` on every endpoint with build-time checks, data scope OWN/BRANCH/ALL (`GrantResolver`, `AccessClaims`, `ScopeFilter`), role `ADMIN` seeded. Sayeed | [#26](https://github.com/infinevocloud-HCM-Suite/Shreenidhi-microfin/pull/26) | `sn_core.permission`, `roles`, `role_permission` (CHECKs + seeds, V3) | `GET /api/permissions` |
| 2026-12-08 | T-07 | Core tables and the ledger tables: identity, masters, stages, audit log, outbox and number sequences in `sn_core`; seven ledger tables in `sn_business` and `sn_group`; `NumberGenerator`, `AuditLogService`, `OutboxService`; two DB users (`sn_migrate`/`sn_app`) with append-only grants on money tables. Sarthak | [#24](https://github.com/infinevocloud-HCM-Suite/Shreenidhi-microfin/pull/24) | V2: `sn_core` user_login, users, roles, permission, role_permission, user_role, user_branch, refresh_token, login_audit, state, region, branch, number_sequence, stage, audit_log, notification_outbox; `sn_business`/`sn_group` loan_account, loan_installment, loan_charge, loan_receipt, loan_allocation, cash_handover, loan_status_history | none |
| 2026-12-07 | T-00 | Shared pieces: backend `common` (CurrentUser, error format, request id, who-did-it, IST clock, FileStore, Mailer, JobRunner, masking, safe logging) and the frontend shell (layout, routing, API client, i18n, formatter). Sayeed (backend), Sarthak (frontend) | [#21](https://github.com/infinevocloud-HCM-Suite/Shreenidhi-microfin/pull/21) | `sn_core.job_run_log` (V1) | none (test-only endpoints under `src/test`) |
