# T-34 Spec Checklist

| item | spec line | code file:line | test file:line | done |
|---|---|---|---|---|
| Rule 1: Customer eligible (`ACTIVE`, `needs_review = 0`, phone & Aadhaar non-null, `lock(customerId)`) | spec.md:54-59 | BusinessApplicationService.java:257-269 | BusinessApplicationIntegrationTest.java:215-280 | [x] |
| Rule 2: One application in progress (`uk_loan_app_in_progress_customer`, `409 APPLICATION_IN_PROGRESS`) | spec.md:60-62 | BusinessApplicationService.java:108-111 | BusinessApplicationIntegrationTest.java:172-177 | [x] |
| Rule 3: Max active loans (`activeLoans + openApplications >= maxActiveLoansPerPerson`, `400 MAX_ACTIVE_LOANS_REACHED`) | spec.md:63-68 | BusinessApplicationService.java:271-282 | BusinessApplicationIntegrationTest.java:282-312 | [x] |
| Rule 4: Branch active `BUSINESS`/`BOTH` (`INACTIVE_BRANCH`) & `pipeline.apply.act` scope (`403`) | spec.md:69-73 | BusinessApplicationService.java:74-88 | BusinessApplicationIntegrationTest.java:314-335 | [x] |
| Rule 5: Product active `BUSINESS`, `effectiveFrom <= today`, whole rupees, amount/tenure/frequency (`DAILY` default) | spec.md:74-87 | BusinessApplicationValidator.java:34-97 | BusinessApplicationTermsTest.java:38-89 | [x] |
| Rule 6: Shared `RateResolver` (`PRODUCT` vs `OVERRIDE`, `403 RATE_OVERRIDE_NOT_ALLOWED`, `400 PRODUCT_RATE_LOCKED`, `RATE_REQUIRED`, `RATE_OUT_OF_RANGE`) & `T-09` quote update | spec.md:88-100 | RateResolver.java:24-66 | RateResolverTest.java:36-78 | [x] |
| Rule 7: `NumberGenerator(APPLICATION)` & `StageEngine.start` (`DOCUMENTS / PENDING / IN_PROGRESS`) | spec.md:101-104 | BusinessApplicationService.java:116-163 | BusinessApplicationIntegrationTest.java:152-186 | [x] |
| Rule 8: `termsAccepted`, `hasExistingLoan` -> `existingLoanAmount > 0`, optional `monthlyIncome` & `yearsInBusiness` | spec.md:105-109 | BusinessApplicationValidator.java:99-121 | BusinessApplicationTermsTest.java:91-106 | [x] |
| Rule 9: Guarantor count 1–2 (`GUARANTOR_COUNT_INVALID`) | spec.md:112 | BusinessApplicationValidator.java:128-135 | GuarantorValidatorTest.java:30-49 | [x] |
| Rule 10: Guarantor identity (`IdentityRules`, `RELATION` lookup, `OTHER` -> `relationOther`, optional `occupation`) | spec.md:113-119 | BusinessApplicationValidator.java:137-180 | GuarantorValidatorTest.java:51-79 | [x] |
| Rule 11: No self-guarantee (`SELF_GUARANTOR`), no duplicate guarantor (`DUPLICATE_GUARANTOR`) using unmasked Aadhaar | spec.md:120-123 | BusinessApplicationService.java:289-293 | GuarantorValidatorTest.java:71-78 | [x] |
| Rule 12: Blacklisted guarantor refused (`GUARANTOR_BLACKLISTED`) | spec.md:124-125 | BusinessApplicationService.java:294-297 | BusinessApplicationIntegrationTest.java:411-418 | [x] |
| Rule 13: Active-guarantee cap = 2 (`MAX_ACTIVE_GUARANTEES`) + `guarantor_lock` in ascending Aadhaar order | spec.md:126-135 | BusinessApplicationService.java:246-254,298-303 | BusinessApplicationConcurrencyIntegrationTest.java:127-160 | [x] |
| Rule 14: Link `guarantor.customer_id` by Aadhaar (`CustomerReadService.findIdByAadhaar`) | spec.md:136-137 | BusinessApplicationService.java:304 | BusinessApplicationIntegrationTest.java:395-406 | [x] |
| Rule 15: `PUT /api/business/applications/{id}` at `APPLY/SENT_BACK/IN_PROGRESS`, `version` check, rate preservation, guarantor seq matching & replacement | spec.md:140-152 | BusinessApplicationService.java:166-244,309-342 | BusinessApplicationIntegrationTest.java:420-476 | [x] |
| Rule 16: `POST /files` & `POST /files/{fileId}/remove` stage gate, `APPLICANT` -> `customer_file`, `GUARANTOR`/`SHOP` -> `application_file` (cap 30) | spec.md:155-177 | ApplicationFileService.java:60-175,204-239 | ApplicationFileIntegrationTest.java:155-287 | [x] |
| Rule 17: `GET /files/{fileId}/link?source=APPLICATION_FILE\|CUSTOMER_FILE` (`pipeline.application.view`, `FILE_VIEW` audit) | spec.md:178-184 | ApplicationFileService.java:178-198 | ApplicationFileIntegrationTest.java:202-238 | [x] |
| Rule 18: Stage state integrity (`BusinessStageSubjectPort` only writer) | spec.md:187-191 | BusinessStageSubjectPort.java:18-65 | StageEngineIntegrationTest.java:79-635 | [x] |
| Rule 19: `pipeline.application.view` data scope (`ALL`/`BRANCH`/`OWN`), masking, `CustomerApplicationsPort` on profile | spec.md:192-200 | BusinessApplicationQueryService.java:68-216 | BusinessApplicationIntegrationTest.java:478-524 | [x] |
| Rule 20: `loan_account.application_id` FK (`fk_loan_account_application`) | spec.md:201-205 | V23__T-34_business_application.sql:132-133 | TestBusinessApplications.java:17-42 | [x] |
| Migration `V23__T-34_business_application.sql`: 4 tables, FK, `pipeline.application.view` + ADMIN grant, `AppGrantsFlywayCallback` | spec.md:247-390 | V23__T-34_business_application.sql:1-145 | BusinessApplicationIntegrationTest.java:136-148 | [x] |
| Endpoints: 7 `/api/business/applications` routes + `T-33` profile + `T-09` quote | spec.md:451-470 | BusinessApplicationController.java:37-136 | BusinessApplicationIntegrationTest.java:526-542 | [x] |
| Screen: `CustomerProfilePage` Applications tab (`pipeline.application.view`) | spec.md:505-516 | CustomerProfilePage.tsx:175,292-380 | T-34-customer-profile-applications.spec.ts:151-198 | [x] |
| Unit tests U1–U5 | spec.md:546-553 | RateResolver.java, BusinessApplicationValidator.java | RateResolverTest.java, ScheduleServiceTest.java, BusinessApplicationTermsTest.java, GuarantorValidatorTest.java, ProductCatalogEffectiveFromTest.java | [x] |
| Integration tests I1–I19 | spec.md:556-578 | BusinessApplicationService.java, ApplicationFileService.java | BusinessApplicationIntegrationTest.java, BusinessApplicationConcurrencyIntegrationTest.java, ApplicationFileIntegrationTest.java | [x] |
| Frontend unit & Playwright tests P1–P2 | spec.md:580-586 | CustomerProfilePage.tsx, customersApi.ts | applicationsTab.test.ts, T-34-customer-profile-applications.spec.ts | [x] |
