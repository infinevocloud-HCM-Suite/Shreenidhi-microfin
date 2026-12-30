# T-44 Implementation Checklist

Branch: `feature/T-44-group-fee-disbursement` (stacked on `origin/feature/T-43-group-application` `e5138f6`)
Spec: `docs/features/T-44-group-fee-disbursement/spec.md` (`APPROVED`, 2026-12-30)

| item | spec line | code file:line | test file:line | done |
|---|---|---|---|---|
| Rule 1: `FEE` permission (`pipeline.fee.act`), `GROUP` branch/`OWN` scope checked before `409 INVALID_STAGE`/`STALE_VERSION` | spec.md:38-44 | pending | pending | no |
| Rule 2: Fee (`feePercent` override `0..100` needs `loan.override_terms`), GST (`feeGstPercent`), `otherFeeAmount` (`>= 0`, `> 0` needs `loan.override_terms`), `totalDue` scale 2 `HALF_UP` | spec.md:45-53 | pending | pending | no |
| Rule 3: `FEE` `PAY` (`PAYMENT_MODE`, `paidOn <= today` within backdate limit, `amountPaid == totalDue`) and `WAIVE` (`pipeline.fee.waive`, remarks 5–500) advance `FEE → DISBURSEMENT / PENDING`; `charge_id`/`receipt_id` stay null | spec.md:54-64 | pending | pending | no |
| Rule 4: One fee row per application (`UNIQUE application_id`); double settlement → `409 FEE_ALREADY_SETTLED` | spec.md:65-67 | pending | pending | no |
| Rule 5: `DISBURSEMENT` permission (`pipeline.disbursement.act`), `GROUP` scope first, state `IN_PROGRESS|APPROVED` + `DISBURSEMENT` + `PENDING|SENT_BACK`, matching `version`, no double disbursement (`409 ALREADY_DISBURSED`) | spec.md:70-75 | pending | pending | no |
| Rule 6: Eligibility re-check: active member + nominee (`MEMBER_NOT_ACTIVE`), active centre (`CENTRE_NOT_ACTIVE`), min members (`CENTRE_BELOW_MIN_MEMBERS`), active centre agent (`CENTRE_NO_ACTIVE_AGENT`), settled fee (`PROCESSING_FEE_NOT_SETTLED`) | spec.md:76-81 | pending | pending | no |
| Rule 7: `disbursedAmount` (`> 0`, `<= sanctioned`, lower needs `loan.override_terms`), `disbursedOn <= today` within backdate limit (`INVALID_DATE`/`BACKDATE_EXCEEDED`), active `PAYMENT_MODE` | spec.md:82-87 | pending | pending | no |
| Rule 8: `firstDueDate` derivation: `DAILY` ↔ `centre.meetingDay == DAILY` (`null`), `WEEKLY`/`FORTNIGHTLY`/`MONTHLY` ↔ `MON..SUN` (`next` meeting day after `disbursedOn`, optional override in `(disbursedOn, endDate]`), else `409 MEETING_DAY_FREQUENCY_MISMATCH` / `400 FIRST_DUE_INVALID` | spec.md:88-96 | pending | pending | no |
| Rule 9: Atomic `PostingService.postDisbursement(GROUP, ...)` (loan + schedule + `DISBURSEMENT` journal + optional fee `CHARGE`/`RECEIPT` + link `charge_id`/`receipt_id` + `GroupDisbursement` insert + `StageEngine.complete` → `DISBURSED/DONE` + `audit_log`) | spec.md:97-112 | pending | pending | no |
| Rule 10: Generic `/reject` at `FEE` / `DISBURSEMENT` blocked (`USE_STAGE_ENDPOINT`); send-back across `FEE`/`DISBURSEMENT` blocked (`BARRIER`) | spec.md:113-116 | pending | pending | no |
| §5 DB: Reuses existing `sn_group.processing_fee`, `disbursement`, `loan_*`, `V4`/`V28`/`V38` seeds (zero new Flyway migration) | spec.md:139-151 | pending | pending | no |
| §6 Domain/DTOs/Service: `GroupProcessingFee`, `GroupDisbursement`, repositories, DTOs, `GroupFeeService`, `GroupDisbursementService`, `DisbursementCommand` (`firstDueDate`, `otherFeeAmount`) & `PostingService` | spec.md:155-164 | pending | pending | no |
| §7 Endpoints: `GET`/`POST /api/group/applications/{id}/fee` and `/disbursement` in `GroupStageActionController` | spec.md:167-173 | pending | pending | no |
| §9 Frontend: `GroupFeeStageForm.tsx`, `GroupDisbursementStageForm.tsx`, `GroupApplicationDetailDrawer.tsx`, `groupPipelineApi.ts`, `types.ts`, i18n (`en`/`kn`) | spec.md:195-210 | pending | pending | no |
| `U1` (`GroupFeeServiceTest`): Fee/GST/`otherFeeAmount` rounding, `loan.override_terms` guards, `amountPaid != totalDue` 400, `WAIVE` permission/remarks | spec.md:223 | pending | pending | no |
| `U2` (`GroupDisbursementServiceTest`): Next meeting-day `firstDueDate` derivation (`WEEKLY`/`FORTNIGHTLY`/`MONTHLY`), `MEETING_DAY_FREQUENCY_MISMATCH` 409, `loan.override_terms` on lower amount | spec.md:224 | pending | pending | no |
| `I1`–`I4`: `403` when missing `pipeline.application.view`, `pipeline.fee.act`, `pipeline.disbursement.act` or out of branch scope | spec.md:229-230 | pending | pending | no |
| `I5`: `POST /fee` (`PAY` exact vs mismatch 400, `otherFeeAmount` override, `WAIVE` → `DISBURSEMENT / PENDING`) | spec.md:231 | pending | pending | no |
| `I6`–`I7`: `POST /disbursement` (`WEEKLY` on `WEDNESDAY` with `PAID` fee → `DISBURSEMENT`+`CHARGE`+`RECEIPT` journals & `charge_id`/`receipt_id`; `MONTHLY`/`FORTNIGHTLY` with `WAIVED` fee) | spec.md:232-233 | pending | pending | no |
| `I8`–`I10`: Double disburse / stale version / unsettled fee / inactive member/centre/min members / no active agent, `OWN` centre holder vs non-holder `403`, generic `/reject` `400 USE_STAGE_ENDPOINT` | spec.md:234-236 | pending | pending | no |
| `P1`–`P4` (`frontend/e2e/T-44-group-fee-disbursement.spec.ts`): Fee `PAY` + mismatch validation, `WAIVE` + `loan.override_terms` gating, Disbursement with meeting day + first due date + `/app/loans/{id}` link, view-only hides action controls | spec.md:239-245 | pending | pending | no |
