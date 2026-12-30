# T-48 — Test Report

Date: 2026-12-30  
Branch: `feature/T-48-receipt-sms-whatsapp`

## Test results

| Suite / Command | Result | Details |
|---|---|---|
| Backend unit + ArchUnit (`PhoneMaskerTest`, `ReceiptMessageTemplateTest`, `LoggingMessageSenderTest`, `OutboxRowProcessorMessageTest`, `ReceiptMessageListenerTest`, `ArchitectureTest`) | PASS | 41 passed, 0 failed (`U1–U5`, `I11`) |
| Backend integration (`ReceiptMessageIntegrationTest` with Testcontainers MySQL 8.4, Flyway V1–V38, `sn_app` grants) | PASS | 5 test methods passed, 0 failed (`I1–I10`) |
| Frontend lint (`npm run lint`) | PASS | 0 warnings, 0 errors |
| Frontend build (`VITE_API_BASE_URL=... npm run build`) | PASS | `tsc -b && vite build` green (`1620 modules transformed`) |
| Playwright E2E (`npx playwright test e2e/T-48-receipt-sms-whatsapp.spec.ts`) | PASS | 2 passed (48.5s) covering `E1–E4` |

## Deliberate differences from spec
None.

## Fix loops
- **Fix loop 1 — 2026-12-30**
  - Cause 1: `LookupService` exposes `values("PAYMENT_MODE", false)` (not `activeValues`).
  - Cause 2: `ApiException` is abstract; replaced direct instantiation with a private helper returning an anonymous `ApiException(HttpStatus.UNPROCESSABLE_ENTITY, code, detail) {}` in `ReceiptMessageService`.
  - Cause 3: Stale `backend/target/classes/db/migration/V34__T-56_auditor_export_seeds.sql` from an earlier branch caused Flyway duplicate-version error; resolved by running `mvnw clean test`.
  - Cause 4: `ReceiptPage.tsx` imported non-existent `useAppDispatch`; switched to `useDispatch<AppDispatch>()` matching repo convention.
  - Cause 5: `T-48-receipt-sms-whatsapp.spec.ts` `sn.session` mock shape differed from `T-08`; aligned mock shape with `T-08-receipts.spec.ts`.
  - Result: All suites green.
