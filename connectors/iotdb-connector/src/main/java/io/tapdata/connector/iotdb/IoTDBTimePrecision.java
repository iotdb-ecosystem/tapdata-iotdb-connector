package io.tapdata.connector.iotdb;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Locale;

/**
 * The connector binds and reads time values as milliseconds. The 2.0.10 IoTDB
 * JDBC driver sends the raw millisecond value as server timestamp ticks, so a
 * microsecond or nanosecond server would silently store a value 1000x or
 * 1000000x too small. Detect the server setting before any write and reject
 * unsupported precisions.
 */
final class IoTDBTimePrecision {
    static final String MILLISECOND = "ms";

    private IoTDBTimePrecision() {
    }

    static void requireMillisecondPrecision(Connection connection) throws SQLException {
        String precision = detect(connection);
        if (!MILLISECOND.equals(precision)) {
            throw new SQLException(
                    "Apache IoTDB timestamp_precision=" + precision
                            + " is not supported by the TapData IoTDB connector; only millisecond"
                            + " (ms) precision is supported. Set timestamp_precision=ms in the"
                            + " IoTDB server configuration before using this connector.");
        }
    }

    static String detect(Connection connection) throws SQLException {
        SQLException showFailure = null;
        try {
            String precision = fromShowVariables(connection);
            if (precision != null) {
                return normalize(precision);
            }
        } catch (SQLException e) {
            showFailure = e;
        }
        try {
            return fromNowMagnitude(connection);
        } catch (SQLException e) {
            if (showFailure != null) {
                e.addSuppressed(showFailure);
            }
            throw new SQLException(
                    "Unable to determine Apache IoTDB timestamp_precision; only millisecond (ms)"
                            + " precision is supported: " + e.getMessage(), e);
        }
    }

    /**
     * SHOW VARIABLES is authoritative when the account has the SYSTEM
     * privilege. Ordinary read-only accounts may be denied, so the caller
     * falls back to the server clock magnitude.
     */
    private static String fromShowVariables(Connection connection) throws SQLException {
        try (Statement statement = connection.createStatement();
             ResultSet resultSet = statement.executeQuery("SHOW VARIABLES")) {
            while (resultSet.next()) {
                String name = resultSet.getString(1);
                if (name != null && "TimestampPrecision".equalsIgnoreCase(name.trim())) {
                    String value = resultSet.getString(2);
                    return value == null ? null : value.trim();
                }
            }
        }
        return null;
    }

    /**
     * SELECT now() returns server time in the configured precision. A
     * read-only user can usually query information_schema without SYSTEM
     * privileges. Classify the magnitude against the local clock; a 100x
     * guard band keeps millisecond, microsecond and nanosecond clocks
     * distinguishable even with modest clock skew.
     */
    private static String fromNowMagnitude(Connection connection) throws SQLException {
        try (Statement statement = connection.createStatement();
             ResultSet resultSet = statement.executeQuery(
                     "SELECT now() FROM information_schema.databases LIMIT 1")) {
            if (!resultSet.next()) {
                throw new SQLException(
                        "Apache IoTDB returned no value for now(); cannot determine"
                                + " timestamp_precision (only ms is supported)");
            }
            long value = resultSet.getLong(1);
            if (resultSet.wasNull()) {
                throw new SQLException(
                        "Apache IoTDB returned a NULL now(); cannot determine"
                                + " timestamp_precision (only ms is supported)");
            }
            long wall = Math.max(1L, Math.abs(System.currentTimeMillis()));
            long magnitude = Math.abs(value);
            int shifts = 0;
            while (magnitude > wall * 100L && shifts < 2) {
                magnitude /= 1000L;
                shifts++;
            }
            return shifts == 0 ? MILLISECOND : shifts == 1 ? "us" : "ns";
        }
    }

    private static String normalize(String precision) {
        String value = precision.trim().toLowerCase(Locale.ROOT);
        if ("ms".equals(value) || "millisecond".equals(value) || "milliseconds".equals(value)) {
            return MILLISECOND;
        }
        if ("us".equals(value) || "microsecond".equals(value) || "microseconds".equals(value)) {
            return "us";
        }
        if ("ns".equals(value) || "nanosecond".equals(value) || "nanoseconds".equals(value)) {
            return "ns";
        }
        return value;
    }
}
