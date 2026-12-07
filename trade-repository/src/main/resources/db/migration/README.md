# Flyway migrations

Source baseline: `719606a`, 16 November 2026, with dated additions below. This shared module packages **V1–V20**
under `classpath:db/migration`. [Data model](../../../../../../docs/project-understanding/DATA_MODEL.md)
owns the migration ledger, column dictionary and dated catalog evidence.

## Current startup behavior

Flyway is disabled in REST, batch and MCP application configuration. Hibernate DDL
is `none`; batch/MCP SQL and Batch schema initialization are disabled. REST's
configured baseline version is **1**, not 4. The `flyway-baseline` profile enables
baseline-on-migrate but does not itself enable Flyway or select a different version.

A table's presence does not prove that its migrations ran. The read-only 7 October
snapshot found baseline-1-only histories, missing V12 broker uniqueness and other
schema differences. That snapshot is historical and must be refreshed before
choosing a migration strategy; it does not authorize applying scripts manually.

## Upgrade rules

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

See [Coin schema notes](../../../../../../coin-order-schema.md) for field mapping and
[Verification](../../../../../../docs/project-understanding/VERIFICATION.md) for which
upgrade checks ran historically versus the current checkpoint. No database change
was performed by this documentation reconciliation.

## V16 table retirement — 2 December 2026

[V16__remove_unused_coin_order_and_chat_tables.sql](V16__remove_unused_coin_order_and_chat_tables.sql)
removes empty retired Coin, order and chat-memory tables. The complete 23-table
classification and evidence are in the [dated review](../../../../../../docs/project-understanding/DATA_MODEL.md#table-retirement-review--2-december-2026).
V1–V15 remain immutable. V16 requires reconciled history; it does not repair drift
or authorize skipping V15. It locks candidates, refuses nonempty tables and uses
RESTRICT instead of CASCADE. Historical data needs explicit archival/disposition
before deployment. Flyway history, Batch metadata, the mapped `ledger_balances`
table, all active application tables and extensions remain.

## V17 shared Upstox candles — 3 December 2026

[V17__upstox_historical_candles.sql](V17__upstox_historical_candles.sql) adds one
shared market-data table with no user or account relationship. It stores the seven
SDK candle array values plus instrument/unit/interval and the latest write time.
The service now saves successful responses through a transactional JDBC upsert,
so V17 must be applied before fetching nonempty responses. It does not enable
Flyway, change V1–V16, or apply itself to a running database. Reconcile actual
history before normal migration; do not skip preceding migrations or repair
checksums to hide drift. See the [schema contract](../../../../../../docs/project-understanding/DATA_MODEL.md#shared-upstox-historical-candles--3-december-2026).

## V18 candle identity primary key — 4 December 2026

[V18__upstox_historical_candle_id.sql](V18__upstox_historical_candle_id.sql)
adds `candle_id BIGINT GENERATED ALWAYS AS IDENTITY`, populating existing rows, and
replaces the composite primary key with a `candle_id` primary key. The original four
columns remain unique under `uq_upstox_historical_candle_series_time`; existing
JDBC ON CONFLICT updates preserve IDs. Sequence gaps are normal, including after
conflicting inserts or rolled-back transactions. V17 remains unchanged.
This migration has not been applied to an application database.

## V19 nullable fund candle references — 4 December 2026

[V19__mutual_fund_candle_references.sql](V19__mutual_fund_candle_references.sql)
adds nullable BIGINT `candle_id` foreign keys and indexes to `mutual_fund_txn` and
`mutual_fund_value`, referencing `upstox_historical_candle(candle_id)`. Requires
V18. Existing rows and inserts that omit the column remain null. Multiple rows
may reference the same candle. Default NO ACTION prevents deleting or changing a
referenced candle key. The migration does not backfill. Application creation now resolves the configured
benchmark's exact daily candle and maps the nullable key through JDBC; HTTP DTOs
remain unchanged. Missing candles and enrichment failures leave NULL.
The migration has not been applied to an application database by this task.


## V20 separate benchmark references — 4 December 2026

[V20__separate_benchmark_candle_references.sql](V20__separate_benchmark_candle_references.sql)
renames each financial table's candle_id to sensex_candle_id, renames its existing
FK/index, and adds nullable nifty50_candle_id with a separate FK/index. The shared
candle table's primary key remains candle_id. Existing SENSEX links are retained;
existing Nifty 50 links move to the new column. Other linked instruments cause a
guarded failure before changes, requiring explicit reconciliation. V19 is unchanged.

Deploy V20 before the new application and stop older writers that still use
candle_id on financial tables. Application Flyway remains disabled; do not infer
that packaging or starting the application applies V20. This task tests an
isolated V19-to-V20 upgrade on disposable PostgreSQL, not a fresh full installation
or an application database migration. See the [schema contract](../../../../../../docs/project-understanding/DATA_MODEL.md#separate-benchmark-references--4-december-2026).
