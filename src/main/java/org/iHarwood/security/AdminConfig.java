package org.iHarwood.security;

import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;

/**
 * Locks the dashboard's Advanced actions (refresh, populate history, delete history) behind
 * the admin key, whose hash {@link AdminKeyStore} keeps in MongoDB.
 */
@Configuration
@ConditionalOnWebApplication
public class AdminConfig {

    @Bean
    public FilterRegistrationBean<AdminAuthFilter> adminAuthFilter(AdminKeyStore keys) {
        FilterRegistrationBean<AdminAuthFilter> reg = new FilterRegistrationBean<>(new AdminAuthFilter(keys));
        reg.addUrlPatterns("/api/refresh", "/api/history", "/api/history/populate", "/api/admin/verify");
        reg.setOrder(Ordered.HIGHEST_PRECEDENCE + 10);
        return reg;
    }
}
