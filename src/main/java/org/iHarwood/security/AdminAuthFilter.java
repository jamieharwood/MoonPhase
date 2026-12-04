package org.iHarwood.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.Set;

/**
 * Guards the dashboard's Advanced actions, {@code POST /api/refresh},
 * {@code POST /api/history/populate} and {@code DELETE /api/history}, plus
 * {@code POST /api/admin/verify}: they need {@code Authorization: Bearer <admin key>}, checked
 * against the stored hash ({@link AdminKeyStore}). With no admin key set up they are refused
 * (403). Reads, including {@code GET /api/history}, stay open.
 */
class AdminAuthFilter extends OncePerRequestFilter {

    /** "METHOD path" of every guarded action. */
    static final Set<String> GUARDED = Set.of(
            "POST /api/refresh",
            "POST /api/history/populate",
            "DELETE /api/history",
            "POST /api/admin/verify");

    private final AdminKeyStore keys;

    AdminAuthFilter(AdminKeyStore keys) {
        this.keys = keys;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String path = request.getRequestURI().substring(request.getContextPath().length());
        return !GUARDED.contains(request.getMethod() + " " + path);
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        if (!keys.isConfigured()) {
            response.sendError(HttpServletResponse.SC_FORBIDDEN, "No admin key is set up on this server");
            return;
        }
        String header = request.getHeader("Authorization");
        String key = header != null && header.startsWith("Bearer ") ? header.substring(7).trim() : null;
        if (!keys.matches(key)) {
            response.setHeader("WWW-Authenticate", "Bearer");
            response.sendError(HttpServletResponse.SC_UNAUTHORIZED, "Missing or invalid admin key");
            return;
        }
        chain.doFilter(request, response);
    }
}
