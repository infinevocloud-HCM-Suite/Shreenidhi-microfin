# T-44 — Group processing fee and disbursement on meeting day; schedule by frequency

| Field | Value |
|---|---|
| Status | APPROVED |
| Phase | F4 (`docs/order-of-work.md`, F. Group loans) |
| Loan type | Group |
| Branch | `feature/T-44-group-fee-disbursement` (stacked on `feature/T-43-group-application`) |
| PR | #… |
| Depends on | `T-43` (APPROVED on `feature/T-43-group-application`; stacked per owner Q5), `T-42` (MERGED #132), `T-47` (MERGED #28), `T-54` (MERGED #100), `T-35` (MERGED #111), `T-09` (MERGED #45), `T-08` (MERGED #50), `T-19` (MERGED) |
| Approved by / date | Owner (confirmed via mail), 2026-12-30 |

> **Schema-first (`T-54`, MERGED #100).** Both group stage tables (`sn_group.processing_fee`, `sn_group.disbursement`)
> and the group ledger tables (`sn_group.loan_account`, `sn_group.loan_installment`, `sn_group.loan_charge`,
> `sn_group.loan_receipt`, `sn_group.loan_allocation`, `sn_group.journal_entry`, `sn_group.journal_line`) already
> exist from `V2__T-07` and `V26__T-54`. All action codes (`pipeline.fee.act`, `pipeline.fee.waive`,
> `pipeline.disbursement.act`, `loan.override_terms` with `loan_type = 'BOTH'`), `GROUP` rows in `sn_core.stage`
> (`FEE`, `DISBURSEMENT`, `send_back_barrier = 1`), and ledger account `2200 GST_PAYABLE` already exist (`V4`, `V28`).
> `V38__T-43` widens `sn_core.menu_item` `loan-pipeline` to `BOTH`. No new Flyway migration is needed.

## 1. Requirement
After tele-verification completes (`T-43`), a group member loan application sits at `FEE` (`IN_PROGRESS / PENDING`).
Group-loan staff need the final two pipeline stages — plus the `FEE` and `DISBURSEMENT` forms inside `/app/pipeline`
(`GroupApplicationDetailDrawer`) — to turn an approved member application into an active group loan:

1. **Processing fee (`FEE`)**: Preview and record processing fee (plus optional `otherFeeAmount` and GST from the
   product), allow an authorised caller to override fee % or waive the fee, and advance `FEE → DISBURSEMENT`.
2. **Disbursement (`DISBURSEMENT`)**: Record loan disbursement (`disbursedAmount`, `disbursedOn`, `mode`, `reference`,
   `remarks`), compute the first instalment due date from the centre's `meeting_day` and application `repayment_frequency`,
   create `sn_group.loan_account` and its `sn_group.loan_installment` schedule (`T-09` flat 360-day basis), post the
   disbursement and any paid fee charge/receipt journal entries (`T-08` single write path), and complete `DISBURSEMENT → DISBURSED / DONE`.

Users: fee collectors (`pipeline.fee.act`), fee-waive approvers (`pipeline.fee.waive`), term-override approvers
(`loan.override_terms`), disbursement officers (`pipeline.disbursement.act`), and pipeline viewers
(`pipeline.application.view`).

Out of scope: group application, document verification, and tele-verification (`T-43`); group centre collection
sheet (`T-53`); legacy group loan migration (`T-14`).

## 2. Business rules
Dates IST (`AppTime.today(clock)`); acting user from `CurrentUsers.require()`; money in `BigDecimal` scale 2
(`HALF_UP`); interest on a 360-day year (`ScheduleService` / `InterestCalculator`); balances change only via the ledger.
Module boundary: `group` never imports `business` (`ArchitectureTest`).

**Processing fee (stage `FEE`)**
1. **Permission, scope, state, version.** Caller must hold `pipeline.fee.act` and pass `GROUP` pipeline scope
   (`ScopeFilter.assertBranch(app.branchId)`, and under `OWN` scope `app.createdBy == userId ||
   CentreReadService.activeCentreIdsForAgent(userId).contains(app.centreId)` as `T-43` rule 16) before any state
   or version check (`403` before `409`). Allowed only when `status == IN_PROGRESS`, `currentStage == 'FEE'`,
   `stageStatus IN ('PENDING', 'SENT_BACK')`, and `request.version == app.version` (else `409 INVALID_STAGE` /
   `STALE_VERSION`).
2. **Fee, GST, and other fee calculation.**
   - `sanctioned = app.sanctionedAmount != null ? app.sanctionedAmount : app.requestedAmount`.
   - Default `feePercent = product.processingFeePercent()`. Non-default `feePercent` (bounds `0.0000`–`100.0000`)
     requires `loan.override_terms` (`403 FORBIDDEN`) and sets `fee_percent_overridden_by = CurrentUser.userId()`.
   - `feeAmount = Money.scale(sanctioned * feePercent / 100)`.
   - `gstPercent = product.feeGstPercent()` (nullable → `0`); `gstAmount = Money.scale(feeAmount * gstPercent / 100)`.
   - `otherFeeAmount`: optional in request (`>= 0.00`, scale 2, `HALF_UP`, defaults to `0.00`); negative → `400`.
     Non-zero `otherFeeAmount` requires `loan.override_terms` (`403 FORBIDDEN`) — see §15 Q1.
   - `totalDue = Money.scale(feeAmount + gstAmount + otherFeeAmount)`.
3. **Pay vs Waive.**
   - `action = PAY`: `paymentMode` required and active in `PAYMENT_MODE` lookup (`PaymentMode`); `paidOn` required
     and `<= today` within `product.backdateLimitDays` (else `400 BACKDATE_EXCEEDED` / `INVALID_DATE`); `amountPaid`
     required and must equal `totalDue` (`400 FEE_AMOUNT_MISMATCH`). Saves `sn_group.processing_fee` (`status = 'PAID'`,
     `collected_by = CurrentUser.userId()`) and calls `StageEngine.complete(StageRef(GROUP, id), "FEE", remarks)`
     → `DISBURSEMENT / PENDING` (group pipeline has no `SHOP_VERIFICATION` stage).
   - `action = WAIVE`: requires `pipeline.fee.waive` (`403 FORBIDDEN`) and `remarks` (5–500 chars); sets
     `status = 'WAIVED'`, `amount_paid = 0.00`, `other_fee_amount = 0.00`, `paid_on = null`, `payment_mode = null`,
     `payment_reference = null`, `collected_by = CurrentUser.userId()`, and completes `FEE` → `DISBURSEMENT / PENDING`.
   - `charge_id` and `receipt_id` remain `NULL` until `DISBURSEMENT` because `sn_group.loan_charge` and
     `sn_group.loan_receipt` require a `NOT NULL loan_id`.
4. **One fee row per application.** `sn_group.processing_fee` has `UNIQUE (application_id)`. Settling an already
   `PAID` or `WAIVED` fee fails with `409 FEE_ALREADY_SETTLED`.

**Disbursement (stage `DISBURSEMENT`) and schedule by frequency**
5. **Permission, scope, state, version, double-disbursement.** Caller must hold `pipeline.disbursement.act` and
   pass the same `GROUP` branch/`OWN` scope check first (`403` before `409`). Allowed only when `status IN
   ('IN_PROGRESS', 'APPROVED')`, `currentStage == 'DISBURSEMENT'`, `stageStatus IN ('PENDING', 'SENT_BACK')`, and
   `request.version == app.version` (else `409 INVALID_STAGE` / `STALE_VERSION`). Guard against double disbursement:
   `sn_group.disbursement` or `sn_group.loan_account` already exists for `applicationId` → `409 ALREADY_DISBURSED`.
6. **Eligibility re-check & fee prerequisite.** Inside the write transaction (after locking `member_loan_application`):
   - Member must be `ACTIVE` with nominee (`MemberReadService.isActiveWithNominee(memberId)`, else `409 MEMBER_NOT_ACTIVE`).
   - Centre must exist and have `status == ACTIVE` (`CentreReadService.summary`, else `409 CENTRE_NOT_ACTIVE`) and meet
     minimum members (`CentreReadService.meetsMinMembers(centreId)`, else `409 CENTRE_BELOW_MIN_MEMBERS`).
   - `sn_group.processing_fee` for `applicationId` must have `status IN ('PAID', 'WAIVED')` (else `400 PROCESSING_FEE_NOT_SETTLED`).
7. **Disbursement amount, date, and mode.**
   - `disbursedAmount`: `> 0`, `<= sanctioned`. Lower requires `loan.override_terms` (`403 FORBIDDEN`); higher fails
     (`400 DISBURSED_AMOUNT_EXCEEDS_SANCTIONED`).
   - `disbursedOn`: required, `<= today` (`400 INVALID_DATE`), and within `product.backdateLimitDays` (`400 BACKDATE_EXCEEDED`).
     May be any allowed working day (not restricted to `centre.meetingDay`, per `docs/base/open-questions.md` `S3`, §15 Q2).
   - `mode`: required active `PAYMENT_MODE` lookup (`PaymentMode`).
8. **First due date on centre meeting day (`repaymentFrequency`).**
   - `DAILY`: allowed when `centre.meetingDay == DAILY` (else `409 MEETING_DAY_FREQUENCY_MISMATCH` — see §15 Q2);
     `firstDueDate = null`, so `ScheduleGenerator` generates collection dates from `disbursedOn + 1` through
     `disbursedOn + tenureMonths`, honoring `product.skipSundays` / `product.skipHolidays`.
   - `WEEKLY`, `FORTNIGHTLY`, `MONTHLY`: require a weekday `centre.meetingDay IN (MON..SUN)` (else `409 MEETING_DAY_FREQUENCY_MISMATCH` — see §15 Q2).
     Default `firstDueDate` is the next occurrence of `centre.meetingDay` strictly after `disbursedOn`
     (`disbursedOn.with(TemporalAdjusters.next(meetingDayOfWeek))`), e.g. if disbursed on the centre's meeting day,
     `firstDueDate = disbursedOn + 7 days`. An explicit `request.firstDueDate` may override if `> disbursedOn` and
     `<= disbursedOn.plusMonths(tenureMonths)` (else `400 FIRST_DUE_INVALID`).
     `ScheduleGenerator` advances `+7d` (`WEEKLY`), `+14d` (`FORTNIGHTLY`), or `+1 month` (`MONTHLY`) up to
     `disbursedOn + tenureMonths`, keeping non-daily due dates on their anchor dates (matching `T-09` rule 5).
9. **Atomic loan creation, schedule, journal, fee posting, and stage.** In one transaction (`member_loan_application` locked first):
   1. Call `PostingService.postDisbursement(DisbursementCommand)` with `LoanType.GROUP`, `applicationId`, `borrowerId = memberId`,
      `branchId`, `productId`, `disbursedAmount`, `interestRate`, `rateBasis`, `FLAT`, `tenureMonths`,
      `repaymentFrequency`, `disbursedOn`, `mode`, `terms.skipSundays()`, `terms.skipHolidays()`, state
      `CalendarServiceCollectionCalendar`, `firstDueDate` (nullable), and optional `FeePosting`.
   2. `PostingService.postDisbursement` generates `loan_number` (`G<branch>/<FY>/<seq>`), creates `sn_group.loan_account`
      (`ACTIVE`), writes `sn_group.loan_installment` via `ScheduleService.write(GROUP, ...)`, posts
      `JournalEntryType.DISBURSEMENT` (`PostingRules.disbursementLines`), and — if `processing_fee.status == 'PAID'`
      and `feeAmount + gstAmount + otherFeeAmount > 0` — inserts `sn_group.loan_charge` (`PROCESSING_FEE`),
      posts `JournalEntryType.CHARGE` (`PostingRules.feeChargeLines(feeAmount + otherFeeAmount, gstAmount)`),
      posts `sn_group.loan_receipt` + `loan_allocation` + `JournalEntryType.RECEIPT` (without `CashLimitGuard`, per
      `T-35` §14 A1a) dated `paidOn` (or `disbursedOn` if `paidOn` is outside `backdateLimitDays`), and returns
      `feeChargeId` / `feeReceiptId`.
   3. Update `sn_group.processing_fee.charge_id` and `receipt_id` when returned.
   4. Insert `sn_group.disbursement` (`application_id`, `loan_id`, `disbursed_amount`, `disbursed_on`, `mode`,
      `reference`, `remarks`, `disbursed_by = CurrentUser.userId()`). (No `agent_loan_assignment` call; group
      ownership is centre-level via `sn_group.centre_agent` from `T-42`.)
   5. Call `StageEngine.complete(StageRef(GROUP, applicationId), "DISBURSEMENT", remarks)` → `DISBURSED / DONE`.
   6. Write `audit_log` (`sn_group`, `processing_fee` / `disbursement`, `INSERT` / `UPDATE`).
10. **Generic stage endpoints (`T-47` / `T-43`).** `T-43`'s `GroupStageSubjectPort.allowsGenericCommands` already
    blocks generic `REJECT` at `FEE` and `DISBURSEMENT` (`400 USE_STAGE_ENDPOINT`); send-back at `DISBURSEMENT` →
    `TELE_VERIFICATION` is blocked by `V4` `send_back_barrier = 1` on `DISBURSEMENT` and `FEE` (`409 BARRIER`).

## 3. Legacy behaviour (reference)
`be-gl` / `fe-gl` rules (**untested in legacy**, carried from `docs/base/features.md`, `docs/base/open-questions.md`, and `T-14` §3 because `D:\shreenidhi-legacy-ref` is not mounted locally).

| # | Rule as the legacy app does it | Legacy code (`file:line`) | Kept? |
|---|---|---|---|
| 1 | Group processing fee % and optional `otherFeeAmount` stored on `loan_processing_fee`; `0–100%` override | `be-gl C/groupLoans/LoanProcessingFeeController.java:10`; `fe-gl ProcessingFee.jsx:165-174` | Yes, plus GST and exact `totalDue` check |
| 2 | Fee collected separately, not deducted from disbursed principal | `be-gl .../DisbursementServiceImpl.java:62-110` (`open-questions.md` P9) | Yes |
| 3 | Disbursement forced to centre's collection day and today (`disbursedOn`) | `be-gl .../LoanDisbursementServiceImpl.java:61-90` (`open-questions.md` S3, S5) | No: any working day within backdate limit; EMI starts on next meeting day |
| 4 | First due date: `disbursedOn + 1` for daily, else next centre meeting day, then every day/week/month up to tenure; no rounding adjustment on last EMI | `be-gl .../LoanEmiServiceImpl.java:83-127` (`T-14` §3 rows 5–6) | First due date on meeting day kept; schedule via `T-09` `ScheduleGenerator` (`HALF_UP` + last-row reconciliation) |

## 4. Differs from legacy
| # | Legacy | New | Why (issue / decision) |
|---|---|---|---|
| 1 | Separate loose fee rows without ledger entries | One `sn_group.processing_fee` (`DUE`/`PAID`/`WAIVED`) + `loan_charge`/`loan_receipt`/`journal_entry` at disbursement | `CLAUDE.md` rule 7; `T-54`; `T-35` parity |
| 2 | No GST breakdown on fee | `gst_percent` / `gst_amount` credited to `2200 GST_PAYABLE` | `T-35` §15 Q2 |
| 3 | Disbursement restricted to today on meeting day | Any date `<= today` within `product.backdateLimitDays` | `docs/base/open-questions.md` `S3`, `S5` |
| 4 | Free disbursed amount without permission guard | Defaults to `sanctioned`; lower requires `loan.override_terms`, higher forbidden | `open-questions.md` `P9`; `T-35` parity |
| 5 | Last EMI unadjusted | `ScheduleGenerator` (`T-09`) reconciles rounding remainder onto final instalment | `T-09`; `T-14` §3 row 6 |

## 5. Database
| Schema.table | New/Changed | Columns / notes |
|---|---|---|
| `sn_group.processing_fee` | Existing (`V26__T-54`) | `id`, `application_id` (U), `fee_percent`, `fee_percent_overridden_by`, `fee_amount`, `gst_percent`, `gst_amount`, `other_fee_amount`, `status`, `amount_paid`, `paid_on`, `payment_mode`, `payment_reference`, `collected_by`, `remarks`, `charge_id`, `receipt_id`, `version`, who-did-it |
| `sn_group.disbursement` | Existing (`V26__T-54`) | `id`, `application_id` (U), `loan_id` (U), `disbursed_amount`, `disbursed_on`, `mode`, `reference`, `remarks`, `disbursed_by`, `version`, who-did-it |
| `sn_group.loan_account` / `loan_installment` / `loan_charge` / `loan_receipt` / `loan_allocation` / `journal_entry` / `journal_line` | Existing (`V2__T-07`, `V12__T-08`, `V26__T-54`) | Populated only through `PostingService.postDisbursement(GROUP, ...)` |

```sql
-- No new Flyway migration required for T-44:
-- V4__T-47 already seeds pipeline.fee.act, pipeline.disbursement.act, and GROUP FEE/DISBURSEMENT stages.
-- V26__T-54 already creates sn_group.processing_fee and sn_group.disbursement.
-- V28__T-35 already seeds pipeline.fee.waive (BOTH), loan.override_terms (BOTH), and 2200 GST_PAYABLE.
-- V38__T-43 already widens sn_core.menu_item loan-pipeline to BOTH.
```

Data from legacy: handled by `T-14` (`MERGED` #115, #125).

## 6. Domain / DTOs
| Class | Package | New/Changed | Fields |
|---|---|---|---|
| `GroupProcessingFee` / `GroupProcessingFeeRepository` | `group.applications.domain` | New | Maps `sn_group.processing_fee`; `findByApplicationId` |
| `GroupDisbursement` / `GroupDisbursementRepository` | `group.applications.domain` | New | Maps `sn_group.disbursement`; `findByApplicationId`, `existsByApplicationId` |
| `GroupFeeView`, `GroupFeeActionRequest` | `group.applications.api` | New | Breakdown (`feePercent`, `feeAmount`, `gstPercent`, `gstAmount`, `otherFeeAmount`, `totalDue`), `status`, payment fields, `version`, `action` (`PAY`/`WAIVE`) |
| `GroupDisbursementView`, `GroupDisbursementRequest`, `GroupDisbursementResponse` | `group.applications.api` | New | `sanctionedAmount`, `backdateLimitDays`, `centreMeetingDay`, `centreAgentUserId`, `defaultFirstDueDate`, `firstDueDate`, `disbursed`, `loanId`, `loanNumber`, `disbursedAmount`, `disbursedOn`, `mode`, `reference`, `remarks`, `version` |
| `GroupFeeService`, `GroupDisbursementService` | `group.applications` | New | Fee preview/act and atomic disbursement + schedule-by-frequency |
| `GroupStageActionController` | `group.applications.api` | New | `@RequestMapping("/api/group/applications/{id}")` handlers for `/fee` and `/disbursement` |
| `DisbursementCommand` / `PostingService` | `ledger.posting` | Changed | Add nullable `LocalDate firstDueDate` (passed to `ScheduleRequest`, keeping 1-arg compatibility for `T-35`) and support `otherFeeAmount` in `FeePosting` (`PostingRules.feeChargeLines(feeAmount + otherFeeAmount, gstAmount)`) |
| `FeeMath` (or `ProcessingFeeCalculator`) | `common.money` / `core.products` | Changed / Optional helper | Optional shared fee/GST rounding helper if extracted cleanly; zero `business` ↔ `group` imports |

## 7. Endpoints
| Method | Path | Action (`hasAuthority`) | Request | Response | Errors |
|---|---|---|---|---|---|
| `GET` | `/api/group/applications/{id}/fee` | `pipeline.application.view` | — | `GroupFeeView` | `403`, `404` |
| `POST` | `/api/group/applications/{id}/fee` | `pipeline.fee.act` (+ `loan.override_terms` / `pipeline.fee.waive`) | `GroupFeeActionRequest` | `GroupFeeView` | `400`, `403`, `404`, `409` |
| `GET` | `/api/group/applications/{id}/disbursement` | `pipeline.application.view` | — | `GroupDisbursementView` | `403`, `404` |
| `POST` | `/api/group/applications/{id}/disbursement` | `pipeline.disbursement.act` (+ `loan.override_terms`) | `GroupDisbursementRequest` | `GroupDisbursementResponse` | `400`, `403`, `404`, `409` |

Acting user comes from `CurrentUsers.require()`, never from the payload.

## 8. Service logic
1. **Common group application guard (`T-43` parity):** Load/lock `GroupApplication` (`findByIdForUpdate`), assert action +
   `DataScopes.filter(permission)` (`assertBranch`, and under `OWN`, `createdBy == userId || centreId in activeCentreIdsForAgent`).
2. **`GroupFeeService.get` / `act`:**
   - `@Transactional`: check permission/scope first → verify `IN_PROGRESS`, `FEE`, `PENDING|SENT_BACK`, matching `version`
     → check `feeRepository.findByApplicationId(id)` not already `PAID|WAIVED` (`409 FEE_ALREADY_SETTLED`) → compute
     fee/GST/otherFee (`ProductCatalog.termsOf`) + `loan.override_terms` guard on custom `feePercent` or `otherFeeAmount > 0`
     → validate `PAY` (`PAYMENT_MODE`, `paidOn <= today` within backdate limit, exact `amountPaid == totalDue`) or `WAIVE`
     (`pipeline.fee.waive`, remarks) → save `GroupProcessingFee` → `StageEngine.complete(StageRef(GROUP, id), "FEE", remarks)`
     → `auditLogService.record` (`sn_group`, `processing_fee`).
3. **`GroupDisbursementService.get` / `disburse`:**
   - `@Transactional`: check permission/scope first → verify `IN_PROGRESS|APPROVED`, `DISBURSEMENT`, `PENDING|SENT_BACK`,
     matching `version` → guard `!disbursementRepository.existsByApplicationId(id) && loanAccountRepository.findByApplicationId(id).isEmpty()` (`409 ALREADY_DISBURSED`)
     → re-check `MemberReadService` active/nominee, `CentreReadService.summary` `ACTIVE`, `meetsMinMembers`, and `processing_fee` in `PAID|WAIVED`
     → validate `disbursedAmount` (`<= sanctioned`, lower needs `loan.override_terms`), `disbursedOn` (within backdate limit),
     active `PAYMENT_MODE`, and derive/validate `firstDueDate` from `centre.meetingDay` + `app.repaymentFrequency`
     → call `PostingService.postDisbursement(GROUP, ...)` (creates `GroupLoanAccount`, `GroupLoanInstallment` schedule,
     `DISBURSEMENT` journal, plus `CHARGE` + `RECEIPT` if `PAID` and > 0) → link `processing_fee.charge_id`/`receipt_id`
     → insert `GroupDisbursement` → `StageEngine.complete(StageRef(GROUP, id), "DISBURSEMENT", remarks)` → audit log.

## 9. Screens
| Item | Detail |
|---|---|
| Screen | `frontend/src/features/group/pipeline/GroupFeeStageForm.tsx`, `GroupDisbursementStageForm.tsx`, wired into `GroupApplicationDetailDrawer.tsx`, `groupPipelineApi.ts`, and `types.ts` (using existing `pipeline:fee.*`, `pipeline:disbursement.*`, `pipeline:group.*` i18n keys in `en`/`kn` `pipeline.json`) |
| Route + required action | `/app/pipeline` (`pipeline.application.view`; actions gated by `pipeline.fee.act`, `pipeline.fee.waive`, `pipeline.disbursement.act`, `loan.override_terms`) |
| Menu entry | `loan-pipeline` (`loan_type = 'BOTH'` in `V38`) — unchanged |
| Replaces legacy screens | `fe-gl` `ProcessingFee.jsx`, `Disbursement.jsx` (untested in legacy) |

- **`GroupApplicationDetailDrawer.tsx`**: When `detail.currentStage === 'FEE'` (or past `FEE`), fetch `GET /fee` and render
  `GroupFeeStageForm`; when `detail.currentStage === 'DISBURSEMENT'` or `detail.status === 'DISBURSED'`, fetch
  `GET /disbursement` and render `GroupDisbursementStageForm` (showing centre meeting day, active centre agent name/id,
  computed default first due date with optional picker, disbursed loan link `/app/loans/${loanId}`).
- **Stages filter tabs (`GroupPipelineView`)**: `FEE` and `DISBURSEMENT` tabs already exist dynamically from `/api/pipeline/stages`.

## 10. Edge cases
- `sanctionedAmount == null` → falls back to `requestedAmount`.
- Fee waived (`status = WAIVED`) or `0.00` total → disbursement skips `loan_charge`, `loan_receipt`, and fee journal entries.
- `PAID` fee whose `paidOn` is older than `product.backdateLimitDays` when disbursement runs → fee receipt uses `disbursedOn` (`T-35` §15 Q3).
- `MONTHLY` centre vs weekday centre (`MON..SUN`): `WEEKLY`/`FORTNIGHTLY`/`MONTHLY` pick next `meetingDay` strictly after `disbursedOn`; `MONTHLY` repeats `+1 month` from `firstDueDate` (`ScheduleGenerator`).
- Caller in `OWN` scope can view and act only on applications they created OR belonging to centres they currently hold (`CentreReadService.activeCentreIdsForAgent`).
- Group workspace has no `application_file` table for `DISBURSEMENT` proof (`sn_group.disbursement` has no `proof_file_id` column in `V26`); proof upload is not shown for `GROUP`.

## 11. Tests
**Backend unit**
| ID | Class/method | Given / When / Then |
|---|---|---|
| U1 | `GroupFeeServiceTest` | Computes fee, GST, `otherFeeAmount`, `totalDue` (`HALF_UP`); blocks override/positive otherFee without `loan.override_terms` (`403`); rejects `amountPaid != totalDue` (`400`) and `WAIVE` without `pipeline.fee.waive` (`403`) or remarks (`400`) |
| U2 | `GroupDisbursementServiceTest` | Derives `firstDueDate` as next centre `meetingDay` (`MON..SUN`) after `disbursedOn` for `WEEKLY`/`FORTNIGHTLY`/`MONTHLY`; rejects `DAILY` on weekday centre / non-`DAILY` on `DAILY` centre (`409 MEETING_DAY_FREQUENCY_MISMATCH`); enforces `loan.override_terms` on lower disbursed amount |

**Backend integration (Testcontainers)**: including a `403` per endpoint
| ID | Call | User/action | Expected |
|---|---|---|---|
| I1–I2 | `GET .../fee`, `GET .../disbursement` | User without `pipeline.application.view` / out of branch scope | `403` |
| I3–I4 | `POST .../fee`, `POST .../disbursement` | User without `pipeline.fee.act` / `pipeline.disbursement.act` | `403` |
| I5 | `POST .../fee` (`PAY` with GST + `otherFeeAmount` override, `WAIVE`) | Authorised user | Exact mismatch → `400 FEE_AMOUNT_MISMATCH`; `PAY`/`WAIVE` → `200`, `sn_group.processing_fee` saved, stage → `DISBURSEMENT / PENDING` |
| I6 | `POST .../disbursement` (`WEEKLY` on `WEDNESDAY` centre, `PAID` fee) | Authorised user | `200`: `sn_group.loan_account` (`ACTIVE`), `loan_installment` all on Wednesdays within window, `DISBURSEMENT` + `CHARGE` + `RECEIPT` journal entries balanced, `processing_fee.charge_id`/`receipt_id` set, `disbursement` row saved, stage → `DISBURSED / DONE` |
| I7 | `POST .../disbursement` (`MONTHLY` and `FORTNIGHTLY` with `WAIVED` fee) | Authorised user | `200`: schedules follow `+14d` / `+1 month` from meeting-day `firstDueDate`; zero `loan_charge`/`loan_receipt` |
| I8 | `POST .../disbursement` | Double disburse / stale `version` / unpaid fee / centre below min members / member inactive | `409 ALREADY_DISBURSED` / `409 STALE_VERSION` / `400 PROCESSING_FEE_NOT_SETTLED` / `409` |
| I9 | `POST .../fee` & `/disbursement` | `OWN` scope centre agent vs non-holder | Centre holder succeeds `200`; non-holder → `403` |
| I10 | Generic `/api/pipeline/applications/{id}/reject` at `FEE` & `DISBURSEMENT` | Admin | `400 USE_STAGE_ENDPOINT` (`T-43` `GroupStageSubjectPort`) |

**Playwright (`frontend/e2e/T-44-group-fee-disbursement.spec.ts`)**
| ID | User | Steps | Expected |
|---|---|---|---|
| P1 | Group staff (`pipeline.fee.act`) | Open group app at `FEE`, enter mismatch amount vs exact total, pay | Mismatch blocked/shows error; exact PAY posts `/fee`, refreshes drawer to `DISBURSEMENT` |
| P2 | Approver (`pipeline.fee.waive` + `loan.override_terms`) | Waive fee with remarks; then verify override toggle/without permission hides waive/override | Without `pipeline.fee.waive` waive radio hidden; with it, waive moves stage to `DISBURSEMENT` |
| P3 | Disbursement officer (`pipeline.disbursement.act`) | Open app at `DISBURSEMENT`, see centre meeting day & default first due date, submit disbursement | Posts `/disbursement`, shows disbursed loan number link `/app/loans/{id}` |
| P4 | View-only / missing act permission | Open `FEE` or `DISBURSEMENT` drawer with `pipeline.application.view` only | Pay/Waive/Disburse buttons hidden |

**Manual**
None.

## 12. Rollback
Code: revert the PR.
DB: no migration added by `T-44` (`sn_group.processing_fee`, `sn_group.disbursement`, `loan_account`, and permissions remain from `T-54`/`T-47`/`T-35`).

## 13. Docs to update (docs-sync)
- [ ] `docs/base/api.md` (4 group pipeline endpoints)  - [ ] `docs/base/screens.md` (`/app/pipeline` group FEE/DISBURSEMENT completion)
- [ ] `docs/base/features.md` (`G4`, `G5` → T-44 built)  - [ ] `docs/architecture.md` (only if `DisbursementCommand` change warrants a note)
- [ ] `docs/KNOWN_GAPS.md`

## 14. Assumptions
1. **No new Flyway migration needed:** Tables (`sn_group.processing_fee`, `sn_group.disbursement`), permissions (`pipeline.fee.act`, `pipeline.fee.waive`, `pipeline.disbursement.act`, `loan.override_terms`), `2200 GST_PAYABLE`, stages (`GROUP` `FEE`/`DISBURSEMENT`), and `loan-pipeline` `BOTH` menu entry are already seeded by `V2`, `V4`, `V26`, `V28`, and `V38`.
2. **Legacy reference:** `D:\shreenidhi-legacy-ref` is not mounted locally; citations in §3 come from `docs/base/features.md`, `docs/base/open-questions.md`, and `docs/features/T-14-group-migration/spec.md`.
3. **No separate group `agent_loan_assignment` table:** `sn_group.disbursement` omits `collection_agent_user_id` (`V26`), and group collector assignment lives on `sn_group.centre_agent` (`T-42`).
4. **Shared `DisbursementCommand` extension:** Adding nullable `LocalDate firstDueDate` and `BigDecimal otherFeeAmount` to `DisbursementCommand` preserves all `T-35` business callers unchanged.

## 15. Open questions
All five open questions decided by owner approval (2026-12-30, suggestions taken):
1. **`otherFeeAmount` (`sn_group.processing_fee.other_fee_amount`):** Allow entering `otherFeeAmount >= 0.00` on `PAY` (gated by `loan.override_terms` when `> 0`, credited to `FEE_INCOME` inside the single fee `loan_charge`/`loan_receipt`).
2. **Meeting day vs frequency (`MONTHLY` / `DAILY`):** Enforce `DAILY` ↔ `DAILY` and weekday ↔ non-`DAILY` (`firstDueDate` = next `meetingDay` after `disbursedOn`, editable within `(disbursedOn, endDate]`), keeping `T-09`'s `plusMonths(k)` untouched in `ScheduleGenerator`.
3. **Active centre agent requirement at `DISBURSEMENT`:** Require an active centre agent (`CentreReadService.currentAgentId(centreId)` present → else `409 CENTRE_NO_ACTIVE_AGENT`).
4. **Dedicated `REJECT` at `FEE` / `DISBURSEMENT`:** Match `T-35` (no `REJECT` action at `FEE`/`DISBURSEMENT`; generic `/reject` stays blocked by `GroupStageSubjectPort` `USE_STAGE_ENDPOINT`).
5. **Stacking onto `T-43`:** Stacked on `origin/feature/T-43-group-application` (`e5138f6`) for review alongside `T-43`.
