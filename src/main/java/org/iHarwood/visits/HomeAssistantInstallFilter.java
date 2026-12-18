package org.iHarwood.visits;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.time.Instant;

/**
 * Notices Home Assistant integration polls on the way through {@code /api/data} and
 * {@code /api/sky-events}. Recording is best-effort: a failure here never changes the response.
 */
@Component
@ConditionalOnWebApplication
public class HomeAssistantInstallFilter extends OncePerRequestFilter {

    private static final Logger logger = LoggerFactory.getLogger(HomeAssistantInstallFilter.class);

    private final HomeAssistantInstallTracker tracker;

    public HomeAssistantInstallFilter(VisitProperties properties, LokiShipper shipper, JsonMapper json) {
        this.tracker = new HomeAssistantInstallTracker(properties, shipper, json);
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !HomeAssistantInstallTracker.tracks(request);
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        try {
            tracker.observe(request, Instant.now());
        } catch (RuntimeException e) {
            logger.warn("Home Assistant install was not recorded: {}", e.toString());
        }
        chain.doFilter(request, response);
    }
}
