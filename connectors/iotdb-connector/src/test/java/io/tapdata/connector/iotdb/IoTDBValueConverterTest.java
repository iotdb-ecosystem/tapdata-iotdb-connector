package io.tapdata.connector.iotdb;

import io.tapdata.entity.schema.value.DateTime;
import io.tapdata.entity.schema.value.TapBinaryValue;
import io.tapdata.entity.schema.value.TapDateTimeValue;
import io.tapdata.entity.schema.value.TapNumberValue;
import io.tapdata.entity.schema.value.TapStringValue;
import org.junit.jupiter.api.Test;

import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Collections;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class IoTDBValueConverterTest {
    private static final long BASE_MILLIS = 1767225600000L; // 2026-01-01T00:00:00Z

    @Test
    void convertsTimeValuesToEpochMillis() {
        assertEquals(BASE_MILLIS, IoTDBValueConverter.toEpochMillis(BASE_MILLIS, "time"));
        assertEquals(BASE_MILLIS, IoTDBValueConverter.toEpochMillis(
                new TapDateTimeValue(new DateTime(BASE_MILLIS)), "time"));
        assertEquals(BASE_MILLIS, IoTDBValueConverter.toEpochMillis(
                new DateTime(BASE_MILLIS), "time"));
        assertEquals(BASE_MILLIS, IoTDBValueConverter.toEpochMillis(
                new Timestamp(BASE_MILLIS), "time"));
        assertEquals(BASE_MILLIS, IoTDBValueConverter.toEpochMillis(
                Instant.ofEpochMilli(BASE_MILLIS), "time"));
        assertEquals(BASE_MILLIS, IoTDBValueConverter.toEpochMillis(
                LocalDateTime.of(2026, 1, 1, 0, 0), "time"));
        assertEquals(BASE_MILLIS, IoTDBValueConverter.toEpochMillis(
                String.valueOf(BASE_MILLIS), "time"));
        assertEquals(BASE_MILLIS, IoTDBValueConverter.toEpochMillis(
                "2026-01-01T00:00:00Z", "time"));
        assertEquals(BASE_MILLIS, IoTDBValueConverter.toEpochMillis(
                "2026-01-01 00:00:00", "time"));
    }

    @Test
    void rejectsInvalidTimeValues() {
        assertThrows(IllegalArgumentException.class,
                () -> IoTDBValueConverter.toEpochMillis(null, "time"));
        assertThrows(IllegalArgumentException.class,
                () -> IoTDBValueConverter.toEpochMillis(" ", "time"));
        assertThrows(IllegalArgumentException.class,
                () -> IoTDBValueConverter.toEpochMillis("not-a-time", "time"));
        assertThrows(IllegalArgumentException.class,
                () -> IoTDBValueConverter.toEpochMillis(1.5d, "time"));
    }

    @Test
    void convertsIntegerTypesExactly() {
        assertEquals(42, IoTDBValueConverter.toJdbcValue("INT32", 42L, "n"));
        assertEquals(42, IoTDBValueConverter.toJdbcValue("INT32", "42", "n"));
        assertEquals(42, IoTDBValueConverter.toJdbcValue(
                "INT32", new TapNumberValue(42.0d), "n"));
        assertEquals(Long.MAX_VALUE, IoTDBValueConverter.toJdbcValue(
                "INT64", BigInteger.valueOf(Long.MAX_VALUE), "n"));

        assertThrows(IllegalArgumentException.class,
                () -> IoTDBValueConverter.toJdbcValue("INT32", 1.5d, "n"));
        assertThrows(IllegalArgumentException.class,
                () -> IoTDBValueConverter.toJdbcValue("INT32", 2147483648L, "n"));
        assertThrows(IllegalArgumentException.class,
                () -> IoTDBValueConverter.toJdbcValue("INT32", "abc", "n"));
    }

    @Test
    void convertsFloatingPointAndBooleanValues() {
        assertEquals(1.5f, IoTDBValueConverter.toJdbcValue("FLOAT", "1.5", "n"));
        assertEquals(1.5d, IoTDBValueConverter.toJdbcValue("DOUBLE", 1.5f, "n"));
        assertEquals(Boolean.TRUE, IoTDBValueConverter.toJdbcValue("BOOLEAN", "true", "n"));
        assertEquals(Boolean.FALSE, IoTDBValueConverter.toJdbcValue("BOOLEAN", 0, "n"));
        assertThrows(IllegalArgumentException.class,
                () -> IoTDBValueConverter.toJdbcValue("FLOAT", "Infinity", "n"));
        assertThrows(IllegalArgumentException.class,
                () -> IoTDBValueConverter.toJdbcValue("BOOLEAN", "yes", "n"));
    }

    @Test
    void convertsTextBinaryAndTemporalValues() {
        assertEquals("42", IoTDBValueConverter.toJdbcValue("STRING", 42, "n"));
        assertEquals("42", IoTDBValueConverter.toJdbcValue(
                "STRING", new TapStringValue("42"), "n"));
        assertEquals("2026-01-01T00:00:00.000Z",
                IoTDBValueConverter.toJdbcValue("STRING", new DateTime(BASE_MILLIS), "n"));

        byte[] bytes = "hello".getBytes(StandardCharsets.UTF_8);
        assertArrayEquals(bytes, (byte[]) IoTDBValueConverter.toJdbcValue(
                "BLOB", new TapBinaryValue(bytes), "n"));
        assertArrayEquals(bytes, (byte[]) IoTDBValueConverter.toJdbcValue(
                "BLOB", "hello", "n"));

        assertEquals(new Timestamp(BASE_MILLIS),
                IoTDBValueConverter.toJdbcValue("TIMESTAMP", BASE_MILLIS, "n"));
        assertEquals(java.sql.Date.valueOf(LocalDate.of(2026, 1, 1)),
                IoTDBValueConverter.toJdbcValue("DATE", LocalDate.of(2026, 1, 1), "n"));
        assertEquals(null, IoTDBValueConverter.toJdbcValue("INT32", null, "n"));
    }

    @Test
    void validatesTags() {
        IoTDBValueConverter.validateTag("device-1", "device", "readings");
        IoTDBValueConverter.validateTag(1, "device", "readings");
        assertThrows(IllegalArgumentException.class,
                () -> IoTDBValueConverter.validateTag(null, "device", "readings"));
        assertThrows(IllegalArgumentException.class,
                () -> IoTDBValueConverter.validateTag(" ", "device", "readings"));
        assertThrows(IllegalArgumentException.class,
                () -> IoTDBValueConverter.validateTag(new byte[0], "device", "readings"));
        assertTrue(IoTDBValueConverter.unwrap(
                new io.tapdata.entity.schema.value.TapArrayValue(Collections.emptyList())) instanceof java.util.List);
    }
}
