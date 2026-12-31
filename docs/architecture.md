# Architecture: target solution

> **Status: DRAFT, awaiting approval** (written 2026-12-03). Nothing here is final until approved.
> Sources: the System Review base docs in [review/](review/), the code in this repo, and the legacy reference.
> Where this file and a review doc disagree, see [section 14](#14-what-changed-from-the-system-review-page).
> Items marked **Proposed** are new in this draft. Open questions are collected in [section 15](#15-open-decisions).

## 1. What we are building

One loan-management system for Shreenidhi Finance, replacing the legacy app. It serves two loan types:

| Loan type | Who borrows | Repayment | Legacy source for rules |
|---|---|---|---|
| **Business loan** | A shop or small-business owner, with guarantors | Daily instalments | `be-main` (in production) |
| **Group loan** | A member of a centre (a group of members) | By frequency (weekly, fortnightly, monthly), collected at the centre | `be-gl` (**not yet tested** in legacy) |

The legacy app keeps running until the new one has every needed feature and the old data has been copied and
checked. Then users switch over, one loan type at a time ([section 12](#12-moving-from-the-legacy-app)).

**Users:** office staff (admin, managers, back office) on a web browser; field agents on a phone.
The full feature list is in [base/features.md](base/features.md).

## 2. Design rules

These come from [CLAUDE.md](../CLAUDE.md) and are the reason for most choices below.

| Rule | What it prevents (seen in legacy) |
|---|---|
| One write path for money: the ledger posting service | About 10 code paths updating balances; 4 copies of "paid amount" that disagree |
| Money is exact: `BigDecimal` scale 2 HALF_UP, `DECIMAL(15,2)`; rates `DECIMAL(9,4)` | Rounding errors from floating point |
| Interest on a 360-day basis, one calculator | Two interest rules |
| Every API checks an **action**; no role names in code | 108 of 180 APIs with no permission check |
| The acting user and loan type come from the login, never from the request | User id and scope taken from headers or request bodies |
| Business and group code never use each other; shared code never uses either | Changes in one loan type breaking the other |
| Database changes only by Flyway; no secrets in the repo | Hand-run SQL; keys in git |
| Each shared thing is built once (screen, report, stage engine) | 46 screens where 22 do; every report written twice |

## 3. The parts

```mermaid
flowchart LR
  subgraph Users
    S[Office staff<br/>browser]
    A[Field agents<br/>phone]
  end
  subgraph App
    FE[Web frontend<br/>React]
    BE[Backend API<br/>Spring Boot, one app]
  end
  subgraph Data
    DB[(MySQL: sn_core,<br/>sn_business, sn_group)]
    F[(File storage<br/>customer documents)]
  end
  M[Email service]
  S --> FE
  A --> FE
  FE -->|HTTPS, JSON| BE
  BE --> DB
  BE --> F
  BE --> M
```

| Part | Technology | Notes |
|---|---|---|
| Backend | Spring Boot 4.2, Java 21, JPA, Flyway, Maven wrapper | One deployable app ("modular monolith"), split into modules by package |
| Frontend | React 19, Vite, MUI, Redux Toolkit, React Router, axios | One app for both loan types; not built yet |
| Database | MySQL 8.4, one server, three schemas | Same server allows joins between `sn_core` and a loan schema |
| Files | Private file storage behind one `FileStore` interface, with `FileUploadService` (magic-byte sniffing, 50 MP/size checks, EXIF upright + GPS strip + JPEG ≤ 1 MB compression) and `FileLinks` / `FileViewController` signed 5-min links _(T-25)_ | `app.files.store` (`FILE_STORE_KIND`) picks one store: local folder (`LocalFileStore`) in development, tests and CI; private Azure Blob (`BlobFileStore`, container `loan-docs` in `stsndocsprod`, signed in with managed identity `id-sn-app-prod`, no key or SAS) in production. Browsers only ever get the app's signed link, the app streams the blob _(T-29)_ |
| Email | One `Mailer` interface (**Proposed**); legacy uses Brevo | Development logs the mail instead of sending it |
| SMS / WhatsApp | One `MessageSender` port in `common.messaging` (`supports(channel)`, `send(OutboundMessage)`), rows in `sn_core.notification_outbox`; `LoggingMessageSender` until a gateway is chosen, `MessagingStartupValidator` fails startup on an unknown provider _(T-48)_ | Development logs the masked recipient instead of sending |
| Scheduled jobs | Inside the backend, with a lock and a run log | Safe when two copies of the app run during a release |

One app, not microservices: one team, one database server, and money postings that must be one database
transaction. The module rules give the separation; a module can be split out later if ever needed.

## 4. Backend modules

Package `com.shreenidhi.microfin`. An ArchUnit test fails the build when a boundary is crossed.

| Module | Schema | Owns | May use |
|---|---|---|---|
| `common` | none | Security set-up, `CurrentUser`, error handling, `Money`, audit columns, file and mail interfaces, job lock | nothing else |
| `core` | `sn_core` | Login, users, roles, permissions, states / regions / branches, loan settings and **loan products**, holidays and financial years, lookup lists, number sequences, stage list, audit log, job log | `common` |
| `ledger` | both loan schemas | The five money tables, posting service, schedule generator and interest calculator (`ledger.schedule`; holidays through `CollectionCalendar`) _(T-09)_, penalty rules (`ledger.penalty`: job, planner, list, waiver) _(T-10)_, status rules, write-off, **cash handover** (`ledger.handover`: cash in hand from the `CASH_IN_HAND` journal sub-ledger, declaration, branch confirmation posting a HANDOVER entry, shortfall list, `CashLimitGuard` on CASH receipts, `closeMigratedCash` for T-13 / T-14) _(T-37)_, **foreclosure** (`ledger.foreclosure`: preview, maker-checker approval, settlement receipt via `PostingService.postSettlement`, REBATE charge, FORECLOSED; both schemas) _(T-12)_ | `common`, `core` |
| `business` | `sn_business` | Customers, guarantors, applications, stage records (documents, tele-verification, fee, shop verification, disbursement), agent allocation (per loan) | `common`, `core`, `ledger` |
| `group` | `sn_group` | Members, nominees, centres, member loans, stage records (foreclosure moved to `ledger.foreclosure` for both loan types _(T-12)_) | `common`, `core`, `ledger` |
| `reports` | reads all three | Dashboard figures, reports, exports, report schedules. `reports.export` is the generic Excel / PDF exporter (Apache POI SXSSF, OpenPDF, bundled Noto Sans): it imports only `common` and the POI / OpenPDF / servlet APIs, never `ledger`, `business`, `group` or `core` (ArchUnit `reportsExportIsGeneric`) _(T-21)_ | all, read-only |

Inside each module: `api` (controllers, request / response records) → `service` (rules, transactions) →
`domain` (entities, repositories). Controllers never touch repositories. Entities never leave the module as API
output; controllers return records.

### Shared building blocks (finish in T-00, before feature tickets)

Delivered in T-00 (`common` package, see [T-00 spec](features/T-00-shared-pieces/spec.md)): `CurrentUser`, errors, who-did-it columns (`AuditedEntity`), time (IST `Clock`), logging (`PiiMaskingConverter` on message and stack), masking (`Mask`), job lock and log (`JobRunner` + `sn_core.job_run_log`), `FileStore` / `Mailer` with dev implementations, request id. Permission catalogue, data scope and `audit_log` come with T-03 / T-07. _(T-00)_

| Block | Rule |
|---|---|
| `CurrentUser` | The only source of user id, loan type (workspace), branches and actions. Filled from the token |
| Permission catalogue | Developers register every protected menu, screen, button and API in code, each with a stable code (for example `collection.record`). The list is seeded into the database by Flyway. Admins cannot add entries (**Proposed**, see section 8) |
| Permission check | `@PreAuthorize("hasAuthority('ACTION_CODE')")` on every controller method. A test calls every endpoint without the permission and expects 403 |
| Data scope | Each granted permission on a role carries a scope: **own** (only records assigned to the user), **branch** (the user's branches) or **all**. Enforced by the code in every list, total and export, from the logged-in user. Never taken from the screen (**Proposed**, see section 8a) |
| Branch scope | The branch part of the data scope, using `user_branch_mapping` |
| Who-did-it columns | `created_at`, `created_by`, `updated_at`, `updated_by` on every table, filled automatically. Jobs use a fixed system user |
| `audit_log` | One row for every change to money, loan status, permissions and settings: who, when, what, before and after |
| Errors | One error format for all APIs (HTTP problem details with a stable `code`); validation errors list the fields |
| API style | `/api/<module>/...`, JSON, ISO dates, paging with `page` / `size` / `sort`. Money goes out as a number with 2 decimals; the frontend never calculates money |
| Time | India time everywhere (app, database, jobs). Code asks an injected clock for "today", so tests can set the date |
| Logging | No personal data (name, phone, Aadhaar, PAN, address) and no secrets in logs. Aadhaar and PAN are masked on screens unless the user holds a "view full" action |
| Job lock and log | A job writes `job_run_log` (job, run date, result, rows) with a unique key on job + date. The key is both the lock and the "run once per date" guarantee. Every `@Scheduled` method calls `JobRunner.runOnce` (ArchUnit rule); a FAILED or stale (> `JOB_STALE_AFTER`, 6 h) row is taken over _(T-00)_ |
| Configuration | Environment variables only; `.env` locally, Key Vault on Azure |

## 5. Database

One MySQL server, three schemas, Flyway for all three (history table in `sn_core`), `ddl-auto: validate`.

| Schema | Holds |
|---|---|
| `sn_core` | One login per person, users, roles, permission catalogue, role → permission with scope, user → branch; states, regions, branches; loan settings, **loan products** and amount ranges; holidays, financial years, number sequences; lookup lists (business types, proof types, relations, payment modes); stage list and `stage_event` history _(T-47)_ ; audit log, job log; report schedules and download log |
| `sn_business` | Customer (one per Aadhaar), guarantors, files; loan application; stage records; agent → **loan** assignment with dates and history; **the five money tables**; cash handover; foreclosure _(T-12)_ |
| `sn_group` | Members, nominees, files; centres, centre → agent history, centre members, centre size requests; member loan (application and terms); stage records; foreclosure _(T-12)_; **the five money tables**; cash handover |

Business customers and group members stay **separate** (decided 2026-12-03): the two loan types have no common
person record. Decision 4 (one login across loan types) is about staff only.

**Loan products (decided 2026-12-03).** A product is a named plan per loan type: interest rate and method,
allowed tenures and amount ranges, processing fee, penalty rule, grace days, overdue and NPA days, document
checklist, maximum active loans per person. Every application names its product; a loan keeps the terms it was
given even if the product changes later. The first release ships **one default product per loan type carrying
today's settings**, so behaviour matches legacy until an admin adds a plan. Built by T-32 in `core.products` and
`core.settings`: other modules read products only through `ProductCatalog` (`termsOf`, `tenuresFor`, `penaltyRuleOf`,
`documentsFor`) and settings through `AppSettings`, `CalendarService` and `LookupService`, never the entities
(ArchUnit); the shared enums (`RateBasis`, `InterestMethod`, `RepaymentFrequency`, `PenaltyRuleType`,
`DocumentAppliesTo`) live in `core.products.api` _(T-32)_.

Rules for every table: numeric keys with foreign keys; a readable number (loan number, member number) is a
display field only; no copies of customer details on loans; one collation (`utf8mb4_0900_ai_ci`); lower-case
snake_case names. The full table list is in `base/database.md` (next document, after this one is approved).

## 6. The money ledger

The same five tables exist in `sn_business` and `sn_group`.

| Table | One row per | Notes |
|---|---|---|
| `loan_account` | Disbursed loan | Product, principal, rate + basis + method, tenure, start and end date, readable loan number, status: ACTIVE, OVERDUE, NPA, CLOSED, FORECLOSED, WRITTEN_OFF |
| `loan_installment` | Due date | Amount due, principal and interest split, paid so far, status. Daily for business; by frequency for group |
| `loan_charge` | Fee, penalty, waiver or rebate | Reason and who approved it |
| `loan_receipt` | Payment received | Date, mode, reference, readable receipt number, collected by and recorded by (from the login), request id |
| `loan_allocation` | Part of a receipt applied to one instalment or one charge | The single source for "paid", "outstanding", "overdue" and "advance" |

**Posting service** (the only code that changes balances), in one database transaction:
record the receipt → split it by the allocation rule (penalty first, or EMI only) → update instalments and
charges → set the loan status → write the audit log.

| Piece | Rule |
|---|---|
| Schedule generator | Creates the `loan_installment` rows at disbursement. Also used to rebuild schedules for migrated loans. **Rounding:** instalments are rounded to paise and the last instalment carries the difference, so the rows always sum to the total (legacy left a few paise uncollected) |
| Interest calculator | One calculator for both loan types. **Flat interest as in legacy (decided 2026-12-03):** amount × monthly rate × months ÷ 100; an annual rate is divided by 12. "360-day basis" in CLAUDE.md means exactly this: 30-day months, 12 months a year. Days are counted only to spread the daily business schedule. The method is stored on the loan so a reducing-balance product can be added later |
| Allocation rule | **As legacy:** open penalties first (oldest first), then instalments in date order; money beyond the dues goes to future instalments. The **"apply to EMI only"** toggle skips penalties and needs its own permission |
| Penalty rule | **Configured on the product, not in code:** type (per day slab, per missed instalment, or monthly flat), slabs, grace days, cap, and a start date for migrated loans. One charge per instalment per period; the job runs once per date and stops when the loan closes. Built in `ledger.penalty`: pure `PenaltyPlanner` per rule type, `PenaltyJob` (00:30 IST, `JobRunner`) charging each open loan in its own transaction under the loan lock (idempotent: locked existence check + `uk_loan_charge_period`); waiver = WAIVER charge row + journal, within `roles.penalty_waive_limit` _(T-10)_ |
| Status job | Nightly: marks OVERDUE and NPA after the number of days set on the product. Auto-CLOSED when the balance reaches zero (decision 6) |
| Write-off | **Admin only, with a comment.** A loan with money still owed can be closed only this way: the shortfall becomes a write-off charge and the status WRITTEN_OFF. No other close is possible with a balance |
| Back-dated receipts | Agents record today only. Office staff may back-date up to the number of days set on the product, with a permission; never a future date |
| Cash handover | Each agent's cash receipts for a day are handed to the branch and confirmed there; the totals must match and a cash-in-hand limit is set in Loan Settings. Built: the agent's cash in hand is the `CASH_IN_HAND` journal balance (receipts in, reversals and handovers out); a second person at the branch counts and confirms (CONFIRMED or SHORT with remarks), which posts a HANDOVER entry to `1030 Cash at branch`; a shortfall carries into the next day; CASH receipts over `cash.limit_per_agent` (both workspaces) are refused _(T-37)_ |
| Numbers | Readable loan and receipt numbers, `<branch>/<financial year>/<sequence>`, generated by the server from `sn_core` sequences; the pattern is a setting. Display only, never a key |
| Foreclosure | A normal receipt through the posting service, plus a rebate charge if approved. Built for both loan types _(T-12)_: request (maker) → approve (checker, valid the same day; default rebate = cap M = unearned interest × product cap %, override only lower with `foreclosure.rebate.override` and a reason) → settle: `PostingService.postSettlement` clears principal, earned interest, penalties and fees and leaves each instalment at its withheld interest; `ledger.foreclosure` then writes the REBATE charge (−R) and its journal entry (Dr unearned interest, Cr loan receivable), the only charge writer outside `ledger.posting` (allowed in `ArchitectureTest`); loan → FORECLOSED with `closed_on`. Legacy import entry point `replay` is not final (KNOWN_GAPS 46) |
| Early payment | An allocation to a future instalment, which then becomes PAID |
| Corrections | A wrong receipt is reversed by a new reversing entry, never edited or deleted: maker asks (correction or cheque bounce, with reason), checker approves; the posting service writes a mirror receipt and allocations, a REVERSAL journal entry and, for a bounce, a BOUNCE charge; a closed loan reopens. Self-approval only with both actions at scope ALL; optional time windows in settings. Cheques post immediately and a bounce is a reversal plus charge (no clearance status) _(T-38)_ |
| Two users, one loan | The posting service locks the loan account row while it works, so two receipts cannot be applied at once (**Proposed**) |
| Repeat submissions | Each receipt carries a request id from the screen with a unique key, so a double tap or a retry on a weak phone signal cannot record the money twice (**Proposed**) |

**How one service writes to two schemas (Proposed).** The shared rules are written once in `ledger` against
common base classes. Each schema gets its own thin set of entity and repository classes inside `ledger`, and the
posting service is told the loan type by the caller (`business` or `group`). No rule code is copied.

### 6a. Scaling, concurrency and ledger (decided 2026-12-04)

Decided by the owner on 2026-12-04 after a review of current practice for small lending platforms
([decisions.md](decisions.md), A1–A7). The short form: a disciplined modular monolith with a proper ledger, no
extra infrastructure until a measured need appears.

| # | Decision | What it means in code | Ticket |
|---|---|---|---|
| A1 | **Double-entry journal under the ledger** | Every receipt, disbursement, charge, waiver, rebate, reversal and write-off writes one `journal_entry` with balanced `journal_line` rows (debit and credit, positive amounts, direction column) across the ledger accounts: cash in hand (agent), bank, loan principal, interest income, penalty income, fee income, write-off expense, suspense. `loan_allocation` stays the per-instalment view; the journal is the book of record. A trial balance query and an accounting export read it. The chart of accounts is a small `sn_core` table seeded by Flyway | **T-08** (scope grown; see below), tables in T-07 or T-08's own migration |
| A2 | **Money tables are immutable in the database** | The application's MySQL user has no `UPDATE` or `DELETE` grant on `journal_entry`, `journal_line`, `loan_allocation`, `loan_receipt`, `loan_charge` and `audit_log`; status changes live on `loan_account` and in history tables. Corrections are reversing entries (already in section 6). Grants: two DB users (`sn_migrate` for Flyway, `sn_app` for the app); `AppGrantsFlywayCallback` applies allowlisted table grants after migrate (Option A, owner-approved 2026-12-07) and `DatabasePrivilegesIntegrationTest` (I15) proves `UPDATE`/`DELETE` fail as `sn_app` on all 7 immutable tables _(T-07)_; T-08 adds `journal_entry`, `journal_line` (both schemas) and `sn_core.ledger_account`, so I15 covers 13 tables _(T-08)_ | T-07 (grants + test); T-08 |
| A3 | **Separate read-only datasource for reports** (replica dropped, owner 2026-12-23, cost) | `reports` gets its own read-only datasource as MySQL user `sn_report`, pointing at the primary in production (no read replica) and at the same server locally. An ArchUnit rule keeps `reports` on that datasource, so a replica can be added later by changing only `REPORT_DB_HOST` | T-26 (datasource), T-28 (`sn_report` user) |
| A4 | **Domain events in process, outbox for the outside** | The posting service, stage engine and status job publish Spring application events (`ReceiptPosted`, `LoanStatusChanged`, `StageMoved`, …) inside the transaction. Listeners write `audit_log` and `notification_outbox` rows in the same transaction; a relay job sends from the outbox. No broker. If an outside consumer ever appears, the relay publishes the same outbox rows to it, and the posting code does not change | T-08, T-47, T-11; outbox in T-07 |
| A5 | **Observability built in** | OpenTelemetry via Micrometer tracing, the request id from T-00 as a span attribute, traces and logs to Application Insights, health probes already on. Alerts as in section 11 | T-00 (request id), T-28 (Insights), T-30 |
| A6 | **Regulatory hygiene (RBI Digital Lending Directions 2025, NBFC directions)** | Data stays in India (Central India, backups in South India); every loan offer and sanction is kept as an immutable record (journal + `audit_log` + stored documents); a written retention policy; an auditor export (journal, trial balance, loan statements) from the read replica; any outside service touching borrower data is listed with its contract. Not legal advice: the owner confirms the applicable clauses with their compliance adviser | T-56 (auditor export, merged #133), T-28, T-29; policy document by the owner |
| A7 | **No Redis, no message broker, no microservices** for release 1 | Concurrency is handled by the web server thread pool, database transactions, the loan-account row lock, the unique request id and the `job_run_log` lock. Token revocation and lockout state live in `sn_core`. Container Apps may run several replicas: the app is stateless and every lock is in the database. Revisit only when a measured bottleneck is recorded in [KNOWN_GAPS.md](KNOWN_GAPS.md) | — |

**Why not more.** Legacy serves a few dozen staff, about 180 endpoints and a receipt rate measured per minute,
not per second. Practitioner guidance for teams under about fifteen engineers is a modular monolith with hard
boundaries, a read replica before any service split, and an outbox before any broker. Each extra component is
another thing to secure, patch and pay for on a one-environment Azure account.

**Change to T-08 scope (raised 2026-12-04, before its spec).** T-08 grows from "receipt + allocation" to
"receipt + allocation + journal": the posting service writes the journal entry in the same transaction as the
allocations, the schedule generator and disbursement (T-09, T-35, T-44) post the disbursement entry, and every
charge in `loan_charge` has a journal line. Size stays XL; the journal is one more pair of tables and one more
method on the posting path, not a new rule set. The T-08 spec must include the chart of accounts, the posting
table (event → debit/credit accounts), and a trial-balance test that proves every entry nets to zero.

## 7. Loan pipeline (application to disbursement)

One stage engine for both loan types; the stages are data, not code.

| Stage | Business | Group |
|---|---|---|
| Apply | Customer (Aadhaar check), shop details, guarantors | Member and centre |
| Documents | Yes | Yes |
| Tele-verification | Yes | Yes |
| Processing fee | Yes (a charge plus a receipt in the ledger) | Yes |
| Shop verification | Yes | Not used |
| Disbursement | Creates the loan account and the daily schedule | Creates the loan account and the schedule by frequency |

- The stage list per loan type is a lookup table in `sn_core` (`send_back_barrier` guards money stages `FEE` and `DISBURSEMENT`). Moving a loan to the next stage, sending it back
  or rejecting it is done by `StageEngine`, which checks the stage permission and scope, writes insert-only `sn_core.stage_event`, publishes `StageMoved`, and writes the audit log.
- Each loan module keeps its own stage records and supplies the form for each stage, plugging into `StageEngine` in `core` through `StageSubjectPort` (`core` never imports `business` or `group`). _(T-47)_
- Business applications plug in through `BusinessStageSubjectPort`, the only writer of `current_stage`, `stage_status` and `status`. The interest rate of an application and of the T-09 quote both come from `ledger.schedule.RateResolver` (one rule order: override not allowed, product rate locked, rate required, out of range). Guarantee checks lock `sn_business.guarantor_lock` rows in ascending Aadhaar order before counting, and resubmit takes those locks before the application row. The customer profile reads applications through `CustomerApplicationsPort`, owned by `customers` and implemented in `applications`. _(T-34)_
- The staff screen is one **Loan Pipeline** page (`/app/pipeline`, `pipeline.application.view`) with a tab per stage and a detail drawer that hosts the stage forms; each loan module ships its own forms (business forms in `features/business/pipeline`, group forms with T-43 / T-44). Generic send-back and reject are offered only on stages that allow them (FEE, SHOP_VERIFICATION, DISBURSEMENT). _(T-19)_

## 8. Login and permissions

| Topic | Design |
|---|---|
| Login | One login per person (`user_login`). After login the person picks a workspace (business or group) if they have both |
| Token | Short-lived access token carrying user id and loan type, plus a refresh token that can be revoked on logout or when the user is deactivated. Built in T-01: HS256 JWT signed with `APP_JWT_SECRET` (environment, ≥ 32 bytes, app refuses to start otherwise), 12 h (`PWD` stage 15 min), stages `PWD` → `WS` → `FULL` with the four `account.*` codes implicit from the stage; `AccessTokenFilter` makes no database call. Lockout (5 / 15 min) and password policy (10–64, letter + digit, not the username, not the current) are `app.auth.*` properties, not `app_setting` rows. No seed users: first admin from `APP_BOOTSTRAP_ADMIN_*` _(T-01)_. T-04: access token **15 min** with a `sid` claim; a server-stored refresh token (43-char random value, SHA-256 hash at rest, in `localStorage` `sn.session` with the access token) rotated on every use with reuse detection and a 10 s tab-race grace; expiry = min(idle 30 min WEB / 12 h APP, 12 h from login); at most 2 sessions, the third ends the oldest; logout revokes the session; `user_login.sessions_valid_after` + a 30 s Caffeine `SessionGuard` in the filter cut a deactivated, reset or admin-ended person off on every instance within 30 s; admin list/end endpoints; idle dialog and `/login?reason=` banners in the client _(T-04)_ |
| Roles | A role is a named set of permissions, each with a data scope. Admins create roles and grant permissions on the Roles screen. Staff in both loan types can hold a combined role (decision 5). Every permission grant and role loan-type change must satisfy `RoleRules.fits`, and active user role/branch assignments satisfy `UserAccessRules.check`; users with two workspaces may set an optional `default_workspace` (applied on login/password-change, overridable by Switch workspace) _(T-05)_ |
| Permission picker | The Roles screen shows the catalogue as a tree (`PermissionTreePicker`), hiding implicit `account.*` codes. Ticking a child auto-ticks ancestors (`PermissionTree`), unticking a parent drops descendants, grants must fit the role's `loan_type` (`RoleRules.fits`), and an admin can grant only permissions and scopes they hold (`RoleGrantGuard`). Narrowing a role's grants or changing its `loan_type` revokes active holders' refresh tokens after commit (`AfterCommitRevoker`); widening takes effect on next token refresh _(T-24)_ |
| User admin guards | `AdminGuard` ensures at least one active administrator remains (`LAST_ADMIN`) using `FOR UPDATE` locks; an admin cannot alter their own roles/branches (`OWN_ACCESS_CHANGE`) or deactivate themselves; `UserScope` restricts user directory/edit to the caller's `user.*` data scope; `roles.single_branch` caps a user whose every active role has the flag to one branch in total (`SINGLE_BRANCH_ONLY`); `UserAccessChangeGuard` provides the hook for T-36 loan-ownership checks _(T-24)_ |
| Menu | Built from the permissions the user holds (`core.menu`); `sn_core.menu_item` holds the Flyway-seeded tree, `sn_core.role_phone_bar` holds up to 4 per-role phone shortcuts, `GET /api/me/menu` (`account.menu.view`, `FULL` stage implicit) filters items by workspace and grants, composes the 4-item phone bar (filling from drawer order) and returns `landingPath`; `app/menu.tsx` is removed _(T-06)_ |
| Hiding is not security | Hiding a button is for convenience. Every API still checks the permission and the data scope |
| Permission catalogue and data scope _(T-03)_ | Codes are `public static final String` constants with `@PermissionDef` in a `*Permissions` class per module and the same rows in Flyway; a test fails the build if they differ. `DataScope`, `PermissionKind`, `RoleLoanType` live in `common.security` (moved from `core.identity.domain`) so `CurrentUser` can use them. Access claims `AccessClaims(userId, workspace, branchIds, grants)` are encoded by `AccessClaimsCodec` (`uid`, `ws`, `br`, `pm`) and turned into the principal by `AccessAuthentications.from` (one path for T-01's filter and `@WithCurrentUser`). Queries get their scope from `DataScopes.filter(code)` → `ScopeFilter` / `ScopeSpecifications`; `BRANCH` with no branches matches nothing (`{-1}`), `OWN` needs the module's own-predicate and the branch; list filters only narrow (`narrowToBranch`). Nothing about identity, workspace or scope is read from a header, parameter or body (ArchUnit + reflection tests) |

### 8a. Agent-to-customer link _(T-36)_

The data scope "own" needs a record of which customers and loans each agent holds. That is a feature, designed
with the agent allocation feature (features I1–I3), not a role setting:

| Part | Design (built in T-36 for business loans; group loans through the centre's agent in T-42) |
|---|---|
| Assignment record | **Per loan, as legacy (decided 2026-12-03):** one row per agent and loan, with start date, end date (blank for permanent) and reason, in `sn_business`. A new loan defaults to the agent of the customer's latest loan. Centres give the same link in `sn_group` through the centre's agent, with history |
| Rule in code | "Own" means the query joins to the assignment rows for the logged-in user, on the date of the query. A temporary assignment ends by date with no manual step. Built as `LoanTypeOwnership` beans behind the single `CompositeLoanOwnership` (`ledger.posting`; no provider → false), `BusinessLoanOwnership` and the list predicate `BusinessOwnLoans.spec(filter, date)`, and `GroupLoanOwnership` (`group.centres`: loan → `member_loan_application.centre_id` → `centre_agent` rows covering the date, open row first then newest `start_date`, `id`; a centre with no agent on the date has no holder) _(T-53)_; "holds on date D" also checks `planned_end_date ≥ D` _(T-36)_. Batch reads shared with T-20: `LoanOwnership.holdersOf` (same date predicate as `holds`; a cover wins over the permanent holder), `BorrowerNamePort.detailsOf` / `matchingIds`, `PostingSupport.loadOpenChargesByLoan` (3 queries for any number of loans) and the receipt builders `buildReceiptSummary` / `toAllocationItems` _(T-21)_. `LoanOwnership.heldPeriods(loanType, agent, from, to)` gives the merged date ranges an agent held each loan, so OWN history is filtered in SQL; the collector list on the Collection screen comes from core `StaffReadService.activeHoldersInBranch` (workspace, permission, branch) _(T-20)_ |
| Who moves customers | **Decided (Q7):** holders of `agent_assignment.manage` at BRANCH or ALL scope (branch managers, admins); OWN scope on manage allows nothing; agents ask the manager off-system _(T-36)_ |
| Shared customers | **Decided (Q8a):** managers see their branch through BRANCH scope; agents see only their own loans _(T-36)_ |
| Temporary cover | **Decided (Q9a):** ends by date (nightly job `agent-cover-end`, 00:15 IST, `JobRunner`, one transaction per row under the loan lock; reverts to the permanent holder if still eligible, else the pool) or earlier by a manager (`end-cover`). The same job ends rows of CLOSED / FORECLOSED loans `LOAN_CLOSED`. A user holding loans in a branch cannot be unlinked from it or deactivated (`BusinessAgentAccessGuard`, G-35) _(T-36)_ |

Roles only choose the scope. The link itself is data and is built as a feature, so it is designed and
approved in the agent allocation spec before the Collection screen (T-20) depends on it.
| First users | No seed users with fixed passwords. The first admin is created from environment settings and must reset the password at first login |

## 9. Frontend

- One React app; folders by area mirror the backend modules (`core`, `pipeline`, `collection`, `business`,
  `group`, `reports`), plus `shared` for the filter bar, document preview, confirm / message pop-up and forms.
- **22 screens** instead of 46 ([review/03-screens.md](review/03-screens.md)): 16 shared, 2 business only,
  4 group only. Shared screens show the loan type's own sections; they are not copied.
- One API client. It adds the token, refreshes it, and turns the common error format into messages.
- A route opens only if the user holds its action; the same list hides menu items and buttons. The server still
  checks every call.
- No customer data in the browser console. The build fails if the API address is not set.
- **Field agents (decided 2026-12-03, N2):** as legacy, the same web app wrapped with Capacitor into an Android
  APK that agents download from the web portal. No Play Store. Same app id as today, HTTPS only, and the server
  refuses an app version older than the minimum it allows. The pipeline builds the APK (T-30).
- **Language and formats (decided 2026-12-03):** English screens as today, keeping the Hindi labels the business
  form already has, on an i18n framework from the first screen so Kannada or a per-user language can be added
  without code changes. One formatter: Indian grouping (₹1,00,000), `dd-MM-yyyy`, India time.
- Every screen change ships with a Playwright test.
- **Stack (T-00):** TypeScript, Vite, React 19, MUI with the dayjs date adapter, Redux Toolkit (session in `localStorage` key `sn.session`), React Router data router, axios, dayjs (`utc` + `timezone`), i18next + react-i18next (`src/shared/i18n/<lang>/`), Vitest for units, Playwright for screens. Menu registry in `src/app/menu.tsx` until T-06 sends it from the server. _(T-00)_

## 10. Reports

Each report is written once in `reports` and reads the ledger of the chosen loan type. Every figure has one
rule ([review/05-reports.md](review/05-reports.md), "One rule per figure"), always "as of" the report date,
always limited to the user's branches. Exports (Excel, PDF) and scheduled emails use the same query as the
screen, so they cannot disagree.

The Home dashboard (`/api/dashboard/*`, `DashboardQueryService` in `reports`) is a reader of the same figure
rules: one read-only `ReportJdbc` snapshot per section, scope by the caller's action, no download-log row _(T-22)_.

## 11. Environments, Azure and releases

The full resource list is in [review/08-azure.md](review/08-azure.md). It was written for moving the legacy app;
this is the same design applied to the new app.

```mermaid
flowchart LR
  U[Users] --> FD[Front Door<br/>HTTPS + firewall]
  FD --> SWA[Static Web Apps<br/>frontend]
  FD --> CA[Container Apps<br/>backend API]
  CA --> MY[(MySQL Flexible Server<br/>private network)]
  CA --> BL[(Blob Storage<br/>private)]
  CA --> KV[Key Vault]
  CA --> AI[Application Insights]
  GH[GitHub Actions] -->|image| ACR[Container Registry] --> CA
  GH --> SWA
```

| Environment | Branch | Where | Data | Who deploys |
|---|---|---|---|---|
| Local | `feature/T-xx-*` | Developer PC, Docker MySQL | Made-up | Developer |
| Production | `main` | Azure, Central India, backups copied to South India | Real | Pipeline, after a named person approves |

**Decided for now (2026-12-03): one environment, production only.** There is no UAT server until someone
decides to add one. Consequences, each still open:

| Topic | Consequence | Open question |
|---|---|---|
| Merges to `develop` | Nothing is deployed on merge to `develop`. A fast-forward of `main` deploys to production automatically once PR checks are green: the required-reviewer rule on the GitHub `production` environment was removed by the owner on 2026-12-29 (a run from 2026-12-24 waiting for that approval had blocked every later deploy) | **Decided** (Q8, revised 2026-12-29) |
| Migration trials | Run on the owner's local machine: the legacy dump is restored into a local `sn_legacy`, and `/migrate` runs from the IDE against the local database | **Decided** (Q9) |
| Staff trial | Needs somewhere other than production: the same local copy, or a temporary environment created for the trial. Settle at T-31a | Open (Q9) |
| Test data | With no UAT, all automated testing is with made-up data; the production database holds real customers from day one | — |
| Database changes | Each Flyway script runs for the first time on production, so it must be tested on an empty database and on a copy of the previous schema in the pipeline | Q10 |

| Topic | Design |
|---|---|
| Backend | One Docker image built per merge and labelled by commit; production runs the image a named person approved |
| Database | MySQL Flexible Server, not reachable from the internet; daily backups kept 35 days |
| Secrets | Key Vault, read through the app's own Azure identity. None in GitHub or code |
| Releases | Backup first; the new container starts beside the old one; traffic moves when the health check passes. Roll back = start the previous image. Database changes are not undone, so every Flyway script must also work with the previous app version |
| Monitoring | Application Insights; alerts for down, errors, slow APIs, database space; a monthly cost alert |
| Set-up as code | Bicep templates kept in this repo under `infra/azure/` (**Proposed**; the review page suggested a separate repo) |

The Docker file and Bicep templates are T-28 _(T-28)_. The deploy pipeline is T-30 _(T-30)_:
`deploy.yml` (manual, owner-approved `production` environment) backs up the database, runs Flyway as the
Container Apps job `caj-flyway-prod` (user `sn_migrate`; the serving app never migrates — `spring.flyway.enabled`
is false in prod), starts the new revision beside the old with no traffic, health-checks it, then shifts traffic;
`rollback.yml` shifts traffic back to the previous revision. The Android APK (Capacitor, same app id as legacy)
is built in the same run and published for download; the API refuses older app versions with
`426 APP_UPDATE_REQUIRED` (`X-Client: APP` + `X-App-Version` below `SN_APP_MIN_VERSION_CODE`).

## 12. Moving from the legacy app

| Step | What happens |
|---|---|
| 1. Build | The new app is built and tested with made-up data. The legacy app stays the live system |
| 2. Dump | A person with access takes a dump of the legacy database and restores it into a separate local schema (`sn_legacy`). The live legacy database is never touched by the migration |
| 3. Copy | The `/migrate` skill runs the migration scripts: people and masters first, then loans. Schedules are rebuilt by the schedule generator and payments are replayed through the posting service |
| 4. Check | Every loan is compared with the legacy figures. Differences are listed loan by loan; a person picks the right figure for each and the choice is recorded with a reason (decision 9). Steps 2 to 4 are repeated with a fresh dump until the list is clean |
| 5. Trial | Staff use the new app on a recent copy, in a place that is not production (where: open, settle at T-31a) |
| 6. Switch | One loan type at a time, on a planned evening: legacy made read-only, final dump, copy, checks, users move to the new app |
| 7. Keep | The legacy database is kept untouched as a fallback and for audit |

**Migration is a skill, an agent and scripts, not part of the deployed app** (decided 2026-12-03). It replaces
the "rebuild every night" job in T-13 and T-14.

| Piece | Job |
|---|---|
| `/migrate` skill | The steps in order, the checks between them, and when to stop and ask a person |
| `migration-runner` agent | Runs the scripts and returns only a summary table and the difference list, the same way `test-runner` does for tests. Raw output never enters the main conversation |
| Scripts in `tools/migration/` | The actual copy and comparison. Versioned, reviewed and tested like any other code |

| Rule | Why |
|---|---|
| The steps are scripts kept in this repo (`tools/migration/`); the skill only runs them in order and reports | The same dump must always give the same result. Nothing is typed by hand or decided afresh on each run |
| Money still goes through the schedule generator and the posting service, started from the command line | One write path for money, also for copied loans (rule 7) |
| The skill reads back counts, totals and the difference list, never customer rows | Real customer data stays out of the AI conversation, logs and the repo |
| The dump file and `sn_legacy` stay on the machine that runs the copy; they are never committed | Real data, and the legacy dump may hold old secrets |
| The run against production is started by a named person, with a backup first | It writes real data |
| Legacy seed users, passwords and secrets are never copied | Clean start |

## 13. Testing

| Level | What | Where |
|---|---|---|
| Unit | Posting, schedule, interest, penalty and status rules, with cases taken from legacy behaviour and from the decisions | `backend/src/test` |
| Module rules | ArchUnit: boundaries, no floating point, every endpoint guarded | `ArchitectureTest` |
| Integration | Real MySQL in Testcontainers; every Flyway script runs on an empty database | `backend/src/test` |
| Permissions | Every endpoint: no token → 401, token without the action → 403 | `backend/src/test` |
| Browser | Playwright for every screen change | `frontend/e2e` |
| Migration | Loan-by-loan comparison report, run on every copy; the scripts are tested on a small made-up legacy data set | `tools/migration/` |

All test data is made-up. All checks run on every pull request.

## 14. What changed from the System Review page

| Review page says | This repo | Why |
|---|---|---|
| Change the legacy app in place, in 7 steps | Build new, then copy data and switch | Decided: greenfield repo |
| "Clean-up" tickets (drop old tables, rename columns, numeric keys) | Mostly not needed | The new schemas start clean |
| Java 17, two repositories | Java 21, Spring Boot 4.2, one repository | New skeleton |
| Module `reporting`; user from `JwtHelper` | Package `reports`; `CurrentUser` | Names in this repo |
| One Flyway folder per schema | One folder, scripts name the schema | As set up in T-00 |
| UAT from the `fund-enhancement` branches | One environment only (production) for now; see section 11 | Decided 2026-12-03 |
| Customer files stay on Cloudinary until T-29 | Private storage from the start (**Done**, T-29 Part A, PR #103) | A new app has no reason to start on the old store |
| Templates in a new repository | `infra/azure/` here (**Proposed**) | One place for code and set-up |

## 15. Open decisions

### Decided 2026-12-03 (owner), from [base/open-questions.md](base/open-questions.md)

Rule for all of them: **behave as the legacy app does today, but keep the value in settings or on the product so it
can change without code.**

| Topic | Decision |
|---|---|
| Interest | Flat on the original amount, as legacy |
| Rounding | Last instalment carries the difference |
| Allocation | Penalty first, then oldest instalment; keep the "apply to EMI only" toggle |
| Penalty | Configurable per product: rule type, slabs, grace, cap, start date for migrated loans |
| Overdue / NPA | Days configurable per product |
| Close with balance | Admin only, as a write-off with a comment |
| Loan products | Yes; one default product per loan type carrying today's settings |
| One person across loan types | No; customers and members stay separate |
| Agent allocation | Per loan, as legacy |
| Back-dating receipts | Limit in days, configurable |
| Cash handover | Yes; table with the ledger, screen may follow |
| Time, numbers, language | IST everywhere; readable loan and receipt numbers; English as today on an i18n base |

### Business decisions (from the review page; needed before the tickets named)

| # | Decision | Blocks |
|---|---|---|
| 1 | Penalty policy | **Decided:** configurable per product; the default products carry each loan type's current rule |
| 2 | Foreclosure rebate | **Decided:** server computes; override with permission within a cap; approval by branch manager or admin. Built _(T-12)_ |
| 3 | Business daily collection days | **Decided:** every calendar day, as legacy |
| 4 | One person across business and group | **Decided:** staff get one login; customers and members are never linked |
| 5 | How roles combine for staff in both loan types | **Decided:** a role has a loan type; a user holds any mix |
| 6 | Auto-close a loan when fully paid | **Decided:** yes; a balance can be closed only by an admin write-off |
| 7 | Azure: owner, payer, admins, environments | **Part decided:** new app only, production only, release after approval. Open: account owner, admins, approver names |
| 8 | Three schemas from the start | **Done** in this repo |
| 9 | Which figure is right when a copied loan differs from the legacy total | **Decided:** a person decides loan by loan from the difference list |

All N and Q items are decided except N6 (trial copies: until two in a row are clean), Q10 (Flyway test in the
pipeline) and the staff-trial location. Register: [decisions.md](decisions.md).

The remaining smaller questions (about 58) are listed in [base/open-questions.md](base/open-questions.md) with a
suggestion each; they are answered at spec time for the ticket they block.

### New questions raised by this draft

| # | Question | Suggestion |
|---|---|---|
| N1 | Does the **legacy** app still move to Azure? | **Decided:** only the new app |
| N2 | Field agents: Android app or phone-friendly web app? | **Decided:** as legacy, Capacitor APK downloaded from the web portal |
| N3 | Customer files: private storage from the start, copy the old files at the switch? | **Decided:** yes |
| N4 | First release: both loan types together, or business first? | **Decided:** business first |
| N5 | How much history to copy? | **Decided:** every loan, open and closed |
| N6 | How many trial copies before the switch? | Until two copies in a row give a clean comparison list |
| N7 | How does the final copy reach the production database? | **Decided:** a named person runs the scripts over VPN or a jump box |
| Q8 | Deploy on merge to `develop`, or only after approval? | **Decided:** only after a named person approves |
| Q9 | Where do migration and staff trials run? | **Decided for migration:** the owner's local machine, dump restored locally, `/migrate` from the IDE. Staff trial: settle at T-31a |
| Q10 | How are database changes tested before production, with no UAT? | Pipeline runs every Flyway script on an empty database and on a copy of the previous schema; kept in T-30 |

### Technical points to prove early (developer decisions)

| # | Point | When |
|---|---|---|
| X1 | JPA across three MySQL schemas | **Resolved 2026-12-04:** entities use `@Table(catalog = "sn_…")`, never `schema`; Hibernate's MySQL dialect drops `schema`. Rule in developer-setup; T-00 test I1 proves it |
| X2 | The ledger in two schemas: the approach in section 6 | **Resolved in T-07 _(T-07)_:** one `@MappedSuperclass` per ledger table in `ledger.domain`, concrete `@Entity` pairs with `@Table(catalog = "sn_business")` / `"sn_group"`, `LedgerRepositories.forType(loanType)` picks the set; tests I3/I10 prove identical shape and the catalog split |
| X3 | Job lock by unique key on `job_run_log` versus a library | T-00 shared pieces |
| X4 | Token and refresh-token storage | **Resolved in T-04 _(T-04)_:** both tokens in `localStorage` (`sn.session`, one code path for web and the Capacitor APK); refresh token rotated on use, only its SHA-256 hash stored; httpOnly-cookie alternative deferred to T-28 (T-04 open question 1) |
| X5 | [CLAUDE.md](../CLAUDE.md) says Spring Boot 3.5; `pom.xml` and the review page say 4.2 | Correct CLAUDE.md |
