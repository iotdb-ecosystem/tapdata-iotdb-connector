package io.tapdata.connector.iotdb;

import java.util.List;

/**
 * SQL helpers for the IoTDB Table model. Identifiers are always double quoted
 * and the dialect is enabled by sql_dialect=table in the JDBC URL.
 */
final class IoTDBSqlBuilder {
    private IoTDBSqlBuilder() {
    }

    static String quoteIdentifier(String identifier) {
        if (identifier == null || identifier.trim().isEmpty()) {
            throw new IllegalArgumentException("IoTDB identifier must not be blank");
        }
        String value = identifier;
        if (value.startsWith("\"") && value.endsWith("\"") && value.length() >= 2) {
            value = value.substring(1, value.length() - 1).replace("\"\"", "\"");
        }
        return "\"" + value.replace("\"", "\"\"") + "\"";
    }

    static String qualify(String database, String table) {
        return quoteIdentifier(database) + "." + quoteIdentifier(table);
    }

    static String showTablesSql(String database) {
        return "SHOW TABLES FROM " + quoteIdentifier(database);
    }

    static String describeTableSql(String database, String table) {
        return "DESC " + qualify(database, table);
    }

    static String insertSql(String database, String table, List<String> columns) {
        if (columns == null || columns.isEmpty()) {
            throw new IllegalArgumentException("IoTDB INSERT requires at least one column");
        }
        StringBuilder sql = new StringBuilder("INSERT INTO ")
                .append(qualify(database, table))
                .append(" (");
        StringBuilder placeholders = new StringBuilder();
        for (int i = 0; i < columns.size(); i++) {
            if (i > 0) {
                sql.append(", ");
                placeholders.append(", ");
            }
            sql.append(quoteIdentifier(columns.get(i)));
            placeholders.append('?');
        }
        sql.append(") VALUES (").append(placeholders).append(')');
        return sql.toString();
    }
}
