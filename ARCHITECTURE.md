# Application architecture

Batch boundaries updated at `5c2ec5c` plus the module split, 30 November 2026.
Other source descriptions retain their 16 November scope. Runtime/test evidence is kept
separately in [Verification](docs/project-understanding/VERIFICATION.md).

## Module dependencies

```mermaid
flowchart LR
  Model[trade-model] --> Repo[trade-repository]
  Repo --> REST[trade-rest]
  subgraph BatchParent[trade-batch-parent]
    Core[trade-batch-core] --> CLI[trade-batch-cli]
  end
  Repo --> Core
  Repo --> MCP[trade-mcp-server]
  Core --> REST
  UI[trade-ui] -->|same-origin HTTP| REST
  Model -.-> Coverage[trade-coverage]
  Repo -.-> Coverage
  REST -.-> Coverage
  Core -.-> Coverage
  CLI -.-> Coverage
  MCP -.-> Coverage
```

Arrows from Java modules indicate library consumption. `trade-batch-parent` is a
POM-only child of the root, aggregating core and CLI. REST consumes the ordinary
core JAR; Boot Batch startup and executable packaging belong to CLI. The old
classifiers are removed. REST explicitly invokes an isolated Coin job through core;
field mapping and atomic owner-scoped transaction persistence are implemented.
Validation, matching/posting/replay rules and the UI contract remain incomplete.

## Application boundaries

| Area | Current implementation |
|---|---|
| Portfolio REST | Controllers → request-scoped primary owned repositories → bound JDBC SQL |
| Authentication/profile/recovery | Spring Security plus dedicated services and JDBC repositories; BCrypt passwords, session/CSRF, credential-version checks |
| Legacy CSV | `com.trading.kite` runners → Spring Batch readers/processors/writers → JPA trade/ledger repositories |
| Coin | Multipart staging → isolated synchronous `coin-transaction-upload-job` with field mapping and atomic owner-scoped transaction persistence; validation/replay/UI work remains |
| MCP | Separate WebFlux/Spring AI process → raw trade/ledger repositories; no REST owner context |
| UI | React component state and manual navigation; shared `api.js`; custom SVG analytics charts |

[Components](docs/project-understanding/COMPONENTS.md) lists source entry points.
No queue, external broker/NAV integration, admin API, or model inference workflow
is implemented. Declared Ollama/vector/chat dependencies are not application flows.

## Persistence and authorization

Mutual-fund and account/security persistence uses `JdbcTemplate` or
`NamedParameterJdbcTemplate`, explicit SQL and POJOs. Legacy trade/ledger persistence
still uses Spring Data JPA. SQL migrations belong to `trade-repository`.

The authenticated principal fixes the owner for REST broker, fund, transaction and
value repositories. Child access is constrained through broker ownership; client
`ownerUserId` values cannot select a different portfolio. Analytics passes the
principal ID explicitly. Raw trade/ledger tables and MCP queries have no equivalent
user ownership. [Multi-user status](multi-user-support-gap-analysis.md) records gaps.

Registration, profile and recovery use explicit transactional boundaries. Ordinary
portfolio controller validation, mutation and reread are separate operations;
list/count pagination also uses separate queries. There is no general optimistic
locking or request-idempotency mechanism. Legacy batch commits chunks; earlier
chunks can remain after a later failure.

Flyway and Hibernate DDL are disabled by application configuration. V1–V15 define
the intended schema, not the observed state of a deployed database. The retained
7 October catalog snapshot is historical. See [Data model](docs/project-understanding/DATA_MODEL.md).

## Runtime and integration

| Process | Entry point / configuration |
|---|---|
| REST | `com.trading.TradeRestApplication`; dev 6666, prod 8888 |
| Batch CLI JAR | `com.trading.kite.TradeBatchApplication`; selects trade/ledger with `batch.job`, uses JDBC metadata and waits for completion |
| MCP | `com.trading.TradeMcpServerApplication`; matching executable main class, loopback 8081 |
| UI | Vite 7777 in development; production Node static/proxy server 9999 |

REST, MCP and batch CLI import `classpath:db/application.properties` from their
existing `trade-repository` dependency. Profile variants in that same directory
own dev/prod URLs; credentials are external. Each executable keeps only its
runtime-specific settings locally. Spring Boot configures the datasource and
JDBC templates, including MCP after the 7 December refactor; no new module or
dependency edge is introduced. See [configuration details](docs/project-understanding/COMPONENTS.md#shared-database-configuration--7-december-2026).

REST excludes `com.trading.kite` and Coin batch/service/launcher classes from its
component scan. REST resolves the same core library in Maven and IDE launches,
without a dependency on CLI. `RestWorkspaceStartupTest` checks the absence of
CLI/Boot Batch classes and exclusion of job infrastructure from REST startup.
`CoinUploadConfiguration` supplies the explicit launcher; its per-request context
uses the host datasource and owner-bound repositories without registering Batch
infrastructure in the REST root context.

Browser requests use same-origin cookies and fresh CSRF tokens for mutations.
SMTP is used for recovery/reminders. Production topology and startup behavior are
owned by [Deployment architecture](DEPLOYMENT_ARCHITECTURE.md).

## Detailed references

[API and UI](docs/project-understanding/CONTRACTS_AND_UI.md),
[business/calculation workflows](docs/project-understanding/WORKFLOWS.md),
[batch behavior](trade-batch-parent/ARCHITECTURE.md), and
[Coin completion gaps](docs/COIN_BATCH_RUNBOOK.md) provide the detailed contracts.
