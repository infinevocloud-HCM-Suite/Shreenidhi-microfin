# T-50 Checklist

| item | spec line | code file:line | test file:line | done |
|---|---|---|---|---|
| Rule 1: Permission & workspace gating (`collection.record`, partitioned by `(userId, loanType)`) | spec.md:21 | `useOfflineQueue.ts:44-50`, `offlineDb.ts:62-75` | `syncQueue.test.ts:65-91` | yes |
| Rule 2: Dues & payment-mode snapshot cache in IndexedDB + offline banner | spec.md:22 | `DuesTab.tsx:212-279`, `CollectionPage.tsx:59-72` | `T-50-offline-collection-queue.spec.ts:217-240` | yes |
| Rule 3: Queueing receipt offline (stable UUID `requestId`, client validation, `receiptDate` null unless `collection.backdate`) | spec.md:23-27 | `RecordReceiptForm.tsx:148-248` | `T-50-offline-collection-queue.spec.ts:226-235` | yes |
| Rule 4: Queued item states (`PENDING`, `SYNCING`, `SYNCED`, `FAILED`) | spec.md:28-32 | `types.ts:6`, `syncQueue.ts:21-76` | `syncQueue.test.ts:93-155` | yes |
| Rule 5: Visual indicators (`OfflineQueueBanner`, `Queued` chip on `DueLoanCard` / `DuesTab`) | spec.md:33-35 | `OfflineQueueBanner.tsx:21-97`, `DueLoanCard.tsx:72-81`, `DuesTab.tsx:416-434` | `T-50-offline-collection-queue.spec.ts:237-238` | yes |
| Rule 6: FIFO sequential single-flight sync (`online` event, mount, manual; 2xx/5xx/401/4xx handling) | spec.md:36-43 | `syncQueue.ts:21-76`, `useOfflineQueue.ts:88-119` | `syncQueue.test.ts:65-155`, `T-50-offline-collection-queue.spec.ts:240-252` | yes |
| Rule 7: Manual queue actions in `OfflineQueueDrawer` (Retry, Discard with confirm, Clear synced) | spec.md:44-47 | `OfflineQueueDrawer.tsx:46-218` | `T-50-offline-collection-queue.spec.ts:285-293` | yes |
| Screen: `CollectionPage`, `DuesTab`, `DueLoanCard`, `CollectSheetDialog`, `RecordReceiptForm` | spec.md:83-87 | `CollectionPage.tsx`, `CollectSheetDialog.tsx` | `T-50-offline-collection-queue.spec.ts` | yes |
| FE-U1: `syncQueue` scopes by `(userId, loanType)` and posts FIFO | spec.md:101 | `syncQueue.ts:21-40` | `syncQueue.test.ts:65-91` | yes |
| FE-U2: `syncQueue` marks `409 CASH_LIMIT_EXCEEDED` as `FAILED` and continues | spec.md:102 | `syncQueue.ts:66-74` | `syncQueue.test.ts:93-124` | yes |
| FE-U3: `syncQueue` keeps `PENDING` on network error and stops pass | spec.md:103 | `syncQueue.ts:53-64` | `syncQueue.test.ts:126-155` | yes |
| E2E-1: Queue receipt offline on `/app/collection`, banner + `Queued` chip | spec.md:107 | `CollectionPage.tsx`, `CollectSheetDialog.tsx` | `T-50-offline-collection-queue.spec.ts:180-238` | yes |
| E2E-2: Auto-sync when back online, banner updates, dues refresh | spec.md:108 | `useOfflineQueue.ts:115-119` | `T-50-offline-collection-queue.spec.ts:240-254` | yes |
| E2E-3: `409 CASH_LIMIT_EXCEEDED` during sync → `FAILED` in drawer → Discard | spec.md:109 | `OfflineQueueDrawer.tsx:63-75` | `T-50-offline-collection-queue.spec.ts:257-295` | yes |
| E2E-4: View-only user (`collection.view`, no `collection.record`) offline | spec.md:110 | `CollectionPage.tsx:128-140` | `T-50-offline-collection-queue.spec.ts:297-311` | yes |
