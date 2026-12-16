package org.iHarwood.security;

import org.iHarwood.config.RateLimitProperties;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;

import static org.junit.jupiter.api.Assertions.*;

class RateLimitFilterTest {

    @Test
    void thirdApiCallInTheWindowIs429WithRetryAfter() throws Exception {
        RateLimitFilter filter = filter(2, 60, 2, 60, true);
        assertEquals(0, status(filter, "GET", "/api/data", null, null));
        assertEquals(0, status(filter, "GET", "/api/history", null, null));
        MockHttpServletResponse blocked = exchange(filter, "GET", "/api/sky-events", null, null);
        assertEquals(429, blocked.getStatus());
        int retryAfter = Integer.parseInt(blocked.getHeader("Retry-After"));
        assertTrue(retryAfter >= 1 && retryAfter <= 60, "Retry-After=" + retryAfter);
        assertEquals("Too many requests", blocked.getContentAsString());
    }

    @Test
    void apiAndMcpBudgetsAreSeparate() throws Exception {
        RateLimitFilter filter = filter(1, 60, 1, 60, true);
        assertEquals(0, status(filter, "GET", "/api/data", null, null));
        assertEquals(429, status(filter, "GET", "/api/health", null, null));
        assertEquals(0, status(filter, "POST", "/mcp", null, null));
        assertEquals(429, status(filter, "POST", "/mcp", null, null));
    }

    @Test
    void bearerBeatsCloudflareIpWhichBeatsRemoteAddress() throws Exception {
        RateLimitFilter filter = filter(1, 60, 1, 60, true);
        assertEquals(0, status(filter, "GET", "/api/data", "Bearer alpha", "1.1.1.1"));
        assertEquals(429, status(filter, "GET", "/api/data", "Bearer alpha", "2.2.2.2"));
        assertEquals(0, status(filter, "GET", "/api/data", "Bearer beta", "1.1.1.1"));
        assertEquals(0, status(filter, "GET", "/api/data", null, "9.9.9.9"));
        assertEquals(429, status(filter, "GET", "/api/data", null, "9.9.9.9"));
        assertEquals(0, status(filter, "GET", "/api/data", null, null));
    }

    @Test
    void deviceTrafficHasItsOwnBudgetKeyedByDeviceId() throws Exception {
        RateLimitProperties properties = properties(1, 60, 1, 60, true);
        properties.getDevices().setCapacity(1);
        properties.getDevices().setWindowSeconds(60);
        RateLimitFilter filter = new RateLimitFilter(properties);
        assertEquals(0, status(filter, "POST", "/api/devices/pair/start", null, "8.8.8.8"));
        assertEquals(429, status(filter, "POST", "/api/devices/pair/start", null, "8.8.8.8"));
        assertEquals(0, status(filter, "GET", "/api/data", null, "8.8.8.8"));
        assertEquals(0, status(filter, "POST", "/api/devices/session/heartbeat", "Device desk-a secret-a", "8.8.8.8"));
        assertEquals(0, status(filter, "POST", "/api/devices/session/heartbeat", "Device desk-b secret-b", "8.8.8.8"));
        assertEquals(429, status(filter, "POST", "/api/devices/session/heartbeat", "Device desk-a secret-a", "9.9.9.9"));
    }

    @Test
    void staticFilesAndActuatorAreNotCounted() throws Exception {
        RateLimitFilter filter = filter(1, 60, 1, 60, true);
        assertEquals(0, status(filter, "GET", "/index.html", null, null));
        assertEquals(0, status(filter, "GET", "/app.js", null, null));
        assertEquals(0, status(filter, "GET", "/actuator/health", null, null));
        assertEquals(0, status(filter, "GET", "/api/data", null, null));
        assertEquals(429, status(filter, "GET", "/api/data", null, null));
    }

    @Test
    void dashboardPageLoadFitsInTheDefaultApiBudget() throws Exception {
        RateLimitProperties properties = new RateLimitProperties();
        RateLimitFilter filter = new RateLimitFilter(properties);
        String[] page = {"/api/data", "/api/events", "/api/sky-events", "/api/history", "/api/health"};
        for (int i = 0; i < 10; i++) {
            for (String path : page) {
                assertEquals(0, status(filter, "GET", path, null, null), path);
            }
        }
    }

    @Test
    void windowResetsAndDisabledFilterNeverBlocks() throws Exception {
        MutableClock clock = new MutableClock(Instant.parse("2026-06-01T00:00:00Z"));
        RateLimitFilter filter = new RateLimitFilter(properties(1, 60, 1, 60, true), clock);
        assertEquals(0, status(filter, "GET", "/api/data", null, null));
        assertEquals(429, status(filter, "GET", "/api/data", null, null));
        clock.advance(Duration.ofSeconds(60));
        assertEquals(0, status(filter, "GET", "/api/data", null, null));

        RateLimitFilter disabled = filter(1, 60, 1, 60, false);
        assertEquals(0, status(disabled, "GET", "/api/data", null, null));
        assertEquals(0, status(disabled, "GET", "/api/data", null, null));
    }

    private static RateLimitFilter filter(int api, int apiWindow, int mcp, int mcpWindow, boolean enabled) {
        return new RateLimitFilter(properties(api, apiWindow, mcp, mcpWindow, enabled));
    }

    private static RateLimitProperties properties(int api, int apiWindow, int mcp, int mcpWindow, boolean enabled) {
        RateLimitProperties properties = new RateLimitProperties();
        properties.setEnabled(enabled);
        properties.getApi().setCapacity(api);
        properties.getApi().setWindowSeconds(apiWindow);
        properties.getMcp().setCapacity(mcp);
        properties.getMcp().setWindowSeconds(mcpWindow);
        return properties;
    }

    private static int status(RateLimitFilter filter, String method, String path, String authorization, String cfIp)
            throws Exception {
        return exchange(filter, method, path, authorization, cfIp).getStatus();
    }

    private static MockHttpServletResponse exchange(RateLimitFilter filter, String method, String path,
                                                    String authorization, String cfIp) throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest(method, path);
        if (authorization != null) {
            request.addHeader("Authorization", authorization);
        }
        if (cfIp != null) {
            request.addHeader("CF-Connecting-IP", cfIp);
        }
        MockHttpServletResponse response = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain();
        filter.doFilter(request, response, chain);
        if (chain.getRequest() != null) {
            response.setStatus(0);
        }
        return response;
    }

    private static final class MutableClock extends Clock {
        private Instant instant;

        private MutableClock(Instant instant) {
            this.instant = instant;
        }

        private void advance(Duration duration) {
            instant = instant.plus(duration);
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return instant;
        }
    }
}
