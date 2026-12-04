package org.iHarwood.visits;

import jakarta.validation.constraints.Min;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * Visit analytics ({@code POST /api/visit}), bound from {@code app.visits.*}. With a Grafana Cloud
 * Loki URL, user and API key, visits are pushed to Loki in batches; without, they are only logged.
 */
@Validated
@ConfigurationProperties(prefix = "app.visits")
public class VisitProperties {

    /** When false, {@code /api/visit} accepts requests but records nothing. */
    private boolean enabled = true;

    /** How often queued visits are pushed to Loki. */
    @Min(1000)
    private long flushMs = 10_000;

    /** Most visits held while Loki is unreachable; the oldest are dropped beyond this. */
    @Min(100)
    private int maxQueue = 10_000;

    private final Loki loki = new Loki();

    public boolean isEnabled() { return enabled; }
    public void setEnabled(boolean enabled) { this.enabled = enabled; }
    public long getFlushMs() { return flushMs; }
    public void setFlushMs(long flushMs) { this.flushMs = flushMs; }
    public int getMaxQueue() { return maxQueue; }
    public void setMaxQueue(int maxQueue) { this.maxQueue = maxQueue; }
    public Loki getLoki() { return loki; }

    /** Grafana Cloud Loki: Connections → Data sources → Loki, or the "Send logs" page of the stack. */
    public static class Loki {
        /** e.g. https://logs-prod-012.grafana.net (the push path is added if missing). */
        private String url = "";
        /** The Loki user (instance) ID, a number. */
        private String user = "";
        /** A Grafana Cloud access policy token with the logs:write scope. */
        private String apiKey = "";

        public String getUrl() { return url; }
        public void setUrl(String url) { this.url = url == null ? "" : url.trim(); }
        public String getUser() { return user; }
        public void setUser(String user) { this.user = user == null ? "" : user.trim(); }
        public String getApiKey() { return apiKey; }
        public void setApiKey(String apiKey) { this.apiKey = apiKey == null ? "" : apiKey.trim(); }

        public boolean isConfigured() {
            return !url.isEmpty() && !user.isEmpty() && !apiKey.isEmpty();
        }

        /** The push endpoint, whether the configured URL includes the path or not. */
        public String pushUrl() {
            String base = url.endsWith("/") ? url.substring(0, url.length() - 1) : url;
            return base.endsWith("/loki/api/v1/push") ? base : base + "/loki/api/v1/push";
        }
    }
}
