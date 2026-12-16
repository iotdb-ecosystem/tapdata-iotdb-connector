# Upstream pull-request plan

This plan is intentionally separate from the ecosystem repository build. No
upstream branch has been created and nothing has been pushed.

## Base and branch

- Upstream repository: `tapdata/tapdata-connectors`.
- Inspected base: `main@cccb1c6` (2026-12-16).
- Proposed branch name: `feat/iotdb-connector`.
- Work on a separate fork clone or worktree; keep the reference checkout
  read-only until the review gate is passed.

## Files to submit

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

Do not copy these ecosystem-only files into the upstream PR:

- the root `pom.xml`;
- this repository's `connectors/pom.xml` standalone parent;
- `.github/workflows/ci.yml`;
- `LICENSE`, `NOTICE`, `THIRD_PARTY.md`, `docs/`, `scripts/`.

The module's `pom.xml` references the upstream parent
`io.tapdata:connectors:1.0-SNAPSHOT`; both the standalone subset and the
upstream reactor expose that parent coordinate.

## Verification before opening the PR

From the upstream checkout:

```bash
mvn -B -pl connectors/iotdb-connector -am test
mvn -B -pl connectors/iotdb-connector -am package
```

The module's 33 unit tests should pass without a database. Run
`IoTDBConnectorIT` separately against a real IoTDB 2.0.10 or 2.0.12 server as
documented in [verification.md](verification.md). Record the results in the PR
description. The upstream repository's release/distribution scripts discover
the connector from the module list, so no release-script change is expected.

## Suggested commit

```text
feat(iotdb): add IoTDB sink connector
```

A single commit containing the new module and the one-line module registration
keeps the change easy to rebase.

## PR description outline

- Background: TapData has no built-in IoTDB connector; this adds a sink for
  pre-created IoTDB 2.x Table-model tables.
- Scope: insert-only `writeRecord`, connection test, read-only metadata
  discovery; explicit `timeField` and `tagFields`; no DDL/CDC/source/Tree
  model.
- Implementation: direct `TapConnector` implementation, JDBC client 2.0.10
  shaded, PDK API provided, tiny spec/docs/icon files.
- Compatibility: tested against IoTDB 2.0.10 and 2.0.12 with JDK 17; module
  bytecode targets Java 8, matching the existing connector reactor.
- Tests: unit-test command and result; real-IoTDB test command and result;
  note which checks were not run (TapData registration/runtime, pipeline).
- License/independence: the implementation is independent and does not copy
  TDengine connector code. Note that the upstream repository currently has no
  LICENSE file; maintainers may need to clarify contribution licensing.

## Licensing note

The inspected upstream checkout has no LICENSE file and no explicit license
grant in the README. This repository therefore treats the TDengine connector
only as a behavioral reference and does not copy its source. The standalone
connector code is written for this integration. Upstream maintainers should
confirm how contributions are licensed before merging.

## Gate

Current state: implementation and local verification complete, waiting for the
review gate. Do not push the ecosystem repository or open the upstream PR
until the user explicitly approves.
