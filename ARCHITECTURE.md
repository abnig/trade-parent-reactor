# Application architecture

Current source reconciled on 11 December 2026 at `7e7d079` on
`fix/coin-folio-identity`, including the uncommitted Coin lifecycle implementation.
The dated sections retain their original change history. Runtime/test evidence is kept
separately in [Verification](docs/project-understanding/VERIFICATION.md).

Read [module dependencies](#module-dependencies), [backend components](#backend-components),
[shared DB configuration](#shared-database-configuration--7-december-2026) and
[legacy batch processing](#batch-processing).

## Module dependencies

```mermaid
flowchart LR
  Model[trade-model] --> Repo[trade-repository]
  Repo --> REST[trade-rest]
  subgraph BatchParent[trade-batch-parent]
    Core[trade-batch-core] --> CLI[trade-batch-cli]
  end
  Repo --> Core
  Repo --> MCP[trade-mcp-server]
  Core --> REST
  UI[trade-ui] -->|same-origin HTTP| REST
  Model -.-> Coverage[trade-coverage]
  Repo -.-> Coverage
  REST -.-> Coverage
  Core -.-> Coverage
  CLI -.-> Coverage
  MCP -.-> Coverage
```

Arrows from Java modules indicate library consumption. `trade-batch-parent` is a
POM-only child of the root, aggregating core and CLI. REST consumes the ordinary
core JAR; Boot Batch startup and executable packaging belong to CLI. The old
classifiers are removed. REST explicitly invokes an isolated Coin job through core;
field mapping and atomic owner-scoped transaction persistence are implemented.
Account/ISIN/folio matching and the file-only UI contract are implemented. Remaining
validation and provider status policy remain tracked in the Coin guide. Processor deduplication, single-table file history and whole-file undo/reload are implemented.

## Application boundaries

| Area | Current implementation |
|---|---|
| Portfolio REST | Controllers → request-scoped primary owned repositories → bound JDBC SQL |
| Authentication/profile/recovery | Spring Security plus dedicated services and JDBC repositories; BCrypt passwords, session/CSRF, credential-version checks |
| Legacy CSV | `com.trading.kite` runners → Spring Batch readers/processors/writers → JPA trade/ledger repositories |
| Coin | Multipart staging → isolated synchronous `coin-transaction-upload-job` with field mapping and atomic owner-scoped transaction persistence; processor deduplication, JSONB file history and whole-file undo/reload; strict header/provider posting policy remains |
| MCP | Separate WebFlux/Spring AI process → raw trade/ledger repositories; no REST owner context |
| UI | React component state and manual navigation; shared `api.js`; custom SVG analytics charts |

[Components](#backend-components) lists source entry points.
No queue, external order execution/NAV integration, admin API or model inference
workflow is implemented. Upstox historical benchmark fetching/persistence is implemented. Declared Ollama/vector/chat dependencies are not application flows.

## Persistence and authorization

Mutual-fund and account/security persistence uses `JdbcTemplate` or
`NamedParameterJdbcTemplate`, explicit SQL and POJOs. Legacy trade/ledger persistence
still uses Spring Data JPA. SQL migrations belong to `trade-repository`.

The authenticated principal fixes the owner for REST broker, fund, transaction and
value repositories. Child access is constrained through broker ownership; client
`ownerUserId` values cannot select a different portfolio. Analytics passes the
principal ID explicitly. Coin file history and undo likewise pass the authenticated
owner explicitly to `CoinUploadRepository`; they do not trust a client owner ID.
Raw trade/ledger tables and MCP queries have no equivalent
user ownership. [Multi-user status](docs/project-understanding/WORKFLOWS.md#multi-user-access-and-gaps) records gaps.

Registration, profile and recovery use explicit transactional boundaries. Ordinary
portfolio controller validation, mutation and reread are separate operations;
list/count pagination also uses separate queries. There is no general optimistic
locking or request-idempotency mechanism. Legacy batch commits chunks; earlier
chunks can remain after a later failure.

Coin import and undo each use a business transaction and a PostgreSQL owner advisory
lock. Provenance identifies transactions created by a file; duplicate references do
not transfer that ownership. Normal transaction/analytics reads exclude
`CANCELLED_BY_USER`, while explicit upload history includes cancelled records.

Flyway and Hibernate DDL are disabled by application configuration. V1–V21 define
the intended schema, not the observed state of a deployed database. The retained
7 October catalog snapshot is historical. See [Data model](docs/project-understanding/DATA_MODEL.md).

## Runtime and integration

| Process | Entry point / configuration |
|---|---|
| REST | `com.trading.TradeRestApplication`; dev 6666, prod 8888 |
| Batch CLI JAR | `com.trading.kite.TradeBatchApplication`; selects trade/ledger with `batch.job`, uses JDBC metadata and waits for completion |
| MCP | `com.trading.TradeMcpServerApplication`; matching executable main class, loopback 8081 |
| UI | Vite 7777 in development; production Node static/proxy server 9999 |

REST, MCP and batch CLI import `classpath:db/application.properties` from their
existing `trade-repository` dependency. Profile variants in that same directory
own dev/prod URLs; credentials are external. Each executable keeps only its
runtime-specific settings locally. Spring Boot configures the datasource and
JDBC templates, including MCP after the 7 December refactor; no new module or
dependency edge is introduced. See [configuration details](#shared-database-configuration--7-december-2026).

REST excludes `com.trading.kite` and Coin batch/service/launcher classes from its
component scan. REST resolves the same core library in Maven and IDE launches,
without a dependency on CLI. `RestWorkspaceStartupTest` checks the absence of
CLI/Boot Batch classes and exclusion of job infrastructure from REST startup.
`CoinUploadConfiguration` supplies the explicit launcher; its per-request context
uses the host datasource and owner-bound repositories without registering Batch
infrastructure in the REST root context.

Browser requests use same-origin cookies and fresh CSRF tokens for mutations.
SMTP is used for recovery/reminders. Production topology and startup behavior are
owned by [Deployment architecture](DEPLOYMENT_ARCHITECTURE.md).

## Detailed references

[API and UI](docs/project-understanding/CONTRACTS_AND_UI.md),
[business/calculation workflows](docs/project-understanding/WORKFLOWS.md),
[batch behavior](#batch-processing), and
[Coin completion gaps](docs/COIN_BATCH_RUNBOOK.md) provide the detailed contracts.

## Backend components

Source baseline: `719606a`, 16 November 2026; batch module boundaries updated at
`5c2ec5c` plus the split, 30 November 2026. See [Architecture](ARCHITECTURE.md)
for module boundaries and [Contracts](docs/project-understanding/CONTRACTS_AND_UI.md) for HTTP behavior.

### REST and security

| Component | Responsibility |
|---|---|
| [TradeRestApplication](trade-rest/src/main/java/com/trading/TradeRestApplication.java) | Starts REST; excludes legacy Kite and Coin batch/service/launcher classes from scanning |
| [SecurityConfiguration](trade-rest/src/main/java/com/trading/security/SecurityConfiguration.java) | Session login/logout, BCrypt, CSRF, public routes and protected requests |
| [CredentialVersionFilter](trade-rest/src/main/java/com/trading/security/CredentialVersionFilter.java) | Rechecks account eligibility and credential version; invalidates stale sessions |
| [OwnedPortfolioConfiguration](trade-rest/src/main/java/com/trading/security/OwnedPortfolioConfiguration.java) | Four request-scoped primary repository interfaces, fixed to the authenticated principal |
| [SessionController](trade-rest/src/main/java/com/trading/controller/SessionController.java) | CSRF token and safe current-user response |
| [RegistrationService](trade-rest/src/main/java/com/trading/service/RegistrationService.java) | Validates/hashes credentials; transactionally creates user/profile/ROLE_USER and optional recovery enrollment |
| [UserProfileService](trade-rest/src/main/java/com/trading/profile/UserProfileService.java) | Strict profile updates, current-password checks for email/hint changes, locked account/version validation |
| [PasswordRecoveryService](trade-rest/src/main/java/com/trading/recovery/PasswordRecoveryService.java) | Enrollment, challenges, answer verification, reset tokens and username reminders |
| [SmtpResetMailSender](trade-rest/src/main/java/com/trading/recovery/SmtpResetMailSender.java) | Validates mail/reset-link configuration and sends to the stored address |
| [MutualFundReferenceValidator](trade-rest/src/main/java/com/trading/validation/MutualFundReferenceValidator.java) | Requires accessible broker/fund parents before mutations |
| [CoinUploadController](trade-rest/src/main/java/com/trading/controller/CoinUploadController.java) | Owner-bound file, source-row and created-transaction pages; whole-file undo; session/CSRF guards |
| [GlobalExceptionHandler](trade-rest/src/main/java/com/trading/exception/GlobalExceptionHandler.java) | Validation, missing-record, integrity, upload and unexpected-error responses; profile/recovery/security also have local handlers |

Portfolio controllers call repositories directly. `MutualFundTxnDto` and
`MutualFundValueDto` validate/convert calendar dates; `PagedResponse` and repository
`PageRequest` enforce paging bounds. Source links and route-level behavior are in
[Contracts and UI](docs/project-understanding/CONTRACTS_AND_UI.md).

### Repository contracts and implementations

All repository contracts and SQL implementations live in `trade-repository`.

| Component family | Data and behavior |
|---|---|
| [JdbcUserPortfolioRepositoryFactory](trade-repository/src/main/java/com/trading/repository/impl/JdbcUserPortfolioRepositoryFactory.java) | Constructs four owned repositories; rejects nonpositive owner IDs |
| [OwnedPortfolioJdbc](trade-repository/src/main/java/com/trading/repository/impl/OwnedPortfolioJdbc.java) | Shared named JDBC parameters, owner predicates, key/affected-row checks |
| [OwnedBrokerRepository](trade-repository/src/main/java/com/trading/repository/impl/OwnedBrokerRepository.java) | Broker CRUD/paging; forces bound owner on insert, prevents reassignment; owner lookup intersects supplied and bound owners |
| [OwnedFundRepository](trade-repository/src/main/java/com/trading/repository/impl/OwnedFundRepository.java) | Fund CRUD/paging, parent ownership and metadata; account/ISIN candidate lookup preserves all folios for explicit Coin matching; legacy ISIN lookup remains |
| [OwnedTxnRepository](trade-repository/src/main/java/com/trading/repository/impl/OwnedTxnRepository.java) | Active transactions, summaries and history; account/order candidates; creator-file audit reads; imported-row mutation guards |
| [JdbcCoinUploadRepository](trade-repository/src/main/java/com/trading/repository/impl/JdbcCoinUploadRepository.java) | Implements CoinUploadRepository: owner locks, generation reservation, guarded attempts, JSONB finalization/paging and atomic undo |
| [OwnedValueRepository](trade-repository/src/main/java/com/trading/repository/impl/OwnedValueRepository.java) | Valuation CRUD/paging; latest management row uses full timestamp descending then ID ascending |
| Legacy `MutualFund*RepositoryImpl` classes | Unscoped JDBC implementations remain available outside REST's primary owned beans |
| [JdbcAnalyticsRepository](trade-repository/src/main/java/com/trading/repository/impl/JdbcAnalyticsRepository.java) | Explicit owner argument; fund/history reads and portfolio aggregation excluding cancelled postings |
| [JdbcLoginAccountRepository](trade-repository/src/main/java/com/trading/repository/impl/JdbcLoginAccountRepository.java) | Username, password hash, flags, roles and credential-version reads |
| [UserRegistrationRepositoryImpl](trade-repository/src/main/java/com/trading/repository/impl/UserRegistrationRepositoryImpl.java) | User/details/ROLE_USER inserts |
| [JdbcUserProfileRepository](trade-repository/src/main/java/com/trading/repository/impl/JdbcUserProfileRepository.java) | Locked profile/email/hint changes and recovery invalidation |
| [JdbcPasswordRecoveryRepository](trade-repository/src/main/java/com/trading/repository/impl/JdbcPasswordRecoveryRepository.java) | Answers, rate counters, challenge attempts, one-use tokens and versioned password updates |
| [TradeRecordRepository](trade-repository/src/main/java/com/trading/repository/impl/TradeRecordRepository.java), [LedgerRecordRepository](trade-repository/src/main/java/com/trading/repository/impl/LedgerRecordRepository.java) | JPA CSV persistence and global MCP reads |
| [TradeRecordFastLaneRepositoryImpl](trade-repository/src/main/java/com/trading/repository/impl/TradeRecordFastLaneRepositoryImpl.java) | JDBC grouping of consecutive buy/sell records; unweighted price averages |

The manual order model/repository/factory method and `JdbcCoinImportRepository`
were removed. V16 retires the unused SQL order/audit tables when empty; see [Data model](docs/project-understanding/DATA_MODEL.md).

<a id="build-repair-and-current-workspace--16-november-2026"></a>

### Historical build repair — 16 November 2026

The published checkpoint retains REST's owner-scoped beans and broker pagination.
`SessionAndOwnershipTest` and its PostgreSQL subclass exercise cross-owner access,
parent reassignment, summaries and the broker-owner/fund-ISIN lookups.
`RestWorkspaceStartupTest` checks that the full batch workspace output does not
register Coin or legacy batch infrastructure in REST. See [dated results](docs/project-understanding/VERIFICATION.md).

The Coin upload implementation was removed during the November rewrite. On
30 November, the bridge was restored:
[MutualFundTxnController.uploadZerodhaTransactions](trade-rest/src/main/java/com/trading/controller/MutualFundTxnController.java)
passes the session owner and multipart file to
[ZerodhaTransactionUploadService](trade-rest/src/main/java/com/trading/upload/ZerodhaTransactionUploadService.java)
for bounded staging, synchronous launch and cleanup. `CoinUploadConfiguration`
constructs the core launcher, which creates an isolated Coin context per invocation.
The [Coin status guide](docs/COIN_BATCH_RUNBOOK.md) documents the new job wiring and
implemented field mapping, CSV-based missing-fund creation, explicit account/folio
matching, class-based writer delegation and whole-file transaction boundary. The transaction writer saves through the
owner-scoped repository; production-path PostgreSQL tests cover persistence and
rollback. The later 11 December implementation adds processor duplicate detection,
file history and whole-file undo/reload; its current contract is in the Coin guide.

### Batch and MCP

The `trade-batch-parent` POM aggregates `trade-batch-core` and `trade-batch-cli`.
The Java packages remain `com.trading.kite` and `com.trading.coin`. Core holds job
definitions and execution services; CLI owns application classes, Boot Batch startup,
configuration files and job selection. REST depends directly on core, replacing the
classifier workaround, and continues to exclude job infrastructure from its scan.
CSV schemas, transactions, execution APIs and deletion hazards are documented in
[Batch architecture](#batch-processing).

[McpConfig](trade-mcp-server/src/main/java/com/trading/mcp/conf/McpConfig.java)
provides only tool callback wiring; Spring Boot configures the datasource and
JDBC templates from the shared database properties described below.
[TradeMcpServerTools](trade-mcp-server/src/main/java/com/trading/mcp/tools/TradeMcpServerTools.java)
and [TradeMcpServerResources](trade-mcp-server/src/main/java/com/trading/mcp/resources/TradeMcpServerResources.java)
define the read interfaces. [MCP contracts](docs/project-understanding/WORKFLOWS.md#mcp-contracts-and-independent-runtime)
record SQL semantics and runtime gaps.

### Shared database configuration — 7 December 2026

**C:** REST, MCP and batch CLI now import
[`classpath:db/application.properties`](trade-repository/src/main/resources/db/application.properties)
through `spring.config.import` in each executable's `application.properties`.
The existing repository dependency packages the shared resource. Spring Boot's
Config Data loader also loads its sibling
[`application-dev.properties`](trade-repository/src/main/resources/db/application-dev.properties)
or [`application-prod.properties`](trade-repository/src/main/resources/db/application-prod.properties).
Default profile is dev; URLs remain `postgresd/public` and `postgresp/public`.
External `DB_USERNAME`/`DB_PASSWORD` supply credentials without embedded fallbacks;
standard Spring datasource environment/command-line overrides take precedence.
Direct Maven/Java launches do not source the deployment environment file. The
[local startup guide](README.md#database-credentials-for-local-startup) covers loading
credentials and checking health; no committed credential fallback is provided.

Shared settings include the PostgreSQL driver/dialect, disabled JPA DDL and
Flyway/SQL initialization. REST retains migration policy options, ports, mail and
uploads; CLI retains its Batch job/metadata controls. The alternate `coin.properties`
scaffold is unchanged. MCP keeps its identity, port/binding, protocol and logging
settings plus the shared import. Its DB-only profile files and CLI's equivalents
were removed; REST's profile files retain only its port/mail/recovery settings.

`McpConfig` no longer creates a custom `HikariDataSource` or
`NamedParameterJdbcTemplate`. Boot autoconfiguration supplies these and
`JdbcTemplate` like the other runtimes. MCP's previous hard-coded pool settings
and driver `healthCheck` property are removed; standard `spring.datasource.hikari.*`
configuration now controls the pool. No new dependency/module or repository/MCP
contract change. The prior main-class fix is preserved.

**Verification:** The initial refactor was source-reviewed with builds left to
the user. On 7 December the Coin identity implementation ran a full clean build:
all 450 tests passed, including five `SharedDatabasePropertiesTest` cases for
default/dev/prod selection, overrides and missing credentials. See the dated
[verification](docs/project-understanding/VERIFICATION.md#coin-account-and-folio-identity-fix--7-december-2026).
Use a clean build to remove deleted profile resources; packaged MCP startup after
this config refactor remains unverified.

### Upstox historical candle service — 2 December 2026

**C:** Added at `9806c6257492e2f401b8ac203b0b7877ca7a58f0` plus uncommitted
changes. [UpstoxHistoricalCandleService](trade-repository/src/main/java/com/trading/repository/market/UpstoxHistoricalCandleService.java)
is a constructor-configured Spring `@Service` in `trade-repository`.
`fetchHistoricalCandles()` calls SDK `HistoryV3Api.getHistoricalCandleData1`
with today's India calendar date as `toDate` and yesterday as `fromDate`.
Defaults are named constants; injected settings remain final after construction.

| Setting | Default / source |
|---|---|
| `upstox.access-token` | External token; falls back to `UPSTOX_ACCESS_TOKEN` |
| `upstox.historical.instrument-key` | `NSE_INDEX\|Nifty 50` (since 4 December; raw or URL-encoded input) |
| `upstox.historical.unit` | `days` |
| `upstox.historical.interval` | `1` |

Example non-secret application configuration:

```properties
upstox.historical.instrument-key=NSE_INDEX|Nifty 50
upstox.historical.unit=days
upstox.historical.interval=1
```

The service optionally loads `classpath:upstox.properties`. At the user's request,
the local token and settings are stored in
`trade-repository/src/main/resources/upstox.properties`, excluded by `.gitignore`
and created with owner-only file permissions. No credential value is documented
or committed. Maven includes this local resource in built artifacts, so those
artifacts also contain local credentials. External properties/environment remain
available for other installations. No token is required merely to start the
application, but an invocation without one fails before HTTP. A dedicated
`ApiClient` avoids changing SDK global authentication. Connect/read timeouts
are 10/30 seconds. SDK 1.30's V3 method defaults to `Accept: */*` and has an
empty authentication-scheme list, so the service explicitly sets JSON Accept
and Bearer Authorization as well as configuring OAuth. API errors expose only
a safe message/status, not the SDK response body, headers or exception chain.

The requested `com.upstox.api:upstox-java-sdk:1.30` dependency is in
[trade-model/pom.xml](trade-model/pom.xml).
The service directly returns the SDK's `com.upstox.api.GetHistoricalCandleResponse`,
including SDK `HistoricalCandleData` and its `List<List<Object>>` candles.
The user explicitly requested SDK domain types instead of a custom model;
the custom `HistoricalCandleResponse` and its mapping code have been removed.
SDK timestamps remain strings and candle arrays retain their original shape.
The dedicated SDK Gson instance still parses Object numbers as BigDecimal to
preserve decimal and large integer precision. The 2 December fetch-only version
applied no custom candle validation or immutable-domain conversion; persistence
validation added on 3 December is described below.

Usage from an injected service:

```java
GetHistoricalCandleResponse response = upstoxHistoricalCandleService.fetchHistoricalCandles();
List<List<Object>> candles = response.getData().getCandles();
GetHistoricalCandleResponse selected = upstoxHistoricalCandleService.fetchHistoricalCandles("NSE_INDEX|Nifty 50");
Long candleId = upstoxHistoricalCandleService.fetchDailyCandleId("NSE_INDEX|Nifty 50", LocalDate.of(2026, 12, 1));
```

The service performs no scheduling and adds no REST/MCP endpoint.
Yesterday is the preceding calendar day, not a trading-calendar lookup; no candle
is invented for a date the provider omits. Official contract:
[Upstox V3 historical candles](https://upstox.com/developer/api-documentation/v3/get-historical-candle-data/).

**T:** Real SDK request construction/JSON parsing is tested using an in-process
HTTP interceptor, including the requested SENSEX URL, headers, configuration,
India date boundaries, precision, empty data, direct SDK response identity and error handling. See
[verification](docs/project-understanding/VERIFICATION.md#upstox-historical-candle-service--2-december-2026).
**R:** A user-authorized live call succeeded on 2 December using an ephemeral
process token. No API response file or market records were stored. The subsequent
user request to retain the token in a local properties file is documented above.

#### Shared candle persistence — 3 December 2026

At `0ee617cf7f9ae588442fac409c251c0fdb4ef1cf` plus this task's changes, the user
requested saving fetched candles as global data available to all users, without
any user or account association. This supersedes the fetch-only behavior above.

`UpstoxHistoricalCandleService.fetchHistoricalCandles` now requires a successful,
complete SDK response and passes its original candle arrays plus the configured
instrument/unit/interval to
[UpstoxHistoricalCandleRepository.saveCandles](trade-repository/src/main/java/com/trading/repository/market/UpstoxHistoricalCandleRepository.java).
It returns the same SDK response only after persistence succeeds. HTTP/SDK failures
do not write; persistence failures propagate rather than reporting a successful fetch.

[JdbcUpstoxHistoricalCandleRepository](trade-repository/src/main/java/com/trading/repository/market/JdbcUpstoxHistoricalCandleRepository.java)
validates seven fields per candle, parses the timestamp as `OffsetDateTime`, maps
OHLC to exact `BigDecimal`, and requires nonnegative integral volume/open interest
within `BIGINT` range. Invalid rows fail with a sanitized index-only message.
It uses bound JDBC parameters and PostgreSQL `ON CONFLICT DO UPDATE`; all rows
in a response share one Spring transaction. The HTTP call completes before this
transaction begins. Empty lists do not delete previously saved candles.

[V17](trade-repository/src/main/resources/db/migration/V17__upstox_historical_candles.sql)
creates `upstox_historical_candle` with a composite instrument/unit/interval/time
primary key and no foreign keys to users or accounts. Latest successful fetches
refresh OHLC/counts and `updated_at`. No new domain response model, dependency,
controller or scheduled job was added. The migration must be deployed before
saving nonempty responses; see [schema and date semantics](docs/project-understanding/DATA_MODEL.md#shared-upstox-historical-candles--3-december-2026).

### Optional candle linking on fund creation — 4 December 2026

`MutualFundTxnController.create` and `MutualFundValueController.create` validate
fund ownership, invoke
[MutualFundCandleService.resolveCandleIds](trade-repository/src/main/java/com/trading/repository/market/MutualFundCandleService.java)
with the record's local date, and save the two nullable IDs through the owner-scoped
repository. `CoinRecordMutualFundTxnWriter` performs the same enrichment for CSV
transactions; `CoinTransactionUploadJobService` passes the service into its isolated
context. Each file's writer caches both found IDs and missing results per date.
Filtered PROCESSING records never reach the writer.

`MutualFundCandleService.resolveCandleIds` explicitly requests `BSE_INDEX|SENSEX`
and `NSE_INDEX|Nifty 50` through `UpstoxHistoricalCandleService.fetchDailyCandleId`,
always days/1 with both request dates equal to the record date. This dual
enrichment is independent of the single-instrument service default. The
existing no-argument API retains yesterday/today and configured interval behavior.
`JdbcUpstoxHistoricalCandleRepository.findDailyCandleId` matches the exact India-local
day by timestamp bounds and daily series. Zero or multiple matching rows return
NULL; no previous-trading-day substitution occurs. A successful empty response may
still resolve a previously stored exact-date candle.

The optional service uses an explicit JDBC REQUIRES_NEW transaction per benchmark, suspending
Coin's JDBC file transaction. The candle writer uses an explicit JDBC transaction
template rather than REST's default JPA manager. HTTP/response/SQL failures are
caught outside the enrichment transaction and logged without provider/SQL details;
financial persistence continues with NULL for the failed benchmark. A successful
second benchmark remains available and linked. Ordinary fund/transaction SQL failures
still propagate and retain whole-file rollback. Independently committed shared
candles may remain after a failed file, but fund creation and transactions roll back.

`MutualFundTxn`/`MutualFundValue` and both owner-scoped/global JDBC implementations
map nullable sensexCandleId and nifty50CandleId. HTTP DTOs remain unchanged.
Owner-scoped updates keep both IDs for the same date and clear both on a date
change; they do not make another API call. V17–V20 must exist before these repository reads/writes. No migration deployment,
credential changes, external API call or service restart is part of this change.

### Parameterized candle instruments — 4 December 2026

**C:** At `70821638b661270d6e27c1993b27469815310eb3` on `feature/batch-testing`
plus this task's service/test/documentation changes,
`UpstoxHistoricalCandleService.DEFAULT_INSTRUMENT_KEY` is now `NSE_INDEX|Nifty 50`.
The ignored local property was also changed to Nifty 50; explicit external
configuration still overrides the default. Existing no-argument historical
fetches and `fetchDailyCandleId(LocalDate)` continue to use the configured key.
The later dual-reference change below supersedes this default for manual/Coin
enrichment and backfill: those paths explicitly fetch both benchmarks.

New `fetchHistoricalCandles(String requestedInstrumentKey)` and
`fetchDailyCandleId(String requestedInstrumentKey, LocalDate date)` overloads
select an instrument for one call without changing the service's final default.
Both configured and per-call keys accept raw or once-percent-encoded input.
`normalizeInstrumentKey` decodes URI escaping before the SDK and JDBC calls,
preserving literal plus characters, and rejects missing/blank keys, missing or
multiple separators, malformed escapes and double-encoded keys before HTTP.

The user explicitly confirmed storing `NSE_INDEX|Nifty 50` in the database.
The SDK encodes it as `NSE_INDEX%7CNifty%2050` in the request URL. Persistence and
daily-ID lookup use the same raw key, so the two input forms refresh the same
natural-key rows and retain their `candle_id` values. SDK response types, configured
interval behavior, exact India-local dates and transaction boundaries are unchanged.
See [verification](docs/project-understanding/VERIFICATION.md#parameterized-candle-instruments--4-december-2026).


### Separate SENSEX and Nifty 50 references — 4 December 2026

At `70821638b661270d6e27c1993b27469815310eb3` plus the uncommitted candle changes,
the user required both benchmark links on each transaction and valuation.
`MutualFundCandleService.resolveCandleIds` returns the immutable
[BenchmarkCandleIds](trade-model/src/main/java/com/trading/model/result/BenchmarkCandleIds.java)
result, containing independent nullable SENSEX/Nifty 50 IDs. This is an internal
reference result; the Upstox service still returns SDK responses unchanged.

Manual POST handlers stamp both fields after ownership validation. The Coin
writer caches the pair, including either/both missing results, per date per file;
PROCESSING rows are still filtered before enrichment. Each benchmark fetch/save
uses a separate JDBC REQUIRES_NEW transaction, so HTTP, empty-data or SQL failure
for one does not lose the other's candles or abort financial persistence.
Shared candle data may survive later financial rollback as before.

Both owner-scoped and global repositories insert/read both references. The
standalone backfill fills missing references independently, preserves nonnull
links, commits both financial-table updates for one date together, and reports
a date unresolved if either table still has a missing benchmark link.
See [V20 schema](docs/project-understanding/DATA_MODEL.md#separate-benchmark-references--4-december-2026) and
[backfill runbook](DEPLOYMENT_ARCHITECTURE.md#historical-candle-backfill). No module dependencies or HTTP
payloads changed. The V20 column rename requires coordinated application/schema
deployment; application Flyway remains disabled.

## Batch processing

The module split originated at `5c2ec5c`, 30 November 2026. Legacy trade/ledger
persistence still uses JPA. Coin is a separate JDBC transaction-import pipeline
with processor duplicate detection and file history/undo. Migrations belong to
`trade-repository`.

### Modules and entry points

```text
trade-batch-parent/                 POM parent, inherits trade-parent-reactor
  trade-batch-core/                 ordinary reusable JAR
  trade-batch-cli/                  executable Spring Boot JAR
```

The [parent POM](trade-batch-parent/pom.xml) aggregates both children. Core depends on
`trade-repository` and Spring Batch core; it has no Boot application, command-line
runner, application properties or Boot repackage plugin. Existing repository/model
Boot JPA dependencies remain transitive; this split does not migrate persistence.
Only [CLI](trade-batch-parent/trade-batch-cli/pom.xml) declares the Boot Batch starter and repackage
plugin. The former `coin-library` and nonfunctional `coin` classifiers are removed.

[TradeBatchApplication](trade-batch-parent/trade-batch-cli/src/main/java/com/trading/kite/TradeBatchApplication.java)
uses explicit configuration imports instead of a broad component scan.
[BatchCliConfiguration](trade-batch-parent/trade-batch-cli/src/main/java/com/trading/kite/cli/BatchCliConfiguration.java)
selects one pipeline with `batch.job=trade` (default) or `batch.job=ledger`; any other
value fails startup. The old ledger main class delegates with ledger selection.
The Coin application scaffold stays in CLI but is neither selected nor packaged as
an independent executable: it still has no main method. Coin now defines an upload
job with field mapping and owner-scoped transaction persistence. Provider
status-transition policy and full header validation remain open. Processor duplicate
detection, file provenance, history and undo/reload are implemented; see the
[Coin lifecycle](docs/COIN_BATCH_RUNBOOK.md#file-history-undo-and-reload).

[BatchCommandLineRunner](trade-batch-parent/trade-batch-cli/src/main/java/com/trading/kite/cli/BatchCommandLineRunner.java)
waits for every submitted execution. An unsuccessful execution fails startup and
the command exits nonzero; successful completion closes the application context,
worker executors and connection pool. `spring.batch.job.enabled=false` prevents
Boot auto-launch; the explicit CLI runner still runs the selected pipeline.

### Build and run

From the root, with a compatible JDK on PATH (POM target 25) and `DB_USERNAME` / `DB_PASSWORD` supplied externally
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

### Embedding core in REST or another host

REST now depends directly on `trade-batch-core`, so Maven and IDEs resolve the same
ordinary library. Its existing scan exclusions still prevent accidental registration
of legacy jobs and Coin infrastructure. REST starts without CLI runners, CLI properties,
or Boot Batch auto-configuration. The existing Coin upload route calls the
`CoinTransactionUploadJobService` explicitly. That service
creates an isolated Coin context with the host datasource and repositories bound to
the authenticated owner, runs `coin-transaction-upload-job` synchronously, and closes
only its own context. The 11 December file history endpoints and UI are separate
from the existing multipart upload contract.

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
`filename`, `LOGGED_IN_USER` and stable `uploadId`, non-identifying `inputFile`, and a step-scoped
reader/processor. The UUID identity parameter is removed.
The Coin reader skips one CSV header line (`setLinesToSkip(1)`, 1 December 2026);
input files must include that header and data mapping starts on line 2.
After parsing, `CoinRecordProcessor` filters `PROCESSING` rows before master
lookups; the tasklet counts them as filtered and sends no output to the writer.
`CoinFileImportTasklet` reads the whole file in one step transaction, flushing
writer batches of 100 without intermediate commits. `CoinRecordWriter` flattens
row output lists; Spring `SubclassClassifier` selects delegates for
`ClassifierCompositeItemWriter` by each element's runtime class. A unique owner/account/ISIN/folio identity is required; genuinely missing funds
are created from CSV facts. Saved/existing fund IDs link transaction outputs.
The transaction writer uses the owner-bound JDBC repository registered by the
launcher. Real PostgreSQL tests verify persistence, ownership, late rollback and
fresh-upload retry. `CoinRecordProcessor` checks stored active account/order candidates
and accepted rows buffered in its execution-local map. `CoinImportSession` retains
source outcomes and resolves generated IDs from writer results. At EOF, financial
writes, validated JSONB history and file completion commit together. Failed retries
reuse the generation; cancellation permits a new upload ID for the same filename.
The reader starts from the beginning and execution-local state is fresh on retry.
The [Coin guide](docs/COIN_BATCH_RUNBOOK.md#file-history-undo-and-reload) owns the
matching, locking, retry and recovery details.

### Legacy flow and persistence

```text
configured directory → discover CSVs → asynchronous job per file
  → optional table-wide delete step → read/process/write chunks → job listener
```

[BatchJobService](trade-batch-parent/trade-batch-core/src/main/java/com/trading/kite/service/BatchJobService.java) and
[LedgerBalancesBatchJobService](trade-batch-parent/trade-batch-core/src/main/java/com/trading/kite/service/LedgerBalancesBatchJobService.java)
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

Sources: [BatchConfiguration](trade-batch-parent/trade-batch-core/src/main/java/com/trading/kite/batch/config/BatchConfiguration.java),
[LedgerBalancesBatchConfiguration](trade-batch-parent/trade-batch-core/src/main/java/com/trading/kite/batch/config/LedgerBalancesBatchConfiguration.java),
[trade writer](trade-batch-parent/trade-batch-core/src/main/java/com/trading/kite/batch/writer/TradeRecordItemWriter.java),
[ledger writer](trade-batch-parent/trade-batch-core/src/main/java/com/trading/kite/batch/writer/LedgerRecordItemWriter.java).

### CSV schemas

| Pipeline | Exact positional fields / conversions |
|---|---|
| Trade | `symbol,isin,trade_date,exchange,segment,series,trade_type,auction,quantity,price,trade_id,order_id,order_execution_time`; text trim-to-null, date `yyyy-MM-dd`, execution `yyyy-MM-dd'T'HH:mm:ss`, auction blank → false, quantity Integer, price BigDecimal, trade ID Long |
| Ledger | `particulars,posting_date,cost_center,voucher_type,debit,credit,net_balance`; text trim-to-null, date `yyyy-MM-dd`, three decimals as BigDecimal |

There is no header skip/validation policy: a header is parsed as data and can consume
a skip. Trade type must match lowercase `buy`/`sell`; fractional quantity fails Java
Integer conversion despite SQL decimal storage. Ledger net balance is parsed even
though SQL permits NULL; voucher type is required by the model but nullable in SQL.
These mappers do not guarantee original text fidelity.

Sources: [TradeFieldSetMapper](trade-batch-parent/trade-batch-core/src/main/java/com/trading/kite/batch/reader/mapper/TradeFieldSetMapper.java),
[LedgerRecordFieldSetMapper](trade-batch-parent/trade-batch-core/src/main/java/com/trading/kite/batch/reader/mapper/LedgerRecordFieldSetMapper.java).

### Configuration and verification limits

| Properties | Current defaults |
|---|---|
| `batch.csv.input-file-path`, `batch.csv.ledger-input-file-path` | Separate developer-local directories, but both use the same `CSV_INPUT_FILE` override |
| `batch.truncate-flag`, `batch.ledger-truncate-flag` | FALSE |
| `batch.recursive-flag`, `batch.ledger-recursive-flag` | FALSE |
| `batch.chunk-size`, `batch.ledger-chunk-size` | 1000 |
| `batch.skip-limit`, `batch.ledger-skip-limit` | 100 / 3 |
| Error/archive path properties | Declared but unused; archive overrides also use `CSV_ERROR_FILE` |

See [application.properties](trade-batch-parent/trade-batch-cli/src/main/resources/application.properties).
Runtime properties stay exclusively in CLI. Hosts choose infrastructure explicitly;
CLI uses JDBC metadata, while the reusable legacy job definitions do not configure
a datasource or activate schema initialization.

[CoreBatchIntegrationTest](trade-batch-parent/trade-batch-core/src/test/java/com/trading/kite/CoreBatchIntegrationTest.java)
exercises explicit host integration with H2 metadata and mocked domain repositories.
[BatchCliIntegrationTest](trade-batch-parent/trade-batch-cli/src/test/java/com/trading/kite/BatchCliIntegrationTest.java)
executes the real CLI configuration and JPA writers against disposable in-memory H2,
including selection, invalid selection and asynchronous failure propagation.
Executed results and remaining PostgreSQL/restart limits are recorded in
[Verification](docs/project-understanding/VERIFICATION.md).
[Coin status](docs/COIN_BATCH_RUNBOOK.md) owns replacement-pipeline gaps.
