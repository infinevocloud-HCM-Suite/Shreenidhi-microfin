# Order of work

> **Status: APPROVED** by the owner on 2026-12-04 (written 2026-12-03). Ticket list for the new build. T-01 to T-31 come from
> the System Review page ([review/07-tickets-target.md](review/07-tickets-target.md)); they were written for changing
> the legacy app in place, so several are reshaped or dropped here. New tickets start at T-32. Status of each ticket
> lives in [tracker.md](tracker.md). Features each ticket covers: [base/features.md](base/features.md).

## How work flows

```
spec (me, /design)  →  you approve  →  developer: /deliver T-xx (branch, code, tests, PR)  →  you: /review T-xx
→  small issues fixed in the session, large ones sent back  →  you merge  →  /docs-sync
```

One ticket = one spec = one branch = one PR. A ticket too big for one spec is split (T-08a, T-08b) before the
spec is written, as T-31 was split into T-31a and T-31b.

Migration tickets (T-45, T-46, T-13, T-14) are not developer work: the owner's session writes and runs the copy
scripts on the owner's machine against a locally restored dump (decisions E2, Q9). Every run copies everything
again from the new dump; only the owner's loan-by-loan choices from the comparison carry over, matched by loan number.

Specs run one batch ahead of the build. A developer picks the next ticket in their batch whose "Depends on" are all
MERGED. Sizes: S = 2, M = 4, L = 8, XL = 18 working days, one developer, tests included.

## Batches

| Batch | Goal | Tickets | Days | Can run beside |
|---|---|---|---|---|
| **A. Foundation** | Everything every feature needs: shared pieces, core tables, products, login, permissions, masters, shared screens, stage engine | T-00, T-07, T-32, T-03, T-01, T-04, T-05, T-06, T-23, T-24, T-25, T-47 | 76 | A2 (login) beside A1 (tables) |
| **B. Money** | The ledger: schedule, posting, penalty, status and write-off, agent link, cash handover, reversal, foreclosure | T-09, T-08, T-10, T-11, T-36, T-37, T-38, T-12 | 58 | B beside A2 once T-07 is merged |
| **C. Business loans** | Customers, application to disbursement, pipeline screen, collection screen, loan accounts, dashboard, reports | T-33, T-34, T-35, T-19, T-20, T-21, T-22, T-26 | 104 | C1 (customers, application) beside B |
| **D. Migration and Azure** | Migration tooling and trial copies (owner's session, local); Docker, Azure, files, pipeline | T-45, T-46, T-13, T-28, T-29, T-30 | 54 | **Starts early:** T-28 and T-30 from day one once the Azure account owner, admins and approver are named; T-45 right after T-07; T-46 after T-33; T-13 right after T-08. Only T-29 waits for C |
| **E. Business go-live** | Final copy and switch for business loans | T-31a | 4 | after C and D |
| **F. Group loans** | Members, centres, group application, group migration, group go-live | T-41, T-42, T-43, T-44, T-14, T-31b | 40 | specs during C; build after E |
| **G. Later** | Forgot password by email, receipt share, more languages, offline | T-40, T-48, T-49, T-50 | 18 | after F |

**336 developer days** to group go-live (A to F), about 16 months for one developer; 354 with batch G. Batches A2,
B, C1 and D overlap, so with three developers the calendar time is about 7 to 8 months to business go-live and 10 to
11 months to group go-live. The figures are rough until specs exist; the tracker recomputes them.

## Tickets in order

Columns: **Covers** = feature rows in features.md. **Depends on** = tickets (must be MERGED) and decisions
([decisions.md](decisions.md), must be DECIDED). **From page** = how the ticket relates to the System Review page.

### A. Foundation

| # | ID | Ticket | Size | Covers | Depends on | From page |
|---|---|---|---|---|---|---|
| A1 | T-00 | Shared pieces (the rest of the harness): frontend shell with layout, routing, login state, **i18n and one formatter**; backend `CurrentUser`, error format, who-did-it columns, `FileStore` and `Mailer` interfaces, job lock, safe logging, masking | L | L1, L3, L4, L6, L7, L8, K5 | none | T-00, grown by i18n and formatter |
| A2 | T-07 | Core tables and the ledger tables: `sn_core` identity, masters, stage list, audit log, outbox (job log moved to T-00 _(T-00)_); the five money tables plus `cash_handover` and `loan_status_history` in both loan schemas; readable number generator | L | H1, L6, L9 | T-00; decision 8 | T-07 + T-17 folded in; bigger |
| A3 | T-32 | Loan products and settings: `loan_product`, ranges, `penalty_rule` and slabs, `product_document`, `app_setting`, holidays, financial years, lookup lists; Loan Settings screen with product form; one default product per loan type seeded | L | C1–C5 | T-07; decisions D-10, D-11 | **New** |
| A4 | T-03 | Permission catalogue and check: catalogue registered in code and seeded; `@PreAuthorize` on every endpoint; data scope (own, branch, all) read from the token and enforced in queries; 401/403 test for every endpoint; the catalogue seed includes `home.view` from T-00 _(T-00)_ | L | A8, A13, A14 | T-07 | T-03 + T-02 folded in (no headers to remove in a new app) |
| A5 | T-01 | One login per person, workspace pick, forced password reset, first admin from environment, password policy, lockout, login audit | L | A1, A2, A5, A11 | T-07, T-03; decision 4 | T-01 |
| A6 | T-04 | Short-lived access token and revocable refresh token; logout; cut off deactivated users; idle timeout | M | A3 | T-01 | T-04 |
| A7 | T-05 | Combined roles for staff in both loan types | M | A9 | T-01; decision 5 | T-05 |
| A8 | T-24 | Roles screen with the permission tree picker and scope; Users screen and form (one form for add, edit, view) with branch assignment | L | A4, A7, A10 (roles part), A12 | T-03, T-01 | T-24, grown: tree picker, branches |
| A9 | T-06 | Menu and phone bottom bar built from the user's permissions | M | A10 | T-03, T-24 | T-06 |
| A10 | T-23 | Locations screen: states, regions, branches (with loan type and receipt prefix) | M | B1 | T-07 | T-23 |
| A11 | T-25 | Shared filter bar, document preview, message and confirm pop-ups, file upload with server-side compression | M | L2, L3 | T-00 | T-25, grown: upload |
| A12 | T-47 | Stage engine in `core`: stage list as data, move / send back / reject with permission per stage, `stage_event` history; the loan modules plug their stage forms in | L | E7, G6 (engine part) | T-07, T-03 | **New** (was inside T-19) |

### B. Money

| # | ID | Ticket | Size | Covers | Depends on | From page |
|---|---|---|---|---|---|---|
| B1 | T-09 | Schedule generator and interest calculator: flat interest as legacy, daily and by-frequency schedules, holidays and Sundays per product, rounding on the last instalment; EMI quote | L | H2, H14, C4 | T-07, T-32; decision 3 | T-09 |
| B2 | T-08 | Posting service: receipt, allocation (penalty first, EMI-only toggle), early payment, back-dating limit, request id, row lock, receipt number, status update, audit; **double-entry journal** (`journal_entry` / `journal_line`, chart of accounts, trial balance; decision A1); domain events (A4); receipt view and print | XL | H3, H5 | T-09; decisions A1, A2, A4 | T-08, grown 2026-12-04 by the journal |
| B3 | T-10 | Penalty job from the product's rule (slab, per instalment, monthly flat; grace, cap, start date), one charge per instalment per period; waive with reason and per-role limit | L | H7, K1 | T-08, T-32; decision 1 | T-10 |
| B4 | T-11 | Status job for OVERDUE and NPA from product days; auto-close at zero balance; **write-off** admin only with comment; status history | M | H8, H9, H9a, K2 | T-08; decision 6 | T-11, grown: write-off |
| B5 | T-36 | Agent-to-loan assignment: assign, move, end; temporary cover ending by date; unassigned list; history; the "own" scope join; nightly end job | L | I1, I2, K3 | T-07, T-03; decisions Q7–Q9 | **New** (legacy feature) |
| B6 | T-37 | Cash handover: agent's daily cash vs receipts, branch confirmation, shortfall list, cash-in-hand limit | M | H13 | T-08 | **New** |
| B7 | T-38 | Receipt reversal by reversing entry with approval and time window; cheque bounce | M | H6 | T-08 | **New** |
| B8 | T-12 | Foreclosure for both loan types: preview, approval, settlement receipt, rebate charge | M | H10, H11 | T-08; decision 2 | T-12, now both loan types |

### C. Business loans

| # | ID | Ticket | Size | Covers | Depends on | From page |
|---|---|---|---|---|---|---|
| C1 | T-33 | Business customer master and profile: one per Aadhaar, identity validation, files, lookup lists, status, Customers screen | L | D1, D2, D4 | T-07, T-25, T-32 | **New** (legacy feature) |
| C2 | T-34 | Business application, guarantors, documents and tele-verification: rules, limits (guarantor count, active loans), rate override by permission, stage forms | XL | D3, E1, E2, E3, E7 | T-33, T-47 | **New** rules (screen is T-19) |
| C3 | T-35 | Business fee, shop verification and disbursement: fee as charge and receipt, GST, shop visit with photos, disbursement creating the loan account and schedule, default agent | L | E4, E5, E6 | T-34, T-09, T-08, T-36 | **New** rules |
| C4 | T-19 | Loan Pipeline screen: one tab per stage, apply form, stage detail panel, list with filter bar | XL | E1–E7 (screen) | T-47, T-34, T-35, T-25 | T-19 |
| C5 | T-20 | Collection screen: today's dues by scope, collect, history, penalty list, receipt; phone layout | XL | H4, H12 | T-08, T-10, T-36, T-06 | T-20 |
| C6 | T-21 | Loan Accounts list and loan statement (screen, Excel, PDF) | L | J1, J2 | T-08, T-25 | T-21 |
| C7 | T-22 | Dashboard: cards by permission, figures by scope | L | J3 | T-11, T-36 | T-22 |
| C8 | T-26 | Reports: Loan, Daily Collection, Overdue, Agent Efficiency; Report Schedules; download log; branded Excel and PDF; mail via outbox | XL | J4–J9, K4, L5 | T-08, T-11, T-36 | T-26 |

### D. Migration and Azure (starts during A and B, not after)

Order inside D: T-28 and T-30 as soon as the Azure names are given (one person, in parallel with A); T-45 as soon as
T-07 is merged, so the legacy dump sits in `sn_legacy` from the start; T-46 as soon as T-33 is merged; T-13 as soon as
T-08 is merged, so the first real loan comparison happens while the money rules are fresh; T-29 after T-28 and T-33 (Part A merged, PR #103); T-29 Part B (copy of legacy files) after T-45 Part B.

| # | ID | Ticket | Size | Covers | Depends on | From page |
|---|---|---|---|---|---|---|
| D1 | T-45 | Migration tooling: `/migrate` skill, `migration-runner` agent, `tools/migration/` with restore into `sn_legacy`, step runner, comparison report; trial copy of a small sample of masters. The receipt-replay step is completed in T-13 | L | M0, M1 | T-07 | **New** (replaces the nightly rebuild in T-13/T-14) |
| D2 | T-46 | Copy masters and people: branches, users, roles, business customers (members in T-14) | M | M2 | T-45, T-33 | **New** |
| D3 | T-13 | Copy business loans: accounts, schedules rebuilt, receipts replayed through posting, penalties as charges, agent assignments; loan-by-loan comparison | L | M3, M5 | T-46, T-36; decision 9 | T-13, smaller (no nightly job) |
| D4 | T-28 | Azure for the new app, production only: Docker file, Bicep in `infra/azure/`, Container Apps, MySQL Flexible Server, Key Vault, Blob, Front Door, monitoring, alerts, cost alert; temporary test environment for trials. Can start on day one | XL | N2, N4 | T-00; decision 7 (account owner, admins, approver names still open), Q8–Q10, N1 | T-28, now new app only |
| D5 | T-29 | Customer files in private storage: `FileStore` on Blob, expiring links, copy of legacy files | L | D4, M6 | T-28, T-33 | T-29 |
| D6 | T-30 | Release pipeline: image per merge, production release with approval, backup first, rollback; Flyway test on an empty and a previous-version schema | L | N3 | T-28 | T-30 |
| D7 | T-51 | Join the shared platform network: new Container Apps environment in `snet-sn-cae`, private endpoints for MySQL, Key Vault and storage in `snet-shrd-pe`, public access off, routes on the shared Front Door `afd-infinevo-shared`, admin routine updated. Needs the shared production network to exist | M | N2 | T-28, T-30; decisions P-3, P-3b, P-4 | **New** (T-28 section 4 "later", owner 2026-12-14) |

### E. Business go-live

| # | ID | Ticket | Size | Covers | Depends on | From page |
|---|---|---|---|---|---|---|
| E1 | T-31a | Business switch: staff trial on a copy, legacy read-only, final dump, copy, checks, users move | M | M7 | all of C and D; N4–N7 | T-31, split per loan type |

### F. Group loans (specs during C, build after E)

| # | ID | Ticket | Size | Covers | Depends on | From page |
|---|---|---|---|---|---|---|
| F1 | T-41 | Members and nominees: rules, identity validation, files, Members screen, member form and view | L | F1 | T-33 (shared pieces), T-25 | **New** (legacy feature) |
| F2 | T-42 | Centres: meeting day and time, agent with history, members with join and leave, leader, size requests, min and max size | L | F2–F5, I3 | T-41, T-36 (scope join) | **New** (legacy feature) |
| F3 | T-43 | Group application, documents, tele-verification with attempts | L | G1–G3, G6 | T-42, T-47 | **New** rules |
| F4 | T-44 | Group fee and disbursement: fee as charge and receipt, disbursement on meeting day, schedule by frequency; fees of both loan types posted to the ledger when paid | L | G4, G5 | T-43, T-09, T-08 | **New** rules |
| F5 | T-14 | Copy group loans and members; comparison | L | M4, M5 | T-45, T-54; decision 9 (T-54 creates the group tables, so T-42 and T-44 are not needed) | T-14, smaller; Part 1 merged 2026-12-29 |
| F6 | T-31b | Group switch | M | M7 | F1–F5 | T-31 |

### G. Later

| ID | Ticket | Size | Covers |
|---|---|---|---|
| T-40 | Forgot password by email link (admin reset ships in T-01) | S | A6, Q4 |
| T-48 | Receipt to customer by SMS or WhatsApp through the outbox | M | D6 in open-questions |
| T-49 | Kannada and per-user language | M | L8 |
| T-50 | Offline collection queue on the phone | L | C9 in open-questions |

## Tickets from the page that are dropped or folded

| ID | Was | Now |
|---|---|---|
| T-02 | Stop reading loan type and role from headers | Not needed in a new app; the rule is part of T-03 |
| T-15 | Remove old money tables and copied fields | Not needed; the new schemas start clean |
| T-16 | Numeric keys for group loans | Not needed; designed in from the start (T-07) |
| T-17 | One style for who-did-it, audit log | Folded into T-07 and T-00 |
| T-18 | Rename misspelt columns, collation, drop legacy tables | Not needed |
| T-27 | Move kept tables into three schemas | Not needed |
| T-31 | One cut-over ticket | Split into T-31a (business) and T-31b (group) |

## Decisions that gate the first specs

| Needed by | Decision | Status |
|---|---|---|
| T-07 | 8: three schemas | Decided |
| T-32, T-09 | D-07 products, D-01 interest, D-02 rounding, 3: every calendar day | Decided |
| T-08 | D-03 allocation, D-10 back-dating, A1 journal, A2 immutability, A4 events | Decided |
| T-10 | 1: penalty (configurable) | Decided |
| T-11 | 6: auto-close, D-06 write-off | Decided |
| T-36 | Q7–Q9 agent link questions | Decided |
| T-12 | 2: foreclosure rebate and approver | Decided |
| T-01, T-05 | 4: one staff login; 5: roles by loan type | Decided |
| T-13, T-14 | 9: loan-by-loan choice | Decided |
| T-28 | 7: new app only, production only, approval deploy decided; **open:** account owner, admins, approver names | Part decided |
| T-31a | Staff trial location; N6 trial copies | **Open**, needed only at go-live |

Every ticket in batches A to C can now be specced.

Full register: [decisions.md](decisions.md).
