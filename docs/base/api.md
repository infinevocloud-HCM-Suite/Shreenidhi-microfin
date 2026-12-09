# API

Conventions every endpoint follows, then one row per endpoint as tickets add them. Source of truth is the code on
`develop`; `/docs-sync` keeps this file in step.

## Conventions _(T-00)_

- Paths `/api/<module>/...`, JSON, ISO dates (`yyyy-MM-dd`, `yyyy-MM-ddTHH:mm:ss`, India time). Money is a JSON
  number with exactly two decimals; requests parse numbers as `BigDecimal`.
- Every endpoint has `@PreAuthorize("hasAuthority('<action>')")`; the acting user comes from `CurrentUser`, never
  from the body, a header or a parameter.
- `X-Request-Id`: sent by the client (`[A-Za-z0-9-]`, max 64) or generated; echoed in the response header and in
  every error body.

### Error format _(T-00)_

Every non-2xx body is RFC 9457 problem details, `application/problem+json`:

```json
{ "type": "about:blank", "title": "Bad Request", "status": 400, "detail": "Validation failed",
  "instance": "/api/...", "code": "VALIDATION_FAILED", "requestId": "abc-123",
  "errors": [ { "field": "guarantors[1].phone", "code": "NOT_BLANK", "message": "must not be blank" } ] }
```

| HTTP | `code` | When |
|---|---|---|
| 400 | `VALIDATION_FAILED` | Bean Validation, unreadable JSON, bad type, missing parameter (`errors[]` lists fields) |
| 400 | feature code, e.g. `RECEIPT_BACKDATED_TOO_FAR` | `RuleViolationException` from a business rule |
| 401 | `UNAUTHENTICATED` | no or bad token; also `@PreAuthorize` refusing a caller with no user |
| 403 | `FORBIDDEN` | logged in but lacks the action or the data scope |
| 404 | `NOT_FOUND` | row not found or outside the caller's scope; unknown path |
| 405 / 406 / 415 | `METHOD_NOT_ALLOWED` / `NOT_ACCEPTABLE` / `UNSUPPORTED_MEDIA_TYPE` | Spring MVC |
| 409 | `CONFLICT` | unique key or FK clash, optimistic lock, `ConflictException` |
| 500 | `INTERNAL_ERROR` | anything else; `detail` is the fixed text "Something went wrong. Quote the request id to support." |

SQL text, class names and stack traces never reach the client. Code: `common/error/ApiExceptionHandler.java`,
`common/security/ProblemAuthEntryPoint.java`, `ProblemAccessDeniedHandler.java`.

## Endpoints

| Method | Path | Controller → service | Action | FE caller | Ticket |
|---|---|---|---|---|---|
| GET | `/actuator/health`, `/actuator/info` | Spring Boot Actuator | none (public) | — | T-00 |
| GET | `/api/permissions` | `PermissionController` → `PermissionCatalogueService.tree()` | `permission.view` | Roles screen (T-24), menu (T-06) | T-03 |
| GET | `/api/pipeline/stages` | `PipelineController` → `StageEngine.stages()` | `pipeline.stage.view` | Pipeline tabs (T-19) | T-47 <!-- T-47 pending merge --> _(pending merge)_ |
| GET | `/api/pipeline/applications/{id}/history` | `PipelineController` → `StageEngine.history(id)` | `pipeline.history.view` | Application history panel (T-19) | T-47 <!-- T-47 pending merge --> _(pending merge)_ |
| POST | `/api/pipeline/applications/{id}/send-back` | `PipelineController` → `StageEngine.sendBack(...)` | current stage `pipeline.<stage>.act` (`hasAnyAuthority` pre-check + engine stage check) | Send-back dialog (T-19) | T-47 <!-- T-47 pending merge --> _(pending merge)_ |
| POST | `/api/pipeline/applications/{id}/reject` | `PipelineController` → `StageEngine.reject(...)` | current stage `pipeline.<stage>.act` (`hasAnyAuthority` pre-check + engine stage check) | Reject dialog (T-19) | T-47 <!-- T-47 pending merge --> _(pending merge)_ |

`SecurityConfig` requires an authenticated principal for everything else (`anyRequest().authenticated()`, T-03); the
token filter that produces one is T-01, so real requests get 401 until then. Every handler must carry
`@PreAuthorize("hasAuthority('<code>')")` or `hasAnyAuthority(...)` with codes from the catalogue; `ArchitectureTest`,
`PreAuthorizeRulesTest` and `EndpointSecurityTest` (401 / 403 / allowed per handler) fail the build otherwise _(T-03)_.

### Login contract the frontend expects (owned by T-01)

The T-00 shell calls these; T-01 builds them or changes `authSlice` in its own spec.

| Method | Path | Request | Response |
|---|---|---|---|
| POST | `/api/auth/login` | `{username, password}` | `200 Session` (`workspace` null when the user has both loan types) |
| POST | `/api/auth/workspace` | `{loanType}` | `200 Session` with `workspace` and `actions` set |
| POST | `/api/auth/logout` | — | `204` |

`Session` = `{accessToken, user: {id, username, displayName, workspaces: ('BUSINESS'|'GROUP')[], branchIds},
workspace, actions: string[]}` (`frontend/src/shared/api/types.ts`).
