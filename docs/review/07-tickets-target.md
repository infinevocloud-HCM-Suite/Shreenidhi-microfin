# Tickets: target state

> Base doc copied from the **System Review** page, tab "Tickets: target state" (https://claude.ai/artifact/GgYKwim7TMeWqZ2mxmpJ1b, Version 1796099552-384a, read 2026-12-02).
> Figures were checked against the legacy code on 30 Nov 2026. Change this file only through `/docs-sync` or an approved spec.

## Tickets: target state

31 tickets that build the target design. The order is: build the database, migrate and rebuild nightly, then code on top, then cut over. Same size scale: **S** up to 2 days · **M** 3 to 5 days · **L** 1 to 2 weeks · **XL** 3 to 4 weeks, for one developer, including tests and excluding UAT. Names of new tables and fields are proposals until each spec is written.

### Size summary _(target state)_

| Size | Tickets | Rough effort |
| --- | --- | --- |
| M (3 to 5 days) | 13 | about 52 days |
| L (1 to 2 weeks) | 11 | about 88 days |
| XL (3 to 4 weeks) | 7 | about 126 days |
| Total | 31 | about 265 working days for one developer; less elapsed time with two or three working in parallel |

### Order of work _(database first, then migration, then code)_

| Step | Work | Depends on |
| --- | --- | --- |
| Harness and base | Development harness and the new repository skeleton (T-00) | Nothing |
| 1. Database | Create the business and group schemas and the new tables in them. Today's tables are not touched | Decision 8 |
| 2. Migration | Copy business loans, then group loans, into the new tables; rebuild them every night; compare each loan with the old figures. The old tables stay the live record | Step 1; decisions 3 and 9 |
| 3. Read-only screens | Reports for both loan types, Loan Accounts with statement, and Dashboard, all reading the new tables | Step 2 |
| 4. Money logic | Posting service, penalty rules, overdue and NPA status, foreclosure. Tested against the migrated data, not yet live | Step 2; decisions 1, 2, 6 |
| 5. Cut-over | One loan type at a time: stop the nightly rebuild, switch payments to the new tables and the one Collection screen; the old tables become read-only | Steps 3 and 4 |
| 6. Screens | Loan Pipeline with tabs, Locations, shared forms and pop-ups: 46 → 22 screens | Step 5 for the pipeline; the rest at any time |
| 7. Clean-up | Remove the old tables and copied fields, numeric keys for group loans, move the kept tables into the three schemas | Step 5 for both loan types |
| Login and permissions (parallel) | One login, workspace pick, token with loan type, action check on every API, one menu | Decisions 4 and 5 |
| Azure (parallel) | Move as-is first (Container Apps, Flexible Server, Blob, Key Vault, pipeline), then continue the steps there | Decision 7; T-00 |

### By priority and loan type _(target state)_

| Level | Business only | Group only | Both loan types | Total |
| --- | --- | --- | --- | --- |
|  **[High]**  | 1 | 2 | 9 | 12 |
|  **[Medium]**  | 0 | 1 | 10 | 11 |
|  **[Low]**  | 0 | 0 | 8 | 8 |
| Total | 1 | 3 | 27 | 31 |

### Target-state tickets _(31, highest priority first, then by step)_

| ID | Ticket | Loan type | Priority | Phase | Size | Tables and fields | Screens, pop-ups, menu | Depends on |
| --- | --- | --- | --- | --- | --- | --- | --- | --- |
| T-07 | Create the business and group schemas and the five money tables in each; audit log, job log and stage list |  **[Both]**  |  **[High]**  | 1. Database | M | New: `loan_account`, `loan_installment`, `loan_charge`, `loan_receipt`, `loan_allocation` in each loan type; `audit_log`, `job_run_log`, stage list | None | Decision 8 |
| T-09 | Schedule generator: instalment rows (daily for business, by frequency for group). Written for the migration, reused at disbursement |  **[Both]**  |  **[High]**  | 2. Migration | L | `loan_account`, `loan_installment` | Disbursement screens | T-07; decision 3 |
| T-13 | Migrate business loans to the money tables, rebuild them every night and reconcile loan by loan. The old tables stay the live record |  **[Business]**  |  **[High]**  | 2. Migration | XL | From `loan_schedule`, `payment_collection`, `loan_transaction`, `penalty`, `penalty_payment`, `penalty_history` | None; a reconciliation report for review | T-07, T-09; decision 9 |
| T-14 | Migrate group loans to the money tables, rebuild them every night and reconcile loan by loan. The old tables stay the live record |  **[Group]**  |  **[High]**  | 2. Migration | XL | From `loan_emi`, `loan_collection`, `loan_collection_receipt`, `loan_penalty`, `member_loans` money fields | None; a reconciliation report for review | T-07, T-09; decision 9 |
| T-08 | Posting service: save the receipt, split it, update instalments and status in one step |  **[Both]**  |  **[High]**  | 4. Money logic | XL | `loan_receipt`, `loan_allocation`, `loan_installment`, `loan_charge`, `loan_account` | Collection screens and pop-ups (same look, new API) | T-07; tested against the migrated data |
| T-10 | Penalty rules write charges; run once per date |  **[Both]**  |  **[High]**  | 4. Money logic | L | `loan_charge`, `job_run_log`, `loan_settings` | Penalty lists, Loan Settings | T-08; decision 1 |
| T-12 | Foreclosure as a receipt plus a rebate charge |  **[Group]**  |  **[High]**  | 4. Money logic | M | `loan_foreclosure`, `loan_receipt`, `loan_charge` | Foreclosure pop-up | T-08; decision 2 |
| T-31 | Cut-over, one loan type at a time: stop the nightly rebuild, switch payments to the posting service, make the old money tables read-only |  **[Both]**  |  **[High]**  | 5. Cut-over | M | Old money tables become read-only; `job_run_log` records the switch | Collection screens move to the new API; a short planned stop while switching | T-08, T-10, T-12, T-20 |
| T-01 | One login per person, then pick a workspace |  **[Both]**  |  **[High]**  | Login (parallel) | L | New: `user_login` (password, super-admin flag). Existing: `users` gains a link to it | Login; new Workspace pick screen; Select Role removed | Decision 4 |
| T-02 | Token carries the loan type; stop reading loan type and role from headers (25 endpoints) |  **[Both]**  |  **[High]**  | Login (parallel) | M | None | Every group screen (API calls only, no visible change) | T-01 |
| T-03 | Every API checks an action; roles to actions seeded by Flyway; no role names in code |  **[Both]**  |  **[High]**  | Login (parallel) | L | `actions`, `role_action_mapping`, `roles` | Role form; all menus | None |
| T-04 | Short-lived token with refresh; revoke on logout or deactivation |  **[Both]**  |  **[High]**  | Login (parallel) | M | New: refresh-token table | Login, logout, session-expired message | T-01 |
| T-21 | Loan Accounts list and loan statement for both loan types |  **[Both]**  |  **[Medium]**  | 3. Read-only screens | L | `loan_account`, `loan_installment`, `loan_receipt`, `loan_charge` | Replaces Member Loan Summary; new for business; statement replaces the Collection Sheet pop-ups | T-13, T-14 |
| T-26 | One report service: Loan, Daily Collection, Overdue and Agent Efficiency for both loan types; one Report Schedules screen |  **[Both]**  |  **[Medium]**  | 3. Read-only screens | XL | Reads the money tables; `report_download_log`, `job_run_log`; one schedule table | Reports; Report Schedules (2 screens become 1); Agent Efficiency (2 become 1) | T-13, T-14 |
| T-11 | Status job for OVERDUE and NPA; closing rule |  **[Both]**  |  **[Medium]**  | 4. Money logic | M | `loan_account.status` | Dashboards, loan lists (new status values) | T-08; decision 6 |
| T-20 | One Collection screen |  **[Both]**  |  **[Medium]**  | 5. Cut-over | XL | `loan_receipt`, `loan_allocation`, `loan_installment`, `loan_charge` | 3 screens become 1; 22 pop-ups become 4; menu: 3 items become 1 | T-08, T-10 |
| T-19 | Loan Pipeline screen with a tab per stage |  **[Both]**  |  **[Medium]**  | 6. Screens | XL | Stage list; existing stage-record tables | 11 stage screens become 1; 13 stage pop-ups become 2; menu: 11 items become 1 | T-03, T-31 |
| T-15 | Remove the old money tables and copied fields after reconciliation |  **[Both]**  |  **[Medium]**  | 7. Clean-up | L | Removed: 10 old money tables; customer copies on `loan_applications` and `loan_schedule`; the extra rate fields | Every screen that read them (covered by T-19 to T-26) | T-31 for both loan types; T-19 to T-26 |
| T-16 | Numeric keys and foreign keys for group loans |  **[Group]**  |  **[Medium]**  | 7. Clean-up | L | `member_loans`: member, centre, branch, region, state ids; `center_member_mapping`, `loan_documents` and other group tables | None visible | T-31 |
| T-17 | One style for "who did it", plus the audit log |  **[Both]**  |  **[Medium]**  | 7. Clean-up | M | `created_by` / `updated_by` on every table; `audit_log` | None visible | T-07 |
| T-05 | Combined roles for staff who work in both loan types |  **[Both]**  |  **[Medium]**  | Login (parallel) | M | `user_role_mapping`, `roles` | User form, Workspace pick | Decision 5; T-01 |
| T-06 | One menu built from the user's actions |  **[Both]**  |  **[Medium]**  | Login (parallel) | M | `actions` | Menu: 34 admin items become 19 | T-03 |
| T-29 | Customer files in private company storage |  **[Both]**  |  **[Medium]**  | Azure (parallel) | L | `loan_files`, `member_files`, `nominee_files`, `loan_documents`, `disbursement_files`, `shop_verification_files`: file address fields | Every upload and document preview | T-28, or own storage |
| T-22 | One Dashboard |  **[Both]**  |  **[Low]**  | 3. Read-only screens | L | Reads the money tables | 3 screens become 1; 2 pop-ups become 1 | T-13, T-14; T-11 for the overdue figures |
| T-23 | Locations screen with State, Region and Branch tabs |  **[Both]**  |  **[Low]**  | 6. Screens | M | `states`, `region`, `branch` | 4 screens become 1; 11 master pop-ups become 2; menu: 4 items become 1 | None |
| T-24 | One form each for roles, users and members |  **[Both]**  |  **[Low]**  | 6. Screens | M | None | Role 3 become 1, User 3 become 1, Member 2 become 1 | None |
| T-25 | Shared filter bar, document preview and message pop-ups |  **[Both]**  |  **[Low]**  | 6. Screens | M | None | 9 filter pop-ups removed; repeated preview and message pop-ups become 2 | None |
| T-18 | Rename misspelt columns, one collation, drop legacy tables |  **[Both]**  |  **[Low]**  | 7. Clean-up | M | `miscellenous_fee`; removed: `user`, `role`, `settings`, 3 job-log tables | Loan Settings (group settings move here) | None |
| T-27 | Move the kept tables into the core, business and group schemas |  **[Both]**  |  **[Low]**  | 7. Clean-up | L | 41 kept tables move; the money tables are already in their schemas | None visible | T-15 |
| T-28 | Move hosting to Azure as it is |  **[Both]**  |  **[Low]**  | Azure (parallel) | XL | None (same database, new server) | None visible; new web addresses | Decision 7; T-00 |
| T-30 | Automatic build, test and deploy with an approval step |  **[Both]**  |  **[Low]**  | Azure (parallel) | L | None | None | T-28, or today's server |

Priority: High = corrects money records or access, Medium = removes duplicate data or screens that cause errors, Low = clean-up and hosting. The list is sorted by priority, but the work still has to follow the Phase and Depends-on columns. Until cut-over (T-31) the old tables are the only place payments are written; the new tables are rebuilt from them each night, one loan at a time, so figures there are up to a day old. Decisions refer to the numbered list at the end of the Review tab. A ticket that depends on a decision cannot be specced until that decision is made.
