package org.iHarwood.feeds;

import org.iHarwood.config.AppProperties;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Read-only JSON for the dashboard's space-weather strip, solar activity card, upcoming
 * launches, station elements, close approaches, and bright comets. The envelope is the same
 * for every feed: {@code data}, {@code fetchedAt}, {@code stale}, {@code attribution}. These
 * routes are not part of the snapshot, history, or MCP APIs.
 */
@RestController
@ConditionalOnWebApplication
@ConditionalOnProperty(prefix = "app.feeds", name = "enabled", havingValue = "true", matchIfMissing = true)
public class FeedsController {

    static final String ATTRIBUTION = "Space weather data by NOAA SWPC";
    static final String LAUNCH_ATTRIBUTION = "Launch data by The Space Devs";
    static final String SOLAR_ATTRIBUTION = "Solar data by NOAA SWPC";
    static final String SOLAR_ATTRIBUTION_DONKI = "Solar data by NOAA SWPC & NASA DONKI";
    static final String SATELLITE_ATTRIBUTION = "Orbital elements by CelesTrak";
    static final String ASTEROID_ATTRIBUTION = "Close-approach data by NASA/JPL CNEOS";
    static final String COMET_ATTRIBUTION = "Comet observations by COBS";

    /** {@code GET /api/launches} when {@code limit} is omitted. */
    static final int LAUNCH_LIMIT_DEFAULT = 8;
    static final int LAUNCH_LIMIT_MIN = 1;
    static final int LAUNCH_LIMIT_MAX = 10;

    /** {@code GET /api/asteroids} when {@code max} is omitted, and the clamp around that default. */
    static final int ASTEROID_MAX_DEFAULT = 8;
    static final int ASTEROID_MAX_MIN = 1;
    static final int ASTEROID_MAX_MAX = 20;

    private final SpaceWeatherFeed feed;
    private final LaunchesFeed launches;
    private final SolarActivityFeed solar;
    private final SatelliteElementsFeed satellites;
    private final AsteroidsFeed asteroids;
    private final CometsFeed comets;
    private final AppProperties.Feeds feeds;

    public FeedsController(SpaceWeatherFeed feed, LaunchesFeed launches, SolarActivityFeed solar,
                           SatelliteElementsFeed satellites, AsteroidsFeed asteroids, CometsFeed comets,
                           AppProperties properties) {
        this.feed = feed;
        this.launches = launches;
        this.solar = solar;
        this.satellites = satellites;
        this.asteroids = asteroids;
        this.comets = comets;
        this.feeds = properties.getFeeds();
    }

    @GetMapping(value = "/api/space-weather", produces = "application/json")
    public ResponseEntity<Map<String, Object>> spaceWeather() {
        return envelope(feed.spaceWeather(), feeds.getSpaceWeatherTtl(), ATTRIBUTION);
    }

    @GetMapping(value = "/api/aurora/oval", produces = "application/json")
    public ResponseEntity<Map<String, Object>> auroraOval() {
        return envelope(feed.auroraOval(), feeds.getAuroraOvalTtl(), ATTRIBUTION);
    }

    /**
     * GOES X-ray, the monthly sunspot number, and a future Earth-directed CME when DONKI is
     * configured. The browser cache is half the 10-minute X-ray TTL ({@code max-age=300}).
     * Attribution names DONKI only when a NASA API key is configured.
     */
    @GetMapping(value = "/api/solar-activity", produces = "application/json")
    public ResponseEntity<Map<String, Object>> solarActivity() {
        Optional<FeedCache.Snapshot<SolarActivityReport.Report>> snapshot = solar.activity();
        if (snapshot.isEmpty()) {
            return ResponseEntity.status(503).cacheControl(CacheControl.noStore()).build();
        }
        String attribution = snapshot.get().value().donkiConfigured() ? SOLAR_ATTRIBUTION_DONKI : SOLAR_ATTRIBUTION;
        return envelope(snapshot, feeds.getSolarXrayTtl(), attribution);
    }

    /**
     * Upcoming launches. {@code limit} defaults to 8 and is clamped to 1–10. The cached list
     * is the ten Launch Library returned; {@code nextCrewed} is chosen from that full list.
     */
    @GetMapping(value = "/api/launches", produces = "application/json")
    public ResponseEntity<Map<String, Object>> launches(@RequestParam(value = "limit", required = false) Integer limit) {
        Optional<FeedCache.Snapshot<LaunchesReport.Page>> snapshot = launches.upcoming();
        if (snapshot.isEmpty()) {
            return ResponseEntity.status(503).cacheControl(CacheControl.noStore()).build();
        }
        FeedCache.Snapshot<LaunchesReport.Page> value = snapshot.get();
        LaunchesReport.Page page = value.value().limited(clampLaunchLimit(limit));
        return envelope(Optional.of(new FeedCache.Snapshot<>(page, value.fetchedAt(), value.stale())),
                feeds.getLaunchesTtl(), LAUNCH_ATTRIBUTION);
    }

    /**
     * Elements for the allow-listed stations. {@code ids} defaults to ISS, Tiangong and Hubble.
     * A catalog number outside that list is rejected and is never fetched.
     */
    @GetMapping(value = "/api/satellites/elements", produces = "application/json")
    public ResponseEntity<Map<String, Object>> satelliteElements(
            @RequestParam(value = "ids", required = false) String ids) {
        final List<Integer> wanted;
        try {
            wanted = SatelliteElementsFeed.parseIds(ids);
        } catch (IllegalArgumentException rejected) {
            return ResponseEntity.badRequest().cacheControl(CacheControl.noStore()).build();
        }
        Optional<FeedCache.Snapshot<SatelliteElements>> snapshot = satellites.elements();
        if (snapshot.isEmpty()) {
            return ResponseEntity.status(503).cacheControl(CacheControl.noStore()).build();
        }
        FeedCache.Snapshot<SatelliteElements> value = snapshot.get();
        SatelliteElements selected = value.value().select(wanted);
        if (selected.satellites().isEmpty()) {
            return ResponseEntity.status(503).cacheControl(CacheControl.noStore()).build();
        }
        return envelope(Optional.of(new FeedCache.Snapshot<>(selected, value.fetchedAt(), value.stale())),
                feeds.getSatelliteElementsTtl(), SATELLITE_ATTRIBUTION);
    }

    /**
     * Upcoming close approaches. {@code max} defaults to 8 and is clamped to 1–20.
     * Approaches that have already passed are left out of {@code data}.
     */
    @GetMapping(value = "/api/asteroids", produces = "application/json")
    public ResponseEntity<Map<String, Object>> asteroids(@RequestParam(value = "max", required = false) Integer max) {
        return envelope(asteroids.approaches(clampAsteroidMax(max)), feeds.getAsteroidsTtl(), ASTEROID_ATTRIBUTION);
    }

    /** Upcoming comets at or brighter than {@code app.feeds.comets.max-mag}, soonest first. */
    @GetMapping(value = "/api/comets", produces = "application/json")
    public ResponseEntity<Map<String, Object>> comets() {
        return envelope(comets.bright(), feeds.getCometsTtl(), COMET_ATTRIBUTION);
    }

    /** Missing, tiny, and oversized limits become a value in {@code 1..10}. */
    static int clampLaunchLimit(Integer limit) {
        if (limit == null || limit < LAUNCH_LIMIT_MIN) {
            return limit == null ? LAUNCH_LIMIT_DEFAULT : LAUNCH_LIMIT_MIN;
        }
        return Math.min(limit, LAUNCH_LIMIT_MAX);
    }

    /** Missing, tiny, and oversized counts become a value in {@code 1..20}. */
    static int clampAsteroidMax(Integer max) {
        if (max == null || max < ASTEROID_MAX_MIN) {
            return max == null ? ASTEROID_MAX_DEFAULT : ASTEROID_MAX_MIN;
        }
        return Math.min(max, ASTEROID_MAX_MAX);
    }

    private static <T> ResponseEntity<Map<String, Object>> envelope(Optional<FeedCache.Snapshot<T>> snapshot, Duration ttl,
                                                                     String attribution) {
        if (snapshot.isEmpty()) {
            return ResponseEntity.status(503).cacheControl(CacheControl.noStore()).build();
        }
        FeedCache.Snapshot<T> value = snapshot.get();
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("data", value.value());
        body.put("fetchedAt", value.fetchedAt().toString());
        body.put("stale", value.stale());
        body.put("attribution", attribution);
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
