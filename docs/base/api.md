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
| GET | `/api/pipeline/stages` | `PipelineController` → `StageEngine.stages()` | `pipeline.stage.view` | Pipeline tabs (T-19) | T-47 |
| GET | `/api/pipeline/applications/{id}/history` | `PipelineController` → `StageEngine.history(id)` | `pipeline.history.view` | Application history panel (T-19) | T-47 |
| POST | `/api/pipeline/applications/{id}/send-back` | `PipelineController` → `StageEngine.sendBack(...)` | current stage `pipeline.<stage>.act` (`hasAnyAuthority` pre-check + engine stage check) | Send-back dialog (T-19) | T-47 |
| POST | `/api/pipeline/applications/{id}/reject` | `PipelineController` → `StageEngine.reject(...)` | current stage `pipeline.<stage>.act` (`hasAnyAuthority` pre-check + engine stage check) | Reject dialog (T-19) | T-47 |
| GET | `/api/settings/products?includeInactive=` | `ProductController` → `ProductService.list(...)` | `settings.view` | `settingsApi.listProducts` (Products tab) | T-32 |
| GET | `/api/settings/products/{id}` | `ProductController` → `ProductService.get(id)` | `settings.view` | `settingsApi.getProduct` (Products tab → product form) | T-32 |
| POST | `/api/settings/products` | `ProductController` → `ProductService.create(...)` (201) | `settings.product.edit` | `settingsApi.createProduct` (`ProductFormDialog`) | T-32 |
| PUT | `/api/settings/products/{id}` | `ProductController` → `ProductService.update(id, ...)` (`ranges` / `documents` null = unchanged; stale `version` → 409) | `settings.product.edit` | `settingsApi.updateProduct` (`ProductFormDialog`) | T-32 |
| PUT | `/api/settings/products/{id}/ranges` | `ProductController` → `ProductService.replaceRanges(id, ...)` (`{version, ranges[]}`) | `settings.product.edit` | — (form sends ranges with the product `PUT`) | T-32 |
| PUT | `/api/settings/products/{id}/documents` | `ProductController` → `ProductService.replaceDocuments(id, ...)` (`{version, documents[]}`) | `settings.product.edit` | — (form sends documents with the product `PUT`) | T-32 |
| GET | `/api/products` | `OfferedProductController` → `ProductService.listOffered()` (active, `effective_from ≤ today`, caller's workspace loan type, default first) | `product.read` | application forms (T-34 / T-41) | T-32 |
| GET | `/api/settings/app` | `SettingsController` → `AppSettings.listAll()` | `settings.view` | `settingsApi.listAppSettings` (Global tab) | T-32 |
| PUT | `/api/settings/app/{key}` | `SettingsController` → `AppSettings.update(key, {value, version})` (value checked against `value_type`; keys only from Flyway) | `settings.app.edit` | `settingsApi.updateAppSetting` (Global tab) | T-32 |
| GET | `/api/settings/holidays?year=` | `SettingsController` → `CalendarService.listHolidays(year)` (`year` 2000..2100 else 400 `INVALID_YEAR`) | `settings.view` | `settingsApi.listHolidays` (Holidays tab) | T-32 |
| POST | `/api/settings/holidays` | `SettingsController` → `CalendarService.addHoliday({date, name, stateId?})` (201) | `settings.calendar.edit` | `settingsApi.addHoliday` (Holidays tab, always `stateId: null`) | T-32 |
| DELETE | `/api/settings/holidays/{id}` | `SettingsController` → `CalendarService.removeHoliday(id)` (204; past date → 400 `HOLIDAY_IN_PAST`) | `settings.calendar.edit` | `settingsApi.deleteHoliday` (Holidays tab) | T-32 |
| GET | `/api/settings/financial-years` | `SettingsController` → `CalendarService.listFinancialYears()` | `settings.view` | `settingsApi.listFinancialYears` (Financial years tab) | T-32 |
| POST | `/api/settings/financial-years` | `SettingsController` → `CalendarService.addFinancialYear({code, startDate, endDate})` (201; April–March else 400 `FY_DATES`) | `settings.calendar.edit` | `settingsApi.addFinancialYear` (Financial years tab) | T-32 |
| PUT | `/api/settings/financial-years/{id}/current` | `SettingsController` → `CalendarService.setCurrentFinancialYear(id)` | `settings.calendar.edit` | `settingsApi.setCurrentFinancialYear` (Financial years tab) | T-32 |
| GET | `/api/settings/lookups` | `SettingsController` → `LookupService.listAllTypesWithValues()` | `settings.view` | `settingsApi.listLookups` (Lists tab) | T-32 |
| POST | `/api/settings/lookups/{typeCode}/values` | `SettingsController` → `LookupService.add(typeCode, {code, label, sortOrder})` (201; fixed type → 400 `LOOKUP_NOT_EDITABLE`) | `settings.lookup.edit` | `settingsApi.addLookupValue` (Lists tab) | T-32 |
| PUT | `/api/settings/lookups/{typeCode}/values/{id}` | `SettingsController` → `LookupService.update(typeCode, id, {label, sortOrder, active, version})` | `settings.lookup.edit` | `settingsApi.updateLookupValue` (Lists tab) | T-32 |
| GET | `/api/settings/history?table=&rowId=&page=&size=` | `SettingsController` → `SettingsHistoryService.history(...)` (page of `audit_log` rows with `action = SETTING`) | `settings.history.view` | `settingsApi.listHistory` (History tab) | T-32 |
| GET | `/api/lookups/{typeCode}?includeInactive=` | `LookupController` → `LookupService.values(typeCode, includeInactive)` | `lookup.read` | application and master forms (T-33 / T-34 / T-41) | T-32 |

T-32 endpoints work on the caller's workspace loan type (`CurrentUser.loanType()`); a product of the other loan
type is 404 and no endpoint takes a `loanType` parameter. Rule errors (`RANGES_MISMATCH`, `INVALID_VALUE`,
`FY_DATES`, `HOLIDAY_IN_PAST`, `LOOKUP_NOT_EDITABLE`, `INVALID_YEAR`, …) are 400 `RuleViolationException` with
`errors[]` per field or row; `DEFAULT_PRODUCT` (deactivating the default) and stale `version` are 409. Action codes
are the constants in `core/settings/SettingsPermissions.java` _(T-32)_.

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
