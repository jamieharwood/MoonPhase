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
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;

/**
 * Near-Earth close approaches from NASA/JPL CNEOS, cached in memory only. Nothing here is
 * written to {@code AstronomicalSnapshot}, history, Awtrix, or the MCP tools.
 *
 * <p>The upstream API sends no CORS header, so the browser never calls it. {@code date-max=+60}
 * is sixty days ahead; the plus is percent-encoded because a raw {@code +} in a query is a space.
 * A fresh value lasts 12 hours and a failed refresh may keep serving it for 48 hours.
 */
@Component
@ConditionalOnWebApplication
@ConditionalOnProperty(prefix = "app.feeds", name = "enabled", havingValue = "true", matchIfMissing = true)
public class AsteroidsFeed {

    private static final Logger logger = LoggerFactory.getLogger(AsteroidsFeed.class);
    private static final JsonMapper JSON = JsonMapper.shared();

    static final URI CAD = URI.create(
            "https://ssd-api.jpl.nasa.gov/cad.api?dist-max=0.05&date-min=now&date-max=%2B60"
                    + "&sort=date&diameter=true&fullname=true");

    /** Astronomical units in one mean lunar distance. {@code 0.0117 AU} is about {@code 4.6 LD}. */
    static final double AU_PER_LUNAR_DISTANCE = 0.0025696;

    /** {@code D (km) = 1329 / sqrt(albedo) * 10^(-H/5)}. */
    static final double DIAMETER_NUMERATOR_KM = 1329.0;

    /** Higher albedo, smaller body, for a given absolute magnitude. */
    static final double ALBEDO_MIN_DIAMETER = 0.25;

    /** Lower albedo, larger body, for a given absolute magnitude. */
    static final double ALBEDO_MAX_DIAMETER = 0.05;

    private static final Duration ONE_HOUR = Duration.ofHours(1);
    private static final DateTimeFormatter CAD_MINUTE = DateTimeFormatter.ofPattern("uuuu-MMM-dd HH:mm", Locale.ENGLISH);
    private static final DateTimeFormatter CAD_SECOND = DateTimeFormatter.ofPattern("uuuu-MMM-dd HH:mm:ss", Locale.ENGLISH);

    private final FeedHttp http;
    private final Clock clock;
    private final FeedCache<AsteroidsReport.Page> cache;

    @Autowired
    public AsteroidsFeed(FeedHttp http, ExecutorService applicationTaskExecutor, AppProperties properties) {
        this(http, applicationTaskExecutor, properties.getFeeds(), Clock.systemUTC());
    }

    AsteroidsFeed(FeedHttp http, Executor executor, AppProperties.Feeds feeds, Clock clock) {
        this.http = http;
        this.clock = clock;
        this.cache = new FeedCache<>(feeds.getAsteroidsTtl(), feeds.getAsteroidsStale(),
                executor, clock, this::load);
    }

    /** Upcoming approaches, already limited to {@code max}. Empty when nothing is cached. */
    public Optional<FeedCache.Snapshot<AsteroidsReport.Page>> approaches(int max) {
        return cache.get().map(snap -> new FeedCache.Snapshot<>(
                snap.value().upcoming(clock.instant(), max),
                snap.fetchedAt(),
                snap.stale()));
    }

    private AsteroidsReport.Page load() {
        try {
            return parse(http.get(CAD));
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            logger.warn("JPL close-approach refresh interrupted");
            throw new IllegalStateException(interrupted);
        } catch (IOException failed) {
            logger.warn("JPL close-approach refresh failed: {}", failed.getMessage());
            throw new IllegalStateException(failed);
        }
    }

    /**
     * Parse a CAD API document. Rows are chronological and still include approaches that have
     * already passed; {@link AsteroidsReport.Page#upcoming} drops those at response time.
     * A row with no name, no distance, or an unreadable date is skipped. A document without
     * {@code fields} and {@code data} is rejected so a bad payload is not cached as "none".
     */
    static AsteroidsReport.Page parse(String json) {
        JsonNode root = tree(json);
        if (root == null || !root.isObject() || !root.path("fields").isArray() || !root.path("data").isArray()) {
            throw new IllegalStateException("JPL CAD payload is missing data");
        }
        Map<String, Integer> columns = columns(root.get("fields"));
        List<AsteroidsReport.Approach> approaches = new ArrayList<>();
        for (JsonNode row : root.get("data")) {
            AsteroidsReport.Approach approach = approach(row, columns);
            if (approach != null) {
                approaches.add(approach);
            }
        }
        approaches.sort(Comparator.comparing(item -> Instant.parse(item.time())));
        return new AsteroidsReport.Page(approaches);
    }

    /**
     * True when {@code t_sigma_f} is longer than one hour. {@code HH:MM} and {@code DD_HH:MM}
     * are both accepted. A leading {@code <} is an upper bound ({@code < 00:01} is under a
     * minute). Exactly one hour is not flagged. Blank or unreadable text is not flagged.
     */
    static boolean timeUncertain(String sigma) {
        Duration duration = sigma(sigma);
        return duration != null && duration.compareTo(ONE_HOUR) > 0;
    }

    private static AsteroidsReport.Approach approach(JsonNode row, Map<String, Integer> columns) {
        if (row == null || !row.isArray()) {
            return null;
        }
        String name = displayName(text(cell(row, columns, "fullname")), text(cell(row, columns, "des")));
        Instant when = parseCadTime(text(cell(row, columns, "cd")));
        Double distanceAu = number(cell(row, columns, "dist"));
        if (name == null || when == null || distanceAu == null || !Double.isFinite(distanceAu) || distanceAu < 0) {
            return null;
        }
        double[] size = diameterKm(number(cell(row, columns, "diameter")), number(cell(row, columns, "h")));
        Double speed = number(cell(row, columns, "v_rel"));
        if (speed != null && !Double.isFinite(speed)) {
            speed = null;
        }
        return new AsteroidsReport.Approach(
                name,
                when.toString(),
                timeUncertain(text(cell(row, columns, "t_sigma_f"))),
                distanceAu / AU_PER_LUNAR_DISTANCE,
                size == null ? null : size[0],
                size == null ? null : size[1],
                speed);
    }

    /**
     * A positive measured {@code diameter} (km) is used as a single size. Otherwise the
     * absolute magnitude {@code h} becomes a range from albedo {@code 0.25} (smaller) to
     * {@code 0.05} (larger). Missing {@code h} omits the size.
     */
    static double[] diameterKm(Double diameterKm, Double absoluteMagnitude) {
        if (diameterKm != null && Double.isFinite(diameterKm) && diameterKm > 0) {
            return new double[] {diameterKm, diameterKm};
        }
        if (absoluteMagnitude == null || !Double.isFinite(absoluteMagnitude)) {
            return null;
        }
        double factor = Math.pow(10, -absoluteMagnitude / 5.0);
        double min = DIAMETER_NUMERATOR_KM / Math.sqrt(ALBEDO_MIN_DIAMETER) * factor;
        double max = DIAMETER_NUMERATOR_KM / Math.sqrt(ALBEDO_MAX_DIAMETER) * factor;
        if (!Double.isFinite(min) || !Double.isFinite(max) || max <= 0) {
            return null;
        }
        return new double[] {min, max};
    }

    private static Duration sigma(String sigma) {
        if (sigma == null || sigma.isBlank()) {
            return null;
        }
        String text = sigma.trim();
        if (text.startsWith("<")) {
            text = text.substring(1).trim();
        }
        String daysPart = "0";
        String clock = text;
        int split = text.indexOf('_');
        if (split >= 0) {
            daysPart = text.substring(0, split).trim();
            clock = text.substring(split + 1).trim();
        }
        String[] parts = clock.split(":");
        if (parts.length < 2) {
            return null;
        }
        try {
            long days = Long.parseLong(daysPart);
            long hours = Long.parseLong(parts[0].trim());
            long minutes = Long.parseLong(parts[1].trim());
            if (days < 0 || hours < 0 || minutes < 0) {
                return null;
            }
            return Duration.ofDays(days).plusHours(hours).plusMinutes(minutes);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    static Instant parseCadTime(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String text = value.trim();
        try {
            LocalDateTime parsed = LocalDateTime.parse(text, text.length() > 17 ? CAD_SECOND : CAD_MINUTE);
            return parsed.toInstant(ZoneOffset.UTC);
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    private static Map<String, Integer> columns(JsonNode fields) {
        Map<String, Integer> columns = new HashMap<>();
        int index = 0;
        for (JsonNode field : fields) {
            if (field != null && field.isString()) {
                columns.put(field.asString(), index);
            }
            index++;
        }
        return columns;
    }

    private static JsonNode cell(JsonNode row, Map<String, Integer> columns, String name) {
        Integer index = columns.get(name);
        if (index == null || index < 0 || index >= row.size()) {
            return null;
        }
        return row.get(index);
    }

    private static String displayName(String fullname, String designation) {
        String name = collapse(fullname);
        return name != null ? name : collapse(designation);
    }

    private static String collapse(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim().replaceAll("\\s+", " ");
        return trimmed.isEmpty() ? null : trimmed;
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
