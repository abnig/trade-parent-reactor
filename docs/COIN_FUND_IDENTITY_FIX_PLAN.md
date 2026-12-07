# Plan: fix Coin account and folio matching

- **Status:** Approved by the user's implementation request on 7 December 2026; implemented on `fix/coin-folio-identity`.
- **Date:** 7 December 2026.
- **Inspected checkout:** `main`, `f7b2be91be3d2d3ace426b5e075359f6380c6e4a`, initially clean.
- **Scope:** P1 finding 2, incorrect fund/folio selection during Coin imports.

## 1. Outcome

A Coin row must link to the fund belonging to the authenticated owner, the
matched broker account, the source ISIN and the source folio. If the account or
fund cannot be identified unambiguously, fail the file and roll back its financial
writes. When that complete identity is genuinely new, create the fund from the
brokerage facts, preserving the existing user-approved creation behavior.

This plan does not implement transaction deduplication using `exchange_order_id`
(P1 finding 1), change the CSV format, change MCP/UI contracts, or repair historical
transactions automatically. A fund identity and a transaction identity are separate.

## 2. Verified cause and evidence

The source at the planning baseline had both selection problems (replaced by the implementation below):

- [CoinRecordProcessor.process](../trade-batch-parent/trade-batch-core/src/main/java/com/trading/coin/batch/processor/CoinRecordProcessor.java)
  uses `findFirst()` among owner accounts matching `client_id`. More than one
  account can match: [V12](../trade-repository/src/main/resources/db/migration/V12__unique_broker_account_per_owner.sql)
  makes `(broker_name, account_id, owner_user_id)` unique, not owner/client ID alone.
- The processor then calls `funds.findByIsin(...)`.
  [OwnedFundRepository.findByIsin](../trade-repository/src/main/java/com/trading/repository/impl/OwnedFundRepository.java)
  searches all the owner's accounts and returns the lowest fund ID with `LIMIT 1`.
  It does not compare the CSV folio. The later account guard prevents use of a
  different account but can reject a valid import when the correct fund also exists.
- [CoinTransactionUploadJobService.runFile](../trade-batch-parent/trade-batch-core/src/main/java/com/trading/coin/service/CoinTransactionUploadJobService.java)
  already supplies owner-bound repositories. Preserve that isolation; the missing
  restrictions are account and folio matching within the owner's records.

The earlier [7 December review](project-understanding/VERIFICATION.md#p1-blocker-review--7-december-2026)
reproduced wrong-folio persistence and valid-second-account rejection on disposable
PostgreSQL at `0120e42`. This planning task rechecked the source at `f7b2be9`; it
did not rerun those reproductions or inspect an application database.

## 3. Approved matching rules

The user approved these rules by requesting implementation of this plan.

### Account selection

Use the authenticated/job owner, then compare the CSV `client_id` to owned
accounts' `account_id`:

| Number of matches | Action |
|---|---|
| 0 | Fail with an account-not-found error; do not create an account. |
| 1 | Use that account's database ID for all fund lookups and creation. |
| More than 1 | Fail with an ambiguous-account error. Do not select the first or guess from a broker-name label. |

The CSV has no broker-name field. Supporting automatic selection among multiple
brokers sharing a client ID would need a separately agreed broker-identification rule.

### Fund selection

The approved fund identity is:

```text
owner enforced through broker account
    + broker_account_id
    + isin
    + folio_number
```

Treat IDs as strings. Preserve leading zeros, punctuation and case. Do not use
scheme name, transaction date, amount or `exchange_order_id` to choose a fund.

| Situation within the matched account and ISIN | Action |
|---|---|
| Exactly one fund has the source folio | Reuse its persistent ID, after checking plan consistency. |
| Two or more funds have the source folio | Fail as ambiguous; never choose lowest/latest ID or use plan to hide duplicate identities. |
| No exact folio match; existing candidates have different known folios | Create a new fund for the source folio from the CSV facts. |
| No candidate exists in this account | Create a new fund here, even if another account/owner holds the same ISIN. |
| No exact match; an existing same-account/ISIN candidate has an unknown folio | Fail for reconciliation rather than guess or create a possible duplicate of that incomplete record. |

A single complete exact match can be reused even if a separate incomplete record
exists; no automatic metadata merge or reassignment is performed.

**Plan consistency:** `plan` is a consistency check, not an alternative identity.
If both CSV and matched fund contain a nonblank plan and they differ, fail the
file. If either plan is missing, retain the uniquely matched fund without modifying
its metadata. Different display/scheme names alone do not change the match.

**Incomplete source identifiers:** After the existing `PROCESSING` filter, require
usable `client_id`, ISIN and folio. Reject null/blank
identifiers, the known placeholder `N/A`, and padded identifiers requiring cleanup.
Do not convert numbers, strip leading zeros, silently normalize values or fall
back to ISIN-only matching. Keep the general database schema permissive for legacy
and manual records; this is Coin validation, not a global schema restriction.
[V13](../trade-repository/src/main/resources/db/migration/V13__relax_mutual_fund_isin_length.sql)
still allows optional identifiers such as `N/A`; the approved stricter import policy
does not alter that schema. A different safe fallback needs its own defined identity.

## 4. Approved implementation design

### Repository change

Add an additive method to [MutualFundRepository](../trade-repository/src/main/java/com/trading/repository/MutualFundRepository.java):

```java
List<MutualFund> findByBrokerAccountIdAndIsin(Long brokerAccountId, String isin);
```

Return every candidate, including its folio and plan. Do not use `LIMIT 1` or
`Optional<MutualFund>`: they hide duplicate/incomplete candidates that the processor
must evaluate. Querying candidates also lets the processor distinguish a new folio
from unresolved legacy metadata.

Implement with bound parameters and explicit SQL in both repository variants:

- `OwnedFundRepository`: constrain broker account and ISIN and retain the existing
  owner predicate. Supplying another owner's account must return no candidates.
- `MutualFundRepositoryImpl`: constrain account and ISIN under its existing global
  repository contract. It must not be substituted for the owned Coin repository.

Retain `findByIsin` for existing callers; remove its use from the Coin processor.
No new library, module, dependency direction or persistence technology is needed.

### Processor change

Keep the orchestration in `CoinRecordProcessor`, with small private helpers for
account and fund resolution:

1. Preserve the literal `PROCESSING` filter before validation or master lookups.
2. Validate source identity fields using the approved missing/placeholder policy.
3. Require exactly one owned account matching `client_id`.
4. Fetch owner/account/ISIN candidates through the new repository method.
5. Compare folios explicitly and apply the cardinality/plan rules above.
6. Reuse the exact fund or invoke the existing `createFund` for a genuinely absent
   identity. Preserve scheme name, plan and folio from the source for new funds.
7. Check the returned fund's account, ISIN, folio and persistent ID before linking
   the transaction. Never overwrite another fund's folio to make it fit.

SQL remains in `trade-repository`; no controller SQL or per-row REST lookup is added.
Do not introduce an ISIN-only cache. If caching is later justified, its key must
contain the complete account/ISIN/folio identity and preserve ambiguity checks.

### Atomicity and errors

Preserve [CoinFileImportTasklet](../trade-batch-parent/trade-batch-core/src/main/java/com/trading/coin/batch/tasklet/CoinFileImportTasklet.java)'s
whole-file transaction. An ambiguity/conflict discovered after earlier writer
flushes must roll back the file's new funds and transactions. Continue creating a
new fund immediately so subsequent rows can reuse it within the same transaction.

Use safe error codes/messages, for example `AMBIGUOUS_ACCOUNT`, `AMBIGUOUS_FUND`,
`INCOMPLETE_FUND_IDENTITY` and `FUND_PLAN_CONFLICT`. Do not include CSV rows, account
identifiers or folios in exception messages or persisted Batch failure chains.
Preserve existing upload HTTP status/body behavior in this focused fix; structured
row-level error reporting is separate work.

## 5. Files and module impact

| File or area | Planned change |
|---|---|
| [MutualFundRepository.java](../trade-repository/src/main/java/com/trading/repository/MutualFundRepository.java) | Add account/ISIN candidate lookup; retain old method. |
| [OwnedFundRepository.java](../trade-repository/src/main/java/com/trading/repository/impl/OwnedFundRepository.java) | Implement lookup with owner/account predicates. |
| [MutualFundRepositoryImpl.java](../trade-repository/src/main/java/com/trading/repository/impl/MutualFundRepositoryImpl.java) | Implement the same method for interface compatibility. |
| [CoinRecordProcessor.java](../trade-batch-parent/trade-batch-core/src/main/java/com/trading/coin/batch/processor/CoinRecordProcessor.java) | Enforce unambiguous account, explicit folio and plan consistency. |
| [CoinRecordProcessorTest.java](../trade-batch-parent/trade-batch-core/src/test/java/com/trading/coin/CoinRecordProcessorTest.java) | Add matching/error cases; populate realistic ISIN/folio/plan in mocked funds. Current helper only sets account and fund IDs. |
| [CoinFileAtomicityIntegrationTest.java](../trade-batch-parent/trade-batch-core/src/test/java/com/trading/coin/CoinFileAtomicityIntegrationTest.java), [PostgresCoinAtomicityIntegrationTest.java](../trade-rest/src/test/java/com/trading/upload/PostgresCoinAtomicityIntegrationTest.java) | Update lookup stubs and retain late-failure rollback checks. |
| [PostgresCoinPersistenceIntegrationTest.java](../trade-rest/src/test/java/com/trading/upload/PostgresCoinPersistenceIntegrationTest.java) | Add real multipart/persistence regression cases and helpers for multiple funds under one account. |
| [PostgresBenchmarkLinkingTest.java](../trade-rest/src/test/java/com/trading/repository/market/PostgresBenchmarkLinkingTest.java) | Populate the existing fixture's source folio/plan; preserve dual-benchmark assertions. |
| [SessionAndOwnershipTest.java](../trade-rest/src/test/java/com/trading/security/SessionAndOwnershipTest.java) and its PostgreSQL subclass | Test owner restrictions on the new repository method. Preserve existing `findByIsin` compatibility assertions. |
| Coin runbook and project handoff | Document approved rules, validation limits and actual verification results. |

Module structure remains `trade-model` → `trade-repository` → `trade-batch-core`;
REST consumes core and hosts the existing PostgreSQL integration tests. No runtime
change is planned for `trade-model`, REST controllers, CLI, MCP, UI or coverage POMs.
Use explicit Java types and constructor injection; no Java `var`.

## 6. Required regression cases

| Case | Expected result |
|---|---|
| Same account/ISIN, folios A and B; B row arrives after A was created | Transaction links to B; A and its totals remain unchanged. |
| Same ISIN/folio in two accounts of one owner; second-account row | Correct second-account fund selected; no false account mismatch. |
| Same client ID/ISIN/folio across two owners | Only the authenticated owner's records can be selected or modified. |
| Same client ID appears in multiple owned broker records | Entire file fails as ambiguous before fund writes. |
| Two stored funds have the exact account/ISIN/folio | Fail; do not select one or create a third. |
| Existing ISIN in folio A; complete row for genuinely new folio B | Create B once and link its transactions; retain A. |
| Missing identity repeated across 251 rows / writer flushes | One new fund for that full identity within the file. |
| Same account/ISIN, two new folios in one file | Create two funds; each row links to its own folio. |
| Missing/blank/`N/A`/padded identity values | Follow approved validation policy; no broad lookup or silent fallback. |
| Folio `000123` versus `123` | Remain distinct string identities. |
| No exact match and existing same-account/ISIN fund lacks folio | Fail for reconciliation; no guessed assignment. |
| Exact match plus unrelated incomplete candidate | Reuse the one complete match; leave incomplete metadata unchanged. |
| Conflicting nonblank plans on an exact identity | Fail and roll back; do not create a duplicate to avoid the conflict. |
| Source/stored plan missing on one unique exact identity | Reuse without overwriting metadata. |
| Ambiguity or conflict at row 151 after earlier inserts | Roll back all financial writes from that file; retain prior data. |
| Failed file retried after the ambiguity is resolved | Read from row one and select the correct identity without remnants. |
| `PROCESSING` row with unknown/blank identity | Continue filtering before master lookup/identity validation. |

Retain current source-field fidelity, owner isolation, missing-fund creation,
filename replay protection and nullable dual-benchmark behavior tests. Count and
inspect persisted fund/transaction IDs; a Batch `COMPLETED` status alone is insufficient.

## 7. Schema, concurrency and existing incorrect data

No schema migration is required for the initial matching fix: account, ISIN and
folio already exist. Existing duplicate identities must be detected, not merged
or silently hidden. This plan does **not** claim concurrency-safe fund creation:
the current lookup-then-insert can still race across processes or with manual writes.
Database-backed uniqueness/atomic creation is a separate follow-up requiring a
review of existing duplicates, nullable identifiers and compatibility with manual CRUD.
The matching fix must not be advertised as transaction-level idempotency.

Previously mislinked transactions are not repaired by changing the lookup. Their
intended folio cannot reliably be inferred from the currently linked fund, and
[upload staging](../trade-rest/src/main/java/com/trading/upload/ZerodhaTransactionUploadService.java)
deletes the CSV after processing. Any historical audit/repair needs authoritative
source exports, a reviewable mapping and separate authorization. Do not automatically
move transactions, rename folios, delete funds or change balances as part of this fix.

## 8. Execution and approval

1. Review this plan and confirm the proposed identity and rejection rules below.
2. After approval, add failing regression cases for wrong-folio routing and the
   second-account failure, then implement the repository/processor changes.
3. Review compatibility and source diffs, including updated mocks and unchanged
   HTTP/MCP contracts. Keep unrelated Coin deduplication work out of this change.
4. Execute the focused checks and full regression for the implementation request
   with all needed tests. The earlier planning-only task ran no build/tests.
5. Record executed results and any remaining limits before calling the fix verified.

Suggested focused check after implementation:

```bash
mvn -o -Pdev -pl trade-rest -am test \
  -Dtest=CoinRecordProcessorTest,CoinFileAtomicityIntegrationTest,PostgresCoinAtomicityIntegrationTest,PostgresCoinPersistenceIntegrationTest,SessionAndOwnershipTest,PostgresSessionAndOwnershipTest \
  -Dsurefire.failIfNoSpecifiedTests=false
```

Then full regression:

```bash
mvn -o -Pdev clean verify
```

Use only synthetic fixtures/disposable PostgreSQL. No live import, data repair,
schema change, commit or push is part of this planning request.

**Decisions approved by the implementation request:**

- Account + ISIN + folio as the fund identity, with plan as a consistency check.
- Reject ambiguous accounts/funds; never select the first match.
- Reject incomplete/placeholder/padded source identities; block creation when
  unresolved legacy folio data makes the absent match uncertain.
- Preserve creation of genuinely missing complete identities from CSV facts,
  while deferring cross-process uniqueness and historical repair to separate work.

**Original planning verification:** Source and existing tests inspected only. No application
code/schema/configuration changed, and no build, compilation, tests or service startup run.

**Implementation follow-up:** The repository lookup and processor rules above are
implemented, with unit tests, PostgreSQL upload regressions and H2/PostgreSQL
ownership checks. All pending work was moved to `fix/coin-folio-identity` at the
user's request; `main` remains at the inspected commit. See the dated
[verification record](project-understanding/VERIFICATION.md#coin-account-and-folio-identity-fix--7-december-2026)
for executed checks and remaining limits.
