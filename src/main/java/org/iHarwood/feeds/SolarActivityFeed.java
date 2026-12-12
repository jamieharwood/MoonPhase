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
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.regex.Pattern;

/**
 * GOES X-ray flux, the monthly sunspot number, and (when {@code NASA_API_KEY} is set) Earth-directed
 * CMEs from NASA DONKI. Each upstream source has its own cache. Nothing here is written to
 * {@code AstronomicalSnapshot}, history, Awtrix, or the MCP tools.
 *
 * <p>DONKI is skipped entirely when the key is blank: no request is made, and the X-ray and sunspot
 * figures are still served. The key is never copied into the response. It is stripped out of log
 * lines and exception messages. There is no {@code DEMO_KEY} fallback.
 *
 * <p>DONKI field names were checked against the live CME payload and the DONKI OpenAPI schema:
 * {@code cmeAnalyses[].isMostAccurate}, {@code enlilList[].estimatedShockArrivalTime},
 * {@code isEarthGB}, {@code isEarthMinorImpact}, and {@code impactList[].location} /
 * {@code arrivalTime}. Earth itself often appears only as {@code isEarthGB} or
 * {@code isEarthMinorImpact}; {@code impactList} entries are usually spacecraft.
 */
@Component
@ConditionalOnWebApplication
@ConditionalOnProperty(prefix = "app.feeds", name = "enabled", havingValue = "true", matchIfMissing = true)
public class SolarActivityFeed {

    private static final Logger logger = LoggerFactory.getLogger(SolarActivityFeed.class);
    private static final JsonMapper JSON = JsonMapper.shared();

    static final URI XRAYS = URI.create("https://services.swpc.noaa.gov/json/goes/primary/xrays-1-day.json");
    static final URI SUNSPOTS = URI.create(
            "https://services.swpc.noaa.gov/json/solar-cycle/observed-solar-cycle-indices.json");
    static final String DONKI = "https://api.nasa.gov/DONKI/CME";

    /** Long-band channel used for the flare scale. The file also carries {@code 0.05-0.4nm}. */
    static final String LONG_BAND = "0.1-0.8nm";

    private static final long BUCKET_SECONDS = 300;
    private static final Pattern API_KEY_QUERY = Pattern.compile("(?i)(api_key=)[^&\\s\"']+");
    private static final Pattern MINUTE_INSTANT = Pattern.compile("\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}Z");

    private final FeedHttp http;
    private final Clock clock;
    private final String apiKey;
    private final FeedCache<SolarActivityReport.Xray> xray;
    private final FeedCache<SolarActivityReport.Sunspots> sunspots;
    private final FeedCache<CmeHit> cme;

    @Autowired
    public SolarActivityFeed(FeedHttp http, ExecutorService applicationTaskExecutor, AppProperties properties) {
        this(http, applicationTaskExecutor, properties.getFeeds(), Clock.systemUTC());
    }

    SolarActivityFeed(FeedHttp http, Executor executor, AppProperties.Feeds feeds, Clock clock) {
        this.http = http;
        this.clock = clock;
        String configured = feeds.getNasaApiKey();
        this.apiKey = configured == null || configured.isBlank() ? "" : configured;
        this.xray = new FeedCache<>(feeds.getSolarXrayTtl(), feeds.getSolarXrayStale(),
                executor, clock, this::loadXray);
        this.sunspots = new FeedCache<>(feeds.getSolarSunspotTtl(), feeds.getSolarSunspotStale(),
                executor, clock, this::loadSunspots);
        this.cme = apiKey.isEmpty() ? null
                : new FeedCache<>(feeds.getSolarCmeTtl(), feeds.getSolarCmeStale(), executor, clock, this::loadCme);
    }

    /**
     * The combined card. Empty only when both NOAA sources are unavailable. A DONKI failure
     * leaves {@code cme} null and still returns X-ray and sunspots.
     */
    public Optional<FeedCache.Snapshot<SolarActivityReport.Report>> activity() {
        Optional<FeedCache.Snapshot<SolarActivityReport.Xray>> xraySnap = xray.get();
        Optional<FeedCache.Snapshot<SolarActivityReport.Sunspots>> sunspotSnap = sunspots.get();
        SolarActivityReport.Cme cmeValue = null;
        if (cme != null) {
            cmeValue = cme.get().map(snapshot -> snapshot.value().cme()).orElse(null);
        }
        if (xraySnap.isEmpty() && sunspotSnap.isEmpty()) {
            return Optional.empty();
        }
        Instant fetchedAt;
        boolean stale;
        if (xraySnap.isPresent()) {
            fetchedAt = xraySnap.get().fetchedAt();
            stale = xraySnap.get().stale() || (sunspotSnap.isPresent() && sunspotSnap.get().stale());
        } else {
            fetchedAt = sunspotSnap.get().fetchedAt();
            stale = sunspotSnap.get().stale();
        }
        SolarActivityReport.Report report = new SolarActivityReport.Report(
                xraySnap.map(FeedCache.Snapshot::value).orElse(null),
                sunspotSnap.map(FeedCache.Snapshot::value).orElse(null),
                cmeValue,
                !apiKey.isEmpty());
        return Optional.of(new FeedCache.Snapshot<>(report, fetchedAt, stale));
    }

    private SolarActivityReport.Xray loadXray() {
        try {
            return parseXray(http.get(XRAYS), clock.instant());
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            logger.warn("GOES X-ray refresh interrupted");
            throw new IllegalStateException(interrupted);
        } catch (IOException | RuntimeException failed) {
            logger.warn("GOES X-ray refresh failed: {}", failed.getMessage());
            throw failed instanceof RuntimeException runtime ? runtime : new IllegalStateException(failed);
        }
    }

    private SolarActivityReport.Sunspots loadSunspots() {
        try {
            return parseSunspots(http.get(SUNSPOTS));
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            logger.warn("Sunspot refresh interrupted");
            throw new IllegalStateException(interrupted);
        } catch (IOException | RuntimeException failed) {
            logger.warn("Sunspot refresh failed: {}", failed.getMessage());
            throw failed instanceof RuntimeException runtime ? runtime : new IllegalStateException(failed);
        }
    }

    private CmeHit loadCme() {
        LocalDate end = LocalDate.ofInstant(clock.instant(), ZoneOffset.UTC);
        LocalDate start = end.minusDays(7);
        URI uri = donkiUri(start, end, apiKey);
        try {
            return new CmeHit(parseCmes(http.get(uri), clock.instant()));
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            String message = maskSecrets(interrupted.getMessage(), apiKey);
            logger.warn("DONKI CME refresh interrupted: {}", message);
            throw new IllegalStateException(message);
        } catch (IOException | RuntimeException failed) {
            String message = maskSecrets(failed.getMessage(), apiKey);
            logger.warn("DONKI CME refresh failed: {}", message);
            throw new IllegalStateException(message);
        }
    }

    /** Last seven UTC days, inclusive of today. The key is a query parameter and nowhere else. */
    static URI donkiUri(LocalDate start, LocalDate end, String key) {
        String encoded = URLEncoder.encode(key, StandardCharsets.UTF_8);
        return URI.create(DONKI + "?startDate=" + start + "&endDate=" + end + "&api_key=" + encoded);
    }

    /**
     * Replaces a configured key and any {@code api_key=} query value. Used before a DONKI failure
     * is logged or rethrown, so the key cannot leak through an exception message.
     */
    static String maskSecrets(String text, String key) {
        String masked = text == null ? "" : text;
        if (key != null && !key.isBlank()) {
            masked = masked.replace(key, "••••");
            String encoded = URLEncoder.encode(key, StandardCharsets.UTF_8);
            if (!encoded.equals(key)) {
                masked = masked.replace(encoded, "••••");
            }
        }
        return API_KEY_QUERY.matcher(masked).replaceAll("$1••••");
    }

    static String flareScale(double flux) {
        if (flux < 1e-7) {
            return "A";
        }
        if (flux < 1e-6) {
            return "B";
        }
        if (flux < 1e-5) {
            return "C";
        }
        if (flux < 1e-4) {
            return "M";
        }
        return "X";
    }

    static String flareClass(double flux) {
        String scale = flareScale(flux);
        double decade = switch (scale) {
            case "B" -> 1e-7;
            case "C" -> 1e-6;
            case "M" -> 1e-5;
            case "X" -> 1e-4;
            default -> 1e-8;
        };
        double rounded = Math.round((flux / decade) * 10.0) / 10.0;
        return scale + String.format(Locale.ROOT, "%.1f", rounded);
    }

    static SolarActivityReport.Xray parseXray(String json, Instant now) {
        JsonNode root = tree(json);
        if (root == null || !root.isArray()) {
            throw new IllegalStateException("GOES X-ray payload is missing");
        }
        List<Sample> samples = new ArrayList<>();
        for (JsonNode row : root) {
            if (row == null || !row.isObject() || !LONG_BAND.equals(row.path("energy").asString("").trim())) {
                continue;
            }
            Double flux = positiveFlux(row.get("flux"));
            Instant time = parseTime(row.path("time_tag").asString(null));
            if (flux == null || time == null) {
                continue;
            }
            int satellite = row.path("satellite").isNumber() ? row.path("satellite").asInt() : -1;
            samples.add(new Sample(time, satellite, flux));
        }
        List<Sample> stitched = stitch(samples);
        Instant start = now.minusSeconds(24 * 60 * 60);
        List<Sample> window = new ArrayList<>();
        for (Sample sample : stitched) {
            if (!sample.time.isBefore(start) && !sample.time.isAfter(now)) {
                window.add(sample);
            }
        }
        if (window.isEmpty()) {
            throw new IllegalStateException("GOES X-ray feed returned no usable 0.1-0.8nm flux");
        }
        Sample current = window.get(window.size() - 1);
        Sample peak = window.get(0);
        for (Sample sample : window) {
            if (sample.flux > peak.flux || (sample.flux == peak.flux && sample.time.isAfter(peak.time))) {
                peak = sample;
            }
        }
        List<SolarActivityReport.XrayPoint> series = downsample(window);
        return new SolarActivityReport.Xray(
                flareClass(current.flux), flareScale(current.flux), current.flux,
                flareClass(peak.flux), flareScale(peak.flux), peak.flux, peak.time.toString(),
                series);
    }

    /**
     * At a shared timestamp, keep the satellite whose own data runs latest. That is the satellite
     * NOAA has switched the primary product to; earlier minutes stay on the previous one.
     */
    private static List<Sample> stitch(List<Sample> samples) {
        Map<Integer, Instant> ends = new HashMap<>();
        for (Sample sample : samples) {
            ends.merge(sample.satellite, sample.time, (left, right) -> left.isAfter(right) ? left : right);
        }
        TreeMap<Instant, Sample> chosen = new TreeMap<>();
        for (Sample sample : samples) {
            Sample previous = chosen.get(sample.time);
            if (previous == null || prefer(sample, previous, ends)) {
                chosen.put(sample.time, sample);
            }
        }
        return new ArrayList<>(chosen.values());
    }

    private static boolean prefer(Sample candidate, Sample incumbent, Map<Integer, Instant> ends) {
        int byEnd = ends.get(candidate.satellite).compareTo(ends.get(incumbent.satellite));
        if (byEnd != 0) {
            return byEnd > 0;
        }
        return candidate.satellite > incumbent.satellite;
    }

    private static List<SolarActivityReport.XrayPoint> downsample(List<Sample> window) {
        TreeMap<Long, Sample> buckets = new TreeMap<>();
        for (Sample sample : window) {
            long bucket = Math.floorDiv(sample.time.getEpochSecond(), BUCKET_SECONDS) * BUCKET_SECONDS;
            Sample existing = buckets.get(bucket);
            if (existing == null || sample.flux > existing.flux
                    || (sample.flux == existing.flux && sample.time.isAfter(existing.time))) {
                buckets.put(bucket, sample);
            }
        }
        List<SolarActivityReport.XrayPoint> series = new ArrayList<>(buckets.size());
        for (Sample sample : buckets.values()) {
            series.add(new SolarActivityReport.XrayPoint(sample.time.toString(), sample.flux));
        }
        return List.copyOf(series);
    }

    /**
     * The observed solar-cycle file is monthly ({@code time-tag} like {@code 2026-11}).
     * SWPC also publishes {@code sunspots.json}, which is the same monthly series, and
     * {@code sunspot_report.json}, which is per-region reports rather than a sunspot number.
     * There is no daily sunspot-number JSON on SWPC, so this product is labelled {@code monthly}.
     * A day-resolution tag would be labelled {@code daily} instead of being called a month.
     */
    static SolarActivityReport.Sunspots parseSunspots(String json) {
        JsonNode root = tree(json);
        if (root == null || !root.isArray()) {
            throw new IllegalStateException("Sunspot payload is missing");
        }
        YearMonth bestMonth = null;
        double bestSsn = Double.NaN;
        String bestTag = null;
        for (JsonNode row : root) {
            if (row == null || !row.isObject()) {
                continue;
            }
            Double ssn = ssnValue(row.get("ssn"));
            String tag = text(row.get("time-tag"));
            if (ssn == null || ssn < 0 || tag == null || tag.length() < 7) {
                continue;
            }
            YearMonth month;
            try {
                month = YearMonth.parse(tag.substring(0, 7));
            } catch (DateTimeParseException e) {
                continue;
            }
            if (bestMonth == null || !month.isBefore(bestMonth)) {
                bestMonth = month;
                bestSsn = ssn;
                bestTag = tag;
            }
        }
        if (bestTag == null) {
            throw new IllegalStateException("Sunspot feed returned no non-negative ssn");
        }
        String cadence = bestTag.matches("\\d{4}-\\d{2}-\\d{2}.*") ? "daily" : "monthly";
        return new SolarActivityReport.Sunspots(bestSsn, cadence, bestTag);
    }

    /**
     * The soonest future Earth arrival. Within one CME the newest Enlil run wins, and an analysis
     * marked {@code isMostAccurate} is the only one used when any analysis is marked.
     * Earth-directed means {@code isEarthGB}, {@code isEarthMinorImpact}, or an {@code impactList}
     * location of {@code Earth}. The arrival is {@code estimatedShockArrivalTime}, or that Earth's
     * {@code arrivalTime} when the shock time is absent. Past arrivals are dropped.
     */
    static SolarActivityReport.Cme parseCmes(String json, Instant now) {
        JsonNode root = tree(json);
        if (root == null || !root.isArray()) {
            throw new IllegalStateException("DONKI CME payload is not a list");
        }
        SolarActivityReport.Cme best = null;
        Instant bestArrival = null;
        for (JsonNode event : root) {
            if (event == null || !event.isObject()) {
                continue;
            }
            Hit hit = bestHit(event, now);
            if (hit == null) {
                continue;
            }
            if (best == null || hit.arrival.isBefore(bestArrival)) {
                best = hit.cme;
                bestArrival = hit.arrival;
            }
        }
        return best;
    }

    private static Hit bestHit(JsonNode event, Instant now) {
        JsonNode analyses = event.get("cmeAnalyses");
        if (analyses == null || !analyses.isArray()) {
            return null;
        }
        boolean anyAccurate = false;
        for (JsonNode analysis : analyses) {
            if (analysis != null && analysis.path("isMostAccurate").asBoolean(false)) {
                anyAccurate = true;
                break;
            }
        }
        String activityId = text(event.get("activityID"));
        Hit best = null;
        for (JsonNode analysis : analyses) {
            if (analysis == null || !analysis.isObject()) {
                continue;
            }
            if (anyAccurate && !analysis.path("isMostAccurate").asBoolean(false)) {
                continue;
            }
            JsonNode runs = analysis.get("enlilList");
            if (runs == null || !runs.isArray()) {
                continue;
            }
            for (JsonNode run : runs) {
                if (run == null || !run.isObject() || !earthDirected(run)) {
                    continue;
                }
                Instant arrival = arrival(run);
                if (arrival == null || !arrival.isAfter(now)) {
                    continue;
                }
                Instant completed = parseTime(run.path("modelCompletionTime").asString(null));
                if (best == null || newer(completed, best.completed)) {
                    best = new Hit(arrival, completed,
                            new SolarActivityReport.Cme(activityId, arrival.toString()));
                }
            }
        }
        return best;
    }

    private static boolean newer(Instant candidate, Instant incumbent) {
        if (candidate == null) {
            return false;
        }
        if (incumbent == null) {
            return true;
        }
        return candidate.isAfter(incumbent);
    }

    private static boolean earthDirected(JsonNode run) {
        if (run.path("isEarthGB").asBoolean(false) || run.path("isEarthMinorImpact").asBoolean(false)) {
            return true;
        }
        return earthImpact(run) != null;
    }

    private static Instant arrival(JsonNode run) {
        Instant shock = parseTime(run.path("estimatedShockArrivalTime").asString(null));
        if (shock != null) {
            return shock;
        }
        JsonNode earth = earthImpact(run);
        return earth == null ? null : parseTime(earth.path("arrivalTime").asString(null));
    }

    private static JsonNode earthImpact(JsonNode run) {
        JsonNode impacts = run.get("impactList");
        if (impacts == null || !impacts.isArray()) {
            return null;
        }
        for (JsonNode impact : impacts) {
            String location = impact == null ? null : text(impact.get("location"));
            if (location != null && "earth".equalsIgnoreCase(location)) {
                return impact;
            }
        }
        return null;
    }

    /** Null, non-numeric, zero, and negative fluxes are not points on a log scale. */
    private static Double positiveFlux(JsonNode node) {
        if (node == null || node.isNull() || node.isMissingNode()) {
            return null;
        }
        double value;
        if (node.isNumber()) {
            value = node.asDouble();
        } else if (node.isString()) {
            try {
                value = Double.parseDouble(node.asString().trim());
            } catch (NumberFormatException e) {
                return null;
            }
        } else {
            return null;
        }
        if (!Double.isFinite(value) || value <= 0) {
            return null;
        }
        return value;
    }

    /** Missing, non-numeric, and negative sunspot numbers are not a published month. Zero is kept. */
    private static Double ssnValue(JsonNode node) {
        if (node == null || node.isNull() || node.isMissingNode()) {
            return null;
        }
        double value;
        if (node.isNumber()) {
            value = node.asDouble();
        } else if (node.isString()) {
            String text = node.asString().trim();
            if (text.isEmpty()) {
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
        if (!Double.isFinite(value)) {
            return null;
        }
        return value;
    }

    private static Instant parseTime(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String trimmed = value.trim();
        try {
            if (trimmed.endsWith("Z") || trimmed.contains("+") || trimmed.lastIndexOf('-') > 9) {
                if (MINUTE_INSTANT.matcher(trimmed).matches()) {
                    trimmed = trimmed.substring(0, trimmed.length() - 1) + ":00Z";
                }
                return Instant.parse(trimmed);
            }
            return LocalDateTime.parse(trimmed).toInstant(ZoneOffset.UTC);
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    private static String text(JsonNode node) {
        if (node == null || node.isNull() || node.isMissingNode()) {
            return null;
        }
        String value = node.asString().trim();
        return value.isEmpty() ? null : value;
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

    /** A cached DONKI result. {@code cme} is null when the payload has no future Earth arrival. */
    private record CmeHit(SolarActivityReport.Cme cme) {}

    private record Sample(Instant time, int satellite, double flux) {}

    private record Hit(Instant arrival, Instant completed, SolarActivityReport.Cme cme) {}
}
