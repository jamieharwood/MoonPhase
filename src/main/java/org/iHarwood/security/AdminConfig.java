package org.iHarwood.security;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;

/**
 * Locks the dashboard's state-changing actions (refresh, populate history, delete history)
 * behind a bearer token when {@code app.admin.api-key} is set. Without a key they stay open.
 */
@Configuration
@ConditionalOnWebApplication
public class AdminConfig {

    private static final Logger logger = LoggerFactory.getLogger(AdminConfig.class);

    @Bean
    public FilterRegistrationBean<AdminAuthFilter> adminAuthFilter(@Value("${app.admin.api-key:}") String apiKey) {
        FilterRegistrationBean<AdminAuthFilter> reg = new FilterRegistrationBean<>(new AdminAuthFilter(apiKey));
        reg.addUrlPatterns("/api/refresh", "/api/history", "/api/history/populate");
        reg.setOrder(Ordered.HIGHEST_PRECEDENCE + 10);
        boolean enabled = !apiKey.isBlank();
        reg.setEnabled(enabled);
        if (enabled) {
            logger.info("Refresh / populate / delete history require the admin key (ADMIN_API_KEY)");
        } else {
            logger.warn("Refresh / populate / delete history are open to anyone — set ADMIN_API_KEY to lock them");
        }
        return reg;
    }
}
