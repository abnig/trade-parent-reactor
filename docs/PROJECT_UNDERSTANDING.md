# Project understanding

Batch source baseline: **`5c2ec5c97a4fb8c81b98bbd8e732d9c73a763252` plus the
module split, verified before publication**, branch **`feature/coin-batch-zerodha-upload`**, reviewed
**30 November 2026**. Other topic descriptions retain their 16 November scope.
This document is the handoff index; each linked reference owns its topic.
Coin upload implementation: **`feature/batch-testing`**, based on **`ffe4653`**,
verified for publication **30 November 2026**.
File-only upload UI: **`6d2d005` plus UI changes**, reviewed **1 December 2026**.
Coin header skip: **`6d2d005` plus reader/test changes**, reviewed **1 December 2026**.
Coin date/time contract: **`6d2d005` plus mapper/test changes**, reviewed **1 December 2026**.

## Current state

The **7 December 2026 blocker review** at `0120e42` reproduced three P1 issues:
Coin imports duplicate transactions across overlapping exports, ISIN-only matching
can silently select the wrong folio (or reject a valid second account), and the
packaged MCP executable could not start because its configured main class was absent.
See [reproduction evidence and verification limits](project-understanding/VERIFICATION.md#p1-blocker-review--7-december-2026).
The MCP main-class issue was fixed later on 7 December and the rebuilt JAR passed
dev-profile startup and HTTP health against disposable PostgreSQL; see
[fix verification](project-understanding/VERIFICATION.md#mcp-packaged-main-class-fix--7-december-2026).
The Coin identity finding is fixed in the working changes on
`fix/coin-folio-identity`, based on `main` at `f7b2be9`. The approved
[account and folio matching plan](COIN_FUND_IDENTITY_FIX_PLAN.md) is implemented:
owner/account/ISIN/folio matching, ambiguity rejection, plan consistency and
creation of genuinely missing complete identities. PostgreSQL regressions reproduce
both prior failures and pass with the fix; see
[verification and remaining limits](project-understanding/VERIFICATION.md#coin-account-and-folio-identity-fix--7-december-2026).
Transaction-level deduplication remains an open P1. `main` has no new commits.

Later on 7 December, REST, MCP and batch CLI were changed to import shared
profile-aware database properties from `trade-repository`. MCP's manual datasource
and JDBC-template beans were removed. Credentials now have no fallback; module
properties retain runtime-specific settings. See [configuration details](project-understanding/COMPONENTS.md#shared-database-configuration--7-december-2026).
The initial refactor was statically reviewed with builds left to the user. The later
Coin identity implementation's full clean build passed all 450 backend tests,
including shared-DB configuration tests. The earlier packaged startup check still
predates the shared-properties change; no new packaged-service smoke test was run.

The application implements session-authenticated mutual-fund CRUD, profile and
recovery, portfolio/fund analytics, legacy trade/ledger CSV imports, and MCP read
tools. The Coin importer is an unfinished rewrite. As of 30 November, the upload
controller stages files and invokes `coin-transaction-upload-job` in an isolated
context. The field mapper populates all 16 fields; the user confirmed required
`dd/MM/yyyy` trade dates and `hh:mm AM/PM` order times on 1 December. It parses these
strictly with English AM/PM and exact decimals. As of 2 December, missing funds are created from brokerage CSV facts through the
owner-scoped repository; the saved fund ID is attached to each transaction. Existing
funds are reused. Fund creation participates in whole-file rollback. Runtime class-based writer routing runs within one
whole-file transaction; transactions are saved through the owner-scoped JDBC
repository. Real PostgreSQL persistence, rollback and fresh-upload retry are tested.
Owner plus original filename now identifies the job instance: completed filenames
are rejected; failed files retry the same instance with a newly staged path.
The UI now submits only the file, leaves import options/fund matching to the batch
job, and handles the empty 204 completion response. See [Coin status](COIN_BATCH_RUNBOOK.md).
The Coin reader skips one CSV header line before mapping transaction data.
As of 1 December, the processor filters `PROCESSING` records before master lookups
and writes; the tasklet records them in Spring Batch's filter count.

`trade-batch-parent` now aggregates a reusable `trade-batch-core` library and an
executable `trade-batch-cli`. REST consumes core directly; startup does not register
jobs or CLI runners. CLI selects trade or ledger, uses JDBC metadata, waits for
completion and closes its context. See [Batch architecture](../trade-batch-parent/ARCHITECTURE.md).

REST uses four owner-scoped primary repository beans and explicit owner IDs for
analytics. Legacy trade/ledger and MCP data remain global. Orders and Coin audit
tables were retained through V15 after their Java import/order repositories were
removed. The unapplied V16 migration now retires empty unused Coin/order/chat
tables; see the [23-table review](project-understanding/DATA_MODEL.md#table-retirement-review--2-december-2026). Module boundaries are summarized in [Architecture](../ARCHITECTURE.md).

As of 2 December, `trade-repository` also provides an on-demand
[Upstox historical candle service](project-understanding/COMPONENTS.md#upstox-historical-candle-service--2-december-2026),
using the requested SDK 1.30 dependency in `trade-model` and returning
the SDK response directly; no custom candle domain model remains.
As of 4 December, it defaults to Nifty 50 daily candles for yesterday through today in Asia/Kolkata;
callers can also supply an instrument key to each fetch or exact-date lookup.
Raw and URL-encoded inputs both persist the raw key, such as `NSE_INDEX|Nifty 50`;
credentials are external and no automatic fetch is scheduled. As of 3 December,
each successful fetch saves shared candles through JDBC before returning the SDK
response. [V17 candle storage](project-understanding/DATA_MODEL.md#shared-upstox-historical-candles--3-december-2026)
has no user/account relationship; instrument, unit, interval and timestamp identify
each row. V18 (4 December) adds a generated BIGINT `candle_id` primary key and preserves
that natural key as a unique constraint. Repeated fetches refresh those rows atomically. V17 has not been applied
to an application database by this task. V19 adds nullable `candle_id` foreign keys
to mutual-fund transactions and valuations. V20 renames those references to
`sensex_candle_id` and adds `nifty50_candle_id` in both tables. Manual creation
and Coin CSV imports fetch and link both SENSEX and Nifty 50 daily candles for
`txnDate`/`valueAsOfDate`, once per distinct date per CSV file. Each benchmark
has an independent transaction and nullable result; one failure does not erase
the other link. V20 is required before running the updated application. Existing rows can be linked explicitly
with the [historical candle backfill script](CANDLE_BACKFILL_RUNBOOK.md); it has not
been run against an application database.

As of 4 December, the individual-fund value-history chart also compares linked
SENSEX or NIFTY50 Open/High/Low/Close prices. It defaults to SENSEX Close, indexed
to 100 at the first shared positive observation in the selected range. Indexed
mode also plots cumulative net investment against its own positive balance on
that same starting date. Actual values use separate rupee/benchmark-point axes
and retain net investment.
This is relative total-value change, not cash-flow-adjusted performance; missing
candles remain gaps. See the [history contract](project-understanding/CONTRACTS_AND_UI.md#value-history-benchmark-comparison--4-december-2026).
Source and test compilation passed; feature tests have not been executed at the
user's request. No database/schema change is introduced by the chart.

The 4 December source review replaced all 311 Java inferred local declarations
with explicit types across 48 application/test files. Source scans found no
remaining `var` keyword in Java or JavaScript sources. All nine Maven projects
compiled, including test sources; test execution remains with the user. See
[review and verification](project-understanding/VERIFICATION.md#explicit-java-types-and-source-review--4-december-2026).

## Reading map

| Topic | Canonical reference |
|---|---|
| Setup, build and local run | [README](../README.md) |
| Dependencies and runtime boundaries | [Architecture](../ARCHITECTURE.md) |
| Backend classes and responsibilities | [Components](project-understanding/COMPONENTS.md) |
| HTTP routes, payloads and UI integration | [Contracts and UI](project-understanding/CONTRACTS_AND_UI.md) |
| Auth, recovery, financial calculations and MCP | [Workflows](project-understanding/WORKFLOWS.md) |
| Migration ledger, column dictionary and historical catalog | [Data model](project-understanding/DATA_MODEL.md) |
| Legacy CSV inputs, configuration and execution | [Batch architecture](../trade-batch-parent/ARCHITECTURE.md) |
| Coin scaffolding and remaining decisions | [Coin status](COIN_BATCH_RUNBOOK.md), [requirements](COIN_ORDER_HISTORY_BATCH_REQUIREMENTS.md) |
| Production process layout and installation | [Deployment](../DEPLOYMENT_ARCHITECTURE.md) |
| Executed checks and limits | [Verification](project-understanding/VERIFICATION.md) |
| Decisions and investigation history | [Learning log](project-understanding/LEARNING_LOG.md) |

## Evidence rules

- **C — source:** verified from code/configuration at the stated commit.
- **T — tests:** executed checks, with date and scope; test presence alone is not a pass.
- **R — runtime:** an observed process, artifact or database snapshot at a stated date.
- **I — inference / U — unresolved:** consequences not reproduced or questions still open.

Current descriptions are C unless stated otherwise. The original 6–7 October
investigation used `70b9f2c`; its [catalog snapshot](project-understanding/SCHEMA_SNAPSHOT.json)
and [test evidence](project-understanding/VERIFICATION_RESULTS.json) retain that
date. They do not establish the current deployed schema or service behavior.
The 16 November pre-publication result remains historical. Current module-split
checks and their limits are recorded in [Verification](project-understanding/VERIFICATION.md).

## Known gaps and change-impact guide

| Area | Gap / what a future change must verify |
|---|---|
| Coin | Wrong-folio/second-account matching fixed with ambiguity rejection; transaction duplication remains P1. Cross-process fund creation uniqueness, legacy reconciliation, header validation and posting/lifecycle policy remain incomplete |
| Schema deployment | Reconcile actual schema/Flyway history; October snapshots lacked V12 uniqueness and showed baseline 1 only; no current live check |
| Batch | CLI selection is isolated and JDBC metadata is tested on H2; per-file deletion can still race; no source deduplication/archive/reject files; PostgreSQL CLI and restart behavior remain unverified |
| MCP | Packaged main class fixed and dev startup/health verified on 7 December. Misspelled `veersion` property and transport-level discovery/global access still need verification |
| UI | No recovery-enrollment screen, broker selector limited to first 100, latest-value overview uses one request per fund; no browser automation |
| Portfolio | No duplicate-submission protection, optimistic locking or common CRUD transaction; status text never excludes transactions from totals |
| Security | Shared DB configuration requires external credentials; no admin/audit workflow or login throttling; production TLS/cookie/email-origin settings need deployment review |
| Analytics | Benchmark comparisons use saved candles at recorded valuation dates only; no cash-flow-adjusted benchmark comparison or synchronized portfolio advanced-return history; unsupported return metrics remain unavailable |

Before changing schema, check [migration guidance](../trade-repository/src/main/resources/db/migration/README.md).
For REST changes, inspect controllers, DTOs, owned repositories, API helpers and
corresponding H2/PostgreSQL tests. For analytics, inspect SQL and client calculation
helpers together. For batch/MCP, do not launch import runners merely to check wiring.

## Maintaining this handoff

Follow [AGENTS.md](../AGENTS.md): verify checkout and source assumptions, correct the
canonical topic document, and add one concise dated learning entry for material
new evidence. Keep historical test/schema dates explicit. Never retain secrets or
private records, and do not infer permission for deployments or database changes.
