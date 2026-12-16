package io.tapdata.connector.iotdb;

import org.junit.jupiter.api.Test;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class IoTDBTimePrecisionTest {

    @Test
    void detectsMillisecondPrecisionFromShowVariables() throws Exception {
        Connection connection = mock(Connection.class);
        Statement statement = mock(Statement.class);
        ResultSet variables = mock(ResultSet.class);
        when(connection.createStatement()).thenReturn(statement);
        when(statement.executeQuery("SHOW VARIABLES")).thenReturn(variables);
        when(variables.next()).thenReturn(true, false);
        when(variables.getString(1)).thenReturn("TimestampPrecision");
        when(variables.getString(2)).thenReturn("ms");

        assertEquals("ms", IoTDBTimePrecision.detect(connection));
        assertDoesNotThrow(
                () -> IoTDBTimePrecision.requireMillisecondPrecision(precisionConnection("ms")));
    }

    @Test
    void rejectsMicrosecondAndNanosecondPrecision() throws Exception {
        SQLException microsecond = assertThrows(SQLException.class,
                () -> IoTDBTimePrecision.requireMillisecondPrecision(precisionConnection("us")));
        assertTrue(microsecond.getMessage().contains("timestamp_precision=us"));
        assertTrue(microsecond.getMessage().contains("only millisecond (ms)"));

        SQLException nanosecond = assertThrows(SQLException.class,
                () -> IoTDBTimePrecision.requireMillisecondPrecision(precisionConnection("ns")));
        assertTrue(nanosecond.getMessage().contains("timestamp_precision=ns"));
    }

    @Test
    void fallsBackToNowMagnitudeWhenShowVariablesIsDenied() throws Exception {
        Connection microsecondConnection = mock(Connection.class);
        Statement denied = mock(Statement.class);
        Statement nowStatement = mock(Statement.class);
        ResultSet now = mock(ResultSet.class);
        when(microsecondConnection.createStatement()).thenReturn(denied, nowStatement);
        when(denied.executeQuery("SHOW VARIABLES")).thenThrow(new SQLException("permission denied"));
        when(nowStatement.executeQuery(
                "SELECT now() FROM information_schema.databases LIMIT 1")).thenReturn(now);
        when(now.next()).thenReturn(true);
        when(now.getLong(1)).thenReturn(System.currentTimeMillis() * 1000L);

        assertEquals("us", IoTDBTimePrecision.detect(microsecondConnection));

        Connection nanosecondConnection = mock(Connection.class);
        Statement denied2 = mock(Statement.class);
        Statement nowStatement2 = mock(Statement.class);
        ResultSet now2 = mock(ResultSet.class);
        when(nanosecondConnection.createStatement()).thenReturn(denied2, nowStatement2);
        when(denied2.executeQuery("SHOW VARIABLES")).thenThrow(new SQLException("permission denied"));
        when(nowStatement2.executeQuery(
                "SELECT now() FROM information_schema.databases LIMIT 1")).thenReturn(now2);
        when(now2.next()).thenReturn(true);
        when(now2.getLong(1)).thenReturn(System.currentTimeMillis() * 1000000L);

        assertEquals("ns", IoTDBTimePrecision.detect(nanosecondConnection));
    }

    @Test
    void reportsClearErrorWhenPrecisionCannotBeDetermined() throws Exception {
        Connection connection = mock(Connection.class);
        Statement shown = mock(Statement.class);
        Statement now = mock(Statement.class);
        when(connection.createStatement()).thenReturn(shown, now);
        when(shown.executeQuery("SHOW VARIABLES")).thenThrow(new SQLException("permission denied"));
        when(now.executeQuery(
                "SELECT now() FROM information_schema.databases LIMIT 1"))
                .thenThrow(new SQLException("information_schema unavailable"));

        SQLException error = assertThrows(SQLException.class,
                () -> IoTDBTimePrecision.requireMillisecondPrecision(connection));

        assertTrue(error.getMessage().contains("Unable to determine Apache IoTDB timestamp_precision"));
        assertTrue(error.getMessage().contains("only millisecond (ms)"));
    }

    private static Connection precisionConnection(String precision) throws Exception {
        Connection connection = mock(Connection.class);
        Statement statement = mock(Statement.class);
        ResultSet variables = mock(ResultSet.class);
        when(connection.createStatement()).thenReturn(statement);
        when(statement.executeQuery("SHOW VARIABLES")).thenReturn(variables);
        when(variables.next()).thenReturn(true, false);
        when(variables.getString(1)).thenReturn("TimestampPrecision");
        when(variables.getString(2)).thenReturn(precision);
        return connection;
    }
}
