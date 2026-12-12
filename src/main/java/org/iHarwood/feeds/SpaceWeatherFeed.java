package org.iHarwood.feeds;

import org.iHarwood.MoonPhaseModule.GeomagneticForecast;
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
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.TreeMap;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;

/**
 * NOAA SWPC space weather and the Ovation aurora oval. Cached in memory only — nothing here
 * is written to {@code AstronomicalSnapshot}, history, Awtrix, or the MCP tools.
 * {@code AuroraKpFetcher} keeps its own cache for the dashboard snapshot.
 */
@Component
@ConditionalOnWebApplication
@ConditionalOnProperty(prefix = "app.feeds", name = "enabled", havingValue = "true", matchIfMissing = true)
public class SpaceWeatherFeed {

    private static final Logger logger = LoggerFactory.getLogger(SpaceWeatherFeed.class);
    private static final JsonMapper JSON = JsonMapper.shared();

    static final URI OBSERVED = URI.create("https://services.swpc.noaa.gov/products/noaa-planetary-k-index.json");
    static final URI FORECAST = URI.create("https://services.swpc.noaa.gov/products/noaa-planetary-k-index-forecast.json");
    static final URI SCALES = URI.create("https://services.swpc.noaa.gov/products/noaa-scales.json");
    static final URI MAG = URI.create("https://services.swpc.noaa.gov/json/rtsw/rtsw_mag_1m.json");
    static final URI WIND = URI.create("https://services.swpc.noaa.gov/json/rtsw/rtsw_wind_1m.json");
    static final URI OVAL = URI.create("https://services.swpc.noaa.gov/json/ovation_aurora_latest.json");

    /** Bars on the strip: 24 × 3 hours covers the recent past and the forecast ahead. */
    static final int KP_BARS = 24;
    static final int OVAL_STEP_DEGREES = 2;
    /** Leave room for the JSON envelope so the oval response stays under about 50 KB. */
    static final int MAX_OVAL_POINTS_CHARS = 49_000;

    private final FeedHttp http;
    private final Clock clock;
    private final FeedCache<SpaceWeatherReport.Report> weather;
    private final FeedCache<SpaceWeatherReport.AuroraOval> oval;

    @Autowired
    public SpaceWeatherFeed(FeedHttp http, ExecutorService applicationTaskExecutor, AppProperties properties) {
        this(http, applicationTaskExecutor, properties.getFeeds(), Clock.systemUTC());
    }

    SpaceWeatherFeed(FeedHttp http, Executor executor, AppProperties.Feeds feeds, Clock clock) {
        this.http = http;
        this.clock = clock;
        this.weather = new FeedCache<>(feeds.getSpaceWeatherTtl(), feeds.getSpaceWeatherStale(),
                executor, clock, this::loadWeather);
        this.oval = new FeedCache<>(feeds.getAuroraOvalTtl(), feeds.getAuroraOvalStale(),
                executor, clock, this::loadOval);
    }

    public Optional<FeedCache.Snapshot<SpaceWeatherReport.Report>> spaceWeather() {
        return weather.get();
    }

    public Optional<FeedCache.Snapshot<SpaceWeatherReport.AuroraOval>> auroraOval() {
        return oval.get();
    }

    private SpaceWeatherReport.Report loadWeather() {
        try {
            String observed = getOrNull(OBSERVED);
            String forecast = getOrNull(FORECAST);
            if (observed == null && forecast == null) {
                throw new IOException("Kp feeds unavailable");
            }
            SpaceWeatherReport.Report report = parseWeather(observed, forecast, getOrNull(SCALES),
                    getOrNull(MAG), getOrNull(WIND), clock.instant());
            if (report.kp().isEmpty()) {
                throw new IOException("Kp feeds returned no usable points");
            }
            return report;
        } catch (RuntimeException | IOException failed) {
            logger.warn("Space weather refresh failed: {}", failed.getMessage());
            throw failed instanceof RuntimeException runtime ? runtime : new IllegalStateException(failed);
        }
    }

    private SpaceWeatherReport.AuroraOval loadOval() {
        try {
            return parseOval(http.get(OVAL));
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            logger.warn("Aurora oval refresh interrupted");
            throw new IllegalStateException(interrupted);
        } catch (IOException | RuntimeException failed) {
            logger.warn("Aurora oval refresh failed: {}", failed.getMessage());
            throw failed instanceof RuntimeException runtime ? runtime : new IllegalStateException(failed);
        }
    }

    private String getOrNull(URI uri) {
        try {
            return http.get(uri);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            logger.warn("Interrupted fetching {}", uri);
            return null;
        } catch (IOException failed) {
            logger.warn("Failed to fetch {}: {}", uri, failed.getMessage());
            return null;
        }
    }

    static SpaceWeatherReport.Report parseWeather(String observedJson, String forecastJson, String scalesJson,
                                                   String magJson, String windJson, Instant now) {
        TreeMap<Instant, SpaceWeatherReport.KpPoint> points = new TreeMap<>();
        readKp(points, tree(forecastJson), true);
        readKp(points, tree(observedJson), false);
        List<SpaceWeatherReport.KpPoint> window = window(new ArrayList<>(points.values()), now);
        GeomagneticForecast.Alert alert = GeomagneticForecast.parse(scalesJson, forecastJson, now);
        return new SpaceWeatherReport.Report(window, readScales(tree(scalesJson)), readWind(tree(magJson), tree(windJson)), alert);
    }

    static SpaceWeatherReport.AuroraOval parseOval(String json) {
        JsonNode root = tree(json);
        JsonNode coordinates = root == null ? null : root.get("coordinates");
        if (coordinates == null || !coordinates.isArray()) {
            throw new IllegalStateException("Ovation grid is missing");
        }
        List<int[]> points = new ArrayList<>();
        for (JsonNode cell : coordinates) {
            if (cell == null || !cell.isArray() || cell.size() < 3) {
                continue;
            }
            if (!cell.get(0).isNumber() || !cell.get(1).isNumber() || !cell.get(2).isNumber()) {
                continue;
            }
            int lon = cell.get(0).asInt();
            int lat = cell.get(1).asInt();
            int probability = cell.get(2).asInt();
            if ((lon & 1) != 0 || (lat & 1) != 0 || probability <= 0) {
                continue;
            }
            if (lon < 0 || lon > 359 || lat < -90 || lat > 90) {
                continue;
            }
            points.add(new int[] {lon, lat, probability});
        }
        points = limitOval(points);
        String observedAt = root.path("Observation Time").asString(null);
        String forecastAt = root.path("Forecast Time").asString(null);
        return new SpaceWeatherReport.AuroraOval(isoOrRaw(observedAt), isoOrRaw(forecastAt), OVAL_STEP_DEGREES, points);
    }

    private static void readKp(TreeMap<Instant, SpaceWeatherReport.KpPoint> into, JsonNode array, boolean forecast) {
        if (array == null || !array.isArray()) {
            return;
        }
        for (JsonNode row : array) {
            if (row == null || !row.isObject()) {
                continue;
            }
            Instant time = parseTime(row.path("time_tag").asString(null));
            Double kp = kpValue(row);
            if (time == null || kp == null) {
                continue;
            }
            String kind = forecast ? kind(row.path("observed").asString(null)) : "observed";
            String scale = scaleText(row.get("noaa_scale"));
            String iso = time.toString();
            SpaceWeatherReport.KpPoint existing = into.get(time);
            if (!forecast && existing != null && !"observed".equals(existing.kind())) {
                // The observed product must not overwrite an estimated or predicted slot.
                continue;
            }
            if (!forecast && existing != null) {
                scale = existing.scale();
                kind = "observed";
            }
            into.put(time, new SpaceWeatherReport.KpPoint(iso, kp, kind, scale, false));
        }
    }

    private static List<SpaceWeatherReport.KpPoint> window(List<SpaceWeatherReport.KpPoint> sorted, Instant now) {
        List<SpaceWeatherReport.KpPoint> marked = new ArrayList<>(sorted.size());
        int currentIndex = -1;
        for (int i = 0; i < sorted.size(); i++) {
            SpaceWeatherReport.KpPoint point = sorted.get(i);
            Instant time = Instant.parse(point.time());
            boolean current = !now.isBefore(time) && now.isBefore(time.plus(Duration.ofHours(3)));
            if (!time.isAfter(now)) {
                currentIndex = i;
            }
            marked.add(current
                    ? new SpaceWeatherReport.KpPoint(point.time(), point.kp(), point.kind(), point.scale(), true)
                    : point);
        }
        if (marked.size() <= KP_BARS) {
            return List.copyOf(marked);
        }
        int anchor = currentIndex < 0 ? 0 : currentIndex;
        int start = anchor - 7;
        if (start < 0) {
            start = 0;
        }
        if (start + KP_BARS > marked.size()) {
            start = marked.size() - KP_BARS;
        }
        return List.copyOf(marked.subList(start, start + KP_BARS));
    }

    private static SpaceWeatherReport.Geomagnetic readScales(JsonNode root) {
        if (root == null || !root.isObject()) {
            return new SpaceWeatherReport.Geomagnetic(null, null, List.of());
        }
        List<SpaceWeatherReport.OutlookDay> days = new ArrayList<>(4);
        for (int day = 0; day <= 3; day++) {
            JsonNode node = root.get(Integer.toString(day));
            if (node == null || !node.isObject()) {
                continue;
            }
            JsonNode g = node.path("G");
            days.add(new SpaceWeatherReport.OutlookDay(day, text(node.get("DateStamp")),
                    scaleText(g.get("Scale")), text(g.get("Text"))));
        }
        String current = null;
        String currentText = null;
        for (SpaceWeatherReport.OutlookDay day : days) {
            if (day.day() == 0) {
                current = day.scale();
                currentText = day.text();
            }
        }
        return new SpaceWeatherReport.Geomagnetic(current, currentText, List.copyOf(days));
    }

    private static SpaceWeatherReport.SolarWind readWind(JsonNode mag, JsonNode wind) {
        Sample bz = latest(mag, "bz_gsm");
        Sample bt = latest(mag, "bt");
        Sample speed = latest(wind, "proton_speed");
        Sample density = latest(wind, "proton_density");
        if (bz == null && bt == null && speed == null && density == null) {
            return null;
        }
        Instant oldest = null;
        for (Sample sample : new Sample[] {bz, speed, density}) {
            if (sample == null) {
                continue;
            }
            if (oldest == null || sample.time.isBefore(oldest)) {
                oldest = sample.time;
            }
        }
        if (oldest == null && bt != null) {
            oldest = bt.time;
        }
        return new SpaceWeatherReport.SolarWind(
                oldest == null ? null : oldest.toString(),
                bz == null ? null : bz.value,
                bt == null ? null : bt.value,
                speed == null ? null : speed.value,
                density == null ? null : density.value);
    }

    /**
     * Latest row with {@code active=true} and a real number. NOAA publishes several spacecraft
     * at once and leaves gaps (null or a sentinel such as -999.9) on the one that is active.
     */
    private static Sample latest(JsonNode rows, String field) {
        if (rows == null || !rows.isArray()) {
            return null;
        }
        Sample best = null;
        for (JsonNode row : rows) {
            if (row == null || !row.isObject() || !row.path("active").asBoolean(false)) {
                continue;
            }
            Double value = measurement(row.get(field), field);
            Instant time = parseTime(row.path("time_tag").asString(null));
            if (value == null || time == null) {
                continue;
            }
            if (best == null || !time.isBefore(best.time)) {
                best = new Sample(time, value);
            }
        }
        return best;
    }

    /** Null, non-numeric, and NOAA sentinels (−999.9, 99999, …) are gaps, not measurements. */
    private static Double measurement(JsonNode node, String field) {
        Double value = finite(node);
        if (value == null) {
            return null;
        }
        double v = value;
        boolean ok = switch (field) {
            case "bz_gsm" -> Math.abs(v) <= 200;
            case "bt" -> v >= 0 && v <= 200;
            case "proton_speed" -> v >= 50 && v <= 3000;
            case "proton_density" -> v >= 0 && v <= 500;
            default -> false;
        };
        return ok ? v : null;
    }

    static List<int[]> limitOval(List<int[]> points) {
        if (encodedSize(points) <= MAX_OVAL_POINTS_CHARS) {
            return List.copyOf(points);
        }
        List<int[]> ranked = new ArrayList<>(points);
        ranked.sort(Comparator.comparingInt((int[] p) -> p[2]).reversed()
                .thenComparingInt(p -> p[1])
                .thenComparingInt(p -> p[0]));
        int lo = 0;
        int hi = ranked.size();
        while (lo < hi) {
            int mid = (lo + hi + 1) >>> 1;
            if (encodedSize(ranked.subList(0, mid)) <= MAX_OVAL_POINTS_CHARS) {
                lo = mid;
            } else {
                hi = mid - 1;
            }
        }
        List<int[]> kept = new ArrayList<>(ranked.subList(0, lo));
        kept.sort(Comparator.comparingInt((int[] p) -> p[1]).thenComparingInt(p -> p[0]));
        return List.copyOf(kept);
    }

    static int encodedSize(List<int[]> points) {
        int size = 2; // brackets
        for (int i = 0; i < points.size(); i++) {
            if (i > 0) {
                size++;
            }
            int[] point = points.get(i);
            size += 2; // inner brackets
            size += digits(point[0]) + digits(point[1]) + digits(point[2]) + 2; // two commas
        }
        return size;
    }

    private static int digits(int value) {
        if (value == 0) {
            return 1;
        }
        int n = value < 0 ? 2 : 1;
        int v = Math.abs(value);
        while (v >= 10) {
            n++;
            v /= 10;
        }
        return n;
    }

    private static Double kpValue(JsonNode row) {
        Double kp = finite(row.get("Kp"));
        if (kp == null) {
            kp = finite(row.get("kp"));
        }
        if (kp == null || kp < 0 || kp > 9) {
            return null;
        }
        return kp;
    }

    private static Double finite(JsonNode node) {
        if (node == null || node.isNull() || node.isMissingNode()) {
            return null;
        }
        double value;
        if (node.isNumber()) {
            value = node.asDouble();
        } else if (node.isString()) {
            String text = node.asString().trim();
            if (text.isEmpty() || text.equalsIgnoreCase("null") || text.equalsIgnoreCase("nan")) {
                return null;
            }
            try {
                value = Double.parseDouble(text);
            } catch (NumberFormatException e) {
                return null;
            }
        } else {
            return null;
        }
        if (!Double.isFinite(value) || Math.abs(value) >= 9999 || Math.abs(value) >= 1e30) {
            return null;
        }
        return value;
    }

    private static String kind(String raw) {
        if (raw == null) {
            return "observed";
        }
        return switch (raw.trim().toLowerCase()) {
            case "estimated" -> "estimated";
            case "predicted" -> "predicted";
            default -> "observed";
        };
    }

    private static String scaleText(JsonNode node) {
        if (node == null || node.isNull() || node.isMissingNode()) {
            return null;
        }
        if (node.isNumber()) {
            return Integer.toString(node.asInt());
        }
        String text = node.asString().trim();
        if (text.isEmpty() || text.equalsIgnoreCase("null")) {
            return null;
        }
        return text;
    }

    private static String text(JsonNode node) {
        if (node == null || node.isNull() || node.isMissingNode()) {
            return null;
        }
        String value = node.asString().trim();
        return value.isEmpty() ? null : value;
    }

    private static String isoOrRaw(String value) {
        Instant time = parseTime(value);
        return time == null ? value : time.toString();
    }

    private static Instant parseTime(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String trimmed = value.trim();
        try {
            if (trimmed.endsWith("Z") || trimmed.contains("+") || trimmed.lastIndexOf('-') > 9) {
                return Instant.parse(trimmed);
            }
            return LocalDateTime.parse(trimmed).toInstant(ZoneOffset.UTC);
        } catch (DateTimeParseException e) {
            return null;
        }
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

    private record Sample(Instant time, double value) {}
}
