package org.iHarwood.security;

import org.iHarwood.config.RateLimitProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;

/**
 * Registers {@link RateLimitFilter} ahead of the admin and MCP auth filters.
 * Static files and actuator probes are outside {@code /api} and {@code /mcp}, so they are not counted.
 */
@Configuration
@ConditionalOnWebApplication
public class RateLimitConfig {

    private static final Logger logger = LoggerFactory.getLogger(RateLimitConfig.class);

    @Bean
    public FilterRegistrationBean<RateLimitFilter> rateLimitFilter(RateLimitProperties properties) {
        FilterRegistrationBean<RateLimitFilter> registration = new FilterRegistrationBean<>(new RateLimitFilter(properties));
        registration.addUrlPatterns("/*");
        registration.setOrder(Ordered.HIGHEST_PRECEDENCE);
        registration.setEnabled(properties.isEnabled());
        if (properties.isEnabled()) {
            logger.info("Rate limit: /api {} req/{}s, /api/devices {} req/{}s, /mcp {} req/{}s per client",
                    properties.getApi().getCapacity(), properties.getApi().getWindowSeconds(),
                    properties.getDevices().getCapacity(), properties.getDevices().getWindowSeconds(),
                    properties.getMcp().getCapacity(), properties.getMcp().getWindowSeconds());
        } else {
            logger.warn("Request rate limiting is disabled (APP_RATE_LIMIT_ENABLED=false)");
        }
        return registration;
    }
}
