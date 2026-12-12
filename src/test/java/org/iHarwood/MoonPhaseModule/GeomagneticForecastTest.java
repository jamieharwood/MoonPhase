package org.iHarwood.MoonPhaseModule;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GeomagneticForecastTest {

    private static final Instant NOW = Instant.parse("2026-12-12T11:00:00Z");
    private static final JsonMapper JSON = JsonMapper.shared();

    @Test
    void quietProductsAreAvailableAndNotAStorm() {
        GeomagneticForecast.Alert alert = GeomagneticForecast.parse(scales("0", "0"), forecast("""
                {"time_tag":"2026-12-12T09:00:00","kp":2.33,"observed":"estimated","noaa_scale":null},
                {"time_tag":"2026-12-12T12:00:00","kp":3.0,"observed":"predicted","noaa_scale":null}
                """), NOW);

        assertTrue(alert.available());
        assertFalse(alert.storm());
        assertEquals(0, alert.gScale());
        assertEquals(-1, alert.kp());
        assertNull(alert.windowStart());
    }

    @Test
    void currentBinAtKp5IsAnActiveG1() {
        GeomagneticForecast.Alert alert = GeomagneticForecast.parse(scales("0", "0"), forecast("""
                {"time_tag":"2026-12-12T09:00:00","kp":5.0,"observed":"estimated","noaa_scale":null},
                {"time_tag":"2026-12-12T18:00:00","kp":7.33,"observed":"predicted","noaa_scale":"G3"}
                """), NOW);

        assertTrue(alert.storm());
        assertTrue(alert.active());
        assertEquals(1, alert.gScale());
        assertEquals(5.0, alert.kp());
        assertEquals("2026-12-12T09:00:00Z", alert.windowStart());
        assertEquals("2026-12-12T12:00:00Z", alert.windowEnd());
    }

    @Test
    void futureBinIsAForecastAndPastStormIsIgnored() {
        GeomagneticForecast.Alert alert = GeomagneticForecast.parse(scales("0", "0"), forecast("""
                {"time_tag":"2026-12-12T03:00:00","kp":8.0,"observed":"observed","noaa_scale":"G4"},
                {"time_tag":"2026-12-12T15:00:00","kp":5.67,"observed":"predicted","noaa_scale":null}
                """), NOW);

        assertTrue(alert.storm());
        assertFalse(alert.active());
        assertEquals(1, alert.gScale());
        assertEquals(5.67, alert.kp(), 1e-9);
        assertEquals("2026-12-12T15:00:00Z", alert.windowStart());
    }

    @Test
    void kpJustUnder5IsNotAStorm() {
        GeomagneticForecast.Alert alert = GeomagneticForecast.parse(scales("0", "0"), forecast("""
                {"time_tag":"2026-12-12T12:00:00","kp":4.99,"observed":"predicted","noaa_scale":"none"}
                """), NOW);

        assertTrue(alert.available());
        assertFalse(alert.storm());
    }

    @Test
    void forecastGScaleAlertsWhenTheThreeHourFileIsQuiet() {
        GeomagneticForecast.Alert alert = GeomagneticForecast.parse(
                scales("0", "2"),
                forecast("""
                        {"time_tag":"2026-12-13T12:00:00","kp":4.33,"observed":"predicted","noaa_scale":null}
                        """),
                NOW);

        assertTrue(alert.storm());
        assertFalse(alert.active());
        assertEquals(2, alert.gScale());
        assertEquals(6.0, alert.kp());
        assertEquals("2026-12-13T00:00:00Z", alert.windowStart());
        assertEquals("2026-12-14T00:00:00Z", alert.windowEnd());
    }

    @Test
    void yesterdaysStormDoesNotAlert() {
        String scales = """
                {"-1":{"DateStamp":"2026-12-11","TimeStamp":"11:00:00","G":{"Scale":"5","Text":"extreme"}},
                 "0":{"DateStamp":"2026-12-12","TimeStamp":"11:00:00","G":{"Scale":"0","Text":"none"}},
                 "1":{"DateStamp":"2026-12-12","TimeStamp":"11:00:00","G":{"Scale":"0","Text":"none"}}}
                """;
        GeomagneticForecast.Alert alert = GeomagneticForecast.parse(scales, "[]", NOW);

        assertTrue(alert.available());
        assertFalse(alert.storm());
    }

    @Test
    void currentGScaleIsActiveEvenWithoutAKpBin() {
        GeomagneticForecast.Alert alert = GeomagneticForecast.parse(scales("3", "0"), null, NOW);

        assertTrue(alert.storm());
        assertTrue(alert.active());
        assertEquals(3, alert.gScale());
        assertEquals(7.0, alert.kp());
        assertEquals("2026-12-12T00:00:00Z", alert.windowStart());
    }

    @Test
    void dayScaleRaisesTheBinWhenTheyOverlap() {
        GeomagneticForecast.Alert alert = GeomagneticForecast.parse(scales("2", "0"), forecast("""
                {"time_tag":"2026-12-12T09:00:00","kp":5.33,"observed":"estimated","noaa_scale":null}
                """), NOW);

        assertTrue(alert.active());
        assertEquals(2, alert.gScale());
        assertEquals(5.33, alert.kp(), 1e-9);
        assertEquals("2026-12-12T09:00:00Z", alert.windowStart());
    }

    @Test
    void unreadableProductsAreUnavailable() {
        GeomagneticForecast.Alert alert = GeomagneticForecast.parse("not-json", "<html>", NOW);

        assertFalse(alert.available());
        assertFalse(alert.storm());
        assertNull(alert.windowStart());
    }

    @Test
    void alertRecordSerializesTheFieldsTheDashboardReads() throws Exception {
        GeomagneticForecast.Alert alert = GeomagneticForecast.parse(scales("1", "0"), "[]", NOW);
        JsonNode json = JSON.readTree(JSON.writeValueAsString(alert));

        assertTrue(json.path("available").asBoolean());
        assertTrue(json.path("storm").asBoolean());
        assertTrue(json.path("active").asBoolean());
        assertEquals(1, json.path("gScale").asInt());
        assertEquals(5.0, json.path("kp").asDouble());
        assertEquals("2026-12-12T00:00:00Z", json.path("windowStart").asString());
    }

    /** Key "0" is the current day. Key "2" carries the next day's G scale in this fixture. */
    private static String scales(String todayG, String forecastG) {
        return """
                {"0":{"DateStamp":"2026-12-12","TimeStamp":"11:00:00","G":{"Scale":"%s","Text":"x"}},
                 "1":{"DateStamp":"2026-12-12","TimeStamp":"11:00:00","G":{"Scale":"0","Text":"none"}},
                 "2":{"DateStamp":"2026-12-13","TimeStamp":"00:00:00","G":{"Scale":"%s","Text":"x"}},
                 "3":{"DateStamp":"2026-12-14","TimeStamp":"00:00:00","G":{"Scale":"0","Text":"none"}}}
                """.formatted(todayG, forecastG);
    }

    private static String forecast(String rows) {
        return "[" + rows + "]";
    }
}
