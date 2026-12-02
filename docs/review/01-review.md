# Review

> Base doc copied from the **System Review** page, tab "Review" (https://claude.ai/artifact/GgYKwim7TMeWqZ2mxmpJ1b, Version 1796099552-384a, read 2026-12-02).
> Figures were checked against the legacy code on 30 Nov 2026. Change this file only through `/docs-sync` or an approved spec.

| Measure | Today → target | Note |
|---|---|---|
| Screens | 46→22 | inside the app; 6 public pages extra |
| Menu items | 34→19 | the two admin menus, 17 + 17 |
| Pop-ups | 78→~22 | in 55 files; see Screens tab |
| Copies of paid amount | 4→1 | copies disagree |
| Balance update paths | ~10→1 | each can miss one |
| Misleading fields | 30→0 | 23 replaced by the money tables, 7 corrected in place |
| Redundant fields | 65→0 | copies, duplicates, unused, legacy; removed |
| Fields removed vs added | 88→58 | 95 flagged − 7 corrected in place = 88 removed; 58 new (29 per loan type); 30 fewer |
| Unprotected APIs | 108→0 | of 180 |
| Schemas | 1→3 | 58 tables mixed in one today; core · business · group |

## 1. Summary of issues

_Key: T = ticket · T-00 = harness and base architecture · Partly fixed part already solved_

### High 11 issues
Wrong money or open access

| Item | Detail | Ticket |
|---|---|---|
| No instalment list for business loans | Overdue cannot be listed or checked | T-09, T-13 |
| Paid amount kept in 4 places | Copies disagree; screens and reports differ | T-08, T-15 |
| About 10 code paths update balances | One missed update makes a balance wrong | T-08 |
| Early payment keeps group loans open | The member cannot take a new loan | T-08 |
| Penalties are wrong | Customers are charged incorrectly | T-10 |
| Loans do not close properly | Active-loan counts are overstated | T-11, T-12 |
| Group overdue report reads business data | Management sees wrong numbers | T-26 |
| 108 of 180 APIs have no permission check | Any logged-in user can call them | T-03 |
| Anyone logged in can create users | A user can create an admin | T-03 |
| Secrets stored in the code repository | Keys exposed; logins can be forged | T-00 |
| Seed users with fixed passwords | Known passwords on every environment | T-01 |

### Medium 12 issues
Wrong reports or extra work

| Item | Detail | Ticket |
|---|---|---|
| Group and business store money differently | Every report and screen is built twice | T-07, T-08 |
| Amounts and rates in floating point | Rounding errors in paise | T-07 |
| Text IDs in group loans | Broken links possible; slow lookups | T-16 |
| No overdue or NPA status | Overdue and NPA cannot be reported | T-11 |
| Scope decided by request headers Partly fixed | Access rules live in two places | T-02, T-03 |
| Six stages built twice | Every change is made twice | T-19 |
| Nine redundant screens | 46 screens where 22 would do | T-01, T-20, T-23, T-24, T-26 |
| Customer data in the browser console | Aadhaar and PAN exposed on shared PCs | T-00 |
| Login tokens last 24 hours and cannot be revoked | A stolen login works for a day | T-04 |
| Customer files held by a third party | Documents outside company control | T-29 |
| Manual deploys and backups | No tested rollback or restore | T-28, T-30 |
| No monitoring or alerts | Failures go unnoticed | T-00 |

### Low 14 issues
Clean-up

| Item | Detail | Ticket |
|---|---|---|
| Customer details still copied onto loans Partly fixed | Corrections do not reach older loans | T-15 |
| Three rate fields on the business schedule Partly fixed | Unclear which rate is the right one | T-15 |
| "Who did it" stored about 10 ways | No reliable audit trail | T-00, T-17 |
| One schema for everything | No boundary between loan types | T-07, T-27 |
| Legacy and duplicate tables | Confusion about which table is live | T-00, T-01, T-18 |
| Typos and one odd collation | Confusing names | T-18 |
| Old group loans use a different interest rule Partly fixed | Two rules for older group loans | None planned: existing loans keep their figures |
| User id taken from the request in one place Partly fixed | An edit can be logged against the wrong user | T-00 |
| Two accounts for staff in both loan types | Extra passwords; no single view of a person | T-01, T-05 |
| Messy code layout | Slow, risky changes | T-00 |
| 78 pop-ups, many of them repeats | 78 pop-ups where about 22 would do | T-19, T-20, T-23, T-25 |
| Scheduled jobs have no lock | Jobs could run twice | T-00 |
| API address falls back to localhost Partly fixed | A wrong build fails only when used | T-00 |
| Plain-HTTP and localhost origins allowed | Traffic can go unencrypted | T-30 |

## 2. Database: one schema today, three in target

_Key: Green no change · Yellow changed · Blue new · Struck red removed_

**sn_core**

Shared by both loan types

-   user_login *(new)*: one per person, password, super-admin flag
-   users *(changed)* (linked to the one login), user_role_mapping, roles, actions, role_action_mapping
-   branch, region, states, user_branch_mapping
-   loan_settings *(changed)* (takes over the group settings), loan_amount_range, loan_amount_range_tenure, loan_settings_history
-   audit_log *(new)*, job_run_log *(new)*
-   report_download_log, report_scheduler_config *(changed)* (one schedule table; takes over email_schedule_config)
-   ~~user~~, ~~role~~, ~~settings~~ (group), ~~penalty_run_log~~, ~~report_scheduler_log~~, ~~daily_mail_logs~~, ~~business_loan_fund_transaction~~ (no code uses it)

**sn_business**

Shop and business loans

-   customer (one per Aadhaar, in place from R-09), guarantors, loan_files
-   loan_applications *(changed)* (customer copies removed; amount stored exactly)
-   televerification_records *(changed)* (name and contact copies removed)
-   processing_fee_records *(changed)*, disbursement_records *(changed)* (amounts stored exactly; payment moves to receipts)
-   shop_verification_records, shop_verification_files, disbursement_files
-   agent_customer_assignments *(changed)* (customer copies removed; amount stored exactly)
-   loan_account · loan_installment · loan_charge · loan_receipt · loan_allocation *(new)*
-   ~~loan_schedule~~, ~~payment_collection~~, ~~loan_transaction~~, ~~penalty~~, ~~penalty_history~~, ~~penalty_payment~~

**sn_group**

Centre-based group loans

-   members *(changed)* (income stored exactly), nominees, member_files, nominee_files
-   member_loans *(changed)* (application and terms only; money totals move out; numeric keys)
-   center *(changed)*, center_member_mapping *(changed)*, center_size_request *(changed)* (text ids become numeric keys)
-   loan_documents *(changed)*, loan_televerification *(changed)*, loan_disbursement *(changed)* (text ids become numeric keys)
-   loan_processing_fee *(changed)*, loan_foreclosure *(changed)* (numeric keys; amounts move to charges and receipts)
-   loan_account · loan_installment · loan_charge · loan_receipt · loan_allocation *(new)*
-   ~~loan_emi~~, ~~loan_collection~~, ~~loan_collection_receipt~~, ~~loan_penalty~~

## 3. Order of work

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

## 4. Effort

Working days for one developer; includes tests, excludes UAT; rough until specs are written.

| Step | What it covers | Tickets | Status | Days |
| --- | --- | --- | --- | --- |
| Development harness | Claude skills (design, build, test, fix, ship, docs-sync), reviewer and test-runner agents, safety hooks, test runner, spec template, pull-request checks in GitHub Actions. Left: browser-test set-up for the frontend, tracker files | T-00 | Done 2 Dec, about 1 day. About 2 days left | about 3 |
| Base architecture | Done: backend skeleton (Spring Boot 4.2, Java 21), modules core / business / group / ledger / reports, exact money type with tests, module-boundary tests, local MySQL with three schemas, Flyway across them, health check. Left: frontend skeleton (React, Vite, MUI, Redux, routing, layout and menu shell), shared backend pieces (login token check, error handling, who-did-it columns, current user, API conventions, safe logging), base documents and ticket list | T-00 | Started, about 1 day done. About 12 days left | about 13 |
| Login and permissions | One login, workspace pick, token with loan type, action check on every API, refresh token, one menu | T-01 to T-06 | Not started | about 32 |
| 1. Database | Five money tables in each loan schema, audit log, job log, stage list | T-07 | Not started | about 4 |
| 2. Migration | Schedule generator; move business and group loans and reconcile loan by loan | T-09, T-13, T-14 | Not started | about 44 |
| 3. Read-only screens | Reports, Loan Accounts with statement, Dashboard | T-21, T-22, T-26 | Not started | about 34 |
| 4. Money logic | Posting service, penalty rules, overdue and NPA status, foreclosure | T-08, T-10 to T-12 | Not started | about 34 |
| 5. Cut-over | One Collection screen; switch payments one loan type at a time | T-20, T-31 | Not started | about 22 |
| 6. Screens | Loan Pipeline, Locations, shared forms, filter bar and pop-ups | T-19, T-23 to T-25 | Not started | about 30 |
| 7. Clean-up | Remove old tables, numeric keys, who-did-it style, renames, schema move | T-15 to T-18, T-27 | Not started; mostly not needed in the new repository | about 32 |
| Azure and CI/CD | Move to Azure (17), customer files to Blob Storage (8), automatic build and deploy (9) | T-28 to T-30 | Not started | about 34 |
| **Total, new build** | Harness + base architecture + 31 target tickets | T-00 to T-31 | | **about 282** (about 13 months for one developer; about 254 if the Clean-up step drops) |

Ticket days use the middle of each size: M about 4, L about 8, XL about 18. Azure uses the step plan in 08-azure.md. One month = about 21 working days. Login and Azure run beside the main line, so more developers shorten the elapsed time. The new repository starts with three schemas, numeric keys and exact money types, so most of the Clean-up step (about 28 of its 32 days) may not be needed; this will be confirmed when the ticket list for the new repository is written.

## 5. Decisions still needed

1.  Penalty policy for the shared money tables: keep each loan type's rules as they are, or one rule for both.
2.  Foreclosure rebate: how it is calculated and who approves it.
3.  Daily collection days for business loans: every calendar day as today, or skip Sundays and holidays.
4.  Who may link one person across business and group loans.
5.  How roles combine when a person works in both loan types.
6.  Auto-close when fully paid. Business loans are closed by hand today, by your earlier decision.
7.  Azure: move or stay, which environments, and who owns the Azure account and costs.
8.  Create the business and group schemas at the start and put the new tables straight into them. This needs a technical check that the application and Flyway work across schemas, and a person to create the schemas and grant access.
9.  Which figure is right when a migrated loan's balance differs from the old stored total.

In the database map, "changed" means columns are added, removed or retyped. The who-did-it columns added to every table are not counted as a change.

How this was checked: every issue row, the Design detail and Loan life cycle tabs and the "Today" columns were compared with the backend and frontend code on `feature/GL-R-01-group-loan-settings` on 30 Nov 2026. That branch includes R-05, R-09 and R-17, which are not yet on the integration branch. The "about 29 new fields" is counted from the proposed columns of the five money tables (account 7, instalment 6, charge 6, receipt 5, allocation 5), not including keys and who-did-it columns; the same design is used once in each loan type. The misleading and redundant field counts were recounted from the code on 30 Nov 2026 and are listed field by field in the Design detail tab. Not re-checked: the hosting facts (hand-started jar, manual backups, where the frontend is served), which come from the deploy runbook and not from code. The production and non-prod property files were not opened.
