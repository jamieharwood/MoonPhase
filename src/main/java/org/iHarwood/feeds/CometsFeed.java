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
import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Upcoming bright comets from the Comet Observation Database (COBS), cached in memory only.
 * Nothing here is written to {@code AstronomicalSnapshot}, history, Awtrix, or the MCP tools.
 *
 * <p>The list is about half a megabyte and sends no CORS header, so it is fetched here, along
 * with the MPC orbits ({@code format=mpc&mag=orb}) used to estimate an observable magnitude.
 * The request does not advertise gzip; {@link FeedHttp} inflates a gzip body if one arrives,
 * because {@code java.net.http} leaves compressed bytes as-is. A fresh value lasts 6 hours
 * and a failed refresh may keep serving it for 48 hours. A failed orbit fetch still serves
 * the list, using only the magnitudes COBS calculated for the upcoming date.
 */
@Component
@ConditionalOnWebApplication
@ConditionalOnProperty(prefix = "app.feeds", name = "enabled", havingValue = "true", matchIfMissing = true)
public class CometsFeed {

    private static final Logger logger = LoggerFactory.getLogger(CometsFeed.class);
    private static final JsonMapper JSON = JsonMapper.shared();

    static final URI COMETS = URI.create("https://cobs.si/api/comet_list.api");
    static final URI ELEMENTS = URI.create("https://cobs.si/api/elements.api?format=mpc&mag=orb");

    /** How many comets the dashboard lists. */
    static final int LIMIT = 5;

    /**
     * A comet closer to the Sun than this elongation is treated as lost in the glare.
     * Twenty degrees is about the point where a twilight observation is still realistic.
     */
    static final double MIN_ELONGATION_RAD = Math.toRadians(20);

    /** Exterior comets are not credited with a miss closer than a quarter of an AU. */
    static final double MIN_GEOCENTRIC_AU = 0.25;

    private static final double MIN_ELONGATION_SIN = Math.sin(MIN_ELONGATION_RAD);
    private static final double MIN_ELONGATION_COS = Math.cos(MIN_ELONGATION_RAD);

    /**
     * MPC one-line orbit: packed id, optional fragment letter, perihelion date, q, e, angles,
     * optional epoch, then absolute magnitude and slope, then the name.
     */
    private static final Pattern ELEMENT = Pattern.compile(
            "^(\\S+)\\s+(?:[a-z]{1,2}\\s+)?(\\d{4})\\s+(\\d{2})\\s+(\\d+\\.\\d+)\\s+"
                    + "(\\d+\\.\\d+)\\s+\\d+\\.\\d+\\s+\\S+\\s+\\S+\\s+\\S+\\s+(?:\\d{8}\\s+)?"
                    + "(-?\\d+\\.\\d+)\\s+(-?\\d+\\.\\d+)\\s+(.+?)\\s{2,}\\S.*$");

    /** {@code C/1991 L3} and {@code P/1991 L3} are one comet; {@code 96P-B} stays distinct. */
    private static final Pattern DESIGNATION = Pattern.compile(
            "(?:[A-Z]/)?(\\d{4}\\s+[A-Z][A-Z0-9]*|\\d+P(?:-[A-Z])?)");

    private final FeedHttp http;
    private final double maxMag;
    private final Clock clock;
    private final FeedCache<CometsReport.Page> cache;

    @Autowired
    public CometsFeed(FeedHttp http, ExecutorService applicationTaskExecutor, AppProperties properties) {
        this(http, applicationTaskExecutor, properties.getFeeds(), Clock.systemUTC());
    }

    CometsFeed(FeedHttp http, Executor executor, AppProperties.Feeds feeds, Clock clock) {
        this.http = http;
        this.maxMag = feeds.getComets().getMaxMag();
        this.clock = clock;
        this.cache = new FeedCache<>(feeds.getCometsTtl(), feeds.getCometsStale(),
                executor, clock, this::load);
    }

    /** Upcoming apparitions, already limited. Empty when nothing is cached. */
    public Optional<FeedCache.Snapshot<CometsReport.Page>> bright() {
        return cache.get().map(snap -> new FeedCache.Snapshot<>(
                snap.value().upcoming(LocalDate.now(clock), LIMIT),
                snap.fetchedAt(),
                snap.stale()));
    }

    private CometsReport.Page load() {
        try {
            String list = http.get(COMETS);
            String elements = orbitsOrEmpty();
            return parse(list, elements, maxMag, LocalDate.now(clock));
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            logger.warn("COBS comet refresh interrupted");
            throw new IllegalStateException(interrupted);
        } catch (IOException failed) {
            logger.warn("COBS comet refresh failed: {}", failed.getMessage());
            throw new IllegalStateException(failed);
        }
    }

    private String orbitsOrEmpty() throws IOException, InterruptedException {
        try {
            return http.get(ELEMENTS);
        } catch (IOException failed) {
            logger.warn("COBS orbit refresh failed: {}", failed.getMessage());
            return "";
        }
    }

    /**
     * Active comets whose next peak or perihelion is on or after {@code today} and whose
     * apparition magnitude is at most {@code maxMag}, soonest first. The magnitude is the
     * fainter of COBS's figure for that return and {@link #observableMagnitude} from the
     * orbit, so a sungrazer's coronagraph peak and a negative "current" magnitude from a
     * long-finished return are left off. A document without an {@code objects} array is
     * rejected so it is not cached as "none".
     */
    static CometsReport.Page parse(String json, String elements, double maxMag, LocalDate today) {
        JsonNode root = tree(json);
        if (root == null || !root.isObject() || !root.path("objects").isArray() || today == null) {
            throw new IllegalStateException("COBS payload is missing objects");
        }
        Map<String, Orbit> orbits = orbits(elements);
        List<CometsReport.Comet> comets = new ArrayList<>();
        for (JsonNode node : root.get("objects")) {
            CometsReport.Comet comet = comet(node, orbits, maxMag, today);
            if (comet != null) {
                comets.add(comet);
            }
        }
        comets.sort(Comparator.comparing(CometsReport.Comet::eventDate)
                .thenComparing(CometsReport.Comet::eventMag, Comparator.nullsLast(Double::compare))
                .thenComparing(CometsReport.Comet::fullname, Comparator.nullsLast(String::compareTo)));
        return new CometsReport.Page(distinct(comets));
    }

    /**
     * Observable total magnitude {@code H + 5 log10(Δ) + K log10(r)}. Perihelion inside
     * 20° of the Sun is evaluated at the first distance where the elongation can reach 20°.
     * An exterior comet is not placed closer than {@value #MIN_GEOCENTRIC_AU} AU.
     * {@code H < 0} is an unconstrained fit and is ignored, and so is a negative result.
     */
    static Double observableMagnitude(double h, double k, double q) {
        if (!Double.isFinite(h) || !Double.isFinite(k) || !Double.isFinite(q)
                || q <= 0 || h < 0 || k <= 0) {
            return null;
        }
        double radius;
        double delta;
        if (q < MIN_ELONGATION_SIN) {
            radius = MIN_ELONGATION_SIN;
            delta = MIN_ELONGATION_COS;
        } else if (q < 1) {
            radius = q;
            double disc = MIN_ELONGATION_COS * MIN_ELONGATION_COS - 1 + radius * radius;
            if (disc < 0) {
                return null;
            }
            delta = MIN_ELONGATION_COS - Math.sqrt(disc);
        } else {
            radius = q;
            delta = Math.max(q - 1.0, MIN_GEOCENTRIC_AU);
        }
        if (delta <= 1e-6 || radius <= 0) {
            return null;
        }
        double magnitude = h + 5 * Math.log10(delta) + k * Math.log10(radius);
        if (!Double.isFinite(magnitude) || magnitude < 0) {
            return null;
        }
        return magnitude;
    }

    private static CometsReport.Comet comet(JsonNode node, Map<String, Orbit> orbits, double maxMag, LocalDate today) {
        if (node == null || !node.isObject() || !active(node.get("is_active"))) {
            return null;
        }
        String name = text(node.get("fullname"));
        if (name == null) {
            return null;
        }
        LocalDate peakDay = calendarDay(text(node.get("peak_mag_date")));
        LocalDate periDay = calendarDay(text(node.get("perihelion_date")));
        boolean futurePeak = peakDay != null && !peakDay.isBefore(today);
        boolean futurePeri = periDay != null && !periDay.isBefore(today);
        LocalDate event = earlierFuture(futurePeri ? periDay : null, futurePeak ? peakDay : null);
        if (event == null) {
            return null;
        }
        Double peakMag = number(node.get("peak_mag"));
        Double periMag = number(node.get("perihelion_mag"));
        Double current = number(node.get("current_mag"));
        boolean signedFuture = (futurePeri && periMag != null) || (futurePeak && peakMag != null);
        Double published = futurePeri ? nonNegative(periMag) : null;
        if (published == null && futurePeak) {
            published = nonNegative(peakMag);
        }
        Orbit orbit = orbits.get(name);
        Double computed = orbit == null ? null : observableMagnitude(orbit.h, orbit.k, orbit.q);
        Double eventMag = apparitionMagnitude(published, computed, signedFuture, current);
        if (eventMag == null || eventMag > maxMag) {
            return null;
        }
        Double shownPeak = futurePeak ? nonNegative(peakMag) : null;
        if (shownPeak != null && shownPeak < eventMag) {
            shownPeak = null;
        }
        double storedCurrent = current != null && Double.isFinite(current) ? current : eventMag;
        return new CometsReport.Comet(
                name,
                storedCurrent,
                shownPeak,
                shownPeak == null ? null : text(node.get("peak_mag_date")),
                futurePeri ? text(node.get("perihelion_date")) : null,
                event.toString(),
                eventMag);
    }

    /**
     * Prefer the orbit and the archive's magnitude for this return. Today's magnitude is only
     * a stand-in when neither of those exists, so a faint comet on its way in is not judged
     * by how dim it is months before perihelion.
     */
    private static Double apparitionMagnitude(Double published, Double computed, boolean signedFuture, Double current) {
        if (published != null && computed != null) {
            return Math.max(published, computed);
        }
        if (computed != null) {
            return computed;
        }
        if (published != null) {
            return published;
        }
        if (!signedFuture) {
            return nonNegative(current);
        }
        return null;
    }

    private static LocalDate earlierFuture(LocalDate perihelion, LocalDate peak) {
        if (perihelion == null) {
            return peak;
        }
        if (peak == null || perihelion.isBefore(peak) || perihelion.isEqual(peak)) {
            return perihelion;
        }
        return peak;
    }

    private static List<CometsReport.Comet> distinct(List<CometsReport.Comet> comets) {
        Set<String> seen = new HashSet<>();
        List<CometsReport.Comet> unique = new ArrayList<>();
        for (CometsReport.Comet comet : comets) {
            if (seen.add(apparitionKey(comet.fullname(), comet.eventDate()))) {
                unique.add(comet);
            }
        }
        return unique;
    }

    private static String apparitionKey(String fullname, String eventDate) {
        Matcher matcher = DESIGNATION.matcher(fullname == null ? "" : fullname);
        String id = matcher.find() ? matcher.group(1) : fullname;
        return id + "|" + eventDate;
    }

    private static Map<String, Orbit> orbits(String elements) {
        Map<String, Orbit> byName = new HashMap<>();
        if (elements == null || elements.isBlank()) {
            return byName;
        }
        for (String line : elements.split("\\R")) {
            Orbit orbit = orbit(line.strip());
            if (orbit == null) {
                continue;
            }
            Orbit previous = byName.get(orbit.name);
            if (previous == null || orbit.perihelion.isAfter(previous.perihelion)) {
                byName.put(orbit.name, orbit);
            }
        }
        return byName;
    }

    private static Orbit orbit(String line) {
        Matcher matcher = ELEMENT.matcher(line);
        if (!matcher.matches()) {
            return null;
        }
        try {
            int year = Integer.parseInt(matcher.group(2));
            int month = Integer.parseInt(matcher.group(3));
            int day = (int) Double.parseDouble(matcher.group(4));
            LocalDate perihelion = LocalDate.of(year, month, day);
            double q = Double.parseDouble(matcher.group(5));
            double h = Double.parseDouble(matcher.group(6));
            double k = Double.parseDouble(matcher.group(7));
            String name = matcher.group(8).trim();
            if (name.isEmpty() || !Double.isFinite(q) || !Double.isFinite(h) || !Double.isFinite(k)) {
                return null;
            }
            return new Orbit(name, perihelion, q, h, k);
        } catch (NumberFormatException | DateTimeException e) {
            return null;
        }
    }

    private static Double nonNegative(Double value) {
        if (value == null || !Double.isFinite(value) || value < 0) {
            return null;
        }
        return value;
    }

    private static LocalDate calendarDay(String value) {
        if (value == null || value.length() < 10) {
            return null;
        }
        try {
            return LocalDate.parse(value.substring(0, 10));
        } catch (DateTimeParseException e) {
            return null;
        }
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

    private record Orbit(String name, LocalDate perihelion, double q, double h, double k) {}
}
