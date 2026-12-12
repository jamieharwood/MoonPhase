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
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;

/**
 * CelesTrak OMM elements for ISS, Tiangong (Tianhe) and Hubble, with the existing TLE
 * API as a fallback. The catalog numbers are a fixed allow-list: this type never builds
 * a URL from an id outside that list, so the route cannot be used as an open proxy.
 * CelesTrak asks for at most one pull of a GP set per two hours; the fresh TTL matches that.
 * Cached in memory only — nothing here is written to the snapshot, history, Awtrix, or MCP.
 */
@Component
@ConditionalOnWebApplication
@ConditionalOnProperty(prefix = "app.feeds", name = "enabled", havingValue = "true", matchIfMissing = true)
public class SatelliteElementsFeed {

    private static final Logger logger = LoggerFactory.getLogger(SatelliteElementsFeed.class);
    private static final JsonMapper JSON = JsonMapper.shared();

    /**
     * NORAD catalog numbers, in display order. {@code 48274} is CSS (TIANHE), 2021-035A,
     * confirmed against CelesTrak GP data (object name {@code CSS (TIANHE)}).
     */
    static final int ISS = 25544;
    static final int TIANGONG = 48274;
    static final int HUBBLE = 20580;

    static final List<Integer> ALLOWED_IDS = List.of(ISS, TIANGONG, HUBBLE);
    private static final Set<Integer> ALLOWED = Set.copyOf(ALLOWED_IDS);

    private static final String CELESTRAK = "https://celestrak.org/NORAD/elements/gp.php?CATNR=%d&FORMAT=json";
    private static final String TLE_API = "https://tle.ivanstanojevic.me/api/tle/%d";

    /** How long to stay away from CelesTrak after it answers 429 and no elements could be kept. */
    static final Duration THROTTLE_HOLDOFF = Duration.ofHours(2);

    private static final List<String> OMM_FIELDS = List.of(
            "EPOCH", "MEAN_MOTION", "ECCENTRICITY", "INCLINATION", "RA_OF_ASC_NODE",
            "ARG_OF_PERICENTER", "MEAN_ANOMALY", "BSTAR", "MEAN_MOTION_DOT", "MEAN_MOTION_DDOT");

    private final FeedHttp http;
    private final FeedCache<SatelliteElements> cache;

    @Autowired
    public SatelliteElementsFeed(FeedHttp http, ExecutorService applicationTaskExecutor, AppProperties properties) {
        this(http, applicationTaskExecutor, properties.getFeeds(), Clock.systemUTC());
    }

    SatelliteElementsFeed(FeedHttp http, Executor executor, AppProperties.Feeds feeds, Clock clock) {
        this.http = http;
        this.cache = new FeedCache<>(feeds.getSatelliteElementsTtl(), feeds.getSatelliteElementsStale(),
                executor, clock, this::load);
    }

    public Optional<FeedCache.Snapshot<SatelliteElements>> elements() {
        return cache.get();
    }

    /**
     * Allow-listed ids from a comma-separated query. Blank means all three, in display order.
     * Anything else — a non-number, or a catalog number outside the list — is rejected.
     */
    static List<Integer> parseIds(String raw) {
        if (raw == null || raw.isBlank()) {
            return ALLOWED_IDS;
        }
        if (raw.length() > 80) {
            throw new IllegalArgumentException("unknown satellite id");
        }
        LinkedHashSet<Integer> ids = new LinkedHashSet<>();
        for (String part : raw.split(",")) {
            String token = part.trim();
            if (token.isEmpty()) {
                continue;
            }
            int id;
            try {
                id = Integer.parseInt(token);
            } catch (NumberFormatException rejected) {
                throw new IllegalArgumentException("unknown satellite id");
            }
            if (!ALLOWED.contains(id)) {
                throw new IllegalArgumentException("unknown satellite id");
            }
            ids.add(id);
        }
        return ids.isEmpty() ? ALLOWED_IDS : List.copyOf(ids);
    }

    /** CelesTrak GP URL. Refuses any id outside {@link #ALLOWED_IDS}. */
    static URI celestrakUri(int noradId) {
        requireAllowed(noradId);
        return URI.create(CELESTRAK.formatted(noradId));
    }

    /** TLE fallback URL. Refuses any id outside {@link #ALLOWED_IDS}. */
    static URI tleUri(int noradId) {
        requireAllowed(noradId);
        return URI.create(TLE_API.formatted(noradId));
    }

    private SatelliteElements load() {
        boolean celestrakOpen = true;
        boolean throttled = false;
        List<SatelliteElements.Satellite> satellites = new ArrayList<>();
        for (Craft craft : Craft.values()) {
            Loaded loaded = loadCraft(craft, celestrakOpen);
            if (loaded.throttled()) {
                throttled = true;
                celestrakOpen = false;
            }
            if (loaded.satellite() != null) {
                satellites.add(loaded.satellite());
            }
        }
        if (satellites.isEmpty()) {
            if (throttled) {
                throw new FeedCache.HoldOff(THROTTLE_HOLDOFF);
            }
            throw new IllegalStateException("satellite elements unavailable");
        }
        return new SatelliteElements(satellites);
    }

    private Loaded loadCraft(Craft craft, boolean celestrakOpen) {
        if (celestrakOpen) {
            try {
                return Loaded.found(parseOmm(craft, http.get(celestrakUri(craft.noradId))));
            } catch (FeedHttp.UpstreamException failed) {
                boolean hold = failed.status() == 429;
                logger.warn("CelesTrak elements for {} unavailable: {}", craft.noradId, failed.getMessage());
                return new Loaded(tryTle(craft), hold);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException(interrupted);
            } catch (IOException | RuntimeException failed) {
                logger.warn("CelesTrak elements for {} unavailable: {}", craft.noradId, failed.getMessage());
            }
        }
        return new Loaded(tryTle(craft), !celestrakOpen);
    }

    private SatelliteElements.Satellite tryTle(Craft craft) {
        try {
            return parseTle(craft, http.get(tleUri(craft.noradId)));
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(interrupted);
        } catch (IOException | RuntimeException failed) {
            logger.warn("TLE fallback for {} unavailable: {}", craft.noradId, failed.getMessage());
            return null;
        }
    }

    static SatelliteElements.Satellite parseOmm(Craft craft, String json) {
        JsonNode root = read(json);
        JsonNode obj = root;
        if (root != null && root.isArray()) {
            obj = root.isEmpty() ? null : root.get(0);
        }
        if (obj == null || !obj.isObject()) {
            throw new IllegalStateException("OMM object missing");
        }
        int id = catalogId(obj.get("NORAD_CAT_ID"));
        if (id != craft.noradId) {
            throw new IllegalStateException("OMM catalog id does not match");
        }
        for (String field : OMM_FIELDS) {
            if (number(obj.get(field)) == null && !"EPOCH".equals(field)) {
                throw new IllegalStateException("OMM field missing: " + field);
            }
        }
        Instant epoch = parseEpoch(obj.path("EPOCH").asString(null));
        if (epoch == null) {
            throw new IllegalStateException("OMM epoch missing");
        }
        String name = cleanName(obj.path("OBJECT_NAME").asString(null), craft.fallbackName);
        return new SatelliteElements.Satellite(craft.noradId, craft.key, name, "celestrak", obj, null, null, epoch.toString());
    }

    static SatelliteElements.Satellite parseTle(Craft craft, String json) {
        JsonNode root = read(json);
        if (root == null || !root.isObject()) {
            throw new IllegalStateException("TLE object missing");
        }
        String line1 = text(root.get("line1"));
        String line2 = text(root.get("line2"));
        if (line1 == null || line2 == null || line1.length() != 69 || line2.length() != 69
                || !line1.startsWith("1 ") || !line2.startsWith("2 ")) {
            throw new IllegalStateException("TLE lines missing");
        }
        if (catalogField(line1) != craft.noradId || catalogField(line2) != craft.noradId) {
            throw new IllegalStateException("TLE catalog id does not match");
        }
        Instant epoch = tleEpoch(line1);
        if (epoch == null) {
            throw new IllegalStateException("TLE epoch missing");
        }
        String name = cleanName(root.path("name").asString(null), craft.fallbackName);
        return new SatelliteElements.Satellite(craft.noradId, craft.key, name, "tle", null, line1, line2, epoch.toString());
    }

    /** Epoch year and day-of-year from TLE line 1 columns 19–32. */
    static Instant tleEpoch(String line1) {
        if (line1 == null || line1.length() < 32) {
            return null;
        }
        try {
            int year = Integer.parseInt(line1.substring(18, 20).trim());
            year += year >= 57 ? 1900 : 2000;
            double day = Double.parseDouble(line1.substring(20, 32).trim());
            int whole = (int) Math.floor(day);
            if (whole < 1) {
                return null;
            }
            long nanos = Math.round((day - whole) * 86400d * 1_000_000_000d);
            if (nanos >= 86_400_000_000_000L) {
                whole += 1;
                nanos = 0;
            }
            return LocalDate.ofYearDay(year, whole).atStartOfDay(ZoneOffset.UTC).toInstant().plusNanos(nanos);
        } catch (RuntimeException failed) {
            return null;
        }
    }

    private static int catalogField(String line) {
        String digits = line.substring(2, 7).replaceAll("\\D", "");
        if (digits.isEmpty()) {
            return -1;
        }
        try {
            return Integer.parseInt(digits);
        } catch (NumberFormatException failed) {
            return -1;
        }
    }

    private static int catalogId(JsonNode node) {
        if (node == null || node.isNull()) {
            return -1;
        }
        if (node.isNumber()) {
            return node.asInt();
        }
        if (node.isString()) {
            try {
                return Integer.parseInt(node.asString().trim());
            } catch (NumberFormatException failed) {
                return -1;
            }
        }
        return -1;
    }

    private static Double number(JsonNode node) {
        if (node == null || node.isNull()) {
            return null;
        }
        double value;
        if (node.isNumber()) {
            value = node.asDouble();
        } else if (node.isString()) {
            try {
                value = Double.parseDouble(node.asString().trim());
            } catch (NumberFormatException failed) {
                return null;
            }
        } else {
            return null;
        }
        return Double.isFinite(value) ? value : null;
    }

    static Instant parseEpoch(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String text = raw.trim().replace(' ', 'T');
        if (text.endsWith("Z") || text.indexOf('+', 10) > 0 || text.lastIndexOf('-') > 9) {
            try {
                return Instant.parse(text);
            } catch (DateTimeParseException ignored) {
                // Try a local date-time below.
            }
        }
        int dot = text.indexOf('.');
        if (dot >= 0 && text.length() - dot - 1 > 9) {
            text = text.substring(0, dot + 10);
        }
        try {
            return LocalDateTime.parse(text).toInstant(ZoneOffset.UTC);
        } catch (DateTimeParseException failed) {
            return null;
        }
    }

    private static String cleanName(String raw, String fallback) {
        if (raw == null) {
            return fallback;
        }
        String trimmed = raw.trim();
        if (trimmed.isEmpty()) {
            return fallback;
        }
        return trimmed.length() > 80 ? trimmed.substring(0, 80) : trimmed;
    }

    private static String text(JsonNode node) {
        if (node == null || node.isNull() || !node.isString()) {
            return null;
        }
        String value = node.asString();
        return value == null || value.isBlank() ? null : value;
    }

    private static JsonNode read(String json) {
        if (json == null || json.isBlank()) {
            return null;
        }
        try {
            return JSON.readTree(json);
        } catch (RuntimeException failed) {
            return null;
        }
    }

    private static void requireAllowed(int noradId) {
        if (!ALLOWED.contains(noradId)) {
            throw new IllegalArgumentException("unknown satellite id");
        }
    }

    /** The three stations, in the order the dashboard shows them. */
    enum Craft {
        ISS(SatelliteElementsFeed.ISS, "iss", "ISS (ZARYA)"),
        TIANGONG(SatelliteElementsFeed.TIANGONG, "tiangong", "CSS (TIANHE)"),
        HUBBLE(SatelliteElementsFeed.HUBBLE, "hubble", "HST");

        final int noradId;
        final String key;
        final String fallbackName;

        Craft(int noradId, String key, String fallbackName) {
            this.noradId = noradId;
            this.key = key;
            this.fallbackName = fallbackName;
        }
    }

    private record Loaded(SatelliteElements.Satellite satellite, boolean throttled) {
        static Loaded found(SatelliteElements.Satellite satellite) {
            return new Loaded(satellite, false);
        }
    }
}
