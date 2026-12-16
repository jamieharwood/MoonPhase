package org.iHarwood.devices;

import org.iHarwood.AstronomicalSnapshot;
import org.iHarwood.devices.MicroCardBuilder.Sources;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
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
        Sources sources = new Sources(snapshot, null, null, null);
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
                new Sources(null, null, null, null));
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
        Sources sources = new Sources(null, null, null, null);
        Map<String, Object> meteors = cards.build("meteors", now, sources);
        Map<String, Object> events = cards.build("events", now, sources);
        assertEquals(Boolean.TRUE, meteors.get("ready"));
        assertEquals(Boolean.TRUE, events.get("ready"));
        assertEquals("Orbitly", meteors.get("footer"));
    }

    @Test
    void anUnknownCardIsRejected() {
        assertFalse(cards.known("sunrise"));
        assertEquals(null, cards.build("sunrise", Instant.EPOCH, new Sources(null, null, null, null)));
    }
}
