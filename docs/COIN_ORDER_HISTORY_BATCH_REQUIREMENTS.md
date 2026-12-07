# Coin rewrite requirements and decisions

Reconciled with `719606a`, 16 November 2026. This is a completion checklist, not an
implemented contract. The 1 December follow-ups below supersede earlier details.
[Current status](COIN_BATCH_RUNBOOK.md) describes implementation and remaining gaps;
[Coin field mapping](../coin-order-schema.md) records all 16 source fields.

## Retained decisions

| Date | Decision and present implication |
|---|---|
| 8 October | User requested a Coin CSV batch job, validation of all input records, component tests and PROCESSING-to-COMPLETE upserts. The former implementation was subsequently removed; these behaviors are not currently delivered. |
| 8 October, superseded 13 October | User/fund period tracking was first requested, then removal of `coin_import_file_fund`, `coin_import_period` and `coin_import_row` was requested. V15 encodes their removal. Do not restore overlap reservations as an assumed requirement. |
| 9 October; updated 1 December | User requested integration with `/api/mutual-fund-txns/zerodha-upload`. File-to-job wiring and file-only UI now agree on an empty 204 completion response; upload options and manual fund matching are removed. |
| 30 November | Reject missing funds; classify individual outbound elements by runtime class with Spring `SubclassClassifier` and `ClassifierCompositeItemWriter`; process each file in one transaction. No new fund creation is enabled. |
| 30 November, filename follow-up | Use the original filename as an identifying job parameter, scoped by owner. Remove random identity; keep the staged path non-identifying. Completed filenames are rejected; failed uploads can restart from the beginning with a new staged file. Transaction lifecycle/overlap handling remains separate. |
| 13 October | User requested a POJO for the 16 fields. The current `CoinRecord` lives under the batch inbound-model package. |
| 1 December | Skip one CSV header line. Trade date is required `DD/MM/YYYY`; order time is required `hh:mm AM/PM`. The reader/mapper now implement these confirmed export formats. |
| 1 December | Ignore records with status `PROCESSING`. The processor filters them before master lookup or transaction output; this supersedes storing pending records for the earlier PROCESSING-to-COMPLETE upsert design. Other status/lifecycle policy remains open. |

Historical implementation details and executed test counts are summarized in
[Learning log](project-understanding/LEARNING_LOG.md) and
[Verification](project-understanding/VERIFICATION.md). Git history retains the full
superseded specification; its old launch flags and receipts are not current APIs.

## Completion criteria

1. Parse every source field with explicit header, quoting, empty-value, decimal,
   date and time rules. Preserve string identifiers, leading zeros, `N/A`, remarks
   and JSON-shaped tag text; do not silently infer dates or financial facts.
   The mapper implements all 16 fields with strict day/month/year and English
   AM/PM parsing, required dates/times, exact decimals and raw text preservation.
   Blank decimals remain null. The reader skips one header line and has quoting
   tests; header validation remains open.
2. Obtain the owner from the authenticated session or an explicitly authorized
   standalone invocation. Constrain account/fund resolution to that owner and
   reject missing funds. The current processor also rejects missing accounts;
   account/fund identity and ambiguity resolution still require definition.
3. Wire the reader, processor, multi-output dispatch, transactional persistence,
   completion reporting and an actual Job/Step. Keep SQL implementations in
   `trade-repository`. Transactions now receive the resolved existing fund ID;
   no parent creation is enabled. Job/step and class-based dispatch exist, with
   one file transaction and bounded writer batches. The transaction writer now saves
   through the owner-scoped repository; real PostgreSQL persistence/rollback are tested.
4. Define order status transitions, posting eligibility, duplicate identity,
   conflicting updates and restart behavior before claiming replay safety.
   `PROCESSING` is now filtered; this does not implement lifecycle upserts.
5. REST and UI now use file-only multipart and empty 204 completion. Verify a live
   authenticated browser upload; no JSON receipt/options are required by the UI.
6. Keep Coin and legacy launchers isolated in both directions, including IDE
   workspace resolution. Provide a working entry point only if standalone use
   remains required.
7. Reconcile migration prerequisites before deployment. Do not edit V14/V15 or
   infer applied migration history from table presence.

## Decisions still needed for this rewrite

- Define unique broker/account/folio/plan/ISIN matching and reject ambiguity. Missing
  funds are rejected by decision; the current implementation also requires an existing account.
- Which date is authoritative when order/trade/completion dates differ, and what
  timezone/timing assumptions are permitted?
- Beyond the confirmed `PROCESSING` exclusion, which statuses/modes may create
  transactions, and how should unknown or incomplete facts be handled?
- What is the source order identity and conflict/replay contract now that row and
  period tracking have been removed?
- Should the retained order/audit SQL tables be reused, or changed through a
  separately reviewed migration? Their existence is not evidence of active code.

## Required verification

Use synthetic fixtures and disposable PostgreSQL. Cover field fidelity, malformed
headers/quoting, exact decimals/scale, unknown status/mode, missing dates, owner
isolation, ambiguous masters, parent IDs, same-fund links, duplicate/concurrent
requests, lifecycle updates, rollback and restart. Verify both REST multipart/CSRF
behavior and UI response handling. No posting should occur without the chosen
policy; any rejected input or write failure must roll back the entire file.
H2/PostgreSQL JDBC probe tests verify the transaction boundary. Additional PostgreSQL
tests use the real upload path and portfolio repositories for persistence, owner
isolation, late rollback, cleanup and fresh-upload retry. Duplicate tests characterize
remaining duplicate inserts within a file or across different filenames. Completed
owner/filename re-uploads are now rejected by Spring Batch. Confirmed rolled-back
failures use fresh staging and restart the same instance from record one. This
does not establish transaction-level replay safety or lifecycle updates. Distinguish planned tests from executed checks.
