package io.tapdata.connector.iotdb;

import io.tapdata.entity.utils.DataMap;
import org.junit.jupiter.api.Test;

import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class IoTDBConfigTest {

    @Test
    void parsesConnectionAndNodeConfig() {
        DataMap connection = connectionConfig();
        DataMap node = nodeConfig(Arrays.asList("device", "location"));

        IoTDBConfig config = IoTDBConfig.from(connection, node);

        assertEquals("127.0.0.1", config.getHost());
        assertEquals(6667, config.getPort());
        assertEquals("demo", config.getDatabase());
        assertEquals("root", config.getUsername());
        assertEquals("root", config.getPassword());
        assertEquals("time", config.getTimeField());
        assertEquals(Arrays.asList("device", "location"), config.getTagFields());
        assertEquals("jdbc:iotdb://127.0.0.1:6667?sql_dialect=table", config.getJdbcUrl());
    }

    @Test
    void defaultsPortAndAcceptsNumericPort() {
        DataMap connection = connectionConfig();
        connection.remove("port");
        IoTDBConfig defaultPort = IoTDBConfig.fromConnection(connection);
        assertEquals(6667, defaultPort.getPort());

        connection.put("port", 16667);
        IoTDBConfig numericPort = IoTDBConfig.fromConnection(connection);
        assertEquals(16667, numericPort.getPort());
    }

    @Test
    void connectionOnlyConfigDoesNotRequireNodeFields() {
        IoTDBConfig config = IoTDBConfig.fromConnection(connectionConfig());
        assertEquals("demo", config.getDatabase());
    }

    @Test
    void targetInitRequiresNodeFields() {
        assertThrows(IllegalArgumentException.class,
                () -> IoTDBConfig.from(connectionConfig(), null));
        assertThrows(IllegalArgumentException.class,
                () -> IoTDBConfig.from(connectionConfig(), nodeConfig(Arrays.asList())));
    }

    @Test
    void parsesCommaSeparatedTagFields() {
        DataMap node = new DataMap();
        node.put("timeField", "time");
        node.put("tagFields", "device, location");

        IoTDBConfig config = IoTDBConfig.from(connectionConfig(), node);

        assertEquals(Arrays.asList("device", "location"), config.getTagFields());
    }

    @Test
    void rejectsInvalidConnectionConfig() {
        DataMap missingDatabase = connectionConfig();
        missingDatabase.remove("database");
        assertThrows(IllegalArgumentException.class,
                () -> IoTDBConfig.fromConnection(missingDatabase));

        DataMap invalidPort = connectionConfig();
        invalidPort.put("port", "70000");
        assertThrows(IllegalArgumentException.class,
                () -> IoTDBConfig.fromConnection(invalidPort));
    }

    @Test
    void rejectsDuplicateOrOverlappingTagFields() {
        DataMap duplicate = nodeConfig(Arrays.asList("device", "DEVICE"));
        assertThrows(IllegalArgumentException.class,
                () -> IoTDBConfig.from(connectionConfig(), duplicate));

        DataMap overlap = nodeConfig(Arrays.asList("time", "device"));
        assertThrows(IllegalArgumentException.class,
                () -> IoTDBConfig.from(connectionConfig(), overlap));

        DataMap blank = nodeConfig(Arrays.asList("device", " "));
        assertThrows(IllegalArgumentException.class,
                () -> IoTDBConfig.from(connectionConfig(), blank));
    }

    @Test
    void formatsIpv6HostInJdbcUrl() {
        DataMap connection = connectionConfig();
        connection.put("host", "::1");
        IoTDBConfig config = IoTDBConfig.fromConnection(connection);
        assertEquals("jdbc:iotdb://[::1]:6667?sql_dialect=table", config.getJdbcUrl());
        assertTrue(config.getJdbcUrl().contains("sql_dialect=table"));
    }

    private static DataMap connectionConfig() {
        DataMap config = DataMap.create();
        config.put("host", "127.0.0.1");
        config.put("port", "6667");
        config.put("database", "demo");
        config.put("user", "root");
        config.put("password", "root");
        return config;
    }

    private static DataMap nodeConfig(java.util.List<String> tags) {
        DataMap config = DataMap.create();
        config.put("timeField", "time");
        config.put("tagFields", tags);
        return config;
    }
}
