package org.iHarwood.meteors;

import org.iHarwood.MoonPhaseModule.SkyEvents;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MeteorShowerCalendarTest {

    @Test
    void moonRatingBands() {
        assertEquals("excellent", MeteorShowerCalendar.moonRating(0));
        assertEquals("excellent", MeteorShowerCalendar.moonRating(20));
        assertEquals("good", MeteorShowerCalendar.moonRating(21));
        assertEquals("good", MeteorShowerCalendar.moonRating(45));
        assertEquals("fair", MeteorShowerCalendar.moonRating(46));
        assertEquals("fair", MeteorShowerCalendar.moonRating(70));
        assertEquals("poor", MeteorShowerCalendar.moonRating(71));
        assertEquals("poor", MeteorShowerCalendar.moonRating(100));
        assertEquals("excellent", MeteorShowerCalendar.moonRating(-4));
        assertEquals("poor", MeteorShowerCalendar.moonRating(140));
    }

    @Test
    void geminidsArePeakingSoonOn12December() {
        MeteorShowerCalendar.Shower geminids = shower(LocalDate.of(2026, 12, 12), "geminids");
        MeteorShowerCalendar.Report report = MeteorShowerCalendar.report(LocalDate.of(2026, 12, 12));

        assertEquals("geminids", report.highlightId());
        assertEquals("peaking_soon", geminids.status());
        assertEquals("2026-12-04", geminids.activeStart());
        assertEquals("2026-12-17", geminids.activeEnd());
        assertEquals("2026-12-14", geminids.peakDate());
        assertEquals(2, geminids.daysToPeak());
        assertEquals(0, geminids.daysUntilActive());
        assertEquals(5, geminids.daysRemaining());
        assertEquals(150, geminids.zhr());
        assertEquals(35, geminids.velocityKmS());
        assertEquals("3200 Phaethon", geminids.parentBody());
        assertEquals("gemini", geminids.constellation());
        assertEquals(112, geminids.radiantRaDeg());
        assertEquals(33, geminids.radiantDecDeg());
        assertEquals(List.of("Pollux", "Castor", "Betelgeuse", "Rigel", "Alnilam", "Procyon", "Capella"),
                geminids.guideStars().stream().map(MeteorShowerCalendar.GuideStar::name).toList());
        assertMoonFollowsOrbitly(geminids, LocalDate.of(2026, 12, 12));
    }

    @Test
    void statusStepsThroughTheGeminidPeak() {
        assertEquals("active", shower(LocalDate.of(2026, 12, 10), "geminids").status());
        assertEquals(4, shower(LocalDate.of(2026, 12, 10), "geminids").daysToPeak());
        assertEquals("peaking_soon", shower(LocalDate.of(2026, 12, 11), "geminids").status());
        assertEquals(3, shower(LocalDate.of(2026, 12, 11), "geminids").daysToPeak());
        assertEquals("peaking", shower(LocalDate.of(2026, 12, 14), "geminids").status());
        assertEquals(0, shower(LocalDate.of(2026, 12, 14), "geminids").daysToPeak());
        MeteorShowerCalendar.Shower after = shower(LocalDate.of(2026, 12, 15), "geminids");
        assertEquals("active", after.status());
        assertEquals(-1, after.daysToPeak());
        assertEquals(2, after.daysRemaining());
    }

    @Test
    void quadrantidsCrossTheYearAndCountDown() {
        MeteorShowerCalendar.Shower coming = shower(LocalDate.of(2026, 12, 12), "quadrantids");
        assertEquals("upcoming", coming.status());
        assertEquals("2026-12-28", coming.activeStart());
        assertEquals("2027-01-12", coming.activeEnd());
        assertEquals("2027-01-03", coming.peakDate());
        assertEquals(16, coming.daysUntilActive());
        assertEquals(22, coming.daysToPeak());
        assertEquals(0, coming.daysRemaining());

        MeteorShowerCalendar.Shower peak = shower(LocalDate.of(2026, 1, 3), "quadrantids");
        assertEquals("peaking", peak.status());
        assertEquals("2025-12-28", peak.activeStart());
        assertEquals("2026-01-12", peak.activeEnd());
        assertEquals(0, peak.daysToPeak());
        assertEquals("2003 EH1", peak.parentBody());

        MeteorShowerCalendar.Shower late = shower(LocalDate.of(2026, 1, 10), "quadrantids");
        assertEquals("active", late.status());
        assertEquals(-7, late.daysToPeak());
        assertEquals(2, late.daysRemaining());
        assertEquals("quadrantids", MeteorShowerCalendar.report(LocalDate.of(2026, 1, 3)).highlightId());
    }

    @Test
    void activeShowerStillApproachingItsPeakOutranksOneAlreadyPast() {
        LocalDate day = LocalDate.of(2026, 8, 1);
        MeteorShowerCalendar.Shower perseids = shower(day, "perseids");
        MeteorShowerCalendar.Shower delta = shower(day, "delta_aquariids");
        assertEquals("active", perseids.status());
        assertEquals(11, perseids.daysToPeak());
        assertEquals("109P/Swift-Tuttle", perseids.parentBody());
        assertEquals("active", delta.status());
        assertTrue(delta.daysToPeak() < 0, "delta aquariids have peaked by 1 August");
        assertEquals("perseids", MeteorShowerCalendar.report(day).highlightId());
    }

    @Test
    void peakNightOutranksAnotherShowerThatIsOnlyActive() {
        assertEquals("draconids", MeteorShowerCalendar.report(LocalDate.of(2026, 10, 8)).highlightId());
        assertEquals("peaking", shower(LocalDate.of(2026, 10, 8), "draconids").status());
        assertEquals("21P/Giacobini-Zinner", shower(LocalDate.of(2026, 10, 8), "draconids").parentBody());
    }

    @Test
    void ursidsTakeOverWhenTheirWindowOpens() {
        LocalDate handoff = LocalDate.of(2026, 12, 17);
        MeteorShowerCalendar.Shower ursids = shower(handoff, "ursids");
        MeteorShowerCalendar.Shower geminids = shower(handoff, "geminids");
        assertEquals("active", ursids.status());
        assertEquals(5, ursids.daysToPeak());
        assertEquals(0, ursids.daysUntilActive());
        assertEquals("active", geminids.status());
        assertTrue(geminids.daysToPeak() < 0);
        assertEquals("ursids", MeteorShowerCalendar.report(handoff).highlightId());

        MeteorShowerCalendar.Shower soon = shower(LocalDate.of(2026, 12, 20), "ursids");
        assertEquals("peaking_soon", soon.status());
        assertEquals(2, soon.daysToPeak());
        assertEquals("8P/Tuttle", soon.parentBody());
        assertEquals("ursids", MeteorShowerCalendar.report(LocalDate.of(2026, 12, 20)).highlightId());
    }

    @Test
    void upcomingCountdownBeforeTheWindow() {
        MeteorShowerCalendar.Shower lyrids = shower(LocalDate.of(2026, 4, 1), "lyrids");
        assertEquals("upcoming", lyrids.status());
        assertEquals(13, lyrids.daysUntilActive());
        assertEquals(21, lyrids.daysToPeak());
        assertEquals("C/1861 G1 (Thatcher)", lyrids.parentBody());
        assertEquals("lyrids", MeteorShowerCalendar.report(LocalDate.of(2026, 4, 1)).highlightId());
    }

    @Test
    void everyWindowContainsItsPeakAndTheListIsSoonestFirst() {
        MeteorShowerCalendar.Report report = MeteorShowerCalendar.report(LocalDate.of(2026, 6, 1));
        assertEquals(12, report.showers().size());
        LocalDate previous = null;
        for (MeteorShowerCalendar.Shower shower : report.showers()) {
            LocalDate start = LocalDate.parse(shower.activeStart());
            LocalDate peak = LocalDate.parse(shower.peakDate());
            LocalDate end = LocalDate.parse(shower.activeEnd());
            assertFalse(peak.isBefore(start), shower.id());
            assertFalse(peak.isAfter(end), shower.id());
            assertFalse(shower.guideStars().isEmpty(), shower.id());
            assertFalse(shower.parentBody().isBlank(), shower.id());
            assertTrue(shower.velocityKmS() > 0, shower.id());
            if (previous != null) assertFalse(peak.isBefore(previous), shower.id());
            previous = peak;
            assertMoonFollowsOrbitly(shower, LocalDate.of(2026, 6, 1));
        }
    }

    @Test
    void peaksRatesAndRadiantsMatchTheSkyCalendar() {
        LocalDate from = LocalDate.of(2026, 1, 1);
        Map<String, SkyEvents.Event> calendar = SkyEvents.meteorShowers(from).stream()
                .collect(Collectors.toMap(SkyEvents.Event::key, event -> event));
        for (MeteorShowerCalendar.Shower shower : MeteorShowerCalendar.report(from).showers()) {
            SkyEvents.Event event = calendar.get(shower.id());
            assertEquals(event.date(), LocalDate.parse(shower.peakDate()), shower.id());
            assertEquals(event.zhr(), shower.zhr(), shower.id());
            assertEquals(event.name(), shower.name(), shower.id());
            assertEquals(event.radiantConstellation(), shower.constellation(), shower.id());
            assertEquals(event.bestViewingHint(), shower.viewingHint(), shower.id());
            assertEquals(event.radiantDecDeg(), shower.radiantDecDeg(), 0.0001, shower.id());
            assertEquals(event.radiantRaHours(), shower.radiantRaHours(), 0.0001, shower.id());
        }
    }

    @Test
    void datesOutsideTheSupportedRangeAreClamped() {
        assertEquals("1900-01-01", MeteorShowerCalendar.report(LocalDate.of(1800, 6, 1)).asOf());
        assertEquals("2100-12-31", MeteorShowerCalendar.report(LocalDate.of(2200, 6, 1)).asOf());
    }

    private static MeteorShowerCalendar.Shower shower(LocalDate day, String id) {
        return MeteorShowerCalendar.report(day).showers().stream()
                .filter(shower -> shower.id().equals(id))
                .findFirst()
                .orElseThrow();
    }

    private static void assertMoonFollowsOrbitly(MeteorShowerCalendar.Shower shower, LocalDate today) {
        int todayLit = MeteorShowerCalendar.moonIllumination(today);
        int peakLit = MeteorShowerCalendar.moonIllumination(LocalDate.parse(shower.peakDate()));
        assertEquals(todayLit, shower.moonIlluminationPercent());
        assertEquals(MeteorShowerCalendar.moonRating(todayLit), shower.moonRating());
        assertEquals(peakLit, shower.peakMoonIlluminationPercent());
        assertEquals(MeteorShowerCalendar.moonRating(peakLit), shower.peakMoonRating());
    }
}
