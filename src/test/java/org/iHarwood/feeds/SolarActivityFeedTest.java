package org.iHarwood.feeds;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.classic.spi.IThrowableProxy;
import ch.qos.logback.core.read.ListAppender;
import org.iHarwood.config.AppProperties;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SolarActivityFeedTest {

    private static final Instant NOW = Instant.parse("2026-12-12T12:00:00Z");
    private static final JsonMapper JSON = JsonMapper.shared();
    private static final String API_KEY = "unit-test-nasa-key-9f3a";

    @Test
    void flareScaleBoundariesMatchTheGoesDecades() {
        assertEquals("A", SolarActivityFeed.flareScale(9.9e-8));
        assertEquals("A9.9", SolarActivityFeed.flareClass(9.9e-8));
        assertEquals("B", SolarActivityFeed.flareScale(1e-7));
        assertEquals("B1.0", SolarActivityFeed.flareClass(1e-7));
        assertEquals("B4.2", SolarActivityFeed.flareClass(4.2e-7));
        assertEquals("C1.0", SolarActivityFeed.flareClass(1e-6));
        assertEquals("M1.8", SolarActivityFeed.flareClass(1.8e-5));
        assertEquals("M", SolarActivityFeed.flareScale(9.9e-5));
        assertEquals("X1.0", SolarActivityFeed.flareClass(1e-4));
        assertEquals("X2.5", SolarActivityFeed.flareClass(2.5e-4));
    }

    @Test
    void aQuietDayIsAbClassAndDropsNonPositiveFlux() {
        SolarActivityReport.Xray xray = SolarActivityFeed.parseXray(quietXray(), NOW);

        assertEquals("A1.5", xray.currentClass());
        assertEquals("A", xray.currentScale());
        assertEquals(1.5e-8, xray.currentFlux(), 1e-18);
        assertEquals("B4.2", xray.peak24hClass());
        assertEquals("B", xray.peak24hScale());
        assertEquals(4.2e-7, xray.peak24hFlux(), 1e-16);
        assertEquals("2026-12-12T11:05:00Z", xray.peak24hTime());
        assertEquals(3, xray.series().size());
        assertEquals("2026-12-12T11:01:00Z", xray.series().get(0).time());
        assertEquals(8.0e-8, xray.series().get(0).flux(), 1e-18);
        assertEquals(4.2e-7, xray.series().get(1).flux(), 1e-16);
        assertEquals(1.5e-8, xray.series().get(2).flux(), 1e-18);
        assertTrue(xray.series().stream().allMatch(point -> point.flux() > 0));
        assertTrue(xray.series().stream().noneMatch(point -> point.flux() >= 1e-6));
        assertTrue(xray.series().stream().noneMatch(point -> point.time().startsWith("2026-12-11")));
    }

    @Test
    void anMClassDayKeepsTheLongBandFollowsTheNewSatelliteAndDownsamples() {
        SolarActivityReport.Xray xray = SolarActivityFeed.parseXray(flareXray(), NOW);

        assertEquals("C4.0", xray.currentClass());
        assertEquals("C", xray.currentScale());
        assertEquals(4.0e-6, xray.currentFlux(), 1e-15);
        assertEquals("2026-12-12T11:40:00Z", xray.series().get(xray.series().size() - 1).time());
        assertEquals("M5.2", xray.peak24hClass());
        assertEquals("M", xray.peak24hScale());
        assertEquals(5.2e-5, xray.peak24hFlux(), 1e-14);
        assertEquals("2026-12-12T11:00:00Z", xray.peak24hTime());
        assertEquals(5, xray.series().size());
        assertEquals(1.2e-6, fluxAt(xray, "2026-12-12T10:01:00Z"), 1e-15);
        assertEquals(1.8e-5, fluxAt(xray, "2026-12-12T10:10:00Z"), 1e-14);
        assertEquals(5.2e-5, fluxAt(xray, "2026-12-12T11:00:00Z"), 1e-14);
        assertTrue(xray.series().stream().noneMatch(point -> point.flux() >= 9.0e-5));
        assertTrue(xray.series().stream().noneMatch(point -> point.flux() <= 0));
        assertTrue(xray.series().stream().noneMatch(point -> Math.abs(point.flux() - 1.0e-3) < 1e-6));
    }

    @Test
    void monthlySunspotsUseTheLatestNonNegativeSsn() {
        SolarActivityReport.Sunspots spots = SolarActivityFeed.parseSunspots("""
                [
                  {"time-tag":"2026-09","ssn":40.0,"smoothed_ssn":-1},
                  {"time-tag":"2026-10","ssn":120.4,"smoothed_ssn":110.0},
                  {"time-tag":"2026-11","ssn":-1,"smoothed_ssn":-1},
                  {"time-tag":"2026-12","ssn":null,"smoothed_ssn":-1}
                ]
                """);

        assertEquals(120.4, spots.ssn(), 0.001);
        assertEquals("monthly", spots.cadence());
        assertEquals("2026-10", spots.period());
        assertFalse("daily".equals(spots.cadence()));
    }

    @Test
    void aBlankKeyNeverCallsDonkiAndStillServesXrayAndSunspots() {
        AtomicInteger donki = new AtomicInteger();
        AtomicInteger xrayCalls = new AtomicInteger();
        AtomicInteger sunspotCalls = new AtomicInteger();
        FeedHttp http = scripted(uri -> {
            if (uri.getHost() != null && uri.getHost().contains("nasa")) {
                donki.incrementAndGet();
                throw new IOException("DONKI must not be called");
            }
            if (uri.getPath().contains("xrays")) {
                xrayCalls.incrementAndGet();
                return quietXray();
            }
            if (uri.getPath().contains("observed-solar-cycle-indices")) {
                sunspotCalls.incrementAndGet();
                return sunspotJson();
            }
            throw new IOException("unexpected " + uri);
        });
        AppProperties.Feeds feeds = new AppProperties().getFeeds();
        feeds.setNasaApiKey("   ");
        FeedCacheTest.ManualClock clock = new FeedCacheTest.ManualClock(NOW);
        SolarActivityFeed feed = new SolarActivityFeed(http, Runnable::run, feeds, clock);

        SolarActivityReport.Report report = feed.activity().orElseThrow().value();
        assertEquals(0, donki.get());
        assertFalse(report.donkiConfigured());
        assertNull(report.cme());
        assertEquals("B4.2", report.xray().peak24hClass());
        assertEquals(120.4, report.sunspots().ssn(), 0.001);
        assertEquals("monthly", report.sunspots().cadence());

        clock.plus(Duration.ofMinutes(11));
        feed.activity().orElseThrow();
        assertEquals(2, xrayCalls.get());
        assertEquals(1, sunspotCalls.get());
        assertEquals(0, donki.get());
    }

    @Test
    void donkiDownStillServesXrayAndSunspots() {
        AppProperties.Feeds feeds = new AppProperties().getFeeds();
        feeds.setNasaApiKey(API_KEY);
        FeedHttp http = scripted(uri -> {
            if (uri.getHost() != null && uri.getHost().contains("nasa")) {
                throw new IOException("timed out reading " + uri);
            }
            if (uri.getPath().contains("xrays")) {
                return flareXray();
            }
            if (uri.getPath().contains("observed-solar-cycle-indices")) {
                return sunspotJson();
            }
            throw new IOException("unexpected " + uri);
        });
        SolarActivityFeed feed = new SolarActivityFeed(http, Runnable::run, feeds, new FeedCacheTest.ManualClock(NOW));

        FeedCache.Snapshot<SolarActivityReport.Report> snapshot = feed.activity().orElseThrow();
        SolarActivityReport.Report report = snapshot.value();
        assertTrue(report.donkiConfigured());
        assertNull(report.cme());
        assertEquals("M5.2", report.xray().peak24hClass());
        assertEquals("2026-10", report.sunspots().period());
        assertFalse(snapshot.stale());
        String json = JSON.writeValueAsString(report);
        assertFalse(json.contains(API_KEY), json);
        assertFalse(json.contains("DEMO_KEY"), json);
    }

    @Test
    void anEarthDirectedFutureArrivalBeatsPastNonEarthAndInaccurateRuns() {
        SolarActivityReport.Cme cme = SolarActivityFeed.parseCmes(cmeJson(), NOW);

        assertEquals("CME-EARTH", cme.activityId());
        assertEquals("2026-12-13T12:00:00Z", cme.estimatedArrival());
    }

    @Test
    void aNewerEnlilRunReplacesTheOlderEstimate() {
        String json = """
                [{
                  "activityID": "CME-REVISED",
                  "cmeAnalyses": [{
                    "isMostAccurate": true,
                    "enlilList": [
                      {
                        "modelCompletionTime": "2026-12-12T01:00Z",
                        "estimatedShockArrivalTime": "2026-12-13T06:00Z",
                        "isEarthGB": true,
                        "isEarthMinorImpact": false,
                        "impactList": []
                      },
                      {
                        "modelCompletionTime": "2026-12-12T10:00Z",
                        "estimatedShockArrivalTime": "2026-12-15T00:00Z",
                        "isEarthGB": true,
                        "isEarthMinorImpact": false,
                        "impactList": [{"location": "Mars", "arrivalTime": "2026-12-13T01:00Z", "isGlancingBlow": true}]
                      }
                    ]
                  }]
                }]
                """;

        SolarActivityReport.Cme cme = SolarActivityFeed.parseCmes(json, NOW);
        assertEquals("CME-REVISED", cme.activityId());
        assertEquals("2026-12-15T00:00:00Z", cme.estimatedArrival());
    }

    @Test
    void pastAndNonEarthCmesProduceNoArrival() {
        String json = """
                [
                  {
                    "activityID": "CME-PAST",
                    "cmeAnalyses": [{
                      "isMostAccurate": true,
                      "enlilList": [{
                        "estimatedShockArrivalTime": "2026-12-11T18:00Z",
                        "isEarthGB": true,
                        "isEarthMinorImpact": false,
                        "impactList": [{"location": "Earth", "arrivalTime": "2026-12-11T18:00Z"}]
                      }]
                    }]
                  },
                  {
                    "activityID": "CME-MARS",
                    "cmeAnalyses": [{
                      "isMostAccurate": true,
                      "enlilList": [{
                        "estimatedShockArrivalTime": "2026-12-20T00:00Z",
                        "isEarthGB": false,
                        "isEarthMinorImpact": false,
                        "impactList": [{"location": "Mars", "arrivalTime": "2026-12-18T00:00Z", "isGlancingBlow": false}]
                      }]
                    }]
                  }
                ]
                """;
        assertNull(SolarActivityFeed.parseCmes(json, NOW));
    }

    @Test
    void theApiKeyNeverAppearsInLogsOrExceptionText() {
        Logger logger = (Logger) LoggerFactory.getLogger(SolarActivityFeed.class);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        try {
            AppProperties.Feeds feeds = new AppProperties().getFeeds();
            feeds.setNasaApiKey(API_KEY);
            List<URI> called = new ArrayList<>();
            FeedHttp http = scripted(uri -> {
                called.add(uri);
                if (uri.getHost() != null && uri.getHost().contains("nasa")) {
                    throw new FeedHttp.UpstreamException(500, uri, null, "upstream failed for " + uri);
                }
                if (uri.getPath().contains("xrays")) {
                    return quietXray();
                }
                if (uri.getPath().contains("observed-solar-cycle-indices")) {
                    return sunspotJson();
                }
                throw new IOException("unexpected " + uri);
            });
            SolarActivityFeed feed = new SolarActivityFeed(http, Runnable::run, feeds, new FeedCacheTest.ManualClock(NOW));
            SolarActivityReport.Report report = feed.activity().orElseThrow().value();

            assertTrue(called.stream().anyMatch(uri -> uri.getHost().contains("nasa")));
            URI donki = called.stream().filter(uri -> uri.getHost().contains("nasa")).findFirst().orElseThrow();
            assertTrue(donki.getRawQuery().contains("startDate=2026-12-05"), donki.toString());
            assertTrue(donki.getRawQuery().contains("endDate=2026-12-12"), donki.toString());
            assertTrue(donki.getRawQuery().contains("api_key=" + API_KEY), donki.toString());
            assertFalse(donki.toString().contains("DEMO_KEY"));
            assertNull(report.cme());
            assertEquals("B4.2", report.xray().peak24hClass());

            String logged = appender.list.stream().map(SolarActivityFeedTest::eventText).reduce("", (a, b) -> a + "\n" + b);
            assertFalse(logged.contains(API_KEY), logged);
            assertFalse(logged.contains("DEMO_KEY"), logged);
            assertTrue(logged.contains("api_key=••••") || logged.contains("••••"), logged);
            assertEquals("api_key=••••", SolarActivityFeed.maskSecrets("api_key=" + API_KEY, API_KEY));
            assertEquals("HTTP 500 from https://api.nasa.gov/DONKI/CME?api_key=••••",
                    SolarActivityFeed.maskSecrets("HTTP 500 from https://api.nasa.gov/DONKI/CME?api_key=a+b", "a+b"));
        } finally {
            logger.detachAppender(appender);
        }
    }

    private static String eventText(ILoggingEvent event) {
        StringBuilder text = new StringBuilder();
        text.append(event.getFormattedMessage());
        IThrowableProxy throwable = event.getThrowableProxy();
        while (throwable != null) {
            text.append(' ').append(throwable.getMessage());
            throwable = throwable.getCause();
        }
        return text.toString();
    }

    private static double fluxAt(SolarActivityReport.Xray xray, String time) {
        return xray.series().stream().filter(point -> time.equals(point.time())).findFirst().orElseThrow().flux();
    }

    private static String quietXray() {
        return xray(List.of(
                row("2026-12-11T11:00:00Z", 18, 1.0e-4, "0.1-0.8nm"),
                row("2026-12-12T11:00:00Z", 18, 2.0e-8, "0.1-0.8nm"),
                row("2026-12-12T11:01:00Z", 18, 8.0e-8, "0.1-0.8nm"),
                row("2026-12-12T11:05:00Z", 18, 4.2e-7, "0.1-0.8nm"),
                row("2026-12-12T11:05:00Z", 18, 1.0e-3, "0.05-0.4nm"),
                row("2026-12-12T11:50:00Z", 18, 1.5e-8, "0.1-0.8nm"),
                row("2026-12-12T11:51:00Z", 18, 0, "0.1-0.8nm"),
                row("2026-12-12T11:52:00Z", 18, -5.0e-8, "0.1-0.8nm")));
    }

    private static String flareXray() {
        return xray(List.of(
                row("2026-12-12T10:00:00Z", 16, 1.0e-6, "0.1-0.8nm"),
                row("2026-12-12T10:00:00Z", 16, 1.0e-3, "0.05-0.4nm"),
                row("2026-12-12T10:01:00Z", 16, 1.2e-6, "0.1-0.8nm"),
                row("2026-12-12T10:02:00Z", 16, 0, "0.1-0.8nm"),
                row("2026-12-12T10:03:00Z", 16, -1.0e-6, "0.1-0.8nm"),
                row("2026-12-12T10:10:00Z", 16, 9.0e-5, "0.1-0.8nm"),
                row("2026-12-12T10:10:00Z", 18, 1.8e-5, "0.1-0.8nm"),
                row("2026-12-12T11:00:00Z", 18, 5.2e-5, "0.1-0.8nm"),
                row("2026-12-12T11:01:00Z", 18, 1.0e-5, "0.1-0.8nm"),
                row("2026-12-12T11:02:00Z", 18, 2.0e-5, "0.1-0.8nm"),
                row("2026-12-12T11:05:00Z", 18, 4.0e-6, "0.1-0.8nm"),
                row("2026-12-12T11:40:00Z", 18, 4.0e-6, "0.1-0.8nm")));
    }

    private static String xray(List<String> rows) {
        return "[" + String.join(",", rows) + "]";
    }

    private static String row(String time, int satellite, double flux, String energy) {
        return "{\"time_tag\":\"" + time + "\",\"satellite\":" + satellite
                + ",\"flux\":" + flux + ",\"energy\":\"" + energy + "\"}";
    }

    private static String sunspotJson() {
        return """
                [
                  {"time-tag":"2026-09","ssn":40},
                  {"time-tag":"2026-10","ssn":120.4},
                  {"time-tag":"2026-11","ssn":-1}
                ]
                """;
    }

    private static String cmeJson() {
        return """
                [
                  {
                    "activityID": "CME-PAST",
                    "cmeAnalyses": [{
                      "isMostAccurate": true,
                      "enlilList": [{
                        "modelCompletionTime": "2026-12-10T00:00Z",
                        "estimatedShockArrivalTime": "2026-12-11T12:00Z",
                        "isEarthGB": true,
                        "isEarthMinorImpact": false,
                        "impactList": []
                      }]
                    }]
                  },
                  {
                    "activityID": "CME-MARS",
                    "cmeAnalyses": [{
                      "isMostAccurate": true,
                      "enlilList": [{
                        "modelCompletionTime": "2026-12-12T08:00Z",
                        "estimatedShockArrivalTime": "2026-12-13T00:00Z",
                        "isEarthGB": false,
                        "isEarthMinorImpact": false,
                        "impactList": [{"location": "Mars", "arrivalTime": "2026-12-13T00:00Z"}]
                      }]
                    }]
                  },
                  {
                    "activityID": "CME-INACCURATE",
                    "cmeAnalyses": [
                      {
                        "isMostAccurate": false,
                        "enlilList": [{
                          "modelCompletionTime": "2026-12-12T09:00Z",
                          "estimatedShockArrivalTime": "2026-12-13T01:00Z",
                          "isEarthGB": true,
                          "isEarthMinorImpact": false,
                          "impactList": []
                        }]
                      },
                      {
                        "isMostAccurate": true,
                        "enlilList": [{
                          "modelCompletionTime": "2026-12-12T09:30Z",
                          "estimatedShockArrivalTime": "2026-12-16T00:00Z",
                          "isEarthGB": true,
                          "isEarthMinorImpact": false,
                          "impactList": []
                        }]
                      }
                    ]
                  },
                  {
                    "activityID": "CME-EARTH",
                    "cmeAnalyses": [{
                      "isMostAccurate": true,
                      "enlilList": [{
                        "modelCompletionTime": "2026-12-12T11:00Z",
                        "estimatedShockArrivalTime": null,
                        "isEarthGB": false,
                        "isEarthMinorImpact": false,
                        "impactList": [
                          {"location": "STEREO A", "arrivalTime": "2026-12-13T01:00Z", "isGlancingBlow": true},
                          {"location": "Earth", "arrivalTime": "2026-12-13T12:00Z", "isGlancingBlow": false}
                        ]
                      }]
                    }]
                  },
                  {
                    "activityID": "CME-MINOR",
                    "cmeAnalyses": [{
                      "isMostAccurate": true,
                      "enlilList": [{
                        "modelCompletionTime": "2026-12-12T07:00Z",
                        "estimatedShockArrivalTime": "2026-12-14T06:00Z",
                        "isEarthGB": false,
                        "isEarthMinorImpact": true,
                        "impactList": [{"location": "Europa Clipper", "arrivalTime": "2026-12-13T02:00Z"}]
                      }]
                    }]
                  }
                ]
                """;
    }

    private static FeedHttp scripted(IOExceptionFunction loader) {
        return new FeedHttp(HttpClient.newHttpClient(), Duration.ofSeconds(5), 1024) {
            @Override
            public String get(URI uri) throws IOException {
                return loader.apply(uri);
            }
        };
    }

    @FunctionalInterface
    private interface IOExceptionFunction {
        String apply(URI uri) throws IOException;
    }
}
