package org.iHarwood.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Set;

/**
 * Bearer-token guard for the dashboard actions that change state: {@code POST /api/refresh},
 * {@code POST /api/history/populate} and {@code DELETE /api/history}. Reads (including
 * {@code GET /api/history}) stay open. Registered only when {@code app.admin.api-key}
 * (env {@code ADMIN_API_KEY}) is set; see {@link AdminConfig}.
 */
class AdminAuthFilter extends OncePerRequestFilter {

    /** "METHOD path" of every guarded action. */
    static final Set<String> GUARDED = Set.of(
            "POST /api/refresh",
            "POST /api/history/populate",
            "DELETE /api/history");

    private final byte[] expected;

    AdminAuthFilter(String apiKey) {
        this.expected = ("Bearer " + apiKey).getBytes(StandardCharsets.UTF_8);
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String path = request.getRequestURI().substring(request.getContextPath().length());
        return !GUARDED.contains(request.getMethod() + " " + path);
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String header = request.getHeader("Authorization");
        byte[] actual = header == null ? new byte[0] : header.getBytes(StandardCharsets.UTF_8);
        if (!MessageDigest.isEqual(expected, actual)) {
            response.setHeader("WWW-Authenticate", "Bearer");
            response.sendError(HttpServletResponse.SC_UNAUTHORIZED, "Missing or invalid admin key");
            return;
        }
        chain.doFilter(request, response);
    }
}
