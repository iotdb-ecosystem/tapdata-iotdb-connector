# Architecture

## Placement

The integration is delivered in this ecosystem repository at
`connectors/iotdb-connector`. The path mirrors the upstream
`tapdata-connectors` module layout, but the current PLM/ledger delivery mode is
`ecosystem-repo`; no upstream pull request is part of this delivery. See
[upstream-pr.md](upstream-pr.md).

The connector does not modify the TapData engine, `connectors-common`, the
upstream release workflow, or the public PDK API.

This connector implements `TapConnector` directly rather than extending
`CommonDbConnector`. The latter is useful for broad relational connectors, but
it comes from `connectors-common/sql-core`, which is not published to the
public Nexus repositories. A direct PDK sink also keeps the first version
surface intentionally small: there is no inherited clear/drop/DDL or source
read capability that could be accidentally advertised.

`tapdata-pdk-api` and `tapdata-api` are `provided`. The only runtime
dependency group is the IoTDB JDBC client (2.0.10) and its transitive
libraries, which are shaded into the connector JAR.

## Components

| Component | Responsibility |
| --- | --- |
| `IoTDBConnector` | PDK lifecycle, capability registration, codec registration, metadata consumer, connection-test entry point, serialized write entry |
| `IoTDBConfig` | Connection and node settings, validation, Table-model JDBC URL |
| `IoTDBJdbcClient` | Driver loading, short-lived connections, one shared write connection |
| `IoTDBRecordWriter` | Insert-only batch validation, column plan, prepared INSERT, JDBC batch execution |
| `IoTDBSqlBuilder` | Double-quoted identifiers, `SHOW`/`DESC` helpers, INSERT SQL |
| `IoTDBValueConverter` | Time/tag/value validation and JDBC parameter binding |
| `IoTDBMetadataReader` | `SHOW TABLES` and `DESC` mapping to `TapTable` fields |
| `IoTDBTimePrecision` | Detects `timestamp_precision` and rejects `us`/`ns` servers |
| `IoTDBConnectionTester` | Connection, version, time-precision, and database test items |

The resource files are:

- `iotdb-spec.json` — connector spec, form fields, locale messages, data types;
- `docs/iotdb_{en_US,zh_CN,zh_TW}.md` — in-product documentation;
- `icons/iotdb.svg` — an original neutral icon (not the Apache IoTDB logo).

## Lifecycle and connection use

- `init` loads the connection and node configuration, validates it, opens a
  short-lived connection to fail early on unreachable servers and unsupported
  timestamp precision, then creates the long-lived writer and metadata helpers.
- `stop` closes the write connection and clears the runtime state.
- The write path synchronizes on one connector instance, lazily opens one
  write connection, and keeps it for subsequent batches. A SQL exception
  invalidates that connection before the error is rethrown. Metadata discovery,
  table count, and connection tests use separate short-lived connections.
- The connector uses standard JDBC URL
  `jdbc:iotdb://<host>:<port>?sql_dialect=table`; database qualification is
  done in SQL with double-quoted identifiers.

## Write path

For each `writeRecord` call:

1. Reject a null or non-insert event before any JDBC statement is prepared.
2. Resolve `timeField` and every `tagFields` entry against the target
   `TapTable` (case-insensitive, with ambiguity rejected).
3. Build the column list with the TIME column first, followed by the rest of
   the target fields in `TapTable` order.
4. Validate every row: time is required; each TAG is non-null and non-empty;
   all values are converted for the target IoTDB type.
5. Execute one prepared `INSERT INTO "database"."table" (...) VALUES (...)`
   batch and report the number of rows as inserted.

The whole batch is validated before execution. A validation error means the
caller gets an exception and no success callback. A JDBC failure is also
rethrown; the engine can retry the batch. IoTDB does not provide a transaction
across a JDBC batch, so a failure can leave some rows already applied. Because
IoTDB overwrites or merges columns for the same time and TAG values, retrying
the whole batch does not turn into duplicate rows at the row-key level. The
success callback is only invoked after `executeBatch` succeeds.

The write path is insert-only. Updates and deletes are not mapped to IoTDB
operations and are not silently dropped.

## Data mapping

The Table model is defined by the pre-created target table. The connector does
not infer TAG/ATTRIBUTE/FIELD categories or create tables. It maps:

- configured `timeField` to the TIME column, using epoch milliseconds;
- configured `tagFields` to TAG columns, requiring non-null non-empty values;
- every other target field to a Table-model column, converted according to the
  target type from metadata.

Supported target types: `BOOLEAN`, `INT32`, `INT64`, `FLOAT`, `DOUBLE`,
`STRING`, `TEXT`, `BLOB`, `TIMESTAMP`, and `DATE`. Integer conversion is exact
and range-checked. `FLOAT`/`DOUBLE` reject infinity. String timestamps without
a time zone are interpreted as UTC. Time fields are written at millisecond
precision, and the server must use `timestamp_precision=ms`.

The 2.0.10 JDBC driver sends the raw millisecond value as server timestamp
ticks. On a `us` or `ns` server that would silently store a different instant,
so `IoTDBTimePrecision` detects the server setting through `SHOW VARIABLES`
(with a `now()` magnitude fallback for accounts without SYSTEM privilege) and
rejects anything other than `ms` before the first write.

## Metadata and connection test

`discoverSchema` reads the database's table list with `SHOW TABLES FROM` and
each table's columns with `DESC`, mapping them to `TapTable`/`TapField`. The
configured TIME and TAG fields are marked non-nullable. `tableCount` counts the
same table list.

`connectionTest` reports:

- connection success/failure;
- server version (IoTDB 2.x required, otherwise failed);
- server `timestamp_precision` (only `ms` is accepted);
- database accessibility and table count;
- a warning that write privilege was not exercised, because the connector
  never creates test tables or rows during the test.

## Deliberate exclusions

- No create/clear/drop-table capabilities.
- No source batch read, stream read, or CDC.
- No Tree model.
- No explicit ATTRIBUTE mapping option; the server's pre-created table keeps
  the category of each non-TIME/non-configured-TAG column.
- No automatic database/table creation and no custom JDBC/TLS parameter form.
