package io.tapdata.connector.iotdb;

import io.tapdata.entity.utils.DataMap;
import io.tapdata.pdk.apis.context.TapConnectionContext;
import io.tapdata.pdk.apis.entity.TestItem;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Real-server checks for timestamp_precision rejection. Set IOTDB_IT_US_HOST
 * and/or IOTDB_IT_NS_HOST (with optional IOTDB_IT_US_PORT / IOTDB_IT_NS_PORT)
 * to run these tests against servers configured with those precisions.
 */
class IoTDBPrecisionIT {
    private static final String DATABASE = "precision_it";

    @Test
    void rejectsMicrosecondServerDuringInitAndConnectionTest() throws Throwable {
        check("IOTDB_IT_US_HOST", "IOTDB_IT_US_PORT", "us");
    }

    @Test
    void rejectsNanosecondServerDuringInitAndConnectionTest() throws Throwable {
        check("IOTDB_IT_NS_HOST", "IOTDB_IT_NS_PORT", "ns");
    }

    private static void check(String hostEnv, String portEnv, String expectedPrecision)
            throws Throwable {
        String host = System.getenv(hostEnv);
        Assumptions.assumeTrue(host != null && !host.trim().isEmpty(),
                "Set " + hostEnv + " to run the " + expectedPrecision
                        + " timestamp_precision integration test");
        int port = port(portEnv);
        Class.forName(IoTDBJdbcClient.DRIVER_CLASS);
        try (Connection connection = DriverManager.getConnection(
                "jdbc:iotdb://" + host.trim() + ":" + port + "?sql_dialect=table", user(), password());
             Statement statement = connection.createStatement()) {
            statement.execute("CREATE DATABASE IF NOT EXISTS \"" + DATABASE + "\"");
        }

        DataMap connection = DataMap.create();
        connection.put("host", host.trim());
        connection.put("port", String.valueOf(port));
        connection.put("database", DATABASE);
        connection.put("user", user());
        connection.put("password", password());
        DataMap node = DataMap.create();
        node.put("timeField", "time");
        node.put("tagFields", Collections.singletonList("device"));
        TapConnectionContext context = new TapConnectionContext(null, connection, node, null);

        SQLException initError = assertThrows(SQLException.class,
                () -> new IoTDBConnector().init(context));
        assertTrue(initError.getMessage().contains("timestamp_precision=" + expectedPrecision),
                initError.getMessage());

        List<TestItem> items = new ArrayList<>();
        new IoTDBConnector().connectionTest(context, items::add);
        TestItem precisionItem = null;
        for (TestItem item : items) {
            if ("Time precision".equals(item.getItem())) {
                precisionItem = item;
            }
        }
        assertTrue(precisionItem != null, items.toString());
        assertEquals(TestItem.RESULT_FAILED, precisionItem.getResult());
        assertTrue(precisionItem.getInformation().contains("timestamp_precision=" + expectedPrecision),
                precisionItem.getInformation());
    }

    private static int port(String envName) {
        String value = System.getenv(envName);
        return value == null || value.trim().isEmpty() ? 6667 : Integer.parseInt(value.trim());
    }

    private static String user() {
        String value = System.getenv("IOTDB_IT_USER");
        return value == null || value.trim().isEmpty() ? "root" : value.trim();
    }

    private static String password() {
        String value = System.getenv("IOTDB_IT_PASSWORD");
        return value == null ? "root" : value;
    }
}
