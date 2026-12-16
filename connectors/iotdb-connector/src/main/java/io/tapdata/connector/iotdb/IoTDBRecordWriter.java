package io.tapdata.connector.iotdb;

import io.tapdata.entity.event.dml.TapInsertRecordEvent;
import io.tapdata.entity.event.dml.TapRecordEvent;
import io.tapdata.entity.logger.TapLogger;
import io.tapdata.entity.schema.TapField;
import io.tapdata.entity.schema.TapTable;
import io.tapdata.pdk.apis.entity.WriteListResult;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

/**
 * Builds and executes one insert batch for an IoTDB Table-model table.
 *
 * <p>Only insert events are accepted. A batch is validated completely before
 * the first JDBC statement is prepared, so an update/delete event, a missing
 * time value, or a null/empty tag fails the batch without reporting a partial
 * success. IoTDB does not provide a transaction across the JDBC batch, so a
 * JDBC failure may leave earlier rows applied; the error is still propagated
 * and retrying the whole batch is idempotent for the same TIME+TAG row key.</p>
 */
class IoTDBRecordWriter {
    private static final String TAG = TapLogger.getClassTag(IoTDBRecordWriter.class);

    private final IoTDBConfig config;

    IoTDBRecordWriter(IoTDBConfig config) {
        this.config = config;
    }

    void write(Connection connection, TapTable table, List<TapRecordEvent> events,
               Consumer<WriteListResult<TapRecordEvent>> consumer) throws SQLException {
        if (events == null) {
            throw new IllegalArgumentException("IoTDB write events must not be null");
        }
        if (events.isEmpty()) {
            if (consumer != null) {
                consumer.accept(new WriteListResult<TapRecordEvent>().insertedCount(0));
            }
            return;
        }
        if (connection == null) {
            throw new IllegalArgumentException("IoTDB write connection must not be null");
        }
        if (table == null) {
            throw new IllegalArgumentException("IoTDB target table must not be null");
        }
        LinkedHashMap<String, TapField> fieldMap = table.getNameFieldMap();
        if (fieldMap == null || fieldMap.isEmpty()) {
            throw new IllegalArgumentException("IoTDB target table has no fields");
        }

        String tableName = IoTDBConfig.trimToNull(table.getId());
        if (tableName == null) {
            tableName = IoTDBConfig.trimToNull(table.getName());
        }
        if (tableName == null) {
            throw new IllegalArgumentException("IoTDB target table name must not be blank");
        }

        String timeField = resolveField(config.getTimeField(), fieldMap, "timeField");
        Set<String> tagFields = new HashSet<>();
        for (String configuredTag : config.getTagFields()) {
            String resolvedTag = resolveField(configuredTag, fieldMap, "tagFields");
            if (resolvedTag.equals(timeField)) {
                throw new IllegalArgumentException(
                        "IoTDB tagFields must not contain timeField \"" + timeField + "\"");
            }
            if (!tagFields.add(resolvedTag)) {
                throw new IllegalArgumentException(
                        "IoTDB tagFields contains duplicate column \"" + resolvedTag + "\"");
            }
        }

        List<String> columns = new ArrayList<>(fieldMap.size());
        columns.add(timeField);
        for (String fieldName : fieldMap.keySet()) {
            if (!fieldName.equals(timeField)) {
                columns.add(fieldName);
            }
        }

        List<Object[]> rows = new ArrayList<>(events.size());
        for (TapRecordEvent event : events) {
            if (!(event instanceof TapInsertRecordEvent)) {
                throw new IllegalArgumentException(
                        "IoTDB connector is insert-only; received " + describeEvent(event));
            }
            Map<String, Object> after = ((TapInsertRecordEvent) event).getAfter();
            if (after == null) {
                throw new IllegalArgumentException(
                        "IoTDB insert event has no after record for table \"" + tableName + "\"");
            }
            Object[] row = new Object[columns.size()];
            row[0] = new Timestamp(IoTDBValueConverter.toEpochMillis(
                    after.get(timeField), timeField));
            for (int i = 1; i < columns.size(); i++) {
                String column = columns.get(i);
                Object value = after.get(column);
                if (tagFields.contains(column)) {
                    IoTDBValueConverter.validateTag(value, column, tableName);
                }
                row[i] = IoTDBValueConverter.toJdbcValue(
                        fieldMap.get(column).getDataType(), value, column);
            }
            rows.add(row);
        }

        String sql = IoTDBSqlBuilder.insertSql(config.getDatabase(), tableName, columns);
        TapLogger.debug(TAG, "Inserting {} row(s) into IoTDB table {}.{}",
                rows.size(), config.getDatabase(), tableName);
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            for (Object[] row : rows) {
                for (int i = 0; i < row.length; i++) {
                    IoTDBValueConverter.bind(statement, i + 1, row[i]);
                }
                statement.addBatch();
            }
            statement.executeBatch();
        } catch (SQLException e) {
            throw new SQLException(
                    "Failed to insert " + rows.size() + " row(s) into IoTDB table \""
                            + config.getDatabase() + "\".\"" + tableName + "\": " + e.getMessage(), e);
        }
        if (consumer != null) {
            consumer.accept(new WriteListResult<TapRecordEvent>().insertedCount(rows.size()));
        }
    }

    private static String resolveField(String configuredName, Map<String, TapField> fieldMap,
                                       String optionName) {
        if (configuredName == null || configuredName.trim().isEmpty()) {
            throw new IllegalArgumentException("IoTDB " + optionName + " must not be blank");
        }
        String name = configuredName.trim();
        if (fieldMap.containsKey(name)) {
            return name;
        }
        String match = null;
        for (String candidate : fieldMap.keySet()) {
            if (candidate.equalsIgnoreCase(name)) {
                if (match != null) {
                    throw new IllegalArgumentException(
                            "IoTDB " + optionName + " \"" + name
                                    + "\" matches more than one target field");
                }
                match = candidate;
            }
        }
        if (match == null) {
            throw new IllegalArgumentException(
                    "IoTDB " + optionName + " \"" + name
                            + "\" is not present in the target table");
        }
        return match;
    }

    private static String describeEvent(TapRecordEvent event) {
        if (event == null) {
            return "null event";
        }
        String simpleName = event.getClass().getSimpleName();
        return simpleName.isEmpty() ? event.getClass().getName() : simpleName;
    }
}
