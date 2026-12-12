package org.iHarwood.feeds;

import com.sun.net.httpserver.HttpServer;
import org.iHarwood.config.AppProperties;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.io.InputStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LaunchesFeedTest {

    private static final Instant NOW = Instant.parse("2026-12-12T12:00:00Z");
    private static final JsonMapper JSON = JsonMapper.shared();

    @Test
    void normalModeJsonMapsCrewStreamsPrecisionAndDropsImages() throws Exception {
        LaunchesReport.Page page = LaunchesFeed.parse(fixture("ll2-upcoming.json"), NOW);

        assertEquals(10, page.launches().size());
        assertEquals("starlink", page.launches().get(0).id());
        assertEquals("sparse", page.launches().get(9).id());
        assertEquals("crew12", page.nextCrewed().id());

        LaunchesReport.Launch starlink = find(page, "starlink");
        assertEquals("Falcon 9 Block 5 | Starlink Group 6-99", starlink.name());
        assertEquals("2026-12-14T18:32:00Z", starlink.net());
        assertEquals("SEC", starlink.netPrecision());
        assertEquals("Go", starlink.status().abbrev());
        assertEquals("Go for Launch", starlink.status().name());
        assertEquals("SpaceX", starlink.provider());
        assertEquals("Falcon 9 Block 5", starlink.rocket());
        assertEquals("Space Launch Complex 40", starlink.padName());
        assertEquals("Cape Canaveral SFS, FL, USA", starlink.padLocation());
        assertEquals("Starlink Group 6-99", starlink.missionName());
        assertEquals("Communications", starlink.missionType());
        assertEquals("https://www.youtube.com/watch?v=official", starlink.streamUrl());
        assertFalse(starlink.crewed());

        LaunchesReport.Launch crew = find(page, "crew12");
        assertTrue(crew.crewed());
        assertEquals("MIN", crew.netPrecision());
        assertEquals("TBC", crew.status().abbrev());
        assertEquals("https://www.youtube.com/watch?v=crew12", crew.streamUrl());
        assertEquals("Human Exploration", crew.missionType());

        assertTrue(find(page, "tourism").crewed());
        assertEquals("HR", find(page, "tourism").netPrecision());

        LaunchesReport.Launch shenzhou = find(page, "shenzhou");
        assertTrue(shenzhou.crewed());
        assertEquals("DAY", shenzhou.netPrecision());
        assertNull(shenzhou.streamUrl());

        LaunchesReport.Launch cargo = find(page, "cargo");
        assertFalse(cargo.crewed());
        assertEquals("MONTH", cargo.netPrecision());
        assertEquals("Resupply", cargo.missionType());

        assertEquals("QUARTER", find(page, "quarter").netPrecision());
        assertEquals("YEAR", find(page, "year").netPrecision());
        assertNull(find(page, "year").missionName());
        assertEquals("TBD", find(page, "decade").netPrecision());
        assertTrue(find(page, "decade").crewed());
        assertEquals("Hold", find(page, "decade").status().abbrev());

        LaunchesReport.Launch artemis = find(page, "artemis");
        assertEquals("TBD", artemis.netPrecision());
        assertTrue(artemis.crewed());
        assertNull(artemis.missionName());
        assertNull(artemis.missionType());
        assertNull(artemis.streamUrl());

        LaunchesReport.Launch sparse = find(page, "sparse");
        assertNull(sparse.net());
        assertEquals("TBD", sparse.netPrecision());
        assertEquals("Hold", sparse.status().abbrev());
        assertNull(sparse.provider());
        assertNull(sparse.rocket());
        assertNull(sparse.padName());
        assertNull(sparse.padLocation());
        assertNull(sparse.missionName());
        assertNull(sparse.streamUrl());
        assertFalse(sparse.crewed());

        assertEquals("tourism", LaunchesFeed.parse(fixture("ll2-upcoming.json"),
                Instant.parse("2026-12-19T00:00:00Z")).nextCrewed().id());
        assertNull(LaunchesFeed.parse(fixture("ll2-upcoming.json"),
                Instant.parse("2032-01-01T00:00:00Z")).nextCrewed());

        String json = JSON.writeValueAsString(page);
        assertFalse(json.contains("digitaloceanspaces"), json);
        assertFalse(json.contains("feature_image"), json);
        assertFalse(json.contains("map_image"), json);
        assertFalse(json.contains("\"image\""), json);
        assertFalse(json.contains("infographic"), json);
    }

    @Test
    void aCrewListMarksTheFlightCrewedEvenWhenTheMissionTypeIsUncrewed() {
        String json = """
                {"results":[{
                  "id":"demo","name":"Demo flight","net":"2026-12-20T15:00:00Z",
                  "net_precision":{"abbrev":"SEC","name":"Second"},
                  "status":{"abbrev":"Go","name":"Go for Launch"},
                  "mission":{"name":"Demo","type":"Communications"},
                  "crew":[{"astronaut":{"name":"Ada"}}]
                }]}
                """;
        LaunchesReport.Page page = LaunchesFeed.parse(json, NOW);
        assertTrue(page.launches().get(0).crewed());
        assertEquals("demo", page.nextCrewed().id());
    }

    @Test
    void aMissingResultsPayloadIsNotCachedAsAnEmptyList() {
        assertThrows(IllegalStateException.class,
                () -> LaunchesFeed.parse("{\"detail\":\"nope\"}", NOW));
    }

    @Test
    void retryDelayReadsTheHeaderTheBodyAndFallsBackForAnHour() {
        assertEquals(Duration.ofSeconds(263), LaunchesFeed.retryDelay("263",
                "Request was throttled. Expected available in 999 seconds.", NOW));
        assertEquals(Duration.ofSeconds(263), LaunchesFeed.retryDelay(null,
                "Request was throttled. Expected available in 263 seconds.", NOW));
        assertEquals(Duration.ofSeconds(263), LaunchesFeed.retryDelay("  ",
                "{\"detail\":\"Request was throttled. Expected available in 263 seconds.\"}", NOW));
        assertEquals(Duration.ofHours(12), LaunchesFeed.retryDelay(
                "Sun, 13 Dec 2026 00:00:00 GMT", "Expected available in 5 seconds.", NOW));
        assertEquals(Duration.ofHours(1), LaunchesFeed.retryDelay("soon", "try again later", NOW));
        assertEquals(Duration.ofMinutes(30), new AppProperties().getFeeds().getLaunchesTtl());
        assertEquals(Duration.ofHours(6), new AppProperties().getFeeds().getLaunchesStale());
    }

    @Test
    void http429KeepsTheRetryHeaderAndBody() throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/ok", exchange -> {
            byte[] body = "{\"results\":[]}".getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.createContext("/throttle", exchange -> {
            byte[] body = "Request was throttled. Expected available in 263 seconds."
                    .getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Retry-After", "263");
            exchange.sendResponseHeaders(429, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.start();
        try {
            FeedHttp http = new FeedHttp(HttpClient.newHttpClient(), Duration.ofSeconds(5), 64 * 1024);
            int port = server.getAddress().getPort();
            assertEquals("{\"results\":[]}", http.get(URI.create("http://127.0.0.1:" + port + "/ok")));

            FeedHttp.UpstreamException failed = assertThrows(FeedHttp.UpstreamException.class,
                    () -> http.get(URI.create("http://127.0.0.1:" + port + "/throttle")));
            assertEquals(429, failed.status());
            assertEquals("263", failed.retryAfter());
            assertTrue(failed.body().contains("Expected available in 263 seconds"), failed.body());
            assertTrue(failed.getMessage().contains("HTTP 429"), failed.getMessage());
        } finally {
            server.stop(0);
        }
    }

    @Test
    void aThrottleHeaderHoldsUpstreamUntilThatCooldownAndThenServesFresh() throws Exception {
        AtomicInteger calls = new AtomicInteger();
        FeedHttp http = scripted(uri -> {
            assertEquals(LaunchesFeed.UPCOMING, uri);
            if (calls.incrementAndGet() == 2) {
                throw new FeedHttp.UpstreamException(429, uri, "263",
                        "{\"detail\":\"Request was throttled. Expected available in 999 seconds.\"}");
            }
            return fixture("ll2-upcoming.json");
        });
        FeedCacheTest.ManualClock clock = new FeedCacheTest.ManualClock(NOW);
        LaunchesFeed feed = new LaunchesFeed(http, command -> command.run(), new AppProperties().getFeeds(), clock);

        FeedCache.Snapshot<LaunchesReport.Page> fresh = feed.upcoming().orElseThrow();
        assertFalse(fresh.stale());
        assertEquals("crew12", fresh.value().nextCrewed().id());
        assertEquals(1, calls.get());

        clock.plus(Duration.ofMinutes(31));
        FeedCache.Snapshot<LaunchesReport.Page> stale = feed.upcoming().orElseThrow();
        assertTrue(stale.stale());
        assertEquals("starlink", stale.value().launches().get(0).id());
        assertEquals(2, calls.get());

        clock.plus(Duration.ofSeconds(200));
        assertTrue(feed.upcoming().orElseThrow().stale());
        assertEquals(2, calls.get());

        clock.plus(Duration.ofSeconds(63));
        FeedCache.Snapshot<LaunchesReport.Page> again = feed.upcoming().orElseThrow();
        assertFalse(again.stale());
        assertEquals(3, calls.get());
    }

    @Test
    void aThrottleBodyHoldsLongerThanTheDefaultFailureCooldown() throws Exception {
        AtomicInteger calls = new AtomicInteger();
        FeedHttp http = scripted(uri -> {
            if (calls.incrementAndGet() == 2) {
                throw new FeedHttp.UpstreamException(429, uri, null,
                        "Request was throttled. Expected available in 263 seconds.");
            }
            return fixture("ll2-upcoming.json");
        });
        FeedCacheTest.ManualClock clock = new FeedCacheTest.ManualClock(NOW);
        LaunchesFeed feed = new LaunchesFeed(http, command -> command.run(), new AppProperties().getFeeds(), clock);

        feed.upcoming().orElseThrow();
        clock.plus(Duration.ofMinutes(31));
        assertTrue(feed.upcoming().orElseThrow().stale());
        assertEquals(2, calls.get());

        clock.plus(Duration.ofSeconds(40));
        assertTrue(feed.upcoming().orElseThrow().stale());
        assertEquals(2, calls.get());

        clock.plus(Duration.ofSeconds(223));
        assertFalse(feed.upcoming().orElseThrow().stale());
        assertEquals(3, calls.get());
    }

    @Test
    void anUnreadableThrottleWaitsAnHourInsteadOfRetrying() throws Exception {
        AtomicInteger calls = new AtomicInteger();
        FeedHttp http = scripted(uri -> {
            if (calls.incrementAndGet() == 2) {
                throw new FeedHttp.UpstreamException(429, uri, "soon", "try again later");
            }
            return fixture("ll2-upcoming.json");
        });
        FeedCacheTest.ManualClock clock = new FeedCacheTest.ManualClock(NOW);
        LaunchesFeed feed = new LaunchesFeed(http, command -> command.run(), new AppProperties().getFeeds(), clock);

        feed.upcoming().orElseThrow();
        clock.plus(Duration.ofMinutes(31));
        feed.upcoming().orElseThrow();
        assertEquals(2, calls.get());

        clock.plus(Duration.ofMinutes(59));
        assertTrue(feed.upcoming().orElseThrow().stale());
        assertEquals(2, calls.get());

        clock.plus(Duration.ofMinutes(2));
        assertFalse(feed.upcoming().orElseThrow().stale());
        assertEquals(3, calls.get());
    }

    @Test
    void aFailedRefreshServesThePreviousListUntilTheStaleWindowEnds() throws Exception {
        AtomicInteger calls = new AtomicInteger();
        FeedHttp http = scripted(uri -> {
            if (calls.incrementAndGet() > 1) {
                throw new IOException("launch library down");
            }
            return fixture("ll2-upcoming.json");
        });
        FeedCacheTest.ManualClock clock = new FeedCacheTest.ManualClock(NOW);
        LaunchesFeed feed = new LaunchesFeed(http, command -> command.run(), new AppProperties().getFeeds(), clock);

        assertEquals("SEC", feed.upcoming().orElseThrow().value().launches().get(0).netPrecision());

        clock.plus(Duration.ofMinutes(31));
        FeedCache.Snapshot<LaunchesReport.Page> stale = feed.upcoming().orElseThrow();
        assertTrue(stale.stale());
        assertEquals("https://www.youtube.com/watch?v=official", stale.value().launches().get(0).streamUrl());

        clock.plus(Duration.ofHours(6));
        assertTrue(feed.upcoming().isEmpty());
    }

    @Test
    void theFirstThrottleWithNothingCachedDoesNotHammer() throws Exception {
        AtomicInteger calls = new AtomicInteger();
        FeedHttp http = scripted(uri -> {
            calls.incrementAndGet();
            throw new FeedHttp.UpstreamException(429, uri, "120",
                    "Request was throttled. Expected available in 120 seconds.");
        });
        FeedCacheTest.ManualClock clock = new FeedCacheTest.ManualClock(NOW);
        LaunchesFeed feed = new LaunchesFeed(http, command -> command.run(), new AppProperties().getFeeds(), clock);

        assertTrue(feed.upcoming().isEmpty());
        clock.plus(Duration.ofSeconds(60));
        assertTrue(feed.upcoming().isEmpty());
        assertEquals(1, calls.get());

        clock.plus(Duration.ofSeconds(60));
        assertTrue(feed.upcoming().isEmpty());
        assertEquals(2, calls.get());
    }

    private static LaunchesReport.Launch find(LaunchesReport.Page page, String id) {
        return page.launches().stream().filter(launch -> id.equals(launch.id())).findFirst().orElseThrow();
    }

    private static FeedHttp scripted(IOExceptionFunction loader) {
        return new FeedHttp(HttpClient.newHttpClient(), Duration.ofSeconds(5), 1024) {
            @Override
            public String get(URI uri) throws IOException {
                return loader.apply(uri);
            }
        };
    }

    private static String fixture(String name) throws IOException {
        try (InputStream in = LaunchesFeedTest.class.getResourceAsStream("/feeds/" + name)) {
            if (in == null) {
                throw new IOException("missing fixture " + name);
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    @FunctionalInterface
    private interface IOExceptionFunction {
        String apply(URI uri) throws IOException;
    }
}
