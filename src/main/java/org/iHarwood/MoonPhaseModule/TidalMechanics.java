package org.iHarwood.MoonPhaseModule;

import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Equilibrium tide of the Earth–Moon–Sun system for one synodic month.
 *
 * <p>The radial tidal acceleration of a body scales as mass over distance cubed.
 * The mean solar tide is {@link #SOLAR_TO_LUNAR} times the mean lunar tide
 * (Newton's equilibrium ratio, about 0.46). The two bulges add at syzygy
 * (new and full moon, spring tides) and subtract at quadrature (quarter moons,
 * neap tides), which is {@code lunar + solar × cos(2 × elongation)}.
 *
 * <p>Distance and elongation come from {@link MoonEphemeris} (Paul Schlyter's
 * lunar and solar elements). A tidal index of 1 is the Moon at
 * {@link #MEAN_MOON_DISTANCE_KM}; perigee raises it and apogee lowers it.
 * This is a calculated equilibrium amplitude, not a coastal tide prediction.
 */
public final class TidalMechanics {
    /** Mean Earth–Moon centre distance used as the unit of the tidal index (km). */
    public static final double MEAN_MOON_DISTANCE_KM = 384_400.0;
    /** One astronomical unit (km), the mean Earth–Sun distance. */
    public static final double MEAN_SUN_DISTANCE_KM = 149_597_870.7;
    /**
     * Mean solar tide divided by the mean lunar tide.
     * {@code (M☉/M☽) × (a☽/a☉)³ ≈ 0.46}.
     */
    public static final double SOLAR_TO_LUNAR = 0.460;
    /** Mean sidereal month, in days. */
    public static final double SIDEREAL_MONTH_DAYS = 27.321661;
    /** Mean synodic month, in days. Same seed the ephemeris uses for phase finding. */
    public static final double SYNODIC_MONTH_DAYS = MoonEphemeris.SYNODIC_MONTH;
    /** Samples across the new-moon-to-new-moon window, including both endpoints. */
    public static final int SAMPLE_COUNT = 121;
    /** Below this distance the Moon is in the perigee range (km). */
    public static final double PERIGEE_BELOW_KM = 370_000.0;
    /** Above this distance the Moon is in the apogee range (km). */
    public static final double APOGEE_ABOVE_KM = 400_000.0;
    /**
     * {@code |cos 2ε| > 0.5} is spring/syzygy or neap/quadrature.
     * That is within 30° of new/full, or within 30° of a quarter.
     */
    public static final double REGIME_THRESHOLD = 0.5;
    /**
     * Degrees of lunar hour angle per hour: sidereal spin minus the Moon's mean motion.
     * The same constant as {@code HOUR_ANGLE_DEG_PER_HOUR} in {@code tides.js}.
     */
    public static final double HOUR_ANGLE_DEG_PER_HOUR =
            (360.98564736629 - 360.0 / SIDEREAL_MONTH_DAYS) / 24.0;

    /** Within 22.5° of a bulge or a low, matching {@code localTideState} in {@code tides.js}. */
    private static final double NEAR_TIDE = Math.cos(Math.PI / 4.0);

    static final String ATTRIBUTION =
            "Calculated from Paul Schlyter's lunar and solar elements (equilibrium tide, force scales as distance cubed).";

    private static final double JD_UNIX_EPOCH = 2440587.5;

    private TidalMechanics() {}

    /**
     * Equilibrium tidal index at an instant: lunar tide (1 at the mean distance) plus the
     * solar tide times {@code cos(2 × elongation)}. The value the tides card plots.
     */
    public static double tidalIndex(Instant when) {
        MoonEphemeris.Position pos = MoonEphemeris.at(when.toEpochMilli() / 86_400_000.0 + JD_UNIX_EPOCH);
        return amplitude(lunarForce(pos.moonDistanceKm()), solarForce(pos.sunDistanceKm()),
                pos.elongationLongitude());
    }

    /** {@link #tidalIndex(Instant)} at a calendar instant. */
    public static double tidalIndex(ZonedDateTime when) {
        return tidalIndex(when.toInstant());
    }

    /** {@link #tidalIndex(Instant)} now. */
    public static double tidalIndexNow() {
        return tidalIndex(Instant.now());
    }

    /** Lunar tide relative to the mean distance. 1 at {@link #MEAN_MOON_DISTANCE_KM}. */
    public static double lunarForce(double moonDistanceKm) {
        double ratio = MEAN_MOON_DISTANCE_KM / moonDistanceKm;
        return ratio * ratio * ratio;
    }

    /** Solar tide in the same units as {@link #lunarForce}. About 0.46 at one AU. */
    public static double solarForce(double sunDistanceKm) {
        double ratio = MEAN_SUN_DISTANCE_KM / sunDistanceKm;
        return SOLAR_TO_LUNAR * ratio * ratio * ratio;
    }

    /** {@code cos(2ε)}. +1 at syzygy, −1 at quadrature. */
    public static double alignmentScore(double elongationDeg) {
        return Math.cos(Math.toRadians(2.0 * elongationDeg));
    }

    /** Combined equilibrium amplitude. Never negative. */
    public static double amplitude(double lunarForce, double solarForce, double elongationDeg) {
        double value = lunarForce + solarForce * alignmentScore(elongationDeg);
        return Math.max(0.0, value);
    }

    /** {@code spring}, {@code neap}, or {@code moderate}. */
    public static String regime(double alignmentScore) {
        if (alignmentScore > REGIME_THRESHOLD) return "spring";
        if (alignmentScore < -REGIME_THRESHOLD) return "neap";
        return "moderate";
    }

    /** {@code syzygy}, {@code quadrature}, or {@code intermediate}. Same angles as {@link #regime}. */
    public static String alignment(double alignmentScore) {
        if (alignmentScore > REGIME_THRESHOLD) return "syzygy";
        if (alignmentScore < -REGIME_THRESHOLD) return "quadrature";
        return "intermediate";
    }

    /** i18n key for the phase name at this Sun–Moon elongation. */
    public static String phaseKey(double elongationDeg) {
        double e = DateUtils.normalizeAngle(elongationDeg);
        if (e < 22.5 || e >= 337.5) return "phase_new_moon";
        if (e < 67.5) return "phase_waxing_crescent";
        if (e < 112.5) return "phase_first_quarter";
        if (e < 157.5) return "phase_waxing_gibbous";
        if (e < 202.5) return "phase_full_moon";
        if (e < 247.5) return "phase_waning_gibbous";
        if (e < 292.5) return "phase_last_quarter";
        return "phase_waning_crescent";
    }

    /** {@code perigee}, {@code apogee}, or {@code mean}. */
    public static String distanceClass(double moonDistanceKm) {
        if (moonDistanceKm < PERIGEE_BELOW_KM) return "perigee";
        if (moonDistanceKm > APOGEE_ABOVE_KM) return "apogee";
        return "mean";
    }

    /**
     * Greenwich mean sidereal time in degrees at a Julian Date (UT).
     * The polynomial matches {@code gmstDeg} in {@code tides.js}; keep the two together.
     */
    public static double greenwichSiderealDeg(double jd) {
        double t = (jd - 2451545.0) / 36525.0;
        double gmst = 280.46061837
                + 360.98564736629 * (jd - 2451545.0)
                + 0.000387933 * t * t
                - t * t * t / 38_710_000.0;
        return DateUtils.normalizeAngle(gmst);
    }

    /**
     * East longitude where the Moon is on the meridian, from ecliptic longitude and sidereal time.
     * The same zero point as the card's top-down diagram, so a marker at this longitude faces the Moon.
     */
    public static double sublunarLongitudeDeg(double moonLongitudeDeg, double jd) {
        return DateUtils.normalizeAngle(moonLongitudeDeg - greenwichSiderealDeg(jd));
    }

    /**
     * Local lunar hour angle. 0° and 180° sit under the two lunar bulges; 90° and 270° sit between them.
     * {@code longitudeDeg} is east-positive, the same sign as a saved location.
     */
    public static double lunarHourAngleDeg(double longitudeDeg, double moonLongitudeDeg, double jd) {
        return DateUtils.normalizeAngle(longitudeDeg - sublunarLongitudeDeg(moonLongitudeDeg, jd));
    }

    /**
     * Diagram angle of a place, degrees counterclockwise from the Sun.
     * Adding the lunar hour angle to the Sun–Moon elongation puts hour angle 0 on the Moon.
     */
    public static double markerAngleDeg(double elongationDeg, double hourAngleDeg) {
        return DateUtils.normalizeAngle(elongationDeg + hourAngleDeg);
    }

    /** Equilibrium height from −1 at low water to +1 at high water. Semidiurnal, lunar hour angle. */
    public static double relativeLevel(double hourAngleDeg) {
        return Math.cos(Math.toRadians(2.0 * DateUtils.normalizeAngle(hourAngleDeg)));
    }

    /** 0 at low water, 1 at high water. */
    public static double relativeHeight(double hourAngleDeg) {
        return (relativeLevel(hourAngleDeg) + 1.0) / 2.0;
    }

    /**
     * Semidiurnal equilibrium range factor, {@code cos²φ}.
     * 1 at the equator and 0 at the poles. The clock times still follow longitude.
     */
    public static double semidiurnalFactor(double latitudeDeg) {
        double c = Math.cos(Math.toRadians(latitudeDeg));
        return c * c;
    }

    /** {@code high}, {@code low}, {@code rising}, or {@code falling}. */
    public static String localTideState(double hourAngleDeg) {
        double level = relativeLevel(hourAngleDeg);
        if (level >= NEAR_TIDE - 1e-9) return "high";
        if (level <= -NEAR_TIDE + 1e-9) return "low";
        double rad = Math.toRadians(2.0 * DateUtils.normalizeAngle(hourAngleDeg));
        return Math.sin(rad) < 0 ? "rising" : "falling";
    }

    /** Next high and next low strictly after this hour angle, in hours. */
    public static HighAndLow nextHighAndLow(double hourAngleDeg) {
        double high = Math.min(hoursUntil(hourAngleDeg, 0.0, true), hoursUntil(hourAngleDeg, 180.0, true));
        double low = Math.min(hoursUntil(hourAngleDeg, 90.0, true), hoursUntil(hourAngleDeg, 270.0, true));
        return new HighAndLow(new Upcoming("high", high), new Upcoming("low", low));
    }

    /**
     * High and low waters on the civil day that contains {@code epochMillis}, in {@code zone}.
     * Times are the equilibrium semidiurnal tide projected at {@link #HOUR_ANGLE_DEG_PER_HOUR}.
     * Not a harbour prediction.
     */
    public static List<DayTide> tidesOnLocalDay(double hourAngleDeg, long epochMillis, ZoneId zone) {
        if (zone == null) throw new IllegalArgumentException("zone");
        ZonedDateTime zdt = Instant.ofEpochMilli(epochMillis).atZone(zone);
        long start = zdt.toLocalDate().atStartOfDay(zone).toInstant().toEpochMilli();
        long end = zdt.toLocalDate().plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli();
        double period = 360.0 / HOUR_ANGLE_DEG_PER_HOUR;
        List<DayTide> events = new ArrayList<>();
        collectDay(events, "high", new double[] {0.0, 180.0}, hourAngleDeg, epochMillis, start, end, period);
        collectDay(events, "low", new double[] {90.0, 270.0}, hourAngleDeg, epochMillis, start, end, period);
        events.sort(Comparator.comparingLong(DayTide::epochMillis));
        List<DayTide> unique = new ArrayList<>();
        for (DayTide event : events) {
            if (!unique.isEmpty()) {
                DayTide prev = unique.getLast();
                if (event.kind().equals(prev.kind()) && event.epochMillis() - prev.epochMillis() < 60_000) continue;
            }
            unique.add(event);
        }
        return List.copyOf(unique);
    }

    /**
     * Equilibrium tide at a saved location and instant.
     * {@code latitudeDeg} scales the semidiurnal range; east-positive {@code longitudeDeg}
     * sets the hour angle and therefore the times. The same geometry as {@code tides.js}.
     */
    public static LocalPlace localPlace(double latitudeDeg, double longitudeDeg,
            double moonLongitudeDeg, long epochMillis, ZoneId zone) {
        if (zone == null) throw new IllegalArgumentException("zone");
        if (!Double.isFinite(latitudeDeg) || latitudeDeg < -90.0 || latitudeDeg > 90.0
                || !Double.isFinite(longitudeDeg) || longitudeDeg < -180.0 || longitudeDeg > 180.0
                || !Double.isFinite(moonLongitudeDeg)) {
            throw new IllegalArgumentException("location");
        }
        double jd = epochMillis / 86_400_000.0 + JD_UNIX_EPOCH;
        double hour = lunarHourAngleDeg(longitudeDeg, moonLongitudeDeg, jd);
        return new LocalPlace(
                latitudeDeg,
                longitudeDeg,
                hour,
                localTideState(hour),
                relativeHeight(hour),
                semidiurnalFactor(latitudeDeg),
                nextHighAndLow(hour),
                tidesOnLocalDay(hour, epochMillis, zone));
    }

    private static void collectDay(List<DayTide> events, String kind, double[] targets,
            double hourAngleDeg, long epochMillis, long start, long end, double periodHours) {
        for (double target : targets) {
            double first = hoursUntil(hourAngleDeg, target, false);
            for (int k = -3; k <= 3; k++) {
                double hours = first + k * periodHours;
                long ms = epochMillis + Math.round(hours * 3_600_000.0);
                if (ms >= start && ms < end) events.add(new DayTide(kind, ms));
            }
        }
    }

    /** Hours until {@code targetDeg}. A strict search skips an angle we are already on. */
    private static double hoursUntil(double hourAngleDeg, double targetDeg, boolean strictFuture) {
        double delta = DateUtils.normalizeAngle(targetDeg - hourAngleDeg);
        if (strictFuture && delta < 1e-4) delta = 360.0;
        return delta / HOUR_ANGLE_DEG_PER_HOUR;
    }

    /**
     * One synodic month from the previous new moon to the next, with the instant
     * {@code when} marked on the curve. Phase dates are the next syzygy (spring)
     * and the next quadrature (neap).
     */
    public static Report report(ZonedDateTime when) {
        ZonedDateTime utc = when.withZoneSameInstant(ZoneOffset.UTC);
        double jd = DateUtils.julianDate(utc);
        double start = MoonEphemeris.previousPhase(jd, 0.0);
        double end = MoonEphemeris.nextPhase(jd, 0.0);
        if (!(end > start + 1.0)) {
            end = MoonEphemeris.nextPhase(start + 1.0, 0.0);
        }
        double span = end - start;
        double nowFraction = span <= 0 ? 0.0 : (jd - start) / span;
        if (nowFraction < 0) nowFraction = 0;
        if (nowFraction > 1) nowFraction = 1;

        List<Sample> samples = new ArrayList<>(SAMPLE_COUNT);
        int nowIndex = 0;
        double best = Double.POSITIVE_INFINITY;
        for (int i = 0; i < SAMPLE_COUNT; i++) {
            double t = start + span * i / (SAMPLE_COUNT - 1.0);
            samples.add(sampleAt(t, jd));
            double miss = Math.abs(t - jd);
            if (miss < best) {
                best = miss;
                nowIndex = i;
            }
        }

        double nextSpring = Math.min(MoonEphemeris.nextPhase(jd, 0.0), MoonEphemeris.nextPhase(jd, 180.0));
        double nextNeap = Math.min(MoonEphemeris.nextPhase(jd, 90.0), MoonEphemeris.nextPhase(jd, 270.0));
        return new Report(
                utc.toInstant().toString(),
                SIDEREAL_MONTH_DAYS,
                SYNODIC_MONTH_DAYS,
                nowIndex,
                nowFraction,
                sampleAt(jd, jd),
                iso(nextSpring),
                iso(nextNeap),
                List.copyOf(samples),
                ATTRIBUTION);
    }

    private static Sample sampleAt(double jd, double jdNow) {
        MoonEphemeris.Position pos = MoonEphemeris.at(jd);
        double elong = pos.elongationLongitude();
        double lunar = lunarForce(pos.moonDistanceKm());
        double solar = solarForce(pos.sunDistanceKm());
        double score = alignmentScore(elong);
        return new Sample(
                jd - jdNow,
                epochMillis(jd),
                elong,
                pos.moonDistanceKm(),
                pos.sunDistanceKm(),
                pos.illuminatedFraction(),
                lunar,
                solar,
                amplitude(lunar, solar, elong),
                regime(score),
                alignment(score),
                score,
                phaseKey(elong),
                distanceClass(pos.moonDistanceKm()),
                pos.moonLon(),
                pos.sunLon());
    }

    private static long epochMillis(double jd) {
        return Math.round((jd - JD_UNIX_EPOCH) * 86_400_000.0);
    }

    private static String iso(double jd) {
        return Instant.ofEpochMilli(epochMillis(jd)).toString();
    }

    /**
     * One point on the tidal curve. Angles are degrees.
     * {@code moonLongitudeDeg} and {@code sunLongitudeDeg} are ecliptic longitudes of date,
     * the inputs for a saved location's hour angle. Forces are relative to a mean Moon.
     */
    public record Sample(
            double offsetDays,
            long epochMillis,
            double elongationDeg,
            double moonDistanceKm,
            double sunDistanceKm,
            double illuminated,
            double lunarForce,
            double solarForce,
            double amplitude,
            String regime,
            String alignment,
            double alignmentScore,
            String phaseKey,
            String distanceClass,
            double moonLongitudeDeg,
            double sunLongitudeDeg) {}

    /** A calculated lunar month and the tides at a single instant. */
    public record Report(
            String calculatedAt,
            double siderealDays,
            double synodicDays,
            int nowIndex,
            double nowFraction,
            Sample current,
            String nextSpring,
            String nextNeap,
            List<Sample> samples,
            String attribution) {}

    /** A high or low a number of hours after the hour angle in question. */
    public record Upcoming(String kind, double hoursAhead) {}

    /** The next high and the next low, each strictly in the future. */
    public record HighAndLow(Upcoming high, Upcoming low) {}

    /** One equilibrium high or low on a civil day. */
    public record DayTide(String kind, long epochMillis) {}

    /**
     * Equilibrium tide at one saved place and instant.
     * {@code relativeHeight} is 0 at low water and 1 at high water.
     * {@code semidiurnalFactor} is {@code cos²φ}, the open-ocean range factor.
     */
    public record LocalPlace(
            double latitudeDeg,
            double longitudeDeg,
            double hourAngleDeg,
            String state,
            double relativeHeight,
            double semidiurnalFactor,
            HighAndLow upcoming,
            List<DayTide> dayTides) {}
}
