package io.tapdata.connector.iotdb;

import io.tapdata.entity.schema.TapField;
import io.tapdata.entity.schema.TapTable;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Reads IoTDB Table-model metadata. Only metadata is read; this connector
 * never reads table rows and never executes DDL.
 */
class IoTDBMetadataReader {
    private final IoTDBConfig config;

    IoTDBMetadataReader(IoTDBConfig config) {
        this.config = config;
    }

    List<String> listTables(Connection connection) throws SQLException {
        return listTables(connection, config.getDatabase());
    }

    List<String> listTables(Connection connection, String database) throws SQLException {
        List<String> tables = new ArrayList<>();
        try (Statement statement = connection.createStatement();
             ResultSet resultSet = statement.executeQuery(IoTDBSqlBuilder.showTablesSql(database))) {
            while (resultSet.next()) {
                String table = stringValue(resultSet, "TableName", 1);
                if (table != null && !table.trim().isEmpty()) {
                    tables.add(table);
                }
            }
        }
        return tables;
    }

    TapTable readTable(Connection connection, String tableName) throws SQLException {
        TapTable tapTable = new TapTable(tableName);
        List<TapField> fields = readFields(connection, config.getDatabase(), tableName);
        if (fields.isEmpty()) {
            throw new SQLException(
                    "IoTDB table \"" + config.getDatabase() + "\".\"" + tableName
                            + "\" was not found or has no columns");
        }
        for (TapField field : fields) {
            tapTable.add(field);
        }
        return tapTable;
    }

    private List<TapField> readFields(Connection connection, String database, String tableName)
            throws SQLException {
        List<TapField> fields = new ArrayList<>();
        String timeField = config.getTimeField();
        try (Statement statement = connection.createStatement();
             ResultSet resultSet = statement.executeQuery(
                     IoTDBSqlBuilder.describeTableSql(database, tableName))) {
            while (resultSet.next()) {
                String name = stringValue(resultSet, "ColumnName", 1);
                String dataType = stringValue(resultSet, "DataType", 2);
                if (name == null || name.trim().isEmpty()) {
                    continue;
                }
                String normalizedType = dataType == null ? null : dataType.trim().toUpperCase(Locale.ROOT);
                boolean nullable = !(timeField != null && name.equalsIgnoreCase(timeField))
                        && !isTagField(name);
                fields.add(new TapField(name, normalizedType).nullable(nullable));
            }
        }
        return fields;
    }

    private boolean isTagField(String name) {
        if (config.getTagFields() == null) {
            return false;
        }
        for (String tagField : config.getTagFields()) {
            if (tagField != null && name.equalsIgnoreCase(tagField)) {
                return true;
            }
        }
        return false;
    }

    private static String stringValue(ResultSet resultSet, String label, int fallbackIndex)
            throws SQLException {
        try {
            String value = resultSet.getString(label);
            if (value != null) {
                return value;
            }
        } catch (SQLException ignored) {
            // Older IoTDB result schemas may use different labels; use the
            // positional fallback below.
        }
        return resultSet.getString(fallbackIndex);
    }
}
