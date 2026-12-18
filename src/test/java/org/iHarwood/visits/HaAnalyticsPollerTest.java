package org.iHarwood.visits;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** One Home Assistant Analytics line per UTC day, and a missed fetch does not take the app down. */
class HaAnalyticsPollerTest {

    private static final String BODY = """
            {"hacs":{"total":100,"versions":{"2.0.0":100}},
             "orbitly":{"total":7,"versions":{"1.4.2":5,"1.5.0":2}}}
            """;
    private static final Instant MORNING = Instant.parse("2026-12-18T04:20:00Z");

    private final JsonMapper json = JsonMapper.shared();
    private final List<String> pushed = new ArrayList<>();
    private final AtomicInteger hits = new AtomicInteger();
    private final AtomicInteger status = new AtomicInteger(200);
    private HttpServer analytics;
    private HttpServer loki;
    private VisitProperties properties;
    private LokiShipper shipper;

    @BeforeEach
    void setUp() throws Exception {
        analytics = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        analytics.createContext("/custom_integrations.json", exchange -> {
            hits.incrementAndGet();
            byte[] bytes = (status.get() == 200 ? BODY : "nope").getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(status.get(), bytes.length);
            exchange.getResponseBody().write(bytes);
            exchange.close();
        });
        analytics.start();
        loki = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        loki.createContext("/loki/api/v1/push", exchange -> {
            pushed.add(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            exchange.sendResponseHeaders(204, -1);
            exchange.close();
        });
        loki.start();
        properties = new VisitProperties();
        properties.getLoki().setUrl("http://127.0.0.1:" + loki.getAddress().getPort());
        properties.getLoki().setUser("123456");
        properties.getLoki().setApiKey("glc_test");
        shipper = new LokiShipper(properties, json);
    }

    @AfterEach
    void tearDown() {
        if (analytics != null) analytics.stop(0);
        if (loki != null) loki.stop(0);
    }

    @Test
    void oneHacsRecordPerDayCarriesTheActiveCountAndVersions() throws Exception {
        HaAnalyticsPoller poller = poller(properties, shipper);
        assertTrue(poller.poll(MORNING));
        assertEquals(false, poller.poll(MORNING.plusSeconds(3600)));
        assertEquals(1, hits.get());
        shipper.flush();
        JsonNode stream = json.readTree(pushed.get(0)).get("streams").get(0);
        assertEquals("orbitly", stream.get("stream").get("service_name").asString());
        assertEquals("hacs", stream.get("stream").get("source").asString());
        assertEquals("daily", stream.get("stream").get("event").asString());
        JsonNode line = json.readTree(stream.get("values").get(0).get(1).asString());
        assertEquals("2026-12-18T04:20:00Z", line.get("time").asString());
        assertEquals(7, line.get("ha_analytics_active").asInt());
        assertEquals(5, line.get("versions").get("1.4.2").asInt());
        assertEquals(2, line.get("versions").get("1.5.0").asInt());
        assertTrue(line.get("hacs") == null || line.get("hacs").isMissingNode());
    }

    @Test
    void aMissingOrbitlyEntryShipsZero() throws Exception {
        analytics.removeContext("/custom_integrations.json");
        analytics.createContext("/custom_integrations.json", exchange -> {
            hits.incrementAndGet();
            byte[] bytes = "{\"hacs\":{\"total\":3,\"versions\":{}}}".getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, bytes.length);
            exchange.getResponseBody().write(bytes);
            exchange.close();
        });
        HaAnalyticsPoller poller = poller(properties, shipper);
        assertTrue(poller.poll(MORNING));
        shipper.flush();
        JsonNode line = json.readTree(json.readTree(pushed.get(0)).get("streams").get(0).get("values").get(0).get(1).asString());
        assertEquals(0, line.get("ha_analytics_active").asInt());
        assertTrue(line.get("versions").isObject());
        assertEquals(0, line.get("versions").size());
    }

    @Test
    void aNetworkErrorIsSwallowedAndTheNextAttemptCanStillShip() {
        status.set(503);
        HaAnalyticsPoller poller = poller(properties, shipper);
        assertDoesNotThrow(() -> poller.poll(MORNING));
        assertEquals(0, shipper.queued());
        status.set(200);
        assertTrue(poller.poll(MORNING.plusSeconds(60)));
        assertEquals(1, shipper.queued());
    }

    @Test
    void withoutLokiOrWithRecordingOffTheAnalyticsSiteIsNotCalled() {
        VisitProperties quiet = new VisitProperties();
        HaAnalyticsPoller unconfigured = poller(quiet, new LokiShipper(quiet, json));
        assertEquals(false, unconfigured.poll(MORNING));
        properties.setEnabled(false);
        HaAnalyticsPoller disabled = poller(properties, shipper);
        assertEquals(false, disabled.poll(MORNING));
        assertEquals(0, hits.get());
        assertEquals(0, shipper.queued());
    }

    private HaAnalyticsPoller poller(VisitProperties visitProperties, LokiShipper lokiShipper) {
        URI uri = URI.create("http://127.0.0.1:" + analytics.getAddress().getPort() + "/custom_integrations.json");
        return new HaAnalyticsPoller(visitProperties, lokiShipper, json, uri);
    }
}
