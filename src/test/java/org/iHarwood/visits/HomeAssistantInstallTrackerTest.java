package org.iHarwood.visits;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** One Loki line per Home Assistant install, version and UTC day — not one per 15-minute poll. */
class HomeAssistantInstallTrackerTest {

    private static final String V14 = "OrbitlyHomeAssistant/1.4.2 (+https://getorbitly.app)";
    private static final String V15 = "OrbitlyHomeAssistant/1.5.0 (+https://getorbitly.app)";
    private static final Instant NOON = Instant.parse("2026-12-18T12:00:00Z");

    private final JsonMapper json = JsonMapper.shared();
    private final List<String> bodies = new ArrayList<>();
    private HttpServer server;
    private VisitProperties properties;
    private LokiShipper shipper;
    private HomeAssistantInstallTracker tracker;
    private ListAppender<ILoggingEvent> logs;

    @BeforeEach
    void setUp() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/loki/api/v1/push", exchange -> {
            bodies.add(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            exchange.sendResponseHeaders(204, -1);
            exchange.close();
        });
        server.start();
        properties = new VisitProperties();
        properties.getLoki().setUrl("http://127.0.0.1:" + server.getAddress().getPort());
        properties.getLoki().setUser("123456");
        properties.getLoki().setApiKey("glc_test");
        shipper = new LokiShipper(properties, json);
        tracker = new HomeAssistantInstallTracker(properties, shipper, json);
        logs = new ListAppender<>();
        logs.start();
        ((Logger) LoggerFactory.getLogger("orbitly.visits")).addAppender(logs);
    }

    @AfterEach
    void tearDown() {
        ((Logger) LoggerFactory.getLogger("orbitly.visits")).detachAppender(logs);
        if (server != null) server.stop(0);
    }

    @Test
    void oneRecordPerVisitorAndVersionPerDayIsLoggedAndShipped() throws Exception {
        assertTrue(tracker.observe(request("/api/data", V14, "81.2.69.160"), NOON));
        assertFalse(tracker.observe(request("/api/sky-events", V14, "81.2.69.160"), NOON.plusSeconds(900)));
        assertTrue(tracker.observe(request("/api/data", V15, "81.2.69.160"), NOON.plusSeconds(1800)));
        assertTrue(tracker.observe(request("/api/data", V14, "203.0.113.8"), NOON));
        assertTrue(tracker.observe(request("/api/data", V14, "81.2.69.160"), Instant.parse("2026-12-19T00:05:00Z")));

        assertEquals(4, shipper.queued());
        shipper.flush();
        assertEquals(1, bodies.size());
        JsonNode streams = json.readTree(bodies.get(0)).get("streams");
        assertEquals(1, streams.size());
        JsonNode stream = streams.get(0).get("stream");
        assertEquals("orbitly", stream.get("service_name").asString());
        assertEquals("ha", stream.get("source").asString());
        assertEquals("active", stream.get("event").asString());
        assertEquals(4, streams.get(0).get("values").size());

        List<JsonNode> lines = new ArrayList<>();
        for (JsonNode value : streams.get(0).get("values")) {
            lines.add(json.readTree(value.get(1).asString()));
        }
        assertEquals(2, lines.stream().filter(line -> "1.4.2".equals(line.get("version").asString())
                && "2026-12-18T12:00:00Z".equals(line.get("time").asString())).count());
        assertTrue(lines.stream().anyMatch(line -> "1.5.0".equals(line.get("version").asString())));
        assertTrue(lines.stream().anyMatch(line -> "2026-12-19T00:05:00Z".equals(line.get("time").asString())));
        for (JsonNode line : lines) {
            assertEquals(16, line.get("visitor").asString().length());
            assertEquals("unknown", line.get("country").asString());
            assertFalse(line.toString().contains("81.2.69.160"));
            assertFalse(line.toString().contains("203.0.113.8"));
            assertFalse(line.toString().contains("OrbitlyHomeAssistant"));
        }
        assertEquals(4, logs.list.size());
        for (ILoggingEvent event : logs.list) {
            assertFalse(event.getFormattedMessage().contains("81.2.69.160"));
            assertFalse(event.getFormattedMessage().contains("203.0.113.8"));
            assertFalse(event.getFormattedMessage().contains("OrbitlyHomeAssistant"));
        }
    }

    @Test
    void theSameInstallBehindCloudflareIsOneVisitor() {
        MockHttpServletRequest first = request("/api/data", V14, "172.18.0.5");
        first.addHeader("CF-Connecting-IP", "81.2.69.160");
        MockHttpServletRequest again = request("/api/sky-events", V14, "172.18.0.9");
        again.addHeader("CF-Connecting-IP", "81.2.69.160");
        assertTrue(tracker.observe(first, NOON));
        assertFalse(tracker.observe(again, NOON.plusSeconds(900)));
        assertEquals(1, shipper.queued());
    }

    @Test
    void theFilterRecordsTheInstallAndStillCallsTheApi() throws Exception {
        HomeAssistantInstallFilter filter = new HomeAssistantInstallFilter(properties, shipper, json);
        AtomicBoolean reached = new AtomicBoolean();
        MockHttpServletResponse response = new MockHttpServletResponse();
        filter.doFilter(request("/api/data", V14, "81.2.69.160"), response, (req, res) -> reached.set(true));
        assertTrue(reached.get());
        assertEquals(1, shipper.queued());

        reached.set(false);
        filter.doFilter(request("/api/launches", V14, "81.2.69.160"), response, (req, res) -> reached.set(true));
        assertTrue(reached.get());
        assertEquals(1, shipper.queued());
    }

    @Test
    void browsersAndOtherPathsAreIgnored() {
        assertFalse(tracker.observe(request("/api/data", "Mozilla/5.0", "81.2.69.160"), NOON));
        assertFalse(tracker.observe(request("/api/hello", V14, "81.2.69.160"), NOON));
        assertFalse(tracker.observe(request("/api/launches", V14, "81.2.69.160"), NOON));
        assertFalse(tracker.observe(request("/api/data/", V14, "81.2.69.160"), NOON));
        assertEquals(0, shipper.queued());
        assertEquals(0, logs.list.size());
    }

    @Test
    void recordingOffShipsNothing() {
        properties.setEnabled(false);
        assertFalse(tracker.observe(request("/api/data", V14, "81.2.69.160"), NOON));
        assertEquals(0, shipper.queued());
        assertEquals(0, logs.list.size());
    }

    @Test
    void withoutLokiTheDailyRecordIsLoggedButNotQueued() {
        VisitProperties local = new VisitProperties();
        LokiShipper quiet = new LokiShipper(local, json);
        HomeAssistantInstallTracker offline = new HomeAssistantInstallTracker(local, quiet, json);
        assertTrue(offline.observe(request("/api/data", V14, "81.2.69.160"), NOON));
        assertFalse(offline.observe(request("/api/data", V14, "81.2.69.160"), NOON.plusSeconds(900)));
        assertEquals(0, quiet.queued());
        assertEquals(1, logs.list.size());
        assertTrue(logs.list.get(0).getFormattedMessage().contains("\"version\":\"1.4.2\""));
    }

    @Test
    void countryComesFromCloudflareTheSameWayAsAWebVisit() throws Exception {
        MockHttpServletRequest cloudflare = request("/api/data", V14, "172.18.0.5");
        cloudflare.addHeader("CF-Connecting-IP", "81.2.69.160");
        cloudflare.addHeader("CF-IPCountry", "gb");
        assertTrue(tracker.observe(cloudflare, NOON));

        MockHttpServletRequest home = request("/api/data", V14, "192.168.86.20");
        assertTrue(tracker.observe(home, NOON));

        MockHttpServletRequest unknownCountry = request("/api/sky-events", V15, "203.0.113.8");
        unknownCountry.addHeader("CF-IPCountry", "XX");
        assertTrue(tracker.observe(unknownCountry, NOON));

        assertEquals(3, logs.list.size());
        JsonNode gb = json.readTree(logs.list.get(0).getFormattedMessage());
        JsonNode local = json.readTree(logs.list.get(1).getFormattedMessage());
        JsonNode unknown = json.readTree(logs.list.get(2).getFormattedMessage());
        assertEquals("GB", gb.get("country").asString());
        assertEquals("local", local.get("country").asString());
        assertEquals("unknown", unknown.get("country").asString());
        for (ILoggingEvent event : logs.list) {
            String message = event.getFormattedMessage();
            assertFalse(message.contains("81.2.69.160"));
            assertFalse(message.contains("192.168.86.20"));
            assertFalse(message.contains("203.0.113.8"));
            assertFalse(message.contains("OrbitlyHomeAssistant"));
        }
    }

    private static MockHttpServletRequest request(String path, String userAgent, String ip) {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", path);
        request.setRemoteAddr(ip);
        request.addHeader("User-Agent", userAgent);
        return request;
    }
}
