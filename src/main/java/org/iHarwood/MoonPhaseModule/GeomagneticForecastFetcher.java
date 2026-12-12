package org.iHarwood.MoonPhaseModule;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;

/**
 * Cached NOAA SWPC geomagnetic forecast for the dashboard's storm notification.
 *
 * <p>NOAA sends {@code Access-Control-Allow-Origin: *}, so a browser could call these
 * products itself. One server-side cache shared by every open dashboard keeps that to a
 * single fetch per successful TTL instead of one request per visitor. The TTL matches
 * {@link AuroraKpFetcher}: the 3-hour Kp forecast and the G scale move slowly, and a
 * failed fetch is retried sooner than a quiet one.
 */
public final class GeomagneticForecastFetcher {
    private static final Logger logger = LoggerFactory.getLogger(GeomagneticForecastFetcher.class);
    static final long SUCCESS_TTL_MS = 15L * 60 * 1000;
    static final long FAILURE_TTL_MS = 2L * 60 * 1000;
    static final String SCALES_URL = "https://services.swpc.noaa.gov/products/noaa-scales.json";
    static final String FORECAST_URL =
            "https://services.swpc.noaa.gov/products/noaa-planetary-k-index-forecast.json";

    private static final HttpClient HTTP_CLIENT = HttpClient.newBuilder()
            .version(HttpClient.Version.HTTP_1_1)
            .connectTimeout(Duration.ofSeconds(10))
            .build();

    private record Cached(GeomagneticForecast.Alert alert, long fetchedAtMs, long ttlMs) {}

    private static volatile Cached cache = null;

    private GeomagneticForecastFetcher() {}

    static synchronized void resetCache() {
        cache = null;
    }

    public static GeomagneticForecast.Alert current() {
        Cached cached = cache;
        if (cached != null && System.currentTimeMillis() - cached.fetchedAtMs < cached.ttlMs) {
            return cached.alert;
        }
        return fetchAndCache();
    }

    private static synchronized GeomagneticForecast.Alert fetchAndCache() {
        Cached cached = cache;
        if (cached != null && System.currentTimeMillis() - cached.fetchedAtMs < cached.ttlMs) {
            return cached.alert;
        }
        GeomagneticForecast.Alert alert = GeomagneticForecast.parse(
                fetch(SCALES_URL), fetch(FORECAST_URL), Instant.now());
        long ttl = alert.available() ? SUCCESS_TTL_MS : FAILURE_TTL_MS;
        cache = new Cached(alert, System.currentTimeMillis(), ttl);
        if (alert.storm()) {
            logger.info("Geomagnetic forecast: G{} Kp {} window {}", alert.gScale(), alert.kp(), alert.windowStart());
        } else if (alert.available()) {
            logger.debug("Geomagnetic forecast: quiet");
        } else {
            logger.warn("Geomagnetic forecast unavailable");
        }
        return alert;
    }

    private static String fetch(String url) {
        try {
            HttpRequest req = HttpRequest.newBuilder()
                    .uri(URI.create(url))
                    .timeout(Duration.ofSeconds(15))
                    .header("User-Agent", "Orbitly/1.0")
                    .header("Accept", "application/json")
                    .GET()
                    .build();
            HttpResponse<String> res = HTTP_CLIENT.send(req, HttpResponse.BodyHandlers.ofString());
            if (res.statusCode() < 200 || res.statusCode() >= 300) {
                logger.warn("HTTP {} from {}", res.statusCode(), url);
                return null;
            }
            return res.body();
        } catch (Exception e) {
            logger.warn("Failed to fetch {}: {}", url, e.getMessage());
            return null;
        }
    }
}
