# Backend components

Source baseline: `719606a`, 16 November 2026; batch module boundaries updated at
`5c2ec5c` plus the split, 30 November 2026. See [Architecture](../../ARCHITECTURE.md)
for module boundaries and [Contracts](CONTRACTS_AND_UI.md) for HTTP behavior.

## REST and security

| Component | Responsibility |
|---|---|
| [TradeRestApplication](../../trade-rest/src/main/java/com/trading/TradeRestApplication.java) | Starts REST; excludes legacy Kite and Coin batch/service/launcher classes from scanning |
| [SecurityConfiguration](../../trade-rest/src/main/java/com/trading/security/SecurityConfiguration.java) | Session login/logout, BCrypt, CSRF, public routes and protected requests |
| [CredentialVersionFilter](../../trade-rest/src/main/java/com/trading/security/CredentialVersionFilter.java) | Rechecks account eligibility and credential version; invalidates stale sessions |
| [OwnedPortfolioConfiguration](../../trade-rest/src/main/java/com/trading/security/OwnedPortfolioConfiguration.java) | Four request-scoped primary repository interfaces, fixed to the authenticated principal |
| [SessionController](../../trade-rest/src/main/java/com/trading/controller/SessionController.java) | CSRF token and safe current-user response |
| [RegistrationService](../../trade-rest/src/main/java/com/trading/service/RegistrationService.java) | Validates/hashes credentials; transactionally creates user/profile/ROLE_USER and optional recovery enrollment |
| [UserProfileService](../../trade-rest/src/main/java/com/trading/profile/UserProfileService.java) | Strict profile updates, current-password checks for email/hint changes, locked account/version validation |
| [PasswordRecoveryService](../../trade-rest/src/main/java/com/trading/recovery/PasswordRecoveryService.java) | Enrollment, challenges, answer verification, reset tokens and username reminders |
| [SmtpResetMailSender](../../trade-rest/src/main/java/com/trading/recovery/SmtpResetMailSender.java) | Validates mail/reset-link configuration and sends to the stored address |
| [MutualFundReferenceValidator](../../trade-rest/src/main/java/com/trading/validation/MutualFundReferenceValidator.java) | Requires accessible broker/fund parents before mutations |
| [GlobalExceptionHandler](../../trade-rest/src/main/java/com/trading/exception/GlobalExceptionHandler.java) | Validation, missing-record, integrity, upload and unexpected-error responses; profile/recovery/security also have local handlers |

Portfolio controllers call repositories directly. `MutualFundTxnDto` and
`MutualFundValueDto` validate/convert calendar dates; `PagedResponse` and repository
`PageRequest` enforce paging bounds. Source links and route-level behavior are in
[Contracts and UI](CONTRACTS_AND_UI.md).

## Repository contracts and implementations

All repository contracts and SQL implementations live in `trade-repository`.

| Component family | Data and behavior |
|---|---|
| [JdbcUserPortfolioRepositoryFactory](../../trade-repository/src/main/java/com/trading/repository/impl/JdbcUserPortfolioRepositoryFactory.java) | Constructs four owned repositories; rejects nonpositive owner IDs |
| [OwnedPortfolioJdbc](../../trade-repository/src/main/java/com/trading/repository/impl/OwnedPortfolioJdbc.java) | Shared named JDBC parameters, owner predicates, key/affected-row checks |
| [OwnedBrokerRepository](../../trade-repository/src/main/java/com/trading/repository/impl/OwnedBrokerRepository.java) | Broker CRUD/paging; forces bound owner on insert, prevents reassignment; owner lookup intersects supplied and bound owners |
| [OwnedFundRepository](../../trade-repository/src/main/java/com/trading/repository/impl/OwnedFundRepository.java) | Fund CRUD/paging, parent ownership and optional metadata; ISIN lookup binds owner and ISIN |
| [OwnedTxnRepository](../../trade-repository/src/main/java/com/trading/repository/impl/OwnedTxnRepository.java) | Transactions, scoped summaries, investment overview and date-ordered fund history |
| [OwnedValueRepository](../../trade-repository/src/main/java/com/trading/repository/impl/OwnedValueRepository.java) | Valuation CRUD/paging; latest management row uses full timestamp descending then ID ascending |
| Legacy `MutualFund*RepositoryImpl` classes | Unscoped JDBC implementations remain available outside REST's primary owned beans |
| [JdbcAnalyticsRepository](../../trade-repository/src/main/java/com/trading/repository/impl/JdbcAnalyticsRepository.java) | Explicit owner argument; fund/history reads and one-statement portfolio aggregation |
| [JdbcLoginAccountRepository](../../trade-repository/src/main/java/com/trading/repository/impl/JdbcLoginAccountRepository.java) | Username, password hash, flags, roles and credential-version reads |
| [UserRegistrationRepositoryImpl](../../trade-repository/src/main/java/com/trading/repository/impl/UserRegistrationRepositoryImpl.java) | User/details/ROLE_USER inserts |
| [JdbcUserProfileRepository](../../trade-repository/src/main/java/com/trading/repository/impl/JdbcUserProfileRepository.java) | Locked profile/email/hint changes and recovery invalidation |
| [JdbcPasswordRecoveryRepository](../../trade-repository/src/main/java/com/trading/repository/impl/JdbcPasswordRecoveryRepository.java) | Answers, rate counters, challenge attempts, one-use tokens and versioned password updates |
| [TradeRecordRepository](../../trade-repository/src/main/java/com/trading/repository/impl/TradeRecordRepository.java), [LedgerRecordRepository](../../trade-repository/src/main/java/com/trading/repository/impl/LedgerRecordRepository.java) | JPA CSV persistence and global MCP reads |
| [TradeRecordFastLaneRepositoryImpl](../../trade-repository/src/main/java/com/trading/repository/impl/TradeRecordFastLaneRepositoryImpl.java) | JDBC grouping of consecutive buy/sell records; unweighted price averages |

The manual order model/repository/factory method and `JdbcCoinImportRepository`
were removed. SQL order/audit tables remain; see [Data model](DATA_MODEL.md).

## Build repair and current workspace — 16 November 2026

The published checkpoint retains REST's owner-scoped beans and broker pagination.
`SessionAndOwnershipTest` and its PostgreSQL subclass exercise cross-owner access,
parent reassignment, summaries and the broker-owner/fund-ISIN lookups.
`RestWorkspaceStartupTest` checks that the full batch workspace output does not
register Coin or legacy batch infrastructure in REST. See [dated results](VERIFICATION.md).

The Coin upload implementation was removed during the November rewrite. On
30 November, the bridge was restored:
[MutualFundTxnController.uploadZerodhaTransactions](../../trade-rest/src/main/java/com/trading/controller/MutualFundTxnController.java)
passes the session owner and multipart file to
[ZerodhaTransactionUploadService](../../trade-rest/src/main/java/com/trading/upload/ZerodhaTransactionUploadService.java)
for bounded staging, synchronous launch and cleanup. `CoinUploadConfiguration`
constructs the core launcher, which creates an isolated Coin context per invocation.
The [Coin status guide](../COIN_BATCH_RUNBOOK.md) documents the new job wiring and
implemented field mapping, missing-fund rejection, class-based writer delegation
and whole-file transaction boundary. The transaction writer saves through the
owner-scoped repository; production-path PostgreSQL tests cover persistence and
rollback. Identity, posting and replay rules remain incomplete.

## Batch and MCP

The `trade-batch-parent` POM aggregates `trade-batch-core` and `trade-batch-cli`.
The Java packages remain `com.trading.kite` and `com.trading.coin`. Core holds job
definitions and execution services; CLI owns application classes, Boot Batch startup,
configuration files and job selection. REST depends directly on core, replacing the
classifier workaround, and continues to exclude job infrastructure from its scan.
CSV schemas, transactions, execution APIs and deletion hazards are documented in
[Batch architecture](../../trade-batch-parent/ARCHITECTURE.md).

[McpConfig](../../trade-mcp-server/src/main/java/com/trading/mcp/conf/McpConfig.java)
provides only tool callback wiring; Spring Boot configures the datasource and
JDBC templates from the shared database properties described below.
[TradeMcpServerTools](../../trade-mcp-server/src/main/java/com/trading/mcp/tools/TradeMcpServerTools.java)
and [TradeMcpServerResources](../../trade-mcp-server/src/main/java/com/trading/mcp/resources/TradeMcpServerResources.java)
define the read interfaces. [MCP contracts](WORKFLOWS.md#mcp-contracts-and-independent-runtime)
record SQL semantics and runtime gaps.

## Shared database configuration — 7 December 2026

**C:** REST, MCP and batch CLI now import
[`classpath:db/application.properties`](../../trade-repository/src/main/resources/db/application.properties)
through `spring.config.import` in each executable's `application.properties`.
The existing repository dependency packages the shared resource. Spring Boot's
Config Data loader also loads its sibling
[`application-dev.properties`](../../trade-repository/src/main/resources/db/application-dev.properties)
or [`application-prod.properties`](../../trade-repository/src/main/resources/db/application-prod.properties).
Default profile is dev; URLs remain `postgresd/public` and `postgresp/public`.
External `DB_USERNAME`/`DB_PASSWORD` supply credentials without embedded fallbacks;
standard Spring datasource environment/command-line overrides take precedence.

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

**Verification limit:** Five `SharedDatabasePropertiesTest` cases cover default/dev/prod
selection, overrides and missing credentials without a DB connection. They are
added but not executed or compiled; the user explicitly reserved the build.
Only source/configuration checks and `git diff --check` ran. A clean build is
needed to remove stale deleted profile resources from `target/classes`.

## Upstox historical candle service — 2 December 2026

**C:** Added at `9806c6257492e2f401b8ac203b0b7877ca7a58f0` plus uncommitted
changes. [UpstoxHistoricalCandleService](../../trade-repository/src/main/java/com/trading/repository/market/UpstoxHistoricalCandleService.java)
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
[trade-model/pom.xml](../../trade-model/pom.xml).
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
[verification](VERIFICATION.md#upstox-historical-candle-service--2-december-2026).
**R:** A user-authorized live call succeeded on 2 December using an ephemeral
process token. No API response file or market records were stored. The subsequent
user request to retain the token in a local properties file is documented above.

### Shared candle persistence — 3 December 2026

At `0ee617cf7f9ae588442fac409c251c0fdb4ef1cf` plus this task's changes, the user
requested saving fetched candles as global data available to all users, without
any user or account association. This supersedes the fetch-only behavior above.

`UpstoxHistoricalCandleService.fetchHistoricalCandles` now requires a successful,
complete SDK response and passes its original candle arrays plus the configured
instrument/unit/interval to
[UpstoxHistoricalCandleRepository.saveCandles](../../trade-repository/src/main/java/com/trading/repository/market/UpstoxHistoricalCandleRepository.java).
It returns the same SDK response only after persistence succeeds. HTTP/SDK failures
do not write; persistence failures propagate rather than reporting a successful fetch.

[JdbcUpstoxHistoricalCandleRepository](../../trade-repository/src/main/java/com/trading/repository/market/JdbcUpstoxHistoricalCandleRepository.java)
validates seven fields per candle, parses the timestamp as `OffsetDateTime`, maps
OHLC to exact `BigDecimal`, and requires nonnegative integral volume/open interest
within `BIGINT` range. Invalid rows fail with a sanitized index-only message.
It uses bound JDBC parameters and PostgreSQL `ON CONFLICT DO UPDATE`; all rows
in a response share one Spring transaction. The HTTP call completes before this
transaction begins. Empty lists do not delete previously saved candles.

[V17](../../trade-repository/src/main/resources/db/migration/V17__upstox_historical_candles.sql)
creates `upstox_historical_candle` with a composite instrument/unit/interval/time
primary key and no foreign keys to users or accounts. Latest successful fetches
refresh OHLC/counts and `updated_at`. No new domain response model, dependency,
controller or scheduled job was added. The migration must be deployed before
saving nonempty responses; see [schema and date semantics](DATA_MODEL.md#shared-upstox-historical-candles--3-december-2026).

## Optional candle linking on fund creation — 4 December 2026

`MutualFundTxnController.create` and `MutualFundValueController.create` validate
fund ownership, invoke
[MutualFundCandleService.resolveCandleIds](../../trade-repository/src/main/java/com/trading/repository/market/MutualFundCandleService.java)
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

## Parameterized candle instruments — 4 December 2026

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
See [verification](VERIFICATION.md#parameterized-candle-instruments--4-december-2026).


## Separate SENSEX and Nifty 50 references — 4 December 2026

At `70821638b661270d6e27c1993b27469815310eb3` plus the uncommitted candle changes,
the user required both benchmark links on each transaction and valuation.
`MutualFundCandleService.resolveCandleIds` returns the immutable
[BenchmarkCandleIds](../../trade-model/src/main/java/com/trading/model/result/BenchmarkCandleIds.java)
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
See [V20 schema](DATA_MODEL.md#separate-benchmark-references--4-december-2026) and
[backfill runbook](../CANDLE_BACKFILL_RUNBOOK.md). No module dependencies or HTTP
payloads changed. The V20 column rename requires coordinated application/schema
deployment; application Flyway remains disabled.
