# Changelog

One line per merged ticket: date · ticket · title · PR · tables · endpoints. Newest first.

| Date | Ticket | Title | PR | Tables | Endpoints |
|---|---|---|---|---|---|
| 2026-12-08 | T-47 | Stage engine in core: stages as data with a permission per stage, start / complete / send back (barriers) / reject, insert-only `stage_event` history, `StageMoved` event + audit via listener, `StageSubjectPort` for the loan modules. Biren (review fixes by owner, PR #28) | [#28](https://github.com/infinevocloud-HCM-Suite/Shreenidhi-microfin/pull/28) | `sn_core.stage` (+ `send_back_barrier`, `permission_code` NOT NULL + FK), `sn_core.stage_event` (new), 8 `pipeline.*` permissions + ADMIN grants (V4) | `GET /api/pipeline/stages`, `GET /api/pipeline/applications/{id}/history`, `POST …/send-back`, `POST …/reject` |
| 2026-12-08 | T-03 | Permission catalogue (`@PermissionDef` + Flyway seed), `@PreAuthorize` on every endpoint with build-time checks, data scope OWN/BRANCH/ALL (`GrantResolver`, `AccessClaims`, `ScopeFilter`), role `ADMIN` seeded. Sayeed | [#26](https://github.com/infinevocloud-HCM-Suite/Shreenidhi-microfin/pull/26) | `sn_core.permission`, `roles`, `role_permission` (CHECKs + seeds, V3) | `GET /api/permissions` |
| 2026-12-07 | T-00 | Shared pieces: backend `common` (CurrentUser, error format, request id, who-did-it, IST clock, FileStore, Mailer, JobRunner, masking, safe logging) and the frontend shell (layout, routing, API client, i18n, formatter). Sayeed (backend), Sarthak (frontend) | [#21](https://github.com/infinevocloud-HCM-Suite/Shreenidhi-microfin/pull/21) | `sn_core.job_run_log` (V1) | none (test-only endpoints under `src/test`) |
