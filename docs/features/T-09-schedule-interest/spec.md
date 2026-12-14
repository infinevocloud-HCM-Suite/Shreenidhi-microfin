# T-09 — Schedule generator and interest calculator; EMI quote

| Field | Value |
|---|---|
| Status | MERGED |
| Phase | B. Money (B1) |
| Loan type | Both (code in `ledger`, used by business and group disbursement) |
| Branch | `feature/T-09-schedule-interest` (from `develop`) |
| PR | [#45](https://github.com/infinevocloud-HCM-Suite/Shreenidhi-microfin/pull/45) |
| Depends on | T-07 (MERGED, PR #24), T-32 (MERGED, PR #29); decisions 3, D-01, D-02, D-07 (all DECIDED) |
| Developer | Sayeed |
| Approved by / date | Owner, 2026-12-11 |

## 1. Requirement

Every loan needs a repayment schedule the moment it is disbursed: how much interest is charged, how many
instalments there are, when each falls due and how much each one is. Today the business app keeps **one row per
loan** with a daily EMI figure and no per-day rows (`be-main .../model/collection/LoanSchedule.java:39`), and the
group branch writes one `loan_emi` row per due date with its own date logic. Both share one formula but two code
paths, and both leave a few paise uncollected because the division remainder goes nowhere.

T-09 builds the **one** interest calculator and the **one** schedule generator in the `ledger` module. It also
ships the **EMI quote** (`POST /api/loans/quote`) that the application forms (T-34, T-41) and a small EMI
Calculator screen call so staff can show a customer the instalment before applying. Disbursement itself (creating
the loan account, posting the disbursement journal entry) is T-35 (business) and T-44 (group); they call what
T-09 provides. Migrated loans (T-13, T-14) rebuild their schedule with the same generator.

Users: branch staff and agents (quote on the application form and the calculator screen); the disbursement and
migration code paths (schedule rows).

## 2. Business rules

Money is `BigDecimal` scale 2 `HALF_UP` (`common.money.Money`). Interest uses the 360-day basis: 30-day
months, 12 months a year. No balance changes in this ticket: the generator writes `loan_installment` rows with
`paid_amount = 0`; only the posting service (T-08) changes them afterwards.

1. **Flat interest (decision D-01).** `totalInterest = principal × monthlyRate × tenureMonths ÷ 100`, rounded
   once to paise HALF_UP. `monthlyRate = interestRate` when `rateBasis = MONTHLY`; when `ANNUAL`,
   `monthlyRate = interestRate ÷ 12` at scale 8 HALF_UP (exactly as legacy, so T-13's loan-by-loan comparison
   matches to the paisa). `totalReceivable = principal + totalInterest`. `interestMethod` is always `FLAT`;
   any other value is rejected with `INTEREST_METHOD_UNSUPPORTED` (400).
2. **Loan window.** `startDate = disbursedOn + 1 day`; `endDate = disbursedOn + tenureMonths` (calendar months,
   `LocalDate.plusMonths`, so 31 Jan + 1 month = 28/29 Feb). Both loan types use this window (legacy business:
   `startDate.plusMonths(t).minusDays(1)`, legacy group: `disbursement.plusMonths(t)`; the two are the same day
   except at month ends, see section 4 row 4 and open question 4).
3. **Due dates, DAILY.** One instalment on every **collection day** from `startDate` to `endDate` inclusive. A
   collection day is any calendar day, minus Sundays when the product has `skipSundays = 1`, minus holidays when
   it has `skipHolidays = 1`. Decision 3: the default products have both flags off, so a business loan collects
   every calendar day, Sundays included, as legacy.
4. **Due dates, WEEKLY / FORTNIGHTLY / MONTHLY.** The caller passes `firstDueDate` (the first meeting day after
   disbursement, computed by T-44 from the centre; must be after `disbursedOn` and not after `endDate`). The
   generator takes the k-th anchor as `firstDueDate + 7k days`, `+ 14k days` or `firstDueDate.plusMonths(k)`
   (same date each month, as legacy) while the anchor is not after `endDate`. The count is whatever the window
   yields (legacy `be-gl .../LoanEmiServiceImpl.java:96-106`).
5. **No shifting for non-daily frequencies (owner, 2026-12-11).** `skipSundays` / `skipHolidays` apply to DAILY
   schedules only. A WEEKLY / FORTNIGHTLY / MONTHLY due date stays on its anchor date even when that day is a
   Sunday or a holiday; it is never moved later and its amount is never spread over other rows. The last due
   date is therefore always within the window, and the result's `endDate` is the window end.
6. **Holidays** come from `CalendarService.isHoliday(date, stateId)` (T-32): national rows (`state_id` null)
   always count; state rows count when the caller passes the branch's `stateId`. The generator never reads the
   `holiday` table directly.
7. **Instalment count** `n` = number of due dates. `n` must be ≥ 1, else `SCHEDULE_EMPTY` (400).
8. **Instalment amount (decision D-02).** `instalmentAmount = totalReceivable ÷ n` rounded HALF_UP to paise.
   Rows 1..n−1 carry `instalmentAmount`; row n carries `totalReceivable − (n−1) × instalmentAmount`. If any
   row would be ≤ 0 the schedule is rejected with `SCHEDULE_TOO_SMALL` (400). Rows always sum to
   `totalReceivable` (test U6).
9. **Principal / interest split per row.** `principalPerRow = principal ÷ n` HALF_UP to paise;
   `interestPerRow = instalmentAmount − principalPerRow`. Last row: `principal − (n−1) × principalPerRow` and
   `lastInstalment − lastPrincipal`. On every row `principal_due + interest_due = amount_due`; the principal
   column sums to `principal` and the interest column to `totalInterest` (tests U6, U7). Rounding stays in
   paise; whole-rupee rounding is not applied (question R3 closed by D-02).
10. **Inputs are validated against the product** through `ProductCatalog` only: amount in whole rupees and
    within `[minAmount, maxAmount]`; `tenureMonths` is one of `tenuresFor(productId, amount)`; `frequency` is in
    `allowedFrequencies` (a business product allows DAILY only); `disbursedOn` is not in the future. Errors are
    400 with codes `WHOLE_RUPEES`, `AMOUNT_OUT_OF_RANGE`, `TENURE_NOT_ALLOWED`, `FREQUENCY_NOT_ALLOWED`,
    `DATE_IN_FUTURE`.
11. **Rate on the quote.** The quote uses the product's `interestRate` and `rateBasis`. A caller may send its
    own `interestRate` / `rateBasis`; they are honoured only when the product has `allowRateOverride = 1` **and**
    the acting user holds `loan.rate.override`. Otherwise the product values are used silently (legacy
    behaviour, `be-main .../serviceimpl/settings/LoanTermsValidator.java:118-137`) and the response says
    `rateSource = PRODUCT`. An honoured override must be > 0 and ≤ 10 (MONTHLY) or ≤ 120 (ANNUAL)
    (`RATE_OUT_OF_RANGE`, 400); a basis change without a rate is `RATE_REQUIRED` (400).
12. **Quote date.** `disbursedOn` on the quote defaults to today (`AppTime.today(clock)`, IST); the schedule
    starts the day after (legacy `LoanSettingsServiceImpl.java:288-290`).
13. **Workspace.** The quote's product must belong to the caller's workspace loan type (`CurrentUser.loanType()`);
    otherwise 404 `Product`. The acting user comes from the security context, never from the body.
14. **Writing the schedule** (`ScheduleService.write`) inserts the rows for a loan in one transaction, in the
    loan's schema, with `status = PENDING`, `paid_amount = 0`, `seq_no` 1..n. If the loan already has any
    `loan_installment` row the call fails with 409 `SCHEDULE_EXISTS`; there is no silent overwrite. Rebuilding a
    migrated loan's schedule (T-13/T-14) deletes and re-inserts inside the migration tooling, not here.
15. **Pure and deterministic.** `InterestCalculator` and `ScheduleGenerator` have no database access and no
    clock; everything they need arrives in the request. Same input → same output (test U10).

## 3. Legacy behaviour (reference)

Paths are under `src/main/java/sreenidhi/microfinanceSystem/`.

| # | Rule as the legacy app does it | Legacy code (`file:line`) | Kept? |
|---|---|---|---|
| 1 | Interest = amount × monthlyRate × tenure ÷ 100, HALF_UP 2; annual ÷ 12 at scale 8 | `be-main/util/EmiCalculator.java:30-40` | Yes (rule 1) |
| 2 | Total receivable = amount + interest | `be-main/util/EmiCalculator.java:42` | Yes |
| 3 | Business: start = disbursement + 1; end = start + tenure months − 1 day; daily EMI = total ÷ days, HALF_UP 2; remainder not collected | `be-main/util/EmiCalculator.java:44-52` | Window kept (rule 2); remainder now on the last row (rule 8) |
| 4 | Business keeps **one** `loan_schedule` row per loan with `daily_fixed_emi`; no per-day rows | `be-main/model/collection/LoanSchedule.java:39`, `be-main/serviceimpl/collection/LoanScheduleServiceImpl.java:157-186` | No: one `loan_installment` row per due date (H2) |
| 5 | Business schedule terms: application's rate / basis / tenure when present, else Settings rate and 12 months | `be-main/serviceimpl/collection/LoanScheduleServiceImpl.java:134-151` | Terms now come from the product and the application (T-32, T-34); no 12-month fallback |
| 6 | Legacy stores the annual-equivalent rate (monthly × 12) in `interest_rate` for old screens | `be-main/serviceimpl/collection/LoanScheduleServiceImpl.java:161-170` | No: `loan_account.interest_rate` + `rate_basis` store the rate as given |
| 7 | Quote honours rate / basis only for ADMIN / APPROVAL_MANAGER role names; others silently get Settings values | `be-main/serviceimpl/settings/LoanTermsValidator.java:118-137`, `be-main/dto/QuoteRequest.java:11-12` | Silent fallback kept; the check is a permission + product flag (rule 11) |
| 8 | Quote validation: amount > 0, whole rupees, ≤ max; rate > 0, ≤ 10 monthly / ≤ 120 annual; tenure from the amount's range | `be-main/serviceimpl/settings/LoanTermsValidator.java:103-155` | Yes, via `ProductCatalog` (rules 10, 11) |
| 9 | Quote assumes disbursement today (IST), schedule starts the next day | `be-main/service/impl/LoanSettingsServiceImpl.java:282-291` | Yes (rule 12) |
| 10 | Quote response: amount, rate, basis, tenure, start, end, total interest, total receivable, total days, daily EMI | `be-main/dto/EmiQuote.java:15-26` | Kept and extended (instalment count, last instalment, optional rows) |
| 11 | Quote box on the application form, debounced server call with a sequence guard | `fe-main/src/LoanApplication/LoanDetails.jsx:94-125, 337-347` | Component kept (`QuoteBox`), reused by T-34 / T-41 |
| 12 | Group (untested in legacy): first due = disbursement + 1 (DAILY) or the next centre collection weekday after disbursement | `be-gl/serviceimpl/groupLoans/LoanEmiServiceImpl.java:83-87, 149-159` | First due date comes from the caller (rule 4); the centre logic is T-44 |
| 13 | Group (untested): end = disbursement + tenure months; due dates stepped by 1 day / 1 week / 1 month while ≤ end | `be-gl/serviceimpl/groupLoans/LoanEmiServiceImpl.java:89-106` | Yes (rules 2, 4); FORTNIGHTLY added (product enum, T-32) |
| 14 | Group (untested): EMI, principal and interest each = total ÷ count HALF_UP 2 on every row; rows do not sum to the totals | `be-gl/serviceimpl/groupLoans/LoanEmiServiceImpl.java:118-127` | No: last row carries the difference (rules 8, 9) |
| 15 | Group (untested): interest figures on the loan come from the same `EmiCalculator` at application time | `be-gl/serviceimpl/groupLoans/MemberLoanServiceImpl.java:160-161` | Yes: one calculator |
| 16 | Group frequencies DAILY, WEEKLY, MONTHLY | `be-gl/enumuration/EmiFrequency.java:5-7` | Superset: `RepaymentFrequency` adds FORTNIGHTLY (T-32) |
| 17 | Group (untested): disbursement forced to today and, for non-daily loans, to the centre's collection weekday | `be-gl/serviceimpl/groupLoans/LoanDisbursementServiceImpl.java:61-90` | Not here: T-44 (question S5) |

## 4. Differs from legacy

| # | Legacy | New | Why (issue / decision) |
|---|---|---|---|
| 1 | Division remainder uncollected (business daily EMI, group EMI rows) | Last instalment carries the difference; principal and interest columns each sum to their totals | Decision D-02; H14 |
| 2 | One business `loan_schedule` row with a daily figure | One `loan_installment` row per due date, both loan types | H2; the posting service (T-08) allocates per instalment |
| 3 | Two generators (business quote maths, group `generateEmis`) | One `ScheduleGenerator` in `ledger`, parameterised by frequency and calendar flags | Architecture section 6 |
| 4 | Business end date `(disbursed + 1) + t months − 1 day`; group `disbursed + t months` | `disbursedOn + tenureMonths` for both | The two agree except when `disbursedOn + 1` is a day of month that the target month lacks: disbursed 30 Jan 2026 for 1 month → legacy business `31 Jan + 1 month − 1 day` = 27 Feb, new 28 Feb (one more daily row). Mid-month dates and 12-month tenures never differ. One rule for both; open question 4 |
| 5 | Every calendar day is a business collection day; no holiday logic anywhere | Same by default (decision 3). Per-product `skipSundays` / `skipHolidays` flags (T-32) are honoured when an admin turns them on | Decision 3; questions S1, S2 |
| 6 | Rate override by role name (ADMIN, APPROVAL_MANAGER) | Permission `loan.rate.override` and product `allowRateOverride` | CLAUDE.md rule 5: no role names in code |
| 7 | Group: first due date computed inside the generator from the centre | Caller passes `firstDueDate` | `ledger` cannot import `group` (module boundary); T-44 owns the centre rule |
| 8 | Annual-equivalent rate stored on the schedule | Rate stored as given with its basis | Clean data; question R1 |

## 5. Database

No new table. `loan_installment` and `loan_account` (T-07, V2) already hold every column the generator fills.
One migration seeds the two permissions, the ADMIN grants and the menu row.

> CHANGED at review (owner, 2026-12-11): built as V13, renumbered to **V11**, the next free number: Flyway
> out-of-order is off, so a lower number could not be applied after V13. The `menu_item` row was added because
> T-06 merged first.

| Schema.table | New/Changed | Columns / notes |
|---|---|---|
| `sn_core.permission` | rows | `loan.quote` (SCREEN, 300), `loan.rate.override` (API, 301) |
| `sn_core.role_permission` | rows | ADMIN → both, scope ALL |
| `sn_core.menu_item` | row | `emi-calculator` → `/app/tools/emi-calculator`, permission `loan.quote`, icon `calculate`, sort 300, not on the phone bar |
| `sn_business.loan_installment`, `sn_group.loan_installment` | written | `seq_no, due_date, principal_due, interest_due, amount_due` by `ScheduleService.write`; DDL unchanged (`uk_loan_installment_seq (loan_id, seq_no)`, V2 line 309) |

```sql
-- backend/src/main/resources/db/migration/V11__T-09_loan_quote_permissions.sql
-- T-09: EMI quote screen permission and the rate-override permission used by the quote (T-34 / T-41 reuse it).
-- created_by = 1 (system user).

SET @now = CURRENT_TIMESTAMP(3);

INSERT INTO sn_core.permission (code, kind, parent_id, label, loan_type, sort_order, scope_applies, created_at, created_by) VALUES
 ('loan.quote',         'SCREEN', NULL, 'EMI Calculator: quote instalments before applying',      'BOTH', 300, 0, @now, 1),
 ('loan.rate.override', 'API',    NULL, 'Quote or apply with a rate other than the product rate', 'BOTH', 301, 0, @now, 1);

INSERT INTO sn_core.role_permission (role_id, permission_id, scope, created_at, created_by)
SELECT r.id, p.id, 'ALL', @now, 1
  FROM sn_core.roles r
  JOIN sn_core.permission p
 WHERE r.code = 'ADMIN'
   AND p.code IN ('loan.quote', 'loan.rate.override')
   AND NOT EXISTS (SELECT 1 FROM sn_core.role_permission x
                    WHERE x.role_id = r.id AND x.permission_id = p.id);

INSERT INTO sn_core.menu_item (item_key, kind, parent_id, label_key, label, path, icon, permission_id, loan_type, sort_order, phone_bar_allowed, created_at, created_by)
SELECT 'emi-calculator', 'ITEM', NULL, 'menu.emi-calculator', 'EMI Calculator', '/app/tools/emi-calculator', 'calculate', p.id, 'BOTH', 300, 0, @now, 1
  FROM sn_core.permission p
 WHERE p.code = 'loan.quote'
   AND NOT EXISTS (SELECT 1 FROM sn_core.menu_item m WHERE m.item_key = 'emi-calculator');
```

Action seeds (`sn_core.permission`, `role_permission`): the two rows above, ADMIN only. Any other role gets
`loan.quote` / `loan.rate.override` through the Roles screen (T-24), like every other permission (owner, 2026-12-11).
`sn_app` grants: none needed (`loan_installment` is already allowlisted with `SELECT, INSERT, UPDATE, DELETE`;
`permission` / `role_permission` are read only by the app).

Data from legacy (for T-13 / T-14, recorded here so the generator covers it): `loan_schedule.disbursed_amount →
loan_account.principal`; `interest_rate_input` + `interest_basis → interest_rate, rate_basis` (fall back to
`interest_rate ÷ 12` MONTHLY when `interest_rate_input` is null); `tenure → tenure_months`; `disbursed_date →
disbursed_on`. Reconciliation: regenerated `total_interest` = legacy `interest_amount` and `total_receivable` =
legacy `total_amount` for every business loan (both use rule 1); `instalment_amount` = legacy `daily_fixed_emi`
for every loan whose window has the same day count (section 4 row 4 lists the month-end exceptions). Group
`loan_emi` rows are compared by due date.

## 6. Domain / DTOs

All new, package `com.shreenidhi.microfin.ledger.schedule` unless stated. Enums are the ledger's
(`ledger.domain.RateBasis`, `InterestMethod`, `RepaymentFrequency`); `LedgerEnums` maps from the
`core.products.api` twins (KNOWN_GAPS 19 records the duplication).

| Class | Package | New/Changed | Fields |
|---|---|---|---|
| `InterestCalculator` | `ledger.schedule` | New | `static InterestResult flat(BigDecimal principal, BigDecimal rate, RateBasis basis, int tenureMonths)`; `static BigDecimal monthlyRate(rate, basis)` |
| `InterestResult` (record) | `ledger.schedule` | New | `monthlyRate (scale 8), totalInterest, totalReceivable` |
| `ScheduleRequest` (record) | `ledger.schedule` | New | `principal, interestRate, rateBasis, interestMethod, tenureMonths, frequency, disbursedOn, firstDueDate (null for DAILY), skipSundays, skipHolidays, CollectionCalendar calendar` |
| `CollectionCalendar` (interface) | `ledger.schedule` | New | `boolean isHoliday(LocalDate)`; implemented by `CalendarServiceCollectionCalendar(calendarService, stateId)` over `CalendarService.isHoliday` and by a fixed-set fake in tests |
| `ScheduleGenerator` | `ledger.schedule` | New | `static ScheduleResult generate(ScheduleRequest)`; pure |
| `ScheduleResult` (record) | `ledger.schedule` | New | `interest: InterestResult, startDate, endDate, instalmentCount, instalmentAmount, lastInstalmentAmount, rows: List<ScheduleRow>` |
| `ScheduleRow` (record) | `ledger.schedule` | New | `seqNo, dueDate, principalDue, interestDue, amountDue` |
| `ScheduleService` | `ledger.schedule` | New | `QuoteResponse preview(QuoteRequestDto, CurrentUser)`; `ScheduleResult write(LoanType, Long loanId, ScheduleRequest)` (transactional, writes rows through `BusinessLoanInstallmentRepository` / `GroupLoanInstallmentRepository`) |
| `ScheduleException` | `ledger.schedule` | New | extends `RuleViolationException` with the codes of section 7 |
| `LedgerEnums` | `ledger.schedule` | New | `RateBasis of(core RateBasis)`, `InterestMethod of(...)`, `RepaymentFrequency of(...)` |
| `LoanPermissions` | `ledger.schedule` | New | constants `LOAN_QUOTE = "loan.quote"`, `LOAN_RATE_OVERRIDE = "loan.rate.override"` |
| `QuoteRequestDto` (record) | `ledger.schedule.api` | New | `@NotNull productId, @NotNull amount, @NotNull tenureMonths, frequency (default DAILY), interestRate ∅, rateBasis ∅, disbursedOn ∅, firstDueDate ∅, stateId ∅, includeRows (default false)` |
| `QuoteResponse` (record) | `ledger.schedule.api` | New | `productId, productCode, principal, interestRate, rateBasis, rateSource (PRODUCT, OVERRIDE), interestMethod, tenureMonths, frequency, disbursedOn, startDate, endDate, totalInterest, totalReceivable, instalmentCount, instalmentAmount, lastInstalmentAmount, firstDueDate, lastDueDate, rows ∅ (List<ScheduleRow> when includeRows)` |
| `ProductCatalog.ProductTerms` | `core.products` | Changed | adds `boolean active` (inactive product → 404 on the quote) |
| `QuoteController` | `ledger.schedule.api` | New | `POST /api/loans/quote` |

## 7. Endpoints

| Method | Path | Action (`hasAuthority`) | Request | Response | Errors |
|---|---|---|---|---|---|
| POST | `/api/loans/quote` | `loan.quote` | `QuoteRequestDto` | 200 `QuoteResponse` | 400 `VALIDATION_FAILED`, `WHOLE_RUPEES`, `AMOUNT_OUT_OF_RANGE`, `TENURE_NOT_ALLOWED`, `FREQUENCY_NOT_ALLOWED`, `DATE_IN_FUTURE`, `FIRST_DUE_INVALID`, `RATE_OUT_OF_RANGE`, `RATE_REQUIRED`, `SCHEDULE_EMPTY`, `SCHEDULE_TOO_SMALL`, `INTEREST_METHOD_UNSUPPORTED`; 403 without the action; 404 `Product` (unknown, inactive, or other workspace) |

Acting user comes from the security context (`CurrentUser`), never from the payload. A quote is a read; it
writes nothing and is not audited. `ScheduleService.write` has no endpoint in this ticket: T-35 and T-44 call it
inside their disbursement transaction. Errors use the T-00 problem-details format.

## 8. Service logic

**`InterestCalculator.flat`** (rule 1)
1. Reject `principal ≤ 0`, `rate ≤ 0`, `tenureMonths ≤ 0` (`IllegalArgumentException` → 400 `VALIDATION_FAILED`).
2. `monthlyRate = basis == ANNUAL ? rate.divide(12, 8, HALF_UP) : rate.setScale(8)`.
3. `totalInterest = Money.scale(principal × monthlyRate × tenureMonths ÷ 100)` (one rounding, at the end).
4. `totalReceivable = Money.scale(principal + totalInterest)`.

**`ScheduleGenerator.generate`** (rules 2–9, 15)
1. `interest = InterestCalculator.flat(...)`; `interestMethod != FLAT` → `INTEREST_METHOD_UNSUPPORTED`.
2. `startDate = disbursedOn + 1`; `endDate = disbursedOn.plusMonths(tenureMonths)`.
3. Due dates:
   - DAILY: every `d` in `[startDate, endDate]` with `isCollectionDay(d)`.
   - Other: `firstDueDate` required, `> disbursedOn`, `≤ endDate` (`FIRST_DUE_INVALID`). For `k = 0, 1, 2…`:
     `due = firstDueDate.plusDays(7k)` / `plusDays(14k)` / `plusMonths(k)`; stop when `due > endDate`; add as is
     (no calendar check, rule 5).
   - `isCollectionDay(d)` (DAILY only) = not (`skipSundays` and `d` is Sunday) and not (`skipHolidays` and
     `calendar.isHoliday(d)`).
4. `n = dates.size()`; `n == 0` → `SCHEDULE_EMPTY`.
5. `instalment = totalReceivable ÷ n` HALF_UP 2; `last = totalReceivable − (n−1) × instalment`; `instalment ≤ 0` or `last ≤ 0` →
   `SCHEDULE_TOO_SMALL`.
6. `principalPerRow = principal ÷ n` HALF_UP 2; `interestPerRow = instalment − principalPerRow`; last row as rule 9.
7. Return the result; the result's `endDate` is the window end.

**`ScheduleService.preview`** (quote; rules 10–13), `@Transactional(readOnly = true)`
1. `terms = productCatalog.termsOf(productId)`; `terms.loanType() != user.loanType()` → 404 `Product`
   (`ProductCatalog` throws 404 for unknown; inactive is checked here through the new `ProductTerms.active`).
2. Amount: `ProductValidator.isWholeRupees` → `WHOLE_RUPEES`; outside `[minAmount, maxAmount]` → `AMOUNT_OUT_OF_RANGE`.
3. `tenureMonths ∉ productCatalog.tenuresFor(productId, amount)` → `TENURE_NOT_ALLOWED`.
4. `frequency` default DAILY; `∉ terms.allowedFrequencies()` → `FREQUENCY_NOT_ALLOWED`.
5. Rate: start with product rate / basis, `rateSource = PRODUCT`. If the body carries `interestRate` or
   `rateBasis` and `terms.allowRateOverride()` and `user.hasAction(LOAN_RATE_OVERRIDE)`: apply rule 11 checks,
   `rateSource = OVERRIDE` when the value differs from the product. Otherwise ignore the body values.
6. `disbursedOn` default `AppTime.today(clock)`; after today → `DATE_IN_FUTURE`.
7. Calendar: `new CalendarServiceCollectionCalendar(calendarService, stateId)` (holiday lookups only happen
   when `skipHolidays` is on).
8. `ScheduleGenerator.generate(...)` → map to `QuoteResponse`; `rows` only when `includeRows`.

**`ScheduleService.write`** (rule 14), `@Transactional`
1. `repository(loanType).existsByLoanId(loanId)` → 409 `SCHEDULE_EXISTS` (`ConflictException`).
2. `result = ScheduleGenerator.generate(request)`.
3. `saveAll` one `BusinessLoanInstallment` / `GroupLoanInstallment` per row: `loanId, seqNo, dueDate,
   principalDue, interestDue, amountDue, paidAmount = 0, status = PENDING`; `created_by` is filled by
   `AuditedEntity` from the security context (the migration tooling runs as the system user 1).
4. Return `result` so the caller copies `totalInterest, totalReceivable, instalmentAmount, instalmentCount,
   startDate, endDate` onto `loan_account` in the same transaction.

**Worked example (synthetic, test U6):** 100 000.00 at 1.5 % MONTHLY, 12 months, DAILY, both flags off,
disbursed 2026-01-15. Interest 18 000.00; total 118 000.00; window 2026-01-16 → 2027-01-15 = 365 rows;
instalment 323.29; last 322.44 (364 × 323.29 = 117 677.56); principal per row 273.97, last 274.92; interest per
row 49.32, last 47.52. Sums: 100 000.00 / 18 000.00 / 118 000.00.

**Worked example (group, test U8):** 30 000.00 at 2 % MONTHLY, 12 months, WEEKLY, disbursed Mon 2026-01-12,
`firstDueDate` Wed 2026-01-14. Interest 7 200.00; total 37 200.00; end 2027-01-12; dates 2026-01-14 … 2027-01-06 =
52 rows; instalment 715.38; last 715.62.

## 9. Screens

| Item | Detail |
|---|---|
| Screen | `frontend/src/features/ledger/quote/EmiCalculatorPage.tsx`: product picker (`GET /api/products`, default product preselected), amount, tenure buttons from the chosen product's range for the amount (as legacy `LoanDetails.jsx`), frequency (only when the product allows more than DAILY), disbursement date (default today), optional rate / basis fields shown only when the product allows override **and** the user holds `loan.rate.override`; result card and a "Show instalments" table (`includeRows`) |
| Shared pieces | `quoteApi.ts` (`quote(body)`), `useQuote` hook (debounced 400 ms, sequence-guarded like legacy `LoanDetails.jsx:94-125`), `QuoteBox.tsx` (result card; `data-testid="quote-box"`). T-34 / T-41 embed `QuoteBox` + `useQuote` in their application forms |
| Route + required action | `/app/tools/emi-calculator`, `RequireAction('loan.quote')` |
| Menu entry | `menu_item` row `emi-calculator` (V11, permission `loan.quote`) and `app/appRoutes.ts`, as T-06 (open question 2) |
| i18n | Labels through the T-00 i18n files and the shared money / date formatters |
| Replaces legacy screens | Quote box of `fe-main/src/LoanApplication/LoanDetails.jsx:337-347` (legacy has no stand-alone calculator) |

## 10. Edge cases

- Disbursed on the 29th/30th/31st: `plusMonths` clamps to the month end; test U4.
- Leap year inside the window: a 12-month DAILY loan disbursed 2027-12-31 has 366 rows (test U5).
- `skipSundays` on with DAILY: the count drops (2026-01-15 + 12 months → 313 rows); every `due_date` is Mon–Sat.
- `skipHolidays` on, holiday on the first or last day of the window: the window shrinks; the last row still
  carries the remainder.
- MONTHLY from the 31st: anchors are `firstDueDate.plusMonths(k)`, so 31 Jan, 28 Feb, 31 Mar, 30 Apr… and never
  drift to the 28th (test U9). Legacy's `previous.plusMonths(1)` drifted.
- Non-daily anchor on a holiday or Sunday: the row keeps that date (rule 5); the collection screen (T-20) shows
  it as due that day.
- Tiny principal where the last row would be ≤ 0 → `SCHEDULE_TOO_SMALL` (a product's `minAmount` normally prevents it).
- Quote with rate fields by a user without `loan.rate.override`: silently product rate, `rateSource = PRODUCT`
  (200, not 403), as legacy.
- Product of the other workspace: 404, so a business user cannot quote a group product.
- `write` twice for the same loan: second call 409; the first rows are untouched.
- Daily quote for a 36-month loan is about 1 095 rows; `includeRows` is opt-in so the application form never
  fetches them.

## 11. Tests

**Backend unit** (`backend/src/test/java/com/shreenidhi/microfin/ledger/schedule/`)
| ID | Class/method | Given / When / Then |
|---|---|---|
| U1 | `InterestCalculatorTest.monthlyFlat` | 100000, 1.5 MONTHLY, 12 → interest 18000.00, total 118000.00 |
| U2 | `InterestCalculatorTest.annualDividesBy12AtScale8` | 100000, 18 ANNUAL, 12 → monthlyRate 1.50000000, interest 18000.00; 50000, 14 ANNUAL, 10 → monthlyRate 1.16666667, interest 5833.33 (legacy-identical) |
| U3 | `InterestCalculatorTest.rejectsNonPositive` | principal 0, rate 0, tenure 0 → IllegalArgumentException each |
| U4 | `ScheduleGeneratorTest.windowClampsMonthEnd` | disbursed 2026-01-31, 1 month DAILY → start 2026-02-01, end 2026-02-28, 28 rows |
| U5 | `ScheduleGeneratorTest.leapYearDaily` | disbursed 2027-12-31, 12 months → 366 rows (2028 leap) |
| U6 | `ScheduleGeneratorTest.dailyRoundingLastRow` | worked example 1 → 365 rows, 323.29 × 364 + 322.44; columns sum to 100000.00 / 18000.00 / 118000.00; every row principal + interest = amount |
| U7 | `ScheduleGeneratorTest.everyRowBalances` | loop over 200 synthetic (principal, rate, basis, tenure, frequency, flags) combinations → sums hold, no row ≤ 0 |
| U8 | `ScheduleGeneratorTest.weeklyFromFirstDue` | worked example 2 → 52 rows, 715.38 / last 715.62, all Wednesdays |
| U9 | `ScheduleGeneratorTest.monthlyAnchoredOnDate` | firstDue 2026-01-31, 6 months → 31 Jan, 28 Feb, 31 Mar, 30 Apr, 31 May, 30 Jun |
| U10 | `ScheduleGeneratorTest.deterministic` | same request twice → equal results |
| U11 | `ScheduleGeneratorTest.skipSundaysDaily` | flags on, 2026-01-15 + 12 months → no Sunday due dates; count 313 |
| U12 | `ScheduleGeneratorTest.weeklyIgnoresCalendarFlags` | flags on, fake calendar marks one Wednesday a holiday → that row stays on the Wednesday; count unchanged |
| U13 | `ScheduleGeneratorTest.emptyAndTooSmall` | every day a holiday → `SCHEDULE_EMPTY`; principal 1.00 over 365 days → `SCHEDULE_TOO_SMALL` |
| U14 | `ScheduleGeneratorTest.firstDueValidation` | WEEKLY without firstDue, firstDue = disbursedOn, firstDue > end → `FIRST_DUE_INVALID` |
| U15 | `ScheduleServiceTest.rateOverrideRules` (Mockito `ProductCatalog`, `CurrentUser`) | no permission → PRODUCT; permission but product flag off → PRODUCT; both → OVERRIDE; rate 11 MONTHLY → `RATE_OUT_OF_RANGE`; basis only → `RATE_REQUIRED` |
| U16 | `ScheduleServiceTest.productChecks` | other workspace → NotFound; 1000.50 → `WHOLE_RUPEES`; tenure 7 → `TENURE_NOT_ALLOWED`; WEEKLY on business → `FREQUENCY_NOT_ALLOWED`; tomorrow → `DATE_IN_FUTURE` |
| U17 | `ArchitectureTest` (extend) | `..ledger.schedule..` depends on no `..business..` / `..group..` class and on no `..core..domain..` class (holidays only through `CalendarService`) |

**Backend integration (Testcontainers)**, `ledger/schedule/QuoteControllerIT`, `ScheduleServiceWriteIT`
| ID | Call | User/action | Expected |
|---|---|---|---|
| I1 | `POST /api/loans/quote` default BUSINESS product, 100000, 12 | business user with `loan.quote` | 200; totals as U6; `instalmentCount` 365 (fixed test clock 2026-01-15); `rows` absent |
| I2 | same with `includeRows: true` | same | 200; 365 rows; `rows[364].amountDue = 322.44` |
| I3 | `POST /api/loans/quote` | user without `loan.quote` | 403 |
| I4 | quote with `interestRate: 2` | user with `loan.quote` only, product `allowRateOverride = 1` | 200, `rateSource = PRODUCT`, `interestRate = 1.5` |
| I5 | quote with `interestRate: 2` | user with `loan.quote` + `loan.rate.override` | 200, `rateSource = OVERRIDE`, interest 24000.00 |
| I6 | quote GROUP product from a BUSINESS workspace token | business user | 404 |
| I7 | quote with `tenureMonths: 7` | business user | 400 `TENURE_NOT_ALLOWED` |
| I8 | quote GROUP product, WEEKLY, `firstDueDate` next Wednesday | group user | 200, 52 rows when `includeRows` |
| I9 | V11 seeds | — | `permission` has `loan.quote` (SCREEN) and `loan.rate.override` (API); ADMIN holds both |
| I10 | `ScheduleService.write(BUSINESS, loanId, req)` for a loan inserted by the test | system user | 365 `sn_business.loan_installment` rows, `seq_no` 1..365 unique, `status = PENDING`, `paid_amount = 0`, sums as U6 |
| I11 | `write` again for the same loan | — | 409 `SCHEDULE_EXISTS`; row count still 365 |
| I12 | `write(GROUP, …)` | — | rows land in `sn_group.loan_installment`, none in `sn_business` |
| I13 | quote on a product with `skipHolidays = 1` and one national holiday inside the window (added through `CalendarService.addHoliday`) | business user | `instalmentCount` 364 |

**Playwright (`frontend/e2e/T-09-emi-calculator.spec.ts`)** (API mocked with `page.route`, session seeded in
`sn.session` as the T-32 spec does)
| ID | User | Steps | Expected |
|---|---|---|---|
| P1 | holds `loan.quote` | open `/app/tools/emi-calculator` | page renders; default product preselected; menu shows "EMI Calculator" |
| P2 | without `loan.quote` | open the route | redirected to `/unauthorized`; no menu entry |
| P3 | holds `loan.quote` | enter 100000, pick 12 months | one debounced `POST /api/loans/quote`; quote box shows ₹323.29 per day, total ₹1,18,000.00, 365 instalments, last ₹322.44 |
| P4 | same | type 100000 then quickly 150000 | only the last response is shown (sequence guard) |
| P5 | same | server returns 400 `TENURE_NOT_ALLOWED` | error text in the quote box, no stale figures |
| P6 | holds `loan.quote` only | product has `allowRateOverride` | rate fields hidden |
| P7 | holds both | same product | rate fields visible; changing the rate re-quotes; "Custom rate" badge when `rateSource = OVERRIDE` |
| P8 | same | click "Show instalments" | request has `includeRows: true`; table lists seq, date, principal, interest, amount |

**Manual** (only what can't be automated)
| ID | Steps | Expected |
|---|---|---|
| M1 | Owner compares three synthetic business loans (12/15/18 months; mid-month, month-end and leap-year windows) against the legacy quote on the test tenant | totals equal to the paisa; daily EMI equal; the only difference is the remainder on the last row |

## 12. Rollback

Code: revert the PR. DB:
```sql
DELETE rs FROM sn_core.role_phone_bar rs JOIN sn_core.menu_item m ON m.id = rs.menu_item_id
 WHERE m.item_key = 'emi-calculator';
DELETE FROM sn_core.menu_item WHERE item_key = 'emi-calculator';
DELETE rp FROM sn_core.role_permission rp JOIN sn_core.permission p ON p.id = rp.permission_id
 WHERE p.code IN ('loan.quote', 'loan.rate.override');
DELETE FROM sn_core.permission WHERE code IN ('loan.quote', 'loan.rate.override');
DELETE FROM sn_core.flyway_schema_history WHERE version = '11';
```
Data impact: none in production until T-35 / T-44 disburse through `ScheduleService.write`; `loan_installment`
rows written by tests live in test containers only.

## 13. Docs to update (docs-sync)
- [x] `docs/base/database.md` (V11 permission and menu rows; `loan_installment` written by T-09)  - [x] `docs/base/api.md` (`POST /api/loans/quote`)  - [x] `docs/base/screens.md` (EMI Calculator)
- [x] `docs/architecture.md` (`ledger.schedule` package, `CollectionCalendar`)  - [x] `docs/KNOWN_GAPS.md` (19: duplicate enums)
- [x] `docs/base/open-questions.md`: R1, R2, R3, S1, S2 closed by this spec; S3, S4, S5 stay with T-44

## 14. Assumptions

1. **Flyway number V11**, the next free number after T-06; T-23 and T-25 take later numbers at build time.
2. **`loan.rate.override` is defined here** although the T-32 spec deferred "override by permission" to T-34: the
   quote needs the rule now, and T-34 / T-41 reuse the same code instead of seeding their own.
3. **Monthly series anchored on the first due date** (`firstDueDate.plusMonths(k)`), same date each month, as
   legacy. "Same weekday" monthly scheduling (question S4) is not built; T-44 can add a `MonthlyAnchor` option if
   the owner chooses it.
4. **The window end is `disbursedOn + tenureMonths`** for both loan types (section 4, row 4).
5. **Holiday state** comes from the caller (`stateId` of the loan's branch); the quote lets the screen send it
   and defaults to national holidays only.
6. **Rounding stays in paise** (D-02); no whole-rupee rounding of the daily EMI (R3).
7. **The quote is unaudited**; it is a read with no side effects.
8. **`ScheduleService.write` has no HTTP endpoint**; disbursement tickets call it inside their transaction.
9. **Menu entry** is the V11 `menu_item` row, since T-06 merged before this ticket.
10. **Duplicate enums** (`ledger.domain` vs `core.products.api` for `RateBasis`, `InterestMethod`,
    `RepaymentFrequency`) are bridged by `LedgerEnums`, not merged, to keep the change inside the ticket
    (KNOWN_GAPS 19).

## 15. Open questions

All four answered by the owner on 2026-12-11; recorded here for the build.

1. **`loan.quote` seed:** ADMIN only in V11. It is role-based like every permission: an admin grants it to other
   roles on the Roles screen; T-34 / T-41 may seed their roles' grants in their own migrations.
2. **Menu entry:** the "EMI Calculator" link in the left side menu (and the phone "More" list) is added to the
   static list in `frontend/src/app/menu.tsx` now; T-06 moves it into the `menu_item` table when it is built.
3. **Non-daily due date on a holiday or Sunday:** keep the date. Never move it later, never spread the amount
   (rule 5).
4. **Window end:** one rule for both loan types, `disbursedOn + tenureMonths`; T-13 lists the month-end loans
   whose day count differs from legacy by one.
