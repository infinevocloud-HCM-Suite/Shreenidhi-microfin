# T-38 Spec Checklist

Spec: [spec.md](spec.md)
Branch: `feature/T-38-receipt-reversal-bounce`

| item | spec line | code file:line | test file:line | done |
|---|---|---|---|---|
| **Business Rules** | | | | |
| R1: `collection.reversal.request` scoped (`ALL`/`BRANCH`/`OWN`); receipt in caller workspace; out of scope → 404 | spec.md:44-45 | | | [ ] |
| R2: Kind `CORRECTION` (any mode) or `CHEQUE_BOUNCE` (`mode = CHEQUE` only, else 409 `NOT_A_CHEQUE`) | spec.md:46-47 | | | [ ] |
| R3: Reason trimmed 10–500 chars (else 400 `REVERSAL_REASON_REQUIRED`); copied to reversing receipt & audit | spec.md:48-49 | | | [ ] |
| R4: Reversible receipt: not a reversal (409 `RECEIPT_IS_REVERSAL`), not reversed (409 `RECEIPT_ALREADY_REVERSED`), no `PENDING` request (409 `REVERSAL_ALREADY_PENDING` + `uk_rrr_pending`) | spec.md:50-52 | | | [ ] |
| R5: Time window at request time only (`receipt.reversal_window_days` / `receipt.bounce_window_days`, seeded 0 = no limit); if > 0 and `today - receipt_date > window` → 409 `REVERSAL_WINDOW_PASSED` with window & receipt date | spec.md:53-58 | | | [ ] |
| R6: Loan state `ACTIVE`/`OVERDUE`/`NPA`/`CLOSED` allowed; `WRITTEN_OFF`/`FORECLOSED` → 409 `LOAN_NOT_REVERSIBLE` | spec.md:59-60 | | | [ ] |
| R7: Charges since waived: allocation to charge with another `loan_charge.reverses_charge_id` → 409 `RECEIPT_CHARGE_WAIVED` | spec.md:61-64 | | | [ ] |
| R8: Request row inserted `PENDING`, `requested_by = CurrentUser.userId()`, `requested_at = now`; no money moves; audit `INSERT` | spec.md:65-66 | | | [ ] |
| R9: `collection.reversal.approve` scoped; self-approval/reject allowed only if caller holds both `request` & `approve` at scope `ALL` (else 403 `REVERSAL_SELF_APPROVAL`); self-approval prefixes note `"SELF-APPROVED: "` & audit reason `"SELF-APPROVED"`; only `PENDING` (else 409 `REVERSAL_NOT_PENDING`) | spec.md:69-75 | | | [ ] |
| R10: Reject: note required 10–500 (400 `DECISION_NOTE_REQUIRED`) → `REJECTED`, `decided_by`, `decided_at`, `decision_note`; no money moves; audit `UPDATE` | spec.md:76-77 | | | [ ] |
| R11: Approve: note optional (≤ 500); re-check R4 (already reversed), R6, R7 under loan lock (not R5); post reversal + update request `APPROVED` in one tx | spec.md:78-80 | | | [ ] |
| R12: Cancel: maker (`requested_by`) with `collection.reversal.request` may cancel `PENDING` → `CANCELLED` (else 403 / 409 `REVERSAL_NOT_PENDING`); audit `UPDATE` | spec.md:81-82 | | | [ ] |
| R13: Reversing `loan_receipt`: `-original.amount`, same `mode`, `reference = NULL`, same `emi_only`, `receipt_date = today` (IST), `NumberGenerator.next(RECEIPT, ...)`, `request_id = "REV-" + zeroPad10(reqId)`, `collected_by = original.collected_by`, `recorded_by = approver`, `status = POSTED`, `reverses_receipt_id = original.id`, `reversal_reason = "<KIND>: <reason>"` (≤ 500), today's `outstanding_after`/`instalment_due_after`/`charges_due_after` | spec.md:85-92 | | | [ ] |
| R14: Mirror `loan_allocation` rows: `-original.amount`, same `installment_id`/`charge_id`/`kind`; Σ = reversing receipt amount else `IllegalStateException` | spec.md:93-96 | | | [ ] |
| R15: Instalment cache for touched rows: `paid_amount += mirror` (≥ 0 else `IllegalStateException`), `paid_on = NULL` unless fully paid, status `PAID` / `OVERDUE` (`due_date < today`) / `PARTLY_PAID` (`paid_amount > 0`) / `PENDING` | spec.md:97-100 | | | [ ] |
| R16: Journal `REVERSAL`: `entry_date = today`, `source_table = loan_receipt`, `source_id = reversalReceiptId`, `reversal_of_entry_id = originalEntryId`, `request_id`, lines with swapped `direction`, same `account`/`amount`/`agent_user_id`, memo `"Reversal: ..."`, balanced | spec.md:101-106 | | | [ ] |
| R17: `loan_account.cached_outstanding` = `maxCollectible` after reversal (today) | spec.md:107 | | | [ ] |
| R18: Bounce charge (`CHEQUE_BOUNCE` only): if `receipt.bounce_charge > 0`, insert `loan_charge` (`BOUNCE`, `amount`, `charged_on = today`, `installment_id = NULL`, `period_key = "RCPT-" + originalId`, `reason = "Cheque <ref> bounced: <reason>"` ≤ 500, `approved_by = approver`) + `CHARGE` journal Dr `PENALTY_RECEIVABLE` Cr `PENALTY_INCOME`; if 0, no charge & `bounce_charge_id = NULL` | spec.md:108-114 | | | [ ] |
| R19: Loan status (`LoanStatusService.applyAfterReversal` via `LoanStatusListener.onReceiptReversed`): `CLOSED` reopened (`closed_on = NULL`, reason `"Reopened: receipt <orig> reversed by <rev>"`); open loan takes target even when worse (reason `"Receipt <orig> reversed; DPD <n>"`); no history row if unchanged | spec.md:115-120 | | | [ ] |
| R20: Audit / events: `ReceiptReversed` published inside tx; `ReversalAuditListener` writes `audit_log` (`table = loan_receipt`, `row_id = originalId`, `action = REVERSE`, `after = event`, `reason`); request `INSERT`/`UPDATE` audit rows | spec.md:121-125 | | | [ ] |
| R21: Concurrency lock order: `loan_account` (`lockById`) → `receipt_reversal_request` (`lockById`) → `NumberGenerator` (branch → `number_sequence`) | spec.md:128-131 | | | [ ] |
| R22: Display: `ReceiptResponse` / `ReceiptSummary` reversed status + reversal fields; print shows diagonal `CANCELLED` stamp + reversing receipt no; reversing receipt prints `"Reversal of <orig>"` | spec.md:134-137 | | | [ ] |
| R23: Reference re-use: `ReferenceResolver` checks `(mode, ref)` and `ref/<n>`; if all holders reversed, store smallest free `ref/<n>` (`n >= 2`), else 409 `REFERENCE_ALREADY_USED`; `> 50` chars → 400 `VALIDATION_FAILED`; idempotent replay treats `ref/<n>` as `ref` | spec.md:140-147 | | | [ ] |
| **Migration & Permissions (V19)** | | | | |
| M1: `sn_business.receipt_reversal_request` & `sn_group.receipt_reversal_request` DDL (`uk_rrr_pending`, indexes, FKs, CHECKs) | spec.md:207-265 | | | [ ] |
| M2: `sn_core.app_setting` seeds (`receipt.reversal_window_days=0`, `receipt.bounce_window_days=0`, `receipt.bounce_charge=0.00`) | spec.md:267-275 | | | [ ] |
| M3: `sn_core.permission` (`collection.reversal.view` SCREEN 560, `collection.reversal.request` BUTTON 561, `collection.reversal.approve` BUTTON 562) + `ReversalPermissions` | spec.md:277-287,306-308 | | | [ ] |
| M4: `sn_core.role_permission` ADMIN `ALL` grants for all 3 permissions | spec.md:289-296 | | | [ ] |
| M5: `sn_core.menu_item` `receipt-reversals` under `collection` (`/app/collection/reversals`, sort 404) | spec.md:298-303 | | | [ ] |
| M6: `AppGrantsFlywayCallback` `MUTABLE_TABLES` includes `receipt_reversal_request` for `sn_business` and `sn_group` | spec.md:195-197 | | | [ ] |
| **Endpoints** | | | | |
| E1: `POST /api/receipts/{receiptId}/reversal-requests` (`collection.reversal.request`) → 201 `ReversalRow` + `Location` | spec.md:360 | | | [ ] |
| E2: `GET /api/receipt-reversals?status=&page=&size=` (`collection.reversal.view`, default `PENDING`, oldest pending first / others newest first) | spec.md:361 | | | [ ] |
| E3: `GET /api/receipt-reversals/{id}` (`collection.reversal.view`) → 200 `ReversalDetail` | spec.md:362 | | | [ ] |
| E4: `POST /api/receipt-reversals/{id}/approve` (`collection.reversal.approve`) → 200 `ReversalRow` | spec.md:363 | | | [ ] |
| E5: `POST /api/receipt-reversals/{id}/reject` (`collection.reversal.approve`) → 200 `ReversalRow` | spec.md:364 | | | [ ] |
| E6: `POST /api/receipt-reversals/{id}/cancel` (`collection.reversal.request`) → 200 `ReversalRow` | spec.md:365 | | | [ ] |
| E7: `GET /api/receipts/by-number?receiptNumber=` (`collection.view`) → 200 `ReceiptResponse` / 404 | spec.md:366 | | | [ ] |
| E8: `GET /api/receipts/{id}` returns new reversal fields & `reversal` options | spec.md:367 | | | [ ] |
| E9: `POST /api/loans/{loanId}/receipts` resolves re-usable reference `<ref>/<n>` & idempotent replay | spec.md:368 | | | [ ] |
| **Screens & UI** | | | | |
| S1: `ReversalsPage.tsx` (`/app/collection/reversals`, `RequireAction('collection.reversal.view')`, `fallbackLanding: true`): receipt search, status tabs with counts, table, Approve/Reject/Cancel actions, self-approval confirm message | spec.md:453,456 | | | [ ] |
| S2: `ReversalDetailDrawer.tsx`: original allocations to undo + `bounceChargeIfApproved` | spec.md:453 | | | [ ] |
| S3: `ReceiptPage.tsx` / `ReceiptCard.tsx` / `receiptPrint.css` / `ReversalRequestDialog.tsx`: REVERSED chip, "Reversed by...", "Reversal of...", diagonal `CANCELLED` print stamp, Request reversal / Report cheque bounce buttons, `blockedReason` hint, pending banner | spec.md:454 | | | [ ] |
| S4: `reversalsApi.ts`, `useReversals.ts`, `ReversalKindChip.tsx`, `ReversalStatusChip.tsx`, i18n keys (`ledger:reversal.*`, `menu.receipt-reversals`) in all locales | spec.md:455 | | | [ ] |
| **Backend Unit Tests** | | | | |
| U1: `ReversalGuardsTest.window` — window 0 (400d ok), correction 7 (7 ok, 8 → `REVERSAL_WINDOW_PASSED`), bounce 30 (30 ok, 31 refused) | spec.md:497 | | | [ ] |
| U2: `ReversalGuardsTest.state` — reversal row → `RECEIPT_IS_REVERSAL`; reversed → `RECEIPT_ALREADY_REVERSED`; UPI + bounce → `NOT_A_CHEQUE`; WRITTEN_OFF/FORECLOSED → `LOAN_NOT_REVERSIBLE`; CLOSED → ok; waived charge alloc → `RECEIPT_CHARGE_WAIVED` | spec.md:498 | | | [ ] |
| U3: `ReversalPostingServiceTest.workedExample` — receipt `-1000.00`, 8 mirror allocs, rows 31–34 OVERDUE paid 100/0/0/0, `paid_on` NULL, snapshots, event fields | spec.md:499 | | | [ ] |
| U4: `ReversalPostingServiceTest.instalmentStatus` — `PARTLY_PAID`, `PENDING`, untouched earlier row | spec.md:500 | | | [ ] |
| U5: `ReversalPostingServiceTest.bounceCharge` — setting 250 → `BOUNCE` row, `RCPT-<id>`, `CHARGE` entry; setting 0 → no row | spec.md:501 | | | [ ] |
| U6: `PostingRulesTest.reversalLines` — T-08 U13 lines → swapped directions, same agent on `CASH_IN_HAND`, Σ Dr = Σ Cr | spec.md:502 | | | [ ] |
| U7: `ReversalServiceTest.makerChecker` — own request BRANCH → `REVERSAL_SELF_APPROVAL`; request ALL + approve ALL → approved, `SELF-APPROVED: ...`, audit reason `SELF-APPROVED`; non-pending → `REVERSAL_NOT_PENDING`; reject no note → `DECISION_NOTE_REQUIRED`; cancel other user → Forbidden | spec.md:503 | | | [ ] |
| U8: `ReversalServiceTest.reason` — 9 chars → `REVERSAL_REASON_REQUIRED`; 501 → 400 | spec.md:504 | | | [ ] |
| U9: `LoanStatusServiceTest.applyAfterReversal` — CLOSED + DPD 0 → ACTIVE, `closed_on` NULL, reopen reason; ACTIVE + DPD 7 → OVERDUE; NPA stays NPA; ACTIVE DPD 0 → no history row | spec.md:505 | | | [ ] |
| U10: `ArchitectureTest` — `..ledger.reversal..` no `..business..`/`..group..`; `setPaidAmount`/`setCachedOutstanding` only `..ledger.posting..`; `ReversalRequestBase.setStatus` only `..ledger.reversal..` | spec.md:507 | | | [ ] |
| U11: `ReferenceResolverTest` — free → `ref`; reversed → `ref/2`; `ref` & `ref/2` reversed → `ref/3`; live → `REFERENCE_ALREADY_USED`; 49-char → `VALIDATION_FAILED`; replay `ref` matches `ref/2` | spec.md:506 | | | [ ] |
| **Backend Integration Tests** | | | | |
| I1: `POST /api/receipts/{id}/reversal-requests` CORRECTION (BRANCH maker) → 201 PENDING, audit `INSERT`, no money rows | spec.md:513 | | | [ ] |
| I2: `POST /api/receipt-reversals/{id}/approve` → 200 APPROVED, reversing receipt + 8 allocs, `REVERSAL` entry + `reversal_of_entry_id`, instalments as U3, `cached_outstanding` restored, audit `REVERSE`, `GET /api/receipts/{orig}` REVERSED + `reversedByReceiptNumber` | spec.md:514 | | | [ ] |
| I3: Trial balance after I2 identical to before receipt; `CASH_IN_HAND` for agent nets to 0 | spec.md:515 | | | [ ] |
| I4: Self-approval BRANCH → 403 `REVERSAL_SELF_APPROVAL`; both ALL (ADMIN) → 200, `selfApproved = true` | spec.md:516 | | | [ ] |
| I5: Missing actions (`request`/`approve`/`view`) → 403 on request, approve, reject, list | spec.md:517 | | | [ ] |
| I6: Other branch loan (BRANCH maker) → 404 | spec.md:518 | | | [ ] |
| I7: 400d old request with window 0 → 201; window set to 7, 8d old → 409 `REVERSAL_WINDOW_PASSED` | spec.md:519 | | | [ ] |
| I8: Second request while PENDING → 409 `REVERSAL_ALREADY_PENDING` | spec.md:520 | | | [ ] |
| I9: CHEQUE bounce with `bounce_charge=250` → BOUNCE 250.00 open, `chargesDue=300.00`, next 300 receipt allocates both as PENALTY | spec.md:521 | | | [ ] |
| I10: Receipt closing loan (T-11), then reversed → loan ACTIVE/OVERDUE, `closed_on` NULL, history `"Reopened: ..."` | spec.md:522 | | | [ ] |
| I11: Write off loan after request, then approve → 409 `LOAN_NOT_REVERSIBLE`, request stays PENDING | spec.md:523 | | | [ ] |
| I12: Reject with note; cancel by maker → REJECTED / CANCELLED, no money rows, audit `UPDATE` | spec.md:524 | | | [ ] |
| I13: `ReversalConcurrencyIT`: 2 checkers approve same request; 1 receipt + 1 reversal on same loan in parallel → 1 reversing receipt, other 409, no deadlock, dues consistent | spec.md:525 | | | [ ] |
| I14: `GET /api/receipt-reversals?status=PENDING` BRANCH/OWN → scoped rows, `canDecide` false on own requests | spec.md:526 | | | [ ] |
| I15: `GET /api/receipts/by-number?receiptNumber=B001/25-26/00001` → 200; unknown → 404 | spec.md:527 | | | [ ] |
| I16: Group loan CHEQUE bounce approved → rows in `sn_group`, `sn_business` unchanged | spec.md:528 | | | [ ] |
| I17: V19 seeds + grants → 3 permissions, ADMIN grants, menu item, 3 settings; `sn_app` can UPDATE `receipt_reversal_request`, cannot UPDATE/DELETE `loan_receipt` | spec.md:529 | | | [ ] |
| I18: `findLatestPostedReceiptDate` ignores reversal row & reversed original | spec.md:530 | | | [ ] |
| I19: CHEQUE `123456` bounced, new CHEQUE `123456` → 201 `123456/2`; same `requestId` → 200 replay; another `123456` while `/2` live → 409 `REFERENCE_ALREADY_USED` | spec.md:531 | | | [ ] |
| **Playwright E2E (`frontend/e2e/T-38-receipt-reversal.spec.ts`)** | | | | |
| P1: CASH receipt in window → "Request reversal" visible, "Report cheque bounce" hidden | spec.md:537 | | | [ ] |
| P2: CHEQUE receipt → both buttons visible | spec.md:538 | | | [ ] |
| P3: Request reversal: 5 chars → client message, no POST; 12 chars → POST `kind=CORRECTION`, pending banner | spec.md:539 | | | [ ] |
| P4: `blockedReason = REVERSAL_WINDOW_PASSED` → buttons hidden, hint with window end | spec.md:540 | | | [ ] |
| P5: `/app/collection/reversals` pending table, tab counts, Approve → POST approve → leaves Pending + toast | spec.md:542 | | | [ ] |
| P6: Reject without note → client message; with note → POST reject | spec.md:543 | | | [ ] |
| P7: Own request: `canDecide=false, canCancel=true` → Cancel visible, no Approve/Reject; `canDecide=true` → self-approval warning before POST | spec.md:544 | | | [ ] |
| P8: Reversed receipt + Print → REVERSED chip, "Reversed by...", print view `CANCELLED` stamp | spec.md:545 | | | [ ] |
| P9: Without `collection.reversal.view` → `/app/collection/reversals` redirects `/unauthorized`; menu item absent | spec.md:546 | | | [ ] |
| P10: Reversals search `B001/25-26/00001` → `GET /api/receipts/by-number?receiptNumber=B001%2F25-26%2F00001` → navigates to receipt page | spec.md:547 | | | [ ] |
| P11: Record CHEQUE `123456` → 201 `123456/2` → receipt card shows `123456/2` | spec.md:541 | | | [ ] |
