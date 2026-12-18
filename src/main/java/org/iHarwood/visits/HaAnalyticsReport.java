package org.iHarwood.visits;

import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * The {@code orbitly} entry in
 * <a href="https://analytics.home-assistant.io/custom_integrations.json">Home Assistant Analytics</a>:
 * a total and a version map. A document that simply has no {@code orbitly} key means zero installs
 * (the integration is not in the file yet). A document that is not the expected object is rejected,
 * so a format change is not stored as a real zero.
 */
public record HaAnalyticsReport(int active, Map<String, Integer> versions) {

    private static final Pattern VERSION = Pattern.compile("[A-Za-z0-9][A-Za-z0-9._+-]{0,39}");
    private static final JsonMapper JSON = JsonMapper.shared();
    private static final int MAX_VERSIONS = 64;

    public static HaAnalyticsReport parse(String body) {
        if (body == null) throw new IllegalArgumentException("Home Assistant Analytics body is empty");
        Map<String, Object> root = JSON.readValue(body, new TypeReference<Map<String, Object>>() {});
        if (root == null) throw new IllegalArgumentException("Home Assistant Analytics body is empty");
        if (!root.containsKey("orbitly") || root.get("orbitly") == null) {
            return new HaAnalyticsReport(0, Map.of());
        }
        if (!(root.get("orbitly") instanceof Map<?, ?> orbitly)) {
            throw new IllegalArgumentException("orbitly entry is not an object");
        }
        Map<String, Integer> versions = new LinkedHashMap<>();
        if (orbitly.get("versions") instanceof Map<?, ?> raw) {
            for (Map.Entry<?, ?> item : raw.entrySet()) {
                if (versions.size() >= MAX_VERSIONS) break;
                if (!(item.getKey() instanceof String key) || !VERSION.matcher(key).matches()) continue;
                if (!(item.getValue() instanceof Number value)) continue;
                versions.put(key, Math.max(0, value.intValue()));
            }
        }
        return new HaAnalyticsReport(count(orbitly.get("total")), Map.copyOf(versions));
    }

    private static int count(Object value) {
        if (!(value instanceof Number number)) return 0;
        return Math.max(0, number.intValue());
    }
}
