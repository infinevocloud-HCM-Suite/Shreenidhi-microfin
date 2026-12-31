# T-44 — Group processing fee and disbursement

| Field | Value |
|---|---|
| Status | APPROVED |
| Phase | F4 (`docs/order-of-work.md`, F. Group loans) |
| Loan type | Group; the fee ledger posting (rules 9a–9f) also changes **Business** |
| Branch | `feature/T-44-group-fee-disbursement` (from `develop`, **after T-43 is merged**) |
| PR | #… |
| Depends on | **T-43 (APPROVED, not merged)**; T-08, T-09, T-19, T-35, T-42, T-47, T-54 (MERGED). Questions P8, P9, S3, S4, S5 (decided for group by the owner, 2026-12-31) |
| Size | L (6 days; was M, 4 days, before the owner added the fee ledger posting on 2026-12-31) |
| Approved by / date | Owner, 2026-12-31 (exception: approved while T-43 is approved but not merged; the build gate below applies) |

> **Build gate.** Written against the *approved* T-43 spec, on the owner's word (2026-12-31), because T-43 is not
> built yet. Do not start `/build` until T-43 is merged and §14.1 has been checked against the merged code.

## 1. Requirement
After tele-verification (T-43) a member's loan application has two stages left:

1. **Processing fee (`FEE`)**: work out the fee and GST from the product, then record the payment or waive it.
2. **Disbursement (`DISBURSEMENT`)**: pay out the loan on the centre's meeting day. This creates the loan account and
   its schedule (daily, weekly, fortnightly or monthly, on meeting days) and posts the ledger entries.

For **both loan types**, a paid fee now reaches the ledger on the day it is paid. Until now it was posted only at
disbursement, so the fee of an application rejected in between never appeared in cash in hand, fee income or the
trial balance.

Staff can also reject a group application at either stage, so a member who drops out is not blocked from applying again.

Users: fee collectors (`pipeline.fee.act`), waivers (`pipeline.fee.waive`), term overriders (`loan.override_terms`),
disbursement officers (`pipeline.disbursement.act`). Reading needs `pipeline.application.view`.

Out of scope: application, documents and tele-verification (T-43); collection sheet (T-53); post-maturity penalty
(T-59); legacy copy (T-14); fee refunds; rejecting business applications at these stages (`KNOWN_GAPS` 77); disbursement proof file (T-54 gave the group table no such column).

## 2. Business rules
Dates are IST (`AppTime.today(clock)`). Money is `BigDecimal` scale 2 `HALF_UP`. Interest is flat on a 360-day basis
(T-09). Balances change only through `PostingService`. "Amount" below means `sanctioned_amount`, or
`requested_amount` when it is null.

**Common to both stages**
1. **Order of checks.** Lock the application → permission and scope (403) → stage and status (409) → `version`
   (`STALE_VERSION`, 409) → the rest. Bean validation (400) runs in the controller first.
2. **Scope of the acting user:** as T-43 rule 3. `ALL` any branch; `BRANCH` the user's branches; `OWN` the creator
   **or** the current agent of the application's centre. Waiving is also checked in the scope of `pipeline.fee.waive`.

**Processing fee (`FEE`)**
3. **State.** `current_stage = FEE`, `stage_status` `PENDING` or `SENT_BACK`, `status = IN_PROGRESS`
   (`STAGE_NOT_FEE`, 409). A fee already `PAID` or `WAIVED` → `FEE_ALREADY_SETTLED` (409).
4. **Percent.** The default is `product.processingFeePercent`. For a migrated row still `DUE`, the default is that
   row's own `fee_percent`. Any other value (0–100, 4 decimals) needs `loan.override_terms` (403) and stores
   `fee_percent_overridden_by`.
5. **Amounts.** `fee = amount × percent ÷ 100`; `gst = fee × product.feeGstPercent ÷ 100` (0 when null);
   `total = fee + gst`. `other_fee_amount` is not part of the total and stays 0 on new rows (§4 row 6).
6. **Pay.** `amountPaid` must equal `total` (`FEE_AMOUNT_MISMATCH`, 400). `paidOn` is required, not in the future
   (`INVALID_DATE`, 400) and within `product.backdateLimitDays` (`BACKDATE_EXCEEDED`, 400). `paymentMode` is an active
   `PAYMENT_MODE` code (`INVALID_PAYMENT_MODE`, 400). Saves `PAID` with `collected_by` = the acting user.
7. **Reference check at payment time.** For a non-cash mode with a reference, that mode and reference must not be used
   by another `PAID` fee or a live receipt of the same loan type (`REFERENCE_ALREADY_USED`, 409). Otherwise the clash
   would only appear at disbursement, when the fee can no longer be edited. Applies to business fees too.
8. **Waive.** Needs `pipeline.fee.waive` (403) and `remarks` of 5–500 characters (`REMARKS_REQUIRED`, 400). Saves
   `WAIVED`, `amount_paid = 0`, and no payment fields.
9. Pay and waive both call `StageEngine.complete(ref, "FEE", remarks)` → `DISBURSEMENT/PENDING`.

**Fee in the ledger (both loan types)**

9a. **Posted when paid.** Saving a fee as `PAID` with a total above 0 posts one journal entry in the same transaction,
    through `PostingService.postFeePayment`: type `FEE_RECEIPT`, `entry_date = paid_on`, `loan_id = NULL`,
    `source_table = 'processing_fee'`, `source_id` = the fee id.

    | Debit | Credit |
    |---|---|
    | `CASH_IN_HAND` (agent = `collected_by`) for cash, else `BANK`: total | `FEE_INCOME`: fee · `GST_PAYABLE`: GST |

9b. **Cash limit.** A cash fee now counts as the collector's cash in hand at once, so `CashLimitGuard` runs before it is
    saved (`CASH_LIMIT_EXCEEDED`, 409), as for receipts.
9c. **At disbursement**, when the fee has a `FEE_RECEIPT` entry: create the `PROCESSING_FEE` charge, its receipt and the
    allocation on the new loan, and link them, but post **no** `CHARGE` or `RECEIPT` journal entry. The money is already
    in the ledger. The receipt date is `paid_on`.
9d. **Business fees paid before this release** have no `FEE_RECEIPT` entry. They are posted at disbursement exactly as
    today (T-35 rule 9.6 and Q3). No backfill is needed.
9e. **Waived or zero fee:** nothing is posted. **Rejected application:** nothing is reversed; the fee stays as income.
9f. **Cash handover list.** The agent's list of the day follows the journal: it adds cash `FEE_RECEIPT` entries (shown as
    "Processing fee") and leaves out loan receipts that have no `RECEIPT` or `REVERSAL` entry of their own. Otherwise the
    list would not add up to the cash in hand, or a disbursed fee would appear twice. Match entries on both source
    names in use: `loan_receipt` and, for fee receipts posted at disbursement, `<schema>.loan_receipt`.

**Disbursement (`DISBURSEMENT`)**
10. **State.** `current_stage = DISBURSEMENT`, `stage_status` `PENDING` or `SENT_BACK`, `status` `IN_PROGRESS` or
    `APPROVED` (`STAGE_NOT_DISBURSEMENT`, 409). An existing `disbursement` or `loan_account` for the application →
    `ALREADY_DISBURSED` (409).
11. **Eligibility.** Member `ACTIVE` (`MEMBER_NOT_ACTIVE`, 409); centre `ACTIVE` (`CENTRE_NOT_ACTIVE`, 409); fee
    `PAID` or `WAIVED` (`PROCESSING_FEE_NOT_SETTLED`, 409). Minimum centre size and the active-loan limit were checked
    at apply and are not repeated.
12. **Amount.** Greater than 0. Above the amount → `DISBURSED_AMOUNT_EXCEEDS_SANCTIONED` (400), always. Below it needs
    `loan.override_terms` (403). The fee is never deducted from it and is not recalculated.
13. **Date.** Not in the future (`INVALID_DATE`, 400), not before `applied_on` (`DISBURSED_BEFORE_APPLIED`, 400), and
    within `product.backdateLimitDays` (`BACKDATE_EXCEEDED`, 400).
14. **Meeting day.** `disbursedOn` must fall on the centre's current `meeting_day` (`NOT_MEETING_DAY`, 400). Any day is
    allowed when the centre's `meeting_day` is `DAILY`, or when the loan's `repayment_frequency` is `DAILY` (legacy).
15. **First due date and monthly rule** (`GroupScheduleDates`, passed to the ledger):

    | Loan frequency | Centre meets on a weekday | Centre `DAILY` |
    |---|---|---|
    | `DAILY` | not sent; the generator starts the day after disbursement | same |
    | `WEEKLY` | next meeting day after disbursement, then every 7 days | `disbursedOn + 7 days`, then every 7 days |
    | `FORTNIGHTLY` | next meeting day after disbursement, then every 14 days | `disbursedOn + 14 days`, then every 14 days |
    | `MONTHLY` | next meeting day after disbursement, then the **same nth weekday** of each following month | `disbursedOn + 1 month`, then the same date each month |

    "Next meeting day" is strictly after `disbursedOn`, so a loan paid out on meeting day has its first instalment one
    week later (legacy; confirmed by the owner).
16. **Nth weekday.** `n = (day of first due date − 1) ÷ 7 + 1`. For `n` 1–4, use that weekday's nth occurrence in each
    month. For `n = 5`, use the **last** occurrence in each month. The schedule has **exactly `tenureMonths`** rows: the
    generator stops there even if one more date would fit before the end date.
17. Non-daily due dates do not move for Sundays or holidays (S2, T-09 rule 5). `skipSundays` and `skipHolidays` apply to
    `DAILY` loans only.
18. **One transaction.** `PostingService.postDisbursement` with `LoanType.GROUP` creates `loan_account` (borrower = the
    member), instalments, the `DISBURSEMENT` journal entry and, for a paid fee above 0, the charge and receipt of rule
    9c. Then link `charge_id` and `receipt_id` on the fee, save `sn_group.disbursement`, and call
    `StageEngine.complete(ref, "DISBURSEMENT", remarks)` → `DISBURSED/DONE`. Any failure rolls back all of it.
19. A group fee paid in this app always has its `FEE_RECEIPT` entry, so rule 9d never applies to group loans.
20. **Migrated paid fees are not posted.** When the fee row has `migrated_from` set and is `PAID`, no charge or receipt
    is created and the links stay null. T-14 treats fees of migrated loans the same way, and such rows may lack a
    payment mode.
21. **No agent is picked.** Collection follows the centre's current agent (`GroupLoanOwnership`). A centre without an
    agent does not block disbursement; the screen shows a warning.

**Reject and send back**
22. **Reject at `FEE`** needs `pipeline.fee.act`; **reject at `DISBURSEMENT`** needs `pipeline.disbursement.act`. Both
    need `remarks` of 5–500 characters (`REMARKS_REQUIRED`, 400) and call `StageEngine.reject` → `FAILED/REJECTED`.
    The member can then apply again. The fee is kept, not refunded (owner, 2026-12-31): the row stays `PAID` and its ledger entry stands. The fee
    details stay visible on the rejected application.
23. **Send back from `FEE`** stays on the generic endpoint (to `APPLY`, `DOCUMENTS` or `TELE_VERIFICATION`).
    **Send back from `DISBURSEMENT` is refused** (`USE_STAGE_ENDPOINT`). The barrier allows only `FEE` as a target,
    where the fee is already settled, so the application would be stuck.

**Example.** ₹30,000, 1.5% a month flat, 12 months, centre meets on Tuesday, disbursed Tue 2026-12-08. Interest
₹5,400; total ₹35,400; fee at 3% = ₹900.
- Fee paid in cash: debit `CASH_IN_HAND` ₹900, credit `FEE_INCOME` ₹900, on the day it is paid.
- Monthly: 12 × ₹2,950.00 on the 3rd Tuesday: 2026-12-15, 2027-01-19, 2027-02-16, … 2027-11-16.
- Weekly: 52 rows from 2026-12-15 to 2027-12-07; 51 × ₹680.77 and a last row of ₹680.73.

## 3. Legacy behaviour (reference)
Legacy group code is **untested**. Backend paths are under `be-gl/src/main/java/sreenidhi/microfinanceSystem/`.
Frontend paths are under `fe-gl/src/GroupLoanComponents/Admin/Member-Loan-Applications/`.

| # | Rule as the legacy app does it | Legacy code (`file:line`) | Kept? |
|---|---|---|---|
| 1 | Fee % comes from Loan Settings; only a group admin may set another (0–100) | `serviceimpl/groupLoans/MemberLoanServiceImpl.java:126-140` | Yes, by permission, at the `FEE` stage (rule 4) |
| 2 | Fee = loan amount × % ÷ 100, created `DUE` after tele-verification | `serviceimpl/groupLoans/LoanProcessingFeeServiceImpl.java:38-71` | Yes; row saved when settled (rule 5) |
| 3 | Any received amount is accepted and marked `PAID`, dated today | `LoanProcessingFeeServiceImpl.java:77-104` | Changed (rule 6) |
| 4 | Disbursement only on the centre's collection day, unless the loan or the centre is `DAILY` | `serviceimpl/groupLoans/LoanDisbursementServiceImpl.java:60-79` | Yes (rule 14) |
| 5 | One disbursement per loan, always dated today | `LoanDisbursementServiceImpl.java:81-89` | One: yes. Date: changed (rule 13) |
| 6 | The screen requires disbursed amount = loan amount; the server does not check | `MemberLoanDisbursement/ViewLoanDisbursementModal.jsx:61-66`; `LoanDisbursementServiceImpl.java:93` | Yes, on the server (rule 12) |
| 7 | First due: disbursement + 1 day (`DAILY`), else the next collection day strictly after disbursement | `serviceimpl/groupLoans/LoanEmiServiceImpl.java:83-87, 149-159` | Yes (rule 15) |
| 8 | Next dates +1 day, +1 week or +1 month, up to disbursement + tenure | `LoanEmiServiceImpl.java:89-106` | Monthly changed (rule 16) |
| 9 | Every row = total ÷ count; the rounding difference is lost | `LoanEmiServiceImpl.java:113-146` | Changed by T-09 (last row carries it) |
| 10 | Disbursed → loan `ACTIVE`, stage `DISBURSED` | `LoanDisbursementServiceImpl.java:105-108` | Yes (rule 18) |
| 11 | A miscellaneous fee % is captured at apply and never collected | `ApplyMemberLoan/ApplyNewLoanModal.jsx:256-257, 607-612`; `mapper/groupLoans/MemberLoanMapper.java:24` | No (§4 row 6) |

## 4. Differs from legacy
| # | Legacy | New | Why (issue / decision) |
|---|---|---|---|
| 1 | Monthly dates drift off the meeting day | Same nth weekday every month | S4, owner 2026-12-31 |
| 2 | Disbursement always dated today | A past meeting day within the product's limit | S5, owner 2026-12-31 |
| 3 | No GST; any fee amount accepted; no waive | GST from the product; exact amount; waive by permission | P8, owner 2026-12-31 |
| 4 | Server accepts any disbursed amount | Never above sanctioned; below only with permission | P9, owner 2026-12-31 |
| 5 | A weekly or monthly loan in a `DAILY` centre never finds a first due date (the weekday is null, `LoanEmiServiceImpl.java:77-87, 155`) | Dates counted from disbursement (rule 15) | Legacy defect |
| 6 | Miscellaneous fee % shown but never charged | Not offered; `other_fee_amount` stays 0 | It has no effect in legacy; §14.4 |
| 7 | Fee and disbursement are loose rows with no ledger | Fee posted when paid; charge, receipt and disbursement entries | `CLAUDE.md` rule 7; owner 2026-12-31 |
| 8 | `FORTNIGHTLY` does not exist | Supported when the product allows it (`GL-STD` does not) | T-32, T-09 |

**Differs from T-35 (business, merged):** the fee is posted when paid, not at disbursement (T-35 A1 and Q3); the cash
limit applies to fees (T-35 A1a skipped it); a used payment reference is refused at payment.

## 5. Database
One small migration: a new journal entry type. No new table or column.

| Schema.table | New/Changed | Columns / notes |
|---|---|---|
| `sn_group.processing_fee` | Existing (`V26`) | written by this ticket; one row per application (`uk_grp_fee_app`) |
| `sn_group.disbursement` | Existing (`V26`) | written by this ticket; unique `application_id` and `loan_id`; no proof file or agent column |
| `sn_group.loan_account`, `loan_installment`, `loan_charge`, `loan_receipt`, `loan_allocation`, `journal_entry`, `journal_line` | Existing (`V2`, `V12`) | written only by `PostingService` / `JournalService` |
| `sn_business.journal_entry`, `sn_group.journal_entry` | Changed (`CHECK`) | `entry_type` also allows `FEE_RECEIPT`; `loan_id` is already nullable (`V21`) |
| `sn_group.member_loan_application` | Existing (`V26`) | stage columns written only by `GroupStageSubjectPort` |

```sql
-- backend/src/main/resources/db/migration/V41__T-44_fee_receipt_journal_type.sql
-- Next free number at build time: V40 is free on 2026-12-31 but T-43 is expected to take it. Re-check before the PR.
-- T-44: processing fees are posted when paid, before a loan exists (loan_id NULL, as HANDOVER).
ALTER TABLE sn_business.journal_entry
    DROP CHECK ck_journal_entry_type,
    ADD CONSTRAINT ck_journal_entry_type CHECK (entry_type IN
        ('RECEIPT','DISBURSEMENT','CHARGE','WAIVER','REBATE','REVERSAL','WRITE_OFF','HANDOVER','FEE_RECEIPT'));

ALTER TABLE sn_group.journal_entry
    DROP CHECK ck_journal_entry_type,
    ADD CONSTRAINT ck_journal_entry_type CHECK (entry_type IN
        ('RECEIPT','DISBURSEMENT','CHARGE','WAIVER','REBATE','REVERSAL','WRITE_OFF','HANDOVER','FEE_RECEIPT'));
```
`uk_journal_entry_source` (source table, source id, type) stops a fee from being posted twice.

The nth-weekday rule is not stored: the due dates are fixed in `loan_installment` when the loan is created.

Action seeds: none. `pipeline.fee.act`, `pipeline.disbursement.act` (`V4`), `pipeline.fee.waive`,
`loan.override_terms` (`V28`) and `pipeline.application.view` are loan type `BOTH`. The first four are seeded to
`ADMIN`; other roles get them on the Roles screen (T-24).

Setting to check before go-live: `GL-STD` is seeded with `backdate_limit_days = 0` (`V5`). Back-dating is therefore
**off** until an admin raises it in Loan Settings; 7 days reaches the previous weekly meeting. The same limit governs
back-dated receipts.

Data from legacy: N/A — `T-14` (merged) already copies `loan_processing_fee` and `loan_disbursement`. This ticket's
code must accept those rows (rules 4 and 20). Migration replay keeps today's monthly dates, because the new anchor
defaults to `SAME_DATE`.

## 6. Domain / DTOs
| Class | Package | New/Changed | Fields |
|---|---|---|---|
| `GroupProcessingFee`, `GroupProcessingFeeRepository` | `group.applications.domain` | New | maps `processing_fee`; `@Version`; `findByApplicationId`; exists-query for rule 7 |
| `GroupFeeStatus` | same | New | `DUE`, `PAID`, `WAIVED` |
| `GroupDisbursement`, `GroupDisbursementRepository` | same | New | maps `disbursement`; `findByApplicationId`, `existsByApplicationId` |
| `GroupProcessingFeeService`, `GroupDisbursementService` | `group.applications` | New | §8 |
| `GroupScheduleDates` | `group.applications` | New | pure: `isAllowedDay(meetingDay, frequency, date)`, `firstDueDate(meetingDay, frequency, disbursedOn)`, `monthlyAnchor(meetingDay)` |
| `GroupStageActionController` | `group.applications.api` | New | the six endpoints of §7 |
| `GroupFeeActionRequest` | same | New | `version`, `action` (`PAY`, `WAIVE`), `feePercent`, `amountPaid`, `paidOn`, `paymentMode` (≤ 30), `paymentReference` (≤ 50), `remarks` (≤ 500) |
| `GroupFeeView` | same | New | `applicationId`, `version`, `sanctionedAmount`, `defaultFeePercent`, `feePercent`, `feeAmount`, `gstPercent`, `gstAmount`, `totalDue`, `status`, `amountPaid`, `paidOn`, `paymentMode`, `paymentReference`, `collectedBy`, `remarks`, `today`, `earliestDate` |
| `GroupDisbursementRequest` | same | New | `version`, `disbursedAmount`, `disbursedOn`, `mode` (≤ 30), `reference` (≤ 80), `remarks` (≤ 500) |
| `GroupDisbursementView` | same | New | `applicationId`, `version`, `sanctionedAmount`, `feeStatus`, `meetingDay`, `anyDayAllowed`, `today`, `earliestDate`, `allowedDates[]: {date, firstDueDate}` (newest first, at most 31), `agentUserId`, `agentName`, `disbursed`, `loanId`, `loanNumber`, `disbursedAmount`, `disbursedOn`, `mode`, `reference`, `remarks`, `disbursedBy` |
| `GroupDisbursementResponse` | same | New | `applicationId`, `loanId`, `loanNumber`, `disbursedAmount`, `disbursedOn`, `firstDueDate`, `instalmentCount`, `instalmentAmount`, `currentStage`, `stageStatus`, `status` |
| `GroupStageRejectRequest` | same | New | `version`, `remarks` |
| `GroupStageSubjectPort` | `group.applications` | Changed | `allowsGenericCommands` false for `DISBURSEMENT` (every kind) and for `REJECT` at `FEE` |
| `MonthlyAnchor` | `ledger.schedule` | New | `SAME_DATE`, `NTH_WEEKDAY` |
| `ScheduleRequest` | `ledger.schedule` | Changed | + `monthlyAnchor`; keep an 11-argument constructor that defaults to `SAME_DATE`, so existing callers do not change |
| `ScheduleGenerator` | `ledger.schedule` | Changed | `MONTHLY` with `NTH_WEEKDAY` follows rule 16; every other path unchanged |
| `DisbursementCommand` | `ledger.posting` | Changed | + `firstDueDate`, `monthlyAnchor`; keep a constructor without them (null, `SAME_DATE`) for the business caller |
| `DisbursementPosted` | `ledger.posting` | Changed | + `firstDueDate`, `instalmentCount`, `instalmentAmount` |
| `PostingService` | `ledger.posting` | Changed | `postDisbursement` passes the two new fields (today it passes a null `firstDueDate`, so every non-daily loan fails with `FIRST_DUE_INVALID`); new `assertReferenceFree(loanType, mode, reference)` over `ReferenceResolver` |
| `JournalEntryType` | `ledger.domain` | Changed | + `FEE_RECEIPT` |
| `JournalService` | `ledger.journal` | Changed | `loanId` may be null for `HANDOVER` and `FEE_RECEIPT` only |
| `PostingRules` | `ledger.journal` | Changed | + `feePaymentLines(fee, gst, mode, collectedBy)` (rule 9a) |
| `FeePaymentCommand` | `ledger.posting` | New | `loanType`, `feeId`, `applicationNumber` (for the description), `feeAmount`, `gstAmount`, `paidOn`, `mode`, `reference`, `collectedBy` |
| `PostingService.postFeePayment` | `ledger.posting` | New | `MANDATORY` transaction; cash limit, reference check, journal entry |
| `DisbursementCommand.FeePosting` | `ledger.posting` | Changed | + `feeId`; `postDisbursementFee` looks up the `FEE_RECEIPT` entry by it and follows rule 9c or 9d |
| `ProcessingFeeService`, `DisbursementService` | `business.applications` | Changed | call `postFeePayment` on pay; pass `feeId`; receipt date = `paid_on` when already posted |
| `CashHandoverSupport`, `CashReceiptItem` | `ledger.handover` | Changed | rule 9f; `CashReceiptItem` + `kind` (`RECEIPT`, `FEE`); `receiptId`, `receiptNumber` null for `FEE` |
| `ProcessingFeeCalculator` | `business.applications` → `core.products` | Moved | no logic change; `group` cannot import `business`. Its test moves with it |

## 7. Endpoints
| Method | Path | Action (`hasAuthority`) | Request | Response | Errors |
|---|---|---|---|---|---|
| `GET` | `/api/group/applications/{id}/fee` | `pipeline.application.view` | — | `GroupFeeView` | 403, 404 |
| `POST` | `/api/group/applications/{id}/fee` | `pipeline.fee.act` (service: + `loan.override_terms`, `pipeline.fee.waive`) | `GroupFeeActionRequest` | `GroupFeeView` | 400, 403, 404, 409 |
| `POST` | `/api/group/applications/{id}/fee/reject` | `pipeline.fee.act` | `GroupStageRejectRequest` | `GroupApplicationDetail` (T-43) | 400, 403, 404, 409 |
| `GET` | `/api/group/applications/{id}/disbursement` | `pipeline.application.view` | — | `GroupDisbursementView` | 403, 404 |
| `POST` | `/api/group/applications/{id}/disbursement` | `pipeline.disbursement.act` (service: + `loan.override_terms`) | `GroupDisbursementRequest` | `GroupDisbursementResponse` | 400, 403, 404, 409 |
| `POST` | `/api/group/applications/{id}/disbursement/reject` | `pipeline.disbursement.act` | `GroupStageRejectRequest` | `GroupApplicationDetail` (T-43) | 400, 403, 404, 409 |

Changed: `POST /api/business/applications/{id}/fee` can also answer 409 `CASH_LIMIT_EXCEEDED` or
`REFERENCE_ALREADY_USED`.

Acting user comes from `CurrentUsers.require()`, never from the payload. Reads of an out-of-scope row answer 404 (as
T-43); writes answer 403.

## 8. Service logic
1. **`GroupProcessingFeeService.get`**: load in view scope (T-43 `loadInViewScope`). Return the saved row if settled,
   else a preview (rules 4–5). A read never saves a row.
2. **`GroupProcessingFeeService.act`** (`@Transactional`): `findByIdForUpdate` → rules 1–3 → percent and amounts (4, 5)
   → pay (6, 7) or waive (8) → `saveAndFlush` → `PostingService.postFeePayment` when paid and above 0 (9a, 9b) →
   `StageEngine.complete` → `audit_log` on `sn_group.processing_fee`
   (`INSERT`, or `UPDATE` for a migrated `DUE` row).
3. **`GroupDisbursementService.get`**: load in view scope. `allowedDates` = the dates from `today` back to
   `earliestDate` that pass rule 14, with `earliestDate` = the later of `applied_on` and `today − backdateLimitDays`.
   Agent from `CentreReadService.currentAgentId`, name from `StaffReadService`.
4. **`GroupDisbursementService.disburse`** (`@Transactional`): `findByIdForUpdate` → rules 1, 10 → fee and eligibility
   (11) → amount (12) → date (13, 14) → mode → first due date and anchor (15) → fee posting, or none (18–20) →
   `PostingService.postDisbursement` → link the fee → save `GroupDisbursement` → `StageEngine.complete` → `audit_log`
   `INSERT` on `sn_group.disbursement`. The calendar is built from the branch's state, as in `DisbursementService`.
5. **Reject** (both services): lock → scope → stage state → `version` → remarks →
   `StageEngine.reject(ref, stage, remarks, CommandOrigin.STAGE_SERVICE)`. The engine writes the history and audit rows.
6. **Business `ProcessingFeeService.act`**: the same `postFeePayment` call after `saveAndFlush`, before
   `StageEngine.complete`. Nothing else in the business flow changes.
7. **`ScheduleGenerator`**, `NTH_WEEKDAY`: from `first`, take its weekday and `n`; for `k = 0 … tenureMonths − 1` use
   `TemporalAdjusters.dayOfWeekInMonth(n, weekday)` in month `first + k`, or `lastInMonth(weekday)` when `n = 5`. The
   first-due check, amounts and rounding stay as they are.

## 9. Screens
| Item | Detail |
|---|---|
| Screen | `frontend/src/features/group/pipeline/`: new `GroupFeeStageForm.tsx` and `GroupDisbursementStageForm.tsx`, shown in T-43's detail drawer; `groupPipelineApi.ts` and `types.ts` extended |
| Route + required action | `/app/pipeline` (`pipeline.application.view`), unchanged |
| Menu entry | `loan-pipeline`, unchanged |
| Texts | English and Kannada: `pipeline.json` (prefix `group.`; shared `fee.*` and `disbursement.*` keys may be reused) and `errors.json` for every new error code |
| Replaces legacy screens | `fe-gl` `LoanProcessingFeePage` / `ViewProcessingFeeModal`, `LoanDisbursementPage` / `ViewLoanDisbursementModal` |

- **Fee tab:** amount, %, fee, GST, total. Pay or Waive (Waive needs `pipeline.fee.waive`). The % can be edited only
  with `loan.override_terms`; the total then updates on screen and the server recalculates it. Buttons: Record payment
  or Waive, Send back, Reject.
- **Disbursement tab:** amount (editable only with `loan.override_terms`), fee status, meeting day, collecting agent
  (warning when there is none), mode, reference, remarks. The date is a list of `allowedDates`, or a date field when
  `anyDayAllowed`. The first due date is shown for the chosen date. When no date is allowed: "Next disbursement is on
  the centre's meeting day ({{day}})" and the button is disabled. Buttons: Disburse, Reject.
- **Reject** opens a remarks dialog. If the fee is `PAID`, it warns that the ₹ amount collected is kept, not refunded.
- After disbursement, the tab shows the details and a link to `/app/loans/{loanId}`.
- Dates come from `today` and `earliestDate` in the response, never from the browser clock.
- A 409 shows the drawer's reload message, except `CASH_LIMIT_EXCEEDED` and `REFERENCE_ALREADY_USED`, which show their
  own text on the form. The business `FeeStageForm.tsx` gets the same fix, because it treats every 409 as "reload".
- **Cash handover** (`MyCashCard.tsx`, `HandoverDetailDrawer.tsx`): `FEE` rows show "Processing fee".
- **Auditor export** (`AuditorExportPage.tsx`): `FEE_RECEIPT` added to the entry-type filter.
- A rejected application still shows its fee details, read-only.

## 10. Edge cases
- The centre's meeting day changes after the application → the current day decides disbursement and due dates. Loans
  already disbursed keep their schedule.
- Two people disburse at once → row lock; the second gets a 409. `uk_grp_disb_app` and `uk_loan_account_application`
  back this up.
- Back-date limit 0 and today is not the meeting day → `allowedDates` is empty.
- Fee total of 0 (0%, or waived) → no charge or receipt at disbursement.
- Fee paid in cash, handed over to the branch, then the application is rejected → cash and income are both right; nothing
  more to do.
- Business fee paid before the release, disbursed after it → posted once, at disbursement (rule 9d).
- Lower amount disbursed → the schedule uses the lower amount; the fee stays as settled.
- First due date is a 5th weekday (for example Tue 2026-12-29) → last Tuesday of each month: 2027-01-26, 2027-02-23, …
- Payment mode deactivated between fee and disbursement → `PostingService` answers `MODE_INVALID` and nothing is saved.
- Member deactivated or centre closed after the fee → disbursement refused; the application can still be rejected.
- Sent back from `FEE` and resubmitted with another amount → the fee is calculated from the new amount.

## 11. Tests
**Backend unit**
| ID | Class/method | Given / When / Then |
|---|---|---|
| U1 | `ScheduleGeneratorTest` (nth weekday) | the monthly example of §2: 12 dates and amounts exactly as listed; first due 2026-12-29 → last-Tuesday dates; row count = tenure for every start day of 2026–2031 and tenures 1–36 |
| U2 | `ScheduleGeneratorTest` (existing) | passes unchanged (`SAME_DATE` default) |
| U3 | `GroupScheduleDatesTest` | each cell of rule 15; rule 14 for weekday centre, `DAILY` centre and `DAILY` loan; Saturday and Sunday centres |
| U4 | `GroupProcessingFeeServiceTest` | one test per refusal in rules 3–8; migrated `DUE` row keeps its %; override stores the user; happy pay and waive call `complete` once |
| U5 | `GroupDisbursementServiceTest` | one test per refusal in rules 10–14; the command carries `firstDueDate`, anchor and fee; fee posting is null when waived, zero or migrated |
| U6 | `GroupStageSubjectPortTest` | generic commands: `REJECT` at `FEE` false, `SEND_BACK` at `FEE` true, both at `DISBURSEMENT` false (updates T-43 U5) |
| U7 | `ProcessingFeeCalculatorTest` | moved, unchanged |
| U8 | `PostingRulesFeeTest`, `JournalServiceTest` | `feePaymentLines` balances for cash and bank, with and without GST; null loan accepted for `FEE_RECEIPT`, still refused for `RECEIPT` |

**Backend integration (Testcontainers)**, `GroupFeeDisbursementIntegrationTest`, fixed clock Tue 2026-12-08
| ID | Call | User/action | Expected |
|---|---|---|---|
| I1 | all six endpoints | user without the action | 403 each |
| I2 | `POST /fee` `PAY` ₹900 | `pipeline.fee.act` | 200; row `PAID`; stage `DISBURSEMENT/PENDING`; one `FEE_RECEIPT` entry (cash 900 / fee income 900, no loan); collector's cash in hand +₹900 |
| I3 | `POST /fee`: wrong amount; other % without override; `WAIVE` without permission | `pipeline.fee.act` | 400; 403; 403 |
| I4 | `POST /fee` with a UPI reference used by another member's fee | `pipeline.fee.act` | 409 `REFERENCE_ALREADY_USED` |
| I5 | `POST /disbursement`, monthly, paid fee, Tuesday centre | `pipeline.disbursement.act` | 200; loan `ACTIVE`, 12 rows with the §2 dates; the loan has only a `DISBURSEMENT` entry; charge, receipt and fee links set; cash in hand unchanged by the disbursement; stage `DISBURSED/DONE`; trial balance is zero |
| I6 | as I5, weekly | same | 52 rows, last ₹680.73, `end_date` 2027-12-08 |
| I7 | as I5, daily loan in a Monday centre | same | 200 on a Tuesday; 365 rows from 2026-12-09 |
| I8 | `disbursedOn` Mon 2026-12-07 (Tuesday centre, limit 7); Tue 2026-12-01 with limit 7, then with limit 0 | same | 400 `NOT_MEETING_DAY`; 200; 400 `BACKDATE_EXCEEDED` |
| I9 | lower amount without override; higher amount with override; second disbursement; stale version | various | 403; 400; 409; 409 |
| I10 | migrated `PAID` fee with no payment mode | same | 200; no charge or receipt; links null |
| I11 | reject at `FEE`; reject at `DISBURSEMENT` with a paid fee; then a new application | both act permissions | 200 `REJECTED`; the new application is accepted; fee row still `PAID`, its `FEE_RECEIPT` entry stands, fee income still ₹900 |
| I12 | generic send-back and reject at `DISBURSEMENT`; generic send-back at `FEE` | act permissions | 400 `USE_STAGE_ENDPOINT` twice; 200 |
| I13 | `OWN` scope: agent of the centre who did not create the application; agent of another centre | `OWN` fee and disbursement | 200; 403 |
| I14 | failure after posting (stub `StageEngine.complete` to throw) | — | no loan, instalment, journal or disbursement row left |

| I15 | cash fee above `cash.limit_per_agent` (business and group) | fee act | 409 `CASH_LIMIT_EXCEEDED`; nothing saved |
| I16 | business: pay fee with 18% GST, then disburse | existing business users | `FEE_RECEIPT` credits income and GST at payment; at disbursement no `CHARGE`/`RECEIPT` entry; trial balance is zero |
| I17 | business: `PAID` fee row without an entry, then disburse | same | `DISBURSEMENT`, `CHARGE`, `RECEIPT` entries, as today |
| I18 | cash handover list on the payment day, before and after disbursement | collector | the fee is listed once each time; the list adds up to the cash received |

`BusinessFeeShopDisbursementIntegrationTest` changes where it expects `CHARGE` and `RECEIPT` entries for a fee paid through
the endpoint (lines 532 and 833–838). `GroupLoanMigrationIntegrationTest` and `CashHandoverIntegrationTest` must pass
unchanged.

**Playwright (`frontend/e2e/T-44-group-fee-disbursement.spec.ts`, mocked API as T-43)**
| ID | User | Steps | Expected |
|---|---|---|---|
| P1 | fee collector | Fee tab, pay in cash | request as specified; moves to the Disbursement tab; no Waive option, % read-only |
| P2 | admin | change the %, then waive with 3-character and with valid remarks | total updates; field error; then the waive request is sent |
| P3 | disbursement officer | Disbursement tab, pick the previous meeting day | only allowed dates are listed; first due date shown; loan link after disbursing |
| P4 | disbursement officer | `allowedDates` empty | message with the meeting day; button disabled |
| P5 | disbursement officer | Reject with a paid fee | warning with the amount; reject request sent |
| P6 | any | switch to Kannada | both forms show Kannada, no raw keys |
| P7 | business and group fee collector | pay, mocked 409 `CASH_LIMIT_EXCEEDED` | the limit message shows on the form, not the reload message |

**Manual:** N/A — all flows are automated.

## 12. Rollback
Code: revert the PR. DB: the wider `CHECK` can stay; it does no harm. Do **not** narrow it while `FEE_RECEIPT` rows exist.
Data impact: group loans disbursed meanwhile stay in `sn_group` and remain usable. **Fees paid but not yet disbursed at
the moment of the revert would be posted a second time at disbursement by the old code**, so disburse or list them first.

## 13. Docs to update (docs-sync)
- [ ] `docs/base/database.md` (who writes `processing_fee` and `disbursement`)  - [ ] `docs/base/api.md` (six endpoints)
- [ ] `docs/base/screens.md` (group Fee and Disbursement tabs)  - [ ] `docs/base/features.md` (G4, G5, G6)
- [ ] `docs/architecture.md` (monthly nth-weekday rule in the schedule generator)
- [ ] `docs/architecture.md` §6a and the T-35 spec note: fees are posted when paid (`FEE_RECEIPT`)
- [ ] `docs/KNOWN_GAPS.md` (12: fee kept, not refunded, and now in the ledger)

## 14. Assumptions
1. **T-43 delivers what its spec says**, and this ticket uses: `GroupApplication` and `findByIdForUpdate`,
   `GroupApplicationQueryService.loadInViewScope`, `GroupStageSubjectPort`, `MemberReadService.canApply`,
   `GroupApplicationDetail`, the detail drawer and `groupPipelineApi.ts`. Check these names after the merge.
   In particular, `StageEngine` refuses an `OWN` user unless `StageState.assignedUserId` is that user, so T-43's port
   must return the acting user when they are the centre's agent. Returning only the creator breaks T-43 rule 3 and I13.
2. A `DAILY` loan can be disbursed on any day even in a centre with a weekly meeting. This is the legacy exception; the
   owner's answer to S3 was "as in legacy".
3. Fortnightly loans also start at the next meeting day, like weekly ones. Legacy has no fortnightly loans.
4. The legacy miscellaneous fee is dropped, because legacy never charged it.
5. `DISBURSED_BEFORE_APPLIED` is a new sanity check; neither legacy nor T-35 has it.
6. A fee is income on the day it is paid, even though the loan may never be disbursed, because it is not refunded.
   Confirm this and the GST timing with your accountant before go-live.
7. A processing-fee receipt cannot be reversed. This is already so today (`ReversalPostingService` looks for a
   `loan_receipt` entry that fee receipts do not have) and stays so.
8. The EMI calculator (T-09) keeps same-date months. Its monthly amounts match; its dates can differ by a few days.

## 15. Open questions
None. Decided by the owner on 2026-12-31:
- S3 (rule 14), S4 (rule 16), S5 (rule 13), P8 (rules 4–8), P9 (rule 12).
- First monthly instalment at the next meeting, one week after payout, as legacy (rule 15).
- An application can be rejected after the fee is paid; the fee is kept (rule 22).
- Fees are posted to the ledger on the day they are paid, for both loan types, inside this ticket (rules 9a–9f).
