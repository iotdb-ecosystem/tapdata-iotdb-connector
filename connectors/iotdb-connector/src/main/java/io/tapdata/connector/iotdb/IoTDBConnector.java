package io.tapdata.connector.iotdb;

import io.tapdata.entity.codec.TapCodecsRegistry;
import io.tapdata.entity.event.dml.TapRecordEvent;
import io.tapdata.entity.logger.TapLogger;
import io.tapdata.entity.schema.TapTable;
import io.tapdata.entity.schema.value.ByteData;
import io.tapdata.entity.schema.value.TapArrayValue;
import io.tapdata.entity.schema.value.TapBinaryValue;
import io.tapdata.entity.schema.value.TapDateValue;
import io.tapdata.entity.schema.value.TapDateTimeValue;
import io.tapdata.entity.schema.value.TapJsonValue;
import io.tapdata.entity.schema.value.TapMapValue;
import io.tapdata.entity.schema.value.TapRawValue;
import io.tapdata.entity.schema.value.TapTimeValue;
import io.tapdata.entity.schema.value.TapYearValue;
import io.tapdata.entity.simplify.TapSimplify;
import io.tapdata.pdk.apis.TapConnector;
import io.tapdata.pdk.apis.annotations.TapConnectorClass;
import io.tapdata.pdk.apis.context.TapConnectionContext;
import io.tapdata.pdk.apis.context.TapConnectorContext;
import io.tapdata.pdk.apis.entity.ConnectionOptions;
import io.tapdata.pdk.apis.entity.TestItem;
import io.tapdata.pdk.apis.entity.WriteListResult;
import io.tapdata.pdk.apis.functions.ConnectorFunctions;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.Consumer;

/**
 * TapData PDK sink connector for Apache IoTDB 2.x Table-model tables.
 *
 * <p>It intentionally exposes only the write-record and read-only metadata
 * paths. Updates, deletes, DDL, source reads and CDC are not supported in this
 * first version, so the engine never receives an insert-only contract for
 * events that would silently lose data.</p>
 */
@TapConnectorClass("iotdb-spec.json")
public class IoTDBConnector implements TapConnector {
    private static final String TAG = TapLogger.getClassTag(IoTDBConnector.class);

    private final Object writeLock = new Object();
    private volatile boolean started;
    private IoTDBConfig config;
    private IoTDBJdbcClient jdbcClient;
    private IoTDBRecordWriter recordWriter;
    private IoTDBMetadataReader metadataReader;

    @Override
    public void init(TapConnectionContext connectionContext) throws Throwable {
        if (connectionContext == null) {
            throw new IllegalArgumentException("TapData connection context must not be null");
        }
        IoTDBConfig newConfig = IoTDBConfig.from(
                connectionContext.getConnectionConfig(), connectionContext.getNodeConfig());
        IoTDBJdbcClient newClient = new IoTDBJdbcClient(newConfig);
        try (Connection connection = newClient.openConnection()) {
            // Fail early when the configured database is unreachable, or when
            // the server would silently reinterpret millisecond values.
            IoTDBTimePrecision.requireMillisecondPrecision(connection);
        } catch (SQLException e) {
            newClient.close();
            throw e;
        }
        IoTDBJdbcClient previousClient = this.jdbcClient;
        if (previousClient != null) {
            previousClient.close();
        }
        this.config = newConfig;
        this.jdbcClient = newClient;
        this.recordWriter = new IoTDBRecordWriter(newConfig);
        this.metadataReader = new IoTDBMetadataReader(newConfig);
        this.started = true;
        TapLogger.debug(TAG, "Initialized IoTDB sink for database \"{}\"", newConfig.getDatabase());
    }

    @Override
    public void stop(TapConnectionContext connectionContext) throws Throwable {
        this.started = false;
        IoTDBJdbcClient client = this.jdbcClient;
        this.jdbcClient = null;
        this.recordWriter = null;
        this.metadataReader = null;
        if (client != null) {
            client.close();
        }
    }

    @Override
    public ConnectionOptions connectionTest(TapConnectionContext connectionContext,
                                            Consumer<TestItem> consumer) throws Throwable {
        ConnectionOptions options = ConnectionOptions.create();
        try {
            IoTDBConfig testConfig = IoTDBConfig.fromConnection(
                    connectionContext == null ? null : connectionContext.getConnectionConfig());
            options.connectionString(testConfig.getJdbcUrl());
            return new IoTDBConnectionTester(
                    testConfig, new IoTDBJdbcClient(testConfig)).test(consumer);
        } catch (Throwable throwable) {
            if (consumer != null) {
                consumer.accept(new TestItem(
                        TestItem.ITEM_CONNECTION, TestItem.RESULT_FAILED, message(throwable)));
            }
            return options;
        }
    }

    @Override
    public void discoverSchema(TapConnectionContext connectionContext, List<String> tables,
                               int tableSize, Consumer<List<TapTable>> consumer) throws Throwable {
        ensureStarted();
        IoTDBMetadataReader reader = this.metadataReader;
        try (Connection connection = jdbcClient.openConnection()) {
            List<String> availableTables = reader.listTables(connection);
            if (tables != null && !tables.isEmpty()) {
                Set<String> requested = new HashSet<>();
                for (String table : tables) {
                    if (table != null && !table.trim().isEmpty()) {
                        requested.add(table.trim().toLowerCase(Locale.ROOT));
                    }
                }
                List<String> filtered = new ArrayList<>();
                for (String availableTable : availableTables) {
                    if (requested.contains(availableTable.toLowerCase(Locale.ROOT))) {
                        filtered.add(availableTable);
                    }
                }
                availableTables = filtered;
            }
            int batchSize = tableSize > 0 ? tableSize : Integer.MAX_VALUE;
            List<TapTable> batch = new ArrayList<>();
            for (String tableName : availableTables) {
                batch.add(reader.readTable(connection, tableName));
                if (batch.size() >= batchSize) {
                    if (consumer != null) {
                        consumer.accept(batch);
                    }
                    batch = new ArrayList<>();
                }
            }
            if (!batch.isEmpty() && consumer != null) {
                consumer.accept(batch);
            }
        }
    }

    @Override
    public int tableCount(TapConnectionContext connectionContext) throws Throwable {
        ensureStarted();
        try (Connection connection = jdbcClient.openConnection()) {
            return metadataReader.listTables(connection).size();
        }
    }

    @Override
    public void registerCapabilities(ConnectorFunctions connectorFunctions,
                                     TapCodecsRegistry codecRegistry) {
        connectorFunctions.supportWriteRecord(this::writeRecord);

        codecRegistry.registerFromTapValue(TapDateTimeValue.class, "TIMESTAMP",
                tapValue -> tapValue == null || tapValue.getValue() == null
                        ? null : tapValue.getValue());
        codecRegistry.registerFromTapValue(TapDateValue.class, "DATE",
                tapValue -> tapValue == null || tapValue.getValue() == null
                        ? null : tapValue.getValue().toSqlDate());
        codecRegistry.registerFromTapValue(TapTimeValue.class, "STRING",
                tapValue -> tapValue == null || tapValue.getValue() == null
                        ? null : tapValue.getValue().toTimeStr());
        codecRegistry.registerFromTapValue(TapYearValue.class, "INT32",
                tapValue -> tapValue == null || tapValue.getValue() == null
                        ? null : tapValue.getValue().toZonedDateTime().getYear());
        codecRegistry.registerFromTapValue(TapBinaryValue.class, "BLOB", tapValue -> {
            if (tapValue == null) {
                return null;
            }
            ByteData byteData = tapValue.getValue();
            return byteData == null ? null : byteData.getValue();
        });
        codecRegistry.registerFromTapValue(TapMapValue.class, "STRING",
                tapValue -> tapValue == null || tapValue.getValue() == null
                        ? null : TapSimplify.toJson(tapValue.getValue()));
        codecRegistry.registerFromTapValue(TapArrayValue.class, "STRING",
                tapValue -> tapValue == null || tapValue.getValue() == null
                        ? null : TapSimplify.toJson(tapValue.getValue()));
        codecRegistry.registerFromTapValue(TapJsonValue.class, "STRING",
                tapValue -> tapValue == null ? null : tapValue.getValue());
        codecRegistry.registerFromTapValue(TapRawValue.class, "STRING",
                tapValue -> rawToText(tapValue == null ? null : tapValue.getValue()));
    }

    private void writeRecord(TapConnectorContext connectorContext,
                             List<TapRecordEvent> recordEvents, TapTable tapTable,
                             Consumer<WriteListResult<TapRecordEvent>> consumer) throws Throwable {
        ensureStarted();
        IoTDBRecordWriter writer = this.recordWriter;
        IoTDBJdbcClient client = this.jdbcClient;
        if (writer == null || client == null) {
            throw new IllegalStateException("IoTDB connector is not initialized");
        }
        synchronized (writeLock) {
            if (recordEvents == null || recordEvents.isEmpty()) {
                writer.write(null, tapTable, recordEvents, consumer);
                return;
            }
            Connection connection = client.writeConnection();
            try {
                writer.write(connection, tapTable, recordEvents, consumer);
            } catch (SQLException e) {
                client.invalidateWriteConnection();
                throw e;
            }
        }
    }

    private void ensureStarted() {
        if (!started || jdbcClient == null) {
            throw new IllegalStateException("IoTDB connector is not initialized");
        }
    }

    private static String rawToText(Object raw) {
        if (raw == null) {
            return null;
        }
        if (raw instanceof java.util.Map || raw instanceof List) {
            return TapSimplify.toJson(raw);
        }
        return String.valueOf(raw);
    }

    private static String message(Throwable throwable) {
        String message = throwable.getMessage();
        return message == null || message.trim().isEmpty()
                ? throwable.getClass().getName() : message;
    }
}
