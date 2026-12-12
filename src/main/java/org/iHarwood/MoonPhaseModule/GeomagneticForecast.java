package org.iHarwood.MoonPhaseModule;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Reads NOAA SWPC's geomagnetic products into one alert.
 *
 * <p>A G1+ storm is {@code G >= 1} on {@code noaa-scales.json} (today and the forecast days,
 * not yesterday) or {@code Kp >= 5} on a 3-hour bin in
 * {@code noaa-planetary-k-index-forecast.json} that has not already ended. The earliest
 * current or upcoming window is the one to notify for. Past bins are ignored so a storm
 * that ended overnight does not alert again the next time the dashboard is opened.
 */
public final class GeomagneticForecast {
    /** G1 starts at Kp 5; each whole step of Kp is the next G level, through G5 at Kp 9. */
    static final double STORM_KP = 5.0;
    private static final Duration BIN = Duration.ofHours(3);
    private static final JsonMapper MAPPER = JsonMapper.shared();
    private static final DateTimeFormatter ISO = DateTimeFormatter.ISO_INSTANT;

    private GeomagneticForecast() {}

    /**
     * @param available   false when neither NOAA product could be read
     * @param storm       true when an active or forecast G1+ window was found
     * @param gScale      NOAA G scale for that window, 0 when quiet
     * @param kp          Kp for the notification body; {@code -1} when quiet or unknown
     * @param active      true when the window contains {@code now} (a forecast is not active yet)
     * @param windowStart ISO-8601 start of the storm window, used to deduplicate alerts
     * @param windowEnd   ISO-8601 end of that window
     */
    public record Alert(
            boolean available,
            boolean storm,
            int gScale,
            double kp,
            boolean active,
            String windowStart,
            String windowEnd) {

        static Alert unavailable() {
            return new Alert(false, false, 0, -1, false, null, null);
        }

        static Alert quiet() {
            return new Alert(true, false, 0, -1, false, null, null);
        }
    }

    /**
     * @param scalesJson   body of {@code noaa-scales.json}, or null when that fetch failed
     * @param forecastJson body of {@code noaa-planetary-k-index-forecast.json}, or null
     * @param now          instant the windows are judged against
     */
    public static Alert parse(String scalesJson, String forecastJson, Instant now) {
        Map<LocalDate, Integer> dayScale = new HashMap<>();
        List<Window> days = new ArrayList<>();
        List<Window> bins = new ArrayList<>();
        boolean anyParsed = false;

        JsonNode scales = readTree(scalesJson);
        if (scales != null && scales.isObject()) {
            anyParsed = true;
            for (String key : List.of("0", "1", "2", "3")) {
                JsonNode day = scales.get(key);
                if (day == null || !day.isObject()) continue;
                int g = gFromScale(day.path("G").path("Scale"));
                LocalDate date = parseDate(day.path("DateStamp").asString(""));
                if (date == null) continue;
                if (g >= 1) dayScale.merge(date, g, Math::max);
                if (g < 1) continue;
                Instant start = date.atStartOfDay().toInstant(ZoneOffset.UTC);
                Instant end = date.plusDays(1).atStartOfDay().toInstant(ZoneOffset.UTC);
                if (!end.isAfter(now)) continue;
                days.add(new Window(start, end, minimumKp(g), g, "0".equals(key)));
            }
        }

        JsonNode forecast = readTree(forecastJson);
        if (forecast != null && forecast.isArray()) {
            anyParsed = true;
            for (JsonNode row : forecast) {
                Instant start = parseTime(row.path("time_tag").asString(""));
                if (start == null) continue;
                Instant end = start.plus(BIN);
                if (!end.isAfter(now)) continue;
                double kp = readKp(row.path("kp"));
                int ownG = Math.max(gFromKp(kp), gFromScale(row.path("noaa_scale")));
                if (ownG < 1 && kp < STORM_KP) continue;
                LocalDate date = start.atZone(ZoneOffset.UTC).toLocalDate();
                int g = Math.max(ownG, dayScale.getOrDefault(date, 0));
                if (kp < 0) kp = minimumKp(g);
                boolean active = !start.isAfter(now);
                bins.add(new Window(start, end, kp, Math.max(g, gFromKp(kp)), active));
            }
        }

        if (!anyParsed) return Alert.unavailable();
        List<Window> pool = bins.isEmpty() ? days : bins;
        if (pool.isEmpty()) return Alert.quiet();
        Window best = pool.stream().min(WINDOW_ORDER).orElseThrow();
        return new Alert(true, true, best.g, best.kp, best.active, iso(best.start), iso(best.end));
    }

    private static final Comparator<Window> WINDOW_ORDER = Comparator
            .comparing((Window w) -> w.start)
            .thenComparing(w -> !w.active)
            .thenComparing(Comparator.comparingInt((Window w) -> w.g).reversed());

    private record Window(Instant start, Instant end, double kp, int g, boolean active) {}

    static int gFromKp(double kp) {
        if (Double.isNaN(kp) || kp < STORM_KP) return 0;
        return clampG((int) Math.floor(kp) - 4);
    }

    /** Minimum Kp that NOAA labels with this G scale. G1 is Kp 5. */
    private static double minimumKp(int g) {
        return 4.0 + clampG(g);
    }

    private static int gFromScale(JsonNode node) {
        if (node == null || node.isMissingNode() || node.isNull()) return 0;
        if (node.isNumber()) return clampG(node.asInt(0));
        String text = node.asString("").trim().toUpperCase(Locale.ROOT);
        if (text.isEmpty() || text.equals("NONE") || text.equals("NULL")) return 0;
        if (text.startsWith("G")) text = text.substring(1).trim();
        try {
            return clampG(Integer.parseInt(text));
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private static int clampG(int g) {
        if (g < 0) return 0;
        return Math.min(g, 5);
    }

    private static double readKp(JsonNode node) {
        if (node == null || node.isMissingNode() || node.isNull()) return -1;
        if (node.isNumber()) return node.asDouble(-1);
        try {
            return Double.parseDouble(node.asString("").trim());
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    private static JsonNode readTree(String json) {
        if (json == null || json.isBlank()) return null;
        try {
            return MAPPER.readTree(json);
        } catch (Exception e) {
            return null;
        }
    }

    private static LocalDate parseDate(String text) {
        if (text == null || text.isBlank()) return null;
        try {
            return LocalDate.parse(text.trim());
        } catch (Exception e) {
            return null;
        }
    }

    private static Instant parseTime(String text) {
        if (text == null || text.isBlank()) return null;
        String tag = text.trim();
        try {
            if (tag.endsWith("Z") || tag.contains("+")) return Instant.parse(tag);
            return LocalDateTime.parse(tag).toInstant(ZoneOffset.UTC);
        } catch (Exception e) {
            return null;
        }
    }

    private static String iso(Instant instant) {
        return ISO.format(instant.truncatedTo(ChronoUnit.SECONDS));
    }
}
