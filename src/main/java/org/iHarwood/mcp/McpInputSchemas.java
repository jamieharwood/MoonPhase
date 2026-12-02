package org.iHarwood.mcp;

import io.modelcontextprotocol.server.McpServerFeatures.SyncToolSpecification;
import io.modelcontextprotocol.spec.McpSchema;
import org.iHarwood.HistoryService;
import org.springframework.ai.mcp.annotation.McpTool;
import org.springframework.ai.mcp.annotation.method.tool.utils.McpJsonSchemaGenerator;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

import java.lang.reflect.Method;
import java.lang.reflect.Parameter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;

/**
 * Builds the input schema Spring AI would publish for an {@code @McpTool} method, then
 * adds the constraints the handler enforces. {@link McpInputSchemaPostProcessor} installs
 * the result on the registered tool so tools/list and the handler agree.
 */
final class McpInputSchemas {

    /**
     * ISO calendar date from 1900-01-01 through 2100-12-31. Impossible days such as
     * 2100-02-31 still match; {@link AstronomyMcpTools} rejects those when it parses the date.
     */
    static final String ISO_DATE_PATTERN =
            "^(?:19[0-9]{2}|20[0-9]{2}|2100)-(?:0[1-9]|1[0-2])-(?:0[1-9]|[12][0-9]|3[01])$";

    private static final JsonMapper JSON = JsonMapper.shared();
    private static final TypeReference<Map<String, Object>> MAP_TYPE = new TypeReference<>() {
    };

    private McpInputSchemas() {
    }

    static List<SyncToolSpecification> enrich(List<SyncToolSpecification> specs) {
        Map<String, Method> methods = toolMethods();
        List<SyncToolSpecification> enriched = new ArrayList<>(specs.size());
        for (SyncToolSpecification spec : specs) {
            Method method = methods.get(spec.tool().name());
            if (method == null) {
                enriched.add(spec);
                continue;
            }
            McpSchema.Tool tool = spec.tool();
            McpSchema.Tool updated = McpSchema.Tool.builder(tool.name(), schemaFor(method))
                    .title(tool.title())
                    .description(tool.description())
                    .outputSchema(tool.outputSchema())
                    .annotations(tool.annotations())
                    .icons(tool.icons())
                    .meta(tool.meta())
                    .build();
            enriched.add(SyncToolSpecification.builder()
                    .tool(updated)
                    .callHandler(spec.callHandler())
                    .build());
        }
        return enriched;
    }

    static Map<String, Object> schemaFor(Method method) {
        JsonNode tree = JSON.readTree(McpJsonSchemaGenerator.generateForMethodInput(method));
        if (!(tree instanceof ObjectNode schema)) {
            throw new IllegalStateException("MCP input schema for " + method.getName() + " is not an object");
        }
        JsonNode propertiesNode = schema.get("properties");
        if (!(propertiesNode instanceof ObjectNode properties)) {
            throw new IllegalStateException("MCP input schema for " + method.getName() + " has no properties object");
        }
        for (Parameter parameter : method.getParameters()) {
            McpParamConstraints constraints = parameter.getAnnotation(McpParamConstraints.class);
            if (constraints == null) {
                continue;
            }
            JsonNode property = properties.get(parameter.getName());
            if (!(property instanceof ObjectNode node)) {
                throw new IllegalStateException(
                        "No schema property '" + parameter.getName() + "' on " + method.getName());
            }
            apply(node, constraints);
        }
        return JSON.convertValue(schema, MAP_TYPE);
    }

    private static void apply(ObjectNode node, McpParamConstraints constraints) {
        if (!constraints.format().isEmpty()) {
            node.put("format", constraints.format());
        }
        if (!constraints.pattern().isEmpty()) {
            node.put("pattern", constraints.pattern());
        }
        if (!constraints.minimum().isEmpty()) {
            node.put("minimum", Long.parseLong(constraints.minimum()));
        }
        if (!constraints.maximum().isEmpty()) {
            node.put("maximum", Long.parseLong(constraints.maximum()));
        }
        if (!constraints.defaultValue().isEmpty()) {
            if (schemaTypeIsInteger(node.get("type"))) {
                node.put("default", Long.parseLong(constraints.defaultValue()));
            } else {
                node.put("default", constraints.defaultValue());
            }
        }
        if (constraints.historyMetric()) {
            ArrayNode values = node.putArray("enum");
            for (String metric : new TreeSet<>(HistoryService.ALLOWED_METRICS)) {
                values.add(metric);
            }
        }
    }

    private static boolean schemaTypeIsInteger(JsonNode type) {
        if (type == null) {
            return false;
        }
        if (type.isArray()) {
            for (JsonNode candidate : type) {
                if ("integer".equals(candidate.asString())) {
                    return true;
                }
            }
            return false;
        }
        return "integer".equals(type.asString());
    }

    private static Map<String, Method> toolMethods() {
        Map<String, Method> methods = new LinkedHashMap<>();
        for (Method method : AstronomyMcpTools.class.getDeclaredMethods()) {
            McpTool tool = method.getAnnotation(McpTool.class);
            if (tool == null) {
                continue;
            }
            String name = tool.name().isEmpty() ? method.getName() : tool.name();
            methods.put(name, method);
        }
        return methods;
    }
}
