package org.iHarwood.security;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import static org.junit.jupiter.api.Assertions.*;

class AdminAuthFilterTest {

    private final AdminAuthFilter filter = new AdminAuthFilter("s3cret");

    /** Runs the request through the filter; returns the status, or 0 when it reached the controller. */
    private int run(String method, String path, String authorization) throws Exception {
        MockHttpServletRequest req = new MockHttpServletRequest(method, path);
        if (authorization != null) req.addHeader("Authorization", authorization);
        MockHttpServletResponse resp = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain();
        filter.doFilter(req, resp, chain);
        return chain.getRequest() != null ? 0 : resp.getStatus();
    }

    @Test
    void stateChangingActionsNeedTheKey() throws Exception {
        assertEquals(401, run("POST", "/api/refresh", null));
        assertEquals(401, run("POST", "/api/history/populate", "Bearer nope"));
        assertEquals(401, run("DELETE", "/api/history", "s3cret"));
    }

    @Test
    void correctKeyIsLetThrough() throws Exception {
        assertEquals(0, run("POST", "/api/refresh", "Bearer s3cret"));
        assertEquals(0, run("POST", "/api/history/populate", "Bearer s3cret"));
        assertEquals(0, run("DELETE", "/api/history", "Bearer s3cret"));
    }

    @Test
    void readsStayOpen() throws Exception {
        assertEquals(0, run("GET", "/api/history", null));
        assertEquals(0, run("GET", "/api/history/monthly", null));
        assertEquals(0, run("GET", "/api/data", null));
    }

    @Test
    void unauthorisedResponseAsksForBearer() throws Exception {
        MockHttpServletResponse resp = new MockHttpServletResponse();
        filter.doFilter(new MockHttpServletRequest("DELETE", "/api/history"), resp, new MockFilterChain());
        assertEquals("Bearer", resp.getHeader("WWW-Authenticate"));
    }
}
