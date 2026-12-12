package org.iHarwood.meteors;

import org.junit.jupiter.api.Test;
import org.springframework.web.bind.annotation.GetMapping;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MeteorShowersControllerTest {

    private static final JsonMapper JSON = JsonMapper.shared();
    private static final LocalDate DAY = LocalDate.of(2026, 12, 12);

    @Test
    void todayIsCachedForHalfAnHourAndNamesTheSources() throws Exception {
        Clock clock = Clock.fixed(Instant.parse("2026-12-12T18:00:00Z"), ZoneOffset.UTC);
        MeteorShowersController controller = new MeteorShowersController(clock, MeteorShowerCalendar::report);

        var response = controller.meteorShowers(null);
        assertEquals(200, response.getStatusCode().value());
        assertEquals("public, max-age=1800", response.getHeaders().getCacheControl());
        assertEquals(List.of("data", "fetchedAt", "stale", "attribution"), List.copyOf(response.getBody().keySet()));
        assertEquals(false, response.getBody().get("stale"));
        assertEquals("2026-12-12T18:00:00Z", response.getBody().get("fetchedAt"));
        assertEquals(MeteorShowersController.ATTRIBUTION, response.getBody().get("attribution"));
        assertEquals("/api/meteor-showers",
                MeteorShowersController.class.getMethod("meteorShowers", LocalDate.class)
                        .getAnnotation(GetMapping.class).value()[0]);

        String json = JSON.writeValueAsString(response.getBody());
        assertTrue(json.contains("\"highlightId\":\"geminids\""), json);
        assertTrue(json.contains("\"status\":\"peaking_soon\""), json);
        assertTrue(json.contains("\"parentBody\":\"3200 Phaethon\""), json);
        assertTrue(json.contains("\"name\":\"Pollux\""), json);
        assertTrue(json.contains("\"daysToPeak\":2"), json);
        assertTrue(json.contains("IMO"), json);
        assertTrue(json.contains("Orbitly"), json);
        assertFalse(json.toLowerCase().contains("real-time"), json);
        assertFalse(json.toLowerCase().contains("\"live\""), json);
    }

    @Test
    void anotherDateIsCachedForADayAndOutOfRangeDatesClamp() throws Exception {
        Clock clock = Clock.fixed(Instant.parse("2026-12-12T18:00:00Z"), ZoneOffset.UTC);
        MeteorShowersController controller = new MeteorShowersController(clock, MeteorShowerCalendar::report);

        var august = controller.meteorShowers(LocalDate.of(2026, 8, 12));
        assertEquals("public, max-age=86400", august.getHeaders().getCacheControl());
        assertTrue(JSON.writeValueAsString(august.getBody()).contains("\"asOf\":\"2026-08-12\""));

        var early = controller.meteorShowers(LocalDate.of(1800, 1, 1));
        assertTrue(JSON.writeValueAsString(early.getBody()).contains("\"asOf\":\"1900-01-01\""));
        var late = controller.meteorShowers(LocalDate.of(2200, 1, 1));
        assertTrue(JSON.writeValueAsString(late.getBody()).contains("\"asOf\":\"2100-12-31\""));
    }

    @Test
    void aFailedRebuildReturnsThePreviousReportAsStale() {
        MutableClock clock = new MutableClock(Instant.parse("2026-12-12T18:00:00Z"));
        AtomicInteger calls = new AtomicInteger();
        MeteorShowerCache cache = new MeteorShowerCache(day -> {
            if (calls.incrementAndGet() > 1) throw new IllegalStateException("calculation failed");
            return MeteorShowerCalendar.report(day);
        }, clock, Duration.ofMinutes(30));

        MeteorShowerCache.Result first = cache.load(DAY);
        assertFalse(first.stale());
        assertEquals(1, calls.get());
        assertEquals("geminids", first.report().highlightId());

        clock.plus(Duration.ofMinutes(10));
        MeteorShowerCache.Result cached = cache.load(DAY);
        assertFalse(cached.stale());
        assertEquals(1, calls.get());

        clock.plus(Duration.ofMinutes(21));
        MeteorShowerCache.Result stale = cache.load(DAY);
        assertTrue(stale.stale());
        assertEquals(first.report(), stale.report());
        assertEquals(2, calls.get());

        assertNull(cache.load(DAY.plusDays(40)));
    }

    @Test
    void theEndpointAnswers503WhenNothingHasSucceeded() {
        Clock clock = Clock.fixed(Instant.parse("2026-12-12T18:00:00Z"), ZoneOffset.UTC);
        MeteorShowersController controller = new MeteorShowersController(clock, day -> {
            throw new IllegalStateException("down");
        });
        var response = controller.meteorShowers(DAY);
        assertEquals(503, response.getStatusCode().value());
        assertEquals("no-store", response.getHeaders().getCacheControl());
        assertNull(response.getBody());
    }

    @Test
    void aFailedRebuildIsServedStaleForAMinute() {
        MutableClock clock = new MutableClock(Instant.parse("2026-12-12T18:00:00Z"));
        AtomicInteger calls = new AtomicInteger();
        MeteorShowersController controller = new MeteorShowersController(clock, day -> {
            if (calls.incrementAndGet() > 1) throw new IllegalStateException("down");
            return MeteorShowerCalendar.report(day);
        });

        assertEquals(200, controller.meteorShowers(DAY).getStatusCode().value());
        clock.plus(Duration.ofMinutes(31));
        var again = controller.meteorShowers(DAY);
        assertEquals(200, again.getStatusCode().value());
        assertEquals(true, again.getBody().get("stale"));
        assertEquals("public, max-age=60", again.getHeaders().getCacheControl());
        assertEquals("geminids", ((MeteorShowerCalendar.Report) again.getBody().get("data")).highlightId());
    }

    private static final class MutableClock extends Clock {
        private Instant now;

        private MutableClock(Instant now) {
            this.now = now;
        }

        private void plus(Duration duration) {
            now = now.plus(duration);
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    }
}
