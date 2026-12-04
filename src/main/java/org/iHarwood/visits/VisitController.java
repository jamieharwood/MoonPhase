package org.iHarwood.visits;

import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.util.Map;

/**
 * {@code POST /api/hello}: the dashboard reports each page load or refresh here; the record is
 * logged and queued for Grafana Cloud Loki ({@link LokiShipper}). Always answers 204, so a
 * visitor never sees an error from analytics.
 *
 * <p>The path is deliberately neutral: tracker blockers (VPN apps' "threat protection", ad
 * blockers) drop requests to analytics-looking paths such as {@code /api/visit}, which is still
 * accepted for pages loaded before the rename.
 */
@RestController
@ConditionalOnWebApplication
public class VisitController {

    private static final Logger visits = LoggerFactory.getLogger("orbitly.visits");
    private static final int MAX_BODY = 4096;

    private final VisitProperties properties;
    private final VisitorIds ids = new VisitorIds();
    private final LokiShipper shipper;
    private final JsonMapper json;

    public VisitController(VisitProperties properties, LokiShipper shipper, JsonMapper json) {
        this.properties = properties;
        this.shipper = shipper;
        this.json = json;
    }

    @PostMapping({"/api/hello", "/api/visit"})
    public ResponseEntity<Void> visit(@RequestBody(required = false) String body, HttpServletRequest request) {
        if (!properties.isEnabled()) return ResponseEntity.noContent().build();
        Map<String, Object> fields = Map.of();
        if (body != null && !body.isBlank() && body.length() <= MAX_BODY) {
            try {
                fields = json.readValue(body, new TypeReference<Map<String, Object>>() {});
            } catch (RuntimeException e) {
                // a malformed body still counts as a visit, with only the server's details
            }
        }
        VisitRecord record = VisitRecord.from(request, fields, ids, Instant.now());
        if (record != null) {
            String line = json.writeValueAsString(record.fields());
            visits.info("{}", line);
            shipper.enqueue(record, line);
        }
        return ResponseEntity.noContent().build();
    }
}
