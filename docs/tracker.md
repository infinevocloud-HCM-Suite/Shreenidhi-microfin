# Tracker

Status of every target-state ticket and how each developer is doing. Rows come from
[review/07-tickets-target.md](review/07-tickets-target.md). Skills update it: `/design` (SPEC-DRAFT), approval (APPROVED,
Spec approved), `/build` (IN-BUILD, Developer, Build start), `/fix` (Fix loops), `/ship` (PR-OPEN, PR, PR opened,
Review rounds), `/docs-sync merged` (MERGED, Merged). After any change run `node .claude/scripts/tracker.js report`.

Status values: NOT-STARTED · SPEC-DRAFT · APPROVED · IN-BUILD · PR-OPEN · MERGED · BLOCKED · ABANDONED. Estimates: S = 2, M = 4, L = 8, XL = 18 working days. Dates are YYYY-MM-DD.
Working days count Monday to Saturday.

<!-- summary:start -->
## Summary _(generated 2026-12-17)_

| Status | Tickets |
| --- | --- |
| NOT-STARTED | 25 |
| APPROVED | 5 |
| MERGED | 16 |
| ABANDONED | 7 |
| **Total** | **53** |

Progress: 118 of 358 estimated days merged (33%).

| Phase | Tickets | Merged | In progress | Est. days |
| --- | --- | --- | --- | --- |
| A. Foundation | 12 | 12 | 0 | 76 |
| B. Money | 8 | 4 | 1 | 58 |
| C. Business loans | 8 | 0 | 1 | 104 |
| D. Migration and Azure | 7 | 0 | 3 | 58 |
| E. Business go-live | 1 | 0 | 0 | 4 |
| F. Group loans | 6 | 0 | 0 | 40 |
| G. Later | 4 | 0 | 0 | 18 |
| Dropped | 7 | 0 | 0 | 0 |
<!-- summary:end -->

## Tickets

| ID | Ticket | Loan type | Priority | Phase | Size | Est. days | Depends on | Status | Developer | Reviewer | Spec approved | Build start | PR | PR opened | Merged | Fix loops | Review rounds | Notes |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| T-00 | Shared pieces: frontend shell, i18n and formatter, CurrentUser, errors, who-did-it, FileStore and Mailer interfaces, job lock, safe logging, masking | Both | High | A. Foundation | L | 8 | none | MERGED | Sayeed (BE) + Sarthak (FE) | S Banerjee (owner) | 2026-12-04 | 2026-12-07 | #21 | 2026-12-07 | 2026-12-07 | 0 | 1 | harness done 2026-12-02; spec [T-00](features/T-00-shared-pieces/spec.md) approved 2026-12-04; Flyway V1; merged 2026-12-07 (PR #21) after owner review, SMALL fixes in the session |
| T-07 | Core tables and the ledger tables in both loan schemas; audit log, outbox, number generator (job log moved to T-00) | Both | High | A. Foundation | L | 8 | T-00; decision 8 | MERGED | Sarthak | S Banerjee (owner) | 2026-12-04 | 2026-12-07 | #24 | 2026-12-08 | 2026-12-08 | 1 | 1 | T-17 folded in; owner review 2026-12-08: quality **fair** (0 blocking, 9 warnings, 3 SMALL + 1 LARGE fixed in the session); spec [T-07](features/T-07-core-ledger-tables/spec.md) approved 2026-12-04; build after T-00 merges; Flyway V2; merge after T-00; merged 2026-12-08 (PR #24); docs-sync 2026-12-09 |
| T-32 | Loan products and settings: products, ranges, penalty rules, document checklist, app settings, holidays, financial years, lookups; Loan Settings screen | Both | High | A. Foundation | L | 8 | T-07; D-07, D-04 | MERGED | Aishwariya | S Banerjee (owner) | 2026-12-04 | 2026-12-08 | #29 | 2026-12-08 | 2026-12-09 | 1 | 2 | new; spec [T-32](features/T-32-loan-products-settings/spec.md) drafted and approved 2026-12-04; build waits for T-00 and T-07 to merge; Flyway V5 (T-03 took V3, T-47 took V4); merge after T-00, T-07; owner review 2026-12-08 sent back (V3 clash with T-03, missing SettingsPermissions and ADMIN grants, test bypassed security); fixes pushed; re-review 2026-12-09 fixed 3 LARGE + 10 SMALL in the session; merged 2026-12-09 (PR #29); Flyway V5 |
| T-03 | Permission catalogue and check on every endpoint; data scope from the token | Both | High | A. Foundation | L | 8 | T-07 | MERGED | Sayeed | S Banerjee (owner) | 2026-12-04 | 2026-12-08 | #26 | 2026-12-08 | 2026-12-08 | 0 | 1 | T-02 folded in; spec [T-03](features/T-03-permission-catalogue/spec.md) approved 2026-12-04; built on a side branch (no developer PR, owner decision 2026-12-08); owner review 2026-12-08: quality **good** (0 LARGE, 7 SMALL fixed in the session: migration renumbered V4→V3, SecurityConfig deviation recorded, stronger tests, test report); Flyway V3; CI secret-scan red from the T-28 branch only (KNOWN_GAPS 8); merged 2026-12-08 (PR #26) |
| T-01 | One login per person, workspace pick, first admin, password policy, lockout, login audit | Both | High | A. Foundation | L | 8 | T-07, T-03; decision 4 | MERGED | Sarthak | S Banerjee (owner) | 2026-12-04 |  | #30 | 2026-12-09 | 2026-12-09 | 0 | 1 | spec [T-01](features/T-01-login-workspace/spec.md) drafted and approved 2026-12-04 against the approved T-00/T-07/T-03 specs (owner OK); build waits for their merge; open questions 1-5 answered (Q3: stats plug-in added); Flyway V6; merge after T-07, T-03; owner review 2026-12-08 fixed 3 LARGE + 8 SMALL in the session; migration renumbered V5→V6 after T-32 merged first; PR #30 opened 2026-12-09; merged 2026-12-09 (PR #30); Flyway V6 |
| T-04 | Short-lived token with refresh; revoke on logout or deactivation; idle timeout | Both | High | A. Foundation | M | 4 | T-01 | MERGED | Aishwariya | S Banerjee (owner) | 2026-12-04 | 2026-12-09 | #33 | 2026-12-10 | 2026-12-10 | 0 | 1 | spec [T-04](features/T-04-session-refresh-revoke/spec.md) drafted and approved 2026-12-04; L2 answered with the suggestion; Flyway V7; build commits pushed to `develop` directly 2026-12-09 (no PR, KNOWN_GAPS 15); owner review 2026-12-10: 0 blocking, 7 warnings, 6 SMALL fixed in the session (lock order, test assertions, spec drift); merged 2026-12-10 (PR #33), `main` fast-forwarded; docs-sync 2026-12-10 |
| T-05 | Combined roles for staff in both loan types | Both | Medium | A. Foundation | M | 4 | T-01; decision 5 | MERGED | Biren | S Banerjee (owner) | 2026-12-04 | 2026-12-09 | #35 | 2026-12-10 | 2026-12-10 | 0 | 1 | spec [T-05](features/T-05-combined-roles/spec.md) drafted and approved 2026-12-04 against the approved T-01 spec (owner OK); open questions 1-3 answered with the suggestion; built on a side branch (no developer PR); owner review 2026-12-10 fixed 4 LARGE + 6 SMALL in the session (merge of develop/T-04, migration renumbered V7→V8, 404 on missing user, test fixture writes, `*IT` tests never ran under surefire → renamed); merged 2026-12-10 (PR #35); Flyway V8 |
| T-24 | Roles screen with permission tree and scope; Users screen and form with branch assignment | Both | Medium | A. Foundation | L | 8 | T-03, T-01 | MERGED | Sayeed | S Banerjee (owner) | 2026-12-04 | 2026-12-10 | #37 | 2026-12-10 | 2026-12-10 | 0 | 1 | grown: tree picker, branches; spec [T-24](features/T-24-roles-users-screens/spec.md) drafted and approved 2026-12-04 against the approved T-03/T-01 specs on main (owner OK); open questions 1-6 answered with the suggestion; Flyway V9; merge after T-03, T-01; built on a side branch (no developer PR); owner review 2026-12-10 fixed 0 LARGE + 8 SMALL in the session (nullable `singleBranch` NPE, tautological I20 assertion, weak I1/I7/I16 assertions, over-broad I5 403 exemption, swallowed catalogue error, dead code, pending docs vs spec); merged 2026-12-10 (PR #37); Flyway V9 |
| T-06 | Menu and phone bottom bar built from permissions | Both | Medium | A. Foundation | M | 4 | T-03, T-24 | MERGED | Sarthak | S Banerjee (owner) | 2026-12-04 | 2026-12-11 | #43 (review fixes; build pushed to `develop` directly) | 2026-12-11 | 2026-12-11 | 0 | 1 | spec [T-06](features/T-06-menu-phone-bar/spec.md) drafted and approved 2026-12-04 against the approved T-03/T-24 specs on main (owner OK); L4 and open questions 1-4 answered with the suggestion; Flyway V10; merge after T-03, T-24; build pushed straight to `develop` (no PR) and carried to `main` by #41; owner review 2026-12-11 after the fact: 0 LARGE, 7 SMALL fixed in #43 (spec alignment, scoped test cleanup, KNOWN_GAPS 22); M1 device check still pending |
| T-23 | Locations screen: states, regions, branches | Both | Low | A. Foundation | M | 4 | T-07 | MERGED | Aishwariya | S Banerjee (owner) | 2026-12-04 | 2026-12-11 | #47 | 2026-12-14 | 2026-12-14 | 0 | 1 | spec [T-23](features/T-23-locations-screen/spec.md) drafted and approved 2026-12-04 against the approved T-07/T-03/T-24/T-06 specs on main (owner OK); build waits for their merge; open questions 1-5 answered (Q3: stats plug-in added); Flyway V13 (renumbered at build); built by Aishwariya (git asahaneITS) on a side branch (no developer PR); owner review 2026-12-14: 0 LARGE, 8 SMALL fixed in the session (default tab in URL, P1/P4/P12 assertions, users panel gated on user.view, parent-row locks, null-safe guards, options refuse missing workspace, test name); merged with backend CI red only from T-08 failures already on develop (KNOWN_GAPS 24) |
| T-25 | Shared filter bar, document preview, message pop-ups, file upload with compression | Both | Low | A. Foundation | M | 4 | T-00 | MERGED | Biren | S Banerjee (owner) | 2026-12-07 | 2026-12-14 | #61 | 2026-12-16 | 2026-12-16 | 0 | 2 | spec [T-25](features/T-25-shared-ui-files/spec.md) drafted 2026-12-04, approved 2026-12-07 against the approved T-00/T-07/T-03/T-01/T-23 specs on main (owner OK); build waits for their merge; D2 and open questions 1-5 answered 2026-12-07 (Q1: PDF up to 10 MB; Q2: browser pre-shrink added); Flyway V14 (was V13, taken by T-23); merge after T-00, T-07, T-03, T-01, T-23; built by Biren (git BirenGit), pushed as a side branch; review round 1 (owner) sent back 4 LARGE items (branch scope from the endpoint, BranchField hide rule, `useMyBranches` on RTK Query, missing `/dev/*` endpoints); developer fixed them; round 2 owner fixed in the session (migration renumbered V17 after T-36 took V16, zero-branch hide rule, cache reset only on auth change, view links bound to the opening user, async-dispatch security without `permitAll`, image compression memory cap `503 UPLOAD_BUSY`, missing tests, spec §16 "Differs from spec"); merged 2026-12-16 via #61; adds KNOWN_GAPS 33 |
| T-47 | Stage engine in core: stages as data, move / send back / reject, stage history | Both | High | A. Foundation | L | 8 | T-07, T-03 | MERGED | Biren | S Banerjee (owner) | 2026-12-07 | 2026-12-08 | #28 | 2026-12-08 | 2026-12-08 | 1 | 1 | new; was inside T-19; spec [T-47](features/T-47-stage-engine/spec.md) drafted and approved 2026-12-07 against the approved T-07/T-03 specs (owner OK); build waits for their merge; F5 suggestion used; open questions 1-6 answered with the suggestion; Flyway V4 (renumbered from V12 at review, 2026-12-08); merge after T-07, T-03; built by Biren and pushed straight to `develop` (no branch/PR); owner review fixes in PR #28 (rule 11 order, V12→V4, tests); built by Biren and pushed to `develop` directly; owner review fixes in PR #28; merged 2026-12-08 |
| T-09 | Schedule generator and interest calculator; EMI quote | Both | High | B. Money | L | 8 | T-07, T-32; decision 3 | MERGED | Sayeed | S Banerjee (owner) | 2026-12-11 | 2026-12-11 | #45 | 2026-12-11 | 2026-12-11 | 0 | 1 | spec [T-09](features/T-09-schedule-interest/spec.md) drafted and approved 2026-12-11 against merged T-07/T-32; assigned to Sayeed 2026-12-11; Flyway V11 (renumbered from V13 at review); open questions 1-4 answered by the owner 2026-12-11 (ADMIN-only seed, static menu entry, no holiday shift for non-daily, one window rule); built on a side branch (no developer PR); owner review 2026-12-11: 0 LARGE, 4 SMALL fixed in the session (migration number, exact division, scoped test cleanup, spec alignment); merged 2026-12-11 (PR #45); M1 legacy comparison still pending |
| T-08 | Posting service: receipt, allocation, early payment, back-dating limit, request id, receipt number and print; double-entry journal and domain events | Both | High | B. Money | XL | 18 | T-09; A1, A2, A4 | MERGED | Sarthak | S Banerjee (owner) | 2026-12-11 | 2026-12-11 | #50 | 2026-12-14 | 2026-12-14 | 1 | 2 | scope grown 2026-12-04: journal (architecture 6a); spec [T-08](features/T-08-posting-service-journal/spec.md) drafted and approved 2026-12-11 against the approved (unmerged) T-09 spec on the owner's word; Flyway V12 (renumbered at build) + V14 (review); drops loan_charge.paid_amount/status (T-07 open question 6); deliver only after T-09 merges; open questions 1-5 answered by the owner 2026-12-11; built by Sarthak (git sarthak-infinevo) and pushed straight to `develop` 2026-12-11 (no PR; reached `main` unreviewed with the T-09 docs-sync, KNOWN_GAPS 22); developer review fixes on `feature/T-08-review-fixes`; owner review 2026-12-14: snapshot columns kept (V14, NOT NULL), 1 LARGE logged (KNOWN_GAPS 26, trial-balance book vs workspaces), SMALL fixed in the session (V13→V14, independent cached_outstanding and journal-line checks, 403/404 tests, split row-sum, mode-list error state, amount as text, spec aligned); merged 2026-12-14 (PR #50) |
| T-10 | Penalty job from the product rule; waive with limit | Both | High | B. Money | L | 8 | T-08, T-32; decision 1 | MERGED | Sarthak | S Banerjee (owner) | 2026-12-11 | 2026-12-14 | #56 | 2026-12-15 | 2026-12-15 | 1 | 2 | spec [T-10](features/T-10-penalty-job-waive/spec.md) drafted and approved 2026-12-11 against the approved (unmerged) T-08 spec on the owner's word; Flyway V15; adds roles.penalty_waive_limit and penalty.view / penalty.waive; resolves KNOWN_GAPS 6 (idempotent job body); assigned to Sarthak 2026-12-11 (free after T-06; built the T-07 ledger tables); deliver only after T-08 merges; open questions 1-5 answered by the owner 2026-12-11 (penalty-rule grace, panel grouped per instalment, ADMIN-only waive, charged_on = month end, cap base = instalment amount); merged 2026-12-15 via #56: review round 1 sent back (test gaps, 403 vs 400), developer fixed all 18 items; round 2 owner fixed waive lock order (lock before any loan read) and 5 test / UI items |
| T-11 | Overdue and NPA job; auto-close; write-off admin only; status history | Both | High | B. Money | M | 4 | T-08; decision 6 | APPROVED |  |  | 2026-12-16 |  |  |  |  |  |  | grown: write-off; spec [T-11](features/T-11-loan-status-write-off/spec.md) drafted and approved 2026-12-16; Flyway V17 (permissions + menu only, no table changes); open questions 1-5 answered by the owner 2026-12-16 (suggestions taken; Q4: T-36 adds WRITTEN_OFF to its closed-loan sweep) |
| T-36 | Agent-to-loan assignment with temporary cover, history, own-scope join, nightly end job | Business | High | B. Money | L | 8 | T-07, T-03; Q7-Q9 | MERGED | Sarthak | S Banerjee (owner) | 2026-12-14 | 2026-12-16 | #59 | 2026-12-16 | 2026-12-16 | 0 | 2 | new; spec before T-20; spec [T-36](features/T-36-agent-loan-assignment/spec.md) drafted and approved 2026-12-14; Flyway V16; open questions 1-4 answered by the owner 2026-12-14 (suggestions taken); assigned to Biren 2026-12-14 (Sayeed on leave); built by Sarthak (git sarthak-infinevo), not Biren as assigned; review round 1 (owner) sent back 6 LARGE items (cover job on closed loans, stale read in the worker, test gaps); developer fixed them; round 2 owner fixed small items in the session (lock-first re-read, 403 before 400, 4 older tests aligned with the spec, audit / view-only / suggestAgent / Playwright tests, test-context cache cap for CI); merged 2026-12-16 via #59; resolves KNOWN_GAPS 18, 21, 27; adds 29-32 |
| T-37 | Cash handover: agent daily cash vs receipts, branch confirmation, limit | Both | Medium | B. Money | M | 4 | T-08 | NOT-STARTED |  |  |  |  |  |  |  |  |  | new |
| T-38 | Receipt reversal with approval and window; cheque bounce | Both | Medium | B. Money | M | 4 | T-08 | NOT-STARTED |  |  |  |  |  |  |  |  |  | new |
| T-12 | Foreclosure for both loan types: preview, approval, settlement receipt, rebate charge | Both | High | B. Money | M | 4 | T-08; decision 2 | NOT-STARTED |  |  |  |  |  |  |  |  |  | now both loan types |
| T-33 | Business customer master and profile; files; Customers screen | Business | High | C. Business loans | L | 8 | T-07, T-25, T-32 | IN-BUILD | Sarthak |  | 2026-12-17 | 2026-12-17 |  |  |  |  |  | new; spec [T-33](features/T-33-business-customer-master/spec.md) drafted and approved 2026-12-17 (owner answers: email optional, PAN unique, full ID view ADMIN only, blacklisted cannot guarantee); assigned to Sarthak 2026-12-17; Flyway V18 (V18 was T-11, not yet merged); adds FK `loan_account.borrower_id` → customer, so 11 ledger/agent integration tests gain a customer row |
| T-34 | Business application, guarantors, documents, tele-verification: rules and stage forms | Business | High | C. Business loans | XL | 18 | T-33, T-47 | NOT-STARTED |  |  |  |  |  |  |  |  |  | new |
| T-35 | Business fee, shop verification, disbursement creating the loan account | Business | High | C. Business loans | L | 8 | T-34, T-09, T-08, T-36 | NOT-STARTED |  |  |  |  |  |  |  |  |  | new |
| T-19 | Loan Pipeline screen with a tab per stage | Both | Medium | C. Business loans | XL | 18 | T-47, T-34, T-35, T-25 | NOT-STARTED |  |  |  |  |  |  |  |  |  |  |
| T-20 | Collection screen with scope, receipts, penalty list; phone layout | Both | Medium | C. Business loans | XL | 18 | T-08, T-10, T-36, T-06 | NOT-STARTED |  |  |  |  |  |  |  |  |  |  |
| T-21 | Loan Accounts list and loan statement | Both | Medium | C. Business loans | L | 8 | T-08, T-25 | NOT-STARTED |  |  |  |  |  |  |  |  |  |  |
| T-22 | Dashboard | Both | Low | C. Business loans | L | 8 | T-11, T-36 | NOT-STARTED |  |  |  |  |  |  |  |  |  |  |
| T-26 | Reports, Report Schedules, download log, branded exports, mail via outbox | Both | Medium | C. Business loans | XL | 18 | T-08, T-11, T-36 | NOT-STARTED |  |  |  |  |  |  |  |  |  |  |
| T-45 | Migration tooling: /migrate skill, migration-runner agent, scripts, comparison report, trial sample (owner's session, local) | Both | High | D. Migration and Azure | L | 8 | T-07 | NOT-STARTED |  |  |  |  |  |  |  |  |  | new; replaces nightly rebuild |
| T-46 | Copy masters and people: branches, users, roles, customers | Both | High | D. Migration and Azure | M | 4 | T-45, T-33 | NOT-STARTED |  |  |  |  |  |  |  |  |  | new |
| T-13 | Copy business loans; replay through posting; loan-by-loan comparison | Business | High | D. Migration and Azure | L | 8 | T-46, T-36; decision 9 | NOT-STARTED |  |  |  |  |  |  |  |  |  | smaller: no nightly job |
| T-28 | Azure for the new app, production only; Docker; Bicep; monitoring; temporary test environment | Both | Medium | D. Migration and Azure | XL | 18 | T-00; decisions 7, N1, E1, Q8-Q10, O5, A3, A5, A6 | APPROVED | Mohit |  | 2026-12-07 |  |  |  |  |  |  | new app only; spec [T-28](features/T-28-azure-production/spec.md) draft 2026-12-07; trial env moved to T-31a; developer Mohit (owner 2026-12-09); gitleaks fingerprints for rbac.bicep GUIDs added to .gitleaksignore (KNOWN_GAPS 8) |
| T-29 | Customer files in private storage; copy legacy files | Both | Medium | D. Migration and Azure | L | 8 | T-28, T-33 | NOT-STARTED |  |  |  |  |  |  |  |  |  |  |
| T-30 | Release pipeline with approval, backup, rollback; Flyway tests | Both | Medium | D. Migration and Azure | L | 8 | T-28 | APPROVED |  |  | 2026-12-07 |  |  |  |  |  |  | spec [T-30](features/T-30-release-pipeline/spec.md) drafted and approved 2026-12-07 against the approved T-28 spec; HCM deploy model (Flyway job, traffic shift); Capacitor APK with new key and automatic minimum version; open questions 1-5 answered 2026-12-07 |
| T-31a | Business switch: trial, legacy read-only, final copy, checks, users move | Business | High | E. Business go-live | M | 4 | C and D complete; N4-N7 | NOT-STARTED |  |  |  |  |  |  |  |  |  | T-31 split |
| T-41 | Members and nominees: rules, validation, files, screens | Group | High | F. Group loans | L | 8 | T-33, T-25 | NOT-STARTED |  |  |  |  |  |  |  |  |  | new |
| T-42 | Centres: meeting day, agent history, members, leader, size requests | Group | High | F. Group loans | L | 8 | T-41, T-36 | NOT-STARTED |  |  |  |  |  |  |  |  |  | new |
| T-43 | Group application, documents, tele-verification with attempts | Group | High | F. Group loans | L | 8 | T-42, T-47 | NOT-STARTED |  |  |  |  |  |  |  |  |  | new |
| T-44 | Group fee and disbursement on meeting day; schedule by frequency | Group | High | F. Group loans | M | 4 | T-43, T-09, T-08 | NOT-STARTED |  |  |  |  |  |  |  |  |  | new |
| T-14 | Copy group loans and members; comparison | Group | High | F. Group loans | L | 8 | T-45, T-42, T-44; decision 9 | NOT-STARTED |  |  |  |  |  |  |  |  |  | smaller: no nightly job |
| T-31b | Group switch | Group | High | F. Group loans | M | 4 | T-41 to T-14 | NOT-STARTED |  |  |  |  |  |  |  |  |  | T-31 split |
| T-40 | Forgot password by email link | Both | Low | G. Later | S | 2 | T-01 | NOT-STARTED |  |  |  |  |  |  |  |  |  |  |
| T-48 | Receipt to customer by SMS or WhatsApp via outbox | Both | Low | G. Later | M | 4 | T-08, T-26 | NOT-STARTED |  |  |  |  |  |  |  |  |  | new |
| T-49 | Kannada and per-user language | Both | Low | G. Later | M | 4 | T-00 | NOT-STARTED |  |  |  |  |  |  |  |  |  | new |
| T-50 | Offline collection queue on the phone | Both | Low | G. Later | L | 8 | T-20 | NOT-STARTED |  |  |  |  |  |  |  |  |  | new |
| T-51 | Join the shared platform network: Container Apps in `snet-sn-cae`, private endpoints, shared Front Door | Core | Medium | D. Migration and Azure | M | 4 | T-28, T-30 | APPROVED |  |  | 2026-12-15 |  |  |  |  |  |  | new (owner 2026-12-14, decisions P-3, P-3b); needs the shared production network; spec [T-51](features/T-51-shared-platform-network/spec.md) drafted 2026-12-14 and approved 2026-12-15 (owner OK) against the APPROVED (unmerged) T-28/T-30 specs; build waits for their merge and the platform network |
| T-02 | Stop reading loan type and role from headers | Both | - | Dropped | - | 0 | - | ABANDONED |  |  |  |  |  |  |  |  |  | not needed in a new app; folded into T-03 |
| T-15 | Remove old money tables and copied fields | Both | - | Dropped | - | 0 | - | ABANDONED |  |  |  |  |  |  |  |  |  | new schemas start clean |
| T-16 | Numeric keys for group loans | Group | - | Dropped | - | 0 | - | ABANDONED |  |  |  |  |  |  |  |  |  | designed in from the start |
| T-17 | One style for who-did-it, audit log | Both | - | Dropped | - | 0 | - | ABANDONED |  |  |  |  |  |  |  |  |  | folded into T-07 and T-00 |
| T-18 | Rename misspelt columns, collation, drop legacy tables | Both | - | Dropped | - | 0 | - | ABANDONED |  |  |  |  |  |  |  |  |  | not needed |
| T-27 | Move kept tables into three schemas | Both | - | Dropped | - | 0 | - | ABANDONED |  |  |  |  |  |  |  |  |  | not needed |
| T-31 | Cut-over, one loan type at a time | Both | - | Dropped | - | 0 | - | ABANDONED |  |  |  |  |  |  |  |  |  | split into T-31a and T-31b |

## Blocked log
Every stretch a ticket could not move, and why. "Owner" is who has to act (developer, reviewer, management decision, environment).

| ID | From | To | Owner | Reason |
| --- | --- | --- | --- | --- |

## Defects after merge
Bugs found in a ticket after its PR was merged (UAT, another ticket, production).

| Defect | Ticket | Found on | Found by | Severity | Description | Fixed in |
| --- | --- | --- | --- | --- | --- | --- |

<!-- perf:start -->
## Developer performance _(generated 2026-12-17)_

Counts only merged tickets for delivery figures. Actual days = working days from Build start to Merged, minus blocked
days. On-estimate = estimated ÷ actual (100% = as estimated, above 100% = faster). Blocked days are shown separately and
are not counted against the developer. Read the figures with the ticket mix in mind: XL tickets carry more risk.

| Developer | In progress | Merged | Est. days delivered | Actual days | On-estimate | Avg fix loops | Avg review rounds | Defects after merge | Blocked days |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| Aishwariya | 0 | 3 | 16 | 7 | 229% | 0.3 | 1.3 | 0 | 0 |
| Biren | 0 | 3 | 16 | 6 | 267% | 0.3 | 1.3 | 0 | 0 |
| Mohit | 1 | 0 | 0 | - | - | - | - | 0 | 0 |
| Sarthak | 0 | 6 | 54 | 10 | 540% | 0.5 | 1.5 | 0 | 0 |
| Sayeed | 0 | 4 | 32 | 4 | 800% | 0.0 | 1.0 | 0 | 0 |
<!-- perf:end -->
