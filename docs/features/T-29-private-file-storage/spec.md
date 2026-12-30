# T-29 — Customer files in private storage; copy of legacy files

| Field | Value |
|---|---|
| Status | APPROVED — Part A MERGED (PR #103, 2026-12-24); Part B in owner review (PR #128, 2026-12-29, fixes 2026-12-30) |
| Phase | D. Migration and Azure (D5) — `docs/order-of-work.md` |
| Loan type | Both |
| Branch | `feature/T-29-private-file-storage` (Part A), `feature/T-29-part-b-files` (Part B) |
| PR | #103 (Part A), #128 (Part B) |
| Depends on | **Part A:** T-28 (code merged, PR #84), T-33, T-00 (MERGED). **Part B:** T-34, T-45, T-54 merged; group files also T-14 (all APPROVED or DRAFT, not merged). Decisions E2, N7, Q9 (DECIDED) |
| Approved by / date | Owner, 2026-12-23 |

## 1. Requirement

Two things, in two parts so the first can be built now:

- **Part A — private storage.** In production, uploaded customer files must be kept in the Azure storage account
  that T-28 created, not on the container's temporary disk, where they are lost at every restart
  (`docs/KNOWN_GAPS.md` row 5). Files stay private: a user opens a file only through the short-lived link the
  application gives them.
- **Part B — copy of legacy files.** Every customer, guarantor, shop, disbursement, member and nominee file of the
  legacy app is copied once into the new storage and linked to the migrated customer, application or member.

**Found in legacy:** files are not on the legacy server. They are at an outside service (Cloudinary), and the
database keeps a web link per file. The upload uses the default delivery type, so **anyone who has a link can open
the file without logging in**. Part B downloads each file through its link.

Used by: all users who upload or view files (Part A, no change on screen); the owner's session and a named person
at go-live (Part B). Out of scope: any new screen or endpoint, deleting the files at Cloudinary (owner action after
go-live, `KNOWN_GAPS`), the go-live run itself (`T-31a`).

## 2. Business rules

**Part A: private storage**

1. A new `BlobFileStore` implements the existing `FileStore` interface (`common.files.FileStore`). No caller
   changes: upload, compression, file tables, links and screens stay as they are.
2. Which store is used is a setting: `app.files.store` = `local` (default; development, tests, CI) or `blob`
   (production). Exactly one store is active. `LocalFileStore` becomes conditional on `local`.
3. The Blob store uses the storage account `stsndocsprod`, container `loan-docs` (T-28). It signs in with the
   application's managed identity `id-sn-app-prod`, which already has the role *Storage Blob Data Contributor*.
   **No storage key, connection string or SAS token exists anywhere** (`CLAUDE.md` rule 8).
4. Files stay private. The container has no public access. `viewLink` keeps today's behaviour: a signed link to
   the application (`/api/files/view`), valid for `app.files.view-ttl` (5 minutes), bound to the user it was
   issued to, guarded by the existing action `ACCOUNT_FILE_VIEW`. The application streams the file from Blob. No
   link to the storage account is ever given to a browser.
5. The blob name is the `FileStore` key as built today (category folder / date / random name). It never contains
   a customer name, phone, Aadhaar or the original file name.
6. `delete` removes the blob. File rows are never deleted by this ticket (they are only marked removed, T-33).
7. If `blob` is selected and the account or container cannot be reached at start-up, the application fails to
   start with a clear message (no silent fall-back to disk).
8. Production configuration (Bicep, Container App `ca-sn-api-prod`): `FILE_STORE_KIND=blob`,
   `FILE_STORE_BLOB_ENDPOINT` (`https` only), `FILE_STORE_BLOB_CONTAINER=loan-docs`, and `AZURE_CLIENT_ID` = the
   client id of `id-sn-app-prod` (not a secret; the Azure sign-in needs it to pick the user-assigned identity);
   `FILE_STORE_DIR` is removed. Any `FILE_STORE_KIND` other than `local` or `blob` stops start-up with a clear
   message. *(Amended at owner review 2026-12-24, PR #103.)*

**Part B: copy of legacy files**

9. Same ground rules as `T-45` §2 rules 1 to 10: tooling under the `migration` profile, no endpoint, no Flyway
   file, re-runnable, bad rows skipped and listed, no personal data in logs or reports.
10. One new runner step `06-files`, after `05-compare`. It runs per loan type (`--loan-type`, from T-14).
    *Owner review 2026-12-30: in `--step all` the runner executes `06-files` before `05-compare`, so the compare
    report (rule 19) sees the copied files; run on its own, `06-files` stays a step after the compare.*
11. For each legacy file row whose owner (customer, application, guarantor, member, nominee) was migrated: download
    the file through its legacy link, store it through `FileStore.put`, and insert the file row with
    `migrated_from` = legacy id. Size and SHA-256 come from the downloaded bytes. Files are stored as they are
    (no compression); `original_size_bytes` = `size_bytes`.
12. Where each legacy file goes:

    | Legacy table and type | New table | `applies_to` / `file_type` |
    |---|---|---|
    | `loan_files`: `BORROWER_PHOTO`, `AADHAR`, `PAN`, `ADDRESS_PROOF_FILE`, `SIGNATURE`, `BANK_STATEMENT`, `SIGNED_CHEQUES` | `sn_business.customer_file` | `PHOTO`, `AADHAAR`, `PAN`, `ADDRESS_PROOF`, `SIGNATURE`, `BANK_STATEMENT`, `CHEQUE` |
    | `loan_files`: `BUSINESS_PROOF_FILE` | `sn_business.customer_file` | `OTHER` (as T-34) |
    | `loan_files`: `GUARANTOR1_*`, `GUARANTOR2_*` | `sn_business.application_file` | `GUARANTOR` + that guarantor; `AADHAAR` / `SIGNATURE` |
    | `shop_verification_files`: `SHOP_FRONT_PHOTO`, `SHOP_INTERIOR_PHOTO` | `sn_business.application_file` | `SHOP`; `SHOP_FRONT` / `SHOP_INSIDE` |
    | `disbursement_files`: `APPLICATION_FILE`, `DISBURSEMENT_RECEIPT` | `sn_business.application_file` | `DISBURSEMENT`; `OTHER` (owner, §15 answer 4) |
    | `member_files`: `MEMBER_PHOTO`, `MEMBER_AADHAR`, `MEMBER_PAN`, `MEMBER_OTHER` | `sn_group.member_file` | `MEMBER`; `PHOTO`, `AADHAAR`, `PAN`, `OTHER` |
    | `nominee_files`: `NOMINEE_*` | `sn_group.member_file` | `NOMINEE` + the nominee; same types |

13. A customer with several applications has the same kind of file more than once. All are copied; the newest per
    type is active, older ones are stored as removed with the reason "older legacy file".
14. Group `loan_document` rows (legacy `loan_documents`) are copied here, after the member files, matched to the
    member's file by person and type (`T-54` §5). A document with no matching file is listed.
15. A file is skipped and listed, never replaced by a placeholder, when: the link is empty or does not answer; the
    download is empty; the type is not an image or PDF; it is larger than the upload limit; its owner was not
    migrated. The application or member itself stays migrated.
16. Downloads use plain HTTPS on the stored link. No Cloudinary account, key or API is used, and nothing is changed
    or deleted at Cloudinary.
17. `--mode trial` copies a sample of files (default 50 per loan type) and checks that every other link answers,
    without downloading it. `--mode full` copies all (owner, §15 answer 2).
18. In a local rehearsal, files go to the local store under the git-ignored work folder and are deleted when the
    rehearsal database is recreated. Legacy links are personal data: they never appear in logs, reports or
    `migration_diff` (only the coded key, e.g. `FILE-812`).
19. `05-compare` gets a file part: count per legacy table and type against the new tables; files skipped, by
    reason; total bytes copied. "Ready for go-live" (T-45 rule 22) then includes the file step.

## 3. Legacy behaviour (reference)

`J` = `be-main/src/main/java/sreenidhi/microfinanceSystem`, `G` = the same under `be-gl`.

| # | Rule as the legacy app does it | Legacy code (`file:line`) | Kept? |
|---|---|---|---|
| 1 | Files are uploaded to Cloudinary with only a folder option (default, public delivery); the link and public id are returned | `J/service/impl/CloudinaryServiceImpl.java:25-50` | No: private storage |
| 2 | Group files go to a `GroupLoans/…` folder the same way | `J/service/impl/CloudinaryServiceImpl.java:71-97` | No |
| 3 | A file row keeps type, name, link, public id, content type, upload time, and its application | `J/model/LoanFile.java:11-37` | Copied, without link and public id |
| 4 | Shop photos have their own table, linked to the visit and the application | `J/model/ShopVerificationFile.java:9-42` | Copied into `application_file` |
| 5 | Disbursement files have their own table with two types | `J/model/DisbursementFile.java:11-48`; `J/enumuration/DisbursementFileType.java:3-6` | Copied into `application_file` |
| 6 | One list of file types for applicant, guarantor, shop, member and nominee | `J/enumuration/FileType.java:3-28` | Mapped (rule 12) |
| 7 | Member and nominee files: one per person and type, replaced on update | `G/model/groupLoans/members/MemberFile.java:11-34`; `NomineeFile.java:11-34` | Copied |
| 8 | Upload details are printed to the server log | `J/service/impl/CloudinaryServiceImpl.java:32-45` | No |

## 4. Differs from legacy

| # | Legacy | New | Why (issue / decision) |
|---|---|---|---|
| 1 | Files at an outside service, open to anyone with the link | Private Azure storage; short-lived link through the application, per user | Review issue "customer files are public"; `architecture.md` |
| 2 | Applicant files belong to an application | Applicant files belong to the customer | T-33 |
| 3 | Three file tables on the business side | `customer_file` and `application_file` | T-34, T-54 |
| 4 | File replaced on update | Old file kept, marked removed | T-33 |
| 5 | File names and sizes in the server log | Not logged | `CLAUDE.md` rule 8 |

## 5. Database

**No Flyway file.** The file tables exist: `sn_business.customer_file` (T-33), `sn_business.application_file`
(T-34, `DISBURSEMENT` category from T-54), `sn_group.member_file`, `sn_group.loan_document` (T-54). All have
`storage_key` and `migrated_from`.

Action seeds: none. No new permission.

### Data from legacy

| Legacy table | New table | Check |
|---|---|---|
| `loan_files` | `sn_business.customer_file`, `application_file` | Count per type = legacy − listed |
| `shop_verification_files` | `sn_business.application_file` | Count per application |
| `disbursement_files` | `sn_business.application_file` | Count per application |
| `member_files`, `nominee_files` | `sn_group.member_file` | Count per member |
| `loan_documents` | `sn_group.loan_document` | Count per application; unmatched listed |

Not copied: the legacy link and public id.

## 6. Domain / DTOs

| Class / file | Package / path | New/Changed | Notes |
|---|---|---|---|
| `BlobFileStore` | `common.files` | New | Implements `FileStore`; active when `app.files.store=blob`; uses `LinkSignature` for `viewLink` like the local store |
| `LocalFileStore` | `common.files` | Changed | Active when `app.files.store=local` or not set |
| `FileStoreProperties` | `common.files` | Changed | `store`, `blob.endpoint`, `blob.container` |
| `application.yml` | `backend/src/main/resources` | Changed | `store: ${FILE_STORE_KIND:local}` and the two blob values from env |
| `pom.xml` | `backend` | Changed | Azure Storage Blob and Azure Identity client libraries |
| Container App env | `infra/azure/` (Bicep) | Changed | Rule 8: four values incl. `AZURE_CLIENT_ID` |
| `06-files` step; `05-compare` file part | `tools/migration/` | New / changed | Part B |
| `FileMigrationService` (business) and (group) | `business.migration`, `group.migration` | New | `@Profile("migration")`; download and `FileStore.put`; no import between the two packages |

## 7. Endpoints

N/A — no new or changed endpoint. `GET /api/files/view` (`ACCOUNT_FILE_VIEW`) is unchanged.

## 8. Service logic

**Part A.** `put`: build the key as today, upload the stream to the blob with its content type, return key, size,
content type and SHA-256. `get`: open the blob stream; an unknown key gives the same "not found" as the local
store. `size`, `exists`, `delete`: direct blob calls. `viewLink`: same signed application link as the local store.

**Part B (`06-files`).** For each legacy file row in id order: skip if `migrated_from` already exists; find the
new owner in `migration_id_map`; download with a time limit and a size limit, 4 at a time, 3 tries; check the
content type from the bytes; `FileStore.put`; insert the row in its own transaction. If the insert fails, the
stored file is deleted again. Then rule 13 (active / removed), rule 14 (group documents), then the counts.

## 9. Screens

N/A — no screen. Viewing and uploading work as before.

## 10. Edge cases

- `blob` selected, storage not reachable at start-up: application does not start (rule 7).
- Storage fails during an upload: the request fails with the existing upload error; no file row is written.
- File row exists but the blob is missing: the view link answers "not found", as the local store does.
- Same legacy file linked from two rows: copied twice (each row gets its own file).
- Step stopped halfway: the next run continues; files already copied are not downloaded again.
- Link answers with a web page instead of a file: content check fails, file skipped and listed.
- Part B run before its tables or owners exist: `02-preflight` stops with the list.

## 11. Tests

**Backend integration (Testcontainers)** — made-up files only

| ID | Case | Expected |
|---|---|---|
| I1 | `BlobFileStore` against a storage emulator container: put, get, size, exists, delete | Same results as the `LocalFileStore` tests |
| I2 | View link with the Blob store: valid, expired, other user | Opens; refused; refused |
| I3 | `app.files.store` not set / `local` / `blob` | Exactly one `FileStore` bean each time |
| I4 | `blob` with an unreachable endpoint | Start-up fails with the message of rule 7 |
| I5 | Customer upload through the existing endpoint with the Blob store | File row written; bytes readable through the link |
| I6 | `06-files` on the fixture (files served by a local test web server): applicant, guarantor, shop, disbursement, member, nominee | Rows in the right tables with type, size and SHA-256 |
| I7 | Two applications of one customer with the same file type | Newest active, older removed with reason |
| I8 | Dead link, empty file, wrong type, owner not migrated | Skipped and listed; owner stays migrated |
| I9 | Second run | No new download, no duplicate row |
| I10 | Search of logs, report and `migration_diff` for a legacy link or file name | None found |

The emulator's test credentials come from the Testcontainers module at run time; none is written in the repo.

**Playwright**: none new. The existing customer file tests (`frontend/e2e/T-33-*.spec.ts`) must stay green.

**Manual**

| ID | Steps | Expected |
|---|---|---|
| M1 | Production after deploy: upload a customer file, restart the container, open the file | File opens |
| M2 | Production: open the storage container's address in a browser | Refused |
| M3 | Local rehearsal, `--mode trial` then `--mode full` | No failed step; counts in the report |

## 12. Rollback

Part A: set `FILE_STORE_KIND=local` and redeploy, or revert the PR; files already in Blob stay there. Part B:
rehearsals are local and recreated; in production the rollback is the database backup of `T-31a`, and the copied
blobs are removed by their `migrated_from` rows before the backup is restored.

## 13. Docs to update (docs-sync)

- [x] `docs/architecture.md`: file storage (Blob in production, links through the application)
- [x] `docs/KNOWN_GAPS.md`: close row 5 (temporary disk); add "legacy files at Cloudinary stay public until the
      owner has them deleted after go-live"
- [ ] `docs/developer-setup.md`: `FILE_STORE_KIND` (done, Part A); how to run `06-files` (Part B)
- [x] `docs/features/T-28-azure-production/spec.md`: env table (`FILE_STORE_DIR` removed, four values added incl. `AZURE_CLIENT_ID`)
- [x] `docs/order-of-work.md`: T-29 Part B after T-45 Part B
- [x] `docs/base/database.md`, `api.md`, `screens.md`: no change

## 14. Assumptions

1. Part A can be reviewed and merged on its own, before Part B (as for T-45).
2. Nothing was uploaded in production before Part A, so no file has to be moved from the temporary disk.
3. Reading a file goes through the application; file sizes are small (photos, PDFs), so this is fast enough.
4. Legacy links still answer at go-live. If the Cloudinary account is closed first, Part B cannot run.
5. The legacy app stays switched off for uploads once the go-live copy starts (`T-31a`).
6. How the production run reaches the database and the storage account is decided in `T-31a`. Today the storage
   account accepts only the application's own network (T-28), so the copy must run inside Azure or with a
   temporary network rule (owner, §15 answer 1).
7. Real files downloaded in a rehearsal stay on the rehearsal machine and are deleted afterwards.

## 15. Open questions

The owner approved the drafted options on 2026-12-23:

| # | Question | Owner's answer |
|---|---|---|
| 1 | Where the production file copy runs | As a one-time job inside Azure; the storage account stays closed. `T-31a` sets it up |
| 2 | Rehearsal size | 50 files per loan type, the other links only checked; full copy once, at go-live |
| 3 | Several files of the same kind for one customer | All kept; newest active, older ones stored as removed |
| 4 | Disbursement files | Copied as type `OTHER` |

Still open, not part of this ticket: whether a follow-up task deletes the legacy files at Cloudinary after the
copy is confirmed. Until then they stay open to anyone with a link (`docs/KNOWN_GAPS.md`, §13).
