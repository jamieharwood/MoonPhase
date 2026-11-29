package org.iHarwood.MoonPhaseModule;

import java.time.Duration;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;

/**
 * Next moonrise and moonset for a location, ported from the Orbitly Android app.
 *
 * <p>The Moon's position comes from Paul Schlyter's low-precision lunar theory
 * (<a href="https://stjarnhimlen.se/comp/ppcomp.html">stjarnhimlen.se/comp/ppcomp.html</a>, ~0.3°),
 * converted to topocentric altitude. Rise and set are where the altitude crosses the standard
 * threshold, allowing for the Moon's horizontal parallax, semi-diameter and refraction. The
 * search scans 30 hours in 10-minute steps and bisects each crossing to the second, so times
 * match published tables to within a few minutes.
 */
public final class MoonRiseSet {
    private MoonRiseSet() {}

    private static final int STEP_MINUTES = 10;
    private static final int STEPS = 180; // 30 hours

    /** Next moonrise and moonset after a moment; either may be {@code null} (e.g. near the poles). */
    public record Events(ZonedDateTime rise, ZonedDateTime set) {}

    public static Events next(ZonedDateTime from, double latitudeDeg, double longitudeDeg) {
        ZonedDateTime start = from.withZoneSameInstant(ZoneOffset.UTC);
        ZonedDateTime rise = null;
        ZonedDateTime set = null;
        ZonedDateTime t0 = start;
        double a0 = altitudeAboveHorizon(t0, latitudeDeg, longitudeDeg);
        for (int i = 1; i <= STEPS; i++) {
            ZonedDateTime t1 = start.plusMinutes((long) STEP_MINUTES * i);
            double a1 = altitudeAboveHorizon(t1, latitudeDeg, longitudeDeg);
            if ((a0 < 0) != (a1 < 0)) {
                ZonedDateTime lo = t0;
                ZonedDateTime hi = t1;
                for (int k = 0; k < 20; k++) {
                    ZonedDateTime mid = lo.plusSeconds(Duration.between(lo, hi).getSeconds() / 2);
                    if ((altitudeAboveHorizon(mid, latitudeDeg, longitudeDeg) < 0) == (a0 < 0)) lo = mid;
                    else hi = mid;
                }
                if (a0 < 0) {
                    if (rise == null) rise = hi;
                } else if (set == null) {
                    set = hi;
                }
                if (rise != null && set != null) break;
            }
            t0 = t1;
            a0 = a1;
        }
        return new Events(rise, set);
    }

    /** Moon's altitude above the rise/set threshold (degrees); crosses zero at moonrise and moonset. */
    static double altitudeAboveHorizon(ZonedDateTime zdt, double latitudeDeg, double longitudeDeg) {
        double d2000 = DateUtils.daysSinceJ2000(zdt);
        double[] eq = equatorial(d2000);
        double ra = eq[0], dec = eq[1], dist = eq[2];
        double ha = Math.toRadians(280.46061837 + 360.98564736629 * d2000 + longitudeDeg - ra);
        double la = Math.toRadians(latitudeDeg);
        double de = Math.toRadians(dec);
        double alt = Math.toDegrees(Math.asin(Math.sin(la) * Math.sin(de) + Math.cos(la) * Math.cos(de) * Math.cos(ha)));
        double parallax = Math.toDegrees(Math.asin(1.0 / dist));
        return alt - (0.7275 * parallax - 0.5667);
    }

    /** Geocentric right ascension and declination (degrees) and distance (Earth radii). */
    private static double[] equatorial(double d2000) {
        double d = d2000 + 1.5; // days since 1999-12-31.0
        double n = 125.1228 - 0.0529538083 * d;
        double m = DateUtils.normalizeAngle(115.3654 + 13.0649929509 * d);
        double w = 318.0634 + 0.1643573223 * d;
        double ms = DateUtils.normalizeAngle(356.0470 + 0.9856002585 * d);
        double ls = ms + 282.9404 + 4.70935e-5 * d;
        double lm = m + w + n;
        double dd = lm - ls;
        double f = lm - n;
        double e = 0.0549;
        double mr = Math.toRadians(m);
        double ea = mr + e * Math.sin(mr) * (1.0 + e * Math.cos(mr));
        ea -= (ea - e * Math.sin(ea) - mr) / (1.0 - e * Math.cos(ea));
        double xv = 60.2666 * (Math.cos(ea) - e);
        double yv = 60.2666 * Math.sqrt(1.0 - e * e) * Math.sin(ea);
        double v = Math.atan2(yv, xv);
        double r = Math.sqrt(xv * xv + yv * yv);
        double nr = Math.toRadians(n);
        double vw = v + Math.toRadians(w);
        double inc = Math.toRadians(5.1454);
        double xh = r * (Math.cos(nr) * Math.cos(vw) - Math.sin(nr) * Math.sin(vw) * Math.cos(inc));
        double yh = r * (Math.sin(nr) * Math.cos(vw) + Math.cos(nr) * Math.sin(vw) * Math.cos(inc));
        double zh = r * Math.sin(vw) * Math.sin(inc);
        double lon = Math.toDegrees(Math.atan2(yh, xh))
                - 1.274 * sind(m - 2 * dd) + 0.658 * sind(2 * dd) - 0.186 * sind(ms) - 0.059 * sind(2 * m - 2 * dd)
                - 0.057 * sind(m - 2 * dd + ms) + 0.053 * sind(m + 2 * dd) + 0.046 * sind(2 * dd - ms)
                + 0.041 * sind(m - ms) - 0.035 * sind(dd) - 0.031 * sind(m + ms) - 0.015 * sind(2 * f - 2 * dd)
                + 0.011 * sind(m - 4 * dd);
        double lat = Math.toDegrees(Math.atan2(zh, Math.sqrt(xh * xh + yh * yh)))
                - 0.173 * sind(f - 2 * dd) - 0.055 * sind(m - f - 2 * dd) - 0.046 * sind(m + f - 2 * dd)
                + 0.033 * sind(f + 2 * dd) + 0.017 * sind(2 * m + f);
        double dist = r - 0.58 * Math.cos(Math.toRadians(m - 2 * dd)) - 0.46 * Math.cos(Math.toRadians(2 * dd));
        double ecl = Math.toRadians(23.4393 - 3.563e-7 * d);
        double lr = Math.toRadians(lon);
        double br = Math.toRadians(lat);
        double x = Math.cos(lr) * Math.cos(br);
        double y = Math.sin(lr) * Math.cos(br) * Math.cos(ecl) - Math.sin(br) * Math.sin(ecl);
        double z = Math.sin(lr) * Math.cos(br) * Math.sin(ecl) + Math.sin(br) * Math.cos(ecl);
        return new double[]{
                DateUtils.normalizeAngle(Math.toDegrees(Math.atan2(y, x))),
                Math.toDegrees(Math.asin(z)),
                dist,
        };
    }

    private static double sind(double deg) {
        return Math.sin(Math.toRadians(deg));
    }
}
