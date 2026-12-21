# T-12 — Foreclosure for both loan types: preview, approval, settlement receipt, rebate charge

| Field | Value |
|---|---|
| Status | MERGED (PR #77, 2026-12-21) |
| Phase | B. Money (B8) |
| Loan type | Both (code in `ledger`; one foreclosure path for `sn_business` and `sn_group`) |
| Branch | `feature/T-12-foreclosure-settlement` (from `develop`) |
| PR | — |
| Depends on | T-08 (MERGED #50); T-09 (MERGED #45), T-10 (MERGED #56), T-11 (MERGED #66), T-32 (MERGED #29), T-36 (MERGED); decision 2 (DECIDED 2026-12-03), A1, A2, A4 (DECIDED); questions F3, F4 (open-questions.md section 6); open questions 1-5 answered by the owner 2026-12-18 (section 15). **Flyway V22**: V19–V21 are claimed by T-33 (in build), T-38 and T-37 (approved, not built). Flyway refuses a lower version after a higher one, so the developer takes the next free number at build time (as T-23 / T-25 did) |
| Approved by / date | Owner, 2026-12-18 |

## 1. Requirement

A borrower who wants to close the loan early pays off everything that is owed **today**, and does not pay the
interest for the months (or days) that have not run yet. Legacy group loans have a foreclosure screen. In it, staff
type a "rebate" and a "penalty waived" figure freely. The server then marks every EMI as PAID **without recording a
collection**, and the loan becomes FORECLOSED. Nothing checks the rebate, no role check guards it and nobody
approves it (`be-gl serviceimpl/groupLoans/LoanForeclosureServiceImpl.java:146-163, 261-269`). Business loans have the FORECLOSED status but no feature
behind it.

T-12 adds foreclosure for **both loan types**, on the same ledger path:

1. **Preview**: the server works out the settlement figures as of today: principal outstanding, interest due so far,
   interest for the running period up to today, **unearned interest** (the rebate), penalties and fees, and the
   **settlement amount**.
2. **Request** (maker, e.g. an agent or branch staff): asks for foreclosure of a loan, with remarks.
3. **Approve / reject** (checker, anyone with `foreclosure.approve`: branch manager or admin, decision 2): sees the
   figures recomputed for today. With an extra permission they may lower the rebate, within the product's cap, with
   a reason. Approval is valid **for that day**.
4. **Settle**: on the day of approval, the settlement money is recorded as a **normal receipt through the posting
   service**, and in the same transaction a **REBATE charge** with its journal entry is posted and the loan becomes
   **FORECLOSED**. The receipt prints like any receipt, marked "Foreclosure settlement".

Users: agents and branch staff (preview, request, settle), branch managers / admins (approve, reject, override the
rebate), auditors (who asked, who approved, what rebate, which receipt).

Not in this ticket: waiving penalties inside the foreclosure screen (use the T-10 waiver first; owner, question 1);
foreclosure charges or fees (none in legacy); undoing a foreclosure (T-38 refuses reversals on FORECLOSED loans,
its rule 6); a foreclosure letter or closure certificate (later); SMS (T-48); migrating legacy foreclosures (T-13 /
T-14, section 5 "Data from legacy").

## 2. Business rules

Money is `BigDecimal` scale 2 `HALF_UP` (`common.money.Money`). Interest is flat (T-09). No year basis is used here:
the part-period is a ratio of **days within one instalment period** (rule 6), never a 365- or 360-day year. Balances
change only through the ledger. The settlement is posted by `PostingService` (new `postSettlement`), the rebate by
`JournalService` (CLAUDE.md rule 7).

**Which loans**
1. The loan must be in the caller's workspace schema (`CurrentUser.loanType()`) and in the caller's scope for the
   endpoint's action (`ALL` / `BRANCH` / `OWN`, `LoanScopeGuard`; out of scope → 404, as T-08 rule 9).
2. The loan must be open: `ACTIVE`, `OVERDUE` or `NPA` (`LoanStatusEvaluator.isOpen`), else 409 `LOAN_NOT_OPEN`.
3. `maxCollectible > 0` as of today, else 409 `NOTHING_OWED` (the loan will auto-close; T-11).
4. At most **one open foreclosure** (status `REQUESTED` or `APPROVED`) per loan: 409 `FORECLOSURE_ALREADY_OPEN`.
   The unique key on the generated column `open_loan_id` (section 5) is the second guard. A loan may hold any
   number of `REJECTED` rows and at most one `SETTLED` row.

**Figures** (pure `ForeclosureCalculator`, used by preview, request, approve and settle; settlement date `D` =
today, IST, `AppTime.today(clock)`)
5. From `PostingSupport.computeCurrentDues(repos, loanId, D)` and `WriteOffCalculator.split(dues)`:
   `principalOutstanding`, `interestUnpaid` (all unpaid interest on unpaid instalments), `penaltyOutstanding`
   (PENALTY + BOUNCE balances), `feeOutstanding`, `totalOutstanding = maxCollectible`.
6. **Unearned interest per unpaid instalment `i`** (status ≠ PAID), with `interestPaid_i = min(paid_i,
   interestDue_i)` and `interestUnpaid_i = interestDue_i − interestPaid_i`:
   - `due_i ≤ D` → `unearned_i = 0` (due or overdue: full interest is owed).
   - `i` is the **running period** (the lowest `seq_no` with `due_i > D`): `periodStart` = due date of instalment
     `seq_no − 1`, or `loan.disbursed_on` for `seq_no = 1`; `elapsed = max(0, days(periodStart, D))`, `length =
     max(1, days(periodStart, due_i))` (calendar days); `earned_i = Money.scale(interestDue_i × elapsed ÷ length)`,
     `unearned_i = interestDue_i − earned_i`. On a daily business loan the running period is one day: settled on
     the previous due date → `elapsed = 0`, the whole day's interest is unearned.
   - every later instalment → `unearned_i = interestDue_i`.
   - `rebatable_i = min(unearned_i, interestUnpaid_i)` (interest already paid in advance is not refunded in cash,
     section 10).
7. `unearnedInterest U = Σ rebatable_i`. `rebateCap M = Money.scale(U × product.foreclosure_rebate_cap_percent ÷
   100)` (new product column, 0–100, default 100: section 5). **Default rebate `R = M`** (decision 2: the server
   computes it).
8. `interestCharged = interestUnpaid − R`; `settlementAmount S = totalOutstanding − R`. Invariant `S = principal +
   interestCharged + penalty + fee`, else `IllegalStateException`.
9. **Rebate split** (needed for allocation, rule 21): `withheld_i` is `R` spread over instalments **from the highest
   `seq_no` down**, each taking `min(remaining, rebatable_i)`. When `R = U`, `withheld_i = rebatable_i`.

**Request (maker)**
10. Action `foreclosure.request`. Body: `expectedSettlement` (required: the amount the maker saw; if it differs from
    `S` now → 409 `FORECLOSURE_AMOUNT_CHANGED` with the current figures) and `remarks` (optional, ≤ 500).
11. Writes a `foreclosure` row: `status = REQUESTED`, `requested_on = D`, `requested_by = CurrentUser.userId()`,
    `requested_at`, and the **request snapshot** (rule 5–8 figures as of `D`, rebate = default `R`). No money moves.
    Audit `INSERT` on `foreclosure`.

**Decision (checker)**
12. Action `foreclosure.approve`, same scope check. Self-approval rule as T-38 rule 9: `decided_by = requested_by`
    is allowed only when the caller holds **both** `foreclosure.request` and `foreclosure.approve` with scope
    **ALL**, else 403 `FORECLOSURE_SELF_APPROVAL`. A self-approval's `decision_note` is prefixed `"SELF-APPROVED: "`.
13. **Approve** is allowed on `REQUESTED`, and on `APPROVED` whose `approved_on < D` (an expired approval,
    rule 18), which is re-approved. Any other status → 409 `FORECLOSURE_NOT_PENDING`. Under the loan lock, rules
    2–3 are checked again and the figures recomputed as of `D`. Body: `expectedSettlement` (required, as rule 10
    against the figures **after** any override), `rebateAmount` (optional override), `overrideReason` (required with
    an override), `note` (optional, ≤ 500).
14. **Rebate override**: only with action `foreclosure.rebate.override` (else 403); `0 ≤ rebateAmount ≤ M` (else 400
    `REBATE_OUT_OF_RANGE`, detail carries `M`); `overrideReason` trimmed 10–500 (400 `OVERRIDE_REASON_REQUIRED`).
    Stored: `rebate_computed = M`, `rebate_amount`, `rebate_overridden = 1`, `override_reason`. Without an override:
    `rebate_amount = M`, `rebate_overridden = 0`. Logged: the audit row's `after` carries both figures, and the
    `ForeclosureApproved` event carries `rebateOverridden`.
15. Approve writes the **approved figures** (rules 5–8 as of `D` with the chosen rebate), `status = APPROVED`,
    `approved_on = D`, `decided_by`, `decided_at`, `decision_note`. No money moves.
16. **Reject**: allowed on `REQUESTED` or `APPROVED` (not settled); `note` required (10–500,
    `DECISION_NOTE_REQUIRED`) → `status = REJECTED`, `decided_by`, `decided_at`, `decision_note`. Self-rule as 12.
17. **Withdraw**: the maker (only `requested_by`, with `foreclosure.request`) may withdraw their own `REQUESTED` row
    → `status = REJECTED`, `decision_note = "Withdrawn by requester"`, `decided_by` = maker. Else 403 / 409.

**Settlement**
18. Action `foreclosure.settle`, same scope check. Status must be `APPROVED` (else 409 `FORECLOSURE_NOT_APPROVED`)
    with `approved_on = D` (else 409 `FORECLOSURE_APPROVAL_EXPIRED`; the checker re-approves, rule 13). Approval is
    valid on its own date only because penalties are charged nightly and the running period's interest grows each
    day (owner, question 2).
19. Body: `requestId` (8–64, T-08 rule 4), `mode`, `reference` (T-08 rules 5–6: required for non-cash, unique with
    mode), `amount`. Receipt date = `D` (no back-dating, no future date). `collected_by = recorded_by =` caller. The
    caller needs no `collection.*` action: `foreclosure.settle` is the money action here.
20. Under the loan lock, with figures recomputed as of `D` and `R = rebate_amount` stored on the row:
    `totalOutstanding` must equal the approved `total_outstanding` (a receipt, penalty or waiver since approval →
    409 `FORECLOSURE_AMOUNT_CHANGED`: re-approve); `R ≤ M` (else the same 409); `amount = S` exactly (else 400
    `SETTLEMENT_AMOUNT_MISMATCH`, detail carries `S`). A replay with the same `requestId` returns the stored result
    (T-08 rule 4).
21. **Settlement receipt** (`PostingService.postSettlement`, same transaction): one `loan_receipt` exactly as T-08
    rules 10–19 (number, journal `RECEIPT` entry, allocations, instalment caches, audit, `ReceiptPosted`), except
    the allocation uses `DuesCalculator.planSettlement(dues, S, withheld)`: penalties, then fees, then instalments in
    `seq_no` order as `plan` does, but each instalment's interest is capped at `interestLeft_i − withheld_i`. After
    the plan every charge balance is 0 and each instalment's balance equals `withheld_i` (all interest), else
    `IllegalStateException`. The journal therefore credits `INTEREST_INCOME` only with interest actually earned.
    T-37's cash-in-hand limit applies when it is merged (CASH settlement by an agent over the limit → its 409).
22. **Rebate charge** (when `R > 0`): one `loan_charge` row: `charge_type = REBATE`, `amount = −R`, `charged_on =
    D`, `installment_id = NULL`, `period_key = "FCL-" + foreclosure id`, `reverses_charge_id = NULL`, `reason =
    "Foreclosure rebate: unearned interest"` (plus `"; override: <reason>"` when overridden, ≤ 500), `approved_by =
    decided_by`. Journal `entry_type = REBATE`, `source_table = loan_charge`, `entry_date = D`: **Dr
    `UNEARNED_INTEREST` R, Cr `LOAN_RECEIVABLE` R**. After the receipt and the rebate, the loan's `LOAN_RECEIVABLE`,
    `PENALTY_RECEIVABLE`, `FEE_RECEIVABLE` and `UNEARNED_INTEREST` nets are all 0 (test I12). `R = 0` → no charge
    row and no journal entry.
23. **Snapshots**: the settlement receipt's `outstanding_after`, `instalment_due_after`, `charges_due_after` are
    the dues after the receipt **and** the rebate: all `0.00`. `loan_account.cached_outstanding = 0.00`.
24. **Status**: `LoanStatusService.changeStatus(…, FORECLOSED, closedOn = D, userId = caller, reason =
    "Foreclosed: settlement receipt <no>, rebate <R>")`. `changeStatus` now sets `closed_on` for `FORECLOSED` too. The
    settlement's `ReceiptPosted` carries `settlement = true` and `LoanStatusListener.onReceiptPosted` **skips** it,
    so a settlement with `R = 0` does not first auto-close the loan as `CLOSED`. The agent assignment ends through
    the existing nightly `agent-cover-end` job (T-36 already treats `FORECLOSED` as closed).
25. The `foreclosure` row → `status = SETTLED`, `receipt_id`, `rebate_charge_id` (∅ when `R = 0`), `settled_by`,
    `settled_at`. `ForeclosureSettled` event → `ForeclosureAuditListener` writes `audit_log` (`table =
    loan_account`, `action = FORECLOSE`, `after` = figures, receipt and charge ids).

**After foreclosure**
26. A `FORECLOSED` loan takes no receipts (T-08 `LOAN_NOT_OPEN`), no penalties (`PenaltyPlanner.OPEN_STATUSES`), no
    status job changes, no write-off and no reversal (T-38 rule 6). The instalments keep the balances the
    allocations leave (`withheld_i`, interest only). Their status stays `PARTLY_PAID` / `PENDING`. These balances
    are cleared in the books by the REBATE charge. The status panel and lists show **outstanding 0.00** for a
    `FORECLOSED` loan (`LoanStatusQueryService`: `maxCollectible − Σ REBATE`, floored at 0).

**Concurrency**
27. Request, approve, reject and settle lock `loan_account` (`lockById`, PESSIMISTIC_WRITE) first, then the
    `foreclosure` row (`lockById`), then (settle only) `NumberGenerator`. Lock order: loan → foreclosure → branch →
    number_sequence, consistent with T-08 rule 27 and T-38 rule 21. `@Version` on `foreclosure` catches the rest.
    Two settlements: the second finds `SETTLED` → 409 `FORECLOSURE_NOT_APPROVED` (or the `requestId` replay).
28. Normal receipts stay allowed while a foreclosure is open. They change `totalOutstanding`, so the approval goes
    stale (rule 20) and must be re-approved.

## 3. Legacy behaviour (reference)

| # | Rule as the legacy app does it | Legacy code (`file:line`) | Kept? |
|---|---|---|---|
| 1 | Endpoints: preview (`GET /preview/{memberLoanId}` with optional `penaltyWaivedAmount`, `rebateAmount`), foreclose (`POST /{memberLoanId}/`), read (`GET /{memberLoanId}`); no `@PreAuthorize` | `be-gl controller/groupLoans/LoanForeclosureController.java:28-56` | Changed: four actions (section 7) |
| 2 | Outstanding = Σ (EMI amount − paid) over all EMIs, plus outstanding penalties | `be-gl serviceimpl/groupLoans/LoanForeclosureServiceImpl.java:89-92, 130-141` | Kept as `totalOutstanding` (`maxCollectible`, which also includes fees) |
| 3 | Settlement = outstanding + penalty − penaltyWaived − rebate, floored at 0; both inputs typed freely, no cap | `LoanForeclosureServiceImpl.java:146-167` | Changed: rebate computed by the server, capped (rules 6–8, 14) |
| 4 | Foreclose re-runs the preview and refuses if `settlementAmountPaid` ≠ preview's settlement | `LoanForeclosureServiceImpl.java:213-226` | Kept (`expectedSettlement` / `amount` checks, rules 10, 13, 20) |
| 5 | Waived penalty marked WAIVED by setting `paid_amount` up, oldest first | `LoanForeclosureServiceImpl.java:228-259` | Changed: no waiver here; T-10 waiver before approval (owner, question 1) |
| 6 | Every EMI set to PAID with `paid_amount = emi_amount`; **no collection row** for the money received | `LoanForeclosureServiceImpl.java:261-269` | Changed: settlement is a receipt with allocations and journal (rule 21) |
| 7 | Foreclosure row: outstanding, penalty, waived, rebate, settlement, date, mode, approved_by = the same caller, remarks | `LoanForeclosureServiceImpl.java:271-286`; `be-gl model/groupLoans/LoanForeclosure.java:17-31` | Kept and extended (maker, checker, receipt, charge) |
| 8 | Loan → FORECLOSED, `closed_date`, `closed_by`; refuses a second foreclosure | `LoanForeclosureServiceImpl.java:209-211, 288-292` | Kept (rules 2, 24) |
| 9 | One action `foreclose-member-loan-application` covers preview and foreclose; given to admin, approval-manager-like and business-dashboard roles | `be-gl config/AdminInitializer.java:221, 304, 346`; `be-gl serviceimpl/ActionsServiceImpl.java:139` | Changed: request / approve / override / settle split (decision 2) |
| 10 | Screen: modal from the loan summary and the collection details, gated by that action; payment modes CASH, UPI, BANK_TRANSFER | `fe-gl src/GroupLoanComponents/Admin/Member-Loan-Applications/LoanSummary/ViewFullLoanDetailsModal.jsx:415`; `.../MemberLoanCollection/ViewLoanCollectionDetailsModal.jsx:299`; `.../MemberLoanForeclosure/LoanForeclosureModal .jsx:23, 99-113` | Changed: dialog on the Loan status panel + a Foreclosures list; modes from the T-08 lookup (incl. CHEQUE) |
| 11 | Business loans: `FORECLOSED` status exists, no feature | `be-main` (status only); features H11 | Changed: built for both (F4, features Q3) |

## 4. Differs from legacy

| # | Legacy | New | Why (issue / decision) |
|---|---|---|---|
| 1 | Rebate typed by the user, any amount | Server computes unearned interest; default rebate = cap; override only lower, with permission and reason | Decision 2; F3 |
| 2 | One user previews and forecloses, no approval | Maker (`foreclosure.request`) → checker (`foreclosure.approve`); self-approval only at scope ALL, recorded | Decision 2 ("agents request"); same rule as T-38 |
| 3 | EMIs marked PAID; money never recorded as a collection | Settlement receipt through `PostingService` (allocations, journal, receipt number, print) | Architecture section 6 "Foreclosure"; A1; rule 7 of CLAUDE.md |
| 4 | Rebate leaves no record but a number | `REBATE` charge row + `REBATE` journal entry (Dr unearned interest, Cr loan receivable) | A1, A2 |
| 5 | Penalty waiver inside foreclosure, no limit | Not here: waive first through T-10 (role limit) | One waiver path (T-10); owner, question 1 |
| 6 | Group only | Both loan types | F4 / features Q3 |
| 7 | No part-period rule | Running period's interest charged pro rata by days elapsed in that period | F3; owner, question 3 |
| 8 | Any number of foreclosure rows, settlement any day | One open foreclosure per loan; approval valid on its own date | Penalties and interest move daily; rule 18 |

## 5. Database

| Schema.table | New/Changed | Columns / notes |
|---|---|---|
| `sn_business.foreclosure`, `sn_group.foreclosure` | New (mutable) | `id` PK · `loan_id` FK→loan_account I · `status` (REQUESTED, APPROVED, SETTLED, REJECTED) · `requested_on` DATE · `requested_by` · `requested_at` · `request_remarks` ∅ · figures (DECIMAL(15,2), as of `quote_date`): `quote_date` DATE · `principal_outstanding` · `interest_unpaid` · `unearned_interest` · `rebate_computed` · `rebate_amount` · `penalty_outstanding` · `fee_outstanding` · `total_outstanding` · `settlement_amount` · `rebate_overridden` TINYINT · `override_reason` ∅ · `approved_on` DATE ∅ · `decided_by` ∅ · `decided_at` ∅ · `decision_note` ∅ · `receipt_id` FK→loan_receipt ∅ U · `rebate_charge_id` FK→loan_charge ∅ · `settled_by` ∅ · `settled_at` ∅ · `open_loan_id` (generated: `loan_id` while REQUESTED / APPROVED; **U**; not mapped in JPA) · `version` · audit columns · I(status, requested_at). Replaces the `database.md` draft (`loan_id` U there would block a new request after a rejection) |
| `sn_core.loan_product` | Changed | `foreclosure_rebate_cap_percent DECIMAL(5,2) NOT NULL DEFAULT 100.00`, CHECK 0–100 |
| `sn_{business,group}.loan_receipt`, `loan_allocation`, `loan_installment`, `loan_account`, `loan_status_history` | written | settlement receipt (DDL unchanged), `status = FORECLOSED`, `closed_on` |
| `sn_{business,group}.loan_charge`, `journal_entry`, `journal_line` | written | `REBATE` rows and entries; DDL unchanged (`REBATE` already in both CHECKs, V2 / V12) |
| `sn_core.permission`, `role_permission`, `menu_item` | rows | five permissions, ADMIN grants, one menu item |

`AppGrantsFlywayCallback`: add `foreclosure` to `MUTABLE_TABLES` for `sn_business` and `sn_group`.
`DatabasePrivilegesIntegrationTest` asserts `sn_app` can `UPDATE` it and still cannot `UPDATE` / `DELETE`
`loan_charge`.

```sql
-- backend/src/main/resources/db/migration/V22__T-12_foreclosure.sql
-- T-12: foreclosure requests (maker-checker) in both loan schemas, product rebate cap, permissions and menu item.
-- Money rows (settlement receipt, REBATE charge, journal) use the existing insert-only tables.
-- created_by = 1 (system user).

SET @now = CURRENT_TIMESTAMP(3);

ALTER TABLE sn_core.loan_product
    ADD COLUMN foreclosure_rebate_cap_percent DECIMAL(5,2) NOT NULL DEFAULT 100.00 AFTER backdate_limit_days,
    ADD CONSTRAINT ck_loan_product_rebate_cap CHECK (foreclosure_rebate_cap_percent BETWEEN 0 AND 100);

CREATE TABLE sn_business.foreclosure (
    id                     BIGINT        NOT NULL AUTO_INCREMENT,
    loan_id                BIGINT        NOT NULL,
    status                 VARCHAR(20)   NOT NULL DEFAULT 'REQUESTED', -- REQUESTED, APPROVED, SETTLED, REJECTED
    requested_on           DATE          NOT NULL,
    requested_by           BIGINT        NOT NULL,
    requested_at           DATETIME(3)   NOT NULL,
    request_remarks        VARCHAR(500)  NULL,
    quote_date             DATE          NOT NULL,                     -- date the figures below were computed for
    principal_outstanding  DECIMAL(15,2) NOT NULL,
    interest_unpaid        DECIMAL(15,2) NOT NULL,
    unearned_interest      DECIMAL(15,2) NOT NULL,
    rebate_computed        DECIMAL(15,2) NOT NULL,                     -- cap M = unearned x product cap %
    rebate_amount          DECIMAL(15,2) NOT NULL,
    penalty_outstanding    DECIMAL(15,2) NOT NULL,
    fee_outstanding        DECIMAL(15,2) NOT NULL,
    total_outstanding      DECIMAL(15,2) NOT NULL,
    settlement_amount      DECIMAL(15,2) NOT NULL,
    rebate_overridden      TINYINT(1)    NOT NULL DEFAULT 0,
    override_reason        VARCHAR(500)  NULL,
    approved_on            DATE          NULL,
    decided_by             BIGINT        NULL,
    decided_at             DATETIME(3)   NULL,
    decision_note          VARCHAR(500)  NULL,
    receipt_id             BIGINT        NULL,
    rebate_charge_id       BIGINT        NULL,
    settled_by             BIGINT        NULL,
    settled_at             DATETIME(3)   NULL,
    open_loan_id           BIGINT        GENERATED ALWAYS AS (CASE WHEN status IN ('REQUESTED','APPROVED') THEN loan_id END) STORED,
    version                BIGINT        NOT NULL DEFAULT 0,
    created_at DATETIME(3) NOT NULL, created_by BIGINT NOT NULL, updated_at DATETIME(3) NULL, updated_by BIGINT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_fcl_open_loan (open_loan_id),
    UNIQUE KEY uk_fcl_receipt (receipt_id),
    KEY ix_fcl_loan (loan_id),
    KEY ix_fcl_status_requested (status, requested_at),
    CONSTRAINT fk_fcl_loan FOREIGN KEY (loan_id) REFERENCES sn_business.loan_account (id),
    CONSTRAINT fk_fcl_receipt FOREIGN KEY (receipt_id) REFERENCES sn_business.loan_receipt (id),
    CONSTRAINT fk_fcl_rebate_charge FOREIGN KEY (rebate_charge_id) REFERENCES sn_business.loan_charge (id),
    CONSTRAINT ck_fcl_status CHECK (status IN ('REQUESTED','APPROVED','SETTLED','REJECTED')),
    CONSTRAINT ck_fcl_amounts CHECK (rebate_amount >= 0 AND rebate_amount <= rebate_computed
                                     AND settlement_amount = total_outstanding - rebate_amount)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE sn_group.foreclosure (
    id                     BIGINT        NOT NULL AUTO_INCREMENT,
    loan_id                BIGINT        NOT NULL,
    status                 VARCHAR(20)   NOT NULL DEFAULT 'REQUESTED',
    requested_on           DATE          NOT NULL,
    requested_by           BIGINT        NOT NULL,
    requested_at           DATETIME(3)   NOT NULL,
    request_remarks        VARCHAR(500)  NULL,
    quote_date             DATE          NOT NULL,
    principal_outstanding  DECIMAL(15,2) NOT NULL,
    interest_unpaid        DECIMAL(15,2) NOT NULL,
    unearned_interest      DECIMAL(15,2) NOT NULL,
    rebate_computed        DECIMAL(15,2) NOT NULL,
    rebate_amount          DECIMAL(15,2) NOT NULL,
    penalty_outstanding    DECIMAL(15,2) NOT NULL,
    fee_outstanding        DECIMAL(15,2) NOT NULL,
    total_outstanding      DECIMAL(15,2) NOT NULL,
    settlement_amount      DECIMAL(15,2) NOT NULL,
    rebate_overridden      TINYINT(1)    NOT NULL DEFAULT 0,
    override_reason        VARCHAR(500)  NULL,
    approved_on            DATE          NULL,
    decided_by             BIGINT        NULL,
    decided_at             DATETIME(3)   NULL,
    decision_note          VARCHAR(500)  NULL,
    receipt_id             BIGINT        NULL,
    rebate_charge_id       BIGINT        NULL,
    settled_by             BIGINT        NULL,
    settled_at             DATETIME(3)   NULL,
    open_loan_id           BIGINT        GENERATED ALWAYS AS (CASE WHEN status IN ('REQUESTED','APPROVED') THEN loan_id END) STORED,
    version                BIGINT        NOT NULL DEFAULT 0,
    created_at DATETIME(3) NOT NULL, created_by BIGINT NOT NULL, updated_at DATETIME(3) NULL, updated_by BIGINT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_fcl_open_loan (open_loan_id),
    UNIQUE KEY uk_fcl_receipt (receipt_id),
    KEY ix_fcl_loan (loan_id),
    KEY ix_fcl_status_requested (status, requested_at),
    CONSTRAINT fk_fcl_loan FOREIGN KEY (loan_id) REFERENCES sn_group.loan_account (id),
    CONSTRAINT fk_fcl_receipt FOREIGN KEY (receipt_id) REFERENCES sn_group.loan_receipt (id),
    CONSTRAINT fk_fcl_rebate_charge FOREIGN KEY (rebate_charge_id) REFERENCES sn_group.loan_charge (id),
    CONSTRAINT ck_fcl_status CHECK (status IN ('REQUESTED','APPROVED','SETTLED','REJECTED')),
    CONSTRAINT ck_fcl_amounts CHECK (rebate_amount >= 0 AND rebate_amount <= rebate_computed
                                     AND settlement_amount = total_outstanding - rebate_amount)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

INSERT INTO sn_core.permission (code, kind, parent_id, label, loan_type, sort_order, scope_applies, created_at, created_by)
SELECT 'foreclosure.view', 'SCREEN', NULL, 'Foreclosures: view requests and figures', 'BOTH', 580, 1, @now, 1
 WHERE NOT EXISTS (SELECT 1 FROM sn_core.permission WHERE code = 'foreclosure.view');

SET @fcl_view = (SELECT id FROM sn_core.permission WHERE code = 'foreclosure.view');

INSERT INTO sn_core.permission (code, kind, parent_id, label, loan_type, sort_order, scope_applies, created_at, created_by)
SELECT v.code, 'BUTTON', @fcl_view, v.label, 'BOTH', v.sort_order, 1, @now, 1
  FROM (SELECT 'foreclosure.request' AS code, 'Preview and ask for foreclosure of a loan' AS label, 581 AS sort_order
        UNION ALL SELECT 'foreclosure.approve', 'Approve or reject a foreclosure', 582
        UNION ALL SELECT 'foreclosure.rebate.override', 'Lower the foreclosure rebate (within the product cap, with a reason)', 583
        UNION ALL SELECT 'foreclosure.settle', 'Record the foreclosure settlement receipt', 584) v
 WHERE NOT EXISTS (SELECT 1 FROM sn_core.permission p WHERE p.code = v.code);

INSERT INTO sn_core.role_permission (role_id, permission_id, scope, created_at, created_by)
SELECT r.id, p.id, 'ALL', @now, 1
  FROM sn_core.roles r
  JOIN sn_core.permission p
 WHERE r.code = 'ADMIN'
   AND p.code IN ('foreclosure.view', 'foreclosure.request', 'foreclosure.approve',
                  'foreclosure.rebate.override', 'foreclosure.settle')
   AND NOT EXISTS (SELECT 1 FROM sn_core.role_permission x
                    WHERE x.role_id = r.id AND x.permission_id = p.id);

INSERT INTO sn_core.menu_item (item_key, kind, parent_id, label_key, label, path, icon, permission_id, loan_type, sort_order, phone_bar_allowed, created_at, created_by)
SELECT 'foreclosures', 'ITEM', g.id, 'menu.foreclosures', 'Foreclosures', '/app/collection/foreclosures', 'report', p.id, 'BOTH', 406, 0, @now, 1
  FROM sn_core.menu_item g
  JOIN sn_core.permission p ON p.code = 'foreclosure.view'
 WHERE g.item_key = 'collection'
   AND NOT EXISTS (SELECT 1 FROM sn_core.menu_item m WHERE m.item_key = 'foreclosures');
```

Action seeds: the five permissions above, ADMIN only with scope ALL. Branch manager and agent roles are made on the
Roles screen (T-24), as for T-10 / T-11 / T-38: e.g. agents get `foreclosure.view` + `foreclosure.request` (scope
OWN), branch managers add `foreclosure.approve` + `foreclosure.settle` (scope BRANCH). `ForeclosurePermissions`
constants carry the matching `@PermissionDef` so `PermissionCatalogueConsistencyTest` passes. ADMIN holds all five
with scope ALL, so one admin can request, self-approve and settle (rule 12).

Data from legacy (for T-13 / T-14): legacy `loan_foreclosure` (group: `member_loan_id`, `outstanding_amount`,
`penalty_amount`, `penalty_waived_amount`, `rebate_amount`, `settlement_amount`, `settlement_date`,
`payment_mode`, `approved_by`, `remarks`) → `sn_group.foreclosure` written as `SETTLED` by the system user
(`requested_*` = `decided_*` = `settled_*` = legacy `approved_by` mapped, `quote_date = requested_on =
approved_on = settlement_date`, `rebate_computed = rebate_amount` = legacy rebate, `rebate_overridden = 0`). Legacy
recorded no collection for the settlement, so T-13 replays one receipt of `settlement_amount` (mode = legacy
`payment_mode`, `request_id = "MIG-FCL-<legacy id>"`) and one REBATE charge (+ legacy waiver as T-10 WAIVER rows).
T-12 offers `ForeclosureService.replay(loanType, ForeclosureReplayCommand)` for that: no scope, no maker-checker,
no same-day rule, and it allocates with the legacy rebate as `withheld` (rule 9). Reconciliation: per loan,
Σ receipts + |REBATE| + |WAIVER| = legacy Σ EMI amount + Σ penalty. Business legacy has no foreclosures.

## 6. Domain / DTOs

Package `com.shreenidhi.microfin.ledger.foreclosure` unless stated.

| Class | Package | New/Changed | Fields |
|---|---|---|---|
| `ForeclosureBase` (`@MappedSuperclass`) + `BusinessForeclosure`, `GroupForeclosure` | `ledger.domain` / `.business` / `.group` | New | columns of section 5 except `open_loan_id`; `@Version version`; enum `ForeclosureStatus {REQUESTED, APPROVED, SETTLED, REJECTED}` |
| `ForeclosureRepository<T>` + two concrete repos | `ledger.domain` | New | `lockById(id)` (PESSIMISTIC_WRITE); `Optional<T> findOpenByLoanId(loanId)` (status in REQUESTED, APPROVED); `List<T> findByLoanIdOrderByIdDesc(loanId)`; `Optional<T> findByReceiptId(receiptId)`; `Page<T> search(status ∅, branchIds ∅, requestedBy ∅, loanIds ∅ (OWN), Pageable)` (JPQL join loan_account) |
| `LedgerRepositorySet` / `LedgerRepositories` | `ledger` | Changed | add `foreclosures()` |
| `ForeclosureCalculator` | `ledger.foreclosure` | New | pure: `ForeclosureFigures compute(Dues, List<InstalmentBalance> all unpaid, LocalDate disbursedOn, LocalDate d, BigDecimal capPercent, BigDecimal rebateOrNull)`; rules 5–9 |
| `ForeclosureFigures` | `ledger.foreclosure` | New | `quoteDate, principalOutstanding, interestDueTillDate, interestRunningPeriodEarned, interestUnpaid, unearnedInterest, rebateCap, rebate, interestCharged, penaltyOutstanding, feeOutstanding, totalOutstanding, settlementAmount, Map<Long,BigDecimal> withheldByInstalment` |
| `DuesCalculator` | `ledger.posting` | Changed | add `AllocationPlan planSettlement(Dues, BigDecimal amount, Map<Long,BigDecimal> withheld)` (rule 21); `plan` unchanged |
| `PostingService` | `ledger.posting` | Changed | add `public SettlementPosted postSettlement(LoanType, LoanAccountBase lockedLoan, SettlementCommand, Map<Long,BigDecimal> withheld, BigDecimal rebate, Long userId)`; shares `executePost` (one write path) with an allocation-plan parameter; snapshots per rule 23 |
| `SettlementCommand` | `ledger.posting` | New | `requestId, amount, mode, reference` |
| `ReceiptPosted` | `ledger.posting` | Changed | add `boolean settlement` (all existing publishers pass `false`) |
| `LoanStatusListener` | `ledger.status` | Changed | `onReceiptPosted` returns early when `event.settlement()` |
| `LoanStatusService.changeStatus` | `ledger.status` | Changed | `closed_on` also for `FORECLOSED`; made `public` (or a `foreclose(...)` wrapper) for `ledger.foreclosure` |
| `LoanStatusQueryService` / `StatusPanelResponse` | `ledger.status` | Changed | outstanding 0 for FORECLOSED (rule 26); add `canRequestForeclosure` (open loan, outstanding > 0, caller has `foreclosure.request` in scope, no open foreclosure) and `openForeclosureId` ∅ |
| `JournalService` / `PostingRules` | `ledger.journal` | Changed | `postRebate(LoanType, LoanChargeBase)`; `rebateLines(BigDecimal)` = Dr UNEARNED_INTEREST, Cr LOAN_RECEIVABLE |
| `ForeclosureService` | `ledger.foreclosure` | New | `preview`, `request`, `approve`, `reject`, `withdraw`, `settle`, `replay` (section 8) |
| `ForeclosureQueryService` | `ledger.foreclosure` | New | `list(filter, page)`, `detail(id)`, `forLoan(loanId)` |
| `ForeclosurePermissions` | `ledger.foreclosure` | New | `VIEW`, `REQUEST`, `APPROVE`, `REBATE_OVERRIDE`, `SETTLE` with `@PermissionDef` |
| `ForeclosureException` | `ledger.foreclosure` | New | codes of section 7 |
| Events `ForeclosureRequested`, `ForeclosureApproved`, `ForeclosureRejected`, `ForeclosureSettled` + `ForeclosureAuditListener` | `ledger.foreclosure` | New | A4: audit rows `INSERT` / `UPDATE` on `foreclosure`; `FORECLOSE` on `loan_account` |
| `ProductTerms`, product entity / DTO / form | `core.products` | Changed | `foreclosureRebateCapPercent` (BigDecimal 0–100, default 100) |
| `ReceiptResponse` | `ledger.posting.api` | Changed | add `foreclosure` ∅ `{foreclosureId, rebateAmount}` when the receipt is a settlement (via `findByReceiptId`) |
| API records | `ledger.foreclosure.api` | New | `ForeclosurePreviewResponse` (figures + loan number, borrower, branch, product, cap %), `ForeclosureRequestDto {expectedSettlement, remarks}`, `ForeclosureApproveDto {expectedSettlement, rebateAmount ∅, overrideReason ∅, note ∅}`, `ForeclosureRejectDto {note}`, `ForeclosureSettleDto {requestId, amount, mode, reference ∅}`, `ForeclosureResponse` (row + names + `canApprove`, `canSettle`, `canWithdraw`, `expired`), `ForeclosureRow` (list) , `SettlementResponse {foreclosure, receipt: ReceiptResponse}` |

The `group` package is not touched and `business` and `group` never import each other; everything lives in `ledger`. _(corrected 2026-12-21: `business.agents` gained two additive methods for the OWN-scope list filter, `BusinessLoanOwnership.heldLoanIds` and `AgentLoanAssignmentRepository.findCoveringLoanIds`, behind the `ledger.posting.LoanOwnership` port; verified in BusinessLoanOwnership.java:34)_

## 7. Endpoints

All under the caller's active workspace (`CurrentUser.loanType()`); acting user from the security context. Body
checks run inside the service, after `@PreAuthorize`, so a missing action answers 403 before any 400 (T-11
pattern).

| Method | Path | Action (`hasAuthority`) | Request | Response | Errors |
|---|---|---|---|---|---|
| GET | `/api/loans/{loanId}/foreclosure/preview` | `foreclosure.request` or `foreclosure.approve` (`hasAnyAuthority`) | — | `ForeclosurePreviewResponse` | 404 loan / out of scope; 409 `LOAN_NOT_OPEN`, `NOTHING_OWED` |
| GET | `/api/loans/{loanId}/foreclosures` | `foreclosure.view` | — | `List<ForeclosureResponse>` newest first | 404 |
| POST | `/api/loans/{loanId}/foreclosures` | `foreclosure.request` | `ForeclosureRequestDto` | 201 `ForeclosureResponse` | 400 `VALIDATION_FAILED`; 404; 409 `LOAN_NOT_OPEN`, `NOTHING_OWED`, `FORECLOSURE_ALREADY_OPEN`, `FORECLOSURE_AMOUNT_CHANGED` |
| GET | `/api/foreclosures?status=&page=&size=` | `foreclosure.view` | — | `Page<ForeclosureRow>` (scope-filtered; default status REQUESTED + APPROVED, newest first, size 20, max 100) | 400 bad status |
| GET | `/api/foreclosures/{id}` | `foreclosure.view` | — | `ForeclosureResponse` incl. figures recomputed for today when open | 404 |
| POST | `/api/foreclosures/{id}/approve` | `foreclosure.approve` | `ForeclosureApproveDto` | `ForeclosureResponse` | 400 `REBATE_OUT_OF_RANGE`, `OVERRIDE_REASON_REQUIRED`; 403 override without `foreclosure.rebate.override`, `FORECLOSURE_SELF_APPROVAL`; 404; 409 `FORECLOSURE_NOT_PENDING`, `LOAN_NOT_OPEN`, `NOTHING_OWED`, `FORECLOSURE_AMOUNT_CHANGED` |
| POST | `/api/foreclosures/{id}/reject` | `foreclosure.approve` | `ForeclosureRejectDto` | `ForeclosureResponse` | 400 `DECISION_NOTE_REQUIRED`; 403 `FORECLOSURE_SELF_APPROVAL`; 404; 409 `FORECLOSURE_NOT_PENDING` |
| POST | `/api/foreclosures/{id}/withdraw` | `foreclosure.request` | — | `ForeclosureResponse` | 403 not the requester; 404; 409 `FORECLOSURE_NOT_PENDING` |
| POST | `/api/foreclosures/{id}/settle` | `foreclosure.settle` | `ForeclosureSettleDto` | 201 `SettlementResponse` (200 on `requestId` replay) | 400 `VALIDATION_FAILED`, `SETTLEMENT_AMOUNT_MISMATCH`, T-08 mode / reference codes; 404; 409 `FORECLOSURE_NOT_APPROVED`, `FORECLOSURE_APPROVAL_EXPIRED`, `FORECLOSURE_AMOUNT_CHANGED`, `LOAN_NOT_OPEN`, T-08 `REFERENCE_ALREADY_USED`, T-37 `CASH_LIMIT_EXCEEDED` |

409 `FORECLOSURE_AMOUNT_CHANGED` carries the current `ForeclosurePreviewResponse` in `detail.current` so the screen
refreshes without another call. A foreclosure row whose loan is out of the caller's scope is 404 (as T-08).

## 8. Service logic

**`preview(loanType, loanId, user)`** (`@Transactional(readOnly = true)`): resolve scope for `foreclosure.request`
(falling back to `foreclosure.approve`), load loan, assert scope, rules 2–3, figures (rules 5–9) with the product's
cap, return with names (borrower via `BorrowerNamePort`, branch, product).

**`request(loanType, loanId, dto, user)`** (`@Transactional`): validate body (400), `lockById` loan, scope, rules
2–4, figures, rule 10 compare, insert row (rule 11), publish `ForeclosureRequested`.

**`approve(loanType, id, dto, user)`** (`@Transactional`): `lockById` loan (from the row's `loan_id`, read without
lock first), then `lockById` foreclosure; scope; rule 12 self-rule; rule 13 status; rules 2–3; figures with override
(rule 14) or default; compare `expectedSettlement`; write approved figures and `quote_date = D`, `approved_on = D`
(rule 15); publish `ForeclosureApproved(…, rebateComputed, rebateAmount, rebateOverridden, selfApproved)`.

**`reject` / `withdraw`**: lock loan → row, rules 16 / 17, publish `ForeclosureRejected`.

**`settle(loanType, id, dto, user)`** (`@Transactional`, one transaction for everything below):
1. Validate body shape (400). `lockById` loan, `lockById` foreclosure; scope for `foreclosure.settle`.
2. `requestId` replay: if a receipt with `(loan_id, request_id)` exists and the row is `SETTLED` with that
   `receipt_id` → return the stored `SettlementResponse` (200). Same `requestId` with another amount / mode → T-08
   `REQUEST_ID_REUSED` _(corrected 2026-12-21: the existing T-08 code; verified in ForeclosureService.java)_.
3. Rule 18 (status, same day), rule 2, recompute figures with `R = rebate_amount`, rule 20 checks.
4. `postingService.postSettlement(loanType, loan, cmd, figures.withheldByInstalment(), R, user.userId())`: inside,
   `executePost` with `planSettlement`; it asserts every charge is cleared and each instalment's remaining balance
   = `withheld_i`; snapshots 0 (rule 23); publishes `ReceiptPosted(settlement = true)`.
5. If `R > 0`: insert REBATE charge (rule 22) with `saveAndFlush`, then `journalService.postRebate`.
6. Assert the loan's journal nets (rule 22) are 0 for the four accounts (cheap: sums over this loan's lines);
   else `IllegalStateException` (rollback).
7. `loan.cached_outstanding = 0`; `loanStatusService.changeStatus(…, FORECLOSED, D, user, reason, dpd)`.
8. Row → `SETTLED` (rule 25); publish `ForeclosureSettled`; return `SettlementResponse` with the receipt built by
   `PostingSupport.buildReceiptResponse`.

**`replay`** (migration only, no HTTP): as settle steps 4–8 with the given date, mode, settlement and rebate,
`recorded_by = 1`, row inserted directly as `SETTLED`.

## 9. Screens

| Item | Detail |
|---|---|
| Screen 1: Loan status panel (T-11) | `frontend/src/features/ledger/status/LoanStatusPanel.tsx`: a **Foreclose** button when `canRequestForeclosure`; a "Foreclosure open" chip linking to the Foreclosures detail when `openForeclosureId` is set |
| Dialog: Foreclosure request | `frontend/src/features/ledger/foreclosure/ForeclosureRequestDialog.tsx`: preview figures in two columns (principal, interest due till date, running-period interest, unearned interest, rebate, penalty, fee, **settlement amount** in bold); hint "Waive penalties first on the Penalties panel" with a link when `penaltyOutstanding > 0` and the user has `penalty.waive`; remarks; Submit |
| Screen 2: Foreclosures | `frontend/src/features/ledger/foreclosure/ForeclosuresPage.tsx`, route `/app/collection/foreclosures`, required action `foreclosure.view`; status filter tabs (Open, Settled, Rejected); table: loan number, borrower, branch, requested on / by, settlement amount, status chip (Requested, Approved today, Approval expired, Settled, Rejected); phone: cards. Row opens the detail drawer |
| Drawer: Foreclosure detail | `ForeclosureDetailDrawer.tsx`: figures (approved snapshot; for open rows also "today"), request / decision / settlement trail; buttons by flags: **Approve** (`canApprove`: optional rebate override field shown only with `foreclosure.rebate.override`, with max = cap and a reason field; note), **Reject** (note), **Withdraw** (`canWithdraw`), **Record settlement** (`canSettle`: amount prefilled read-only, mode from the T-08 lookup, reference for non-cash; on success navigate to `/app/receipts/{receiptId}`) |
| Receipt page (T-08) | `ReceiptCard.tsx`: when `foreclosure` is present, a line "Foreclosure settlement · rebate ₹x" and "Loan closed (foreclosed)" |
| Loan Settings → product form (T-32) | `frontend/src/features/core/settings/ProductFormDialog.tsx`: field "Foreclosure rebate cap (%)", 0–100, default 100 |
| Route + required action | `/app/collection/foreclosures` → `foreclosure.view` (`appRoutes.ts`, `routes.tsx`); dialog behind `foreclosure.request` |
| Menu entry | `foreclosures` under `collection`, sort 406 (migration) _(corrected 2026-12-21: 405 is T-37's cash handover; verified in V22__T-12_foreclosure.sql)_ |
| i18n | `frontend/src/shared/i18n/en/ledger.json` (`foreclosure.*`), `settings.json` (cap field), menu key `menu.foreclosures` |
| Replaces legacy screens | `fe-gl .../MemberLoanForeclosure/LoanForeclosureModal .jsx` and its buttons in `ViewFullLoanDetailsModal.jsx:415`, `ViewLoanCollectionDetailsModal.jsx:299` |

Money is shown with `formatInr` and sent as strings (T-08 "amount as text").

## 10. Edge cases

- **Advance payments**: interest already paid into a future instalment is not rebated (`rebatable_i` ≤ unpaid
  interest), so no cash refund arises. If the borrower paid ahead on principal, the settlement is simply smaller.
- **All instalments due** (loan past its end date): `U = 0`, rebate 0, settlement = total outstanding; still a
  foreclosure (status FORECLOSED, no REBATE row). Staff could equally take a normal receipt (→ CLOSED).
- **Settled on a due date**: that instalment is due (`due_i ≤ D`), full interest; the running period is the next one
  with `elapsed = 0`, so all of its interest is rebated.
- **Cap 0 %**: `M = 0`, rebate 0; override field disabled (max 0).
- **Override to 0**: allowed (with reason); no REBATE row.
- **Rounding**: `earned_i` rounded HALF_UP per instalment; `M` rounded once; `withheld_i` sum = `R` exactly (the
  last instalment taken absorbs nothing extra because each take is a whole paise amount).
- **Penalty job at 00:30** on the approval day ran before any approval that day, so it cannot invalidate a same-day
  approval. An approval made after midnight IST is for the new day.
- **Receipt recorded after approval** (rule 28): settle → 409 `FORECLOSURE_AMOUNT_CHANGED`; approver re-approves.
- **T-10 waiver after approval** changes `totalOutstanding` → same 409; re-approve.
- **Loan written off** while a foreclosure is open: approve / settle → 409 `LOAN_NOT_OPEN`; the row stays open until
  rejected (a reject is still allowed on a closed loan).
- **Loan auto-closed** (paid in full by normal receipts) while open: same as above; reject or withdraw.
- **Double tap on Settle**: same `requestId` → replay (200), no second receipt.
- **Two approvers**: the second sees `APPROVED` (same day) → 409 `FORECLOSURE_NOT_PENDING`.
- **Group loans**: no group disbursement exists yet (T-44). The code path is the same and tests seed `sn_group`
  loans directly, as T-10 / T-11 did.
- **Cash limit (T-37)**: a large CASH settlement by an agent may exceed `cash.limit_per_agent` → 409; settle at the
  branch or by bank mode.

## 11. Tests

**Backend unit**

| ID | Class/method | Given / When / Then |
|---|---|---|
| U1 | `ForeclosureCalculatorTest` | monthly flat loan, 12 × (principal 1,000.00 + interest 200.00), 3 paid, D = 10 days into period 4 of 30 → interest due 0, running earned = 200 × 10 / 30 = 66.67, unearned = 133.33 + 8 × 200 = 1,733.33, rebate = 1,733.33, settlement = 9 × 1,000 + 66.67 = 9,066.67 |
| U2 | same | daily business loan, D = previous due date → running period `elapsed = 0`, its whole interest rebated |
| U3 | same | D after the last due date → U = 0, settlement = total outstanding |
| U4 | same | cap 50 % → M = HALF_UP(U / 2); override 0 ≤ x ≤ M accepted, x > M rejected |
| U5 | same | future instalment with interest pre-paid by an advance → its `rebatable` = unpaid interest only |
| U6 | same | `withheld` spread from the highest seq down; Σ withheld = R; R < U leaves the earliest future instalments un-withheld |
| U7 | same | penalties and fees included in total and settlement; invariant `S = principal + interestCharged + penalty + fee` |
| U8 | `DuesCalculatorTest.planSettlement` | plan clears all charges, each instalment left with exactly `withheld_i`, interest allocated ≤ interestLeft − withheld; amount ≠ maxCollectible − Σ withheld → `IllegalArgumentException` |
| U9 | `PostingRulesTest.rebateLines` | Dr UNEARNED_INTEREST R, Cr LOAN_RECEIVABLE R; R = 0 → no lines |
| U10 | `LoanStatusListenerTest` | `ReceiptPosted(settlement = true)` → `applyAfterMoney` not called |
| U11 | `ForeclosureServiceTest` (mocks) | self-approval refused unless both actions at scope ALL; self-approval note prefixed |

**Backend integration (Testcontainers)**: `ForeclosureIntegrationTest`, both schemas where marked (B/G)

| ID | Call | User/action | Expected |
|---|---|---|---|
| I1 | each of the 9 endpoints | user without the action | 403 (before any 400) |
| I2 | GET preview (B/G) | agent `foreclosure.request` OWN | figures as U1; 404 for a loan not assigned to the agent |
| I3 | POST request (B/G) | agent | 201, row REQUESTED with snapshot; second request → 409 `FORECLOSURE_ALREADY_OPEN`; wrong `expectedSettlement` → 409 with `detail.current` |
| I4 | POST approve | manager `approve` BRANCH, not the requester | 200, APPROVED, `approved_on` = today, rebate = M |
| I5 | POST approve with `rebateAmount` | manager without `rebate.override` | 403; with it and `rebateAmount > M` → 400 `REBATE_OUT_OF_RANGE`; no reason → 400; valid → `rebate_overridden = 1`, audit `after` has both figures |
| I6 | POST approve own request | manager with both actions at BRANCH | 403 `FORECLOSURE_SELF_APPROVAL`; ADMIN (ALL) → 200, note `SELF-APPROVED: …` |
| I7 | POST reject / withdraw | checker / maker | REJECTED; then a new request on the loan succeeds (generated unique key released) |
| I8 | POST settle (B/G) | `foreclosure.settle` | 201: one receipt (amount S, snapshots 0, number from sequence), allocations leave each instalment at `withheld_i`, REBATE charge −R with `period_key = FCL-<id>`, journal entries RECEIPT + REBATE balanced, loan FORECLOSED with `closed_on` = today and one history row ACTIVE→FORECLOSED (no CLOSED row), `cached_outstanding = 0`, row SETTLED with `receipt_id`, `rebate_charge_id` |
| I9 | POST settle with R = 0 (override 0) | | receipt clears everything; no REBATE row; status FORECLOSED (not CLOSED) |
| I10 | POST settle next day (clock + 1) | | 409 `FORECLOSURE_APPROVAL_EXPIRED`; re-approve → 200; settle → 201 |
| I11 | normal receipt after approval, then settle | | 409 `FORECLOSURE_AMOUNT_CHANGED` |
| I12 | after I8 | trial balance per loan | nets 0 on LOAN_RECEIVABLE, PENALTY_RECEIVABLE, FEE_RECEIVABLE, UNEARNED_INTEREST; INTEREST_INCOME credited only with earned interest |
| I13 | settle replay | same `requestId` twice | second 200, one receipt, one REBATE |
| I14 | after foreclosure | POST receipt / write-off / penalty job run | 409 `LOAN_NOT_OPEN` / no penalty row |
| I15 | concurrent settle ×2 | two threads | one 201, other 409 or replay; one receipt |
| I16 | GET `/api/foreclosures` | manager BRANCH | only own-branch rows; status filter; paging |
| I17 | GET receipt of settlement | `collection.view` | `foreclosure.rebateAmount` present |
| I18 | GET loan status of FORECLOSED loan | `loan.status.view` | outstanding 0.00, `canRequestForeclosure = false` |
| I19 | `DatabasePrivilegesIntegrationTest` | sn_app | UPDATE `foreclosure` OK; UPDATE / DELETE `loan_charge` still refused |
| I20 | product API | `settings.*` | cap field round-trips; 101 → 400 |
| I21 | `PermissionCatalogueConsistencyTest` | | five new codes match `@PermissionDef` |

**Playwright (`frontend/e2e/T-12-foreclosure.spec.ts`)**

| ID | User | Steps | Expected |
|---|---|---|---|
| P1 | admin | Loan status → find loan → Foreclose | dialog shows figures; settlement amount matches the API preview |
| P2 | admin | submit request | chip "Foreclosure open"; row on Foreclosures (Open tab) |
| P3 | admin (self, ALL) | open row → Approve with override lower than cap + reason | status "Approved today"; rebate shows the override |
| P4 | admin | Record settlement (CASH) | lands on receipt page with "Foreclosure settlement" line; Loan status shows FORECLOSED, outstanding ₹0.00 |
| P5 | user without `foreclosure.view` | open `/app/collection/foreclosures` | menu item hidden, route refused |
| P6 | admin | Reject with short note | inline error; with a valid note → Rejected tab |
| P7 | phone viewport | Foreclosures page | cards layout, actions reachable |
| P8 | admin | Loan Settings → product → set cap 50 | saved; next preview rebate halves |

**Manual**

| ID | Steps | Expected |
|---|---|---|
| M1 | Compare 3 real-shaped (synthetic) group loans with the legacy preview using the same rebate | `totalOutstanding` and penalty match legacy; settlement differs only by the computed rebate |
| M2 | Print a settlement receipt | layout as T-08 plus the foreclosure line |

## 12. Rollback

Code: revert the PR. DB (Flyway has no undo; run by hand only if nothing was settled):

```sql
DELETE FROM sn_core.menu_item WHERE item_key = 'foreclosures';
DELETE rp FROM sn_core.role_permission rp JOIN sn_core.permission p ON p.id = rp.permission_id
 WHERE p.code LIKE 'foreclosure.%';
DELETE FROM sn_core.permission WHERE code LIKE 'foreclosure.%' AND parent_id IS NOT NULL;
DELETE FROM sn_core.permission WHERE code = 'foreclosure.view';
DROP TABLE sn_group.foreclosure;
DROP TABLE sn_business.foreclosure;
ALTER TABLE sn_core.loan_product DROP CHECK ck_loan_product_rebate_cap, DROP COLUMN foreclosure_rebate_cap_percent;
-- then delete the V22 row from the Flyway history table (flyway_schema_history) before redeploying older code
```

Data impact: settled foreclosures leave insert-only receipts, REBATE charges and journal entries. These rows are
correct books and must stay. Undoing a settled foreclosure is a new feature (a reversing entry), not a rollback.

## 13. Docs to update (docs-sync)
- [x] `docs/base/database.md`: `foreclosure` row (both schemas, replaces the `sn_group` draft), `loan_product` cap column, REBATE writer on `loan_charge`, `closed_on` for FORECLOSED
- [x] `docs/base/api.md`: section 7 endpoints
- [x] `docs/base/screens.md`: Foreclosures page, dialog, Loan status button, product field
- [x] `docs/base/features.md`: H10 → T-12 built; H11 → T-12 (both loan types)
- [x] `docs/architecture.md`: section 6 "Foreclosure" row (request → approve → settlement receipt + REBATE; FORECLOSED); `foreclosure` in the `ledger` tables list (both schemas) instead of `sn_group` only
- [x] `docs/KNOWN_GAPS.md`: T-11 status panel shows `maxCollectible` as outstanding for WRITTEN_OFF loans (seen while designing; not changed here)

## 14. Assumptions

1. The settlement date is today (server, IST). No back-dated or future-dated foreclosure.
2. Approval is valid on its approval date only; after that it is re-approved (no new request needed).
3. Rebate = unearned interest × product cap %; the override can only **lower** it (never above the cap, never into
   principal). The default cap is 100 %, so the default rebate is all unearned interest.
4. Running-period interest is charged pro rata by calendar days elapsed in that instalment's own period (a ratio
   inside one period, no year basis). The first period starts on `disbursed_on`.
5. Penalties and fees are paid in full in the settlement; reducing them is a T-10 waiver done before approval.
6. The settlement is a single receipt for the full amount; part-payments towards a foreclosure are normal receipts.
7. `foreclosure.settle` alone allows recording the settlement receipt (no `collection.record` needed), with
   `collected_by` = the caller.
8. Only ADMIN is seeded; other roles are granted on the Roles screen.
9. The foreclosure table lives in the `ledger` module (both schemas), like `cash_handover`, not in `group` only as
   the `database.md` draft has it.
10. Size grows from M to **L** (maker-checker, a list screen, a planner change, a product field); the tracker
    estimate is updated at approval if the owner agrees.

## 15. Open questions

All answered by the owner on 2026-12-18 (suggestions taken):

| # | Question | Answer |
|---|---|---|
| 1 | Penalty waiver inside foreclosure? | **No.** Staff use the T-10 waiver (role limit applies) before approval; the dialog links to the Penalties panel |
| 2 | How long is an approval valid? | **Approval day only.** Next day it shows "Approval expired" and the checker re-approves with fresh figures (rules 13, 18) |
| 3 | Part-period interest (F3) | **Pro rata by calendar days elapsed** in the running instalment period (rule 6) |
| 4 | Rebate cap and override | **Per-product percentage** (`foreclosure_rebate_cap_percent`, 0-100, default 100); the override may only **lower** the rebate, never above the cap or into principal (rule 14) |
| 5 | Who settles | **Separate `foreclosure.settle` action** (scoped); `collected_by` = the caller (rule 19) |

## 16. Review and merge notes (2026-12-21)

- Flyway **V22** (V19–V21 went to T-33, T-38, T-37). Permission sort orders 580–584 and menu sort 406, because T-37 took 570–572 and 405.
- Preview scope (owner decision 2026-12-21): the loan must be in the caller's `foreclosure.request` **or** `foreclosure.approve` scope (§8).
- `request` checks rule 3 (`NOTHING_OWED`) before rule 4 (`FORECLOSURE_ALREADY_OPEN`).
- An override reason over 500 characters returns `OVERRIDE_REASON_REQUIRED` (rule 14), not `VALIDATION_FAILED`.
- A product update that omits `foreclosureRebateCapPercent` keeps the stored cap.
- `replay` (§8) inserts `APPROVED` and then sets `SETTLED`, and has no test: KNOWN_GAPS 46, for T-13.
- A CASH settlement is not checked against T-37's `cash.limit_per_agent`: KNOWN_GAPS 47.
- The T-11 status panel for WRITTEN_OFF loans (§13): KNOWN_GAPS 48.
