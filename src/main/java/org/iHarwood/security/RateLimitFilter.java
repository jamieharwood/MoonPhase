package org.iHarwood.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.iHarwood.config.RateLimitProperties;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.util.HexFormat;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Fixed-window limit for {@code /api/**} and {@code /mcp}. The client key is the bearer
 * token when {@code Authorization: Bearer} is present, otherwise {@code CF-Connecting-IP},
 * otherwise the remote address. API and MCP budgets are separate. A rejection is HTTP 429
 * with {@code Retry-After} set to the seconds left in the window.
 */
public class RateLimitFilter extends OncePerRequestFilter {

    private final RateLimitProperties properties;
    private final Clock clock;
    private final ConcurrentHashMap<String, Window> windows = new ConcurrentHashMap<>();

    public RateLimitFilter(RateLimitProperties properties) {
        this(properties, Clock.systemUTC());
    }

    RateLimitFilter(RateLimitProperties properties, Clock clock) {
        this.properties = properties;
        this.clock = clock;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        if (!properties.isEnabled()) {
            return true;
        }
        String path = path(request);
        return !isLimited(path);
    }

    static boolean isLimited(String path) {
        return "/mcp".equals(path) || path.startsWith("/mcp/")
                || "/api".equals(path) || path.startsWith("/api/");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String path = path(request);
        boolean devices = path.startsWith("/api/devices");
        RateLimitProperties.Window rule = path.startsWith("/mcp") ? properties.getMcp()
                : devices ? properties.getDevices() : properties.getApi();
        String key = (path.startsWith("/mcp") ? "mcp\n" : devices ? "devices\n" : "api\n")
                + (devices ? deviceOrClient(request) : clientKey(request));
        long retryAfterSeconds = tryAcquire(key, rule.getCapacity(), rule.getWindowSeconds() * 1000L);
        if (retryAfterSeconds >= 0) {
            response.setStatus(429);
            response.setHeader("Retry-After", Long.toString(retryAfterSeconds));
            response.setHeader("Cache-Control", "no-store");
            response.setContentType("text/plain;charset=UTF-8");
            response.getWriter().write("Too many requests");
            return;
        }
        chain.doFilter(request, response);
    }

    /**
     * @return seconds until the client may retry, or {@code -1} when the request is allowed
     */
    private long tryAcquire(String key, int capacity, long windowMillis) {
        Window window = windows.computeIfAbsent(key, ignored -> new Window());
        long retryAfter;
        synchronized (window) {
            long now = clock.millis();
            if (window.startMillis == 0 || now - window.startMillis >= windowMillis) {
                window.startMillis = now;
                window.windowMillis = windowMillis;
                window.count = 0;
            }
            if (window.count >= capacity) {
                long remainingMillis = window.windowMillis - (now - window.startMillis);
                retryAfter = Math.max(1, (remainingMillis + 999) / 1000);
            } else {
                window.count++;
                retryAfter = -1;
            }
        }
        if (windows.size() > 4_096) {
            evictExpired();
        }
        return retryAfter;
    }

    private void evictExpired() {
        long now = clock.millis();
        windows.entrySet().removeIf(entry -> {
            Window window = entry.getValue();
            synchronized (window) {
                long ttl = window.windowMillis == 0 ? 60_000L : window.windowMillis;
                return window.startMillis != 0 && now - window.startMillis >= ttl * 2;
            }
        });
    }

    /**
     * Device calls are limited on their own budget. A {@code Device} authorization is keyed by
     * the device id, not the secret and not the home IP, so several displays behind one address
     * do not share the dashboard's allowance. Pairing, which has no device secret yet, stays on
     * the address.
     */
    static String deviceOrClient(HttpServletRequest request) {
        String authorization = request.getHeader("Authorization");
        if (authorization != null && authorization.regionMatches(true, 0, "Device ", 0, 7)) {
            String rest = authorization.substring(7).trim();
            int space = rest.indexOf(' ');
            String id = space < 0 ? rest : rest.substring(0, space);
            if (!id.isEmpty()) return "device:" + id;
        }
        return clientKey(request);
    }

    /**
     * Bearer token when present, else Cloudflare's connecting IP, else the socket address.
     * The token is hashed so the bucket map does not retain the secret.
     */
    static String clientKey(HttpServletRequest request) {
        String authorization = request.getHeader("Authorization");
        if (authorization != null && authorization.regionMatches(true, 0, "Bearer ", 0, 7)) {
            String token = authorization.substring(7).trim();
            if (!token.isEmpty()) {
                return "bearer:" + sha256(token);
            }
        }
        String connectingIp = request.getHeader("CF-Connecting-IP");
        if (connectingIp != null && !connectingIp.isBlank()) {
            return "cf:" + connectingIp.trim();
        }
        String remote = request.getRemoteAddr();
        return "ip:" + (remote == null ? "unknown" : remote);
    }

    private static String path(HttpServletRequest request) {
        String uri = request.getRequestURI();
        String context = request.getContextPath();
        if (context != null && !context.isEmpty() && uri.startsWith(context)) {
            return uri.substring(context.length());
        }
        return uri;
    }

    private static String sha256(String value) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is required", e);
        }
    }

    private static final class Window {
        private long startMillis;
        private long windowMillis;
        private int count;
    }
}
