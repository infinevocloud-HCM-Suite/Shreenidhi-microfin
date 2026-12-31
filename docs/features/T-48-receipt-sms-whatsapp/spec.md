# T-48 — Receipt to customer by SMS or WhatsApp via outbox

| Field | Value |
|---|---|
| Status | MERGED |
| Phase | G. Later (`docs/order-of-work.md`) |
| Loan type | Both |
| Branch | `feature/T-48-receipt-sms-whatsapp` (from `develop`) |
| PR | #146 (merged 2026-12-31) |
| Depends on | T-08 (MERGED #50), T-26 (MERGED #117) · Decision D6 (`docs/base/open-questions.md`) |
| Approved by / date | Owner, 2026-12-30 |

## 1. Requirement
Customers currently receive a payment receipt only on screen or printed on A5 paper (`T-08`). When field agents collect cash or digital payments, borrowers often ask for an immediate SMS or WhatsApp confirmation showing the receipt number, amount paid, payment mode, date, and remaining balance.

This ticket adds **SMS and WhatsApp receipt delivery** through the existing transactional outbox (`sn_core.notification_outbox`, created in T-07 `V2` and dispatched for email in T-26):
1. **Automatic enqueue** (opt-in via global setting, default `NONE`) when a receipt is posted (`ReceiptPosted` domain event).
2. **Manual send / resend** from the Receipt page (`/app/receipts/:id`) behind a scoped permission (`collection.receipt.send`), allowing staff to pick channel (`SMS` or `WHATSAPP`) and message language (`en` or `kn`).
3. **Delivery history** panel on the Receipt page showing queued, sent, and failed attempts with safe error codes and masked recipient phone numbers.
4. **Provider-agnostic sender port** (`MessageSender`) mirroring `Mailer` (`common/mail`), defaulting to a safe `log` sender that masks phone numbers and never puts secrets or full PII in logs. A real gateway adapter (MSG91 / Twilio / Meta WhatsApp Cloud API / Gupshup) is plugged in behind configuration once the owner selects a vendor (Open Question 1).

Who uses it: field agents and branch staff viewing/printing receipts; admins configuring `notify.receipt.*` settings in the existing Settings screen.

## 2. Business rules
Numbered and testable. Money is `BigDecimal` (scale 2, `HALF_UP`); no interest math changes; balances are never modified here (read-only over posted receipts).

1. **Reuse existing outbox:** Every outbound SMS and WhatsApp receipt message is written to `sn_core.notification_outbox` with `channel` in `('SMS', 'WHATSAPP')`, `template_code = 'receipt-posted'`, `status = 'PENDING'`, `attempts = 0`, and `send_after = now` (IST via `AppTime.now(clock)`). No new tables are created.
2. **Default off (safe rollout):** The global setting `notify.receipt.auto_channel` defaults to `'NONE'` (allowed values: `NONE`, `SMS`, `WHATSAPP`, `BOTH`). While `NONE`, posting a receipt writes **no** outbox rows.
3. **Never block money posting:** Automatic enqueue in `ReceiptMessageListener` runs inside the `ReceiptPosted` transaction (A4). If the borrower has no phone number or the phone number cannot be normalised to a valid 10-digit Indian mobile number, the listener logs a `WARN` (receipt id + loan type only — no name or phone) and returns without throwing. Receipt posting and the journal entry must never roll back because of messaging.
4. **Phone normalisation:** Strip spaces, hyphens, parentheses, and leading `+91` / `91` (when length is 12) or leading `0` (when length is 11). The remaining string must match `^[6-9]\d{9}$`. Stored `to_address` is `+91<10 digits>` (13 chars). Missing or invalid numbers on a manual send return HTTP `422` (`BORROWER_PHONE_INVALID`).
5. **Masking in API and logs:** Full recipient phone numbers are never returned in `GET /api/receipts/{id}/messages` or written to application logs. Display format is `******` followed by the last 4 digits (e.g. `******3210`).
6. **No sensitive PII in messages or payloads:** `payload_json` and rendered message text contain only: company name, branch name, receipt number, receipt date (`dd-MM-yyyy`), loan number, amount (`₹` Indian grouping), payment mode label, remaining balance (`outstandingAfter`), and settlement flag (`true`/`false`). Never include Aadhaar, PAN, bank account numbers, or addresses.
7. **Message language:** Manual send accepts `language` in `('en', 'kn')`, defaulting to the caller's saved UI language (`CurrentUser` / fallback `'en'`). Automatic send uses `'en'` (or the setting default — see Open Question 2). Templates exist for both English and Kannada.
8. **Reversed receipts blocked:** Manual send (`POST /api/receipts/{id}/messages`) rejects any receipt whose `status != POSTED` (e.g. `REVERSED`) with HTTP `422` (`RECEIPT_REVERSED`).
9. **Duplicate-send cooldown:** On manual send for the same `(loanType, receiptId, channel)`, if an outbox row with status `PENDING` or `SENT` exists with `created_at >= now - 60 seconds`, reject with HTTP `409` (`MESSAGE_COOLDOWN_ACTIVE`) to prevent accidental double-tap spam. A `FAILED` row does **not** block an immediate resend.
10. **Manual send scope & audit:** `POST /api/receipts/{id}/messages` requires `collection.receipt.send` and checks the receipt's loan against the caller's scope (`OWN` / `BRANCH` / `ALL`) using `PostingSupport.assertLoanInScope` (out-of-scope returns `404` like `GET /api/receipts/{id}`). Every enqueued manual message writes an `sn_core.audit_log` row (`action = INSERT`, `schema = sn_core`, `table = notification_outbox`, `entity_id = outboxId`, reason `"Manual <channel> receipt send for <receiptNumber>"`).
11. **Outbox dispatch & retry:** `OutboxDispatchJob` dispatches due `SMS` and `WHATSAPP` rows using a dedicated `FOR UPDATE SKIP LOCKED` claim query (`claimNextDueMessage`) so email and messaging never block each other. On `RuntimeException`: increment `attempts`, save a sanitised `last_error` (exception simple class name + optional HTTP status code, max 1000 chars, never raw response body or phone), reschedule `send_after = now + notify.sms.retry_delay_minutes` while `attempts <= notify.sms.max_retries`, else set `status = 'FAILED'`.
12. **Safe error wording:** When `app.messaging.<channel>.provider=log` (default locally and in CI), `LoggingMessageSender` logs `[MSG-LOG] channel={} to={} template={} chars={}` with the masked phone number and marks the row `SENT`. If a configured provider is unknown or missing required env vars at startup, fail fast on startup (no silent fallback to `log` in `prod`).
13. **No cross-module imports:** `ledger` resolves borrower phone numbers via the existing `BorrowerNamePort.detailsOf(loanType, Set.of(borrowerId))` (`BorrowerSummary.phone()`). `business` and `group` are never imported by `core` or `ledger`.

## 3. Legacy behaviour (reference)
| # | Rule as the legacy app does it | Legacy code (`file:line`) | Kept? |
|---|---|---|---|
| 1 | No SMS or WhatsApp messages to customers exist in legacy (`docs/base/features.md:214-216`); receipts are on-screen cards only (`docs/base/open-questions.md:95`). | None — absent in legacy (`docs/base/features.md:214-216`) | New feature |
| 2 | Legacy sends only daily Excel report emails (retried every minute forever, `docs/base/open-questions.md:166`). | None — replaced by T-26 outbox with bounded retries | No — bounded retry in `OutboxRowProcessor` |

## 4. Differs from legacy
| # | Legacy | New | Why (issue / decision) |
|---|---|---|---|
| 1 | No customer SMS/WhatsApp receipt notifications | Outbox-backed SMS and WhatsApp delivery (auto opt-in + manual send) | T-48, D6 in `docs/base/open-questions.md` |
| 2 | No delivery status tracking | Every send attempt recorded in `sn_core.notification_outbox` and visible on the Receipt page | Auditability & retry support |
| 3 | Unbounded email retry loop | Configurable `notify.sms.max_retries` (default 3) and `notify.sms.retry_delay_minutes` (default 15) | Matches T-26 / K4 reliability pattern |

## 5. Database
No new tables or column changes. Only permission seed, `ADMIN` grant, and `app_setting` seeds.

| Schema.table | New/Changed | Columns / notes |
|---|---|---|
| `sn_core.notification_outbox` | Unchanged (reused) | Already created in `V2__T-07_core_and_ledger_tables.sql:222-236` with `channel` (`EMAIL`, `SMS`, `WHATSAPP`), `to_address`, `template_code`, `payload_json`, `status`, `attempts`, `last_error`, `send_after`, `sent_at`, and index `ix_outbox_due (status, send_after)`. |
| `sn_core.permission` | Changed (data) | Add `collection.receipt.send` (`BUTTON`, parent `collection.view`, `BOTH`, sort `405`, `scope_applies = 1`). |
| `sn_core.role_permission` | Changed (data) | Grant `collection.receipt.send` to `ADMIN` with scope `ALL`. |
| `sn_core.app_setting` | Changed (data) | Add `notify.receipt.auto_channel`, `notify.sms.max_retries`, `notify.sms.retry_delay_minutes`, `notify.receipt.company_name`. |

```sql
-- backend/src/main/resources/db/migration/V39__T-48_receipt_messaging.sql
-- T-48: receipt SMS / WhatsApp send permission, ADMIN grant, and messaging settings.
-- sn_core.notification_outbox already exists from V2 (T-07). created_by = 1 (system user).

SET @now = CURRENT_TIMESTAMP(3);

SET @collection_view = (SELECT id FROM sn_core.permission WHERE code = 'collection.view');

INSERT INTO sn_core.permission (code, kind, parent_id, label, loan_type, sort_order, scope_applies, created_at, created_by)
SELECT 'collection.receipt.send', 'BUTTON', @collection_view,
       'Collection: send receipt by SMS or WhatsApp', 'BOTH', 405, 1, @now, 1
 WHERE NOT EXISTS (SELECT 1 FROM sn_core.permission WHERE code = 'collection.receipt.send');

INSERT INTO sn_core.role_permission (role_id, permission_id, scope, created_at, created_by)
SELECT r.id, p.id, 'ALL', @now, 1
  FROM sn_core.roles r
  JOIN sn_core.permission p
 WHERE r.code = 'ADMIN'
   AND p.code = 'collection.receipt.send'
   AND NOT EXISTS (SELECT 1 FROM sn_core.role_permission x
                    WHERE x.role_id = r.id AND x.permission_id = p.id);

INSERT INTO sn_core.app_setting (setting_key, setting_value, value_type, nullable, description, created_at, created_by)
SELECT v.k, v.val, v.t, v.n, v.d, @now, 1
  FROM (SELECT 'notify.receipt.auto_channel' AS k, 'NONE' AS val, 'TEXT' AS t, 0 AS n,
               'Auto-send posted receipts by SMS, WHATSAPP, BOTH, or NONE' AS d
        UNION ALL SELECT 'notify.sms.max_retries', '3', 'INT', 0,
               'Max retries after a failed SMS or WhatsApp send before marking FAILED'
        UNION ALL SELECT 'notify.sms.retry_delay_minutes', '15', 'INT', 0,
               'Minutes to wait between SMS or WhatsApp retry attempts'
        UNION ALL SELECT 'notify.receipt.company_name', 'Shreenidhi Finance', 'TEXT', 0,
               'Company display name included in customer receipt SMS/WhatsApp messages') v
 WHERE NOT EXISTS (SELECT 1 FROM sn_core.app_setting s WHERE s.setting_key = v.k);
```

Action seeds (`sn_core.permission`, `sn_core.role_permission`): included in the SQL above.

Data from legacy: N/A — new feature; no legacy SMS/WhatsApp history exists to migrate.

## 6. Domain / DTOs
| Class | Package | New/Changed | Fields |
|---|---|---|---|
| `OutboundMessage` | `com.shreenidhi.microfin.common.messaging` | New | `Channel`/`String` channel, `String toPhone`, `String templateCode`, `String language`, `String body`, `Map<String, String> variables` (no dependency on `core` per `ArchitectureTest.commonDoesNotUseLedgerOrCore`) |
| `MessageChannelKind` | `com.shreenidhi.microfin.common.messaging` | New | Enum: `SMS`, `WHATSAPP` |
| `MessageSender` | `com.shreenidhi.microfin.common.messaging` | New | Interface: `boolean supports(MessageChannelKind channel)`, `void send(OutboundMessage message)` |
| `LoggingMessageSender` | `com.shreenidhi.microfin.common.messaging` | New | Logs masked phone + channel + template + body length; active when provider = `log` |
| `MessagingProperties` | `com.shreenidhi.microfin.common.messaging` | New | `@ConfigurationProperties("app.messaging")`: `sms.provider` (default `log`), `whatsapp.provider` (default `log`) |
| `MessagingStartupValidator` | `com.shreenidhi.microfin.common.messaging` | New | `@PostConstruct` validator failing fast at startup when a configured provider has no supporting `MessageSender` |
| `PhoneMasker` | `com.shreenidhi.microfin.common.messaging` | New | `normalizeIndianMobile(String raw) → Optional<String>` (`+91XXXXXXXXXX`), `mask(String phone) → String` (`******XXXX`) |
| `OutboxMessagePayload` | `com.shreenidhi.microfin.core.notify` | New | `String receiptKey` (`BUSINESS:123` / `GROUP:123`), `String loanType`, `Long receiptId`, `String receiptNumber`, `String loanNumber`, `String receiptDate`, `String amount`, `String modeLabel`, `String outstandingAfter`, `String branchName`, `String companyName`, `String language`, `boolean settlement`, `String body` |
| `ReceiptMessageTemplate` | `com.shreenidhi.microfin.core.notify` | New | Renders concise English (`en`) and Kannada (`kn`) receipt confirmation text (`<= 320` chars for SMS friendliness) |
| `NotificationOutboxRepository` | `com.shreenidhi.microfin.core.notify.domain` | Changed | Add `claimNextDueMessage(LocalDateTime now)` (`channel IN ('SMS','WHATSAPP') ... FOR UPDATE SKIP LOCKED`), `findByReceiptKey(...)`, `countRecentByReceiptKeyAndChannel(...)` |
| `OutboxRowProcessor` | `com.shreenidhi.microfin.core.notify` | Changed | Add `processNextDueMessage()` (separate from `processNextDueEmail()`) using `MessageSender` beans and `notify.sms.*` settings |
| `OutboxDispatchJob` | `com.shreenidhi.microfin.core.notify` | Changed | After dispatching due emails (up to `BATCH_LIMIT`), also dispatch due SMS/WhatsApp rows (up to `BATCH_LIMIT`) |
| `ReceiptMessageListener` | `com.shreenidhi.microfin.ledger.posting` | New | `@EventListener` on `ReceiptPosted`; checks `notify.receipt.auto_channel` and enqueues rows |
| `ReceiptMessageService` | `com.shreenidhi.microfin.ledger.posting` | New | `list(LoanType, Long receiptId, CurrentUser)`, `send(LoanType, Long receiptId, SendReceiptMessageRequest, CurrentUser)` |
| `SendReceiptMessageRequest` | `com.shreenidhi.microfin.ledger.posting.api` | New | `Channel channel` (`SMS` or `WHATSAPP`, `@NotNull`), `String language` (optional `en`/`kn`) |
| `ReceiptMessageDto` | `com.shreenidhi.microfin.ledger.posting.api` | New | `Long id`, `Channel channel`, `String maskedRecipient`, `String templateCode`, `String language`, `OutboxStatus status`, `int attempts`, `String lastError`, `LocalDateTime sendAfter`, `LocalDateTime sentAt`, `LocalDateTime createdAt` |
| `ReceiptMessageController` | `com.shreenidhi.microfin.ledger.posting.api` | New | REST endpoints in §7 |
| `CollectionPermissions` | `com.shreenidhi.microfin.ledger.posting` | Changed | Add constant `COLLECTION_RECEIPT_SEND = "collection.receipt.send"` with `@PermissionDef` |

> **Architecture boundary note:** `common.messaging` must **not** import `core.notify.domain.Channel` (guarded by `ArchitectureTest.commonDoesNotUseLedgerOrCore`). `MessageChannelKind` lives in `common.messaging`, and `OutboxRowProcessor` maps `core.notify.domain.Channel` ↔ `MessageChannelKind`.

## 7. Endpoints
| Method | Path | Action (`hasAuthority`) | Request | Response | Errors |
|---|---|---|---|---|---|
| GET | `/api/receipts/{id}/messages` | `collection.view` (scoped) | — | `200 OK` `List<ReceiptMessageDto>` (newest first) | `401`, `403`, `404` (missing or out of scope) |
| POST | `/api/receipts/{id}/messages` | `collection.receipt.send` (scoped) | `{ "channel": "SMS" \| "WHATSAPP", "language": "en" \| "kn"? }` | `202 Accepted` `ReceiptMessageDto` | `400` (invalid channel/language), `401`, `403`, `404` (missing or out of scope), `409 MESSAGE_COOLDOWN_ACTIVE`, `422 RECEIPT_REVERSED`, `422 BORROWER_PHONE_INVALID` |

Acting user comes from `CurrentUsers.require()` (security context), never from the request payload.

## 8. Service logic

### 8.1 Automatic enqueue (`ReceiptMessageListener.onReceiptPosted`)
1. Read `notify.receipt.auto_channel` from `AppSettings`. If `NONE` (or blank/unrecognised), return immediately.
2. Determine target channels: `SMS` → `[SMS]`, `WHATSAPP` → `[WHATSAPP]`, `BOTH` → `[SMS, WHATSAPP]`.
3. Load loan account (`ledgerRepositories.forType(event.loanType()).accounts().findById(event.loanId())`).
4. Resolve borrower phone via `borrowerNamePort.detailsOf(event.loanType(), Set.of(loan.getBorrowerId()))`.
5. Normalise via `PhoneMasker.normalizeIndianMobile(summary.phone())`. If empty, log `WARN` (`"Skipping receipt message: invalid/missing phone for loanType={} receiptId={}"`) and return.
6. Build `OutboxMessagePayload` (using `BranchReadService` for branch name, `LookupService` for payment mode label, `notify.receipt.company_name`, `language = "en"`, and rendered `body` via `ReceiptMessageTemplate.render(...)`).
7. For each target channel, call `outboxService.enqueue(channel, normalizedPhone, "receipt-posted", payload)`. (Runs inside the posting transaction — `Propagation.MANDATORY`.)

### 8.2 Manual send (`ReceiptMessageService.send`)
1. Require workspace (`user.loanType()`). Resolve `ScopeFilter` for `collection.receipt.send`.
2. Load receipt and loan; verify scope via `PostingSupport.assertLoanInScope(..., "Receipt", receiptId)`.
3. Validate `channel` is `SMS` or `WHATSAPP` (reject `EMAIL` with `400`). Validate optional `language` is `en` or `kn` (default `'en'`).
4. If `receipt.getStatus() != ReceiptStatus.POSTED`, throw `422` (`RECEIPT_REVERSED`).
5. Check cooldown: `outboxRepository.countRecentByReceiptKeyAndChannel(receiptKey, channel.name(), now.minusSeconds(60))`. If `> 0`, throw `409` (`MESSAGE_COOLDOWN_ACTIVE`).
6. Resolve and normalise borrower phone via `borrowerNamePort.detailsOf(...)` + `PhoneMasker.normalizeIndianMobile(...)`. If empty, throw `422` (`BORROWER_PHONE_INVALID`).
7. Build `OutboxMessagePayload` and `body` via `ReceiptMessageTemplate.render(...)`.
8. Call `outboxService.enqueue(channel, normalizedPhone, "receipt-posted", payload)`.
9. Write `sn_core.audit_log` row (`AuditAction.INSERT`, schema `"sn_core"`, table `"notification_outbox"`, entityId = outboxId, reason = `"Manual " + channel + " receipt send for " + receipt.getReceiptNumber()`).
10. Return `202 Accepted` with `ReceiptMessageDto` (phone masked).

### 8.3 Outbox dispatch (`OutboxRowProcessor.processNextDueMessage`)
1. `REQUIRES_NEW` transaction. Call `outboxRepository.claimNextDueMessage(now)` (`SELECT ... WHERE channel IN ('SMS','WHATSAPP') AND status = 'PENDING' AND send_after <= :now ORDER BY send_after, id LIMIT 1 FOR UPDATE SKIP LOCKED`).
2. If empty, return `false`.
3. Read `language`, `body`, `receiptNumber`, `loanNumber` from `payload_json` as a JSON tree (lenient: SMS/WhatsApp rows from other features may carry a different payload shape; malformed JSON still throws). Select matching `MessageSender` for `channel`. If no sender bean supports the channel, throw `IllegalStateException("No MessageSender for " + channel)`.
4. Invoke `sender.send(outboundMessage)`.
5. On success: set `status = SENT`, `sent_at = now`, `last_error = null`, `saveAndFlush`.
6. On `RuntimeException`: increment `attempts`, save `formatSafeMessageError(ex)` (simple class name + optional HTTP 3-digit status code, never response body or phone). If `attempts <= maxRetries` (`notify.sms.max_retries`), set `send_after = now.plusMinutes(retryDelayMinutes)`. Else set `status = FAILED`. `saveAndFlush`.

## 9. Screens
| Item | Detail |
|---|---|
| Screen | `frontend/src/features/ledger/receipts/ReceiptPage.tsx` (changed), `SendReceiptDialog.tsx` (new), `ReceiptMessagesPanel.tsx` (new), `receiptsApi.ts` (changed), `i18n/{en,kn}/ledger.json` (changed) |
| Route + required action | Existing `/app/receipts/:id` (`collection.view`). Send button & dialog gated by `useCan('collection.receipt.send')` and `receipt.status === 'POSTED'`. Delivery history panel visible to any `collection.view` holder (`.no-print`). |
| Menu entry | None (no new menu item; lives inside Receipt page). |
| Replaces legacy screens | N/A — new capability. |

**UI details:**
- Toolbar adds **Send receipt** button (`.no-print`, outlined, `SmsIcon`) when `canSend && receipt.status === 'POSTED'`.
- `SendReceiptDialog`: channel radio (`SMS` / `WhatsApp`), language select (`English` / `ಕನ್ನಡ`), live preview of the receipt confirmation text, **Send** action (handles `409` cooldown and `422` missing/invalid phone cleanly using `resolveErrorMessage`).
- `ReceiptMessagesPanel` (below `ReceiptCard`, `.no-print`): compact table/list of attempts showing Channel chip, Masked recipient (`******3210`), Status chip (`PENDING` / `SENT` / `FAILED`), Attempts, Sent at / Send after, and safe error code when `FAILED`. Refreshes after sending.

## 10. Edge cases
- **Borrower has no phone number:** Auto-enqueue logs `WARN` and does NOT fail receipt posting. Manual send returns `422 BORROWER_PHONE_INVALID`.
- **Phone stored with `+91`, spaces, dashes, or leading `0`:** Normalised cleanly to `+91XXXXXXXXXX`.
- **Duplicate click on Send:** Second request within 60 seconds returns `409 MESSAGE_COOLDOWN_ACTIVE` if a `PENDING`/`SENT` row already exists for `(receiptKey, channel)`.
- **Previous send `FAILED`:** Manual resend is allowed immediately (does not trip the 60 s cooldown).
- **Reversed receipt:** Auto-enqueue does not fire on reversal (`ReceiptReversed` has no listener). Manual send returns `422 RECEIPT_REVERSED`.
- **Two concurrent `OutboxDispatchJob` workers:** `FOR UPDATE SKIP LOCKED` ensures each outbox row is claimed by only one worker.
- **Same receipt ID in `sn_business` and `sn_group`:** Disambiguated by `receiptKey` (`BUSINESS:<id>` vs `GROUP:<id>`) in `payload_json`.
- **Malformed JSON in `payload_json`:** Caught inside the `try` block in `processNextDueMessage`, counted as an attempt, and transitions to `FAILED` after `max_retries`.
- **Print view:** Send button and Delivery history panel carry `className="no-print"` so A5 receipt printing is untouched.

## 11. Tests
**Backend unit**
| ID | Class/method | Given / When / Then |
|---|---|---|
| U1 | `PhoneMaskerTest` | Valid 10-digit, `+91 98765-43210`, `09876543210`, `919876543210` → `+919876543210`; short/alpha/landline starting with `5` → `empty`; `mask("+919876543210")` → `"******3210"` |
| U2 | `ReceiptMessageTemplateTest` | Renders `en` and `kn` templates with receipt number, ₹ amount, mode, date, balance, and settlement note when `settlement = true`; contains no Aadhaar/PAN placeholders |
| U3 | `LoggingMessageSenderTest` | Logs masked phone (`******3210`) and never logs the raw phone number |
| U4 | `OutboxRowProcessorMessageTest` | On sender success → `SENT` + `sent_at`; on failure with `attempts <= max_retries` → stays `PENDING` + `send_after` bumped; on failure past `max_retries` → `FAILED` + sanitised `last_error` |
| U5 | `ReceiptMessageListenerTest` | `auto_channel = NONE` → no enqueue; `SMS` → 1 row; `BOTH` → 2 rows; missing phone → WARN, no throw |

**Backend integration (Testcontainers)**
| ID | Call | User/action | Expected |
|---|---|---|
| I1 | `POST /api/receipts/{id}/messages` | User with `collection.view` only (no `collection.receipt.send`) | `403` |
| I2 | `GET /api/receipts/{id}/messages` | User without `collection.view` | `403` |
| I3 | `POST /api/receipts/{id}/messages` | User with `BRANCH` scope calling receipt from another branch | `404` |
| I4 | `POST /api/receipts/{id}/messages` | Valid `POSTED` receipt, `ADMIN`, `channel=SMS`, `language=kn` | `202`, outbox row `PENDING` with `+91...`, masked phone in response, `audit_log` `INSERT` row written |
| I5 | `POST /api/receipts/{id}/messages` | Same `(receiptId, channel)` sent again within 60 s | `409 MESSAGE_COOLDOWN_ACTIVE` |
| I6 | `POST /api/receipts/{id}/messages` | `REVERSED` receipt | `422 RECEIPT_REVERSED` |
| I7 | `POST /api/receipts/{id}/messages` | Borrower with invalid/null phone | `422 BORROWER_PHONE_INVALID` |
| I8 | `POST /api/loans/{loanId}/receipts` + `OutboxDispatchJob.dispatchBatch()` | `notify.receipt.auto_channel = BOTH` | Receipt posts normally, 2 outbox rows created (`SMS` + `WHATSAPP`), dispatch marks both `SENT` via `LoggingMessageSender`, `GET /api/receipts/{id}/messages` returns both masked |
| I9 | `POST /api/loans/{loanId}/receipts` | `notify.receipt.auto_channel = SMS`, borrower phone missing | Receipt posts `201` (not rolled back), 0 outbox rows created |
| I10 | `GET /api/receipts/{id}/messages` | Business receipt id `1` and Group receipt id `1` both exist | Each workspace sees only its own receipt's messages (`receiptKey` isolation) |
| I11 | `ArchitectureTest` | Full suite | Passes (`common.messaging` does not depend on `core`/`ledger`; no `business`/`group` cross-imports) |

**Playwright (`frontend/e2e/T-48-receipt-sms-whatsapp.spec.ts`)**
| ID | User | Steps | Expected |
|---|---|---|---|
| E1 | `ADMIN` (has `collection.receipt.send`) | Open `/app/receipts/:id`, click **Send receipt**, select `WhatsApp` + `English`, click **Send** | Toast confirms queued; Delivery history panel displays `WHATSAPP` row with masked phone and `PENDING` status |
| E2 | `ADMIN` | Click **Send receipt** again for `WhatsApp` immediately | Cooldown error message shown inside dialog |
| E3 | User with `collection.view` only | Open `/app/receipts/:id` | **Send receipt** button is hidden; Delivery history panel is visible |
| E4 | `ADMIN` | Print preview check (`.no-print` class) | Send button and Delivery history panel have `no-print` class |

**Manual** (only what can't be automated)
| ID | Steps | Expected |
|---|---|---|
| M1 | Once a real SMS/WhatsApp provider is chosen and configured in production env vars, send one test receipt to an owner-controlled phone | Message arrives with accurate receipt number, ₹ amount, mode, date, and balance |

## 12. Rollback
Code: revert the PR.
DB (Flyway has no automatic undo):
```sql
DELETE rp FROM sn_core.role_permission rp
  JOIN sn_core.permission p ON p.id = rp.permission_id
 WHERE p.code = 'collection.receipt.send';
DELETE FROM sn_core.permission WHERE code = 'collection.receipt.send';
DELETE FROM sn_core.app_setting
 WHERE setting_key IN ('notify.receipt.auto_channel', 'notify.sms.max_retries',
                       'notify.sms.retry_delay_minutes', 'notify.receipt.company_name');
```
Data impact: Any `PENDING`/`SENT`/`FAILED` rows in `sn_core.notification_outbox` with `channel IN ('SMS','WHATSAPP')` remain harmlessly in the table (older `OutboxDispatchJob` ignores non-`EMAIL` rows).

## 13. Docs to update (docs-sync)
- [x] `docs/base/database.md` (note `notify.*` settings and `collection.receipt.send` permission)
- [x] `docs/base/api.md` (add `GET` / `POST /api/receipts/{id}/messages`)
- [x] `docs/base/screens.md` (note Send receipt dialog and Delivery history panel on Receipt page)
- [x] `docs/developer-setup.md` (document `SMS_PROVIDER` / `WHATSAPP_PROVIDER`, default `log`)
- [x] `docs/KNOWN_GAPS.md` (note real gateway adapter deferred until vendor is chosen, if still open at merge)

## 14. Assumptions
- `sn_core.notification_outbox` needs no schema changes because `channel` already accepts `SMS` and `WHATSAPP` and `payload_json` holds `receiptKey`.
- `MessageSender` starts with `LoggingMessageSender` only (mirroring how `Mailer` shipped with `LoggingMailer` before SMTP credentials were configured).
- Default `notify.receipt.auto_channel` is `NONE` so deploying T-48 does not unexpectedly spam customers or incur gateway charges until an admin enables it.
- Only `POSTED` receipts can be sent; reversed/cancelled receipts are blocked with `422` in v1.
- Cooldown window is fixed at 60 seconds per `(receiptKey, channel)` for `PENDING`/`SENT` rows (matches `password-reset` cooldown convention in `application.yml`).

## 15. Open questions
1. **Gateway vendor & DLT templates (India):** Which SMS and/or WhatsApp provider will Shreenidhi use in production (e.g., MSG91, Twilio, Gupshup, Meta WhatsApp Cloud API)? Note that Indian SMS requires TRAI DLT-registered sender IDs and templates, and WhatsApp Business API requires pre-approved message templates.
2. **Automatic send language:** When `notify.receipt.auto_channel` is enabled, should automatic receipt messages always be English (`en`), Kannada (`kn`), or driven by a new `notify.receipt.default_language` setting?
3. **Branch/non-admin default grants:** Should any existing seeded role other than `ADMIN` (none are seeded besides `ADMIN` in V3) or a specific template permission be noted? Currently only `ADMIN` is granted `collection.receipt.send` in Flyway; admins grant it to branch/agent roles via the Roles screen.
4. **Reversal notification:** Should reversing a receipt (`ReceiptReversed`) also notify the customer by SMS/WhatsApp automatically, or is that out of scope for T-48?
5. **Failure alerts for SMS/WhatsApp:** Unlike scheduled report emails (`ReportAlertService`), should exhausted SMS/WhatsApp retries simply stay `FAILED` on the Receipt page Delivery history panel, or should they also enqueue an admin alert email?
