# TapData IoTDB Connector

English | [中文](README_ZH.md)

An Apache IoTDB sink connector for [TapData Connectors](https://github.com/tapdata/tapdata-connectors).
It is an independent community integration, not an official TapData, Apache
Software Foundation, or Timecho project.

The integration is delivered from this ecosystem repository. Its module path
`connectors/iotdb-connector` mirrors the upstream layout so it can be reused,
but the current PLM/ledger delivery mode is `ecosystem-repo`; no upstream
pull request is part of this delivery. See
[docs/upstream-pr.md](docs/upstream-pr.md).

## Compatibility

| Component | Target |
| --- | --- |
| TapData Connectors | `main@cccb1c6` inspected on 2026-12-16; PDK API `2.0.11-SNAPSHOT` |
| Apache IoTDB | 2.0.10 and 2.0.12 tested with `timestamp_precision=ms`; Table model only |
| Timestamp precision | Millisecond only; `us`/`ns` servers are rejected during initialization and connection testing |
| Protocol | IoTDB JDBC/Thrift, default port `6667`, `sql_dialect=table` |
| Java client | `org.apache.iotdb:iotdb-jdbc:2.0.10` (shaded, Java 8 compatible) |
| Build / tests | JDK 17, Maven 3.6+; connector bytecode targets Java 8 |

IoTDB 2.0.11+ JDBC clients require JDK 17, so this repository deliberately
pins the Java 8-compatible 2.0.10 client while testing against both 2.0.10 and
2.0.12 servers.

## What it adds

- A sink-only TapData PDK connector (`@TapConnectorClass("iotdb-spec.json")`)
  that writes TapData insert events to pre-created IoTDB Table-model tables.
- Explicit lookup of the IoTDB TIME column and TAG columns from the TapData
  schema; every other target field is written as a regular Table-model column.
- Read-only metadata discovery, table count, and a connection test (connection,
  version, server timestamp precision, database access, and an explicit warning
  that write privilege is not exercised).
- A shaded connector JAR that bundles the IoTDB JDBC client and leaves the
  TapData PDK API `provided`.

The first version deliberately does not provide table creation, clear/drop,
source reads, stream/CDC reads, update handling, delete handling, the Tree
model, or automatic database/table creation.

## How it works

TapData calls `writeRecord` with a batch of record events and the target
`TapTable`. The connector validates the entire batch, resolves the configured
time and tag field names (case-insensitively), and then runs one prepared
`INSERT INTO "database"."table" ("time", ...) VALUES (?, ...)` batch. Time
values are written as epoch milliseconds, tag values must be non-null and
non-empty, and integer values are checked for exact range before binding.
`init` and the connection test check the server's `timestamp_precision` and
reject `us`/`ns` servers before any batch is written, because the 2.0.10 JDBC
driver would otherwise store a millisecond value as microsecond/nanosecond
ticks.

```sql
CREATE DATABASE IF NOT EXISTS "demo";
USE "demo";
CREATE TABLE IF NOT EXISTS "readings" (
  "time" TIMESTAMP TIME,
  "device" STRING TAG,
  "location" STRING TAG,
  "temperature" DOUBLE FIELD,
  "note" STRING FIELD
);
```

For the table above, set `timeField=time` and
`tagFields=[device, location]`. A batch with a delete/update event, a missing
time, a missing tag, or an empty tag fails before the first JDBC statement is
prepared. A successful retry of the same batch does not create duplicate rows:
the same time and tag values overwrite or merge the FIELD values.
IoTDB does not provide a transaction across a JDBC batch, so a batch can fail
after some rows were already applied. The connector reports that batch as
failed; retrying the whole batch is idempotent at the TIME+TAG row-key level.

The writing semantics and component boundaries are described in
[docs/architecture.md](docs/architecture.md).

## Configuration

### Connection

| Field | Required | Description |
| --- | --- | --- |
| Host | Yes | IoTDB host name or IP address |
| Port | Yes | IoTDB JDBC/Thrift port, default `6667` |
| Database | Yes | Pre-created Table-model database; also used as the schema qualifier |
| User | Yes | IoTDB user |
| Password | No | IoTDB password |

### Node

| Field | Required | Description |
| --- | --- | --- |
| Time field | Yes | TapData field mapped to the IoTDB TIME column. Must not be null. Accepts epoch milliseconds, Java date/time values, and ISO-8601 strings. |
| Tag fields | Yes | One or more TapData fields mapped to IoTDB TAG columns. Values must not be null or empty. |

The target table name is taken from the `TapTable` id. The node-level options
apply to every table in a task, and fields must be present in the target
`TapTable` (name matching is case-insensitive). Only fields in the target
`TapTable` are written; missing non-key fields become SQL NULL.

Time values are written at millisecond precision. String timestamps without a
time zone are interpreted as UTC. IoTDB `BOOLEAN`, `INT32`, `INT64`, `FLOAT`,
`DOUBLE`, `STRING`, `TEXT`, `BLOB`, `TIMESTAMP`, and `DATE` target types are
handled; integer conversions reject fractional or out-of-range values.

## Build, test, and package

Prerequisites: JDK 17 and Maven 3.6+ with network access to Maven Central and
the public TapData Nexus repositories configured in
`connectors/pom.xml`.

```bash
# unit tests (38 tests, no database required)
mvn -B -f connectors/pom.xml -pl iotdb-connector -am test

# tests + shaded JAR
mvn -B -f connectors/pom.xml -pl iotdb-connector -am package

# convenience wrappers
bash scripts/verify.sh
pwsh scripts/verify.ps1
```

The packaged JAR is written to:

```text
connectors/iotdb-connector/target/iotdb-connector-v1.0-SNAPSHOT-<timestamp>.jar
```

Register it in a TapData deployment with the `pdk-deploy.jar` shipped in that
deployment:

```bash
java -jar pdk-deploy.jar register \
  -u admin@admin.com -p <password> -t http://127.0.0.1:3030 \
  connectors/iotdb-connector/target/iotdb-connector-v1.0-SNAPSHOT-*.jar
```

### Real IoTDB integration tests

The six `IoTDBConnectorIT` tests are opt-in and skipped by the default Surefire
pattern. Set `IOTDB_IT_HOST` (and optionally `IOTDB_IT_PORT`, default `6667`)
and run:

```bash
IOTDB_IT_HOST=127.0.0.1 IOTDB_IT_PORT=16667 \
  mvn -B -f connectors/pom.xml -pl iotdb-connector -am \
  -Dtest=IoTDBConnectorIT test
```

They exercise two devices at the same millisecond, duplicate-batch retry,
empty-TAG and delete-event rejection, metadata discovery, connection-test
items, all supported Table-model types, SQL NULL for a missing field, a
non-UTC host timezone, and a fault-injected partial JDBC batch followed by a
full-batch retry against a real IoTDB 2.x server.

The two `IoTDBPrecisionIT` tests verify that `us` and `ns` servers are rejected
during initialization and connection testing. Set `IOTDB_IT_US_HOST` and/or
`IOTDB_IT_NS_HOST` (with optional `IOTDB_IT_US_PORT` / `IOTDB_IT_NS_PORT`).
The tested server startup and the full verification record are in
[docs/verification.md](docs/verification.md).

## Repository layout

```text
connectors/
├── pom.xml                 # ecosystem-only standalone build parent
└── iotdb-connector/        # connector module, mirroring the upstream layout
docs/                       # architecture, upstream notes, verification
scripts/                    # local verification wrappers
.github/workflows/ci.yml
```

`connectors/iotdb-connector` mirrors the upstream module path and uses the
same parent coordinates as the upstream connector reactor. The standalone
parent POM exists only so this repository can be built without the rest of
the TapData monorepo.

## Limitations

- Only insert events are supported. Update and delete events fail the batch
  instead of being silently dropped.
- Only the IoTDB Table model on IoTDB 2.x is supported; the Tree model is not.
- The target database and table must already exist.
- The server must use `timestamp_precision=ms`; `us`/`ns` are rejected.
- The node's `timeField` and `tagFields` apply to every table in the task.
- No custom JDBC parameters or TLS options are exposed in this version.
- Write privilege is not exercised by the connection test because the
  connector does not create test tables or rows.
- A JDBC batch is not transactional; retries rely on TIME+TAG row-key
  idempotency.
- The connector uses one lazily opened JDBC connection for the write path and
  serializes write batches; metadata and connection tests use short-lived
  connections.

## License

Apache License 2.0. See [LICENSE](LICENSE), [NOTICE](NOTICE), and
[THIRD_PARTY.md](THIRD_PARTY.md).
