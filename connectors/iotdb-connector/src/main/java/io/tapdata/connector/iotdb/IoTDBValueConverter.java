package io.tapdata.connector.iotdb;

import io.tapdata.entity.schema.value.ByteData;
import io.tapdata.entity.schema.value.DateTime;
import io.tapdata.entity.schema.value.TapValue;
import io.tapdata.entity.simplify.TapSimplify;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Converts TapData values into values accepted by IoTDB Table-model JDBC
 * parameters. Integer conversions are checked so that a silent truncation or
 * overflow never becomes a written value.
 */
final class IoTDBValueConverter {
    private IoTDBValueConverter() {
    }

    static long toEpochMillis(Object value, String fieldName) {
        Object unwrapped = unwrap(value);
        if (unwrapped == null) {
            throw new IllegalArgumentException(
                    "IoTDB time field \"" + fieldName + "\" must not be null");
        }
        if (unwrapped instanceof DateTime) {
            return ((DateTime) unwrapped).toEpochMilli();
        }
        if (unwrapped instanceof Date) {
            return ((Date) unwrapped).getTime();
        }
        if (unwrapped instanceof Instant) {
            return ((Instant) unwrapped).toEpochMilli();
        }
        if (unwrapped instanceof ZonedDateTime) {
            return ((ZonedDateTime) unwrapped).toInstant().toEpochMilli();
        }
        if (unwrapped instanceof OffsetDateTime) {
            return ((OffsetDateTime) unwrapped).toInstant().toEpochMilli();
        }
        if (unwrapped instanceof LocalDateTime) {
            return ((LocalDateTime) unwrapped).toInstant(ZoneOffset.UTC).toEpochMilli();
        }
        if (unwrapped instanceof LocalDate) {
            return ((LocalDate) unwrapped).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli();
        }
        if (unwrapped instanceof Number) {
            return exactLong(unwrapped, fieldName);
        }
        if (unwrapped instanceof CharSequence) {
            return parseTimeString(unwrapped.toString(), fieldName);
        }
        throw new IllegalArgumentException(
                "Unsupported IoTDB time value for \"" + fieldName + "\": "
                        + unwrapped.getClass().getName());
    }

    static void validateTag(Object value, String columnName, String tableName) {
        Object unwrapped = unwrap(value);
        if (unwrapped == null) {
            throw new IllegalArgumentException(
                    "IoTDB tag column \"" + columnName + "\" must not be null in table \""
                            + tableName + "\"");
        }
        if (unwrapped instanceof CharSequence && unwrapped.toString().trim().isEmpty()) {
            throw new IllegalArgumentException(
                    "IoTDB tag column \"" + columnName + "\" must not be empty in table \""
                            + tableName + "\"");
        }
        if (unwrapped instanceof byte[] && ((byte[]) unwrapped).length == 0) {
            throw new IllegalArgumentException(
                    "IoTDB tag column \"" + columnName + "\" must not be empty in table \""
                            + tableName + "\"");
        }
    }

    static Object toJdbcValue(String dataType, Object value, String columnName) {
        Object unwrapped = unwrap(value);
        if (unwrapped == null) {
            return null;
        }
        String type = normalizeType(dataType);
        switch (type) {
            case "BOOLEAN":
            case "BOOL":
                return toBoolean(unwrapped, columnName);
            case "INT32":
            case "INT":
            case "INTEGER":
                return toInt(unwrapped, columnName);
            case "INT64":
            case "BIGINT":
            case "LONG":
                return exactLong(unwrapped, columnName);
            case "FLOAT":
            case "FLOAT32":
                return toFloat(unwrapped, columnName);
            case "DOUBLE":
            case "FLOAT64":
                return toDouble(unwrapped, columnName);
            case "STRING":
            case "TEXT":
            case "VARCHAR":
            case "CLOB":
                return toText(unwrapped);
            case "BLOB":
            case "BINARY":
            case "VARBINARY":
                return toBytes(unwrapped, columnName);
            case "TIMESTAMP":
            case "DATETIME":
                return new Timestamp(toEpochMillis(unwrapped, columnName));
            case "DATE":
                return toDateValue(unwrapped, columnName);
            default:
                return coerceUnknown(unwrapped);
        }
    }

    static void bind(PreparedStatement statement, int index, Object value) throws SQLException {
        if (value == null) {
            statement.setObject(index, null);
        } else if (value instanceof Timestamp) {
            statement.setTimestamp(index, (Timestamp) value);
        } else if (value instanceof java.sql.Date) {
            statement.setDate(index, (java.sql.Date) value);
        } else if (value instanceof Boolean) {
            statement.setBoolean(index, (Boolean) value);
        } else if (value instanceof Integer) {
            statement.setInt(index, (Integer) value);
        } else if (value instanceof Long) {
            statement.setLong(index, (Long) value);
        } else if (value instanceof Float) {
            statement.setFloat(index, (Float) value);
        } else if (value instanceof Double) {
            statement.setDouble(index, (Double) value);
        } else if (value instanceof String) {
            statement.setString(index, (String) value);
        } else if (value instanceof byte[]) {
            statement.setBytes(index, (byte[]) value);
        } else if (value instanceof BigDecimal) {
            statement.setBigDecimal(index, (BigDecimal) value);
        } else if (value instanceof BigInteger) {
            statement.setBigDecimal(index, new BigDecimal((BigInteger) value));
        } else if (value instanceof Short || value instanceof Byte) {
            statement.setInt(index, ((Number) value).intValue());
        } else {
            statement.setObject(index, value);
        }
    }

    static Object unwrap(Object value) {
        Object current = value;
        if (current instanceof TapValue) {
            current = ((TapValue<?, ?>) current).getValue();
        }
        if (current instanceof ByteData) {
            current = ((ByteData) current).getValue();
        }
        return current;
    }

    private static Object coerceUnknown(Object value) {
        if (value instanceof DateTime) {
            return new Timestamp(((DateTime) value).toEpochMilli());
        }
        if (value instanceof Date) {
            return new Timestamp(((Date) value).getTime());
        }
        if (value instanceof Map || value instanceof List) {
            return TapSimplify.toJson(value);
        }
        return value;
    }

    private static boolean toBoolean(Object value, String columnName) {
        if (value instanceof Boolean) {
            return (Boolean) value;
        }
        if (value instanceof Number) {
            BigDecimal decimal = toBigDecimal(value, columnName);
            if (decimal.compareTo(BigDecimal.ZERO) == 0) {
                return false;
            }
            if (decimal.compareTo(BigDecimal.ONE) == 0) {
                return true;
            }
            throw invalid(columnName, value, "BOOLEAN");
        }
        if (value instanceof CharSequence) {
            String text = value.toString().trim();
            if ("true".equalsIgnoreCase(text) || "1".equals(text)) {
                return true;
            }
            if ("false".equalsIgnoreCase(text) || "0".equals(text)) {
                return false;
            }
            throw invalid(columnName, value, "BOOLEAN");
        }
        throw invalid(columnName, value, "BOOLEAN");
    }

    private static int toInt(Object value, String columnName) {
        long longValue = exactLong(value, columnName);
        if (longValue < Integer.MIN_VALUE || longValue > Integer.MAX_VALUE) {
            throw new IllegalArgumentException(
                    "IoTDB column \"" + columnName + "\" is INT32 but value " + value
                            + " is outside its range");
        }
        return (int) longValue;
    }

    private static long exactLong(Object value, String columnName) {
        BigDecimal decimal = toBigDecimal(value, columnName);
        BigInteger integer;
        try {
            integer = decimal.toBigIntegerExact();
        } catch (ArithmeticException e) {
            throw new IllegalArgumentException(
                    "IoTDB column \"" + columnName + "\" requires an integer but received " + value, e);
        }
        if (integer.compareTo(BigInteger.valueOf(Long.MIN_VALUE)) < 0
                || integer.compareTo(BigInteger.valueOf(Long.MAX_VALUE)) > 0) {
            throw new IllegalArgumentException(
                    "IoTDB column \"" + columnName + "\" is outside the INT64 range: " + value);
        }
        return integer.longValue();
    }

    private static BigDecimal toBigDecimal(Object value, String columnName) {
        if (value instanceof BigDecimal) {
            return (BigDecimal) value;
        }
        if (value instanceof BigInteger) {
            return new BigDecimal((BigInteger) value);
        }
        if (value instanceof Byte || value instanceof Short
                || value instanceof Integer || value instanceof Long) {
            return BigDecimal.valueOf(((Number) value).longValue());
        }
        if (value instanceof Float || value instanceof Double) {
            double number = ((Number) value).doubleValue();
            if (Double.isNaN(number) || Double.isInfinite(number)) {
                throw invalid(columnName, value, "integer");
            }
            return new BigDecimal(number);
        }
        if (value instanceof CharSequence) {
            try {
                return new BigDecimal(value.toString().trim());
            } catch (NumberFormatException e) {
                throw new IllegalArgumentException(
                        "IoTDB column \"" + columnName + "\" requires a number but received \"" + value + "\"",
                        e);
            }
        }
        throw invalid(columnName, value, "number");
    }

    private static float toFloat(Object value, String columnName) {
        double number;
        if (value instanceof Number) {
            number = ((Number) value).doubleValue();
        } else if (value instanceof CharSequence) {
            try {
                number = Double.parseDouble(value.toString().trim());
            } catch (NumberFormatException e) {
                throw invalid(columnName, value, "FLOAT");
            }
        } else {
            throw invalid(columnName, value, "FLOAT");
        }
        float result = (float) number;
        if (Float.isInfinite(result)) {
            throw new IllegalArgumentException(
                    "IoTDB column \"" + columnName + "\" is outside the FLOAT range: " + value);
        }
        return result;
    }

    private static double toDouble(Object value, String columnName) {
        double number;
        if (value instanceof Number) {
            number = ((Number) value).doubleValue();
        } else if (value instanceof CharSequence) {
            try {
                number = Double.parseDouble(value.toString().trim());
            } catch (NumberFormatException e) {
                throw invalid(columnName, value, "DOUBLE");
            }
        } else {
            throw invalid(columnName, value, "DOUBLE");
        }
        if (Double.isInfinite(number)) {
            throw new IllegalArgumentException(
                    "IoTDB column \"" + columnName + "\" is outside the DOUBLE range: " + value);
        }
        return number;
    }

    private static String toText(Object value) {
        if (value instanceof byte[]) {
            return new String((byte[]) value, StandardCharsets.UTF_8);
        }
        if (value instanceof DateTime) {
            return ((DateTime) value).toISOString();
        }
        if (value instanceof Date) {
            return new DateTime(((Date) value).getTime()).toISOString();
        }
        if (value instanceof Map || value instanceof List) {
            return TapSimplify.toJson(value);
        }
        return String.valueOf(value);
    }

    private static byte[] toBytes(Object value, String columnName) {
        if (value instanceof byte[]) {
            return (byte[]) value;
        }
        if (value instanceof CharSequence) {
            return value.toString().getBytes(StandardCharsets.UTF_8);
        }
        throw invalid(columnName, value, "BLOB");
    }

    private static java.sql.Date toDateValue(Object value, String columnName) {
        if (value instanceof java.sql.Date) {
            return (java.sql.Date) value;
        }
        if (value instanceof LocalDate) {
            return java.sql.Date.valueOf((LocalDate) value);
        }
        if (value instanceof LocalDateTime) {
            return java.sql.Date.valueOf(((LocalDateTime) value).toLocalDate());
        }
        if (value instanceof DateTime) {
            return ((DateTime) value).toSqlDate();
        }
        if (value instanceof Date) {
            return new java.sql.Date(((Date) value).getTime());
        }
        if (value instanceof Instant) {
            return new java.sql.Date(((Instant) value).toEpochMilli());
        }
        if (value instanceof ZonedDateTime) {
            return new java.sql.Date(((ZonedDateTime) value).toInstant().toEpochMilli());
        }
        if (value instanceof OffsetDateTime) {
            return new java.sql.Date(((OffsetDateTime) value).toInstant().toEpochMilli());
        }
        if (value instanceof Number) {
            return new java.sql.Date(exactLong(value, columnName));
        }
        if (value instanceof CharSequence) {
            String text = value.toString().trim();
            try {
                return java.sql.Date.valueOf(LocalDate.parse(text));
            } catch (RuntimeException ignored) {
                return new java.sql.Date(toEpochMillis(text, columnName));
            }
        }
        throw invalid(columnName, value, "DATE");
    }

    private static long parseTimeString(String raw, String fieldName) {
        String text = raw.trim();
        if (text.isEmpty()) {
            throw new IllegalArgumentException(
                    "IoTDB time field \"" + fieldName + "\" must not be empty");
        }
        try {
            return exactLong(text, fieldName);
        } catch (IllegalArgumentException ignored) {
            // Not an epoch-millisecond string; try the supported textual forms below.
        }
        try {
            return Instant.parse(text).toEpochMilli();
        } catch (RuntimeException ignored) {
            // Continue.
        }
        try {
            return OffsetDateTime.parse(text).toInstant().toEpochMilli();
        } catch (RuntimeException ignored) {
            // Continue.
        }
        try {
            return ZonedDateTime.parse(text).toInstant().toEpochMilli();
        } catch (RuntimeException ignored) {
            // Continue.
        }
        String normalized = text.indexOf(' ') >= 0 ? text.replace(' ', 'T') : text;
        try {
            return OffsetDateTime.parse(normalized).toInstant().toEpochMilli();
        } catch (RuntimeException ignored) {
            // Continue.
        }
        try {
            return LocalDateTime.parse(normalized).toInstant(ZoneOffset.UTC).toEpochMilli();
        } catch (RuntimeException ignored) {
            // Continue.
        }
        try {
            return LocalDate.parse(text).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli();
        } catch (RuntimeException ignored) {
            // Continue.
        }
        throw new IllegalArgumentException(
                "Unsupported IoTDB time value for \"" + fieldName + "\": \"" + raw
                        + "\". Use epoch milliseconds or an ISO-8601 timestamp.");
    }

    private static String normalizeType(String dataType) {
        if (dataType == null) {
            return "";
        }
        String normalized = dataType.trim().toUpperCase(Locale.ROOT);
        int parameterIndex = normalized.indexOf('(');
        if (parameterIndex >= 0) {
            normalized = normalized.substring(0, parameterIndex).trim();
        }
        return normalized;
    }

    private static IllegalArgumentException invalid(String columnName, Object value, String targetType) {
        return new IllegalArgumentException(
                "IoTDB column \"" + columnName + "\" cannot convert value \"" + value
                        + "\" (" + value.getClass().getName() + ") to " + targetType);
    }
}
