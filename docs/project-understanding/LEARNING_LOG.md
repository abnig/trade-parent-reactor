# Project learning log

Record material decisions and findings with date, checkout, evidence and unresolved
gaps. Correct the canonical topic reference as well as adding an entry. Follow
[AGENTS.md](../../AGENTS.md#retaining-project-knowledge); never retain credentials or
private records. Entries below summarize history; detailed prior versions remain in
Git. Current behavior is indexed by [Project understanding](../PROJECT_UNDERSTANDING.md).

## 2026-10-07 — Investigation and retention request

Baseline `main` at `70b9f2c`; documentation and AGENTS changes only. The user asked
that learning be retained every time the app is worked on. The investigation mapped
modules, SQL, APIs, UI, workflows and runtime configuration. Dated test and catalog
evidence is preserved in [Verification](VERIFICATION.md) and [Data model](DATA_MODEL.md).
No application or database change was made.

## 2026-10-07 — Coin analysis and catalog refresh

At `70b9f2c` plus pending documentation, the user requested a reusable analysis
prompt and batch requirements, not an implementation. The 16-field sample exposed
unquoted JSON-shaped tags and an ambiguous date convention; private values were
not retained. Proposed staging, matching, posting and identity defaults were not
approvals. Read-only catalogs showed V10/V11/V13-era layout, missing V12 uniqueness
and baseline-1-only history. Offline dependency inspection found Batch 6.0.3 and
JDBC 7.0.7, with a resourceless default requiring explicit JDBC restart infrastructure.
No tests/import/migration ran for this analysis. Current [mapping](../COIN_BATCH_RUNBOOK.md#source-fields-and-schema)
and [requirements](../COIN_BATCH_RUNBOOK.md#retained-decisions-and-completion-criteria) supersede the long proposal.

## 2026-10-08 — Handoff and period-tracking requirement

Baseline remained `70b9f2c` plus documentation. Source review identified the need to
isolate Coin from legacy scanning in both directions; a packaged-main choice alone
was insufficient. The user then requested user/fund date tracking to prevent repeat
period loads. Any-overlap rejection and explicit bounds were proposed defaults,
not recorded approvals. This decision was later superseded by the 13 October
request to remove row/period tracking. No database change accompanied the proposal.

## 2026-10-08 — Original Coin implementation

At `70b9f2c` plus uncommitted work, the user requested the job, all-record validation,
component tests and PROCESSING-to-COMPLETE upserts. The original implementation
added V14, owner matching, source preservation, period reservations and explicit
posting/restart policies. Disposable-PostgreSQL and new-JVM checks passed; shared
class-output rewriting required an isolated source-identical verification copy.
See [historical results](VERIFICATION.md#historical-results). Live migration/master
matching and abrupt-kill recovery remained unverified. This importer was later removed.

## 2026-10-09 — Upload integration and publication

At `70b9f2c` plus the existing Coin work, the user requested REST/UI integration.
The then-implemented route returned 200 on completed options-based imports and 202
for file-only staging. A private context borrowed REST's datasource; a Coin-only
classifier and Batch core avoided legacy runners/Boot Batch auto-configuration.
Real HTTP/PostgreSQL, backend and UI checks passed with their documented limits.
The user subsequently authorized branch creation, commit and push to
`feature/coin-batch-zerodha-upload`. No live migration/deployment occurred.
The upload implementation is absent from the current checkpoint.

## 2026-10-09 — IDE workspace startup isolation

Baseline `4f2dc67` on the feature branch. Eclipse resolved the Coin classifier to
full batch workspace output, reproducing a conflicting infrastructure-bean startup
failure. Explicit REST scan exclusions and workspace tests fixed that collision.
The original supplied trace omitted its deepest cause; a later successful reflection
probe did not establish the exact original exception or live Eclipse startup.
[Current startup boundary](../../ARCHITECTURE.md#build-repair-and-current-workspace--16-november-2026)
and [historical verification](VERIFICATION.md#historical-results) retain the result.

## 2026-10-13 — Remove row/period tracking and add CoinRecord

Baseline `08099d7` with existing upload-size changes. The user requested removing
`coin_import_file_fund`, `coin_import_period` and `coin_import_row`. V15 preserved
identity snapshots/counters, rejected noncontiguous progress, then dropped the
three tables. The then-existing direct-projection importer accepted overlaps while
retaining identity/replay/lifecycle behavior; tests passed only for that historical
implementation. V14 remained immutable; no live migration was applied.

The user also requested a 16-field POJO; the original addition in `trade-model`
compiled independently while surrounding deletions/rewrite work remained unfinished.
The current class now resides in the batch inbound package. The preserved 1000 MB
upload fallback exceeds the service's 100 MiB guard if the normal 10 MB property
is absent. See [Coin status](../COIN_BATCH_RUNBOOK.md) and [Data model](DATA_MODEL.md).

## 2026-11-16 — Publish rewrite checkpoint and repository repairs

Baseline `08099d7` plus Coin/model/repository/REST changes, V15, tests and docs.
The user explicitly authorized staging, committing and pushing, excluding every
`target` directory. `719606a` was pushed to the existing feature branch; its tree
contains no `target` paths. Fresh Maven verification passed 206 tests after a
sandbox-restricted attempt was rerun with required access. No application behavior
was changed during publication. Source whitespace warnings were preserved.

The checkpoint restores REST owner-scoped beans/pagination and covers owner/ISIN
lookup regressions on H2 and PostgreSQL. Coin upload/job persistence remains
unfinished; historical import results cannot validate it. See [Components](../../ARCHITECTURE.md#backend-components)
and [Verification](VERIFICATION.md#build-failure-repair--16-november-2026).

## 2026-11-16 — Reconcile and shorten Markdown

Started clean at `719606a` on `feature/coin-batch-zerodha-upload`. The user requested
reconciling Markdown with current code and removing repetition. Each topic now has
a primary reference, superseded launch/receipt claims are removed, and historical
test/schema evidence keeps its dates and scope. Contributor instructions and JSON
evidence snapshots were preserved.

**C:** confirmed Coin has no launcher main/job/step, mapper is empty and writers only
print; the draft processor has missing parent-ID and unmatched-account handling.
Legacy sources now live under `com.trading.kite`. Broker `ownerUserId` is a bean
property but its owned row mapper leaves it null; SQL still enforces principal
ownership. `api.js` preserves field errors. Production UI health gating occurs only
before first listen. Canonical references: [Coin status](../COIN_BATCH_RUNBOOK.md),
[Contracts](CONTRACTS_AND_UI.md), [Batch](../../ARCHITECTURE.md#batch-processing),
[Deployment](../../DEPLOYMENT_ARCHITECTURE.md).

Documentation paths/anchors, stale references and whitespace were checked. No
application test rerun, code/configuration change, database access, deployment,
commit or push forms part of this documentation task. Existing 206-test evidence
remains separately dated in [Verification](VERIFICATION.md).

Publication follow-up: the user subsequently authorized staging, committing and
pushing these 19 Markdown changes from `719606a` to the existing feature branch,
excluding every `target` directory. Documentation checks were rerun; application
suites were not rerun for this documentation-only commit. Git refs record the
publication result.

## 2026-11-30 — Approved batch parent/core/CLI split

Started clean at `5c2ec5c97a4fb8c81b98bbd8e732d9c73a763252` on
`feature/coin-batch-zerodha-upload`. Initial sibling-module edits were fully undone
at the user's request. After joint review, the user approved `trade-batch-parent`
as a POM child of the root, containing `trade-batch-core` and `trade-batch-cli`.
The findings below apply to the implementation tested before publication.

**C:** [parent POM](../../trade-batch-parent/pom.xml) aggregates both children;
core holds reusable jobs/services, CLI owns Boot startup/properties, and
[REST](../../trade-rest/pom.xml) consumes core directly. Obsolete classifiers are
removed. Explicit pipeline imports prevent cross-launching. Legacy single-file
service methods return execution handles without requiring directory properties;
CLI selects trade/ledger, waits for results and closes its context. Trade's listener
previously depended on loading the ledger configuration; it is now independent.
CLI explicitly enables JDBC metadata using existing V2 tables; schema creation and
migration execution stay disabled. CLI credential fallbacks were removed; credentials
come from external configuration. Existing CSV mapping, JPA writers, skip settings
and truncation behavior are preserved. Coin mapping/persistence/upload remain stubs.

**T/R:** Full clean verification passed 211 tests (2 core, 4 CLI, 205 REST),
including disposable PostgreSQL REST regressions. Workspace JaCoCo class mismatches
led to a source-identical isolated clean build, which passed without those warnings.
Packaged CLI subprocesses with a test-only H2 driver exited 0 for trade/ledger and
1 for failed input. REST/core artifact boundaries and Markdown file links passed.
See [verification evidence and limits](VERIFICATION.md#batch-parentcorecli-split--30-november-2026)
and [batch execution/embedding guide](../../ARCHITECTURE.md#batch-processing).
No application database, UI contract or deployment was changed during implementation.
PostgreSQL CLI execution, restart recovery and per-file truncation races remain gaps.

Publication follow-up: the user explicitly authorized committing and pushing this
refactor to the existing `feature/coin-batch-zerodha-upload` branch. All 223 build
input fingerprints were rechecked against the successful isolated verification;
application tests were not repeated for publication-only documentation edits.
Generated output and local IDE backups are excluded. Git history records the
publication commit.

## 2026-11-30 — Ignore IDE settings throughout the repository

At `ffe4653103adaafe91597a054076987d9836713d` on `main`, added `.settings/`
to the root [`.gitignore`](../../.gitignore); existing `target/` already applies
recursively. Preserved pre-existing batch/coverage ignore edits and files.
All 19 ignore probes passed; 14 existing `.settings` files remain tracked and
no `target` files are tracked. See [verification scope](VERIFICATION.md#repository-ignore-rules--30-november-2026).

## 2026-11-30 — Connect multipart uploads to the Coin job

Started at `ffe4653103adaafe91597a054076987d9836713d` on `feature/batch-testing`,
preserving staged ignore/docs changes and concurrent IDE/exception housekeeping.
The user requested `MutualFundTxnController.uploadZerodhaTransactions(MultipartFile)`
integration with `coin-transaction-upload-job`; that job did not exist in the baseline.
Scope was kept to upload/job wiring, without choosing unfinished import business rules.

**C:** [controller](../../trade-rest/src/main/java/com/trading/controller/MutualFundTxnController.java)
passes the session owner to bounded staging and a synchronous isolated core launcher.
The new job/step wires the existing reader/processor and ordered output dispatch;
repositories are bound to the authenticated owner, metadata uses V2, and no job
launches during REST startup. HTTP 204 requires job completion; failures return
safe errors, staged files are removed, and concurrent uploads in one process get 409.
The old 1000 MB fallback is corrected to 10 MB. Mapper/processor/persistence remain
incomplete; UI still expects the old options/receipt contract and restart is unsupported.

**T:** Full isolated `mvn -o clean verify -Pdev` passed **227 tests** across nine
reactor projects. All 231 captured build inputs matched the checkout. New tests
cover staging, security, job wiring/dispatch and PostgreSQL failure propagation;
success-path job tests use processing/writing doubles. No complete import is claimed.
See [verification](VERIFICATION.md#coin-upload-to-job-integration--30-november-2026)
and the [current contract and gaps](../COIN_BATCH_RUNBOOK.md).

## 2026-11-30 — Review remaining Coin job implementation

Source review at `ffe4653` plus the uncommitted upload bridge on `feature/batch-testing`:
confirmed missing header handling, owner-wide first-ISIN fund selection, and the
absence of a transaction repository in the isolated launcher. These join the known
mapper, parent-ID and persistence gaps. Recorded concrete source pointers in
[Coin remaining work](../COIN_BATCH_RUNBOOK.md#remaining-implementation-work).
No application code changed or tests rerun for this review; prior results retain
their recorded scope. Import matching/posting/replay policies remain undecided.

## 2026-11-30 — Implement field mapping and review the full Coin path

At `ffe4653` plus the uncommitted bridge on `feature/batch-testing`, implemented
[`CoinRecordFieldSetMapper.mapFieldSet`](../../trade-batch-parent/trade-batch-core/src/main/java/com/trading/coin/batch/reader/mapper/CoinRecordFieldSetMapper.java)
for all 16 configured names. Strings remain exact; ISO dates/local times and exact
decimals parse after stripping outer whitespace; blank typed fields remain null.
Invalid typed fields produce aggregated safe `BindException` errors. Other export
formats, headers and business/posting validation remain explicit gaps.

**T:** 18 focused parsing cases passed; the full fresh-copy reactor passed **245 tests**,
with 232 build inputs matching the checkout. The user's follow-up requested a detailed
completion review. Three isolated synthetic probes reproduced a completed job with
print-only writers/no portfolio writes, header-as-data failure, and raw CSV leakage
through Batch exception wrapping/logging. Raw-row JDBC exit-message storage was not
established because that message was truncated. The probes remain outside the repository.

**C/I:** Recorded missing parent IDs, ambiguous broker/fund selection, uninvoked
validation, posting-status gaps, unused audit/identity schema, UI option/receipt
mismatch, and future duplicate-parent/partial-chunk-write risks. Review did not
implement persistence or choose policy. See [completion review](VERIFICATION.md#detailed-completion-review--30-november-2026)
and [verification evidence](VERIFICATION.md#coin-field-mapper-and-detailed-review--30-november-2026).

## 2026-11-30 — Reject missing funds and make Coin files atomic

At `ffe4653` plus existing uncommitted work on `feature/batch-testing`, the user
selected missing-fund rejection, runtime class-based Spring dispatch and whole-file
atomicity. **C:** the processor now requires existing masters, sets the existing
fund ID on transactions and rejects a returned fund under another account. The
former auto-creation branches and their empty-Optional crash are removed; ambiguous
owner-wide ISIN and broker/folio/plan identity remain open.

**C:** `CoinRecordWriter` flattens row outputs; `CoinRecordOutboundClassifier` uses
Spring `SubclassClassifier` and `ClassifierCompositeItemWriter` dispatches each
runtime type. Grouping replaces the former cross-type interleaving. A single
`CoinFileImportTasklet` invocation uses one JDBC transaction for the entire file,
flushing batches of 100 without committing. Checked failures and detected stops
roll back too. Reader stream/listener lifecycle is explicitly registered; completion
logging now reports status rather than declaring read rows successful on failure.

**T:** 18 focused cases and the complete **261-test** reactor passed. H2 and
PostgreSQL JDBC probe writers demonstrate one commit for 251 records, invisibility
of early batches before commit, and full rollback after late failures with durable
failure metadata. H2 additionally covers malformed input and stop rollback. All 236
captured build inputs match. Production writers remain print-only, so these checks
verify the transaction boundary rather than completed portfolio persistence.
See [contract and remaining gaps](../COIN_BATCH_RUNBOOK.md#missing-funds-runtime-routing-and-whole-file-atomicity)
and [verification evidence](VERIFICATION.md#coin-classification-and-whole-file-atomicity--30-november-2026).

## 2026-11-30 — Persist Coin transactions and verify the real upload path

At `ffe4653` plus existing uncommitted work on `feature/batch-testing`, the user
requested review items 1 and 7: the real transaction writer and persistence tests.
**C:** the launcher now registers `transactions(ownerUserId)` and the writer saves
through that repository inside the existing whole-file transaction. SQL/contracts
and schema stay in their existing modules. Database exceptions are sanitized before
Batch handles them; parser-level raw-row leakage remains a separate gap.

**C/T:** Batch restart is disabled because staging is deleted. Confirmed rolled-back
failures are retried by fresh whole-file upload after correcting the input/master
cause. Real PostgreSQL tests prove both corrected-file and identical-file-after-master-
reconciliation retry. Successful re-uploads and duplicate rows still insert duplicates;
item-5 protection was not implemented, and tests explicitly characterize this gap.

**T:** 16 focused tests and the full **273-test** reactor passed. Ten new production-path
PostgreSQL cases use real owner-scoped repositories and writer: exact BUY/SELL facts,
251-row single commit, ownership/spoofing checks, missing-fund/parse/DB failure after
prior writes, whole-file rollback, safe writer errors, staging cleanup and fresh-upload
retry. A genuine NOT NULL failure at row 151 rolls back 150 prior successful inserts;
identity-sequence gaps confirm attempted writes without implying committed rows.
All 238 build inputs matched the fresh-copy full run, which had no JaCoCo mismatches.
No production data or services were changed. See [current persistence contract](../COIN_BATCH_RUNBOOK.md#persistence-and-retry-verification)
and [verification scope](VERIFICATION.md#coin-real-portfolio-persistence--30-november-2026).

## 2026-11-30 — Identify Coin uploads by owner and original filename

At `ffe4653` plus uncommitted work on `feature/batch-testing`, the user requested
filename job parameters to prevent repeat execution and confirmed the approach.
**C:** `filename` and authenticated `LOGGED_IN_USER` identify the job instance;
`inputFile` is non-identifying and random `uploadId` is removed. REST passes a
validated basename independently of its generated staging path. Completed/running/
unsafe restart conflicts return 409 without leaking source values.

This supersedes disabled Batch restart: failed instances now restart through fresh
upload staging with the same identity, and saved reader position is disabled so the
whole file starts over. Completed same-name uploads are rejected even if bytes
change; another owner has an independent identity. Different names and within-file
repeated rows still require transaction-level identity, and `PROCESSING` to `COMPLETE`
updates remain unimplemented. Old UUID-based metadata is not retroactively matched.

**T:** 34 focused cases and the full **284-test** reactor passed. Real PostgreSQL
checks prove completed-file rejection without extra execution/inserts, owner isolation,
non-identifying temporary paths and same-instance failed retry after rollback.
Synthetic running/UNKNOWN/ABANDONED metadata is blocked; multi-process races were
not tested. All 239 build inputs matched the isolated full run, without JaCoCo class
mismatch warnings. No production data or services changed. See [filename identity](../COIN_BATCH_RUNBOOK.md#filename-job-identity)
and [verification scope](VERIFICATION.md#coin-filename-job-identity--30-november-2026).

## 2026-12-01 — Simplify Zerodha upload to file only

Started clean at `6d2d0054e269d8ba8e7c4fc0027f2c82ae53bbee` on
`feature/batch-testing`; findings include this task's uncommitted UI changes.
The user directed removal of broker account, export start/end dates, CSV date format,
completed-order posting choices and manual fund matches; Spring Batch owns these.

**C:** [CoinUploadForm](../../trade-ui/src/components/CoinUploadForm.jsx) now keeps
only file confirmation and Import/Cancel controls, removing upload lookup requests
and option validation. [api.js](../../trade-ui/src/api/api.js) sends only the file.
The form and [MutualFundTransactions.imported](../../trade-ui/src/components/MutualFundTransactions.jsx)
accept the existing 204 response instead of dereferencing the removed JSON receipt;
success shows filename/completion, retaining error/pending states and refresh callbacks.
Backend processing is unchanged and its documented matching/header/posting gaps remain.

**T:** All 119 frontend tests and the Vite production build passed. The sandbox
initially blocked the production-server test's loopback port; the approved rerun
passed. No live browser-to-batch upload or Maven rerun; no services/data changed.
See [UI contract](../COIN_BATCH_RUNBOOK.md#ui-and-packaging) and
[verification](VERIFICATION.md#file-only-coin-upload-ui--1-december-2026).

## 2026-12-01 — Skip the Coin export header

At `6d2d0054e269d8ba8e7c4fc0027f2c82ae53bbee` on `feature/batch-testing`, preserved
the prior uncommitted upload UI/docs changes. The user's runtime log showed the
CSV header reaching typed mapping on line 1; the reader had no header-skip setting.

**C:** [CoinBatchConfiguration.coinRecordFileItemReader](../../trade-batch-parent/trade-batch-core/src/main/java/com/trading/coin/batch/config/CoinBatchConfiguration.java)
now uses Spring Batch `setLinesToSkip(1)`, as requested. Each input needs one header
line; data mapping and whole-file retries start after it. Header names/order are
not validated. Existing integration fixtures now include the header.

**T:** [CoinCsvReaderTest](../../trade-batch-parent/trade-batch-core/src/test/java/com/trading/coin/CoinCsvReaderTest.java)
reproduced the failure before the fix and passed four cases afterwards (LF/CRLF,
both data rows, retry, malformed line 2). Full `mvn -o verify -Pdev` passed **286 tests**,
including PostgreSQL persistence/rollback/retry, with no failures/skips or JaCoCo
class mismatch warnings. No application data changed or service restarted.
See [header contract](../COIN_BATCH_RUNBOOK.md#csv-header) and
[verification](VERIFICATION.md#coin-csv-header-skip--1-december-2026).

## 2026-12-01 — Parse required Coin export dates and AM/PM times

At `6d2d0054e269d8ba8e7c4fc0027f2c82ae53bbee` on `feature/batch-testing`, preserved
the uncommitted file-only UI and header fixes. The user confirmed that `trade_date`
is always `DD/MM/YYYY` and `ordered_at` is always `hh:mm AM/PM`; neither is nullable.

**C:** [CoinRecordFieldSetMapper](../../trade-batch-parent/trade-batch-core/src/main/java/com/trading/coin/batch/reader/mapper/CoinRecordFieldSetMapper.java)
replaces ISO parsers with strict `dd/MM/uuuu` / `hh:mm a` formatters using English
AM/PM, retaining outer-whitespace stripping. Missing dates/times raise safe
required-field errors; malformed values keep safe type errors. Decimal/null and
raw text handling remain unchanged. This supersedes the November ISO-only/null
date-time contract; see [source field mapping](../COIN_BATCH_RUNBOOK.md#field-mapping).

**T:** The regression reproduced the old parser failure; 36 focused cases passed
after correction, including noon/midnight, leap dates and required fields. Full
`mvn -o verify -Pdev` passed **304 tests**, including PostgreSQL persistence of
`01/12/2026,03:55 PM` as `2026-12-01T15:55`, late malformed/blank date/time rollback
and corrected retry. No failures/skips or JaCoCo mismatches; no live restart/import.
See [verification](VERIFICATION.md#coin-export-datetime-format--1-december-2026).

## 2026-12-02 — Create missing Coin funds from brokerage facts

Started clean at `8bd66e054bc21d4b2a92a15f944713c18968d0bc` on
`feature/batch-testing`; findings include this task's uncommitted changes.
The user superseded missing-fund rejection: brokerage exports are authoritative
for creation. The user also requires explicit Java types, never `var`; this is
retained in [AGENTS.md](../../AGENTS.md).

**C:** [CoinRecordProcessor](../../trade-batch-parent/trade-batch-core/src/main/java/com/trading/coin/batch/processor/CoinRecordProcessor.java)
uses lazy resolve-or-create by owner-scoped ISIN. Its `createFund` saves the matched
broker account ID, source ISIN, scheme name, plan and folio, then uses the returned
persistent ID in the transaction. Saving immediately makes the fund visible to
later rows in the same file transaction; creation failures use sanitized diagnostics.
Existing funds are reused, and missing accounts/account mismatches remain errors.
The processor and its unit tests now use explicit types throughout.
See the [current contract](../COIN_BATCH_RUNBOOK.md#missing-funds-runtime-routing-and-whole-file-atomicity).

**U:** Owner-wide first-match ISIN ambiguity, cross-process creation races and
transaction-level deduplication remain open. This change does not update existing
fund metadata or create missing broker accounts. No application database or service
was changed; no commit or push was requested.

**T:** Full `mvn -o verify -Pdev` passed **308 tests**, with no failures, errors
or skips, including seven processor cases and 22 real PostgreSQL persistence cases.
New coverage verifies brokerage field mapping/generated-ID linkage, one new fund
reused across 251 rows, owner-isolated creation for a foreign-only ISIN, and rollback
of both fund and transactions followed by a successful same-filename retry.
The sandbox attempt failed at Mockito JVM attachment; the approved external rerun
passed. `git diff --check` passed. No live browser upload was performed.

## 2026-12-02 — Audit unused tables and prepare V16 retirement

Reviewed `8bd66e054bc21d4b2a92a15f944713c18968d0bc`, branch
`feature/batch-testing`, preserving the prior uncommitted Coin fund-creation changes.
The user requested a code-reference audit of 23 tables and a new schema version.

**C:** The [complete table review](DATA_MODEL.md#table-retirement-review--2-december-2026)
identifies seven retired tables: five Coin tables, `mutual_fund_order` and
`spring_ai_chat_memory`. Three Coin tables were already dropped by V15.
`ledger_balances` remains mapped by `LedgerBalances` and is retained; Flyway
history is framework-owned and retained. The other 14 tables have active consumers.

[V16](../../trade-repository/src/main/resources/db/migration/V16__remove_unused_coin_order_and_chat_tables.sql)
locks/checks existing candidates and refuses nonempty tables before any drops.
Dependency-ordered RESTRICT drops preserve unexpected external objects by failing
and rolling back. V1–V15 are unchanged; no live migration was applied.

**T:** `mvn -o -pl trade-rest -am test -Dtest=PostgresUnusedTableMigrationTest
-Dsurefire.failIfNoSpecifiedTests=false` passed all three PostgreSQL cases:
V15-to-V16 migration/Flyway validation/no-op rerun, preservation of active/framework
tables, refusal of nonempty chat memory, and rollback for an external view dependency.
The initial sandbox run could not access Docker; the approved external rerun passed.
The fixture uses real V2/V3/V5–V15 DDL and the V4 chat-table DDL, excluding unrelated
vector/extension setup; this is not proof of a complete fresh V1–V16 installation.

**U:** No live schema/history, row counts or external consumers were inspected.
Nonempty historical records need archival/disposition; V16 does not infer permission
to delete them or bypass earlier migrations. No service restart, commit or push.

## 2026-12-02 — Standalone retirement drop script

At the same `8bd66e0` checkout, preserving existing uncommitted work, added
[scripts/drop_retired_tables.sql](../../scripts/drop_retired_tables.sql) at the
user's request. It wraps the exact V16 retirement block in BEGIN/COMMIT with
an explicit public search path. All seven candidate names, empty-table guards,
locks and dependency-ordered RESTRICT drops are unchanged. It does not update
Flyway history or authorize bypassing pending migrations.

**T:** Verified the script's DO block matches V16 byte-for-byte and
`git diff --check` passed. V16's three PostgreSQL tests passed in the preceding
task; the standalone wrapper was not executed against a database. No live changes.

## 2026-12-02 — Upstox historical candle SDK service

Reviewed `9806c6257492e2f401b8ac203b0b7877ca7a58f0` on `feature/batch-testing`.
Preserved the pre-existing uncommitted change to `PostgresTestDatabase.java`.
The user requested SDK 1.30 in `trade-model`, a new response object there, and
a Spring service in `trade-repository` for configurable SENSEX/day/1 requests.

**C:** [Service and configuration](../../ARCHITECTURE.md#upstox-historical-candle-service--2-december-2026)
use today's and yesterday's Asia/Kolkata calendar dates, raw instrument keys
encoded once by the SDK, a dedicated OAuth client and external credentials.
The typed response preserves offset timestamps and decimal/integer precision.
SDK bytecode and HTTP-interceptor tests showed V3 uses no auth scheme and Accept
`*/*`; explicit JSON/Bearer headers correct the supplied sample's missing headers.
All new Java declarations use explicit types. No new endpoint, persistence or job.

**T:** SDK resolution/model compilation passed after approval to write Maven's
cache outside the sandbox. Initial tests caught the Accept and Authorization
differences; both were fixed. The all-module
`mvn -o verify -Pdev -Dtest=UpstoxHistoricalCandleServiceTest,RestWorkspaceStartupTest -Dsurefire.failIfNoSpecifiedTests=false`
passed 19 selected tests (18 service, 1 REST scan). The service tests use the real
SDK and intercepted responses, with no sockets or live calls. Covered request path
and headers, alternate settings, date boundaries, all candle fields, high numeric
precision, empty/malformed data, missing credentials and sanitized HTTP failures.
`git diff --check` passed; no `var` was added.

**R:** After the user supplied credentials and authorized their use, a separate
read-only live call through the new service succeeded. Credentials were held only
in the child process environment, not saved to source/configuration/log files.

**U:** Full regression/PostgreSQL tests were not run; the unrelated existing test
helper edit was left intact. No database update, service restart, commit or push.

### Follow-up — local Upstox properties

The user explicitly requested storing the supplied token in the repository module's
main resources folder. Created local `trade-repository/src/main/resources/upstox.properties`
with owner-only permissions and added its exact path to `.gitignore` before writing
credentials. The service now uses optional `@PropertySource` to load it. The file
also holds instrument/unit/interval settings. Token values remain absent from
tracked source, documentation and test fixtures. Built artifacts include this local
resource and therefore contain credentials; no artifacts were published.

**T/R:** Repeated the selected-test reactor verification after adding property loading:
19 tests passed and every module built. A separate Spring-context smoke check
confirmed the local property source contains a token and the service initializes,
without printing credentials or calling the API again. `git check-ignore` confirmed
exclusion and `git diff --check` passed. The unrelated test-helper edit is preserved.

### Follow-up — use SDK domain types directly

At `9806c6257492e2f401b8ac203b0b7877ca7a58f0` plus the existing uncommitted work,
the user explicitly superseded the custom response model: use the Upstox SDK
classes and supplied `HistoryV3Api.getHistoricalCandleData1` pattern.
`UpstoxHistoricalCandleService.fetchHistoricalCandles` now returns the exact SDK
`GetHistoricalCandleResponse`, exposing SDK `HistoricalCandleData` and candle
arrays directly. Deleted the custom `HistoricalCandleResponse` source and mapper.
Token/property loading, explicit types, dedicated OAuth client, date calculation,
precision configuration and the verified Accept/Bearer headers remain.

**T:** All reactor modules passed `mvn -o clean verify -Pdev
-Dtest=UpstoxHistoricalCandleServiceTest,RestWorkspaceStartupTest
-Dsurefire.failIfNoSpecifiedTests=false`: 13 selected tests (12 service, 1 REST
scan), zero failures/errors/skips. The clean build removes stale custom-model
bytecode. Tests verify SDK response identity and original candle shape instead of
custom domain validation. `git diff --check` passed. No new live API call or full
regression run; existing unrelated test-helper changes remain untouched.

## 2026-12-03 — Repair REST PostgreSQL test-container lifetime

Investigated `9806c6257492e2f401b8ac203b0b7877ca7a58f0` on
`feature/batch-testing`, including staged Upstox SDK/service/documentation work
and a staged `PostgresTestDatabase.java` edit. Preserved unrelated staged changes.

**C:** [PostgresTestDatabase.container](../../trade-rest/src/test/java/com/trading/support/PostgresTestDatabase.java)
returned a container from inside try-with-resources, closing it before JDBC URL
lookup. Removed the premature close so cached containers survive for the test JVM
and Testcontainers manages cleanup. All locals in this helper now use explicit
types. Existing direct-data-source and Spring dynamic-property consumers need the
same lifetime; production repositories and REST APIs did not require changes.

**T:** With Docker available, `PostgresBrokerAccountUniquenessTest` reproduced
three mapped-port errors before the fix and passed all three unchanged tests after
it. Full `mvn -o clean verify -Pdev` then passed all nine reactor projects and
**323 tests**, including **247 REST tests**, with zero failures/errors/skips or
JaCoCo class mismatches. See [commands, logs and limits](VERIFICATION.md#rest-postgresql-test-container-lifetime-repair--3-december-2026).

**Environment:** The sandbox initially blocked Mockito attachment; the external
rerun found Docker stopped. Starting Docker Desktop enabled disposable PostgreSQL
tests. No application database was used, no application service was restarted,
and no commit or push was performed. `git diff --check` passed.

## 2026-12-03 — Persist shared Upstox historical candles

Started at `0ee617cf7f9ae588442fac409c251c0fdb4ef1cf` on `feature/batch-testing`,
preserving the uncommitted REST-repair learning entry. The user requested both a
table and saving fetched responses, and explicitly chose shared market data with
no user/account association.

**C:** [V17 and column mapping](DATA_MODEL.md#shared-upstox-historical-candles--3-december-2026)
define `upstox_historical_candle`: request instrument/unit/interval plus the seven
array values (timestamp, open, high, low, close, volume, open interest) and write
time. The composite instrument/unit/interval/timestamp key prevents duplicates;
NUMERIC retains exact prices and TIMESTAMPTZ retains the instant. India market
dates must be derived in Asia/Kolkata, not from the UTC date.

[UpstoxHistoricalCandleService.fetchHistoricalCandles](../../trade-repository/src/main/java/com/trading/repository/market/UpstoxHistoricalCandleService.java)
now validates a successful complete response, saves via
[JdbcUpstoxHistoricalCandleRepository.saveCandles](../../trade-repository/src/main/java/com/trading/repository/market/JdbcUpstoxHistoricalCandleRepository.java),
then returns the original SDK response. The JDBC repository validates/matches
array values, uses bound SQL and refreshes existing rows with ON CONFLICT.
One response saves atomically after the HTTP call; malformed rows or database
failures leave existing data unchanged. Empty responses do not erase history.
No custom response model, owner scope, new endpoint, scheduling or dependency.

**T:** The 34 focused tests and full `mvn -o clean verify -Pdev` passed. The full
build passed all nine projects and **344 tests**, zero failures/errors/skips or
JaCoCo class mismatches. PostgreSQL cases cover mapping, precision, timezones,
series identity, repeat refresh, invalid rows, transactional insert/update
rollback and retry. `git diff --check` passed. See [verification](VERIFICATION.md#shared-upstox-candle-persistence--3-december-2026).

**U:** V17 tests isolate the migration with an explicit V16 baseline in disposable
PostgreSQL; a fresh V1–V17 installation and deployed migration history remain
unverified. Application Flyway stays disabled; V17 must be deployed before saving
nonempty responses. No live API request, application database migration, service
restart, commit or push was performed.

## 2026-12-04 — Generated primary key for Upstox candles

Investigated `14956c08b9d993ea32f44e75d5f8df1e642e6975` on
`feature/batch-testing`; preserved the existing staged V16 edit.

**C:** [V18](../../trade-repository/src/main/resources/db/migration/V18__upstox_historical_candle_id.sql)
adds `id BIGINT GENERATED ALWAYS AS IDENTITY` as primary key, retaining the former
instrument/unit/interval/time primary key as a unique constraint. V17 and the
JDBC writer remain unchanged; ON CONFLICT still targets the natural key.
See [schema contract](DATA_MODEL.md#shared-upstox-historical-candles--3-december-2026).

**T:** `mvn -o -pl trade-rest -am test -Dtest=PostgresUpstoxHistoricalCandleTest
-Dsurefire.failIfNoSpecifiedTests=false` passed 15 tests, zero failures/errors/skips.
The disposable PostgreSQL tests seed V17 before upgrading to V18, check generated
existing IDs and subsequent IDs, primary-key metadata, uniqueness enforcement,
stable IDs on refresh, and existing persistence/rollback behavior. The first run
was blocked by sandbox Docker socket access; the approved external rerun passed.
Log: `/tmp/upstox-id-tests.log`. `git diff --check` passed.

**U:** No full reactor regression or application database migration was performed.
Flyway remains disabled in application configuration. No commit or push.

## 2026-12-04 — Rename candle primary key to candle_id

At `14956c08b9d993ea32f44e75d5f8df1e642e6975` on `feature/batch-testing`,
the user changed the pending V18 migration's generated primary key from `id` to
`candle_id` and reported renaming the table column. Preserved that migration edit
and the staged V16 change. This supersedes the column name in the preceding entry.

**C:** Updated `PostgresUpstoxHistoricalCandleTest` SQL and primary-key assertions
and the current schema/index/migration documentation to use `candle_id`.
`JdbcUpstoxHistoricalCandleRepository` needs no change: inserts omit the generated
column and upserts use the four-column natural unique key.

**T:** Re-ran `mvn -o -pl trade-rest -am test
-Dtest=PostgresUpstoxHistoricalCandleTest -Dsurefire.failIfNoSpecifiedTests=false`
with Docker access: all 15 PostgreSQL tests passed, zero failures/errors/skips.
Verified V17-to-V18 backfill, generated candle IDs, primary key, duplicate rejection
and ID preservation on refresh. `git diff --check` passed.

**U:** The user-reported application database rename was not independently
inspected. No application database changes, commits or pushes performed.

## 2026-12-04 — Nullable candle foreign keys for fund records

At `14956c08b9d993ea32f44e75d5f8df1e642e6975`, the user confirmed foreign keys
and nullable columns for both fund transaction and valuation tables. Preserved
the pending V18 candle_id rename, preceding test/documentation changes and staged
V16 edit.

**C:** [V19](../../trade-repository/src/main/resources/db/migration/V19__mutual_fund_candle_references.sql)
adds nullable BIGINT candle_id foreign keys and nonunique indexes to
mutual_fund_txn and mutual_fund_value. Default NO ACTION protects referenced
candles. Existing rows remain null; no backfill, Java/API relationship mapping or
automatic matching is implemented. Existing repository writes omit this column.

**T:** `mvn -o -pl trade-rest -am test
-Dtest=PostgresMutualFundCandleMigrationTest,PostgresUpstoxHistoricalCandleTest
-Dsurefire.failIfNoSpecifiedTests=false` passed all 17 tests with no failures,
errors or skips. New tests use actual V3/V17/V18 table definitions and isolate
V19 via a test-only baseline; verify existing/new null rows, valid shared links,
invalid reference rejection, blocked parent deletion, unlinking and repeat
migration. Log: `/tmp/fund-candle-tests.log`. `git diff --check` passed.

**U:** Full migration-chain/regression and application database deployment were
not performed. No commit, push or service restart.


## 2026-12-04 — Link candles during manual and Coin creation

Baseline `14956c08b9d993ea32f44e75d5f8df1e642e6975`, branch
`feature/batch-testing`, preserving the staged V16 edit and pending V18/V19 work.
The user approved optional NULL fallback on missing candles/Upstox failure and
explicitly included the Coin CSV Spring Batch job.

**C:** [Creation flow and transaction boundaries](../../ARCHITECTURE.md#optional-candle-linking-on-fund-creation--4-december-2026)
now use `MutualFundCandleService.resolveCandleId`, after ownership validation for
manual creation, and in `CoinRecordMutualFundTxnWriter` for imports. The benchmark
is the configured instrument (default SENSEX), always days/1, matching txnDate or
valueAsOfDate in Asia/Kolkata. No nearest-day fallback. The SDK-returning no-argument
fetch retains its contract. Models and both JDBC repository variants map candleId;
HTTP DTOs remain unchanged. Owner-scoped date edits clear a stale candle link.

Candle writes use JDBC transactions explicitly because REST's default manager is
JPA while Coin's file transaction is JDBC. Optional enrichment uses REQUIRES_NEW;
errors are caught after its rollback so the financial transaction stays usable.
Shared candles may remain after a failed file. Financial writes retain whole-file
rollback. The isolated per-file writer caches IDs and NULL results by date, and a
retry starts a fresh cache. No external HTTP calls were made by the tests.

**U:** No application database migration, service restart, commit or push.
Existing rows are not backfilled. Deployment requires the V17–V19 schema. Global
repository saves map supplied candle IDs but do not independently call Upstox;
automatic enrichment is at the manual POST and Coin writer entry points.

**T:** Final `mvn -o clean verify -Pdev` executed 353 tests: 351 passed,
2 failures, 0 errors/skips. All candle/service, controller, owner, Coin persistence
and batch tests passed, including exact-date requests/India timezone matching,
manual and CSV ID stamping, null fallback, per-file date caching, independent
candle SQL rollback, financial rollback/retry, and clearing a link after a date
edit. Existing H2 fixtures gained the nullable columns; MVC slices gained the new
service mock. The earlier focused run passed before the explicit JDBC manager
adjustment; the final full run verified that adjustment.

The only final failures are `PostgresUnusedTableMigrationTest`:
`nonemptyTableAbortsWithoutDroppingAnyRetiredTable` and
`dropsOnlyRetiredTablesAndPreservesFrameworkAndApplicationTables`. The pre-existing
staged V16 change removes spring_ai_chat_memory from the retirement candidates;
the old tests still require it to be checked/dropped. This unrelated staged edit
was preserved. REST packaging and aggregate coverage were not completed because
the reactor stopped at those failures. Log: `/tmp/candle-link-full-verify.log`.
`git diff --check` passed.


## 2026-12-04 — Standalone historical candle backfill

Baseline `14956c08b9d993ea32f44e75d5f8df1e642e6975` plus the pending candle schema,
creation-linking work and preserved staged V16 edit. The user requested a script
to fetch historical candles and link existing transaction/valuation rows by date.

**C:** [Launcher and runbook](../../DEPLOYMENT_ARCHITECTURE.md#historical-candle-backfill) use the new
`CandleIdBackfill` administrative entry point in trade-repository, reusing the
existing SDK service. No module/dependency changes or Boot/Batch startup. Explicit
environment credentials select the database; all owners' NULL links are eligible.
Default benchmark is SENSEX; the operator can set the same instrument as their app.
Dates are deduplicated, optional bounds are inclusive, and each date's two table
updates commit together. Existing links are preserved. A failed/missing candle
leaves NULL and continues; link SQL failures stop after rolling back that date.
A rerun skips completed links. Preview performs no HTTP calls or writes. Exit 2
means unresolved dates; exit 1 is a fatal/configuration/interruption failure.

**T:** `mvn -o -pl trade-rest -am test
-Dtest=PostgresCandleIdBackfillTest,PostgresUpstoxHistoricalCandleTest
-Dsurefire.failIfNoSpecifiedTests=false` passed 22 tests with zero failures/errors/
skips. Synthetic SDK responses and disposable PostgreSQL verify matching, preview,
ranges, per-date deduplication, null retention, preserved IDs, per-date atomicity
and retry. Reactor compile/runtime-classpath resolution, shell syntax and help
were checked. The launcher invalid-argument check exits before database access.
Logs: `/tmp/candle-backfill-tests.log`, `/tmp/candle-backfill-launcher-test.log`.
`git diff --check` passed. Full reactor tests were not repeated; the prior V16/test
mismatch remains documented in the preceding entry.

**U:** No application database connection/update, live API fetch, migration,
restart, commit or push performed. No existing nonnull links are repaired.

## 2026-12-04 — Nifty 50 default and per-call instrument selection

Investigated clean `70821638b661270d6e27c1993b27469815310eb3` on
`feature/batch-testing`; changes in this task are uncommitted.

**C / user decision:** The user requested Nifty 50 and instrument parameters,
then explicitly confirmed storing `NSE_INDEX|Nifty 50` in the database. The
[service](../../trade-repository/src/main/java/com/trading/repository/market/UpstoxHistoricalCandleService.java)
now defaults to that key and accepts raw/encoded per-call keys through
`fetchHistoricalCandles(String)` and `fetchDailyCandleId(String, LocalDate)`.
Both forms normalize to raw keys before SDK, persistence and lookup; the SDK
produces `NSE_INDEX%7CNifty%2050` in the URL. Existing methods still use the final
configured instrument and per-call selection never changes that default.
Updated the ignored local instrument setting and backfill help/runbook to Nifty
50; explicit external overrides remain supported. Existing saved rows/links are
unchanged. See [contract details](../../ARCHITECTURE.md#parameterized-candle-instruments--4-december-2026).

**T:** Clean selected-test Maven verification passed all nine projects and 60
tests: 36 service, 19 PostgreSQL candle, 4 backfill and 1 startup. Verified exact
URL encoding, shared row/ID identity for raw/encoded keys, correct per-call lookup
and invalid-input rejection. The sandbox blocked Mockito attachment; approved
external execution passed, and a clean rerun cleared stale coverage warnings.
Shell syntax/help and `git diff --check` passed. See
[verification and command](VERIFICATION.md#parameterized-candle-instruments--4-december-2026).

**U:** Full regression tests, live API fetching, application database writes,
migrations and service restart were not performed. No commit or push.

## 2026-12-04 — Separate SENSEX and Nifty 50 links for manual and CSV creation

Baseline `70821638b661270d6e27c1993b27469815310eb3` on `feature/batch-testing`,
preserving the preceding uncommitted parameterization changes. The user clarified
that both benchmarks must be stored and linked, explicitly requesting the existing
financial-table candle_id be renamed SENSEX_CANDLE_ID and a NIFTY50_CANDLE_ID added.
This supersedes the preceding default-only/manual single-reference behavior.

**C:** [V20](../../trade-repository/src/main/resources/db/migration/V20__separate_benchmark_candle_references.sql)
uses unquoted PostgreSQL sensex_candle_id/nifty50_candle_id on both financial
tables. It preserves original SENSEX references, moves existing Nifty 50 references
to the new column, and refuses other linked instruments before changing schema.
Models and both JDBC variants map both IDs. [Dual enrichment](../../ARCHITECTURE.md#separate-sensex-and-nifty-50-references--4-december-2026)
explicitly fetches BSE_INDEX|SENSEX and NSE_INDEX|Nifty 50 for the record's India-local
date, independent of configured single-instrument defaults. Each fetch/save uses
its own JDBC REQUIRES_NEW transaction; a failure leaves only that reference NULL.
Manual POST handlers and the Coin writer stamp both results; the file writer
caches pairs (including missing results) per date. Owner-scoped date edits clear
both. No HTTP DTO/module/dependency changes.

The [backfill script](../../DEPLOYMENT_ARCHITECTURE.md#historical-candle-backfill) now requires V20, fills either
missing link independently, preserves nonnull references, commits both financial
table updates per date together, and reports dates still missing either link.
Its former single-instrument environment option no longer selects a benchmark.

**T:** Targeted nine-project build passed 43 PostgreSQL tests. Final full clean
verification ran 388 tests: 386 passed, 2 pre-existing V16 retirement failures,
zero errors/skips. All dual-reference/migration/manual/CSV/backfill tests passed.
The initial test-only SQL loader error on a DO block was fixed by applying V20
through Flyway. See [commands and limitations](VERIFICATION.md#dual-benchmark-references--4-december-2026).
Shell syntax/help and `git diff --check` passed.

**U:** V20 is prepared and tested, not applied to an application database. Stop
old writers and apply V20 before deploying the new code; startup Flyway remains
disabled. No live API call, application backfill, restart, commit or push.

## 2026-12-04 — Fund value history compared with a selectable benchmark

Investigated clean `c80ea0bf43e634bf464df188f3a856f2b13ec319` on
`feature/batch-testing`; this feature's changes are uncommitted.

**User decision / C:** After reviewing the proposed approach, the user approved
SENSEX/NIFTY50 plus Open/High/Low/Close selectors, default SENSEX Close indexed to
100, and an Actual values option. The baseline is the first shared positive
fund/selected-price observation within the current date range. This compares
relative total value, including deposits/withdrawals, not investment performance.
Actual mode keeps fund/net investment in rupees and the benchmark on a separate
points axis. Missing candles remain gaps; no common base has an explicit empty
comparison state. See [contract and source links](CONTRACTS_AND_UI.md#value-history-benchmark-comparison--4-december-2026).

**C:** Existing analytics history now returns optional saved OHLC objects using
the two existing candle references. LEFT JOINs preserve valuation rows and the
explicit owner filter; instrument/unit/interval and India-local date checks prevent
wrong-date comparisons. Existing valuation JSON fields are retained. No new
schema, dependencies, fetching, or persistence behavior. Existing React/SVG
rendering is extracted into `ValueHistoryChart`; normalization and path geometry
are in `benchmarkHistory.js`.

**Verification:** Java application/test compilation, frontend production build,
and UI test-bundle compilation passed. Added API and UI test sources were **not
executed**, honoring the user's request to run tests themselves. No browser/live
service/database verification or deployment action. See [commands and scope](VERIFICATION.md#value-history-benchmark-chart--4-december-2026).

## 2026-12-04 — Show cumulative investment in Indexed to 100

Same baseline `c80ea0bf43e634bf464df188f3a856f2b13ec319` on
`feature/batch-testing`, preserving the preceding uncommitted chart/API work.
The user requested investment in the indexed view too.

**C:** [benchmarkChart](../../trade-ui/src/components/benchmarkHistory.js) now
scales cumulative BUY−ABS(SELL) investment to 100 using its positive balance on
the existing fund/benchmark baseline date, retaining purchases/sales before the
selected range. It plots a step line including transaction-only dates after the
baseline and includes investment in the shared axis extent. Range/benchmark/price
changes rebase all displayed series on the same date. Missing/zero/negative
starting investment gets an explanation; the fund/benchmark remain visible and
Actual values retains raw investment. Later zero/negative investment is supported
with a positive base. [ValueHistoryChart](../../trade-ui/src/components/ValueHistoryChart.jsx)
now exposes the investment legend and original/indexed tooltips in both modes.

**Verification:** Production UI build, UI test-bundle compilation and diff check
passed. Added/updated tests were not executed, honoring the user's preference.
No backend/schema/API changes, live-browser checks, commit or push in this
follow-up. [Contract](CONTRACTS_AND_UI.md#value-history-benchmark-comparison--4-december-2026).

## 2026-12-04 — Code review and explicit Java types throughout the repository

Reviewed `c80ea0bf43e634bf464df188f3a856f2b13ec319` on `feature/batch-testing`,
preserving the preceding uncommitted benchmark chart/API changes. The user
reiterated the explicit-type rule and requested removal of every `var` usage.

**C:** Replaced 311 inferred declarations in 48 Java files: 59 application and
252 test declarations. Examples include
[portfolio aggregation](../../trade-repository/src/main/java/com/trading/repository/impl/JdbcAnalyticsRepository.java),
[Coin job context/parameters](../../trade-batch-parent/trade-batch-core/src/main/java/com/trading/coin/service/CoinTransactionUploadJobService.java),
and [HTTP ownership tests](../../trade-rest/src/test/java/com/trading/security/SessionAndOwnershipTest.java).
Compiler-resolved types guided the replacements; generic variance, nullable
references and try-with-resources behavior were preserved. Source comparison
confirmed only type declarations/imports changed during this cleanup. No remaining
Java/JavaScript `var` keyword was found; CSS `var(...)` is unrelated and retained.
Static review of current chart/history API changes found no further blocker.

**Verification:** Full nine-project Maven application/test compilation passed
with test execution skipped, plus diff/source checks. No tests were run, per the
user's preference, and no deployment/database/Git publication action occurred.
See [review scope and evidence](VERIFICATION.md#explicit-java-types-and-source-review--4-december-2026).

## 2026-12-07 — P1 blocker review of the current checkout

Reviewed clean `0120e42a946f7a89359c605db06f236350c8cbb3` on
`feature/batch-testing`. Only handoff documentation was changed in this task.

**C/T:** Synthetic production-pipeline imports on disposable PostgreSQL confirmed
two Coin P1 defects: overlapping filenames or repeated rows insert the same order
twice, and owner-wide ISIN matching selects the first fund despite a different
source folio. A valid second account with the same ISIN is rejected even when its
correct fund exists. Filename replay protection remains the user's selected
contract; transaction identity is additionally required. See
[findings, source links and reproduction details](VERIFICATION.md#p1-blocker-review--7-december-2026).

**R:** The freshly packaged MCP JAR exits 1 with `ClassNotFoundException` because
its POM names `com.trading.mcp.server.TradeMcpServerApplication` while the class is
`com.trading.TradeMcpServerApplication`. This is a P1 MCP deployment blocker.

**T:** `mvn -o verify -Pdev` passed nine projects / 392 tests; UI tests passed 133
and the UI production build passed. Four temporary probe scenarios reproduced
the two Coin findings and their variants. These gaps remain despite passing
existing tests. Initial sandbox attachment/listener errors and stopped Docker
were environmental; permitted reruns after starting Docker Desktop passed.
The previously recorded V16 retirement test failures are no longer present.

No production fixes, application database inspection/write, live provider calls,
application restart, deployment, commit or push. Findings remain open. Temporary
probe and verification logs are referenced in the linked verification section.

## 2026-12-07 — Fixed MCP packaged main class and rebuilt the project

Baseline `0120e42a946f7a89359c605db06f236350c8cbb3` on `feature/batch-testing`,
preserving the preceding uncommitted review documentation. The user requested
the POM correction, a whole-project build and resolution of MCP issue 3.

**C:** [MCP POM](../../trade-mcp-server/pom.xml) now points to the existing
`com.trading.TradeMcpServerApplication`. This is the only product change;
module boundaries, dependencies and MCP contracts are unchanged.

**T:** Full `mvn -o -Pdev clean verify` passed nine projects / 392 tests, with zero
failures/errors/skips and no JaCoCo class mismatches. UI production build and
`git diff --check` passed. UI tests were not repeated for this POM-only fix.

**R:** Verified the rebuilt manifest/class and launched ordinary `java -jar`
with the dev profile, disposable PostgreSQL and an ephemeral loopback port.
Startup registered four tools and one resource; `/actuator/health` returned
HTTP 200 / UP. The temporary process and container were stopped after checking.
The earlier `PropertiesLauncher` workaround is no longer necessary. See
[commands, logs and scope](VERIFICATION.md#mcp-packaged-main-class-fix--7-december-2026).

Issue 3 is resolved; Coin issues 1 and 2 remain open. No application database
access/migration, live Upstox call, existing service restart, deployment, commit
or push. MCP client handshake and tool/resource invocation remain unverified.

## 2026-12-07 — Shared DB properties and MCP datasource refactor

Baseline `0120e42a946f7a89359c605db06f236350c8cbb3` on `feature/batch-testing`,
preserving the pending blocker review and MCP main-class fix. The user requested
that MCP share DB application properties with other modules, retain only its
own runtime/MCP properties and leave the build to them.

**C:** Added `db/application.properties` and dev/prod siblings in the existing
`trade-repository` dependency; REST, MCP and CLI import this one source. Dev/prod
URLs remain `postgresd/public` and `postgresp/public`; default remains dev.
Credentials require external `DB_USERNAME`/`DB_PASSWORD` or standard Spring
datasource overrides; REST/MCP credential fallbacks were removed. Shared JPA,
Flyway and SQL-init settings retain explicit schema management. REST-specific
mail/port/migration options and CLI job/metadata controls remain local.

**C:** `McpConfig` now only registers tools. Boot supplies the datasource and
JDBC templates; MCP's hard-coded Hikari settings are removed in favor of standard
property binding. Deleted DB-only MCP/CLI profile files; no dependency/module/API
change. The alternate Coin CLI scaffold was left unchanged. See
[configuration details](../../ARCHITECTURE.md#shared-database-configuration--7-december-2026).

**Verification:** Added five config-loading tests for profile selection,
overrides and required external credentials. No build, compilation, tests or
service startup executed, at the user's request. Static resource/import/key/XML
checks and `git diff --check` passed. A clean build must remove stale deleted
profile resources from targets. Prior 392-test and MCP startup results predate
this refactor. [Verification scope](VERIFICATION.md#shared-database-properties-refactor--7-december-2026).
No application database access, migration, live provider calls, commit or push.

## 2026-12-07 — Planned Coin account and folio identity fix

Inspected initially clean `main` at
`f7b2be91be3d2d3ace426b5e075359f6380c6e4a`. The user requested a Markdown plan
before implementing the wrong-folio P1 fix.

**C:** `CoinRecordProcessor.process` still selects the first matching owned
client account and calls owner-wide `findByIsin`; `OwnedFundRepository` still
returns one ISIN match without account/folio constraints. V12 allows the same
owner/client ID under different broker names. See the
[plan and concrete source links](../COIN_BATCH_RUNBOOK.md#account-and-fund-identity).

**Proposed, not approved:** Add an owner/account/ISIN candidate lookup, match folio
explicitly and reject ambiguity. Preserve creation from authoritative CSV facts
for genuinely missing complete identities and whole-file rollback. Plan consistency
and incomplete/placeholder identifier rules require approval. Cross-process fund
uniqueness, transaction deduplication and historical data repair remain separate.

**Verification:** Source/tests inspected; documentation links and diff whitespace
checked. No implementation, configuration or schema changes; no build, compilation,
test execution, database access or service startup. The issue remains open and
the plan lists regression cases and future user-run verification commands.

## 2026-12-07 — Implemented Coin identity fix and isolated the branch

Baseline `f7b2be91be3d2d3ace426b5e075359f6380c6e4a` with the preceding plan and
handoff changes preserved. The user approved implementation with all needed tests,
then requested that all changes move to a new branch. Work is now on
`fix/coin-folio-identity`; `main` remains at the baseline. No commit or push.

**C:** The approved [identity plan](../COIN_BATCH_RUNBOOK.md#account-and-fund-identity) is implemented
in `CoinRecordProcessor` and both JDBC fund repositories. Account/ISIN candidate
lookup preserves ownership and all folios; matching requires one account and one
exact folio, rejects ambiguous/incomplete identities and conflicting plans, and
preserves immediate creation of genuinely missing funds within whole-file rollback.
The old `findByIsin` remains compatible for other callers. No schema/API/UI change.

**T:** The two PostgreSQL regression tests failed against the old processor with
wrong-folio persistence and a valid second-account HTTP 500, then passed after
the fix. All 127 focused tests passed. Full clean Maven verification passed all
nine projects / 450 tests with no failures/errors/skips. Processor coverage is
70/70 lines and 50/50 branches. The first full run exposed an incomplete benchmark
test fixture; supplying its CSV folio/plan restored the unchanged benchmark checks.
See [commands, logs and limits](VERIFICATION.md#coin-account-and-folio-identity-fix--7-december-2026).

**R:** The configured Java 25 home was no longer installed. Tests ran on installed
JDK 27, preserving the POM's Java 25 source/target. At the user's request, updated
only Java home/PATH exports in `~/.zshrc`, with a backup; a fresh interactive login
shell confirmed Java/Maven use JDK 27. Existing terminals must reload their profile.

Transaction deduplication remains P1. Cross-process fund creation uniqueness,
legacy reconciliation and historical wrong-link repair remain separate work.
No live financial database/provider access, migration, deployment or existing
service restart. Documentation checks passed; frontend checks were not rerun.

## 2026-12-07 — Consolidated repository Markdown

The user requested consolidation of all Markdown and then asked to continue.
Started on `fix/coin-folio-identity` at `f7b2be9` with the prior pending changes;
observed HEAD `7e7d079` during the task and preserved its implementation plus the
existing working documentation. `main` remains at `f7b2be9`; no commit/push by this task.

**C:** Consolidated 22 source Markdown files into 11 canonical documents. Use the
[single reading map](../PROJECT_UNDERSTANDING.md#reading-map). Architecture contains
components and legacy batch; operations contains macOS installation and candle
backfill; data model contains migration operations; workflows contains analytics
and access gaps; the Coin guide contains schema mapping, requirements, approved
identity rules, regression matrix and future review checklist. Superseded source
files were removed after merging their distinct content and rewriting cross-links.
Dated learning/verification and JSON catalog evidence remain; `AGENTS.md` is unchanged.

Corrected stale current-state statements about missing funds, account/folio matching,
credentials, benchmark comparison and dual candle links. Also documented that the
deployment launcher still explicitly requests Java 25 despite the developer shell's
JDK 27 setting; no launcher or runtime configuration was changed.

**Verification:** Local paths/anchors, Markdown title/fence structure and diff
whitespace pass. All tracked non-Markdown files match their pre-consolidation
SHA-256 values. No application build/tests, external link requests, database access
or service actions. [Scope and evidence](VERIFICATION.md#markdown-consolidation--7-december-2026).

## 2026-12-11 — Replanned Coin duplicate detection using existing transactions

Inspected `7e7d0796fe195e01b6e8999e05b8b0dec68d48d4` on
`fix/coin-folio-identity`, preserving the prior uncommitted Markdown consolidation.
The user requested a revised plan using a repository finder, explicitly rejecting
a separate table and retaining the instruction not to change application code.

**C:** `CoinRecordMutualFundTxnWriter.write` still saves every accepted output;
both transaction repository implementations insert without duplicate detection.
`CoinFileImportTasklet.execute` buffers 100 outputs inside one file transaction,
so a processor-only database lookup would miss not-yet-written repeats. Its write
count measures output lists, not inserts. Current transaction columns retain the
mapped source fields needed for matching, but not the original complete CSV row.

**Proposed, not implemented:** The canonical
[existing-record detection plan](../COIN_BATCH_RUNBOOK.md#existing-record-detection-plan)
uses exact-match and same-account/order candidate finders on `mutual_fund_txn`,
writer-time insert/skip/conflict decisions, and an owner-scoped transaction advisory
lock for participating Coin imports. No new table, column or migration is planned.
Order-ID scope and missing-ID/numeric/conflict policies remain recommendations for
review; manual writes outside the lock and historical cleanup remain explicit limits.
The later processor-placement decision below supersedes this writer-based proposal.

**Verification:** All 183 local links in the three edited documents resolve;
Markdown title/fence checks and `git diff --check` passed. SHA-256 comparison of
330 tracked paths against the pre-task snapshot confirmed changes only in the Coin
guide, project index and this log. No application build/tests, database access,
provider calls, imports, service actions, commit or push. The historical 450-test
pass does not verify this unimplemented proposal; transaction duplication remains P1.

## 2026-12-11 — Moved planned Coin duplicate detection into the processor

Same inspected HEAD `7e7d0796fe195e01b6e8999e05b8b0dec68d48d4` on
`fix/coin-folio-identity`; existing documentation changes are preserved. The user
selected the processor and requested a plan update only. No separate table and no
application-code changes remain the constraints.

**C:** `CoinBatchConfiguration.coinRecordProcessor` is step-scoped and registered
as a step listener. `CoinFileImportTasklet.execute` buffers 100 accepted output
lists and already counts `null` processor results as filters. These mechanics
support processor-side filtering but require remembering accepted rows before flush.

**Updated plan:** [CoinRecordProcessor decisions](../COIN_BATCH_RUNBOOK.md#existing-record-detection-plan)
combine owner-bound database finders with a per-file map keyed by the agreed
owner/account/order identity. Immutable comparison snapshots detect repeated or
conflicting buffered rows before they reach the writer. Initialize state per step,
retain it across flushes and discard it for fresh retry after failure/cancellation.
The writer retains enrichment/save behavior. Database/map comparison parity,
pre-flush conflicts, retry reset, counters and memory use are added to planned tests.
Proposed cross-process Coin locking and the unresolved order-ID/validation policies
remain explicit; processor placement does not by itself resolve concurrency.

**Verification:** All 184 local links in the three edited documents resolve;
Markdown title/fence checks and `git diff --check` passed. Comparison of 330 tracked
paths against the pre-task snapshot confirmed changes only in the Coin guide,
project index and this log. No application build/tests, database access, imports,
service actions, commit or push. P1 remains unimplemented.

## 2026-12-11 — Planned file history, ignored-row visibility, undo and reload

Inspected `7e7d0796fe195e01b6e8999e05b8b0dec68d48d4` on
`fix/coin-folio-identity`, preserving existing documentation edits. The user added
file/transaction history, visibility of ignored `PROCESSING` rows, whole-file undo
stamped `CANCELLED_BY_USER`, and reloading the same file. Processor duplicate
detection remains the selected design.

**C:** The processor discards ignored rows; upload staging is deleted; transactions
have no source-file link. Batch filename/owner/count metadata cannot reconstruct
per-row lineage. Both transaction repositories and SQL/UI analytics currently count
transactions regardless of status. Filename-only completed instances cannot restart.
See the source links and detailed
[expanded plan](../COIN_BATCH_RUNBOOK.md#file-history-undo-and-reload).

**Proposed, awaiting approval:** Two upload/row history tables and an immutable
transaction provenance FK, processor-recorded ignored/duplicate outcomes, atomic
posting/history completion, creator-file cancellation, cancellation-aware financial
queries and a fresh upload generation after undo. Original source status remains
separate from system cancellation. Overlapping-file duplicates never transfer
ownership; imported edits/deletes would be guarded. Failed retries and uncertain
commits require explicit state handling, and legacy unlinked files cannot be safely
undone from timestamps or filenames alone.

The prior no-new-table constraint is not treated as revoked. The new history storage,
changed job identity and financial/read/write contracts need architectural approval
under `AGENTS.md`. Only the reviewable documentation plan and linked schema/API/
workflow proposals were prepared; no application code, migration or database change.

**Verification:** All 406 local links in the six edited documents resolve;
Markdown title/fence checks and `git diff --check` passed. Comparison of 330 tracked
paths with the pre-task snapshot confirmed changes only in the Coin guide, project
index, data model, contracts/UI, workflows and this log. No application build/tests,
import, provider call, live database access, deployment, service restart, commit or
push. All features described remain unimplemented.

## 2026-12-11 — Restricted cancellation to the uploaded file

Same HEAD `7e7d0796fe195e01b6e8999e05b8b0dec68d48d4` on
`fix/coin-folio-identity`, preserving all prior working documentation. The user
explicitly removed row-level cancellation from the proposed history design: undo
the uploaded file as one unit and stamp all transactions created by it
`CANCELLED_BY_USER`.

**Decision retained in the [plan](../COIN_BATCH_RUNBOOK.md#file-history-undo-and-reload):**
`coin_upload` owns cancellation status/time/actor. Remove the proposed
`coin_upload_row.record_status` and any history-row cancellation metadata or actions.
An atomic undo updates the file and all its originating financial transactions;
history snapshots/outcomes are unchanged and derive cancellation from their parent.
Ignored `PROCESSING` rows remain inspectable with their original source status.
Duplicate references to transactions created by another file do not transfer
cancellation ownership. Reload and processor detection stay as previously proposed.

Updated the Coin guide, schema and API/UI proposals, project handoff and this log.
This is a plan correction, not approval or implementation of the broader storage
design. All 339 local links and five document structures passed checks, as did
`git diff --check`; comparison of 330 tracked paths confirmed changes only in these
five Markdown files. No code, migration, database access, build/tests, commit or push.

## 2026-12-11 — Selected one file history table and renamed it

Inspected unchanged HEAD `7e7d0796fe195e01b6e8999e05b8b0dec68d48d4` on
`fix/coin-folio-identity`, preserving prior documentation edits. The user removed
the proposed `coin_upload_row` table and renamed `coin_upload` to
`coin_upload_file_dtls`, then requested completion of the analysis. This supersedes
the earlier two-table design and table names in the dated entries above.

The [revised plan](../COIN_BATCH_RUNBOOK.md#file-history-undo-and-reload) keeps one
file record per load generation and the real `mutual_fund_txn.source_upload_id` FK.
To retain source/ignored/duplicate details, it proposes a versioned `row_details`
JSONB document on the file. Entries use row ordinals, immutable source snapshots,
outcomes and resolved transaction references, with no row-table IDs or row-level
cancellation. The processor keeps duplicate decisions; a separate execution-local
details accumulator is validated/written once at EOF with financial inserts and
completion. Undo changes the file and its created transactions, leaving JSON intact;
reload preserves cancelled history and creates a new generation.

JSON references have no ordinary FKs, so validation must check ownership, ordinals,
counts and complete transaction references. Planned tests cover filtered pagination,
maximum-file memory/serialization/query cost, and retry reset of both accumulator
and duplicate map. Header listings omit full details. Table direction/name are user
decisions; JSON layout and remaining implementation details are proposed.

Updated the Coin guide, schema/API proposals, project index and this log only.
All 340 local links and five document structures passed checks, along with
`git diff --check`. Comparison of 330 tracked paths confirmed changes only in these
five Markdown files. No application code, migration, database access, build/tests,
commit or push.


## 2026-12-11 — Implemented processor deduplication and single-table file undo/history

- User approved code changes after selecting processor detection, one
  `coin_upload_file_dtls` table (no `coin_upload_row`), and whole-file cancellation.
  Inspected baseline `7e7d079` on `fix/coin-folio-identity`; preserved the earlier
  uncommitted Markdown consolidation. No commits/pushes or application DB changes.
- Processor uses an account/order map plus active transaction finder and exact
  comparison; writer records generated IDs. JSONB snapshots preserve ignored rows
  and duplicate references; immutable `source_upload_id` determines undo ownership.
  A file and only its created transactions become CANCELLED_BY_USER; source outcomes,
  shared masters/candles and manual valuations stay unchanged.
- Owner transaction advisory locks serialize admission/import/undo. Guarded
  attempt-number bookkeeping prevents stale failure results from changing a newer
  retry, keeps committed completion, and blocks uncertain outcomes for reconciliation.
  V21 retains available old filename metadata as LEGACY/RECOVERY_REQUIRED with no
  guessed transaction links. Actual migration/deployment remains explicit.
- Added authenticated paged file/row/transaction APIs and UI history/undo/reload.
  Active financial reads exclude cancelled postings and imported CRUD returns 409.
  User requested the JDK on PATH: verified JDK 27.0.1.1 without overriding JAVA_HOME.
- **T:** 471 backend tests, packaging verification, 138 UI tests and UI build passed.
  Default-limit synthetic import retained 81,283 ignored rows; memory/query measurements
  and limits are in [Verification](VERIFICATION.md#coin-file-history-verification).
  No live browser or production rollout was performed. See
  [Coin lifecycle](../COIN_BATCH_RUNBOOK.md#file-history-undo-and-reload),
  [schema](DATA_MODEL.md#coin-upload-history-schema-proposal) and
  [API/UI](CONTRACTS_AND_UI.md#coin-file-history-and-undo-proposal).

## 2026-12-11 — Reconciled documentation and resolved local startup credentials

Inspected `fix/coin-folio-identity` at `7e7d0796fe195e01b6e8999e05b8b0dec68d48d4`
with the uncommitted Coin implementation and previous documentation work preserved.
Reviewed all 11 retained Markdown files and updated the 10 topical guides/logs,
leaving AGENTS.md unchanged. Consolidated the superseded finder draft into the
implemented processor/file-lifecycle guide. Corrected current schema/ERD through
V21, cancelled financial inclusion, file-level provenance/undo, APIs/UI, migration
prerequisites and the latest feature verification (471 backend / 138 UI tests).
Historical results and earlier analysis decisions retain their dates and scope.

The user then requested resolution of a local REST startup error: PostgreSQL had
received the unresolved `${DB_USERNAME}` placeholder. Shared DB configuration
requires external credentials; `-Pdev` does not load a shell credentials file.
A read-only local login probe succeeded. Stored explicit local datasource overrides
in ignored `.env.dev` with mode 0600, without recording values in documentation.
Using the JDK on PATH, a temporary Maven-launched REST instance connected through
Hikari and returned health UP on port 16666; it was then stopped. The user's
existing port-6666 process still needs restart after sourcing the local file.

Source/hash and Markdown checks cover this reconciliation; earlier application
tests were not rerun. No application code/default credentials changed, no database
migration/data modification occurred, and no commit/push was made. Health proves
connectivity, not V21 schema readiness. See [startup instructions](../../README.md#database-credentials-for-local-startup),
[verification](VERIFICATION.md#local-rest-startup-credentials) and the
[current reading map](../PROJECT_UNDERSTANDING.md#reading-map).
