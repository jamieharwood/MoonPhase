package org.iHarwood.MoonPhaseModule;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.ZonedDateTime;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Moonrise / moonset against reference times from the PyEphem library (the same cases the
 * Orbitly Android app is tested with); a few minutes are allowed for the low-precision model.
 */
class MoonRiseSetTest {

    private static void check(String from, double lat, double lon, String rise, String set) {
        MoonRiseSet.Events e = MoonRiseSet.next(ZonedDateTime.parse(from), lat, lon);
        assertNotNull(e.rise(), "no moonrise after " + from);
        assertNotNull(e.set(), "no moonset after " + from);
        long riseErr = Math.abs(Duration.between(ZonedDateTime.parse(rise), e.rise()).toMinutes());
        long setErr = Math.abs(Duration.between(ZonedDateTime.parse(set), e.set()).toMinutes());
        assertTrue(riseErr <= 6, "rise " + e.rise() + " vs " + rise);
        assertTrue(setErr <= 6, "set " + e.set() + " vs " + set);
    }

    @Test
    void greenwich() {
        check("2026-11-21T09:30:00Z", 51.4769, 0.0, "2026-11-21T14:03:00Z", "2026-11-22T04:42:00Z");
    }

    @Test
    void newYork() {
        check("2025-06-10T12:00:00Z", 40.7, -74.0, "2025-06-11T00:26:00Z", "2025-06-11T09:07:00Z");
    }

    @Test
    void sydney() {
        check("2024-04-23T00:00:00Z", -33.87, 151.2, "2024-04-23T06:53:00Z", "2024-04-23T20:22:00Z");
    }
}
