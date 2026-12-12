package org.iHarwood.feeds;

import org.iHarwood.MoonPhaseModule.GeomagneticForecast;

import java.util.List;

/**
 * JSON shapes for {@code /api/space-weather} and {@code /api/aurora/oval}.
 * These records are not part of {@code AstronomicalSnapshot}.
 */
public final class SpaceWeatherReport {

    private SpaceWeatherReport() {}

    /** One three-hour Kp sample. {@code kind} is observed, estimated, or predicted. */
    public record KpPoint(String time, double kp, String kind, String scale, boolean current) {}

    /** One day of the NOAA G-scale outlook. {@code day} 0 is current; 1–3 are the following days. */
    public record OutlookDay(int day, String date, String scale, String text) {}

    /** Current G-scale plus the three-day outlook (keys 0–3 of the NOAA scales product). */
    public record Geomagnetic(String current, String text, List<OutlookDay> outlook) {}

    /**
     * Latest solar-wind sample. {@code timeTag} is the older of the magnetic-field and plasma
     * times, so a gap in either product cannot make the pair look newer than it is.
     * Speed is km/s, density is protons per cm³, and Bz/Bt are nT.
     */
    public record SolarWind(String timeTag, Double bzGsm, Double bt, Double speed, Double density) {}

    /**
     * Recent observed Kp, the forecast bars, the G-scale, the latest solar wind, and the
     * G1+ storm alert the dashboard notification reads. {@code alert} uses the full forecast,
     * not only the 24 bars on the strip.
     */
    public record Report(List<KpPoint> kp, Geomagnetic gScale, SolarWind solarWind, GeomagneticForecast.Alert alert) {}

    /**
     * Ovation aurora grid downsampled to {@code stepDegrees}. Each point is
     * {@code [longitude 0–359, latitude −90–90, probability]}. Zero-probability cells are omitted.
     */
    public record AuroraOval(String observationTime, String forecastTime, int stepDegrees, List<int[]> points) {}
}
