package org.iHarwood.meteors;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.format.annotation.DateTimeFormat;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Function;

/**
 * {@code GET /api/meteor-showers}. Calculated on this server from the IMO / IAU shower
 * list and Orbitly's lunar phase. No external feed and no API key. {@code date} defaults
 * to today (UTC) and is clamped to 1900-01-01..2100-12-31.
 */
@RestController
@ConditionalOnWebApplication
public class MeteorShowersController {

    static final String ATTRIBUTION =
            "Shower parameters by the IMO and the IAU Meteor Data Center. Moonlight by Orbitly.";

    static final Duration CACHE_TTL = Duration.ofMinutes(30);
    /** Browser cache for today's report: half an hour, matching the in-memory hold. */
    static final long TODAY_MAX_AGE_SECONDS = 1800;
    /** A past or future date does not change, so browsers may keep it for a day. */
    static final long OTHER_MAX_AGE_SECONDS = 86400;

    private final Clock clock;
    private final MeteorShowerCache cache;

    @Autowired
    public MeteorShowersController() {
        this(Clock.systemUTC(), MeteorShowerCalendar::report);
    }

    MeteorShowersController(Clock clock, Function<LocalDate, MeteorShowerCalendar.Report> source) {
        this.clock = clock;
        this.cache = new MeteorShowerCache(source, clock, CACHE_TTL);
    }

    @GetMapping(value = "/api/meteor-showers", produces = "application/json")
    public ResponseEntity<Map<String, Object>> meteorShowers(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        LocalDate today = LocalDate.now(clock.withZone(ZoneOffset.UTC));
        LocalDate day = MeteorShowerCalendar.clamp(date == null ? today : date);
        MeteorShowerCache.Result result = cache.load(day);
        if (result == null) {
            return ResponseEntity.status(503).cacheControl(CacheControl.noStore()).build();
        }
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("data", result.report());
        body.put("fetchedAt", Instant.now(clock).toString());
        body.put("stale", result.stale());
        body.put("attribution", ATTRIBUTION);
        long maxAge = result.stale() ? 60 : (day.equals(today) ? TODAY_MAX_AGE_SECONDS : OTHER_MAX_AGE_SECONDS);
        return ResponseEntity.ok()
                .header(HttpHeaders.CACHE_CONTROL, "public, max-age=" + maxAge)
                .body(body);
    }
}
