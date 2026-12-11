# Trade Parent Reactor

A Java/Spring application for mutual-fund portfolio management, trade/ledger CSV
imports and MCP read tools, with an independent React UI.

The Coin importer persists transactions atomically, resolves owner/account/ISIN/
folio identity and creates genuinely missing funds from CSV facts. Transaction
deduplication, uploaded-file history and whole-file undo/reload are implemented;
V21 rollout remains explicit. Read the [Coin guide](docs/COIN_BATCH_RUNBOOK.md)
before importing. [Project understanding](docs/PROJECT_UNDERSTANDING.md) is the
single reading map for current status, detailed guides and dated evidence.

## Modules

| Module | Purpose |
|---|---|
| `trade-model` | Portfolio/account POJOs, result types and legacy JPA trade/ledger entities |
| `trade-repository` | JDBC portfolio/security repositories, JPA trade/ledger repositories, V1–V21 migrations |
| `trade-rest` | Session authentication, registration/recovery/profile, owned portfolio CRUD, analytics and Coin file history/undo |
| `trade-batch-parent` | Maven parent/aggregator for the two batch children |
| `trade-batch-core` | Reusable legacy jobs and atomic Coin transaction import; consumed by REST and CLI |
| `trade-batch-cli` | Executable Boot application; selects trade or ledger and waits for completion |
| `trade-mcp-server` | Four read tools and one symbol resource over raw trade/ledger data |
| `trade-coverage` | Aggregate JaCoCo reporting; no runtime service |
| `trade-ui` | React + Vite browser application; outside the Maven reactor |

See [architecture](ARCHITECTURE.md) for dependencies and persistence boundaries.

## Build and test

The POM targets Java 25. Use the JDK on PATH; the 11 December verification used
JDK 27.0.1.1 without changing that target or overriding JAVA_HOME. Check
`java -version` and `mvn -version`. Use Maven and a Node version supported by
[the frontend lockfile](trade-ui/package-lock.json). Docker must be running for
PostgreSQL integration tests; they use disposable Testcontainers databases.

```bash
mvn verify -Pdev
npm --prefix trade-ui ci
npm --prefix trade-ui test
npm --prefix trade-ui run build
```

Use `mvn -o verify -Pdev` only when dependencies are already cached. For a focused
backend check, use `mvn -pl trade-rest -am test`. For clean tests, coverage and HTML
test reports together, run `scripts/verify-with-reports.sh -Pdev`.

For Eclipse/m2e, re-import the root Maven reactor to discover `trade-batch-parent`,
`trade-batch-core` and `trade-batch-cli`; the retired `trade-batch` IDE project metadata
is no longer part of the source layout.

Reports are generated under module `target/surefire-reports`, `target/site/jacoco`
and `trade-coverage/target/site/jacoco-aggregate`. Never commit `target`,
`node_modules`, `dist` or credential files. [Verification](docs/project-understanding/VERIFICATION.md)
records dated results and their limits.

## Local REST and UI

The `dev` profile defaults to REST port **6666** and database `postgresd/public`;
Vite uses **7777** and proxies `/api` to REST. Supply `DB_USERNAME` and `DB_PASSWORD`
externally, or override `SPRING_DATASOURCE_*`. Do not rely on committed credential
fallbacks. Flyway and Hibernate schema creation are disabled: reconcile the schema
and migration history using the [migration guide](docs/project-understanding/DATA_MODEL.md#migration-operations)
before starting against a database.
The current application requires V21, including `mutual_fund_txn.source_upload_id`,
even for ordinary transaction reads. Health UP verifies connectivity, not schema readiness.

REST, MCP and the batch CLI import the same database configuration from
[`trade-repository/src/main/resources/db/application.properties`](trade-repository/src/main/resources/db/application.properties).
Its `application-dev.properties` and `application-prod.properties` select
`postgresd` and `postgresp` respectively; no explicit profile defaults to `dev`.
Credentials have no built-in fallback: provide `DB_USERNAME`/`DB_PASSWORD` or
the standard `SPRING_DATASOURCE_*` overrides. Module-local properties retain
their own server, mail, MCP or batch settings. Use a **clean** Maven build after
removing profile resources so stale copies cannot remain in `target`.

### Database credentials for local startup

If PostgreSQL reports `role "${DB_USERNAME}" does not exist`, the environment
placeholder reached the driver unresolved. `-Pdev` selects the profile; it does
not supply credentials or automatically source a shell environment file. A
Tomcat "Started" message alone does not establish database health.

Keep local settings in an ignored, mode-600 `.env.dev` at the repository root,
using shell-compatible exports for `SPRING_DATASOURCE_USERNAME` and
`SPRING_DATASOURCE_PASSWORD` (or `DB_USERNAME` and `DB_PASSWORD`). Populate them
privately with the existing database login; never commit the file. An empty
password is appropriate only when that local PostgreSQL login has been verified
to accept it. It is not an application default or a production recommendation.

After stopping the previous REST process, run from the repository root:

```bash
source .env.dev
mvn -f trade-rest/pom.xml -Pdev spring-boot:run
```

In another terminal, `curl -fsS http://localhost:6666/actuator/health` should
report `UP`. The [11 December startup check](docs/project-understanding/VERIFICATION.md#local-rest-startup-credentials)
verified the local login and JDBC health on a temporary port.

Single-module Maven runs use installed sibling artifacts. After changing model,
repository or batch core, first refresh them with
`mvn -o -Pdev -pl trade-rest -am install -DskipTests` (omit `-o` if dependencies
are not cached), or run the JAR produced by a reactor package/verify build.

### Start the built application and UI

After building, run in separate terminals:

```bash
java -jar trade-rest/target/trade-rest-0.0.1-SNAPSHOT.jar --spring.profiles.active=dev
npm --prefix trade-ui run dev
```

Open `http://localhost:7777`. Register/login to manage brokers, funds, transactions,
valuations and analytics. Recovery email additionally needs SMTP configuration,
`PASSWORD_RESET_FROM` and `PASSWORD_RESET_URL`; the profile hint is separate from
the three recovery answers. See [workflows](docs/project-understanding/WORKFLOWS.md).

`/actuator/health` is public. Portfolio routes require a session, and unsafe
requests require CSRF. [API contracts](docs/project-understanding/CONTRACTS_AND_UI.md)
describe routes, dates, pagination and UI behavior.

## Other runtimes

- [Legacy batch](ARCHITECTURE.md#batch-processing): custom startup runners execute CSV
  imports even with `spring.batch.job.enabled=false`. Build with
  `mvn -pl :trade-batch-cli -am package`; the guide includes `java -jar` commands
  for `--batch.job=trade` and `--batch.job=ledger`. Review inputs and deletion flags.
- [MCP](docs/project-understanding/WORKFLOWS.md#mcp-contracts-and-independent-runtime):
  configured on loopback port 8081. After building, start with
  `java -jar trade-mcp-server/target/trade-mcp-server-0.0.1-SNAPSHOT.jar --spring.profiles.active=dev`.
  Packaged startup and health were verified against disposable PostgreSQL on
  7 December 2026; see [verification](docs/project-understanding/VERIFICATION.md#mcp-packaged-main-class-fix--7-december-2026).
- [macOS deployment](DEPLOYMENT_ARCHITECTURE.md): separate REST/UI LaunchAgents,
  production ports 8888/9999, external credentials and a startup health gate.

## Documentation map

Use [Project understanding](docs/PROJECT_UNDERSTANDING.md#reading-map) for the complete
11-document reading map, current blockers and maintenance rules. It links to
architecture, operations, Coin, schema, API/UI, workflows, verification and learning
history. [AGENTS.md](AGENTS.md) remains the repository instruction entry point.
