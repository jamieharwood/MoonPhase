package org.iHarwood.config;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * Per-client request limits for {@code /api/**} and {@code /mcp}.
 * Bound from {@code app.rate-limit.*} (env {@code APP_RATE_LIMIT_*}).
 */
@Validated
@ConfigurationProperties(prefix = "app.rate-limit")
public class RateLimitProperties {

    /** When false the filter is not registered. */
    private boolean enabled = true;

    @Valid
    private final Window api = new Window(120, 60);

    @Valid
    private final Window mcp = new Window(60, 60);

    /** Display pairing and heartbeats. Separate from {@link #api} so a home full of devices is not the dashboard's budget. */
    @Valid
    private final Window devices = new Window(60, 60);

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public Window getApi() {
        return api;
    }

    public Window getMcp() {
        return mcp;
    }

    public Window getDevices() {
        return devices;
    }

    /**
     * Fixed window: {@code capacity} requests per {@code windowSeconds} for one client.
     * 120/minute on {@code /api} covers a dashboard page (data, SSE, sky events, history)
     * plus chart changes; sky events refresh every six hours and the SSE stream is one request.
     */
    public static class Window {

        @Min(1)
        private int capacity;

        @Min(1)
        private int windowSeconds;

        public Window() {
        }

        public Window(int capacity, int windowSeconds) {
            this.capacity = capacity;
            this.windowSeconds = windowSeconds;
        }

        public int getCapacity() {
            return capacity;
        }

        public void setCapacity(int capacity) {
            this.capacity = capacity;
        }

        public int getWindowSeconds() {
            return windowSeconds;
        }

        public void setWindowSeconds(int windowSeconds) {
            this.windowSeconds = windowSeconds;
        }
    }
}
