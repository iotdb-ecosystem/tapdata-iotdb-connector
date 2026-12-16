package io.tapdata.connector.iotdb;

import io.tapdata.entity.logger.TapLogger;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;

/**
 * Small JDBC connection helper. Metadata and connection tests use short-lived
 * connections; write batches share one lazily opened connection so that the
 * connector does not open a TCP connection for every TapData write call.
 */
class IoTDBJdbcClient {
    private static final String TAG = TapLogger.getClassTag(IoTDBJdbcClient.class);
    static final String DRIVER_CLASS = "org.apache.iotdb.jdbc.IoTDBDriver";

    private final IoTDBConfig config;
    private Connection writeConnection;

    IoTDBJdbcClient(IoTDBConfig config) {
        this.config = config;
    }

    Connection openConnection() throws SQLException {
        ensureDriverLoaded();
        TapLogger.debug(TAG, "Opening IoTDB JDBC connection to {}", config.getJdbcUrl());
        String password = config.getPassword() == null ? "" : config.getPassword();
        return DriverManager.getConnection(config.getJdbcUrl(), config.getUsername(), password);
    }

    synchronized Connection writeConnection() throws SQLException {
        if (writeConnection == null || writeConnection.isClosed()) {
            writeConnection = openConnection();
        }
        return writeConnection;
    }

    synchronized void invalidateWriteConnection() {
        closeQuietly(writeConnection);
        writeConnection = null;
    }

    synchronized void close() {
        closeQuietly(writeConnection);
        writeConnection = null;
    }

    String getJdbcUrl() {
        return config.getJdbcUrl();
    }

    private static void ensureDriverLoaded() throws SQLException {
        try {
            Class.forName(DRIVER_CLASS);
        } catch (ClassNotFoundException e) {
            throw new SQLException(
                    "IoTDB JDBC driver class " + DRIVER_CLASS + " was not found on the connector classpath", e);
        }
    }

    private static void closeQuietly(Connection connection) {
        if (connection == null) {
            return;
        }
        try {
            connection.close();
        } catch (SQLException e) {
            TapLogger.warn(TAG, "Failed to close IoTDB JDBC connection: {}", e.getMessage());
        }
    }
}
