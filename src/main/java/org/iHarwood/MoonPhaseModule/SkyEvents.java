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
 */
public final class SkyEvents {
    private SkyEvents() {}

    public enum Kind { METEOR_SHOWER, SOLAR_ECLIPSE, LUNAR_ECLIPSE }

    /**
     * One calendar entry. {@code date} is the UTC date of the shower peak or of greatest eclipse.
     *
     * @param key   stable id for translations: a shower id ("perseids") or an eclipse type ("solar_total")
     * @param zhr   meteor showers: peak zenithal hourly rate; 0 for eclipses
     * @param moonLit meteor showers: % of the Moon lit on the night of the peak; 0 for eclipses
     */
    public record Event(Kind kind, String key, String name, LocalDate date, String detail, int zhr, int moonLit) {
        public long daysFrom(LocalDate today) {
            return ChronoUnit.DAYS.between(today, date);
        }
    }

    private record Shower(String id, String name, int month, int day, int zhr) {}

    private static final List<Shower> SHOWERS = List.of(
            new Shower("quadrantids", "Quadrantids", 1, 3, 110),
            new Shower("lyrids", "Lyrids", 4, 22, 18),
            new Shower("eta_aquariids", "Eta Aquariids", 5, 6, 50),
            new Shower("delta_aquariids", "Southern Delta Aquariids", 7, 30, 25),
            new Shower("perseids", "Perseids", 8, 12, 100),
            new Shower("draconids", "Draconids", 10, 8, 10),
            new Shower("orionids", "Orionids", 10, 21, 20),
            new Shower("s_taurids", "Southern Taurids", 11, 5, 5),
            new Shower("n_taurids", "Northern Taurids", 11, 12, 5),
            new Shower("leonids", "Leonids", 11, 17, 15),
            new Shower("geminids", "Geminids", 12, 14, 150),
            new Shower("ursids", "Ursids", 12, 22, 10));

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
                    "up to ~" + s.zhr() + "/hr · Moon " + lit + "% lit (" + sky + ")", s.zhr(), lit));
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
