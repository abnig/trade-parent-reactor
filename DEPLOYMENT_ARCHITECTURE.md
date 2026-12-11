# Deployment and operational runbooks

Read [deployment topology](#deployment-topology), [macOS installation](#macos-installation)
and [historical candle backfill](#historical-candle-backfill). These are operator
instructions; consolidating this guide does not perform their commands.

## Deployment topology

Templates originate at `719606a`, 16 November 2026; current prerequisites were
reconciled on 11 December at `7e7d079` plus the uncommitted Coin feature. These are
repository templates, not a
claim that services are installed or running. [Installation steps](#macos-installation)
are included below after the topology summary.

```mermaid
flowchart LR
  Browser[Browser 127.0.0.1:9999] --> UI[Node static server and API proxy]
  UI --> Assets[Vite dist]
  UI -->|/api| REST[REST 127.0.0.1:8888]
  UI -. startup health check .-> REST
  REST --> DB[(postgresp / public)]
  REST --> SMTP[Configured SMTP]
```

Two per-user LaunchAgents use `RunAtLoad` and `KeepAlive`. REST runs the executable
JAR under Java 25; UI runs [serve-production.mjs](trade-ui/scripts/serve-production.mjs)
under Node. The plist templates use absolute paths for the original developer's
home and must be adapted on another machine.

The UI waits for successful `/actuator/health` **before initially binding**. Once
listening, it does not close/reapply the startup gate when REST restarts; upstream
failures return 502. API responses and cookies are proxied unchanged. Use one
consistent browser origin; localhost and 127.0.0.1 have different cookie origins.
The reset-mail validator accepts HTTP localhost or HTTPS, so align reset links
with the chosen deployment origin and transport.

REST's template sets `SPRING_PROFILES_ACTIVE=prod`, `SERVER_ADDRESS=127.0.0.1` and
`SERVER_PORT=8888`; base application configuration alone does not enforce loopback.
The UI binds loopback on 9999. Templates provide no TLS termination. REST restart
loses in-memory sessions.

Credentials belong in an external mode-600 environment file, never in plists or
Git. The launcher sources it but does not enforce its permissions. Flyway and
Hibernate DDL remain disabled; reconcile migration history before deployment.

The historical deployment archive was generated output, not a checked-in packaging
workflow. Build and copy artifacts using [the deployment guide](#macos-installation).
Coin upload, duplicate detection and file undo/history are implemented and tested;
application schema rollout and deployment remain separate operational steps.
Dated syntax/build/proxy checks are in [Verification](docs/project-understanding/VERIFICATION.md).

## macOS installation

Templates run REST and UI as separate LaunchAgents on loopback 8888/9999. See
[topology and limitations](DEPLOYMENT_ARCHITECTURE.md). These steps describe
operator actions; documentation review does not install or restart services.

### Prepare artifacts and configuration

Build from the repository root using [README](README.md#build-and-test).
Review the database/migration prerequisites, including [V21 rollout](#coin-file-history-rollout), before
replacing a running deployment. Copy the resulting files into this layout:

```text
~/Applications/trading/
  deploy/macos/launch-trade-rest.sh
  deploy/macos/launch-trade-ui.sh
  trade-rest/trade-rest-0.0.1-SNAPSHOT.jar
  trade-ui/dist/
  trade-ui/serve-production.mjs
```

Sources are the REST JAR under `trade-rest/target`, UI `trade-ui/dist`,
`trade-ui/scripts/serve-production.mjs`, and the two launchers under `deploy/macos/`.
There is no maintained prebuilt deployment archive in Git.

```bash
mkdir -p ~/Library/Logs/trading ~/Library/LaunchAgents
mkdir -p ~/Library/Application\ Support/trading
chmod 700 ~/Applications/trading/deploy/macos/launch-trade-rest.sh \
  ~/Applications/trading/deploy/macos/launch-trade-ui.sh
```

Create `~/Library/Application Support/trading/trade-rest.env` with externally
supplied `DB_USERNAME`, `DB_PASSWORD` and any required SMTP/recovery settings.
Use a shell-compatible file; the REST launcher sources it. Do not put secrets in
source control or plist files.

```bash
chmod 600 ~/Library/Application\ Support/trading/trade-rest.env
```

This file is sourced by the LaunchAgent wrapper only. A direct Maven or Java
command does not load it automatically. See the [local startup instructions](README.md#database-credentials-for-local-startup)
for environment loading and the unresolved `DB_USERNAME` error.

Adapt absolute home paths in both plist templates, then copy them into
`~/Library/LaunchAgents`. Confirm Java 25 and Node are available to the launcher
scripts. Plists define the production profile, ports, artifact paths and proxy.

The REST launcher explicitly uses `/usr/libexec/java_home -v 25`. The developer's
interactive `~/.zshrc` now selects JDK 27, but that does not change this LaunchAgent
script. Install the launcher's required JDK or separately update/review the deployment
configuration before using these templates; this consolidation changes no launchers.

### Start, check and update

```bash
launchctl bootstrap gui/$(id -u) ~/Library/LaunchAgents/com.trading.trade-rest.plist
launchctl bootstrap gui/$(id -u) ~/Library/LaunchAgents/com.trading.trade-ui.plist
```

The UI waits for REST health before first binding. Open `http://127.0.0.1:9999`
using the configured origin, and inspect `~/Library/Logs/trading` for failures.
Check login/CSRF and the intended portfolio flows, not only process existence.

For an update, stop UI then REST, replace artifacts, and bootstrap REST then UI:

```bash
launchctl bootout gui/$(id -u)/com.trading.trade-ui
launchctl bootout gui/$(id -u)/com.trading.trade-rest
```

Do not infer that restarting applies migrations: Flyway is disabled. Migration
reconciliation and any approved data changes are separate from artifact replacement.

## Coin file history rollout

The current application requires V21 before it accesses transactions or file history.
Stop older Coin writers, reconcile actual schema and Flyway history, review legacy
Batch reservations and any existing use of `CANCELLED_BY_USER`, then apply the
migration explicitly before starting updated artifacts. Do not rewrite applied
V1–V20 migrations. Automatic Flyway/DDL initialization remains disabled.

V21 adds `coin_upload_file_dtls` and transaction `source_upload_id`. It preserves
available legacy filename reservations without inventing transaction links or source
history. Legacy/uncertain files require reconciliation and cannot be undone through
the new UI. See the authoritative [schema and upgrade contract](docs/project-understanding/DATA_MODEL.md#coin-upload-history-schema)
and [file states](docs/COIN_BATCH_RUNBOOK.md#file-states-and-recovery-boundary).
Migration tests use disposable PostgreSQL; this work did not migrate an application
database. Startup health alone does not verify the V21 schema or business endpoints.

## Historical candle backfill

Run from the repository root with
[`scripts/backfill-candle-ids.sh`](scripts/backfill-candle-ids.sh). The launcher
compiles the current model/repository code and resolves its Maven runtime classpath.
It runs a standalone Java entry point, not Spring Boot, Flyway or a Batch job.
Java must match the POM's configured version (currently 25); Maven is required.

The target PostgreSQL schema must already contain V17–V20, including
`upstox_historical_candle.candle_id` and sensex_candle_id/nifty50_candle_id on both financial tables.
The script does not apply migrations. It operates across **all owners** in the
selected database/schema and fills **only NULL sensex_candle_id/nifty50_candle_id values**. Each existing
nonnull reference is preserved while the other can be filled; this is not a
repair tool for existing nonnull links.

### Configuration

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

### Usage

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

### Matching, failures and retries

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

### Historical single-reference verification — 4 December 2026

22 PostgreSQL backfill/candle tests passed using synthetic SDK responses and
disposable databases. Coverage includes inclusive ranges, zero-write previews,
deduplicated fetches, exact India-local matches, preserved links, missing candles,
atomic updates to both tables and resumable retries. The actual shell launcher
was also checked with an invalid argument, which exits before database/API access.
No application database backfill or live Upstox request was performed.

Current dual-reference checks are recorded in [verification](docs/project-understanding/VERIFICATION.md#dual-benchmark-references--4-december-2026).
