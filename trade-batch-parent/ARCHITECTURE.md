# Batch architecture

Source baseline: `5c2ec5c` plus the approved module split, 30 November 2026.
Legacy trade/ledger persistence still uses JPA. Coin remains an unfinished separate
pipeline. Migrations belong to `trade-repository`.

## Modules and entry points

```text
trade-batch-parent/                 POM parent, inherits trade-parent-reactor
  trade-batch-core/                 ordinary reusable JAR
  trade-batch-cli/                  executable Spring Boot JAR
```

The [parent POM](pom.xml) aggregates both children. Core depends on
`trade-repository` and Spring Batch core; it has no Boot application, command-line
runner, application properties or Boot repackage plugin. Existing repository/model
Boot JPA dependencies remain transitive; this split does not migrate persistence.
Only [CLI](trade-batch-cli/pom.xml) declares the Boot Batch starter and repackage
plugin. The former `coin-library` and nonfunctional `coin` classifiers are removed.

[TradeBatchApplication](trade-batch-cli/src/main/java/com/trading/kite/TradeBatchApplication.java)
uses explicit configuration imports instead of a broad component scan.
[BatchCliConfiguration](trade-batch-cli/src/main/java/com/trading/kite/cli/BatchCliConfiguration.java)
selects one pipeline with `batch.job=trade` (default) or `batch.job=ledger`; any other
value fails startup. The old ledger main class delegates with ledger selection.
The Coin application scaffold stays in CLI but is neither selected nor packaged as
an independent executable: it still has no main method. Coin now defines an upload
job with field mapping and owner-scoped transaction persistence. Validation,
matching/posting/replay rules and the UI receipt remain unfinished.

[BatchCommandLineRunner](trade-batch-cli/src/main/java/com/trading/kite/cli/BatchCommandLineRunner.java)
waits for every submitted execution. An unsuccessful execution fails startup and
the command exits nonzero; successful completion closes the application context,
worker executors and connection pool. `spring.batch.job.enabled=false` prevents
Boot auto-launch; the explicit CLI runner still runs the selected pipeline.

## Build and run

From the root, with Java 25 and `DB_USERNAME` / `DB_PASSWORD` supplied externally
(or the corresponding `SPRING_DATASOURCE_*` overrides). CLI has no credential fallbacks:

```bash
mvn -pl :trade-batch-cli -am package
java -jar trade-batch-parent/trade-batch-cli/target/trade-batch-cli-0.0.1-SNAPSHOT.jar \
  --spring.profiles.active=dev --batch.job=trade \
  --batch.csv.input-file-path=/path/to/trade-csv-directory
java -jar trade-batch-parent/trade-batch-cli/target/trade-batch-cli-0.0.1-SNAPSHOT.jar \
  --spring.profiles.active=dev --batch.job=ledger \
  --batch.csv.ledger-input-file-path=/path/to/ledger-csv-directory
```

CLI explicitly enables JDBC Batch metadata, using the host datasource and transaction
manager. The existing V2 Batch tables/sequences must already exist in the selected
schema. Flyway, Hibernate DDL and schema initialization remain disabled; launching
CLI does not install or upgrade the schema. The refactor does not add a restart API.

## Embedding core in REST or another host

REST now depends directly on `trade-batch-core`, so Maven and IDEs resolve the same
ordinary library. Its existing scan exclusions still prevent accidental registration
of legacy jobs and Coin infrastructure. REST starts without CLI runners, CLI properties,
or Boot Batch auto-configuration. As of 30 November, the existing Coin upload route
calls `CoinTransactionUploadJobService.runFile(Path, long)` explicitly. That service
creates an isolated Coin context with the host datasource and repositories bound to
the authenticated owner, runs `coin-transaction-upload-job` synchronously, and closes
only its own context. No new HTTP route or UI screen is introduced.

A host opting into legacy jobs supplies `JobRepository`, a transaction manager,
Spring Batch scopes/infrastructure and the existing JPA repositories, then explicitly
imports `BatchConfiguration` and/or `LedgerBalancesBatchConfiguration`. Each configuration
imports its own processor, writer and service. It does not launch anything on creation.
`BatchJobService.runFile(Path, boolean)` and
`LedgerBalancesBatchJobService.runFile(Path, boolean)` return a `JobExecution` immediately;
the host uses its repository to read completion status. Directory properties are
needed only by `runCsvProcessingJob()`. Use JDBC metadata for concurrent executions.
Legacy records are global, so exposing them through authenticated REST requires a
separate authorization design. Coin infrastructure remains isolated from the legacy
configuration. Its job uses the V2 JDBC metadata schema, identifying parameters
`filename` and `LOGGED_IN_USER`, non-identifying `inputFile`, and a step-scoped
reader/processor. The UUID identity parameter is removed.
The Coin reader skips one CSV header line (`setLinesToSkip(1)`, 1 December 2026);
input files must include that header and data mapping starts on line 2.
After parsing, `CoinRecordProcessor` filters `PROCESSING` rows before master
lookups; the tasklet counts them as filtered and sends no output to the writer.
`CoinFileImportTasklet` reads the whole file in one step transaction, flushing
writer batches of 100 without intermediate commits. `CoinRecordWriter` flattens
row output lists; Spring `SubclassClassifier` selects delegates for
`ClassifierCompositeItemWriter` by each element's runtime class. Missing funds
are rejected; existing fund IDs are linked to transaction outputs.
The transaction writer uses the owner-bound JDBC repository registered by the
launcher. Real PostgreSQL tests verify persistence, ownership, late rollback and
fresh-upload retry. Completed owner/filename instances are rejected. Failed instances
restart through re-upload with fresh staging; reader position recovery is disabled
so the whole file is read. Transaction-level duplicate/lifecycle and posting rules
remain unfinished. See [Coin status](../docs/COIN_BATCH_RUNBOOK.md).

## Legacy flow and persistence

```text
configured directory → discover CSVs → asynchronous job per file
  → optional table-wide delete step → read/process/write chunks → job listener
```

[BatchJobService](trade-batch-core/src/main/java/com/trading/kite/service/BatchJobService.java) and
[LedgerBalancesBatchJobService](trade-batch-core/src/main/java/com/trading/kite/service/LedgerBalancesBatchJobService.java)
select regular lowercase `.csv` files, optionally recursively. Parameters are
`inputFile`, `truncateFlag` and a millisecond `timestamp`; the timestamp makes
reimports new instances. No file order, deduplication, claiming, archive or restart
contract is implemented. Directory traversal streams are closed after collecting the files.

| Pipeline | Job / processing |
|---|---|
| Trade | `csvProcessingJob`: delete step → `csvProcessingStep`; mapper creates `TradeRecord`, processor passes through, writer calls JPA `saveAll` |
| Ledger | `ledgerCsvProcessingJob`: delete step → `ledgerCsvProcessingStep`; processor adds source filename/current time, writer calls JPA `saveAll` into `ledger_records` |

Ledger naming does not imply `ledger_balances` is calculated or written. Step-scoped
readers require an existing `inputFile`. The trade executor uses core 5/max 10,
ledger core 8/max 10; both use queue 25 and `CallerRunsPolicy`. Parallelism is per
file. The shared listener logs status, counts and failures; its heading alone is
not proof of successful committed writes. The CLI also checks asynchronous job results before exiting.

Delete methods execute whole-table JPQL DELETE when the flag is true. Deletion
commits separately from chunks. Concurrent files with deletion enabled can erase
each other's imported rows. Chunks can remain committed when a later chunk fails.
Both steps skip broad `Exception` up to their limit, without explicit retry or a
rejected-record artifact. Reimport can duplicate rows because UUIDs are internal
keys, not source identity.

Sources: [BatchConfiguration](trade-batch-core/src/main/java/com/trading/kite/batch/config/BatchConfiguration.java),
[LedgerBalancesBatchConfiguration](trade-batch-core/src/main/java/com/trading/kite/batch/config/LedgerBalancesBatchConfiguration.java),
[trade writer](trade-batch-core/src/main/java/com/trading/kite/batch/writer/TradeRecordItemWriter.java),
[ledger writer](trade-batch-core/src/main/java/com/trading/kite/batch/writer/LedgerRecordItemWriter.java).

## CSV schemas

| Pipeline | Exact positional fields / conversions |
|---|---|
| Trade | `symbol,isin,trade_date,exchange,segment,series,trade_type,auction,quantity,price,trade_id,order_id,order_execution_time`; text trim-to-null, date `yyyy-MM-dd`, execution `yyyy-MM-dd'T'HH:mm:ss`, auction blank → false, quantity Integer, price BigDecimal, trade ID Long |
| Ledger | `particulars,posting_date,cost_center,voucher_type,debit,credit,net_balance`; text trim-to-null, date `yyyy-MM-dd`, three decimals as BigDecimal |

There is no header skip/validation policy: a header is parsed as data and can consume
a skip. Trade type must match lowercase `buy`/`sell`; fractional quantity fails Java
Integer conversion despite SQL decimal storage. Ledger net balance is parsed even
though SQL permits NULL; voucher type is required by the model but nullable in SQL.
These mappers do not guarantee original text fidelity.

Sources: [TradeFieldSetMapper](trade-batch-core/src/main/java/com/trading/kite/batch/reader/mapper/TradeFieldSetMapper.java),
[LedgerRecordFieldSetMapper](trade-batch-core/src/main/java/com/trading/kite/batch/reader/mapper/LedgerRecordFieldSetMapper.java).

## Configuration and verification limits

| Properties | Current defaults |
|---|---|
| `batch.csv.input-file-path`, `batch.csv.ledger-input-file-path` | Separate developer-local directories, but both use the same `CSV_INPUT_FILE` override |
| `batch.truncate-flag`, `batch.ledger-truncate-flag` | FALSE |
| `batch.recursive-flag`, `batch.ledger-recursive-flag` | FALSE |
| `batch.chunk-size`, `batch.ledger-chunk-size` | 1000 |
| `batch.skip-limit`, `batch.ledger-skip-limit` | 100 / 3 |
| Error/archive path properties | Declared but unused; archive overrides also use `CSV_ERROR_FILE` |

See [application.properties](trade-batch-cli/src/main/resources/application.properties).
Runtime properties stay exclusively in CLI. Hosts choose infrastructure explicitly;
CLI uses JDBC metadata, while the reusable legacy job definitions do not configure
a datasource or activate schema initialization.

[CoreBatchIntegrationTest](trade-batch-core/src/test/java/com/trading/kite/CoreBatchIntegrationTest.java)
exercises explicit host integration with H2 metadata and mocked domain repositories.
[BatchCliIntegrationTest](trade-batch-cli/src/test/java/com/trading/kite/BatchCliIntegrationTest.java)
executes the real CLI configuration and JPA writers against disposable in-memory H2,
including selection, invalid selection and asynchronous failure propagation.
Executed results and remaining PostgreSQL/restart limits are recorded in
[Verification](../docs/project-understanding/VERIFICATION.md).
[Coin status](../docs/COIN_BATCH_RUNBOOK.md) owns replacement-pipeline gaps.
