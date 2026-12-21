# T-37 — Cash handover: agent's daily cash vs receipts, branch confirmation, shortfall list, cash-in-hand limit

| Field | Value |
|---|---|
| Status | MERGED |
| Phase | B. Money (B6) |
| Loan type | Both (code in `ledger`; one handover path for `sn_business` and `sn_group`) |
| Branch | `feature/T-37-cash-handover` (from `develop`) |
| PR | #75 (merged 2026-12-21) |
| Depends on | T-08 (MERGED #50, 2026-12-14); T-32 (MERGED #29: `cash.limit_per_agent` setting); T-11 (MERGED #66: V18); T-33 (MERGED #68: V19); T-38 (MERGED #73: V20); decisions D-11, A1, A2, A4 (DECIDED). **Flyway V21** (T-33 took V19, T-38 took V20) |
| Approved by / date | Owner, 2026-12-17 (open questions 1-5 answered the same day, suggestions taken) |

## 1. Requirement

Agents collect cash from borrowers in the field. Today nothing in either legacy app records what happens to that cash
afterwards: there is no handover, no count at the branch, no limit on how much cash one agent may carry, and no list
of agents who handed over less than they collected (T-07 legacy row 28: nothing in `be-main` or `be-gl`). Decision
D-11 (2026-12-03): "Yes; table with the ledger, screen may follow". Feature H13: *an agent's cash receipts for a day
are handed to the branch and confirmed; totals must match; cash-in-hand limit from settings; shortfall list.*

T-37 adds:
1. **Cash in hand per agent**, read from the T-08 journal: CASH receipts debit `CASH_IN_HAND` with the agent on the
   line (T-08 rule 23), and T-38 reversals credit it. This is the single figure behind every other part.
2. **Declaration** (optional, by the agent): "I am handing over ₹X today".
3. **Branch confirmation** (by a second person at the branch): counts the cash, records the amount received. The
   handover becomes `CONFIRMED` (count = expected) or `SHORT` (count < expected), and a `HANDOVER` journal entry moves
   the counted cash from the agent's cash in hand to a new **Cash at branch** account.
4. **Shortfall list**: agents whose latest handover was `SHORT` and who still hold cash.
5. **Cash-in-hand limit**: `cash.limit_per_agent` (T-32 setting, 0 = no limit) is enforced when a CASH receipt is
   posted. A receipt that would take the agent's cash in hand over the limit is refused.

Users: agents (see their own cash, declare), branch cashier / branch manager (confirm, see the branch's agents and
shortfalls), head office and auditors (history, shortfalls across branches).

Not in this ticket: depositing branch cash to the bank (`CASH_AT_BRANCH` → `BANK`; KNOWN_GAPS), writing off or
recovering an agent's shortfall from salary, a branch day-end close, non-cash modes (UPI, bank transfer and cheque
never enter cash in hand), SMS / notifications.

## 2. Business rules

Money is `BigDecimal` scale 2 `HALF_UP` (`common.money.Money`); no interest is calculated here. Cash moves only
through the ledger: the handover posts through `JournalService` (CLAUDE.md rule 7); `cash_handover` is the
reconciliation record, the journal is the book of record (A1).

**Cash in hand**
1. **Agent's cash in hand** in one schema, as of a date `d` = Σ `journal_line.amount` (DEBIT +, CREDIT −) over lines
   with `account = CASH_IN_HAND (1010)` and `agent_user_id = agent`, whose `journal_entry.entry_date <= d`. Sources:
   T-08 CASH receipts (+), T-38 CASH reversals (−), T-37 handovers (−), T-35/T-44 cash disbursements if ever posted
   with an agent (−). No figure is stored twice: `cash_handover` keeps only the snapshot taken at confirmation.
2. **Total cash in hand** (for the limit) = rule 1 in `sn_business` + rule 1 in `sn_group`, as of today. One person
   holds one pocket of cash, even with combined roles (T-05).
3. Only `mode = CASH` touches cash in hand (T-08 `PostingRules.receiptLines`: non-cash debits `BANK`). The handover
   reads the journal, not `loan_receipt.mode`, so it cannot drift from the books.

**Cash-in-hand limit** (D-11, T-32 setting `cash.limit_per_agent`, DECIMAL, `0.00` = no limit)
4. In `PostingService.postReceipt` (the screen path), after all T-08 checks and before `executePost`: when
   `mode = CASH` and `limit > 0`, `held = total cash in hand (rule 2) of collectedBy`; if `held + amount > limit` →
   409 `CASH_LIMIT_EXCEEDED`, detail `"Agent holds <held>; limit <limit>; this receipt <amount>"`, body fields
   `held`, `limit`, `amount`. Nothing is written.
5. The limit is **not** checked by `PostingService.replay` (migration), by T-38 reversals (they lower cash) or by
   handovers. A receipt recorded for another agent (`collection.record_for_other`) checks **that agent's** cash.
6. The limit is read at posting time (`AppSettings.getDecimal`); a change applies to the next receipt.

**Handover record** (`cash_handover`, one row per agent per day per schema: `uk_cash_handover_agent_date`)
7. `handover_date` is always **today** (IST, `AppTime.today`). Cash not handed over on a day stays in the agent's
   cash in hand and is part of the next handover's expected amount (rule 10). No handover is recorded for a past date.
8. **Declare** (action `cash.handover.submit`, own only): the agent sets `declared_amount` (≥ 0.00, ≤ 9 999 999.99)
   and optional `remarks` on today's row, creating it as `OPEN` if absent (`branch_id` = the request's `branchId`,
   which must be one of the agent's active branches, else 400 `BRANCH_INVALID`). Re-declaring while `OPEN`
   overwrites `declared_amount`, `declared_at`, `remarks`. After confirmation → 409 `HANDOVER_ALREADY_CONFIRMED`.
   A declaration moves no money and is optional: the branch may confirm without one.
9. **Confirm** (action `cash.handover.confirm`, scoped): the confirmer gives `agentUserId`, `branchId`,
   `expectedAmount` (what their screen showed), `cashHanded`, optional `remarks`.
   - `branchId` in the confirmer's scope (ALL any; BRANCH `branchIds`), else 403. The agent must be active in that
     branch (`StaffReadService.isActiveInBranch`), else 400 `AGENT_INVALID`.
   - The confirmer is not the agent: `agentUserId == CurrentUser.userId()` → 403 `HANDOVER_SELF_CONFIRM` (two people
     handle the cash; no override).
   - Today's row exists and is `CONFIRMED` / `SHORT` → 409 `HANDOVER_ALREADY_CONFIRMED`. One confirmation per agent
     per day per schema.
10. **Figures at confirmation**, computed in the transaction after locking today's row:
    - `cash_collected` = Σ of the agent's `CASH_IN_HAND` lines (signed as rule 1) with `entry_date = today`
      (today's net cash: receipts minus reversals);
    - `opening_balance` = cash in hand as of yesterday (rule 1 with `d = today − 1`);
    - `expected = opening_balance + cash_collected` (= cash in hand as of today).
    - `expected <= 0.00` → 409 `NOTHING_TO_HAND_OVER` (a negative figure means the branch owes the agent; edge cases).
    - `expectedAmount` from the request ≠ `expected` → 409 `HANDOVER_EXPECTED_CHANGED` with `currentExpected` (a
      receipt or reversal posted while the screen was open; the screen reloads).
    - `cashHanded` < 0.00 or more than 2 decimals → 400 `VALIDATION_FAILED`; `cashHanded > expected` → 409
      `HANDOVER_EXCEEDS_EXPECTED` (surplus cash means a receipt is missing: record it first).
    - `shortfall = expected − cashHanded`. `shortfall = 0.00` → `status = CONFIRMED`; `> 0.00` → `status = SHORT`, and
      `remarks` is then required (trimmed 5–500, else 400 `SHORTFALL_REMARKS_REQUIRED`).
11. The row is written: `opening_balance`, `cash_collected`, `cash_handed`, `shortfall`, `status`, `received_by =
    CurrentUser.userId()`, `received_at = now`, `branch_id` = request's (overrides the declared one), `remarks` (the
    confirmer's, if given, replaces the agent's; the agent's stays in the audit row). A confirmed row is **never
    changed again**: a counting mistake is corrected by the next day's handover (the difference stays in cash in
    hand).
12. **Journal** (A1): when `cashHanded > 0.00`, one `journal_entry`: `entry_type = HANDOVER`, `entry_date = today`,
    `loan_id = NULL`, `source_table = 'cash_handover'`, `source_id` = row id, `description = "Cash handover <agent
    display name> <dd-MM-yyyy> branch <branch code>"`, `request_id = NULL`; lines: Dr `CASH_AT_BRANCH (1030)` =
    `cashHanded` (`agent_user_id` NULL); Cr `CASH_IN_HAND (1010)` = `cashHanded`, `agent_user_id` = agent. When
    `cashHanded = 0.00` (nothing handed, full shortfall) no entry is posted. After the entry the agent's cash in hand
    as of today = `shortfall` (+ any receipt posted later today).
13. `JournalService.post` refuses `loanId == null` for any `entry_type` other than `HANDOVER`
    (`IllegalStateException`, rollback), so the relaxed column cannot be misused.
14. **Events and audit** (A4): `CashHandoverDeclared` and `CashHandoverConfirmed` are published in the transaction;
    `CashHandoverAuditListener` writes `audit_log` rows on `sn_<schema>.cash_handover`: declare → `UPDATE` (before /
    after declared amount), confirm → `POST` (after = the figures, status, journal entry id), reason = remarks.

**Lists**
15. **Today's agents** for one branch: every active holder of `collection.record` in that branch
    (`StaffReadService.activeHoldersInBranch`) plus every agent with a row for today in that branch, each with
    `opening_balance`, `cash_collected` (today), `expected`, today's row (status, declared, handed, shortfall) or
    none, `limit`, `overLimit` (total cash in hand > limit > 0). The confirmer themself is listed but cannot confirm
    (rule 9).
16. **Shortfall list**: for each agent, their **latest** `cash_handover` row in this schema; listed when that row is
    `SHORT` **and** the agent's cash in hand today is > 0.00. Columns: agent, branch, date, expected, handed,
    shortfall, cash in hand today, days since the short handover. The row leaves the list when a later handover is
    `CONFIRMED` (cash in hand then 0) or a reversal / later handover brings cash in hand to ≤ 0.
17. **History**: `cash_handover` rows, newest first, filtered by date range (default the last 30 days, at most 366),
    status, branch, agent.
18. **Data scope** for `cash.handover.view`: ALL any row; BRANCH rows whose `branch_id` is in the caller's branches
    (today's agents: only those branches); OWN rows whose `agent_user_id` = caller (no today's-agents list, no
    shortfall list beyond their own). Out of scope by id → 404.

## 3. Legacy behaviour (reference)

| # | Rule as the legacy app does it | Legacy code (`file:line`) | Kept? |
|---|---|---|---|
| 1 | No cash handover, cash-in-hand figure or limit exists in either app (search for handover / cash in hand / day close / cash limit across `be-main`, `be-gl`, `fe-main`, `fe-gl` finds nothing; T-07 legacy row 28) | `be-main/src`, `be-gl/src`, `fe-main/src`, `fe-gl/src` (search) | New feature (D-11) |
| 2 | A payment without a method is saved as CASH | `be-main/serviceimpl/collection/PaymentCollectionServiceImpl.java:330` | Already in T-08 (mode required); cash in hand counts only CASH |
| 3 | The collector of a payment is the logged-in user | `be-main/serviceimpl/collection/PaymentCollectionServiceImpl.java:332` | Kept via T-08 `collected_by`; the cash belongs to `collected_by` |
| 4 | A reference number is required for non-cash methods only | `be-main/serviceimpl/collection/PaymentCollectionServiceImpl.java:197-206` | T-08; non-cash never enters cash in hand |

## 4. Differs from legacy

| # | Legacy | New | Why (issue / decision) |
|---|---|---|---|
| 1 | Cash collected by agents is not tracked after the receipt | Cash in hand per agent from the journal; daily handover confirmed at the branch | D-11, H13 |
| 2 | No limit on cash carried | `cash.limit_per_agent` enforced on CASH receipts | D-11, C5 |
| 3 | No shortfall record | `SHORT` handovers with remarks; shortfall list | D-11 |
| 4 | — (T-07 design) `loan_receipt.handover_id` was meant to tag each receipt with its handover | Not used: `loan_receipt` is insert-only for `sn_app` (A2), so it cannot be set after the receipt; the handover is computed from the journal. Column kept, always NULL (owner 2026-12-17, question 1) | A2 |
| 5 | — | New ledger account `1030 Cash at branch`; new journal entry type `HANDOVER` with no loan | A1: the cash move has to be in the books |

## 5. Database

| Schema.table | New/Changed | Columns / notes |
|---|---|---|
| `sn_business.cash_handover`, `sn_group.cash_handover` | Changed | + `opening_balance` DECIMAL(15,2) NOT NULL DEFAULT 0 (cash in hand as of yesterday at confirmation; may be negative) · + `declared_amount` DECIMAL(15,2) ∅ · + `declared_at` DATETIME(3) ∅ · CHECK `ck_cash_handover_status` (OPEN, CONFIRMED, SHORT) · CHECK `ck_cash_handover_amounts` (`cash_handed >= 0`, `shortfall >= 0`, `declared_amount` ∅ or ≥ 0). Existing: `cash_collected` = today's net cash, `cash_handed`, `shortfall`, `received_by`, `received_at`, `status`, `remarks`, U(agent_user_id, handover_date), I(branch_id, handover_date). Still mutable for `sn_app` (already in `MUTABLE_TABLES`) |
| `sn_business.journal_entry`, `sn_group.journal_entry` | Changed | `loan_id` → NULL allowed (only `HANDOVER`; rule 13, service-enforced); `ck_journal_entry_type` adds `HANDOVER` |
| `sn_core.ledger_account` | rows | + `1030 Cash at branch` ASSET |
| `sn_core.permission`, `role_permission`, `menu_item` | rows | three permissions, ADMIN grants, one menu item |
| `sn_core.app_setting` | none | `cash.limit_per_agent` already seeded by T-32 (V5), edited on Loan Settings |
| `sn_*.loan_receipt.handover_id` | unchanged | stays NULL (section 4 row 4; owner 2026-12-17: keep) |

```sql
-- backend/src/main/resources/db/migration/V21__T-37_cash_handover.sql
-- T-37: cash handover (D-11). Handover snapshot columns, HANDOVER journal entries without a loan,
-- Cash at branch account, permissions and menu. created_by = 1 (system user).

SET @now = CURRENT_TIMESTAMP(3);

-- ===================================================================== cash_handover (both schemas)
ALTER TABLE sn_business.cash_handover
    ADD COLUMN opening_balance DECIMAL(15,2) NOT NULL DEFAULT 0 AFTER handover_date,
    ADD COLUMN declared_amount DECIMAL(15,2) NULL AFTER cash_handed,
    ADD COLUMN declared_at     DATETIME(3)   NULL AFTER declared_amount,
    ADD CONSTRAINT ck_cash_handover_status  CHECK (status IN ('OPEN','CONFIRMED','SHORT')),
    ADD CONSTRAINT ck_cash_handover_amounts CHECK (cash_handed >= 0 AND shortfall >= 0
                                                   AND (declared_amount IS NULL OR declared_amount >= 0));

ALTER TABLE sn_group.cash_handover
    ADD COLUMN opening_balance DECIMAL(15,2) NOT NULL DEFAULT 0 AFTER handover_date,
    ADD COLUMN declared_amount DECIMAL(15,2) NULL AFTER cash_handed,
    ADD COLUMN declared_at     DATETIME(3)   NULL AFTER declared_amount,
    ADD CONSTRAINT ck_cash_handover_status  CHECK (status IN ('OPEN','CONFIRMED','SHORT')),
    ADD CONSTRAINT ck_cash_handover_amounts CHECK (cash_handed >= 0 AND shortfall >= 0
                                                   AND (declared_amount IS NULL OR declared_amount >= 0));

-- ===================================================================== journal_entry: HANDOVER, no loan
ALTER TABLE sn_business.journal_entry
    MODIFY COLUMN loan_id BIGINT NULL,                       -- NULL only for HANDOVER (JournalService rule)
    DROP CHECK ck_journal_entry_type,
    ADD CONSTRAINT ck_journal_entry_type CHECK (entry_type IN
        ('RECEIPT','DISBURSEMENT','CHARGE','WAIVER','REBATE','REVERSAL','WRITE_OFF','HANDOVER'));

ALTER TABLE sn_group.journal_entry
    MODIFY COLUMN loan_id BIGINT NULL,
    DROP CHECK ck_journal_entry_type,
    ADD CONSTRAINT ck_journal_entry_type CHECK (entry_type IN
        ('RECEIPT','DISBURSEMENT','CHARGE','WAIVER','REBATE','REVERSAL','WRITE_OFF','HANDOVER'));

-- ===================================================================== chart of accounts
INSERT INTO sn_core.ledger_account (code, name, account_type, created_at, created_by)
SELECT '1030', 'Cash at branch', 'ASSET', @now, 1
 WHERE NOT EXISTS (SELECT 1 FROM sn_core.ledger_account WHERE code = '1030');

-- ===================================================================== permissions
INSERT INTO sn_core.permission (code, kind, parent_id, label, loan_type, sort_order, scope_applies, created_at, created_by)
SELECT 'cash.handover.view', 'SCREEN', NULL, 'Cash handover: cash in hand, handovers and shortfalls', 'BOTH', 570, 1, @now, 1
 WHERE NOT EXISTS (SELECT 1 FROM sn_core.permission WHERE code = 'cash.handover.view');

SET @handover_view = (SELECT id FROM sn_core.permission WHERE code = 'cash.handover.view');

INSERT INTO sn_core.permission (code, kind, parent_id, label, loan_type, sort_order, scope_applies, created_at, created_by)
SELECT v.code, 'BUTTON', @handover_view, v.label, 'BOTH', v.sort_order, v.scope_applies, @now, 1
  FROM (SELECT 'cash.handover.submit' AS code, 'Declare my cash handover for today' AS label, 571 AS sort_order, 0 AS scope_applies
        UNION ALL SELECT 'cash.handover.confirm', 'Confirm cash received from an agent (count and record)', 572, 1) v
 WHERE NOT EXISTS (SELECT 1 FROM sn_core.permission p WHERE p.code = v.code);

INSERT INTO sn_core.role_permission (role_id, permission_id, scope, created_at, created_by)
SELECT r.id, p.id, 'ALL', @now, 1
  FROM sn_core.roles r
  JOIN sn_core.permission p
 WHERE r.code = 'ADMIN'
   AND p.code IN ('cash.handover.view', 'cash.handover.submit', 'cash.handover.confirm')
   AND NOT EXISTS (SELECT 1 FROM sn_core.role_permission x
                    WHERE x.role_id = r.id AND x.permission_id = p.id);

-- ===================================================================== menu
INSERT INTO sn_core.menu_item (item_key, kind, parent_id, label_key, label, path, icon, permission_id, loan_type, sort_order, phone_bar_allowed, created_at, created_by)
SELECT 'cash-handover', 'ITEM', g.id, 'menu.cash-handover', 'Cash handover', '/app/collection/cash-handover', 'wallet', p.id, 'BOTH', 405, 1, @now, 1
  FROM sn_core.menu_item g
  JOIN sn_core.permission p ON p.code = 'cash.handover.view'
 WHERE g.item_key = 'collection'
   AND NOT EXISTS (SELECT 1 FROM sn_core.menu_item m WHERE m.item_key = 'cash-handover');
```

The builder checks on MySQL 8.4 (Testcontainers) that `MODIFY COLUMN loan_id BIGINT NULL` keeps
`fk_journal_entry_loan` (a nullable FK column is allowed). No CHECK is put on `loan_id` because MySQL forbids CHECK
constraints on FK columns in some cases (error 3823); rule 13 enforces it in code instead.

Action seeds: `cash.handover.view` (SCREEN, scope applies), `cash.handover.submit` (BUTTON, no scope: always the
caller's own cash), `cash.handover.confirm` (BUTTON, scope applies). ADMIN only, scope ALL (as T-09..T-11). Branch
roles get them on the Roles screen (T-24). Each constant is declared with `@PermissionDef` in
`ledger.handover.CashHandoverPermissions` (the catalogue test matches code and seed).

**Data from legacy (for migration tickets T-13 / T-14).** Legacy has no handover data. But `PostingService.replay`
debits `CASH_IN_HAND` for every migrated CASH receipt, so after a replay each agent would "hold" all the cash they
ever collected. T-37 provides `CashHandoverService.closeMigratedCash(LoanType, LocalDate cutoverDate)`: for each agent
with cash in hand > 0 as of the cut-over date it inserts one `cash_handover` row (`handover_date = cutoverDate`,
`opening_balance` = that balance, `cash_collected = 0`, `cash_handed` = balance, `shortfall = 0`, `status =
CONFIRMED`, `received_by = 1` (system), `branch_id` = the branch of the agent's latest migrated receipt, `remarks =
'Migration cut-over'`) and its `HANDOVER` entry dated the cut-over date. Agents with a negative balance are logged
and skipped. Reconciliation check for T-13/T-14: after the call, cash in hand as of the cut-over date is 0.00 for
every agent with a positive balance, and the trial balance still balances. T-13 / T-14 call it after the replay; T-37
only builds and tests it.

## 6. Domain / DTOs

| Class | Package | New/Changed | Fields |
|---|---|---|---|
| `CashHandoverBase` | `ledger.domain` | Changed | + `openingBalance` (BigDecimal, scale 2), `declaredAmount` ∅, `declaredAt` ∅ |
| `CashHandoverRepository<T>` | `ledger.domain` | Changed | + `Optional<T> lockByAgentUserIdAndHandoverDate(agent, date)` (`@Lock(PESSIMISTIC_WRITE)`); `List<T> findByBranchIdAndHandoverDate(branchId, date)`; `Page<T> search(from, to, status ∅, branchIds ∅, agentUserId ∅, Pageable)`; `List<T> latestPerAgent(branchIds ∅)` (row with max `handover_date` per agent); concrete JPQL in the two repositories |
| `JournalLineRepository<T>` | `ledger.domain` | Changed | + `BigDecimal cashInHand(accountId, agentUserId, LocalDate asOf)` (Σ DEBIT − Σ CREDIT, `COALESCE(...,0)`); + `BigDecimal cashOnDate(accountId, agentUserId, LocalDate date)`; + `List<AgentBalance> cashInHandByAgent(accountId, LocalDate asOf)` (agents with ≠ 0) |
| `JournalEntryBase` | `ledger.domain` | Changed | `loanId` `nullable = true` |
| `JournalEntryType` | `ledger.domain` | Changed | + `HANDOVER` |
| `AccountCode` | `core.accounts.api` | Changed | + `CASH_AT_BRANCH("1030")` |
| `JournalService` | `ledger.journal` | Changed | rule 13 check in `post`; + `postHandover(LoanType, CashHandoverBase, String description)` (rule 12) |
| `PostingRules` | `ledger.journal` | Changed | + `handoverLines(BigDecimal amount, Long agentUserId)` |
| `CashInHand` | `ledger.handover` | New | `@Service`: `inSchema(LoanType, agentId, asOf)`, `total(agentId, asOf)` (both schemas), `onDate(LoanType, agentId, date)` (rules 1–2) |
| `CashLimitGuard` | `ledger.handover` | New | `check(Long collectedBy, PaymentMode mode, BigDecimal amount)`: rule 4; called by `PostingService.postReceipt` |
| `CashHandoverService` | `ledger.handover` | New | `declare`, `confirm`, `closeMigratedCash` (section 8) |
| `CashHandoverQueryService` | `ledger.handover` | New | `today(branchId)`, `mine()`, `shortfalls(branchId ∅)`, `history(filter)`, `detail(id)` |
| `CashHandoverPermissions` | `ledger.handover` | New | `CASH_HANDOVER_VIEW`, `CASH_HANDOVER_SUBMIT`, `CASH_HANDOVER_CONFIRM` with `@PermissionDef` |
| `CashHandoverException` | `ledger.handover` | New | extends `RuleViolationException` (400s: `BRANCH_INVALID`, `AGENT_INVALID`, `SHORTFALL_REMARKS_REQUIRED`); 409s via `ConflictException`: `HANDOVER_ALREADY_CONFIRMED`, `NOTHING_TO_HAND_OVER`, `HANDOVER_EXPECTED_CHANGED` (+ `currentExpected`), `HANDOVER_EXCEEDS_EXPECTED`, `CASH_LIMIT_EXCEEDED` (+ `held`, `limit`, `amount`) |
| `CashHandoverDeclared`, `CashHandoverConfirmed` | `ledger.handover` | New | records: `loanType, handoverId, agentUserId, branchId, handoverDate`, amounts, `status`, `journalEntryId ∅`, `actorId`, `remarks` |
| `CashHandoverAuditListener` | `ledger.handover` | New | rule 14 |
| `api.DeclareRequest` | `ledger.handover.api` | New | `branchId` (NotNull), `declaredAmount` (NotNull, ≥ 0, ≤ 9 999 999.99, 2 dp), `remarks` ∅ (≤ 500) |
| `api.ConfirmRequest` | `ledger.handover.api` | New | `agentUserId`, `branchId`, `expectedAmount`, `cashHanded` (all NotNull; amounts 2 dp), `remarks` ∅ (≤ 500) |
| `api.HandoverRow` | `ledger.handover.api` | New | `id, handoverDate, agentUserId, agentName, branchId, branchName, openingBalance, cashCollected, expected, declaredAmount ∅, declaredAt ∅, cashHanded, shortfall, status, receivedBy ∅, receivedByName ∅, receivedAt ∅, remarks ∅, lapsed` (OPEN and date < today) |
| `api.AgentTodayRow` | `ledger.handover.api` | New | `agentUserId, agentName, openingBalance, cashCollected, expected, totalCashInHand, limit, overLimit, handover` (`HandoverRow` ∅), `canConfirm` |
| `api.MyCashResponse` | `ledger.handover.api` | New | `date, branchIds[], cashInHand` (this workspace), `totalCashInHand`, `limit`, `overLimit`, `openingBalance`, `cashCollected`, `today` (`HandoverRow` ∅), `receipts` (today's CASH receipts and reversals: `receiptId, receiptNumber, loanNumber, amount, recordedAt`) |
| `api.ShortfallRow` | `ledger.handover.api` | New | `HandoverRow` fields + `cashInHandToday`, `daysSince` |
| `api.HandoverDetail` | `ledger.handover.api` | New | `HandoverRow` + `receipts` of that agent and date (as above) + `journalEntryId ∅` |
| `PostingService` | `ledger.posting` | Changed | calls `CashLimitGuard.check(collectedBy, mode, scaledAmount)` in `postReceipt` before `executePost` (not in `replay`) |

The `ledger.handover` package depends on `ledger.journal`, `ledger.domain`, `core` read services (`StaffReadService`,
`BranchReadService`, `AppSettings`, `ChartOfAccounts`) and `common`. No `business` / `group` imports.

## 7. Endpoints

All in `CashHandoverController` (`/api/cash-handovers`). The schema is the caller's active workspace
(`CurrentUser.loanType()`, none → 403). Acting user comes from the security context, never from the payload
(`agentUserId` in confirm is the *other* person whose cash is counted, as `collectedBy` in T-08).

| Method | Path | Action (`hasAuthority`) | Request | Response | Errors |
|---|---|---|---|---|---|
| GET | `/api/cash-handovers/me` | `cash.handover.view` | — | 200 `MyCashResponse` | 403 |
| PUT | `/api/cash-handovers/me/declaration` | `cash.handover.submit` | `DeclareRequest` | 200 `HandoverRow` (status OPEN) | 400 `VALIDATION_FAILED`, `BRANCH_INVALID`; 403; 409 `HANDOVER_ALREADY_CONFIRMED` |
| GET | `/api/cash-handovers/today?branchId=` | `cash.handover.view` (scope ALL / BRANCH; OWN → 403) | `branchId` required | 200 `List<AgentTodayRow>` by agent name | 400 missing branch; 403 (OWN, branch out of scope) |
| POST | `/api/cash-handovers/confirm` | `cash.handover.confirm` (scoped) | `ConfirmRequest` | 200 `HandoverRow` (CONFIRMED / SHORT) | 400 `VALIDATION_FAILED`, `AGENT_INVALID`, `SHORTFALL_REMARKS_REQUIRED`; 403 branch out of scope, `HANDOVER_SELF_CONFIRM`; 409 `HANDOVER_ALREADY_CONFIRMED`, `NOTHING_TO_HAND_OVER`, `HANDOVER_EXPECTED_CHANGED`, `HANDOVER_EXCEEDS_EXPECTED` |
| GET | `/api/cash-handovers/shortfalls?branchId=` | `cash.handover.view` (scoped; OWN = own row only) | `branchId` ∅ (narrows scope; out-of-scope returns empty) | 200 `List<ShortfallRow>` largest shortfall first | 403 |
| GET | `/api/cash-handovers?from=&to=&status=&branchId=&agentUserId=&page=&size=` | `cash.handover.view` (scoped) | query; `from`/`to` default today−30 / today, span ≤ 366 days (out-of-scope `branchId` returns empty) | 200 `Page<HandoverRow>` newest first (`handover_date desc, id desc`) | 400 bad range; 403 |
| GET | `/api/cash-handovers/{id}` | `cash.handover.view` (scoped) | — | 200 `HandoverDetail` | 403; 404 unknown / out of scope |

T-08 change: `POST /api/receipts` adds 409 `CASH_LIMIT_EXCEEDED` (body `held`, `limit`, `amount`) to its errors.

Every endpoint has `@PreAuthorize("hasAuthority('<code>')")`; the service resolves the data scope with
`CurrentUser.scopeOf` as T-08 does (`PostingSupport.resolveScope` pattern).

## 8. Service logic

**`CashLimitGuard.check(collectedBy, mode, amount)`** (inside the `postReceipt` transaction)
1. `mode != CASH` → return. `limit = appSettings.getDecimal("cash.limit_per_agent")`; `limit <= 0` → return.
2. `held = cashInHand.total(collectedBy, today)`; `held + amount > limit` → throw `CASH_LIMIT_EXCEEDED`.

**`CashHandoverService.declare(DeclareRequest, CurrentUser)`** — `@Transactional`
1. `agent = user.userId()`; `staffReadService.isActiveInBranch(agent, branchId)` else `BRANCH_INVALID`.
2. No row today (`existsBy…`, which does not load the entity) → `repo.insertOpenIfAbsent` (native `INSERT … ON
   DUPLICATE KEY UPDATE id = id`: `status OPEN`, `branchId`, amounts 0; a concurrent creator, e.g. two taps, waits on
   `uk_cash_handover_agent_date` instead of failing, so no duplicate-key error marks the transaction rollback-only);
   then `row = repo.lockByAgentUserIdAndHandoverDate(agent, today)` (owner review 2026-12-18).
3. `row.status != OPEN` → 409 `HANDOVER_ALREADY_CONFIRMED`.
4. Set `declaredAmount`, `declaredAt = now`, `branchId`, `remarks`; save; publish `CashHandoverDeclared`.

**`CashHandoverService.confirm(ConfirmRequest, CurrentUser)`** — `@Transactional`
1. Scope for `cash.handover.confirm`: `scope.assertBranch(branchId)` (403). `agentUserId == user.userId()` → 403
   `HANDOVER_SELF_CONFIRM`. `isActiveInBranch(agentUserId, branchId)` else 400 `AGENT_INVALID`.
2. Lock (or create and lock, as declare step 2) today's row for the agent. `status != OPEN` → 409
   `HANDOVER_ALREADY_CONFIRMED`.
3. `collected = cashInHand.onDate(type, agent, today)`; `opening = cashInHand.inSchema(type, agent, today − 1)`;
   `expected = opening + collected`.
4. `expected <= 0` → 409 `NOTHING_TO_HAND_OVER`. `request.expectedAmount != expected` → 409
   `HANDOVER_EXPECTED_CHANGED` (`currentExpected`). `cashHanded > expected` → 409 `HANDOVER_EXCEEDS_EXPECTED`.
5. `shortfall = expected − cashHanded`; status per rule 10; SHORT without valid remarks → 400.
6. Write the row (rule 11), `saveAndFlush`.
7. `cashHanded > 0` → `journalService.postHandover(type, row, description)` (rule 12).
8. Publish `CashHandoverConfirmed` (with the entry id); return `HandoverRow`.

Locking: today's `cash_handover` row is the lock for that agent's handover. A receipt posted concurrently is not
blocked; if it commits after step 3 it simply carries into tomorrow's expected (no money is lost). The limit check
(rule 4) is not serialised per agent: two CASH receipts by the same agent at the same instant on two loans can both
pass (accepted; one phone, one receipt at a time; section 10).

**`CashHandoverService.closeMigratedCash(type, cutoverDate)`** — `@Transactional`, system actor (`JobActor`
`SystemUser.ID`). For each `(agent, balance)` in `cashInHandByAgent(CASH_IN_HAND, cutoverDate)` with balance > 0 and
no row on `cutoverDate`: insert the row of section 5 and post its `HANDOVER` entry (entry date = cutover date).
Returns `{agents, total, skippedNegative}`; logs counts only (no names, safe logging).

**Worked example** (synthetic; limit `cash.limit_per_agent = 20 000.00`)
- 20-02-2026, agent A (branch B001), cash in hand at start 0.00. CASH receipts 1 000.00 and 2 500.00; one UPI
  receipt 1 200.00 (not cash). `cash_collected = 3 500.00`, `opening = 0.00`, `expected = 3 500.00`.
- Agent declares 3 500.00. Cashier C counts 3 000.00, remarks "Agent says ₹500 left at home". Row: `SHORT`,
  `cash_handed 3 000.00`, `shortfall 500.00`. Journal `HANDOVER`: Dr 1030 Cash at branch 3 000.00; Cr 1010 Cash in
  hand (A) 3 000.00. A's cash in hand = 500.00 → A is on the shortfall list (1 day).
- 21-02-2026: receipts 2 000.00. `opening 500.00`, `cash_collected 2 000.00`, `expected 2 500.00`. C counts
  2 500.00 → `CONFIRMED`; A's cash in hand 0.00; A leaves the shortfall list.
- Limit: had A held 19 500.00, a 600.00 CASH receipt is refused with `CASH_LIMIT_EXCEEDED` (19 500.00 + 600.00 >
  20 000.00); a 600.00 UPI receipt is accepted.

## 9. Screens

| Item | Detail |
|---|---|
| Screen | `frontend/src/features/ledger/handover/CashHandoverPage.tsx`, `MyCashCard.tsx`, `TodayAgentsTable.tsx`, `ConfirmHandoverDialog.tsx`, `ShortfallTable.tsx`, `HandoverHistoryTable.tsx`, `HandoverDetailDrawer.tsx`, `handoverApi.ts` (RTK Query); i18n `src/shared/i18n/en/handover.json` |
| Route + required action | `/app/collection/cash-handover` → `cash.handover.view` (`appRoutes.ts`, `fallbackLanding: true`) |
| Menu entry | `cash-handover` under **Collection** (V21, sort 405, icon `wallet`), allowed on the phone bar |
| Replaces legacy screens | None (legacy has none) |

Layout (MUI, phone-first; amounts with the shared money formatter, dates `DD-MM-YYYY`):
- **My cash** card (shown when the user holds `cash.handover.submit`): cash in hand in this workspace, total vs limit
  (bar; red "Over limit" chip when over), today's opening / collected / expected, today's CASH receipts (number,
  loan, amount; reversals negative), today's status chip. Form: branch (from the user's branches; hidden when one),
  amount, remarks, **Declare handover** (disabled once confirmed).
- Tabs, by scope: **Today** (ALL / BRANCH): branch picker (`useMyBranches`, T-25) → `TodayAgentsTable` (agent,
  opening, collected today, expected, declared, status, over-limit chip) with **Confirm** per row when the user holds
  `cash.handover.confirm`, `canConfirm` is true and expected > 0. **Shortfalls**: `ShortfallTable`. **History**:
  shared filter bar (T-25) with date range, status, branch, agent; SHORT rows highlighted; row click opens
  `HandoverDetailDrawer` (figures, receipts of the day, who declared / confirmed, remarks). An OWN-only user sees My
  cash and their own History only.
- **ConfirmHandoverDialog**: agent, expected (read-only), declared (if any), **Cash received** input (prefilled with
  the declared amount, else empty), live shortfall preview, remarks (required when short; helper text), Confirm.
  On 409 `HANDOVER_EXPECTED_CHANGED` the dialog shows "Figures changed: expected is now ₹X" and reloads the row.
- Record receipt (T-08 page): a 409 `CASH_LIMIT_EXCEEDED` shows the message pop-up (T-25) "Cash limit reached: you
  hold ₹held of ₹limit. Hand over cash at the branch, or take this payment by UPI / bank transfer."

## 10. Edge cases

- Agent with no receipts today but a carried balance: listed in Today with opening > 0; can be confirmed.
- Agent with receipts today but no declaration: branch confirms anyway (declaration is optional).
- Declaration not confirmed by day end: stays `OPEN` with `lapsed = true` in history; its cash carries into the next
  day's expected. The next day gets a new row.
- Receipt posted after today's confirmation: stays in cash in hand; part of tomorrow's expected. The confirmed row is
  not changed.
- T-38 reversal of a CASH receipt that was already handed over: credits the agent's cash in hand; if that makes it
  negative (the branch holds the cash, the customer must be repaid), confirm returns `NOTHING_TO_HAND_OVER` until
  receipts bring it above 0; the Today row shows the negative expected in red. Paying the customer back from branch
  cash is out of scope (question 3: later ticket, KNOWN_GAPS).
- A wrongly recorded CASH receipt that was never real makes the handover SHORT; its T-38 reversal later lowers cash in
  hand and clears the shortfall.
- Limit = 0.00: no limit. Limit lowered below what an agent already holds: their next CASH receipt is refused; non-
  cash receipts still work; handing over cash fixes it.
- Combined-role agent: limit counts both schemas (rule 2); handover is per workspace (two handovers).
- Agent moved to another branch with cash in hand: the old branch no longer lists them in Today (not an active
  holder there); the new branch does, and confirms with its own `branch_id`.
- Two confirmers at once: the row lock lets one through; the other gets 409 `HANDOVER_ALREADY_CONFIRMED`.
- Concurrent CASH receipts for one agent can both pass the limit check (race accepted, see section 8).
- Confirm with `cashHanded = 0.00`: allowed (SHORT, remarks required, no journal entry).
- Migrated receipts: no limit check; balances closed by `closeMigratedCash` (section 5).

## 11. Tests

Synthetic data only (fixture branch `B901`, agents `agent.alpha` / `agent.beta`, cashier `cashier.one`).

**Backend unit**
| ID | Class/method | Given / When / Then |
|---|---|---|
| U1 | `CashLimitGuardTest` | limit 0 → no check; UPI any amount → pass; held 19 500 + 500 CASH = limit → pass; + 600 → `CASH_LIMIT_EXCEEDED` with held/limit/amount |
| U2 | `HandoverFiguresTest` | opening 500.00 + collected 2 000.00 → expected 2 500.00; handed 2 500 → CONFIRMED/0.00; handed 2 499.99 → SHORT/0.01; handed 2 500.01 → `HANDOVER_EXCEEDS_EXPECTED`; expected 0 or −100 → `NOTHING_TO_HAND_OVER` |
| U3 | `PostingRulesTest.handoverLines` | 3 000.00, agent 7 → Dr 1030 3 000.00 (no agent), Cr 1010 3 000.00 agent 7; balanced |
| U4 | `JournalServiceTest.loanIdRequired` | `loanId` null with RECEIPT → `IllegalStateException`; with HANDOVER → posted |

**Backend integration (Testcontainers)** — including a 403 per endpoint for a user without the action
| ID | Call | User/action | Expected |
|---|---|---|---|
| I1 | V21 applied | — | new columns and checks on both `cash_handover`; `journal_entry.loan_id` nullable, FK `fk_journal_entry_loan` still present; type check accepts HANDOVER; account 1030; 3 permissions (kind, parent, scope_applies), ADMIN holds all three at ALL; menu item; `sn_app` still cannot UPDATE `loan_receipt` / `journal_entry` |
| I2 | `POST /api/loans/{loanId}/receipts` CASH 1 000 + 2 500, UPI 1 200 (business), then `GET /me` as agent | `collection.record`, `cash.handover.view` | `cashInHand 3 500.00`, `cashCollected 3 500.00`, 2 receipts listed |
| I3 | `PUT /me/declaration` 3 500.00 | `cash.handover.submit` | 200 OPEN, `declaredAmount 3 500.00`; again with 3 400.00 → overwritten; audit UPDATE row |
| I4 | `POST /confirm` expected 3 500.00, handed 3 000.00, remarks | cashier with `cash.handover.confirm` BRANCH B901 | 200 SHORT, shortfall 500.00, `opening_balance 0.00`, `cash_collected 3 500.00`; HANDOVER entry `loan_id` NULL with Dr 1030 / Cr 1010(agent) 3 000.00; agent cash in hand 500.00; trial balance balanced, 1030 = 3 000.00; audit POST row |
| I5 | I4 again | cashier | 409 `HANDOVER_ALREADY_CONFIRMED`; declare by agent → 409 too |
| I6 | next day (clock +1): receipt 2 000, `GET /today?branchId=B901` then confirm 2 500.00 | cashier | row opening 500.00, collected 2 000.00, expected 2 500.00; CONFIRMED; cash in hand 0.00 |
| I7 | `GET /shortfalls` after I4, after I6 | `cash.handover.view` BRANCH | after I4: agent listed, shortfall 500.00, cashInHandToday 500.00; after I6: empty |
| I8 | confirm with stale `expectedAmount` (receipt posted after the read) | cashier | 409 `HANDOVER_EXPECTED_CHANGED`, `currentExpected` = new figure; nothing written |
| I9 | confirm handed > expected; expected 0 (no cash); SHORT without remarks | cashier | 409 `HANDOVER_EXCEEDS_EXPECTED`; 409 `NOTHING_TO_HAND_OVER`; 400 `SHORTFALL_REMARKS_REQUIRED` |
| I10 | confirm own cash | ADMIN who also collected cash | 403 `HANDOVER_SELF_CONFIRM` |
| I11 | confirm for branch outside scope; agent not in the branch | cashier BRANCH B901 | 403; 400 `AGENT_INVALID` |
| I12 | limit: set `cash.limit_per_agent` 5 000.00; agent holds 4 500.00; CASH 800 → | `collection.record` | 409 `CASH_LIMIT_EXCEEDED` (`held 4 500.00`, `limit 5 000.00`, `amount 800.00`), no receipt row; UPI 800 → 201; after a handover of 4 500, CASH 800 → 201 |
| I13 | limit across schemas: agent holds 3 000 business + 1 500 group, limit 5 000, group CASH 600 | combined-role agent | 409 `CASH_LIMIT_EXCEEDED` |
| I14 | `record_for_other`: staff records CASH for agent at limit | `collection.record_for_other` | 409 (agent's cash checked, not the recorder's) |
| I15 | replay (migration) CASH receipt over the limit | service call | posted (no limit check) |
| I16 | `closeMigratedCash(BUSINESS, cutover)` after 3 replayed CASH receipts for 2 agents | service call | 2 CONFIRMED rows "Migration cut-over", 2 HANDOVER entries, both agents' cash in hand 0.00 as of cutover; second call → no new rows |
| I17 | `GET /api/cash-handovers` with scopes | view ALL / BRANCH / OWN | ALL all rows; BRANCH only B901 rows; OWN only own rows; `GET /{id}` of another agent's row as OWN → 404 |
| I18 | `GET /today` as OWN-only | view OWN | 403 |
| I19 | group workspace: I2–I4 in `sn_group` | as above | rows and entries in `sn_group` only |
| I20 | concurrent confirms (two threads) | two cashiers | one 200, one 409 `HANDOVER_ALREADY_CONFIRMED`; one HANDOVER entry |
| I20b | declare first, then two concurrent confirms | two cashiers | one 200, one 409 `HANDOVER_ALREADY_CONFIRMED`; one HANDOVER entry |
| I20c | declare and confirm at once (row exists) | agent + cashier | row stays CONFIRMED with its figures; never reset to OPEN |
| I20d | two first declarations at once (no row) | agent (double tap) | both 200; exactly one OPEN row |
| I20e | first declare and confirm at once (no row) | agent + cashier | confirm 200; declare 200 or 409; one row CONFIRMED; one HANDOVER entry |
| I21 | 403 per endpoint: `/me`, `/me/declaration`, `/today`, `/confirm`, `/shortfalls`, list, `/{id}` | user without the action | 403 each |

(After T-38 merges, add I22: a CASH reversal on a handed-over receipt lowers cash in hand by the amount; confirm then
returns `NOTHING_TO_HAND_OVER` if negative.)

**Playwright (`frontend/e2e/T-37-cash-handover.spec.ts`)**
| ID | User | Steps | Expected |
|---|---|---|---|
| P1 | agent (view + submit, OWN) | record 2 CASH receipts, open Cash handover | My cash shows the total and both receipts; no Today / Shortfalls tabs; menu entry and phone bar entry visible |
| P2 | agent | declare the amount | status chip OPEN, declared amount shown |
| P3 | cashier (view + confirm, BRANCH) | Today tab, pick branch, Confirm on the agent, enter a smaller amount without remarks, then with remarks | remarks error first; then row SHORT with shortfall |
| P4 | cashier | Shortfalls tab | agent listed with shortfall and days since |
| P5 | cashier | open history row | drawer with figures, receipts, who declared / confirmed |
| P6 | agent at the limit | record a CASH receipt | "Cash limit reached" pop-up, no receipt page |
| P7 | cashier | Confirm while the agent records another receipt (second context) | "Figures changed" message, new expected shown |
| P8 | user without `cash.handover.view` | open `/app/collection/cash-handover` | unauthorized page; no menu entry |

**Manual** (only what can't be automated)
| ID | Steps | Expected |
|---|---|---|
| M1 | On a phone, agent opens Cash handover from the bottom bar and declares | card readable at 360 px; amount keyboard numeric |

## 12. Rollback

Code: revert the PR. DB (only if no HANDOVER entries exist; otherwise roll forward):

```sql
DELETE FROM sn_core.menu_item WHERE item_key = 'cash-handover';
DELETE rp FROM sn_core.role_permission rp JOIN sn_core.permission p ON p.id = rp.permission_id
 WHERE p.code IN ('cash.handover.view','cash.handover.submit','cash.handover.confirm');
DELETE FROM sn_core.permission WHERE code IN ('cash.handover.submit','cash.handover.confirm');
DELETE FROM sn_core.permission WHERE code = 'cash.handover.view';
DELETE FROM sn_core.ledger_account WHERE code = '1030';
ALTER TABLE sn_business.journal_entry DROP CHECK ck_journal_entry_type,
  ADD CONSTRAINT ck_journal_entry_type CHECK (entry_type IN ('RECEIPT','DISBURSEMENT','CHARGE','WAIVER','REBATE','REVERSAL','WRITE_OFF')),
  MODIFY COLUMN loan_id BIGINT NOT NULL;
ALTER TABLE sn_group.journal_entry DROP CHECK ck_journal_entry_type,
  ADD CONSTRAINT ck_journal_entry_type CHECK (entry_type IN ('RECEIPT','DISBURSEMENT','CHARGE','WAIVER','REBATE','REVERSAL','WRITE_OFF')),
  MODIFY COLUMN loan_id BIGINT NOT NULL;
ALTER TABLE sn_business.cash_handover DROP CHECK ck_cash_handover_status, DROP CHECK ck_cash_handover_amounts,
  DROP COLUMN opening_balance, DROP COLUMN declared_amount, DROP COLUMN declared_at;
ALTER TABLE sn_group.cash_handover DROP CHECK ck_cash_handover_status, DROP CHECK ck_cash_handover_amounts,
  DROP COLUMN opening_balance, DROP COLUMN declared_amount, DROP COLUMN declared_at;
DELETE FROM flyway_schema_history WHERE version = '21';
```

Data impact: handover rows lose their snapshot columns; if HANDOVER entries exist they cannot be deleted by
`sn_app` (A2), so roll forward with a fix instead.

## 13. Docs to update (docs-sync)
- [ ] `docs/base/database.md` (`cash_handover` new columns and checks; `journal_entry.loan_id` nullable, `HANDOVER`; account 1030; `loan_receipt.handover_id` unused)
- [ ] `docs/base/api.md` (7 endpoints; `CASH_LIMIT_EXCEEDED` on `POST /api/loans/{loanId}/receipts`)
- [ ] `docs/base/screens.md` (Cash handover page; limit pop-up on Record receipt)
- [ ] `docs/architecture.md` (posting table: HANDOVER entry; Cash handover row → Built; `ledger.handover` package)
- [ ] `docs/KNOWN_GAPS.md` (branch cash → bank deposit; agent shortfall write-off / recovery; limit race; cash at branch not split per branch in the journal; refund of a reversed handed-over cash receipt)
- [ ] `docs/features/T-38-receipt-reversal-bounce/spec.md` edge case "handover_id set": settled by T-37 rule 1 (no `handover_id`; the reversal lowers cash in hand)

## 14. Assumptions

1. Cash in hand is computed from the journal (`CASH_IN_HAND` lines per agent), not from `loan_receipt` rows, and no
   receipt is linked to a handover (`handover_id` cannot be set on an insert-only table).
2. A new ledger account `1030 Cash at branch` (ASSET) receives handed-over cash; moving it to the bank is a later
   ticket. Cash at branch is one account, not split per branch (the `cash_handover` row carries the branch).
3. A handover is always for today and covers everything the agent holds (carry-over plus today); a day without a
   handover just carries forward.
4. Confirmation needs a second person; nobody can confirm their own cash (no override action).
5. Counted cash can never exceed expected; a surplus means a receipt is missing and must be recorded first.
6. The limit is per person across both workspaces; the handover is per workspace.
7. Seeds give the three actions to ADMIN only; branch roles are configured on the Roles screen (as T-09..T-11).
8. A shortfall stays as the agent's cash in hand until handed over or reversed; there is no shortfall write-off here.
9. The limit race (two simultaneous CASH receipts by one agent) is accepted and recorded in KNOWN_GAPS.
10. T-13 / T-14 call `closeMigratedCash` at cut-over; T-37 only builds and tests it.

## 15. Open questions

All answered by the owner 2026-12-17 (suggestions taken):

1. **`loan_receipt.handover_id`**: **keep** the column, unused (always NULL); no change to `loan_receipt`.
2. **Shortfall settlement**: **next day's handover** only; one handover per agent per day (unique key unchanged).
3. **Refund of a reversed cash receipt after handover**: **shown, decided later**. Negative cash in hand is shown in
   red and blocks that agent's handover (`NOTHING_TO_HAND_OVER`) until receipts bring it above 0; refunds go to
   KNOWN_GAPS for a later ticket.
4. **Limit override**: **none**. Over the limit the receipt is refused; the agent takes UPI / bank transfer or hands
   cash over first.
5. **Agent declaration**: **kept, optional**; the branch may confirm with or without it.
