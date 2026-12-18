package org.iHarwood.visits;

import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.time.Instant;

/**
 * Pushes visit records to Grafana Cloud Loki with its HTTP push API, in batches every
 * {@code app.visits.flush-ms}. Each record is one JSON log line in a stream
 * {@code {service_name="orbitly", source="…", event="…"}}. Web visits use {@code source="web"}
 * and {@code event="load|reload|back_forward"}. Home Assistant install sightings use
 * {@code source="ha"} and the daily Analytics total uses {@code source="hacs"}. Everything else
 * (country, visitor, version…) is in the line, for LogQL's {@code | json}.
 *
 * <p>While Loki is unreachable the records wait in memory (up to {@code app.visits.max-queue},
 * oldest dropped first) and go with the next successful push. Without Loki settings nothing is
 * queued: the records are only in the application log.
 */
@Component
public class LokiShipper {

    private static final Logger logger = LoggerFactory.getLogger(LokiShipper.class);
    private static final int BATCH = 500;

    record Entry(long epochNanos, String source, String event, String line) {}

    private record StreamKey(String source, String event) {}

    private final VisitProperties properties;
    private final JsonMapper json;
    private final HttpClient http;
    private final Deque<Entry> queue = new ArrayDeque<>();
    private long failingSince;          // 0 while pushes succeed; for logging the outage once

    @Autowired
    public LokiShipper(VisitProperties properties, JsonMapper json) {
        this(properties, json, HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build());
    }

    LokiShipper(VisitProperties properties, JsonMapper json, HttpClient http) {
        this.properties = properties;
        this.json = json;
        this.http = http;
        if (properties.getLoki().isConfigured()) {
            logger.info("Visits are sent to Grafana Cloud Loki at {}", properties.getLoki().pushUrl());
        } else {
            logger.info("Visits are logged only: set GRAFANA_LOKI_URL, GRAFANA_LOKI_USER and GRAFANA_LOKI_API_KEY "
                    + "to send them to Grafana Cloud");
        }
    }

    public void enqueue(VisitRecord record, String line) {
        enqueue("web", record.event(), record.time(), line);
    }

    /** One JSON line on the {@code source} stream ({@code web}, {@code ha} or {@code hacs}). */
    public void enqueue(String source, String event, Instant time, String line) {
        if (!properties.getLoki().isConfigured() || time == null || line == null) return;
        long nanos = time.getEpochSecond() * 1_000_000_000L + time.getNano();
        synchronized (queue) {
            queue.addLast(new Entry(nanos, source, event, line));
            while (queue.size() > properties.getMaxQueue()) queue.pollFirst();
        }
    }

    int queued() {
        synchronized (queue) { return queue.size(); }
    }

    @Scheduled(fixedDelayString = "${app.visits.flush-ms:10000}", initialDelayString = "${app.visits.flush-ms:10000}")
    public void flush() {
        if (!properties.getLoki().isConfigured()) return;
        while (true) {
            List<Entry> batch = new ArrayList<>();
            synchronized (queue) {
                while (batch.size() < BATCH && !queue.isEmpty()) batch.add(queue.pollFirst());
            }
            if (batch.isEmpty()) return;
            if (!push(batch)) {
                synchronized (queue) {                     // back to the front, to retry next time
                    for (int i = batch.size() - 1; i >= 0; i--) queue.addFirst(batch.get(i));
                    while (queue.size() > properties.getMaxQueue()) queue.pollFirst();
                }
                return;
            }
        }
    }

    @PreDestroy
    void flushOnShutdown() {
        flush();
    }

    /** Loki's push body: one stream per source and event, values as [nanosecond timestamp, line]. */
    String payload(List<Entry> batch) {
        Map<StreamKey, List<List<String>>> byStream = new LinkedHashMap<>();
        for (Entry e : batch) {
            byStream.computeIfAbsent(new StreamKey(e.source(), e.event()), k -> new ArrayList<>())
                    .add(List.of(Long.toString(e.epochNanos()), e.line()));
        }
        List<Map<String, Object>> streams = new ArrayList<>();
        byStream.forEach((key, values) -> streams.add(Map.of(
                "stream", Map.of("service_name", "orbitly", "source", key.source(), "event", key.event()),
                "values", values)));
        return json.writeValueAsString(Map.of("streams", streams));
    }

    private boolean push(List<Entry> batch) {
        VisitProperties.Loki loki = properties.getLoki();
        String auth = Base64.getEncoder().encodeToString(
                (loki.getUser() + ":" + loki.getApiKey()).getBytes(StandardCharsets.UTF_8));
        HttpRequest request = HttpRequest.newBuilder(URI.create(loki.pushUrl()))
                .timeout(Duration.ofSeconds(15))
                .header("Content-Type", "application/json")
                .header("Authorization", "Basic " + auth)
                .POST(HttpRequest.BodyPublishers.ofString(payload(batch)))
                .build();
        try {
            HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() / 100 == 2) {
                if (failingSince != 0) logger.info("Grafana Cloud Loki reachable again; sent the waiting visits");
                failingSince = 0;
                return true;
            }
            failed("HTTP " + response.statusCode() + " " + abbreviate(response.body()));
            // A 4xx other than rate limiting won't succeed on retry (bad credentials, bad line).
            return response.statusCode() / 100 == 4 && response.statusCode() != 429;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        } catch (Exception e) {
            failed(e.getClass().getSimpleName() + ": " + e.getMessage());
            return false;
        }
    }

    private void failed(String why) {
        if (failingSince == 0) {
            failingSince = System.currentTimeMillis();
            logger.warn("Could not send visits to Grafana Cloud Loki ({}); will keep retrying", why);
        } else {
            logger.debug("Still could not send visits to Grafana Cloud Loki: {}", why);
        }
    }

    private static String abbreviate(String s) {
        if (s == null) return "";
        s = s.strip();
        return s.length() > 200 ? s.substring(0, 200) + "…" : s;
    }
}
