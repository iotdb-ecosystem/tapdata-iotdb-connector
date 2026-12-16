package io.tapdata.connector.iotdb;

import io.tapdata.pdk.apis.entity.ConnectionOptions;
import io.tapdata.pdk.apis.entity.TestItem;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.List;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Connection test for the sink. It verifies connectivity, the server version
 * and access to the configured database, but does not create any table or
 * write test data.
 */
class IoTDBConnectionTester {
    private static final Pattern MAJOR_VERSION = Pattern.compile("^\\s*(\\d+)");

    private final IoTDBConfig config;
    private final IoTDBJdbcClient client;
    private final IoTDBMetadataReader metadataReader;

    IoTDBConnectionTester(IoTDBConfig config, IoTDBJdbcClient client) {
        this.config = config;
        this.client = client;
        this.metadataReader = new IoTDBMetadataReader(config);
    }

    ConnectionOptions test(Consumer<TestItem> consumer) {
        ConnectionOptions options = ConnectionOptions.create()
                .connectionString(config.getJdbcUrl());
        try (Connection connection = client.openConnection()) {
            consumer.accept(new TestItem(
                    TestItem.ITEM_CONNECTION, TestItem.RESULT_SUCCESSFULLY,
                    "Connected to IoTDB at " + config.getHost() + ":" + config.getPort()));

            testVersion(connection, options, consumer);
            testTimePrecision(connection, consumer);
            testDatabase(connection, consumer);
            consumer.accept(new TestItem(
                    TestItem.ITEM_WRITE, TestItem.RESULT_SUCCESSFULLY_WITH_WARN,
                    "Write privilege was not exercised because the connector does not create tables "
                            + "or test rows during connection testing"));
        } catch (Throwable throwable) {
            consumer.accept(new TestItem(
                    TestItem.ITEM_CONNECTION, TestItem.RESULT_FAILED, message(throwable)));
        }
        return options;
    }

    private void testVersion(Connection connection, ConnectionOptions options,
                             Consumer<TestItem> consumer) {
        try {
            String version = connection.getMetaData().getDatabaseProductVersion();
            if (version == null || version.trim().isEmpty()) {
                consumer.accept(new TestItem(
                        TestItem.ITEM_VERSION, TestItem.RESULT_SUCCESSFULLY_WITH_WARN,
                        "IoTDB server version is not reported by the JDBC driver"));
                return;
            }
            options.setDbVersion(version);
            Matcher matcher = MAJOR_VERSION.matcher(version);
            if (matcher.find()) {
                int major = Integer.parseInt(matcher.group(1));
                if (major < 2) {
                    consumer.accept(new TestItem(
                            TestItem.ITEM_VERSION, TestItem.RESULT_FAILED,
                            "IoTDB 2.x is required for the Table model; server reports " + version));
                    return;
                }
                consumer.accept(new TestItem(
                        TestItem.ITEM_VERSION, TestItem.RESULT_SUCCESSFULLY,
                        "IoTDB server version " + version));
                return;
            }
            consumer.accept(new TestItem(
                    TestItem.ITEM_VERSION, TestItem.RESULT_SUCCESSFULLY_WITH_WARN,
                    "Unrecognized IoTDB server version: " + version));
        } catch (Throwable throwable) {
            consumer.accept(new TestItem(
                    TestItem.ITEM_VERSION, TestItem.RESULT_FAILED, message(throwable)));
        }
    }

    private void testDatabase(Connection connection, Consumer<TestItem> consumer) {
        try {
            List<String> tables = metadataReader.listTables(connection);
            consumer.accept(new TestItem(
                    "Database", TestItem.RESULT_SUCCESSFULLY,
                    "Database \"" + config.getDatabase() + "\" is accessible ("
                            + tables.size() + " table(s))"));
        } catch (SQLException e) {
            consumer.accept(new TestItem(
                    "Database", TestItem.RESULT_FAILED,
                    "Database \"" + config.getDatabase() + "\" is not accessible: " + message(e)));
        }
    }

    private void testTimePrecision(Connection connection, Consumer<TestItem> consumer) {
        try {
            String precision = IoTDBTimePrecision.detect(connection);
            if (IoTDBTimePrecision.MILLISECOND.equals(precision)) {
                consumer.accept(new TestItem(
                        "Time precision", TestItem.RESULT_SUCCESSFULLY,
                        "Server timestamp_precision=ms"));
            } else {
                consumer.accept(new TestItem(
                        "Time precision", TestItem.RESULT_FAILED,
                        "Server timestamp_precision=" + precision
                                + " is not supported; only millisecond (ms) precision is supported"));
            }
        } catch (Throwable throwable) {
            consumer.accept(new TestItem(
                    "Time precision", TestItem.RESULT_FAILED,
                    "Unable to determine server timestamp_precision; only ms is supported: "
                            + message(throwable)));
        }
    }

    private static String message(Throwable throwable) {
        String message = throwable.getMessage();
        return message == null || message.trim().isEmpty()
                ? throwable.getClass().getName() : message;
    }
}
