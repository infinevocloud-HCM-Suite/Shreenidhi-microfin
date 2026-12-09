# T-05 Spec Checklist

| item | spec line | code file:line | test file:line | done |
|---|---|---|---|---|
| **Rule 1:** `RoleRules.fits(roleLoanType, permLoanType)` + `checkGrants` (`PERMISSION_LOAN_TYPE`, `PERMISSION_UNKNOWN`) | spec §2 L47–53, §8 L213–214 | | | |
| **Rule 2:** `RoleRules.checkLoanTypeChange(roleId, next)` (`SYSTEM_ROLE_LOCKED` on `system_role=1`, `PERMISSION_LOAN_TYPE`) | spec §2 L54–58, §8 L216–217 | | | |
| **Rule 3:** All seeded `sn_core.role_permission` rows satisfy `RoleRules.fits` (`RoleGrantConsistencyIT`) | spec §2 L59–60 | | | |
| **Rule 4:** `UserAccessRules.check(roleIds, branchIds)` (`ROLE_INACTIVE`, `NO_ROLE`, `BRANCH_OUTSIDE_WORKSPACES`) | spec §2 L64–70, §8 L219–223 | | | |
| **Rule 5:** No role pick at login; all active workspace roles combine | spec §2 L71–72 | | | |
| **Rule 6:** `users.default_workspace` CHECK (`NULL`, `BUSINESS`, `GROUP`) | spec §2 L76–77, §5 L147–153 | | | |
| **Rule 7:** `Workspaces.effectiveDefault(userId)` (`default_workspace` only when 2 workspaces and in `of(userId)`, else `null`; ignore without clearing) | spec §2 L78–80, §8 L225–226 | | | |
| **Rule 8:** `SessionService.open` with 2 workspaces: effective default set → `pick(userId, default)` (`FULL`); else `WS` (also after `PWD` password change) | spec §2 L81–84, §8 L228–231 | | | |
| **Rule 9 & 12:** `PUT /api/auth/default-workspace` guarded by `account.workspace.pick`; `PWD` → 403 `FORBIDDEN`; invalid choice → 403 `WORKSPACE_NOT_ALLOWED`; `PESSIMISTIC_WRITE` lock; `audit_log` `UPDATE` on `users` (`{defaultWorkspace}`); idempotent on same value (200, no audit) | spec §2 L85–92, L101–102, §7 L198, §8 L233–236 | | | |
| **Rule 10:** `POST /api/auth/workspace` never modifies `default_workspace` | spec §2 L93–94 | | | |
| **Rule 11:** `SessionUser` gains `defaultWorkspace` & `workspaceRoles` (sorted names per workspace, `BOTH` under both; empty/null in `PWD`); `ProfileView` gains `defaultWorkspace` | spec §2 L98–100, §6 L174, L177–178, §7 L199–200 | | | |
| **Migration:** `V7__T-05_default_workspace_check.sql` (`ALTER TABLE sn_core.users ADD CONSTRAINT ck_users_default_workspace CHECK (...)`) | spec §5 L147–153 | | | |
| **Domain/Repos:** `RuleViolation`, `DefaultWorkspaceRequest(choice)`, `UserRepository` lock method, `UserRoleRepository.findActiveRoleRefs`, `RolePermissionRepository.findPermissionLoanTypes`, `RoleRepository.findAllByIdIn`, `BranchRepository.findAllByIdIn` | spec §6 L169–182 | | | |
| **FE Types & API:** `SessionUser` (`defaultWorkspace`, `workspaceRoles`), `ProfileView` (`defaultWorkspace`), `authApi.setDefaultWorkspace` | spec §6 L188–189 | | | |
| **FE SelectWorkspacePage:** `"As: ..."` role list per card; `"Always start here"` checkbox; `POST /workspace` then `PUT /default-workspace`; snackbar on failure + still navigates | spec §6 L190, §9 L244–254 | | | |
| **FE AccountPage & i18n:** roles grouped under Business / Group headings (`BOTH` under both); `"Start in"` select when 2 workspaces (`Ask each time`/`Business`/`Group`), hidden for 1; i18n keys | spec §6 L191–192, §9 L255–258 | | | |
| **U1:** `RoleRulesTest.fits` — all 9 `(role, permission)` pairs | spec §11 L287 | | | |
| **U2:** `RoleRulesTest.checkLoanTypeChange` — system role → `SYSTEM_ROLE_LOCKED`; non-system holding mismatch → `PERMISSION_LOAN_TYPE`; matching → empty | spec §11 L288 | | | |
| **U3:** `UserAccessRulesTest` — BOTH branch ok, GROUP branch refused, inactive role, only inactive roles, unknown branch id | spec §11 L289 | | | |
| **U4:** `WorkspacesTest` — `[BOTH Branch manager, GROUP Field officer]` → `{BUSINESS:[Branch manager], GROUP:[Branch manager, Field officer]}`; effectiveDefault cases | spec §11 L290 | | | |
| **U5:** `SessionServiceTest.open` — 2 workspaces + default GROUP → `pick(GROUP)` (`FULL`); no default → `WS`; `mustReset` → `PWD` | spec §11 L291 | | | |
| **I1:** Flyway V1..V7 on empty DB — `ck_users_default_workspace` rejects `'BOTH'`, allows `NULL`/`BUSINESS`/`GROUP`; T-03 & T-01 I1 pass | spec §11 L297 | | | |
| **I2:** `RoleGrantConsistencyIT` — every `role_permission` row passes `RoleRules.fits` | spec §11 L298 | | | |
| **I3:** `POST /api/auth/login` — BOTH + GROUP role, `default_workspace=GROUP` → 200, `workspace=GROUP`, `FULL`, `defaultWorkspace=GROUP`, `workspaceRoles` *(T-04 `refresh_token.workspace` deferred)* | spec §11 L299 | | | |
| **I4:** `POST /api/auth/login` — same person, `default_workspace=NULL` → `workspace=null`, `WS`, `workspaceRoles` filled | spec §11 L300 | | | |
| **I5:** `POST /api/auth/login` — BUSINESS only, `default_workspace=GROUP` → `workspace=BUSINESS`, `defaultWorkspace=null` | spec §11 L301 | | | |
| **I6:** `PUT /api/auth/default-workspace` — `WS` token `BUSINESS` → 200, DB updated, 1 `audit_log` `UPDATE`; repeat → 200, no new audit; `null` → DB NULL | spec §11 L302 | | | |
| **I7:** `PUT /api/auth/default-workspace` — `GROUP` by BUSINESS-only user → 403 `WORKSPACE_NOT_ALLOWED`, DB unchanged | spec §11 L303 | | | |
| **I8:** `PUT /api/auth/default-workspace` — `PWD` token → 403 `FORBIDDEN`; no token → 401 `UNAUTHENTICATED` | spec §11 L304 | | | |
| **I9:** `PUT /api/auth/default-workspace` — `{"choice":"BOTH"}` with `FULL` token → 400 `VALIDATION_FAILED` | spec §11 L305 | | | |
| **I10:** `POST /api/auth/password` out of `PWD` — 2 workspaces, default `BUSINESS` → 200 `FULL` in `BUSINESS` | spec §11 L306 | | | |
| **I11:** `POST /api/auth/workspace` (`BUSINESS`) when `FULL` in `GROUP` with default `GROUP` → 200 `BUSINESS`, DB `default_workspace` still `GROUP` | spec §11 L307 | | | |
| **I12:** `UserAccessRulesIT` — DB rows: BUSINESS role + GROUP branch / inactive branch → `BRANCH_OUTSIDE_WORKSPACES`; BOTH role + GROUP branch → valid | spec §11 L308 | | | |
| **I13:** `RoleRulesIT` — test code `test.group_only`, non-system BOTH→BUSINESS/GROUP, `ADMIN`→GROUP `SYSTEM_ROLE_LOCKED`, unknown code `PERMISSION_UNKNOWN` | spec §11 L309 | | | |
| **I14:** T-03 security checks over all handlers — 401 without token, 403 without `account.workspace.pick`; `DefaultWorkspaceRequest` has no banned `workspace` field | spec §11 L310 | | | |
| **P1–P6:** `frontend/e2e/T-05-combined-roles.spec.ts` — cards `"As: …"`, `"Always start here"` + `PUT`, `PUT` 500 snackbar + navigates, My account grouped roles + `"Start in"` `null`, hidden for 1 workspace, direct login skipping `/select-workspace` + Switch workspace menu | spec §11 L316–321 | | | |
