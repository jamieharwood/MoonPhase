package org.iHarwood;

import java.util.Collections;
import java.util.Map;

/**
 * Immutable snapshot of all computed astronomical metrics.
 * Jackson-serialisable via its record accessors.
 *
 * Use {@link Builder} to construct instances safely — avoids fragile positional constructors.
 */
public record AstronomicalSnapshot(
        // Moon
        String moonPhaseName,
        int moonIlluminationPercent,
        String moonPhaseIcon,
        String[] moonAsciiArt,
        int moonAgeDays,
        int daysUntilFullMoon,

        // Distances in AU
        double sunDistanceAu,
        double mercuryDistanceAu,
        double venusDistanceAu,
        double marsDistanceAu,
        double jupiterDistanceAu,
        double saturnDistanceAu,
        double uranusDistanceAu,
        double neptuneDistanceAu,
        double plutoDistanceAu,
        double voyager1HelioDistanceAu,
        double voyager2HelioDistanceAu,

        // Moon distance in km
        double moonDistanceKm,

        // Equilibrium tidal index (1 = the Moon alone at its mean distance), see TidalMechanics
        double tidalIndex,

        // Deep-space probes in AU
        double voyager1DistanceAu,
        double voyager2DistanceAu,
        double newHorizonsDistanceAu,
        double jamesWebbDistanceKm,

        // Earth orbital speed
        double earthSpeedKmPerSec,
        double earthSpeedKmPerHour,

        // Daylight
        double daylightHours,

        // Earth axial tilt
        double earthAxialTiltDegrees,

        // Light travel times (formatted strings)
        String lightTimeSunToEarth,
        String lightTimeSunToMercury,
        String lightTimeSunToVenus,
        String lightTimeSunToMars,
        String lightTimeSunToJupiter,
        String lightTimeSunToSaturn,
        String lightTimeSunToUranus,
        String lightTimeSunToNeptune,
        String lightTimeSunToPluto,
        String lightTimeSunToVoyager1,
        String lightTimeSunToVoyager2,

        // LEO (Low Earth Orbit)
        double issAltitudeKm,
        double tiangongAltitudeKm,
        double hubbleAltitudeKm,
        int starlinkSatelliteCount,
        int kuiperSatelliteCount,
        int totalSatellitesInOrbit,

        // Upcoming events (days)
        long daysUntilSummerSolstice,
        long daysUntilWinterSolstice,
        long daysUntilPerihelion,
        long daysUntilAphelion,

        // Sunrise / Sunset (approximate UTC times, e.g. "06:32")
        String sunriseTime,
        String sunsetTime,

        // Aurora geomagnetic activity (NOAA Kp index 0–9, -1 if unavailable)
        double auroraKpIndex,

        // ISS crew aboard (-1 if unavailable)
        int issCrew,

        // Total humans in space and per-craft breakdown (-1 / empty if unavailable)
        int totalPeopleInSpace,
        Map<String, Integer> craftOccupancy,

        // Sun → planet distances (AU) for the planets whose *DistanceAu fields above are
        // Earth → planet (kept for history graphs and Awtrix); the dashboard's Sun-relative
        // table and the light-travel times use these.
        double marsHelioDistanceAu,
        double jupiterHelioDistanceAu,
        double saturnHelioDistanceAu,

        // Next true new / full moon (ISO-8601 UTC instants, e.g. "2026-12-09T00:52:00Z")
        String nextNewMoon,
        String nextFullMoon,

        // Next moonrise / moonset at the configured location (ISO-8601 UTC instants);
        // null when there is none in the next 30 hours (e.g. near the poles)
        String nextMoonrise,
        String nextMoonset,

        // Metadata
        String lastUpdated
) {
    /**
     * Named-field builder — prevents field-ordering bugs in the 35-arg record constructor.
     */
    public static Builder builder() {
        return new Builder();
    }

    public static final class Builder {
        private String moonPhaseName;
        private int moonIlluminationPercent;
        private String moonPhaseIcon;
        private String[] moonAsciiArt;
        private int moonAgeDays;
        private int daysUntilFullMoon;
        private double sunDistanceAu;
        private double mercuryDistanceAu;
        private double venusDistanceAu;
        private double marsDistanceAu;
        private double jupiterDistanceAu;
        private double saturnDistanceAu;
        private double uranusDistanceAu;
        private double neptuneDistanceAu;
        private double plutoDistanceAu;
        private double voyager1HelioDistanceAu;
        private double voyager2HelioDistanceAu;
        private double moonDistanceKm;
        private double tidalIndex;
        private double voyager1DistanceAu;
        private double voyager2DistanceAu;
        private double newHorizonsDistanceAu;
        private double jamesWebbDistanceKm;
        private double earthSpeedKmPerSec;
        private double earthSpeedKmPerHour;
        private double daylightHours;
        private double earthAxialTiltDegrees;
        private String lightTimeSunToEarth;
        private String lightTimeSunToMercury;
        private String lightTimeSunToVenus;
        private String lightTimeSunToMars;
        private String lightTimeSunToJupiter;
        private String lightTimeSunToSaturn;
        private String lightTimeSunToUranus;
        private String lightTimeSunToNeptune;
        private String lightTimeSunToPluto;
        private String lightTimeSunToVoyager1;
        private String lightTimeSunToVoyager2;
        private double issAltitudeKm;
        private double tiangongAltitudeKm;
        private double hubbleAltitudeKm;
        private int starlinkSatelliteCount;
        private int kuiperSatelliteCount;
        private int totalSatellitesInOrbit;
        private long daysUntilSummerSolstice;
        private long daysUntilWinterSolstice;
        private long daysUntilPerihelion;
        private long daysUntilAphelion;
        private String sunriseTime;
        private String sunsetTime;
        private double auroraKpIndex = -1.0;
        private int issCrew = -1;
        private int totalPeopleInSpace = -1;
        private Map<String, Integer> craftOccupancy = Collections.emptyMap();
        private double marsHelioDistanceAu;
        private double jupiterHelioDistanceAu;
        private double saturnHelioDistanceAu;
        private String nextNewMoon;
        private String nextFullMoon;
        private String nextMoonrise;
        private String nextMoonset;
        private String lastUpdated;

        private Builder() {}

        public Builder moonPhaseName(String v)          { this.moonPhaseName = v; return this; }
        public Builder moonIlluminationPercent(int v)    { this.moonIlluminationPercent = v; return this; }
        public Builder moonPhaseIcon(String v)           { this.moonPhaseIcon = v; return this; }
        public Builder moonAsciiArt(String[] v)          { this.moonAsciiArt = v; return this; }
        public Builder moonAgeDays(int v)                { this.moonAgeDays = v; return this; }
        public Builder daysUntilFullMoon(int v)          { this.daysUntilFullMoon = v; return this; }
        public Builder sunDistanceAu(double v)              { this.sunDistanceAu = v; return this; }
        public Builder mercuryDistanceAu(double v)          { this.mercuryDistanceAu = v; return this; }
        public Builder venusDistanceAu(double v)            { this.venusDistanceAu = v; return this; }
        public Builder marsDistanceAu(double v)             { this.marsDistanceAu = v; return this; }
        public Builder jupiterDistanceAu(double v)          { this.jupiterDistanceAu = v; return this; }
        public Builder saturnDistanceAu(double v)           { this.saturnDistanceAu = v; return this; }
        public Builder uranusDistanceAu(double v)           { this.uranusDistanceAu = v; return this; }
        public Builder neptuneDistanceAu(double v)          { this.neptuneDistanceAu = v; return this; }
        public Builder plutoDistanceAu(double v)            { this.plutoDistanceAu = v; return this; }
        public Builder voyager1HelioDistanceAu(double v)    { this.voyager1HelioDistanceAu = v; return this; }
        public Builder voyager2HelioDistanceAu(double v)    { this.voyager2HelioDistanceAu = v; return this; }
        public Builder moonDistanceKm(double v)             { this.moonDistanceKm = v; return this; }
        public Builder tidalIndex(double v)                 { this.tidalIndex = v; return this; }
        public Builder voyager1DistanceAu(double v)      { this.voyager1DistanceAu = v; return this; }
        public Builder voyager2DistanceAu(double v)      { this.voyager2DistanceAu = v; return this; }
        public Builder newHorizonsDistanceAu(double v)   { this.newHorizonsDistanceAu = v; return this; }
        public Builder jamesWebbDistanceKm(double v)     { this.jamesWebbDistanceKm = v; return this; }
        public Builder earthSpeedKmPerSec(double v)      { this.earthSpeedKmPerSec = v; return this; }
        public Builder earthSpeedKmPerHour(double v)     { this.earthSpeedKmPerHour = v; return this; }
        public Builder daylightHours(double v)           { this.daylightHours = v; return this; }
        public Builder earthAxialTiltDegrees(double v)   { this.earthAxialTiltDegrees = v; return this; }
        public Builder lightTimeSunToEarth(String v)     { this.lightTimeSunToEarth = v; return this; }
        public Builder lightTimeSunToMercury(String v)   { this.lightTimeSunToMercury = v; return this; }
        public Builder lightTimeSunToVenus(String v)     { this.lightTimeSunToVenus = v; return this; }
        public Builder lightTimeSunToMars(String v)      { this.lightTimeSunToMars = v; return this; }
        public Builder lightTimeSunToJupiter(String v)   { this.lightTimeSunToJupiter = v; return this; }
        public Builder lightTimeSunToSaturn(String v)    { this.lightTimeSunToSaturn = v; return this; }
        public Builder lightTimeSunToUranus(String v)    { this.lightTimeSunToUranus = v; return this; }
        public Builder lightTimeSunToNeptune(String v)   { this.lightTimeSunToNeptune = v; return this; }
        public Builder lightTimeSunToPluto(String v)     { this.lightTimeSunToPluto = v; return this; }
        public Builder lightTimeSunToVoyager1(String v)  { this.lightTimeSunToVoyager1 = v; return this; }
        public Builder lightTimeSunToVoyager2(String v)  { this.lightTimeSunToVoyager2 = v; return this; }
        public Builder issAltitudeKm(double v)           { this.issAltitudeKm = v; return this; }
        public Builder tiangongAltitudeKm(double v)      { this.tiangongAltitudeKm = v; return this; }
        public Builder hubbleAltitudeKm(double v)        { this.hubbleAltitudeKm = v; return this; }
        public Builder starlinkSatelliteCount(int v)     { this.starlinkSatelliteCount = v; return this; }
        public Builder kuiperSatelliteCount(int v)       { this.kuiperSatelliteCount = v; return this; }
        public Builder totalSatellitesInOrbit(int v)     { this.totalSatellitesInOrbit = v; return this; }
        public Builder daysUntilSummerSolstice(long v)   { this.daysUntilSummerSolstice = v; return this; }
        public Builder daysUntilWinterSolstice(long v)   { this.daysUntilWinterSolstice = v; return this; }
        public Builder daysUntilPerihelion(long v)       { this.daysUntilPerihelion = v; return this; }
        public Builder daysUntilAphelion(long v)         { this.daysUntilAphelion = v; return this; }
        public Builder sunriseTime(String v)            { this.sunriseTime = v; return this; }
        public Builder sunsetTime(String v)             { this.sunsetTime = v; return this; }
        public Builder auroraKpIndex(double v)          { this.auroraKpIndex = v; return this; }
        public Builder issCrew(int v)                   { this.issCrew = v; return this; }
        public Builder totalPeopleInSpace(int v)        { this.totalPeopleInSpace = v; return this; }
        public Builder craftOccupancy(Map<String, Integer> v) { this.craftOccupancy = v != null ? v : Collections.emptyMap(); return this; }
        public Builder marsHelioDistanceAu(double v)    { this.marsHelioDistanceAu = v; return this; }
        public Builder jupiterHelioDistanceAu(double v) { this.jupiterHelioDistanceAu = v; return this; }
        public Builder saturnHelioDistanceAu(double v)  { this.saturnHelioDistanceAu = v; return this; }
        public Builder nextNewMoon(String v)            { this.nextNewMoon = v; return this; }
        public Builder nextFullMoon(String v)           { this.nextFullMoon = v; return this; }
        public Builder nextMoonrise(String v)           { this.nextMoonrise = v; return this; }
        public Builder nextMoonset(String v)            { this.nextMoonset = v; return this; }
        public Builder lastUpdated(String v)             { this.lastUpdated = v; return this; }

        public AstronomicalSnapshot build() {
            return new AstronomicalSnapshot(
                    moonPhaseName, moonIlluminationPercent, moonPhaseIcon, moonAsciiArt,
                    moonAgeDays, daysUntilFullMoon,
                    sunDistanceAu, mercuryDistanceAu, venusDistanceAu,
                    marsDistanceAu, jupiterDistanceAu, saturnDistanceAu,
                    uranusDistanceAu, neptuneDistanceAu, plutoDistanceAu,
                    voyager1HelioDistanceAu, voyager2HelioDistanceAu,
                    moonDistanceKm, tidalIndex,
                    voyager1DistanceAu, voyager2DistanceAu, newHorizonsDistanceAu, jamesWebbDistanceKm,
                    earthSpeedKmPerSec, earthSpeedKmPerHour,
                    daylightHours, earthAxialTiltDegrees,
                    lightTimeSunToEarth, lightTimeSunToMercury, lightTimeSunToVenus,
                    lightTimeSunToMars, lightTimeSunToJupiter, lightTimeSunToSaturn,
                    lightTimeSunToUranus, lightTimeSunToNeptune, lightTimeSunToPluto,
                    lightTimeSunToVoyager1, lightTimeSunToVoyager2,
                    issAltitudeKm, tiangongAltitudeKm, hubbleAltitudeKm,
                    starlinkSatelliteCount, kuiperSatelliteCount, totalSatellitesInOrbit,
                     daysUntilSummerSolstice, daysUntilWinterSolstice,
                     daysUntilPerihelion, daysUntilAphelion,
                     sunriseTime, sunsetTime, auroraKpIndex, issCrew,
                     totalPeopleInSpace, craftOccupancy,
                     marsHelioDistanceAu, jupiterHelioDistanceAu, saturnHelioDistanceAu,
                     nextNewMoon, nextFullMoon,
                     nextMoonrise, nextMoonset,
                     lastUpdated
             );
        }
    }
}
