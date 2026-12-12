package org.iHarwood.feeds;

import org.iHarwood.MoonPhaseModule.GeomagneticForecast;
import org.iHarwood.config.AppProperties;
import org.junit.jupiter.api.Test;
import org.springframework.web.bind.annotation.GetMapping;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class FeedsControllerTest {

    private static final JsonMapper JSON = JsonMapper.shared();

    @Test
    void spaceWeatherUsesTheSharedEnvelopeAndHalfTheFreshTtl() throws Exception {
        SpaceWeatherReport.Report report = new SpaceWeatherReport.Report(
                List.of(new SpaceWeatherReport.KpPoint("2026-05-11T12:00:00Z", 4.7, "observed", "G1", true)),
                new SpaceWeatherReport.Geomagnetic("1", "minor", List.of()),
                new SpaceWeatherReport.SolarWind("2026-05-11T12:25:00Z", -5.5, 4.2, 640.0, 12.4),
                new GeomagneticForecast.Alert(
                        true, true, 1, 5.0, true, "2026-05-11T12:00:00Z", "2026-05-11T15:00:00Z"));
        SpaceWeatherFeed feed = mock(SpaceWeatherFeed.class);
        when(feed.spaceWeather()).thenReturn(Optional.of(
                new FeedCache.Snapshot<>(report, Instant.parse("2026-05-11T12:30:00Z"), true)));
        FeedsController controller = new FeedsController(feed, mock(LaunchesFeed.class), mock(SolarActivityFeed.class), new AppProperties());

        var response = controller.spaceWeather();
        assertEquals(200, response.getStatusCode().value());
        assertEquals("public, max-age=300", response.getHeaders().getCacheControl());
        assertEquals(List.of("data", "fetchedAt", "stale", "attribution"), List.copyOf(response.getBody().keySet()));
        assertEquals(true, response.getBody().get("stale"));
        assertEquals("2026-05-11T12:30:00Z", response.getBody().get("fetchedAt"));
        assertEquals(FeedsController.ATTRIBUTION, response.getBody().get("attribution"));
        assertEquals("/api/space-weather",
                FeedsController.class.getMethod("spaceWeather").getAnnotation(GetMapping.class).value()[0]);

        String json = JSON.writeValueAsString(response.getBody());
        assertTrue(json.contains("\"bzGsm\":-5.5"), json);
        assertTrue(json.contains("\"gScale\""), json);
        assertTrue(json.contains("\"current\":true"), json);
        assertTrue(json.contains("\"storm\":true"), json);
        assertTrue(json.contains("Space weather data by NOAA SWPC"), json);
        assertEquals(300, FeedsController.halfTtlSeconds(new AppProperties().getFeeds().getSpaceWeatherTtl()));
    }

    @Test
    void theAuroraOvalIsCachedForHalfOfThirtyMinutes() throws Exception {
        SpaceWeatherReport.AuroraOval oval = new SpaceWeatherReport.AuroraOval(
                "2026-05-11T12:00:00Z", "2026-05-11T13:00:00Z", 2, List.of(new int[] {2, 64, 20}));
        SpaceWeatherFeed feed = mock(SpaceWeatherFeed.class);
        when(feed.auroraOval()).thenReturn(Optional.of(
                new FeedCache.Snapshot<>(oval, Instant.parse("2026-05-11T12:30:00Z"), false)));
        FeedsController controller = new FeedsController(feed, mock(LaunchesFeed.class), mock(SolarActivityFeed.class), new AppProperties());

        var response = controller.auroraOval();
        assertEquals(200, response.getStatusCode().value());
        assertEquals("public, max-age=900", response.getHeaders().getCacheControl());
        assertEquals(false, response.getBody().get("stale"));
        String json = JSON.writeValueAsString(response.getBody());
        assertTrue(json.contains("[[2,64,20]]") || json.contains("[2,64,20]"), json);
        assertEquals("/api/aurora/oval",
                FeedsController.class.getMethod("auroraOval").getAnnotation(GetMapping.class).value()[0]);
        assertEquals(900, FeedsController.halfTtlSeconds(new AppProperties().getFeeds().getAuroraOvalTtl()));
    }

    @Test
    void anEmptyCacheIsA503ThatMustNotBeStored() throws Exception {
        SpaceWeatherFeed feed = mock(SpaceWeatherFeed.class);
        when(feed.spaceWeather()).thenReturn(Optional.empty());
        when(feed.auroraOval()).thenReturn(Optional.empty());
        FeedsController controller = new FeedsController(feed, mock(LaunchesFeed.class), mock(SolarActivityFeed.class), new AppProperties());

        var weather = controller.spaceWeather();
        var oval = controller.auroraOval();
        assertEquals(503, weather.getStatusCode().value());
        assertEquals(503, oval.getStatusCode().value());
        assertEquals("no-store", weather.getHeaders().getCacheControl());
        assertEquals("no-store", oval.getHeaders().getCacheControl());
        assertEquals(null, weather.getBody());
    }

    @Test
    void launchesUsesTheSharedEnvelopeAndClampsTheLimit() throws Exception {
        List<LaunchesReport.Launch> all = new ArrayList<>();
        for (int i = 0; i < 10; i++) {
            all.add(launch("L" + i, i == 9));
        }
        LaunchesReport.Launch crewed = all.get(9);
        LaunchesReport.Page page = new LaunchesReport.Page(all, crewed);
        LaunchesFeed feed = mock(LaunchesFeed.class);
        when(feed.upcoming()).thenReturn(Optional.of(
                new FeedCache.Snapshot<>(page, Instant.parse("2026-12-12T12:00:00Z"), false)));
        FeedsController controller = new FeedsController(mock(SpaceWeatherFeed.class), feed, mock(SolarActivityFeed.class), new AppProperties());

        var omitted = controller.launches(null);
        assertEquals(200, omitted.getStatusCode().value());
        assertEquals("public, max-age=900", omitted.getHeaders().getCacheControl());
        assertEquals(List.of("data", "fetchedAt", "stale", "attribution"), List.copyOf(omitted.getBody().keySet()));
        assertEquals(false, omitted.getBody().get("stale"));
        assertEquals("2026-12-12T12:00:00Z", omitted.getBody().get("fetchedAt"));
        assertEquals(FeedsController.LAUNCH_ATTRIBUTION, omitted.getBody().get("attribution"));
        assertEquals("/api/launches",
                FeedsController.class.getMethod("launches", Integer.class).getAnnotation(GetMapping.class).value()[0]);
        LaunchesReport.Page eight = (LaunchesReport.Page) omitted.getBody().get("data");
        assertEquals(8, eight.launches().size());
        assertEquals("L0", eight.launches().get(0).id());
        assertEquals("L9", eight.nextCrewed().id());
        assertEquals(900, FeedsController.halfTtlSeconds(new AppProperties().getFeeds().getLaunchesTtl()));

        assertEquals(1, ((LaunchesReport.Page) controller.launches(0).getBody().get("data")).launches().size());
        assertEquals(1, ((LaunchesReport.Page) controller.launches(-4).getBody().get("data")).launches().size());
        assertEquals(3, ((LaunchesReport.Page) controller.launches(3).getBody().get("data")).launches().size());
        assertEquals(10, ((LaunchesReport.Page) controller.launches(100).getBody().get("data")).launches().size());
        assertEquals(8, FeedsController.clampLaunchLimit(null));
        assertEquals(1, FeedsController.clampLaunchLimit(0));
        assertEquals(10, FeedsController.clampLaunchLimit(50));

        String json = JSON.writeValueAsString(omitted.getBody());
        assertTrue(json.contains("Launch data by The Space Devs"), json);
        assertTrue(json.contains("\"nextCrewed\""), json);
        assertTrue(!json.contains("Space weather data by NOAA SWPC"), json);
    }

    @Test
    void launchesWithNothingCachedMustNotBeStored() {
        LaunchesFeed feed = mock(LaunchesFeed.class);
        when(feed.upcoming()).thenReturn(Optional.empty());
        FeedsController controller = new FeedsController(mock(SpaceWeatherFeed.class), feed, mock(SolarActivityFeed.class), new AppProperties());

        var response = controller.launches(8);
        assertEquals(503, response.getStatusCode().value());
        assertEquals("no-store", response.getHeaders().getCacheControl());
        assertEquals(null, response.getBody());
    }

    @Test
    void solarActivityUsesTheSharedEnvelopeAndNamesDonkiOnlyWhenConfigured() throws Exception {
        SolarActivityReport.Report noaa = new SolarActivityReport.Report(
                new SolarActivityReport.Xray("M1.8", "M", 1.8e-5, "M5.2", "M", 5.2e-5,
                        "2026-12-12T11:00:00Z",
                        List.of(new SolarActivityReport.XrayPoint("2026-12-12T11:00:00Z", 5.2e-5))),
                new SolarActivityReport.Sunspots(120.4, "monthly", "2026-10"),
                null,
                false);
        SolarActivityFeed feed = mock(SolarActivityFeed.class);
        when(feed.activity()).thenReturn(Optional.of(
                new FeedCache.Snapshot<>(noaa, Instant.parse("2026-12-12T12:00:00Z"), false)));
        FeedsController controller = new FeedsController(mock(SpaceWeatherFeed.class), mock(LaunchesFeed.class),
                feed, new AppProperties());

        var response = controller.solarActivity();
        assertEquals(200, response.getStatusCode().value());
        assertEquals("public, max-age=300", response.getHeaders().getCacheControl());
        assertEquals(List.of("data", "fetchedAt", "stale", "attribution"), List.copyOf(response.getBody().keySet()));
        assertEquals(false, response.getBody().get("stale"));
        assertEquals("2026-12-12T12:00:00Z", response.getBody().get("fetchedAt"));
        assertEquals(FeedsController.SOLAR_ATTRIBUTION, response.getBody().get("attribution"));
        assertEquals("/api/solar-activity",
                FeedsController.class.getMethod("solarActivity").getAnnotation(GetMapping.class).value()[0]);
        assertEquals(300, FeedsController.halfTtlSeconds(new AppProperties().getFeeds().getSolarXrayTtl()));
        String json = JSON.writeValueAsString(response.getBody());
        assertTrue(json.contains("\"currentClass\":\"M1.8\""), json);
        assertTrue(json.contains("\"cadence\":\"monthly\""), json);
        assertTrue(json.contains("Solar data by NOAA SWPC"), json);
        assertTrue(!json.contains("NASA DONKI"), json);
        assertTrue(!json.contains("DEMO_KEY"), json);

        SolarActivityReport.Report withDonki = new SolarActivityReport.Report(
                noaa.xray(), noaa.sunspots(),
                new SolarActivityReport.Cme("CME-EARTH", "2026-12-13T12:00:00Z"),
                true);
        when(feed.activity()).thenReturn(Optional.of(
                new FeedCache.Snapshot<>(withDonki, Instant.parse("2026-12-12T12:00:00Z"), true)));
        var donki = controller.solarActivity();
        assertEquals(FeedsController.SOLAR_ATTRIBUTION_DONKI, donki.getBody().get("attribution"));
        assertEquals(true, donki.getBody().get("stale"));
        String donkiJson = JSON.writeValueAsString(donki.getBody());
        assertTrue(donkiJson.contains("Solar data by NOAA SWPC & NASA DONKI"), donkiJson);
        assertTrue(donkiJson.contains("2026-12-13T12:00:00Z"), donkiJson);

        when(feed.activity()).thenReturn(Optional.empty());
        var empty = controller.solarActivity();
        assertEquals(503, empty.getStatusCode().value());
        assertEquals("no-store", empty.getHeaders().getCacheControl());
        assertEquals(null, empty.getBody());
    }

    private static LaunchesReport.Launch launch(String id, boolean crewed) {
        return new LaunchesReport.Launch(id, "Falcon 9 | " + id, "2026-12-18T12:00:00Z", "SEC",
                new LaunchesReport.Status("Go", "Go for Launch"), "SpaceX", "Falcon 9 Block 5",
                "SLC-40", "Cape Canaveral SFS, FL, USA", id, "Communications",
                crewed ? "https://www.youtube.com/watch?v=crew" : null, crewed);
    }
}
