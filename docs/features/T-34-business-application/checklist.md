# T-34 Spec Checklist

| item | spec line | code file:line | test file:line | done |
|---|---|---|---|---|
| Rule 1: Customer eligible (`ACTIVE`, `needs_review = 0`, phone & Aadhaar non-null, `lock(customerId)`) | spec.md:54-59 | — | — | [ ] |
| Rule 2: One application in progress (`uk_loan_app_in_progress_customer`, `409 APPLICATION_IN_PROGRESS`) | spec.md:60-62 | — | — | [ ] |
| Rule 3: Max active loans (`activeLoans + openApplications >= maxActiveLoansPerPerson`, `400 MAX_ACTIVE_LOANS_REACHED`) | spec.md:63-68 | — | — | [ ] |
| Rule 4: Branch active `BUSINESS`/`BOTH` (`INACTIVE_BRANCH`) & `pipeline.apply.act` scope (`403`) | spec.md:69-73 | — | — | [ ] |
| Rule 5: Product active `BUSINESS`, `effectiveFrom <= today`, whole rupees, amount/tenure/frequency (`DAILY` default) | spec.md:74-87 | — | — | [ ] |
| Rule 6: Shared `RateResolver` (`PRODUCT` vs `OVERRIDE`, `403 RATE_OVERRIDE_NOT_ALLOWED`, `400 PRODUCT_RATE_LOCKED`, `RATE_REQUIRED`, `RATE_OUT_OF_RANGE`) & `T-09` quote update | spec.md:88-100 | — | — | [ ] |
| Rule 7: `NumberGenerator(APPLICATION)` & `StageEngine.start` (`DOCUMENTS / PENDING / IN_PROGRESS`) | spec.md:101-104 | — | — | [ ] |
| Rule 8: `termsAccepted`, `hasExistingLoan` -> `existingLoanAmount > 0`, optional `monthlyIncome` & `yearsInBusiness` | spec.md:105-109 | — | — | [ ] |
| Rule 9: Guarantor count 1–2 (`GUARANTOR_COUNT_INVALID`) | spec.md:112 | — | — | [ ] |
| Rule 10: Guarantor identity (`IdentityRules`, `RELATION` lookup, `OTHER` -> `relationOther`, optional `occupation`) | spec.md:113-119 | — | — | [ ] |
| Rule 11: No self-guarantee (`SELF_GUARANTOR`), no duplicate guarantor (`DUPLICATE_GUARANTOR`) using unmasked Aadhaar | spec.md:120-123 | — | — | [ ] |
| Rule 12: Blacklisted guarantor refused (`GUARANTOR_BLACKLISTED`) | spec.md:124-125 | — | — | [ ] |
| Rule 13: Active-guarantee cap = 2 (`MAX_ACTIVE_GUARANTEES`) + `guarantor_lock` in ascending Aadhaar order | spec.md:126-135 | — | — | [ ] |
| Rule 14: Link `guarantor.customer_id` by Aadhaar (`CustomerReadService.findIdByAadhaar`) | spec.md:136-137 | — | — | [ ] |
| Rule 15: `PUT /api/business/applications/{id}` at `APPLY/SENT_BACK/IN_PROGRESS`, `version` check, rate preservation, guarantor seq matching & replacement | spec.md:140-152 | — | — | [ ] |
| Rule 16: `POST /files` & `POST /files/{fileId}/remove` stage gate, `APPLICANT` -> `customer_file`, `GUARANTOR`/`SHOP` -> `application_file` (cap 30) | spec.md:155-177 | — | — | [ ] |
| Rule 17: `GET /files/{fileId}/link?source=APPLICATION_FILE\|CUSTOMER_FILE` (`pipeline.application.view`, `FILE_VIEW` audit) | spec.md:178-184 | — | — | [ ] |
| Rule 18: Stage state integrity (`BusinessStageSubjectPort` only writer) | spec.md:187-191 | — | — | [ ] |
| Rule 19: `pipeline.application.view` data scope (`ALL`/`BRANCH`/`OWN`), masking, `CustomerApplicationsPort` on profile | spec.md:192-200 | — | — | [ ] |
| Rule 20: `loan_account.application_id` FK (`fk_loan_account_application`) | spec.md:201-205 | — | — | [ ] |
| Migration `V23__T-34_business_application.sql`: 4 tables, FK, `pipeline.application.view` + ADMIN grant, `AppGrantsFlywayCallback` | spec.md:247-390 | — | — | [ ] |
| Endpoints: 7 `/api/business/applications` routes + `T-33` profile + `T-09` quote | spec.md:451-470 | — | — | [ ] |
| Screen: `CustomerProfilePage` Applications tab (`pipeline.application.view`) | spec.md:505-516 | — | — | [ ] |
| Unit tests U1–U5 | spec.md:546-553 | — | — | [ ] |
| Integration tests I1–I19 | spec.md:556-578 | — | — | [ ] |
| Frontend unit & Playwright tests P1–P2 | spec.md:580-586 | — | — | [ ] |
