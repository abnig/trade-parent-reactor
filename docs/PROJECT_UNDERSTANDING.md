# Project understanding

This is the canonical documentation index and current-state handoff. Reconciled
on **11 December 2026** on `fix/coin-folio-identity`, HEAD
`7e7d0796fe195e01b6e8999e05b8b0dec68d48d4`, plus the uncommitted Coin file lifecycle
implementation and documentation changes. No commit or push was performed.
Source descriptions are not claims about a running deployment; dated evidence is
preserved in the verification and learning logs.

## Current state

- Maven modules preserve model → repository → REST/MCP/batch core, with core → CLI
  and REST. React/Vite remains outside the Maven reactor. See architecture below.
- Coin upload is file-only, owned by the authenticated session and atomic per file.
  It matches account/ISIN/folio explicitly, rejects ambiguity and creates genuinely
  missing complete funds from CSV facts. Same-owner completed filenames are blocked.
  The 11 December implementation adds processor duplicate detection, one-table
  uploaded-file history (`coin_upload_file_dtls` with JSONB source outcomes), whole-file
  `CANCELLED_BY_USER` undo and reload with a new generation. It preserves creator-file
  provenance and excludes cancelled postings from financial reads. Imported row edits
  are blocked in favor of file undo/reload. See the
  [Coin lifecycle](COIN_BATCH_RUNBOOK.md#file-history-undo-and-reload) and
  [471-test verification](project-understanding/VERIFICATION.md#coin-file-history-verification).
  V21 is prepared and tested on disposable PostgreSQL; no application database was migrated.
- The packaged MCP main-class blocker is fixed. Earlier disposable dev-profile
  startup/health checks passed; a client MCP handshake remains unverified.
- REST/MCP/CLI import shared dev/prod DB properties from `trade-repository`.
  Credentials are external with no fallback; application Flyway/DDL remain disabled.
- Upstox daily candles are shared across owners. V17–V20 define generated candle
  IDs and nullable SENSEX/Nifty 50 references. Manual/Coin creation resolves exact
  dates; missing enrichment stays null. Backfill needs an explicit target.
- Fund value history supports selectable benchmark OHLC, indexed/actual views and
  cumulative investment. Missing data remains gaps; this is not a cash-flow-adjusted
  benchmark-return calculation.
- Latest feature verification: **9 Maven projects / 471 backend tests**, packaging,
  **138 UI tests** and the UI build passed on 11 December. Maven used the JDK on
  PATH (27.0.1.1), with the POM still targeting Java 25. Documentation reconciliation
  does not rerun those tests; see the dated verification entries for scope and logs.
- Local REST startup required external datasource settings: unresolved `DB_USERNAME`
  had reached PostgreSQL literally. Loading the ignored local environment file
  restored JDBC connectivity and health UP on a temporary port; the existing
  port-6666 instance was left unchanged. See [startup setup](../README.md#database-credentials-for-local-startup).

## Reading map

| Topic | Canonical document |
|---|---|
| Setup, build and local service commands | [README](../README.md) |
| Repository and agent instructions | [AGENTS](../AGENTS.md) |
| Current state, known gaps and this complete index | [Project understanding](#current-state) |
| Module boundaries, backend components, shared config and legacy batch | [Architecture](../ARCHITECTURE.md) |
| macOS installation, service operations and historical candle backfill | [Deployment and operations](../DEPLOYMENT_ARCHITECTURE.md) |
| Coin upload, source fields, identity rules, decisions and regression matrix | [Coin guide](COIN_BATCH_RUNBOOK.md) |
| HTTP routes, payloads and frontend behavior | [Contracts and UI](project-understanding/CONTRACTS_AND_UI.md) |
| Account flows, financial calculations, analytics, access gaps and MCP contracts | [Workflows](project-understanding/WORKFLOWS.md) |
| Schema dictionary, migration ledger, upgrade operations and dated catalog evidence | [Data model](project-understanding/DATA_MODEL.md) |
| Executed checks and their limits | [Verification](project-understanding/VERIFICATION.md) |
| Dated discoveries, decisions and investigation history | [Learning log](project-understanding/LEARNING_LOG.md) |

Each topic has one canonical home. The former component/batch architecture,
deployment installation/backfill, migration README, analytics/access-gap and
separate Coin plan/requirements/schema/template files have been merged into the
guides above; repository links now target those sections.

## Evidence rules

- **C — source:** verified code/configuration at the stated commit.
- **T — tests:** an executed check, not just a test source or a planned command.
- **R — runtime:** an observed process, artifact or database snapshot at that date.
- **I/U — inference or unresolved:** not established by current execution.

The October catalog and verification JSON files under `project-understanding/`
remain historical evidence; they do not establish today's database state. Dated
test results are retained in verification and learning history rather than repeated
as current guarantees in each guide.

## Known gaps and change-impact guide

| Area | Gap / what a future change must verify |
|---|---|
| Coin | Owner/account/folio identity, processor deduplication, file history, undo/reload and active financial filtering implemented and tested. V21 rollout remains explicit; legacy provenance cannot be reconstructed. Strict header/status policy, manual/API creation races and capacity beyond the tested default limit remain open |
| Schema deployment | Reconcile actual schema/Flyway history; October snapshots lacked V12 uniqueness and showed baseline 1 only; no current live check |
| Trade/ledger Batch | CLI selection is isolated and JDBC metadata is tested on H2; per-file deletion can still race; no source deduplication/archive/reject files; PostgreSQL CLI and restart behavior remain unverified |
| MCP | Packaged main class fixed and dev startup/health verified on 7 December. Misspelled `veersion` property and transport-level discovery/global access still need verification |
| UI | No recovery-enrollment screen, broker selector limited to first 100, latest-value overview uses one request per fund; no browser automation |
| Portfolio | No general manual-CRUD duplicate-submission protection or optimistic locking; CANCELLED_BY_USER is excluded from active totals |
| Security | Shared DB configuration requires external credentials; no admin/audit workflow or login throttling; production TLS/cookie/email-origin settings need deployment review |
| Analytics | Benchmark comparisons use saved candles at recorded valuation dates only; no cash-flow-adjusted benchmark comparison or synchronized portfolio advanced-return history; unsupported return metrics remain unavailable |

Before changing schema, check [migration guidance](project-understanding/DATA_MODEL.md#migration-operations).
For REST changes, inspect controllers, DTOs, owned repositories, API helpers and
corresponding H2/PostgreSQL tests. For analytics, inspect SQL and client calculation
helpers together. For batch/MCP, do not launch import runners merely to check wiring.

## Maintaining this handoff

Follow [AGENTS.md](../AGENTS.md). Verify the checkout, read the relevant canonical
guide, update that topic and append a concise dated learning entry when new evidence
or a user decision matters. Keep historical results and schema dates explicit.
Avoid creating another Markdown file for a topic already covered here; extend its
canonical section. Preserve secrets/private records outside these documents.
Documentation changes do not authorize commits, deployments, database operations
or service restarts.
