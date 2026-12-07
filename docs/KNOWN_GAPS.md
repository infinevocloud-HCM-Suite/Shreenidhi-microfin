# Known gaps

Problems found while working on a ticket that are outside its scope (CLAUDE.md rule 9). One row each; remove the
row when fixed.

| # | Found in | Gap | Suggested fix |
|---|---|---|---|
| 1 | T-00 spec (2026-12-04) | `CLAUDE.md` says "Spring Boot 3.5"; `backend/pom.xml` and `docs/architecture.md` use Spring Boot 4.2.0 | Owner changes the one line in `CLAUDE.md` to 4.2 |
| 2 | T-25 spec (2026-12-07) | The shared filter bar has no state → region → branch cascade (legacy group filter pop-ups had one, `LoanFilterModal.jsx:28-226`); owner chose branch picker only | T-41 / T-19 add a `custom` cascade field (T-23 `GET` location options) if group lists need it |
