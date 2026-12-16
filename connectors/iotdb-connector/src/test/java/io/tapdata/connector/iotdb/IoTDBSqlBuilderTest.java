package io.tapdata.connector.iotdb;

import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.Collections;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class IoTDBSqlBuilderTest {

    @Test
    void quotesAndQualifiesIdentifiers() {
        assertEquals("\"demo\"", IoTDBSqlBuilder.quoteIdentifier("demo"));
        assertEquals("\"we\"\"ird\"", IoTDBSqlBuilder.quoteIdentifier("we\"ird"));
        assertEquals("\"demo\".\"readings\"", IoTDBSqlBuilder.qualify("demo", "readings"));
        assertEquals("SHOW TABLES FROM \"demo\"", IoTDBSqlBuilder.showTablesSql("demo"));
        assertEquals("DESC \"demo\".\"readings\"",
                IoTDBSqlBuilder.describeTableSql("demo", "readings"));
    }

    @Test
    void buildsInsertWithPlaceholdersInColumnOrder() {
        String sql = IoTDBSqlBuilder.insertSql(
                "demo", "readings", Arrays.asList("time", "device", "location", "value"));
        assertEquals(
                "INSERT INTO \"demo\".\"readings\" "
                        + "(\"time\", \"device\", \"location\", \"value\") VALUES (?, ?, ?, ?)",
                sql);
    }

    @Test
    void rejectsBlankIdentifiersAndEmptyColumns() {
        assertThrows(IllegalArgumentException.class,
                () -> IoTDBSqlBuilder.quoteIdentifier(" "));
        assertThrows(IllegalArgumentException.class,
                () -> IoTDBSqlBuilder.insertSql("demo", "readings", Collections.emptyList()));
    }
}
