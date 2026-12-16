package io.tapdata.connector.iotdb;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.tapdata.entity.codec.TapCodecsRegistry;
import io.tapdata.entity.schema.value.TapDateTimeValue;
import io.tapdata.entity.schema.value.TapRawValue;
import io.tapdata.entity.utils.DataMap;
import io.tapdata.pdk.apis.context.TapConnectionContext;
import io.tapdata.pdk.apis.entity.TestItem;
import io.tapdata.pdk.apis.functions.ConnectorFunctions;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class IoTDBConnectorTest {

    @Test
    void registersOnlyInsertSinkCapabilities() {
        IoTDBConnector connector = new IoTDBConnector();
        ConnectorFunctions functions = new ConnectorFunctions();
        TapCodecsRegistry codecs = new TapCodecsRegistry();

        connector.registerCapabilities(functions, codecs);

        assertNotNull(functions.getWriteRecordFunction());
        assertNull(functions.getCreateTableFunction());
        assertNull(functions.getCreateTableV2Function());
        assertNull(functions.getClearTableFunction());
        assertNull(functions.getDropTableFunction());
        assertNull(functions.getBatchReadFunction());
        assertNull(functions.getStreamReadFunction());
        assertNull(functions.getBatchCountFunction());
        assertNotNull(codecs.getCustomFromTapValueCodec(TapDateTimeValue.class));
        assertNotNull(codecs.getCustomFromTapValueCodec(TapRawValue.class));
    }

    @Test
    @SuppressWarnings("unchecked")
    void specDeclaresInsertOnlyIoTDBTableModelConnector() throws Exception {
        Map<String, Object> spec;
        try (InputStream input = getClass().getResourceAsStream("/iotdb-spec.json")) {
            assertNotNull(input);
            spec = new ObjectMapper().readValue(
                    input, new TypeReference<LinkedHashMap<String, Object>>() {
                    });
        }

        Map<String, Object> properties = (Map<String, Object>) spec.get("properties");
        assertEquals("iotdb", properties.get("id"));
        assertEquals("Apache IoTDB", properties.get("realName"));
        assertNotNull(getClass().getResource("/" + properties.get("icon")));

        Map<String, Object> configOptions = (Map<String, Object>) spec.get("configOptions");
        List<Map<String, Object>> capabilities =
                (List<Map<String, Object>>) configOptions.get("capabilities");
        assertEquals(1, capabilities.size());
        assertEquals("dml_insert_policy", capabilities.get(0).get("id"));

        Map<String, Object> messages = (Map<String, Object>) spec.get("messages");
        Map<String, Object> english = (Map<String, Object>) messages.get("en_US");
        assertEquals(english.keySet(), ((Map<String, Object>) messages.get("zh_CN")).keySet());
        assertEquals(english.keySet(), ((Map<String, Object>) messages.get("zh_TW")).keySet());
        for (String locale : new String[]{"en_US", "zh_CN", "zh_TW"}) {
            Map<String, Object> localeMessages = (Map<String, Object>) messages.get(locale);
            assertNotNull(getClass().getResource("/" + localeMessages.get("doc")));
        }

        Map<String, Object> dataTypes = (Map<String, Object>) spec.get("dataTypes");
        assertTrue(dataTypes.containsKey("TIMESTAMP"));
        assertTrue(dataTypes.containsKey("INT32"));
        assertTrue(dataTypes.containsKey("STRING"));
        assertFalse(dataTypes.containsKey("TREE"));
    }

    @Test
    void reportsConfigurationFailureFromConnectionTest() throws Throwable {
        IoTDBConnector connector = new IoTDBConnector();
        TapConnectionContext context = new TapConnectionContext(null, DataMap.create(), null, null);
        List<TestItem> items = new ArrayList<>();

        connector.connectionTest(context, items::add);

        assertEquals(1, items.size());
        assertEquals(TestItem.ITEM_CONNECTION, items.get(0).getItem());
        assertEquals(TestItem.RESULT_FAILED, items.get(0).getResult());
    }

    @Test
    void discoveryRequiresInitialization() {
        IoTDBConnector connector = new IoTDBConnector();
        assertThrows(IllegalStateException.class,
                () -> connector.discoverSchema(null, null, 100, ignored -> {
                }));
        assertThrows(IllegalStateException.class, () -> connector.tableCount(null));
    }

    @Test
    void initRequiresTimeAndTagConfiguration() {
        DataMap connection = DataMap.create();
        connection.put("host", "127.0.0.1");
        connection.put("database", "demo");
        connection.put("user", "root");
        TapConnectionContext context = new TapConnectionContext(null, connection, null, null);

        assertThrows(IllegalArgumentException.class, () -> new IoTDBConnector().init(context));
    }
}
