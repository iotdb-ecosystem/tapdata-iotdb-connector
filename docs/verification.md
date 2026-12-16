# Verification record

Date: 2026-12-16 (Asia/Shanghai)

Environment:

- Windows 11, JDK 17 (`D:\jdk17`), Maven 3.9.14
- Docker Engine 29.3.1
- TapData PDK API `2.0.11-SNAPSHOT` from the public TapData Nexus

## Commands and results

### Unit tests and packaging

```bash
mvn -B -f connectors/pom.xml -pl iotdb-connector -am package
```

Result: `BUILD SUCCESS`; **33 unit tests passed** (0 failures, 0 errors,
0 skipped). The shaded JAR produced by this run was:

```text
connectors/iotdb-connector/target/iotdb-connector-v1.0-SNAPSHOT-202612160717.jar
```

Size: 20,979,271 bytes.

### Real IoTDB integration tests

Servers were started as standalone containers:

| Server | Image | Host port | Result |
| --- | --- | --- | --- |
| IoTDB 2.0.10 | `apache/iotdb:2.0.10-standalone` | `16667` | 3 tests passed |
| IoTDB 2.0.12 | `apache/iotdb:2.0.12-standalone` | `16668` | 3 tests passed |

Both containers were started with their Thrift/RPC address forced to
`0.0.0.0` and `MEMORY_SIZE` set to `768M` before the entrypoint, because the
image's hard-coded memory setting otherwise overrides the environment:

```bash
set_property() {
  key="$1"; value="$2"; file="$3"
  sed -i "/^${key}=/d" "$file"
  printf '%s=%s\n' "$key" "$value" >> "$file"
}
```

The properties changed for the test container were `MEMORY_SIZE` in
`/iotdb/conf/datanode-env.sh` and `dn_rpc_address`,
`data_region_per_data_node`, `data_region_group_extension_policy`, and
`default_data_region_group_num_per_database` in
`/iotdb/conf/iotdb-system.properties`.

The tests were run with:

```bash
IOTDB_IT_HOST=127.0.0.1 IOTDB_IT_PORT=<port> \
  mvn -B -f connectors/pom.xml -pl iotdb-connector -am \
  -Dtest=IoTDBConnectorIT test
```

Result per server: `Tests run: 3, Failures: 0, Errors: 0, Skipped: 0`.

The three integration methods exercise:

- two devices written at the same millisecond to the same Table-model table;
- retrying the same batch, verifying no duplicate rows and unchanged FIELD
  values;
- rejecting a delete event and an empty TAG without a success callback;
- `discoverSchema` field mapping and nullable flags;
- `tableCount` and connection-test connection/version/database items.
- `BOOLEAN`, `INT32`, `INT64`, `FLOAT`, `DOUBLE`, `STRING`, `TEXT`, `BLOB`,
  `DATE`, and `TIMESTAMP` columns inserted in one Table-model row and read
  back from the real server.

`IoTDBConnectorIT` is not part of the default Surefire pattern; it runs only
when explicitly requested with `-Dtest=IoTDBConnectorIT` and `IOTDB_IT_HOST`
set.

## Shaded JAR inspection

The packaged JAR was checked with `jar tf`:

- contains `io/tapdata/connector/iotdb/IoTDBConnector.class`,
  `iotdb-spec.json`, the three docs, the icon, and
  `org/apache/iotdb/jdbc/IoTDBDriver.class`;
- contains no `io/tapdata/pdk/**` classes (PDK API is `provided`);
- contains no `org/slf4j/**`, `org/osgi/**`, or `org/ops4j/**` classes;
- manifest has `PDK-API-Version: 2.0.11-SNAPSHOT`,
  `PDK-Runner-Version: 2.11-SNAPSHOT`, `Java-Version: 8`, and
  `Build-Jdk-Spec: 17`.

## Not run / not covered

- No TapData deployment was available, so the connector JAR was not registered
  with `pdk-deploy.jar` and was not run inside a real TapData task or
  pipeline. The PDK interface path, metadata reader, and JDBC write path were
  exercised directly in the integration tests.
- The upstream `tapdata-connectors` reactor was not built from this checkout;
  the ecosystem-only standalone parent was used. The upstream PR has not been
  created.
- Building or testing with JDK 8 was not attempted. The connector targets Java
  8 bytecode, but the current TapData API snapshots are compiled for Java 17.
- TLS/custom JDBC parameters, multi-table tasks, concurrency/throughput, and
  the Tree model were not tested (and the Tree model is explicitly
  unsupported).
