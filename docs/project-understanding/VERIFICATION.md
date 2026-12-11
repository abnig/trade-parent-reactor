# Verification evidence and limits

Results below are dated execution records, not assertions about a running deployment.
Older importer/test results describe their dated implementations. Current Coin
feature verification is recorded below; the later local startup check proves
connectivity only. Historical baselines remain attached to their dated results.

<a id="local-rest-startup-credentials"></a>

## Local REST startup credentials — 11 December 2026

At HEAD `7e7d079` on `fix/coin-folio-identity`, with the existing Coin feature and
documentation changes preserved, the user reported PostgreSQL rejecting the literal
`${DB_USERNAME}` during `mvn -f trade-rest/pom.xml -Pdev spring-boot:run`.
Tomcat still started; that message did not establish database connectivity.

**C:** The shared [database properties](../../trade-repository/src/main/resources/db/application.properties)
require external DB credentials or standard Spring datasource overrides. The dev
profile supplies only the database target; direct Maven startup does not source
the deployment wrapper's environment file. Neither credential variables nor the
documented local file were present in the inspected environment.

**R:** Read-only `SELECT 1` against the configured local dev database succeeded
with the existing local PostgreSQL login and no interactive password. Created an
ignored `.env.dev` containing explicit datasource overrides, with owner-only 0600
permissions. Values are deliberately omitted from this evidence. Loaded the file
and ran `mvn -o -f trade-rest/pom.xml -Pdev spring-boot:run` with a temporary
`--server.port=16666` override, using the JDK on PATH (27.0.1.1).
At 22:09:39 +05:30, Hikari added a PostgreSQL connection and completed startup;
REST started at 22:09:40. `/actuator/health` returned `status: UP`.
Log: `/private/tmp/trade-rest-credential-check.log`. The temporary process was
stopped cleanly and its port was checked closed. The user's existing port-6666
process was not stopped or reconfigured.
The final check of the user's current port-6666 instance returned health DOWN;
the validated environment settings still need to be loaded when that instance is restarted.

**Limits:** This checks the single-module Maven launch and installed dependencies,
not a newly installed reactor or the V21 schema/business endpoints. No migrations,
application data changes, provider calls or browser session were performed. No
application source/configuration defaults changed and no tests were rerun. Follow
[local startup setup](../../README.md#database-credentials-for-local-startup) to load
the local file in the user's terminal before restarting the original instance.

## Documentation reconciliation — 11 December 2026

Reviewed all 11 retained Markdown files against HEAD `7e7d079` plus the pending
Coin implementation. Updated the 10 topical guides/logs; AGENTS.md is unchanged.
The [reading map](../PROJECT_UNDERSTANDING.md#reading-map) remains canonical; no
additional overlapping guide was introduced. Replaced the superseded duplicate
finder draft with a concise decision record and links to implemented behavior.
Aligned V21, the active ERD, processor detection, file provenance/undo/reload,
cancelled financial reads, imported-row guards, API/UI and rollout requirements.
Kept historical schema snapshots and dated test/learning evidence intact.

**Passed:** 595 local links/anchors across 11 Markdown files, one H1 and balanced
code fences per document, and `git diff --check`. SHA-256 comparison of 344
tracked/untracked project paths against the saved pre-task baseline found changes
only in the 10 topical Markdown files, with AGENTS.md unchanged. Check log:
`/private/tmp/coin-md-consolidation-checks.log`. The separate startup correction above created
only an ignored local environment file; Java, SQL, POM, UI and committed runtime
configuration are unchanged by this reconciliation. Earlier feature tests/builds
below were not rerun. No commit or push was performed.

<a id="coin-file-history-verification"></a>

## Coin duplicates, file history and undo — 11 December 2026

Baseline `7e7d0796fe195e01b6e8999e05b8b0dec68d48d4`, branch
`fix/coin-folio-identity`, plus the feature changes and pre-existing uncommitted
Markdown consolidation. The user approved implementation and explicitly requested
the JDK on PATH; `java -version` and `mvn -version` both reported Homebrew
27.0.1.1. No JAVA_HOME override or POM Java target change was used for verification.

**Executed:** `mvn -o -Pdev test` passed all nine reactor projects: **471 tests,
zero failures/errors/skips** (repository 41, batch core 113, CLI 4, REST 313).
Log: `/private/tmp/coin-feature-tests.log`, completed at 15:48:09 +05:30.
`mvn -o -Pdev -DskipTests verify` then passed packaging/repackaging and report
checks across nine projects at 21:42:04 +05:30; this second command did not rerun tests.
`npm --prefix trade-ui test` passed **138 tests** and
`npm --prefix trade-ui run build` passed (59 modules).
UI logs: `/private/tmp/coin-feature-ui-tests.log`, `/private/tmp/coin-feature-ui-build.log`.
Final static checks: `git diff --check` passed; 585 local links across 11 retained
Markdown files resolved; no new Java `var` declarations were found.
Maven cache locks and the UI local-server binding required execution outside the
filesystem/network sandbox. Docker Desktop was started for disposable PostgreSQL.

Coverage includes processor buffered/older duplicates, scale-insensitive numeric
comparison, unusable order identity, precision/reserved status rejection; mixed
posted/ignored/duplicate history; duplicates after the 100-output writer flush;
zero-posting files; JSON paging/ownership/reference integrity; same-order changed
facts causing whole-file rollback; retry reset and stable generation; atomic/idempotent
undo; overlapping creator-file ownership; cancellation-aware summaries/analytics;
new generation after cancellation; imported CRUD protection; foreign file 404 and
CSRF/authentication enforcement; nonblocking owner locks across separate launcher
instances; attempt-token protection from stale results; uncertain-outcome replay
blocking; migration adoption of legacy filename metadata. The regression fixtures
were updated where earlier tests deliberately expected duplicate inserts or edits
to imported transactions. A test-only database check still verifies a real late
PostgreSQL write failure after the first writer batch.

Synthetic default-limit check in
[PostgresCoinPersistenceIntegrationTest](../../trade-rest/src/test/java/com/trading/upload/PostgresCoinPersistenceIntegrationTest.java):
10,485,659 input bytes; 81,283 ignored source rows; 39,573,739 JSON text bytes;
1,541 ms import and 200 ms final filtered page. Observed JVM heap high-water sample
was 481,457,264 bytes, including the test JVM's other allocations; this is not an
isolated allocation delta or production SLA. The existing configurable 100 MiB
ceiling and arbitrary posted/provider-heavy files were not capacity-tested. The
single JSONB design grows memory/document cost with file size; lists/undo do not
read or rewrite the full document.

**Limits:** migrations ran only on disposable PostgreSQL with selected existing
migration chains. V21 is prepared, not applied to an application database. No live
source records, provider calls, service deployment/restart, historical repair,
commit or push occurred. UI verification is component/API/server tests and a Vite
build; a live end-to-end browser session was not exercised. Strict header validation,
provider status transitions, manual/API creation races and operational reconciliation
of uncertain legacy uploads remain outside this fix.

## Markdown consolidation — 7 December 2026

The task began on `fix/coin-folio-identity` at `f7b2be9` with the prior implementation
and handoff changes. During work, HEAD advanced to `7e7d0796fe195e01b6e8999e05b8b0dec68d48d4`
(`S1/P1 issues`); the saved working documentation and its uncommitted verification
entry were preserved. `main` remains at `f7b2be9`. This task did not commit or push.

Consolidated **22 source Markdown files into 11**. The
[project reading map](../PROJECT_UNDERSTANDING.md#reading-map) owns navigation.
Architecture now includes component/batch references; deployment includes installation
and candle backfill; the data model includes migration operations; workflows include
analytics/access gaps; Coin owns source fields, retained requirements, approved
identity design, regression cases and the reusable review checklist. The old Coin
completion review is preserved below as dated evidence, rather than current behavior.

Corrected superseded current statements about Coin missing-fund rejection and
identity matching, DB credential fallbacks, shared-config test execution, benchmark
availability and dual candle references. Historical dates/results remain explicit.
The macOS launcher still requests Java 25 independently of the user's JDK 27 shell
profile; the operations guide now distinguishes those settings.

**Static verification only:** All retained documents have one H1, balanced fenced
blocks and resolving local file/heading/HTML-anchor links. `git diff --check`
passed. SHA-256 comparison against the pre-consolidation snapshot confirmed that
all tracked non-Markdown files are unchanged; `AGENTS.md` is byte-for-byte unchanged.
Check output: `/tmp/trade-markdown-consolidation-checks.log`. No build/test execution,
service launch, database access or external-link availability check was performed.
The earlier 450-test pass belongs to the implementation task below.

## Coin account and folio identity fix — 7 December 2026

Baseline `f7b2be91be3d2d3ace426b5e075359f6380c6e4a`, initially on `main`, with
the preceding plan/handoff edits preserved. The user approved implementation and
all needed tests, then requested a separate branch. All working changes are on
`fix/coin-folio-identity`; `main` remains at the baseline, with no commit or push.

**C:** [CoinRecordProcessor](../../trade-batch-parent/trade-batch-core/src/main/java/com/trading/coin/batch/processor/CoinRecordProcessor.java)
requires one owned client account, loads every account/ISIN candidate and matches
the source folio explicitly. It rejects duplicate identities, ambiguous accounts,
unusable source identifiers, unresolved legacy folios and conflicting nonblank
plans. Unique complete matches and genuinely missing-fund creation retain CSV
facts and whole-file atomicity. The additive
[`findByBrokerAccountIdAndIsin` repository contract](../../trade-repository/src/main/java/com/trading/repository/MutualFundRepository.java)
preserves owner SQL restrictions and leaves `findByIsin` compatible for other callers.

**T, before fix:** Two new production-pipeline PostgreSQL tests failed against the
old processor: the second account returned 500 instead of 204, and the source-folio
fund received zero transactions because the first folio was selected. Log:
`/tmp/coin-folio-before-fix.log`.

**T, focused after fix:** 127 tests passed, zero failures/errors/skips, across
`CoinRecordProcessorTest` (50), `CoinFileAtomicityIntegrationTest` (5),
`PostgresCoinAtomicityIntegrationTest` (3), `PostgresCoinPersistenceIntegrationTest`
(31), `SessionAndOwnershipTest` (19) and its PostgreSQL subclass (19). The real
multipart tests verify both reported regressions, separate new folios across
writer batches, same-ISIN creation across accounts, and row-151 rollback/retry for
ambiguous accounts, duplicate funds, incomplete folios and plan conflicts. The
ownership suite checks all candidates, both SQL implementations, foreign/unassigned
accounts and parameter binding. Log: `/tmp/coin-folio-focused-tests.log`.

The first full clean build caught seven failures in `PostgresBenchmarkLinkingTest`:
its stored fund lacked a folio while the CSV supplied `0001`. The fixture now
includes that folio and `Direct` plan; benchmark behavior/assertions are unchanged.
Initial full-build log: `/tmp/coin-folio-first-full-verify.log`.

**T, final full regression:** `JAVA_HOME=/opt/homebrew/opt/openjdk/libexec/openjdk.jdk/Contents/Home
mvn -o -Pdev clean verify` passed all nine reactor projects and **450 tests**, with
zero failures/errors/skips (repository 41, batch core 104, CLI 4, REST 301). Log:
`/tmp/coin-folio-full-verify.log`. JaCoCo reports all 70 processor lines and all 50
branches covered; no execution-data/class mismatch warnings were found. This run
also executed the shared-database configuration tests that had been left unrun in
the earlier MCP refactor. `git diff --check` and the plan's local-link/whitespace
checks passed. UI tests/build were not repeated for this backend-only change.

Build environment: the configured Java 25 home was no longer installed. Tests use
the installed Homebrew JDK 27 through a command-local `JAVA_HOME`, while the POM's
Java 25 source/target settings are unchanged. Maven cache locks required execution
outside the filesystem sandbox. Database tests use disposable PostgreSQL 16 and
synthetic records/provider responses, not an application database or live Upstox.

**R, shell profile:** At the user's request, the obsolete Java 25 lookup in
`~/.zshrc` was replaced with
`/opt/homebrew/opt/openjdk@27/libexec/openjdk.jdk/Contents/Home`, and the Java PATH
export was quoted. The original was backed up to
`~/.zshrc.before-java-home-20261207.bak`. A fresh interactive login shell confirmed
that `JAVA_HOME`, `java -version` and `mvn -version` resolve JDK 27.0.1.1. Log:
`/tmp/coin-java-profile-verification.log`. Existing terminals need to reload the
profile; the repository's Java target remains 25.

No migration, data repair, deployment, existing-service restart, commit or push.
Transaction-level deduplication remains P1, and cross-process missing-fund creation
can still race without database-backed uniqueness. Previous wrong links require a
separately authorized source-export audit. This change does not establish a live
browser upload or packaged Java 25 runtime check.

## P1 blocker review — 7 December 2026

Investigated clean `0120e42a946f7a89359c605db06f236350c8cbb3` on
`feature/batch-testing`. Scope: current checkout, including Coin persistence,
owner-scoped REST/security, benchmark history, batch configuration and executable
packaging. This was a review; no application code, schema or dependency was changed.

The review found three P1 issues. Finding 3 was fixed in the subsequent
[MCP follow-up](#mcp-packaged-main-class-fix--7-december-2026), and finding 2 in the
[Coin identity follow-up](#coin-account-and-folio-identity-fix--7-december-2026).
Finding 1, transaction-level duplication, remains open. The numbered findings below
retain the original review evidence.

1. **Duplicate Coin transactions silently change financial totals.**
   [CoinTransactionUploadJobService.runFile](../../trade-batch-parent/trade-batch-core/src/main/java/com/trading/coin/service/CoinTransactionUploadJobService.java)
   identifies a job by owner and original filename, while
   [CoinRecordMutualFundTxnWriter.write](../../trade-batch-parent/trade-batch-core/src/main/java/com/trading/coin/batch/writer/CoinRecordMutualFundTxnWriter.java)
   unconditionally calls the inserting
   [OwnedTxnRepository.save](../../trade-repository/src/main/java/com/trading/repository/impl/OwnedTxnRepository.java).
   **T:** Importing the same synthetic exchange order under two different filenames
   completed both jobs, stored two transactions, and changed a single 100 amount
   into a recorded sum of 200. Repeating an order twice within one CSV likewise
   stored two rows. Stable source-transaction identity and database enforcement
   are needed in addition to the user-selected filename replay protection.
2. **Fund resolution can silently post to the wrong folio.**
   [CoinRecordProcessor.process](../../trade-batch-parent/trade-batch-core/src/main/java/com/trading/coin/batch/processor/CoinRecordProcessor.java)
   calls owner-wide `findByIsin`;
   [OwnedFundRepository.findByIsin](../../trade-repository/src/main/java/com/trading/repository/impl/OwnedFundRepository.java)
   selects the lowest fund ID without matching account/folio/plan.
   **T:** With two same-account funds sharing an ISIN and distinct synthetic folios,
   a CSV row for the second folio completed but persisted under the first fund.
   With the same ISIN in a second owned account, a valid row instead failed the
   account guard even though the correct fund existed. Resolution must match
   the account and source fund identity and reject unresolved ambiguity.
3. **The packaged MCP service could not start (fixed in the follow-up).**
   At the reviewed baseline, [trade-mcp-server/pom.xml](../../trade-mcp-server/pom.xml) configured
   `com.trading.mcp.server.TradeMcpServerApplication`, but the actual
   [application class](../../trade-mcp-server/src/main/java/com/trading/TradeMcpServerApplication.java)
   is `com.trading.TradeMcpServerApplication`.
   **R, before the fix:** The freshly packaged JAR's manifest contained the incorrect `Start-Class`;
   `java -jar trade-mcp-server/target/trade-mcp-server-0.0.1-SNAPSHOT.jar`
   exited 1 with `ClassNotFoundException` before Spring or database startup.

The Coin reproductions ran the production launcher, reader, processor, writer and
owned JDBC repositories on a disposable PostgreSQL 16 container. The fixture used
synthetic data and the same migration subset/V19 baseline plus V20 as
`PostgresCoinPersistenceIntegrationTest`; optional candle enrichment returned empty
IDs to avoid provider calls. Four reproduction scenarios confirmed the two defects and their
variants. Temporary harness: `/tmp/BlockerReviewProbe.java`; evidence:
`/tmp/blocker-review-probe.log`. This does not verify a fresh V1–V20 installation.

**T:** `npm --prefix trade-ui test` passed all 133 tests, and
`npm --prefix trade-ui run build` passed. Logs: `/tmp/blocker-review-ui.log` and
`/tmp/blocker-review-ui-build.log`. The initial sandbox attempts were blocked by
Mockito JVM attachment and the UI test's loopback listener; permitted external
runs resolved those restrictions. Docker Desktop was initially stopped and was
started for the disposable PostgreSQL checks.

**T:** Final `mvn -o verify -Pdev` passed all nine reactor projects and 392 tests
(36 repository, 61 batch core, 4 CLI, 291 REST), with zero failures/errors/skips.
Log: `/tmp/blocker-review-maven.log`. The V16 retirement tests now pass; the dated
4 December failures below are historical. Existing suites do not detect the
reproduced duplicate/wrong-folio behavior or launch the packaged MCP JAR.

**Limits:** No application database was inspected or modified, no live Upstox
request was made, and no application service was restarted or deployed. No
commit/push. This review does not establish that all other code is defect-free.

## MCP packaged main-class fix — 7 December 2026

Baseline `0120e42a946f7a89359c605db06f236350c8cbb3` on `feature/batch-testing`,
preserving the preceding uncommitted blocker-review documentation. The user
requested correction of the POM, a full project build and resolution of issue 3.

**C:** [trade-mcp-server/pom.xml](../../trade-mcp-server/pom.xml) now configures
`com.trading.TradeMcpServerApplication`, the existing application class, for Spring
Boot packaging. No module/dependency/API change. The `PropertiesLauncher`
workaround is no longer required; the ordinary dev command is:

```bash
java -jar trade-mcp-server/target/trade-mcp-server-0.0.1-SNAPSHOT.jar --spring.profiles.active=dev
```

**R:** A temporary smoke harness checked the rebuilt JAR's `Start-Class` and
presence of the corresponding class, then executed ordinary `java -jar` with
`--spring.profiles.active=dev`, a disposable PostgreSQL 16 datasource and an
ephemeral loopback port. The application started, registered four tools and one
resource, and returned HTTP 200 with `{"status":"UP"}` from `/actuator/health`.
The harness then stopped the process and container. No loader/main-class override
was used. Evidence: `/tmp/McpJarSmoke.java`, `/tmp/mcp-main-class-smoke.log` and
`/tmp/mcp-main-class-startup.log`.

**T:** Full `mvn -o -Pdev clean verify` passed all nine reactor projects and
392 tests (36 repository, 61 batch core, 4 CLI, 291 REST), with zero failures,
errors or skips and no JaCoCo class mismatches. This is a clean rebuild of the
corrected POM, not the earlier review build. Log:
`/tmp/mcp-main-class-full-verify.log`. `git diff --check` passed.

**T:** Frontend production build passed:
`npm --prefix trade-ui run build` (`/tmp/mcp-main-class-ui-build.log`).
UI tests were not repeated for this POM-only fix; their earlier 133-test review
result remains dated separately above.

**Limits:** No application database access or migration, live Upstox request,
existing service restart, deployment, commit or push. MCP client handshake,
tool calls and resource reads were not tested. The two Coin P1 findings remain
open; this follow-up addresses MCP issue 3 only.

## Shared database properties refactor — 7 December 2026

At `0120e42a946f7a89359c605db06f236350c8cbb3` on `feature/batch-testing`,
preserved the earlier uncommitted review/main-class fix. The user requested shared
DB application properties, MCP-only local configuration and the necessary code
refactor, explicitly reserving the build for themselves.

**C:** REST, batch CLI and MCP import `classpath:db/application.properties` from
`trade-repository`, with its dev/prod siblings supplying the database URLs.
Credentials are external with no fallback. MCP's manual datasource/JDBC beans and
its DB-only profile files were removed; module-specific settings stay local.
See [configuration and source links](../../ARCHITECTURE.md#shared-database-configuration--7-december-2026).

**Static checks:** All three imports point to the shared files, duplicated
datasource keys are absent from the executable application properties, deleted
MCP/CLI profiles are absent, changed POM XML remains parseable, and `git diff --check`
passes. Source review checked the Config Data API against the local Boot 4.0.6
source archive. These checks do not establish compilation or runtime success.

**Not executed:** No Maven build/compile/test, frontend build/test or service/DB
startup was run. Five newly added
[`SharedDatabasePropertiesTest`](../../trade-repository/src/test/java/com/trading/repository/config/SharedDatabasePropertiesTest.java)
cases are uncompiled and unexecuted. Earlier successful builds and MCP startup
checks above predate this refactor and do not verify it. The user's suggested
next check is `mvn -o -Pdev clean verify`; **clean** removes the deleted profile
files from old `target/classes` directories. No migration, live provider request,
commit or push.

## Shared Upstox candle persistence — 3 December 2026

At `0ee617cf7f9ae588442fac409c251c0fdb4ef1cf` on `feature/batch-testing`,
preserved the uncommitted learning-log entry from the REST build repair.
The user requested a shared table and persistence on each fetch, explicitly
without user/account ownership. Findings include this task's uncommitted changes.

- **C:** [V17](../../trade-repository/src/main/resources/db/migration/V17__upstox_historical_candles.sql)
  creates shared `upstox_historical_candle`; the
  [service](../../trade-repository/src/main/java/com/trading/repository/market/UpstoxHistoricalCandleService.java)
  saves valid successful SDK responses through the
  [transactional JDBC repository](../../trade-repository/src/main/java/com/trading/repository/market/JdbcUpstoxHistoricalCandleRepository.java)
  before returning the same SDK object. Composite-key upserts refresh existing
  candles and preserve independent instruments/units/intervals/times.
- **T:** `mvn -o verify -Pdev -pl trade-rest -am -Dtest=UpstoxHistoricalCandleServiceTest,PostgresUpstoxHistoricalCandleTest,RestWorkspaceStartupTest -Dsurefire.failIfNoSpecifiedTests=false`
  passed **34 tests** (19 service, 14 PostgreSQL, 1 REST scan), zero failures/errors/skips.
  Log: `/tmp/upstox-candle-persistence-focused.log`. The initial test compilation
  identified that SDK `HistoricalCandleData` exposes no candle setter; the identity
  fixture now uses the actual SDK JSON decoder.
- **T:** [PostgresUpstoxHistoricalCandleTest](../../trade-rest/src/test/java/com/trading/repository/market/PostgresUpstoxHistoricalCandleTest.java)
  uses the real SDK decoder, service and Spring transaction proxy on disposable
  PostgreSQL. It verifies all supplied array fields, India trading dates, exact
  decimals/large counts, intraday timestamps, repeated-fetch refresh, independent
  series, rejection of seven malformed-row variants, rollback of inserts/updates
  after a later database constraint failure, retry, and empty-history preservation.
  V17 validates and reruns as a no-op in a schema without user/account tables.
- **T:** Full `mvn -o clean verify -Pdev` passed all **nine reactor projects** and
  **344 tests** (19 repository, 60 batch core, 4 CLI, 261 REST), with zero
  failures/errors/skips and no JaCoCo class mismatches. Log:
  `/tmp/upstox-candle-persistence-full.log`. `git diff --check` passed; no Java
  `var` declarations were introduced.

The migration fixture explicitly baselines an empty test schema at V16 to isolate
V17; it does not prove a full fresh V1–V17 installation or inspect deployed history.
Tests intercept HTTP in-process; no live Upstox request, application migration or
service restart was performed. Application Flyway remains disabled, and V17 must
be deployed before invoking nonempty candle persistence. No commit or push.

## REST PostgreSQL test-container lifetime repair — 3 December 2026

At `9806c6257492e2f401b8ac203b0b7877ca7a58f0` on `feature/batch-testing`,
the working tree included staged Upstox SDK/service/documentation changes and a
staged edit to the PostgreSQL test helper. The unrelated staged work was preserved.

- **C:** [PostgresTestDatabase.container](../../trade-rest/src/test/java/com/trading/support/PostgresTestDatabase.java)
  wrapped the cached container in try-with-resources, stopping it before either
  `dataSource` or the deferred properties from `configure` could obtain its JDBC
  URL. Removed that local close: the cache retains containers for the test JVM,
  and Testcontainers handles cleanup. All helper locals now use explicit types.
- **T:** With Docker running, the existing `PostgresBrokerAccountUniquenessTest`
  reproduced **3 errors** with `Mapped port can only be obtained after the container
  is started`; the same three cases passed after the fix, without changing the tests.
  Command: `mvn -o -pl trade-rest -am test -Pdev -Dtest=PostgresBrokerAccountUniquenessTest -Dsurefire.failIfNoSpecifiedTests=false`.
  Logs: `/tmp/trade-rest-postgres-before.log`, `/tmp/trade-rest-postgres-after.log`.
- **Environment:** The initial sandbox build failed at Mockito agent attachment.
  The permitted external rerun then found Docker stopped. Docker Desktop was
  started for disposable PostgreSQL tests; application databases were not used.
- **T:** The permitted external `mvn -o clean verify -Pdev` passed all **nine
  reactor projects** and **323 tests** (12 repository, 60 batch core, 4 CLI,
  247 REST), with zero failures/errors/skips and no JaCoCo class mismatches.
  Log: `/tmp/trade-rest-full-verify.log`. This includes the previously staged
  Upstox service tests and all existing PostgreSQL suites. `git diff --check`
  passed. No production code, POM, schema or API change was needed for this repair;
  no application service restart, commit or push was performed.

## Coin export date/time format — 1 December 2026

At `6d2d0054e269d8ba8e7c4fc0027f2c82ae53bbee` on `feature/batch-testing`, preserved
the uncommitted UI/header fixes. The user confirmed required `DD/MM/YYYY` dates
and `hh:mm AM/PM` order times. `CoinRecordFieldSetMapper` now parses these strictly
with English AM/PM; null/empty/blank dates and times raise required-field errors.

- **T:** Export-format mapper tests reproduced failures before the fix
  (`/tmp/coin-export-format-before.log`). The focused mapper/reader run passed
  **36 cases**, covering the supplied example, leap dates, noon/midnight, surrounding
  whitespace, invalid formats and required values, plus header skipping/retries.
  Command: `mvn -o -Pdev -pl :trade-batch-core -am test -Dtest=CoinRecordFieldSetMapperTest,CoinCsvReaderTest -Dsurefire.failIfNoSpecifiedTests=false`.
  Log: `/tmp/coin-export-format-focused.log`.
- **T:** `mvn -o verify -Pdev -l /tmp/coin-export-format-full-verify.log` passed
  all nine reactor projects and **304 tests** (58 core, 4 CLI, 242 REST), with no
  failures/skips or JaCoCo class mismatch warnings. Real PostgreSQL upload tests
  verify `01/12/2026,03:55 PM` persists as `2026-12-01T15:55`; malformed/blank date
  and time at record 151 roll back earlier writes, followed by successful retry.
- **T:** `git diff --check` passed. UI was unchanged during this follow-up and its
  prior test result was not rerun. No live service restart or production-data import.

## Coin CSV header skip — 1 December 2026

At `6d2d0054e269d8ba8e7c4fc0027f2c82ae53bbee` on `feature/batch-testing`, preserving
the preceding uncommitted file-only UI/documentation changes, added
`setLinesToSkip(1)` in `CoinBatchConfiguration.coinRecordFileItemReader`.

- **T:** Updated `CoinCsvReaderTest` first reproduced the reported header parse
  failure. All four cases passed after the fix: LF/CRLF headers, all following
  rows, restart from the first data row, and invalid data reported on line 2.
  Focused command: `mvn -o -Pdev -pl :trade-batch-core -am test -Dtest=CoinCsvReaderTest -Dsurefire.failIfNoSpecifiedTests=false`.
  Logs: `/tmp/coin-header-reader-before.log`, `/tmp/coin-header-reader-after.log`.
- **T:** `mvn -o verify -Pdev -l /tmp/coin-header-full-verify.log` passed all nine
  reactor projects and **286 tests** (43 core, 4 CLI, 239 REST), with no failures
  or skips and no JaCoCo class mismatch warnings. Integration fixtures now include
  the export header while preserving row-count, whole-file rollback, filename
  identity and retry assertions, including real disposable PostgreSQL persistence.
- **T:** `git diff --check` passed. The prior frontend result was not rerun for
  this backend-only follow-up. No application service restart or live import.

## File-only Coin upload UI — 1 December 2026

Started clean at `6d2d0054e269d8ba8e7c4fc0027f2c82ae53bbee` on
`feature/batch-testing`; results include the uncommitted UI/API/test changes.

- **C:** Removed upload option inputs and manual fund matching. The API sends only
  `file`; completion handles 204 without a JSON receipt, retaining refresh callbacks.
- **T:** `npm --prefix trade-ui test` passed **119 tests**, including updated
  [form rendering](../../trade-ui/src/components/CoinUploadForm.test.jsx) and
  [API contract tests](../../trade-ui/src/api/api.test.js) for file-only multipart,
  CSRF, 204 completion and backend 400/409/413/500 errors. Log:
  `/tmp/coin-file-only-ui-tests.log`. The initial sandbox run passed 118 tests;
  the production-server test hit loopback `listen EPERM`. The approved rerun
  outside the sandbox passed all tests.
- **T:** `npm --prefix trade-ui run build` and `git diff --check` passed.

Backend code and contracts were unchanged; Maven tests were not rerun. These
frontend checks use synthetic responses/server rendering, not a live authenticated
browser upload through Spring Batch. No service restart or application data change.

## Coin filename job identity — 30 November 2026

At `ffe4653103adaafe91597a054076987d9836713d` on `feature/batch-testing`, plus the
existing uncommitted Coin work, the user selected the original filename as an
identifying Spring Batch parameter. Existing staged and concurrent changes remain
preserved. This supersedes the prior UUID identity and disabled-restart configuration.

- **C:** The launcher now identifies an instance by job name, `LOGGED_IN_USER` and
  normalized original `filename`. `inputFile` is non-identifying; `uploadId` is gone.
  REST stages to a server-generated path and passes the filename separately. Invalid
  basenames produce 400; native completed/running/unsafe restart exceptions become
  safe HTTP 409. No repository/schema change or metadata backfill was made.
- **C/T:** Failed uploads can restart the same instance through fresh staging. The
  reader disables saved-position recovery so a rolled-back file starts at record
  one. Completed filenames are blocked even when the second request has new bytes.
  This does not implement overlapping-export deduplication or status transitions.
- **T:** The focused suite passed **34 cases (3 core, 31 REST)**. Log:
  `/tmp/coin-filename-focused.log`. The Batch 6 identifying-parameter collection
  assertion was corrected during compilation. The sandbox then blocked Mockito
  attachment; the permitted rerun passed. Workspace JaCoCo exception-class mismatch
  warnings were absent from the fresh full build below.
- **T:** Fresh-copy `mvn -o verify -Pdev` passed all nine reactor projects and
  **284 tests (41 core, 4 CLI, 239 REST), zero failures/errors/skips** at
  `/private/tmp/coin-filename-verify-6jd5e_73`. All 239 captured POM/source/resource
  fingerprints matched the working checkout; no JaCoCo class-mismatch warnings.
  Log: `/tmp/coin-filename-full-verify.log`; manifest:
  `/private/tmp/coin-filename-verification.json`.

[Production-path PostgreSQL tests](../../trade-rest/src/test/java/com/trading/upload/PostgresCoinPersistenceIntegrationTest.java)
now contain 17 cases. New checks verify:

- Completed same-owner filename, including Unix/Windows path variants, returns 409
  with no second execution or insert; metadata records only owner/filename as
  identifying parameters and the staged path as non-identifying.
- The same filename works independently for another authenticated owner.
- Failed-file retries use a new staged path and a second execution of the same
  instance, retain whole-file rollback and begin at row one. Subsequent completion
  prevents another upload under that identity.
- Synthetic existing STARTED, UNKNOWN and ABANDONED metadata states are rejected;
  these are state-transition checks, not a distributed concurrency/race test.
- Different filenames still create separate instances; overlapping rows and
  repeated rows within one file remain duplicate inserts.

[Upload service tests](../../trade-rest/src/test/java/com/trading/upload/ZerodhaTransactionUploadServiceTest.java)
cover basename forwarding, invalid names, safe conflict mapping, cleanup and slot
release; [endpoint tests](../../trade-rest/src/test/java/com/trading/upload/CoinUploadEndpointTest.java)
verify HTTP 409 through the security/MVC/service path with a mocked launcher.
[Reader tests](../../trade-batch-parent/trade-batch-core/src/test/java/com/trading/coin/CoinCsvReaderTest.java)
verify that an existing saved read position cannot skip rows on a whole-file retry.

The protection depends on retained Batch metadata and does not backfill executions
created with the old random identity. Transaction identity, lifecycle updates,
header/posting validation and UI receipts remain incomplete. No live application
service/database/migration was changed; UI tests were not rerun because UI source
is unchanged. See [filename contract](../COIN_BATCH_RUNBOOK.md#filename-job-identity).

## Coin real portfolio persistence — 30 November 2026

Baseline `ffe4653103adaafe91597a054076987d9836713d` on `feature/batch-testing`, plus
previous uncommitted upload/mapping/atomicity work. The user requested completion
of the transaction writer and real persistence verification (review items 1 and 7).
Staged changes and concurrent IDE/exception housekeeping were preserved.

- **C:** `CoinRecordMutualFundTxnWriter` now calls the injected owner-scoped
  `MutualFundTxnRepository.save` for every output. The isolated launcher registers
  `repositories.transactions(ownerUserId)`, using the host datasource/file transaction.
  Existing repository SQL and contracts are unchanged. Database errors are sanitized
  with `CoinBatchFailure` and rethrown so Batch rolls back without the raw DB cause.
- **C/T:** The job disables Batch restart. Staged files are deleted after completion;
  confirmed rolled-back failures use a fresh whole-file upload. The configuration
  test checks non-restartability; PostgreSQL tests verify corrected-file retry and
  identical-file retry after creating the previously missing fund, with no remnants
  from the failed execution.
- **T:** Focused writer/job/persistence checks passed **16 cases** (5 core, 11 REST).
  Log: `/tmp/coin-persistence-focused.log`. The first sandbox run was blocked by
  Mockito agent attachment; the permitted rerun passed. That workspace run emitted
  three JaCoCo class-mismatch warnings for IDE-edited exception classes; the fresh
  full run below resolved the coverage mismatch.
- **T:** `mvn -o verify -Pdev` passed all nine reactor projects and **273 tests
  (40 core, 4 CLI, 229 REST), zero failures/errors/skips** in fresh copy
  `/private/tmp/coin-persistence-verify-ka4uoicb`. No generated output was copied in,
  no JaCoCo class-mismatch warnings occurred, and all 238 captured POM/source/resource
  fingerprints matched the working checkout afterward. Log:
  `/tmp/coin-persistence-full-verify.log`; manifest:
  `/private/tmp/coin-persistence-verification.json`.

[`CoinRecordMutualFundTxnWriterTest`](../../trade-batch-parent/trade-batch-core/src/test/java/com/trading/coin/CoinRecordMutualFundTxnWriterTest.java)
checks ordered repository delegation and immediate safe failure propagation.
[`PostgresCoinPersistenceIntegrationTest`](../../trade-rest/src/test/java/com/trading/upload/PostgresCoinPersistenceIntegrationTest.java)
contains **10 cases** using actual portfolio repositories, the actual writer and
job, bounded staging and multipart controller, without portfolio/persistence mocks:

- BUY/SELL fields, exact decimals/timestamp/text, generated IDs, same client/ISIN
  across two owners, and ignored spoofed owner parameters.
- 251 input rows commit once into real portfolio tables while prior records survive.
- Missing fund/malformed date at row 151 roll back 100 prior writes; a genuine
  PostgreSQL NOT NULL failure at row 151 rolls back 150 prior successful inserts.
  Identity-sequence advancement proves the late database path was reached. Corrected
  re-upload starts over and commits exactly the intended rows.
- An identical failed file succeeds after master reconciliation; missing-fund rejection
  never creates that master automatically. Staging is removed after both outcomes.
- Foreign-only funds are rejected; directly forged foreign fund IDs fail the real
  writer/repository ownership predicate and roll back earlier valid writes.
- Duplicate rows and repeated successful uploads **currently insert duplicates**.
  These are characterization tests of the separate item-5 gap, not duplicate
  prevention or replay-safety acceptance tests.

The test schema uses actual migrations V2, V3, V5, V6 and V9–V13 for the Batch and
portfolio tables. It does not validate full application migration installation or
activate retained V14/V15 Coin audit repositories. Existing security tests separately
cover the filter chain; the new multipart tests use an authenticated principal in
standalone MVC. Posting eligibility, headers, ambiguous fund identity, parse-error
privacy, duplicate protection/lifecycle updates and the UI receipt remain incomplete.
UI source was unchanged and UI tests were not rerun. No live application database,
service, deployment, migration, commit or push was changed.

## Coin classification and whole-file atomicity — 30 November 2026

Baseline `ffe4653103adaafe91597a054076987d9836713d` on `feature/batch-testing`, plus
uncommitted upload/mapper work and this follow-up. Preserved staged changes and
concurrent IDE/exception housekeeping. The user selected missing-fund rejection,
runtime class-based Spring writer dispatch and whole-file atomicity.

- **T:** 18 focused cases passed in `CoinRecordWriterTest`, `CoinRecordProcessorTest`,
  `CoinFileAtomicityIntegrationTest` and `CoinUploadJobIntegrationTest`. Log:
  `/tmp/coin-atomic-focused.log`. A test fixture constructor was corrected for Batch 6;
  the sandbox then blocked Mockito attachment. The permitted rerun passed.
- **T:** Fresh-copy `mvn -o verify -Pdev` passed all nine reactor projects and
  **261 tests (38 core, 4 CLI, 219 REST), zero failures/errors/skips** at
  `/private/tmp/coin-atomic-verify-n52q80_a`. Log: `/tmp/coin-atomic-full-verify.log`.
  All 236 captured POM/source/resource fingerprints matched the working checkout;
  no JaCoCo class-mismatch warnings were reported. Snapshot manifest:
  `/private/tmp/coin-atomic-verification.json`.
- **T:** [Processor tests](../../trade-batch-parent/trade-batch-core/src/test/java/com/trading/coin/CoinRecordProcessorTest.java)
  verify missing-account/fund rejection, existing fund-ID and source-field linkage,
  and rejection of funds attached to a different account or without a persistent ID.
  [Writer tests](../../trade-batch-parent/trade-batch-core/src/test/java/com/trading/coin/CoinRecordWriterTest.java)
  cover mixed output lists, every element, subclasses, empty lists and null/unknown
  types without partial delegation of an invalid batch.
- **T:** [H2 atomicity tests](../../trade-batch-parent/trade-batch-core/src/test/java/com/trading/coin/CoinFileAtomicityIntegrationTest.java)
  run the real reader, mapper, processor, classifier and configured tasklet step.
  A 251-row file flushes 100/100/51 and commits once. Missing fund or malformed
  row 151, a checked writer exception after 151 inserts, and a stop after the first
  write all roll back the file. Existing data survives; failed/stopped metadata
  remains. Independent connections cannot see the earlier batches before commit.
- **T:** [PostgreSQL atomicity tests](../../trade-rest/src/test/java/com/trading/upload/PostgresCoinAtomicityIntegrationTest.java)
  verify the 251-row success and late missing-fund/checked-writer-failure scenarios
  against disposable PostgreSQL, including one commit or one rollback, preservation
  of prior data, independent-connection visibility and durable execution status.

Atomicity tests use transactional JDBC probe writers and mocked master lookups;
production fund/transaction writers still only print. No real portfolio import,
posting eligibility, complete fund identity, replay/restart or UI receipt is claimed.
Delegates must join the step datasource/transaction; external effects and independent
commits are outside this boundary. UI source was unchanged and UI tests were not
rerun. No live application database, service, migration, commit or push was changed.
See [current contract](../COIN_BATCH_RUNBOOK.md#missing-funds-runtime-routing-and-whole-file-atomicity).

## Coin field mapper and detailed review — 30 November 2026

Baseline `ffe4653103adaafe91597a054076987d9836713d` on `feature/batch-testing`, plus
the uncommitted upload bridge and mapper. Existing staged work and concurrent IDE/
source housekeeping were preserved. Only the mapper, parsing tests and stale test
comments changed in application/test source during this task.

- **T:** Focused `CoinRecordFieldSetMapperTest` (17 cases) and `CoinCsvReaderTest`
  (1 case) passed. They cover every field, exact decimals, text/leading-zero fidelity,
  valid/invalid ISO dates/times, blanks, safe aggregated field errors and configured
  tokenizer behavior with quoted commas/quotes and trailing empty fields.
- **T:** `mvn -o verify -Pdev` passed all nine reactor projects and **245 tests
  (25 core, 4 CLI, 216 REST), zero failures/errors/skips** in a fresh source copy at
  `/private/tmp/coin-field-mapper-verify-nactc9fr`. No generated output was copied in;
  all 232 captured POM/source/resource fingerprints matched the working checkout.
  Log: `/tmp/coin-field-mapper-full-verify.log`. Focused log: `/tmp/coin-field-mapper-tests.log`.
- **T, separate review diagnostics:** Three temporary tests in the isolated copy
  verified that matching mocked account/fund rows can yield `COMPLETED` with no
  portfolio tables/writes, an export header is treated as data, and a malformed CSV
  row appears in the real Batch failure chain/logs. H2 contained only V2 Batch tables;
  portfolio lookups were mocked and production reader/mapper/processor/writers ran.
  These probes are not committed repository tests and are not included in 245.
  Log: `/tmp/coin-detailed-review-probes.log`; temporary source:
  `/private/tmp/coin-field-mapper-verify-nactc9fr/trade-batch-parent/trade-batch-core/src/test/java/com/trading/coin/CoinDetailedReviewProbeTest.java`.
  The initial probe expected the raw row in the JDBC exit message, but that message
  was truncated; the corrected assertion checks the failure chain, and logs separately
  confirm the row. Full-row JDBC metadata persistence is not claimed.

The mapper does not implement headers, required-field/posting validation or database
writes. The full run still covers the known missing-account failure, not successful
portfolio import. UI source was unchanged and UI tests were not rerun. No live
application data, migrations or services were changed. See the [detailed completion
review](#detailed-completion-review--30-november-2026).

## Coin upload-to-job integration — 30 November 2026

Baseline `ffe4653103adaafe91597a054076987d9836713d` on `feature/batch-testing`,
plus the upload integration. Existing staged ignore/documentation changes were
preserved. Concurrent IDE preferences and exception serialization/formatting edits
were also preserved; the tested copy includes the source edits present at capture.

- **T:** `mvn -o clean verify -Pdev` passed all nine reactor projects and **227 tests
  (7 core, 4 CLI, 216 REST), zero failures/errors/skips** in the isolated source copy
  `/private/tmp/coin-upload-integration-verify-__37gwc3`. All 231 captured POM/source/
  resource fingerprints matched the working checkout afterward. No JaCoCo class
  mismatch warnings were reported. Log: `/tmp/coin-upload-integration-full-verify.log`.
- **T:** [CoinUploadJobIntegrationTest](../../trade-batch-parent/trade-batch-core/src/test/java/com/trading/coin/CoinUploadJobIntegrationTest.java)
  exercises the real job/step/reader with processing/writing doubles for successful
  completion, listener parameter propagation, owner-bound launch, unique executions,
  production scaffold failure, and host datasource survival. H2 uses the V2 schema.
- **T:** [CoinRecordWriterTest](../../trade-batch-parent/trade-batch-core/src/test/java/com/trading/coin/CoinRecordWriterTest.java)
  verifies ordered multi-output dispatch and rejection of unsupported output types.
- **T:** [ZerodhaTransactionUploadServiceTest](../../trade-rest/src/test/java/com/trading/upload/ZerodhaTransactionUploadServiceTest.java)
  covers unique staging, bounded streaming, partial-file cleanup, safe failures and
  concurrency-slot release. [CoinUploadEndpointTest](../../trade-rest/src/test/java/com/trading/upload/CoinUploadEndpointTest.java)
  uses actual REST/security/staging with a mocked launcher: session owner cannot be
  overridden, CSRF/authentication are enforced, and completion/errors map to HTTP.
- **T:** [PostgresCoinUploadIntegrationTest](../../trade-rest/src/test/java/com/trading/upload/PostgresCoinUploadIntegrationTest.java)
  runs multipart controller → staging → real Coin launcher/job against disposable
  PostgreSQL V2 Batch metadata, with mocked portfolio repositories. It verifies the
  unfinished processor produces `FAILED` metadata and HTTP 500, the owner/path job
  parameters are recorded, and staged input is removed. This is failure propagation,
  not successful import/persistence validation.

The initial sandbox attempt could not attach Mockito's JVM agent; the permitted
rerun passed after test-fixture fixes. Application UI tests were not rerun because
UI code is unchanged. The old options/JSON-receipt UI remains incompatible with
the file-only 204 bridge. Mapping, portfolio writes, replay/restart and lifecycle
behavior remain unfinished. No live service, application database or schema was
changed. The [Coin guide](../COIN_BATCH_RUNBOOK.md) records the implemented contract.

## Repository ignore rules — 30 November 2026

Baseline `ffe4653103adaafe91597a054076987d9836713d` on `main`, with existing
batch-parent ignore edits and untracked batch-child/coverage ignore files preserved.
The root [`.gitignore`](../../.gitignore) now ignores `.settings/` at every depth;
the existing `target/` rule already covers every module. **T:** `git check-ignore
--no-index -v` passed 19 existing/synthetic directory probes. **C:** `git ls-files`
found 14 already-tracked `.settings` files and no tracked `target` files; ignore
rules do not untrack existing files. Application tests/builds were not rerun for
this ignore/documentation change.

## Batch parent/core/CLI split — 30 November 2026

The approved layout replaces `trade-batch` with `trade-batch-parent` (POM),
`trade-batch-core` (library) and `trade-batch-cli` (Boot executable). No application
or migration database was changed. All database writes below used disposable test
fixtures. The UI source was unchanged, so UI tests/build were not rerun.

- **T:** `mvn -o clean verify -Pdev` passed all nine reactor projects and **211 tests
  (2 core + 4 CLI + 205 REST), zero failures/errors/skips**. The workspace run
  emitted JaCoCo model/repository class-mismatch warnings during IDE activity.
- **T:** The same full command passed in a source-identical isolated copy at
  `/private/tmp/trade-batch-split-verify-wcjnj0v5`, with the same 211 passing tests
  and no JaCoCo class-mismatch warnings. SHA-256 checks confirmed all 223 POM/source/
  resource inputs matched the working tree after verification. This run includes
  the final CLI validation and multi-file test refinements.
- **T:** Core tests import both legacy configurations without Boot/CLI properties,
  assert no startup import, execute concurrent trade/ledger jobs with H2 JDBC metadata,
  and check mapped records through mocked domain repositories. Missing inputs are rejected.
- **T:** CLI tests use real Boot configuration, JPA repositories and in-memory H2.
  They verify trade/ledger selection, two concurrent trade files, persisted rows,
  invalid selection, and asynchronous job failure propagation.
- **T:** REST startup checks assert absence of CLI and Boot Batch auto-configuration
  classes and exclusion of core batch beans. Existing H2/PostgreSQL REST regressions
  passed using disposable Testcontainers databases.
- **R (test artifact):** Inspected JARs confirm core has no executable manifest,
  Boot layout, application properties or application classes. REST contains core and
  Spring Batch libraries but no CLI or Boot Batch runtime.
- **R (test artifact):** Separate JVMs ran the packaged CLI through `JarLauncher`,
  with H2 supplied externally as a test-only driver and isolated synthetic CSVs.
  Trade and ledger exited 0; a malformed-file import exited 1. These are not
  production PostgreSQL or live-service checks.

Logs are local and ephemeral: `/tmp/trade-batch-split-full-verify.log`,
`/tmp/trade-batch-split-isolated-verify.log`, and
`/private/tmp/batch-cli-smoke-mfz97mim/`. The first sandbox attempt could not attach
Mockito's JVM agent; the permitted rerun passed. An initial test incorrectly used
skip limit zero, which Batch 6 rejects; the corrected test exceeds a positive skip
limit and verifies the resulting asynchronous failure.

Retired Eclipse module metadata was preserved locally at
`/private/tmp/trade-batch-legacy-ide-pv6rpl9u` and removed from the source layout;
re-import the Maven reactor in Eclipse. Verification did not deploy or restart a
service. Public job endpoints and UI import implementation remain outside this
module split. The user subsequently authorized commit and push. PostgreSQL
CLI execution, restart recovery and legacy multi-file truncation safety remain
unverified. Coin remains unfinished; see [status](../COIN_BATCH_RUNBOOK.md).

## Build failure repair — 16 November 2026

Before publishing `719606a`, `mvn -o verify -Pdev` passed all seven reactor projects:
**206 tests (1 batch + 205 REST), zero failures/errors/skips**, plus packaging and
coverage-report generation. It ran against `08099d7` plus the changes committed as
`719606a`. Log: `/private/tmp/trade-pre-push-20261116-authorized.log` (local, ephemeral).

The initial sandbox run failed on Docker socket access and Mockito agent attachment;
the authorized rerun passed. PostgreSQL tests used disposable containers, not the
configured application databases. UI was unchanged and its checks were not rerun.
No coverage percentage is claimed, and this was not a clean-build verification.

That historical passing suite included:

- H2 and PostgreSQL ownership, profile, recovery and portfolio analytics checks;
  `PostgresSessionAndOwnershipTest` repeats all 16 ownership cases on PostgreSQL.
- Controller/DTO/reference/pagination behavior, registration and SMTP mock tests.
- Selected V10/V11/V12 migration conflict/rollback checks.
- `RestWorkspaceStartupTest` for current REST/owned beans and exclusion of batch
  infrastructure from the full workspace output.
- One `CoinComponentTest` scan-isolation test. It does not execute a Coin import;
  remaining parser/validator test shells do not establish behavior.

Publication excluded all `target` paths, and the committed tree contained none.
Existing source whitespace warnings were preserved. No database migration,
application import, deployment or service restart occurred.

## Historical results

These runs apply to the source/worktree stated, including then-uncommitted changes.
They must not be relabeled as current coverage.

| Date / baseline | Executed checks and result | Scope and limits |
|---|---|---|
| 6 October / `70b9f2c` | `mvn -o verify -Pdev`: 211 tests; UI 114 tests; Vite build | All passed after sandbox reruns. Non-clean coverage could contain accumulated data. [Stored evidence](VERIFICATION_RESULTS.json). |
| 6–7 October / `70b9f2c` | Plist/shell syntax; artifact manifests; read-only catalogs; synthetic fast-lane SQL probe | No project HTTP listeners observed then. MCP packaged main absent. [Schema snapshot](SCHEMA_SNAPSHOT.json) is dated, not current runtime evidence. |
| 8 October / `70b9f2c` + original Coin implementation | `mvn -o clean verify -Pdev`: 258 tests, including 47 Coin | Disposable PostgreSQL, lifecycle/replay/rollback and new-JVM restart. Source-identical isolated rerun avoided shared-workspace class rewriting; no aggregate coverage percentage. No frontend rerun. |
| 9 October / `70b9f2c` + upload integration | Isolated clean Maven: 270 tests (47 batch + 223 REST); focused upload/controller 36; UI 119; Vite build | Actual authenticated multipart HTTP into disposable PostgreSQL; pool/context isolation, old file-only/options/replay contract. Source/POM hashes matched the workspace. Removed implementation now. |
| 9 October / `4f2dc67` + scan fix | `mvn -o verify -pl trade-rest -am`: 272 tests (47 batch + 225 REST) and packaging | Workspace scan collision reproduced and fixed. UI/MCP excluded from this scoped run; original pasted exception lacked its deepest cause. |
| 13 October / `08099d7` + table-removal changes | `mvn -o clean verify -Pdev`: 274 tests (49 batch + 225 REST); UI 119; Vite build; diff whitespace check | V15 populated upgrade/rollback, overlap acceptance, import/replay and restart then tested. Those Coin suites were later removed. No full fresh V1–V15 install or live migration. |
| 13 October / `08099d7` + POJO addition and surrounding rewrite | `mvn -o verify -pl trade-model -am`: compiled/packaged | Model had no tests; this did not verify the surrounding rewrite. |

Every successful test run above reported zero failures/errors/skips. The October
backend/frontend sandbox failures were followed by approved successful runs; failures
were not counted as passes. Historical logs included `/tmp/coin-full-reactor-clean-verify.log`,
`/tmp/coin-batch-isolated-verify.log`, `/tmp/coin-upload-full-verify.log`,
`/tmp/trade-rest-startup-final-verify.log` and `/private/tmp/coin-removal-full.log`.
Their continued filesystem availability is not assumed.

The Eclipse investigation found the Coin classifier resolving to the full batch
workspace, registering legacy/Coin configurations together. Explicit REST scan
exclusions fixed the reproduced collision. A later reflection probe succeeded;
it did not prove the cause of the original incomplete stack trace or live startup.

## Documentation reconciliation — 16 November 2026

Starting from clean `719606a`, the Markdown was reconciled with source, POMs,
configuration, migrations and test declarations. Only 19 Markdown files changed;
AGENTS.md and the JSON evidence snapshots were preserved. The full 20-file Markdown
set is about 73% shorter by word count. Checks passed for all 324 local links and
anchors, code-fence/table structure, stale-reference review and `git diff --check`.
Application code/configuration was unchanged and application suites were not rerun.
The earlier 206-test run was the latest executed backend result at that date.

## Remaining verification gaps

- Coin parser, job/step, writers, uploads, identity/replay/lifecycle and V15 upgrade
  tests in the **current** tree; historical tests were removed.
- Fresh V1–V15 installation, actual deployment Flyway history/schema/extensions,
  owner backfill and live uniqueness. Do not use application databases as test fixtures.
- Live REST/browser cookie/CSRF flows, SMTP delivery and reset-link origin.
- Legacy batch on PostgreSQL, restart recovery, complete skip-policy coverage and
  multi-file deletion safety. The new split tests exercise H2 execution and metadata;
  they do not establish these remaining behaviors.
- MCP tool/resource discovery, generated schemas and Java mapper behavior through
  the transport. Packaged startup and HTTP health were verified on 7 December 2026.
- Browser event/layout/accessibility automation. UI tests use helper tests, mocked
  fetch, SSR and temporary loopback proxy servers; they are not browser E2E checks.

[PostgresTestDatabase](../../trade-rest/src/test/java/com/trading/support/PostgresTestDatabase.java)
creates fixed-purpose disposable PostgreSQL 16 containers; startup failures fail
tests. Recovery mail is mocked, and H2 contexts use in-memory schemas. Build/report
commands are maintained in [README](../../README.md#build-and-test).

## Coin missing-fund creation — 2 December 2026

At `8bd66e054bc21d4b2a92a15f944713c18968d0bc` on `feature/batch-testing`,
plus the uncommitted processor/test/documentation changes, full
`mvn -o verify -Pdev` passed **308 tests** (60 core, 4 CLI, 244 REST), with
zero failures/errors/skips. The sandbox attempt could not initialize Mockito's
self-attaching agent; the approved external rerun passed.

[CoinRecordProcessorTest](../../trade-batch-parent/trade-batch-core/src/test/java/com/trading/coin/CoinRecordProcessorTest.java)
covers authoritative source fields, returned persistent ID linkage and sanitized
creation failures, alongside existing-fund/account/filter guards.
[PostgresCoinPersistenceIntegrationTest](../../trade-rest/src/test/java/com/trading/upload/PostgresCoinPersistenceIntegrationTest.java)
passed 22 cases, including one created fund reused across 251 rows, owner isolation
when only another owner has the ISIN, and fund/transaction rollback with successful
whole-file retry. Atomicity probes now use an invalid existing fund for lookup
failure rather than expecting missing-fund rejection. `git diff --check` passed.
No deployed service or application database was changed; concurrent creation and
live browser-to-job behavior were not tested.

## Unused table retirement V16 — 2 December 2026

At `8bd66e054bc21d4b2a92a15f944713c18968d0bc` plus the uncommitted V16/test/docs
changes and prior Coin changes, the targeted Maven reactor command
`mvn -o -pl trade-rest -am test -Dtest=PostgresUnusedTableMigrationTest -Dsurefire.failIfNoSpecifiedTests=false`
passed **3 tests**, zero failures/errors/skips. Docker access required an approved
rerun outside the sandbox. [PostgresUnusedTableMigrationTest](../../trade-rest/src/test/java/com/trading/orders/PostgresUnusedTableMigrationTest.java)
verifies real PostgreSQL V15-to-V16 cleanup, Flyway history/validation/rerun,
active-table retention, nonempty-data refusal and transactional rollback when an
unexpected view depends on a retired table. Uses V2/V3/V5–V15 and V4's chat DDL;
unrelated V1/vector initialization and live deployment were not tested.
The prior 308-test result predates V16; the full suite was not rerun for this task.

## Upstox historical candle service — 2 December 2026

At `9806c6257492e2f401b8ac203b0b7877ca7a58f0` plus the new model/SDK/service/tests,
all reactor modules passed `mvn -o verify -Pdev
-Dtest=UpstoxHistoricalCandleServiceTest,RestWorkspaceStartupTest
-Dsurefire.failIfNoSpecifiedTests=false`. **19 selected tests passed** (18 service,
1 REST startup scan), zero failures/errors/skips. This is not a full-suite result.

[UpstoxHistoricalCandleServiceTest](../../trade-repository/src/test/java/com/trading/repository/market/UpstoxHistoricalCandleServiceTest.java)
intercepts the real SDK HTTP client and verifies exact URL encoding, Accept/Bearer,
India date boundaries, configuration, seven-field response mapping, decimal/large
integer precision, empty data, malformed responses and safe errors. Initial failures
identified SDK 1.30's default wildcard Accept and omitted authentication; explicit
headers fixed both. SDK download/model compile required approved Maven-cache access;
the final selected-test reactor verification ran in the sandbox.

A subsequent user-authorized live request through the actual service succeeded;
the token was supplied only in process memory and no response file was stored.
The pre-existing `PostgresTestDatabase.java` edit was preserved; PostgreSQL and full
regression tests were not executed.

The later user-requested local properties integration was verified with the same
selected-test command: all modules built and all 19 tests passed again. A Spring
context loaded the ignored `upstox.properties` resource and initialized the service;
credential values were not displayed. `git check-ignore` confirmed the source file
is excluded; it is intentionally available as a local classpath resource.

### SDK-only response follow-up — 2 December 2026

After removing the custom model/mapper at the user's request, all reactor modules
passed `mvn -o clean verify -Pdev -Dtest=UpstoxHistoricalCandleServiceTest,RestWorkspaceStartupTest -Dsurefire.failIfNoSpecifiedTests=false`.
**13 selected tests passed** (12 service, 1 REST scan), no failures/errors/skips.
The service returns the SDK response object unchanged; tests assert identity,
SDK candle structure and retained request/precision behavior. Custom-model
validation tests were replaced because that conversion no longer exists. The
clean build removes obsolete custom-model class files. Earlier live-call evidence
predates this follow-up; no live call or full regression suite was rerun.

## Optional candle linking — 4 December 2026

Baseline `14956c08b9d993ea32f44e75d5f8df1e642e6975` plus the pending V18/V19,
candle-link implementation and pre-existing staged V16 edit. See
[implementation](../../ARCHITECTURE.md#optional-candle-linking-on-fund-creation--4-december-2026).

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

No live Upstox call, application database migration or application restart was
performed. Tests use synthetic SDK HTTP responses and disposable PostgreSQL/H2.

## Parameterized candle instruments — 4 December 2026

At `70821638b661270d6e27c1993b27469815310eb3` on `feature/batch-testing` plus the
service/test/documentation changes, the clean selected-test build passed all
nine Maven projects and **60 tests**, zero failures/errors/skips:

```bash
mvn -o clean verify -Pdev \
  -Dtest=UpstoxHistoricalCandleServiceTest,PostgresUpstoxHistoricalCandleTest,PostgresCandleIdBackfillTest,RestWorkspaceStartupTest \
  -Dsurefire.failIfNoSpecifiedTests=false
```

The 36 service cases verify the Nifty 50 default, exact URL encoding, configured
and per-call raw/encoded input, correct persistence/lookup key, unchanged default
after a per-call override, and invalid-input rejection before HTTP or persistence.
The 19 PostgreSQL candle cases include raw/encoded inputs refreshing the same rows
and IDs and selecting the correct daily series. Four backfill cases and one REST
startup scan also pass. SDK HTTP responses are synthetic; PostgreSQL is disposable.

The initial sandbox attempt could not initialize Mockito's self-attaching agent.
An approved external run passed; its stale JaCoCo data warning was eliminated by
the final clean run above. Log: `/tmp/upstox-instrument-clean-verify.log`.
`git diff --check`, launcher shell syntax, and `--help` checks passed. This is a
selected-test build, not a full regression run. No live Upstox call, application
database update/migration, service restart, commit or push was performed.

## Dual benchmark references — 4 December 2026

Baseline `70821638b661270d6e27c1993b27469815310eb3` on `feature/batch-testing`,
plus the uncommitted instrument-parameterization and dual-reference work.

The targeted build passed **all nine Maven projects and 43 PostgreSQL tests**:

```bash
mvn -o verify -Pdev \
  -Dtest=PostgresBenchmarkLinkingTest,PostgresCandleIdBackfillTest,PostgresMutualFundCandleMigrationTest,PostgresCoinPersistenceIntegrationTest \
  -Dsurefire.failIfNoSpecifiedTests=false
```

Coverage: 9 real manual/CSV-to-SQL benchmark cases; 6 backfill cases; 5 V19/V20
migration cases; 23 Coin persistence cases. Tests verify exact-date separate
SENSEX/Nifty 50 IDs, both repository variants, unchanged HTTP DTOs, per-file date
caching across 252 imported records, PROCESSING filtering, independent HTTP/SQL/
empty-data failures, partial-link retry and preservation, and financial rollback.
V20 tests verify retained SENSEX links, reclassified Nifty 50 links, NULL handling,
foreign keys/indexes, repeat Flyway execution, and rejection of other instruments.

Final full `mvn -o clean verify -Pdev` executed **388 tests: 386 passed, 2 failures,
0 errors/skips**. All changed functionality and its callers passed. Only the
pre-existing `PostgresUnusedTableMigrationTest.dropsOnlyRetiredTablesAndPreservesFrameworkAndApplicationTables`
and `nonemptyTableAbortsWithoutDroppingAnyRetiredTable` fail: V16 retains
spring_ai_chat_memory while those tests still expect retirement. V16 and that test
are unchanged from HEAD. REST packaging/aggregate coverage did not complete in
this full run because of those failures; the targeted build above did package.

The initial run found that ResourceDatabasePopulator splits PostgreSQL DO blocks;
fixtures now apply V20 through Flyway after loading earlier table definitions.
The corrected tests pass both targeted and full runs. Logs:
`/tmp/dual-benchmark-focused-verify.log`, `/tmp/dual-benchmark-full-verify.log`.
`git diff --check`, shell syntax and launcher help pass. Synthetic provider data
and disposable PostgreSQL only; no application migration/backfill, live Upstox
request, restart, commit or push. A full V1–V20 installation remains unverified.

## Value-history benchmark chart — 4 December 2026

Baseline `c80ea0bf43e634bf464df188f3a856f2b13ec319` on `feature/batch-testing`
plus the uncommitted chart/API/test/documentation changes. The user asked to run
tests themselves, so **no tests were executed** for this task.

Executed successfully:

- `mvn -o -Pdev -pl trade-rest -am test-compile -DskipTests`: application and test
  compilation across six selected reactor projects. Log: `/tmp/benchmark-test-compile.log`.
- `npm --prefix trade-ui run build`: production Vite build. Log: `/tmp/benchmark-ui-build.log`.
- Vite SSR compilation of `src/App.test.jsx` using the UI test runner's build
  options, including the new chart tests; generated bundle was not executed.
- `git diff --check`.

Added test sources cover shared baselines/range changes, both benchmarks and all
OHLC selections, invalid/missing prices and broken line segments, zero/flat/single
observations, actual-mode independent axes, investment carry-in, selectors,
tooltips and unavailable states. The H2/PG shared ownership suite now covers both
OHLC objects, nullable independent links, retained valuations, ISO fields,
India-local midnight, wrong date/instrument/interval, and foreign-owner isolation.
These are intended checks, not reported passes. Run the UI tests with
`npm --prefix trade-ui test`, and backend tests with
`mvn -o -Pdev -pl trade-rest -am test`.

No live browser/API/database verification, migration, market-data fetch,
backfill, service restart, commit or push was performed.

### Follow-up: indexed cumulative investment

On 4 December, with the same baseline and preceding feature edits uncommitted,
the user requested the investment line in Indexed to 100 as well.
`npm --prefix trade-ui run build` passed (log
`/tmp/indexed-investment-ui-build.log`), the complete UI test bundle compiled,
and `git diff --check` passed. No tests were executed, per the user's request.
Updated test sources cover indexed investment including prior purchases,
transaction-only dates, same-date rebasing after range/benchmark/price changes,
zero/negative balances, unavailable starting amounts, axis extent and tooltips.
This follow-up changes only frontend behavior and documentation; no new backend
verification or live-browser check was performed.

## Explicit Java types and source review — 4 December 2026

Baseline `c80ea0bf43e634bf464df188f3a856f2b13ec319`, `feature/batch-testing`,
with the prior chart/API/investment work preserved uncommitted. The user requested
a code review and removal of every `var` usage.

The static review covered the current benchmark chart/history API changes and
the Java declaration replacements. The identified convention violations were
311 inferred declarations (59 main-source, 252 test-source) across 48 files in
repository, REST, batch core and CLI. They now use explicit types, including
generic collections, JDBC resources, Spring contexts, authentication objects and
test result types. Generic variance and resource closure were retained.
No additional blocking issue was identified in the reviewed chart/API changes;
this is source review, not runtime validation.

Executed checks:

- `mvn -o -Pdev test-compile -DskipTests` succeeded across all nine reactor
  projects after the cleanup; application and test compilation only. Log:
  `/tmp/explicit-types-after-compile.log`.
- Java/JavaScript source scans found no remaining `var` keyword outside generated
  output/dependencies. CSS custom-property `var(...)` functions remain valid CSS.
- A before/after source comparison verified that the 48 Java cleanup files
  changed only declaration types and imports relative to their pre-cleanup state.
- `git diff --check` passed.

The first compilation caught incorrectly shortened subpackage type names in
the mechanical replacement; those names/imports were corrected before the final
successful reactor compilation. No new tests were needed for declaration-only
edits, and no tests were executed, as requested by the user. Existing chart tests
remain prepared for the user's run. No application restart, database changes,
commit or push.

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
copy; [verification](#coin-field-mapper-and-detailed-review--30-november-2026)
records their scope and logs.
