# T-09 Spec Checklist

| item | spec line | code file:line | test file:line | done |
|---|---|---|---|---|
| **Core precision & invariants:** `Money` scale 2 `HALF_UP`, 360-day year (`12 × 30`), generator writes `paid_amount = 0` only (no balance changes) | spec §2 L33–35 | — | — | no |
| **Rule 1:** Flat interest (`totalInterest = principal × monthlyRate × tenureMonths ÷ 100` HALF_UP 2; `MONTHLY` → rate, `ANNUAL` → `rate ÷ 12` scale 8 HALF_UP; `totalReceivable = principal + totalInterest`; non-`FLAT` → `INTEREST_METHOD_UNSUPPORTED`) | spec §2 L37–41, §8 L211–215 | — | — | no |
| **Rule 2:** Loan window `startDate = disbursedOn + 1 day`, `endDate = disbursedOn.plusMonths(tenureMonths)` for both loan types | spec §2 L42–45, §8 L219 | — | — | no |
| **Rule 3:** `DAILY` due dates on every collection day in `[startDate, endDate]`, skipping Sundays when `skipSundays` and holidays when `skipHolidays` | spec §2 L46–49, §8 L221, L225–226 | — | — | no |
| **Rule 4:** `WEEKLY`/`FORTNIGHTLY`/`MONTHLY` anchors from caller `firstDueDate` (`+7k`, `+14k`, `.plusMonths(k)` while `≤ endDate`; `firstDueDate` required, `> disbursedOn`, `≤ endDate` else `FIRST_DUE_INVALID`) | spec §2 L50–54, §8 L222–224 | — | — | no |
| **Rule 5:** Non-daily due dates never shift on Sundays or holidays; `Result.endDate` is always window end | spec §2 L55–58, §8 L223–224, L231 | — | — | no |
| **Rule 6:** Holidays fetched via `CalendarService.isHoliday(date, stateId)` (`CollectionCalendar`); never query `holiday` table directly | spec §2 L59–61, §6 L187 | — | — | no |
| **Rule 7:** Instalment count `n = dates.size()`; `n == 0` → 400 `SCHEDULE_EMPTY` | spec §2 L62, §8 L227 | — | — | no |
| **Rule 8:** Instalment amount `totalReceivable ÷ n` HALF_UP 2; row `n` gets `totalReceivable − (n−1) × instalmentAmount`; `last ≤ 0` → 400 `SCHEDULE_TOO_SMALL`; rows sum to `totalReceivable` | spec §2 L63–66, §8 L228–229 | — | — | no |
| **Rule 9:** Principal/interest split per row (`principal ÷ n` HALF_UP 2, `interest = instalment − principal`, last row carries remainder); paise only (no whole-rupee rounding) | spec §2 L67–71, §8 L230 | — | — | no |
| **Rule 10:** Product input checks via `ProductCatalog`: `ProductValidator.isWholeRupees` (`WHOLE_RUPEES`), `[minAmount, maxAmount]` (`AMOUNT_OUT_OF_RANGE`), `tenuresFor(productId, amount)` (`TENURE_NOT_ALLOWED`), `allowedFrequencies` (`FREQUENCY_NOT_ALLOWED`), `disbursedOn ≤ AppTime.today(clock)` (`DATE_IN_FUTURE`) | spec §2 L72–76, §8 L236–238, L242 | — | — | no |
| **Rule 11:** Rate override on quote: honoured only when product `allowRateOverride` AND caller holds `loan.rate.override`; else silent fallback to product (`rateSource = PRODUCT`); honoured rate `> 0` and `≤ 10` (MONTHLY) / `≤ 120` (ANNUAL) (`RATE_OUT_OF_RANGE`); basis without rate → `RATE_REQUIRED` | spec §2 L77–82, §8 L239–241 | — | — | no |
| **Rule 12:** Quote `disbursedOn` defaults to `AppTime.today(clock)` (IST); schedule starts next day | spec §2 L83–84, §8 L242 | — | — | no |
| **Rule 13:** Quote product must belong to `CurrentUser.loanType()` and be active/known, else 404 `Product`; actor only from `CurrentUser` | spec §2 L85–86, §8 L234–235 | — | — | no |
| **Rule 14:** `ScheduleService.write(LoanType, loanId, req)` checks `existsByLoanId` → 409 `SCHEDULE_EXISTS`, inserts `PENDING` rows with `paidAmount = 0`, `seqNo` 1..n in one `@Transactional`, returns `ScheduleResult` | spec §2 L87–90, §8 L247–254 | — | — | no |
| **Rule 15:** `InterestCalculator` & `ScheduleGenerator` are pure and deterministic (no DB, no `Clock`) | spec §2 L91–92 | — | — | no |
| **Migration `V13`:** `V13__T-09_loan_quote_permissions.sql` inserts `loan.quote` (`SCREEN`, sort 300) & `loan.rate.override` (`API`, sort 301), both `BOTH`, `scope_applies 0`, granted to `ADMIN` scope `ALL` | spec §5 L142–161 | `backend/src/main/resources/db/migration/V13__T-09_loan_quote_permissions.sql` | — | pending |
| **Backend symbols (§6):** `InterestCalculator`, `InterestResult`, `ScheduleRequest`, `CollectionCalendar`, `CalendarServiceCollectionCalendar`, `ScheduleGenerator`, `ScheduleResult`, `ScheduleRow`, `ScheduleService`, `ScheduleException`, `LedgerEnums`, `LoanPermissions`, `QuoteRequestDto`, `QuoteResponse`, `QuoteController`, `LoanInstallmentRepository.existsByLoanId` | spec §6 L182–198 | — | — | no |
| **Endpoint:** `POST /api/loans/quote` with `@PreAuthorize("hasAuthority('loan.quote')")`, unaudited read, `rows` omitted unless `includeRows = true`, problem-details error codes | spec §7 L201–207 | — | — | no |
| **Frontend symbols & screen (§9):** `quoteApi.ts`, `useQuote` (400 ms debounce + sequence guard), `QuoteBox.tsx` (`data-testid="quote-box"`), `EmiCalculatorPage.tsx` (default product preselected, tenure buttons, conditional frequency & override rate fields, "Show instalments" toggle), route `/app/tools/emi-calculator` (`RequireAction('loan.quote')`), static menu entry `"EMI Calculator"` in `menu.tsx`, EN i18n keys | spec §9 L267–274 | — | — | no |
| **U1:** `InterestCalculatorTest.monthlyFlat` — `100000`, `1.5 MONTHLY`, `12` → interest `18000.00`, total `118000.00` | spec §11 L300 | — | — | no |
| **U2:** `InterestCalculatorTest.annualDividesBy12AtScale8` — `100000, 18 ANNUAL, 12` → `1.50000000 / 18000.00`; `50000, 14 ANNUAL, 10` → `1.16666667 / 5833.33` | spec §11 L301 | — | — | no |
| **U3:** `InterestCalculatorTest.rejectsNonPositive` — principal `0`, rate `0`, tenure `0` → `IllegalArgumentException` each | spec §11 L302 | — | — | no |
| **U4:** `ScheduleGeneratorTest.windowClampsMonthEnd` — `2026-01-31`, `1` month `DAILY` → start `2026-02-01`, end `2026-02-28`, `28` rows | spec §11 L303 | — | — | no |
| **U5:** `ScheduleGeneratorTest.leapYearDaily` — `2027-12-31`, `12` months → `366` rows (2028 leap) | spec §11 L304 | — | — | no |
| **U6:** `ScheduleGeneratorTest.dailyRoundingLastRow` — worked example 1 (`100000`, `1.5 MONTHLY`, `12`, `2026-01-15`) → `365` rows, `323.29 × 364 + 322.44`, sums `100000.00 / 18000.00 / 118000.00`, every row `principal + interest = amount` | spec §11 L305 | — | — | no |
| **U7:** `ScheduleGeneratorTest.everyRowBalances` — 200 synthetic `(principal, rate, basis, tenure, frequency, flags)` combinations → sums hold, no row `≤ 0` | spec §11 L306 | — | — | no |
| **U8:** `ScheduleGeneratorTest.weeklyFromFirstDue` — worked example 2 (`30000`, `2 MONTHLY`, `12`, `WEEKLY`, disbursed Mon `2026-01-12`, firstDue Wed `2026-01-14`) → `52` rows, `715.38` / last `715.62`, all Wednesdays | spec §11 L307 | — | — | no |
| **U9:** `ScheduleGeneratorTest.monthlyAnchoredOnDate` — firstDue `2026-01-31`, `6` months → `31 Jan, 28 Feb, 31 Mar, 30 Apr, 31 May, 30 Jun` | spec §11 L308 | — | — | no |
| **U10:** `ScheduleGeneratorTest.deterministic` — same request twice → equal results | spec §11 L309 | — | — | no |
| **U11:** `ScheduleGeneratorTest.skipSundaysDaily` — flags on, `2026-01-15 + 12` months → no Sunday due dates, count `313` | spec §11 L310 | — | — | no |
| **U12:** `ScheduleGeneratorTest.weeklyIgnoresCalendarFlags` — flags on, Wednesday holiday → stays on Wednesday, count unchanged | spec §11 L311 | — | — | no |
| **U13:** `ScheduleGeneratorTest.emptyAndTooSmall` — all days holiday → `SCHEDULE_EMPTY`; principal `1.00` over `365` days → `SCHEDULE_TOO_SMALL` | spec §11 L312 | — | — | no |
| **U14:** `ScheduleGeneratorTest.firstDueValidation` — WEEKLY without `firstDueDate`, `firstDueDate = disbursedOn`, `firstDueDate > end` → `FIRST_DUE_INVALID` | spec §11 L313 | — | — | no |
| **U15:** `ScheduleServiceTest.rateOverrideRules` — no permission → `PRODUCT`; flag off → `PRODUCT`; both → `OVERRIDE`; `11 MONTHLY` → `RATE_OUT_OF_RANGE`; basis only → `RATE_REQUIRED` | spec §11 L314 | — | — | no |
| **U16:** `ScheduleServiceTest.productChecks` — other workspace (and inactive product) → `NotFoundException`; `1000.50` → `WHOLE_RUPEES`; tenure `7` → `TENURE_NOT_ALLOWED`; `WEEKLY` on business → `FREQUENCY_NOT_ALLOWED`; tomorrow → `DATE_IN_FUTURE` | spec §11 L315 | — | — | no |
| **U17:** `ArchitectureTest` — `..ledger.schedule..` depends on no `..business..` / `..group..` and on no `..core..domain..` class | spec §11 L316 | — | — | no |
| **I1:** `QuoteControllerIT` — `POST /api/loans/quote` default BUSINESS product, `100000`, `12` with `loan.quote` (fixed clock `2026-01-15`) → 200, U6 totals, `instalmentCount = 365`, `rows` absent | spec §11 L321 | — | — | no |
| **I2:** `QuoteControllerIT` — same with `includeRows: true` → 200, `365` rows, `rows[364].amountDue = 322.44` | spec §11 L322 | — | — | no |
| **I3:** `QuoteControllerIT` — `POST /api/loans/quote` without `loan.quote` → 403 | spec §11 L323 | — | — | no |
| **I4:** `QuoteControllerIT` — `interestRate: 2`, `allowRateOverride = 1`, caller with `loan.quote` only → 200, `rateSource = PRODUCT`, `interestRate = 1.5` | spec §11 L324 | — | — | no |
| **I5:** `QuoteControllerIT` — `interestRate: 2`, caller with `loan.quote` + `loan.rate.override` → 200, `rateSource = OVERRIDE`, `totalInterest = 24000.00` | spec §11 L325 | — | — | no |
| **I6:** `QuoteControllerIT` — GROUP product (and inactive/unknown) from BUSINESS token → 404 | spec §11 L326 | — | — | no |
| **I7:** `QuoteControllerIT` — `tenureMonths: 7` → 400 `TENURE_NOT_ALLOWED` | spec §11 L327 | — | — | no |
| **I8:** `QuoteControllerIT` — GROUP product, `WEEKLY`, `firstDueDate` next Wednesday → 200, `52` rows when `includeRows` | spec §11 L328 | — | — | no |
| **I9:** `QuoteControllerIT` — V13 seeds: `permission` has `loan.quote` (`SCREEN`) and `loan.rate.override` (`API`), `ADMIN` holds both; `PermissionCatalogueConsistencyTest` & `EndpointSecurityTest` pass | spec §11 L329 | — | — | no |
| **I10:** `ScheduleServiceWriteIT` — `write(BUSINESS, loanId, req)` → `365` `sn_business.loan_installment` rows, `seq_no` `1..365` unique, `status = PENDING`, `paid_amount = 0`, sums as U6 | spec §11 L330 | — | — | no |
| **I11:** `ScheduleServiceWriteIT` — second `write` for same loan → 409 `SCHEDULE_EXISTS`; row count stays `365` | spec §11 L331 | — | — | no |
| **I12:** `ScheduleServiceWriteIT` — `write(GROUP, ...)` → rows land in `sn_group.loan_installment`, none in `sn_business` | spec §11 L332 | — | — | no |
| **I13:** `QuoteControllerIT` — `skipHolidays = 1` + one national holiday via `CalendarService.addHoliday` → `instalmentCount = 364` | spec §11 L333 | — | — | no |
| **P1:** Playwright `T-09-emi-calculator.spec.ts` — user holds `loan.quote`: `/app/tools/emi-calculator` renders, default product preselected, menu shows `"EMI Calculator"` | spec §11 L339 | — | — | no |
| **P2:** Playwright — user without `loan.quote` opens `/app/tools/emi-calculator` → redirected to `/unauthorized`, no menu entry | spec §11 L340 | — | — | no |
| **P3:** Playwright — enter `100000`, pick `12` months → debounced `POST /api/loans/quote`, quote box shows `₹323.29` per day, total `₹1,18,000.00`, `365` instalments, last `₹322.44` | spec §11 L341 | — | — | no |
| **P4:** Playwright — type `100000` then quickly `150000` → only last response shown (sequence guard) | spec §11 L342 | — | — | no |
| **P5:** Playwright — server returns 400 `TENURE_NOT_ALLOWED` → error text in quote box, no stale figures | spec §11 L343 | — | — | no |
| **P6:** Playwright — `loan.quote` only on product with `allowRateOverride` → rate fields hidden | spec §11 L344 | — | — | no |
| **P7:** Playwright — `loan.quote` + `loan.rate.override` → rate fields visible, edit re-quotes, `"Custom rate"` badge when `rateSource = OVERRIDE` | spec §11 L345 | — | — | no |
| **P8:** Playwright — click `"Show instalments"` → request payload has `includeRows: true`, table lists seq, date, principal, interest, amount | spec §11 L346 | — | — | no |

