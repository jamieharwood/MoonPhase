package org.iHarwood.MoonPhaseModule;

import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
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
    }
}
