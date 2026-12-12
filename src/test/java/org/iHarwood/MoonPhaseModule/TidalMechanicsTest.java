package org.iHarwood.MoonPhaseModule;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TidalMechanicsTest {

    @Test
    void tidalIndexMatchesTheReportCurve() {
        ZonedDateTime when = ZonedDateTime.parse("2026-12-12T12:00:00Z");
        TidalMechanics.Report report = TidalMechanics.report(when);
        assertEquals(report.current().amplitude(), TidalMechanics.tidalIndex(when), 1e-9);
        for (TidalMechanics.Sample sample : report.samples()) {
            assertEquals(sample.amplitude(),
                    TidalMechanics.tidalIndex(Instant.ofEpochMilli(sample.epochMillis())), 1e-6);
        }
    }

    @Test
    void tidalIndexRunsFromNeapToSpringOverAMonth() {
        Instant start = Instant.parse("2026-01-01T00:00:00Z");
        double lo = Double.POSITIVE_INFINITY;
        double hi = Double.NEGATIVE_INFINITY;
        for (int hour = 0; hour < 30 * 24; hour += 6) {
            double index = TidalMechanics.tidalIndex(start.plus(Duration.ofHours(hour)));
            lo = Math.min(lo, index);
            hi = Math.max(hi, index);
        }
        assertTrue(lo > 0.3 && lo < 0.75, "neap " + lo);
        assertTrue(hi > 1.3 && hi < 1.9, "spring " + hi);
    }

    @Test
    void meanDistancesAreTheUnitOfTheIndex() {
        assertEquals(1.0, TidalMechanics.lunarForce(TidalMechanics.MEAN_MOON_DISTANCE_KM), 1e-12);
        assertEquals(TidalMechanics.SOLAR_TO_LUNAR,
                TidalMechanics.solarForce(TidalMechanics.MEAN_SUN_DISTANCE_KM), 1e-12);
    }

    @Test
    void springAddsAndNeapSubtracts() {
        double lunar = TidalMechanics.lunarForce(TidalMechanics.MEAN_MOON_DISTANCE_KM);
        double solar = TidalMechanics.solarForce(TidalMechanics.MEAN_SUN_DISTANCE_KM);
        assertEquals(1.0, TidalMechanics.alignmentScore(0), 1e-12);
        assertEquals(1.0, TidalMechanics.alignmentScore(180), 1e-12);
        assertEquals(-1.0, TidalMechanics.alignmentScore(90), 1e-12);
        assertEquals(0.0, TidalMechanics.alignmentScore(45), 1e-12);
        assertEquals(lunar + solar, TidalMechanics.amplitude(lunar, solar, 0), 1e-12);
        assertEquals(lunar + solar, TidalMechanics.amplitude(lunar, solar, 180), 1e-12);
        assertEquals(lunar - solar, TidalMechanics.amplitude(lunar, solar, 90), 1e-12);
        assertEquals(lunar, TidalMechanics.amplitude(lunar, solar, 45), 1e-9);
    }

    @Test
    void perigeeSpringOutrunsApogeeSpringWhichOutrunsPerigeeNeap() {
        double solar = TidalMechanics.solarForce(TidalMechanics.MEAN_SUN_DISTANCE_KM);
        double springPerigee = TidalMechanics.amplitude(TidalMechanics.lunarForce(356_400), solar, 0);
        double springApogee = TidalMechanics.amplitude(TidalMechanics.lunarForce(406_700), solar, 0);
        double neapPerigee = TidalMechanics.amplitude(TidalMechanics.lunarForce(356_400), solar, 90);
        assertTrue(springPerigee > springApogee * 1.25, springPerigee + " vs " + springApogee);
        assertTrue(springApogee > neapPerigee, springApogee + " vs " + neapPerigee);
        assertEquals(Math.pow(384_400.0 / 360_000.0, 3), TidalMechanics.lunarForce(360_000), 1e-9);
    }

    @Test
    void regimeFollowsTheDoubleAngle() {
        assertEquals("spring", TidalMechanics.regime(TidalMechanics.alignmentScore(0)));
        assertEquals("syzygy", TidalMechanics.alignment(TidalMechanics.alignmentScore(20)));
        assertEquals("moderate", TidalMechanics.regime(TidalMechanics.alignmentScore(45)));
        assertEquals("intermediate", TidalMechanics.alignment(TidalMechanics.alignmentScore(60)));
        assertEquals("neap", TidalMechanics.regime(TidalMechanics.alignmentScore(90)));
        assertEquals("quadrature", TidalMechanics.alignment(TidalMechanics.alignmentScore(270)));
        assertEquals("spring", TidalMechanics.regime(TidalMechanics.alignmentScore(180)));
    }

    @Test
    void phaseAndDistanceLabelsMatchTheBoundaries() {
        assertEquals("phase_new_moon", TidalMechanics.phaseKey(0));
        assertEquals("phase_new_moon", TidalMechanics.phaseKey(22.49));
        assertEquals("phase_waxing_crescent", TidalMechanics.phaseKey(22.5));
        assertEquals("phase_first_quarter", TidalMechanics.phaseKey(90));
        assertEquals("phase_waxing_gibbous", TidalMechanics.phaseKey(112.5));
        assertEquals("phase_full_moon", TidalMechanics.phaseKey(180));
        assertEquals("phase_waning_gibbous", TidalMechanics.phaseKey(202.5));
        assertEquals("phase_last_quarter", TidalMechanics.phaseKey(270));
        assertEquals("phase_waning_crescent", TidalMechanics.phaseKey(292.5));
        assertEquals("phase_new_moon", TidalMechanics.phaseKey(337.5));
        assertEquals("phase_new_moon", TidalMechanics.phaseKey(359.9));
        assertEquals("perigee", TidalMechanics.distanceClass(369_999));
        assertEquals("mean", TidalMechanics.distanceClass(370_000));
        assertEquals("mean", TidalMechanics.distanceClass(400_000));
        assertEquals("apogee", TidalMechanics.distanceClass(400_001));
    }

    @Test
    void siderealTimePlacesALocationOnTheMoonAndBetweenTheBulges() {
        assertEquals(280.46061837, TidalMechanics.greenwichSiderealDeg(2451545.0), 1e-9);

        double jd = DateUtils.julianDate(ZonedDateTime.parse("2026-06-15T12:00:00Z"));
        MoonEphemeris.Position pos = MoonEphemeris.at(jd);
        double sublunar = TidalMechanics.sublunarLongitudeDeg(pos.moonLon(), jd);
        assertEquals(0.0, TidalMechanics.lunarHourAngleDeg(sublunar, pos.moonLon(), jd), 1e-9);
        assertEquals(90.0, TidalMechanics.lunarHourAngleDeg(sublunar + 90.0, pos.moonLon(), jd), 1e-9);
        assertEquals(180.0, TidalMechanics.lunarHourAngleDeg(sublunar - 180.0, pos.moonLon(), jd), 1e-9);

        double elongation = pos.elongationLongitude();
        assertEquals(elongation, TidalMechanics.markerAngleDeg(elongation, 0.0), 1e-12);
        assertEquals(DateUtils.normalizeAngle(elongation + 90.0),
                TidalMechanics.markerAngleDeg(elongation, 90.0), 1e-12);

        double greenwich = DateUtils.normalizeAngle(
                TidalMechanics.greenwichSiderealDeg(jd) - pos.sunLon());
        double savedLongitude = -0.12;
        assertEquals(
                DateUtils.normalizeAngle(greenwich + savedLongitude),
                TidalMechanics.markerAngleDeg(elongation,
                        TidalMechanics.lunarHourAngleDeg(savedLongitude, pos.moonLon(), jd)),
                1e-9);
    }

    @Test
    void aLunarMonthHasSpringPeaksNeapTroughsAndUpcomingDates() {
        ZonedDateTime when = ZonedDateTime.parse("2026-06-15T12:00:00Z");
        TidalMechanics.Report report = TidalMechanics.report(when);
        assertEquals(TidalMechanics.SAMPLE_COUNT, report.samples().size());
        assertEquals(27.321661, report.siderealDays(), 0);
        assertTrue(report.synodicDays() > 29.5 && report.synodicDays() < 29.6);
        assertTrue(report.nowFraction() >= 0 && report.nowFraction() <= 1);
        assertTrue(report.nowIndex() >= 0 && report.nowIndex() < report.samples().size());
        assertFalse(report.attribution().toLowerCase().contains("real-time"), report.attribution());
        assertFalse(report.attribution().toLowerCase().contains("moonphase"), report.attribution());

        var samples = report.samples();
        long spanMs = samples.getLast().epochMillis() - samples.getFirst().epochMillis();
        double days = spanMs / 86_400_000.0;
        assertTrue(days > 29.0 && days < 30.0, "span " + days);
        assertTrue(nearZero(samples.getFirst().elongationDeg()), "start " + samples.getFirst().elongationDeg());
        assertTrue(nearZero(samples.getLast().elongationDeg()), "end " + samples.getLast().elongationDeg());
        assertTrue(samples.getFirst().epochMillis() <= when.toInstant().toEpochMilli());
        assertTrue(samples.getLast().epochMillis() >= when.toInstant().toEpochMilli());

        TidalMechanics.Sample peak = samples.getFirst();
        TidalMechanics.Sample trough = samples.getFirst();
        TidalMechanics.Sample newest = samples.getFirst();
        TidalMechanics.Sample fullest = samples.getFirst();
        TidalMechanics.Sample closest = samples.getFirst();
        TidalMechanics.Sample farthest = samples.getFirst();
        long target = when.toInstant().toEpochMilli();
        long bestMiss = Long.MAX_VALUE;
        int nearest = 0;
        for (int i = 0; i < samples.size(); i++) {
            TidalMechanics.Sample sample = samples.get(i);
            if (sample.amplitude() > peak.amplitude()) peak = sample;
            if (sample.amplitude() < trough.amplitude()) trough = sample;
            if (angleTo(sample.elongationDeg(), 0) < angleTo(newest.elongationDeg(), 0)) newest = sample;
            if (angleTo(sample.elongationDeg(), 180) < angleTo(fullest.elongationDeg(), 180)) fullest = sample;
            if (sample.moonDistanceKm() < closest.moonDistanceKm()) closest = sample;
            if (sample.moonDistanceKm() > farthest.moonDistanceKm()) farthest = sample;
            assertTrue(sample.amplitude() >= 0);
            assertTrue(sample.illuminated() >= 0 && sample.illuminated() <= 1);
            assertEquals(TidalMechanics.amplitude(sample.lunarForce(), sample.solarForce(), sample.elongationDeg()),
                    sample.amplitude(), 1e-9);
            long miss = Math.abs(sample.epochMillis() - target);
            if (miss < bestMiss) {
                bestMiss = miss;
                nearest = i;
            }
            if (i > 0) assertTrue(sample.epochMillis() > samples.get(i - 1).epochMillis());
        }
        assertEquals("spring", peak.regime());
        assertEquals("syzygy", peak.alignment());
        assertEquals("neap", trough.regime());
        assertEquals("quadrature", trough.alignment());
        assertTrue(peak.amplitude() > trough.amplitude() * 1.5);
        assertTrue(newest.illuminated() < 0.08, "new " + newest.illuminated());
        assertTrue(fullest.illuminated() > 0.92, "full " + fullest.illuminated());
        assertTrue(closest.lunarForce() > farthest.lunarForce());
        assertEquals(nearest, report.nowIndex());

        TidalMechanics.Sample current = report.current();
        assertEquals(0.0, current.offsetDays(), 1e-9);
        assertEquals(DateUtils.normalizeAngle(current.moonLongitudeDeg() - current.sunLongitudeDeg()),
                DateUtils.normalizeAngle(current.elongationDeg()), 1e-9);
        assertTrue(current.moonLongitudeDeg() >= 0 && current.moonLongitudeDeg() < 360);
        assertTrue(current.sunLongitudeDeg() >= 0 && current.sunLongitudeDeg() < 360);
        assertEquals(TidalMechanics.amplitude(current.lunarForce(), current.solarForce(), current.elongationDeg()),
                current.amplitude(), 1e-9);
        assertTrue(current.moonDistanceKm() > 350_000 && current.moonDistanceKm() < 420_000);

        Instant spring = Instant.parse(report.nextSpring());
        Instant neap = Instant.parse(report.nextNeap());
        assertFalse(spring.isBefore(when.toInstant().minusSeconds(120)));
        assertFalse(neap.isBefore(when.toInstant().minusSeconds(120)));
        assertTrue(Duration.between(when.toInstant(), spring).toDays() <= 16);
        assertTrue(Duration.between(when.toInstant(), neap).toDays() <= 9);
        assertFalse(spring.equals(neap));
    }

    @Test
    void sliderInstantsFormatToTheLocalClock() {
        DateTimeFormatter london = DateTimeFormatter.ofPattern("EEE d MMM uuuu · HH:mm", Locale.UK)
                .withZone(ZoneId.of("Europe/London"));
        DateTimeFormatter newYork = DateTimeFormatter.ofPattern("EEE d MMM uuuu · HH:mm", Locale.UK)
                .withZone(ZoneId.of("America/New_York"));
        assertEquals("Mon 14 Dec 2026 · 18:30", london.format(Instant.parse("2026-12-14T18:30:00Z")));
        assertEquals("Wed 16 Dec 2026 · 18:30", london.format(Instant.parse("2026-12-16T18:30:00Z")));
        assertNotEquals(
                london.format(Instant.parse("2026-12-14T18:30:00Z")),
                london.format(Instant.parse("2026-12-16T18:30:00Z")));
        assertEquals("Sun 13 Dec 2026 · 22:00", newYork.format(Instant.parse("2026-12-14T03:00:00Z")));
    }

    @Test
    void savedLocationHighAndLowFollowTheSlider() {
        ZoneId london = ZoneId.of("Europe/London");
        double lat = 51.3607;
        double lon = 1.0261;
        long evening = Instant.parse("2026-12-14T18:30:00Z").toEpochMilli();
        double jd = evening / 86_400_000.0 + 2440587.5;
        double moonLon = DateUtils.normalizeAngle(lon + TidalMechanics.greenwichSiderealDeg(jd));

        TidalMechanics.LocalPlace here = TidalMechanics.localPlace(lat, lon, moonLon, evening, london);
        assertEquals(0.0, here.hourAngleDeg(), 1e-6);
        assertEquals("high", here.state());
        assertEquals(1.0, here.relativeHeight(), 1e-9);
        assertEquals(Math.pow(Math.cos(Math.toRadians(lat)), 2), here.semidiurnalFactor(), 1e-12);
        assertTrue(here.semidiurnalFactor() > 0.3 && here.semidiurnalFactor() < 0.5);
        assertEquals("low", here.upcoming().low().kind());
        assertTrue(here.upcoming().low().hoursAhead() > 6.0 && here.upcoming().low().hoursAhead() < 6.4);
        assertTrue(here.upcoming().high().hoursAhead() > here.upcoming().low().hoursAhead());

        long dayStart = Instant.parse("2026-12-14T00:00:00Z").toEpochMilli();
        long dayEnd = Instant.parse("2026-12-15T00:00:00Z").toEpochMilli();
        assertFalse(here.dayTides().isEmpty());
        long highs = 0;
        long lows = 0;
        boolean highNow = false;
        for (TidalMechanics.DayTide tide : here.dayTides()) {
            assertTrue(tide.epochMillis() >= dayStart && tide.epochMillis() < dayEnd, String.valueOf(tide.epochMillis()));
            if (tide.kind().equals("high")) highs++;
            if (tide.kind().equals("low")) lows++;
            if (tide.kind().equals("high") && Math.abs(tide.epochMillis() - evening) < 60_000) highNow = true;
        }
        assertTrue(highNow);
        assertTrue(highs >= 1 && highs <= 2);
        assertTrue(lows >= 1 && lows <= 2);

        long later = Instant.parse("2026-12-16T18:30:00Z").toEpochMilli();
        double laterJd = later / 86_400_000.0 + 2440587.5;
        MoonEphemeris.Position movedMoon = MoonEphemeris.at(laterJd);
        TidalMechanics.LocalPlace moved = TidalMechanics.localPlace(
                lat, lon, movedMoon.moonLon(), later, london);
        assertNotEquals(here.dayTides().getFirst().epochMillis(), moved.dayTides().getFirst().epochMillis());
        assertTrue(moved.dayTides().getFirst().epochMillis() >= Instant.parse("2026-12-16T00:00:00Z").toEpochMilli());
        assertTrue(moved.dayTides().getLast().epochMillis() < Instant.parse("2026-12-17T00:00:00Z").toEpochMilli());

        assertEquals("low", TidalMechanics.localTideState(90));
        assertEquals(0.0, TidalMechanics.relativeHeight(90), 1e-12);
        assertEquals(0.5, TidalMechanics.relativeHeight(45), 1e-12);
        assertEquals("falling", TidalMechanics.localTideState(45));
        assertEquals("rising", TidalMechanics.localTideState(135));
        assertEquals(0.0, TidalMechanics.semidiurnalFactor(90), 1e-12);
        assertThrows(IllegalArgumentException.class,
                () -> TidalMechanics.localPlace(91, lon, moonLon, evening, london));
    }

    private static boolean nearZero(double elongation) {
        double d = angleTo(elongation, 0);
        return d < 2.0;
    }

    private static double angleTo(double elongation, double target) {
        double d = Math.abs(DateUtils.normalizeAngle(elongation) - target);
        return Math.min(d, 360.0 - d);
    }
}
