# T-50 Checklist

| item | spec line | code file:line | test file:line | done |
|---|---|---|---|---|
| Rule 1: Permission & workspace gating (`collection.record`, partitioned by `(userId, loanType)`) | spec.md:21 | | | |
| Rule 2: Dues & payment-mode snapshot cache in IndexedDB + offline banner | spec.md:22 | | | |
| Rule 3: Queueing receipt offline (stable UUID `requestId`, client validation, `receiptDate` null unless `collection.backdate`) | spec.md:23-27 | | | |
| Rule 4: Queued item states (`PENDING`, `SYNCING`, `SYNCED`, `FAILED`) | spec.md:28-32 | | | |
| Rule 5: Visual indicators (`OfflineQueueBanner`, `Queued` chip on `DueLoanCard` / `DuesTab`) | spec.md:33-35 | | | |
| Rule 6: FIFO sequential single-flight sync (`online` event, mount, manual; 2xx/5xx/401/4xx handling) | spec.md:36-43 | | | |
| Rule 7: Manual queue actions in `OfflineQueueDrawer` (Retry, Discard with confirm, Clear synced) | spec.md:44-47 | | | |
| Screen: `CollectionPage`, `DuesTab`, `DueLoanCard`, `CollectSheetDialog`, `RecordReceiptForm` | spec.md:83-87 | | | |
| FE-U1: `syncQueue` scopes by `(userId, loanType)` and posts FIFO | spec.md:101 | | | |
| FE-U2: `syncQueue` marks `409 CASH_LIMIT_EXCEEDED` as `FAILED` and continues | spec.md:102 | | | |
| FE-U3: `syncQueue` keeps `PENDING` on network error and stops pass | spec.md:103 | | | |
| E2E-1: Queue receipt offline on `/app/collection`, banner + `Queued` chip | spec.md:107 | | | |
| E2E-2: Auto-sync when back online, banner updates, dues refresh | spec.md:108 | | | |
| E2E-3: `409 CASH_LIMIT_EXCEEDED` during sync → `FAILED` in drawer → Discard | spec.md:109 | | | |
| E2E-4: View-only user (`collection.view`, no `collection.record`) offline | spec.md:110 | | | |
