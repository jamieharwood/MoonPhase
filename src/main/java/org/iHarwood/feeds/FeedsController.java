package org.iHarwood.feeds;

import org.iHarwood.config.AppProperties;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.TimeUnit;

/**
 * Read-only JSON for the dashboard's space-weather strip. The envelope is the same for every
 * feed: {@code data}, {@code fetchedAt}, {@code stale}, {@code attribution}. These routes are
 * not part of the snapshot, history, or MCP APIs.
 */
@RestController
@ConditionalOnWebApplication
@ConditionalOnProperty(prefix = "app.feeds", name = "enabled", havingValue = "true", matchIfMissing = true)
public class FeedsController {

    static final String ATTRIBUTION = "Space weather data by NOAA SWPC";

    private final SpaceWeatherFeed feed;
    private final AppProperties.Feeds feeds;

    public FeedsController(SpaceWeatherFeed feed, AppProperties properties) {
        this.feed = feed;
        this.feeds = properties.getFeeds();
    }

    @GetMapping(value = "/api/space-weather", produces = "application/json")
    public ResponseEntity<Map<String, Object>> spaceWeather() {
        return envelope(feed.spaceWeather(), feeds.getSpaceWeatherTtl());
    }

    @GetMapping(value = "/api/aurora/oval", produces = "application/json")
    public ResponseEntity<Map<String, Object>> auroraOval() {
        return envelope(feed.auroraOval(), feeds.getAuroraOvalTtl());
    }

    private static <T> ResponseEntity<Map<String, Object>> envelope(Optional<FeedCache.Snapshot<T>> snapshot, Duration ttl) {
        if (snapshot.isEmpty()) {
            return ResponseEntity.status(503).cacheControl(CacheControl.noStore()).build();
        }
        FeedCache.Snapshot<T> value = snapshot.get();
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("data", value.value());
        body.put("fetchedAt", value.fetchedAt().toString());
        body.put("stale", value.stale());
        body.put("attribution", ATTRIBUTION);
        return ResponseEntity.ok()
                .header(HttpHeaders.CACHE_CONTROL, "public, max-age=" + halfTtlSeconds(ttl))
                .body(body);
    }

    /** Browsers and any shared cache may keep a response for half the fresh TTL. */
    static long halfTtlSeconds(Duration ttl) {
        long seconds = ttl == null ? 0 : ttl.toSeconds();
        return Math.max(0, seconds / 2);
    }
}
