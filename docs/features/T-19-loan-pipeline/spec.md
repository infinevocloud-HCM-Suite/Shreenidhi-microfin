# T-19 — Loan Pipeline screen with a tab per stage

| Field | Value |
|---|---|
| Status | MERGED |
| Phase | C. Business loans (`docs/order-of-work.md`) |
| Loan type | Both (screen mounted at `/app/pipeline`; Business stage forms delivered here, Group stage forms deferred to T-43 / T-44) |
| Branch | `feature/T-19-loan-pipeline` (from `develop`) |
| PR | #129 (merged 2026-12-29) |
| Depends on | T-47 (MERGED), T-34 (MERGED), T-52 (MERGED), T-35 (MERGED), T-25 (MERGED) |
| Approved by / date | Owner, 2026-12-29; corrections §16 (1-6) approved by the owner in review, 2026-12-29 |

## 1. Requirement
Loan officers, verifiers, branch managers, and admins need one **Loan Pipeline** screen (`/app/pipeline`) with a tab per pipeline stage (`APPLY`, `DOCUMENTS`, `TELE_VERIFICATION`, `FEE`, `SHOP_VERIFICATION`, `DISBURSEMENT`, plus an `All` view) to list, filter, inspect, and act on loan applications from initial submission through disbursement. This ticket builds the Pipeline screen, the URL-synced filter bar, the application detail drawer with stage history, and the five business stage forms whose backend rules and endpoints were delivered in `T-34`, `T-52`, and `T-35`.

## 2. Business rules
1. **Stage tabs from backend metadata:** Stage tabs are loaded from `GET /api/pipeline/stages` (`pipeline.stage.view`) in `sortOrder` sequence. An `All` tab shows applications across all stages/statuses (including `DISBURSED` and `REJECTED`).
2. **Scope and masking:** The application list and detail endpoints enforce the caller's `pipeline.application.view` scope (`ALL`, `BRANCH`, or `OWN` = created by caller). Aadhaar and PAN numbers are masked unless the caller holds `customer.view_full_id`.
3. **Apply form (`ApplyStageForm`):**
   - Requires `pipeline.apply.act`.
   - Customer is selected via phone/Aadhaar lookup; only `ACTIVE` customers with complete KYC can apply.
   - Amount and tenure are validated against the selected active business product's ranges; `QuoteBox` / `useQuote` (`T-09`) shows live EMI preview.
   - Interest rate override fields are **hidden** unless the caller holds `loan.rate.override` and the product allows rate override (`T-34` spec §2).
   - 1–2 guarantors required; guarantor files (`GUARANTOR`) are uploaded via `FileUploadField` (`T-25`) and applicant KYC files are previewed via `DocumentPreviewDialog` (`T-25`).
   - Supports both creating a new application (`POST /api/business/applications`) and editing/resubmitting an application in `APPLY` stage with `PENDING` or `SENT_BACK` status (`PUT /api/business/applications/{id}` with optimistic `version`).
4. **Documents verification (`DocumentsStageForm`):**
   - Actionable only when `currentStage == DOCUMENTS` and the caller holds `pipeline.documents.act`.
   - Displays the checklist from `GET /api/business/applications/{id}/verification` (applicant `customer_file` + guarantor/shop `application_file`) and previous verification rounds.
   - Opening a file uses `DocumentPreviewDialog` (`GET /api/business/applications/{id}/files/{fileId}/link`), which records the `FILE_VIEW` audit row required by `T-52`.
   - Submits `POST /api/business/applications/{id}/documents/verify` with `APPROVED`, `CORRECTION` (sends back to `APPLY`), or `REJECTED` (with reason). Generic `/send-back` and `/reject` are disabled at `DOCUMENTS` (`T-52`).
5. **Tele-verification (`TeleVerificationStageForm`):**
   - Actionable only when `currentStage == TELE_VERIFICATION` and the caller holds `pipeline.tele_verification.act`.
   - Displays each subject (applicant + guarantors), current phone, call status, failed attempts, and remaining attempts (`maxTeleAttempts` from `GET /api/business/applications/{id}/verification`).
   - Submits `POST /api/business/applications/{id}/tele-verification` (`LOG_ATTEMPT`, `COMPLETE`, `SEND_BACK`, or `REJECT`). Generic `/send-back` and `/reject` are disabled at `TELE_VERIFICATION` (`T-52`).
6. **Processing fee (`FeeStageForm`):**
   - Actionable only when `currentStage == FEE` and the caller holds `pipeline.fee.act`.
   - Displays calculated fee, GST, and total due (`GET /api/business/applications/{id}/fee`).
   - Supports `PAY` (mode from `PAYMENT_MODE` lookup, date within `product.backdate_limit_days`, exact total; fee % override requires `loan.override_terms`) and `WAIVE` (requires `pipeline.fee.waive` and remarks) via `POST /api/business/applications/{id}/fee`.
   - Money figures use `BigDecimal` / `formatCurrency` (scale 2, `HALF_UP`); no client-side float arithmetic.
7. **Shop verification (`ShopStageForm`):**
   - Business workspace only; actionable when `currentStage == SHOP_VERIFICATION` and the caller holds `pipeline.shop_verification.act`.
   - Displays previous rounds (`GET /api/business/applications/{id}/shop-verification`), allows uploading `SHOP` photos via `FileUploadField` (`POST /api/business/applications/{id}/files`), and records the three verification flags (`addressVerified`, `activityVerified`, `existenceVerified`), result (`APPROVED` / `REJECTED`), and remarks/rejectCause (`POST /api/business/applications/{id}/shop-verification`).
8. **Disbursement (`DisbursementStageForm`):**
   - Actionable only when `currentStage == DISBURSEMENT`, status is `IN_PROGRESS` or `APPROVED`, and the caller holds `pipeline.disbursement.act`.
   - Displays approved amount, fee status (`PAID` / `WAIVED`), `DISBURSEMENT_PROOF` file upload (`FileUploadField`), disbursement date (within `backdate_limit_days`), mode/reference, and collection agent picker (from eligible branch agents).
   - Lowering sanctioned amount is enabled only with `loan.override_terms`.
   - Submits `POST /api/business/applications/{id}/disbursement`; on success displays the created loan number with a link to `/app/loans/:loanId`.
9. **Generic Send-back / Reject & Stage History:**
   - Stage history (`GET /api/pipeline/applications/{id}/history`) is shown in the detail drawer when the caller holds `pipeline.history.view`.
   - Generic **Send back** (`POST /api/pipeline/applications/{id}/send-back`) and **Reject** (`POST /api/pipeline/applications/{id}/reject`) buttons are shown only on stages that allow generic commands (`FEE`, `SHOP_VERIFICATION`, `DISBURSEMENT`) when the caller holds the current stage's `pipeline.<stage>.act` permission.
10. **Group workspace behaviour:** In `GROUP` workspace, the menu item is hidden until `T-43` / `T-44` deliver group application endpoints (seeded with `loan_type = 'BUSINESS'` in `V33`; `T-43` will widen to `'BOTH'`).

## 3. Legacy behaviour (reference)
| # | Rule as the legacy app does it | Legacy code (`file:line`) | Kept? |
|---|---|---|---|
| 1 | Separate pages per stage (`LoanApplication.jsx`, `DocumentVerification.jsx`, `Televerification.jsx`, `ProcessingFee.jsx`, `ShopVerification.jsx`, `Disbursement.jsx`) | `fe-main/src/pages/LoanApplication.jsx`, `DocumentVerification.jsx`, `Televerification.jsx`, `ProcessingFee.jsx`, `ShopVerification.jsx`, `Disbursement.jsx` (cited in T-34/T-52/T-35 specs) | Replaced by one `/app/pipeline` screen with stage tabs |
| 2 | Rate override fields visible only to specific roles | `be-main` `LoanTermsValidator.java:172-210` | Yes, gated by `loan.rate.override` permission + product flag |
| 3 | Flat interest quote before applying | `be-main` `LoanSettingsController.java` (`/quote`) | Yes, via `T-09` `QuoteBox` / `useQuote` |
| 4 | Document verification requires viewing uploaded files before approving | `be-main` `DocumentVerificationController.java:12` | Yes, via `T-25` `DocumentPreviewDialog` + `T-52` endpoint |

## 4. Differs from legacy
| # | Legacy | New | Why (issue / decision) |
|---|---|---|---|
| 1 | Six separate navigation pages with duplicated list/filter code | Single **Loan Pipeline** screen (`/app/pipeline`) with one tab per stage, shared `FilterBar`, and a stage detail drawer | `docs/order-of-work.md` C4 / `T-19` |
| 2 | Role names checked in frontend components | Permission codes from `GET /api/auth/me` (`pipeline.<stage>.act`, `loan.rate.override`, `loan.override_terms`, `pipeline.fee.waive`, `pipeline.history.view`) | `CLAUDE.md` rule 5 |
| 3 | Direct Cloudinary URLs for files | Short-lived HMAC links via `DocumentPreviewDialog` and `FileUploadField` with server compression | `T-25` / `T-29` |

## 5. Database
No new tables or columns. All pipeline, application, verification, fee, shop, and disbursement tables exist from `V4`, `V24`, `V26`, `V27`, and `V28`.

```sql
-- backend/src/main/resources/db/migration/V33__T-19_loan_pipeline_screen.sql
-- T-19: promote pipeline.application.view to SCREEN (menu items need a SCREEN/MENU permission) and seed the
-- Loan Pipeline menu item under top-level navigation (BUSINESS until T-43 adds group applications).
-- created_by = 1 (system user, T-07).

SET @now = CURRENT_TIMESTAMP(3);

UPDATE sn_core.permission
   SET kind = 'SCREEN',
       updated_at = @now,
       updated_by = 1
 WHERE code = 'pipeline.application.view'
   AND kind <> 'SCREEN';

INSERT INTO sn_core.menu_item (
    item_key, kind, parent_id, label_key, label, path, icon, permission_id, loan_type,
    sort_order, phone_bar_allowed, created_at, created_by
)
SELECT 'loan-pipeline', 'ITEM', NULL, 'menu.loan-pipeline', 'Loan Pipeline',
       '/app/pipeline', 'document', p.id, 'BUSINESS', 320, 0, @now, 1
  FROM sn_core.permission p
 WHERE p.code = 'pipeline.application.view'
   AND NOT EXISTS (SELECT 1 FROM sn_core.menu_item m WHERE m.item_key = 'loan-pipeline');
```

Action seeds: All required permissions (`pipeline.stage.view`, `pipeline.application.view`, `pipeline.history.view`, `pipeline.apply.act`, `pipeline.documents.act`, `pipeline.tele_verification.act`, `pipeline.fee.act`, `pipeline.fee.waive`, `pipeline.shop_verification.act`, `pipeline.disbursement.act`, `loan.rate.override`, `loan.override_terms`, `loan.quote`, `customer.view`, `customer.lookup`, `customer.view_full_id`, `product.read`, `lookup.read`, `agent_assignment.view`) are already seeded in `V4`, `V5`, `V11`, `V16`, `V19`, `V24`, and `V28`.

Data from legacy: N/A — UI screen ticket; data migration is handled by `T-45`.

## 6. Domain / DTOs
No new backend domain entities. Existing DTOs in `com.shreenidhi.microfin.core.pipeline.api` and `com.shreenidhi.microfin.business.applications.api` are used as-is (`BusinessApplicationListRow`, `BusinessApplicationDetail`, `BusinessApplicationCreateRequest`, `BusinessApplicationUpdateRequest`, `VerificationSummary`, `DocumentVerifyRequest`, `TeleVerificationRequest`, `FeeView`, `FeeActionRequest`, `ShopVerificationView`, `ShopVerificationRequest`, `DisbursementView`, `DisbursementRequest`, `DisbursementResponse`, `StageInfo`, `StageEventView`).

New frontend TypeScript types in `frontend/src/features/business/pipeline/types.ts` mirror the backend records above.

## 7. Endpoints
All endpoints are already implemented in `PipelineController`, `BusinessApplicationController`, `BusinessStageActionController`, `ProductController`, `CustomerController`, `QuoteController`, `LookupController`, and `AgentAssignmentController`.

| Method | Path | Action (`hasAuthority`) | Request | Response | Errors |
|---|---|---|---|---|---|
| GET | `/api/pipeline/stages` | `pipeline.stage.view` | — | `List<StageInfo>` | 401, 403 |
| GET | `/api/business/applications` | `pipeline.application.view` | query filters (`stage`, `stageStatus`, `status`, `branchId`, `q`, `from`, `to`, `page`, `size`, `sort`) | `Page<BusinessApplicationListRow>` | 401, 403 |
| GET | `/api/business/applications/{id}` | `pipeline.application.view` | — | `BusinessApplicationDetail` | 401, 403, 404 |
| POST | `/api/business/applications` | `pipeline.apply.act` | `BusinessApplicationCreateRequest` | `BusinessApplicationDetail` (201) | 400, 403, 409 |
| PUT | `/api/business/applications/{id}` | `pipeline.apply.act` | `BusinessApplicationUpdateRequest` | `BusinessApplicationDetail` | 400, 403, 404, 409 |
| GET | `/api/pipeline/applications/{id}/history` | `pipeline.history.view` | — | `List<StageEventView>` | 401, 403, 404 |
| POST | `/api/pipeline/applications/{id}/send-back` | `pipeline.<stage>.act` | `SendBackRequest` | `StageView` | 400, 403, 409 |
| POST | `/api/pipeline/applications/{id}/reject` | `pipeline.<stage>.act` | `RejectRequest` | `StageView` | 400, 403, 409 |
| POST | `/api/business/applications/{id}/files` | `pipeline.apply.act` / `documents.act` / `shop_verification.act` / `disbursement.act` | multipart | `ApplicationFileView` (201) | 400, 403, 409 |
| GET | `/api/business/applications/{id}/files/{fileId}/link` | `pipeline.application.view` | `source` | `FileViewLink` | 403, 404 |
| POST | `/api/business/applications/{id}/files/{fileId}/remove` | stage act authority | `{reason}` | `ApplicationFileView` | 400, 403, 404 |
| GET | `/api/business/applications/{id}/verification` | `pipeline.application.view` | — | `VerificationSummary` | 403, 404 |
| POST | `/api/business/applications/{id}/documents/verify` | `pipeline.documents.act` | `DocumentVerifyRequest` | `BusinessApplicationDetail` | 400, 403, 409 |
| POST | `/api/business/applications/{id}/tele-verification` | `pipeline.tele_verification.act` | `TeleVerificationRequest` | `BusinessApplicationDetail` | 400, 403, 409 |
| GET | `/api/business/applications/{id}/fee` | `pipeline.application.view` | — | `FeeView` | 403, 404 |
| POST | `/api/business/applications/{id}/fee` | `pipeline.fee.act` (+ `pipeline.fee.waive` for waive) | `FeeActionRequest` | `FeeView` | 400, 403, 409 |
| GET | `/api/business/applications/{id}/shop-verification` | `pipeline.application.view` | — | `ShopVerificationView` | 403, 404 |
| POST | `/api/business/applications/{id}/shop-verification` | `pipeline.shop_verification.act` | `ShopVerificationRequest` | `ShopVerificationView` | 400, 403, 409 |
| GET | `/api/business/applications/{id}/disbursement` | `pipeline.application.view` | — | `DisbursementView` | 403, 404 |
| POST | `/api/business/applications/{id}/disbursement` | `pipeline.disbursement.act` | `DisbursementRequest` | `DisbursementResponse` | 400, 403, 409 |
| GET | `/api/products` | `product.read` | — | `List<OfferedProduct>` (Apply form product list, as `T-09`) | 401, 403 |
| GET | `/api/lookups/{typeCode}` | `lookup.read` | `PAYMENT_MODE` | `List<LookupValue>` | 401, 403 |
| GET | `/api/business/agent-assignments/eligible-agents` | `agent_assignment.view` (was `.manage`; read-only list, loosened in `T-19`) | `branchId` | `List<EligibleAgent>` | 401, 403 |

## 8. Service logic
No new backend service logic is added; all business rules, locks, and transitions are executed by the existing `StageEngine`, `BusinessApplicationService`, `DocumentVerificationService`, `TeleVerificationService`, `ProcessingFeeService`, `ShopVerificationService`, and `DisbursementService`.

Frontend state & flow in `frontend/src/features/business/pipeline/`:
1. **PipelinePage:**
   - Reads `?tab=` (default first stage from `GET /api/pipeline/stages`, or `ALL`) and `FilterBar` params (`q`, `branchId`, `stageStatus`, `status`, `from`, `to`, `page`, `size`) from URL search params.
   - Fetches `GET /api/business/applications` with active tab (`stage` param omitted on `ALL`) and filters.
   - "New Application" button shown when caller has `pipeline.apply.act`; opens `ApplyStageDialog` (`ApplyStageForm`).
   - Clicking a row/card opens `ApplicationDetailDrawer` (`?appId=`).
2. **ApplicationDetailDrawer:**
   - Loads `GET /api/business/applications/{id}` and, if permitted, `GET /api/pipeline/applications/{id}/history`.
   - Renders application summary, applicant & guarantors, files (clickable to open `DocumentPreviewDialog`), stage history timeline, and the active stage action form (plus Edit/Resubmit when `APPLY` + `PENDING`/`SENT_BACK` and `pipeline.apply.act`).
   - On any stage mutation success, refreshes both the application detail and the pipeline list, and shows a snackbar via `useNotify`.
   - On `409 STALE_VERSION`, prompts user to reload the application detail.

## 9. Screens
| Item | Detail |
|---|---|
| Screen | `frontend/src/features/business/pipeline/PipelinePage.tsx`, `ApplicationDetailDrawer.tsx`, `ApplyStageForm.tsx`, `DocumentsStageForm.tsx`, `TeleVerificationStageForm.tsx`, `FeeStageForm.tsx`, `ShopStageForm.tsx`, `DisbursementStageForm.tsx`, `StageHistoryPanel.tsx`, `pipelineApi.ts` |
| Route + required action | `/app/pipeline` (`pipeline.application.view`, `fallbackLanding: true`) in `frontend/src/app/appRoutes.ts` |
| Menu entry | `loan-pipeline` (`Loan Pipeline`, `/app/pipeline`, icon `document`, `BUSINESS`, `sort_order = 320`, `phone_bar_allowed = 0`) |
| Replaces legacy screens | `LoanApplication.jsx`, `DocumentVerification.jsx`, `Televerification.jsx`, `ProcessingFee.jsx`, `ShopVerification.jsx`, `Disbursement.jsx` |

## 10. Edge cases
- **Empty stage tab:** Shows an empty state message ("No applications in this stage") with a "Clear filters" action if filters are active.
- **Stale version (`409`):** Displays a clear conflict message and a Reload button that re-fetches the application and stage data without losing the drawer context.
- **Missing stage act permission:** Users with `pipeline.application.view` only see read-only application details and verification/fee/shop/disbursement summaries; action forms and submit buttons are hidden/disabled.
- **Generic Send-back / Reject disabled on `DOCUMENTS` / `TELE_VERIFICATION`:** Hidden on those stages so users use the dedicated stage forms (`T-52`).
- **Phone layout (`< md`):** Stage tabs scroll horizontally (`variant="scrollable"`), application list renders as cards, `FilterBar` uses `FilterDrawer`, and `ApplicationDetailDrawer` opens full-width.
- **Rate override hidden:** `ApplyStageForm` hides rate override inputs when the user lacks `loan.rate.override` or the selected product disallows overrides.

## 11. Tests
**Backend unit**
| ID | Class/method | Given / When / Then |
|---|---|---|
| U1 | N/A — no new Java service classes; backend unit tests were delivered in `T-47`, `T-34`, `T-52`, `T-35`. | |

**Backend integration (Testcontainers)**:
| ID | Call | User/action | Expected |
|---|---|---|---|
| I1 | `GET /api/me/menu` | User with `pipeline.application.view` in `BUSINESS` workspace | Response includes `loan-pipeline` at `/app/pipeline`. |
| I2 | `GET /api/me/menu` | User without `pipeline.application.view`; user with it in `GROUP` workspace | Response does not include `loan-pipeline` in either case (rule 10). |

**Playwright (`frontend/e2e/T-19-loan-pipeline.spec.ts`)**
| ID | User | Steps | Expected |
|---|---|---|---|
| P1 | Admin / full-pipeline user | Open `/app/pipeline`, verify stage tabs from `/api/pipeline/stages`, click "New Application", fill `ApplyStageForm` (lookup customer, product, `QuoteBox`, guarantor, upload file), submit | 201 created, new application appears in `APPLY` / `DOCUMENTS` tab; no console errors or 5xx. |
| P2 | Verifier (`pipeline.documents.act`, `pipeline.tele_verification.act`) | Open application in `DOCUMENTS`, preview files via `DocumentPreviewDialog`, approve documents; switch to `TELE_VERIFICATION`, log verified attempts & complete | Application advances to `TELE_VERIFICATION`, then `FEE`; stage history shows events. |
| P3 | Fee / Shop / Disbursement user | Open application in `FEE`, pay fee; switch to `SHOP_VERIFICATION`, upload shop photo, check 3 flags, approve; switch to `DISBURSEMENT`, upload proof, select agent, disburse | Loan account created, link to `/app/loans/:loanId` shown, application moves to `DISBURSED`. |
| P4 | View-only user (`pipeline.application.view` only) | Open `/app/pipeline` and open an application drawer | List and details load; New Application and stage action submit buttons are not shown. |
| P5 | User without `pipeline.application.view` | Navigate directly to `/app/pipeline` | Redirected to `/unauthorized` (menu item not shown). |
| P4b | View-only user | Open a `DISBURSED` application | Read-only disbursement summary with the loan link; no eligible-agent or lookup calls, no error alert (§10 "Missing stage act permission"). |
| P6 | Full-pipeline user without override permissions | Edit an application and get `409`; open an empty stage tab with filters; phone viewport; open Apply | Stale-conflict banner with Reload; "Clear filters" empty state; scrollable tabs and card list; rate override fields absent (§10). |
| P7 | Fee user with `pipeline.fee.waive` | Choose WAIVE with empty remarks; open an application whose `/fee` returns 403 | Submit disabled until remarks entered; stage fetch error shown in the drawer, not swallowed. |

**Manual**
- None (all stage forms and responsive layouts automated in Playwright).

## 12. Rollback
Code: revert the PR.
DB:
```sql
DELETE FROM sn_core.menu_item WHERE item_key = 'loan-pipeline';
```
Data impact: None (no schema or transactional data changes).

## 13. Docs to update (docs-sync)
- [ ] `docs/base/database.md` (menu item row)
- [ ] `docs/base/api.md` (link T-19 screens to existing pipeline endpoints)
- [ ] `docs/base/screens.md` (add `Loan Pipeline` row)
- [ ] `docs/KNOWN_GAPS.md` (only if any gaps are discovered)

## 14. Assumptions
1. `V33__T-19_loan_pipeline_screen.sql` seeds `loan-pipeline` with `loan_type = 'BUSINESS'` so `GROUP`-workspace users do not see an empty pipeline before `T-43` / `T-44` build group applications. `T-43` will update `loan_type` to `'BOTH'`.
2. `pipeline.application.view` is promoted from `kind = 'API'` (`V24`) to `'SCREEN'` in `V33` and in `PipelinePermissions.java`: `sn_core.menu_item` rows must point at a `SCREEN` or `MENU` permission (`MenuSeedIntegrationTest`). It has no child permissions, so the `Roles` screen shows it as a screen node with the existing scope choices. Decided during build, 2026-12-29 (see §16).
3. No separate `GET /api/business/applications/counts` endpoint is added in `T-19`; stage tabs render clean labels without cross-tab badge counts, keeping backend changes to `V33` only.

## 15. Open questions
1. **Decided (owner, 2026-12-29):** `loan-pipeline` is seeded with `loan_type = 'BUSINESS'`; `T-43` widens it to `'BOTH'`.
2. **Decided (build, 2026-12-29):** `pipeline.application.view` is promoted to `kind = 'SCREEN'` in `V33` (menu seed rule, see §14.2 and §16).
3. **Decided (owner, 2026-12-29):** plain stage tabs, no counts endpoint in `T-19`.

## 16. Changes after approval
| # | Approved spec said | Now | Why |
|---|---|---|---|
| 1 | Migration `V31__T-19_loan_pipeline_screen.sql` | `V33__T-19_loan_pipeline_screen.sql` | `V31` (T-49) and `V32` (T-40) merged to `develop` on 2026-12-29 before this branch |
| 2 | `pipeline.application.view` stays `kind = 'API'` | promoted to `'SCREEN'` in `V33` and `PipelinePermissions.java` | `MenuSeedIntegrationTest` requires every `menu_item` permission to be `SCREEN` or `MENU` |
| 3 | `loan-pipeline` has `phone_bar_allowed = 1` | `phone_bar_allowed = 0` | the phone bar is for collection-day screens; `MenuIntegrationTest` expects exactly four phone-bar options (`home`, `collection-screen`, `record-receipt`, `cash-handover`) |
| 4 | §2.7 flags `shopExists`, `stockMatches`, `operatingNormally` | `addressVerified`, `activityVerified`, `existenceVerified` | the names the merged `T-35` `ShopVerificationRequest` uses; spec typo |
| 5 | §7 tele-verification `POST` returns `VerificationSummary` | returns `BusinessApplicationDetail` | what the merged `T-52` controller returns; the drawer needs the detail to refresh the stage |
| 6 | §5 action list without `product.read`, `lookup.read`; eligible agents under `agent_assignment.view` | `product.read` (Apply form uses `GET /api/products`, not the settings endpoint), `lookup.read` (payment modes) added; `GET .../eligible-agents` guard loosened from `agent_assignment.manage` to `agent_assignment.view` with its test | the forms call these endpoints; a disbursement officer must not need the reassignment power to see the agent list |

All six accepted by the owner in the review session, 2026-12-29.
