# T-35 Checklist

| item | spec line | code file:line | test file:line | done |
|---|---|---|---|---|
| Rule 1: `FEE` stage, status, version, `pipeline.fee.act` + scope | spec §2.1 | `ProcessingFeeService.java:83` | `BusinessFeeShopDisbursementIntegrationTest.java:186` | yes |
| Rule 2: Fee & GST calc (`HALF_UP`), `loan.override_terms` on % override | spec §2.2 | `ProcessingFeeCalculator.java:16` | `ProcessingFeeCalculatorTest.java:12` | yes |
| Rule 3: `PAY` exact `totalDue` vs `WAIVE` (`pipeline.fee.waive`, remarks) | spec §2.3 | `ProcessingFeeService.java:117` | `BusinessFeeShopDisbursementIntegrationTest.java:212` | yes |
| Rule 4: One fee row per app; `409 FEE_ALREADY_SETTLED` | spec §2.4 | `ProcessingFeeService.java:125` | `BusinessFeeShopDisbursementIntegrationTest.java:301` | yes |
| Rule 5: `SHOP_VERIFICATION` stage, status, version, `pipeline.shop_verification.act` | spec §2.5 | `ShopVerificationService.java:65` | `BusinessFeeShopDisbursementIntegrationTest.java:244` | yes |
| Rule 6: Insert-only `shop_verification` round; 3 flags + `SHOP` photo on `APPROVED`; `reject_cause` on `REJECTED` | spec §2.6 | `ShopVerificationService.java:88` | `BusinessFeeShopDisbursementIntegrationTest.java:258` | yes |
| Rule 7: `DISBURSEMENT` stage, version, permission, `canApply`, blacklist, fee settled | spec §2.7 | `DisbursementService.java:167` | `BusinessFeeShopDisbursementIntegrationTest.java:302` | yes |
| Rule 8: Disbursed amount (`<= sanctioned`, `loan.override_terms` if lower), date, mode, proof, agent | spec §2.8 | `DisbursementService.java:203` | `BusinessFeeShopDisbursementIntegrationTest.java:359` | yes |
| Rule 9: Atomic `loan_account`, `ScheduleService.write`, `DISBURSEMENT` journal, fee `loan_charge`+`loan_receipt`+journal + link, `disbursement`, `assignAtDisbursement`, `StageEngine.complete` (via `PostingService.postDisbursement`) | spec §2.9 | `DisbursementService.java:237` / `PostingService.java:280` | `BusinessFeeShopDisbursementIntegrationTest.java:465` | yes |
| Rule 10: Generic `reject`/`send-back` rules (`BusinessStageSubjectPort.allowsGenericCommands`) | spec §2.10 | `BusinessStageSubjectPort.java:66` | `BusinessFeeShopDisbursementIntegrationTest.java:581` | yes |
| Migration `V27__T-35_fee_shop_disbursement_seeds.sql` (`DISBURSEMENT_PROOF`, `pipeline.fee.waive`, `loan.override_terms`, `GST_PAYABLE`) | spec §5 | `V27__T-35_fee_shop_disbursement_seeds.sql:1` | `BusinessFeeShopDisbursementIntegrationTest.java:383` | yes |
| `GET /api/business/applications/{id}/fee` (`pipeline.application.view`) | spec §7 | `BusinessStageActionController.java:25` | `BusinessFeeShopDisbursementIntegrationTest.java:156` | yes |
| `POST /api/business/applications/{id}/fee` (`pipeline.fee.act`) | spec §7 | `BusinessStageActionController.java:31` | `BusinessFeeShopDisbursementIntegrationTest.java:164` | yes |
| `GET /api/business/applications/{id}/shop-verification` (`pipeline.application.view`) | spec §7 | `BusinessStageActionController.java:37` | `BusinessFeeShopDisbursementIntegrationTest.java:158` | yes |
| `POST /api/business/applications/{id}/shop-verification` (`pipeline.shop_verification.act`) | spec §7 | `BusinessStageActionController.java:43` | `BusinessFeeShopDisbursementIntegrationTest.java:169` | yes |
| `GET /api/business/applications/{id}/disbursement` (`pipeline.application.view`) | spec §7 | `BusinessStageActionController.java:52` | `BusinessFeeShopDisbursementIntegrationTest.java:160` | yes |
| `POST /api/business/applications/{id}/disbursement` (`pipeline.disbursement.act`) | spec §7 | `BusinessStageActionController.java:58` | `BusinessFeeShopDisbursementIntegrationTest.java:174` | yes |
| `U1`: `ProcessingFeeCalculatorTest` | spec §11 | `ProcessingFeeCalculator.java:16` | `ProcessingFeeCalculatorTest.java:12` | yes |
| `U2`: `PostingRulesFeeTest` | spec §11 | `PostingRules.java:159` | `PostingRulesFeeTest.java:14` | yes |
| `I1`–`I3`: `GET` fee / shop / disbursement `403` | spec §11 | `BusinessStageActionController.java:25` | `BusinessFeeShopDisbursementIntegrationTest.java:153` | yes |
| `I4`–`I6`: `POST` fee / shop / disbursement `403` | spec §11 | `BusinessStageActionController.java:31` | `BusinessFeeShopDisbursementIntegrationTest.java:164` | yes |
| `I7`: `POST .../fee` override % without `loan.override_terms` → `403` | spec §11 | `ProcessingFeeService.java:104` | `BusinessFeeShopDisbursementIntegrationTest.java:196` | yes |
| `I8`: `POST .../fee` `PAY` exact / mismatch `400` / `WAIVE` → `SHOP_VERIFICATION` | spec §11 | `ProcessingFeeService.java:117` | `BusinessFeeShopDisbursementIntegrationTest.java:212` | yes |
| `I9`: `POST .../shop-verification` `APPROVED` (no photo `400`, with photo → `DISBURSEMENT`) & `REJECTED` → `FAILED` | spec §11 | `ShopVerificationService.java:88` | `BusinessFeeShopDisbursementIntegrationTest.java:244` | yes |
| `I10`: `POST .../disbursement` happy path (`loan_account`, schedule, journals, fee links, agent, `DISBURSED / DONE`) | spec §11 | `DisbursementService.java:237` | `BusinessFeeShopDisbursementIntegrationTest.java:383` | yes |
| `I11`: `POST .../disbursement` lower amount `403`, double disbursement `409`, stale version `409` | spec §11 | `DisbursementService.java:178` | `BusinessFeeShopDisbursementIntegrationTest.java:359` | yes |
