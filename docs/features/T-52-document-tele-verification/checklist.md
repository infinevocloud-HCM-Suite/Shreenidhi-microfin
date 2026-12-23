# T-52 Spec Checklist

| item | spec line | code file:line | test file:line | done |
|---|---|---|---|---|
| **Migration & Grants** | | | | |
| Seed `pipeline.tele_max_attempts = '3'` (`INT`, not nullable) in `sn_core.app_setting` | spec §5 | | | [x] |
| Verify `T-54` tables (`document_verification`, `document_check`, `tele_verification`) and `AppGrantsFlywayCallback.IMMUTABLE_TABLES` (`SELECT, INSERT` only for `sn_app`) | spec §2 rule 12, §5 | | | [x] |
| **Document Verification Rules** | | | | |
| Rule 1: `DOCUMENTS` + `PENDING`/`SENT_BACK` + `IN_PROGRESS` + matching `version` (else `409 CONFLICT`) + `pipeline.documents.act` in scope (`403`) | spec §2 rule 1 | | | [x] |
| Rule 2: `checks[]` `fileSource` (`APPLICATION_FILE`/`CUSTOMER_FILE`) + `fileId` must be active file of this app/customer (`400 DOCUMENT_CHECK_FILE_INVALID`); no duplicates (`400 VALIDATION_FAILED`); `result` in `{OK, REJECTED}`; `remarks` ≤ 300 | spec §2 rule 2 | | | [x] |
| Rule 3: `APPROVED` requires all checks `OK` (`400 DOCUMENT_CHECK_NOT_OK`); mandatory `APPLICANT` (`customer_file`) + `GUARANTOR` (each active guarantor `application_file`) from `ProductCatalog.documentsFor(productId, "APPLY")` (`400 MANDATORY_DOCUMENTS_MISSING` listing missing); `canApply` (`400 CUSTOMER_NOT_ACTIVE`); no blacklisted active guarantor (`400 GUARANTOR_BLACKLISTED`) | spec §2 rule 3 | | | [x] |
| Rule 4: Insert `document_verification` (`round_no = max + 1`, `verified_by`, `verified_on`, `verified_at`) + `document_check` rows; `APPROVED` → `StageEngine.complete`; `CORRECTION` (`remarks` 5–500) → `StageEngine.sendBack(..., "APPLY", ...)`; `REJECTED` (`remarks` 5–500) → `StageEngine.reject`; `CORRECTION`/`REJECTED` allowed if blacklisted | spec §2 rule 4 | | | [x] |
| **Tele-Verification Rules** | | | | |
| Rule 5: `TELE_VERIFICATION` + `PENDING`/`SENT_BACK` + `IN_PROGRESS` + matching `version` (else `409 CONFLICT`) + `pipeline.tele_verification.act` in scope (`403`) | spec §2 rule 5 | | | [x] |
| Rule 6: `attempts[]` `person` in `{APPLICANT, GUARANTOR_1, GUARANTOR_2}` (active `seq_no = 2` required for `GUARANTOR_2`, else `400 VALIDATION_FAILED`); no duplicate `person`; server sets `guarantor_id`, `phone_called` (current phone), `call_date = today`, `called_at = now`, `called_by = CurrentUser.userId()`; `next_call_on >= today` required for `UNREACHABLE`/`CALL_BACK` (`400 VALIDATION_FAILED` field `nextCallOn`); `remarks` ≤ 500 | spec §2 rule 6 | | | [x] |
| Rule 7: `attempt_no = max + 1` per `(application_id, person, subject_key)` across phones; valid attempts = rows with `phone_called == current phone`; `failedCount` = valid attempts `<> VERIFIED`; `status` = latest valid attempt `result` or `NONE`; replaced guarantor = new `guarantor_id` starts at 1 | spec §2 rule 7 | | | [x] |
| Rule 8: `max = AppSettings.getLong("pipeline.tele_max_attempts")` read per request; `VERIFIED` always accepted even when `failedCount >= max` | spec §2 rule 8 | | | [x] |
| Rule 9: `PipelineSettingsValidator` rejects `pipeline.tele_max_attempts < 1` with `400 VALIDATION_FAILED` / `INVALID_SETTING` | spec §2 rule 9 | | | [x] |
| Rule 10 (`LOG_ATTEMPT`): `attempts[]` non-empty; no `NOT_VERIFIED`/`REFUSED` (`400 TELE_USE_REJECT_ACTION`); `UNREACHABLE`/`CALL_BACK` requires `failedCount + 1 <= max` (`400 TELE_MAX_ATTEMPTS_REACHED`); `VERIFIED` always ok; allowed when already `VERIFIED`; no stage call (keeps `PENDING`/`SENT_BACK`); `audit_log` `UPDATE` on `loan_application` with attempt ids | spec §2 rule 10 | | | [x] |
| Rule 10 (`COMPLETE`): all entries `VERIFIED` + all active subjects status `VERIFIED` (`400 TELE_NOT_ALL_VERIFIED` listing who is not); `canApply` + guarantor blacklist re-check (`400 CUSTOMER_NOT_ACTIVE`/`GUARANTOR_BLACKLISTED`); `StageEngine.complete` → `FEE / PENDING` | spec §2 rule 10 | | | [x] |
| Rule 10 (`REJECT`): `remarks` 5–500; entries of any result allowed; refuses if all active subjects `VERIFIED` (`400 TELE_CANNOT_REJECT_ALL_VERIFIED`); requires >= 1 active subject `NOT_VERIFIED`/`REFUSED` or `failedCount >= max` with status != `VERIFIED` (`400 TELE_REJECT_NOT_ALLOWED`); `StageEngine.reject` → `FAILED / REJECTED` | spec §2 rule 10 | | | [x] |
| Rule 10 (`SEND_BACK`): `remarks` 5–500; `toStage` in `{DOCUMENTS, APPLY}`; `attempts[]` empty (`400 VALIDATION_FAILED`); `StageEngine.sendBack` | spec §2 rule 10 | | | [x] |
| **Generic Endpoints & Verification Summary** | | | | |
| Rule 11: `StageSubjectPort.allowsGenericCommands(stageCode)` default `true`, `BusinessStageSubjectPort` returns `false` for `DOCUMENTS`/`TELE_VERIFICATION`; `CommandOrigin` overloads on `StageEngine`; `PipelineController` passes `GENERIC_ENDPOINT` → `400 USE_STAGE_ENDPOINT` after `403`/`409` | spec §2 rule 11 | | | [x] |
| Rule 13: Verifiers open `CUSTOMER_FILE` / `APPLICATION_FILE` via `T-34` `GET .../files/{fileId}/link?source=...` needing `pipeline.application.view` (not `customer.view`) | spec §2 rule 13 | | | [x] |
| Rule 14: `GET /api/business/applications/{id}/verification` (`pipeline.application.view`, scope check) returns checklist items, rounds + checks, all tele rows, per-subject `status`, `failedCount`, `attemptsLeft`, current phone (no Aadhaar/PAN) | spec §2 rule 14 | | | [x] |
| **Endpoints** | | | | |
| `POST /api/business/applications/{id}/documents/verify` (`pipeline.documents.act`) | spec §7 | | | [x] |
| `POST /api/business/applications/{id}/tele-verification` (`pipeline.tele_verification.act`) | spec §7 | | | [x] |
| `GET /api/business/applications/{id}/verification` (`pipeline.application.view`) | spec §7 | | | [x] |
| `POST /api/pipeline/applications/{id}/send-back` & `/reject` (`CommandOrigin.GENERIC_ENDPOINT`) | spec §7 | | | [x] |
| `PUT /api/settings/app/{key}` (`PipelineSettingsValidator`) | spec §7 | | | [x] |
| **Unit Tests** | | | | |
| U1: `DocumentChecklistEvaluatorTest` (satisfied, `checks: []` missing, guarantor 2 missing `AADHAAR` named, `REJECTED` check → `DOCUMENT_CHECK_NOT_OK`) | spec §11 U1 | | | [x] |
| U2: `TeleAttemptCounterTest` (`attempt_no` across phones, `failedCount` same-phone only, phone change restarts failed count, new `guarantor_id` starts at 1, status = latest valid) | spec §11 U2 | | | [x] |
| U3: `TeleActionMatrixTest` (all `LOG_ATTEMPT`, `COMPLETE`, `REJECT`, `SEND_BACK` rules and `nextCallOn` validation) | spec §11 U3 | | | [x] |
| U4: `PipelineSettingsValidatorTest` (`0` → `INVALID_SETTING`, `1` & `3` → ok, other keys ignored) | spec §11 U4 | | | [x] |
| U5: `StageEngineTest` (`allowsGenericCommands = false` → `GENERIC_ENDPOINT` `400 USE_STAGE_ENDPOINT`, `STAGE_SERVICE` ok, `403` before `400`, `409` before `400`) | spec §11 U5 | | | [x] |
| **Integration Tests** | | | | |
| I1: Flyway V26 + V27, setting = 3, `DatabasePrivilegesIntegrationTest` `sn_app` `SELECT, INSERT` only on 3 tables | spec §11 I1 | | | [x] |
| I2: `verify` `APPROVED` with mandatory items `OK` → `200`, `TELE_VERIFICATION / PENDING`, round 1 + checks, `stage_event` `COMPLETE` | spec §11 I2 | | | [x] |
| I3: `verify` `APPROVED` with `checks: []`, missing guarantor 2, `REJECTED` check → `400`s, nothing written | spec §11 I3 | | | [x] |
| I4: `verify` with other customer's `customer_file` / removed `application_file` → `400 DOCUMENT_CHECK_FILE_INVALID` | spec §11 I4 | | | [x] |
| I5: `verify` `CORRECTION` (remarks 4, 501, 20 chars) → `400 VALIDATION_FAILED` ×2, `200` `APPLY / SENT_BACK` | spec §11 I5 | | | [x] |
| I6: `verify` `REJECTED` → `FAILED / REJECTED`; next `verify` → `400 APPLICATION_CLOSED` | spec §11 I6 | | | [x] |
| I7: `verify` stale `version` → `409 CONFLICT` | spec §11 I7 | | | [x] |
| I8: `verify` `APPROVED` when customer/guarantor blacklisted → `400 CUSTOMER_NOT_ACTIVE`/`GUARANTOR_BLACKLISTED`; `CORRECTION` → `200` | spec §11 I8 | | | [x] |
| I9: Verifier without `customer.view` opens `CUSTOMER_FILE` via `T-34` link → `200` + `FILE_VIEW` audit | spec §11 I9 | | | [x] |
| I10: `tele-verification` `LOG_ATTEMPT` ×3 `UNREACHABLE`, 4th `UNREACHABLE` → `400 TELE_MAX_ATTEMPTS_REACHED`, `COMPLETE` → `FEE / PENDING`, `attempt_no = 4` | spec §11 I10 | | | [x] |
| I11: Phone changed after 2 failed calls → `attempt_no` 3, 4, 5 ok, 4th on new phone refused | spec §11 I11 | | | [x] |
| I12: Guarantor replaced → new `guarantor_id` starts at `attempt_no = 1`, old rows remain | spec §11 I12 | | | [x] |
| I13: `COMPLETE` → `FEE`, generic send-back `FEE` → `TELE_VERIFICATION`, `LOG_ATTEMPT` → stage stays `TELE_VERIFICATION / SENT_BACK` | spec §11 I13 | | | [x] |
| I14: `REJECT` all verified → `400`; `REJECT` with `REFUSED` + remarks → `FAILED / REJECTED`; 3-char remarks → `400` | spec §11 I14 | | | [x] |
| I15: `SEND_BACK` to `DOCUMENTS`, to `APPLY`, to `FEE` → `400 STAGE_NOT_EARLIER` | spec §11 I15 | | | [x] |
| I16: Stale `version` on `tele-verification` → `409 CONFLICT` | spec §11 I16 | | | [x] |
| I17: Generic reject/send-back at `DOCUMENTS` & `TELE_VERIFICATION` → `400 USE_STAGE_ENDPOINT` ×4; allowed stage (`FEE`) → `200`; unauthorized → `403` | spec §11 I17 | | | [x] |
| I18: Existing `StageEngineIntegrationTest` / `StageNoGroupPortIntegrationTest` still green | spec §11 I18 | | | [x] |
| I18a: `T-34` `BusinessApplicationIntegrationTest` I11 & I17 updated to use `documents/verify` and assert `USE_STAGE_ENDPOINT` | spec §11 I18a | | | [x] |
| I19: `PUT` setting `pipeline.tele_max_attempts` = `0` → `400 INVALID_SETTING`; `= 5` → 4th & 5th failed calls ok, 6th refused | spec §11 I19 | | | [x] |
| I20: `GET .../verification` (`pipeline.application.view` BRANCH) + out-of-scope → `403` | spec §11 I20 | | | [x] |
| I21: `403` for all 3 new endpoints without action; `401` without token | spec §11 I21 | | | [x] |
