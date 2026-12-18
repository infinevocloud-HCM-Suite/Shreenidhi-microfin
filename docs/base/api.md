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
| POST | `/api/auth/login` | `AuthController` → `LoginService.attempt(loginId, password, ip)` (`{username, password}`; `username` = user name or email, trimmed; returns a `SessionView` in stage `PWD` / `WS` / `FULL`; reads `X-Client` (WEB default, APP) and `User-Agent`, applies `session.max_active` (oldest session ends, `SESSION_ENDED`) and starts a refresh-token session for `WS` / `FULL` _(T-04)_; 401 `BAD_CREDENTIALS` / `ACCOUNT_LOCKED`, 403 `NO_ACCESS`; row lock + lockout 5 failures / 15 min) | none (public, `PublicEndpoints.PATHS`) | `authApi.login` (`LoginPage`) | T-01 |
| POST | `/api/auth/workspace` | `AuthController` → `SessionService.pick(userId, choice, sid, ctx)` (`{choice}`; 403 `WORKSPACE_NOT_ALLOWED`, `NO_ACCESS`; `FULL` session with `GrantResolver` grants + the 4 `account.*` codes; rotates the session's refresh token, 401 `SESSION_REVOKED` when the `sid` session is no longer live _(T-04)_; never writes `default_workspace` _(T-05)_) | `account.workspace.pick` | `authApi.pickWorkspace` (`SelectWorkspacePage`) | T-01, T-04, T-05 |
| PUT | `/api/auth/default-workspace` | `AuthController` → `DefaultWorkspaceService.set(user, choice)` (`{choice}` nullable `BUSINESS`/`GROUP`, `{}` clears; 403 `FORBIDDEN` in `PWD`, `WORKSPACE_NOT_ALLOWED`; writes `audit_log` `UPDATE` on change; returns `ProfileView` without modifying current token) | `account.workspace.pick` | `authApi.setDefaultWorkspace` (`SelectWorkspacePage`, `AccountPage`) | T-05 |
| POST | `/api/auth/password` | `AuthController` → `PasswordService.changeOwn(user, current, next, ip)` (`{currentPassword, newPassword}`; 400 `CURRENT_PASSWORD_WRONG`, 400 `VALIDATION_FAILED` with `PASSWORD_LENGTH` / `PASSWORD_LETTER_DIGIT` / `PASSWORD_HAS_USERNAME` / `PASSWORD_REUSED` on `newPassword`; clears `must_reset_password`, returns a new session; ends every other session `PASSWORD_CHANGED` and sets `sessions_valid_after`, so only the returned token works _(T-04)_) | `account.password.change` | `authApi.changePassword` (`PasswordForm` on `ChangePasswordPage`, `AccountPage`) | T-01 |
| GET | `/api/auth/me` | `AuthController` → `ProfileService.me(user)` (`ProfileView`: names, username, email, `phoneMasked`, employee code, designation, workspaces, workspace, `defaultWorkspace` _(T-05)_, roles, branches of the workspace, `lastLoginAt`) | `account.view` | `authApi.me` (`AccountPage`) | T-01, T-05 |
| POST | `/api/auth/logout` | `AuthController` → `LogoutService.logout(user, sid, ip)` (204; revokes the token's session `LOGOUT` and writes the `LOGOUT` row; the access token itself lives on ≤ 15 min, KNOWN_GAPS 17) | `account.logout` | `authApi.logout` (`AppLayout` user menu, idle logout, `ChangePasswordPage`) | T-01, T-04 |
| POST | `/api/auth/refresh` | `AuthController` → `RefreshService.refresh(refreshToken, ip)` (`{refreshToken}` ≤ 128 chars; one transaction, locks `user_login` then the token row; rotates the token and re-resolves grants; 401 `SESSION_EXPIRED` (unknown or expired), 401 `SESSION_REVOKED` (revoked, reuse → whole family `REUSE` + `TOKEN_REUSE` row, inactive, `must_reset_password`, workspace lost → `ACCESS_CHANGED`), 409 `REFRESH_RACE` (rotated < 10 s ago); no `login_audit` row) | none (public, `PublicEndpoints.PATHS`) | `refresh.ts` (single flight, `navigator.locks` `sn.refresh`) from `client.ts` on 401 `TOKEN_EXPIRED` | T-04 |
| GET | `/api/users/{id}/sessions` | `UserSessionController` → `SessionAdminService.list(id)` (`SessionInfo[]`: `sessionId`, `clientKind`, `device`, `ip`, `startedAt`, `lastActiveAt`, `expiresAt`, `workspace`; live sessions newest first; 404 for id 1 / unknown) | `user.session.view` | `usersApi.listSessions` (`UserSessionsPanel`) _(T-24)_ | T-04 |
| DELETE | `/api/users/{id}/sessions/{sessionId}` | `UserSessionController` → `SessionAdminService.endOne` (204; family revoked `ADMIN_ENDED`, `SESSION_ENDED` + `audit_log` rows; 404 unknown or already ended) | `user.session.end` | `usersApi.endSession` (`UserSessionsPanel`) _(T-24)_ | T-04 |
| DELETE | `/api/users/{id}/sessions` | `UserSessionController` → `SessionAdminService.endAll` (204; `SessionRevoker.revokeAll(…, ADMIN_ENDED)`: immediate cut-off via `sessions_valid_after`; own sessions allowed) | `user.session.end` | `usersApi.endAllSessions` (`UserSessionsPanel`) _(T-24)_ | T-04 |
| POST | `/api/users/{id}/password-reset` | `UserPasswordController` → `PasswordService.adminReset(id, admin, ip)` (`TemporaryPasswordView {temporaryPassword}` shown once, `Cache-Control: no-store`; unlocks and sets `must_reset_password = 1`; `audit_log` UPDATE on `user_login`; 400 `RESET_OWN_PASSWORD`, 404 for id 1 / unknown / inactive) | `user.password.reset` | `usersApi.resetPassword` (`UsersPage`, `UserFormPage`) _(T-24)_ | T-01, T-24 |
| GET | `/api/permissions` | `PermissionController` → `PermissionCatalogueService.tree()` | `permission.view` | `rolesApi.getPermissions` (`RoleFormPage`), menu (T-06) | T-03 |
| GET | `/api/roles` | `RoleController` → `RoleService.list()` (`RoleSummary[]` with `activeUserCount`, `grantCount`) | `role.view` | `rolesApi.listRoles` (`RolesPage`) | T-24 |
| GET | `/api/roles/{id}` | `RoleController` → `RoleService.get(id)` (`RoleDetail` with sorted `grants[]`) | `role.view` | `rolesApi.getRole` (`RoleFormPage`) | T-24 |
| POST | `/api/roles` | `RoleController` → `RoleService.create(req)` (201; parent closure, loan-type fit, no escalation, `audit_log`) | `role.edit` | `rolesApi.createRole` (`RoleFormPage`) | T-24 |
| PUT | `/api/roles/{id}` | `RoleController` → `RoleService.update(id, req)` (system role locked 403 `SYSTEM_ROLE_LOCKED`; narrowing revokes active holders' refresh tokens after commit; body and `POST` carry `penaltyWaiveLimit` ∅, ≥ 0, 2 decimals, null = unlimited _(T-10)_) | `role.edit` | `rolesApi.updateRole` (`RoleFormPage`) | T-24, T-10 |
| POST | `/api/roles/{id}/deactivate` | `RoleController` → `RoleService.deactivate(id)` (system role locked 403 `SYSTEM_ROLE_LOCKED`; 400 `LAST_ADMIN` if no administrator would remain; revokes active holders' refresh tokens after commit) | `role.edit` | `rolesApi.deactivateRole` (`RolesPage`) | T-24 |
| POST | `/api/roles/{id}/activate` | `RoleController` → `RoleService.activate(id)` | `role.edit` | `rolesApi.activateRole` (`RolesPage`) | T-24 |
| GET | `/api/me/menu` | `MeMenuController` → `MenuService.forCurrentUser()` (`Cache-Control: no-store`; `MenuView` with workspace- and permission-filtered `items[]`, composed `phoneBar[]` ≤ 4, `landingPath`) | `account.menu.view` | `loadMenu` (`menuSlice` via `useMenu`) | T-06 _(pending merge)_ |
| GET | `/api/roles/{id}/phone-bar` | `RolePhoneBarController` → `RolePhoneBarService.get(id)` (`RolePhoneBarView`: pinned `itemKeys[]` ordered by `slot` and `options[]` fitting role `loan_type`) | `role.view` | `rolesApi.getPhoneBar` (`PhoneBarEditor`) | T-06 _(pending merge)_ |
| PUT | `/api/roles/{id}/phone-bar` | `RolePhoneBarController` → `RolePhoneBarService.replace(id, itemKeys)` (locks role `FOR UPDATE`, validates max 4 / duplicate / unknown / desk-only / loan type / granted; writes `audit_log` `UPDATE` on `role_phone_bar` when changed) | `role.edit` | `rolesApi.putPhoneBar` (`PhoneBarEditor`) | T-06 _(pending merge)_ |
| GET | `/api/users/form-options` | `UserAdminController` → `UserAdminService.formOptions()` (active grantable roles within caller's access + caller-scoped active branches) | `user.edit` | `usersApi.getFormOptions` (`UserFormPage`, `UsersPage`) | T-24 |
| GET | `/api/users?q=&branchId=&roleId=&active=&page=&size=` | `UserAdminController` → `UserAdminService.page(query)` (excludes system user `id=1`; scoped by `DataScopes.filter(user.view)` via `UserScope`) | `user.view` | `usersApi.listUsers` (`UsersPage`) | T-24 |
| GET | `/api/users/{id}` | `UserAdminController` → `UserAdminService.get(id)` (`UserDetail` with `phoneMasked`; 403 `FORBIDDEN` outside caller scope; `id = 1` → 404) | `user.view` | `usersApi.getUser` (`UserFormPage` view mode) | T-24 |
| GET | `/api/users/{id}/edit` | `UserAdminController` → `UserAdminService.getForEdit(id)` (`UserEditView` with unmasked `phone` for edit) | `user.edit` | `usersApi.getUserForEdit` (`UserFormPage` edit mode) | T-24 |
| POST | `/api/users` | `UserAdminController` → `UserAdminService.create(req)` (201 `Cache-Control: no-store`, `UserCreated` with one-time `temporaryPassword`; `must_reset_password = 1`) | `user.edit` | `usersApi.createUser` (`UserFormPage`) | T-24 |
| PUT | `/api/users/{id}` | `UserAdminController` → `UserAdminService.update(id, req)` (blocks `OWN_ACCESS_CHANGE`, `LAST_ADMIN`, `SINGLE_BRANCH`, out-of-scope edits, `UserAccessChangeGuard`; revokes sessions on narrowed access) | `user.edit` | `usersApi.updateUser` (`UserFormPage`) | T-24 |
| POST | `/api/users/{id}/deactivate` | `UserAdminController` → `UserAdminService.deactivate(id, reason)` (blocks self-deactivation and `LAST_ADMIN`; revokes all refresh tokens after commit) | `user.deactivate` | `usersApi.deactivateUser` (`UserFormPage`) | T-24 |
| POST | `/api/users/{id}/activate` | `UserAdminController` → `UserAdminService.activate(id)` (re-checks branch/role rules before activating) | `user.deactivate` | `usersApi.activateUser` (`UserFormPage`) | T-24 |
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
| GET | `/api/loans/by-number?loanNumber=` | `ReceiptController` → `ReceiptQueryService.findLoanByNumber` (query param because loan numbers contain `/`; out of scope = unknown → 404) | `collection.view` | `receiptsApi.findLoanByNumber` (Record receipt) | T-08 |
| GET | `/api/loans/{loanId}/dues?asOf=&amount=&emiOnly=` | `ReceiptController` → `PostingService.dues` (writes nothing; same `DuesCalculator` as posting; with `amount` returns the allocation plan) | `collection.record` (scoped) | `receiptsApi.getDues` (`useDues`, Record receipt) | T-08 |
| POST | `/api/loans/{loanId}/receipts` | `ReceiptController` → `PostingService.postReceipt` (201 + `Location`; replay of the same `requestId` → 200 same receipt; lock loan → branch → number_sequence; receipt, allocations, instalment cache, `cached_outstanding`, journal entry, `ReceiptPosted` → audit row in one transaction; back-date needs `collection.backdate` + product limit, `emiOnly` needs `collection.emi_only`, `collectedBy` ≠ self needs `collection.record_for_other`) | `collection.record` (scoped) | `receiptsApi.postReceipt` (Record receipt) | T-08; reference re-use after a reversal (`<ref>/<n>`) _(T-38)_ |
| GET | `/api/loans/{loanId}/receipts?page=&size=` | `ReceiptController` → `ReceiptQueryService.list` (newest first) | `collection.view` (scoped) | — (T-20 Collection screen) | T-08 |
| GET | `/api/receipts/{id}` | `ReceiptController` → `ReceiptQueryService.get` (allocations, snapshot balances, collector names; out of scope → 404; adds `reversesReceiptId/Number`, `reversalReason`, `reversedByReceiptId/Number/Date`, `reversedByReason`, `reversedByUserId/Name`, `journalEntryId` of the RECEIPT or REVERSAL entry, `reversal {canRequest, canReportBounce, pendingRequestId, blockedReason, windowEndsOn, bounceWindowEndsOn}` _(T-38)_) | `collection.view` (scoped) | `receiptsApi.getReceipt` (Receipt page) | T-08 |
| GET | `/api/receipts/by-number?receiptNumber=` | `ReceiptController` → `ReceiptQueryService.receiptByNumber` (numbers contain `/`, so a query parameter; out of scope → 404) | `collection.view` (scoped) | `receiptsApi.getReceiptByNumber` (`ReversalsPage` find-receipt box) | T-38 |
| POST | `/api/receipts/{receiptId}/reversal-requests` | `ReversalController` → `ReversalService.request` (201 + `Location`; locks the loan first; rules 2, 4–7: `NOT_A_CHEQUE`, `RECEIPT_IS_REVERSAL`, `RECEIPT_ALREADY_REVERSED`, `REVERSAL_ALREADY_PENDING`, `REVERSAL_WINDOW_PASSED`, `LOAN_NOT_REVERSIBLE`, `RECEIPT_CHARGE_WAIVED` → 409; reason 10–500) | `collection.reversal.request` (scoped) | `reversalsApi` (`ReversalRequestDialog` on the Receipt page) | T-38 |
| GET | `/api/receipt-reversals?status=&page=&size=` | `ReversalController` → `ReversalQueryService.list` (default PENDING, oldest first; other statuses newest first; ALL / BRANCH / OWN = requested by the caller; `canDecide`, `canCancel`, `selfApproved` per row) | `collection.reversal.view` (scoped) | `reversalsApi` (`ReversalsPage`) | T-38 |
| GET | `/api/receipt-reversals/{id}` | `ReversalController` → `ReversalQueryService.get` (row + the original's allocations + bounce charge if approved; out of scope → 404) | `collection.reversal.view` (scoped) | `reversalsApi` (`ReversalDetailDrawer`) | T-38 |
| POST | `/api/receipt-reversals/{id}/approve` | `ReversalController` → `ReversalService.approve` → `ReversalPostingService.post` (lock loan → request → number_sequence; maker ≠ checker unless both actions at ALL, else 403 `REVERSAL_SELF_APPROVAL`; re-checks rules 4, 6, 7; mirror receipt and allocations, instalments and `cached_outstanding` unwound, REVERSAL journal entry, BOUNCE charge from `receipt.bounce_charge`; `ReceiptReversed` → loan status reopen / worsen and audit) | `collection.reversal.approve` (scoped) | `reversalsApi` (`ReversalsPage`) | T-38 |
| POST | `/api/receipt-reversals/{id}/reject` | `ReversalController` → `ReversalService.reject` (note required → 400 `DECISION_NOTE_REQUIRED`; same self-approval rule; `REVERSAL_NOT_PENDING` → 409) | `collection.reversal.approve` (scoped) | `reversalsApi` (`ReversalsPage`) | T-38 |
| POST | `/api/receipt-reversals/{id}/cancel` | `ReversalController` → `ReversalService.cancel` (maker only, else 403; out of scope → 404; `REVERSAL_NOT_PENDING` → 409) | `collection.reversal.request` (scoped) | `reversalsApi` (`ReversalsPage`) | T-38 |
| GET | `/api/ledger/trial-balance?asOf=&book=BUSINESS\|GROUP\|BOTH` | `TrialBalanceController` → `JournalService.trialBalance` (Σ debit − Σ credit per account, `entry_date ≤ asOf`; BOTH = union; book not checked against the user's workspaces, KNOWN_GAPS 26) | `ledger.trial_balance.view` | `receiptsApi.getTrialBalance` (Trial balance) | T-08 |
| GET | `/api/loans/{loanId}/penalties?status=ALL\|UNPAID\|PARTLY_PAID\|PAID\|WAIVED` | `PenaltyController` → `PenaltyQueryService.list` (status derived from allocations and WAIVER rows; counts per filter, `unpaidTotal`, totals, `canWaive`, `waiveLimit`, `waivable` per row; open rows first; out of scope → 404) | `penalty.view` (scoped) | `penaltiesApi.list` (`usePenaltyList`, Penalties page) | T-10 |
| POST | `/api/loans/{loanId}/penalties/{chargeId}/waive` | `PenaltyController` → `PenaltyService.waive` (201; locks the loan first, then scope → 404, `LOAN_NOT_OPEN` / `NOT_A_PENALTY` / `PENALTY_NOT_OPEN` 409, role limit → 403 `WAIVE_LIMIT_EXCEEDED`, reason 5–200 → 400 `WAIVE_REASON_REQUIRED`; WAIVER row + WAIVER journal entry + audit REVERSE row) | `penalty.waive` (scoped) | `penaltiesApi.waive` (`WaiveDialog`) | T-10 |
| GET | `/api/loans/{loanId}/status` | `LoanStatusController` → `LoanStatusQueryService.panel` (status, since, DPD, product thresholds, outstanding, closed on, history newest first, `canWriteOff`; unknown / out of scope → 404) | `loan.status.view` (scoped) | `loanStatusApi.getStatus` (`useLoanStatus`, Loan status page) | T-11 |
| GET | `/api/loans/{loanId}/write-off/preview` | `LoanStatusController` → `WriteOffService.preview` (principal, interest, penalty, fee, total as of today; writes nothing; 404; `LOAN_NOT_OPEN` / `NOTHING_OWED` 409) | `loan.write_off` (scoped) | `loanStatusApi.getWriteOffPreview` (`WriteOffDialog`) | T-11 |
| POST | `/api/loans/{loanId}/write-off` | `LoanStatusController` → `WriteOffService.writeOff` (201; `{comment, expectedTotal}`; missing total → 400 `VALIDATION_FAILED`; locks the loan first, then scope → 404, `LOAN_NOT_OPEN` 409, comment 10–500 → 400 `WRITE_OFF_COMMENT_REQUIRED`, `NOTHING_OWED` 409, total changed → 409 `WRITE_OFF_AMOUNT_CHANGED` with `currentTotal`; WRITE_OFF charge + journal entry, loan WRITTEN_OFF, history, audit STATUS + POST) | `loan.write_off` (scoped) | `loanStatusApi.writeOff` (`WriteOffDialog`) | T-11 |
| GET | `/api/business/agent-assignments/agents?branchId=` | `AgentAssignmentController` → `AgentAssignmentQueryService.agents` (holders of `agent_assignment.hold` in the scoped branches with held and temporary counts over current rows; OWN → only the caller) | `agent_assignment.view` (scoped) | `agentAllocationApi.agents` (`AgentAllocationPage`) | T-36 |
| GET | `/api/business/agent-assignments/loans?branchId=&agentUserId=&filter=ALL\|ASSIGNED\|UNASSIGNED\|TEMPORARY&q=&page=&size=` | `AgentAssignmentController` → `AgentAssignmentQueryService.loans` (assignable loans ACTIVE / OVERDUE / NPA / WRITTEN_OFF in scope, sorted by loan number, size ≤ 200; `q` = loan number only, KNOWN_GAPS 29; OWN → `BusinessOwnLoans.spec`) | `agent_assignment.view` (scoped) | `agentAllocationApi.loans` | T-36 |
| GET | `/api/business/agent-assignments/loans/{loanId}/history` | `AgentAssignmentController` → `AgentAssignmentQueryService.history` (newest first, with names; out of scope → 403) | `agent_assignment.view` (scoped) | `agentAllocationApi.history` (`HistoryDialog`) | T-36 |
| GET | `/api/business/agent-assignments/eligible-agents?loanId=` or `?branchId=` | `AgentAssignmentController` → `AgentEligibility.eligibleAgents` (exactly one parameter, else 400) | `agent_assignment.manage` (BRANCH/ALL; OWN → 403 `SCOPE_NOT_ALLOWED`) | `agentAllocationApi.eligibleAgents` (`AssignDialog`) | T-36 |
| POST | `/api/business/agent-assignments/assign` | `AgentAssignmentController` → `AgentAssignmentService.assign` (all or nothing, 1–500 loans, loans locked by id; 400 `LOAN_NOT_ACTIVE` / `AGENT_NOT_ELIGIBLE` / `COVER_END_DATE_INVALID` / `KIND_REQUIRED` / `BATCH_SIZE`, 409 `ALREADY_ASSIGNED` / `CONCURRENT_CHANGE`; audit `AGENT_ASSIGNMENT_ASSIGN`) | `agent_assignment.manage` (BRANCH/ALL) | `agentAllocationApi.assign` | T-36 |
| POST | `/api/business/agent-assignments/move` | `AgentAssignmentController` → `AgentAssignmentService.move` (`loanIds` or `fromAgentUserId` = every assignable loan of that agent in scope; old row ends today − 1 `MOVED`, new row from today; TEMPORARY reverts to the permanent holder; 400 `NOT_ASSIGNED` / `SAME_AGENT` / `INVALID_MOVE_REQUEST`) | `agent_assignment.manage` (BRANCH/ALL) | `agentAllocationApi.move` | T-36 |
| POST | `/api/business/agent-assignments/remove` | `AgentAssignmentController` → `AgentAssignmentService.remove` (ends current rows `REMOVED`; loans without one come back in `notAssignedLoanIds`) | `agent_assignment.manage` (BRANCH/ALL) | `agentAllocationApi.remove` | T-36 |
| GET | `/api/business/customers?q=&branchId=&status=&needsReview=&page=&size=&sort=` | `CustomerController` → `CustomerQueryService.list` (scope ALL/BRANCH/OWN; OWN = created by the caller or agent on a loan of the customer whose assignment covers today; masked Aadhaar/PAN; unknown `status` → 400 `INVALID_FILTER`) | `customer.view` (scoped) | `customersApi.list` (`CustomersPage`) | T-33 |
| GET | `/api/business/customers/lookup?aadhaar=\|phone=` | `CustomerController` → `CustomerQueryService.lookup` (all branches; one hit with `inScope` so out-of-scope hits show only number, masked name and branch) | `customer.lookup` | `customersApi.lookup` (`CustomerDialog`) | T-33 |
| GET | `/api/business/customers/{id}` | `CustomerController` → `CustomerQueryService.get` (out of scope → 404; full Aadhaar/PAN only with `customer.view_full_id`) | `customer.view` (scoped) | `customersApi.get` | T-33 |
| POST | `/api/business/customers` | `CustomerController` → `CustomerService.create` (201; Verhoeff Aadhaar, phone, PAN, age; number from `NumberGenerator`; duplicates → 409 `AADHAAR_EXISTS` / `PHONE_EXISTS` / `PAN_EXISTS`; audit `CREATE`) | `customer.create` (scoped to branch) | `customersApi.create` (`CustomerDialog`) | T-33 |
| PUT | `/api/business/customers/{id}` | `CustomerController` → `CustomerService.update` (contact, address, business; `version` check; audit `UPDATE`) | `customer.edit` (scoped) | `customersApi.update` (`CustomerDialog`) | T-33 |
| PUT | `/api/business/customers/{id}/identity` | `CustomerController` → `CustomerService.updateIdentity` (name, date of birth, Aadhaar, phone, PAN with reason; clears `needs_review` when valid; no change → no audit row) | `customer.edit_identity` (scoped) | `customersApi.updateIdentity` (`CustomerIdentityDialog`) | T-33 |
| PUT | `/api/business/customers/{id}/status` | `CustomerController` → `CustomerService.changeStatus` (reason 5–200; same status → 400 `STATUS_UNCHANGED`; audit `STATUS`; loans untouched) | `customer.status` (scoped) | `customersApi.changeStatus` (`CustomerStatusDialog`) | T-33 |
| GET | `/api/business/customers/{id}/profile` | `CustomerController` → `CustomerQueryService.profile` (customer, active files, loans: number, branch, status, principal, dates) | `customer.view` (scoped) | `customersApi.profile` (`CustomerProfilePage`) | T-33 |
| GET | `/api/business/customers/{id}/files?includeRemoved=` | `CustomerController` → `CustomerFileService.list` | `customer.view` (scoped) | `customersApi.listFiles` (`CustomerFilesPanel`) | T-33 |
| POST | `/api/business/customers/{id}/files` | `CustomerController` → `CustomerFileService.upload` (201; multipart `fileType` + `file`; `FileUploadService` checks and compression; max 30 active files) | `customer.edit` (scoped) | `customersApi.uploadFile` (`CustomerFilesPanel`) | T-33 |
| GET | `/api/business/customers/{id}/files/{fileId}/link` | `CustomerController` → `CustomerFileService.link` (short-lived HMAC view link, T-25) | `customer.view` (scoped) | `customersApi.fileLink` (`CustomerFilesPanel`) | T-33 |
| POST | `/api/business/customers/{id}/files/{fileId}/remove` | `CustomerController` → `CustomerFileService.remove` (soft remove with reason; audit) | `customer.edit` (scoped) | `customersApi.removeFile` (`CustomerFilesPanel`) | T-33 |
| POST | `/api/business/agent-assignments/loans/{loanId}/end-cover` | `AgentAssignmentController` → `AgentAssignmentService.endCover` (current row must be TEMPORARY, else 400 `NOT_A_COVER`; ends `COVER_ENDED`, then a PERMANENT row for the revert agent from today if still eligible, else the pool) | `agent_assignment.manage` (BRANCH/ALL) | `agentAllocationApi.endCover` | T-36 |
| POST | `/api/loans/quote` | `QuoteController` → `ScheduleService.preview(...)` (writes nothing; product of another workspace or inactive → 404; `rows[]` only with `includeRows`) | `loan.quote` (a custom rate also needs `loan.rate.override` and the product flag, else the product rate is used) | `quoteApi.quote` (`useQuote`, EMI Calculator) | T-09 |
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
| GET | `/api/states?q=&active=&page=&size=` | `StateController` → `StateService.page(query)` (`size` 10–100, `q` ≤ 60; sorted by name; `activeRegions` per row) | `location.view` | `locationsApi.listStates` (States tab) | T-23 |
| GET | `/api/states/{id}` | `StateController` → `StateService.get(id)` | `location.view` | `locationsApi.getState` | T-23 |
| POST | `/api/states` | `StateController` → `StateService.create(req)` (201; code upper-cased and immutable; 409 `STATE_CODE_TAKEN` / `STATE_NAME_TAKEN`) | `location.edit` | `locationsApi.createState` | T-23 |
| PUT | `/api/states/{id}` | `StateController` → `StateService.update(id, req)` (name only) | `location.edit` | `locationsApi.updateState` | T-23 |
| POST | `/api/states/{id}/deactivate`, `/activate` | `StateController` → `StateService.deactivate/activate(id)` (400 `HAS_ACTIVE_CHILDREN` while a region is active) | `location.edit` | `locationsApi` | T-23 |
| GET | `/api/regions?q=&stateId=&active=&page=&size=` | `RegionController` → `RegionService.page(query)` (sorted by state, then name; `activeBranches` per row) | `location.view` | `locationsApi.listRegions` (Regions tab) | T-23 |
| GET | `/api/regions/{id}` | `RegionController` → `RegionService.get(id)` | `location.view` | `locationsApi.getRegion` | T-23 |
| POST / PUT | `/api/regions`, `/api/regions/{id}` | `RegionController` → `RegionService.create/update` (parent state locked; 400 `PARENT_INACTIVE`; 409 `REGION_CODE_TAKEN` / `REGION_NAME_TAKEN` within the state; move audited) | `location.edit` | `locationsApi.createRegion/updateRegion` | T-23 |
| POST | `/api/regions/{id}/deactivate`, `/activate` | `RegionController` → `RegionService.deactivate/activate(id)` (`HAS_ACTIVE_CHILDREN`; `PARENT_INACTIVE`) | `location.edit` | `locationsApi` | T-23 |
| GET | `/api/branches?q=&stateId=&regionId=&branchType=&active=&page=&size=` | `BranchController` → `BranchService.page(query)` (`activeUsers`; `openLoans` summed from `BranchStatsContributor` beans, `null` with none) | `location.view` | `locationsApi.listBranches` (Branches tab) | T-23 |
| GET | `/api/branches/{id}` | `BranchController` → `BranchService.get(id)` | `location.view` | `locationsApi.getBranch` | T-23 |
| POST / PUT | `/api/branches`, `/api/branches/{id}` | `BranchController` → `BranchService.create/update` (parent region locked; 409 `BRANCH_CODE_TAKEN` / `BRANCH_NAME_TAKEN` / `RECEIPT_PREFIX_TAKEN`; narrowing `branchType` → 400 `BRANCH_TYPE_IN_USE`, `BRANCH_TYPE_USERS`, guard codes) | `location.edit` | `locationsApi.createBranch/updateBranch` | T-23 |
| POST | `/api/branches/{id}/deactivate`, `/activate` | `BranchController` → `BranchService.deactivate/activate(id)` (guard codes; after commit revokes sessions of linked logins, `ACCESS_CHANGED`) | `location.edit` | `locationsApi` | T-23 |
| GET | `/api/locations/options` | `LocationOptionsController` → `LocationOptionsService.options()` (active states, regions, branches of the workspace or BOTH; no workspace → 403) | `location.read` or `location.view` | Regions/Branches tab filters, dialogs; pickers on other screens | T-23 |
| GET | `/api/files/view?key=&exp=&sig=` | `FileViewController` (verifies HMAC link bound to the opening user + expiry, streams `.jpg`/`.png`/`.pdf` with `inline`, `nosniff`, `no-store`, `Content-Length`; `403 FILE_LINK_INVALID`/`FILE_LINK_EXPIRED`, `404 NOT_FOUND`) | `account.file.view` | `DocumentPreviewDialog` | T-25 |
| GET | `/api/me/branches?permission=` | `MyBranchesController` → `MyBranchesService.forPermission(code)` (returns `{scope, branches}`; only branch-scoped permissions with `ALL` grant return all active workspace/BOTH branches, otherwise `BRANCH`/`OWN`/null/unscoped permissions return `BRANCH`/`OWN` with active `CurrentUser.branchIds()`, sorted name/code; `400 VALIDATION_FAILED`, `403 FORBIDDEN`) | `account.branches` | `useMyBranches` RTK Query (`FilterBar`) | T-25 |
| GET / POST | `/api/dev/links/{id}`, `/api/dev/upload` _(`dev` profile only)_ | `DevSharedKitController` (dev-only sample preview links `1`/`2`/`expired` + multipart upload via `FileUploadService.store` for M1/M2 manual testing) | `home.view` | `SharedKitPage` | T-25 |

Upload endpoints in later feature tickets call `FileUploadService.store` and pass through T-25 upload error codes (`400 FILE_EMPTY`, `FILE_TYPE_NOT_ALLOWED`, `IMAGE_TOO_LARGE_DIMENSIONS`; `413 FILE_TOO_LARGE`; `422 IMAGE_NOT_COMPRESSIBLE`; `503 UPLOAD_BUSY`) _(T-25)_.

T-32 endpoints work on the caller's workspace loan type (`CurrentUser.loanType()`); a product of the other loan
type is 404 and no endpoint takes a `loanType` parameter. Rule errors (`RANGES_MISMATCH`, `INVALID_VALUE`,
`FY_DATES`, `HOLIDAY_IN_PAST`, `LOOKUP_NOT_EDITABLE`, `INVALID_YEAR`, …) are 400 `RuleViolationException` with
`errors[]` per field or row; `DEFAULT_PRODUCT` (deactivating the default) and stale `version` are 409. Action codes
are the constants in `core/settings/SettingsPermissions.java` _(T-32)_.

`SecurityConfig` requires an authenticated principal for everything under `/api/**` except `PublicEndpoints.PATHS`
(`POST /api/auth/login`, `POST /api/auth/refresh` _(T-04)_) and actuator health/info; anything else is `denyAll` (T-03). The principal comes from
`AccessTokenFilter` (`common.security.token`): it verifies the HS256 `Bearer` JWT (key `APP_JWT_SECRET`, `iss`, `exp`,
30 s leeway) and builds `CurrentUser` through `AccessAuthentications.from`; a bad token is 401 `UNAUTHENTICATED`, an
expired one 401 `TOKEN_EXPIRED` (the client refreshes only on this code), no header is anonymous. After the JWT check
`SessionGuard.accepts(userId, iat)` (`CachedSessionGuard`, Caffeine, `app.auth.session-check-seconds` = 30, evicted by
`revokeAll`) refuses an inactive login / user or `iat < sessions_valid_after` with 401 `SESSION_REVOKED`, so deactivation
and admin cut-off apply within 30 s on every instance _(T-04)_. All `/api/auth/**` responses carry `Cache-Control: no-store` _(T-01)_.
Every handler must carry
`@PreAuthorize("hasAuthority('<code>')")` or `hasAnyAuthority(...)` with codes from the catalogue; `ArchitectureTest`,
`PreAuthorizeRulesTest` and `EndpointSecurityTest` (401 / 403 / allowed per handler) fail the build otherwise _(T-03)_.

### Login contract (built by T-01)

The T-00 shell's contract as T-01 built it; `authSlice.sessionStarted` takes every session response (login, workspace
pick, password change) and `loggedOut` runs after the logout call even when it fails _(T-01)_.

| Method | Path | Request | Response |
|---|---|---|---|
| POST | `/api/auth/login` | `{username, password}` (`username` = user name or email) | `200 SessionView`: stage `PWD` (`mustResetPassword: true`, `workspace` null, actions = `account.view`, `account.password.change`, `account.logout`), `WS` (`workspace` null, two workspaces, the 4 `account.*` codes) or `FULL` (one workspace → straight in) |
| POST | `/api/auth/workspace` | `{choice}` (`BUSINESS` / `GROUP`; not `loanType`, T-03 rule 12) | `200 SessionView` `FULL` with `workspace`, `actions`, `user.branchIds` set; also used to switch from a `FULL` token |
| POST | `/api/auth/password` | `{currentPassword, newPassword}` | `200 SessionView` (`PWD` → `WS` or `FULL`; `FULL` → same workspace re-resolved) |
| GET | `/api/auth/me` | — | `200 ProfileView` (includes `defaultWorkspace` _(T-05)_) |
| PUT | `/api/auth/default-workspace` | `{choice}` (`BUSINESS`, `GROUP`, or `null`) | `200 ProfileView` (sets or clears starting workspace without changing current token _(T-05)_) |
| POST | `/api/auth/logout` | — | `204`; the session is revoked on the server _(T-04)_ |
| POST | `/api/auth/refresh` | `{refreshToken}` | `200 SessionView` with new `accessToken` and `refreshToken`; 401 `SESSION_EXPIRED` / `SESSION_REVOKED` → `/login?reason=expired|revoked`; 409 `REFRESH_RACE` → re-read `sn.session` _(T-04)_ |

`Session` = `{accessToken, expiresAt, refreshToken, refreshExpiresAt, idleMinutes, user: {id, username, displayName, workspaces: ('BUSINESS'|'GROUP')[], branchIds, defaultWorkspace?, workspaceRoles? _(T-05)_},
workspace, actions: string[], mustResetPassword}` (`refreshToken` / `refreshExpiresAt` null for `PWD`; `idleMinutes` 30 WEB / 720 APP from `session.*` settings _(T-04)_) (`frontend/src/shared/api/types.ts`). Token: HS256 JWT, claims `iss`,
`iat`, `exp`, `jti`, `st` (stage), `un`, `dn`, `uid`, `sid` (session = `refresh_token.family_id`, absent for `PWD` _(T-04)_), and for `FULL` the T-03 claims `ws`, `br`, `pm`; life
`app.auth.token.access-minutes` (default **15**, allowed 5–60, was 720 _(T-04)_) for `WS` / `FULL`, 15 minutes for `PWD`. Every call carries `X-Client: WEB` (`VITE_CLIENT_KIND`; `APP` in the Capacitor build, T-30) _(T-04)_. The four `account.*` codes are
implicit from the token stage (`ImplicitGrants`, mirrored by `core.auth.AccountPermissions.IMPLICIT`), not from roles;
`user.password.reset` (`CorePermissions`) is a real grant held by `ADMIN` _(T-01)_.
