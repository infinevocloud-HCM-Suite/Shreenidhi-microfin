# Open questions: decisions that make the new system flexible and robust

> **Status: DRAFT** (written 2026-12-03). Found by reading the legacy backend (`be-main`, `be-gl`), the legacy
> frontend (`fe-main`, `fe-gl`), the System Review tabs in [review/](../review/), and the two drafts
> [architecture.md](../architecture.md) and [features.md](features.md). Every row is something the legacy code
> decides silently (or not at all) and the drafts do not yet settle. Answers go into the drafts and the specs.
>
> Citations are legacy paths under `src/main/java/sreenidhi/microfinanceSystem/` (backend) or `src/` (frontend).
> No customer data or secrets are copied here.

**How to read:** *Legacy today* is what the code does. *Suggestion* is a starting point, not a decision.
**Blocks** names the first ticket that cannot be specced without the answer. Rows marked ★ should be answered
first: they shape the database or the money rules.

## Answered so far (owner, 2026-12-03)

| Question | Decision |
|---|---|
| R1 interest | **As legacy:** flat on the original amount, monthly rate × months; annual ÷ 12. Day count only for the daily business schedule |
| R2, R3 rounding | **Agreed:** last instalment carries the difference. Legacy: daily EMI = total ÷ days to paise, remainder uncollected until the last payment (`be-gl util/EmiCalculator.java:52`) |
| C1 allocation | **As legacy:** penalty first, then oldest instalment. Keep the **"apply to EMI only"** toggle |
| N1–N4 penalty | **Configurable in Loan Settings** (per loan type): rule type, slabs, grace, cap, start date for migrated loans |
| N5 overdue / NPA | **Days in Loan Settings** |
| F1, F2 closing with money owed | **Admin only**, recorded as a **write-off with a comment** (new status WRITTEN_OFF; shortfall as a charge) |
| I1 one person across loan types | **No.** Business customers and group members are two separate systems with no match |
| B1 agent allocation | **Per loan**, as legacy |
| C3 back-dating receipts | **Limit (days) in Loan Settings / product** |
| P1 loan products | **Yes:** `loan_product` table; one default product per loan type carrying today's settings, so the first release behaves as legacy |
| C6 cash handover | **Yes:** agent-to-branch cash handover with matching and a cash-in-hand limit in settings; table designed with the ledger, screen may come later |
| O1 time | **IST everywhere** |
| O2 numbers | **Readable receipt and loan numbers**, format `<branch>/<FY>/<seq>`, pattern kept in settings |
| D4, D5 language and formats | **As today by default** (English screens, the existing Hindi labels on the business form, Indian number grouping), built on an i18n framework so Kannada or a per-user language can be added without code changes |
| S1 daily collection days | **Every calendar day, as legacy** (decision 3). Product flags for Sundays and holidays exist but are off; non-daily due dates never move for a Sunday or holiday (S2; T-09) |
| F3 foreclosure rebate | **Server computes;** override with permission within a cap; approval by branch manager or admin (decision 2) |
| B1 agent link questions (features Q7–Q9) | Manager moves loans, agents request; agents see own loans only; temporary cover ends by date, manager can end early |
| Migration figure (decision 9) | **Decide loan by loan** from the difference list, with the choice and reason recorded |
| O3 Android app | **As legacy:** Capacitor wrap, APK downloaded from the web portal, same app id, HTTPS only |
| Trials (Q9) | Migration trials on the owner's local machine from a restored dump, run from the IDE |
| N3, N4, N5, N7, Q8 | Private files from the start; business first; copy every loan; final copy by a named person over VPN or jump box; release only after approval |
| P8, P9 fee and amount, group loans (2026-12-31) | **As T-35:** GST from the product, other % and waive by permission; fee collected separately; disbursed amount never above sanctioned, lower only with permission (T-44) |
| S3, S4, S5 meeting day, group loans (2026-12-31) | Disburse on the centre's meeting day (any day for `DAILY`); monthly EMI on the **same nth weekday**; back-dating to a past meeting day within the product limit, never future (T-44) |

## 1. Interest, EMI and rounding

| # | Question | Legacy today | Suggestion | Blocks |
|---|---|---|---|---|
| ★ R1 | Interest is **flat on the original amount** (amount × monthly rate × months ÷ 100; annual ÷ 12). Keep flat? Where does a day count apply at all (daily EMI count, foreclosure, part-period)? "360-day basis" in CLAUDE.md must be stated as 30-day months, 12 months, so it matches | `be-gl util/EmiCalculator.java:30-37`; no day basis anywhere | Flat, 30/360. Day count only for the daily business schedule and part-period foreclosure | T-09 |
| ★ R2 | Who absorbs the **rounding remainder** when total ÷ instalments does not divide? Last instalment, first, or nobody (legacy: nobody, so instalments do not sum to the total) | Business `EmiCalculator.java:38-46`; group `LoanEmiServiceImpl.java:118-127` | Last instalment takes the difference; principal + interest must equal the EMI on every row | T-09 |
| R3 | Round EMI to **paise or whole rupees**? Field cash is whole rupees | HALF_UP to paise | Whole rupees for the daily business EMI; paise allowed on group EMI unless you say otherwise | T-09 |
| R4 | Should interest be **reducing balance** for any product in future? | No | Store `interest_method` on `loan_account` from day one (FLAT only for now) so it can be added without a schema change | T-07 |
| R5 | Migrated old group loans with "one-time" interest: show and keep as is? | Label "% one-time" (`fe-gl utils/interestRateLabel.js:6-13`) | Keep their figures; mark `interest_method = ONE_TIME_LEGACY` | T-14 |

## 2. Loan terms, limits and products

| # | Question | Legacy today | Suggestion | Blocks |
|---|---|---|---|---|
| ★ P1 | Are **loan products / schemes** needed (several rate + tenure + fee plans per loan type), or one setting per loan type as today? `loan_scheme_id` exists in legacy with no feature | One `loan_settings` row per loan type (`LoanSettingsServiceImpl.java`) | Build a `loan_product` table now (one default product per loan type). Cheap now, costly to add later | T-07, C1 |
| P2 | Do settings apply **per branch** or globally? | Global | Global, with product per branch possible later via product→branch mapping | C1 |
| P3 | When a setting changes, does it apply to **new loans only**? Can a change be **future-dated**? | New loans only; history kept; grace days read "as in force" per month | New loans only; effective-from date on each change | C3 |
| P4 | Hard caps in code: monthly rate ≤ 10 %, annual ≤ 120 %, grace 0–28 days, tenure 1–60 months, no minimum amount. Are these **policy** (admin-editable) or **regulatory** (fixed)? Is a minimum amount needed? | `LoanSettingsServiceImpl.java:151-174, 265-300`; `fe-gl LoanDetails.jsx:90` | Regulatory caps fixed in code; policy limits in settings; add minimum amount | C1 |
| P5 | Should the new app **seed defaults** (legacy: 1.5 %/month, max ₹3,00,000, fee 5 % / 3 %, penalty ₹500 / ₹0) or refuse to work until an admin sets them? | Seeds on first run (`LoanSettingsServiceImpl.java:69-107`) | No seed; the Loan Settings screen must be completed before the first application | C1 |
| P6 | Default tenure on the form: shortest, longest, or none? | Group pre-selects the **longest** (`fe-gl ApplyNewLoanModal.jsx:177-187`) | None; user must choose | T-19 |
| ★ P7 | Who may **override the rate or fee %** on one application? Same rule for both loan types? Second approval? Logged? | Business ADMIN / APPROVAL_MANAGER; group admin; role names in code (`LoanTermsValidator.java:172-210`) | A permission `loan.override_terms`; audit row; optional approval step | T-19 |
| P8 | Fee override range (legacy 0–100 %). Is **GST** charged on the processing fee? | `fe-gl ProcessingFee.jsx:165-174` | Range in settings; GST flag and rate in settings | E4 / G4 |
| P9 | Is the fee **deducted from the disbursal** or collected separately? Can the **disbursed amount differ** from the sanctioned amount? | Collected separately; disbursed amount is free input and the schedule is built on it (`DisbursementServiceImpl.java:62-110`) | Collected separately; disbursed = sanctioned unless a permission allows a lower amount, never higher | E6 / G5 |
| P10 | Are **top-up, renewal, write-off and restructuring** needed in the first release? | None exist | Not in release 1, but keep `loan_account.parent_loan_id` and a WRITTEN_OFF status in the design | T-07 |

## 3. Schedule and calendar

| # | Question | Legacy today | Suggestion | Blocks |
|---|---|---|---|---|
| ★ S1 | Business daily EMI: every calendar day, or skip Sundays and holidays? (decision 3) | Every day | Skip Sundays and a holiday list | T-09 |
| S2 | Is a **holiday calendar** needed (per state or branch)? What happens when a group meeting or a due date falls on a holiday: next working day or same day? | None | Holiday table in `sn_core`, per state; due date moves to next working day | T-09 |
| S3 | Group centre meeting day: only Mon–Fri or DAILY today. Allow **Saturday / Sunday**? Must the loan's EMI frequency **match the centre's meeting day**? | `fe-gl AddCenterModal.jsx:225`; disbursement forced to the collection day (`LoanDisbursementServiceImpl.java:61-90`) | Allow any day; EMI due dates fall on meeting days | F2, T-09 |
| S4 | Monthly group EMI: keep the **same date** each month or the **same weekday**? Legacy drifts off the weekday | `LoanEmiServiceImpl.java:83-106` | Same meeting weekday (nth weekday of month), or same date for monthly centres; decide per product | T-09 |
| S5 | Can disbursement be **back-dated** or **future-dated**? Group forces today | `LoanDisbursementServiceImpl.java:61-90` | Today or a past date within N days with permission; never future | E6 / G5 |

## 4. Penalty, overdue and NPA

| # | Question | Legacy today | Suggestion | Blocks |
|---|---|---|---|---|
| ★ N1 | One penalty rule or one per loan type? (decision 1). Group slab ₹5/day (days 1–7), ₹10/day (8–30), flat ₹300 after 30 is **hard-coded**; business is a flat monthly amount from settings | `LoanPenaltyServiceImpl.java:151-175`; `PenaltyServiceImpl.java:237-330` | Penalty rule as **data on the product**: type (per day / per missed instalment / monthly flat), slabs, grace days, cap | T-10 |
| N2 | Penalty **cap** (for example % of EMI or of outstanding)? Stop charging after the loan end date? | None; business keeps charging past end date | Cap per product; stop at CLOSED / WRITTEN_OFF only | T-10 |
| N3 | Can one late instalment collect **more than one penalty**? Legacy group charges again the night after a penalty is paid or waived | `LoanPenaltyServiceImpl.java:120-125` | One penalty charge per instalment per period, idempotent | T-10 |
| N4 | Should penalties on **migrated loans** start only from a go-live date? | Group ignores `go_live_date`, so old EMIs are penalised at once | Yes: penalty start date per loan, set by the migration | T-10, T-13 |
| ★ N5 | **Days past due** that make a loan OVERDUE and NPA? Buckets for reports (1–30, 31–60, 61–90, 90+)? | None; browser labels "Behind schedule" at half an EMI and "At risk" at 7 EMIs (`fe-gl EMICalendar.jsx:560-577`) | OVERDUE at 1 DPD; NPA at 90 DPD; buckets as named; thresholds in settings | T-11 |
| N6 | Who may **waive** a penalty, with what **amount limit** per role, and is a **second approval** needed? Can a waiver be **undone**? | Group: GROUP_ADMIN / GROUP_MANAGER only; business allows PAID→ADDED edits and hard-deletes payment rows | Permission + per-role limit in the role; undo only by a reversing charge | T-10 |

## 5. Collection, receipts and cash

| # | Question | Legacy today | Suggestion | Blocks |
|---|---|---|---|---|
| ★ C1 | **Allocation order**: penalty → EMI (as today), or penalty → interest → principal? Who may tick **"EMI only"** (skip penalty)? | Penalty oldest first, then EMIs; EMI-only flag open to the collector (`PaymentCollectionServiceImpl.java:295-440`) | Penalty → oldest instalment (interest then principal within it); EMI-only needs a permission | T-08 |
| C2 | Payment **modes**: cash, UPI, bank transfer, cheque (business); group has no cheque. One list for both? Cheque bounce handling? | `PaymentCollectionServiceImpl.java:194-230`; `LoanCollectionServiceImpl.java:43` | One list in settings; cheque receipt is PENDING until cleared; bounce = reversal + charge **Answered 2026-12-17 (owner, T-38): cheques post immediately (no clearance status); a bounce is a maker-checker reversal plus a global `receipt.bounce_charge`; built by T-38** | T-08, T-38 |
| ★ C3 | **Back-dating** a receipt: how many days back, by whom? Future dates never? | Business ADMIN / APPROVAL_MANAGER may back-date without limit; agents today only; group never | Agents today only; office up to N days with permission; audit row; never future | T-08 |
| C4 | **Receipt number** format: sequential per branch per financial year (e.g. `BR001/25-26/000123`)? Does the Indian **financial year** (April–March) matter anywhere else? | Group `RCP-<uuid>`; business none | Sequential per branch per FY; FY table in `sn_core` | T-08 |
| C5 | What must a **customer receipt** show (receipt no., branch, collector, split, balance, signature, language)? Printed, PDF, SMS/WhatsApp, or only on screen? | On-screen card only, no print, no number | PDF with QR to verify; print from phone optional; share later | H5 |
| ★ C6 | **Cash handling**: must agents hand cash to the branch daily, with a matching step (agent cash-in-hand vs receipts)? Is there a cash-in-hand **limit** per agent? Day-end closing per branch? | None | Yes: `cash_handover` record per agent per day, reconciled by the branch; limit in settings. Design the table now even if the screen comes later | NEW feature |
| C7 | Can office staff record a payment on **behalf of another agent** (collected by vs recorded by)? | `collected_by` is the logged-in user only | Two fields: `collected_by` (agent) and `recorded_by` (login); recording for others needs a permission | T-08 |
| C8 | **Reversal** of a receipt: who approves, within how many days, and is the customer's receipt marked cancelled? | Status flip with no money (`/collections/status`) | Reversing entry; approval permission; 7-day window in settings **Answered 2026-12-17 (owner, T-38): reversing receipt with maker-checker approval (`collection.reversal.approve`; self-approval only at scope ALL), window setting with no limit by default, receipt prints CANCELLED; built by T-38** | H6, T-38 |
| C9 | **Offline** collection on the phone (no signal, sync later), or online only? | Online only; no service worker | Online only in release 1, but the request id (architecture §6) makes offline queueing possible later | T-20 |
| C10 | Should a collection or shop visit record **GPS and time**? | No | Optional lat/long columns on `loan_receipt` and shop verification; collect if the phone allows | T-20 |

## 6. Closing, foreclosure and status

| # | Question | Legacy today | Suggestion | Blocks |
|---|---|---|---|---|
| ★ F1 | Is **"fully paid"** a different state from **"closed by staff"**? Legacy has COMPLETED (auto) then CLOSED (manual) for group; business is manual only | `LoanStatus.java`; `MemberLoanServiceImpl.java:443-455` | Auto-CLOSED when the balance is zero (decision 6); no separate COMPLETED. A **closure certificate** can still be issued later | T-11 |
| ★ F2 | Can a loan be closed **with money still owed**? If yes, that is a write-off or settlement: who approves, and is the shortfall recorded as a charge? | Business close has no balance check and no permission (`LoanScheduleController.java:68`) | Not allowed. A settlement = receipt + waiver charges approved by permission; write-off = separate status | T-11 |
| F3 | Foreclosure rebate rule and approver (decision 2). Cap on the rebate? Does foreclosure interest stop at the settlement date (part-period)? | Free-typed rebate, no cap, no role check (`LoanForeclosureServiceImpl.java:60-290`) | Rebate = unaccrued interest from settlement date, computed by the server; override with permission and cap | T-12 |
| F4 | Foreclosure for **business loans** too? (features Q3) | None | Yes, same code path; cheap once the ledger does it for group | T-12 |
| F5 | Can a **rejected application be reopened**, or must a new one be made? Can a stage be **sent back**, and by whom? How many failed **tele-verification attempts** before rejection? | Group FAILED goes back to TELE_PENDING for ever; unlimited attempts | New application after rejection; send-back by the stage's permission; max attempts in settings | T-19 |
| F6 | Can the app ever **disburse without stored terms**? Legacy falls back to the settings rate and 12 months | `LoanScheduleServiceImpl.java:146-150` | No | T-19 |
| F7 | Guard against **double disbursement** of one application? | None in business | Unique `loan_account.application_id` | T-07 |

## 7. Customers, members and identity

| # | Question | Legacy today | Suggestion | Blocks |
|---|---|---|---|---|
| ★ I1 | Can **one person** be a business customer and a group member? Decision 4 covers logins only. One `person` record across both loan schemas, or two separate records matched by Aadhaar? | Two tables, no link | One `party` table in `sn_core` keyed by Aadhaar; business and group hold a reference | T-07, D1, F1 |
| I2 | Can a customer have **more than one active loan**? A member? | Business: one application in progress; group: one APPLIED/ACTIVE loan | Setting per product: max active loans per person | E1 / G1 |
| I3 | Identity validation: one set of rules for both loan types (phone `[6-9]…`, Aadhaar Verhoeff checksum, PAN format, pincode), enforced on the server? | Business and group use different regexes, browser only (`PersonalInformation.jsx:94`; `StepperMemberForm.jsx:58-61`); group Aadhaar check not normalised | Yes, one validator in `common` | D1, F1 |
| I4 | **Age** limits for borrower, guarantor and nominee, per loan type? | Business ≥ 18 only; none elsewhere | 18–65 at maturity for borrowers, settable | E1 / G1 |
| I5 | **Guarantors**: at least one? Max active loans one Aadhaar can guarantee (legacy 2)? Can a borrower guarantee another loan? Is a guarantor a **person record** or free text? Is a **co-applicant** needed? | Free text; limit 2 hard-coded (`LoanApplicationServiceImpl.java:75-106`) | Guarantor is a `party`; limits in settings; no co-applicant in release 1 | D3 |
| I6 | Is a **nominee mandatory** for group members? For business customers? | Mandatory for members only | Mandatory for group; optional for business | F1 |
| I7 | Who may change **DOB, name, Aadhaar, phone**? Does a phone change need an **OTP** or a supervisor? | DOB locked; phone change by a checkbox (`PersonalInformation.jsx:970-990`) | Permission `customer.edit_identity`; audit row; OTP later | D1 |
| I8 | Is **income-to-EMI** or any other eligibility check wanted? `monthly_income` is stored but unused | None | Store, warn, do not block, in release 1 | E1 / G1 |
| I9 | **Retention**: how long are KYC files kept after a loan closes? Should anything ever be **hard-deleted**? | Users, roles, files hard-deleted | Nothing hard-deleted; soft-delete flag; retention period in settings | A4, D4 |
| I10 | **Lists** such as business type, address-proof type, guarantor relation, occupation: admin-maintained or fixed? | Fixed in the frontend (`BusinessDetails.jsx:124-129`) | One `lookup_value` table in `sn_core`, admin-editable | T-23 |

## 8. Branches, agents and groups

| # | Question | Legacy today | Suggestion | Blocks |
|---|---|---|---|---|
| ★ B1 | Agent allocation is **per loan** in legacy (PERMANENT / TEMPORARY), not per customer. Per loan or per customer in the new app? If per customer, can two loans of one customer have two agents? | `AgentAssignmentServiceImpl.java:160-195, 480-558` | Per **loan**, with a default from the customer's current agent. Matches collections and efficiency reports | I1, T-20 |
| B2 | Can a loan or customer **move to another branch**? Who approves? Do historic reports stay with the old branch? | No feature; centre branch freely editable with no history | Transfer with permission and history row; reports use the branch as of the date | A12 |
| B3 | Can one **branch serve both loan types**? | Branch `loan_type` BUSINESS / GROUP / BOTH | Yes, keep the flag | B1 |
| B4 | **Centre rules**: minimum and maximum members, exactly one leader? What happens to a member's loan when the member **leaves** or the centre **closes**? Is there **joint liability**? | Size never enforced; several leaders allowed; removal allowed with an active loan; no liability | Enforce min/max from settings; one leader; a member with an active loan cannot leave; no joint liability in release 1 but keep `centre_id` on the loan | F2–F4 |
| B5 | Group-level collection (collect for the whole centre in one screen, then split)? | Per loan only | Yes: centre collection sheet that posts one receipt per loan | T-53 (depends on T-42; moved out of T-20 by the owner 2026-12-22); **resolved**: `/app/collection/centre-sheet` posts one receipt per loan through `PostingService` in one transaction _(T-53, merged 2026-12-31)_ |

## 9. Login, roles and sessions

| # | Question | Legacy today | Suggestion | Blocks |
|---|---|---|---|---|
| L1 | **Password policy**: length, complexity, expiry, reuse? **Lockout** after N failures? **2FA / OTP** for admins? | Only "fields match" | 10+ chars, lockout after 5, no expiry; TOTP for admin roles later | T-01 |
| L2 | **Idle timeout** for office and for phone? One **device / session** per user? | 24 h token, no idle timeout | 30 min office, 12 h phone (refresh token); allow 2 sessions; admin can end sessions **Decided 2026-12-04 (owner): the suggestion, plus a 12 h maximum per session; built by T-04 (PR #33)** | T-04 |
| L3 | **Login id**: user name, email or phone? Legacy accepts all three | `LoginForm.jsx:105` | User name or email; phone later | T-01 |
| L4 | Which **3–4 tasks** should each role reach in one tap on the phone? | Fixed bottom bar per role name (`MainLayout.jsx:543-610`) | Bottom bar built from the first four permitted screens, ordered per role by admin **Answered 2026-12-04 (owner, T-06): up to 4 shortcuts per role set by admin, filled from menu order; built by T-06 _(pending merge)_** | T-06 |
| L5 | Must **login / logout** and **file views** be in the audit log? Audit **retention**? | Not logged | Yes to both; keep 7 years | T-07 |

## 10. Documents, output and language

| # | Question | Legacy today | Suggestion | Blocks |
|---|---|---|---|---|
| D1 | **Mandatory documents** per loan type and stage (legacy business: photo, Aadhaar, PAN, address proof, 6-month bank statement, signed cheques, 1 guarantor; group: nominee KYC). Should the checklist be **configurable**? | Fixed in the frontend | Checklist as data on the product | E2 / G2 |
| D2 | Allowed **file types and sizes**; compress on the server for both loan types? Legacy shrinks business images to 100 KB in the browser, group to 5 MB raw | `imageCompressor.js:10-76`; `FileUploadBlock.jsx:7` | **Answered 2026-12-07 (owner, T-25):** JPEG, PNG, PDF; images ≤ 1 MB after server compression (2000 px), 15 MB raw input; PDF ≤ 10 MB; light browser pre-shrink to 2500 px to save data | L3 |
| D3 | Are a **sanction letter, loan agreement, repayment card, closure / no-dues certificate** needed? Who signs, which language? | None generated | Sanction letter and closure certificate in release 1, PDF, bilingual | NEW feature |
| D4 | **Languages**: Kannada, Hindi, English? Per user or per branch? Which screens (agent screens, printed receipts)? | Hard-coded Hindi/English labels on the business form; no Kannada; no i18n | i18n from day one (English + Kannada), per-user choice; receipts in branch language | T-00 (frontend shell) |
| D5 | **Formats**: Indian grouping (₹1,00,000), `dd-MM-yyyy`, 12-hour time, show paise or whole rupees? | Mixed (`en-IN` and `default` locales) | One formatter in `shared`: Indian grouping, `dd-MM-yyyy`, paise shown only where non-zero | T-00 |
| D6 | Which **emails** beyond reports: sanction, receipt, overdue reminder to customer? **SMS / WhatsApp** to customers (features.md says not planned)? | Only the daily Excel | Overdue reminder via WhatsApp is the most asked-for; keep a `notification` outbox table so a channel can be added. T-48 added SMS / WhatsApp receipt confirmations through that outbox (manual send plus opt-in auto-send, `log` sender until a gateway and DLT templates are chosen) _(T-48)_ | L4 |

## 11. Dashboards and reports

| # | Question | Legacy today | Suggestion | Blocks |
|---|---|---|---|---|
| K1 | Which **KPIs** does each role see? Does a branch manager need a dashboard different from admin's (branch scope of the same screen)? | Three dashboards with different cards (`Dashboard.jsx:68-79`; `AgentDashboard.jsx:284-412`; `GL_Dashboard.jsx:53-75`) | One dashboard, cards shown by permission, figures by data scope | T-22 (answered by the spec, built 2026-12-30) |
| K2 | **Efficiency %** = collected ÷ expected for the day only, or including arrears? Credited to the agent who held the loan **on that day**? | Business: days held; group: today's holder | Collected ÷ due that day; credited by the assignment as of the date (needs F5 / I1 history) | T-26 |
| K3 | Reports to **go-live date** only, or all history including migrated? | `go_live_date` used only by dashboards | All history; migrated loans flagged | T-26 |
| K4 | After a **failed report email**, how many retries and who is told? | Retries every minute for ever | 3 retries, then an alert | T-26 |

## 12. Platform and operations

| # | Question | Legacy today | Suggestion | Blocks |
|---|---|---|---|---|
| ★ O1 | **Timezone** fixed to IST in app, DB and jobs? (Legacy mixes IST, server time and UTC) | `AllocationSupport.IST` vs `LocalDate.now()` | Yes, IST everywhere (architecture §4 already says so; confirm) | T-00 |
| O2 | **Loan / account number** format for business loans (legacy uses the DB id) and for group (`ML-yyyyMM-id`)? Restart per financial year? | Mixed | `<branch>-<type>-<FY>-<seq>`, display only, generated by the server | T-07 |
| O3 | Keep the Android **app id** `com.ashtsiddhi.shreenidhifinance` so the new app updates on top of the old install? HTTPS-only? Minimum app version enforced? | Cleartext allowed | Keep the id if an app is kept; HTTPS only; server rejects old versions | N2 |
| O4 | **Data export** for the business (accounting, auditors, RBI/NBFC returns if applicable): is a general-ledger or statutory export needed? | None | Not in release 1; the ledger tables make it possible | — |
| O5 | **Backups and restore test** cadence; who may see production data for support? | Manual dump | Daily automatic, restore test monthly, support access via approval | T-28 |

---

## Design choices these answers feed (proposed, regardless of the exact answers)

These cost little now and avoid schema changes later. They go into architecture.md once you confirm:

1. **Loan product table** (`sn_core.loan_product`): rate, method, tenures, fee, penalty rule, grace, caps, document
   checklist, max active loans. One default product per loan type to start (P1, N1, D1, I2).
2. ~~Party table across loan types~~ **Dropped:** customers and members stay separate (I1 answered no). Guarantors
   stay inside `sn_business` (I5 still open: person record or free text).
3. **Lookup values** (`sn_core.lookup_value`): business types, proof types, relations, payment modes (I10, C2).
4. **Holiday and financial-year tables** in `sn_core` (S2, C4).
5. **Agent assignment per loan** with dates and history; centre→agent history (B1, K2).
6. **Cash handover table** designed with the ledger even if the screen comes later (C6).
7. **Notification outbox** so email, SMS or WhatsApp can be added without touching features (D6).
8. **Receipt** carries `collected_by`, `recorded_by`, `request_id`, optional `lat/long` (C7, C9, C10).
9. **Account fields** `interest_method`, `parent_loan_id`, `penalty_start_date`, status includes `WRITTEN_OFF` (R4, P10, N4).
10. **i18n and one formatter** in the frontend shell from T-00 (D4, D5).
