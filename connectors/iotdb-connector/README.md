# IoTDB Connector

A TapData PDK sink connector for Apache IoTDB 2.x Table-model tables. It is
insert-only in this version and leaves the database and tables to be created
before the task starts.

## Scope

- `@TapConnectorClass("iotdb-spec.json")`, id `iotdb`.
- Connection test (connectivity, version, server time precision, database
  access) and read-only metadata discovery.
- `writeRecord` for TapData insert events only.
- Explicit TIME and TAG mapping through node options `timeField` and
  `tagFields`. The target table name comes from the `TapTable` id.
- No create/clear/drop-table, source, stream-read, CDC, update or delete
  capabilities. The Tree model is not supported.

The connector uses the IoTDB 2.0 Table-model JDBC dialect
`jdbc:iotdb://<host>:<port>?sql_dialect=table` and bundles
`org.apache.iotdb:iotdb-jdbc:2.0.10`. The JDBC client is shaded; the TapData
PDK API remains `provided`.

The server must use `timestamp_precision=ms`. Initialization and the connection
test detect the server setting and reject `us`/`ns`, because the 2.0.10 driver
would otherwise store millisecond values as microsecond/nanosecond ticks.

## Configuration

Connection fields: `host`, `port` (default `6667`), `database`, `user`, and
`password`.

Node fields:

- `timeField`: TapData field mapped to the IoTDB TIME column. It must not be
  null and is written at millisecond precision.
- `tagFields`: one or more TapData fields mapped to IoTDB TAG columns. TAG
  values must not be null or empty.

The configured fields apply to every table in the task. Field name matching is
case-insensitive. Only fields in the target `TapTable` are written; missing
non-key fields become SQL NULL.

Example table:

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

Use `timeField=time` and `tagFields=[device, location]`.

## Build and test

From this repository root:

```bash
mvn -B -f connectors/pom.xml -pl iotdb-connector -am test
mvn -B -f connectors/pom.xml -pl iotdb-connector -am package
```

The unit tests do not require a database. `IoTDBConnectorIT` is an opt-in
integration test enabled by `IOTDB_IT_HOST` (and optionally `IOTDB_IT_PORT`).

## Behaviour notes

- The whole event batch is validated before the first JDBC statement is
  prepared. A missing time, missing/empty tag, or non-insert event fails the
  batch.
- Integer conversions are exact; fractional or out-of-range values are
  rejected instead of being truncated.
- IoTDB has no transaction across a JDBC batch. A failure after some rows were
  applied is reported as a batch failure; retry relies on the TIME+TAG row-key
  idempotency.
- The same time and TAG values overwrite or merge FIELD values, so a retried
  batch does not create duplicate rows.
- One lazily opened JDBC connection is shared by the write path; metadata and
  connection tests use short-lived connections.

See the connector's in-product documentation under
`src/main/resources/docs/` for the user-facing configuration reference.
