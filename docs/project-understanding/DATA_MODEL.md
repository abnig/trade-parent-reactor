# Data model and schema evidence

Current intended schema: **V1–V21**, reconciled on 11 December 2026 at `7e7d079`
plus the uncommitted Coin file lifecycle implementation. Migration/test evidence
is distinct from an application database deployment. The retained catalog snapshot
below is dated **7 October 2026** and covers V1–V13-era structures.

[Migration guidance](#migration-operations)
owns deployment procedure; [Contracts](CONTRACTS_AND_UI.md) owns request/response shapes.

Navigate to the [migration ledger](#migration-ledger), [column dictionary](#column-dictionary),
[historical catalog comparison](#live-schema-comparison) or
[migration operations](#migration-operations).

<a id="coin-upload-history-schema-proposal"></a>
<a id="coin-upload-history-schema"></a>

## Coin upload history schema — 11 December 2026

**Implemented in the working tree, not applied to an application database.**
[V21](../../trade-repository/src/main/resources/db/migration/V21__coin_upload_file_history.sql)
adds exactly one history table, `coin_upload_file_dtls`. There is no
`coin_upload_row` or deduplication identity table. See the
[Coin lifecycle](../COIN_BATCH_RUNBOOK.md#file-history-undo-and-reload).

| Column(s) | PostgreSQL type / meaning |
|---|---|
| `upload_id` | BIGINT generated identity primary key; one filename generation |
| `owner_user_id` | Required BIGINT FK to users; authenticated owner |
| `original_filename` | Required VARCHAR(255), normalized basename |
| `previous_upload_id` | Nullable self FK; cancelled predecessor on reload |
| `content_sha256` | VARCHAR(64), latest attempt content hash; nullable for legacy metadata |
| `attempt_number` | Positive BIGINT, initially 1; increments on confirmed failed retry, guards late bookkeeping |
| `status` | VARCHAR(32) constrained to RESERVED, RUNNING, COMPLETED, FAILED, RECOVERY_REQUIRED, CANCELLED_BY_USER, LEGACY |
| `created_at`, `last_attempt_at` | Required TIMESTAMPTZ, initial/current attempt times |
| `completed_at`, `cancelled_at` | Nullable TIMESTAMPTZ |
| `cancelled_by_user_id` | Nullable users FK; recorded with file cancellation |
| `total_rows`, `posted_rows`, `processing_rows`, `duplicate_rows` | Nullable BIGINT until successful completion; original immutable disposition counts |
| `batch_job_instance_id`, `latest_job_execution_id` | Nullable BIGINT diagnostics; application/file status is distinct from Batch status |
| `row_details` | Nullable JSONB until successful completion; immutable versioned source snapshot/outcome document |

The partial unique index on `(owner_user_id, original_filename)` applies to every
noncancelled generation, including failed/uncertain/legacy records. Separate indexes
support owner/time paging, transaction provenance and active order lookups.
SQL requires completed/cancelled records to have completion time, total count and
a document; cancellation requires file time/actor. SQL count checks do not make all
nullable disposition columns independently NOT NULL. Repository finalization
validates complete counts, ordinals, outcomes, ownership/reference integrity and
creator-file provenance before committing.

`mutual_fund_txn.source_upload_id` is a nullable FK to the file. Existing/manual
transactions remain null. Trusted import code assigns provenance at insertion;
ordinary imported-row update/delete is blocked. Undo changes `status` to
`CANCELLED_BY_USER` on all transactions created by that file, in the same transaction
as the file cancellation. It does not change snapshots or transfer ownership through
duplicate references. Historical records are retained, with no cascading history delete.

`row_details` is `{ "version": 1, "rows": [...] }`. Each source entry contains:

- `rowNumber`: positive data-row ordinal, excluding the header.
- `source`: all 16 mapped CSV fields; source IDs/decimals are strings, preserving
  leading zeroes and precision; null/empty text remain distinct. This is not raw CSV bytes.
- `outcome`: POSTED, IGNORED_PROCESSING or DUPLICATE_SKIPPED.
- `transactionId`: nullable decimal string; required for posted/duplicate outcomes.
- `duplicateOfRowNumber`: nullable first accepted row ordinal for same-file duplicates.

There is no stored row cancellation state. Row responses add the referenced
transaction's current status through an owner-checked join; the UI obtains parent
file status from the file detail endpoint. JSON references are not foreign keys,
so finalization validates them before committing. File lists select no JSON, and
row queries filter/page using PostgreSQL `jsonb_array_elements` with ordinality.
The document is written once at EOF, not incrementally. Failed attempts retain only
the reserved header and diagnostics, with no claimed complete source document.

V21 preserves old completed owner/filename Batch metadata as LEGACY reservations
and uncertain executions as RECOVERY_REQUIRED. No transaction provenance is guessed.
Stop old Coin writers, review actual schema/legacy metadata and reserved-status usage,
apply V21 explicitly, then start the updated application. Applied V1–V20 migrations
and automatic migration settings were not changed. Tests use selected migration
chains on disposable PostgreSQL, not a production schema adoption or full V1 install.
Default 10 MiB capacity measurements and limits are in
[Verification](VERIFICATION.md#coin-file-history-verification).

## Shared Upstox historical candles — 3 December 2026

**C:** At `0ee617cf7f9ae588442fac409c251c0fdb4ef1cf` plus this task's changes,
[V17](../../trade-repository/src/main/resources/db/migration/V17__upstox_historical_candles.sql)
adds `upstox_historical_candle`. The user explicitly chose global market data shared
by all users: no owner, user, broker account or portfolio foreign key is present.

| Column | PostgreSQL type | Source |
|---|---|---|
| `candle_id` | `BIGINT GENERATED ALWAYS AS IDENTITY` | V18 database-generated primary key |
| `instrument_key` | `TEXT` | Raw configured or per-call instrument key, e.g. `NSE_INDEX\|Nifty 50`; URL-encoded service inputs are decoded before persistence |
| `candle_unit` | `TEXT` | Request `minutes`, `hours`, `days`, `weeks` or `months` |
| `candle_interval` | `INTEGER` | Request interval; same supported ranges as the service |
| `candle_time` | `TIMESTAMPTZ` | Array element 0, candle start timestamp |
| `open_price` | `NUMERIC` | Array element 1 |
| `high_price` | `NUMERIC` | Array element 2 |
| `low_price` | `NUMERIC` | Array element 3 |
| `close_price` | `NUMERIC` | Array element 4 |
| `volume` | `BIGINT` | Array element 5, nonnegative integer |
| `open_interest` | `BIGINT` | Array element 6, nonnegative integer |
| `updated_at` | `TIMESTAMPTZ` | Database transaction time of the latest insert/refresh |

All columns are required. V17 originally used the composite primary key. As of
4 December 2026, [V18](../../trade-repository/src/main/resources/db/migration/V18__upstox_historical_candle_id.sql)
adds generated `candle_id` as the primary key and retains a unique constraint on
`(instrument_key, candle_unit, candle_interval, candle_time)`, supporting per-series
time-range queries and preventing duplicate rows across users/repeated fetches.
Unrestricted `NUMERIC` avoids imposing a price scale that rounds SDK decimals.
`TIMESTAMPTZ` preserves the instant, not the original textual UTC offset. For an
Indian trading date, use `(candle_time AT TIME ZONE 'Asia/Kolkata')::date`; the
sample's midnight `+05:30` must not be interpreted as the previous UTC calendar day.
Intraday candles retain distinct times on the same date.

The [JDBC writer](../../trade-repository/src/main/java/com/trading/repository/market/JdbcUpstoxHistoricalCandleRepository.java)
upserts complete responses atomically. Only successful SDK responses are saved;
the response-level `status` and `data` wrappers are not repeated in each row.
Failures roll back inserts and refreshes. Empty responses preserve prior history.
Array semantics follow the [Upstox V3 contract](https://upstox.com/developer/api-documentation/v3/get-historical-candle-data/).

**U:** V17 is prepared in source; this task does not establish the live application
schema/Flyway version or apply it there. Flyway remains disabled in application
configuration. Reconcile migration history before deployment; V1–V16 are unchanged.

## Nullable mutual-fund candle references — 4 December 2026

[V19](../../trade-repository/src/main/resources/db/migration/V19__mutual_fund_candle_references.sql)
adds nullable `candle_id BIGINT` to `mutual_fund_txn` and `mutual_fund_value`.
Both columns reference `upstox_historical_candle(candle_id)` with default NO ACTION
on delete/update, and each has a nonunique index. Existing rows remain null;
multiple transactions/valuations can reference one candle. V20 below supersedes
this single reference; V19 remains immutable historical migration evidence.

## Separate benchmark references — 4 December 2026

[V20](../../trade-repository/src/main/resources/db/migration/V20__separate_benchmark_candle_references.sql)
renames `candle_id` to `sensex_candle_id` in both `mutual_fund_txn` and
`mutual_fund_value`, retaining and renaming its foreign key/index, and adds nullable
BIGINT `nifty50_candle_id` with its own foreign key/index. Both reference the
unchanged `upstox_historical_candle.candle_id` and use default NO ACTION.
These are unquoted PostgreSQL identifiers (equivalent to uppercase SQL spelling).

Existing raw SENSEX references stay in the renamed column. Existing raw Nifty 50
references move to the new column and leave SENSEX NULL. A guard refuses any
existing reference to another instrument before schema changes, avoiding silent
mislabeling/data loss. Unlinked rows remain null; no API fetching occurs in SQL.

Models/JDBC now map both references; manual and CSV creation populate both using
exact India-local dates. Each benchmark can fail independently. The HTTP DTOs do
not expose these fields. Owner-scoped date changes clear both stale links.
[Backfill](../../DEPLOYMENT_ARCHITECTURE.md#historical-candle-backfill) fills missing links independently and
preserves existing links. V20 must precede the updated application, with old
writers stopped for the rename. No application database migration was performed.

## Table retirement review — 2 December 2026

**C:** Reviewed `8bd66e054bc21d4b2a92a15f944713c18968d0bc` on
`feature/batch-testing`, including the uncommitted Coin fund-creation changes.
The following review supersedes earlier descriptions of the retained Coin/order
tables once V16 is applied. Historical dictionaries and catalog snapshots below
remain dated evidence, not a claim about the current live database.

| Requested table | Decision | Current code/configuration evidence |
|---|---|---|
| `coin_import_file` | Remove if empty | Only historical DDL/docs; current Coin upload uses Spring Batch job metadata |
| `coin_import_file_fund` | Already dropped by V15; V16 tolerates absence | No current application consumer |
| `coin_import_period` | Already dropped by V15; V16 tolerates absence | No current application consumer |
| `coin_import_row` | Already dropped by V15; V16 tolerates absence | No current application consumer |
| `coin_order_identity` | Remove if empty | No current identity repository; does not implement current filename replay protection |
| `flyway_schema_history` | Keep | Flyway dependency/configuration and migration tests; stores migration versions/checksums even while startup migration is disabled |
| `ledger_balances` | Keep | Still explicitly mapped by `LedgerBalances` JPA entity; no active repository found, but not an unreferenced table |
| `ledger_records` | Keep | `LedgerRecord`, `LedgerRecordRepository`, batch writer and MCP ledger tools |
| `mutual_fund` | Keep | `OwnedFundRepository`, portfolio CRUD, Coin fund resolution/creation |
| `mutual_fund_broker_account` | Keep | `OwnedBrokerRepository`, ownership and Coin account lookup |
| `mutual_fund_order` | Remove if empty | No production Java consumer; referenced by historical migration tests and retired Coin FKs |
| `mutual_fund_txn` | Keep | `OwnedTxnRepository`, Coin writer and analytics |
| `mutual_fund_value` | Keep | `OwnedValueRepository`, valuation CRUD and analytics |
| `password_reset_token` | Keep | `JdbcPasswordRecoveryRepository`, profile-change invalidation |
| `recovery_answer` | Keep | `JdbcPasswordRecoveryRepository` |
| `recovery_challenge` | Keep | `JdbcPasswordRecoveryRepository`, profile-change invalidation |
| `recovery_rate_limit` | Keep | `JdbcPasswordRecoveryRepository` |
| `roles` | Keep | `JdbcLoginAccountRepository`, `UserRegistrationRepositoryImpl` |
| `spring_ai_chat_memory` | Remove if empty | V4 DDL only; no chat-memory repository, bean or JDBC memory starter configured in this reactor |
| `trade_records` | Keep | `TradeRecord`, `TradeRecordRepository`, batch and MCP trade queries |
| `user_details` | Keep | `JdbcUserProfileRepository`, registration |
| `user_roles` | Keep | Login role lookup and registration |
| `users` | Keep | Login, registration, profiles, recovery and portfolio ownership |

Evidence roots:
[repository implementations](../../trade-repository/src/main/java/com/trading/repository/impl),
[LedgerBalances](../../trade-model/src/main/java/com/trading/model/LedgerBalances.java),
[Coin job service](../../trade-batch-parent/trade-batch-core/src/main/java/com/trading/coin/service/CoinTransactionUploadJobService.java),
[MCP dependencies](../../trade-mcp-server/pom.xml), and
[REST configuration](../../trade-rest/src/main/resources/application.properties).

[V16](../../trade-repository/src/main/resources/db/migration/V16__remove_unused_coin_order_and_chat_tables.sql)
checks and locks all existing candidates before dropping any, refuses nonempty
tables, and drops children before parents with RESTRICT. It retains all active
tables, Batch metadata, Flyway history and extensions. `vector_store` was not in
the requested list and is unchanged. Unexpected database dependencies abort the
migration transaction rather than being removed with CASCADE.

A standalone equivalent is available in
[scripts/drop_retired_tables.sql](../../scripts/drop_retired_tables.sql).
It wraps the same V16 block in an explicit transaction and targets `public`;
edit its search path for a different application schema. It does not update Flyway
history and must not be used to bypass pending historical migrations.

**U:** No live catalog, row counts, external applications or old deployed workers
were inspected. Code disuse alone does not establish that historical data can be
destroyed. Reconcile actual Flyway history (especially if V15-retired tables still
exist), archive/reconcile retained records and stop old consumers before deployment.
V16 is a forward migration, not permission to skip or modify V1–V15. Earlier
migrations may have their own data transformations; V16's guard applies to V16 only.

## Entity relationships and access

Current intended relationships after V21 (not a live schema snapshot):

```mermaid
erDiagram
  users o|--o{ mutual_fund_broker_account : owns_nullable
  mutual_fund_broker_account ||--o{ mutual_fund : contains
  mutual_fund ||--o{ mutual_fund_txn : posts
  mutual_fund ||--o{ mutual_fund_value : values
  users ||--o{ coin_upload_file_dtls : uploads
  users o|--o{ coin_upload_file_dtls : cancels
  coin_upload_file_dtls o|--o{ coin_upload_file_dtls : previous_generation
  coin_upload_file_dtls o|--o{ mutual_fund_txn : creates
  upstox_historical_candle o|--o{ mutual_fund_txn : sensex_reference
  upstox_historical_candle o|--o{ mutual_fund_txn : nifty50_reference
  upstox_historical_candle o|--o{ mutual_fund_value : sensex_reference
  upstox_historical_candle o|--o{ mutual_fund_value : nifty50_reference
  users ||--o| user_details : profile
  users ||--o{ user_roles : assigned
  roles ||--o{ user_roles : grants
  users ||--o{ recovery_answer : enrolls
  users o|--o{ recovery_challenge : challenges_nullable
  users ||--o| password_reset_token : one_active_token
  batch_job_instance ||--o{ batch_job_execution : executes
  batch_job_execution ||--o{ batch_job_execution_params : parameters
  batch_job_execution ||--o| batch_job_execution_context : context
  batch_job_execution ||--o{ batch_step_execution : steps
  batch_step_execution ||--o| batch_step_execution_context : context
```

Relationships are SQL FKs; cardinalities describe permitted schema states. Source
outcome entries are embedded JSONB, not entities with relational FKs. Completion
validates their referenced transactions. Manual/older transactions may have no upload
provenance. Shared candles have no user/account owner; funds have one optional folio.
V16 retires the old order/import identity tables; their dictionaries below are historical.

No relationship joins trade ISIN to fund ISIN or ledger to broker/user. Trade/ledger
records, the mapped `ledger_balances` table, recovery rate limits and the unused
vector store remain outside this ERD. Chat memory is retired by V16.

Portfolio and provenance FKs use default NO ACTION behavior, protecting referenced
parents/history. File undo retains records and changes cancellation status; it is
not a general cascading-delete API. User details/roles and recovery records retain
their documented cascade rules, with no user/role delete API. Batch FKs have no
cascade; its parameter table has no primary key. Migrations define no database
row-level security: REST ownership is enforced through application SQL predicates.
See the migration ledger for the authoritative DDL.

## Migration ledger

| Version | Objects/change | Data/migration implications |
|---|---|---|
| [V1__extensions.sql](../../trade-repository/src/main/resources/db/migration/V1__extensions.sql) | `uuid-ossp`, `vector` extensions | Requires installed extension support/privilege; not ordinary business records |
| [V2__spring_batch_schema.sql](../../trade-repository/src/main/resources/db/migration/V2__spring_batch_schema.sql) | Six Batch tables, three sequences, keys | Framework execution metadata; sequence values generated outside identity columns |
| [V3__application_schema.sql](../../trade-repository/src/main/resources/db/migration/V3__application_schema.sql) | Ledger balances/records, trades, brokers/funds/transactions/values | Base SQL constraints differ from several JPA annotations; no owner yet |
| [V4__spring_ai_schema.sql](../../trade-repository/src/main/resources/db/migration/V4__spring_ai_schema.sql) | Chat memory, vector store, HNSW cosine index | No current first-party consumer; embedding has no dimension in migration; full fresh migration not tested |
| [V5__create_app_user.sql](../../trade-repository/src/main/resources/db/migration/V5__create_app_user.sql) | Roles/users/details/join; seed ROLE_USER | `IF NOT EXISTS` adopts only already-compatible structures; does not repair mismatched existing tables |
| [V6__portfolio_ownership.sql](../../trade-repository/src/main/resources/db/migration/V6__portfolio_ownership.sql) | Nullable broker `owner_user_id` FK; four access-path indexes | No backfill; ownerless data hidden from REST; not proof every broker has an owner |
| [V7__password_recovery.sql](../../trade-repository/src/main/resources/db/migration/V7__password_recovery.sql) | User versions, answers/challenges/tokens/rate counters | Existing users have no automatic recovery answers; expiry is application-enforced |
| [V8__user_profile_hint.sql](../../trade-repository/src/main/resources/db/migration/V8__user_profile_hint.sql) | Separate hint question/hash pair; unique LOWER(email) | Existing case-insensitive duplicates block migration; profile hint does not enroll recovery |
| [V9__mutual_fund_orders.sql](../../trade-repository/src/main/resources/db/migration/V9__mutual_fund_orders.sql) | Fund ISIN/plan; txn units/NAV numeric21,6; orders and same-fund link | Original ISIN 12-character check later removed; widening retains 15 integer digits; no backfill/posting |
| [V10__move_folio_to_mutual_fund.sql](../../trade-repository/src/main/resources/db/migration/V10__move_folio_to_mutual_fund.sql) | Folio moves order → fund | Distinct non-null order folios per fund must agree; scalar subquery fails otherwise; rollback preserves source |
| [V11__move_order_metadata_to_transactions.sql](../../trade-repository/src/main/resources/db/migration/V11__move_order_metadata_to_transactions.sql) | Five TEXT metadata fields move order → linked txn | Temporary constraint rejects unlinked non-null metadata; per-field DISTINCT conflicts reject; same-value and complementary fields combine; no transaction invented; old order columns dropped |
| [V12__unique_broker_account_per_owner.sql](../../trade-repository/src/main/resources/db/migration/V12__unique_broker_account_per_owner.sql) | UNIQUE broker_name/account_id/owner | Standard case/space-sensitive comparison, NULL owners distinct; duplicates fail rather than merge |
| [V13__relax_mutual_fund_isin_length.sql](../../trade-repository/src/main/resources/db/migration/V13__relax_mutual_fund_isin_length.sql) | ISIN becomes optional TEXT, exact-length check removed | N/A/long values legal; no cleanup/normalization of existing source strings |
| [V14](../../trade-repository/src/main/resources/db/migration/V14__coin_order_history_import.sql) | Coin import/file/row/period/identity tables; `btree_gist` | Historical importer schema; no current import repository |
| [V15](../../trade-repository/src/main/resources/db/migration/V15__remove_coin_row_and_period_tracking.sql) | Preserve identity snapshots/file counters; remove three row/period tables | Rejects noncontiguous legacy progress; does not drop orders or the two retained Coin tables |
| [V16](../../trade-repository/src/main/resources/db/migration/V16__remove_unused_coin_order_and_chat_tables.sql) | Guarded retirement of empty unused Coin/order/chat tables | Rejects nonempty tables or external dependencies; see the dated review above |
| [V17](../../trade-repository/src/main/resources/db/migration/V17__upstox_historical_candles.sql) | Shared `upstox_historical_candle` table | No user/account dependency; exact prices, offset-aware timestamps and unique instrument/interval/time |
| [V18](../../trade-repository/src/main/resources/db/migration/V18__upstox_historical_candle_id.sql) | Generated candle_id primary key | Retains the instrument/unit/interval/time unique key |
| [V19](../../trade-repository/src/main/resources/db/migration/V19__mutual_fund_candle_references.sql) | Original nullable candle_id references on transactions and valuations | Superseded by V20; applied migration remains immutable |
| [V20](../../trade-repository/src/main/resources/db/migration/V20__separate_benchmark_candle_references.sql) | Separate SENSEX/Nifty 50 references on transactions and valuations | Retains/moves existing known benchmark links; rejects other instruments; requires V19 |
| [V21](../../trade-repository/src/main/resources/db/migration/V21__coin_upload_file_history.sql) | One Coin file-history table, JSONB source details, transaction provenance, active indexes and legacy filename reservations | Explicit rollout with old writers stopped; no historical transaction linkage or row table |

Migration execution evidence is dated in [Verification](VERIFICATION.md). Current tests cover selected migration paths; they do not establish a complete fresh V1–V21 installation. Applied migrations remain immutable.

## Value provenance and normalization

| Data | Origin → stored form → consumers | Omitted / explicit null / empty / whitespace |
|---|---|---|
| Broker name/account ID | UI/manual API → varchar → owner CRUD/fund labels/portfolio | No Bean Validation on broker body. Missing/null fails SQL NN; empty or spaces can persist. IDs remain String so leading zeros survive. V12 uniqueness uses exact stored text. |
| Fund name/parent | UI/manual API → required name/owned broker FK → CRUD/analytics | API name NotBlank; UI trims name. Parent positive and must be visible to owner. Not a globally unique scheme/security identifier. |
| Fund ISIN/plan/folio | Optional source facts → nullable TEXT → fund forms/table | Create missing/null/`""` → SQL NULL. Update missing/null preserves old field; `""` clears to SQL NULL. Spaces are preserved in SQL; UI trims ISIN, not plan/folio. N/A is literal valid text. |
| Transaction numeric/direction/date | Manual UI/API → BigDecimal/BUY-or-SELL/calendar date at midnight; Coin → parsed trade date plus order time → active summaries/holdings/returns | HTTP numbers required and >=0; zero is legal. Coin validates representability before insertion. No amount=units×price or oversell validation. CANCELLED_BY_USER rows are retained but excluded from active calculations. |
| Txn metadata | Optional status/reference/remarks/tag → TEXT → DTO/details | Create missing/null → NULL, empty preserved. Update missing/null preserves; empty stored verbatim (cannot clear to SQL NULL through this PUT). Ordinary metadata has no general trimming/case/JSON normalization; CANCELLED_BY_USER is reserved for file undo. Manual IDs may repeat. Coin requires a usable exact order ID and applies active account/order duplicate/conflict checks. |
| Historical order fields | V9–V15 SQL only, retired by V16; Java order model/repositories removed | The historical dictionary below preserves old schema evidence, not a current order API or lifecycle. |
| Valuation | Manual UI/API → total amount/date → management and analytics snapshots | Both required; amount >=0 through API. No unique fund/day or NAV-derived calculation. Missing snapshot is different from recorded zero. |
| User/profile | Registration + profile UI/API → users/details → safe profile/session | Registration constraints differ from profile normalization. Profile optional basics null/omitted/blank → NULL; nonblank strip. Hint absent/null pair preserves; supplying one without the other invalid. Unknown profile properties/query params rejected. Email not stripped by profile service. |
| Recovery answer | Three user answers → NFKC + strip + lowercase + SHA-256 + BCrypt → answer checks only | Three unique question IDs needed; answers NotBlank/max256. Hashes never JSON responses. Separate single profile hint hashes exact raw text via SHA-256 + BCrypt. |
| Trade CSV | Positional source → trim-to-null text, numeric/date parsing → JPA → MCP | String order ID keeps zeros; Long trade ID/Integer quantity do not preserve numeric formatting. N/A/blank numeric/date fails parse. Trade type requires lower-case buy/sell. |
| Ledger CSV | Positional source → mapped text/numbers/date + generated absolute filename/time → JPA → MCP | Mapper parses net balance even though SQL allows NULL. Whitespace text stripped; no source-text fidelity guarantee as in fund metadata. |

Evidence: [OwnedFundRepository.java](../../trade-repository/src/main/java/com/trading/repository/impl/OwnedFundRepository.java), [OwnedTxnRepository.java](../../trade-repository/src/main/java/com/trading/repository/impl/OwnedTxnRepository.java), [MutualFundTxnDto.java](../../trade-rest/src/main/java/com/trading/dto/MutualFundTxnDto.java), [MutualFundValueDto.java](../../trade-rest/src/main/java/com/trading/dto/MutualFundValueDto.java), [UserProfileService.java](../../trade-rest/src/main/java/com/trading/profile/UserProfileService.java), [PasswordRecoveryService.java](../../trade-rest/src/main/java/com/trading/recovery/PasswordRecoveryService.java), [TradeFieldSetMapper.java](../../trade-batch-parent/trade-batch-core/src/main/java/com/trading/kite/batch/reader/mapper/TradeFieldSetMapper.java), [LedgerRecordFieldSetMapper.java](../../trade-batch-parent/trade-batch-core/src/main/java/com/trading/kite/batch/reader/mapper/LedgerRecordFieldSetMapper.java), [MutualFunds.jsx](../../trade-ui/src/components/MutualFunds.jsx), [MutualFundTransactions.jsx](../../trade-ui/src/components/MutualFundTransactions.jsx).

Dates: persistence portfolio/trade audit columns are `TIMESTAMP WITHOUT TIME ZONE` and Java `LocalDateTime`; the retired order schema used separate SQL day/time columns. Coin combines parsed trade date and ordered time without inferring a zone; file audit times use TIMESTAMPTZ. HTTP txn/value DTOs accept strict English `dd-MMM-uuuu`, ISO date or ISO timestamp, retain its calendar date and store midnight; supplied offset is not converted to another zone. Read responses use `DD-Mon-YYYY`; analytics value history returns the model's ISO local timestamp instead. User/recovery SQL uses timestamptz, with recovery expiry passed as `Instant`/`Timestamp.from`; profile/user audit timestamps are not exposed by safe models. [MutualFundTxnDto.java](../../trade-rest/src/main/java/com/trading/dto/MutualFundTxnDto.java), [MutualFundValueDto.java](../../trade-rest/src/main/java/com/trading/dto/MutualFundValueDto.java), [JdbcPasswordRecoveryRepository.java](../../trade-repository/src/main/java/com/trading/repository/impl/JdbcPasswordRecoveryRepository.java), [date.js](../../trade-ui/src/utils/date.js)

Precision: monetary txn/order/value amounts numeric(18,2), units and NAV numeric(21,6), raw trade/ledger values numeric(15,6). Manual BigDecimal inputs have no common pre-persistence rounding policy; SQL coerces scale or rejects overflow. Coin rejects accepted-row values that cannot fit amount(18,2) or units/NAV(21,6) without rounding. Analytics percentages explicitly use HALF_UP to scale6; JavaScript Number arithmetic and locale formatting are not exact decimal storage. Ordinary DTO numeric JSON is unquoted, so Long IDs can exceed browser safe integer precision in principle. File source snapshots use strings for IDs/decimals and row-history transaction references are strings. UI displays often round without changing stored values, but transaction input step .001 prevents normal six-place input. Source values beyond six fractional places are not losslessly supported. [JdbcAnalyticsRepository.java](../../trade-repository/src/main/java/com/trading/repository/impl/JdbcAnalyticsRepository.java), [MutualFundTransactions.jsx](../../trade-ui/src/components/MutualFundTransactions.jsx), [advancedReturnMetrics.js](../../trade-ui/src/components/advancedReturnMetrics.js)

Audit defaults are insertion defaults, not update triggers. JDBC portfolio updates explicitly set update_date; ignored client audit fields cannot rewrite stored creation time. Valuations have **no create/update audit columns**. Raw trade constructor assigns createdAt; ledger processor assigns createDateTime. Coin file history retains source outcomes and cancellation actor/time; there is no general actor/action audit trail for all CRUD. **R, 7 October only:** neither inspected database had public-schema triggers; no current catalog check was made.

## Column dictionary

`NN` = NOT NULL; `NULL` = nullable; blank default means none. JSON names are exact source bean/record property names where exposed. “internal” means no current public JSON contract; Batch/AI columns have no first-party mapped Java DTO. Keys/checks and explicit non-PK indexes follow the tables. This is the intended migration-defined layout. Historical catalog differences are isolated in the dated comparison below; current Coin/provenance mappings were reconciled on 11 December; retired order/import dictionaries are explicitly historical.

### `mutual_fund_broker_account`

Schema: [V3__application_schema.sql](../../trade-repository/src/main/resources/db/migration/V3__application_schema.sql), [V6__portfolio_ownership.sql](../../trade-repository/src/main/resources/db/migration/V6__portfolio_ownership.sql), [V12__unique_broker_account_per_owner.sql](../../trade-repository/src/main/resources/db/migration/V12__unique_broker_account_per_owner.sql). Model: [MutualFundBrokerAccount.java](../../trade-model/src/main/java/com/trading/model/MutualFundBrokerAccount.java).

| Column | SQL type | Null/default/generation | Java property/type | JSON representation |
|---|---|---|---|---|
| `broker_account_id` | bigint | NN; identity BY DEFAULT | Long id | `id`: number |
| `broker_name` | character varying(255) | NN | String brokerName | `brokerName`: string |
| `account_id` | character varying(100) | NN | String accountId | `accountId`: string |
| `create_date` | timestamp without time zone | NN; default CURRENT_TIMESTAMP | LocalDateTime createDate | `createDate`: string ISO date/time |
| `update_date` | timestamp without time zone | NN; default CURRENT_TIMESTAMP | LocalDateTime updateDate | `updateDate`: string ISO date/time |
| `owner_user_id` | bigint | NULL | Long ownerUserId; fixed ownerId in owned SQL | `ownerUserId` bean property exists; owned row mapper currently leaves it null |

Keys/checks: `PRIMARY KEY (broker_account_id)`; `FOREIGN KEY (owner_user_id) REFERENCES users(id)`; `UNIQUE (broker_name, account_id, owner_user_id) — V12 intended; absent in 7 October catalogs`.

### `mutual_fund`

Schema: [V3__application_schema.sql](../../trade-repository/src/main/resources/db/migration/V3__application_schema.sql), [V9__mutual_fund_orders.sql](../../trade-repository/src/main/resources/db/migration/V9__mutual_fund_orders.sql), [V10__move_folio_to_mutual_fund.sql](../../trade-repository/src/main/resources/db/migration/V10__move_folio_to_mutual_fund.sql), [V13__relax_mutual_fund_isin_length.sql](../../trade-repository/src/main/resources/db/migration/V13__relax_mutual_fund_isin_length.sql). Model: [MutualFund.java](../../trade-model/src/main/java/com/trading/model/MutualFund.java).

| Column | SQL type | Null/default/generation | Java property/type | JSON representation |
|---|---|---|---|---|
| `mutual_fund_id` | bigint | NN; identity ALWAYS | Long mutualFundId | `mutualFundId`: number |
| `broker_account_id` | bigint | NN | Long brokerAccountId | `brokerAccountId`: number |
| `mutual_fund_name` | character varying(255) | NN | String mutualFundName | `mutualFundName`: string |
| `create_date` | timestamp without time zone | NN; default CURRENT_TIMESTAMP | LocalDateTime createDate | `createDate`: string ISO date/time |
| `update_date` | timestamp without time zone | NN; default CURRENT_TIMESTAMP | LocalDateTime updateDate | `updateDate`: string ISO date/time |
| `isin` | text | NULL | String isin | `isin`: string |
| `plan` | text | NULL | String plan | `plan`: string |
| `folio_number` | text | NULL | String folioNumber | `folioNumber`: string |

Keys/checks: `FOREIGN KEY (broker_account_id) REFERENCES mutual_fund_broker_account(broker_account_id)`; `PRIMARY KEY (mutual_fund_id)`.

### `mutual_fund_txn`

Schema: [V3__application_schema.sql](../../trade-repository/src/main/resources/db/migration/V3__application_schema.sql), [V9__mutual_fund_orders.sql](../../trade-repository/src/main/resources/db/migration/V9__mutual_fund_orders.sql), [V11__move_order_metadata_to_transactions.sql](../../trade-repository/src/main/resources/db/migration/V11__move_order_metadata_to_transactions.sql). Model: [MutualFundTxn.java](../../trade-model/src/main/java/com/trading/model/MutualFundTxn.java).

| Column | SQL type | Null/default/generation | Java property/type | JSON representation |
|---|---|---|---|---|
| `sensex_candle_id` | bigint | NULL; FK to candle_id, renamed by V20 | Long sensexCandleId | Not in transaction/value DTOs |
| `nifty50_candle_id` | bigint | NULL; FK to candle_id, V20 | Long nifty50CandleId | Not in transaction/value DTOs |
| `mutual_fund_txn_id` | bigint | NN; identity ALWAYS | Long mutualFundTxnId | `mutualFundTxnId`: number |
| `source_upload_id` | bigint | NULL; FK to coin_upload_file_dtls(upload_id), V21 | Long sourceUploadId | `sourceUploadId`: read-only number/null |
| `mutual_fund_id` | bigint | NN | Long mutualFundId | `mutualFundId`: number |
| `amount` | numeric(18,2) | NN | BigDecimal amount | `amount`: number |
| `create_date` | timestamp without time zone | NN; default CURRENT_TIMESTAMP | LocalDateTime createDate | `createDate`: string ISO date/time |
| `update_date` | timestamp without time zone | NN; default CURRENT_TIMESTAMP | LocalDateTime updateDate | `updateDate`: string ISO date/time |
| `txn_date` | timestamp without time zone | NN | LocalDateTime txnDate | `txnDate`: string DD-Mon-YYYY |
| `units` | numeric(21,6) | NN; default 0 | BigDecimal units | `units`: number |
| `avg_price` | numeric(21,6) | NN; default 0 | BigDecimal avgPrice | `avgPrice`: number |
| `txn_type` | character varying | NN; default 'BUY'::character varying | TransactionType transactionType | `transactionType`: string BUY/SELL |
| `status` | text | NULL | String status | `status`: string |
| `exchange_order_id` | text | NULL | String exchangeOrderId | `exchangeOrderId`: string |
| `remarks` | text | NULL | String remarks | `remarks`: string |
| `tag` | text | NULL | String tag | `tag`: string |
| `settlement_id` | text | NULL | String settlementId | `settlementId`: string |

Keys/checks: `FOREIGN KEY (mutual_fund_id) REFERENCES mutual_fund(mutual_fund_id)`; `PRIMARY KEY (mutual_fund_txn_id)`; `UNIQUE (mutual_fund_txn_id, mutual_fund_id)`.

### `mutual_fund_value`

Schema: [V3__application_schema.sql](../../trade-repository/src/main/resources/db/migration/V3__application_schema.sql). Model: [MutualFundValue.java](../../trade-model/src/main/java/com/trading/model/MutualFundValue.java).

| Column | SQL type | Null/default/generation | Java property/type | JSON representation |
|---|---|---|---|---|
| `sensex_candle_id` | bigint | NULL; FK to candle_id, renamed by V20 | Long sensexCandleId | Not in transaction/value DTOs |
| `nifty50_candle_id` | bigint | NULL; FK to candle_id, V20 | Long nifty50CandleId | Not in transaction/value DTOs |
| `val_id` | bigint | NN; identity ALWAYS | Long valId | `valId`: number |
| `mutual_fund_id` | bigint | NN | Long mutualFundId | `mutualFundId`: number |
| `total_value` | numeric(18,2) | NN | BigDecimal totalValue | `totalValue`: number |
| `value_as_of_date` | timestamp without time zone | NN | LocalDateTime valueAsOfDate | `valueAsOfDate`: string DD-Mon-YYYY; analytics model timestamp ISO |

Keys/checks: `FOREIGN KEY (mutual_fund_id) REFERENCES mutual_fund(mutual_fund_id)`; `PRIMARY KEY (val_id)`.

### `mutual_fund_order`

**Historical V9–V15 dictionary; this table is retired by V16.** No current order
model, repository or API consumes it.

Schema: [V9__mutual_fund_orders.sql](../../trade-repository/src/main/resources/db/migration/V9__mutual_fund_orders.sql), [V10__move_folio_to_mutual_fund.sql](../../trade-repository/src/main/resources/db/migration/V10__move_folio_to_mutual_fund.sql), [V11__move_order_metadata_to_transactions.sql](../../trade-repository/src/main/resources/db/migration/V11__move_order_metadata_to_transactions.sql). The Java model/repositories were removed; this table remains in SQL only.

| Column | SQL type | Null/default/generation |
|---|---|---|
| `mutual_fund_order_id` | bigint | NN; identity ALWAYS |
| `mutual_fund_id` | bigint | NN |
| `mutual_fund_txn_id` | bigint | NULL |
| `txn_type` | character varying | NULL |
| `trade_date` | date | NULL |
| `ordered_at` | time without time zone | NULL |
| `amount` | numeric(18,2) | NULL |
| `units` | numeric(21,6) | NULL |
| `avg_price` | numeric(21,6) | NULL |
| `create_date` | timestamp without time zone | NN; default CURRENT_TIMESTAMP |
| `update_date` | timestamp without time zone | NN; default CURRENT_TIMESTAMP |

Keys/checks: `FOREIGN KEY (mutual_fund_txn_id, mutual_fund_id) REFERENCES mutual_fund_txn(mutual_fund_txn_id, mutual_fund_id)`; `FOREIGN KEY (mutual_fund_id) REFERENCES mutual_fund(mutual_fund_id)`; `PRIMARY KEY (mutual_fund_order_id)`.


### `trade_records`

Schema: [V3__application_schema.sql](../../trade-repository/src/main/resources/db/migration/V3__application_schema.sql). Model: [TradeRecord.java](../../trade-model/src/main/java/com/trading/model/TradeRecord.java).

| Column | SQL type | Null/default/generation | Java property/type | JSON representation |
|---|---|---|---|---|
| `id` | uuid | NN | UUID id | `id`: string UUID; no direct HTTP endpoint (aggregates only) |
| `symbol` | character varying(50) | NN | String symbol | `symbol`: string; no direct HTTP endpoint (aggregates only) |
| `isin` | character varying(50) | NULL | String isin | `isin`: string; no direct HTTP endpoint (aggregates only) |
| `trade_date` | date | NN | LocalDate tradeDate | `tradeDate`: string ISO date/time; no direct HTTP endpoint (aggregates only) |
| `exchange` | character varying(50) | NN | String exchange | `exchange`: string; no direct HTTP endpoint (aggregates only) |
| `segment` | character varying(50) | NULL | String segment | `segment`: string; no direct HTTP endpoint (aggregates only) |
| `series` | character varying(50) | NULL | String series | `series`: string; no direct HTTP endpoint (aggregates only) |
| `trade_type` | character varying(10) | NULL | String tradeType | `tradeType`: string; no direct HTTP endpoint (aggregates only) |
| `auction` | boolean | NULL; default false | Boolean auction | `auction`: boolean; no direct HTTP endpoint (aggregates only) |
| `quantity` | numeric(15,6) | NN | Integer quantity | `quantity`: number; no direct HTTP endpoint (aggregates only) |
| `price` | numeric(15,6) | NN | BigDecimal price | `price`: number; no direct HTTP endpoint (aggregates only) |
| `trade_id` | bigint | NULL | Long tradeId | `tradeId`: number; no direct HTTP endpoint (aggregates only) |
| `order_id` | character varying(100) | NULL | String orderId | `orderId`: string; no direct HTTP endpoint (aggregates only) |
| `order_execution_time` | timestamp without time zone | NULL | LocalDateTime orderExecutionTime | `orderExecutionTime`: string ISO date/time; no direct HTTP endpoint (aggregates only) |
| `created_at` | timestamp without time zone | NULL; default CURRENT_TIMESTAMP | LocalDateTime createdAt | `createdAt`: string ISO date/time; no direct HTTP endpoint (aggregates only) |

Keys/checks: `PRIMARY KEY (id)`; `CHECK (((trade_type)::text = ANY (ARRAY[('buy'::character varying)::text, ('sell'::character varying)::text])))`.

### `ledger_records`

Schema: [V3__application_schema.sql](../../trade-repository/src/main/resources/db/migration/V3__application_schema.sql). Model: [LedgerRecord.java](../../trade-model/src/main/java/com/trading/model/LedgerRecord.java).

| Column | SQL type | Null/default/generation | Java property/type | JSON representation |
|---|---|---|---|---|
| `ledger_record_id` | uuid | NN | UUID ledgerRecordId | `ledgerRecordId`: string UUID |
| `particulars` | character varying(1000) | NN | String particulars | `particulars`: string |
| `posting_date` | date | NN | LocalDate postingDate | `postingDate`: string ISO date/time |
| `cost_center` | character varying(50) | NN | String costCenter | `costCenter`: string |
| `voucher_type` | character varying(50) | NULL | String voucherType | `voucherType`: string |
| `debit` | numeric(15,6) | NN | BigDecimal debit | `debit`: number |
| `credit` | numeric(15,6) | NN | BigDecimal credit | `credit`: number |
| `net_balance` | numeric(15,6) | NULL | BigDecimal netBalance | `netBalance`: number |
| `file_name` | character varying(500) | NN | String fileName | `fileName`: string |
| `create_date_time` | timestamp without time zone | NN | LocalDateTime createDateTime | `createDateTime`: string ISO date/time |

Keys/checks: `PRIMARY KEY (ledger_record_id)`.

### `ledger_balances`

Schema: [V3__application_schema.sql](../../trade-repository/src/main/resources/db/migration/V3__application_schema.sql). Model: [LedgerBalances.java](../../trade-model/src/main/java/com/trading/model/LedgerBalances.java).

| Column | SQL type | Null/default/generation | Java property/type | JSON representation |
|---|---|---|---|---|
| `ledger_balance_id` | uuid | NN | UUID ledgerBalanceId | `ledgerBalanceId`: string UUID; no direct HTTP endpoint |
| `balance_type` | character varying(100) | NN | String balanceType | `balanceType`: string; no direct HTTP endpoint |
| `net_balance` | numeric(15,6) | NN | BigDecimal netBalance | `netBalance`: number; no direct HTTP endpoint |
| `posting_date` | date | NN | LocalDate postingDate | `postingDate`: string ISO date/time; no direct HTTP endpoint |
| `file_name` | character varying(500) | NN | String fileName | `fileName`: string; no direct HTTP endpoint |
| `create_date_time` | timestamp without time zone | NN | no model field | not exposed (mapping gap) |

Keys/checks: `PRIMARY KEY (ledger_balance_id)`.

### `users`

Schema: [V5__create_app_user.sql](../../trade-repository/src/main/resources/db/migration/V5__create_app_user.sql), [V7__password_recovery.sql](../../trade-repository/src/main/resources/db/migration/V7__password_recovery.sql).

| Column | SQL type | Null/default/generation | Java property/type | JSON representation |
|---|---|---|---|---|
| `id` | bigint | NN; default sequence (SERIAL/BIGSERIAL) | long id/userId | number in session/registration/profile |
| `username` | character varying(50) | NN | String username | string |
| `email` | character varying(100) | NN | String email | string in registration/profile |
| `password` | character varying(100) | NN | String passwordHash | never exposed |
| `enabled` | boolean | NN; default true | boolean enabled | internal |
| `account_non_expired` | boolean | NN; default true | boolean accountNonExpired | internal |
| `account_non_locked` | boolean | NN; default true | boolean accountNonLocked | internal |
| `credentials_non_expired` | boolean | NN; default true | boolean credentialsNonExpired | internal |
| `created_at` | timestamp with time zone | NULL; default CURRENT_TIMESTAMP | no exposed field | internal |
| `credential_version` | bigint | NN; default 0 | long credentialVersion | internal |
| `recovery_version` | bigint | NN; default 0 | long recoveryVersion | internal |

Keys/checks: `UNIQUE (email)`; `PRIMARY KEY (id)`; `UNIQUE (username)`.

### `user_details`

Schema: [V5__create_app_user.sql](../../trade-repository/src/main/resources/db/migration/V5__create_app_user.sql), [V8__user_profile_hint.sql](../../trade-repository/src/main/resources/db/migration/V8__user_profile_hint.sql).

| Column | SQL type | Null/default/generation | Java property/type | JSON representation |
|---|---|---|---|---|
| `user_id` | bigint | NN | long userId | number in profile |
| `first_name` | character varying(50) | NULL | String firstName | string in profile |
| `last_name` | character varying(50) | NULL | String lastName | string in profile |
| `phone_number` | character varying(20) | NULL | String phoneNumber | string in profile |
| `avatar_url` | character varying(255) | NULL | String avatarUrl | string in profile |
| `updated_at` | timestamp with time zone | NULL; default CURRENT_TIMESTAMP | no exposed field | internal |
| `hint_question_id` | integer | NULL | Integer hintQuestion | number/null |
| `hint_answer_hash` | character varying(100) | NULL | String hintAnswerHash | never exposed; hintAnswerSet boolean only |

Keys/checks: `CHECK ((((hint_question_id IS NULL) AND (hint_answer_hash IS NULL)) OR ((hint_question_id IS NOT NULL) AND ((hint_question_id >= 1) AND (hint_question_id <= 3)) AND (hint_answer_hash IS NOT NULL))))`; `FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE`; `PRIMARY KEY (user_id)`.

### `roles`

Schema: [V5__create_app_user.sql](../../trade-repository/src/main/resources/db/migration/V5__create_app_user.sql).

| Column | SQL type | Null/default/generation | Java property/type | JSON representation |
|---|---|---|---|---|
| `id` | integer | NN; default sequence (SERIAL/BIGSERIAL) | no first-party role-ID model | internal |
| `name` | character varying(50) | NN | String in Set<String> roles | roles: string[] |

Keys/checks: `UNIQUE (name)`; `PRIMARY KEY (id)`.

### `user_roles`

Schema: [V5__create_app_user.sql](../../trade-repository/src/main/resources/db/migration/V5__create_app_user.sql).

| Column | SQL type | Null/default/generation | Java property/type | JSON representation |
|---|---|---|---|---|
| `user_id` | bigint | NN | long SQL parameter | internal |
| `role_id` | integer | NN | SQL join key | internal |

Keys/checks: `FOREIGN KEY (role_id) REFERENCES roles(id) ON DELETE CASCADE`; `FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE`; `PRIMARY KEY (user_id, role_id)`.

### `recovery_answer`

Schema: [V7__password_recovery.sql](../../trade-repository/src/main/resources/db/migration/V7__password_recovery.sql).

| Column | SQL type | Null/default/generation | Java property/type | JSON representation |
|---|---|---|---|---|
| `user_id` | bigint | NN | long SQL parameter | internal |
| `question_id` | integer | NN | Integer map key / int questionId | questionId in enrollment only |
| `answer_hash` | character varying(100) | NN | String map value | never exposed |

Keys/checks: `PRIMARY KEY (user_id, question_id)`; `CHECK (((question_id >= 1) AND (question_id <= 3)))`; `FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE`.

### `recovery_challenge`

Schema: [V7__password_recovery.sql](../../trade-repository/src/main/resources/db/migration/V7__password_recovery.sql).

| Column | SQL type | Null/default/generation | Java property/type | JSON representation |
|---|---|---|---|---|
| `challenge_hash` | character varying(64) | NN | String hash | never; raw challengeId returned separately |
| `user_id` | bigint | NULL | Long userId | internal |
| `account_key` | character varying(64) | NN | String accountKey | internal |
| `recovery_version` | bigint | NN | long recoveryVersion | internal |
| `question_one` | integer | NN | int questionOne | questions[].id |
| `question_two` | integer | NN | int questionTwo | questions[].id |
| `expires_at` | timestamp with time zone | NN | Instant SQL parameter | expiresInSeconds=600, not stored timestamp |
| `attempts` | integer | NN; default 0 | SQL counter, not mapped | internal |
| `consumed` | boolean | NN; default false | SQL boolean, not mapped | internal |

Keys/checks: `CHECK ((question_one <> question_two))`; `PRIMARY KEY (challenge_hash)`; `CHECK (((question_one >= 1) AND (question_one <= 3)))`; `CHECK (((question_two >= 1) AND (question_two <= 3)))`; `FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE`.

### `password_reset_token`

Schema: [V7__password_recovery.sql](../../trade-repository/src/main/resources/db/migration/V7__password_recovery.sql).

| Column | SQL type | Null/default/generation | Java property/type | JSON representation |
|---|---|---|---|---|
| `token_hash` | character varying(64) | NN | String tokenHash | never; raw token only in mail fragment/request |
| `user_id` | bigint | NN | long SQL parameter | internal |
| `expires_at` | timestamp with time zone | NN | Instant SQL parameter | internal |

Keys/checks: `PRIMARY KEY (token_hash)`; `FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE`; `UNIQUE (user_id)`.

### `recovery_rate_limit`

Schema: [V7__password_recovery.sql](../../trade-repository/src/main/resources/db/migration/V7__password_recovery.sql).

| Column | SQL type | Null/default/generation | Java property/type | JSON representation |
|---|---|---|---|---|
| `bucket_key` | character varying(100) | NN | String bucket | internal |
| `attempts` | integer | NN | SQL counter | internal |
| `expires_at` | timestamp with time zone | NN | Instant now/until parameter | internal |

Keys/checks: `PRIMARY KEY (bucket_key)`.

### Retained Coin tables after V15

**Historical V14/V15 layout, retired by V16.** These are not the current
`coin_upload_file_dtls` table. Exact old DDL is in
[V14](../../trade-repository/src/main/resources/db/migration/V14__coin_order_history_import.sql)
and [V15](../../trade-repository/src/main/resources/db/migration/V15__remove_coin_row_and_period_tracking.sql).

| Table / column group | Type and constraints |
|---|---|
| `coin_import_file.import_file_id` | BIGINT identity primary key |
| Owner/account/source identity | Non-null BIGINT `owner_user_id`, `broker_account_id` FKs; TEXT `source_system` fixed to ZERODHA_COIN; 64-character lowercase hex `content_sha256`; unique owner/account/source/hash, plus file/owner |
| Source preservation | Non-null BIGINT `byte_count` >= 0; BYTEA `raw_header`; TEXT `managed_file_ref` |
| Parsing/policy | Non-null TEXT `parser_version`, `policy_version`, `date_format`, `posting_policy`; JSONB `configuration_snapshot`, `fund_mapping` |
| Bounds/status | Finite DATE `period_start`, `period_end` with start <= end; TEXT `import_status` in RESERVED/STAGED/COMPLETED/FAILED; BIGINT `record_count` > 0 |
| Progress | Non-null BIGINT `processed_count`, `inserted_count`, `updated_count`, `unchanged_count`, `posted_count`, default 0; nonnegative, processed = inserted + updated + unchanged <= record count, posted <= processed |
| Audit | Non-null TIMESTAMPTZ `created_at`, `updated_at` default current timestamp; nullable `completed_at` |
| `coin_order_identity` key | BIGINT owner/account FKs plus VARCHAR(64) lowercase hex `exchange_id_sha256` primary key; nonempty TEXT `exchange_order_id` |
| Order/fund links | Non-null BIGINT `mutual_fund_id` FK and unique `mutual_fund_order_id` FK |
| Snapshot/status | TEXT `source_status`; TEXT[] `source_fields`, exactly 16 non-null values; TIMESTAMPTZ creation/update defaults |

V15 copies source fields in the [documented CSV order](../COIN_BATCH_RUNBOOK.md#source-fields-and-schema),
backfills file counters and rejects gaps that cannot be represented by a sequential
checkpoint. It then drops `latest_row_id`, `coin_import_row`,
`coin_import_file_fund` and `coin_import_period`. Old import workers require these
objects and must stop before an upgrade. `btree_gist` remains installed if created.
Schema constraints and counters alone do not provide current replay/restart behavior.

### Framework and unused tables

| Tables | Authoritative DDL / current use |
|---|---|
| `batch_job_instance`, `batch_job_execution`, `batch_job_execution_params`, `batch_step_execution`, `batch_job_execution_context`, `batch_step_execution_context` | [V2](../../trade-repository/src/main/resources/db/migration/V2__spring_batch_schema.sql); job/step IDs, status/timestamps, counts and serialized execution context; three BIGINT sequences; Coin uses JDBC metadata with PostgreSQL integration coverage; standalone legacy CLI PostgreSQL/restart behavior remains unverified |
| `vector_store` (chat memory retired by V16) | [V4](../../trade-repository/src/main/resources/db/migration/V4__spring_ai_schema.sql); no first-party application consumer; vector dimension/index fresh-install compatibility unresolved |
| `flyway_schema_history` | Framework-owned operational metadata; no application model. Historical snapshot contains version/type/success only, not operator identities |

Primary/unique constraints create their own indexes. Active additional indexes
cover owner/parent lookups (V6), recovery user/expiry (V7), lowercased email (V8),
vector search (V4), candle identity/references (V17–V20), and Coin file paging,
provenance and active order candidates (V21). V9 order and V14 importer indexes
belong to the retired tables.

There is no general fund ISIN/name/folio or valuation-day uniqueness. Transaction
exchange IDs remain nonunique at the database level. Coin enforces active
account/order matching with processor state, stored candidate checks and owner
locks; manual/API creation does not share that complete protocol. SQL defines no
general audit triggers. Legacy trade/ledger UUIDs and external account/order/folio
strings have independent identity semantics.

## Live schema comparison


**Historical R; not refreshed for the current checkout:** read-only catalog queries on **7 October 2026 around 02:24 IST, repeated at 02:46 IST with the synthetic SQL probe** connected to `127.0.0.1:5432`, databases `postgresd` and `postgresp`, schema `public`; PostgreSQL **18.4 (Homebrew)**. Each connection forced `default_transaction_read_only=on`, statement timeout10s, connect timeout3s. Queried information_schema/pg_catalog plus only Flyway version/type/success. No business records, user credentials, balances, counts of private data, or sequence current values were read. The snapshot additionally includes synthetic fast-lane query output from VALUES rows that shadowed the table; it contains no stored trade data. [Raw catalog snapshot](SCHEMA_SNAPSHOT.json) retains exact definitions, nullability, defaults, key/index names, types, extensions and sequences.

| Aspect | Intended V1–V13 | Observed dev | Observed prod |
|---|---|---|---|
| Migration tables | 24 tables /168 columns, plus Flyway-created history when managed | All24 plus history (25/178) | 23 plus history (24/174); vector_store absent |
| Broker ID | BIGINT GENERATED BY DEFAULT AS IDENTITY | bigint with `nextval` of existing broker sequence, not identity | Same as dev |
| V12 uniqueness | UNIQUE broker_name/account_id/owner_user_id | **Absent**, no equivalent unique index | **Absent**, no equivalent unique index |
| Fund metadata/txn precision and metadata/order layout | Final V13 TEXT ISIN; fund folio; txn five TEXT fields; units/NAV21,6; lean order | Present | Present |
| Main owner/parent/same-fund FKs | As described above | Present | Present |
| V8 hint/email rule | Hint pair check and unique LOWER(email) | Present | Present |
| V4 embedding | VECTOR with unspecified dimension plus HNSW cosine | **vector(768)**, index present | Table absent |
| V1 extensions | plpgsql + uuid-ossp + vector | All; vector0.8.6 | Only plpgsql |
| Flyway history | Applied ordered migrations would be recorded | **One successful BASELINE version1 only** | **One successful BASELINE version1 only** |
| Extra indexes | No standalone username/email indexes beyond unique keys | Additional nonunique `idx_users_username`, `idx_users_email` | Same |
| Triggers | None defined | None in public | None in public |

Different PK/FK names in adopted tables are visible in the snapshot; column names/types/nullability otherwise match the composed final business/auth/Batch/chat schema checked here. This is a catalog comparison, not a row-integrity/backfill/operational-privilege audit. Foreign keys do not show whether ownerless rows exist; no data was sampled. Existing dimensioned vector index does not prove fresh V4 works with an undimensioned vector. Extension availability in prod is an observable fresh-install dependency gap even though current application flows do not consume vector/chat tables.

**U:** historical manual migration sequence, required reconciliation approach, actual broker duplicates/unassigned owners, database deployment privileges and fresh V1–V13 path. Those require a separate data/migration task; none was inferred from history or altered here.

## Migration operations

Reconciled on 11 December 2026 at `7e7d079` plus the pending feature. The shared module packages **V1–V21**
under `classpath:db/migration`. [Data model](DATA_MODEL.md)
owns the migration ledger, column dictionary and dated catalog evidence.

### Current startup behavior

Flyway is disabled in REST, batch and MCP application configuration. Hibernate DDL
is `none`; batch/MCP SQL and Batch schema initialization are disabled. REST's
configured baseline version is **1**, not 4. The `flyway-baseline` profile enables
baseline-on-migrate but does not itself enable Flyway or select a different version.

A table's presence does not prove that its migrations ran. The read-only 7 October
snapshot found baseline-1-only histories, missing V12 broker uniqueness and other
schema differences. That snapshot is historical and must be refreshed before
choosing a migration strategy; it does not authorize applying scripts manually.

### Upgrade rules

- Keep applied migrations immutable. Add `V<version>__<description>.sql` for new
  changes; do not rewrite checksums or `flyway_schema_history` to conceal drift.
- Reconcile the actual schema/history and extension availability before enabling
  migration. Test the chosen upgrade against a disposable representative database.
- Resolve data conflicts explicitly, with affected writers stopped where needed;
  migrations must not silently merge owners, funds, folios or financial facts.

| Migration | Important precondition or effect |
|---|---|
| V1–V4 | Extensions, Batch/business and AI tables; fresh full installation remains unverified, including vector dimension/index compatibility |
| V5–V6 | Authentication/ROLE_USER and nullable broker ownership; no automatic ownership backfill |
| V7–V8 | Recovery state and separate profile hint; case-insensitive email duplicates block the V8 unique index |
| V9 | Orders, optional fund metadata and six-place transaction units/NAV; no automatic transaction posting |
| V10 | Moves folio to fund; conflicting distinct folios abort |
| V11 | Moves five metadata fields to linked transactions; unlinked metadata/conflicts abort; no transaction invention |
| V12 | Exact `(broker_name, account_id, owner_user_id)` uniqueness; NULL owners remain distinct; existing duplicates abort |
| V13 | Optional ISIN becomes TEXT; `N/A` allowed; no source normalization |
| V14 | Coin audit/identity/row/period schema, requires `btree_gist`; retained unchanged |
| V15 | Backfills identity snapshots/file counters, rejects noncontiguous progress, drops `coin_import_row`, `coin_import_file_fund`, `coin_import_period` |

V15 leaves `coin_import_file`, `coin_order_identity` and the earlier order table.
Their Java import/order repositories have been removed in the current rewrite.
Stop old import workers before any V15 upgrade; they require the retired tables.
The migration does not drop `btree_gist` or prove the replacement importer works.

See [Coin schema notes](../COIN_BATCH_RUNBOOK.md#source-fields-and-schema) for field mapping and
[Verification](VERIFICATION.md) for which
upgrade checks ran historically versus the current checkpoint. No database change
was performed by this documentation reconciliation.

### V16 table retirement — 2 December 2026

[V16__remove_unused_coin_order_and_chat_tables.sql](../../trade-repository/src/main/resources/db/migration/V16__remove_unused_coin_order_and_chat_tables.sql)
removes empty retired Coin, order and chat-memory tables. The complete 23-table
classification and evidence are in the [dated review](#table-retirement-review--2-december-2026).
V1–V15 remain immutable. V16 requires reconciled history; it does not repair drift
or authorize skipping V15. It locks candidates, refuses nonempty tables and uses
RESTRICT instead of CASCADE. Historical data needs explicit archival/disposition
before deployment. Flyway history, Batch metadata, the mapped `ledger_balances`
table, all active application tables and extensions remain.

### V17 shared Upstox candles — 3 December 2026

[V17__upstox_historical_candles.sql](../../trade-repository/src/main/resources/db/migration/V17__upstox_historical_candles.sql) adds one
shared market-data table with no user or account relationship. It stores the seven
SDK candle array values plus instrument/unit/interval and the latest write time.
The service now saves successful responses through a transactional JDBC upsert,
so V17 must be applied before fetching nonempty responses. It does not enable
Flyway, change V1–V16, or apply itself to a running database. Reconcile actual
history before normal migration; do not skip preceding migrations or repair
checksums to hide drift. See the [schema contract](#shared-upstox-historical-candles--3-december-2026).

### V18 candle identity primary key — 4 December 2026

[V18__upstox_historical_candle_id.sql](../../trade-repository/src/main/resources/db/migration/V18__upstox_historical_candle_id.sql)
adds `candle_id BIGINT GENERATED ALWAYS AS IDENTITY`, populating existing rows, and
replaces the composite primary key with a `candle_id` primary key. The original four
columns remain unique under `uq_upstox_historical_candle_series_time`; existing
JDBC ON CONFLICT updates preserve IDs. Sequence gaps are normal, including after
conflicting inserts or rolled-back transactions. V17 remains unchanged.
This migration has not been applied to an application database.

### V19 nullable fund candle references — 4 December 2026

[V19__mutual_fund_candle_references.sql](../../trade-repository/src/main/resources/db/migration/V19__mutual_fund_candle_references.sql)
adds nullable BIGINT `candle_id` foreign keys and indexes to `mutual_fund_txn` and
`mutual_fund_value`, referencing `upstox_historical_candle(candle_id)`. Requires
V18. Existing rows and inserts that omit the column remain null. Multiple rows
may reference the same candle. Default NO ACTION prevents deleting or changing a
referenced candle key. The migration does not backfill. This was the original single-reference design;
V20 supersedes it with separate SENSEX and Nifty 50 links. Current creation resolves
both exact daily candles; missing enrichment leaves the affected reference NULL.
Candle IDs remain outside the ordinary HTTP CRUD DTOs.
The migration has not been applied to an application database by this task.


### V20 separate benchmark references — 4 December 2026

[V20__separate_benchmark_candle_references.sql](../../trade-repository/src/main/resources/db/migration/V20__separate_benchmark_candle_references.sql)
renames each financial table's candle_id to sensex_candle_id, renames its existing
FK/index, and adds nullable nifty50_candle_id with a separate FK/index. The shared
candle table's primary key remains candle_id. Existing SENSEX links are retained;
existing Nifty 50 links move to the new column. Other linked instruments cause a
guarded failure before changes, requiring explicit reconciliation. V19 is unchanged.

Deploy V20 before the new application and stop older writers that still use
candle_id on financial tables. Application Flyway remains disabled; do not infer
that packaging or starting the application applies V20. The dated verification covers an
isolated V19-to-V20 upgrade on disposable PostgreSQL, not a fresh full installation
or an application database migration. See the [schema contract](#separate-benchmark-references--4-december-2026).

### V21 Coin file history — 11 December 2026

[V21__coin_upload_file_history.sql](../../trade-repository/src/main/resources/db/migration/V21__coin_upload_file_history.sql)
adds one history table, transaction provenance and indexes, then adopts available
old filename metadata as legacy/uncertain reservations. See the complete
[schema contract](#coin-upload-history-schema) and [rollout sequence](../../DEPLOYMENT_ARCHITECTURE.md#coin-file-history-rollout).
No prior migration is rewritten; no source rows or transaction provenance are
reconstructed. The current transaction row mappers require source_upload_id, so
V21 is a prerequisite for ordinary transaction endpoints as well as Coin uploads.
A successful datasource health check does not establish this schema requirement.
