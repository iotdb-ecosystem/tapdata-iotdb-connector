package io.tapdata.connector.iotdb;

import io.tapdata.entity.utils.DataMap;
import io.tapdata.pdk.apis.entity.ConnectionOptions;
import io.tapdata.pdk.apis.entity.TestItem;
import org.junit.jupiter.api.Test;

import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class IoTDBConnectionTesterTest {

    @Test
    void reportsConnectionFailureAsFailedTestItem() throws Exception {
        IoTDBConfig config = config();
        IoTDBJdbcClient client = mock(IoTDBJdbcClient.class);
        when(client.openConnection()).thenThrow(new SQLException("connection refused"));
        List<TestItem> items = new ArrayList<>();

        ConnectionOptions options = new IoTDBConnectionTester(config, client).test(items::add);

        assertEquals(1, items.size());
        assertEquals(TestItem.ITEM_CONNECTION, items.get(0).getItem());
        assertEquals(TestItem.RESULT_FAILED, items.get(0).getResult());
        assertTrue(items.get(0).getInformation().contains("connection refused"));
        assertEquals(config.getJdbcUrl(), options.getConnectionString());
    }

    @Test
    void reportsConnectionVersionDatabaseAndWriteWarning() throws Exception {
        IoTDBConfig config = config();
        IoTDBJdbcClient client = mock(IoTDBJdbcClient.class);
        Connection connection = mock(Connection.class);
        DatabaseMetaData metaData = mock(DatabaseMetaData.class);
        Statement statement = mock(Statement.class);
        ResultSet tables = mock(ResultSet.class);
        when(client.openConnection()).thenReturn(connection);
        when(connection.getMetaData()).thenReturn(metaData);
        when(metaData.getDatabaseProductVersion()).thenReturn("2.0.10");
        when(connection.createStatement()).thenReturn(statement);
        stubPrecision(statement, "ms");
        when(statement.executeQuery("SHOW TABLES FROM \"demo\"")).thenReturn(tables);
        when(tables.next()).thenReturn(true, false);
        when(tables.getString("TableName")).thenReturn("readings");
        List<TestItem> items = new ArrayList<>();

        ConnectionOptions options = new IoTDBConnectionTester(config, client).test(items::add);

        assertEquals("2.0.10", options.getDbVersion());
        assertEquals(5, items.size());
        TestItem connectionItem = item(items, TestItem.ITEM_CONNECTION);
        TestItem versionItem = item(items, TestItem.ITEM_VERSION);
        TestItem precisionItem = item(items, "Time precision");
        TestItem databaseItem = item(items, "Database");
        TestItem writeItem = item(items, TestItem.ITEM_WRITE);
        assertEquals(TestItem.RESULT_SUCCESSFULLY, connectionItem.getResult());
        assertEquals(TestItem.RESULT_SUCCESSFULLY, versionItem.getResult());
        assertEquals(TestItem.RESULT_SUCCESSFULLY, precisionItem.getResult());
        assertEquals(TestItem.RESULT_SUCCESSFULLY, databaseItem.getResult());
        assertEquals(TestItem.RESULT_SUCCESSFULLY_WITH_WARN, writeItem.getResult());
        assertTrue(databaseItem.getInformation().contains("1 table(s)"));
    }

    @Test
    void rejectsIoTDBOneVersion() throws Exception {
        IoTDBConfig config = config();
        IoTDBJdbcClient client = mock(IoTDBJdbcClient.class);
        Connection connection = mock(Connection.class);
        DatabaseMetaData metaData = mock(DatabaseMetaData.class);
        Statement statement = mock(Statement.class);
        ResultSet tables = mock(ResultSet.class);
        when(client.openConnection()).thenReturn(connection);
        when(connection.getMetaData()).thenReturn(metaData);
        when(metaData.getDatabaseProductVersion()).thenReturn("1.3.7");
        when(connection.createStatement()).thenReturn(statement);
        stubPrecision(statement, "ms");
        when(statement.executeQuery("SHOW TABLES FROM \"demo\"")).thenReturn(tables);
        when(tables.next()).thenReturn(false);
        List<TestItem> items = new ArrayList<>();

        new IoTDBConnectionTester(config, client).test(items::add);

        assertEquals(TestItem.RESULT_FAILED, item(items, TestItem.ITEM_VERSION).getResult());
    }

    @Test
    void reportsUnsupportedTimePrecision() throws Exception {
        IoTDBConfig config = config();
        IoTDBJdbcClient client = mock(IoTDBJdbcClient.class);
        Connection connection = mock(Connection.class);
        DatabaseMetaData metaData = mock(DatabaseMetaData.class);
        Statement statement = mock(Statement.class);
        ResultSet tables = mock(ResultSet.class);
        when(client.openConnection()).thenReturn(connection);
        when(connection.getMetaData()).thenReturn(metaData);
        when(metaData.getDatabaseProductVersion()).thenReturn("2.0.10");
        when(connection.createStatement()).thenReturn(statement);
        stubPrecision(statement, "us");
        when(statement.executeQuery("SHOW TABLES FROM \"demo\"")).thenReturn(tables);
        when(tables.next()).thenReturn(false);
        List<TestItem> items = new ArrayList<>();

        new IoTDBConnectionTester(config, client).test(items::add);

        TestItem precisionItem = item(items, "Time precision");
        assertEquals(TestItem.RESULT_FAILED, precisionItem.getResult());
        assertTrue(precisionItem.getInformation().contains("timestamp_precision=us"));
    }

    private static void stubPrecision(Statement statement, String precision) throws Exception {
        ResultSet variables = mock(ResultSet.class);
        when(statement.executeQuery("SHOW VARIABLES")).thenReturn(variables);
        when(variables.next()).thenReturn(true, false);
        when(variables.getString(1)).thenReturn("TimestampPrecision");
        when(variables.getString(2)).thenReturn(precision);
    }

    private static TestItem item(List<TestItem> items, String name) {
        for (TestItem item : items) {
            if (name.equals(item.getItem())) {
                return item;
            }
        }
        throw new AssertionError("Missing test item " + name + " in " + items);
    }

    private static IoTDBConfig config() {
        DataMap connection = DataMap.create();
        connection.put("host", "127.0.0.1");
        connection.put("port", "6667");
        connection.put("database", "demo");
        connection.put("user", "root");
        connection.put("password", "root");
        return IoTDBConfig.fromConnection(connection);
    }
}
