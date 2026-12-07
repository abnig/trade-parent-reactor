# Backfill historical candle IDs

Run from the repository root with
[`scripts/backfill-candle-ids.sh`](../scripts/backfill-candle-ids.sh). The launcher
compiles the current model/repository code and resolves its Maven runtime classpath.
It runs a standalone Java entry point, not Spring Boot, Flyway or a Batch job.
Java must match the POM's configured version (currently 25); Maven is required.

The target PostgreSQL schema must already contain V17–V20, including
`upstox_historical_candle.candle_id` and sensex_candle_id/nifty50_candle_id on both financial tables.
The script does not apply migrations. It operates across **all owners** in the
selected database/schema and fills **only NULL sensex_candle_id/nifty50_candle_id values**. Each existing
nonnull reference is preserved while the other can be filled; this is not a
repair tool for existing nonnull links.

## Configuration

Set these environment variables through your normal secret-management mechanism.
Do not put credentials in the command arguments, repository or this document.

| Variable | Purpose |
|---|---|
| `BACKFILL_JDBC_URL` | Explicit PostgreSQL target, e.g. `jdbc:postgresql://localhost:5432/your_database?currentSchema=public` |
| `BACKFILL_DB_USER` | Database user with SELECT/UPDATE on both fund tables and candle SELECT/INSERT/UPDATE/sequence privileges |
| `BACKFILL_DB_PASSWORD` | Database password |
| `UPSTOX_ACCESS_TOKEN` | Valid token; not required for `--dry-run` |
| `BACKFILL_MAVEN_OFFLINE` | Set to `1` to use only cached Maven dependencies |

The script always fetches **both `BSE_INDEX|SENSEX` and `NSE_INDEX|Nifty 50`**,
as manual and CSV creation now do. `UPSTOX_HISTORICAL_INSTRUMENT_KEY` no longer
selects a single benchmark for this tool. It uses the credential variables above; it does not load application profiles or local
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

- Reads distinct dates with either benchmark reference missing from `mutual_fund_txn.txn_date` and
  `mutual_fund_value.value_as_of_date`. These are local timestamps without time zone.
- Calls the existing Upstox SDK service once per benchmark per selected date for
  `days/1` and upserts shared OHLC candles in independent transactions. Candles are selected by the exact Asia/Kolkata date,
  explicit benchmark instrument and daily interval, never a nearby trading day.
- Updates both fund tables for that date in one transaction, filling each NULL
  reference independently and preserving existing nonnull references. The original financial values, timestamps and audit
  dates are unchanged. More than one transaction or valuation can share a candle.
- A missing or failed benchmark fetch leaves only that reference NULL and continues
  fetching the other benchmark. Zero or multiple
  matching candles are unresolved. After a successful empty response, a stored
  exact-date candle can still be used.
- A link-update SQL failure rolls back both tables for that date and stops the run.
  Earlier completed dates and independently committed market candles remain.
- Rerunning selects dates with either reference still NULL; fully linked rows are skipped.
  Rows added during the run can be picked up by a subsequent run. Do not use this
  script to overwrite links created concurrently by the application.

Progress reports counts, without record contents, credentials or provider exception
bodies. Exit codes: **0** completed/preview; **2** some dates still have either benchmark reference missing (for example
holidays or API failures); **1** invalid configuration, interruption or fatal error.
A preview confirms candidate dates and required columns, not Upstox availability.

## Historical single-reference verification — 4 December 2026

22 PostgreSQL backfill/candle tests passed using synthetic SDK responses and
disposable databases. Coverage includes inclusive ranges, zero-write previews,
deduplicated fetches, exact India-local matches, preserved links, missing candles,
atomic updates to both tables and resumable retries. The actual shell launcher
was also checked with an invalid argument, which exits before database/API access.
No application database backfill or live Upstox request was performed.

Current dual-reference checks are recorded in [verification](project-understanding/VERIFICATION.md#dual-benchmark-references--4-december-2026).
