package org.iHarwood.mcp;

import org.iHarwood.AstronomicalDataService;
import org.iHarwood.AstronomicalSnapshot;
import org.iHarwood.HistoryService;
import org.iHarwood.Main;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/** Unit tests for the MCP tool surface and its optional bearer-token guard. */
class AstronomyMcpToolsTest {

    private AstronomicalDataService dataService;
    private HistoryService historyService;
    private Main main;

    private static AstronomicalSnapshot sampleSnapshot() {
        return AstronomicalSnapshot.builder()
                .moonPhaseName("Full Moon")
                .moonIlluminationPercent(99)
                .moonPhaseIcon("12345")
                .moonAsciiArt(new String[]{"(  )"})
                .moonAgeDays(15)
                .daysUntilFullMoon(0)
                .moonDistanceKm(384_400)
                .daylightHours(8.1)
                .lastUpdated("2026-11-22T12:01:00Z")
                .build();
    }

    @BeforeEach
    void setUp() {
        dataService = mock(AstronomicalDataService.class);
        historyService = mock(HistoryService.class);
        main = mock(Main.class);
    }

    private AstronomyMcpTools tools(boolean historyEnabled) {
        return new AstronomyMcpTools(dataService,
                historyEnabled ? Optional.of(historyService) : Optional.empty(), main);
    }

    @Test
    void currentData_dropsDisplayOnlyFields() {
        when(dataService.getLatestSnapshot()).thenReturn(sampleSnapshot());
        Map<String, Object> view = tools(false).getCurrentAstronomicalData();
        assertEquals("Full Moon", view.get("moonPhaseName"));
        assertEquals(8.1, view.get("daylightHours"));
        assertFalse(view.containsKey("moonAsciiArt"));
        assertFalse(view.containsKey("moonPhaseIcon"));
        assertTrue(view.containsKey("lastUpdated"));
    }

    @Test
    void currentData_beforeFirstUpdate_isAToolError() {
        when(dataService.getLatestSnapshot()).thenReturn(null);
        assertThrows(IllegalStateException.class, () -> tools(false).getCurrentAstronomicalData());
        assertThrows(IllegalStateException.class, () -> tools(false).getMoonPhase());
    }

    @Test
    void moonPhase_returnsOnlyMoonFields() {
        when(dataService.getLatestSnapshot()).thenReturn(sampleSnapshot());
        Map<String, Object> moon = tools(false).getMoonPhase();
        assertEquals(Set.of("moonPhaseName", "moonIlluminationPercent", "moonAgeDays",
                "daysUntilFullMoon", "moonDistanceKm", "lastUpdated"), moon.keySet());
        assertEquals(99, moon.get("moonIlluminationPercent"));
    }

    @Test
    void meteorShowers_listsTheCalendarWithoutDrawingData() {
        Map<String, Object> result = tools(false).getMeteorShowers("2026-08-12");
        assertEquals("2026-08-12", result.get("asOf"));
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> showers = (List<Map<String, Object>>) result.get("showers");
        assertFalse(showers.isEmpty());
        Map<String, Object> perseids = showers.stream()
                .filter(s -> "perseids".equals(s.get("id"))).findFirst().orElseThrow();
        assertEquals("peaking", perseids.get("status"));
        assertTrue(perseids.containsKey("zhr"));
        assertTrue(perseids.containsKey("moonRating"));
        assertFalse(perseids.containsKey("guideStars"));
        assertNotNull(result.get("attribution"));
        verifyNoInteractions(main, dataService);
    }

    @Test
    void meteorShowers_defaultsToTodayAndRejectsBadDates() {
        Map<String, Object> result = tools(false).getMeteorShowers(null);
        assertEquals(java.time.LocalDate.now(ZoneOffset.UTC).toString(), result.get("asOf"));
        assertThrows(IllegalArgumentException.class, () -> tools(false).getMeteorShowers("2026-13-01"));
        assertThrows(IllegalArgumentException.class, () -> tools(false).getMeteorShowers("1899-12-31"));
    }

    @Test
    void tides_reportsTheMonthAndNextSpringAndNeap() {
        Map<String, Object> result = tools(false).getTides("2026-12-12", null, null);
        @SuppressWarnings("unchecked")
        Map<String, Object> current = (Map<String, Object>) result.get("current");
        assertTrue(((String) current.get("time")).startsWith("2026-12-12T12:00"));
        double index = ((Number) current.get("tidalIndex")).doubleValue();
        assertTrue(index > 0.3 && index < 2.0, "index " + index);
        assertTrue(List.of("spring", "neap", "moderate").contains(current.get("regime")));
        assertTrue(((String) result.get("nextSpring")).compareTo("2026-12-12T12:00") > 0);
        assertTrue(((String) result.get("nextNeap")).compareTo("2026-12-12T12:00") > 0);
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> month = (List<Map<String, Object>>) result.get("month");
        assertTrue(month.size() >= 28 && month.size() <= AstronomyMcpTools.TIDE_CURVE_POINTS, "size " + month.size());
        assertFalse(result.containsKey("place"));
        assertEquals(AstronomyMcpTools.TIDE_NOTE, result.get("note"));
        verifyNoInteractions(main, dataService);
    }

    @Test
    void tides_withAPlaceGivesHighAndLowWaters() {
        Map<String, Object> result = tools(false).getTides("2026-12-12", 51.48, 0.0);
        @SuppressWarnings("unchecked")
        Map<String, Object> place = (Map<String, Object>) result.get("place");
        assertNotNull(place);
        assertTrue(List.of("high", "low", "rising", "falling").contains(place.get("state")));
        assertTrue(((String) place.get("nextHigh")).compareTo("2026-12-12T12:00") > 0);
        assertTrue(((String) place.get("nextLow")).compareTo("2026-12-12T12:00") > 0);
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> day = (List<Map<String, Object>>) place.get("utcDay");
        assertTrue(day.size() >= 3 && day.size() <= 5, "tides in a day: " + day.size());
        assertTrue(day.stream().allMatch(t -> ((String) t.get("time")).startsWith("2026-12-12")));
    }

    @Test
    void tides_rejectsHalfAPlaceAndOutOfRangeValues() {
        assertThrows(IllegalArgumentException.class, () -> tools(false).getTides(null, 51.0, null));
        assertThrows(IllegalArgumentException.class, () -> tools(false).getTides(null, null, 0.0));
        assertThrows(IllegalArgumentException.class, () -> tools(false).getTides(null, 91.0, 0.0));
        assertThrows(IllegalArgumentException.class, () -> tools(false).getTides(null, 0.0, 181.0));
        assertThrows(IllegalArgumentException.class, () -> tools(false).getTides("2101-01-01", null, null));
    }

    @Test
    void dataForDate_computesAtNoonUtc() {
        when(main.calculateSnapshotForDate(any())).thenReturn(sampleSnapshot());
        tools(false).getAstronomicalDataForDate(" 2027-03-20 ");
        verify(main).calculateSnapshotForDate(
                ZonedDateTime.of(2027, 3, 20, 12, 0, 0, 0, ZoneOffset.UTC));
    }

    @Test
    void dataForDate_rejectsBadOrOutOfRangeDates() {
        AstronomyMcpTools t = tools(false);
        assertThrows(IllegalArgumentException.class, () -> t.getAstronomicalDataForDate("20/03/2027"));
        assertThrows(IllegalArgumentException.class, () -> t.getAstronomicalDataForDate(null));
        assertThrows(IllegalArgumentException.class, () -> t.getAstronomicalDataForDate("1899-12-31"));
        assertThrows(IllegalArgumentException.class, () -> t.getAstronomicalDataForDate("2101-01-01"));
        verifyNoInteractions(main);
    }

    @Test
    void metricHistory_requiresHistoryAndValidMetric() {
        assertThrows(IllegalStateException.class,
                () -> tools(false).getMetricHistory("daylightHours", 10));
        assertThrows(IllegalArgumentException.class,
                () -> tools(true).getMetricHistory("notAMetric", 10));
    }

    @Test
    void metricHistory_clampsLimitAndDefaultsTo60() {
        List<Map<String, Object>> points = List.of(Map.of("timestamp", "22 Nov 12:01", "value", 8.1));
        when(historyService.getHistory(any(), anyInt())).thenReturn(points);
        AstronomyMcpTools t = tools(true);
        assertSame(points, t.getMetricHistory("daylightHours", null));
        t.getMetricHistory("daylightHours", 10_000);
        t.getMetricHistory("daylightHours", -5);
        verify(historyService).getHistory("daylightHours", 60);
        verify(historyService).getHistory("daylightHours", 500);
        verify(historyService).getHistory("daylightHours", 1);
    }

    @Test
    void listMetrics_reportsHistoryFlag() {
        Map<String, Object> result = tools(false).listHistoryMetrics();
        assertEquals(false, result.get("historyEnabled"));
        assertTrue(((Set<?>) result.get("metrics")).contains("moonIlluminationPercent"));
    }

    @Test
    void serviceStatus_reflectsSnapshotAvailability() {
        when(dataService.getLatestSnapshot()).thenReturn(null);
        assertEquals(false, tools(true).getServiceStatus().get("dataAvailable"));
        when(dataService.getLatestSnapshot()).thenReturn(sampleSnapshot());
        Map<String, Object> status = tools(true).getServiceStatus();
        assertEquals(true, status.get("dataAvailable"));
        assertEquals(true, status.get("historyEnabled"));
    }

    @Test
    void authFilter_acceptsOnlyMatchingBearerToken() throws Exception {
        McpAuthFilter filter = new McpAuthFilter("s3cret");

        MockHttpServletResponse denied = new MockHttpServletResponse();
        MockFilterChain deniedChain = new MockFilterChain();
        filter.doFilter(new MockHttpServletRequest("POST", "/mcp"), denied, deniedChain);
        assertEquals(401, denied.getStatus());
        assertNull(deniedChain.getRequest());

        MockHttpServletRequest wrong = new MockHttpServletRequest("POST", "/mcp");
        wrong.addHeader("Authorization", "Bearer nope");
        MockHttpServletResponse wrongResp = new MockHttpServletResponse();
        filter.doFilter(wrong, wrongResp, new MockFilterChain());
        assertEquals(401, wrongResp.getStatus());

        MockHttpServletRequest ok = new MockHttpServletRequest("POST", "/mcp");
        ok.addHeader("Authorization", "Bearer s3cret");
        MockFilterChain okChain = new MockFilterChain();
        filter.doFilter(ok, new MockHttpServletResponse(), okChain);
        assertNotNull(okChain.getRequest());
    }
}
