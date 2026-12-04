# Backfill historical candle IDs

Run from the repository root with
[`scripts/backfill-candle-ids.sh`](../scripts/backfill-candle-ids.sh). The launcher
compiles the current model/repository code and resolves its Maven runtime classpath.
It runs a standalone Java entry point, not Spring Boot, Flyway or a Batch job.
Java must match the POM's configured version (currently 25); Maven is required.

The target PostgreSQL schema must already contain V17–V19, including
`upstox_historical_candle.candle_id` and the two nullable foreign-key columns.
The script does not apply migrations. It operates across **all owners** in the
selected database/schema and fills **only NULL candle_id values**. Existing links
are preserved, even if they reference another instrument; it is not a repair tool
for existing nonnull links.

## Configuration

Set these environment variables through your normal secret-management mechanism.
Do not put credentials in the command arguments, repository or this document.

| Variable | Purpose |
|---|---|
| `BACKFILL_JDBC_URL` | Explicit PostgreSQL target, e.g. `jdbc:postgresql://localhost:5432/your_database?currentSchema=public` |
| `BACKFILL_DB_USER` | Database user with SELECT/UPDATE on both fund tables and candle SELECT/INSERT/UPDATE/sequence privileges |
| `BACKFILL_DB_PASSWORD` | Database password |
| `UPSTOX_ACCESS_TOKEN` | Valid token; not required for `--dry-run` |
| `UPSTOX_HISTORICAL_INSTRUMENT_KEY` | Optional raw instrument key; defaults to `BSE_INDEX\|SENSEX` |
| `BACKFILL_MAVEN_OFFLINE` | Set to `1` to use only cached Maven dependencies |

Use the **same benchmark instrument as the application**. The standalone script
uses these environment variables; it does not load application profiles or local
`upstox.properties`. There is no default database target.

## Usage

Preview all dates with missing links (database reads only, no Upstox requests):

```bash
scripts/backfill-candle-ids.sh --dry-run
```

Preview a date range, then execute it:

```bash
scripts/backfill-candle-ids.sh --dry-run --from 2020-01-01 --to 2026-12-03
scripts/backfill-candle-ids.sh --from 2020-01-01 --to 2026-12-03
```

Execute for all dates with missing links:

```bash
scripts/backfill-candle-ids.sh
```

Both date limits are optional and inclusive. `--pause-ms 350` is the default
pause between distinct dates; accepted range is 0–60000. The SDK also has connection
and response timeouts. Use `--help` for a summary without building or connecting.

## Matching, failures and retries

- Reads distinct dates from unlinked `mutual_fund_txn.txn_date` and
  `mutual_fund_value.value_as_of_date`. These are local timestamps without time zone.
- Calls the existing Upstox SDK service once per selected date for `days/1` and
  upserts shared OHLC candles. Candles are selected by the exact Asia/Kolkata date,
  configured instrument and daily interval, never a nearby trading day.
- Updates both fund tables for that date in one transaction, checking `candle_id
  IS NULL` again when writing. The original financial values, timestamps and audit
  dates are unchanged. More than one transaction or valuation can share a candle.
- A missing or failed fetch leaves those links NULL and continues. Zero or multiple
  matching candles are unresolved. After a successful empty response, a stored
  exact-date candle can still be used.
- A link-update SQL failure rolls back both tables for that date and stops the run.
  Earlier completed dates and independently committed market candles remain.
- Rerunning selects the remaining NULL links; already linked rows are skipped.
  Rows added during the run can be picked up by a subsequent run. Do not use this
  script to overwrite links created concurrently by the application.

Progress reports counts, without record contents, credentials or provider exception
bodies. Exit codes: **0** completed/preview; **2** some dates unresolved (for example
holidays or API failures); **1** invalid configuration, interruption or fatal error.
A preview confirms candidate dates and required columns, not Upstox availability.

## Verification — 4 December 2026

22 PostgreSQL backfill/candle tests passed using synthetic SDK responses and
disposable databases. Coverage includes inclusive ranges, zero-write previews,
deduplicated fetches, exact India-local matches, preserved links, missing candles,
atomic updates to both tables and resumable retries. The actual shell launcher
was also checked with an invalid argument, which exits before database/API access.
No application database backfill or live Upstox request was performed.
