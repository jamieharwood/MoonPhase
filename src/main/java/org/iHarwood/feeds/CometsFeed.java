package org.iHarwood.feeds;

import org.iHarwood.config.AppProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.net.URI;
import java.time.Clock;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;

/**
 * Bright comets from the Comet Observation Database (COBS), cached in memory only.
 * Nothing here is written to {@code AstronomicalSnapshot}, history, Awtrix, or the MCP tools.
 *
 * <p>The list is about half a megabyte and sends no CORS header, so it is fetched here.
 * The request does not advertise gzip; {@link FeedHttp} inflates a gzip body if one arrives,
 * because {@code java.net.http} leaves compressed bytes as-is. A fresh value lasts 6 hours
 * and a failed refresh may keep serving it for 48 hours.
 */
@Component
@ConditionalOnWebApplication
@ConditionalOnProperty(prefix = "app.feeds", name = "enabled", havingValue = "true", matchIfMissing = true)
public class CometsFeed {

    private static final Logger logger = LoggerFactory.getLogger(CometsFeed.class);
    private static final JsonMapper JSON = JsonMapper.shared();

    static final URI COMETS = URI.create("https://cobs.si/api/comet_list.api");

    /** How many comets the dashboard lists. */
    static final int LIMIT = 5;

    private final FeedHttp http;
    private final double maxMag;
    private final FeedCache<CometsReport.Page> cache;

    @Autowired
    public CometsFeed(FeedHttp http, ExecutorService applicationTaskExecutor, AppProperties properties) {
        this(http, applicationTaskExecutor, properties.getFeeds(), Clock.systemUTC());
    }

    CometsFeed(FeedHttp http, Executor executor, AppProperties.Feeds feeds, Clock clock) {
        this.http = http;
        this.maxMag = feeds.getComets().getMaxMag();
        this.cache = new FeedCache<>(feeds.getCometsTtl(), feeds.getCometsStale(),
                executor, clock, this::load);
    }

    public Optional<FeedCache.Snapshot<CometsReport.Page>> bright() {
        return cache.get();
    }

    private CometsReport.Page load() {
        try {
            return parse(http.get(COMETS), maxMag);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            logger.warn("COBS comet refresh interrupted");
            throw new IllegalStateException(interrupted);
        } catch (IOException failed) {
            logger.warn("COBS comet refresh failed: {}", failed.getMessage());
            throw new IllegalStateException(failed);
        }
    }

    /**
     * Active comets whose {@code current_mag} parses and is at most {@code maxMag}, brightest
     * first, at most {@link #LIMIT}. Null, blank, and unreadable magnitudes are skipped.
     * A document without an {@code objects} array is rejected so it is not cached as "none".
     */
    static CometsReport.Page parse(String json, double maxMag) {
        JsonNode root = tree(json);
        if (root == null || !root.isObject() || !root.path("objects").isArray()) {
            throw new IllegalStateException("COBS payload is missing objects");
        }
        List<CometsReport.Comet> comets = new ArrayList<>();
        for (JsonNode node : root.get("objects")) {
            CometsReport.Comet comet = comet(node, maxMag);
            if (comet != null) {
                comets.add(comet);
            }
        }
        comets.sort(Comparator.comparingDouble(CometsReport.Comet::currentMag)
                .thenComparing(CometsReport.Comet::fullname, Comparator.nullsLast(String::compareTo)));
        if (comets.size() > LIMIT) {
            comets = new ArrayList<>(comets.subList(0, LIMIT));
        }
        return new CometsReport.Page(comets);
    }

    private static CometsReport.Comet comet(JsonNode node, double maxMag) {
        if (node == null || !node.isObject() || !active(node.get("is_active"))) {
            return null;
        }
        String name = text(node.get("fullname"));
        Double magnitude = number(node.get("current_mag"));
        if (name == null || magnitude == null || !Double.isFinite(magnitude) || magnitude > maxMag) {
            return null;
        }
        return new CometsReport.Comet(
                name,
                magnitude,
                number(node.get("peak_mag")),
                text(node.get("peak_mag_date")),
                text(node.get("perihelion_date")));
    }

    private static boolean active(JsonNode node) {
        if (node == null || node.isNull() || node.isMissingNode()) {
            return false;
        }
        if (node.isBoolean()) {
            return node.asBoolean();
        }
        return node.isString() && node.asString().trim().equalsIgnoreCase("true");
    }

    private static Double number(JsonNode node) {
        if (node == null || node.isNull() || node.isMissingNode()) {
            return null;
        }
        if (node.isNumber()) {
            return node.asDouble();
        }
        if (!node.isString()) {
            return null;
        }
        String text = node.asString().trim();
        if (text.isEmpty() || text.equalsIgnoreCase("null") || text.equalsIgnoreCase("n/a")) {
            return null;
        }
        try {
            return Double.parseDouble(text);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static String text(JsonNode node) {
        if (node == null || node.isNull() || node.isMissingNode()) {
            return null;
        }
        String value = node.asString().trim();
        if (value.isEmpty() || value.equalsIgnoreCase("null")) {
            return null;
        }
        return value;
    }

    private static JsonNode tree(String json) {
        if (json == null || json.isBlank()) {
            return null;
        }
        try {
            return JSON.readTree(json);
        } catch (RuntimeException e) {
            return null;
        }
    }
}
