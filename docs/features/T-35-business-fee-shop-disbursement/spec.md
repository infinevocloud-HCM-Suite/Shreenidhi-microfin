# T-35 — Business processing fee, shop verification and disbursement

| Field | Value |
|---|---|
| Status | MERGED (PR #111, 2026-12-29) |
| Phase | C. Business loans (C3) — `docs/order-of-work.md` |
| Loan type | Business |
| Branch | `feature/T-35-business-fee-shop-disbursement` (from `develop`) |
| PR | [#111](https://github.com/infinevocloud-HCM-Suite/Shreenidhi-microfin/pull/111) |
| Depends on | `T-34` (MERGED #90), `T-54` (MERGED #100 — creates `processing_fee`, `shop_verification`, `disbursement` and updates `application_file` CHECK), `T-09` (MERGED #45), `T-08` (MERGED #50), `T-36` (MERGED #59), `T-47` (MERGED #28), `T-32` (MERGED #29) |
| Size | **L (8 days)** |
| Approved by / date | Owner, 2026-12-23 |

> **Schema-first (`T-54`, MERGED #100).** The three tables of this ticket (`sn_business.processing_fee`,
> `sn_business.shop_verification`, `sn_business.disbursement`) and the `DISBURSEMENT` category on
> `sn_business.application_file` already exist from `V26__T-54_remaining_target_tables.sql`. This ticket's own
> Flyway migration holds only lookup seeds (`FILE_TYPE` for disbursement proof) and any new permission / ledger
> account seeds needed (no `CREATE TABLE`).

## 1. Requirement

After tele-verification completes (`T-52`), a business loan application moves through the final three pipeline
stages before becoming an active loan:

1. **Processing fee (`FEE`)**: Calculate the fee (and GST, if configured on the product) from the application's
   sanctioned amount and product terms, allow an authorised user to override the fee percentage or waive the fee,
   and record fee payment.
2. **Shop verification (`SHOP_VERIFICATION`)**: A field verifier visits the applicant's business premises, records
   the visit checklist (address, activity, existence) with optional GPS coordinates and shop photos
   (`application_file` with `applies_to = SHOP`), and approves or rejects the visit.
3. **Disbursement (`DISBURSEMENT`)**: Record the disbursement payment, optional proof file (`applies_to =
   DISBURSEMENT`), and assigned collection agent; create the `sn_business.loan_account`, generate the repayment
   schedule (`T-09`), post the disbursement and processing-fee entries to the ledger (`T-08`), and assign the
   collection agent (`T-36`).

Users: fee collectors (`pipeline.fee.act`), term-override / fee-waive approvers (`loan.override_terms` /
`pipeline.fee.waive`), shop verifiers (`pipeline.shop_verification.act`), disbursement officers
(`pipeline.disbursement.act`), branch managers and admins. Reading these stages needs `pipeline.application.view`
(`T-34`).

Out of scope: the `FeeStageForm`, `ShopStageForm`, and `DisbursementStageForm` screens (`T-19`); application,
guarantors, and file upload (`T-34`); document and tele-verification (`T-52`); group fee and disbursement (`T-44`).

## 2. Business rules

Dates IST (`AppTime.today(clock)`); acting user from `CurrentUsers.require()`; money in `BigDecimal` scale 2,
`HALF_UP`; interest on a 360-day year (`ScheduleService` / `InterestCalculator`); balances change only via the ledger.

**Processing fee (stage `FEE`)**
1. **State, version, permission.** Allowed only when `current_stage = 'FEE'`, `stage_status IN ('PENDING',
   'SENT_BACK')`, `status = 'IN_PROGRESS'`, and `request.version == loan_application.version` (else `409
   INVALID_STAGE` / `STALE_VERSION`). Caller needs `pipeline.fee.act` in branch/own scope (`StageEngine` + service check).
2. **Fee and GST calculation.**
   - Default `feePercent` = `ProductCatalog.termsOf(productId).processingFeePercent()`.
   - If the request supplies a `feePercent` different from the product default (range `0.0000`–`100.0000`), the
     caller must also hold `loan.override_terms` (else `403 FORBIDDEN`); `fee_percent_overridden_by` is set to
     `CurrentUser.userId()`.
   - `feeAmount = sanctionedAmount * feePercent / 100` (scale 2, `HALF_UP`).
   - `gstPercent = ProductCatalog.termsOf(productId).feeGstPercent()` (nullable; if null or 0, `gstAmount = 0.00`).
   - `gstAmount = feeAmount * gstPercent / 100` (scale 2, `HALF_UP`).
   - `totalDue = feeAmount + gstAmount`.
3. **Pay vs Waive.**
   - `action = PAY`: `paymentMode` must be an active `PAYMENT_MODE` lookup code; `paidOn` required and `<= today`
     (within `product.backdateLimitDays`, else `400 BACKDATE_EXCEEDED`);
     `amountPaid` must equal `totalDue` (exact match; partial fee payment is not allowed → `400
     FEE_AMOUNT_MISMATCH`). Saves/updates `sn_business.processing_fee` (`status = 'PAID'`, `collected_by =
     CurrentUser.userId()`) and calls `StageEngine.complete(ref, "FEE", remarks)` → `SHOP_VERIFICATION / PENDING`.
   - `action = WAIVE`: requires `pipeline.fee.waive` (see §15 Q1) and `remarks` (5–500 chars); sets `status =
     'WAIVED'`, `amount_paid = 0.00`, `paid_on = null`, `payment_mode = null`, `collected_by = CurrentUser.userId()`,
     and calls `StageEngine.complete(ref, "FEE", remarks)` → `SHOP_VERIFICATION / PENDING`.
   - `charge_id` and `receipt_id` remain `NULL` at the `FEE` stage because `sn_business.loan_account` does not exist
     yet (`loan_charge.loan_id` and `loan_receipt.loan_id` are `NOT NULL`); they are posted and linked at
     `DISBURSEMENT` (rule 9).
4. **One fee row per application.** `sn_business.processing_fee` has `UNIQUE (application_id)`. If `FEE` is re-entered
   (not possible via normal send-back because `FEE` has `send_back_barrier = 1` in `V4`), an already `PAID` or
   `WAIVED` fee cannot be paid/waived twice (`409 FEE_ALREADY_SETTLED`).

**Shop verification (stage `SHOP_VERIFICATION`)**
5. **State, version, permission.** Allowed only when `current_stage = 'SHOP_VERIFICATION'`, `stage_status IN
   ('PENDING', 'SENT_BACK')`, `status = 'IN_PROGRESS'`, matching `version` (else `409 INVALID_STAGE` / `STALE_VERSION`), with
   `pipeline.shop_verification.act` in scope.
6. **Visit recording (insert-only).** Each call inserts one `sn_business.shop_verification` row with `round_no` =
   previous max + 1 (starting at 1), `visit_date` (`<= today`, default `today`), `visited_by = CurrentUser.userId()`,
   `visited_at = now`, `address_verified`, `activity_verified`, `existence_verified`, `result` (`APPROVED` or
   `REJECTED`), `reject_cause` (`NULL` when `APPROVED`; required in `{NOT_VERIFIED, SHOP_NOT_FOUND,
   BUSINESS_CLOSED}` when `REJECTED`), `remarks` (5–500 chars, required), and optional `latitude` / `longitude`.
   - When `result = APPROVED`: all three booleans (`addressVerified`, `activityVerified`, `existenceVerified`) must be
     `true` (else `400 SHOP_CHECKS_INCOMPLETE`), and at least one active `application_file` with `applies_to = 'SHOP'`
     must exist for the application (else `400 SHOP_PHOTOS_MISSING`). Calls `StageEngine.complete(ref,
     "SHOP_VERIFICATION", remarks)` → `DISBURSEMENT / PENDING`.
   - When `result = REJECTED`: calls `StageEngine.reject(ref, "SHOP_VERIFICATION", remarks)` → `FAILED / REJECTED`.

**Disbursement (stage `DISBURSEMENT`)**
7. **State, version, permission, eligibility.** Allowed only when `current_stage = 'DISBURSEMENT'`, `stage_status IN
   ('PENDING', 'SENT_BACK')`, `status IN ('IN_PROGRESS', 'APPROVED')`, matching `version` (else `409 INVALID_STAGE` /
   `STALE_VERSION`), with
   `pipeline.disbursement.act` in scope. Re-checks `CustomerReadService.canApply(customerId)` (else `400
   CUSTOMER_NOT_ACTIVE`), guarantor blacklist (`400 GUARANTOR_BLACKLISTED`), and `processing_fee.status IN ('PAID',
   'WAIVED')` (else `400 PROCESSING_FEE_NOT_SETTLED`).
8. **Disbursement amount, date, proof, and agent.**
   - `disbursedAmount` must be `> 0` and `<= application.amount`. By default `disbursedAmount == application.amount`;
     a lower amount requires `loan.override_terms` (else `403 FORBIDDEN`), never higher (`400
     DISBURSED_AMOUNT_EXCEEDS_SANCTIONED`).
   - `disbursedOn` must be `<= today` (never future; within `product.backdateLimitDays`, else `400 BACKDATE_EXCEEDED`).
   - `mode` must be an active `PAYMENT_MODE` lookup code (`PaymentMode`).
   - `proofFileId` (optional): if provided, must be an active `application_file` of this application with
     `applies_to = 'DISBURSEMENT'` (else `400 DISBURSEMENT_PROOF_INVALID`).
   - `collectionAgentUserId` (required): must be an active, eligible collection agent in the application's branch
     (validated by `AgentAssignmentService.assignAtDisbursement`).
9. **Atomic loan creation, schedule, ledger, fee link, agent, stage.** Inside one transaction (locking
   `loan_application` first):
   1. Guard against double disbursement (`disbursement` or `loan_account` already exists for `application_id` → `409
      ALREADY_DISBURSED`).
   2. Generate `loan_number` via `NumberGenerator.next(NumberKind.LOAN, LoanType.BUSINESS, branchId, disbursedOn)`.
   3. Insert `sn_business.loan_account` (`application_id`, `borrower_id = customer_id`, `branch_id`, `product_id`,
      `principal = disbursedAmount`, `interest_rate = effectiveRate`, `rate_basis`, `interest_method`,
      `repayment_frequency`, `tenure_count`, `disbursed_on`, `status = 'ACTIVE'`, plus schedule totals).
   4. Generate and persist repayment instalments via `ScheduleService.write(LoanType.BUSINESS, loanId, ...)` and
      update `loan_account` interest/total/outstanding fields.
   5. Post disbursement journal entry (`JournalEntryType.DISBURSEMENT` via `PostingRules.disbursementLines(principal,
      totalInterest, mode)`) through `JournalService`.
   6. If `processing_fee.status == 'PAID'`: insert `sn_business.loan_charge` (`ChargeType.PROCESSING_FEE`,
      `amount = feeAmount + gstAmount`), post `JournalEntryType.CHARGE`, post fee `loan_receipt` + `loan_allocation` +
      `JournalEntryType.RECEIPT`, and update `processing_fee.charge_id` and `processing_fee.receipt_id`.
   7. Insert `sn_business.disbursement` (`loan_id`, `disbursed_amount`, `disbursed_on`, `mode`, `reference`,
      `remarks`, `proof_file_id`, `collection_agent_user_id`, `disbursed_by = CurrentUser.userId()`).
   8. Call `AgentAssignmentService.assignAtDisbursement(loanId, collectionAgentUserId, disbursedOn)`.
   9. Call `StageEngine.complete(ref, "DISBURSEMENT", remarks)` → `DISBURSED / DONE`.
10. **Generic stage endpoints (`T-47`).** Built on `T-52`'s guard (`CommandOrigin`, `StageSubjectPort.allowsGenericCommands`,
    error `400 USE_STAGE_ENDPOINT`). Because `T-52` blocks both send-back and reject at its stages while this ticket blocks
    only reject, `StageSubjectPort` gains a kind-aware overload `allowsGenericCommands(stageCode, StageEventKind)` that
    defaults to the one-argument method; `BusinessStageSubjectPort` returns `false` for `REJECT` at `FEE`,
    `SHOP_VERIFICATION`, `DISBURSEMENT`, so `/api/pipeline/applications/{id}/reject` answers `400 USE_STAGE_ENDPOINT` there
    and the dedicated endpoints are used instead. Send-back from `SHOP_VERIFICATION` to `TELE_VERIFICATION` or
    `DISBURSEMENT` to `SHOP_VERIFICATION` stays allowed on `/api/pipeline/applications/{id}/send-back` subject to `T-47` barriers.

## 3. Legacy behaviour (reference)
| # | Rule as the legacy app does it | Legacy code (`file:line`) | Kept? |
|---|---|---|---|
| 1 | Business fee = loan amount × percent ÷ 100, HALF_UP to 2 decimals | `be-main/service/impl/ProcessingFeeServiceImpl.java:92-94` | Yes |
| 2 | Fee percent > 0 and ≤ 100; non-default percent needs ADMIN or APPROVAL_MANAGER and records overriding user | `be-main/service/impl/ProcessingFeeServiceImpl.java:73,126-131` | Yes (via `loan.override_terms`) |
| 3 | Amount paid saved as sent without comparing to fee; many fee rows per application; `double` money | `be-main/service/impl/ProcessingFeeServiceImpl.java:140`; `ProcessingFeeRecord.java:24` | No (one row, exact `totalDue`, `DECIMAL(15,2)`) |
| 4 | Shop verification stores flags, cause, remarks; shop photos in separate `ShopVerificationFile` table | `be-main/controller/ShopVerificationController.java:14`; `ShopVerificationFile.java:17-42` | Flags/cause kept; photos in `application_file` (`SHOP`) |
| 5 | Disbursement stores amount (`double`), date, mode, reference, remarks, collection agent; no stage/double-disbursement check | `be-main/service/impl/DisbursementServiceImpl.java:65-105` | No (stage check, unique `application_id`, `DECIMAL`) |

## 4. Differs from legacy
| # | Legacy | New | Why (issue / decision) |
|---|---|---|---|
| 1 | Fee record and payment are one loose row without ledger entries | `processing_fee` (`DUE`/`PAID`/`WAIVED`) + `loan_charge` / `loan_receipt` + `journal_entry` | `CLAUDE.md` rule 7; `T-54` |
| 2 | No GST support on processing fee | `gst_percent` / `gst_amount` from `loan_product.fee_gst_percent` | Open question `P8` |
| 3 | Disbursement does not create a schedule or check stage | Creates `loan_account`, schedule (`T-09`), journal (`T-08`), agent (`T-36`), stage (`T-47`) | Target architecture; `F7` |
| 4 | Disbursed amount is free input | Defaults to sanctioned amount; lower requires `loan.override_terms`, higher forbidden | Open question `P9` |
| 5 | Shop photos and disbursement proof in separate tables | Stored in `sn_business.application_file` (`SHOP`, `DISBURSEMENT`) | `T-34` / `T-54` |
| 6 | No GPS coordinates on shop visit | Optional `latitude` / `longitude` on `shop_verification` | Open question `C10` |

## 5. Database
| Schema.table | New/Changed | Columns / notes |
|---|---|---|
| `sn_business.processing_fee` | Existing (`V26__T-54`) | `id`, `application_id` (U), `fee_percent`, `fee_percent_overridden_by`, `fee_amount`, `gst_percent`, `gst_amount`, `status`, `amount_paid`, `paid_on`, `payment_mode`, `payment_reference`, `collected_by`, `remarks`, `charge_id`, `receipt_id`, `version`, who-did-it |
| `sn_business.shop_verification` | Existing (`V26__T-54`) | `id`, `application_id`, `round_no` (U), `visit_date`, `visited_by`, `visited_at`, `address_verified`, `activity_verified`, `existence_verified`, `result`, `reject_cause`, `remarks`, `latitude`, `longitude`, who-did-it |
| `sn_business.disbursement` | Existing (`V26__T-54`) | `id`, `application_id` (U), `loan_id` (U), `disbursed_amount`, `disbursed_on`, `mode`, `reference`, `remarks`, `proof_file_id`, `collection_agent_user_id`, `disbursed_by`, `version`, who-did-it |
| `sn_core.lookup_value` | Seed (`V28__T-35`) | `FILE_TYPE` value `DISBURSEMENT_PROOF` |
| `sn_core.permission` / `role_permission` | Seed (`V28__T-35`) | `pipeline.fee.waive` (if distinct from `pipeline.fee.act` — see §15 Q1) |
| `sn_core.ledger_account` | Seed (`V28__T-35`) | `2200` `GST_PAYABLE` (LIABILITY) if GST is credited separately — see §15 Q2 |

```sql
-- backend/src/main/resources/db/migration/V28__T-35_fee_shop_disbursement_seeds.sql
-- (T-52 took V27, so this is V28)
SET @now = NOW(3);

INSERT INTO sn_core.lookup_value (lookup_type_id, code, label, sort_order, active, created_at, created_by)
SELECT t.id, 'DISBURSEMENT_PROOF', 'Disbursement proof', 11, 1, @now, 1
FROM sn_core.lookup_type t
WHERE t.code = 'FILE_TYPE'
  AND NOT EXISTS (
      SELECT 1 FROM sn_core.lookup_value lv
      WHERE lv.lookup_type_id = t.id AND lv.code = 'DISBURSEMENT_PROOF'
  );
```
Action seeds (`sn_core.permission`): `pipeline.fee.act`, `pipeline.shop_verification.act`, `pipeline.disbursement.act`
already exist in `V4__T-47_stage_engine.sql`; `pipeline.fee.waive`, `loan.override_terms`, and `2200 GST_PAYABLE` are
seeded in T-35's migration (`V28__T-35_fee_shop_disbursement_seeds.sql`).

Data from legacy: covered by `T-45` (part B) per `T-54` §5.

## 6. Domain / DTOs
| Class | Package | New/Changed | Fields |
|---|---|---|---|
| `ProcessingFee` / `ProcessingFeeRepository` | `business.applications.domain` | New | Maps `sn_business.processing_fee`; `findByApplicationId` |
| `ShopVerification` / `ShopVerificationRepository` | `business.applications.domain` | New | Maps `sn_business.shop_verification`; `findByApplicationIdOrderByRoundNoAsc`, `findMaxRoundNo` |
| `Disbursement` / `DisbursementRepository` | `business.applications.domain` | New | Maps `sn_business.disbursement`; `findByApplicationId`, `existsByApplicationId` |
| `DocumentAppliesTo` (`core.products.api`) / `ApplicationFileService` | `core.products.api` / `business.applications` | Changed | Support `DISBURSEMENT` category in addition to `GUARANTOR` and `SHOP` |
| `FeeView`, `FeeActionRequest` | `business.applications.api` | New | Fee amounts, GST, status, payment fields, `version`, `action` (`PAY`/`WAIVE`) |
| `ShopVerificationView`, `ShopVerificationRequest` | `business.applications.api` | New | Visit history, shop files, flags, `result`, `rejectCause`, `remarks`, `latitude`, `longitude`, `version` |
| `DisbursementView`, `DisbursementRequest`, `DisbursementResponse` | `business.applications.api` | New | Sanctioned amount, `suggestedAgentId`, `disbursedAmount`, `disbursedOn`, `mode`, `reference`, `proofFileId`, `collectionAgentUserId`, `loanId`, `loanNumber`, `version` |
| `PostingRules` / `AccountCode` | `ledger.journal` / `core.accounts.api` | Changed | Add `feeChargeLines(feeAmount, gstAmount)` (and `GST_PAYABLE` if confirmed in §15 Q2) |

## 7. Endpoints
| Method | Path | Action (`hasAuthority`) | Request | Response | Errors |
|---|---|---|---|---|---|
| `GET` | `/api/business/applications/{id}/fee` | `pipeline.application.view` | — | `FeeView` | `403`, `404` |
| `POST` | `/api/business/applications/{id}/fee` | `pipeline.fee.act` (+ `loan.override_terms` / `pipeline.fee.waive`) | `FeeActionRequest` | `FeeView` | `400`, `403`, `404`, `409` |
| `GET` | `/api/business/applications/{id}/shop-verification` | `pipeline.application.view` | — | `ShopVerificationView` | `403`, `404` |
| `POST` | `/api/business/applications/{id}/shop-verification` | `pipeline.shop_verification.act` | `ShopVerificationRequest` | `ShopVerificationView` | `400`, `403`, `404`, `409` |
| `GET` | `/api/business/applications/{id}/disbursement` | `pipeline.application.view` | — | `DisbursementView` | `403`, `404` |
| `POST` | `/api/business/applications/{id}/disbursement` | `pipeline.disbursement.act` (+ `loan.override_terms`) | `DisbursementRequest` | `DisbursementResponse` | `400`, `403`, `404`, `409` |

Acting user comes from `CurrentUsers.require()`, never from the payload.

## 8. Service logic
- **ProcessingFeeService**: `@Transactional` lock `loan_application` → permission + branch/own scope (checked first so an
  out-of-scope caller gets `403`, not `409`) → verify stage `FEE`, status `IN_PROGRESS`, `version` → compute fee & GST (`ProductCatalog`) → check `loan.override_terms` if
  `feePercent != product.processingFeePercent` → validate `PAY` (mode, date, exact `totalDue`) or `WAIVE` (waive
  permission, remarks) → save `processing_fee` → `StageEngine.complete(ref, "FEE", remarks)` → audit log.
- **ShopVerificationService**: `@Transactional` lock `loan_application` → permission + scope → verify stage `SHOP_VERIFICATION`,
  `version` → insert `shop_verification` (`round_no = max + 1`) → if `APPROVED`, require all 3
  flags true + ≥1 active `SHOP` file and call `StageEngine.complete(ref, "SHOP_VERIFICATION", remarks)`; if
  `REJECTED`, require `rejectCause` and call `StageEngine.reject(ref, "SHOP_VERIFICATION", remarks)` → audit log.
- **DisbursementService**: `@Transactional` lock `loan_application` → permission + scope → verify stage `DISBURSEMENT`, `version` → re-check `canApply`, guarantor blacklist, `processing_fee` settled (`PAID`/`WAIVED`), and
  no existing disbursement → validate amount (`loan.override_terms` if lower), date, mode, proof file, agent →
  generate `loan_number` → create `BusinessLoanAccount` → `ScheduleService.write(...)` → `JournalService`
  (`DISBURSEMENT`) → post fee `loan_charge` + `loan_receipt` + journal if `PAID` and link `charge_id`/`receipt_id` →
  save `Disbursement` → `AgentAssignmentService.assignAtDisbursement(...)` → `StageEngine.complete(ref,
  "DISBURSEMENT", remarks)` → audit log.

## 9. Screens
N/A — UI stage forms (`FeeStageForm`, `ShopStageForm`, `DisbursementStageForm`) are delivered in `T-19` (`docs/order-of-work.md`, decision D4).

## 10. Edge cases
- Stale screen `version` after a send-back or concurrent edit → `409 CONFLICT` before any write.
- Double disbursement attempt on same `application_id` → `409 ALREADY_DISBURSED` + DB `UNIQUE (application_id)`.
- Zero fee (`fee_percent = 0.0000` via override or `WAIVED`) → `processing_fee` settled with `0.00`, no `loan_charge`
  or `loan_receipt` created at disbursement.
- Customer deactivated or guarantor blacklisted between `TELE_VERIFICATION` and `DISBURSEMENT` → disbursement
  blocked (`400 CUSTOMER_NOT_ACTIVE` / `400 GUARANTOR_BLACKLISTED`).
- `DISBURSEMENT` proof file deleted or belongs to another application → `400 DISBURSEMENT_PROOF_INVALID`.

## 11. Tests
**Backend unit**
| ID | Class/method | Given / When / Then |
|---|---|---|
| U1 | `ProcessingFeeCalculatorTest` | `HALF_UP` rounding for fee and GST across odd principals and percents |
| U2 | `PostingRulesFeeTest` | `feeChargeLines` debits `FEE_RECEIVABLE` and credits `FEE_INCOME` (+ `GST_PAYABLE`) in balance |

**Backend integration (Testcontainers)**: including 403 per endpoint for a user without the action
| ID | Call | User/action | Expected |
|---|---|---|---|
| I1–I3 | `GET` fee / shop / disbursement | User without `pipeline.application.view` / out of branch scope | `403` |
| I4–I6 | `POST` fee / shop / disbursement | User without `pipeline.*.act` | `403` |
| I7 | `POST .../fee` (override % without `loan.override_terms`) | User with `pipeline.fee.act` only | `403` |
| I8 | `POST .../fee` (`PAY` exact vs mismatch, `WAIVE`) | Authorised user | `200` on exact / waive, `400` on mismatch, stage → `SHOP_VERIFICATION` |
| I9 | `POST .../shop-verification` (`APPROVED` with/without `SHOP` photo; `REJECTED`) | Authorised user | `400` without photo; `200` with photo → `DISBURSEMENT`; `200` `REJECTED` → `FAILED` |
| I10 | `POST .../disbursement` (happy path with `PAID` fee) | Authorised user | `200`: `loan_account`, schedule, `DISBURSEMENT` + `CHARGE` + `RECEIPT` journal entries, `processing_fee.charge_id`/`receipt_id` linked, agent assigned, stage → `DISBURSED / DONE` |
| I11 | `POST .../disbursement` (lower amount without `loan.override_terms`, double disbursement, stale version) | Various | `403` / `409` / `409` |

**Playwright (`frontend/e2e/T-35-*.spec.ts`)**
N/A — screens are in `T-19`.

**Manual**
None.

## 12. Rollback
Code: revert the PR. DB:
```sql
DELETE FROM sn_core.lookup_value
WHERE code = 'DISBURSEMENT_PROOF'
  AND lookup_type_id = (SELECT id FROM sn_core.lookup_type WHERE code = 'FILE_TYPE');
```
Data impact: none on existing tables; `processing_fee`, `shop_verification`, and `disbursement` tables remain from `T-54`.

## 13. Docs to update (docs-sync)
- [ ] `docs/base/database.md`  - [ ] `docs/base/api.md`  - [ ] `docs/base/screens.md`
- [ ] `docs/architecture.md` (only if structure changed)  - [ ] `docs/KNOWN_GAPS.md`

## 14. Assumptions
- **A1 (Fee payment at `FEE` stage, ledger posting at `DISBURSEMENT`):** Because `sn_business.loan_charge` and
  `sn_business.loan_receipt` require a `NOT NULL loan_id`, the fee is recorded in `sn_business.processing_fee` at the
  `FEE` stage and posted into `loan_charge`, `loan_receipt`, `loan_allocation`, and `journal_entry` atomically when
  `loan_account` is created at `DISBURSEMENT`.
- **A1a (No cash-limit check on the deferred fee receipt):** the fee cash moved at the `FEE` stage on `paid_on`; the
  `loan_receipt` posted at `DISBURSEMENT` therefore skips `CashLimitGuard` (owner, review 2026-12-29). Receipt posting via
  `/api/collection/receipts` keeps the guard.
- **A2 (`ApplicationFileService` category):** `T-34`'s `ApplicationFileService` will be extended to accept
  `applies_to = DISBURSEMENT` (permitted in DB since `V26__T-54`) using `FILE_TYPE = DISBURSEMENT_PROOF`.
- **A3 (Legacy reference):** `D:\shreenidhi-legacy-ref` is not mounted in this workspace, so legacy citations in §3
  are carried from `docs/base/features.md`, `docs/base/open-questions.md`, and `docs/features/T-54-remaining-target-tables/spec.md`.

## 15. Open questions
All three open questions decided by the owner (2026-12-23, suggestions taken):
1. **Q1 (Fee waive permission):** Dedicated `pipeline.fee.waive` permission, seeded to `ADMIN` only.
2. **Q2 (GST ledger account):** Seed `GST_PAYABLE` (`2200`, `LIABILITY`) in `sn_core.ledger_account` + `AccountCode` so tax liability is separated from fee income.
3. **Q3 (Cash handover / backdate on fee & disbursement):** At disbursement `receipt_id` is posted with `received_on = paid_on` (or `disbursed_on` if `paid_on` is outside the backdate window).
4. **Review 2026-12-29 (owner):** the developer's post-approval edits are confirmed: `409 INVALID_STAGE` / `STALE_VERSION`
   codes; `status IN ('IN_PROGRESS', 'APPROVED')` at `DISBURSEMENT`; hard `product.backdateLimitDays` with `400
   BACKDATE_EXCEEDED` (no override); `loan.override_terms` and `2200 GST_PAYABLE` seeded in `V28`. Rule 10 rebuilt on the
   `T-52` guard (`USE_STAGE_ENDPOINT`); migration renumbered `V28` because `T-52` took `V27`; cash-limit guard skipped on
   the deferred fee receipt (A1a).
