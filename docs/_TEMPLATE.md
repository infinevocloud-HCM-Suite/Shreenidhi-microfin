# T-xx — <Title>

| Field | Value |
|---|---|
| Status | DRAFT · APPROVED · IN-BUILD · PR-OPEN · MERGED · ABANDONED |
| Phase | from `docs/order-of-work.md` |
| Loan type | Business · Group · Both · Core |
| Branch | `feature/T-xx-<slug>` (from `develop`) |
| PR | #… |
| Depends on | tickets (must be MERGED) · decisions (must be DECIDED) |
| Approved by / date | |

## 1. Requirement
What the business needs, in their words, and the problem it solves. Who uses it.

## 2. Business rules
Numbered and testable. Money BigDecimal (scale 2, HALF_UP); interest on a 360-day year; balances change only via
the ledger posting service.
1.

## 3. Legacy behaviour (reference)
| # | Rule as the legacy app does it | Legacy code (`file:line`) | Kept? |
|---|---|---|---|

## 4. Differs from legacy
| # | Legacy | New | Why (issue / decision) |
|---|---|---|---|

## 5. Database
| Schema.table | New/Changed | Columns / notes |
|---|---|---|

```sql
-- backend/src/main/resources/db/migration/V<n>__T-xx_<desc>.sql
```
Action seeds (`sn_core.actions`, `role_action_mapping`):

Data from legacy (for migration tickets): legacy table.column → new table.column, and the reconciliation check.

## 6. Domain / DTOs
| Class | Package | New/Changed | Fields |
|---|---|---|---|

## 7. Endpoints
| Method | Path | Action (`hasAuthority`) | Request | Response | Errors |
|---|---|---|---|---|---|
Acting user comes from the security context, never from the payload.

## 8. Service logic
Step by step, with transactions and the exact stage / status values.

## 9. Screens
| Item | Detail |
|---|---|
| Screen | `frontend/src/features/<area>/...` |
| Route + required action | |
| Menu entry | |
| Replaces legacy screens | |

## 10. Edge cases
-

## 11. Tests
**Backend unit**
| ID | Class/method | Given / When / Then |
|---|---|---|

**Backend integration (Testcontainers)**: including a 403 per endpoint for a user without the action
| ID | Call | User/action | Expected |
|---|---|---|---|

**Playwright (`frontend/e2e/T-xx-<slug>.spec.ts`)**
| ID | User | Steps | Expected |
|---|---|---|---|

**Manual** (only what can't be automated)
| ID | Steps | Expected |
|---|---|---|

## 12. Rollback
Code: revert the PR. DB: rollback SQL (Flyway has no automatic undo). Data impact:

## 13. Docs to update (docs-sync)
- [ ] `docs/base/database.md`  - [ ] `docs/base/api.md`  - [ ] `docs/base/screens.md`
- [ ] `docs/architecture.md` (only if structure changed)  - [ ] `docs/KNOWN_GAPS.md`

## 14. Assumptions
-

## 15. Open questions
-
