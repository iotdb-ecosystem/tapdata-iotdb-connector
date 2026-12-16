package io.tapdata.connector.iotdb;

import io.tapdata.entity.schema.TapField;
import io.tapdata.entity.schema.TapTable;
import io.tapdata.entity.utils.DataMap;
import org.junit.jupiter.api.Test;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class IoTDBMetadataReaderTest {

    @Test
    void readsTableListAndColumnsWithNullableFlags() throws Exception {
        IoTDBConfig config = config();
        IoTDBMetadataReader reader = new IoTDBMetadataReader(config);
        Connection connection = mock(Connection.class);
        Statement tablesStatement = mock(Statement.class);
        ResultSet tables = mock(ResultSet.class);
        Statement describeStatement = mock(Statement.class);
        ResultSet columns = mock(ResultSet.class);

        when(connection.createStatement()).thenReturn(tablesStatement, describeStatement);
        when(tablesStatement.executeQuery("SHOW TABLES FROM \"demo\"")).thenReturn(tables);
        when(tables.next()).thenReturn(true, false);
        when(tables.getString("TableName")).thenReturn("readings");

        when(describeStatement.executeQuery("DESC \"demo\".\"readings\"")).thenReturn(columns);
        when(columns.next()).thenReturn(true, true, true, false);
        when(columns.getString("ColumnName")).thenReturn("time", "device", "value");
        when(columns.getString("DataType")).thenReturn("TIMESTAMP", "string", "DOUBLE");

        List<String> tableNames = reader.listTables(connection);
        TapTable table = reader.readTable(connection, "readings");

        assertEquals(Arrays.asList("readings"), tableNames);
        assertEquals(3, table.getNameFieldMap().size());
        TapField time = table.getNameFieldMap().get("time");
        TapField device = table.getNameFieldMap().get("device");
        TapField value = table.getNameFieldMap().get("value");
        assertEquals("TIMESTAMP", time.getDataType());
        assertEquals("STRING", device.getDataType());
        assertFalse(time.getNullable());
        assertFalse(device.getNullable());
        assertTrue(value.getNullable());
    }

    private static IoTDBConfig config() {
        DataMap connection = DataMap.create();
        connection.put("host", "127.0.0.1");
        connection.put("port", "6667");
        connection.put("database", "demo");
        connection.put("user", "root");
        connection.put("password", "root");
        DataMap node = DataMap.create();
        node.put("timeField", "time");
        node.put("tagFields", Arrays.asList("device"));
        return IoTDBConfig.from(connection, node);
    }
}
