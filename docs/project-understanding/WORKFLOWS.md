# Workflows and calculation rules

Current workflow source reconciled on 11 December 2026 at `7e7d079` plus the
uncommitted Coin lifecycle feature; dated historical checks keep their scope. HTTP shapes are defined in
[Contracts](CONTRACTS_AND_UI.md); dated test/runtime evidence is in [Verification](VERIFICATION.md).

Read [account flows](#registration-session-and-authorization),
[financial calculations](#financial-computations-and-provenance), [MCP contracts](#mcp-contracts-and-independent-runtime),
[analytics views/backlog](#analytics-views-and-backlog) and [access gaps](#multi-user-access-and-gaps).

## Registration, session and authorization

Registration validates credentials, hashes with BCrypt cost 12, then transactionally
creates user/details/ROLE_USER and optional three-answer recovery enrollment.
Duplicate username/email or invalid answers roll back the operation. It does not
log in, send verification mail or accept elevated roles. Passwords must be 12–72
characters and at most 72 UTF-8 bytes.

Login uses username/password and CSRF, returning 204 with a session on success.
`CredentialVersionFilter` checks account eligibility and credential version on
subsequent requests. Logout invalidates the session/cookie. UI focus, 60-second and
BroadcastChannel checks refresh identity; user-keyed views reset private state.
Roles are loaded at login, not refreshed by the version filter. No login rate limit
or admin access path is implemented.

Sources: [RegistrationService](../../trade-rest/src/main/java/com/trading/service/RegistrationService.java),
[SecurityConfiguration](../../trade-rest/src/main/java/com/trading/security/SecurityConfiguration.java),
[CredentialVersionFilter](../../trade-rest/src/main/java/com/trading/security/CredentialVersionFilter.java),
[App](../../trade-ui/src/App.jsx).

## Profile update and separate hint

`UserProfileService` locks the user, rechecks eligibility/version and validates
email, optional phone/avatar and the hint pair. Email or hint changes require the
current password. Optional basic fields are normalized; omitted basics clear and
omitted hints preserve. Email changes increment recovery version and invalidate
pending challenges/tokens. Profile updates are transactional; username/roles are
not writable. The single hint hashes the raw answer with SHA-256 then BCrypt and
is separate from the three normalized recovery answers.

Sources: [UserProfileService](../../trade-rest/src/main/java/com/trading/profile/UserProfileService.java),
[JdbcUserProfileRepository](../../trade-repository/src/main/java/com/trading/repository/impl/JdbcUserProfileRepository.java).

## Recovery and username reminder

1. Enrollment requires the current password and three distinct answers. Normalize
   with NFKC, strip and lowercase, then SHA-256 and BCrypt. Locked/versioned updates
   replace answers and invalidate pending recovery. No enrollment screen exists.
2. Challenge creation uses username, source/account rate limits and usable mail
   configuration. Eligible accounts with three answers get two randomly selected
   questions; other inputs get a dummy challenge with the same response shape.
   A random 32-byte URL-safe ID is returned; only its digest is stored. Expiry is
   10 minutes, with at most five attempts.
3. Correct answers atomically consume the challenge and issue one active reset
   token per account, expiring after 15 minutes. Only its digest is stored. The raw
   token goes to the stored email in a URL fragment. Failed delivery revokes it.
   Wrong/unknown accounts receive generic acceptance; this is not a constant-time claim.
4. Completion atomically consumes a valid token, changes the password and increments
   credential/recovery versions. Existing sessions fail their next version check.
   Concurrent/replayed token use cannot both succeed under the repository contract.

Persistent 15-minute rate limits are source 30, challenge username 5, verification
account 10, enrollment user 5 and reminder email 5. A proxy can make clients share
the same `getRemoteAddr` bucket. Cleanup runs on challenge creation, not a scheduler.
Reminder lookup is case-insensitive, sends to the stored eligible account and returns
a generic response; send failures are hidden. Missing mail configuration can yield 503.

`SmtpResetMailSender` permits HTTPS or HTTP localhost reset URLs, without userinfo,
query or fragment. Production templates use 127.0.0.1 for browser access while reset
profile defaults use localhost: choose a consistent supported origin for deployment.
No email retry queue is implemented.

Sources: [PasswordRecoveryService](../../trade-rest/src/main/java/com/trading/recovery/PasswordRecoveryService.java),
[JdbcPasswordRecoveryRepository](../../trade-repository/src/main/java/com/trading/repository/impl/JdbcPasswordRecoveryRepository.java),
[SmtpResetMailSender](../../trade-rest/src/main/java/com/trading/recovery/SmtpResetMailSender.java).

## Portfolio writes and uploads

Controllers validate inputs/owned parents, call owner-bound SQL, then reread where
needed. Parent validation, write and reread are not one common CRUD transaction.
Missing/foreign targets are 404; invalid references/integrity failures are 400.
Foreign filtered parents return empty/zero results. Database FKs prevent deleting
parents with children. V21 also retains transaction-to-upload provenance; V16
retires the former order tables.
There is no general optimistic locking or duplicate-submission key.

Broker → fund → transaction/value records drive the portfolio. CANCELLED_BY_USER
now excludes a transaction from active calculations; other status strings retain their existing descriptive behavior. There is no current order API,
order repository or automatic provider-status transition flow. Coin upload stages
the file and launches the synchronous Coin job with the session owner. Field mapping
and whole-file transaction handling are implemented. Genuinely missing funds are created from CSV facts after unambiguous owner/account/ISIN/folio resolution;
class-based writer routing saves transactions through the owner-scoped JDBC
repository. Batch identity is owner, filename and stable upload ID. A completed
generation cannot run again; file undo allows a new generation with the same name.
Confirmed rolled-back files use fresh staging and restart the same instance from record one;
the staged path is non-identifying. Processor account/order deduplication and file lifecycle are implemented; general
provider status-transition policy remains unfinished. See the
[Coin status guide](../COIN_BATCH_RUNBOOK.md).

## Financial computations and provenance

The [11 December file lifecycle](../COIN_BATCH_RUNBOOK.md#file-history-undo-and-reload)
excludes `CANCELLED_BY_USER` transactions from normal lists/counts, summaries,
SQL analytics and frontend cash-flow/return inputs. Explicit file history includes
them. Both JDBC repositories preserve null-status transactions and funds with zero
active transactions. Only transactions created by the undone file are cancelled;
duplicate references do not transfer ownership. Independent `mutual_fund_value`
snapshots and shared candle/master data remain unchanged. Imported transaction
PUT/DELETE are blocked; the supported correction is whole-file undo and reload.


Financial inputs are active `mutual_fund_txn` rows and independent
`mutual_fund_value` snapshots. Active means status is distinct from
`CANCELLED_BY_USER`, not a whitelist of completed statuses; null remains included.
All transaction inputs in the calculations below follow that rule. Orders never
contribute, and metadata cannot substitute for units or amount. Currency display
assumes INR; the schema has no currency conversion. No distributions, tax/fees,
corporate actions or missing benchmark histories are inferred.

| Calculation / layer | Exact rule and missing-data handling |
|---|---|
| Transaction Summary SQL | `COALESCE(SUM(amount),0)`, `COALESCE(SUM(units),0)` over owned selected/all transactions. BUY/SELL both added; totalUnits is not units held. [OwnedTxnRepository.java](../../trade-repository/src/main/java/com/trading/repository/impl/OwnedTxnRepository.java) |
| All-fund investment SQL | BUY amount, SELL negative amount, other type0; LEFT JOIN includes zero-transaction funds. Negative historical SELL values differ from analytics ABS convention. [OwnedTxnRepository.java](../../trade-repository/src/main/java/com/trading/repository/impl/OwnedTxnRepository.java) |
| Portfolio SQL + Java | CTE owner funds, cumulative txn aggregate through end date, latest snapshot in chosen range, then joins; BUY amount, SELL `-ABS(amount)`, invalid type triggers error. fromDate limits snapshots only, retaining opening transactions; toDate inclusive via next-day exclusive bound. Latest calendar DATE then highest valId, not intraday latest. [JdbcAnalyticsRepository.java](../../trade-repository/src/main/java/com/trading/repository/impl/JdbcAnalyticsRepository.java) |
| Portfolio totals | Net investment sums; knownValueTotal sums available snapshots; totalValue/gain/return null unless all funds valued. Empty portfolio counts0 and zero sums, unavailable percentages/date where no comparison date. Broker grouping by ID excludes accounts with no funds. Gain=value−net. Percentage100×numerator/positive denominator, HALF_UP scale6. Allocation requires every value present/nonnegative and positive total. Contribution=BUY/totalBUY only if all fund BUY totals nonnegative and totalpositive. asOfDate explicit toDate else latest included txn/snapshot. |
| `investmentHistory` JS | Validate selected-fund transaction date/amount/direction; cumulative BUY amount−ABS(SELL amount). Includes before-from history, excludes after-to. Value dates/boundaries carry cumulative balance. Invalid selected-fund history throws; unrelated fund invalid records ignored. [investmentHistory.js](../../trade-ui/src/components/investmentHistory.js) |
| `analyticsSummary` / `valueHistory` JS | Discard invalid/missing snapshot values/dates, sort calendar day/id; latest valid inside range. Cumulative investment and reliable units through end; BUY/SELL/count only in selected range; opening net before start. Gain/latest-minus-net and return only positive net. Later transaction warning signals dates differ. [analyticsMetrics.js](../../trade-ui/src/components/analyticsMetrics.js) |
| Benchmark value chart JS | After fund/date filtering, select SENSEX or NIFTY50 and Open/High/Low/Close. First row with positive fund and selected benchmark values supplies both bases; plotted value = value/base×100. Both indexed series begin there; later zero fund value remains zero. Missing/invalid/nonpositive benchmark prices are null and break paths. No shared positive pair → indexed comparison unavailable. Actual mode shows fund and net investment on left rupee axis and benchmark on right point axis. This is relative total-value change, not cash-flow-adjusted returns. [benchmarkHistory.js](../../trade-ui/src/components/benchmarkHistory.js), [ValueHistoryChart.jsx](../../trade-ui/src/components/ValueHistoryChart.jsx) |
| Holdings / moving cost JS | For each calendar day pool buys before sells: U+=buy units,C+=buy amount; average=C/U; sale reduces U by units and C by soldUnits×average, not by proceeds. Positive finite units required for every record; historical oversell makes subsequent balances unknown. Tolerance1e−9 treats near-zero as exit; zero units with no cost gives average null. Later valid purchase after a valid full exit starts new pool; invalid-history balance does not recover automatically. Negative purchase cost makes average unavailable. [holdingsBalances.js](../../trade-ui/src/components/holdingsBalances.js), [analyticsActivity.js](../../trade-ui/src/components/analyticsActivity.js) |
| Cash flow buckets JS | Calendar month or quarter with zero-flow gaps inside known/requested extent; partial boundary buckets clipped. BUY positive, SELL shown negative ABS, net bought−sold. No known dates/bounds → empty, not invented timeline. [analyticsActivity.js](../../trade-ui/src/components/analyticsActivity.js) |
| Activity table JS | Selected fund/date range, calendar day DESC/id DESC, pages loaded array20. Recorded averagePrice shown as given; not recomputed average cost. [analyticsActivity.js](../../trade-ui/src/components/analyticsActivity.js), [AnalyticsDetails.jsx](../../trade-ui/src/components/AnalyticsDetails.jsx) |
| XIRR JS | First/last valid in-range snapshot delimit covered period; opening snapshot negative, subsequent net contributions negative, final snapshot positive. Exclude opening-day and after-final flows. Net same-day using compensated sum and floating tolerance. Solve `Σ c_i/(1+r)^((day_i−day_0)/365)=0` by160-step bisection in log(1+r), supported rate−0.9999999999..1,000,000. Requires one negative→positive sign change, separate dates, positive opening/nonnegative closing; ambiguous/no roots unsupported. Display annualized percent. [advancedReturnMetrics.js](../../trade-ui/src/components/advancedReturnMetrics.js) |
| TWR JS | Require snapshot on every nonzero net-flow day after opening through closing. Factor=(closing−net contribution on closing day)/opening; product factors−1, not annualized. Positive interval openings/nonnegative values/adjusted close; missing flow-date value disables complete chain. Full sale can end an interval at0 but0 cannot open next one. [advancedReturnMetrics.js](../../trade-ui/src/components/advancedReturnMetrics.js) |
| Drawdown JS | Performance index starts100 and multiplies TWR factors; drawdown=100×(index/runningPeak−1). Maximum most negative, current final. Missing complete chain→null. Observations only at snapshots; no inferred intervening highs/lows. Peak recorded value separately includes cash contributions and earliest date wins tie. |
| Monthly returns/volatility JS | Exact previous calendar month-end/current month-end plus intervening flow-date snapshots; no business-day substitution. Partial months visible but excluded. Sample SD of monthly percentage returns using n−1, >=2 complete consecutive months with no gaps; annualized SD×sqrt12. Missing any complete month invalidates volatility; later supported individual month can still display. |

Synthetic examples covered by test sources (execution dates in [Verification](VERIFICATION.md)): buy10 units for100 then10 for200 →20units/average15; sell5 →15units/average15. Opening100 → snapshot160 afterBUY50 → snapshot136 afterSELL40 produces factors1.1 and1.1, TWR21%, no drawdown. No-flow values100,120,90,108 →max drawdown−25%, current−10%, TWR8%. −100 then+110365days later →XIRR10%; two complete monthly returns+10%/−10% →SD√200=14.14%, annualized√2400=48.99%. [AnalyticsDetails.test.jsx](../../trade-ui/src/components/AnalyticsDetails.test.jsx), [AdvancedReturns.test.jsx](../../trade-ui/src/components/AdvancedReturns.test.jsx), [PortfolioAnalyticsTest.java](../../trade-rest/src/test/java/com/trading/analytics/PortfolioAnalyticsTest.java), [PostgresPortfolioAnalyticsTest.java](../../trade-rest/src/test/java/com/trading/analytics/PostgresPortfolioAnalyticsTest.java)

The indexed benchmark chart also includes cumulative net investment: net
investment on each date divided by its positive net-investment balance on the
fund/benchmark baseline date, times 100. It retains pre-range balances and uses
a step line at transaction/valuation dates. A missing/nonpositive starting amount
disables only indexed investment; subsequent zero/negative amounts remain valid
with a positive base. See `benchmarkChart` in
[benchmarkHistory.js](../../trade-ui/src/components/benchmarkHistory.js).

These implemented estimates are not tax cost basis or a claim of financial standards compliance. Different snapshot dates across funds can make portfolio comparison temporally uneven; UI exposes dates/later-transaction warnings. Complete history paging lacks database snapshot consistency under concurrent changes; no stored derived holdings/returns table exists. See dictionary for decimal/date limits and value-management overview differences.

## Batch processing

The canonical [batch reference](../../ARCHITECTURE.md#batch-processing) owns legacy CSV
schemas, discovery, chunk/skip behavior, deletion flags and runner limitations.
Coin transaction import and file lifecycle are documented in the [Coin guide](../COIN_BATCH_RUNBOOK.md).

## MCP contracts and independent runtime

The separate WebFlux/ASYNC service is configured for loopback 8081, SSE `/sse` and
messages `/mcp/message`. Tool callbacks come from annotated methods and the symbols
resource from `@McpResource`. The Java contract below has not been validated through
a live MCP handshake. This module has no REST session/owner context or security
filter chain. CORS permits credentialed wildcard-origin patterns; network binding
is its configured boundary. JPA/JDBC calls block; no per-query timeout/retry adapter
is implemented. Following the 7 December shared-DB refactor, Boot configures Hikari
and JDBC templates; pool overrides use `spring.datasource.hikari.*` instead of
MCP-specific hard-coded limits. The later 7 December clean build passed all 450 tests, including shared config
checks; a packaged startup after this refactor remains unverified.

| Entry point | Inputs/schema at Java boundary | Calls/SQL and returned data | Important semantics |
|---|---|---|---|
| `Get-Ledger-Details-By-Date-Range` / getLedgerDetailsByDateRange | date1,date2:LocalDate; expected JSON ISO date strings | LedgerRecordRepository.findBetweenPostingDates, inclusive BETWEEN posting_date; List<LedgerRecord> with UUID, particulars,date,costCenter,voucherType,debit,credit,netBalance,fileName,createDateTime | No pagination/sort/owner/reversed-range validation. Description asks client to interpret particulars; server does no grouping/description parsing. |
| `Average-Buy-Price-and-Count` / getAvgBuy | symbol:String @ToolParam/@NotNull | TradeRecordRepository.findAverageByTradeType(symbol,"buy") → JPQL SUM(price×quantity),SUM(quantity),symbol,tradeType → TradeDetailsResult | avgPrice unset; totalPrice is not an average; total bought quantity is not current position after sales. Unknown symbol may yield no grouped result; envelope behavior unverified. |
| `Average-Sell-Price-and-Count` / getAvgSell | symbol:String | Same JPQL with "sell" | Total sell value/quantity; no explicitly calculated avgPrice. |
| `Average-Buy-Sell-Price-and-Count` / getOverallBuyAvgSellAvg | symbol:String | FastLane NamedParameter JDBC query → List<TradeDetailsResult> | LAG previous type by execution timestamp/symbol, running transition group, MIN/MAX time, SUM quantity, ROUND(AVG(price),2); **unweighted** price. Mapper discards trade count, totalPrice unset; tie timestamps lack deterministic ID order. |
| `All-Valid-Symbols`, URI `symbols` / getAllValidSymbols | Resource read URI symbols, no custom params | JPA distinct symbols → Mono<List<String>> | Global unsorted symbols from trades, not a validated security master or fund list. |

Evidence: [TradeMcpServerTools.java](../../trade-mcp-server/src/main/java/com/trading/mcp/tools/TradeMcpServerTools.java), [TradeMcpServerResources.java](../../trade-mcp-server/src/main/java/com/trading/mcp/resources/TradeMcpServerResources.java), [TradeRecordRepository.java](../../trade-repository/src/main/java/com/trading/repository/impl/TradeRecordRepository.java), [LedgerRecordRepository.java](../../trade-repository/src/main/java/com/trading/repository/impl/LedgerRecordRepository.java), [TradeRecordFastLaneRepository.java](../../trade-repository/src/main/java/com/trading/repository/TradeRecordFastLaneRepository.java), [TradeRecordFastLaneRepositoryImpl.java](../../trade-repository/src/main/java/com/trading/repository/impl/TradeRecordFastLaneRepositoryImpl.java), [TradeDetailsResult.java](../../trade-model/src/main/java/com/trading/model/result/TradeDetailsResult.java).

For synthetic buys 2 @ 10 and 8 @ 20, the JPA tool returns totalPrice 180 and
quantity 10, without populating an average. One fast-lane contiguous group returns
unweighted avgPrice 15, not weighted 18. This difference is SQL semantics. The
7 October synthetic PostgreSQL 18.4 probe accepted its `COUNT(grouped_trades.*)`
syntax; that historical probe does not verify the Java mapper or transport.
Nullable execution timestamps may fail the mapper's unguarded conversion (inference).

The MCP POM now names `com.trading.TradeMcpServerApplication`, matching the source
class. On 7 December 2026, the rebuilt executable started with the dev profile
against disposable PostgreSQL and its HTTP health endpoint returned UP. Startup
registered four tools and one resource; a client MCP handshake and invocation
were not exercised. See [verification](VERIFICATION.md#mcp-packaged-main-class-fix--7-december-2026).
The `veersion` property remains misspelled. No Ollama call, prompt/RAG workflow or
first-party MCP client uses the declared AI dependencies.

## Analytics views and backlog

Source baseline: `719606a`, 16 November 2026. The original phased plan is condensed
here; [Workflows](#financial-computations-and-provenance)
owns the calculation formulas and missing-data rules.

### Implemented views

| Original phase | Current behavior / source |
|---|---|
| 1: Fund summary | Snapshot value/date, cumulative net investment, gain/return, activity counts and reliable units; [analyticsMetrics](../../trade-ui/src/components/analyticsMetrics.js) |
| 2: Cash, holdings, transactions | Monthly/quarterly flows, carried opening holdings, moving weighted cost, activity table and accessible SVG charts; [AnalyticsDetails](../../trade-ui/src/components/AnalyticsDetails.jsx), [analyticsActivity](../../trade-ui/src/components/analyticsActivity.js), [holdingsBalances](../../trade-ui/src/components/holdingsBalances.js) |
| 3: Portfolio | All-fund/broker totals, valuation completeness, allocation/contribution and fund drilldown; [PortfolioAnalytics](../../trade-ui/src/components/PortfolioAnalytics.jsx), [JdbcAnalyticsRepository](../../trade-repository/src/main/java/com/trading/repository/impl/JdbcAnalyticsRepository.java) |
| 4: Returns and risk | Fund XIRR, TWR, drawdown, exact month-end returns and volatility with coverage/unavailable explanations; [AdvancedReturns](../../trade-ui/src/components/AdvancedReturns.jsx), [advancedReturnMetrics](../../trade-ui/src/components/advancedReturnMetrics.js) |

The UI loads all pages of selected-fund transactions and complete valuation history.
Portfolio uses one owner-scoped aggregate request. API routes and fields are in
[Contracts](CONTRACTS_AND_UI.md).

### Interpretation rules

- Opening transactions before a selected start date establish balances; the end
  date limits cumulative investment. Snapshots must lie in the selected range.
- Missing/invalid data produces unavailable values, not invented zeros. Portfolio
  total value is incomplete when any fund lacks a snapshot; known totals are separate.
- `CANCELLED_BY_USER` excludes a recorded transaction; other statuses remain included. No NAV, distribution, tax,
  fee or currency conversion is inferred.
- Average holdings cost pools same-day buys before sells and removes sold units
  at moving average cost. It is an estimate, not a tax-lot calculation.
- Advanced returns use the first/last covered snapshots and end-of-day flow timing.
  XIRR refuses ambiguous multiple-sign-change cash flows. TWR requires values on
  every net-flow date; volatility requires consecutive complete calendar months.
- Chart data has accessible table equivalents. Loading/errors hide stale metrics;
  date and later-transaction notices expose comparison limitations.

### Remaining work

Since 4 December, saved SENSEX/NIFTY50 OHLC benchmark comparison is implemented
in indexed and actual modes, including cumulative investment. See
[the value-history contract](CONTRACTS_AND_UI.md#value-history-benchmark-comparison--4-december-2026).
A cash-flow-adjusted benchmark return comparison remains unimplemented. Portfolio-wide
advanced returns also need synchronized portfolio valuation history; the current
aggregate endpoint does not provide it. Live prices and automatic valuations are
outside the implemented scope.

Tests cover calculation helpers, SSR/view states, API helpers and H2/PostgreSQL
portfolio queries. There is no browser automation. [Verification](VERIFICATION.md)
records actual run dates; this status page does not claim a new test execution.

## Multi-user access and gaps

Source review: `719606a`, 16 November 2026. This replaces the obsolete September
plan comparison. [Architecture](../../ARCHITECTURE.md) describes current boundaries;
[Workflows](WORKFLOWS.md) describes account flows.

### Implemented

- Username/password login, BCrypt, session logout, CSRF, HttpOnly/SameSite cookies
  and a 30-minute session timeout; public registration assigns ROLE_USER only.
- Four primary request-scoped REST repositories fix the owner from the principal.
  Broker/fund/transaction/value reads, writes, counts and summaries constrain SQL
  by ownership; foreign parent assignment fails. Analytics passes owner explicitly.
- Account eligibility and credential-version checks invalidate stale sessions.
  Password reset, separate recovery-answer enrollment, profile/hint updates and
  email username reminders have transactional/versioned repository support.
- H2 **and PostgreSQL** isolation tests exist. The 16 November build ran
  `SessionAndOwnershipTest` and `PostgresSessionAndOwnershipTest`; see [Verification](VERIFICATION.md).

The broker model contains `ownerUserId`, but REST's owned repository ignores client
ownership for writes; its row mapper currently leaves that response field null.
Foreign filtered parents return empty/zero results rather than revealing existence.

### Remaining gaps

| Area | Current limit / future decision |
|---|---|
| Existing data | V6 leaves ownership nullable; backfill and any NOT NULL transition need a verified mapping and separate migration. October catalog evidence is not current deployment proof. |
| Global data | Legacy trade/ledger imports and MCP reads have no user boundary; do not infer REST protection applies there. |
| Coin | Owner-scoped persistence, explicit account/folio identity and cross-user regressions are implemented. Processor deduplication, file undo/reload and owner import serialization are implemented; manual/API creation races remain outside that lock. |
| Admin | No ROLE_ADMIN bootstrap, admin authorization/API/UI or account-management workflow. Role storage alone grants no admin feature. |
| Audit | Coin file cancellation records actor/time and retains source history. No general actor/action/entity audit trail exists for all CRUD; account/profile audit fields do not capture every change. |
| CRUD consistency | Validation, writes and rereads are separate operations; no common optimistic locking or idempotency. A service layer is a possible future design, not an implemented requirement. |
| Deployment | Shared DB credentials have no fallback; TLS, secure cookies and reset-link origin require deployment configuration. Flyway history/schema reconciliation remains open. |
| Abuse controls | Recovery has persistent rate limits; login throttling and broader API rate limiting are absent. Proxy source-address behavior affects recovery buckets. |
| UI | No recovery-enrollment or admin screen; session propagation is implemented, but live browser/security flows lack browser automation. |

Any admin proposal must define provisioning, allowed actions, immutable ownership,
financial-data edit/delete/export policy, session revocation, auditing and migration
checks before implementation. Public registration must not accept role elevation.
No such feature or database operation is authorized by this documentation cleanup.

Evidence: [OwnedPortfolioConfiguration](../../trade-rest/src/main/java/com/trading/security/OwnedPortfolioConfiguration.java),
[OwnedBrokerRepository](../../trade-repository/src/main/java/com/trading/repository/impl/OwnedBrokerRepository.java),
[CredentialVersionFilter](../../trade-rest/src/main/java/com/trading/security/CredentialVersionFilter.java),
[V6](../../trade-repository/src/main/resources/db/migration/V6__portfolio_ownership.sql),
[PostgresSessionAndOwnershipTest](../../trade-rest/src/test/java/com/trading/security/PostgresSessionAndOwnershipTest.java).
