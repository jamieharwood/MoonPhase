package org.iHarwood.visits;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Once a day, when visit shipping to Grafana Cloud Loki is configured, reads the public
 * Home Assistant Analytics custom-integration file and queues one line for the {@code orbitly}
 * integration ({@code source="hacs"}). A network or parse failure is logged and not queued, so a
 * later attempt can still record the day. It does not affect the dashboard or the Awtrix push.
 */
@Component
public class HaAnalyticsPoller {

    static final URI ANALYTICS = URI.create("https://analytics.home-assistant.io/custom_integrations.json");

    private static final Logger logger = LoggerFactory.getLogger(HaAnalyticsPoller.class);
    private static final int MAX_BYTES = 8 * 1024 * 1024;

    private final VisitProperties properties;
    private final LokiShipper shipper;
    private final JsonMapper json;
    private final HttpClient http;
    private final URI analyticsUrl;
    private LocalDate shippedOn;

    @Autowired
    public HaAnalyticsPoller(VisitProperties properties, LokiShipper shipper, JsonMapper json) {
        this(properties, shipper, json,
                HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build(), ANALYTICS);
    }

    HaAnalyticsPoller(VisitProperties properties, LokiShipper shipper, JsonMapper json, URI analyticsUrl) {
        this(properties, shipper, json,
                HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build(), analyticsUrl);
    }

    HaAnalyticsPoller(VisitProperties properties, LokiShipper shipper, JsonMapper json, HttpClient http, URI analyticsUrl) {
        this.properties = properties;
        this.shipper = shipper;
        this.json = json;
        this.http = http;
        this.analyticsUrl = analyticsUrl;
    }

    @Scheduled(cron = "${app.visits.ha-analytics-cron:0 20 4 * * *}", zone = "UTC")
    public void scheduledPoll() {
        try {
            poll(Instant.now());
        } catch (RuntimeException e) {
            logger.warn("Home Assistant Analytics was not recorded: {}", e.toString());
        }
    }

    /** @return true when a line was queued */
    boolean poll(Instant now) {
        if (!properties.isEnabled() || !properties.getLoki().isConfigured() || now == null) return false;
        LocalDate day = LocalDate.ofInstant(now, ZoneOffset.UTC);
        synchronized (this) {
            if (day.equals(shippedOn)) return false;
        }
        try {
            HaAnalyticsReport report = HaAnalyticsReport.parse(fetch());
            Map<String, Object> fields = new LinkedHashMap<>();
            fields.put("time", now.toString());
            fields.put("ha_analytics_active", report.active());
            fields.put("versions", report.versions());
            shipper.enqueue("hacs", "daily", now, json.writeValueAsString(fields));
            synchronized (this) {
                shippedOn = day;
            }
            logger.info("Home Assistant Analytics: {} active Orbitly installs", report.active());
            return true;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            logger.warn("Home Assistant Analytics poll was interrupted");
            return false;
        } catch (Exception e) {
            logger.warn("Home Assistant Analytics was not recorded ({}: {})",
                    e.getClass().getSimpleName(), e.getMessage());
            return false;
        }
    }

    private String fetch() throws IOException, InterruptedException {
        HttpRequest request = HttpRequest.newBuilder(analyticsUrl)
                .timeout(Duration.ofSeconds(20))
                .header("Accept", "application/json")
                .header("User-Agent", "Orbitly/1.0 (https://getorbitly.app)")
                .GET()
                .build();
        HttpResponse<byte[]> response = http.send(request, HttpResponse.BodyHandlers.ofByteArray());
        if (response.statusCode() / 100 != 2) {
            throw new IOException("HTTP " + response.statusCode());
        }
        byte[] body = response.body() == null ? new byte[0] : response.body();
        if (body.length > MAX_BYTES) {
            throw new IOException("response is too large");
        }
        return new String(body, StandardCharsets.UTF_8);
    }
}
