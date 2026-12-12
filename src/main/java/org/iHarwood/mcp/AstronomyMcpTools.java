package org.iHarwood.mcp;

import org.iHarwood.AstronomicalDataService;
import org.iHarwood.AstronomicalSnapshot;
import org.iHarwood.HistoryService;
import org.iHarwood.Main;
import org.iHarwood.MoonPhaseModule.TidalMechanics;
import org.iHarwood.meteors.MeteorShowerCalendar;
import org.springframework.ai.mcp.annotation.McpTool;
import org.springframework.ai.mcp.annotation.McpTool.McpAnnotations;
import org.springframework.ai.mcp.annotation.McpToolParam;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.time.Instant;
import java.time.LocalTime;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeSet;

/**
 * Read-only MCP tools exposing the astronomical data to AI agents over Streamable HTTP
 * ({@code /mcp}). Tools never trigger Awtrix pushes, refreshes or history writes.
 */
@Component
@ConditionalOnWebApplication
public class AstronomyMcpTools {

    static final LocalDate MIN_DATE = LocalDate.of(1900, 1, 1);
    static final LocalDate MAX_DATE = LocalDate.of(2100, 12, 31);
    private static final int MAX_HISTORY_POINTS = 500;
    /** Points kept from the tidal month's curve: about one a day. */
    static final int TIDE_CURVE_POINTS = 31;
    static final String TIDE_NOTE = "Open-ocean equilibrium tide from the Moon and Sun. "
            + "Not a coastal tide prediction: real high and low water times and heights depend on the coast.";

    private final AstronomicalDataService dataService;
    private final Optional<HistoryService> historyService;
    private final Main main;

    public AstronomyMcpTools(AstronomicalDataService dataService,
                             Optional<HistoryService> historyService,
                             Main main) {
        this.dataService = dataService;
        this.historyService = historyService;
        this.main = main;
    }

    @McpTool(name = "get_current_astronomical_data",
            title = "Current astronomical data",
            description = """
                    Returns the latest live snapshot: moon phase/illumination/age/distance, next new/full moon, \
                    next moonrise/moonset, Sun and planet \
                    distances (AU), deep-space probe distances (Voyager 1/2, New Horizons, JWST), light travel \
                    times, Earth orbital speed and axial tilt, daylight hours, sunrise/sunset (UTC), days until \
                    solstices/perihelion/aphelion, LEO data (ISS/Tiangong/Hubble altitude, Starlink/Kuiper counts), \
                    aurora Kp index and people in space. The snapshot is recomputed daily at 00:00 UTC; \
                    check 'lastUpdated'. A value of -1 means a live source was unavailable.""",
            annotations = @McpAnnotations(readOnlyHint = true, destructiveHint = false,
                    idempotentHint = true, openWorldHint = false))
    public Map<String, Object> getCurrentAstronomicalData() {
        return toToolView(requireLatest());
    }

    @McpTool(name = "get_moon_phase",
            title = "Current moon phase",
            description = "Returns just the current moon data: phase name, illumination %, age in days, "
                    + "days until next full moon and Earth–Moon distance in km.",
            annotations = @McpAnnotations(readOnlyHint = true, destructiveHint = false,
                    idempotentHint = true, openWorldHint = false))
    public Map<String, Object> getMoonPhase() {
        AstronomicalSnapshot s = requireLatest();
        Map<String, Object> moon = new LinkedHashMap<>();
        moon.put("moonPhaseName", s.moonPhaseName());
        moon.put("moonIlluminationPercent", s.moonIlluminationPercent());
        moon.put("moonAgeDays", s.moonAgeDays());
        moon.put("daysUntilFullMoon", s.daysUntilFullMoon());
        moon.put("moonDistanceKm", s.moonDistanceKm());
        moon.put("lastUpdated", s.lastUpdated());
        return moon;
    }

    @McpTool(name = "get_astronomical_data_for_date",
            title = "Astronomical data for a date",
            description = """
                    Calculates the astronomical snapshot for a given date (computed at 12:00 UTC) between \
                    1900-01-01 and 2100-12-31, using the same formulas as the live data. Live-only values \
                    (LEO satellites, aurora Kp, people in space, JWST distance) cannot be reconstructed and are \
                    returned as 0 or -1.""",
            annotations = @McpAnnotations(readOnlyHint = true, destructiveHint = false,
                    idempotentHint = true, openWorldHint = false))
    public Map<String, Object> getAstronomicalDataForDate(
            @McpToolParam(description = "ISO-8601 calendar date (yyyy-MM-dd) from 1900-01-01 through "
                    + "2100-12-31 inclusive, e.g. 2027-03-20")
            @McpParamConstraints(format = "date", pattern = McpInputSchemas.ISO_DATE_PATTERN) String date) {
        LocalDate day = parseDate(date);
        ZonedDateTime target = ZonedDateTime.of(day, LocalTime.NOON, ZoneOffset.UTC);
        return toToolView(main.calculateSnapshotForDate(target));
    }

    @McpTool(name = "get_sky_events",
            title = "Meteor showers and eclipses",
            description = "Lists the next meteor shower peaks (with peak hourly rate, how much of the Moon is lit "
                    + "that night, and the radiant constellation, right ascension in sidereal hours, declination "
                    + "in degrees and a best-viewing key) and solar/lunar eclipses up to 2030, soonest first. "
                    + "Dates are UTC. Eclipse entries omit the shower fields.",
            annotations = @McpAnnotations(readOnlyHint = true, destructiveHint = false,
                    idempotentHint = true, openWorldHint = false))
    public List<Map<String, Object>> getSkyEvents(
            @McpToolParam(description = "How many events to return (1-40, default 8)", required = false)
            @McpParamConstraints(minimum = "1", maximum = "40", defaultValue = "8") Integer count) {
        int n = count == null ? 8 : Math.min(Math.max(count, 1), 40);
        LocalDate today = LocalDate.now(ZoneOffset.UTC);
        return org.iHarwood.MoonPhaseModule.SkyEvents.upcoming(today, n).stream()
                .map(e -> org.iHarwood.MoonPhaseModule.SkyEvents.view(e, today))
                .toList();
    }

    @McpTool(name = "get_meteor_showers",
            title = "Meteor showers",
            description = """
                    Lists the annual meteor showers as seen from a date (default today, UTC): status \
                    (active, peaking, peaking_soon or upcoming), activity window, peak date and days to it, \
                    zenithal hourly rate, entry speed (km/s), parent body, radiant constellation, right \
                    ascension and declination, a best-viewing key, and how much of the Moon is lit that night \
                    and on the peak night with a rating (excellent, good, fair, poor). 'highlightId' is the \
                    shower most worth watching. Calculated from the IMO / IAU shower list; no network call.""",
            annotations = @McpAnnotations(readOnlyHint = true, destructiveHint = false,
                    idempotentHint = true, openWorldHint = false))
    public Map<String, Object> getMeteorShowers(
            @McpToolParam(description = "Optional ISO-8601 date (yyyy-MM-dd) from 1900-01-01 through "
                    + "2100-12-31; defaults to today (UTC)", required = false)
            @McpParamConstraints(format = "date", pattern = McpInputSchemas.ISO_DATE_PATTERN) String date) {
        LocalDate day = isBlank(date) ? LocalDate.now(ZoneOffset.UTC) : parseDate(date);
        MeteorShowerCalendar.Report report = MeteorShowerCalendar.report(MeteorShowerCalendar.clamp(day));
        List<Map<String, Object>> showers = new ArrayList<>();
        for (MeteorShowerCalendar.Shower shower : report.showers()) {
            showers.add(recordView(shower, "guideStars"));
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("asOf", report.asOf());
        result.put("highlightId", report.highlightId());
        result.put("showers", showers);
        result.put("attribution", "Shower parameters by the IMO and the IAU Meteor Data Center. Moonlight by Orbitly.");
        return result;
    }

    @McpTool(name = "get_tides",
            title = "Earth-Moon tides",
            description = """
                    Calculates the open-ocean equilibrium tide from the Moon and Sun for an instant (now, or \
                    12:00 UTC on 'date'): the tidal index (1 = the Moon alone at its mean distance; spring \
                    tides near new and full moon add the Sun, neap tides near the quarters subtract it), \
                    regime (spring, neap, moderate), Earth-Moon distance and whether it is near perigee or \
                    apogee, Moon phase and the next spring and neap tide (UTC). 'month' is the index about once \
                    a day from the previous new moon to the next. Give both latitude and longitude for the \
                    equilibrium high and low waters at that place on that UTC day. This is not a coastal \
                    tide table.""",
            annotations = @McpAnnotations(readOnlyHint = true, destructiveHint = false,
                    idempotentHint = true, openWorldHint = false))
    public Map<String, Object> getTides(
            @McpToolParam(description = "Optional ISO-8601 date (yyyy-MM-dd) from 1900-01-01 through "
                    + "2100-12-31, calculated at 12:00 UTC; defaults to now", required = false)
            @McpParamConstraints(format = "date", pattern = McpInputSchemas.ISO_DATE_PATTERN) String date,
            @McpToolParam(description = "Optional latitude in decimal degrees (-90 to 90, north positive). "
                    + "Needs longitude too", required = false)
            @McpParamConstraints(minimum = "-90", maximum = "90") Double latitude,
            @McpToolParam(description = "Optional longitude in decimal degrees (-180 to 180, east positive). "
                    + "Needs latitude too", required = false)
            @McpParamConstraints(minimum = "-180", maximum = "180") Double longitude) {
        ZonedDateTime when = isBlank(date)
                ? ZonedDateTime.now(ZoneOffset.UTC)
                : ZonedDateTime.of(parseDate(date), LocalTime.NOON, ZoneOffset.UTC);
        if ((latitude == null) != (longitude == null)) {
            throw new IllegalArgumentException("Give both latitude and longitude, or neither.");
        }
        if (latitude != null && (!Double.isFinite(latitude) || latitude < -90 || latitude > 90
                || !Double.isFinite(longitude) || longitude < -180 || longitude > 180)) {
            throw new IllegalArgumentException("latitude must be -90..90 and longitude -180..180.");
        }

        TidalMechanics.Report report = TidalMechanics.report(when);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("calculatedAt", report.calculatedAt());
        result.put("current", tideView(report.current()));
        result.put("nextSpring", report.nextSpring());
        result.put("nextNeap", report.nextNeap());
        result.put("synodicMonthDays", report.synodicDays());
        result.put("month", tideCurve(report.samples()));
        if (latitude != null) {
            long millis = when.toInstant().toEpochMilli();
            TidalMechanics.LocalPlace place = TidalMechanics.localPlace(latitude, longitude,
                    report.current().moonLongitudeDeg(), millis, ZoneOffset.UTC);
            Map<String, Object> local = new LinkedHashMap<>();
            local.put("latitude", place.latitudeDeg());
            local.put("longitude", place.longitudeDeg());
            local.put("state", place.state());
            local.put("relativeHeight", round(place.relativeHeight(), 3));
            local.put("rangeFactor", round(place.semidiurnalFactor(), 3));
            local.put("nextHigh", Instant.ofEpochMilli(millis
                    + Math.round(place.upcoming().high().hoursAhead() * 3_600_000.0)).toString());
            local.put("nextLow", Instant.ofEpochMilli(millis
                    + Math.round(place.upcoming().low().hoursAhead() * 3_600_000.0)).toString());
            List<Map<String, Object>> day = new ArrayList<>();
            for (TidalMechanics.DayTide tide : place.dayTides()) {
                day.add(Map.of("kind", tide.kind(), "time", Instant.ofEpochMilli(tide.epochMillis()).toString()));
            }
            local.put("utcDay", day);
            result.put("place", local);
        }
        result.put("note", TIDE_NOTE);
        return result;
    }

    @McpTool(name = "list_history_metrics",
            title = "List history metrics",
            description = "Lists the metric names accepted by get_metric_history and whether history storage is enabled.",
            annotations = @McpAnnotations(readOnlyHint = true, destructiveHint = false,
                    idempotentHint = true, openWorldHint = false))
    public Map<String, Object> listHistoryMetrics() {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("historyEnabled", historyService.isPresent());
        result.put("metrics", new TreeSet<>(HistoryService.ALLOWED_METRICS));
        return result;
    }

    @McpTool(name = "get_metric_history",
            title = "Metric history",
            description = "Returns stored historical values (oldest first, timestamps in UTC) for one metric. "
                    + "Snapshots are stored once a day (00:00 UTC). Requires history storage to be enabled; "
                    + "call list_history_metrics for valid metric names.",
            annotations = @McpAnnotations(readOnlyHint = true, destructiveHint = false,
                    idempotentHint = true, openWorldHint = false))
    public List<Map<String, Object>> getMetricHistory(
            @McpToolParam(description = "Metric name from list_history_metrics, e.g. moonIlluminationPercent "
                    + "or daylightHours")
            @McpParamConstraints(historyMetric = true) String metric,
            @McpToolParam(description = "Max data points to return, newest kept (1-500, default 60)",
                    required = false)
            @McpParamConstraints(minimum = "1", maximum = "500", defaultValue = "60") Integer limit) {
        HistoryService history = historyService.orElseThrow(() -> new IllegalStateException(
                "History storage is disabled on this server (APP_HISTORY_ENABLED=false)."));
        if (metric == null || !HistoryService.ALLOWED_METRICS.contains(metric)) {
            throw new IllegalArgumentException("Unknown metric '" + metric
                    + "'. Valid metrics: " + new TreeSet<>(HistoryService.ALLOWED_METRICS));
        }
        int n = limit == null ? 60 : Math.min(Math.max(limit, 1), MAX_HISTORY_POINTS);
        return history.getHistory(metric, n);
    }

    @McpTool(name = "get_service_status",
            title = "Service status",
            description = "Reports whether live data is available, when it was last updated and whether history is enabled.",
            annotations = @McpAnnotations(readOnlyHint = true, destructiveHint = false,
                    idempotentHint = true, openWorldHint = false))
    public Map<String, Object> getServiceStatus() {
        AstronomicalSnapshot s = dataService.getLatestSnapshot();
        Map<String, Object> status = new LinkedHashMap<>();
        status.put("dataAvailable", s != null);
        status.put("lastUpdated", s == null ? null : s.lastUpdated());
        status.put("historyEnabled", historyService.isPresent());
        return status;
    }

    /** Parses an ISO date in the supported range, or throws a tool error. */
    static LocalDate parseDate(String date) {
        LocalDate day;
        try {
            day = LocalDate.parse(date.trim());
        } catch (DateTimeParseException | NullPointerException e) {
            throw new IllegalArgumentException("date must be an ISO-8601 date like 2027-03-20, got: " + date);
        }
        if (day.isBefore(MIN_DATE) || day.isAfter(MAX_DATE)) {
            throw new IllegalArgumentException("date must be between " + MIN_DATE + " and " + MAX_DATE);
        }
        return day;
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    private static Map<String, Object> tideView(TidalMechanics.Sample s) {
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("time", Instant.ofEpochMilli(s.epochMillis()).toString());
        view.put("tidalIndex", round(s.amplitude(), 3));
        view.put("regime", s.regime());
        view.put("lunarTide", round(s.lunarForce(), 3));
        view.put("solarTide", round(s.solarForce(), 3));
        view.put("moonDistanceKm", Math.round(s.moonDistanceKm()));
        view.put("distanceClass", s.distanceClass());
        view.put("moonPhase", s.phaseKey().replace("phase_", ""));
        view.put("moonIlluminationPercent", (int) Math.round(s.illuminated() * 100));
        view.put("elongationDeg", round(s.elongationDeg(), 1));
        return view;
    }

    /** The month's curve thinned to about one point a day, endpoints kept. */
    static List<Map<String, Object>> tideCurve(List<TidalMechanics.Sample> samples) {
        List<Map<String, Object>> curve = new ArrayList<>();
        int n = samples.size();
        if (n == 0) return curve;
        int points = Math.min(TIDE_CURVE_POINTS, n);
        int last = -1;
        for (int i = 0; i < points; i++) {
            int index = points == 1 ? 0 : (int) Math.round(i * (n - 1) / (double) (points - 1));
            if (index == last) continue;
            last = index;
            TidalMechanics.Sample s = samples.get(index);
            Map<String, Object> point = new LinkedHashMap<>();
            point.put("time", Instant.ofEpochMilli(s.epochMillis()).toString());
            point.put("tidalIndex", round(s.amplitude(), 3));
            point.put("regime", s.regime());
            curve.add(point);
        }
        return curve;
    }

    private static double round(double value, int places) {
        double scale = Math.pow(10, places);
        return Math.round(value * scale) / scale;
    }

    /** A record as an ordered map, minus the named components. */
    static Map<String, Object> recordView(Record value, String... skip) {
        Map<String, Object> view = new LinkedHashMap<>();
        outer:
        for (var component : value.getClass().getRecordComponents()) {
            for (String name : skip) {
                if (name.equals(component.getName())) continue outer;
            }
            try {
                view.put(component.getName(), component.getAccessor().invoke(value));
            } catch (ReflectiveOperationException e) {
                throw new IllegalStateException("Cannot read field " + component.getName(), e);
            }
        }
        return view;
    }

    private AstronomicalSnapshot requireLatest() {
        AstronomicalSnapshot s = dataService.getLatestSnapshot();
        if (s == null) {
            throw new IllegalStateException("No data yet — the first calculation is still running. Retry shortly.");
        }
        return s;
    }

    /**
     * Snapshot as an ordered map minus display-only fields (ASCII art, Awtrix icon id)
     * that would only waste an agent's context.
     */
    static Map<String, Object> toToolView(AstronomicalSnapshot s) {
        Map<String, Object> view = new LinkedHashMap<>();
        for (var component : AstronomicalSnapshot.class.getRecordComponents()) {
            String name = component.getName();
            if (name.equals("moonAsciiArt") || name.equals("moonPhaseIcon")) {
                continue;
            }
            try {
                view.put(name, component.getAccessor().invoke(s));
            } catch (ReflectiveOperationException e) {
                throw new IllegalStateException("Cannot read snapshot field " + name, e);
            }
        }
        return view;
    }
}
