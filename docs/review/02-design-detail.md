# Design detail

> Base doc copied from the **System Review** page, tab "Design detail" (https://claude.ai/artifact/GgYKwim7TMeWqZ2mxmpJ1b, Version 1796099552-384a, read 2026-12-02).
> Figures were checked against the legacy code on 30 Nov 2026. Change this file only through `/docs-sync` or an approved spec.

## Issues in detail

Where each issue sits in the system and what it causes. The Review tab lists the same issues in one line each, with their tickets.

### A. Tables and fields _(database)_

| Issue | Where | Effect | Severity |
| --- | --- | --- | --- |
| No instalment list for business loans | `loan_schedule` is one row per loan; the amount due is recalculated each time. Only daily `payment_collection` rows exist | Unpaid days leave no record, so overdue cannot be listed or checked |  **[High]**  |
| Paid amount kept in 4 places | `loan_schedule.total_paid_amount`, `emi_paid_amount`, `payment_collection.paid_amount`, `loan_transaction.paid_amount`, plus outstanding, overpay and overdue totals | Copies drift apart; screens and reports disagree; two repair routines run at every startup to fix them |  **[High]**  |
| Group and business store money differently | Group: `loan_emi` + `loan_collection` + `loan_collection_receipt`. Business: one schedule row + daily collection rows + `loan_transaction` | Same report or screen has to be written twice |  **[Medium]**  |
| Customer details still copied onto loans  **[Partly fixed]**  | Done (R-09): `customer` table with unique Aadhaar; every application has a mandatory `customer_id`. Left: `loan_applications` still holds name, phone, Aadhaar, PAN and address as a copy; `loan_schedule` copies name and phone | A corrected phone or name on the customer does not show on older loans |  **[Low]**  |
| Amounts and rates in floating point | 7 fields are Double: `loan_applications.loan_amount`, `existing_loan_amount`, `loan_schedule.interest_rate`, allocation loan amount, disbursed amount, processing fee paid, member monthly income | Rounding errors in paise |  **[Medium]**  |
| Three rate fields on the business schedule  **[Partly fixed]**  | Done (R-05): rate and basis are stored as entered (`interest_rate_input`, `interest_basis`). Left: the old `loan_schedule.interest_rate` (Double, yearly equivalent) is still kept beside them | Unclear which rate a screen or report should read |  **[Low]**  |
| Text IDs in group loans | `member_loans` stores member, centre, branch, region and state ids as VARCHAR with no foreign keys; business uses numbers with foreign keys | Orphan rows are possible; joins are slow |  **[Medium]**  |
| No overdue or NPA status | Both loan types use one status list: APPLIED, ACTIVE, COMPLETED, CLOSED, FORECLOSED, REJECTED | Overdue and NPA cannot be reported |  **[Medium]**  |
| "Who did it" stored about 10 ways | Numeric `create_by` on business collection tables; text `created_by`, `created_by_user_id`, `applied_by`, `collected_by`, `recorded_by_user_id`, `waived_by` and others elsewhere | No reliable audit trail |  **[Low]**  |
| One schema for everything | All 58 tables are in one schema; shared, business and group tables are mixed and told apart only by name or a loan-type column | No clear boundary between loan types; access cannot be limited per loan type at database level |  **[Low]**  |
| Legacy and duplicate tables | `user` / `role` duplicate `users` / `roles` but are still written at startup; group `settings` is still read beside `loan_settings`; three job-log tables; `business_loan_fund_transaction` is used by no code | Confusion about which one is live |  **[Low]**  |
| Typos and one odd collation | `miscellenous_fee` is a real column name; `dailY_emi` and `WaivedBy` are misspelt only in code (the columns are correct). One baseline table uses `0900_ai_ci`, the rest `general_ci` | Confusing names; collation needs care on fresh databases |  **[Low]**  |

### B. Code functionality and logic _(backend + frontend)_

| Issue | Where | Effect | Severity |
| --- | --- | --- | --- |
| About 10 code paths update balances | Business collection, collection-status update, monthly penalty, penalty waive/settle, group collection, group penalty, foreclosure, nightly EMI job, and 2 repair routines at startup. Excel imports save rows without updating totals | When one path forgets a total, balances go wrong |  **[High]**  |
| Early payment keeps group loans open | An EMI paid before its due date is marked ADVANCE and never becomes PAID; the loan completes only when every EMI is PAID | A fully paid loan stays open; the member cannot take a new loan |  **[High]**  |
| Penalties are wrong | Group: penalty stays at the first-day amount (₹5) because the nightly job skips EMIs already marked DUE, and is charged again in full after a paid or waived penalty if the EMI is still partly paid. Business: runs once per month and skips closed and fully paid loans, but keeps charging unpaid loans past their end date | Customers are charged incorrectly |  **[High]**  |
| Loans do not close properly | Business loans stay ACTIVE until an admin closes them; group foreclosure saves a foreclosure row but no collection or receipt | Active-loan counts and collections are misstated |  **[High]**  |
| Group overdue report reads business data | The group Overdue EMI Report is a copy of the business one and reads `loan_schedule` and `payment_collection` | Management sees wrong numbers |  **[High]**  |
| Old group loans use a different interest rule  **[Partly fixed]**  | Done (R-05, R-17): business loans and new group loans use one calculator (`EmiCalculator`). Left: group loans made before R-17 keep their one-time amount × rate ÷ 100 interest | Two rules to explain for older group loans |  **[Low]**  |
| Scope decided by request headers  **[Partly fixed]**  | Done: permissions now come from the database and are checked where an API has a check. Left: 25 older endpoints still take `loanType` and role name from headers (checked against the user's role mappings); role names are written into code (`LoanAccessService`) | A header cannot reach a loan type the user does not hold, but scope rules live in two places |  **[Medium]**  |
| User id taken from the request in one place  **[Partly fixed]**  | Done: business and group collection use the logged-in user. Left: the collection-status update records `updatedBy` from the request; centre create/update does the same | An edit can be recorded against the wrong user |  **[Low]**  |
| Six stages built twice | Application, document check, tele-verification, processing fee, disbursement and collection each have a business screen and a group screen (12 screens); dashboards are also separate | Every change is made twice and can differ |  **[Medium]**  |
| Two accounts for staff in both loan types | One login screen, but a user record belongs to one loan type; loan type is picked at login and role after | Extra passwords; no single view of a person |  **[Low]**  |
| Messy code layout | Two service folders (`service/impl` 18 files, `serviceimpl` 55 files); duplicate user models; 6 scheduled jobs left commented out. Tests have grown to 55 classes | Slow, risky changes |  **[Low]**  |
| Nine redundant screens | Agent Collection, Daily Email Config, Business Branches, Edit Member, Update Role, View Role, Update User, View User and Select Role each repeat another screen | 46 screens where 22 would do; the same change is made in two places and staff are unsure which screen to use |  **[Medium]**  |
| 78 pop-ups, many of them repeats | 9 separate filter pop-ups; document-preview and message pop-ups repeated inside many screens; separate add and update pop-ups for each master | 78 pop-ups where about 22 would do; screens behave differently for the same action |  **[Low]**  |

### C. Infrastructure and security _(hosting, access, secrets)_

| Issue | Where | Effect | Severity |
| --- | --- | --- | --- |
| 108 of 180 APIs have no permission check | Includes group foreclosure, loan close and reject, schedule generation, Excel import, role and user edits, and settings | Any logged-in user can call them |  **[High]**  |
| Anyone logged in can create users | The user-register endpoint needs a login but no role | A user can create an admin |  **[High]**  |
| Secrets stored in the code repository | DB password, email key and Cloudinary keys sit in property files in git; the JWT signing key is written directly in `JwtTokenProvider` | Anyone with repository access has the keys and can forge logins |  **[High]**  |
| Seed users with fixed passwords | `AdminInitializer` and `AdminUserInitializer` run at startup in every environment | Known passwords on every environment |  **[High]**  |
| Customer data in the browser console | The loan application form logs the whole form and the submitted data, including Aadhaar, PAN and phone | Exposed on shared counter PCs |  **[Medium]**  |
| Login tokens last 24 hours and cannot be revoked | Expiry is fixed in code; no refresh token, logout or block list | A stolen token works for a day; an exited staff member keeps access |  **[Medium]**  |
| Customer files held by a third party | All uploads go to Cloudinary; an unused disk-storage service is also in the code | KYC documents sit outside the company's own backups and control |  **[Medium]**  |
| Manual deploys and backups | Jar copied by hand and started with `java -jar`; manual `mysqldump` | No rollback plan beyond the runbook; untested restores |  **[Medium]**  |
| No monitoring or alerts | No health or metrics endpoints; logs only on the server | Failed jobs and errors go unnoticed |  **[Medium]**  |
| Scheduled jobs have no lock | 5 active jobs, 2 of them every minute | They would run twice if two copies of the app are started |  **[Low]**  |
| API address falls back to localhost  **[Partly fixed]**  | Done: the address comes from `VITE_API_BASE_URL`. Left: a build without it silently points at `localhost:3042` | A wrong build fails only when used |  **[Low]**  |
| Plain-HTTP and localhost origins allowed | `http://shreenidhifinance.com` and three localhost addresses are in the CORS list in every environment | Traffic can be sent unencrypted |  **[Low]**  |

## Database detail

### The five shared money tables _(same structure in both loan schemas)_

| Table | Holds | Replaces in business | Replaces in group |
| --- | --- | --- | --- |
| `loan_account` | One row per disbursed loan: principal, rate + basis, tenure, start and end dates, status (ACTIVE, OVERDUE, NPA, CLOSED, FORECLOSED) | Loan header part of `loan_schedule` | Money fields of `member_loans` |
| `loan_installment` | One row per due date: amount due, principal and interest split, paid so far, status | Nothing; today recalculated every time | `loan_emi` |
| `loan_charge` | Penalties, processing fee, other fees, waivers and rebates, each with a reason and who approved it | `penalty`, `penalty_history` | `loan_penalty`, processing and miscellaneous fee fields |
| `loan_receipt` | Every rupee received: date, mode, reference, collected by (taken from the login) | `payment_collection`, `loan_transaction` | `loan_collection`, `loan_collection_receipt`, foreclosure settlement |
| `loan_allocation` | How each receipt is split across instalments and charges (penalty first, or EMI only) | `loan_transaction.emi_applied_amount` / `penalty_applied_amount`, `penalty_payment` | Single EMI link on a collection |

### Field changes _(today → target)_

| Area | Today | Target | Why |
| --- | --- | --- | --- |
| Paid and outstanding totals | `total_paid_amount`, `emi_paid_amount`, `total_outstanding_amount`, `over_pay_amount`, `over_due_amount`, `outstanding_amount_after_payment` | Worked out from `loan_allocation`; at most one cached balance on `loan_account`, written only by the posting service | One source for every rupee |
| Customer details on loans | `customer_id` is already on every application (R-09). Name, phone, Aadhaar, PAN, address are still copied on `loan_applications`; name and phone on `loan_schedule` | Only `customer_id` / `member_id` on loans; read details from the customer or member | Corrections show everywhere |
| Money types | Double on 7 fields: loan amount, existing loan amount, schedule rate, allocation loan amount, disbursed amount, processing fee paid, member monthly income | DECIMAL(15,2) for money, DECIMAL(9,4) for rates; BigDecimal in code | No rounding errors |
| Interest fields | Business schedule: `interest_rate` (Double) + `interest_rate_input` + `interest_basis`. Application and `member_loans`: rate + basis (R-05, R-17) | One `rate` + `rate_basis` + `tenure_months` on `loan_account` | One rule, 360-day basis |
| Keys | Group text ids on `member_loans` (member, centre, branch, region, state), no foreign keys; business numeric | Numeric keys with foreign keys everywhere; the readable loan number stays as a display field | Data integrity, speed |
| Who did it | About 10 column names, some numeric and some text | `created_by` / `updated_by` = user id on every table, plus `audit_log` for changes to money and status | Reliable audit trail |
| Stage and status | Business stage text ("Document Verification"/"Pending"); group stage codes (APPLY…DISBURSED); one status list without overdue | A stage list per loan type in a lookup table; account status gains OVERDUE and NPA | One pipeline screen, overdue reports |
| Settings | `settings` (group, still read by penalty and schedule code) and `loan_settings` | One `loan_settings` row per loan type in `sn_core` | One admin screen |
| Job logs | `penalty_run_log`, `report_scheduler_log`, `daily_mail_logs` | One `job_run_log` (job, date, result, rows) | Jobs run once per day, never twice |
| Names and collation | `miscellenous_fee` column; `dailY_emi` and `WaivedBy` in code; one table on a different collation | Renamed through Flyway; one collation across all three schemas | Fresh installs work |
| Legacy | `user`, `role` tables, written at startup by `AdminUserInitializer` and `RoleInitializer`; unused `business_loan_fund_transaction` | Removed after a read check, with the startup code | Less confusion |

All changes go through new Flyway scripts. Old tables are kept read-only until the new balances have been reconciled against them, loan by loan.

## Misleading and redundant fields, field by field

### Count by loan type _(recounted from the code)_

| Kind | Business | Group | Shared | Total |
| --- | --- | --- | --- | --- |
| Misleading | 19 | 11 | 0 | 30 |
| Redundant: copy of data held elsewhere | 25 | 4 | 2 | 31 |
| Redundant: duplicate of another field | 8 | 3 | 4 | 15 |
| Redundant: never used | 3 | 5 | 0 | 8 |
| Redundant: legacy table | 0 | 2 | 9 | 11 |
| Redundant total | 36 | 14 | 15 | 65 |
| Removed in target (redundant + misleading that are replaced) | 52 | 21 | 15 | 88 |
| New fields in the five money tables | 29 | 29 | 0 | 58 |
| Net change | 23 fewer | 8 more | 15 fewer | 30 fewer |

### Misleading fields: 30 _(used, but the value can be wrong or stale)_

| Loan type | Table | Fields | Why it misleads | In target |
| --- | --- | --- | --- | --- |
| Business | `loan_schedule` | `total_paid_amount`, `emi_paid_amount`, `total_outstanding_amount`, `penalty_amount` | Running totals written by many code paths and a repair routine | Removed; worked out from `loan_allocation` |
| Business | `loan_schedule` | `status` | Stays ACTIVE after full payment until closed by hand | `loan_account.status`, set after every posting |
| Business | `loan_schedule` | `interest_rate` | Holds the yearly equivalent, not the rate entered; floating point | One rate and basis on `loan_account` |
| Business | `loan_schedule` | `monthly_fixed_emi`, `create_by`, `update_by` | Always empty, always empty, always 0 | Removed; who-did-it comes from the login |
| Business | `payment_collection` | `over_pay_amount`, `over_due_amount` | Overpay is only ever 0; overdue is set differently by different paths | Removed; worked out from instalments |
| Business | `loan_transaction` | `outstanding_amount_after_payment` | Snapshot of a running total | Removed |
| Business | `penalty` | `paid_amount`, `create_by` | Running total; the penalty job records user 0 | `loan_charge` with allocations |
| Business | `disbursement_records` | `loan_new_status` | Sent by the screen, yet it decides whether the schedule is created | Removed; the stage comes from the pipeline |
| Business | `loan_applications`, `processing_fee_records`, `disbursement_records` | `loan_amount`, `existing_loan_amount`, `amount_paid`, `disbursed_amount` | Money in floating point | Exact decimals; `amount_paid` moves to `loan_receipt` |
| Group | `loan_emi` | `paid_amount`, `emi_status` | Foreclosure marks instalments fully paid even with a rebate; ADVANCE never becomes PAID | `loan_installment` |
| Group | `loan_penalty` | `paid_amount`, `penalty_status`, `dpd` | A waiver resets paid to 0; status says WAIVED when only part was waived; days overdue freezes | `loan_charge` with allocations |
| Group | `member_loans` | `loan_status`, `emi_amount` | Never completes if an instalment was paid early; EMI is the figure sent by the screen, not the one calculated | `loan_account` |
| Group | `member_loans` | `current_stage`, `processing_fee` | Free text that says TELE_VERIFIED on a rejection; holds a percent although the name suggests an amount | Stage code from the lookup; field renamed |
| Group | `loan_processing_fee` | `payment_status` | Set to PAID whatever amount was received | Set from the receipt |
| Group | `members` | `monthly_income` | Money in floating point | Exact decimal |

### Redundant fields: 65 _(removed in the target)_

| Loan type | Kind | Table | Fields | Count |
| --- | --- | --- | --- | --- |
| Business | Copy | `loan_applications` | Name, gender, marital status, phone, email, address, district, state, pincode, date of birth, Aadhaar, PAN, business name, business type (master: `customer`) | 14 |
| Business | Copy | `televerification_records` | Customer name; guarantor 1 and 2 name and contact | 5 |
| Business | Copy | `agent_customer_assignments` | Agent name, customer name, customer phone, loan amount | 4 |
| Business | Copy | `loan_schedule` | Customer name, customer phone | 2 |
| Business | Duplicate | `loan_schedule` | `disbursed_amount`, `disbursed_date` (also on the disbursement record) | 2 |
| Business | Duplicate | `processing_fee_records`, `shop_verification_records`, `disbursement_records` | `agent_id`, `loan_new_status`, `collection_agent_user_id` | 3 |
| Business | Duplicate | `payment_collection`, `penalty_history`, `penalty_payment` | `daily_emi`; `loan_application_id` on both penalty tables | 3 |
| Business | Never used | `loan_applications`, `loan_transaction`, `customer` | `customer_user_id`, `payment_collection_id`, `source_application_id` | 3 |
| Group | Copy | `member_loans`, `center` | `branch_id`, `region_id`, `state_id` on the loan; `region_id` on the centre (the centre and branch already give these) | 4 |
| Group | Duplicate | `loan_processing_fee`, `loan_collection_receipt`, `nominees` | `processing_fee`, `emi_applied_amount`, `member_id` | 3 |
| Group | Never used | `member_loans`, `loan_collection_receipt`, `loan_penalty` | `loan_scheme_id`, `miscellenous_fee`, `total_installments`, `emi_only`, `remarks` | 5 |
| Group | Legacy | `settings` | Key and value; only one key exists and no logic reads it | 2 |
| Shared | Copy | `report_scheduler_log` | `loan_type`, `report_type` (already on the schedule row) | 2 |
| Shared | Duplicate | `user_role_mapping`, `role_action_mapping`, `daily_mail_logs` | `loan_type` on both mappings (the role already has it); `ist_time`, `server_time_zone` | 4 |
| Shared | Legacy | `user`, `role` | All columns; only startup code writes them | 9 |

### Saved but never read: 46 _(kept, not counted as redundant)_

| Loan type | Table | Fields | Count | Why kept |
| --- | --- | --- | --- | --- |
| Business | `televerification_records`, `processing_fee_records`, `shop_verification_records`, `disbursement_records` | Check results, remarks, payment method, dates, reference numbers | 30 | They are the only proof of each step. The system saves them but never shows or uses them; the target shows them on the stage tab |
| Group | `member_loans`, `loan_documents`, `loan_processing_fee` | `closed_by`, `verified_by`, `collected_by` | 3 | Who-did-it stamps |
| Group | 13 group tables | Readable ids such as `member_loan_id`, `center_id`, `member_id` | 13 | Each repeats the numeric id with a prefix. Kept for display; no longer used to link tables |

Net change counts only the flagged fields against the 29 new fields per loan type. It leaves out key and who-did-it columns on the new tables, and unflagged columns that go when an old table is removed. A full column count needs the table specs.

## Code architecture and logic changes

| Area | Today | Target |
| --- | --- | --- |
| Posting money | About 10 places change balances, each in its own way; 2 repair routines run at startup | One `LoanPostingService`: record receipt → split it (penalty first or EMI only) → update instalments and charges → set status, all in one database transaction. Repair routines are removed |
| Schedule | Business recalculates the due amount on every read; group creates EMIs at disbursement | One schedule generator creates `loan_installment` rows at disbursement: daily calendar days for business, EMI frequency for group |
| Interest | One calculator (`EmiCalculator`) already serves business and new group loans; older group loans keep one-time interest | Same calculator: BigDecimal, scale 2, HALF_UP, 360-day basis. Existing group loans keep their original figures |
| Penalty | Group: stuck at the first-day amount, and charged again after a paid or waived penalty. Business: keeps charging unpaid loans past their end date | A penalty rule per loan type writes `loan_charge` rows; runs once per date (checked in `job_run_log`); stops when the loan closes |
| Status and closing | Manual close for business; early-paid group EMIs stay ADVANCE; no overdue status | Status set after every posting; a nightly job marks OVERDUE and NPA; closing follows decision 6 |
| Foreclosure | Group foreclosure saves a foreclosure row but no collection or receipt | Settlement is a normal receipt through the posting service, plus a rebate charge if approved |
| Loan stages | 6 stages, each with a business screen and a group screen, and separate services | One pipeline engine: stages per loan type stored as data; shared verification, fee and disbursement steps; stage permission by action (R-15) |
| Login | One login screen; loan type picked at login, role after; one user record per loan type; the token carries no loan type, so 25 endpoints read it from a header | One `user_login` per person, then pick a workspace; the token carries user id and loan type; the server does not read headers for scope |
| Permissions | Permission checks work but are missing on 108 of 180 APIs; role names written into code | Every endpoint checks an action (e.g. `loan.foreclose`); roles → actions seeded by Flyway and edited in Role Management |
| Who acted | Collections use the logged-in user; the collection-status update and centre create/update take the user id from the request | Always from the login (`JwtHelper`) |
| Reports | Read stale fields; group overdue report uses business data | One report service reads the money tables of the chosen schema; shared filters (branch, agent, date) |
| Frontend | 46 screens; menus coded per role; API address from an environment variable with a localhost fallback | 22 screens; Loan Pipeline with stage tabs; shared masters and reports; menu built from the user's actions; no localhost fallback |
| Tests | 55 backend test classes; browser tests kept outside the repository | Add unit tests for posting, schedule and penalty; API permission tests and browser tests run on every pull request |

### Backend modules _(one Spring Boot app, split by area)_

| Module | Schema | Contains |
| --- | --- | --- |
| `core` | `sn_core` | Login, users, roles, actions, branches, settings, audit, job log |
| `ledger` | both loan schemas | Five money tables, posting service, schedule generator, interest calculator, penalty rules |
| `business` | `sn_business` | Customers, applications, stage records, agent allocation |
| `group` | `sn_group` | Members, centres, member loans, stage records |
| `reporting` | reads all three | Dashboards, reports, Excel exports, scheduled mails |
| Database access | one server | One connection pool; entities name their schema; Flyway keeps one migration folder per schema. Being on one server allows joins between core and a loan schema |

## Security controls

### Security controls _(needed with or without Azure)_

| Control | What it fixes | When |
| --- | --- | --- |
| Permission check on every API, by action | 108 unprotected APIs, open user register | Login (T-03) |
| Move secrets out of git and code, and rotate them | Keys in the repository, JWT key in code | Base architecture (T-00) |
| Remove seed passwords; force a reset on first login | Known default passwords | Login (T-01) |
| Short-lived token + refresh token; revoke on logout or deactivation | 24-hour tokens that cannot be stopped | Login (T-04) |
| Never log personal data; mask Aadhaar and PAN on screens | Console logging of KYC data | Base architecture (T-00) |
| HTTPS only; drop the http and localhost origins in production | Unencrypted traffic | Azure (T-30) |
| audit_log for money, status and permission changes | No trail of who changed what | Step 1 and Clean-up (T-07, T-17) |
| Encrypted, private file storage with backups | KYC files held by a third party | Azure (T-29) |
| Read-only reporting account; production access through approvals | Wide database access | Now |
