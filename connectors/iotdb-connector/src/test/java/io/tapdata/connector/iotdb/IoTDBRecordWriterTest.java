package io.tapdata.connector.iotdb;

import io.tapdata.entity.event.dml.TapDeleteRecordEvent;
import io.tapdata.entity.event.dml.TapInsertRecordEvent;
import io.tapdata.entity.event.dml.TapRecordEvent;
import io.tapdata.entity.event.dml.TapUpdateRecordEvent;
import io.tapdata.entity.schema.TapField;
import io.tapdata.entity.schema.TapTable;
import io.tapdata.entity.utils.DataMap;
import io.tapdata.pdk.apis.entity.WriteListResult;
import org.junit.jupiter.api.Test;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class IoTDBRecordWriterTest {

    @Test
    void writesInsertBatchWithTimeFirstAndCountsRows() throws Exception {
        Connection connection = mock(Connection.class);
        PreparedStatement statement = mock(PreparedStatement.class);
        when(connection.prepareStatement(anyString())).thenReturn(statement);
        when(statement.executeBatch()).thenReturn(new int[]{1, 1});

        AtomicReference<WriteListResult<TapRecordEvent>> result = new AtomicReference<>();
        IoTDBRecordWriter writer = new IoTDBRecordWriter(config(Arrays.asList("device", "location")));
        List<TapRecordEvent> events = Arrays.<TapRecordEvent>asList(
                insert(BASE_MILLIS, "d1", "loc", 1.5d),
                insert(BASE_MILLIS + 1, "d2", "loc2", 2.5d));

        writer.write(connection, table(), events, result::set);

        verify(connection).prepareStatement(
                "INSERT INTO \"demo\".\"readings\" "
                        + "(\"time\", \"value\", \"device\", \"location\") VALUES (?, ?, ?, ?)");
        verify(statement, times(2)).addBatch();
        verify(statement).executeBatch();
        verify(statement).setTimestamp(1, new Timestamp(BASE_MILLIS));
        verify(statement).setTimestamp(1, new Timestamp(BASE_MILLIS + 1));
        verify(statement).setDouble(2, 1.5d);
        verify(statement).setDouble(2, 2.5d);
        verify(statement).setString(3, "d1");
        verify(statement).setString(3, "d2");
        verify(statement).setString(4, "loc");
        verify(statement).setString(4, "loc2");
        assertEquals(2L, result.get().getInsertedCount());
    }

    @Test
    void rejectsUpdateAndDeleteBeforePreparingAStatement() throws Exception {
        Connection connection = mock(Connection.class);
        IoTDBRecordWriter writer = new IoTDBRecordWriter(config(Collections.singletonList("device")));
        AtomicReference<WriteListResult<TapRecordEvent>> result = new AtomicReference<>();

        TapUpdateRecordEvent update = new TapUpdateRecordEvent().init().table("readings")
                .after(record(BASE_MILLIS, "d1", "loc", 1.0d));
        IllegalArgumentException updateError = assertThrows(IllegalArgumentException.class,
                () -> writer.write(connection, table(), Collections.<TapRecordEvent>singletonList(update),
                        result::set));
        assertTrue(updateError.getMessage().contains("insert-only"));

        TapDeleteRecordEvent delete = new TapDeleteRecordEvent().init().table("readings")
                .before(record(BASE_MILLIS, "d1", "loc", 1.0d));
        assertThrows(IllegalArgumentException.class,
                () -> writer.write(connection, table(), Collections.<TapRecordEvent>singletonList(delete),
                        result::set));

        verify(connection, never()).prepareStatement(anyString());
        assertEquals(null, result.get());
    }

    @Test
    void rejectsMissingOrEmptyTagsWithoutWritingAnything() throws Exception {
        Connection connection = mock(Connection.class);
        IoTDBRecordWriter writer = new IoTDBRecordWriter(
                config(Arrays.asList("device", "location")));
        List<TapRecordEvent> events = new ArrayList<>();
        events.add(insert(BASE_MILLIS, "d1", "loc", 1.0d));
        events.add(insert(BASE_MILLIS + 1, "", "loc", 2.0d));

        assertThrows(IllegalArgumentException.class,
                () -> writer.write(connection, table(), events, ignored -> {
                }));
        verify(connection, never()).prepareStatement(anyString());

        events.clear();
        events.add(insertWithMissingTag(BASE_MILLIS, null, "loc", 1.0d, "device"));
        assertThrows(IllegalArgumentException.class,
                () -> writer.write(connection, table(), events, ignored -> {
                }));
        verify(connection, never()).prepareStatement(anyString());
    }

    @Test
    void rejectsMissingTimeValue() throws Exception {
        Connection connection = mock(Connection.class);
        IoTDBRecordWriter writer = new IoTDBRecordWriter(config(Collections.singletonList("device")));
        Map<String, Object> after = record(BASE_MILLIS, "d1", "loc", 1.0d);
        after.remove("time");
        TapInsertRecordEvent event = new TapInsertRecordEvent().init().table("readings").after(after);

        assertThrows(IllegalArgumentException.class,
                () -> writer.write(connection, table(),
                        Collections.<TapRecordEvent>singletonList(event), ignored -> {
                        }));
        verify(connection, never()).prepareStatement(anyString());
    }

    @Test
    void failsTheWholeBatchWhenSqlExecutionFails() throws Exception {
        Connection connection = mock(Connection.class);
        PreparedStatement statement = mock(PreparedStatement.class);
        when(connection.prepareStatement(anyString())).thenReturn(statement);
        when(statement.executeBatch()).thenThrow(new SQLException("server down"));
        AtomicReference<WriteListResult<TapRecordEvent>> result = new AtomicReference<>();

        IoTDBRecordWriter writer = new IoTDBRecordWriter(config(Collections.singletonList("device")));
        SQLException error = assertThrows(SQLException.class,
                () -> writer.write(connection, table(),
                        Collections.<TapRecordEvent>singletonList(insert(
                                BASE_MILLIS, "d1", "loc", 1.0d)), result::set));

        assertTrue(error.getMessage().contains("Failed to insert 1 row(s)"));
        assertTrue(error.getMessage().contains("server down"));
        assertEquals(null, result.get());
    }

    @Test
    void resolvesConfiguredTimeAndTagFieldsCaseInsensitively() throws Exception {
        Connection connection = mock(Connection.class);
        PreparedStatement statement = mock(PreparedStatement.class);
        when(connection.prepareStatement(anyString())).thenReturn(statement);
        when(statement.executeBatch()).thenReturn(new int[]{1});
        IoTDBRecordWriter writer = new IoTDBRecordWriter(config("TIME", Arrays.asList("Device")));
        AtomicReference<WriteListResult<TapRecordEvent>> result = new AtomicReference<>();

        writer.write(connection, table(),
                Collections.<TapRecordEvent>singletonList(insert(
                        BASE_MILLIS, "d1", "loc", 1.0d)), result::set);

        verify(connection).prepareStatement(
                "INSERT INTO \"demo\".\"readings\" "
                        + "(\"time\", \"value\", \"device\", \"location\") VALUES (?, ?, ?, ?)");
        assertEquals(1L, result.get().getInsertedCount());
    }

    @Test
    void rejectsUnknownConfiguredTagAndEmptyBatchIsNoop() throws Exception {
        Connection connection = mock(Connection.class);
        IoTDBRecordWriter missingTag = new IoTDBRecordWriter(
                config(Collections.singletonList("unknown")));
        assertThrows(IllegalArgumentException.class,
                () -> missingTag.write(connection, table(),
                        Collections.<TapRecordEvent>singletonList(insert(
                                BASE_MILLIS, "d1", "loc", 1.0d)), ignored -> {
                        }));
        verify(connection, never()).prepareStatement(anyString());

        AtomicReference<WriteListResult<TapRecordEvent>> result = new AtomicReference<>();
        new IoTDBRecordWriter(config(Collections.singletonList("device")))
                .write(null, table(), Collections.<TapRecordEvent>emptyList(), result::set);
        assertEquals(0L, result.get().getInsertedCount());
    }

    private static final long BASE_MILLIS = 1767225600000L;

    private static IoTDBConfig config(List<String> tags) {
        return config("time", tags);
    }

    private static IoTDBConfig config(String timeField, List<String> tags) {
        DataMap connection = DataMap.create();
        connection.put("host", "127.0.0.1");
        connection.put("port", "6667");
        connection.put("database", "demo");
        connection.put("user", "root");
        connection.put("password", "root");
        DataMap node = DataMap.create();
        node.put("timeField", timeField);
        node.put("tagFields", tags);
        return IoTDBConfig.from(connection, node);
    }

    private static TapTable table() {
        TapTable table = new TapTable("readings");
        table.add(new TapField("value", "DOUBLE"));
        table.add(new TapField("device", "STRING"));
        table.add(new TapField("time", "TIMESTAMP"));
        table.add(new TapField("location", "STRING"));
        return table;
    }

    private static TapInsertRecordEvent insert(long time, String device, String location, double value) {
        return new TapInsertRecordEvent().init().table("readings")
                .after(record(time, device, location, value));
    }

    private static TapInsertRecordEvent insertWithMissingTag(long time, String device, String location,
                                                              double value, String tagToRemove) {
        Map<String, Object> after = record(time, device, location, value);
        if (tagToRemove != null) {
            after.remove(tagToRemove);
        }
        return new TapInsertRecordEvent().init().table("readings").after(after);
    }

    private static Map<String, Object> record(long time, String device, String location, double value) {
        Map<String, Object> after = new HashMap<>();
        after.put("time", time);
        after.put("device", device);
        after.put("location", location);
        after.put("value", value);
        return after;
    }
}
