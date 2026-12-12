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
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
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
        FeedsController controller = controller(feed, mock(LaunchesFeed.class), mock(SolarActivityFeed.class),
                mock(SatelliteElementsFeed.class), mock(AsteroidsFeed.class), mock(CometsFeed.class));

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
        FeedsController controller = controller(feed, mock(LaunchesFeed.class), mock(SolarActivityFeed.class),
                mock(SatelliteElementsFeed.class), mock(AsteroidsFeed.class), mock(CometsFeed.class));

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
        FeedsController controller = controller(feed, mock(LaunchesFeed.class), mock(SolarActivityFeed.class),
                mock(SatelliteElementsFeed.class), mock(AsteroidsFeed.class), mock(CometsFeed.class));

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
        FeedsController controller = controller(mock(SpaceWeatherFeed.class), feed, mock(SolarActivityFeed.class),
                mock(SatelliteElementsFeed.class), mock(AsteroidsFeed.class), mock(CometsFeed.class));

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
        FeedsController controller = controller(mock(SpaceWeatherFeed.class), feed, mock(SolarActivityFeed.class),
                mock(SatelliteElementsFeed.class), mock(AsteroidsFeed.class), mock(CometsFeed.class));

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
        FeedsController controller = controller(mock(SpaceWeatherFeed.class), mock(LaunchesFeed.class),
                feed, mock(SatelliteElementsFeed.class), mock(AsteroidsFeed.class), mock(CometsFeed.class));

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

    @Test
    void satelliteElementsUseTheSharedEnvelopeAndHalfOfTwoHours() throws Exception {
        SatelliteElements elements = new SatelliteElements(List.of(
                new SatelliteElements.Satellite(25544, "iss", "ISS (ZARYA)", "celestrak", null, null, null,
                        "2026-12-12T05:26:46.910976Z"),
                new SatelliteElements.Satellite(48274, "tiangong", "CSS (TIANHE)", "celestrak", null, null, null,
                        "2026-12-12T05:13:47.275392Z"),
                new SatelliteElements.Satellite(20580, "hubble", "HST", "tle", null, "1 20580U", "2 20580",
                        "2026-12-12T05:12:51.619968Z")));
        SatelliteElementsFeed feed = mock(SatelliteElementsFeed.class);
        when(feed.elements()).thenReturn(Optional.of(
                new FeedCache.Snapshot<>(elements, Instant.parse("2026-12-12T06:00:00Z"), false)));
        FeedsController controller = controller(mock(SpaceWeatherFeed.class), mock(LaunchesFeed.class),
                mock(SolarActivityFeed.class), feed, mock(AsteroidsFeed.class), mock(CometsFeed.class));

        var response = controller.satelliteElements(null);
        assertEquals(200, response.getStatusCode().value());
        assertEquals("public, max-age=3600", response.getHeaders().getCacheControl());
        assertEquals(List.of("data", "fetchedAt", "stale", "attribution"), List.copyOf(response.getBody().keySet()));
        assertEquals(false, response.getBody().get("stale"));
        assertEquals("2026-12-12T06:00:00Z", response.getBody().get("fetchedAt"));
        assertEquals(FeedsController.SATELLITE_ATTRIBUTION, response.getBody().get("attribution"));
        assertEquals("/api/satellites/elements", FeedsController.class.getMethod("satelliteElements", String.class)
                .getAnnotation(GetMapping.class).value()[0]);
        SatelliteElements body = (SatelliteElements) response.getBody().get("data");
        assertEquals(List.of(25544, 48274, 20580), body.satellites().stream().map(SatelliteElements.Satellite::noradId).toList());
        assertEquals(3600, FeedsController.halfTtlSeconds(new AppProperties().getFeeds().getSatelliteElementsTtl()));

        SatelliteElements one = (SatelliteElements) controller.satelliteElements("20580").getBody().get("data");
        assertEquals(List.of(20580), one.satellites().stream().map(SatelliteElements.Satellite::noradId).toList());
        assertEquals("tle", one.satellites().get(0).source());

        String json = JSON.writeValueAsString(response.getBody());
        assertTrue(json.contains("Orbital elements by CelesTrak"), json);
        assertTrue(json.contains("\"craft\":\"iss\""), json);
    }

    @Test
    void anUnknownSatelliteIdIsRejectedAndNeverFetched() {
        SatelliteElementsFeed feed = mock(SatelliteElementsFeed.class);
        FeedsController controller = controller(mock(SpaceWeatherFeed.class), mock(LaunchesFeed.class),
                mock(SolarActivityFeed.class), feed, mock(AsteroidsFeed.class), mock(CometsFeed.class));

        var response = controller.satelliteElements("25544,99999");
        assertEquals(400, response.getStatusCode().value());
        assertEquals("no-store", response.getHeaders().getCacheControl());
        assertEquals(null, response.getBody());
        verify(feed, never()).elements();
    }

    @Test
    void satelliteElementsWithNothingCachedMustNotBeStored() {
        SatelliteElementsFeed feed = mock(SatelliteElementsFeed.class);
        when(feed.elements()).thenReturn(Optional.empty());
        FeedsController controller = controller(mock(SpaceWeatherFeed.class), mock(LaunchesFeed.class),
                mock(SolarActivityFeed.class), feed, mock(AsteroidsFeed.class), mock(CometsFeed.class));

        var response = controller.satelliteElements("25544");
        assertEquals(503, response.getStatusCode().value());
        assertEquals("no-store", response.getHeaders().getCacheControl());
        assertEquals(null, response.getBody());
    }

    @Test
    void asteroidsUsesTheSharedEnvelopeAndClampsMax() throws Exception {
        AsteroidsReport.Approach close = new AsteroidsReport.Approach(
                "(2026 AB)", "2099-12-22T04:54:00Z", true, 0.78, 0.11, 0.24, 8.25);
        AsteroidsReport.Page page = new AsteroidsReport.Page(List.of(close));
        AsteroidsFeed feed = mock(AsteroidsFeed.class);
        when(feed.approaches(anyInt())).thenReturn(Optional.of(
                new FeedCache.Snapshot<>(page, Instant.parse("2026-12-12T12:00:00Z"), false)));
        FeedsController controller = controller(mock(SpaceWeatherFeed.class), mock(LaunchesFeed.class),
                mock(SolarActivityFeed.class), mock(SatelliteElementsFeed.class), feed, mock(CometsFeed.class));

        var response = controller.asteroids(null);
        assertEquals(200, response.getStatusCode().value());
        assertEquals("public, max-age=21600", response.getHeaders().getCacheControl());
        assertEquals(List.of("data", "fetchedAt", "stale", "attribution"), List.copyOf(response.getBody().keySet()));
        assertEquals(false, response.getBody().get("stale"));
        assertEquals("2026-12-12T12:00:00Z", response.getBody().get("fetchedAt"));
        assertEquals(FeedsController.ASTEROID_ATTRIBUTION, response.getBody().get("attribution"));
        assertEquals("/api/asteroids",
                FeedsController.class.getMethod("asteroids", Integer.class).getAnnotation(GetMapping.class).value()[0]);
        assertEquals(21600, FeedsController.halfTtlSeconds(new AppProperties().getFeeds().getAsteroidsTtl()));
        verify(feed).approaches(8);

        controller.asteroids(0);
        verify(feed).approaches(1);
        controller.asteroids(-3);
        verify(feed, org.mockito.Mockito.times(2)).approaches(1);
        controller.asteroids(5);
        verify(feed).approaches(5);
        controller.asteroids(100);
        verify(feed).approaches(20);
        assertEquals(8, FeedsController.clampAsteroidMax(null));
        assertEquals(1, FeedsController.clampAsteroidMax(0));
        assertEquals(20, FeedsController.clampAsteroidMax(50));

        AsteroidsReport.Page data = (AsteroidsReport.Page) response.getBody().get("data");
        assertEquals("(2026 AB)", data.approaches().get(0).name());
        assertEquals(true, data.approaches().get(0).timeUncertain());
        assertEquals(0.78, data.approaches().get(0).distanceLd(), 0.0);
        String json = JSON.writeValueAsString(response.getBody());
        assertTrue(json.contains("Close-approach data by NASA/JPL CNEOS"), json);
        assertTrue(json.contains("\"timeUncertain\":true"), json);
        assertTrue(!json.contains("Comet observations by COBS"), json);
    }

    @Test
    void cometsUsesTheSharedEnvelope() throws Exception {
        CometsReport.Comet comet = new CometsReport.Comet(
                "C/2025 B2 (Bright)", 5.5, 4.0, "2026-04-02", "2026-04-10", "2026-04-02", 4.0);
        CometsFeed feed = mock(CometsFeed.class);
        when(feed.bright()).thenReturn(Optional.of(new FeedCache.Snapshot<>(
                new CometsReport.Page(List.of(comet)), Instant.parse("2026-12-12T12:00:00Z"), true)));
        FeedsController controller = controller(mock(SpaceWeatherFeed.class), mock(LaunchesFeed.class),
                mock(SolarActivityFeed.class), mock(SatelliteElementsFeed.class), mock(AsteroidsFeed.class), feed);

        var response = controller.comets();
        assertEquals(200, response.getStatusCode().value());
        assertEquals("public, max-age=10800", response.getHeaders().getCacheControl());
        assertEquals(List.of("data", "fetchedAt", "stale", "attribution"), List.copyOf(response.getBody().keySet()));
        assertEquals(true, response.getBody().get("stale"));
        assertEquals(FeedsController.COMET_ATTRIBUTION, response.getBody().get("attribution"));
        assertEquals("/api/comets",
                FeedsController.class.getMethod("comets").getAnnotation(GetMapping.class).value()[0]);
        assertEquals(10800, FeedsController.halfTtlSeconds(new AppProperties().getFeeds().getCometsTtl()));
        CometsReport.Page body = (CometsReport.Page) response.getBody().get("data");
        assertEquals("C/2025 B2 (Bright)", body.comets().get(0).fullname());
        assertEquals(5.5, body.comets().get(0).currentMag(), 0.0);

        String json = JSON.writeValueAsString(response.getBody());
        assertTrue(json.contains("Comet observations by COBS"), json);
        assertTrue(json.contains("\"currentMag\":5.5"), json);

        when(feed.bright()).thenReturn(Optional.of(new FeedCache.Snapshot<>(
                new CometsReport.Page(List.of()), Instant.parse("2026-12-12T12:00:00Z"), false)));
        var empty = controller.comets();
        assertEquals(200, empty.getStatusCode().value());
        assertEquals(0, ((CometsReport.Page) empty.getBody().get("data")).comets().size());
    }

    @Test
    void asteroidsAndCometsWithNothingCachedMustNotBeStored() {
        AsteroidsFeed asteroids = mock(AsteroidsFeed.class);
        CometsFeed comets = mock(CometsFeed.class);
        when(asteroids.approaches(anyInt())).thenReturn(Optional.empty());
        when(comets.bright()).thenReturn(Optional.empty());
        FeedsController controller = controller(mock(SpaceWeatherFeed.class), mock(LaunchesFeed.class),
                mock(SolarActivityFeed.class), mock(SatelliteElementsFeed.class), asteroids, comets);

        var approaches = controller.asteroids(8);
        var bright = controller.comets();
        assertEquals(503, approaches.getStatusCode().value());
        assertEquals(503, bright.getStatusCode().value());
        assertEquals("no-store", approaches.getHeaders().getCacheControl());
        assertEquals("no-store", bright.getHeaders().getCacheControl());
        assertEquals(null, approaches.getBody());
        assertEquals(null, bright.getBody());
    }

    private static FeedsController controller(SpaceWeatherFeed weather, LaunchesFeed launches, SolarActivityFeed solar,
                                              SatelliteElementsFeed satellites, AsteroidsFeed asteroids, CometsFeed comets) {
        return new FeedsController(weather, launches, solar, satellites, asteroids, comets, new AppProperties());
    }

    private static LaunchesReport.Launch launch(String id, boolean crewed) {
        return new LaunchesReport.Launch(id, "Falcon 9 | " + id, "2026-12-18T12:00:00Z", "SEC",
                new LaunchesReport.Status("Go", "Go for Launch"), "SpaceX", "Falcon 9 Block 5",
                "SLC-40", "Cape Canaveral SFS, FL, USA", id, "Communications",
                crewed ? "https://www.youtube.com/watch?v=crew" : null, crewed);
    }
}
