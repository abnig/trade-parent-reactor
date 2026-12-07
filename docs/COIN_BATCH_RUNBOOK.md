# Coin importer: current status

Implementation based on `ffe4653` with the Coin upload changes on
`feature/batch-testing`, 30 November 2026. **Transaction persistence is implemented
and verified against PostgreSQL.** Header/record validation, unambiguous fund identity,
posting/lifecycle rules and transaction-level duplicate protection remain unfinished.
Completed filenames are now protected by Spring Batch identity. The file-only UI
was aligned with the existing 204 response on 1 December 2026 at `6d2d005` plus UI changes.
This replaces obsolete CLI/upload instructions from
the October implementation; dated results remain in [Verification](project-understanding/VERIFICATION.md).

## What exists

| Component | Current behavior |
|---|---|
| [CoinRecord](../trade-batch-parent/trade-batch-core/src/main/java/com/trading/coin/batch/model/inbound/CoinRecord.java) | Mutable inbound POJO for the 16 source fields; located in `trade-batch-core` |
| [CoinBatchConfiguration](../trade-batch-parent/trade-batch-core/src/main/java/com/trading/coin/batch/config/CoinBatchConfiguration.java) | JDBC Batch infrastructure, synchronous operator, `coin-transaction-upload-job` and `coin-transaction-upload-step`; step-scoped reader/processor; one transaction per file with bounded write batches of 100 |
| [CoinRecordFileItemReader](../trade-batch-parent/trade-batch-core/src/main/java/com/trading/coin/batch/reader/CoinRecordFileItemReader.java) | Uses the `inputFile` job parameter and a `FlatFileItemReader`; configured to skip one CSV header line |
| [CoinRecordFieldSetMapper](../trade-batch-parent/trade-batch-core/src/main/java/com/trading/coin/batch/reader/mapper/CoinRecordFieldSetMapper.java) | Maps all 16 fields; preserves text, requires strict `dd/MM/uuuu` dates and English `hh:mm a` times, parses exact decimals and leaves blank decimals null. Invalid/required fields produce safe binding errors. See [parsing rules](../coin-order-schema.md#field-mapping) |
| [CoinRecordProcessor](../trade-batch-parent/trade-batch-core/src/main/java/com/trading/coin/batch/processor/CoinRecordProcessor.java) | Filters `PROCESSING` records before lookups. For remaining records, uses owner-bound lookups; creates missing funds from brokerage facts; rejects missing accounts, mismatched account IDs and unresolved fund IDs; emits a transaction linked to the saved or existing fund. Other identity/posting rules remain incomplete |
| [CoinRecordWriter](../trade-batch-parent/trade-batch-core/src/main/java/com/trading/coin/batch/writer/CoinRecordWriter.java) | Flattens every row output list into elements; `ClassifierCompositeItemWriter` delegates using `CoinRecordOutboundClassifier` and Spring `SubclassClassifier`. Null/unknown types fail; outputs are grouped by delegate |
| [Transaction writer](../trade-batch-parent/trade-batch-core/src/main/java/com/trading/coin/batch/writer/CoinRecordMutualFundTxnWriter.java) | Saves every transaction through the owner-bound `MutualFundTxnRepository` in the file transaction; sanitizes database failures before Batch logging/metadata |
| [Fund writer](../trade-batch-parent/trade-batch-core/src/main/java/com/trading/coin/batch/writer/CoinRecordMutualFundWriter.java) | Still a print-only scaffold; the processor saves missing funds directly through the repository and emits only transactions |
| [CoinOrderHistoryBatchApplication](../trade-batch-parent/trade-batch-cli/src/main/java/com/trading/coin/CoinOrderHistoryBatchApplication.java) | Configuration/import annotations only; no `main` method or CLI parsing |
| [Upload controller](../trade-rest/src/main/java/com/trading/controller/MutualFundTxnController.java) | Authenticated multipart `file` calls the upload service with the session owner; returns 204 only when the synchronous job completes |

## Upload execution contract

`POST /api/mutual-fund-txns/zerodha-upload` requires a session, CSRF and a non-empty
multipart `file`. [ZerodhaTransactionUploadService](../trade-rest/src/main/java/com/trading/upload/ZerodhaTransactionUploadService.java)
copies bytes to a uniquely named `.csv` file in `app.upload.zerodha-transactions-directory`.
It never uses the client filename as a path and enforces the configured size both
before copying and while streaming. Default limit is 10 MB; supported configuration
is 1 byte–100 MiB. One upload per REST process can run at a time; competing requests
receive 409. Missing/empty input or an invalid filename is 400, oversized input 413,
and staging/launch/job failure 500 with sanitized HTTP diagnostics. Completed/running
filename conflicts and unsafe restart states return 409. Authentication/CSRF remain 401/403.

[CoinTransactionUploadJobService.runFile](../trade-batch-parent/trade-batch-core/src/main/java/com/trading/coin/service/CoinTransactionUploadJobService.java)
creates an isolated context with the host datasource and owner-bound broker, fund
and transaction repositories. It imports only Coin configuration, passes identifying
`filename` and `LOGGED_IN_USER` plus non-identifying `inputFile`, and waits for the
job before closing the context. There is no random upload/job identity parameter. REST startup
still registers no Batch infrastructure or CLI runners. The existing V2 Batch schema
must be installed separately; upload does not run migrations or close the host datasource.

The staged file is removed after success or failure; a deletion failure is logged.
A confirmed rolled-back file is retried by re-uploading with the same original
filename. Spring Batch creates another execution of that same job instance, using
the new non-identifying staged path. The job is restartable and the reader disables
saved-position recovery so the retry reads from record one. No retained-file restart
endpoint is exposed. Spring Batch rejects completed/abandoned instances, running
executions and UNKNOWN restart states; those launch conflicts return safe HTTP 409.
A 204 has no JSON body and reports job completion; an import receipt and validation
of zero-data files remain unfinished.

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

The user confirmed on 1 December 2026 that `trade_date` is day/month/year, such as
`01/12/2026`, and `ordered_at` is a 12-hour time with AM/PM, such as `03:55 PM`;
both are always present. `CoinRecordFieldSetMapper` now uses strict Java patterns
`dd/MM/uuuu` and `hh:mm a` with `Locale.ENGLISH`, after stripping outer whitespace.
The example becomes `2026-12-01T15:55` when the processor combines the two values.
`12:00 AM` is midnight and `12:00 PM` is noon. Empty/null/blank dates or times are
rejected with required-field errors; invalid calendar dates/times are type errors.
ISO dates, 24-hour times and seconds are outside this confirmed export format.
Decimal parsing and raw text preservation are unchanged.

### PROCESSING records

As requested on 1 December 2026, `CoinRecordProcessor.process` returns `null` for
records whose status is exactly `PROCESSING`, before broker/fund resolution or
transaction construction. `CoinFileImportTasklet` already handles this standard
processor filter result: read/filter counts increase, and no output reaches the
writer. Other statuses retain their existing behavior. CSV parsing, including
the required date/time formats, still occurs before processor filtering.

A file containing only `PROCESSING` rows completes with zero writes. Completed
owner/filename protection still applies, so a later changed file under that same
name is rejected. Mixed-file tests verify 251 reads, 125 filters and 126 committed
transactions, including ignored rows with unknown masters and blank decimals.

## Filename job identity

The user selected original-filename job parameters for duplicate-file protection on
30 November 2026. The identity is:

`coin-transaction-upload-job + LOGGED_IN_USER + filename`

The original filename is normalized to its basename using either `/` or `\` path
separators. Its case and other text are preserved. Missing/blank names, `.`/`..`,
control characters and basenames longer than 255 characters are rejected. Only the
server-generated staging path is used to access the filesystem. The two-argument
core `runFile(Path, owner)` remains available and uses that path's basename; REST
calls `runFile(Path, originalFilename, owner)` because its staging basename changes.

`inputFile` is non-identifying; UUID/timestamp parameters do not create new instances.
After successful completion, the same owner/filename returns 409 with no new
execution or portfolio writes, including when the supplied bytes have changed.
Other owners can use that filename independently. Failed executions retain their
history and retry within the same instance after a fresh upload. These are
[Spring Batch job-instance semantics](https://docs.spring.io/spring-batch/reference/6.0/domain.html),
verified against the project's 6.0.3 dependency and real PostgreSQL tests.

**Limits:** renaming a file or using a different filename creates a different instance.
This does not deduplicate overlapping exports or duplicate rows within one file,
and does not implement `PROCESSING` to `COMPLETE` updates. The database's Batch
metadata must be retained for filename protection to persist. Earlier executions
created with random UUID identity are not retroactively matched to the new key.
Concurrent start/restart races across separate application processes were not tested;
the existing REST semaphore remains process-local.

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

The processor emits only linked transactions. The approved
[7 December identity rules](COIN_FUND_IDENTITY_FIX_PLAN.md#3-approved-matching-rules)
require exactly one owner/client account and exactly one account/ISIN/folio match.
`findByBrokerAccountIdAndIsin` returns all scoped candidates so duplicate exact
identities are rejected instead of selecting the first. Different complete folios
permit creation; an unknown legacy folio blocks creation unless a unique complete
match already exists. Conflicting nonblank plans fail; missing plans do not trigger
metadata updates. The returned saved fund ID and identity are checked before linking.

After the `PROCESSING` filter, source client ID, ISIN and folio must be nonblank,
not the literal `N/A`, and have no leading/trailing whitespace. Identifiers retain
their case, punctuation and leading zeros. Safe identity errors fail the whole file;
lookup/write failures are sanitized. The prior `findByIsin` API remains available
for other callers, but the importer no longer uses it. No schema uniqueness or
cross-process creation guarantee is added, and prior wrong links are not repaired.

[`CoinRecordOutboundClassifier`](../trade-batch-parent/trade-batch-core/src/main/java/com/trading/coin/batch/classifier/CoinRecordOutboundClassifier.java)
classifies each element, including subclasses, through Spring `SubclassClassifier`.
The composite groups elements by selected writer, retaining order within a group;
it does not promise the former manual interleaving between different writer types.
The fund route remains available, although this processor emits transactions only.
No parent-creation ordering is needed under the selected rejection policy.

## Persistence and retry verification

[`CoinRecordMutualFundTxnWriter`](../trade-batch-parent/trade-batch-core/src/main/java/com/trading/coin/batch/writer/CoinRecordMutualFundTxnWriter.java)
calls `save` on the `repositories.transactions(ownerUserId)` instance registered by
the isolated launcher. Existing `OwnedTxnRepository` SQL enforces parent ownership,
returns the generated transaction ID and rereads the stored row. No repository
contract, SQL migration or persistence technology changed. Database failures propagate
as safe `COIN_WRITE_FAILED` exceptions so Batch rolls back without recording the raw
PostgreSQL failing-row message. Reader-level parse-error sanitization remains open.

**T:** The real multipart path persists BUY/SELL values, six-place units/NAV, timestamp,
leading-zero identifiers, remarks and JSON-shaped tag text. A 251-row file commits
once. A missing fund or malformed date at row 151 rolls back the first 100 writes;
a PostgreSQL NOT NULL violation at row 151 rolls back 150 successful insert attempts.
PostgreSQL identity-sequence advancement confirms the writer reached those rows;
sequence gaps after rollback are expected, not persisted business records.

The tests preserve earlier portfolio data, isolate owners even when client ID/ISIN
match, reject forged foreign fund IDs at the writer/repository boundary, and verify
staging cleanup. Corrected re-upload and same-file re-upload after fixing a missing
fund both start at the beginning without remnants from the failed file and now
reuse the same job instance. A completed filename is rejected on re-upload; other
owners remain independent. Duplicate rows and differently named overlapping files
still insert duplicates; transaction-level protection remains separate work. See
[production persistence tests](../trade-rest/src/test/java/com/trading/upload/PostgresCoinPersistenceIntegrationTest.java)
and [dated verification](project-understanding/VERIFICATION.md).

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

The [batch parent](../trade-batch-parent/pom.xml) now contains core and CLI modules.
REST consumes the ordinary core JAR, and CLI is packaged separately. The obsolete
`coin` and `coin-library` classifiers have been removed. The Coin application scaffold
in CLI is not selected by `batch.job` and still lacks a main method. Its configuration
now defines a job; the REST path persists transactions, while the complete export
contract and standalone Coin entry point remain unfinished.
`app.upload.coin-import-directory` remains reserved and is not used by this bridge.

## Remaining implementation work

The [requirements](COIN_ORDER_HISTORY_BATCH_REQUIREMENTS.md) separate retained user
decisions from open policy. Source review also found these draft-code gaps:

- The reader skips the first header line. Header names/order and missing/duplicate/
  extra-column validation remain unimplemented.
- Account/ISIN/folio matching now rejects ambiguity. Cross-process creation races,
  legacy identity reconciliation and any historical wrong-link repair remain separate
  work; no fund tuple uniqueness constraint has been added.
- Mode/status/required-field and posting-date validation, transaction-level duplicate protection, replay,
  lifecycle handling and error reporting are not implemented end to end.
- Add coverage for the remaining posting and identity rules as those rules are defined.
  Real PostgreSQL portfolio persistence, owner isolation, whole-file rollback and
  fresh-upload retry and completed-filename rejection are now tested. Overlapping
  exports, transaction identity and lifecycle handling remain open.

These gaps are source findings, not live import results. The persistence tests use
disposable PostgreSQL; no live application database or service was changed.

## Detailed completion review — 30 November 2026

This review records the earlier mapper-stage snapshot at `ffe4653` plus the
uncommitted upload bridge and field mapper, when 245 tests passed. **C** means
source-verified; **T** means reproduced with synthetic fixtures. The follow-up
implementation above supersedes the missing-fund creation, missing transaction
FK, first-item routing, per-chunk commit, print-only transaction-writer and random
upload-identity findings below. The 1 December file-only UI also supersedes the
legacy-options/204 mismatch; no JSON receipt is required by the current UI.
The same day's header-skip fix supersedes the header-as-data failure below;
header validation and the other reader gaps remain open.
The date/time follow-up replaces ISO-only parsing and permits no missing dates or
times, based on the user's confirmed export format; other required-field gaps remain.
The `PROCESSING` filter also supersedes the finding that every status is posted;
other status eligibility and lifecycle rules remain unresolved.
Transaction persistence and fresh-upload retry are now verified as described above.
The table retains the original review scope; other gaps remain.

| Priority / area | Evidence and required completion |
|---|---|
| Critical: truthful completion | **T:** the real job reports `COMPLETED` and step write count 1 for a mapped row with matching mocked account/fund, despite having no portfolio tables or transaction repository. Both current writers only print. Implement and verify actual writes before treating Batch completion/write counts as business success. |
| Critical: reader contract | **T:** a normal 16-column export header is processed as data and fails mapping. Validate header names/order (including missing/duplicate/extra columns), then consume it. **C:** Spring Batch 6.0.3 defaults to UTF-8, zero skipped lines and `SimpleRecordSeparatorPolicy`; define/test BOM handling, multiline quoted fields, malformed quoting, comments and zero-data files. Current tests cover quoted commas/quotes on a single physical line. |
| Critical: account selection | **C:** `CoinRecordProcessor.process` finds the first owner account matching only `clientId`; V12 permits the same client ID under different broker names. Bind selection to the intended broker/account and reject ambiguity. Decide whether a missing account is rejected or created. The creation branch currently calls `matchingAccount.get()` on an empty Optional and never emits its new broker object; there is no broker writer. |
| Critical: fund identity | **C:** `OwnedFundRepository.findByIsin` restricts ownership but uses `LIMIT 1`, with no broker/folio/plan matching. Define a unique fund identity, reject ambiguity and handle missing/`N/A` ISIN without silently selecting an unrelated fund. Every transaction needs the resolved fund ID. |
| Critical: parent persistence | **C:** no branch calls `setMutualFundId` on its transaction output. New fund and transaction outputs are independent objects; saving the parent first will not assign the child's FK automatically. Persist the related outputs with explicit generated-key propagation and the same transaction. The launcher must register an owner-bound transaction repository. Keep SQL in `trade-repository`. |
| Critical: repeated new parents | **I from the chunk/processor design:** multiple rows for one new fund in a chunk can each produce a new fund before any writer runs. Add transactional resolve-or-create semantics and a database uniqueness/concurrency strategy consistent with the chosen identity. An in-memory lookup alone does not protect concurrent processes. |
| Critical: posting eligibility | **C:** the processor creates transaction output for every status, calls `TransactionType.valueOf` directly and combines date/time without null checks. The mapper deliberately preserves labels and missing typed values. Add explicit required-field, allowed-mode/status, date and decimal validation. Domain/DTO Bean Validation annotations are not invoked by this batch step. Existing portfolio summaries count stored transactions irrespective of status; incomplete orders must follow an approved posting policy. |
| Critical: error privacy | **T:** malformed typed data is wrapped by `FlatFileItemReader` in `FlatFileParseException` containing the entire CSV row; the row appears in the Batch failure chain and logs despite safe mapper/HTTP messages. Sanitize at the reader/batch boundary before logging. The diagnostic run's JDBC exit message was truncated, so full-row metadata persistence was not established. Remove per-client/source-value logging in the processor as well. |
| Required: database limits | **C:** amount is `numeric(18,2)`, units/NAV are `numeric(21,6)`, and destination columns have nullability/length rules. The mapper retains arbitrary decimal precision and blank typed values as null; validate scale/range/required values before writing and define explicit rounding, if any. Parsing does not authorize a record for posting. |
| Required: duplicate/lifecycle behavior | **C:** every upload gets a new UUID; no active repository implements file replay, order identity, conflicting snapshots or `PROCESSING` to `COMPLETE` upserts. Implement database-backed identity and conflict handling before enabling retries. The retained `coin_order_identity` references `mutual_fund_order`; decide whether to restore that order/audit path or introduce a reviewed alternative. Do not restore the row/period tables removed by V15. |
| Required: failure boundary/restart | **C:** the step uses chunks of 100. **I once writes exist:** an error after earlier committed chunks can leave a partial import. Choose documented chunk commits with replay-safe continuation, or a reviewed whole-file atomic design; validation before writing alone cannot undo a later database failure. Source files are currently deleted even after failure, and there is no restart API. Decide between retained-source restart and idempotent re-upload. |
| Required: API/UI agreement | **C:** `CoinUploadForm` sends account/date-format/posting-policy/fund-override options that the endpoint ignores, and dereferences a JSON result after the endpoint returns 204 (`api.js` converts it to null). Agree one contract, enforce or reject supplied options, and return a receipt with actual inserted/updated/unchanged/rejected counts. Map input errors to chosen 4xx responses with record/field codes; current failed jobs become generic 500. `CoinCompletionListener` is still empty. |
| Operational follow-up | **C:** one semaphore serializes all users within a REST process; it is not a distributed import lock. The current request waits synchronously. Benchmark realistic files and choose timeout/concurrency limits. Async execution, if required, needs durable file/context lifecycle and an owner-authorized status endpoint, not just an executor replacement. Coin CLI remains optional separate work; REST does not require it. |

The original duplicate-parent and partial-commit scenarios above were inferred
risks at the mapper-stage snapshot. Immediate transactional fund creation and whole-file transactions
now address repeated rows in one file and partial commits; cross-process creation
uniqueness remains unresolved; actual persistence now has rollback tests. The three **T** diagnostics ran only in an isolated temporary
copy; [verification](project-understanding/VERIFICATION.md#coin-field-mapper-and-detailed-review--30-november-2026)
records their scope and logs.

### Remaining import decisions

Missing funds are now created from brokerage facts and the file is one transaction.
Missing broker accounts remain rejected. Remaining decisions:

1. Identity matching is implemented as approved on 7 December. Define reconciliation
   of rejected legacy records and database-backed cross-process fund uniqueness.
2. Define header validation and remaining normalization rules. Date/time format is
   confirmed: required `dd/MM/yyyy` and English `hh:mm AM/PM`, with strict parsing.
3. `PROCESSING` rows are ignored. Define remaining status eligibility and lifecycle
   behavior, including how later completed snapshots should be imported.
4. Define duplicate identity, allowed lifecycle updates and conflicting-upload behavior.
5. Define transaction-level replay for differently named files and operational recovery
   for uncertain outcomes. Same-owner completed filenames are blocked; confirmed
   rolled-back failures restart the same instance through a fresh whole-file upload.
6. Choose reuse of V14/V15 order/audit tables or an explicit reviewed schema change.
   Reusing the required 16-element `source_fields` snapshot needs raw typed tokens
   alongside `CoinRecord`; parsed date/time/decimal values cannot reproduce every
   original lexical form or whitespace.

### Acceptance evidence still required

- Remaining posting eligibility. Account/ISIN/folio matching, ambiguous-account/fund
  rejection, plan conflicts and whole-file rollback/retry have PostgreSQL coverage.
- Overlapping exports, multi-process concurrent imports, unchanged and conflicting
  transactions, and permitted status transitions without duplicate portfolio effects.
  Completed-filename rejection and owner-isolated filenames are already tested.
- File/record validation, null and zero facts, precision/range boundaries, header/BOM/
  multiline behavior, and structured errors without raw source values in logs.
- Operational failure/uncertain-commit recovery and concurrency; database-constraint
  failure across writer batches, fresh-upload retry and staging cleanup are tested.
  Finish receipts that reflect committed records and never attempted writes.
- A complete authenticated file-only UI upload through the real job and repositories
  with useful errors, completion feedback and correct refreshed portfolio totals.

## Schema and verification

As of 2 December, the prepared but unapplied
[V16](../trade-repository/src/main/resources/db/migration/V16__remove_unused_coin_order_and_chat_tables.sql)
retires empty Coin audit/identity and order tables, plus unused chat memory.
It refuses nonempty tables and unexpected dependencies. The older retained-table
descriptions below describe the schema through V15. See the
[table review](project-understanding/DATA_MODEL.md#table-retirement-review--2-december-2026)
for current code references and deployment limits.

[V14](../trade-repository/src/main/resources/db/migration/V14__coin_order_history_import.sql)
remains immutable. [V15](../trade-repository/src/main/resources/db/migration/V15__remove_coin_row_and_period_tracking.sql)
removes row/period tracking after preserving snapshots and counters. The retained
SQL tables have no current import repository. See [Coin schema notes](../coin-order-schema.md)
and [migration guidance](../trade-repository/src/main/resources/db/migration/README.md).

See [dated verification](project-understanding/VERIFICATION.md) for the upload checks
and older reactor results. Real persistence is verified; full export/lifecycle/UI
behavior remains incomplete.

## Optional market candle link — 4 December 2026

Each nonfiltered transaction receives the configured benchmark's daily candle ID
for its trade date when available. The writer caches lookups, including NULLs,
within a single file; retries create a fresh writer and retry lookups. Upstox or
candle persistence failures save the transaction with NULL. Candle writes commit
independently so those failures cannot poison the whole-file financial transaction;
shared market data can remain after a file failure. Fund/transaction failures still
roll back the whole file. Requires V17–V19; no backfill is performed.
