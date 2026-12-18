package org.iHarwood.visits;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

/** Pushes to a stand-in Loki on localhost. */
class LokiShipperTest {

    private final JsonMapper json = JsonMapper.shared();
    private final List<String> bodies = new ArrayList<>();
    private final List<String> auths = new ArrayList<>();
    private final AtomicInteger status = new AtomicInteger(204);
    private HttpServer server;

    private VisitProperties properties() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/loki/api/v1/push", exchange -> {
            bodies.add(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            auths.add(exchange.getRequestHeaders().getFirst("Authorization"));
            exchange.sendResponseHeaders(status.get(), -1);
            exchange.close();
        });
        server.start();
        VisitProperties p = new VisitProperties();
        p.getLoki().setUrl("http://127.0.0.1:" + server.getAddress().getPort());
        p.getLoki().setUser("123456");
        p.getLoki().setApiKey("glc_test");
        return p;
    }

    @AfterEach
    void stop() {
        if (server != null) server.stop(0);
    }

    private static VisitRecord visit(String event, String time) {
        return new VisitRecord(Instant.parse(time), event, Map.of("event", event));
    }

    @Test
    void visitsArePushedAsLokiStreamsWithBasicAuth() throws Exception {
        LokiShipper shipper = new LokiShipper(properties(), json);
        shipper.enqueue(visit("load", "2026-12-04T10:00:00Z"), "{\"event\":\"load\",\"country\":\"GB\"}");
        shipper.enqueue(visit("reload", "2026-12-04T10:00:05.5Z"), "{\"event\":\"reload\"}");
        shipper.flush();
        assertEquals(1, bodies.size());
        assertEquals("Basic " + Base64.getEncoder().encodeToString("123456:glc_test".getBytes()), auths.get(0));
        JsonNode streams = json.readTree(bodies.get(0)).get("streams");
        assertEquals(2, streams.size());
        JsonNode load = streams.get(0);
        assertEquals("orbitly", load.get("stream").get("service_name").asString());
        assertEquals("web", load.get("stream").get("source").asString());
        assertEquals("load", load.get("stream").get("event").asString());
        assertEquals("1796378400000000000", load.get("values").get(0).get(0).asString());
        assertEquals("{\"event\":\"load\",\"country\":\"GB\"}", load.get("values").get(0).get(1).asString());
        assertEquals("1796378405500000000", streams.get(1).get("values").get(0).get(0).asString());
        assertEquals(0, shipper.queued());
    }

    @Test
    void visitsWaitWhileLokiIsDownAndGoOnceItIsBack() throws Exception {
        LokiShipper shipper = new LokiShipper(properties(), json);
        status.set(503);
        shipper.enqueue(visit("load", "2026-12-04T10:00:00Z"), "{}");
        shipper.flush();
        assertEquals(1, shipper.queued());
        status.set(204);
        shipper.flush();
        assertEquals(0, shipper.queued());
        assertEquals(2, bodies.size());
    }

    @Test
    void badCredentialsDropTheBatchRatherThanRetryingForever() throws Exception {
        LokiShipper shipper = new LokiShipper(properties(), json);
        status.set(401);
        shipper.enqueue(visit("load", "2026-12-04T10:00:00Z"), "{}");
        shipper.flush();
        assertEquals(0, shipper.queued());
    }

    @Test
    void withoutLokiSettingsNothingIsQueued() {
        LokiShipper shipper = new LokiShipper(new VisitProperties(), json);
        shipper.enqueue(visit("load", "2026-12-04T10:00:00Z"), "{}");
        assertEquals(0, shipper.queued());
    }

    @Test
    void thePushPathIsAddedOnlyWhenMissing() {
        VisitProperties.Loki loki = new VisitProperties.Loki();
        loki.setUrl("https://logs-prod-012.grafana.net/");
        assertEquals("https://logs-prod-012.grafana.net/loki/api/v1/push", loki.pushUrl());
        loki.setUrl("https://logs-prod-012.grafana.net/loki/api/v1/push");
        assertEquals("https://logs-prod-012.grafana.net/loki/api/v1/push", loki.pushUrl());
    }
}
