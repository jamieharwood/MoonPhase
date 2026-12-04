package org.iHarwood.mcp;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * JSON Schema constraints copied onto the published MCP tool input schema.
 * Spring AI's generator only copies {@code @McpToolParam} description and required;
 * this annotation is what {@link McpInputSchemas} merges in so tools/list matches
 * the checks the handler still performs.
 */
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.PARAMETER)
public @interface McpParamConstraints {

    /** JSON Schema {@code format}, for example {@code date}. */
    String format() default "";

    /** JSON Schema {@code pattern}. */
    String pattern() default "";

    /** Inclusive JSON Schema {@code minimum}. Empty means unset. */
    String minimum() default "";

    /** Inclusive JSON Schema {@code maximum}. Empty means unset. */
    String maximum() default "";

    /** JSON Schema {@code default}, written as a number when the property type is integer. */
    String defaultValue() default "";

    /** When true, the property's {@code enum} is {@link org.iHarwood.HistoryService#ALLOWED_METRICS}. */
    boolean historyMetric() default false;
}
