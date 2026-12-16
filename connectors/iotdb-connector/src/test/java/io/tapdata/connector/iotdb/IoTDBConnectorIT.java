package io.tapdata.connector.iotdb;

import io.tapdata.entity.event.dml.TapDeleteRecordEvent;
import io.tapdata.entity.event.dml.TapInsertRecordEvent;
import io.tapdata.entity.event.dml.TapRecordEvent;
import io.tapdata.entity.schema.TapField;
import io.tapdata.entity.schema.TapTable;
import io.tapdata.entity.utils.DataMap;
import io.tapdata.pdk.apis.context.TapConnectionContext;
import io.tapdata.pdk.apis.context.TapConnectorContext;
import io.tapdata.pdk.apis.entity.TestItem;
import io.tapdata.pdk.apis.entity.WriteListResult;
import io.tapdata.pdk.apis.functions.ConnectorFunctions;
import io.tapdata.pdk.apis.functions.connector.target.WriteRecordFunction;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TimeZone;
import java.util.TreeMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Opt-in real IoTDB integration test.
 *
 * <p>Set IOTDB_IT_HOST (and optionally IOTDB_IT_PORT, IOTDB_IT_DATABASE,
 * IOTDB_IT_USER and IOTDB_IT_PASSWORD) to run this class. It is not picked up
 * by the default Surefire test pattern. Start a compatible server, for example
 * an {@code apache/iotdb:2.0.10-standalone} container, before running it.</p>
 */
class IoTDBConnectorIT {
    private static final long BASE_MILLIS = 1767225600000L;
    private static final String TABLE = "readings_it";
    private static final String TYPES_TABLE = "types_it";
    private static final String TZ_TABLE = "tz_it";

    @Test
    void writesTableModelRowsIdempotentlyAndRejectsUnsupportedEvents() throws Throwable {
        String host = requiredHost();
        String database = database();
        prepareTable(host, database);
        IoTDBConnector connector = new IoTDBConnector();
        TapConnectionContext connectionContext = connectionContext(host, database);
        try {
            connector.init(connectionContext);
            ConnectorFunctions functions = new ConnectorFunctions();
            connector.registerCapabilities(functions, new io.tapdata.entity.codec.TapCodecsRegistry());
            WriteRecordFunction writeRecord = functions.getWriteRecordFunction();
            assertNotNull(writeRecord);

            TapConnectorContext connectorContext = connectorContext(host, database);
            TapTable table = targetTable();
            List<TapRecordEvent> events = Arrays.<TapRecordEvent>asList(
                    insert(BASE_MILLIS, "dev-1", "north", 1.5d, "first"),
                    insert(BASE_MILLIS, "dev-2", "south", 2.5d, "second"));
            AtomicLong inserted = new AtomicLong();
            writeRecord.writeRecord(connectorContext, events, table,
                    result -> inserted.set(result.getInsertedCount()));
            assertEquals(2L, inserted.get());
            assertEquals(2L, countRows(host, database));

            inserted.set(0L);
            writeRecord.writeRecord(connectorContext, events, table,
                    result -> inserted.set(result.getInsertedCount()));
            assertEquals(2L, inserted.get());
            assertEquals(2L, countRows(host, database));

            List<Map<String, Object>> rows = rows(host, database);
            assertEquals("dev-1", rows.get(0).get("device"));
            assertEquals("north", rows.get(0).get("location"));
            assertEquals(1.5d, (Double) rows.get(0).get("value"), 0.000001d);
            assertEquals("dev-2", rows.get(1).get("device"));
            assertEquals(2.5d, (Double) rows.get(1).get("value"), 0.000001d);

            TapDeleteRecordEvent delete = new TapDeleteRecordEvent().init().table(TABLE)
                    .before(record(BASE_MILLIS, "dev-1", "north", 1.5d, "first"));
            assertThrows(IllegalArgumentException.class,
                    () -> writeRecord.writeRecord(connectorContext,
                            Collections.<TapRecordEvent>singletonList(delete), table,
                            ignored -> {
                            }));
            assertEquals(2L, countRows(host, database));

            TapInsertRecordEvent emptyTag = insert(BASE_MILLIS, "", "north", 3.5d, "empty");
            assertThrows(IllegalArgumentException.class,
                    () -> writeRecord.writeRecord(connectorContext,
                            Collections.<TapRecordEvent>singletonList(emptyTag), table,
                            ignored -> {
                            }));
            assertEquals(2L, countRows(host, database));
        } finally {
            connector.stop(connectionContext);
            dropTable(host, database);
        }
    }

    @Test
    void discoversSchemaAndReportsConnectionItems() throws Throwable {
        String host = requiredHost();
        String database = database();
        prepareTable(host, database);
        IoTDBConnector connector = new IoTDBConnector();
        TapConnectionContext connectionContext = connectionContext(host, database);
        try {
            connector.init(connectionContext);
            List<TapTable> discovered = new ArrayList<>();
            connector.discoverSchema(connectionContext, null, 100, discovered::addAll);
            TapTable table = null;
            for (TapTable candidate : discovered) {
                if (TABLE.equalsIgnoreCase(candidate.getId())) {
                    table = candidate;
                    break;
                }
            }
            assertNotNull(table);
            assertNotNull(table.getNameFieldMap().get("time"));
            assertNotNull(table.getNameFieldMap().get("device"));
            assertFalse(table.getNameFieldMap().get("time").getNullable());
            assertFalse(table.getNameFieldMap().get("device").getNullable());
            assertTrue(table.getNameFieldMap().get("value").getNullable());
            assertEquals("TIMESTAMP",
                    table.getNameFieldMap().get("time").getDataType().toUpperCase());

            assertTrue(connector.tableCount(connectionContext) >= 1);

            List<TestItem> testItems = new ArrayList<>();
            connector.connectionTest(connectionContext, testItems::add);
            boolean connectionOk = false;
            boolean databaseOk = false;
            boolean versionOk = false;
            boolean precisionOk = false;
            for (TestItem item : testItems) {
                if (TestItem.ITEM_CONNECTION.equals(item.getItem())) {
                    connectionOk = item.isSuccess();
                }
                if ("Database".equals(item.getItem())) {
                    databaseOk = item.isSuccess();
                }
                if (TestItem.ITEM_VERSION.equals(item.getItem())) {
                    versionOk = item.isSuccess();
                }
                if ("Time precision".equals(item.getItem())) {
                    precisionOk = item.isSuccess();
                }
            }
            assertTrue(connectionOk, testItems.toString());
            assertTrue(databaseOk, testItems.toString());
            assertTrue(versionOk, testItems.toString());
            assertTrue(precisionOk, testItems.toString());
        } finally {
            connector.stop(connectionContext);
            dropTable(host, database);
        }
    }

    @Test
    void writesAllSupportedTableModelTypes() throws Throwable {
        String host = requiredHost();
        String database = database();
        prepareTypesTable(host, database);
        IoTDBConnector connector = new IoTDBConnector();
        TapConnectionContext connectionContext = new TapConnectionContext(
                null, connectionConfig(host, database), typesNodeConfig(), null);
        try {
            connector.init(connectionContext);
            ConnectorFunctions functions = new ConnectorFunctions();
            connector.registerCapabilities(functions, new io.tapdata.entity.codec.TapCodecsRegistry());
            WriteRecordFunction writeRecord = functions.getWriteRecordFunction();
            TapConnectorContext connectorContext = new TapConnectorContext(
                    null, connectionConfig(host, database), typesNodeConfig(), null);
            TapTable table = typesTable();
            byte[] payload = new byte[]{1, 2, 3};
            Map<String, Object> after = new HashMap<>();
            after.put("time", BASE_MILLIS);
            after.put("device", "dev-1");
            after.put("flag", Boolean.TRUE);
            after.put("i32", 42);
            after.put("i64", 9000000000L);
            after.put("f32", 1.5f);
            after.put("f64", 2.25d);
            after.put("s", "hello");
            after.put("txt", "world");
            after.put("payload", payload);
            after.put("day", LocalDate.of(2026, 1, 1));
            after.put("ts", BASE_MILLIS + 12345L);
            TapRecordEvent event = new TapInsertRecordEvent().init().table(TYPES_TABLE).after(after);
            AtomicLong inserted = new AtomicLong();

            writeRecord.writeRecord(connectorContext,
                    Collections.<TapRecordEvent>singletonList(event), table,
                    result -> inserted.set(result.getInsertedCount()));

            assertEquals(1L, inserted.get());
            assertEquals(1L, countRows(host, database, TYPES_TABLE));
            try (Connection connection = openConnection(host);
                 Statement statement = connection.createStatement();
                 ResultSet resultSet = statement.executeQuery(
                         "SELECT \"time\", \"flag\", \"i32\", \"i64\", \"f32\", \"f64\", \"s\", "
                                 + "\"txt\", \"payload\", \"day\", \"ts\" FROM "
                                 + qualified(database, TYPES_TABLE)
                                 + " WHERE \"device\" = 'dev-1'")) {
                assertTrue(resultSet.next());
                assertEquals(BASE_MILLIS, resultSet.getTimestamp("time").getTime());
                assertTrue(resultSet.getBoolean("flag"));
                assertEquals(42, resultSet.getInt("i32"));
                assertEquals(9000000000L, resultSet.getLong("i64"));
                assertEquals(1.5f, resultSet.getFloat("f32"), 0.000001f);
                assertEquals(2.25d, resultSet.getDouble("f64"), 0.000001d);
                assertEquals("hello", resultSet.getString("s"));
                assertEquals("world", resultSet.getString("txt"));
                assertArrayEquals(payload, resultSet.getBytes("payload"));
                assertEquals(java.sql.Date.valueOf(LocalDate.of(2026, 1, 1)),
                        resultSet.getDate("day"));
                assertEquals(BASE_MILLIS + 12345L, resultSet.getTimestamp("ts").getTime());
            }
        } finally {
            connector.stop(connectionContext);
            dropTable(host, database, TYPES_TABLE);
        }
    }

    @Test
    void writesMissingFieldAsSqlNull() throws Throwable {
        String host = requiredHost();
        String database = database();
        prepareTable(host, database);
        IoTDBConnector connector = new IoTDBConnector();
        TapConnectionContext connectionContext = connectionContext(host, database);
        try {
            connector.init(connectionContext);
            ConnectorFunctions functions = new ConnectorFunctions();
            connector.registerCapabilities(functions, new io.tapdata.entity.codec.TapCodecsRegistry());
            WriteRecordFunction writeRecord = functions.getWriteRecordFunction();
            Map<String, Object> after = record(BASE_MILLIS, "dev-null", "north", 1.0d, "ignored");
            after.remove("note");
            TapRecordEvent event = new TapInsertRecordEvent().init().table(TABLE).after(after);
            AtomicLong inserted = new AtomicLong();

            writeRecord.writeRecord(connectorContext(host, database),
                    Collections.<TapRecordEvent>singletonList(event), targetTable(),
                    result -> inserted.set(result.getInsertedCount()));

            assertEquals(1L, inserted.get());
            assertEquals(1L, countRows(host, database));
            try (Connection connection = openConnection(host);
                 Statement statement = connection.createStatement();
                 ResultSet resultSet = statement.executeQuery(
                         "SELECT \"note\" FROM " + qualified(database, TABLE)
                                 + " WHERE \"device\" = 'dev-null'")) {
                assertTrue(resultSet.next());
                assertNull(resultSet.getString("note"));
            }
        } finally {
            connector.stop(connectionContext);
            dropTable(host, database);
        }
    }

    @Test
    void readsTimestampAndDateInNonUtcHostTimeZone() throws Throwable {
        TimeZone previous = TimeZone.getDefault();
        String host = requiredHost();
        String database = database();
        try {
            TimeZone.setDefault(TimeZone.getTimeZone("America/Los_Angeles"));
            prepareTimezoneTable(host, database);
            IoTDBConnector connector = new IoTDBConnector();
            TapConnectionContext connectionContext = new TapConnectionContext(
                    null, connectionConfig(host, database), typesNodeConfig(), null);
            try {
                connector.init(connectionContext);
                ConnectorFunctions functions = new ConnectorFunctions();
                connector.registerCapabilities(functions, new io.tapdata.entity.codec.TapCodecsRegistry());
                WriteRecordFunction writeRecord = functions.getWriteRecordFunction();
                TapTable table = timezoneTable();
                long timestamp = BASE_MILLIS + 987654L;
                Map<String, Object> after = new HashMap<>();
                after.put("time", BASE_MILLIS);
                after.put("device", "tz-1");
                after.put("ts", timestamp);
                after.put("day", LocalDate.of(2026, 1, 1));
                after.put("value", 2.0d);
                TapRecordEvent event = new TapInsertRecordEvent().init().table(TZ_TABLE).after(after);
                AtomicLong inserted = new AtomicLong();

                writeRecord.writeRecord(new TapConnectorContext(
                                null, connectionConfig(host, database), typesNodeConfig(), null),
                        Collections.<TapRecordEvent>singletonList(event), table,
                        result -> inserted.set(result.getInsertedCount()));

                assertEquals(1L, inserted.get());
                try (Connection connection = openConnection(host);
                     Statement statement = connection.createStatement();
                     ResultSet resultSet = statement.executeQuery(
                             "SELECT \"time\", \"ts\", \"day\" FROM "
                                     + qualified(database, TZ_TABLE)
                                     + " WHERE \"device\" = 'tz-1'")) {
                    assertTrue(resultSet.next());
                    assertEquals(BASE_MILLIS, resultSet.getTimestamp("time").getTime());
                    assertEquals(timestamp, resultSet.getTimestamp("ts").getTime());
                    assertEquals("2026-01-01", resultSet.getDate("day").toString());
                }
            } finally {
                connector.stop(connectionContext);
                dropTable(host, database, TZ_TABLE);
            }
        } finally {
            TimeZone.setDefault(previous);
        }
    }

    @Test
    void retriesWholeBatchAfterPartialJdbcFailure() throws Throwable {
        String host = requiredHost();
        String database = database();
        prepareTable(host, database);
        IoTDBConfig writerConfig = IoTDBConfig.from(
                connectionConfig(host, database), nodeConfig());
        IoTDBRecordWriter writer = new IoTDBRecordWriter(writerConfig);
        List<TapRecordEvent> events = Arrays.<TapRecordEvent>asList(
                insert(BASE_MILLIS, "dev-a", "north", 1.0d, "a"),
                insert(BASE_MILLIS + 1, "dev-b", "north", 2.0d, "b"),
                insert(BASE_MILLIS + 2, "dev-c", "north", 3.0d, "c"));
        AtomicBoolean failNext = new AtomicBoolean(true);
        AtomicReference<WriteListResult<TapRecordEvent>> firstResult = new AtomicReference<>();
        try (Connection realConnection = openConnection(host)) {
            Connection faultyConnection = faultyConnection(realConnection, failNext);

            SQLException failure = assertThrows(SQLException.class,
                    () -> writer.write(faultyConnection, targetTable(), events, firstResult::set));

            assertTrue(failure.getMessage().contains("injected partial batch failure"));
            assertNull(firstResult.get());
            assertEquals(1L, countRows(host, database));

            AtomicReference<WriteListResult<TapRecordEvent>> retryResult = new AtomicReference<>();
            writer.write(faultyConnection, targetTable(), events, retryResult::set);

            assertEquals(3L, retryResult.get().getInsertedCount());
            assertEquals(3L, countRows(host, database));
            List<Map<String, Object>> rows = rows(host, database);
            assertEquals("dev-a", rows.get(0).get("device"));
            assertEquals("a", rows.get(0).get("note"));
            assertEquals(1.0d, (Double) rows.get(0).get("value"), 0.000001d);
            assertEquals("dev-b", rows.get(1).get("device"));
            assertEquals("b", rows.get(1).get("note"));
            assertEquals(2.0d, (Double) rows.get(1).get("value"), 0.000001d);
            assertEquals("dev-c", rows.get(2).get("device"));
            assertEquals("c", rows.get(2).get("note"));
            assertEquals(3.0d, (Double) rows.get(2).get("value"), 0.000001d);
        } finally {
            dropTable(host, database);
        }
    }

    private static String requiredHost() {
        String host = System.getenv("IOTDB_IT_HOST");
        Assumptions.assumeTrue(host != null && !host.trim().isEmpty(),
                "Set IOTDB_IT_HOST to run the real IoTDB integration tests");
        return host.trim();
    }

    private static int port() {
        String value = System.getenv("IOTDB_IT_PORT");
        return value == null || value.trim().isEmpty() ? 6667 : Integer.parseInt(value.trim());
    }

    private static String database() {
        String value = System.getenv("IOTDB_IT_DATABASE");
        return value == null || value.trim().isEmpty() ? "it_iotdb" : value.trim();
    }

    private static String user() {
        String value = System.getenv("IOTDB_IT_USER");
        return value == null || value.trim().isEmpty() ? "root" : value.trim();
    }

    private static String password() {
        String value = System.getenv("IOTDB_IT_PASSWORD");
        return value == null ? "root" : value;
    }

    private static String jdbcUrl(String host) {
        return "jdbc:iotdb://" + host + ":" + port() + "?sql_dialect=table";
    }

    private static Connection openConnection(String host) throws Exception {
        Class.forName(IoTDBJdbcClient.DRIVER_CLASS);
        return DriverManager.getConnection(jdbcUrl(host), user(), password());
    }

    private static DataMap connectionConfig(String host, String database) {
        DataMap connection = DataMap.create();
        connection.put("host", host);
        connection.put("port", String.valueOf(port()));
        connection.put("database", database);
        connection.put("user", user());
        connection.put("password", password());
        return connection;
    }

    private static DataMap nodeConfig() {
        DataMap node = DataMap.create();
        node.put("timeField", "time");
        node.put("tagFields", Arrays.asList("device", "location"));
        return node;
    }

    private static DataMap typesNodeConfig() {
        DataMap node = DataMap.create();
        node.put("timeField", "time");
        node.put("tagFields", Collections.singletonList("device"));
        return node;
    }

    private static TapConnectionContext connectionContext(String host, String database) {
        return new TapConnectionContext(null, connectionConfig(host, database), nodeConfig(), null);
    }

    private static TapConnectorContext connectorContext(String host, String database) {
        return new TapConnectorContext(null, connectionConfig(host, database), nodeConfig(), null);
    }

    private static void prepareTable(String host, String database) throws Exception {
        try (Connection connection = openConnection(host);
             Statement statement = connection.createStatement()) {
            statement.execute("CREATE DATABASE IF NOT EXISTS " + quote(database));
            statement.execute("DROP TABLE IF EXISTS " + qualified(database, TABLE));
            statement.execute("CREATE TABLE " + qualified(database, TABLE) + " ("
                    + "\"time\" TIMESTAMP TIME, "
                    + "\"device\" STRING TAG, "
                    + "\"location\" STRING TAG, "
                    + "\"value\" DOUBLE FIELD, "
                    + "\"note\" STRING FIELD)");
        }
    }

    private static void prepareTypesTable(String host, String database) throws Exception {
        try (Connection connection = openConnection(host);
             Statement statement = connection.createStatement()) {
            statement.execute("CREATE DATABASE IF NOT EXISTS " + quote(database));
            statement.execute("DROP TABLE IF EXISTS " + qualified(database, TYPES_TABLE));
            statement.execute("CREATE TABLE " + qualified(database, TYPES_TABLE) + " ("
                    + "\"time\" TIMESTAMP TIME, "
                    + "\"device\" STRING TAG, "
                    + "\"flag\" BOOLEAN FIELD, "
                    + "\"i32\" INT32 FIELD, "
                    + "\"i64\" INT64 FIELD, "
                    + "\"f32\" FLOAT FIELD, "
                    + "\"f64\" DOUBLE FIELD, "
                    + "\"s\" STRING FIELD, "
                    + "\"txt\" TEXT FIELD, "
                    + "\"payload\" BLOB FIELD, "
                    + "\"day\" DATE FIELD, "
                    + "\"ts\" TIMESTAMP FIELD)");
        }
    }

    private static void prepareTimezoneTable(String host, String database) throws Exception {
        try (Connection connection = openConnection(host);
             Statement statement = connection.createStatement()) {
            statement.execute("CREATE DATABASE IF NOT EXISTS " + quote(database));
            statement.execute("DROP TABLE IF EXISTS " + qualified(database, TZ_TABLE));
            statement.execute("CREATE TABLE " + qualified(database, TZ_TABLE) + " ("
                    + "\"time\" TIMESTAMP TIME, "
                    + "\"device\" STRING TAG, "
                    + "\"ts\" TIMESTAMP FIELD, "
                    + "\"day\" DATE FIELD, "
                    + "\"value\" DOUBLE FIELD)");
        }
    }

    private static void dropTable(String host, String database) {
        dropTable(host, database, TABLE);
    }

    private static void dropTable(String host, String database, String table) {
        try (Connection connection = openConnection(host);
             Statement statement = connection.createStatement()) {
            statement.execute("DROP TABLE IF EXISTS " + qualified(database, table));
        } catch (Exception ignored) {
            // Best-effort cleanup after an integration test.
        }
    }

    private static String quote(String identifier) {
        return "\"" + identifier.replace("\"", "\"\"") + "\"";
    }

    private static String qualified(String database, String table) {
        return quote(database) + "." + quote(table);
    }

    private static long countRows(String host, String database) throws Exception {
        return countRows(host, database, TABLE);
    }

    private static long countRows(String host, String database, String table) throws Exception {
        try (Connection connection = openConnection(host);
             Statement statement = connection.createStatement();
             ResultSet resultSet = statement.executeQuery(
                     "SELECT COUNT(*) FROM " + qualified(database, table))) {
            assertTrue(resultSet.next());
            return resultSet.getLong(1);
        }
    }

    private static List<Map<String, Object>> rows(String host, String database) throws Exception {
        List<Map<String, Object>> rows = new ArrayList<>();
        try (Connection connection = openConnection(host);
             Statement statement = connection.createStatement();
             ResultSet resultSet = statement.executeQuery(
                     "SELECT \"time\", \"device\", \"location\", \"value\", \"note\" FROM "
                             + qualified(database, TABLE) + " ORDER BY \"device\"")) {
            while (resultSet.next()) {
                Map<String, Object> row = new HashMap<>();
                row.put("time", resultSet.getTimestamp("time"));
                row.put("device", resultSet.getString("device"));
                row.put("location", resultSet.getString("location"));
                row.put("value", resultSet.getDouble("value"));
                row.put("note", resultSet.getString("note"));
                rows.add(row);
            }
        }
        return rows;
    }

    private static TapTable targetTable() {
        TapTable table = new TapTable(TABLE);
        table.add(new TapField("time", "TIMESTAMP"));
        table.add(new TapField("device", "STRING"));
        table.add(new TapField("location", "STRING"));
        table.add(new TapField("value", "DOUBLE"));
        table.add(new TapField("note", "STRING"));
        return table;
    }

    private static TapTable typesTable() {
        TapTable table = new TapTable(TYPES_TABLE);
        table.add(new TapField("time", "TIMESTAMP"));
        table.add(new TapField("device", "STRING"));
        table.add(new TapField("flag", "BOOLEAN"));
        table.add(new TapField("i32", "INT32"));
        table.add(new TapField("i64", "INT64"));
        table.add(new TapField("f32", "FLOAT"));
        table.add(new TapField("f64", "DOUBLE"));
        table.add(new TapField("s", "STRING"));
        table.add(new TapField("txt", "TEXT"));
        table.add(new TapField("payload", "BLOB"));
        table.add(new TapField("day", "DATE"));
        table.add(new TapField("ts", "TIMESTAMP"));
        return table;
    }

    private static TapTable timezoneTable() {
        TapTable table = new TapTable(TZ_TABLE);
        table.add(new TapField("time", "TIMESTAMP"));
        table.add(new TapField("device", "STRING"));
        table.add(new TapField("ts", "TIMESTAMP"));
        table.add(new TapField("day", "DATE"));
        table.add(new TapField("value", "DOUBLE"));
        return table;
    }

    private static Connection faultyConnection(Connection realConnection, AtomicBoolean failNext) {
        return (Connection) Proxy.newProxyInstance(
                IoTDBConnectorIT.class.getClassLoader(),
                new Class<?>[]{Connection.class},
                (proxy, method, args) -> {
                    if ("prepareStatement".equals(method.getName())
                            && args != null && args.length >= 1 && args[0] instanceof String) {
                        return faultyPreparedStatement(
                                realConnection, (String) args[0], failNext);
                    }
                    return invokeTarget(realConnection, method, args);
                });
    }

    private static PreparedStatement faultyPreparedStatement(Connection realConnection, String sql,
                                                              AtomicBoolean failNext)
            throws SQLException {
        PreparedStatement delegate = realConnection.prepareStatement(sql);
        Map<Integer, Param> current = new TreeMap<>();
        List<Map<Integer, Param>> batches = new ArrayList<>();
        return (PreparedStatement) Proxy.newProxyInstance(
                IoTDBConnectorIT.class.getClassLoader(),
                new Class<?>[]{PreparedStatement.class},
                (proxy, method, args) -> {
                    String name = method.getName();
                    if ("addBatch".equals(name) && (args == null || args.length == 0)) {
                        batches.add(new LinkedHashMap<>(current));
                        current.clear();
                        return null;
                    }
                    if ("executeBatch".equals(name) && (args == null || args.length == 0)) {
                        if (failNext.compareAndSet(true, false)) {
                            if (!batches.isEmpty()) {
                                executeRow(delegate, batches.get(0));
                            }
                            throw new SQLException("injected partial batch failure after 1 row");
                        }
                        int[] counts = new int[batches.size()];
                        for (int i = 0; i < batches.size(); i++) {
                            executeRow(delegate, batches.get(i));
                            counts[i] = 1;
                        }
                        return counts;
                    }
                    if ("close".equals(name)) {
                        delegate.close();
                        return null;
                    }
                    if ("clearBatch".equals(name)) {
                        batches.clear();
                        return null;
                    }
                    if (name.startsWith("set") && args != null && args.length >= 2
                            && args[0] instanceof Integer) {
                        current.put((Integer) args[0], new Param(method, args));
                        return null;
                    }
                    return invokeTarget(delegate, method, args);
                });
    }

    private static void executeRow(PreparedStatement statement, Map<Integer, Param> row)
            throws Throwable {
        statement.clearParameters();
        for (Param param : row.values()) {
            invokeTarget(statement, param.method, param.args);
        }
        statement.executeUpdate();
    }

    private static Object invokeTarget(Object target, Method method, Object[] args)
            throws Throwable {
        try {
            return method.invoke(target, args);
        } catch (InvocationTargetException e) {
            throw e.getCause();
        }
    }

    private static final class Param {
        private final Method method;
        private final Object[] args;

        private Param(Method method, Object[] args) {
            this.method = method;
            this.args = args;
        }
    }

    private static TapInsertRecordEvent insert(long time, String device, String location,
                                               double value, String note) {
        return new TapInsertRecordEvent().init().table(TABLE)
                .after(record(time, device, location, value, note));
    }

    private static Map<String, Object> record(long time, String device, String location,
                                              double value, String note) {
        Map<String, Object> after = new HashMap<>();
        after.put("time", time);
        after.put("device", device);
        after.put("location", location);
        after.put("value", value);
        after.put("note", note);
        return after;
    }
}
