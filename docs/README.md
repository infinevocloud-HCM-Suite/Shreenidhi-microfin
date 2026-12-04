# Docs

## Source: the System Review page
Copied from the **System Review** page (https://claude.ai/artifact/GgYKwim7TMeWqZ2mxmpJ1b), one file per tab.
They are the source for every spec. Change them only through `/docs-sync` or an approved spec, then update the
page so management sees the same thing.

| File | Tab | Use it for |
|---|---|---|
| [review/01-review.md](review/01-review.md) | Review | Issues by severity, database map (3 schemas), order of work, decisions |
| [review/02-design-detail.md](review/02-design-detail.md) | Design detail | Issues in detail, money tables, field changes, code and modules, security |
| [review/03-screens.md](review/03-screens.md) | Screens and pop-ups | 46 → 22 screens, 78 → ~22 pop-ups, verdict per screen |
| [review/04-loan-life-cycle.md](review/04-loan-life-cycle.md) | Loan life cycle | Business and group stages: screens, tables, fields today and target |
| [review/05-reports.md](review/05-reports.md) | Reports | Reports today, mistakes, group reports to build, one rule per figure |
| [review/07-tickets-target.md](review/07-tickets-target.md) | Tickets: target state | T-01..T-31: what we build, in phases |
| [review/08-azure.md](review/08-azure.md) | Azure and CI/CD | Hosting, resources, pipeline, move order, Azure decisions |
| [review/system-review.html](review/system-review.html) | All tabs | Source of the published page; edit this file, then republish to the same link |

## Target design
Read `architecture.md` first; `base/` holds the detailed reference the specs quote from.

| File | What |
|---|---|
| [architecture.md](architecture.md) | Target solution: parts, modules, ledger, pipeline, login, Azure, migration, decisions (**draft**) |
| [base/features.md](base/features.md) | Every feature the new app must do, with legacy source and ticket (**draft**) |
| [base/open-questions.md](base/open-questions.md) | Decisions the legacy code made silently, with the answers given so far (**draft**) |
| [base/database.md](base/database.md) | Every table and column in the three schemas (**draft**) |
| `base/api.md`, `base/screens.md` | Endpoints and screens; written by `/docs-sync` as tickets land |

## Working docs
| File | What |
|---|---|
| [order-of-work.md](order-of-work.md) | Ticket list in build order, batches A–G, new tickets T-32 onward (**approved 2026-12-04**) |
| [decisions.md](decisions.md) | Decision register: DECIDED / SUGGESTED / OPEN, read by `/design` |
| [developer-setup.md](developer-setup.md) | New developer setup: access, install, run, Claude Code, ticket flow |
| [tracker.md](tracker.md) | Status of every T-xx ticket, dates, developer, quality figures, blocked log, defects, performance |
| [legacy-reference.md](legacy-reference.md) | Pinned legacy commits for business rules |
| [_TEMPLATE.md](_TEMPLATE.md) | Spec template |
| `features/T-xx-<slug>/` | `spec.md` and `test-report.md` per ticket |

## Note: the page was written for changing the legacy app in place
This repo builds the target fresh, so some steps in `review/07-tickets-target.md` change meaning:
"migration / nightly rebuild" copies legacy data into the new schemas; "cut-over" switches users to the new app;
the clean-up tickets (drop old tables and copied fields) mostly disappear. The re-ordered ticket list for the new
codebase is the next step; until then the tracker lists the tickets exactly as the page does.
