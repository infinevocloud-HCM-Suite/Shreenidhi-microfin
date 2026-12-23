# T-35 Checklist

| item | spec line | code file:line | test file:line | done |
|---|---|---|---|---|
| Rule 1: `FEE` stage, status, version, `pipeline.fee.act` + scope | spec §2.1 | | | |
| Rule 2: Fee & GST calc (`HALF_UP`), `loan.override_terms` on % override | spec §2.2 | | | |
| Rule 3: `PAY` exact `totalDue` vs `WAIVE` (`pipeline.fee.waive`, remarks) | spec §2.3 | | | |
| Rule 4: One fee row per app; `409 FEE_ALREADY_SETTLED` | spec §2.4 | | | |
| Rule 5: `SHOP_VERIFICATION` stage, status, version, `pipeline.shop_verification.act` | spec §2.5 | | | |
| Rule 6: Insert-only `shop_verification` round; 3 flags + `SHOP` photo on `APPROVED`; `reject_cause` on `REJECTED` | spec §2.6 | | | |
| Rule 7: `DISBURSEMENT` stage, version, permission, `canApply`, blacklist, fee settled | spec §2.7 | | | |
| Rule 8: Disbursed amount (`<= sanctioned`, `loan.override_terms` if lower), date, mode, proof, agent | spec §2.8 | | | |
| Rule 9: Atomic `loan_account`, `ScheduleService.write`, `DISBURSEMENT` journal, fee `loan_charge`+`loan_receipt`+journal + link, `disbursement`, `assignAtDisbursement`, `StageEngine.complete` | spec §2.9 | | | |
| Rule 10: Generic `reject`/`send-back` rules (`BusinessStageSubjectPort`) | spec §2.10 | | | |
| Migration `V27__T-35_fee_shop_disbursement_seeds.sql` (`DISBURSEMENT_PROOF`, `pipeline.fee.waive`, `GST_PAYABLE`) | spec §5 | | | |
| `GET /api/business/applications/{id}/fee` (`pipeline.application.view`) | spec §7 | | | |
| `POST /api/business/applications/{id}/fee` (`pipeline.fee.act`) | spec §7 | | | |
| `GET /api/business/applications/{id}/shop-verification` (`pipeline.application.view`) | spec §7 | | | |
| `POST /api/business/applications/{id}/shop-verification` (`pipeline.shop_verification.act`) | spec §7 | | | |
| `GET /api/business/applications/{id}/disbursement` (`pipeline.application.view`) | spec §7 | | | |
| `POST /api/business/applications/{id}/disbursement` (`pipeline.disbursement.act`) | spec §7 | | | |
| `U1`: `ProcessingFeeCalculatorTest` | spec §11 | | | |
| `U2`: `PostingRulesFeeTest` | spec §11 | | | |
| `I1`–`I3`: `GET` fee / shop / disbursement `403` | spec §11 | | | |
| `I4`–`I6`: `POST` fee / shop / disbursement `403` | spec §11 | | | |
| `I7`: `POST .../fee` override % without `loan.override_terms` → `403` | spec §11 | | | |
| `I8`: `POST .../fee` `PAY` exact / mismatch `400` / `WAIVE` → `SHOP_VERIFICATION` | spec §11 | | | |
| `I9`: `POST .../shop-verification` `APPROVED` (no photo `400`, with photo → `DISBURSEMENT`) & `REJECTED` → `FAILED` | spec §11 | | | |
| `I10`: `POST .../disbursement` happy path (`loan_account`, schedule, journals, fee links, agent, `DISBURSED / DONE`) | spec §11 | | | |
| `I11`: `POST .../disbursement` lower amount `403`, double disbursement `409`, stale version `409` | spec §11 | | | |
