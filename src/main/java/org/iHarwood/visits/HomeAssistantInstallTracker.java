package org.iHarwood.visits;

import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/**
 * Records a Home Assistant install the first time each UTC day that {@code /api/data} or
 * {@code /api/sky-events} is polled with {@code OrbitlyHomeAssistant/<version>}. The integration
 * polls both every 15 minutes; one line per install, version and day is enough for daily active
 * installs and the version split, and it keeps Loki (and the application log) small.
 *
 * <p>The visitor id is {@link VisitorIds}: a daily-salted hash of the client address and the user
 * agent. The address itself is not stored. Country comes from Cloudflare's {@code CF-IPCountry}
 * the same way as a web visit ({@link VisitRecord#countryOf}).
 */
final class HomeAssistantInstallTracker {

    private static final Logger visits = LoggerFactory.getLogger("orbitly.visits");

    private final VisitProperties properties;
    private final LokiShipper shipper;
    private final JsonMapper json;
    private final VisitorIds ids = new VisitorIds();
    private final Set<String> seen = new HashSet<>();
    private LocalDate seenDay;

    HomeAssistantInstallTracker(VisitProperties properties, LokiShipper shipper, JsonMapper json) {
        this.properties = properties;
        this.shipper = shipper;
        this.json = json;
    }

    /** @return true when this call was the day's first sighting of that install and version */
    boolean observe(HttpServletRequest request, Instant now) {
        if (!properties.isEnabled() || request == null || now == null) return false;
        if (!tracks(request)) return false;
        String userAgent = header(request, "User-Agent");
        HomeAssistantUserAgent.Parsed parsed = HomeAssistantUserAgent.parse(userAgent);
        if (parsed == null) return false;

        LocalDate day = LocalDate.ofInstant(now, ZoneOffset.UTC);
        String visitor = ids.idFor(VisitRecord.clientIp(request), userAgent, day);
        if (!mark(day, visitor, parsed.version())) return false;

        Map<String, Object> fields = new LinkedHashMap<>();
        fields.put("time", now.toString());
        fields.put("visitor", visitor);
        fields.put("version", parsed.version());
        fields.put("country", VisitRecord.countryOf(request));
        String line = json.writeValueAsString(fields);
        visits.info("{}", line);
        shipper.enqueue("ha", "active", now, line);
        return true;
    }

    static boolean tracks(HttpServletRequest request) {
        String path = path(request);
        return "/api/data".equals(path) || "/api/sky-events".equals(path);
    }

    private boolean mark(LocalDate day, String visitor, String version) {
        synchronized (seen) {
            if (!day.equals(seenDay)) {
                seen.clear();
                seenDay = day;
            }
            return seen.add(visitor + "\n" + version);
        }
    }

    private static String path(HttpServletRequest request) {
        String uri = request.getRequestURI();
        if (uri == null) return "";
        String context = request.getContextPath();
        if (context != null && !context.isEmpty() && uri.startsWith(context)) {
            uri = uri.substring(context.length());
        }
        return uri;
    }

    private static String header(HttpServletRequest request, String name) {
        String value = request.getHeader(name);
        return value == null ? "" : value.trim();
    }
}
