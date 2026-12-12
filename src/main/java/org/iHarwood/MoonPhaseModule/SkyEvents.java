package org.iHarwood.MoonPhaseModule;

import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Stream;

/**
 * Sky calendar, ported from the Orbitly Android app: meteor shower peaks (annual, from the
 * International Meteor Organization calendar) with how bright the Moon will be that night,
 * and solar and lunar eclipses to 2030 (NASA eclipse catalogue).
 *
 * <p>Shower radiants are the IMO working-list positions at maximum (2026 calendar, Table 5).
 * {@code radiantRaHours} is right ascension in sidereal hours (0–24), IMO right ascension in
 * degrees divided by 15 — the unit {@code Astronomy.Horizon} expects. {@code radiantDecDeg} is
 * declination in degrees, north positive. {@code radiantConstellation} and {@code bestViewingHint}
 * are stable ids for translation, not English sentences. Hint ids are {@code pre_dawn},
 * {@code after_midnight}, {@code evening}, {@code all_night} and {@code pre_dawn_south}.
 *
 * <p>The Quadrantids peak on 3 January (IMO 2026: near 21h UT, radiant α = 230°, δ = +49° in
 * Boötes) and the Geminids on 14 December (α = 112°, δ = +33° in Gemini, ZHR 150). Peak
 * month/day and ZHR stay the annual figures already published; Perseids remain 12 August.
 */
public final class SkyEvents {
    private SkyEvents() {}

    public enum Kind { METEOR_SHOWER, SOLAR_ECLIPSE, LUNAR_ECLIPSE }

    /**
     * One calendar entry. {@code date} is the UTC date of the shower peak or of greatest eclipse.
     * Radiant fields are set for meteor showers and null for eclipses.
     *
     * @param key   stable id for translations: a shower id ("perseids") or an eclipse type ("solar_total")
     * @param zhr   meteor showers: peak zenithal hourly rate; 0 for eclipses
     * @param moonLit meteor showers: % of the Moon lit on the night of the peak; 0 for eclipses
     * @param radiantConstellation stable constellation id ("gemini"), or null for eclipses
     * @param radiantRaHours right ascension in sidereal hours (0–24), or null for eclipses
     * @param radiantDecDeg declination in degrees, north positive, or null for eclipses
     * @param bestViewingHint stable viewing-hint id, or null for eclipses
     */
    public record Event(Kind kind, String key, String name, LocalDate date, String detail, int zhr, int moonLit,
                        String radiantConstellation, Double radiantRaHours, Double radiantDecDeg,
                        String bestViewingHint) {
        /** Eclipses and any caller that does not know a radiant. */
        public Event(Kind kind, String key, String name, LocalDate date, String detail, int zhr, int moonLit) {
            this(kind, key, name, date, detail, zhr, moonLit, null, null, null, null);
        }

        public long daysFrom(LocalDate today) {
            return ChronoUnit.DAYS.between(today, date);
        }
    }

    /**
     * @param radiantRaDeg IMO right ascension at maximum, degrees
     * @param radiantDecDeg IMO declination at maximum, degrees, north positive
     * @param bestViewingHint stable id, translated in the dashboard
     */
    private record Shower(String id, String name, int month, int day, int zhr,
                          String radiantConstellation, double radiantRaDeg, double radiantDecDeg,
                          String bestViewingHint) {}

    /** Sidereal hours for the API and for astronomy-engine, rounded to 0.0001 h. */
    private static double raHours(double raDeg) {
        return Math.round((raDeg / 15.0) * 10000.0) / 10000.0;
    }

    private static final List<Shower> SHOWERS = List.of(
            new Shower("quadrantids", "Quadrantids", 1, 3, 110, "bootes", 230, 49, "pre_dawn"),
            new Shower("lyrids", "Lyrids", 4, 22, 18, "lyra", 271, 34, "after_midnight"),
            new Shower("eta_aquariids", "Eta Aquariids", 5, 6, 50, "aquarius", 338, -1, "pre_dawn_south"),
            new Shower("delta_aquariids", "Southern Delta Aquariids", 7, 30, 25, "aquarius", 340, -16, "pre_dawn_south"),
            new Shower("perseids", "Perseids", 8, 12, 100, "perseus", 48, 58, "after_midnight"),
            new Shower("draconids", "Draconids", 10, 8, 10, "draco", 262, 54, "evening"),
            new Shower("orionids", "Orionids", 10, 21, 20, "orion", 95, 16, "after_midnight"),
            new Shower("s_taurids", "Southern Taurids", 11, 5, 5, "taurus", 52, 15, "all_night"),
            new Shower("n_taurids", "Northern Taurids", 11, 12, 5, "taurus", 58, 22, "all_night"),
            new Shower("leonids", "Leonids", 11, 17, 15, "leo", 152, 22, "pre_dawn"),
            new Shower("geminids", "Geminids", 12, 14, 150, "gemini", 112, 33, "all_night"),
            new Shower("ursids", "Ursids", 12, 22, 10, "ursa_minor", 217, 76, "all_night"));

    private static Event eclipse(Kind kind, int y, int m, int d, String name, String where) {
        String type = name.substring(0, name.indexOf(' ')).toLowerCase(Locale.ROOT);
        String key = (kind == Kind.SOLAR_ECLIPSE ? "solar_" : "lunar_") + type;
        return new Event(kind, key, name, LocalDate.of(y, m, d), where, 0, 0);
    }

    private static final Kind S = Kind.SOLAR_ECLIPSE;
    private static final Kind L = Kind.LUNAR_ECLIPSE;

    public static final List<Event> ECLIPSES = Stream.of(
            eclipse(S, 2026, 2, 17, "Annular solar eclipse", "Antarctica, southern Africa (partial)"),
            eclipse(L, 2026, 3, 3, "Total lunar eclipse", "Pacific, Americas, East Asia, Australia"),
            eclipse(S, 2026, 8, 12, "Total solar eclipse", "Greenland, Iceland, Spain; partial in Europe"),
            eclipse(L, 2026, 8, 28, "Partial lunar eclipse", "Americas, Europe, Africa"),
            eclipse(S, 2027, 2, 6, "Annular solar eclipse", "South America, Atlantic, Africa (partial)"),
            eclipse(L, 2027, 2, 20, "Penumbral lunar eclipse", "Americas, Europe, Africa, Asia"),
            eclipse(L, 2027, 7, 18, "Penumbral lunar eclipse", "Asia, Australia, Pacific"),
            eclipse(S, 2027, 8, 2, "Total solar eclipse", "Spain, North Africa, Middle East"),
            eclipse(L, 2027, 8, 17, "Penumbral lunar eclipse", "Americas, Atlantic"),
            eclipse(L, 2028, 1, 12, "Partial lunar eclipse", "Americas, Europe, Africa"),
            eclipse(S, 2028, 1, 26, "Annular solar eclipse", "South America, Spain, Portugal"),
            eclipse(L, 2028, 7, 6, "Partial lunar eclipse", "Europe, Africa, Asia, Australia"),
            eclipse(S, 2028, 7, 22, "Total solar eclipse", "Australia, New Zealand"),
            eclipse(L, 2028, 12, 31, "Total lunar eclipse", "Europe, Africa, Asia, Australia"),
            eclipse(S, 2029, 1, 14, "Partial solar eclipse", "North America"),
            eclipse(S, 2029, 6, 12, "Partial solar eclipse", "Arctic, Scandinavia, Russia"),
            eclipse(L, 2029, 6, 26, "Total lunar eclipse", "Americas, Europe, Africa"),
            eclipse(S, 2029, 7, 11, "Partial solar eclipse", "Southern Chile and Argentina"),
            eclipse(S, 2029, 12, 5, "Partial solar eclipse", "Antarctica, southern Argentina"),
            eclipse(L, 2029, 12, 20, "Total lunar eclipse", "Americas, Europe, Africa, Asia"),
            eclipse(S, 2030, 6, 1, "Annular solar eclipse", "Europe, North Africa, Asia"),
            eclipse(L, 2030, 6, 15, "Partial lunar eclipse", "Africa, Asia, Australia"),
            eclipse(S, 2030, 11, 25, "Total solar eclipse", "Southern Africa, Australia"),
            eclipse(L, 2030, 12, 9, "Penumbral lunar eclipse", "Asia, Australia, Americas"))
            .sorted(Comparator.comparing(Event::date))
            .toList();

    /** The next peak of every shower on or after {@code from}, with the Moon's brightness that night. */
    public static List<Event> meteorShowers(LocalDate from) {
        List<Event> out = new ArrayList<>();
        for (Shower s : SHOWERS) {
            LocalDate date = LocalDate.of(from.getYear(), s.month(), s.day());
            if (date.isBefore(from)) date = date.plusYears(1);
            int lit = MoonPhase.at(ZonedDateTime.of(date, LocalTime.MIDNIGHT, ZoneOffset.UTC)).getIlluminationPercent();
            String sky = lit <= 25 ? "dark skies" : lit <= 60 ? "some moonlight" : "bright Moon";
            out.add(new Event(Kind.METEOR_SHOWER, s.id(), s.name(), date,
                    "up to ~" + s.zhr() + "/hr · Moon " + lit + "% lit (" + sky + ")", s.zhr(), lit,
                    s.radiantConstellation(), raHours(s.radiantRaDeg()), s.radiantDecDeg(), s.bestViewingHint()));
        }
        return out;
    }

    /** JSON view of an event for the REST API and MCP tools. */
    public static Map<String, Object> view(Event e, LocalDate today) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("kind", e.kind().name().toLowerCase(Locale.ROOT));
        m.put("key", e.key());
        m.put("name", e.name());
        m.put("date", e.date().toString());
        m.put("daysFromToday", e.daysFrom(today));
        m.put("detail", e.detail());
        if (e.kind() == Kind.METEOR_SHOWER) {
            m.put("zhr", e.zhr());
            m.put("moonLitPercent", e.moonLit());
            // Additive. Existing names and types above are unchanged. Eclipses omit these.
            if (e.radiantConstellation() != null) m.put("radiantConstellation", e.radiantConstellation());
            if (e.radiantRaHours() != null) m.put("radiantRaHours", e.radiantRaHours());
            if (e.radiantDecDeg() != null) m.put("radiantDecDeg", e.radiantDecDeg());
            if (e.bestViewingHint() != null) m.put("bestViewingHint", e.bestViewingHint());
        }
        return m;
    }

    /** The next {@code count} showers and eclipses from {@code from}, soonest first. */
    public static List<Event> upcoming(LocalDate from, int count) {
        return Stream.concat(meteorShowers(from).stream(), ECLIPSES.stream().filter(e -> !e.date().isBefore(from)))
                .sorted(Comparator.comparing(Event::date))
                .limit(Math.max(0, count))
                .toList();
    }
}
