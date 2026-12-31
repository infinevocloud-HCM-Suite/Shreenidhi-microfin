# Features: everything the new app must do

> **Status: DRAFT, awaiting approval** (written 2026-12-03).
> Built from a survey of the legacy code (all controllers, entities, scheduled jobs and screen routes at the
> pinned commits in [legacy-reference.md](../legacy-reference.md)) and from the target design in
> [review/](../review/). It lists **what** the app does. **How** is in [architecture.md](../architecture.md);
> the exact rules are written in each ticket's spec, with legacy citations.

## How to read this

| Column | Meaning |
|---|---|
| **Type** | BL = business loan · GL = group loan · Both |
| **Legacy** | Where it is today. `C/` = `src/main/java/sreenidhi/microfinanceSystem/controller/`. `be-main` = in production; `be-gl` = group-loan branch, **untested in legacy**. "None" = does not exist today |
| **New app** | Same = keep the behaviour · Changed = keep the purpose, new design · New = not in legacy |
| **Ticket** | Existing ticket that covers it. **NEW** = no ticket yet; one will be added (T-32 onwards) in the order of work |

Legacy size, for scale: 47 controllers, about 180 API endpoints, 56 tables, 5 scheduled jobs, 46 app screens
plus 6 public pages. Almost all group-loan code is already in `be-main`; `be-gl` adds receipts, the group
operations dashboard, group agent efficiency, the group penalty list and loan settings per loan type.

**Headline:** 31 tickets exist, but they were written as changes to the legacy app. About 20 features below
have no ticket because the legacy app already had them. In a new build each one has to be built.

---

## A. Login, users, roles and permissions

| # | Feature | Type | Legacy | New app | Ticket |
|---|---|---|---|---|---|
| A1 | Log in with user name and password | Both | `be-main C/AuthController.java:18` | Changed: one login per person | T-01 |
| A2 | Pick a workspace (business or group) after login | Both | Pick loan type at login, then a role (`/select-role` screen) | Changed: workspace pick; no role pick | T-01 |
| A3 | Token with user and loan type; refresh; log out; cut off a deactivated user | Both | 24-hour token, cannot be revoked | New | T-02, T-04 |
| A4 | Users: list, create, edit, deactivate, view | Both | `be-main C/UsersController.java:19`; register is open to any logged-in user | Changed: one form; guarded by an action | T-24 |
| A5 | Change own password; my profile | Both | `C/UsersController.java:19` (`/change-password`, `/me`) | Same; plus forced reset at first login | T-01 |
| A6 | Forgot password / admin resets a password | Both | None found | New | **NEW** |
| A7 | Roles: list, create, edit, view; grant permissions to a role by ticking the menu, screen and button tree, each with a data scope (own, branch, all) | Both | `be-main C/RolesController.java:10`, `C/ActionsController.java:11` | Changed: tree picker on one form | T-24, T-03 |
| A8 | Every API checks its permission and data scope; the permission catalogue is registered in code and seeded by Flyway; admins cannot add entries | Both | 108 of 180 APIs unchecked; role names in code | Changed | T-03 |
| A9 | Combined roles for staff in both loan types | Both | Two accounts per person | New | T-05 |
| A10 | Menu and buttons built from the permissions the user holds; hidden items are not security, the API check is | Both | Menus coded per role | Changed | T-06 |
| A13 | Permission catalogue: every menu, screen, button and API registered once in code, with a stable code | Both | `be-main C/ActionsController.java:11` lists actions; no tree and no link to screens | New | T-03 |
| A14 | Data scope per permission: own (assigned records only), branch, or all; enforced in every list, total and export | Both | None; scope taken from request headers in 25 endpoints | New | T-02, T-03 |
| A11 | First admin created safely (no fixed passwords) | Both | Seed users with known passwords at every start | Changed | T-01 |
| A12 | Assign staff to branches; lists and reports limited to those branches | Both | `be-main C/branch/BusinessBranchController.java:18` (BL only) | Changed: for both loan types | T-24 _(T-24)_ |

## B. Locations

| # | Feature | Type | Legacy | New app | Ticket |
|---|---|---|---|---|---|
| B1 | States, regions, branches: add, edit, list, search | Both | GL: `be-gl C/groupLoans/StateController.java:12`, `RegionController.java:15`, `BranchController.java:14`. BL has its own branch screen | Changed: one Locations screen with three tabs | T-23 |

## C. Loan settings

| # | Feature | Type | Legacy | New app | Ticket |
|---|---|---|---|---|---|
| C1 | Loan products: named plans per loan type with interest rate and method, tenures, amount ranges, processing fee %, penalty rule (type, slabs, grace, cap), overdue and NPA days, document checklist, max active loans. One default product per loan type ships with today's values | Both | `be-main C/LoanSettingsController.java:17`: one settings row per loan type; `loan_scheme_id` exists unused | Changed: product table and screen (decided 2026-12-03) | **NEW** |
| C2 | Amount ranges and the tenures allowed for each, per product | Both | Same controller (`/ranges`) | Same | **NEW** |
| C3 | History of product and settings changes; a change applies to new loans only | Both | Same controller (`/history`) | Same, through the audit log | **NEW** |
| C4 | EMI quote before applying | Both | Same controller (`/quote`) | Same, using the one calculator; flat interest as legacy | **NEW** |
| C5 | Global settings: back-dating limit (days), cash-in-hand limit per agent, number formats, holidays, financial years, lookup lists | Both | Hard-coded or missing | New | **NEW** |

## D. Business customers

| # | Feature | Type | Legacy | New app | Ticket |
|---|---|---|---|---|---|
| D1 | Customer master: one customer per Aadhaar; look up by phone or Aadhaar. Business customers and group members are separate and never linked (decided 2026-12-03) | BL | `be-main C/CustomerMasterController.java:13` | Same | **NEW** |
| D2 | Customer profile: details, all loans, payments | BL | Same controller (`/{id}/profile`) | Same | **NEW** |
| D3 | Guarantors on an application | BL | Part of the application | Same | **NEW** (with E1) |
| D4 | KYC and other files: photo, Aadhaar, PAN, proofs, signature, bank statement, cheques, guarantor and shop photos | BL | Uploaded with the application, stored on Cloudinary | Changed: private storage, shared preview | **NEW** (with E1), T-29 |

## E. Business loan: application to disbursement

| # | Feature | Type | Legacy | New app | Ticket |
|---|---|---|---|---|---|
| E1 | Loan application: customer, business, loan terms, guarantors, files | BL | `be-main C/LoanApplicationController.java:26` | Changed: Loan Pipeline, Apply tab; no copies of customer details | T-19 (screen) + **NEW** (rules) |
| E2 | Document verification: approve, reject with reason, correct | BL | `be-main C/DocumentVerificationController.java:12` | Changed: Documents tab | T-19 + **NEW** |
| E3 | Tele-verification of applicant and guarantors | BL | `be-main C/TeleverificationController.java:9` | Changed: Tele-verification tab | T-19 + **NEW** |
| E4 | Processing fee: calculate, record payment | BL | `be-main C/ProcessingFeeController.java:15` | Changed: fee is a ledger charge, payment is a ledger receipt | T-19 + **NEW** |
| E5 | Shop verification with photos | BL | `be-main C/ShopVerificationController.java:14` | Same; tab shown for business only | T-19 + **NEW** |
| E6 | Disbursement: record payment, receipt file, pick the collection agent | BL | `be-main C/DisbursementController.java:16` | Changed: creates the loan account and daily schedule | T-19 + **NEW**, T-09 |
| E7 | Reject or send back at any stage; stage history | BL | Free-text stage fields | Changed: stage engine with a stage list | T-19 + **NEW** |

## F. Group members and centres

| # | Feature | Type | Legacy | New app | Ticket |
|---|---|---|---|---|---|
| F1 | Members: add, edit, view, list with filters; nominee; KYC files | GL | `be-gl C/groupLoans/MemberController.java:18` | Same; one form for add and edit | T-24 (form) + **NEW** (rules) |
| F2 | Centres: add, edit, list, search; collection day and time; agent; size | GL | `be-gl C/groupLoans/centers/CenterController.java:16` | Same | **NEW** |
| F3 | Add members to a centre, remove them, mark the leader | GL | `be-gl C/groupLoans/centers/CenterMemberController.java:13` | Same | **NEW** |
| F4 | Request a bigger centre; approve or reject; my requests | GL | `be-gl C/groupLoans/centers/CenterSizeRequestController.java:16` | Same | **NEW** |
| F5 | History of which agent held a centre | GL | None (a centre holds only today's agent) | New; needed for a correct Agent Efficiency report | **NEW** |

## G. Group loan: application to disbursement

| # | Feature | Type | Legacy | New app | Ticket |
|---|---|---|---|---|---|
| G1 | Member loan application: member, centre, amount, rate, tenure, frequency | GL | `be-gl C/groupLoans/MemberLoanController.java:20` | Changed: Loan Pipeline, Apply tab; numeric keys | T-19 + **NEW** |
| G2 | Document verification | GL | `be-gl C/groupLoans/LoanDocumentController.java:12` | Changed: Documents tab | T-19 + **NEW** |
| G3 | Tele-verification with attempts and re-scheduling | GL | `be-gl C/groupLoans/LoanTeleverificationController.java:12` | Changed: Tele-verification tab | T-19 + **NEW** |
| G4 | Processing fee and other fees | GL | `be-gl C/groupLoans/LoanProcessingFeeController.java:10` | Changed: ledger charge and receipt | T-19 + **NEW** |
| G5 | Disbursement | GL | `be-gl C/groupLoans/LoanDisbursementController.java:10` | Changed: creates the loan account and schedule by frequency | T-19 + **NEW**, T-09 |
| G6 | Reject at any stage | GL | `MemberLoanController` (`/{id}/reject`) | Changed: stage engine | T-19 + **NEW** |

## H. Money: schedule, collection, penalty, closing

| # | Feature | Type | Legacy | New app | Ticket |
|---|---|---|---|---|---|
| H1 | The five money tables in each loan schema | Both | Different tables per loan type | New | T-07 |
| H2 | Repayment schedule: one row per due date | Both | BL: one row per loan (`be-main C/collection/LoanScheduleController.java:15`). GL: `loan_emi` | Changed: one generator | T-09 |
| H3 | Record a collection: cash, UPI, bank transfer, cheque; penalty first (as legacy) with an "apply to EMI only" toggle behind a permission; early payments go to future instalments; back-dating only within the configured days and with a permission; readable receipt number | Both | BL: `be-main C/collection/PaymentCollectionController.java:45`. GL: `be-gl C/groupLoans/LoanCollectionController.java:14` | Changed: one posting service | T-08 |
| H4 | One Collection screen: today's dues, collect, history; scope decides what each user sees (an agent: own loans; a manager: branch; group: centres the user holds) | Both | 3 screens | Changed | T-20 (built 2026-12-23; depends on I1 and A14); the group "centres the user holds" scope is `GroupLoanOwnership` (loan → application centre → `centre_agent` on the date) and the centre collection sheet `/app/collection/centre-sheet` _(T-53, merged 2026-12-31)_ |
| H5 | Receipt for each payment (view, print) | Both | GL only, in `be-gl` | Changed: for both | T-08, T-20 |
| H6 | Correct or reverse a wrong payment, with approval | Both | BL edits collection rows in place (`/collections/status`) | Changed: a reversing entry, never an edit | **NEW** |
| H7 | Penalty: charged by a nightly job from the rule on the product (type, slabs, grace, cap, start date for migrated loans); one charge per instalment per period; list per loan; waive with reason | Both | BL: `be-main C/collection/PenaltyController.java:31`, monthly flat from settings. GL: `be-gl C/groupLoans/LoanPenaltyController.java:11`, slab hard-coded (`LoanPenaltyServiceImpl.java:151-175`) | Changed: configurable, run once per date | T-10 (built 2026-12-15) |
| H8 | Overdue and NPA status after the days set on the product | Both | None | New | T-11 |
| H9 | Close a loan: automatic when the balance is zero (decision 6) | Both | BL by hand (`/loan-schedule/{id}/close`); GL `/member-loans/{id}/close` | Changed | T-11 |
| H9a | Write-off: close a loan with money still owed; admin only, with a comment; shortfall recorded as a charge; status WRITTEN_OFF | Both | BL close has no balance check and no permission (`LoanScheduleController.java:68`) | New (decided 2026-12-03) | T-11 |
| H10 | Foreclosure: preview, approve, settle, rebate | GL | `be-gl C/groupLoans/LoanForeclosureController.java:14` | Changed: a receipt plus a rebate charge. Built _(T-12)_ | T-12 |
| H11 | Foreclosure for business loans | BL | None (status exists, no feature) | Built with T-12 for both loan types (Q3) _(T-12)_ | T-12 |
| H12 | Due list: instalments due today or in a period | Both | GL: `be-gl C/groupLoans/LoanEmiController.java:17` | Changed: part of the Collection screen | T-20 (today's due list, built 2026-12-23); period due list T-55 (Reports tab, merged 2026-12-30) |
| H13 | Cash handover: an agent's cash receipts for a day are handed to the branch and confirmed; totals must match; cash-in-hand limit from settings; shortfall list | Both | None | New (decided 2026-12-03). Table with T-07; screen later | **NEW** |
| H14 | Schedule rounding: instalments to paise, last instalment carries the difference so rows sum to the total | Both | Daily EMI = total ÷ days, remainder uncollected (`be-gl util/EmiCalculator.java:52`) | Changed | T-09 |

## I. Agent allocation

| # | Feature | Type | Legacy | New app | Ticket |
|---|---|---|---|---|---|
| I1 | Agent-to-loan link (per loan, as legacy; decided 2026-12-03): assign, move and remove loans between agents; a new loan defaults to the agent of the customer's latest loan; unassigned list; history. The record that "own" scope reads (architecture 8a) | BL | `be-main C/AgentAssignmentController.java:21` (per loan, PERMANENT / TEMPORARY) | Same; designed as a feature, not a role setting | **NEW** (spec first; T-20 depends on it); T-36 (built 2026-12-16) |
| I2 | Temporary allocation that ends by itself | BL | Nightly job `be-main …/Scheduler/TemporaryAllocationReversionScheduler.java:28` | Same | **NEW** (with I1); T-36 (built 2026-12-16) |
| I3 | Agent for a centre, with the agent's centres and members following from it | GL | Field on the centre | Same, with history (F5) | **NEW** (with F2) |

## J. Viewing loans, dashboards and reports

| # | Feature | Type | Legacy | New app | Ticket |
|---|---|---|---|---|---|
| J1 | Loan Accounts list with outstanding, overdue, status; export | Both | GL only, no export | Changed: for both | T-21 |
| J2 | Loan statement: schedule, receipts, charges for one loan; Excel and PDF | Both | GL only (`be-gl C/groupLoans/LoanCollectionSheetController.java:15`) | Changed: for both | T-21 |
| J3 | Dashboard: admin view and agent view | Both | 3 dashboards (+1 in `be-gl`) | Changed: one | T-22 (built 2026-12-30) |
| J4 | Loan Report (screen, Excel, PDF) | Both | BL only (`be-main C/ReportController.java:12`) | Changed: one report, as-of-date figures | T-26 |
| J5 | Daily Collection Report (Excel by email) | Both | BL only (`be-main C/DailyCollectionController.java:13`) | Changed | T-26 |
| J6 | Overdue EMI Report | Both | BL; the GL copy reads business data | Changed: correct for both | T-26 |
| J7 | Agent Efficiency (screen, Excel, PDF) | Both | BL: `be-main C/report/AgentEfficiencyController.java:28`. GL: `be-gl C/groupLoans/GroupAgentEfficiencyController.java:29` | Changed: one screen | T-26 |
| J8 | Report Schedules: which report, to whom, how often, what time | Both | 2 schedulers (`be-main C/reportScheduler/ReportSchedulerController.java:10`, `C/EmailScheduleConfigController.java:11`) | Changed: one | T-26 |
| J9 | Log of who downloaded which report | Both | BL loan report only | Same, for every export | T-26 |

## K. Running in the background

| # | Job | Type | Legacy | New app | Ticket |
|---|---|---|---|---|---|
| K1 | Penalty run | Both | BL monthly `be-main …/service/impl/PenaltyScheduler.java:61`; GL nightly `…/Scheduler/LoanEmiScheduler/EmiDueAndPenaltyScheduler.java:37` | One job, once per date, logged | T-10 (built 2026-12-15) |
| K2 | Overdue and NPA status | Both | GL marks EMIs DUE in the job above; BL none | New | T-11 |
| K3 | End temporary agent allocations | BL | `…/Scheduler/TemporaryAllocationReversionScheduler.java:28` | Same | with I2; T-36 (built 2026-12-16, job `agent-cover-end` 00:15 IST) |
| K4 | Send scheduled reports by email | Both | 2 jobs, every minute (`ReportSchedulerRunner.java:16`, `EmailScheduleRunner.java:52`) | One job | T-26 |
| K5 | Lock and run log for every job | Both | None (jobs can run twice) | New | T-00 |

## L. Shared pieces every feature uses

| # | Piece | Legacy | Ticket |
|---|---|---|---|
| L1 | Frontend shell: layout, menu, routing, login state | — | T-00 |
| L2 | Shared filter bar, document preview, message / confirm pop-up | 9 filter pop-ups; previews repeated per screen | T-25 |
| L3 | File upload and private storage with expiring view links | Cloudinary | T-00 (interface), T-29 |
| L4 | Email sending with templates | Spring Mail | T-00 (interface) |
| L5 | Excel and PDF export with company branding | Apache POI, OpenPDF | T-26 |
| L6 | Audit log; who-did-it columns | About 10 different styles | T-07, T-17 |
| L7 | Error format, current user, data scope, safe logging, masking of Aadhaar and PAN | — | T-00 |
| L8 | i18n framework and one formatter: English as today (keeping the business form's Hindi labels), Indian number grouping, `dd-MM-yyyy`, India time; more languages added as data | Hard-coded bilingual labels; mixed locales | T-00 (frontend shell) |
| L9 | Readable number generator: loan and receipt numbers `<branch>/<FY>/<seq>` from `sn_core` sequences; pattern in settings | BL uses the DB id; GL `RCP-<uuid>` | T-07 |

## M. Moving from the legacy app

Done by a `/migrate` skill and a `migration-runner` agent that run scripts against a restored dump of the legacy database. It is not part of
the deployed app and there is no nightly rebuild job ([architecture.md, section 12](../architecture.md#12-moving-from-the-legacy-app)).

| # | Feature | Type | Ticket |
|---|---|---|---|
| M0 | `/migrate` skill, `migration-runner` agent and script folder: restore the dump, run the steps in order, report counts and differences only | Both | **NEW** |
| M1 | Trial copy of a small sample of loans, to learn how clean the old data is | Both | **NEW** (early) |
| M2 | Copy masters and people: branches, users, roles, customers, members, centres | Both | **NEW** |
| M3 | Copy business loans; rebuild schedules; replay payments through the posting service | BL | T-13 (smaller: no nightly job) |
| M4 | Copy group loans the same way | GL | T-14 (smaller: no nightly job) |
| M5 | Loan-by-loan comparison with legacy figures, with a difference list | Both | T-13, T-14 |
| M6 | Copy customer documents to the new storage | Both | T-29 |
| M7 | The switch, one loan type at a time: legacy read-only, final dump, copy, checks | Both | T-31 |

## N. Hosting and release

| # | Feature | Ticket |
|---|---|---|
| N1 | Pull-request checks: build, tests, module rules, frozen migrations, secret scan | Done (T-00) |
| N2 | Docker image for the backend; Azure templates; UAT and production environments | T-28 |
| N3 | Automatic deploy to UAT; production release with approval; roll back | T-30 |
| N4 | Monitoring, alerts, backups, cost alert | T-28 |

---

## Not carried over from legacy

| Legacy item | Why it goes |
|---|---|
| Select Role screen | Replaced by the workspace pick |
| Separate Update / View screens for roles, users, members | One form each |
| Agent Collection screen, Daily Email Config screen, Business Branches screen | Each repeats another screen |
| Excel import of payments and transactions (`/payment-collection/import-excel`, `/migrate-payments`, `/loan-transaction/import-excel`) | They were one-off data loads that skip the balance rules. Replaced by the migration job |
| "Generate schedules from completed disbursements" | Repair routine; schedules are always created at disbursement |
| Manual "run penalty now" button | The job runs once per date and catches up by itself. An admin re-run can be added if needed |
| Group key/value `settings` table and API | One key, read by nothing |
| Old `user` / `role` tables and start-up seeders | Duplicates |
| Placeholder scheduled reports (Daily, Monthly, Penalty) and the dead "Collections report" button | Never built; build properly or drop (question Q5) |
| Unrouted pages (`Customers.jsx`, `AgentProfile.jsx`) | Dead code |

## Not in legacy, and not planned

Listed so the gap is a choice and not an oversight: online payment
collection, customer self-service login, maps / GPS for field visits, accounting (general ledger) export,
credit-bureau checks. None exists in the legacy code. Say if any is wanted for the first release. SMS or WhatsApp receipt confirmations were added by T-48 (outbox, `log` sender until a gateway is chosen; opt-in auto-send) _(T-48)_.

## Questions for approval

The full list of decisions found in the legacy code, with the answers given so far, is in
[open-questions.md](open-questions.md). The questions below are the ones specific to this list.

| # | Question | Suggestion |
|---|---|---|
| Q1 | The 6 public website pages (home, about, contact, group loan, business loan, services) are part of the legacy frontend. Does the new app carry them, or do they stay a separate website? | Keep them separate from the loan system |
| Q2 | Field agents use the same web app wrapped as an Android app (Capacitor). Keep an Android app? | **Decided:** yes, as legacy; APK downloaded from the web portal |
| Q3 | Foreclosure for business loans (H11)? | Built with T-12 for both loan types (same code path) |
| Q4 | Forgot-password (A6): by email link, or admin reset only? | Admin reset first; email link later |
| Q5 | Scheduled Daily, Monthly and Penalty reports: build or drop? | Drop from the list; the four real reports cover them |
| Q6 | Is anything used in daily work missing from this list? | Walk through sections D to J with one office user and one agent |
| Q7 | Who may move a loan from one agent to another? | **Decided:** branch manager only; agents request |
| Q8 | Can an agent see other agents' loans in the same branch? | **Decided:** own loans only; managers see the branch |
| Q9 | A temporary cover: ends on a set date, or on a manager's word? | **Decided:** set date, and a manager can end it earlier |
