# T-48 — Implementation Checklist

| item | spec line | code file:line | test file:line | done |
|---|---|---|---|---|
| Rule 1: Reuse `sn_core.notification_outbox` (`SMS`/`WHATSAPP`, `receipt-posted`, `PENDING`, `attempts=0`, `send_after=now` IST) | spec.md:27 | — | — | [ ] |
| Rule 2: `notify.receipt.auto_channel` default `'NONE'` (no outbox rows written while `NONE`) | spec.md:28 | — | — | [ ] |
| Rule 3: `ReceiptMessageListener` never blocks/rolls back receipt posting on missing/invalid phone (logs WARN without name/phone) | spec.md:29 | — | — | [ ] |
| Rule 4: Indian mobile normalisation (`+91<10 digits>`, `^[6-9]\d{9}$`); manual send returns `422 BORROWER_PHONE_INVALID` | spec.md:30 | — | — | [ ] |
| Rule 5: Phone masked as `******XXXX` in API responses and logs | spec.md:31 | — | — | [ ] |
| Rule 6: No sensitive PII (Aadhaar, PAN, bank account, address) in payload or message text | spec.md:32 | — | — | [ ] |
| Rule 7: Message language `en`/`kn` templates (manual default: caller UI language / `'en'`; auto: `'en'`) | spec.md:33 | — | — | [ ] |
| Rule 8: Manual send rejects non-`POSTED` receipts with `422 RECEIPT_REVERSED` | spec.md:34 | — | — | [ ] |
| Rule 9: 60 s cooldown on `(receiptKey, channel)` for `PENDING`/`SENT` (`409 MESSAGE_COOLDOWN_ACTIVE`); `FAILED` does not block | spec.md:35 | — | — | [ ] |
| Rule 10: Manual send checks `collection.receipt.send` + loan scope (`404` out-of-scope) and writes `audit_log` (`INSERT`) | spec.md:36 | — | — | [ ] |
| Rule 11: `OutboxDispatchJob` / `OutboxRowProcessor` claims `SMS`/`WHATSAPP` with `FOR UPDATE SKIP LOCKED`, bounded retries + sanitised `last_error` | spec.md:37 | — | — | [ ] |
| Rule 12: `LoggingMessageSender` default `log` provider masks phone; unknown/misconfigured provider fails fast at startup | spec.md:38 | — | — | [ ] |
| Rule 13: No cross-module imports (`BorrowerNamePort.detailsOf`, `common.messaging` isolated from `core`/`ledger`) | spec.md:39 | — | — | [ ] |
| Migration `V38__T-48_receipt_messaging.sql`: permission `collection.receipt.send`, `ADMIN` grant (`ALL`), 4 `app_setting` seeds | spec.md:64-93 | — | — | [ ] |
| `common.messaging`: `MessageChannelKind`, `OutboundMessage`, `MessageSender`, `LoggingMessageSender`, `MessagingProperties`, `PhoneMasker` | spec.md:102-107 | — | — | [ ] |
| `core.notify`: `OutboxMessagePayload`, `ReceiptMessageTemplate`, `NotificationOutboxRepository` queries, `OutboxRowProcessor.processNextDueMessage`, `OutboxDispatchJob` | spec.md:108-112 | — | — | [ ] |
| `ledger.posting`: `CollectionPermissions.COLLECTION_RECEIPT_SEND`, `ReceiptMessageListener`, `ReceiptMessageService` | spec.md:113-114, 118 | — | — | [ ] |
| `ledger.posting.api`: `SendReceiptMessageRequest`, `ReceiptMessageDto`, `ReceiptMessageController` | spec.md:115-117 | — | — | [ ] |
| Endpoint `GET /api/receipts/{id}/messages` (`collection.view`, scoped, `200`, `401/403/404`) | spec.md:125 | — | — | [ ] |
| Endpoint `POST /api/receipts/{id}/messages` (`collection.receipt.send`, scoped, `202`, `400/401/403/404/409/422`) | spec.md:126 | — | — | [ ] |
| Screen: `ReceiptPage.tsx` toolbar Send receipt button (`.no-print`, gated by `collection.receipt.send` & `POSTED`) | spec.md:164-169 | — | — | [ ] |
| Screen: `SendReceiptDialog.tsx` (channel radio, language select, live preview, Send, 409/422 errors) | spec.md:164, 170 | — | — | [ ] |
| Screen: `ReceiptMessagesPanel.tsx` (`.no-print`, channel/masked phone/status/attempts/time/safe error, refresh on send) | spec.md:164, 171 | — | — | [ ] |
| i18n: `en` and `kn` keys in `frontend/src/features/ledger/i18n/{en,kn}/ledger.json` | spec.md:164 | — | — | [ ] |
| Test U1: `PhoneMaskerTest` | spec.md:187 | — | — | [ ] |
| Test U2: `ReceiptMessageTemplateTest` | spec.md:188 | — | — | [ ] |
| Test U3: `LoggingMessageSenderTest` | spec.md:189 | — | — | [ ] |
| Test U4: `OutboxRowProcessorMessageTest` | spec.md:190 | — | — | [ ] |
| Test U5: `ReceiptMessageListenerTest` | spec.md:191 | — | — | [ ] |
| Test I1: `POST /api/receipts/{id}/messages` without `collection.receipt.send` → `403` | spec.md:196 | — | — | [ ] |
| Test I2: `GET /api/receipts/{id}/messages` without `collection.view` → `403` | spec.md:197 | — | — | [ ] |
| Test I3: `POST /api/receipts/{id}/messages` out-of-scope branch → `404` | spec.md:198 | — | — | [ ] |
| Test I4: `POST /api/receipts/{id}/messages` valid `POSTED` receipt (`ADMIN`, `SMS`, `kn`) → `202`, outbox `PENDING` `+91...`, masked phone, `audit_log` `INSERT` | spec.md:199 | — | — | [ ] |
| Test I5: Duplicate send within 60 s → `409 MESSAGE_COOLDOWN_ACTIVE` | spec.md:200 | — | — | [ ] |
| Test I6: `REVERSED` receipt → `422 RECEIPT_REVERSED` | spec.md:201 | — | — | [ ] |
| Test I7: Invalid/null borrower phone → `422 BORROWER_PHONE_INVALID` | spec.md:202 | — | — | [ ] |
| Test I8: `auto_channel = BOTH` posts receipt, enqueues 2 rows, dispatch marks both `SENT`, GET returns both masked | spec.md:203 | — | — | [ ] |
| Test I9: `auto_channel = SMS` with missing borrower phone posts `201`, 0 outbox rows | spec.md:204 | — | — | [ ] |
| Test I10: `receiptKey` isolation across business receipt id `1` and group receipt id `1` | spec.md:205 | — | — | [ ] |
| Test I11: `ArchitectureTest` passes | spec.md:206 | — | — | [ ] |
| Test E1: `ADMIN` sends WhatsApp receipt in English → toast + Delivery history `WHATSAPP` masked `PENDING` | spec.md:211 | — | — | [ ] |
| Test E2: `ADMIN` immediately resends WhatsApp → cooldown error shown in dialog | spec.md:212 | — | — | [ ] |
| Test E3: `collection.view`-only user sees Delivery history panel, Send button hidden | spec.md:213 | — | — | [ ] |
| Test E4: Send button and Delivery history panel carry `.no-print` | spec.md:214 | — | — | [ ] |
