package org.iHarwood.feeds;

import java.util.List;

/**
 * JSON shape for {@code /api/solar-activity}. These records are not part of
 * {@code AstronomicalSnapshot}, history, Awtrix, or the MCP tools.
 */
public final class SolarActivityReport {

    private SolarActivityReport() {}

    /** One down-sampled GOES 0.1–0.8 nm sample. {@code flux} is W/m² and is always positive. */
    public record XrayPoint(String time, double flux) {}

    /**
     * The latest long-band X-ray sample, the brightest sample in the last 24 hours, and the
     * 5-minute series behind the sparkline. Class strings look like {@code B4.2} or {@code M1.8}.
     * {@code currentScale} and {@code peak24hScale} are the single letter {@code A}–{@code X}.
     */
    public record Xray(
            String currentClass,
            String currentScale,
            double currentFlux,
            String peak24hClass,
            String peak24hScale,
            double peak24hFlux,
            String peak24hTime,
            List<XrayPoint> series) {}

    /**
     * Latest sunspot number. {@code cadence} is {@code monthly} or {@code daily}, matching the
     * upstream product, and {@code period} is that product's own time tag ({@code 2026-10} for a month).
     */
    public record Sunspots(double ssn, String cadence, String period) {}

    /**
     * An Earth-directed CME whose estimated arrival is still in the future.
     * Absent from the report when nothing qualifies.
     */
    public record Cme(String activityId, String estimatedArrival) {}

    /**
     * X-ray and sunspots come from NOAA. {@code cme} is null when DONKI is unconfigured, down,
     * or has no future Earth-directed arrival. {@code donkiConfigured} is true only when a
     * NASA API key is set; the key itself is never included.
     */
    public record Report(Xray xray, Sunspots sunspots, Cme cme, boolean donkiConfigured) {}
}
