# Decisions register

> One row per decision the specs depend on. `/design` refuses to start a ticket whose decisions are not DECIDED.
> Status: **DECIDED** · **SUGGESTED** (a suggestion exists, owner has not answered) · **OPEN**.
> Detail and legacy evidence: [base/open-questions.md](base/open-questions.md) and
> [architecture.md section 15](architecture.md#15-open-decisions).

## From the System Review page (1–9)

| # | Decision | Status | Answer | Date | Blocks |
|---|---|---|---|---|---|
| 1 | Penalty policy | DECIDED | Configurable per loan product (rule type, slabs, grace, cap). Default products carry each loan type's current rule | 2026-12-03 | T-10 |
| 2 | Foreclosure rebate: how calculated, who approves | SUGGESTED | Rebate = unaccrued interest from the settlement date, computed by the server; override with a permission and a cap | | T-12 |
| 3 | Business daily collection: every day, or skip Sundays and holidays | SUGGESTED | Skip Sundays and the holiday list; flag per product | | T-09 |
| 4 | One person across business and group | DECIDED (narrowed) | Staff: one login for both. Customers and members: never linked | 2026-12-03 | T-01 |
| 5 | How roles combine for staff in both loan types | SUGGESTED | A role has a loan type (BUSINESS, GROUP, BOTH); a user holds any mix; the workspace pick filters them | | T-05 |
| 6 | Auto-close when fully paid | DECIDED | Yes. A balance can be closed only by an admin write-off with a comment | 2026-12-03 | T-11 |
| 7 | Azure: owner, payer, admins, environments | OPEN | See N1, Q8–Q10 below; one environment (production) decided 2026-12-03 | | T-28 |
| 8 | Three schemas from the start | DECIDED | Done in T-00 | 2026-12-02 | T-07 |
| 9 | Which figure wins when a copied loan differs from legacy | SUGGESTED | The replayed ledger figure; differences listed and signed off loan by loan before the switch | | T-13, T-14 |

## From the architecture draft (N, Q)

| # | Decision | Status | Answer | Date | Blocks |
|---|---|---|---|---|---|
| N1 | Does the legacy app also move to Azure? | SUGGESTED | No, only the new app | | T-28 |
| N2 | Field agents: Android app or phone-friendly web app | SUGGESTED | Web app first; wrap only if needed; keep the app id if wrapped | | T-06, T-20 |
| N3 | Private file storage from the start, copy old files at the switch | SUGGESTED | Yes | | T-29 |
| N4 | First release: both loan types or business first | SUGGESTED | Business first | | order of work |
| N5 | How much history to copy | SUGGESTED | Every loan, decide after the first trial copy | | T-13 |
| N6 | How many trial copies before the switch | SUGGESTED | Until two in a row are clean | | T-31 |
| N7 | How the final copy reaches the private production database | SUGGESTED | Named person, approved access (VPN or jump box) | | T-31 |
| Q8 | Deploy on merge to develop, or only after approval | SUGGESTED | Only after approval | | T-30 |
| Q9 | Where staff trials and migration trials run with no UAT | SUGGESTED | Temporary test environment, created and deleted per trial | | T-28, T-45 |
| Q10 | How database changes are tested before production | SUGGESTED | Pipeline runs every Flyway script on an empty database and on a copy of the previous schema | | T-30 |
| E1 | One environment only (production) | DECIDED | Yes, for now | 2026-12-03 | T-28 |
| E2 | Migration as a skill, an agent and scripts, not app code | DECIDED | Yes | 2026-12-03 | T-45 |

## From the legacy code review (D), answered 2026-12-03

| # | Decision | Status | Answer | Blocks |
|---|---|---|---|---|
| D-01 | Interest method | DECIDED | Flat on the original amount, monthly rate × months; annual ÷ 12 (as legacy). Method stored per loan | T-09 |
| D-02 | Rounding | DECIDED | Instalments to paise; the last instalment carries the difference | T-09 |
| D-03 | Allocation order | DECIDED | Penalty first, then oldest instalment; "apply to EMI only" toggle kept, behind a permission | T-08 |
| D-04 | Penalty rule | DECIDED | Configurable per product; one charge per instalment per period; start date for migrated loans | T-10 |
| D-05 | Overdue and NPA days | DECIDED | Configurable per product | T-11 |
| D-06 | Close with balance | DECIDED | Admin only, as a write-off with a comment | T-11 |
| D-07 | Loan products | DECIDED | Yes; one default product per loan type carrying today's settings | T-32 |
| D-08 | One person across loan types | DECIDED | No | T-33, T-41 |
| D-09 | Agent allocation | DECIDED | Per loan, as legacy; default from the customer's latest loan | T-36 |
| D-10 | Back-dating receipts | DECIDED | Limit in days on the product; agents today only | T-08 |
| D-11 | Cash handover | DECIDED | Yes; table with the ledger, screen may follow | T-37 |
| D-12 | Time, numbers, language | DECIDED | IST everywhere; readable `<branch>/<FY>/<seq>` numbers; English as today on an i18n base | T-00, T-07 |

## Still open from the legacy review (answer at spec time)

About 58 smaller questions with suggestions, grouped by area, in [base/open-questions.md](base/open-questions.md).
The ones that gate a ticket are listed in that ticket's row in [order-of-work.md](order-of-work.md).
