package org.iHarwood.mcp;

import io.modelcontextprotocol.server.McpServerFeatures.SyncToolSpecification;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.BeansException;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Replaces the input schema on each sync MCP tool Spring AI registered from
 * {@link AstronomyMcpTools}. The annotation scanner builds that schema before this
 * processor runs; tools/list then serves the enriched copy.
 */
@Component
@ConditionalOnWebApplication
class McpInputSchemaPostProcessor implements BeanPostProcessor {

    private static final Logger logger = LoggerFactory.getLogger(McpInputSchemaPostProcessor.class);

    @Override
    public Object postProcessAfterInitialization(Object bean, String beanName) throws BeansException {
        if (!(bean instanceof List<?> list) || list.isEmpty()) {
            return bean;
        }
        if (!list.stream().allMatch(SyncToolSpecification.class::isInstance)) {
            return bean;
        }
        @SuppressWarnings("unchecked")
        List<SyncToolSpecification> specs = (List<SyncToolSpecification>) list;
        List<SyncToolSpecification> enriched = McpInputSchemas.enrich(specs);
        logger.info("Published MCP input schemas with handler constraints for {} tool(s)", enriched.size());
        return enriched;
    }
}
