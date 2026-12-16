#!/usr/bin/env bash
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
MAVEN_ARGS=(-B -f "$ROOT/connectors/pom.xml" -pl iotdb-connector -am)

if [[ "${1:-}" == "--it" ]]; then
  if [[ -z "${IOTDB_IT_HOST:-}" ]]; then
    echo "Set IOTDB_IT_HOST (and IOTDB_IT_PORT if not 6667) before running --it." >&2
    exit 2
  fi
  MAVEN_ARGS+=(-Dtest=IoTDBConnectorIT,IoTDBPrecisionIT test)
elif [[ -n "${1:-}" ]]; then
  echo "usage: $0 [--it]" >&2
  exit 2
else
  MAVEN_ARGS+=(test)
fi

exec mvn "${MAVEN_ARGS[@]}"
