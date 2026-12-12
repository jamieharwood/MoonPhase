package org.iHarwood.feeds;

import org.iHarwood.config.AppProperties;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SpaceWeatherFeedTest {

    private static final Instant NOW = Instant.parse("2026-05-11T12:30:00Z");
    private static final JsonMapper JSON = JsonMapper.shared();

    @Test
    void aStormDayKeepsObservedKpForecastScaleAndSkipsGapRows() throws Exception {
        SpaceWeatherReport.Report report = SpaceWeatherFeed.parseWeather(
                fixture("kp-observed-storm.json"),
                fixture("kp-forecast-storm.json"),
                fixture("noaa-scales-storm.json"),
                fixture("rtsw-mag-gaps.json"),
                fixture("rtsw-wind-gaps.json"),
                NOW);

        assertEquals(24, report.kp().size());
        SpaceWeatherReport.KpPoint storm = point(report, "2026-05-10T21:00:00Z");
        assertEquals(8.67, storm.kp(), 0.001);
        assertEquals("observed", storm.kind());
        assertEquals("G4", storm.scale());
        assertTrue(report.kp().stream().anyMatch(point -> point.kp() >= 4));
        assertTrue(report.kp().stream().anyMatch(point -> "observed".equals(point.kind())));
        assertTrue(report.kp().stream().anyMatch(point -> "predicted".equals(point.kind())));
        assertTrue(report.kp().stream().noneMatch(point -> point.kp() > 9));

        SpaceWeatherReport.KpPoint current = report.kp().stream().filter(SpaceWeatherReport.KpPoint::current)
                .findFirst().orElseThrow();
        assertEquals(1, report.kp().stream().filter(SpaceWeatherReport.KpPoint::current).count());
        assertEquals("2026-05-11T12:00:00Z", current.time());
        assertEquals(4.67, current.kp(), 0.001);

        SpaceWeatherReport.KpPoint ahead = point(report, "2026-05-12T12:00:00Z");
        assertEquals("predicted", ahead.kind());
        assertEquals("G1", ahead.scale());
        assertEquals(5.33, ahead.kp(), 0.001);

        assertEquals("3", report.gScale().current());
        assertEquals("strong", report.gScale().text());
        assertEquals(4, report.gScale().outlook().size());
        assertEquals(0, report.gScale().outlook().get(0).day());
        assertNull(report.gScale().outlook().get(3).scale());
        assertTrue(report.gScale().outlook().stream().noneMatch(day -> day.day() < 0));

        SpaceWeatherReport.SolarWind wind = report.solarWind();
        assertEquals(-5.5, wind.bzGsm(), 0.001);
        assertEquals(4.2, wind.bt(), 0.001);
        assertEquals(640.2, wind.speed(), 0.001);
        assertEquals(12.4, wind.density(), 0.001);
        assertEquals("2026-05-11T12:25:00Z", wind.timeTag());
        assertTrue(report.alert().available());
        assertTrue(report.alert().storm());
        assertTrue(report.alert().gScale() >= 1);
    }

    @Test
    void missingSolarWindDoesNotDropTheKpSeries() throws Exception {
        SpaceWeatherReport.Report report = SpaceWeatherFeed.parseWeather(
                fixture("kp-observed-storm.json"), fixture("kp-forecast-storm.json"),
                fixture("noaa-scales-storm.json"), null, null, NOW);
        assertNull(report.solarWind());
        assertEquals(24, report.kp().size());
        assertTrue(SpaceWeatherFeed.parseWeather(null, null, null, null, null, NOW).kp().isEmpty());
    }

    @Test
    void ovationDownsamplingKeepsEvenNonZeroCells() throws Exception {
        SpaceWeatherReport.AuroraOval oval = SpaceWeatherFeed.parseOval(fixture("ovation-sample.json"));
        assertEquals(2, oval.stepDegrees());
        assertEquals("2026-05-11T12:00:00Z", oval.observationTime());
        assertEquals("2026-05-11T13:00:00Z", oval.forecastTime());
        assertEquals(3, oval.points().size());
        assertArrayEquals(new int[] {0, 62, 40}, oval.points().get(0));
        assertArrayEquals(new int[] {2, 62, 55}, oval.points().get(1));
        assertArrayEquals(new int[] {2, 64, 20}, oval.points().get(2));
    }

    @Test
    void aDenseOvalDropsTheDimmestCellsToStayUnderFiftyKilobytes() {
        StringBuilder json = new StringBuilder(1_000_000);
        json.append("{\"Observation Time\":\"2026-05-11T12:00:00Z\",\"Forecast Time\":\"2026-05-11T13:00:00Z\",\"coordinates\":[");
        boolean first = true;
        for (int lon = 0; lon < 360; lon++) {
            for (int lat = -90; lat <= 90; lat++) {
                int probability = (lon % 2 == 0 && lat % 2 == 0) ? 1 : 0;
                if (lon == 10 && lat == 64) {
                    probability = 90;
                }
                if (!first) {
                    json.append(',');
                }
                first = false;
                json.append('[').append(lon).append(',').append(lat).append(',').append(probability).append(']');
            }
        }
        json.append("]}");

        SpaceWeatherReport.AuroraOval oval = SpaceWeatherFeed.parseOval(json.toString());
        assertTrue(SpaceWeatherFeed.encodedSize(oval.points()) <= SpaceWeatherFeed.MAX_OVAL_POINTS_CHARS,
                "encoded " + SpaceWeatherFeed.encodedSize(oval.points()));
        assertTrue(oval.points().size() < 180 * 91);
        assertTrue(oval.points().stream().anyMatch(point -> point[0] == 10 && point[1] == 64 && point[2] == 90));
        assertTrue(oval.points().stream().allMatch(point -> point[2] > 0 && point[0] % 2 == 0 && point[1] % 2 == 0));

        String serialized = JSON.writeValueAsString(oval.points());
        assertTrue(serialized.length() <= 49_000, "json " + serialized.length());
    }

    @Test
    void aFailedRefreshServesThePreviousReportUntilTheStaleWindowEnds() throws Exception {
        AtomicBoolean down = new AtomicBoolean();
        FeedHttp http = scripted(uri -> {
            if (down.get()) {
                throw new IOException("noaa down");
            }
            if (uri.getPath().contains("forecast")) {
                return fixture("kp-forecast-storm.json");
            }
            if (uri.getPath().endsWith("noaa-planetary-k-index.json")) {
                return fixture("kp-observed-storm.json");
            }
            if (uri.getPath().contains("noaa-scales")) {
                return fixture("noaa-scales-storm.json");
            }
            if (uri.getPath().contains("rtsw_mag")) {
                return fixture("rtsw-mag-gaps.json");
            }
            if (uri.getPath().contains("rtsw_wind")) {
                return fixture("rtsw-wind-gaps.json");
            }
            throw new IOException("unexpected " + uri);
        });
        FeedCacheTest.ManualClock clock = new FeedCacheTest.ManualClock(NOW);
        SpaceWeatherFeed feed = new SpaceWeatherFeed(http, command -> command.run(), new AppProperties().getFeeds(), clock);

        FeedCache.Snapshot<SpaceWeatherReport.Report> fresh = feed.spaceWeather().orElseThrow();
        assertFalse(fresh.stale());
        assertTrue(fresh.value().kp().stream().anyMatch(point -> point.kp() >= 4));

        down.set(true);
        clock.plus(Duration.ofMinutes(11));
        FeedCache.Snapshot<SpaceWeatherReport.Report> stale = feed.spaceWeather().orElseThrow();
        assertTrue(stale.stale());
        assertEquals(8.67, point(stale.value(), "2026-05-10T21:00:00Z").kp(), 0.001);

        clock.plus(Duration.ofHours(6));
        assertTrue(feed.spaceWeather().isEmpty());
    }

    @Test
    void solarWindGapsDoNotHideKp() throws Exception {
        FeedHttp http = scripted(uri -> {
            if (uri.getPath().contains("rtsw")) {
                throw new IOException("spacecraft gap");
            }
            if (uri.getPath().contains("forecast")) {
                return fixture("kp-forecast-storm.json");
            }
            if (uri.getPath().endsWith("noaa-planetary-k-index.json")) {
                return fixture("kp-observed-storm.json");
            }
            if (uri.getPath().contains("noaa-scales")) {
                return fixture("noaa-scales-storm.json");
            }
            throw new IOException("unexpected " + uri);
        });
        SpaceWeatherFeed feed = new SpaceWeatherFeed(http, command -> command.run(),
                new AppProperties().getFeeds(), new FeedCacheTest.ManualClock(NOW));
        SpaceWeatherReport.Report report = feed.spaceWeather().orElseThrow().value();
        assertNull(report.solarWind());
        assertFalse(report.kp().isEmpty());
    }

    private static FeedHttp scripted(IOExceptionFunction loader) {
        return new FeedHttp(HttpClient.newHttpClient(), Duration.ofSeconds(5), 1024) {
            @Override
            public String get(URI uri) throws IOException {
                return loader.apply(uri);
            }
        };
    }

    private static SpaceWeatherReport.KpPoint point(SpaceWeatherReport.Report report, String time) {
        return report.kp().stream().filter(point -> time.equals(point.time())).findFirst().orElseThrow();
    }

    private static void assertArrayEquals(int[] expected, int[] actual) {
        assertTrue(Arrays.equals(expected, actual), Arrays.toString(actual));
    }

    private static String fixture(String name) throws IOException {
        try (InputStream in = SpaceWeatherFeedTest.class.getResourceAsStream("/feeds/" + name)) {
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
