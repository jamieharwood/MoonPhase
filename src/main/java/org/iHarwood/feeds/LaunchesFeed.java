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
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Upcoming launches from Launch Library 2, cached in memory only. Nothing here is written to
 * {@code AstronomicalSnapshot}, history, Awtrix, or the MCP tools.
 *
 * <p>One refresh is a single GET of the upcoming list ({@code mode=normal}, ten launches).
 * Crewed flights are picked out of that list, so a healthy cache (30 minutes fresh) makes
 * two upstream calls an hour, under the anonymous 15-request hourly throttle. A {@code 429}
 * holds further calls until {@code Retry-After} or the {@code Expected available in N seconds}
 * message says the window is open again. The previous list is served in the meantime.
 *
 * <p>Field names were checked against Launch Library 2.2.0. Normal mode sends
 * {@code net_precision.abbrev} ({@code SEC}, {@code MIN}, {@code HR}, {@code DAY}, {@code M},
 * {@code Q1}–{@code Q4}, {@code Y}, {@code DEC}, or null), {@code launch_service_provider},
 * {@code rocket.configuration}, {@code pad.location}, and {@code mission.type}. Stream links
 * are {@code vidURLs} (camelCase, on a detailed launch) or {@code vid_urls} (snake_case, on
 * the launch or its mission). There is no crewed boolean; crew comes from a {@code crew}
 * array, a human mission type, or a human-spaceflight program.
 */
@Component
@ConditionalOnWebApplication
@ConditionalOnProperty(prefix = "app.feeds", name = "enabled", havingValue = "true", matchIfMissing = true)
public class LaunchesFeed {

    private static final Logger logger = LoggerFactory.getLogger(LaunchesFeed.class);
    private static final JsonMapper JSON = JsonMapper.shared();

    /** The only Launch Library request this feed makes. */
    static final URI UPCOMING = URI.create(
            "https://ll.thespacedevs.com/2.2.0/launch/upcoming/?mode=normal&limit=10");

    /** How many launches to keep from one response. Matches the upstream {@code limit}. */
    static final int UPSTREAM_LIMIT = 10;

    /** Used when a 429 names neither a header nor a wait in the body, so the hourly cap is not hit. */
    static final Duration THROTTLE_FALLBACK = Duration.ofHours(1);

    private static final Duration MAX_HOLDOFF = Duration.ofHours(24);
    private static final Pattern WAIT_IN_BODY = Pattern.compile(
            "expected available in\\s+(\\d+)\\s+seconds?", Pattern.CASE_INSENSITIVE);

    private static final List<String> UNCREWED_MISSIONS = List.of(
            "resupply",
            "communications",
            "earth science",
            "planetary science",
            "astrophysics",
            "heliophysics",
            "robotic exploration",
            "dedicated rideshare",
            "government/top secret");

    private final FeedHttp http;
    private final Clock clock;
    private final FeedCache<LaunchesReport.Page> cache;

    @Autowired
    public LaunchesFeed(FeedHttp http, ExecutorService applicationTaskExecutor, AppProperties properties) {
        this(http, applicationTaskExecutor, properties.getFeeds(), Clock.systemUTC());
    }

    LaunchesFeed(FeedHttp http, Executor executor, AppProperties.Feeds feeds, Clock clock) {
        this.http = http;
        this.clock = clock;
        this.cache = new FeedCache<>(feeds.getLaunchesTtl(), feeds.getLaunchesStale(),
                executor, clock, this::load);
    }

    public Optional<FeedCache.Snapshot<LaunchesReport.Page>> upcoming() {
        return cache.get();
    }

    private LaunchesReport.Page load() {
        try {
            return parse(http.get(UPCOMING), clock.instant());
        } catch (FeedHttp.UpstreamException failed) {
            if (failed.status() == 429) {
                Duration delay = retryDelay(failed.retryAfter(), failed.body(), clock.instant());
                logger.warn("Launch Library throttled the launch feed; next try in {} seconds", delay.toSeconds());
                throw new FeedCache.HoldOff(delay);
            }
            logger.warn("Launch Library refresh failed: {}", failed.getMessage());
            throw new IllegalStateException(failed);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            logger.warn("Launch Library refresh interrupted");
            throw new IllegalStateException(interrupted);
        } catch (IOException failed) {
            logger.warn("Launch Library refresh failed: {}", failed.getMessage());
            throw new IllegalStateException(failed);
        }
    }

    /**
     * How long to wait after a 429. The {@code Retry-After} header wins (delta-seconds or an
     * HTTP date). Otherwise the body is scanned for {@code Expected available in N seconds}.
     * When neither is usable, {@link #THROTTLE_FALLBACK} applies.
     */
    static Duration retryDelay(String retryAfterHeader, String body, Instant now) {
        Duration fromHeader = headerDelay(retryAfterHeader, now);
        if (fromHeader != null) {
            return cap(fromHeader);
        }
        Duration fromBody = bodyDelay(body);
        if (fromBody != null) {
            return cap(fromBody);
        }
        return THROTTLE_FALLBACK;
    }

    static LaunchesReport.Page parse(String json, Instant now) {
        JsonNode root = tree(json);
        if (root == null || !root.isObject() || !root.path("results").isArray()) {
            throw new IllegalStateException("Launch Library payload is missing results");
        }
        List<LaunchesReport.Launch> launches = new ArrayList<>();
        for (JsonNode node : root.get("results")) {
            LaunchesReport.Launch launch = launch(node);
            if (launch != null) {
                launches.add(launch);
            }
        }
        launches.sort(Comparator.comparing(LaunchesFeed::netInstant, Comparator.nullsLast(Comparator.naturalOrder())));
        if (launches.size() > UPSTREAM_LIMIT) {
            launches = new ArrayList<>(launches.subList(0, UPSTREAM_LIMIT));
        }
        return new LaunchesReport.Page(launches, nextCrewed(launches, now));
    }

    /** The soonest crewed flight that has not already lifted off. A past crew flight is not "next". */
    private static LaunchesReport.Launch nextCrewed(List<LaunchesReport.Launch> launches, Instant now) {
        for (LaunchesReport.Launch launch : launches) {
            if (!launch.crewed()) {
                continue;
            }
            Instant net = netInstant(launch);
            if (net == null || !net.isBefore(now)) {
                return launch;
            }
        }
        return null;
    }

    private static LaunchesReport.Launch launch(JsonNode node) {
        if (node == null || !node.isObject()) {
            return null;
        }
        String id = text(node.get("id"));
        if (id == null) {
            id = text(node.get("slug"));
        }
        String name = text(node.get("name"));
        if (id == null || name == null) {
            return null;
        }
        Instant net = parseInstant(text(node.get("net")));
        JsonNode mission = node.get("mission");
        String missionType = missionType(mission);
        return new LaunchesReport.Launch(
                id,
                name,
                net == null ? null : net.toString(),
                precision(node.get("net_precision")),
                status(node.get("status")),
                provider(node.get("launch_service_provider")),
                rocket(node.get("rocket")),
                padName(node.get("pad")),
                padLocation(node.get("pad")),
                mission == null || mission.isNull() ? null : text(mission.get("name")),
                missionType,
                streamUrl(node, mission),
                crewed(node, missionType));
    }

    /**
     * Crew is not a flag on a 2.2.0 normal launch. A non-empty crew list, a human mission
     * type, or a human-spaceflight program counts. Cargo and other uncrewed mission types
     * stay uncrewed even when they fly under a human program such as the space station's.
     */
    static boolean crewed(JsonNode launch, String missionType) {
        if (hasPeople(launch.get("crew")) || hasPeople(launch.get("astronauts"))) {
            return true;
        }
        if (crewMission(missionType)) {
            return true;
        }
        return humanProgram(launch.get("program")) && !uncrewedMission(missionType);
    }

    private static boolean crewMission(String type) {
        if (type == null) {
            return false;
        }
        String normalized = type.toLowerCase(Locale.ROOT);
        return normalized.equals("human exploration") || normalized.equals("tourism");
    }

    private static boolean uncrewedMission(String type) {
        if (type == null || type.isBlank()) {
            return false;
        }
        return UNCREWED_MISSIONS.contains(type.toLowerCase(Locale.ROOT));
    }

    private static boolean humanProgram(JsonNode programs) {
        if (programs == null || !programs.isArray()) {
            return false;
        }
        for (JsonNode program : programs) {
            if (program == null || !program.isObject()) {
                continue;
            }
            String typeName = named(program.get("type"));
            if (typeName != null && typeName.equalsIgnoreCase("Human Spaceflight")) {
                return true;
            }
            String name = text(program.get("name"));
            if (name != null && name.toLowerCase(Locale.ROOT).contains("crew")) {
                return true;
            }
        }
        return false;
    }

    private static boolean hasPeople(JsonNode node) {
        if (node == null || !node.isArray() || node.size() == 0) {
            return false;
        }
        for (JsonNode item : node) {
            if (item == null || item.isNull()) {
                continue;
            }
            if (item.isString() && item.asString().isBlank()) {
                continue;
            }
            if (item.isObject() && item.size() == 0) {
                continue;
            }
            return true;
        }
        return false;
    }

    /** Official webcast first, then any other http(s) stream. Images are ignored. */
    static String streamUrl(JsonNode launch, JsonNode mission) {
        List<JsonNode> candidates = new ArrayList<>();
        addAll(candidates, launch.get("vidURLs"));
        addAll(candidates, launch.get("vid_urls"));
        if (mission != null && mission.isObject()) {
            addAll(candidates, mission.get("vidURLs"));
            addAll(candidates, mission.get("vid_urls"));
        }
        String best = null;
        int bestScore = Integer.MIN_VALUE;
        for (JsonNode item : candidates) {
            String url = item != null && item.isString() ? item.asString() : text(item == null ? null : item.get("url"));
            if (!isWebUrl(url)) {
                continue;
            }
            int score = streamScore(item);
            if (best == null || score > bestScore) {
                best = url.trim();
                bestScore = score;
            }
        }
        return best;
    }

    private static int streamScore(JsonNode item) {
        if (item == null || item.isString()) {
            return 0;
        }
        int priority = item.path("priority").isNumber() ? item.path("priority").asInt() : 0;
        JsonNode type = item.get("type");
        int typeId = type != null && type.isObject() && type.path("id").isNumber() ? type.path("id").asInt() : -1;
        String namedType = type == null ? null : named(type);
        String typeName = namedType == null ? "" : namedType.toLowerCase(Locale.ROOT);
        // "unofficial webcast" contains the letters of "official webcast", so match the whole label.
        boolean official = typeId == 1 || typeName.equals("official webcast") || typeName.startsWith("official ");
        int rank = 0;
        if (official) {
            rank = 2;
        } else if (typeName.contains("webcast") || typeName.contains("stream")) {
            rank = 1;
        }
        return rank * 10_000 + priority;
    }

    private static void addAll(List<JsonNode> into, JsonNode node) {
        if (node != null && node.isArray()) {
            node.forEach(into::add);
        }
    }

    private static boolean isWebUrl(String url) {
        if (url == null) {
            return false;
        }
        String trimmed = url.trim();
        if (trimmed.isEmpty() || trimmed.chars().anyMatch(ch -> ch <= ' ')) {
            return false;
        }
        String lower = trimmed.toLowerCase(Locale.ROOT);
        return lower.startsWith("https://") || lower.startsWith("http://");
    }

    /**
     * Maps Launch Library abbrevs onto the dashboard's set. {@code M} is a month, {@code Q1}–{@code Q4}
     * are a quarter, {@code Y} is a year, and {@code DEC} or a missing precision is {@code TBD}
     * so the page never invents a clock time.
     */
    static String precision(JsonNode node) {
        if (node == null || node.isNull() || node.isMissingNode()) {
            return "TBD";
        }
        if (node.isString()) {
            return normalizePrecision(node.asString(), "");
        }
        return normalizePrecision(text(node.get("abbrev")), text(node.get("name")));
    }

    private static String normalizePrecision(String abbrev, String name) {
        String code = abbrev == null ? "" : abbrev.trim().toUpperCase(Locale.ROOT);
        String mapped = switch (code) {
            case "SEC", "MIN", "HR", "DAY" -> code;
            case "M", "MON", "MONTH" -> "MONTH";
            case "Q", "Q1", "Q2", "Q3", "Q4", "QUARTER" -> "QUARTER";
            case "Y", "YR", "YEAR" -> "YEAR";
            case "TBD" -> "TBD";
            default -> null;
        };
        if (mapped != null) {
            return mapped;
        }
        String label = name == null ? "" : name.toLowerCase(Locale.ROOT);
        if (label.contains("second")) {
            return "SEC";
        }
        if (label.contains("minute")) {
            return "MIN";
        }
        if (label.contains("hour")) {
            return "HR";
        }
        if (label.contains("quarter")) {
            return "QUARTER";
        }
        if (label.contains("month")) {
            return "MONTH";
        }
        if (label.contains("year")) {
            return "YEAR";
        }
        if (label.contains("day")) {
            return "DAY";
        }
        return "TBD";
    }

    private static LaunchesReport.Status status(JsonNode node) {
        if (node == null || node.isNull() || !node.isObject()) {
            return new LaunchesReport.Status("TBD", null);
        }
        String abbrev = text(node.get("abbrev"));
        return new LaunchesReport.Status(abbrev == null ? "TBD" : abbrev, text(node.get("name")));
    }

    private static String provider(JsonNode node) {
        return node == null || !node.isObject() ? null : text(node.get("name"));
    }

    private static String rocket(JsonNode node) {
        if (node == null || !node.isObject()) {
            return null;
        }
        JsonNode configuration = node.get("configuration");
        if (configuration == null || !configuration.isObject()) {
            return null;
        }
        String full = text(configuration.get("full_name"));
        return full != null ? full : text(configuration.get("name"));
    }

    private static String padName(JsonNode pad) {
        return pad == null || !pad.isObject() ? null : text(pad.get("name"));
    }

    private static String padLocation(JsonNode pad) {
        if (pad == null || !pad.isObject()) {
            return null;
        }
        JsonNode location = pad.get("location");
        return location == null || !location.isObject() ? null : text(location.get("name"));
    }

    private static String missionType(JsonNode mission) {
        if (mission == null || mission.isNull() || !mission.isObject()) {
            return null;
        }
        return named(mission.get("type"));
    }

    /** A string, or an object's {@code name}. */
    private static String named(JsonNode node) {
        if (node == null || node.isNull() || node.isMissingNode()) {
            return null;
        }
        if (node.isString()) {
            return text(node);
        }
        if (node.isObject()) {
            return text(node.get("name"));
        }
        return null;
    }

    private static Instant netInstant(LaunchesReport.Launch launch) {
        return parseInstant(launch.net());
    }

    private static Duration headerDelay(String header, Instant now) {
        if (header == null || header.isBlank()) {
            return null;
        }
        String trimmed = header.trim();
        if (trimmed.chars().allMatch(Character::isDigit)) {
            try {
                return Duration.ofSeconds(Math.max(1, Long.parseLong(trimmed)));
            } catch (NumberFormatException e) {
                return null;
            }
        }
        try {
            Instant until = ZonedDateTime.parse(trimmed, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant();
            Duration delay = Duration.between(now, until);
            return delay.isNegative() || delay.isZero() ? Duration.ofSeconds(1) : delay;
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    private static Duration bodyDelay(String body) {
        if (body == null || body.isBlank()) {
            return null;
        }
        Matcher matcher = WAIT_IN_BODY.matcher(body);
        if (!matcher.find()) {
            return null;
        }
        try {
            return Duration.ofSeconds(Math.max(1, Long.parseLong(matcher.group(1))));
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static Duration cap(Duration delay) {
        if (delay.isNegative() || delay.isZero()) {
            return Duration.ofSeconds(1);
        }
        return delay.compareTo(MAX_HOLDOFF) > 0 ? MAX_HOLDOFF : delay;
    }

    private static Instant parseInstant(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return Instant.parse(value.trim());
        } catch (DateTimeParseException e) {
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
