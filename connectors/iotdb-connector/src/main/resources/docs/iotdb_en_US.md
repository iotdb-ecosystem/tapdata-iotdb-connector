## Supported version

Apache IoTDB 2.0.x with the Table model is supported through the IoTDB JDBC
driver. The connector is tested with IoTDB 2.0.10. The Tree model is not
supported.

The connector uses `jdbc:iotdb://<host>:<port>?sql_dialect=table` and the
default IoTDB Thrift/JDBC port `6667`. Keep the server timestamp precision at
`timestamp_precision=ms`. Servers configured with `us` or `ns` are rejected
during initialization and by the connection test before any row is written,
because this version does not convert time values for other precisions.

## Preparation

The connector is insert-only and does not create databases or tables. Create
the database and table before starting the task, and map fields explicitly to
the IoTDB TIME and TAG columns:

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

## Connection configuration

| Field | Description |
| --- | --- |
| Host | IoTDB host name or IP address. |
| Port | IoTDB JDBC/Thrift port, default `6667`. |
| Database | Existing Table-model database. It is used as the schema qualifier of every INSERT. |
| Username / Password | IoTDB credentials. The user needs read access for metadata discovery and insert access for the target table. |

## Node configuration

| Field | Description |
| --- | --- |
| Time field | TapData field mapped to the IoTDB TIME column. It must not be null. Values must be epoch milliseconds or an ISO-8601 timestamp. |
| Tag fields | One or more TapData fields mapped to IoTDB TAG columns. TAG values must not be null and must not be empty strings. Together with the time field they form the IoTDB row key. |

## Write semantics

- Only TapData insert events are accepted. Update and delete events fail the
  batch; they are never silently dropped or converted to inserts.
- A batch is validated completely before the first JDBC statement is prepared.
- IoTDB does not provide a transaction across a JDBC batch; if a batch fails
  after some rows were applied, the batch is reported as failed. Retrying the
  whole batch is idempotent at the TIME+TAG row-key level.
- The same time and TAG values overwrite or merge the corresponding FIELD
  values and do not create a second row. Retrying the same batch is therefore
  safe at the row-key level.
- The connector does not support clear-table, drop-table, create-table or
  stream/source capabilities.

## Supported types

`BOOLEAN`, `INT32`, `INT64`, `FLOAT`, `DOUBLE`, `STRING`, `TEXT`, `BLOB`,
`TIMESTAMP` and `DATE`.

Integer conversion is exact: fractional or out-of-range values are rejected
instead of being truncated. `FLOAT` and `DOUBLE` reject infinite values.

## Limits

- Source reads, CDC and the Tree model are not implemented.
- The target database and table must already exist.
- Time fields are written at millisecond precision.
- String timestamps without a time zone are interpreted as UTC.
