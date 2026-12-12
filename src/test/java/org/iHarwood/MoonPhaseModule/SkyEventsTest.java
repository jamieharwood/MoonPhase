package org.iHarwood.MoonPhaseModule;

import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The same checks as the Orbitly Android app's SkyEventsTest. */
class SkyEventsTest {

    @Test
    void eclipsesFallOnTheRightMoonPhase() {
        // Solar eclipses happen at new moon and lunar ones at full moon, so the Moon's illumination
        // on each date is a check on the eclipse table.
        for (SkyEvents.Event e : SkyEvents.ECLIPSES) {
            int lit = MoonPhase.at(ZonedDateTime.of(e.date(), LocalTime.NOON, ZoneOffset.UTC)).getIlluminationPercent();
            if (e.kind() == SkyEvents.Kind.SOLAR_ECLIPSE) assertTrue(lit <= 6, e + " lit " + lit);
            else assertTrue(lit >= 94, e + " lit " + lit);
        }
    }

    @Test
    void upcomingIsSortedAndMixesKinds() {
        LocalDate today = LocalDate.of(2026, 8, 1);
        List<SkyEvents.Event> list = SkyEvents.upcoming(today, 6);
        assertEquals(6, list.size());
        assertEquals(list.stream().sorted(Comparator.comparing(SkyEvents.Event::date)).toList(), list);
        assertTrue(list.stream().noneMatch(e -> e.date().isBefore(today)));
        assertEquals("Total solar eclipse",
                list.stream().filter(e -> e.kind() == SkyEvents.Kind.SOLAR_ECLIPSE).findFirst().orElseThrow().name());
        assertEquals(LocalDate.of(2026, 8, 12),
                list.stream().filter(e -> e.name().equals("Perseids")).findFirst().orElseThrow().date());
    }

    @Test
    void showerRollsToNextYear() {
        SkyEvents.Event geminids = SkyEvents.meteorShowers(LocalDate.of(2026, 12, 15)).stream()
                .filter(e -> e.name().equals("Geminids")).findFirst().orElseThrow();
        assertEquals(LocalDate.of(2027, 12, 14), geminids.date());
    }

    @Test
    void viewHasTheApiFields() {
        LocalDate today = LocalDate.of(2026, 8, 1);
        Map<String, Object> perseids = SkyEvents.view(SkyEvents.meteorShowers(today).stream()
                .filter(e -> e.key().equals("perseids")).findFirst().orElseThrow(), today);
        assertEquals("meteor_shower", perseids.get("kind"));
        assertEquals("2026-08-12", perseids.get("date"));
        assertEquals(11L, perseids.get("daysFromToday"));
        assertEquals(100, perseids.get("zhr"));
        Map<String, Object> eclipse = SkyEvents.view(SkyEvents.ECLIPSES.get(0), today);
        assertEquals("solar_annular", eclipse.get("key"));
        assertTrue(!eclipse.containsKey("zhr"));
        assertFalse(eclipse.containsKey("radiantRaHours"));
        assertFalse(eclipse.containsKey("radiantDecDeg"));
        assertFalse(eclipse.containsKey("radiantConstellation"));
        assertFalse(eclipse.containsKey("bestViewingHint"));
        assertEquals("up to ~100/hr", String.valueOf(perseids.get("detail")).substring(0, "up to ~100/hr".length()));
        assertEquals("gemini", SkyEvents.view(SkyEvents.meteorShowers(LocalDate.of(2026, 12, 1)).stream()
                .filter(e -> e.key().equals("geminids")).findFirst().orElseThrow(), today).get("radiantConstellation"));
    }

    /**
     * Annual peaks already published by the calendar, plus IMO working-list radiants.
     * Quadrantids are 3 January (before the early-January peak) and Geminids are 14 December.
     */
    @Test
    void majorShowersKeepTheirPeaksAndCarryRadiants() {
        Map<String, SkyEvents.Event> byKey = SkyEvents.meteorShowers(LocalDate.of(2026, 1, 1)).stream()
                .collect(Collectors.toMap(SkyEvents.Event::key, e -> e));
        assertEquals(Set.of("quadrantids", "lyrids", "eta_aquariids", "delta_aquariids", "perseids",
                "draconids", "orionids", "s_taurids", "n_taurids", "leonids", "geminids", "ursids"), byKey.keySet());

        assertShower(byKey.get("quadrantids"), LocalDate.of(2026, 1, 3), 110, "bootes", 230, 49, "pre_dawn");
        assertShower(byKey.get("lyrids"), LocalDate.of(2026, 4, 22), 18, "lyra", 271, 34, "after_midnight");
        assertShower(byKey.get("eta_aquariids"), LocalDate.of(2026, 5, 6), 50, "aquarius", 338, -1, "pre_dawn_south");
        assertShower(byKey.get("delta_aquariids"), LocalDate.of(2026, 7, 30), 25, "aquarius", 340, -16, "pre_dawn_south");
        assertShower(byKey.get("perseids"), LocalDate.of(2026, 8, 12), 100, "perseus", 48, 58, "after_midnight");
        assertShower(byKey.get("draconids"), LocalDate.of(2026, 10, 8), 10, "draco", 262, 54, "evening");
        assertShower(byKey.get("orionids"), LocalDate.of(2026, 10, 21), 20, "orion", 95, 16, "after_midnight");
        assertShower(byKey.get("s_taurids"), LocalDate.of(2026, 11, 5), 5, "taurus", 52, 15, "all_night");
        assertShower(byKey.get("n_taurids"), LocalDate.of(2026, 11, 12), 5, "taurus", 58, 22, "all_night");
        assertShower(byKey.get("leonids"), LocalDate.of(2026, 11, 17), 15, "leo", 152, 22, "pre_dawn");
        assertShower(byKey.get("geminids"), LocalDate.of(2026, 12, 14), 150, "gemini", 112, 33, "all_night");
        assertShower(byKey.get("ursids"), LocalDate.of(2026, 12, 22), 10, "ursa_minor", 217, 76, "all_night");
    }

    @Test
    void showerViewAddsRadiantFieldsWithoutChangingTheOldOnes() {
        LocalDate today = LocalDate.of(2026, 12, 12);
        SkyEvents.Event geminids = SkyEvents.meteorShowers(today).stream()
                .filter(e -> e.key().equals("geminids")).findFirst().orElseThrow();
        Map<String, Object> view = SkyEvents.view(geminids, today);
        assertEquals("meteor_shower", view.get("kind"));
        assertEquals("geminids", view.get("key"));
        assertEquals("Geminids", view.get("name"));
        assertEquals("2026-12-14", view.get("date"));
        assertEquals(2L, view.get("daysFromToday"));
        assertEquals(150, view.get("zhr"));
        assertInstanceOf(Integer.class, view.get("moonLitPercent"));
        assertInstanceOf(Integer.class, view.get("zhr"));
        assertEquals("gemini", view.get("radiantConstellation"));
        assertEquals(112.0 / 15.0, (Double) view.get("radiantRaHours"), 5e-5);
        assertEquals(33.0, (Double) view.get("radiantDecDeg"), 0.0);
        assertEquals("all_night", view.get("bestViewingHint"));
        assertTrue((Double) view.get("radiantRaHours") > 0 && (Double) view.get("radiantRaHours") < 24);
    }

    private static void assertShower(SkyEvents.Event e, LocalDate date, int zhr, String constellation,
                                     double raDeg, double decDeg, String hint) {
        assertEquals(date, e.date());
        assertEquals(zhr, e.zhr());
        assertEquals(constellation, e.radiantConstellation());
        assertEquals(Math.round((raDeg / 15.0) * 10000.0) / 10000.0, e.radiantRaHours(), 0.0);
        assertEquals(decDeg, e.radiantDecDeg(), 0.0);
        assertEquals(hint, e.bestViewingHint());
        assertTrue(e.radiantRaHours() > 0 && e.radiantRaHours() < 24);
        assertTrue(e.radiantDecDeg() >= -90 && e.radiantDecDeg() <= 90);
    }
}
