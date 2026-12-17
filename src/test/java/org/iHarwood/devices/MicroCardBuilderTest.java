package org.iHarwood.devices;

import org.iHarwood.AstronomicalSnapshot;
import org.iHarwood.devices.MicroCardBuilder.Sources;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import org.iHarwood.feeds.AsteroidsReport;
import org.iHarwood.feeds.CometsReport;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MicroCardBuilderTest {

    private final MicroCardBuilder cards = new MicroCardBuilder(java.time.Clock.systemUTC());
    private final JsonMapper json = JsonMapper.shared();

    @Test
    void moonAndTonightLeaveOutSunriseAndSunset() {
        AstronomicalSnapshot snapshot = AstronomicalSnapshot.builder()
                .moonPhaseName("Waxing Crescent")
                .moonIlluminationPercent(38)
                .moonAgeDays(7)
                .daysUntilFullMoon(8)
                .nextFullMoon("2026-12-24T01:34:36Z")
                .nextMoonset("2026-12-16T23:39:00Z")
                .moonDistanceKm(384_000)
                .sunriseTime("07:42")
                .sunsetTime("15:51")
                .build();
        Sources sources = new Sources(snapshot, null, null, null, null, null);
        Instant now = Instant.parse("2026-12-16T19:57:00Z");
        String moon = json.writeValueAsString(cards.build("moon", now, sources));
        String tonight = json.writeValueAsString(cards.build("tonight", now, sources));
        assertFalse(moon.toLowerCase().contains("sunrise"));
        assertFalse(moon.toLowerCase().contains("sunset"));
        assertFalse(tonight.toLowerCase().contains("sunrise"));
        assertFalse(tonight.toLowerCase().contains("sunset"));
        assertTrue(moon.contains("Waxing Crescent"));
        assertTrue(moon.contains("\"illumination\":38"));
        assertTrue(tonight.contains("2026-12-16T23:39:00Z"));
    }

    @Test
    void tidesAreTheGreenwichEquilibriumModel() {
        Map<String, Object> card = cards.build("tides", Instant.parse("2026-12-16T19:57:00Z"),
                new Sources(null, null, null, null, null, null));
        @SuppressWarnings("unchecked")
        Map<String, Object> data = (Map<String, Object>) card.get("data");
        assertEquals("Greenwich, UK time", data.get("place"));
        assertEquals("Equilibrium model", data.get("model"));
        assertTrue(data.get("falling") instanceof Boolean);
        assertTrue(String.valueOf(data.get("nextLow")).endsWith("Z"));
        assertFalse(json.writeValueAsString(card).toLowerCase().contains("sunrise"));
    }

    @Test
    void meteorsAndEventsAreCalculatedWithoutAFeed() {
        Instant now = Instant.parse("2026-12-16T19:57:00Z");
        Sources sources = new Sources(null, null, null, null, null, null);
        Map<String, Object> meteors = cards.build("meteors", now, sources);
        Map<String, Object> events = cards.build("events", now, sources);
        assertEquals(Boolean.TRUE, meteors.get("ready"));
        assertEquals(Boolean.TRUE, events.get("ready"));
        assertEquals("Orbitly", meteors.get("footer"));
    }

    @Test
    void anUnknownCardIsRejected() {
        assertFalse(cards.known("sunrise"));
        assertEquals(null, cards.build("sunrise", Instant.EPOCH, new Sources(null, null, null, null, null, null)));
    }

    @Test
    void theDisplayPoolStaysTheOriginalEightWhileTheDashboardHasOneCardEach() {
        assertEquals(List.of("moon", "tides", "tonight", "aurora", "meteors", "launches", "events", "solar"),
                CardAllocator.POOL);
        assertEquals(17, MicroCardBuilder.DASHBOARD.size());
        assertTrue(cards.known("radiant"));
        assertTrue(cards.known("events"));
        assertFalse(CardAllocator.POOL.contains("radiant"));
        assertFalse(json.writeValueAsString(cards.build("earth", Instant.parse("2026-12-16T19:57:00Z"),
                new Sources(snapshot(), null, null, null, null, null))).toLowerCase().contains("sunrise"));
    }

    @Test
    void eachNewDashboardCardBuildsWithoutANetworkCall() {
        Instant now = Instant.parse("2026-12-16T19:57:00Z");
        Sources bare = new Sources(snapshot(), null, null, null, null, null);
        for (String card : List.of("radiant", "system", "earth", "near", "passes", "deep", "seasons", "sky", "history")) {
            Map<String, Object> body = cards.build(card, now, bare);
            assertEquals(Boolean.TRUE, body.get("ready"), card);
            assertEquals("Orbitly", body.get("footer"), card);
        }
        assertEquals(Boolean.FALSE, cards.build("asteroids", now, bare).get("ready"));
        assertEquals(Boolean.FALSE, cards.build("comets", now, bare).get("ready"));

        AsteroidsReport.Approach approach = new AsteroidsReport.Approach(
                "2024 YR4", "2026-12-22T08:00:00Z", false, 1.2, null, null, 12.4);
        Map<String, Object> rocks = cards.build("asteroids", now, new Sources(null, null, null, null,
                new AsteroidsReport.Page(List.of(approach)), null));
        assertEquals("2024 YR4", ((Map<?, ?>) rocks.get("data")).get("name"));

        CometsReport.Comet comet = new CometsReport.Comet(
                "C/2024 G3 (ATLAS)", 4.0, 2.5, "2026-12-20", "2026-12-20", "2026-12-20", 3.2);
        Map<String, Object> ice = cards.build("comets", now, new Sources(null, null, null, null, null,
                new CometsReport.Page(List.of(comet))));
        assertEquals(Boolean.TRUE, ice.get("ready"));
        assertEquals(17, cards.buildAll().size());
    }

    private static AstronomicalSnapshot snapshot() {
        return AstronomicalSnapshot.builder()
                .moonPhaseName("Waxing Crescent")
                .moonIlluminationPercent(38)
                .moonDistanceKm(384_000)
                .sunDistanceAu(0.98)
                .marsHelioDistanceAu(1.5)
                .jupiterHelioDistanceAu(5.2)
                .saturnHelioDistanceAu(9.5)
                .earthSpeedKmPerSec(29.8)
                .earthAxialTiltDegrees(23.4)
                .daysUntilSummerSolstice(180)
                .daysUntilWinterSolstice(10)
                .daysUntilPerihelion(20)
                .daysUntilAphelion(200)
                .totalPeopleInSpace(12)
                .issCrew(7)
                .issAltitudeKm(420)
                .tiangongAltitudeKm(390)
                .hubbleAltitudeKm(530)
                .jamesWebbDistanceKm(1_500_000)
                .voyager1DistanceAu(165)
                .voyager2DistanceAu(137)
                .newHorizonsDistanceAu(62)
                .tidalIndex(0.8)
                .build();
    }
}
