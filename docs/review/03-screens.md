# Screens and pop-ups

> Base doc copied from the **System Review** page, tab "Screens and pop-ups" (https://claude.ai/artifact/GgYKwim7TMeWqZ2mxmpJ1b, Version 1796099552-384a, read 2026-12-02).
> Figures were checked against the legacy code on 30 Nov 2026. Change this file only through `/docs-sync` or an approved spec.

## Screens and pop-ups: what exists today and what happens to each

Every screen inside the app is listed below with a verdict.  **[Needed]**  stays as its own screen.  **[Merged]**  is needed, but becomes part of a shared screen.  **[Redundant]**  is a second copy of something that already exists and is removed. The target lists are a proposal until the spec is written.

### How the numbers change _(today → target)_

| Item | Today | Target | How it changes |
| --- | --- | --- | --- |
| Screens | 46 | 22 | 14 stay as they are · 23 merge into 7 shared screens · 9 redundant screens removed · 1 new (workspace pick) |
| Pop-ups | 78 | about 22 | 9 filter pop-ups become a filter bar · 35 stage and collection pop-ups become 6 shared ones · repeated document-preview and message pop-ups become 2 shared ones |
| Menu items (admin) | 34 (17 business + 17 group) | 19 | One menu for both loan types, built from the actions the user holds |
| Schemas | 1 (shared, business and group tables mixed) | 3 (core, business, group) | Each table moves to the schema it belongs to; new money tables are created in their schema from the start |
| Tables | 58 | 55 in 3 schemas | 41 kept · 17 removed · 14 new (5 money tables in each loan schema, plus login, audit log, job log and stage list) |
| Misleading fields | 30 | 0 | 23 replaced by the money tables, 7 corrected in place |
| Redundant fields | 65 | 0 | Copies, duplicates, unused and legacy fields removed |
| Flagged fields removed vs new fields added | 88 removed | 58 added | 30 fewer. Business 23 fewer, shared 15 fewer, group 8 more |
| Stored copies of paid amount | 4 | 1 | Balances are added up from `loan_allocation` |
| Places that update balances | about 10 | 1 | One posting service |

### Screens today: 46 _(19 business · 17 group · 10 shared)_

| # | Screen today | Loan type | Verdict | Becomes in target |
| --- | --- | --- | --- | --- |
| 1 | Dashboard | Business |  **[Merged]**  | Dashboard |
| 2 | Agent Dashboard | Business |  **[Merged]**  | Dashboard (agent view of the same screen) |
| 3 | Loan Application | Business |  **[Merged]**  | Loan Pipeline, Apply tab |
| 4 | Document Verification | Business |  **[Merged]**  | Loan Pipeline, Documents tab |
| 5 | Televerification | Business |  **[Merged]**  | Loan Pipeline, Tele-verification tab |
| 6 | Processing Fee | Business |  **[Merged]**  | Loan Pipeline, Fee tab |
| 7 | Shop Verification | Business |  **[Merged]**  | Loan Pipeline, Shop verification tab (business loans only) |
| 8 | Disbursement | Business |  **[Merged]**  | Loan Pipeline, Disbursement tab |
| 9 | Collections | Business |  **[Merged]**  | Collection |
| 10 | Agent Collection | Business |  **[Redundant]**  | Collection. It is a second collection screen for the same loans |
| 11 | Agent Allocation | Business |  **[Needed]**  | Agent Allocation (business only) |
| 12 | Daily Email Config | Business |  **[Redundant]**  | Report Schedules. It is a second mail scheduler |
| 13 | Schedule Overdue EMI Report | Business |  **[Merged]**  | Report Schedules |
| 14 | Profile | Business |  **[Needed]**  | My Profile, for all users |
| 15 | Reports | Business |  **[Needed]**  | Reports, opened to both loan types |
| 16 | Loan Settings | Business + group |  **[Needed]**  | Loan Settings (already one screen) |
| 17 | Agent Efficiency | Business |  **[Merged]**  | Agent Efficiency |
| 18 | Customer Accounts | Business |  **[Needed]**  | Customers (business only) |
| 19 | Business Branches | Business |  **[Redundant]**  | Locations. It repeats the group Branch screen |
| 20 | Group Dashboard | Group |  **[Merged]**  | Dashboard |
| 21 | Group Agent Efficiency | Group |  **[Merged]**  | Agent Efficiency |
| 22 | State Management | Group |  **[Merged]**  | Locations, State tab |
| 23 | Region Management | Group |  **[Merged]**  | Locations, Region tab |
| 24 | Branch Management | Group |  **[Merged]**  | Locations, Branch tab |
| 25 | Center Management | Group |  **[Needed]**  | Centres (group only) |
| 26 | Member Management | Group |  **[Needed]**  | Members (group only) |
| 27 | Add Member | Group |  **[Needed]**  | Member form |
| 28 | Edit Member | Group |  **[Redundant]**  | Member form. Same form as Add Member |
| 29 | View Member | Group |  **[Needed]**  | Member view |
| 30 | Member Loan Application | Group |  **[Merged]**  | Loan Pipeline, Apply tab |
| 31 | Member Loan Document Verification | Group |  **[Merged]**  | Loan Pipeline, Documents tab |
| 32 | Member Loan Televerification | Group |  **[Merged]**  | Loan Pipeline, Tele-verification tab |
| 33 | Member Loan Processing Fee | Group |  **[Merged]**  | Loan Pipeline, Fee tab |
| 34 | Member Loan Disbursement | Group |  **[Merged]**  | Loan Pipeline, Disbursement tab |
| 35 | Member Loan Collection | Group |  **[Merged]**  | Collection |
| 36 | Member Loan Summary | Group |  **[Merged]**  | Loan Accounts |
| 37 | Role Management | Shared |  **[Needed]**  | Roles |
| 38 | Create Role | Shared |  **[Needed]**  | Role form |
| 39 | Update Role | Shared |  **[Redundant]**  | Role form. Same form as Create Role |
| 40 | View Role | Shared |  **[Redundant]**  | Role form, read-only |
| 41 | User Management | Shared |  **[Needed]**  | Users |
| 42 | Register New User | Shared |  **[Needed]**  | User form |
| 43 | Update User | Shared |  **[Redundant]**  | User form. Same form as Register |
| 44 | View User | Shared |  **[Redundant]**  | User form, read-only |
| 45 | Select Role | Shared |  **[Redundant]**  | Replaced by the workspace pick after login |
| 46 | Unauthorized | Shared |  **[Needed]**  | Unauthorized |

### Screens in target: 22 _(16 shared · 2 business only · 4 group only)_

| # | Screen in target | Used by | Replaces today |
| --- | --- | --- | --- |
| 1 | Workspace pick (new) | Both | Select Role |
| 2 | Dashboard | Both | Dashboard, Agent Dashboard, Group Dashboard (3 → 1) |
| 3 | Loan Pipeline, one tab per stage | Both | 6 business stage screens + 5 group stage screens (11 → 1) |
| 4 | Collection | Both | Collections, Agent Collection, Member Loan Collection (3 → 1) |
| 5 | Loan Accounts | Both | Member Loan Summary; new for business loans |
| 6 | Reports | Both | Reports |
| 7 | Report Schedules | Both | Daily Email Config, Schedule Overdue EMI Report (2 → 1) |
| 8 | Agent Efficiency | Both | Agent Efficiency, Group Agent Efficiency (2 → 1) |
| 9 | Loan Settings | Both | Loan Settings |
| 10 | Locations (State, Region, Branch tabs) | Both | State, Region, Branch, Business Branches (4 → 1) |
| 11 | Roles | Both | Role Management |
| 12 | Role form | Both | Create, Update, View Role (3 → 1) |
| 13 | Users | Both | User Management |
| 14 | User form | Both | Register, Update, View User (3 → 1) |
| 15 | My Profile | Both | Profile |
| 16 | Unauthorized | Both | Unauthorized |
| 17 | Customers | Business only | Customer Accounts |
| 18 | Agent Allocation | Business only | Agent Allocation |
| 19 | Members | Group only | Member Management |
| 20 | Member form | Group only | Add Member, Edit Member (2 → 1) |
| 21 | Member view | Group only | View Member |
| 22 | Centres | Group only | Center Management |

### Pop-ups: 78 today → about 22 _(counted in 55 files)_

| Pop-up group | Today | Target | What happens |
| --- | --- | --- | --- |
| Filter pop-ups (group screens) | 9 | 0 |  **[Redundant]**  Centre, member, application, document, tele-verification, fee, disbursement, collection and summary each have their own filter pop-up. They become one filter bar on the screen |
| Stage pop-ups | 13 | 2 |  **[Merged]**  Group: apply, view application, documents, tele-verification, fee, disbursement (10). Business: document verification and tele-verification (3). Target: one apply form and one stage detail panel in the Loan Pipeline |
| Collection, penalty and loan detail pop-ups | 22 | 4 |  **[Merged]**  Business: EMI calendars, EMI edit, history, penalty, and the pop-ups in the two collection screens (13). Group: collection sheet, collection details, full loan details, foreclosure (9). Target: collect payment, payment history, penalty waive, foreclosure |
| Master add and update pop-ups | 11 | 2 |  **[Merged]**  State, region, branch and business branch each have separate add and update pop-ups; centre has add, update and view. Target: one location form and one centre form |
| Centre members and size requests | 9 | 3 |  **[Merged]**  Add members, remove members, size requests, my requests, approve, reject, request increase. Target: manage members, request list, request or decide |
| Member pop-ups | 3 | 0 |  **[Redundant]**  Document preview and message pop-ups repeated inside the member form and view. They use the shared ones |
| Other business pop-ups | 11 | 9 |  **[Needed]**  Agent allocation (3), loan settings, register user, upload source and customer review stay. The two dashboard pop-ups become one; the two report pop-ups become one |
| Shared pop-ups (new) | 0 | 2 | One document preview and one message or confirm pop-up, used by every screen. Today these are repeated inside many of the groups above |
| Total | 78 | about 22 |  |

Screens are counted from the routes in `App.jsx`; the 6 public website pages and the login page are not included. Pop-ups are counted from the dialog and modal tags in the frontend code. The purpose of a few unnamed pop-ups is taken from the file they sit in.
