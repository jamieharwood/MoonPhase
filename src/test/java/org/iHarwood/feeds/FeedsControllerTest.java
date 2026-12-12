package org.iHarwood.feeds;

import org.iHarwood.MoonPhaseModule.GeomagneticForecast;
import org.iHarwood.config.AppProperties;
import org.junit.jupiter.api.Test;
import org.springframework.web.bind.annotation.GetMapping;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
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
        FeedsController controller = new FeedsController(feed, new AppProperties());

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
        FeedsController controller = new FeedsController(feed, new AppProperties());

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
        FeedsController controller = new FeedsController(feed, new AppProperties());

        var weather = controller.spaceWeather();
        var oval = controller.auroraOval();
        assertEquals(503, weather.getStatusCode().value());
        assertEquals(503, oval.getStatusCode().value());
        assertEquals("no-store", weather.getHeaders().getCacheControl());
        assertEquals("no-store", oval.getHeaders().getCacheControl());
        assertEquals(null, weather.getBody());
    }
}
