# Decisions register

> One row per decision the specs depend on. `/design` refuses to start a ticket whose decisions are not DECIDED.
> Status: **DECIDED** · **SUGGESTED** (a suggestion exists, owner has not answered) · **OPEN**.
> Detail and legacy evidence: [base/open-questions.md](base/open-questions.md) and
> [architecture.md section 15](architecture.md#15-open-decisions).

## From the System Review page (1–9)

| # | Decision | Status | Answer | Date | Blocks |
|---|---|---|---|---|---|
| 1 | Penalty policy | DECIDED | Configurable per loan product (rule type, slabs, grace, cap). Default products carry each loan type's current rule | 2026-12-03 | T-10 |
| 2 | Foreclosure rebate: how calculated, who approves | DECIDED | Server computes the rebate (interest not yet earned from the settlement date); override needs a permission and stays within the product's cap, logged. Approval by anyone holding `foreclosure.approve` (branch manager or admin); agents request | 2026-12-03 | T-12 |
| 3 | Business daily collection: every day, or skip Sundays and holidays | DECIDED | **Every calendar day, as legacy.** Sundays included; the per-product flags exist but are off | 2026-12-03 | T-09 |
| 4 | One person across business and group | DECIDED | Staff: one login for both, workspace pick after login. Customers and members: never linked | 2026-12-03 | T-01 |
| 5 | How roles combine for staff in both loan types | DECIDED | A role has a loan type (BUSINESS, GROUP, BOTH); a user holds any mix; the workspace pick shows the matching ones | 2026-12-03 | T-05 |
| 6 | Auto-close when fully paid | DECIDED | Yes. A balance can be closed only by an admin write-off with a comment | 2026-12-03 | T-11 |
| 7 | Azure: owner, payer, admins, environments | DECIDED | Only the new app goes to Azure (N1); one environment, production (E1); release only after a named person approves (Q8). **Account:** the existing HCM Suite subscription (InvoiceLLM), own resource group for Shreenidhi; owner and payer as for that subscription. **Admins and release approvers:** the same people as the HCM Suite, referenced as Entra groups passed as deploy parameters (no names in the repo) | 2026-12-07 | T-28 |
| 8 | Three schemas from the start | DECIDED | Done in T-00 | 2026-12-02 | T-07 |
| 9 | Which figure wins when a copied loan differs from legacy | DECIDED | **Decide loan by loan.** The comparison lists every difference; a person picks the figure per loan and the choice is recorded with a reason before the switch | 2026-12-03 | T-13, T-14 |

## From the architecture draft (N, Q)

| # | Decision | Status | Answer | Date | Blocks |
|---|---|---|---|---|---|
| N1 | Does the legacy app also move to Azure? | DECIDED | No, only the new app | 2026-12-03 | T-28 |
| N2 | Field agents: Android app or phone-friendly web app | DECIDED | **As legacy:** the web app wrapped with Capacitor; agents download the APK from the web portal (no Play Store). Keep the existing app id. HTTPS only | 2026-12-03 | T-06, T-20, T-30 |
| N3 | Private file storage from the start, copy old files at the switch | DECIDED | Yes | 2026-12-03 | T-29 |
| N4 | First release: both loan types or business first | DECIDED | Business first | 2026-12-03 | order of work |
| N5 | How much history to copy | DECIDED | Every loan, open and closed; trim only if the trial copy proves too slow | 2026-12-03 | T-13 |
| N6 | How many trial copies before the switch | SUGGESTED | Until two in a row are clean | | T-31a |
| N7 | How the final copy reaches the private production database | DECIDED | A named person runs the same `/migrate` scripts from their machine over VPN or a jump box | 2026-12-03 | T-31a |
| Q8 | Deploy on merge to develop, or only after approval | DECIDED | Only after a named person approves | 2026-12-03 | T-30 |
| Q9 | Where staff trials and migration trials run with no UAT | DECIDED (migration) | **Migration trials on the owner's local machine:** the SQL dump is restored locally into `sn_legacy`, and `/migrate` is run from the IDE (Claude Code) against the local database. Staff trial location: open, settle at T-31a (local copy or a temporary environment); **T-28 builds production only**, its templates parameterised so T-31a can stand up a temporary copy (2026-12-07) | 2026-12-03 | T-45, T-31a |
| Q10 | How database changes are tested before production | DECIDED | **As HCM Suite** (owner, 2026-12-07, T-30): CI runs every Flyway script on an empty database and the deploy gate requires CI green; in production Flyway runs in its own job before the new revision and its log must prove the result. No previous-schema test; every script must keep the previous app version working (expand then contract), checked at review | 2026-12-07 | T-30 |
| Q7 | Who may move a loan between agents | DECIDED | Branch manager only (permission); agents request | 2026-12-03 | T-36 |
| Q8a | Can an agent see other agents' loans in the branch | DECIDED | Own loans only; managers see the branch | 2026-12-03 | T-36, T-20 |
| Q9a | How a temporary cover ends | DECIDED | Set end date; a manager can end it earlier | 2026-12-03 | T-36 |
| E1 | One environment only (production) | DECIDED | Yes, for now | 2026-12-03 | T-28 |
| O5 | Backups, restore test, support access to production data | DECIDED | Daily automatic MySQL backups kept 35 days, geo-redundant copy in South India; restore test monthly; production data access for support only with approval | 2026-12-07 | T-28 |
| E2 | Migration as a skill, an agent and scripts, not app code | DECIDED | Yes | 2026-12-03 | T-45 |

## Architecture: scaling, concurrency and ledger (A), decided 2026-12-04

Detail: [architecture.md section 6a](architecture.md#6a-scaling-concurrency-and-ledger-decided-2026-12-04).

| # | Decision | Status | Answer | Date | Blocks |
|---|---|---|---|---|---|
| A1 | Double-entry journal under the ledger | DECIDED | Yes: `journal_entry` / `journal_line` written by the posting service in the same transaction; chart of accounts seeded. T-08 scope grown | 2026-12-04 | T-08, T-07 |
| A2 | Money tables immutable in the database | DECIDED | Yes: no UPDATE/DELETE grants for the app user on journal, allocation, receipt, charge and audit tables; corrections by reversal | 2026-12-04 | T-07, T-08 |
| A3 | Read replica for reports | DECIDED | Yes: `reports` on a read-only datasource; `mysql-sn-prod-replica` creation is **deferred until T-26** (`deployReplica=false` in T-28/T-51; `REPORT_DB_HOST` points to primary until then; amended 2026-12-18) | 2026-12-04 | T-26, T-28 |
| A4 | Domain events in process, outbox for the outside, no broker | DECIDED | Yes | 2026-12-04 | T-08, T-47, T-11 |
| A5 | Observability: OpenTelemetry traces with the request id into Application Insights | DECIDED | Yes | 2026-12-04 | T-28, T-30 |
| A6 | Regulatory hygiene: data in India, immutable loan records, retention policy, auditor export | DECIDED | Yes; owner confirms clauses with a compliance adviser | 2026-12-04 | T-26, T-28, T-29 |
| A7 | No Redis, broker or microservices in release 1 | DECIDED | Yes; revisit only on a measured bottleneck | 2026-12-04 | — |

## From the legacy code review (D), answered 2026-12-03

| # | Decision | Status | Answer | Blocks |
|---|---|---|---|---|
| D-01 | Interest method | DECIDED | Flat on the original amount, monthly rate × months; annual ÷ 12 (as legacy). Method stored per loan | T-09 |
| D-02 | Rounding | DECIDED | Instalments to paise; the last instalment carries the difference | T-09 |
| D-03 | Allocation order | DECIDED | Penalty first, then oldest instalment; "apply to EMI only" toggle kept, behind a permission | T-08 |
| D-04 | Penalty rule | DECIDED | Configurable per product; one charge per instalment per period; start date for migrated loans. Implemented by T-10 (merged 2026-12-15, #56) | T-10 |
| D-05 | Overdue and NPA days | DECIDED | Configurable per product | T-11 |
| D-06 | Close with balance | DECIDED | Admin only, as a write-off with a comment | T-11 |
| D-07 | Loan products | DECIDED | Yes; one default product per loan type carrying today's settings | T-32 |
| D-08 | One person across loan types | DECIDED | No | T-33, T-41 |
| D-09 | Agent allocation | DECIDED | Per loan, as legacy; default from the customer's latest loan | T-36 |
| D-10 | Back-dating receipts | DECIDED | Limit in days on the product; agents today only | T-08 |
| D-11 | Cash handover | DECIDED | Yes; table with the ledger, screen may follow | T-37 |
| D-12 | Time, numbers, language | DECIDED | IST everywhere; readable `<branch>/<FY>/<seq>` numbers; English as today on an i18n base | T-00, T-07 |

## Shared platform (P), owner 2026-12-14

Decisions on the Infinevo platform plan (HCM Suite, InvoiceLLM and Shreenidhi on one Azure subscription). Only the
rows that touch this repo are binding here; the rest are recorded so the specs can cite them.

| # | Decision | Status | Answer | Date | Blocks |
|---|---|---|---|---|---|
| P-1 | Azure naming | DECIDED | Rename the tenant and the subscription **display names** to `Infinevo-Platform`; no management group for now. Ids unchanged, so nothing in this repo changes | 2026-12-14 | — |
| P-2 | InvoiceLLM dev network | DECIDED | Shares the HCM dev virtual network. Not Shreenidhi's concern | 2026-12-14 | — |
| P-3 | Database connectivity in production | DECIDED | Separate network per app: Shreenidhi places `pe-mysql-sn-prod` in its own `snet-sn-pe` (`10.40.3.0/24`), replica PE deferred to T-26, `stsndocsprod` on free `Microsoft.Storage` Service Endpoint, and `kv-sn-prodd` on `Microsoft.KeyVault` Service Endpoint (PE fallback if `secretRef` spike fails) (amended 2026-12-18; vault name 2026-12-22) | 2026-12-14 | T-28, T-51 |
| P-3b | Where production networks live | DECIDED | Each app keeps its own VNet: HCM keeps `vnet-infinevo-*` (`10.10/16`, `10.30/16`), InvoiceLLM needs no VNet behind shared Front Door, and Shreenidhi creates **`vnet-sn-prod` (`10.40.0.0/16`) + own Private DNS zone inside `rg-sn-prod`** (`snet-sn-cae` `10.40.0.0/23`, `snet-sn-pe` `10.40.3.0/24`) directly in T-28. **Only `afd-infinevo-shared` (`rg-infinevo-shared`, in T-51) is shared across apps** (amended 2026-12-18) | 2026-12-14 | T-28, T-51 |
| P-4 | Container registry | DECIDED | HCM & InvoiceLLM may share `crinfinevo`; **Shreenidhi keeps its own isolated `acrsnprod` (`Basic`, inside `rg-sn-prod`)** with `AcrPull` / `AcrPush` in `rbac.bicep` so Front Door (`T-51`) remains the only shared Azure resource (amended 2026-12-18) | 2026-12-14 | T-28, T-30 |
| P-5 | Key Vaults | DECIDED | One environment per app, each app its own vault (`kv-sn-prodd` in prod because `kv-sn-prod` was globally taken); the orphan `kv-invoice-llm-dev-rb6z` is deleted (updated 2026-12-22) | 2026-12-14 | — |
| P-6 | GitHub organisation | DECIDED | New organisation `Infinevo-Platform` with the three app repos; Mohit (mbirla) creates it and transfers, after dual OIDC trust exists. `id-sn-github-prod` trusts both organisations until then | 2026-12-14 | T-28, T-30 |
| P-7 | CI identities | DECIDED | Each deploy identity scoped to its own resource groups; unused ones disabled 30 days, then deleted (platform phase 5). Shreenidhi's identities are already resource-scoped | 2026-12-14 | — |
| P-8 | Activity Log and platform alerts | DECIDED | **Shreenidhi uses no shared workspace:** `log-sn-prod` holds app/Key Vault/MySQL telemetry, and `alert-sn-db-firewall-open` uses an in-RG **`Microsoft.Insights/activityLogAlerts`** scoped directly to `rg-sn-prod` (`law-infinevo-shared` not required by Shreenidhi). Shared platform alerts stay with `rg-infinevo-shared` (amended 2026-12-18) | 2026-12-14 | T-28 |

## Still open from the legacy review (answer at spec time)

About 58 smaller questions with suggestions, grouped by area, in [base/open-questions.md](base/open-questions.md).
The ones that gate a ticket are listed in that ticket's row in [order-of-work.md](order-of-work.md).
