# Coin import guide

Canonical Coin reference, updated on **11 December 2026** on `fix/coin-folio-identity`
at `7e7d0796fe195e01b6e8999e05b8b0dec68d48d4` plus the uncommitted implementation.
The approved processor duplicate fix, uploaded-file history, whole-file undo and
reload are now implemented. Only `coin_upload_file_dtls` is added for history;
source outcomes live in its JSONB document, with no child-row or identity table.
See [file lifecycle and rollout](#file-history-undo-and-reload) and
[dated verification](project-understanding/VERIFICATION.md#coin-file-history-verification).
This is source/test evidence, not a claim that an application database was migrated.

This guide replaces the separate source schema, requirements, identity plan and
analysis-template files. Old October CLI/replay options are not current APIs.

Read [upload/HTTP behavior](#upload-execution-contract),
[source fields](#source-fields-and-schema), [fund identity](#account-and-fund-identity),
[regression cases](#identity-regression-matrix), [open work](#remaining-implementation-work)
and [retained decisions](#retained-decisions-and-completion-criteria).

## What exists

| Component | Current behavior |
|---|---|
| [CoinRecord](../trade-batch-parent/trade-batch-core/src/main/java/com/trading/coin/batch/model/inbound/CoinRecord.java) | Mutable inbound POJO for the 16 source fields; located in `trade-batch-core` |
| [CoinBatchConfiguration](../trade-batch-parent/trade-batch-core/src/main/java/com/trading/coin/batch/config/CoinBatchConfiguration.java) | JDBC Batch infrastructure, synchronous operator, `coin-transaction-upload-job` and `coin-transaction-upload-step`; step-scoped reader/processor; one transaction per file with bounded write batches of 100 |
| [CoinRecordFileItemReader](../trade-batch-parent/trade-batch-core/src/main/java/com/trading/coin/batch/reader/CoinRecordFileItemReader.java) | Uses the `inputFile` job parameter and a `FlatFileItemReader`; configured to skip one CSV header line |
| [CoinRecordFieldSetMapper](../trade-batch-parent/trade-batch-core/src/main/java/com/trading/coin/batch/reader/mapper/CoinRecordFieldSetMapper.java) | Maps all 16 fields; preserves text, requires strict `dd/MM/uuuu` dates and English `hh:mm a` times, parses exact decimals and leaves blank decimals null. Invalid/required fields produce safe binding errors. See [parsing rules](#field-mapping) |
| [CoinRecordProcessor](../trade-batch-parent/trade-batch-core/src/main/java/com/trading/coin/batch/processor/CoinRecordProcessor.java) | Filters `PROCESSING` records before lookups. For remaining records, uses owner-bound lookups; creates missing funds from brokerage facts; rejects missing accounts, mismatched account IDs and unresolved fund IDs; emits a transaction linked to the saved or existing fund. Rejects ambiguous account/fund identities and plan conflicts; filters exact active-order duplicates using a file-wide map/database finder and rejects changed details for the same account/order |
| [CoinRecordWriter](../trade-batch-parent/trade-batch-core/src/main/java/com/trading/coin/batch/writer/CoinRecordWriter.java) | Flattens every row output list into elements; `ClassifierCompositeItemWriter` delegates using `CoinRecordOutboundClassifier` and Spring `SubclassClassifier`. Null/unknown types fail; outputs are grouped by delegate |
| [Transaction writer](../trade-batch-parent/trade-batch-core/src/main/java/com/trading/coin/batch/writer/CoinRecordMutualFundTxnWriter.java) | Saves every transaction through the owner-bound `MutualFundTxnRepository` in the file transaction; sanitizes database failures before Batch logging/metadata |
| [Import session](../trade-batch-parent/trade-batch-core/src/main/java/com/trading/coin/batch/CoinImportSession.java) | Execution-local source outcomes and pending transaction references, finalized once at EOF |
| [File repository](../trade-repository/src/main/java/com/trading/repository/impl/JdbcCoinUploadRepository.java) | Durable generations, owner locks, JSONB history, guarded attempt bookkeeping and atomic undo |
| [History controller](../trade-rest/src/main/java/com/trading/controller/CoinUploadController.java) | Owned file/source-row/created-transaction pages and whole-file undo |
| [Fund writer](../trade-batch-parent/trade-batch-core/src/main/java/com/trading/coin/batch/writer/CoinRecordMutualFundWriter.java) | Still a print-only scaffold; the processor saves missing funds directly through the repository and emits only transactions |
| [CoinOrderHistoryBatchApplication](../trade-batch-parent/trade-batch-cli/src/main/java/com/trading/coin/CoinOrderHistoryBatchApplication.java) | Configuration/import annotations only; no `main` method or CLI parsing |
| [Upload controller](../trade-rest/src/main/java/com/trading/controller/MutualFundTxnController.java) | Authenticated multipart `file` calls the upload service with the session owner; returns 204 on successful business completion, including a committed file with later Batch bookkeeping failure |

## Upload execution contract

`POST /api/mutual-fund-txns/zerodha-upload` requires a session, CSRF and a non-empty
multipart `file`. [ZerodhaTransactionUploadService](../trade-rest/src/main/java/com/trading/upload/ZerodhaTransactionUploadService.java)
copies bytes to a uniquely named `.csv` file in `app.upload.zerodha-transactions-directory`.
It never uses the client filename as a path and enforces the configured size both
before copying and while streaming. Default limit is 10 MiB; supported configuration
is 1 byte–100 MiB. One upload per REST process can run at a time; competing requests
receive 409. Missing/empty input or an invalid filename is 400, oversized input 413,
and staging/launch/job failure 500 with sanitized HTTP diagnostics. Completed/running
filename conflicts and unsafe restart states return 409. Authentication/CSRF remain 401/403.

[CoinTransactionUploadJobService.runFile](../trade-batch-parent/trade-batch-core/src/main/java/com/trading/coin/service/CoinTransactionUploadJobService.java)
creates an isolated context with the host datasource and owner-bound broker, fund
and transaction repositories. It imports only Coin configuration, passes identifying
`filename`, `LOGGED_IN_USER` and the stable file-generation `uploadId`, plus non-identifying
`inputFile`, and waits for the job before closing the context. REST startup
still registers no Batch infrastructure or CLI runners. The V2 Batch schema and V21 file-history migration
must be installed separately; upload does not run migrations or close the host datasource.

The staged file is removed after success or failure; a deletion failure is logged.
A confirmed rolled-back file is retried by re-uploading with the same original
filename. Spring Batch creates another execution of that same job instance, using
the new non-identifying staged path. The job is restartable and the reader disables
saved-position recovery so the retry reads from record one. No retained-file restart
endpoint is exposed. Spring Batch rejects completed/abandoned instances, running
executions and UNKNOWN restart states; those launch conflicts return safe HTTP 409.
A 204 has no JSON body. The UI refreshes the new file-history API for the receipt.
Header-only files can complete with zero rows; strict header validation remains open.

The former `CoinImportRuntime`, `CoinImportService`, `CoinCommandLine`, managed-file
store, importer repository, options/result types and integration tests were removed.
Old `VALIDATE`, `DRY_RUN`, `IMPORT`, replay and restart instructions do not apply.

### CSV header

As requested on 1 December 2026, `CoinBatchConfiguration.coinRecordFileItemReader`
sets Spring Batch's `setLinesToSkip(1)`. Input files must include a first-line header;
data mapping begins on line 2, including on whole-file retries. Header names are
not validated or used to reorder columns. `CoinCsvReaderTest` covers LF/CRLF exports,
both data rows, retry from the first data row and malformed data reported at line 2.
Header validation, multiline records and zero-data-file policy remain separate work.

### CSV date and time

The confirmed export uses required day/month/year dates and English 12-hour
AM/PM times. Strict parsing, examples and decimal/text rules are defined once in
[field mapping](#field-mapping); the processor combines the parsed date and time.

### PROCESSING records

As requested on 1 December 2026, `CoinRecordProcessor.process` returns `null` for
records whose status is exactly `PROCESSING`, before broker/fund resolution or
transaction construction. `CoinFileImportTasklet` already handles this standard
processor filter result: read/filter counts increase, and no output reaches the
writer. Snapshots retain the ignored source status; CANCELLED_BY_USER is reserved
for file undo and rejected as CSV input. Other statuses retain their existing behavior. CSV parsing, including
the required date/time formats, still occurs before processor filtering.

A file containing only `PROCESSING` rows completes with zero writes. Completed
owner/filename protection still applies, so a later changed file under that same
name is rejected until file undo permits a new generation. Mixed-file tests verify 251 reads, 125 filters and 126 committed
transactions, including ignored rows with unknown masters and blank decimals.

## Filename job identity

The user selected original-filename job parameters for duplicate-file protection on
30 November 2026, extended with a durable upload generation on 11 December. The identity is:

`coin-transaction-upload-job + LOGGED_IN_USER + filename + uploadId`

The original filename is normalized to its basename using either `/` or `\` path
separators. Its case and other text are preserved. Missing/blank names, `.`/`..`,
control characters and basenames longer than 255 characters are rejected. Only the
server-generated staging path is used to access the filesystem. The two-argument
core `runFile(Path, owner)` remains available and uses that path's basename; REST
calls `runFile(Path, originalFilename, owner)` because its staging basename changes.

`inputFile` is non-identifying; UUID/timestamp parameters do not create new instances.
After successful completion, the same owner/filename returns 409 until whole-file undo, with no new
execution or portfolio writes, including when the supplied bytes have changed.
Other owners can use that filename independently. Failed executions retain their
history and retry within the same instance after a fresh upload. Cancellation permits
a new file generation and Batch instance with the same filename. These are
[Spring Batch job-instance semantics](https://docs.spring.io/spring-batch/reference/6.0/domain.html),
verified against the project's 6.0.3 dependency and real PostgreSQL tests.

**Limits:** renaming a file or using a different filename creates a different instance.
The 11 December implementation adds transaction deduplication and durable filename
reservations. It does not update a previously posted order when source details change:
that is a conflict, requiring review or file undo/reload. The REST semaphore remains
process-local; PostgreSQL owner locks serialize import/undo decisions across instances.
Earlier random-UUID executions without owner/filename metadata cannot be reconstructed.

## Missing funds, runtime routing and whole-file atomicity

On 2 December 2026, the user superseded missing-fund rejection: treat the brokerage
file as authoritative for new funds. Since the 7 December identity fix, when the
complete owner/account/ISIN/folio identity is absent and no incomplete legacy
folio makes that absence ambiguous,
`CoinRecordProcessor` saves a `MutualFund` with the matched broker account ID and
the source ISIN, scheme name, plan and folio number. It uses the repository's returned
ID for the transaction. Saving immediately allows subsequent rows to find the new
fund before a writer flush. Creation shares the file transaction, so a later failure
rolls back the fund and its transactions. Database creation failures are sanitized.
Existing funds are reused without overwriting their metadata.

The 30 November choices of **class-based Spring writer delegation** and
**whole-file atomicity** remain in effect. Explicit Java types are required for new
and modified code; the processor and its unit tests contain no `var` declarations.

[`CoinFileImportTasklet`](../trade-batch-parent/trade-batch-core/src/main/java/com/trading/coin/batch/tasklet/CoinFileImportTasklet.java)
consumes the file in a single `TaskletStep` invocation under `coinTransactionManager`.
It flushes at most 100 row-output lists per writer call without committing between
calls. Only EOF followed by successful writing permits the transaction to commit.
Read/mapping/processing errors, unknown output types, checked or runtime writer
exceptions, and a detected stop request propagate and roll back earlier writes.
The reader is registered as an `ItemStream` and both reader/processor retain their
step callbacks. No skip or retry policy converts a rejected row into success.

The transaction writer uses the same datasource through the owner-scoped repository
and participates in this transaction. Any additional database writers must do likewise.
Independent connections/commits, `REQUIRES_NEW`, asynchronous writes and external
effects are outside this guarantee. Tests cover both JDBC probe tables and actual
portfolio tables with the production writer and owner-scoped repositories. Failed
execution metadata remains available after business writes roll back. Batch counts
are processing diagnostics, not a substitute for a committed import receipt.
Longer files hold one database transaction for their full processing duration;
benchmark transaction duration/locks before production deployment.

The processor emits only linked transactions after applying the approved
[account and fund identity rules](#account-and-fund-identity). It checks the returned
ID/account/ISIN/folio, preserves metadata on reuse and sanitizes lookup/write failures.
Identity ambiguity fails the whole file. Coin imports serialize per owner across
processes; general uniqueness against manual/API writes and historical wrong-link
repair remain outside this feature.

[`CoinRecordOutboundClassifier`](../trade-batch-parent/trade-batch-core/src/main/java/com/trading/coin/batch/classifier/CoinRecordOutboundClassifier.java)
classifies each element, including subclasses, through Spring `SubclassClassifier`.
The composite groups elements by selected writer, retaining order within a group;
it does not promise the former manual interleaving between different writer types.
The fund route remains available, although this processor emits transactions only.
New parents are saved immediately by the processor before their transaction output.

## Persistence and retry verification

The [transaction writer](../trade-batch-parent/trade-batch-core/src/main/java/com/trading/coin/batch/writer/CoinRecordMutualFundTxnWriter.java)
saves through the launcher-supplied owner-bound repository, retains generated IDs
and sanitizes database failures. JDBC ownership checks and one file transaction
remain in place. The current feature adds active-order finders, V21 provenance and
file history; it does not change persistence technology.

The [11 December verification](project-understanding/VERIFICATION.md#coin-file-history-verification)
is the current regression record: older and buffered duplicates, changed-detail
conflicts, late failure after writer flushes, retry state reset, owner locks,
immutable creator ownership, file undo/reload and cancelled financial filtering.
Tests use synthetic CSVs and disposable PostgreSQL, including the real multipart
persistence path. Earlier missing-fund and duplicate-insert expectations are
historical evidence, not current acceptance rules. Reader-level raw parse-error
sanitization remains an open item.

## UI and packaging

As requested on 1 December, [CoinUploadForm](../trade-ui/src/components/CoinUploadForm.jsx)
keeps the selected filename and Import/Cancel actions, removing broker account,
export dates, CSV date format, posting policy and manual fund matches. It no longer
loads accounts/funds for upload. Those decisions belong to the Spring Batch job;
this UI change does not implement the remaining backend policies below.
[api.js](../trade-ui/src/api/api.js) sends only multipart `file` with CSRF.
The form accepts the empty 204 completion response, and
[MutualFundTransactions.imported](../trade-ui/src/components/MutualFundTransactions.jsx)
shows the filename and completion without reading a nonexistent receipt/counts.
Pending controls, errors, cancellation before import, and transaction/summary refresh
callbacks remain. Frontend mocked API and rendering tests verify this contract;
a complete browser upload through the real backend has not been exercised.
[CoinUploadHistory](../trade-ui/src/components/CoinUploadHistory.jsx) adds file
listing, source filters, created transactions and confirmed whole-file undo/reload;
its API/UI contract is maintained in [Contracts and UI](project-understanding/CONTRACTS_AND_UI.md#coin-file-history-and-undo).

The [batch parent](../trade-batch-parent/pom.xml) now contains core and CLI modules.
REST consumes the ordinary core JAR, and CLI is packaged separately. The obsolete
`coin` and `coin-library` classifiers have been removed. The Coin application scaffold
in CLI is not selected by `batch.job` and still lacks a main method. Its configuration
now defines a job; the REST path persists transactions, while the complete export
contract and standalone Coin entry point remain unfinished.
`app.upload.coin-import-directory` remains reserved and is not used by this bridge.

## Remaining implementation work

<a id="remaining-import-decisions"></a>
<a id="acceptance-evidence-still-required"></a>

| Area | Open decision / evidence still required |
|---|---|
| Provider order identity | Account/order duplicate/conflict handling is implemented. Provider-wide uniqueness and automatic source status transitions still need confirmed business rules. |
| Concurrent master creation | Coin imports serialize per owner; manual/API fund creation does not participate in that lock. A general database uniqueness/reconciliation policy remains separate work. |
| Header/record validation | Exact header names/order, BOM/multiline quoting and zero-data policy remain open. Accepted transaction decimal precision and order-ID validation are now enforced. |
| Posting and dates | Define allowed modes/statuses beyond exact PROCESSING filtering and the reserved cancellation literal. Required export date/time parsing is implemented. |
| Errors and operations | Structured source-row error responses and an automated recovery workflow remain separate work. Uncertain attempts are blocked for controlled reconciliation; no safe retry is inferred from age. |
| Rollout | V21 and the API/UI are implemented/tested. Application schema migration, deployment and legacy provenance reconciliation are not performed. |
| Browser coverage | Exercise the authenticated upload/history/undo/reload interaction against a deployed backend. Current coverage is PostgreSQL integration, UI/API rendering/server tests and build. |
| Capacity | Default 10 MiB ignored-row case is measured; arbitrary posted/provider-heavy files and the configurable 100 MiB ceiling remain unmeasured. |

Already covered: owner isolation, account/folio ambiguity, plan conflicts, missing
fund creation, whole-file rollback across writer batches, staging cleanup,
fresh-upload retry, completed-filename rejection, processor deduplication, JSON history,
file undo/reload, owner locks and cancellation-aware reads. See the
[identity regression matrix](#identity-regression-matrix) and dated verification;
these are synthetic/disposable-database results, not live imports.

<a id="existing-record-detection-plan"></a>

## Duplicate-detection decision history — 11 December 2026

The user selected processor-based detection against existing transactions, without
an additional identity table. The initial finder draft is superseded by
`MutualFundTxnRepository.findActiveByAccountAndOrderId`, the per-execution accepted
map and `CoinTransactionMatch`. The processor detects both stored transactions and
same-file rows that have not yet reached the writer; the writer persists accepted
outputs and supplies generated IDs.

The later approved file-history feature adds only `coin_upload_file_dtls`, with
JSONB source outcomes and transaction provenance. It retains whole-file cancellation,
with no history-row table or row-level cancellation action. The implemented rules
are documented once in [file lifecycle](#file-history-undo-and-reload); the
[learning log](project-understanding/LEARNING_LOG.md) preserves dated decisions
and the earlier analysis-only scope.

<a id="file-history-undo-and-reload"></a>

## File history, undo and reload — 11 December 2026

**Implemented after the user's explicit approval to start code changes.**
[Migration V21](../trade-repository/src/main/resources/db/migration/V21__coin_upload_file_history.sql)
creates only `coin_upload_file_dtls` and adds `mutual_fund_txn.source_upload_id`.
The [schema](project-understanding/DATA_MODEL.md#coin-upload-history-schema)
and [HTTP/UI contract](project-understanding/CONTRACTS_AND_UI.md#coin-file-history-and-undo)
describe the final fields/routes. No application database has been changed.

### Existing-record detection in the processor

[CoinRecordProcessor.process](../trade-batch-parent/trade-batch-core/src/main/java/com/trading/coin/batch/processor/CoinRecordProcessor.java)
keeps decisions in the processor, with a fresh map for each execution. Its key is
the resolved owned broker-account ID plus the exact exchange order ID. The map
retains the first accepted transaction across writer flushes. A duplicate points to
that transaction object, so the writer's generated ID is available at finalization.
For older transactions, `MutualFundTxnRepository.findActiveByAccountAndOrderId`
selects candidates across the account's funds, excluding `CANCELLED_BY_USER`.

[CoinTransactionMatch](../trade-batch-parent/trade-batch-core/src/main/java/com/trading/coin/batch/processor/CoinTransactionMatch.java)
compares fund, date/time, transaction type, amount, units, NAV, status, settlement ID,
order ID, remarks and tag. Numeric comparison ignores decimal scale; text/nulls are
exact. Reject nonrepresentable amount(18,2), units/NAV(21,6) before database rounding.
Blank, padded or `N/A` accepted-row order IDs are rejected. Same identity with any
changed detail fails the whole file; exact duplicates return `null` with a retained
`DUPLICATE_SKIPPED` outcome. Multiple identical old candidates are skipped with the
lowest transaction ID as the audit reference; conflicting old candidates fail.
Historical duplicates are not repaired. Account/order uniqueness is a conservative
application rule, not a new provider-verified guarantee.

Exact `PROCESSING` rows retain `IGNORED_PROCESSING` snapshots before any parent
lookup, with no transaction. CSV/manual input cannot assign `CANCELLED_BY_USER`.
Required date/time parsing remains before processing. Other existing source-status
eligibility rules are unchanged.

### One file transaction and durable history

1. The launcher hashes staged bytes and reserves an owned normalized filename in a
   short transaction. The partial unique index admits one noncancelled generation.
   Confirmed failed retries reuse `uploadId`, increment `attempt_number`, replace
   the latest content hash and read from row one. A cancelled file gets a new ID
   and `previous_upload_id`, preserving its old row document and transactions.
2. Owner, filename and upload ID identify the Batch instance; the staging path does
   not. The isolated context supplies one
   [CoinImportSession](../trade-batch-parent/trade-batch-core/src/main/java/com/trading/coin/batch/CoinImportSession.java).
   Before processing, the tasklet takes a PostgreSQL transaction advisory lock for
   `coin-upload-owner:<owner>` and claims the reserved attempt. Admission/import/undo
   use the same lock; competing work fails promptly, including across service instances.
3. The processor numbers data rows from 1 and captures all 16 mapped source fields.
   Source IDs and decimals are strings. New transaction outputs carry immutable
   file provenance; the writer adds candle links, saves and retains generated IDs.
4. At EOF, the session resolves transaction references and calls
   [JdbcCoinUploadRepository.complete](../trade-repository/src/main/java/com/trading/repository/impl/JdbcCoinUploadRepository.java).
   It validates ordinals, outcomes/counts, duplicate origin, transaction ownership,
   active references and creator-file provenance. It writes the versioned JSONB
   document/counts and `COMPLETED` once, inside the financial transaction.
5. Any read/process/write/finalization failure rolls back funds, financial writes
   and final history. Reserved headers survive. After a confirmed rollback, guarded
   bookkeeping records `FAILED` and Batch diagnostics; uncertain outcomes become
   `RECOVERY_REQUIRED`. No complete row document is kept for failed files.

`attempt_number` is a compare-and-set token: a late result cannot overwrite a later
retry. Final attempt bookkeeping uses a conditional file-row update with a five-second
lock timeout; it never changes financial data or a committed `COMPLETED` state.
Business completion wins over later Batch/HTTP failure. The file transaction's
`RUNNING` update is not committed separately: concurrent readers may see `RESERVED`
until completion. A crashed reservation stays blocked; elapsed time alone does not
make a retry safe.

### Whole-file undo and active financial reads

Undo takes the owner lock and upload row lock, requires `COMPLETED`, verifies the
count/ownership of created transactions, and stamps all transactions with that
`source_upload_id` plus the file as `CANCELLED_BY_USER` atomically. A repeated undo
returns the same file/cancellation timestamp. Zero-posting files are also undoable.
There is no row cancellation endpoint or source-entry cancellation field. The JSON,
original source status and original counts do not change.

If A posts X and B skips X but posts Y, undoing B cancels only Y. B's duplicate
reference still belongs to A; undoing A later cancels X without promoting B's skipped
row. The row-history API reports the referenced transaction's current status.
Reload is a new accepted generation, not resurrection of old rows.

Both JDBC transaction implementations exclude `CANCELLED_BY_USER` from normal
lists, ID reads, counts, summaries and fund totals; null statuses remain active.
`JdbcAnalyticsRepository` and frontend `normalizedTransactions` exclude cancelled
cash flows. Left joins preserve funds with zero active transactions. Explicit file
transaction history includes cancelled rows. Imported PUT/DELETE return 409 even
after cancellation; manual DTOs cannot assign provenance. Shared funds/accounts,
candles and saved valuation snapshots are retained. Undo changes transaction
contribution, not real broker orders or independently recorded valuations.

### File states and recovery boundary

| State | Behavior |
|---|---|
| `RESERVED` / `RUNNING` | Competing same-file work is blocked. Do not infer process death from age. |
| `COMPLETED` | Details and whole-file undo available; same-filename replay blocked. |
| `FAILED` | Confirmed rollback; retry same file generation with a new attempt token. |
| `CANCELLED_BY_USER` | Immutable source history remains; a new generation may use the same filename. |
| `RECOVERY_REQUIRED` | No automatic retry/undo. Reconcile execution and financial state first. |
| `LEGACY` | Completed old Batch filename retained as a reservation; no reconstructed rows or undo. |

There is no automatic recovery endpoint. For an uncertain/crashed attempt, first
stop all possible executors and inspect Batch executions, the upload state, the
transaction count/provenance and final JSON in a controlled operational review.
A valid committed file remains completed. Only after proving rollback and checking
Batch restartability may an operator conditionally move the current attempt to
`FAILED`. Never delete Batch history, infer provenance from dates/amounts, or reset
an uncertain attempt merely to bypass replay protection.

### Rollout and verification limits

V21 must be applied explicitly while old Coin writers are stopped, before starting
the updated application. It imports available old completed owner/filename metadata
as `LEGACY`, and active/uncertain metadata as `RECOVERY_REQUIRED`. Confirmed old
failed/stopped attempts can load afresh. Unknown owners or old executions without
filename/owner parameters cannot be assigned invented history. Existing transactions
stay `source_upload_id = NULL`. Preserve applied V1–V20 checksums and Batch tables.
Review existing uses of the reserved cancellation status before enabling new filters.
No automatic migration/startup setting was changed.

The single JSONB design retains a whole file in execution memory. The default-limit
synthetic check and paged-query measurements are recorded in
[Verification](project-understanding/VERIFICATION.md#coin-file-history-verification).
They do not establish capacity for every source shape or the configurable 100 MiB
ceiling. Full live-browser interaction, production deployment, live-schema adoption
and historical reconciliation were not performed. Strict CSV header validation,
provider status transitions and manual/API fund-creation races remain separate work.

## Schema and verification

The [migration ledger](project-understanding/DATA_MODEL.md#migration-ledger) owns
schema history. V14/V15 describe the retired importer; V16 removes its empty unused
Coin/order/chat tables with guards. Applied migration files remain immutable.
The current importer uses V21's single `coin_upload_file_dtls` table and transaction
provenance, with no reuse of the retired row/identity tables. See the
[current schema](project-understanding/DATA_MODEL.md#coin-upload-history-schema)
and [deployment prerequisites](../DEPLOYMENT_ARCHITECTURE.md#coin-file-history-rollout).

The [verification log](project-understanding/VERIFICATION.md#coin-file-history-verification)
records executed backend/UI checks and capacity measurements. A live browser flow,
application migration/deployment, full header policy and provider-status automation
remain unverified or unimplemented as listed in [open work](#remaining-implementation-work).

## Optional market candle link — 4 December 2026

Each nonfiltered transaction can receive both SENSEX and Nifty 50 daily candle
IDs for its exact trade date. The writer caches each date's results, including
NULLs, within the file; retries create a fresh writer and retry lookups. Each
benchmark is resolved independently, so an unavailable one leaves only its own
reference NULL. Candle writes commit independently and can remain after financial
rollback. Fund/transaction failures still roll back the whole file. Requires
V17–V20; this import performs no historical backfill. See
[dual-reference verification](project-understanding/VERIFICATION.md#dual-benchmark-references--4-december-2026).

## Source fields and schema

All 16 source fields are mapped by the current importer. This section owns their
positional/type contract; account/folio validation is defined below and migration
operations remain in the data-model guide.

### Field mapping

[CoinRecord](../trade-batch-parent/trade-batch-core/src/main/java/com/trading/coin/batch/model/inbound/CoinRecord.java)
contains these fields. The configured tokenizer uses camelCase property names in
this positional order; [CoinRecordFieldSetMapper](../trade-batch-parent/trade-batch-core/src/main/java/com/trading/coin/batch/reader/mapper/CoinRecordFieldSetMapper.java)
maps all 16 fields as of 30 November 2026 (`ffe4653` plus uncommitted mapper changes).
Text is preserved exactly, including whitespace, leading zeros, `N/A` and JSON-shaped
tags. On 1 December 2026 the user confirmed required day/month/year trade dates and
12-hour order times with AM/PM. Typed values permit surrounding whitespace: Java
formatters use strict `dd/MM/uuuu` and `hh:mm a` with English AM/PM. `01/12/2026`
and `03:55 PM` combine to `2026-12-01T15:55`; midnight/noon are handled correctly.
Blank/null dates or times are rejected as required. Decimals use exact `BigDecimal`
parsing without rounding; blank decimals remain `null`. Malformed values produce
field-specific `BindException` errors without source values. ISO dates, 24-hour
times, seconds, timestamps, offsets and grouped decimals are rejected. This
supersedes the 30 November ISO-only mapper behavior. The configured Coin reader
skips one CSV header line; header names/order and other business validation remain
separate work. Parsing preserves raw IDs, but the processor rejects blank,
`N/A` or padded source identities after filtering exact `PROCESSING` records.

| CSV field | Java type | Destination / validation boundary |
|---|---|---|
| `client_id` | String | Broker `accountId`; owner comes from trusted context |
| `isin` | String | Fund `isin`; owner/account/ISIN/folio matching is explicit |
| `scheme_name` | String | Fund `mutualFundName` |
| `plan` | String | Fund `plan` |
| `transaction_mode` | String | Transaction `BUY`/`SELL`; validate source mapping |
| `settlement_id` | String | Transaction `settlementId` |
| `trade_date` | LocalDate | Required `dd/MM/uuuu`; combines with `orderedAt` for `txnDate` |
| `ordered_at` | LocalTime | Required English `hh:mm a`; time component of `txnDate` |
| `folio_number` | String | Fund `folioNumber` |
| `amount` | BigDecimal | Transaction amount |
| `units` | BigDecimal | Transaction units |
| `nav` | BigDecimal | Transaction average price |
| `status` | String | Exact `PROCESSING` is retained as ignored history; `CANCELLED_BY_USER` is reserved and rejected as input. Other statuses are preserved, with broader posting policy unresolved |
| `exchange_order_id` | String | Exact order identity within resolved owned account; active duplicate/conflict detection in the processor |
| `remarks` | String | Transaction remarks |
| `tag` | String | Transaction tag; preserve text rather than assuming parsed JSON |

### Schema evolution

- V9 added `mutual_fund_order`, fund ISIN/plan and six-place transaction units/NAV.
- V10 moved folio to the fund, rejecting conflicting source folios.
- V11 moved status, exchange ID, remarks, tag and settlement ID to linked
  transactions. Unlinked metadata/conflicting values reject migration; it does
  not invent transactions.
- V12 enforces exact broker/account/owner uniqueness; NULL owners remain distinct.
- V13 permits arbitrary nullable ISIN text, including `N/A`.
- V14 introduced Coin audit/identity/row/period tables. V15 preserves identity
  snapshots and file counters, then drops the three row/period tracking tables.

V15 retained the order table, `coin_import_file` and `coin_order_identity`; V16
subsequently defined their guarded retirement when empty. The Java order model/repositories and Coin import repository were
removed. No order HTTP API or old order-import lifecycle remains. V21 implements
the current transaction-import file lifecycle with one history table and provenance.

[Data model](project-understanding/DATA_MODEL.md) owns column types, constraints
and snapshot provenance; [migration guidance](project-understanding/DATA_MODEL.md#migration-operations)
owns upgrade rules. Amounts use numeric(18,2), units/NAV numeric(21,6); string IDs
must not be coerced to numbers. `CANCELLED_BY_USER` is excluded from active portfolio
totals; other status text retains its existing behavior. [Retained decisions](#retained-decisions-and-completion-criteria)
list the remaining policy and verification work.

## Account and fund identity

Approved and implemented on 7 December 2026; the original plan is consolidated here.

### Account selection

Use the authenticated/job owner, then compare the CSV `client_id` to owned
accounts' `account_id`:

| Number of matches | Action |
|---|---|
| 0 | Fail with an account-not-found error; do not create an account. |
| 1 | Use that account's database ID for all fund lookups and creation. |
| More than 1 | Fail with an ambiguous-account error. Do not select the first or guess from a broker-name label. |

The CSV has no broker-name field. Supporting automatic selection among multiple
brokers sharing a client ID would need a separately agreed broker-identification rule.

### Fund selection

The approved fund identity is:

```text
owner enforced through broker account
    + broker_account_id
    + isin
    + folio_number
```

Treat IDs as strings. Preserve leading zeros, punctuation and case. Do not use
scheme name, transaction date, amount or `exchange_order_id` to choose a fund.

| Situation within the matched account and ISIN | Action |
|---|---|
| Exactly one fund has the source folio | Reuse its persistent ID, after checking plan consistency. |
| Two or more funds have the source folio | Fail as ambiguous; never choose lowest/latest ID or use plan to hide duplicate identities. |
| No exact folio match; existing candidates have different known folios | Create a new fund for the source folio from the CSV facts. |
| No candidate exists in this account | Create a new fund here, even if another account/owner holds the same ISIN. |
| No exact match; an existing same-account/ISIN candidate has an unknown folio | Fail for reconciliation rather than guess or create a possible duplicate of that incomplete record. |

A single complete exact match can be reused even if a separate incomplete record
exists; no automatic metadata merge or reassignment is performed.

**Plan consistency:** `plan` is a consistency check, not an alternative identity.
If both CSV and matched fund contain a nonblank plan and they differ, fail the
file. If either plan is missing, retain the uniquely matched fund without modifying
its metadata. Different display/scheme names alone do not change the match.

**Incomplete source identifiers:** After the existing `PROCESSING` filter, require
usable `client_id`, ISIN and folio. Reject null/blank
identifiers, the known placeholder `N/A`, and padded identifiers requiring cleanup.
Do not convert numbers, strip leading zeros, silently normalize values or fall
back to ISIN-only matching. Keep the general database schema permissive for legacy
and manual records; this is Coin validation, not a global schema restriction.
[V13](../trade-repository/src/main/resources/db/migration/V13__relax_mutual_fund_isin_length.sql)
still allows optional identifiers such as `N/A`; the approved stricter import policy
does not alter that schema. A different safe fallback needs its own defined identity.

## Identity resolution implementation

### Repository change

The additive method in [MutualFundRepository](../trade-repository/src/main/java/com/trading/repository/MutualFundRepository.java) is:

```java
List<MutualFund> findByBrokerAccountIdAndIsin(Long brokerAccountId, String isin);
```

This method returns every candidate, including folio and plan, without `LIMIT 1`
or `Optional<MutualFund>`, so duplicate/incomplete candidates remain visible. Querying candidates also lets the processor distinguish a new folio
from unresolved legacy metadata.

Both implementations use bound parameters and explicit SQL:

- `OwnedFundRepository`: constrain broker account and ISIN and retain the existing
  owner predicate. Supplying another owner's account must return no candidates.
- `MutualFundRepositoryImpl`: constrain account and ISIN under its existing global
  repository contract. It must not be substituted for the owned Coin repository.

`findByIsin` remains for other callers; Coin no longer uses it.
No new library, module, dependency direction or persistence technology is needed.

### Processor change

`CoinRecordProcessor` orchestrates these steps with private helpers for
account and fund resolution:

1. Preserve the literal `PROCESSING` filter before validation or master lookups.
2. Validate source identity fields using the approved missing/placeholder policy.
3. Require exactly one owned account matching `client_id`.
4. Fetch owner/account/ISIN candidates through the new repository method.
5. Compare folios explicitly and apply the cardinality/plan rules above.
6. Reuse the exact fund or invoke the existing `createFund` for a genuinely absent
   identity. Preserve scheme name, plan and folio from the source for new funds.
7. Check the returned fund's account, ISIN, folio and persistent ID before linking
   the transaction. Never overwrite another fund's folio to make it fit.

SQL remains in `trade-repository`; no controller SQL or per-row REST lookup is added.
Do not introduce an ISIN-only cache. If caching is later justified, its key must
contain the complete account/ISIN/folio identity and preserve ambiguity checks.

### Atomicity and errors

Preserve [CoinFileImportTasklet](../trade-batch-parent/trade-batch-core/src/main/java/com/trading/coin/batch/tasklet/CoinFileImportTasklet.java)'s
whole-file transaction. An ambiguity/conflict discovered after earlier writer
flushes must roll back the file's new funds and transactions. Continue creating a
new fund immediately so subsequent rows can reuse it within the same transaction.

Use safe error codes/messages, for example `AMBIGUOUS_ACCOUNT`, `AMBIGUOUS_FUND`,
`INCOMPLETE_FUND_IDENTITY` and `FUND_PLAN_CONFLICT`. Do not include CSV rows, account
identifiers or folios in exception messages or persisted Batch failure chains.
Preserve existing upload HTTP status/body behavior in this focused fix; structured
row-level error reporting is separate work.

## Identity fix source map

| File or area | Implemented change |
|---|---|
| [MutualFundRepository.java](../trade-repository/src/main/java/com/trading/repository/MutualFundRepository.java) | Add account/ISIN candidate lookup; retain old method. |
| [OwnedFundRepository.java](../trade-repository/src/main/java/com/trading/repository/impl/OwnedFundRepository.java) | Implement lookup with owner/account predicates. |
| [MutualFundRepositoryImpl.java](../trade-repository/src/main/java/com/trading/repository/impl/MutualFundRepositoryImpl.java) | Implement the same method for interface compatibility. |
| [CoinRecordProcessor.java](../trade-batch-parent/trade-batch-core/src/main/java/com/trading/coin/batch/processor/CoinRecordProcessor.java) | Enforce unambiguous account, explicit folio and plan consistency. |
| [CoinRecordProcessorTest.java](../trade-batch-parent/trade-batch-core/src/test/java/com/trading/coin/CoinRecordProcessorTest.java) | Add matching/error cases; populate realistic ISIN/folio/plan in mocked funds. Fixtures include account, ISIN, folio, plan and fund IDs. |
| [CoinFileAtomicityIntegrationTest.java](../trade-batch-parent/trade-batch-core/src/test/java/com/trading/coin/CoinFileAtomicityIntegrationTest.java), [PostgresCoinAtomicityIntegrationTest.java](../trade-rest/src/test/java/com/trading/upload/PostgresCoinAtomicityIntegrationTest.java) | Update lookup stubs and retain late-failure rollback checks. |
| [PostgresCoinPersistenceIntegrationTest.java](../trade-rest/src/test/java/com/trading/upload/PostgresCoinPersistenceIntegrationTest.java) | Add real multipart/persistence regression cases and helpers for multiple funds under one account. |
| [PostgresBenchmarkLinkingTest.java](../trade-rest/src/test/java/com/trading/repository/market/PostgresBenchmarkLinkingTest.java) | Populate the existing fixture's source folio/plan; preserve dual-benchmark assertions. |
| [SessionAndOwnershipTest.java](../trade-rest/src/test/java/com/trading/security/SessionAndOwnershipTest.java) and its PostgreSQL subclass | Test owner restrictions on the new repository method. Preserve existing `findByIsin` compatibility assertions. |
| Coin runbook and project handoff | Document approved rules, validation limits and actual verification results. |

Module structure remains `trade-model` → `trade-repository` → `trade-batch-core`;
REST consumes core and hosts the existing PostgreSQL integration tests. No runtime
change was needed in `trade-model`, REST controllers, CLI, MCP, UI or coverage POMs.
Use explicit Java types and constructor injection; no Java `var`.

## Identity regression matrix

| Case | Expected result |
|---|---|
| Same account/ISIN, folios A and B; B row arrives after A was created | Transaction links to B; A and its totals remain unchanged. |
| Same ISIN/folio in two accounts of one owner; second-account row | Correct second-account fund selected; no false account mismatch. |
| Same client ID/ISIN/folio across two owners | Only the authenticated owner's records can be selected or modified. |
| Same client ID appears in multiple owned broker records | Entire file fails as ambiguous before fund writes. |
| Two stored funds have the exact account/ISIN/folio | Fail; do not select one or create a third. |
| Existing ISIN in folio A; complete row for genuinely new folio B | Create B once and link its transactions; retain A. |
| Missing identity repeated across 251 rows / writer flushes | One new fund for that full identity within the file. |
| Same account/ISIN, two new folios in one file | Create two funds; each row links to its own folio. |
| Missing/blank/`N/A`/padded identity values | Follow approved validation policy; no broad lookup or silent fallback. |
| Folio `000123` versus `123` | Remain distinct string identities. |
| No exact match and existing same-account/ISIN fund lacks folio | Fail for reconciliation; no guessed assignment. |
| Exact match plus unrelated incomplete candidate | Reuse the one complete match; leave incomplete metadata unchanged. |
| Conflicting nonblank plans on an exact identity | Fail and roll back; do not create a duplicate to avoid the conflict. |
| Source/stored plan missing on one unique exact identity | Reuse without overwriting metadata. |
| Ambiguity or conflict at row 151 after earlier inserts | Roll back all financial writes from that file; retain prior data. |
| Failed file retried after the ambiguity is resolved | Read from row one and select the correct identity without remnants. |
| `PROCESSING` row with unknown/blank identity | Continue filtering before master lookup/identity validation. |

Retain current source-field fidelity, owner isolation, missing-fund creation,
filename replay protection and nullable dual-benchmark behavior tests. Count and
inspect persisted fund/transaction IDs; a Batch `COMPLETED` status alone is insufficient.

Run the focused identity/atomicity/ownership suite from the reactor root:

```bash
mvn -o -Pdev -pl trade-rest -am test \
  -Dtest=CoinRecordProcessorTest,CoinFileAtomicityIntegrationTest,PostgresCoinAtomicityIntegrationTest,PostgresCoinPersistenceIntegrationTest,SessionAndOwnershipTest,PostgresSessionAndOwnershipTest \
  -Dsurefire.failIfNoSpecifiedTests=false
```

Then use `mvn -o -Pdev clean verify` for the full reactor. Offline mode requires
cached dependencies; PostgreSQL tests use disposable containers. Dated results
remain in the [verification record](project-understanding/VERIFICATION.md#coin-account-and-folio-identity-fix--7-december-2026).

## Identity limits and historical repair

The initial 7 December account/ISIN/folio matching fix required no migration.
The 11 December file lifecycle requires V21 and supplies owner advisory locks for
Coin admission/import/undo, including separate processes. Manual/API master creation
does not participate in that lock, so general uniqueness still requires its own
review of existing duplicates, nullable identifiers and CRUD compatibility.
Current transaction deduplication is documented in the processor rules above;
no historical duplicate or wrong-link repair is implied.

Previously mislinked transactions are not repaired by changing the lookup. Their
intended folio cannot reliably be inferred from the currently linked fund, and
[upload staging](../trade-rest/src/main/java/com/trading/upload/ZerodhaTransactionUploadService.java)
deletes the CSV after processing. Any historical audit/repair needs authoritative
source exports, a reviewable mapping and separate authorization. Do not automatically
move transactions, rename folios, delete funds or change balances as part of this fix.

## Retained decisions and completion criteria

### Retained decisions

These are dated milestones. Later decisions supersede the earlier analysis-only
scope and table names; current behavior is described in the lifecycle section.

| Date | Decision and present implication |
|---|---|
| 8 October | User requested a Coin CSV batch job, validation of all input records, component tests and PROCESSING-to-COMPLETE upserts. The original implementation was removed; replacement CSV imports now work, while lifecycle upserts remain undelivered. |
| 8 October, superseded 13 October | User/fund period tracking was first requested, then removal of `coin_import_file_fund`, `coin_import_period` and `coin_import_row` was requested. V15 encodes their removal. Do not restore overlap reservations as an assumed requirement. |
| 9 October; updated 1 December | User requested integration with `/api/mutual-fund-txns/zerodha-upload`. File-to-job wiring and file-only UI now agree on an empty 204 completion response; upload options and manual fund matching are removed. |
| 30 November, creation rule superseded 2 December | Initially reject missing funds; classify individual outbound elements by runtime class with Spring `SubclassClassifier` and `ClassifierCompositeItemWriter`; process each file in one transaction. Only the missing-fund rejection was superseded; routing and atomicity remain. |
| 30 November, filename follow-up | Use the original filename as an identifying job parameter, scoped by owner. Remove random identity; keep the staged path non-identifying. Completed filenames are rejected; failed uploads can restart from the beginning with a new staged file. Transaction lifecycle/overlap handling remains separate. |
| 13 October | User requested a POJO for the 16 fields. The current `CoinRecord` lives under the batch inbound-model package. |
| 1 December | Skip one CSV header line. Trade date is required `DD/MM/YYYY`; order time is required `hh:mm AM/PM`. The reader/mapper now implement these confirmed export formats. |
| 1 December | Ignore records with status `PROCESSING`. The processor filters them before master lookup or transaction output; this supersedes storing pending records for the earlier PROCESSING-to-COMPLETE upsert design. Other status/lifecycle policy remains open. |
| 2 December | Treat CSV facts as authoritative for genuinely missing funds; save and reuse their IDs in the file transaction. |
| 7 December | Require one owned account and explicit account/ISIN/folio identity; reject ambiguity, incomplete source IDs and conflicting plans. Preserve missing-fund creation. |
| 11 December, analysis | User selected existing-transaction finders and then required duplicate/conflict decisions in the processor, with a per-file accepted map. No separate identity table. The implementation-approved design supersedes the early finder draft. |
| 11 December, file lifecycle | User requested loaded-file history, ignored PROCESSING rows, whole-file CANCELLED_BY_USER undo and reload. Cancellation is only at file level and affects only transactions created by that file. |
| 11 December, single-table decision | User removed the proposed coin_upload_row table and renamed coin_upload to coin_upload_file_dtls. Source/outcome entries live in one JSONB document; there is no row cancellation lifecycle. |
| 11 December, implementation approval | User requested code changes. Processor deduplication, V21 history, undo/reload, active financial filtering and API/UI are implemented. The JDK on PATH was used; dated backend/UI evidence is in Verification. No application migration/deployment was performed. |

### Completion criteria

| Requirement | Current status / remaining work |
|---|---|
| Parse all 16 fields without inventing facts | Implemented typed parsing and raw text fidelity; header names/order, multiline/BOM and zero-data policy remain open. |
| Bind the authenticated owner and resolve parents | Implemented owner/account/ISIN/folio matching; missing accounts fail, genuinely missing complete fund identities are created. |
| Persist the related records atomically | Implemented whole-file transaction, bounded writes and generated parent ID propagation; SQL stays in `trade-repository`. |
| Define source order identity and lifecycle updates | Account/order duplicate/conflict handling and file undo/reload are implemented; provider status-transition automation remains open. Exact PROCESSING rows are retained as ignored history. |
| Match the REST/UI contract | File-only multipart, session/CSRF and empty 204 are implemented. No JSON receipt is required; a real browser upload remains unverified. |
| Isolate entry points | REST explicitly launches core; legacy CLI remains separate. A standalone Coin CLI is not implemented. |
| Reconcile deployment migrations | Required before operations. Never infer live history from table presence or rewrite applied V14/V15 checksums. |

### Required verification

Use synthetic fixtures and disposable PostgreSQL. The identity matrix above and
dated verification records distinguish covered cases from remaining work. Further
coverage is needed for malformed headers/quoting, broader provider posting/status
policy and a complete live browser flow. Numeric precision, duplicate/concurrent imports,
conflicting order details and API session/CSRF guards now have regression tests. Rejected inputs or write failures must roll back the file.
Preserve all source fields, ownership, parent IDs, staging cleanup and fresh-upload
retry checks. Passing job status alone is not evidence of correct financial writes.

### Unresolved policy

The [remaining implementation work](#remaining-implementation-work) table owns open
provider-status/header policy, manual-write concurrency, capacity and operational decisions.

## Future design review checklist

Use this checklist for a future Coin design review. It does not authorize running
imports, changing a database or treating the old importer as available.

1. Read [current Coin status](COIN_BATCH_RUNBOOK.md),
   [retained decisions](#retained-decisions-and-completion-criteria),
   [field mapping](#source-fields-and-schema), and [project handoff](PROJECT_UNDERSTANDING.md).
   Record the current commit and relevant uncommitted changes.
2. If a source CSV is supplied, inspect its header, quoting, encoding, date/time,
   decimals, blank values and status/mode vocabulary. Retain aggregate findings
   and synthetic examples only; do not copy private records into documentation.
3. Reconcile all 16 fields with current Java types and migrations. Identify loss,
   ambiguity, ownership and parent-link requirements explicitly. Live schema access
   is a separate authorization; a dated snapshot is not current evidence.
4. Separate user decisions, implemented behavior and proposals. In particular,
   row/period tracking was removed at the user's request; do not revive it as an
   assumed requirement. Do not silently choose posting, master creation or date policy.
5. Update the canonical Coin guide with the smallest design,
   component changes, validation/restart/error contracts and synthetic PostgreSQL
   test plan. Link concrete source symbols instead of duplicating source listings.
6. Check documentation links and record verification limits in the learning log.
   Deliver the analysis with unresolved decisions clearly marked.
