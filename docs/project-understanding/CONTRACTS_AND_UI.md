# REST contracts and UI integration

Current contracts reconciled on 11 December 2026 at `7e7d079` plus the uncommitted
Coin file lifecycle implementation. [Verification](VERIFICATION.md) records
executed checks and their limits; no live browser/business-API flow was exercised
for documentation reconciliation. There is no checked-in OpenAPI document.

## Shared HTTP rules

Portfolio, analytics and profile routes require a session. All unsafe requests,
including public login/registration/recovery, require CSRF. The browser obtains
`{token, headerName}` from `/api/auth/csrf` before each mutation and uses same-origin
cookies with `cache: no-store`. Login is form encoded; upload is multipart; other
writes use JSON. The helper returns `null` for 204 and otherwise parses JSON.

[api.js](../../trade-ui/src/api/api.js) retains error `status` and `fieldErrors`, logs
method/URL/status/message without request bodies, and dispatches `session-expired`
on protected data/profile 401 responses. It has no request timeout, retry or abort.
Screens do not all render field-level errors.

Paged collections use `page >= 0`, `size` 1–100, defaults 0/20, and reject offset
overflow. Responses contain `content`, `page`, `size`, `totalElements`, `totalPages`,
`first`, `last`. Beyond-end pages return 200 with empty content. Sort is fixed;
count and list queries are separate. A missing/foreign direct record is 404;
foreign filtered parents yield empty pages or zero summaries. Invalid references
and integrity errors are 400. Security failures are 401 or authenticated-CSRF 403.
Coin file lifecycle conflicts and imported transaction PUT/DELETE return 409.
Missing/foreign files are 404. Cancelled transactions are hidden from ordinary
transaction GETs; their explicit file history remains available to the owner.

## Portfolio routes

Each base below implements GET collection → paged 200, GET `/{id}` → 200,
POST → 201, PUT `/{id}` → 200, DELETE `/{id}` → 204 (404 when absent). PUT requires
ordinary required fields; it is not a PATCH. Ownership comes from the principal.
Imported transactions are the mutation exception: use whole-file undo/reload.

| Base route / source | Shape and validation |
|---|---|
| [`/api/broker-accounts`](../../trade-rest/src/main/java/com/trading/controller/MutualFundBrokerAccountController.java) | `id`, `brokerName`, `accountId`, `ownerUserId`, `createDate`, `updateDate`. No body Bean Validation; SQL constraints apply. The owned row mapper leaves `ownerUserId` null; supplied owner values never control authorization or persistence. |
| [`/api/mutual-funds`](../../trade-rest/src/main/java/com/trading/controller/MutualFundController.java) | `mutualFundId`, positive `brokerAccountId`, nonblank `mutualFundName`, optional `isin`, `plan`, `folioNumber`, audit timestamps |
| [`/api/mutual-fund-txns`](../../trade-rest/src/main/java/com/trading/controller/MutualFundTxnController.java) | `mutualFundTxnId`, positive `mutualFundId`, nonnegative required `amount`, `units`, `avgPrice`, `transactionType` BUY/SELL, required `txnDate`, audit timestamps; optional `status`, `exchangeOrderId`, `remarks`, `tag`, `settlementId` |
| [`/api/mutual-fund-values`](../../trade-rest/src/main/java/com/trading/controller/MutualFundValueController.java) | `valId`, positive `mutualFundId`, nonnegative required `totalValue`, required `valueAsOfDate`; no audit fields |

IDs/audit timestamps are server controlled. Broker account IDs and fund/transaction
metadata are strings. Fund metadata create null/empty → NULL; update omitted/null
preserves, empty clears. Transaction metadata omitted/null preserves on update;
empty text is stored verbatim. There is no amount = units × price or oversell check.
Transaction DTOs also expose read-only `sourceUploadId`; clients cannot assign it.
`CANCELLED_BY_USER` is reserved for file undo and cannot be supplied through ordinary
transaction creation/update. Normal lists and financial totals exclude that status;
other statuses, including null, retain their existing inclusion behavior.

Transaction/value DTOs accept strict English `dd-MMM-uuuu`, ISO date or ISO timestamp,
retain the calendar date and store midnight without timezone conversion. Their
responses use `DD-Mon-YYYY`; analytics value history returns ISO local timestamps.
JSON numbers become JavaScript Number; database scale is a separate constraint.

| Additional method/route | Result / ordering |
|---|---|
| GET `/api/mutual-funds/broker-account/{brokerAccountId}` | Paged funds; ID ascending |
| GET `/api/mutual-fund-txns/mutual-fund/{mutualFundId}` | Paged transactions; timestamp descending, ID ascending |
| GET `/api/mutual-fund-txns/summary?mutualFundId=0` | `{totalValue,totalUnits}` raw sums of both BUY/SELL; null/0 selects all owned funds |
| GET `/api/mutual-fund-txns/summary/by-fund` | Array `{mutualFundId,mutualFundName,totalInvested}`; net BUY minus SELL, includes funds without transactions |
| GET `/api/mutual-fund-values/mutual-fund/{mutualFundId}` | Paged values; full timestamp descending, ID ascending |
| POST `/api/mutual-fund-txns/zerodha-upload` | Authenticated multipart `file`; synchronous job, 204 on completion; 400 missing/empty file or invalid filename, 413 size limit, 409 admission/replay conflict, 500 staging/job failure. Atomic persistence, processor deduplication and file-generation history; no JSON receipt or legacy options. See [file lifecycle](#coin-file-history-and-undo) |
| GET `/api/analytics/funds` | Complete owned fund array, name then ID; metadata subset |
| GET `/api/analytics/funds/{fundId}/values` | Complete valuation array plus optional SENSEX/NIFTY50 OHLC, timestamp then ID ascending; foreign/unknown empty |
| GET `/api/analytics/portfolio?fromDate=YYYY-MM-DD&toDate=YYYY-MM-DD` | Portfolio aggregate; dates optional, invalid/reversed/unsupported query parameters return 400 |

Unfiltered CRUD collections sort by ID ascending. Analytics history has no separate
transaction endpoint: the client fetches all pages of the transaction-by-fund route
with size 100. See [AnalyticsController](../../trade-rest/src/main/java/com/trading/controller/AnalyticsController.java)
and [calculation rules](WORKFLOWS.md#financial-computations-and-provenance).

The portfolio response contains `asOfDate`, `totalValue`, `knownValueTotal`,
`totalInvested`, `totalBought`, `gainLoss`, `returnPercentage`, `fundCount`,
`valuedFundCount`, `funds` and `brokerAccounts`. Per-fund entries include snapshot
and last-transaction dates plus allocation/contribution percentages. Missing
valuations produce incomplete/null totals, with known totals kept separately.
[PortfolioAnalytics](../../trade-model/src/main/java/com/trading/model/result/PortfolioAnalytics.java)
defines exact nested fields; server percentages use six decimal places.

## Authentication, profile and recovery routes

All paths below are under `/api/auth`; public means no authenticated session is
required, not that mutation CSRF is waived.

| Method/path | Access / response |
|---|---|
| GET `/csrf` | Public; `{token,headerName}` |
| POST `/register` | Public; 201 `{id,username,email,roles}`; 400 validation, 409 duplicate; no automatic login |
| POST `/login` | Public; form username/password; 204 success, generic 401 failure |
| POST `/logout` | Session logout; 204, invalidates cookie/session |
| GET `/me` | Session; `{id,username,roles}` |
| GET `/profile` | Session; safe profile; unsupported query parameters rejected |
| PUT `/profile` | Session; updated profile; 400 invalid, 403 wrong current password, 409 duplicate |
| GET `/profile/hint-questions` | Session; static `[{id,text}]` |
| GET `/recovery/questions` | Public; three static questions |
| PUT `/recovery/answers` | Session + current password + three distinct answers; 204; no UI enrollment screen |
| POST `/password-reset/challenges` | Public username; `{challengeId,questions,expiresInSeconds:600}` |
| POST `/password-reset/verify` | Public challenge ID + two answers; generic 202 `{message}` |
| POST `/password-reset/complete` | Public token + new password; 204; invalid/expired/replayed token 400 |
| POST `/forgot-username` | Public email; generic 202 `{message}` |

Recovery may return 429 with `Retry-After: 900`; unavailable mail configuration can
return 503. `/actuator/health` is public for deployment readiness; other actuator
routes require authentication. Sources: [SecurityConfiguration](../../trade-rest/src/main/java/com/trading/security/SecurityConfiguration.java),
[SessionController](../../trade-rest/src/main/java/com/trading/controller/SessionController.java),
[RegistrationController](../../trade-rest/src/main/java/com/trading/controller/RegistrationController.java),
[UserProfileController](../../trade-rest/src/main/java/com/trading/profile/UserProfileController.java),
[PasswordRecoveryController](../../trade-rest/src/main/java/com/trading/recovery/PasswordRecoveryController.java).

Registration username is 1–50 ASCII letters/digits/underscore/dot/hyphen, email
max 100, password 12–72 characters and at most 72 UTF-8 bytes. Optional names are
max 50, phone 20, avatar 255; optional recovery enrollment requires three unique
question IDs 1–3 and nonblank answers up to 256 characters. UI registration does
not collect recovery answers. The reset/reminder flow does not disclose existence.

Safe profile fields are `userId`, `username`, `email`, `firstName`, `lastName`,
`phoneNumber`, `avatarUrl`, `hintQuestion`, `hintAnswerSet`. Email is required;
changed email or hint requires current password. Unknown JSON/query fields are
rejected. Omitted optional basics clear; omitted hints preserve. The single profile
hint is not recovery enrollment. [Workflows](WORKFLOWS.md) explains locks and hashing.

## UI behavior and limitations

| Screen/source | Behavior |
|---|---|
| [App](../../trade-ui/src/App.jsx) | Manual paths/tabs; startup, focus, 60-second and cross-tab session refresh; user-keyed views clear private state |
| [BrokerAccounts](../../trade-ui/src/components/BrokerAccounts.jsx), [MutualFunds](../../trade-ui/src/components/MutualFunds.jsx) | Paged CRUD; fund broker selector fetches first 100 only; UI trims fund name/ISIN, preserves plan/folio text |
| [MutualFundTransactions](../../trade-ui/src/components/MutualFundTransactions.jsx) | All-fund investment overview, then selected-fund transactions and gross summary; CRUD refreshes rows/totals; status choices do not restrict all stored values |
| [CoinUploadForm](../../trade-ui/src/components/CoinUploadForm.jsx) | File confirmation with Import/Cancel only; no account/date/posting/fund-match inputs or lookup requests. Sends only multipart `file`; accepts 204 and shows filename/completion without counts; preserves errors, pending state and row/total refresh callbacks. Import policy and matching belong to the backend |
| [CoinUploadHistory](../../trade-ui/src/components/CoinUploadHistory.jsx) | Paged file generations, source outcome filters and created transactions; confirm whole-file undo; reload selects a file for a new generation. Refreshes rows/totals after mutations; imported transaction edit/delete controls are disabled |
| [MutualFundValues](../../trade-ui/src/components/MutualFundValues.jsx) | All-fund latest-value overview uses one request per fund; sums known values; any failed request rejects the overview |
| [Analytics](../../trade-ui/src/components/Analytics.jsx) | Complete selected-fund histories, five views, ranges and portfolio drilldown; unsupported metrics display unavailable |
| [Profile](../../trade-ui/src/components/Profile.jsx) | Profile/hint editing with current-password checks; avatar URL stored but not rendered as an image |
| [ResetPassword](../../trade-ui/src/components/ResetPassword.jsx) | Reads reset token from URL fragment, removes it from address bar and retains it in memory |

Read effects ignore late results but do not cancel requests; ordinary CRUD saves
lack a universal pending/generation guard. Pagination under concurrent changes is
not a snapshot. There are no order/admin screens, recovery enrollment UI, or browser
automation suite. Login/profile, loading, empty and error states are component-tested;
this does not verify live cookies or DOM interactions. The [Coin guide](../COIN_BATCH_RUNBOOK.md)
is authoritative for the current upload contract and remaining backend gaps.

<a id="coin-file-history-and-undo-proposal"></a>
<a id="coin-file-history-and-undo"></a>

## Coin file history and undo — 11 December 2026

Implemented by
[CoinUploadController](../../trade-rest/src/main/java/com/trading/controller/CoinUploadController.java)
and [CoinUploadHistory](../../trade-ui/src/components/CoinUploadHistory.jsx).
Every route uses the authenticated owner; mutations retain CSRF. The single history
table is `coin_upload_file_dtls`, with JSONB source details and no child-row table.

| Route | Behavior |
|---|---|
| GET `/api/coin-uploads?page=0&size=20` | Paged owned file generations, creation time/ID descending; metadata and original counts, without the JSON document. |
| GET `/api/coin-uploads/{id}` | Owned file summary, status and available-action flags. |
| GET `/api/coin-uploads/{id}/rows?outcome=IGNORED_PROCESSING&page=0&size=20` | Filtered/paged source entries; omit outcome for all rows. Allowed filters: POSTED, IGNORED_PROCESSING, DUPLICATE_SKIPPED. |
| GET `/api/coin-uploads/{id}/transactions?page=0&size=20` | Only transactions created by this upload, including cancelled records. Duplicate references to other files belong in source-row history. |
| POST `/api/coin-uploads/{id}/undo` | Idempotent 200 with updated file summary, CANCELLED_BY_USER, cancellation time and original postedRows count. |
| POST `/api/mutual-fund-txns/zerodha-upload` | Existing multipart file-only 204 response, no new response body/header. UI refreshes history afterward. |

Lists use the existing `PagedResponse` envelope (`content`, `page`, `size`,
`totalElements`, `totalPages`, `first`, `last`). File summaries expose upload ID,
original filename, predecessor ID, status, creation/attempt/completion/cancellation
times, original total/posted/processing/duplicate counts and `undoAllowed` /
`detailsAvailable`. Counts are null until successful completion, never inferred from
Batch writes. Rows expose ordinal, all 16 source fields as text/null, outcome,
transaction ID as a string, optional duplicate origin ordinal and the referenced
transaction's current status. Parent status comes from the file detail; no independent
row cancellation state/action exists. Ordinary transaction DTOs add read-only
`sourceUploadId`; request bodies cannot assign it.

Pagination follows existing limits (size 1–100); invalid filters/IDs are 400.
Missing/foreign files are 404. Unauthorized reads are 401; missing CSRF on an
authenticated mutation is 403. State conflicts, legacy/failed unavailable detail,
unsafe undo/replay and imported transaction PUT/DELETE return 409.

`MutualFundTransactions` offers **View uploaded files** and opens history after a
successful import. Select a generation to see all/posted/ignored/duplicate source
rows or the transactions it created, with paging and expandable source fields.
The source status remains visible after cancellation. Whole-file undo requires a
confirmation explaining creator-file ownership; it refreshes file detail/list,
active transactions, summaries and fund totals. Analytics requests read the same
active-filtered backend and refresh when their view loads. Imported row edit/delete
buttons are replaced by a file-undo explanation.

A cancelled generation offers **Select CSV to load again**; the server does not
archive the staged CSV. Reload retains the old generation and creates new IDs.
The pre-submit Cancel button remains only a dismissal of an unsubmitted selection.
Legacy rows show unavailable detail/undo because old transactions and ignored rows
cannot be reliably reconstructed. Failed attempts show no complete row document.
Normal transaction/financial routes exclude cancelled postings; history routes
include them. Independently saved valuations and shared candles/masters remain.

## Candle enrichment on creation — 4 December 2026

Candle IDs remain outside transaction/value CRUD DTOs; the later file lifecycle
adds read-only transaction `sourceUploadId`. After ownership
validation, the server fetches both SENSEX and Nifty 50 daily candles for the
submitted record date and stamps sensex_candle_id and nifty50_candle_id. Coin CSV
imports do likewise using trade_date, caching both results per date per file.
Missing candles and enrichment failures leave only the affected reference NULL.
Manual updates do not fetch; changing the stored date clears both old links.
Imported transactions require file undo/reload instead. No candle-specific UI
changes were introduced. See [implementation and transaction
boundaries](../../ARCHITECTURE.md#separate-sensex-and-nifty-50-references--4-december-2026).

## Value-history benchmark comparison — 4 December 2026

**C:** Baseline `c80ea0bf43e634bf464df188f3a856f2b13ec319`, branch
`feature/batch-testing`, plus uncommitted benchmark-chart changes.

The existing `/api/analytics/funds/{fundId}/values` endpoint retains `valId`,
`mutualFundId`, `totalValue`, `valueAsOfDate`, `sensexCandleId` and
`nifty50CandleId`. It adds nullable `sensex` and `nifty50` objects, each with
`date` (ISO calendar date) and numeric `open`, `high`, `low`, `close`.
[MutualFundValueHistory](../../trade-model/src/main/java/com/trading/model/result/MutualFundValueHistory.java)
is the analytics projection; it does not replace Upstox SDK response types.

[JdbcAnalyticsRepository.findValueHistory](../../trade-repository/src/main/java/com/trading/repository/impl/JdbcAnalyticsRepository.java)
joins each saved candle ID with LEFT JOIN, retaining every valuation and the
existing explicit owner filter and chronological ordering. Only the corresponding
raw instrument key, daily unit/interval 1, and matching Asia/Kolkata candle date
produce a benchmark object. Unlinked, wrong-instrument/interval/date candles
produce null independently. Reading history does not fetch or save market data;
existing V20 columns are required, with no additional migration.

[ValueHistoryChart](../../trade-ui/src/components/ValueHistoryChart.jsx) provides
Benchmark (SENSEX/NIFTY50), Benchmark price (Open/High/Low/Close), and Scale
(Indexed to 100/Actual values). Defaults are SENSEX, Close, Indexed to 100.
The baseline is recomputed from the selected date range and selected benchmark
price; earlier unmatched points are omitted from the indexed plot. The actual
view retains all selected fund points and cumulative BUY−ABS(SELL) investment on
the left rupee axis, with benchmark points on the right axis. Selecting a
benchmark/price/scale needs no additional request.

The user's follow-up also adds cumulative net investment to Indexed to 100.
It uses its own positive net-investment amount on the fund/benchmark starting
date as its denominator, including pre-range purchases and sales. Its black
step line includes transaction-only dates on/after that date; the shared indexed
axis includes its full range. Changing the date range/benchmark/price recomputes
this denominator. Missing, zero or negative starting investment leaves this one
series unavailable with an explanation; it never changes the other series'
starting date. Later zero or negative net investment is plotted normally when
the starting amount was positive. Actual mode continues to show raw amounts.

The chart is labeled relative value change because total fund value includes
contributions and withdrawals. This does not compare cash-flow-adjusted returns.
Tooltips expose original and indexed fund, benchmark and investment values,
plus actual-mode gain/loss.
Missing/nonpositive benchmark prices remain gaps; no prior-date substitution or
zero filling. No common positive starting pair produces an explicit unavailable
indexed comparison, with Actual values still available. Each saved valuation
remains a point, including multiple records on the same calendar date.

Tests are added in [ValueHistoryChart.test.jsx](../../trade-ui/src/components/ValueHistoryChart.test.jsx)
and [SessionAndOwnershipTest](../../trade-rest/src/test/java/com/trading/security/SessionAndOwnershipTest.java)
(also inherited by its PostgreSQL subclass). These tests were compiled, not run;
see [verification](VERIFICATION.md#value-history-benchmark-chart--4-december-2026).
