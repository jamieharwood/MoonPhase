package org.iHarwood.mcp;

import io.modelcontextprotocol.server.McpServerFeatures.SyncToolSpecification;
import io.modelcontextprotocol.spec.McpSchema;
import org.iHarwood.HistoryService;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Asserts the input schema installed on the sync tool specifications — the document
 * tools/list publishes after {@link McpInputSchemaPostProcessor} runs.
 */
class AstronomyMcpSchemaTest {

    @Test
    void publishedSchemasMatchHandlerRules() {
        List<SyncToolSpecification> raw = List.of(
                spec("get_astronomical_data_for_date"),
                spec("get_sky_events"),
                spec("get_metric_history"),
                spec("get_current_astronomical_data"),
                spec("get_meteor_showers"),
                spec("get_tides"));

        @SuppressWarnings("unchecked")
        List<SyncToolSpecification> published = (List<SyncToolSpecification>)
                new McpInputSchemaPostProcessor().postProcessAfterInitialization(raw, "toolSpecs");

        Map<String, Object> date = property(published, "get_astronomical_data_for_date", "date");
        assertEquals("string", date.get("type"));
        assertEquals("date", date.get("format"));
        assertEquals(McpInputSchemas.ISO_DATE_PATTERN, date.get("pattern"));
        String dateDescription = String.valueOf(date.get("description"));
        assertTrue(dateDescription.contains("1900-01-01"), dateDescription);
        assertTrue(dateDescription.contains("2100-12-31"), dateDescription);
        assertTrue(required(published, "get_astronomical_data_for_date").contains("date"));

        Map<String, Object> count = property(published, "get_sky_events", "count");
        assertEquals("integer", count.get("type"));
        assertEquals(1, number(count.get("minimum")));
        assertEquals(40, number(count.get("maximum")));
        assertEquals(8, number(count.get("default")));
        assertFalse(required(published, "get_sky_events").contains("count"));

        Map<String, Object> metric = property(published, "get_metric_history", "metric");
        assertEquals(new HashSet<>(HistoryService.ALLOWED_METRICS), new HashSet<>(stringList(metric.get("enum"))));
        assertTrue(required(published, "get_metric_history").contains("metric"));

        Map<String, Object> limit = property(published, "get_metric_history", "limit");
        assertEquals(1, number(limit.get("minimum")));
        assertEquals(500, number(limit.get("maximum")));
        assertEquals(60, number(limit.get("default")));
        assertFalse(required(published, "get_metric_history").contains("limit"));

        Map<String, Object> current = schema(published, "get_current_astronomical_data");
        assertEquals("object", current.get("type"));
        assertTrue(required(published, "get_current_astronomical_data").isEmpty());

        Map<String, Object> showerDate = property(published, "get_meteor_showers", "date");
        assertEquals(McpInputSchemas.ISO_DATE_PATTERN, showerDate.get("pattern"));
        assertTrue(required(published, "get_meteor_showers").isEmpty());

        Map<String, Object> tideDate = property(published, "get_tides", "date");
        assertEquals("date", tideDate.get("format"));
        Map<String, Object> latitude = property(published, "get_tides", "latitude");
        assertEquals(-90, number(latitude.get("minimum")));
        assertEquals(90, number(latitude.get("maximum")));
        Map<String, Object> longitude = property(published, "get_tides", "longitude");
        assertEquals(-180, number(longitude.get("minimum")));
        assertEquals(180, number(longitude.get("maximum")));
        assertTrue(required(published, "get_tides").isEmpty());

        for (int i = 0; i < raw.size(); i++) {
            assertSame(raw.get(i).callHandler(), published.get(i).callHandler());
        }
    }

    @Test
    void datePatternEncodesTheInclusiveYearRange() {
        Pattern pattern = Pattern.compile(McpInputSchemas.ISO_DATE_PATTERN);
        assertTrue(pattern.matcher("1900-01-01").matches());
        assertTrue(pattern.matcher("2027-03-20").matches());
        assertTrue(pattern.matcher("2100-12-31").matches());
        assertFalse(pattern.matcher("1899-12-31").matches());
        assertFalse(pattern.matcher("2101-01-01").matches());
        assertFalse(pattern.matcher("2027-3-20").matches());
        assertFalse(pattern.matcher("2027-13-01").matches());
    }

    @Test
    void unrelatedBeansAreLeftAlone() {
        List<String> names = List.of("not-a-tool");
        assertSame(names, new McpInputSchemaPostProcessor().postProcessAfterInitialization(names, "other"));
    }

    private static SyncToolSpecification spec(String name) {
        return SyncToolSpecification.builder()
                .tool(McpSchema.Tool.builder(name, Map.of("type", "object")).description("placeholder").build())
                .callHandler((exchange, request) -> {
                    throw new UnsupportedOperationException(name);
                })
                .build();
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> schema(List<SyncToolSpecification> specs, String name) {
        for (SyncToolSpecification spec : specs) {
            if (name.equals(spec.tool().name())) {
                return spec.tool().inputSchema();
            }
        }
        fail("missing tool " + name);
        return Map.of();
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> property(List<SyncToolSpecification> specs, String tool, String property) {
        Object properties = schema(specs, tool).get("properties");
        assertInstanceOf(Map.class, properties);
        Object value = ((Map<String, Object>) properties).get(property);
        assertInstanceOf(Map.class, value, tool + "." + property);
        return (Map<String, Object>) value;
    }

    @SuppressWarnings("unchecked")
    private static List<String> required(List<SyncToolSpecification> specs, String tool) {
        Object required = schema(specs, tool).get("required");
        if (required == null) {
            return List.of();
        }
        assertInstanceOf(List.class, required);
        return (List<String>) required;
    }

    @SuppressWarnings("unchecked")
    private static List<String> stringList(Object value) {
        assertInstanceOf(List.class, value);
        return (List<String>) value;
    }

    private static int number(Object value) {
        assertInstanceOf(Number.class, value);
        return ((Number) value).intValue();
    }
}
