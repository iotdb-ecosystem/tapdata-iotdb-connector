# Upstream contribution notes

## Current delivery boundary

The PLM item and the ecosystem ledger record this integration as delivered by
the sibling repository `iotdb-ecosystem/tapdata-connectors-iotdb-connector`
(delivery mode `ecosystem-repo`). This repository is the deliverable.

An upstream pull request to `tapdata/tapdata-connectors` is **not part of the
current delivery** and is not scheduled. The upstream checkout remains a
read-only reference. No upstream branch or pull request exists.

Submitting upstream later would first require:

1. an explicit decision to change the delivery mode to `upstream-pr`;
2. confirmation from the upstream maintainers of the contribution licensing,
   because the inspected upstream checkout has no LICENSE file and no explicit
   license grant in its README.

The notes below are retained only as a mechanical checklist if that decision is
made. They do not override the current `ecosystem-repo` delivery mode.

## Potential base and branch

- Upstream repository: `tapdata/tapdata-connectors`.
- Inspected base: `main@cccb1c6` (2026-12-16).
- Possible branch name: `feat/iotdb-connector`.
- Work on a separate fork clone or worktree; keep the reference checkout
  read-only.

## Files that would be submitted

Copy the complete `connectors/iotdb-connector/` directory from this repository
into the upstream checkout at the same path:

- `pom.xml`
- `README.md`
- `src/main/java/io/tapdata/connector/iotdb/**`
- `src/main/resources/iotdb-spec.json`
- `src/main/resources/docs/iotdb_{en_US,zh_CN,zh_TW}.md`
- `src/main/resources/icons/iotdb.svg`
- `src/test/java/io/tapdata/connector/iotdb/**`

Then add one line to upstream `connectors/pom.xml`:

```xml
<module>iotdb-connector</module>
```

Do not copy these ecosystem-only files into a future upstream PR:

- the root `pom.xml`;
- this repository's `connectors/pom.xml` standalone parent;
- `.github/workflows/ci.yml`;
- `LICENSE`, `NOTICE`, `THIRD_PARTY.md`, `docs/`, `scripts/`.

The module's `pom.xml` references the upstream parent
`io.tapdata:connectors:1.0-SNAPSHOT`; both the standalone subset and the
upstream reactor expose that parent coordinate.

## Verification before any future PR

From the upstream checkout:

```bash
mvn -B -pl connectors/iotdb-connector -am test
mvn -B -pl connectors/iotdb-connector -am package
```

All unit tests should pass without a database. Run `IoTDBConnectorIT` and
`IoTDBPrecisionIT` separately against real IoTDB servers as documented in
[verification.md](verification.md), and record the results. The upstream
repository's release/distribution scripts discover the connector from the
module list, so no release-script change is expected.

## Suggested commit and PR description

```text
feat(iotdb): add IoTDB sink connector
```

- Background: TapData has no built-in IoTDB connector; this adds a sink for
  pre-created IoTDB 2.x Table-model tables.
- Scope: insert-only `writeRecord`, connection test, read-only metadata
  discovery; explicit `timeField` and `tagFields`; no DDL/CDC/source/Tree
  model. Server `timestamp_precision` must be `ms`; `us`/`ns` are rejected
  during initialization and connection testing.
- Implementation: direct `TapConnector` implementation, JDBC client 2.0.10
  shaded, PDK API provided, tiny spec/docs/icon files.
- Compatibility: tested against IoTDB 2.0.10 and 2.0.12 with JDK 17; module
  bytecode targets Java 8, matching the existing connector reactor.
- Tests: unit-test command and result; real-IoTDB test commands and results;
  note which checks were not run (TapData registration/runtime, pipeline).
- License/independence: the implementation is independent and does not copy
  TDengine connector code. The upstream repository currently has no LICENSE
  file; maintainers must clarify contribution licensing before merging.

## Reference checkout

The inspected upstream checkout is not modified by this repository. Opening an
upstream PR is not part of the current `ecosystem-repo` delivery.
