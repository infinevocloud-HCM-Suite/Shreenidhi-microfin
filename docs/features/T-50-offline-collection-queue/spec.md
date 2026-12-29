# T-50 — Offline collection queue on the phone

| Field | Value |
|---|---|
| Status | MERGED |
| Phase | G. Later — `docs/order-of-work.md` |
| Loan type | Both (shared `frontend/src/features/ledger/collection/` for `BUSINESS` and `GROUP`) |
| Branch | `feature/T-50-offline-collection-queue` (from `develop`) |
| PR | #121 (merged 2026-12-29) |
| Depends on | `T-20` (#97, MERGED) · `T-08` (#50, MERGED) · decision `N2` (DECIDED) |
| Approved by / date | Owner, 2026-12-28 |

## 1. Requirement
Field agents collect repayments in rural/low-signal areas using the phone layout of `/app/collection` (`T-20`, Capacitor APK per decision `N2` or mobile browser). When the phone loses network signal, the agent must still be able to view their previously loaded Dues list, record receipts into an **offline collection queue** stored on the device, see what is queued, and automatically (or manually) sync those receipts to the backend once signal returns — without duplicate postings or silent data loss.

Users: field agents (`OWN` scope, `collection.record`) and branch staff (`BRANCH` / `ALL` scope, `collection.record`) on `/app/collection`.

Out of scope: offline penalty waivers (`penalty.waive`), offline reversals (`T-38`), offline centre bulk sheet (`T-53`), offline login when no session exists, and Service Worker HTTP-cache interception for web cold-start (Capacitor APK `dist-app` already bundles the app shell locally).

## 2. Business rules
All money values are `BigDecimal` (scale 2, `HALF_UP`) on the server and `number` / string inputs on the client with no client-side balance/interest calculation. Acting user (`recordedBy`) and workspace (`BUSINESS` / `GROUP`) always come from `CurrentUser` on the server (`PostingService.postReceipt`, `backend/src/main/java/com/shreenidhi/microfin/ledger/posting/PostingService.java:93-190`).

1. **Permission & workspace gating.** Offline queueing is available only on `/app/collection` to users who hold `collection.record` in an active `BUSINESS` or `GROUP` workspace. The queue is partitioned by `(userId, loanType)` in IndexedDB so switching workspace or logging in as a different user on the same device never leaks or cross-posts queued receipts.
2. **Dues & payment-mode snapshot cache.** Whenever `/app/collection` successfully loads `dues` (`GET /api/collection/dues`) or payment modes (`GET /api/lookups/PAYMENT_MODE`) online, it persists the latest snapshot for `(userId, loanType)` in IndexedDB (`duesSnapshot`, `paymentModesSnapshot`, `cachedAt`). When the browser is offline (`!navigator.onLine`) or a `dues` fetch fails with a network error (no HTTP status), `/app/collection` renders the cached Dues list with a visible **"Offline — showing cached dues from {time}"** banner instead of blocking the screen.
3. **Queueing a receipt offline.**
   - When offline (or when `POST /api/loans/{loanId}/receipts` fails with a network error / timeout — no HTTP status), `RecordReceiptForm` (`frontend/src/features/ledger/receipts/RecordReceiptForm.tsx`) offers **"Save to offline queue"** (or auto-queues on network failure with clear confirmation) instead of losing the form input.
   - Each queued item is assigned a stable UUID v4 `requestId` (`8–64` alphanumeric/hyphen chars, matching `PostingService.REQUEST_ID_PATTERN`) at creation time and retains that exact `requestId` across all sync retries so `uk_loan_receipt_request` (`V2__T-07_core_and_ledger_tables.sql:379,547`) guarantees idempotency.
   - Client-side validation before queueing enforces the same input rules as `RecordReceiptForm`: positive `amount`, non-empty `reference` for non-`CASH` modes, `reason` (5–200 chars) if `collection.backdate` is held and a past `receiptDate` was chosen.
   - `receiptDate` defaults to `null` unless the user holds `collection.backdate` and explicitly selected a date (matching `RecordReceiptForm.tsx:195`), so receipts queued by field agents without `collection.backdate` post on the server's `today` when synced without hitting `403`.
4. **Queued item states & visibility.** Each item in the IndexedDB `receiptQueue` store has status:
   - `PENDING` — waiting for connectivity / sync.
   - `SYNCING` — currently being posted to `POST /api/loans/{loanId}/receipts`.
   - `SYNCED` — accepted by server (`200`/`201`, including `replayed: true`), storing `syncedReceipt` (`receiptNumber`, `receiptDate`, `amount`). Kept in the queue drawer for the current session/day so the agent can view the assigned `receiptNumber`, with a **"Clear synced"** action.
   - `FAILED` — server returned a `4xx` business/validation/auth error (`409 CASH_LIMIT_EXCEEDED`, `409 LOAN_NOT_OPEN`, `400 VALIDATION_FAILED`, `403 FORBIDDEN`, `404 NOT_FOUND`). Never silently dropped and never auto-retried in a loop; stores `lastError { code, detail }`.
5. **Visual indicators on `/app/collection`.**
   - A persistent **Offline / Queue status bar** at the top of `CollectionPage` shows online/offline state, count and total amount of `PENDING` + `FAILED` items, and a **"Sync now"** / **"View queue"** button (≥44 px touch target).
   - `DueLoanCard` (`frontend/src/features/ledger/collection/DueLoanCard.tsx`) and the desktop Dues table show a **"Queued (₹amount)"** chip on any loan that has `PENDING` or `FAILED` items in the queue.
6. **Sync execution (FIFO, sequential, idempotent).**
   - Sync runs automatically when the browser transitions to online (`window` `online` event) and on mount of `CollectionPage` if `navigator.onLine` is true and `PENDING` items exist, or when the user taps **"Sync now"**.
   - Sync processes `PENDING` items for the active `(userId, loanType)` **sequentially in FIFO order** (`createdAt` ascending) using a single-flight lock so concurrent triggers never race.
   - Each item is posted via `receiptsApi.postReceipt(item.loanId, item.payload)` (`POST /api/loans/{loanId}/receipts`).
   - On `200`/`201`: mark `SYNCED` with `syncedReceipt`.
   - On network error or `5xx`: revert status to `PENDING`, increment `retryCount`, record `lastError`, and **stop the current sync pass** (wait for next online event or manual retry).
   - On `401 UNAUTHORIZED`: `apiClient` (`frontend/src/shared/api/client.ts`) attempts single-flight token refresh (`runSingleFlightRefresh`). If refresh fails and the user is logged out, `PENDING` items remain safely in IndexedDB under `(userId, loanType)` and sync after the user logs back in.
   - On other `4xx`: mark `FAILED` with `lastError { code, detail }` and continue to the next `PENDING` item.
   - After any item transitions to `SYNCED`, refresh `CollectionPage` summary and dues.
7. **Manual queue actions.** In `OfflineQueueDrawer`:
   - `FAILED` items can be **Retry** (moves back to `PENDING` and triggers sync if online) or **Discard** (after `useConfirm` confirmation).
   - `PENDING` items can be **Discard**ed (after `useConfirm` confirmation) before they are sent.
   - `SYNCED` items can be cleared individually or via **"Clear synced"**.

## 3. Legacy behaviour (reference)

| # | Rule as the legacy app does it | Legacy code (`file:line`) | Kept? |
|---|---|---|---|
| 1 | Legacy app is online-only with no service worker and no offline queue | `docs/base/open-questions.md:99` (C9: "Online only; no service worker") | Changed: adds explicit IndexedDB offline queue in the new app (Differs D1) |

## 4. Differs from legacy

| # | Legacy | New | Why (issue / decision) |
|---|---|---|---|
| D1 | Online-only; collection fails if mobile signal drops | IndexedDB-backed dues cache + FIFO offline receipt queue using `T-08` `requestId` idempotency | `docs/base/open-questions.md:99` (`C9`), `docs/order-of-work.md:129` (`T-50`) |

## 5. Database
N/A — No backend database or Flyway migration changes are required. `sn_business.loan_receipt` and `sn_group.loan_receipt` already have `request_id VARCHAR(64) NOT NULL` with `UNIQUE KEY uk_loan_receipt_request (request_id)` (`backend/src/main/resources/db/migration/V2__T-07_core_and_ledger_tables.sql:360,379,528,547`).

Action seeds (`sn_core.actions`, `role_action_mapping`): N/A — reuses `collection.view` and `collection.record` (seeded in `V12`).

## 6. Domain / DTOs
N/A (Backend) — Reuses existing `PostReceiptRequest` (`requestId`, `amount`, `mode`, `reference`, `emiOnly`, `receiptDate`, `reason`, `collectedBy`) and `ReceiptResponse`.

Frontend TypeScript types (new module `frontend/src/features/ledger/collection/offline/`):
- `QueuedReceiptItem`: `id` (string = `requestId`), `userId`, `loanType`, `loanId`, `loanNumber`, `borrowerName`, `branchId`, `payload` (`PostReceiptRequest`), `status` (`'PENDING' | 'SYNCING' | 'SYNCED' | 'FAILED'`), `createdAt` (ISO string), `retryCount` (number), `lastError` (`{ code: string; detail: string } | null`), `syncedReceipt` (`ReceiptResponse | null`).
- `DuesSnapshot`: `ownerKey` (`${userId}:${loanType}`), `rows` (`DueLoanRow[]`), `cachedAt` (ISO string).

## 7. Endpoints
N/A — No new backend endpoints. Sync posts to existing `POST /api/loans/{loanId}/receipts` (`collection.record`) and reads `GET /api/collection/dues` (`collection.view`), `GET /api/collection/summary` (`collection.view`), and `GET /api/lookups/PAYMENT_MODE` (`lookup.read`).

## 8. Service logic
N/A (Backend) — Existing `PostingService.postReceipt` (`backend/src/main/java/com/shreenidhi/microfin/ledger/posting/PostingService.java:93-190`) handles `requestId` deduplication (`findByLoanIdAndRequestId` → `handleReplay`), scope check, `CashLimitGuard`, journal posting, and audit.

Frontend queue & sync service (`frontend/src/features/ledger/collection/offline/`):
1. `offlineDb.ts`: thin IndexedDB wrapper (DB name `sn_offline_collection_v1`, object stores `receiptQueue` keyed by `id` with index `by_owner (userId, loanType)` (FIFO order by `createdAt` applied in memory), `duesCache` keyed by `ownerKey`, `modesCache` keyed by `ownerKey`).
2. `useOfflineQueue.ts`: React hook subscribing to queue state for `(userId, loanType)`, `navigator.onLine` (`online`/`offline` events), and exposing `enqueue`, `syncNow`, `retryItem`, `discardItem`, `clearSynced`.
3. `syncQueue.ts`: single-flight sequential FIFO processor over `PENDING` items for `(userId, loanType)`.

## 9. Screens
| Item | Detail |
|---|---|
| Screen | `frontend/src/features/ledger/collection/CollectionPage.tsx` (enhances `T-20` screen with `OfflineQueueBanner`, `OfflineQueueDrawer`, and queued badge on `DueLoanCard` / `DuesTab`) and `frontend/src/features/ledger/receipts/RecordReceiptForm.tsx` (offline fallback / queue action) |
| Route + required action | `/app/collection` (`collection.view`; queue actions gated by `collection.record`) |
| Menu entry | Existing `'collection-screen'` (`V25__T-20_collection_menu.sql`) |
| Replaces legacy screens | N/A (new capability) |

## 10. Edge cases
- **Duplicate tap / double sync:** Same `requestId` is reused on every retry; `PostingService.postReceipt` returns `replayed: true` without double-posting.
- **User switches workspace (`BUSINESS` ↔ `GROUP`) or logs in as another user on shared phone:** Queue and dues cache are scoped by `(userId, loanType)`; another user's pending items are never synced under the wrong user or workspace.
- **Cash-in-hand limit exceeded (`409 CASH_LIMIT_EXCEEDED`) or loan closed (`409 LOAN_NOT_OPEN`) during sync:** Item is marked `FAILED` with the server message; never dropped and never looped.
- **Session expired while offline (`401` on sync):** `PENDING` items remain in IndexedDB across re-login and sync once authenticated.
- **IndexedDB unavailable (e.g., restricted private mode):** Gracefully degrades to online-only mode with a non-blocking warning.

## 11. Tests
**Backend unit**
N/A — No backend changes (existing `PostingService` idempotency tests in `T-08` already cover `requestId` replay).

**Backend integration (Testcontainers)**
N/A — No new backend endpoints or migrations.

**Frontend unit (`frontend/src/features/ledger/collection/offline/*.test.ts`)**
| ID | Class/method | Given / When / Then |
|---|---|---|
| FE-U1 | `syncQueue.ts` | Given 2 `PENDING` items for `(userId=1, BUSINESS)` and 1 for `(userId=2, BUSINESS)` / When `syncQueue` runs for `(1, BUSINESS)` / Then only user 1's 2 items are posted in FIFO order and marked `SYNCED` |
| FE-U2 | `syncQueue.ts` | Given a `PENDING` item where server returns `409 CASH_LIMIT_EXCEEDED` / When `syncQueue` runs / Then item becomes `FAILED` with `lastError.code = 'CASH_LIMIT_EXCEEDED'` and next `PENDING` item still runs |
| FE-U3 | `syncQueue.ts` | Given a `PENDING` item where network fails (no HTTP status) / When `syncQueue` runs / Then item stays `PENDING` with `retryCount = 1` and sync stops |

**Playwright (`frontend/e2e/T-50-offline-collection-queue.spec.ts`)**
| ID | User | Steps | Expected |
|---|---|---|---|
| E2E-1 | Field agent (`collection.view`, `collection.record`) | Load `/app/collection` online (caches dues), switch browser context offline (`setOffline(true)`), open Collect on a due loan, submit receipt | Receipt is queued in IndexedDB, offline banner shows `1 pending`, `DueLoanCard` shows `Queued` chip, no uncaught console errors |
| E2E-2 | Field agent | Restore online (`setOffline(false)`) from E2E-1 | Queue auto-syncs `POST /api/loans/{id}/receipts` with `requestId`, banner updates to `0 pending` / `1 synced` with server `receiptNumber`, dues refresh |
| E2E-3 | Field agent | Queue offline, mock `409 CASH_LIMIT_EXCEEDED` on sync, go online, inspect `OfflineQueueDrawer`, discard item | Item shows `FAILED` with server detail; after confirm Discard, queue is empty |
| E2E-4 | View-only user (`collection.view`, no `collection.record`) | Load `/app/collection` and go offline | Offline banner shows cached dues notice, no Collect button and no queue-write controls |

**Manual** (only what can't be automated)
| ID | Steps | Expected |
|---|---|---|
| M1 | On Capacitor Android APK (`build:app`), open `/app/collection` online, enable Airplane Mode, collect 2 receipts, disable Airplane Mode | Both receipts sync sequentially with distinct receipt numbers and no duplicates |

## 12. Rollback
Code: revert the PR. DB: N/A (no migrations). Data impact: none on the server; client IndexedDB store `sn_offline_collection_v1` is ignored if the code is reverted.

## 13. Docs to update (docs-sync)
- [ ] `docs/base/screens.md` (note offline queue on `/app/collection`)
- [ ] `docs/KNOWN_GAPS.md` (close/update any offline collection gap if listed)

## 14. Assumptions
1. Receipts queued offline by a field agent without `collection.backdate` omit `receiptDate` (`null`), so when synced the next day they post with `receipt_date = AppTime.today(clock)` (sync date), while `createdAt` in the queue records when the agent collected it on the phone.
2. Field agents open `/app/collection` while online at least once (e.g. at the branch before field visits) so the Dues list and `PAYMENT_MODE` lookup are cached in IndexedDB.
3. No Service Worker is added in this ticket; Capacitor APK (`dist-app`) already bundles static assets locally.

## 15. Open questions
1. **Next-day sync `receipt_date`:** If an agent collects offline on Day 1 without `collection.backdate` and syncs on Day 2, should `PostingService` post it with `receipt_date = Day 2` (current rule, Assumption 1) or should `PostingService` accept an `offlineCollectedAt` / `receiptDate` up to 1–2 days back for offline-queued receipts without requiring `collection.backdate`?
2. **Web cold-start offline (PWA Service Worker):** Is Capacitor APK + already-open mobile web sufficient for `T-50`, or do we also want a `vite-plugin-pwa` Service Worker to cache the app shell for mobile browser cold-starts while offline?
