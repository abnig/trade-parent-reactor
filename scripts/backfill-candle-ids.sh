#!/usr/bin/env bash
set -euo pipefail

if [[ "${1:-}" == "--help" ]]; then
  cat <<'HELP'
Usage: scripts/backfill-candle-ids.sh [--dry-run] [--from YYYY-MM-DD] [--to YYYY-MM-DD] [--pause-ms 350]

Required environment: BACKFILL_JDBC_URL, BACKFILL_DB_USER, BACKFILL_DB_PASSWORD
Required when writing: UPSTOX_ACCESS_TOKEN
Optional: UPSTOX_HISTORICAL_INSTRUMENT_KEY (default BSE_INDEX|SENSEX)
Optional: BACKFILL_MAVEN_OFFLINE=1 (use cached Maven dependencies)

Fills only NULL candle_id values across all owners, matching exact India-local dates.
Preview performs database reads only: no Upstox call, candle writes or link updates.
Requires Java/Maven matching the repository POM and an existing V17-V19 schema.
Exit 0: completed/preview; 2: some dates unresolved; 1: failure (rerun to resume).
HELP
  exit 0
fi

: "${BACKFILL_JDBC_URL:?Set BACKFILL_JDBC_URL}"
: "${BACKFILL_DB_USER:?Set BACKFILL_DB_USER}"
: "${BACKFILL_DB_PASSWORD:?Set BACKFILL_DB_PASSWORD}"
script_dir="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd)"
cd "$script_dir/.."
classpath_file="$(mktemp "${TMPDIR:-/tmp}/candle-backfill-classpath.XXXXXX")"
trap 'rm -f "$classpath_file"' EXIT
maven_options=(-B)
if [[ "${BACKFILL_MAVEN_OFFLINE:-0}" == "1" ]]; then maven_options+=(-o); fi
# Resolve against this checkout's reactor classes; no install, Boot startup or Flyway execution.
mvn "${maven_options[@]}" -q -pl trade-repository -am compile \
  org.apache.maven.plugins:maven-dependency-plugin:3.9.0:build-classpath \
  -Dmdep.includeScope=runtime -Dmdep.regenerateFile=true "-Dmdep.outputFile=$classpath_file"
java -cp "trade-repository/target/classes:trade-model/target/classes:$(cat "$classpath_file")" \
  com.trading.repository.market.CandleIdBackfill "$@"
