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
import io.tapdata.pdk.apis.functions.ConnectorFunctions;
import io.tapdata.pdk.apis.functions.connector.target.WriteRecordFunction;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.Statement;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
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
            }
            assertTrue(connectionOk, testItems.toString());
            assertTrue(databaseOk, testItems.toString());
            assertTrue(versionOk, testItems.toString());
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
                         "SELECT \"flag\", \"i32\", \"i64\", \"f32\", \"f64\", \"s\", \"txt\", "
                                 + "\"payload\", \"day\" FROM "
                                 + qualified(database, TYPES_TABLE)
                                 + " WHERE \"device\" = 'dev-1'")) {
                assertTrue(resultSet.next());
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
            }
        } finally {
            connector.stop(connectionContext);
            dropTable(host, database, TYPES_TABLE);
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
                    + "\"day\" DATE FIELD)");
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
        return table;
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
