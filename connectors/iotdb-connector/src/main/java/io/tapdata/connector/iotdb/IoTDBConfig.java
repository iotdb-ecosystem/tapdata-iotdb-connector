package io.tapdata.connector.iotdb;

import io.tapdata.entity.simplify.TapSimplify;
import io.tapdata.entity.utils.DataMap;

import java.io.Serializable;
import java.lang.reflect.Array;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Connection and node settings for the IoTDB Table-model sink connector.
 *
 * <p>The connector writes into an existing IoTDB 2.x database and into existing
 * Table-model tables. The database is configured here and is used as the schema
 * qualifier of every INSERT statement. The time column and the device tag
 * columns are configured on the node because TapData does not carry IoTDB's
 * TIME/TAG/FIELD categories on ordinary relational fields.</p>
 */
public class IoTDBConfig implements Serializable {
    private static final long serialVersionUID = 1L;

    public static final int DEFAULT_PORT = 6667;

    private String host;
    private int port = DEFAULT_PORT;
    private String database;
    private String username;
    private String password = "";
    private String timeField;
    private List<String> tagFields = new ArrayList<>();

    public static IoTDBConfig fromConnection(DataMap connectionConfig) {
        IoTDBConfig config = new IoTDBConfig();
        if (connectionConfig != null) {
            config.host = trimToNull(connectionConfig.getString("host"));
            config.port = parsePort(connectionConfig.getObject("port"));
            config.database = trimToNull(connectionConfig.getString("database"));
            String user = trimToNull(connectionConfig.getString("user"));
            if (user == null) {
                user = trimToNull(connectionConfig.getString("username"));
            }
            config.username = user;
            String password = connectionConfig.getString("password");
            config.password = password == null ? "" : password;
        }
        config.validateConnection();
        return config;
    }

    public static IoTDBConfig from(DataMap connectionConfig, DataMap nodeConfig) {
        IoTDBConfig config = fromConnection(connectionConfig);
        config.applyNodeConfig(nodeConfig);
        return config;
    }

    public void applyNodeConfig(DataMap nodeConfig) {
        if (nodeConfig == null) {
            this.timeField = null;
            this.tagFields = new ArrayList<>();
        } else {
            this.timeField = trimToNull(nodeConfig.getString("timeField"));
            this.tagFields = parseStringList(nodeConfig.getObject("tagFields"));
        }
        validateNode();
    }

    private void validateConnection() {
        if (host == null) {
            throw new IllegalArgumentException("IoTDB host is required");
        }
        if (port < 1 || port > 65535) {
            throw new IllegalArgumentException("IoTDB port must be between 1 and 65535");
        }
        if (database == null) {
            throw new IllegalArgumentException("IoTDB database is required");
        }
        if (username == null) {
            throw new IllegalArgumentException("IoTDB user is required");
        }
    }

    private void validateNode() {
        if (timeField == null) {
            throw new IllegalArgumentException("IoTDB timeField is required");
        }
        if (tagFields == null || tagFields.isEmpty()) {
            throw new IllegalArgumentException("IoTDB tagFields requires at least one column");
        }
        Set<String> normalized = new HashSet<>();
        for (String tagField : tagFields) {
            if (tagField == null || tagField.trim().isEmpty()) {
                throw new IllegalArgumentException("IoTDB tagFields must not contain blank column names");
            }
            String key = tagField.toLowerCase(Locale.ROOT);
            if (key.equals(timeField.toLowerCase(Locale.ROOT))) {
                throw new IllegalArgumentException(
                        "IoTDB tagFields must not contain timeField \"" + timeField + "\"");
            }
            if (!normalized.add(key)) {
                throw new IllegalArgumentException(
                        "IoTDB tagFields contains duplicate column \"" + tagField + "\"");
            }
        }
    }

    public String getJdbcUrl() {
        String targetHost = host;
        if (targetHost.contains(":") && !targetHost.startsWith("[")) {
            targetHost = "[" + targetHost + "]";
        }
        return "jdbc:iotdb://" + targetHost + ":" + port + "?sql_dialect=table";
    }

    public String getHost() {
        return host;
    }

    public int getPort() {
        return port;
    }

    public String getDatabase() {
        return database;
    }

    public String getUsername() {
        return username;
    }

    public String getPassword() {
        return password;
    }

    public String getTimeField() {
        return timeField;
    }

    public List<String> getTagFields() {
        return Collections.unmodifiableList(tagFields);
    }

    private static int parsePort(Object rawPort) {
        if (rawPort == null) {
            return DEFAULT_PORT;
        }
        if (rawPort instanceof Number) {
            double value = ((Number) rawPort).doubleValue();
            if (Double.isNaN(value) || Double.isInfinite(value)
                    || value != Math.rint(value) || value < 1 || value > 65535) {
                throw new IllegalArgumentException("IoTDB port must be an integer between 1 and 65535");
            }
            return (int) value;
        }
        String text = String.valueOf(rawPort).trim();
        if (text.isEmpty()) {
            return DEFAULT_PORT;
        }
        try {
            int value = Integer.parseInt(text);
            if (value < 1 || value > 65535) {
                throw new IllegalArgumentException("IoTDB port must be between 1 and 65535");
            }
            return value;
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("IoTDB port must be an integer between 1 and 65535", e);
        }
    }

    private static List<String> parseStringList(Object raw) {
        List<String> result = new ArrayList<>();
        if (raw == null) {
            return result;
        }
        if (raw instanceof Iterable) {
            for (Object item : (Iterable<?>) raw) {
                if (item != null) {
                    result.add(String.valueOf(item).trim());
                }
            }
            return result;
        }
        if (raw.getClass().isArray()) {
            int length = Array.getLength(raw);
            for (int i = 0; i < length; i++) {
                Object item = Array.get(raw, i);
                if (item != null) {
                    result.add(String.valueOf(item).trim());
                }
            }
            return result;
        }
        String text = String.valueOf(raw).trim();
        if (text.isEmpty()) {
            return result;
        }
        if (text.startsWith("[")) {
            Object parsed = TapSimplify.fromJsonArray(text);
            if (parsed instanceof Iterable) {
                for (Object item : (Iterable<?>) parsed) {
                    if (item != null) {
                        result.add(String.valueOf(item).trim());
                    }
                }
                return result;
            }
        }
        for (String part : text.split(",")) {
            result.add(part.trim());
        }
        return result;
    }

    static String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
