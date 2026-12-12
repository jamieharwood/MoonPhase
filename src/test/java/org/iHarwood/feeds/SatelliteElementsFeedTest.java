package org.iHarwood.feeds;

import org.iHarwood.config.AppProperties;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SatelliteElementsFeedTest {

    private static final Instant NOW = Instant.parse("2026-12-12T06:00:00Z");

    @Test
    void theAllowListRejectsAnythingElseAndDefaultsToTheThreeStations() {
        assertEquals(List.of(25544, 48274, 20580), SatelliteElementsFeed.parseIds(null));
        assertEquals(List.of(25544, 48274, 20580), SatelliteElementsFeed.parseIds("  "));
        assertEquals(List.of(25544, 48274, 20580), SatelliteElementsFeed.parseIds(",,"));
        assertEquals(List.of(25544, 48274), SatelliteElementsFeed.parseIds(" 25544, 48274 "));
        assertEquals(List.of(25544), SatelliteElementsFeed.parseIds("25544,25544"));
        assertEquals(List.of(20580, 25544, 48274), SatelliteElementsFeed.parseIds("20580,25544,48274"));

        assertThrows(IllegalArgumentException.class, () -> SatelliteElementsFeed.parseIds("99999"));
        assertThrows(IllegalArgumentException.class, () -> SatelliteElementsFeed.parseIds("25544,99999"));
        assertThrows(IllegalArgumentException.class, () -> SatelliteElementsFeed.parseIds("nope"));
        assertThrows(IllegalArgumentException.class, () -> SatelliteElementsFeed.parseIds("25544,2e4"));

        assertThrows(IllegalArgumentException.class, () -> SatelliteElementsFeed.celestrakUri(99999));
        assertThrows(IllegalArgumentException.class, () -> SatelliteElementsFeed.tleUri(1));
        assertEquals(URI.create("https://celestrak.org/NORAD/elements/gp.php?CATNR=48274&FORMAT=json"),
                SatelliteElementsFeed.celestrakUri(48274));
        assertEquals(URI.create("https://tle.ivanstanojevic.me/api/tle/25544"),
                SatelliteElementsFeed.tleUri(25544));
        assertEquals(Duration.ofHours(2), new AppProperties().getFeeds().getSatelliteElementsTtl());
        assertEquals(Duration.ofHours(24), new AppProperties().getFeeds().getSatelliteElementsStale());
    }

    @Test
    void ommJsonKeepsTheCelesTrakObjectAndTheTianheName() throws Exception {
        SatelliteElements.Satellite iss = SatelliteElementsFeed.parseOmm(
                SatelliteElementsFeed.Craft.ISS, fixture("omm-iss.json"));
        assertEquals(25544, iss.noradId());
        assertEquals("iss", iss.craft());
        assertEquals("celestrak", iss.source());
        assertEquals("ISS (ZARYA)", iss.name());
        assertEquals("2026-12-12T05:26:46.910976Z", iss.epoch());
        assertNull(iss.line1());
        assertEquals(25544, iss.omm().path("NORAD_CAT_ID").asInt());
        assertEquals(15.49846382, iss.omm().path("MEAN_MOTION").asDouble(), 1e-9);

        SatelliteElements.Satellite tiangong = SatelliteElementsFeed.parseOmm(
                SatelliteElementsFeed.Craft.TIANGONG, fixture("omm-tiangong.json"));
        assertEquals(48274, tiangong.noradId());
        assertTrue(tiangong.name().contains("TIANHE"), tiangong.name());
        assertEquals("tiangong", tiangong.craft());

        assertThrows(IllegalStateException.class, () -> SatelliteElementsFeed.parseOmm(
                SatelliteElementsFeed.Craft.ISS, "[{\"NORAD_CAT_ID\":99999}]"));
        assertThrows(IllegalStateException.class, () -> SatelliteElementsFeed.parseOmm(
                SatelliteElementsFeed.Craft.ISS, "[]"));
    }

    @Test
    void aTwoLineElementSetParsesWhenOmmIsAbsent() throws Exception {
        SatelliteElements.Satellite iss = SatelliteElementsFeed.parseTle(
                SatelliteElementsFeed.Craft.ISS, fixture("tle-iss.json"));
        assertEquals(25544, iss.noradId());
        assertEquals("tle", iss.source());
        assertEquals("iss", iss.craft());
        assertNull(iss.omm());
        assertTrue(iss.line1().startsWith("1 25544"));
        assertTrue(iss.line2().startsWith("2 25544"));
        assertEquals(Instant.parse("2026-12-26T06:04:00Z"), Instant.parse(iss.epoch()).truncatedTo(ChronoUnit.SECONDS));
        assertThrows(IllegalStateException.class, () -> SatelliteElementsFeed.parseTle(
                SatelliteElementsFeed.Craft.HUBBLE, fixture("tle-iss.json")));
    }

    @Test
    void elementsStayFreshForTwoHoursAndStaleForADayWhenTheRefreshFails() throws Exception {
        AtomicBoolean down = new AtomicBoolean();
        AtomicInteger calls = new AtomicInteger();
        FeedHttp http = scripted(uri -> {
            calls.incrementAndGet();
            if (down.get()) {
                throw new IOException("upstream down");
            }
            return ommFor(uri);
        });
        FeedCacheTest.ManualClock clock = new FeedCacheTest.ManualClock(NOW);
        SatelliteElementsFeed feed = new SatelliteElementsFeed(http, command -> command.run(),
                new AppProperties().getFeeds(), clock);

        FeedCache.Snapshot<SatelliteElements> fresh = feed.elements().orElseThrow();
        assertFalse(fresh.stale());
        assertEquals(3, fresh.value().satellites().size());
        assertEquals(3, calls.get());
        assertEquals("celestrak", fresh.value().satellites().get(0).source());

        clock.plus(Duration.ofMinutes(119));
        assertFalse(feed.elements().orElseThrow().stale());
        assertEquals(3, calls.get());

        down.set(true);
        clock.plus(Duration.ofMinutes(2));
        FeedCache.Snapshot<SatelliteElements> stale = feed.elements().orElseThrow();
        assertTrue(stale.stale());
        assertEquals("ISS (ZARYA)", stale.value().satellites().get(0).name());
        assertTrue(calls.get() > 3);

        clock.plus(Duration.ofHours(22));
        assertTrue(feed.elements().isEmpty());
    }

    @Test
    void celestrakIsPreferredAndTheTleApiIsOnlyAFallback() throws Exception {
        List<URI> uris = new ArrayList<>();
        FeedHttp http = scripted(uri -> {
            uris.add(uri);
            if (uri.getHost().contains("celestrak")) {
                throw new IOException("celestrak unreachable");
            }
            return tleFor(uri);
        });
        SatelliteElementsFeed feed = new SatelliteElementsFeed(http, command -> command.run(),
                new AppProperties().getFeeds(), new FeedCacheTest.ManualClock(NOW));

        SatelliteElements elements = feed.elements().orElseThrow().value();
        assertEquals(3, elements.satellites().size());
        assertTrue(elements.satellites().stream().allMatch(satellite -> "tle".equals(satellite.source())));
        assertTrue(elements.satellites().stream().allMatch(satellite -> satellite.omm() == null && satellite.line1() != null));
        assertTrue(uris.stream().allMatch(uri -> uri.getHost().contains("celestrak.org")
                || uri.getHost().contains("tle.ivanstanojevic.me")));
        assertTrue(uris.stream().noneMatch(uri -> uri.toString().contains("99999")));
        assertEquals(List.of(25544, 48274, 20580),
                elements.satellites().stream().map(SatelliteElements.Satellite::noradId).toList());
    }

    @Test
    void aCelesTrakThrottleDoesNotFetchTheOtherStationsFromCelesTrak() throws Exception {
        List<String> hosts = new ArrayList<>();
        FeedHttp http = scripted(uri -> {
            hosts.add(uri.getHost());
            if (uri.getHost().contains("celestrak")) {
                throw new FeedHttp.UpstreamException(429, uri, "7200", "slow down");
            }
            return tleFor(uri);
        });
        SatelliteElementsFeed feed = new SatelliteElementsFeed(http, command -> command.run(),
                new AppProperties().getFeeds(), new FeedCacheTest.ManualClock(NOW));

        SatelliteElements elements = feed.elements().orElseThrow().value();
        assertEquals(3, elements.satellites().size());
        assertEquals(1, hosts.stream().filter(host -> host.contains("celestrak")).count());
        assertEquals(3, hosts.stream().filter(host -> host.contains("ivanstanojevic")).count());
        assertTrue(elements.satellites().stream().allMatch(satellite -> "tle".equals(satellite.source())));
    }

    @Test
    void aTotalOutageLeavesTheCacheEmptyAndAThrottleHoldsOffForTwoHours() {
        AtomicInteger calls = new AtomicInteger();
        AtomicBoolean throttle = new AtomicBoolean(true);
        FeedHttp http = scripted(uri -> {
            calls.incrementAndGet();
            if (throttle.get()) {
                throw new FeedHttp.UpstreamException(429, uri, null, "slow down");
            }
            throw new IOException("still down");
        });
        FeedCacheTest.ManualClock clock = new FeedCacheTest.ManualClock(NOW);
        SatelliteElementsFeed feed = new SatelliteElementsFeed(http, command -> command.run(),
                new AppProperties().getFeeds(), clock);

        assertTrue(feed.elements().isEmpty());
        int first = calls.get();
        assertTrue(first > 0);

        clock.plus(Duration.ofHours(1));
        assertTrue(feed.elements().isEmpty());
        assertEquals(first, calls.get());

        clock.plus(Duration.ofHours(2));
        throttle.set(false);
        assertTrue(feed.elements().isEmpty());
        assertTrue(calls.get() > first);
    }

    @Test
    void aGoodOmmResponseDoesNotCallTheTleApi() throws Exception {
        List<URI> uris = new ArrayList<>();
        FeedHttp http = scripted(uri -> {
            uris.add(uri);
            if (!uri.getHost().contains("celestrak")) {
                throw new IOException("tle should not be called");
            }
            return ommFor(uri);
        });
        SatelliteElements elements = new SatelliteElementsFeed(http, command -> command.run(),
                new AppProperties().getFeeds(), new FeedCacheTest.ManualClock(NOW)).elements().orElseThrow().value();

        assertEquals(3, uris.size());
        assertTrue(uris.stream().allMatch(uri -> uri.getRawQuery().contains("FORMAT=json")));
        assertEquals("celestrak", elements.satellites().get(1).source());
        assertTrue(elements.satellites().get(1).name().contains("TIANHE"));
        SatelliteElements hubbleOnly = elements.select(List.of(20580, 99999));
        assertEquals(List.of(20580), hubbleOnly.satellites().stream().map(SatelliteElements.Satellite::noradId).toList());
    }

    private static String ommFor(URI uri) throws IOException {
        if (uri.toString().contains("CATNR=25544")) {
            return fixture("omm-iss.json");
        }
        if (uri.toString().contains("CATNR=48274")) {
            return fixture("omm-tiangong.json");
        }
        if (uri.toString().contains("CATNR=20580")) {
            return fixture("omm-hubble.json");
        }
        throw new IOException("unexpected " + uri);
    }

    private static String tleFor(URI uri) throws IOException {
        String raw = fixture("tle-iss.json");
        if (uri.getPath().endsWith("/48274")) {
            return raw.replace("25544", "48274");
        }
        if (uri.getPath().endsWith("/20580")) {
            return raw.replace("25544", "20580");
        }
        if (uri.getPath().endsWith("/25544")) {
            return raw;
        }
        throw new IOException("unexpected " + uri);
    }

    private static FeedHttp scripted(IOExceptionFunction loader) {
        return new FeedHttp(java.net.http.HttpClient.newHttpClient(), Duration.ofSeconds(5), 1024 * 1024) {
            @Override
            public String get(URI uri) throws IOException {
                return loader.apply(uri);
            }
        };
    }

    private static String fixture(String name) throws IOException {
        try (InputStream in = SatelliteElementsFeedTest.class.getResourceAsStream("/feeds/" + name)) {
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
