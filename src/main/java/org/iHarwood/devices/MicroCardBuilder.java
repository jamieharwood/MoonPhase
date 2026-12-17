package org.iHarwood.devices;

import org.iHarwood.AstronomicalDataService;
import org.iHarwood.AstronomicalSnapshot;
import org.iHarwood.MoonPhaseModule.SkyEvents;
import org.iHarwood.MoonPhaseModule.TidalMechanics;
import org.iHarwood.feeds.AsteroidsFeed;
import org.iHarwood.feeds.AsteroidsReport;
import org.iHarwood.feeds.CometsFeed;
import org.iHarwood.feeds.CometsReport;
import org.iHarwood.feeds.FeedCache;
import org.iHarwood.feeds.LaunchesFeed;
import org.iHarwood.feeds.LaunchesReport;
import org.iHarwood.feeds.SolarActivityFeed;
import org.iHarwood.feeds.SolarActivityReport;
import org.iHarwood.feeds.SpaceWeatherFeed;
import org.iHarwood.feeds.SpaceWeatherReport;
import org.iHarwood.meteors.MeteorShowerCalendar;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Compact JSON for the micro-cards, built from the snapshot and feeds the dashboard already
 * uses. {@link #DASHBOARD} is one card per dashboard card, in the default page order.
 * {@link CardAllocator#POOL} is the shorter set a virtual display rotates through, and it is
 * left as it is. No sunrise or sunset times: those belong to the server's location and are
 * left off a card that may sit anywhere.
 */
@Component
@ConditionalOnWebApplication
public class MicroCardBuilder {

    /**
     * One micro-card id per dashboard card, in the default page order. The display rotation
     * does not use this list.
     */
    public static final List<String> DASHBOARD = List.of(
            "moon", "radiant", "tides", "tonight", "system", "earth", "aurora", "solar",
            "near", "passes", "deep", "seasons", "sky", "launches", "asteroids", "comets", "history");

    private final Clock clock;
    private final AstronomicalDataService snapshots;
    private final ObjectProvider<SpaceWeatherFeed> weather;
    private final ObjectProvider<LaunchesFeed> launches;
    private final ObjectProvider<SolarActivityFeed> solar;
    private final ObjectProvider<AsteroidsFeed> asteroids;
    private final ObjectProvider<CometsFeed> comets;

    @Autowired
    public MicroCardBuilder(AstronomicalDataService snapshots,
                            ObjectProvider<SpaceWeatherFeed> weather,
                            ObjectProvider<LaunchesFeed> launches,
                            ObjectProvider<SolarActivityFeed> solar,
                            ObjectProvider<AsteroidsFeed> asteroids,
                            ObjectProvider<CometsFeed> comets) {
        this(Clock.systemUTC(), snapshots, weather, launches, solar, asteroids, comets);
    }

    /** Fixture builds, with no feeds and no snapshot service. */
    MicroCardBuilder(Clock clock) {
        this(clock, null, null, null, null, null, null);
    }

    private MicroCardBuilder(Clock clock, AstronomicalDataService snapshots,
                             ObjectProvider<SpaceWeatherFeed> weather,
                             ObjectProvider<LaunchesFeed> launches,
                             ObjectProvider<SolarActivityFeed> solar,
                             ObjectProvider<AsteroidsFeed> asteroids,
                             ObjectProvider<CometsFeed> comets) {
        this.clock = clock;
        this.snapshots = snapshots;
        this.weather = weather;
        this.launches = launches;
        this.solar = solar;
        this.asteroids = asteroids;
        this.comets = comets;
    }

    public boolean known(String card) {
        return card != null && (DASHBOARD.contains(card) || CardAllocator.POOL.contains(card));
    }

    public Map<String, Object> build(String card) {
        return build(card, clock.instant(), liveSources());
    }

    public List<Map<String, Object>> buildAll() {
        Instant now = clock.instant();
        Sources sources = liveSources();
        return DASHBOARD.stream().map(card -> build(card, now, sources)).toList();
    }

    public Map<String, Object> build(String card, Instant now, Sources sources) {
        Map<String, Object> body = shell(card, now);
        Map<String, Object> data = switch (card) {
            case "moon" -> moon(sources.snapshot());
            case "tides" -> tides(now);
            case "tonight" -> tonight(sources.snapshot());
            case "aurora" -> aurora(sources.weather());
            case "meteors" -> meteors(now);
            case "launches" -> launches(sources.launches(), now);
            case "events" -> events(now);
            case "solar" -> solar(sources.solar());
            case "radiant" -> radiant(now);
            case "system" -> system(sources.snapshot());
            case "earth" -> earth(sources.snapshot());
            case "near" -> near(sources.snapshot());
            case "passes" -> passes(sources.snapshot());
            case "deep" -> deep(sources.snapshot());
            case "seasons" -> seasons(sources.snapshot());
            case "sky" -> sky(now);
            case "asteroids" -> asteroids(sources.asteroids(), now);
            case "comets" -> comets(sources.comets(), now);
            case "history" -> history(sources.snapshot());
            default -> null;
        };
        if (data == null) return null;
        boolean ready = !Boolean.FALSE.equals(data.remove("ready"));
        body.put("ready", ready);
        body.put("data", data);
        return body;
    }

    private Sources liveSources() {
        AstronomicalSnapshot snapshot = snapshots == null ? null : snapshots.getLatestSnapshot();
        return new Sources(snapshot, feed(weather, SpaceWeatherFeed::spaceWeather),
                feed(launches, LaunchesFeed::upcoming), feed(solar, SolarActivityFeed::activity),
                feed(asteroids, feed -> feed.approaches(1)), feed(comets, CometsFeed::bright));
    }

    private static <T, F> T feed(ObjectProvider<F> provider, java.util.function.Function<F, Optional<FeedCache.Snapshot<T>>> read) {
        if (provider == null) return null;
        F bean = provider.getIfAvailable();
        if (bean == null) return null;
        try {
            return read.apply(bean).map(FeedCache.Snapshot::value).orElse(null);
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static Map<String, Object> shell(String card, Instant now) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("card", card);
        body.put("title", title(card));
        body.put("kicker", kicker(card));
        body.put("version", now.toString());
        body.put("footer", "Orbitly");
        return body;
    }

    public static String title(String card) {
        return switch (card) {
            case "moon" -> "Moon Phase";
            case "tides" -> "Earth-Moon Tides";
            case "tonight" -> "Tonight";
            case "aurora" -> "Aurora";
            case "meteors" -> "Meteor Showers";
            case "launches" -> "Next Launch";
            case "events" -> "Upcoming Events";
            case "solar" -> "Solar Activity";
            case "radiant" -> "Radiant";
            case "system" -> "Solar System";
            case "earth" -> "Earth";
            case "near" -> "Near Earth";
            case "passes" -> "Overhead";
            case "deep" -> "Deep Space";
            case "seasons" -> "Upcoming Events";
            case "sky" -> "Showers and Eclipses";
            case "asteroids" -> "Close Approach";
            case "comets" -> "Comet";
            case "history" -> "History";
            default -> card;
        };
    }

    public static String kicker(String card) {
        return switch (card) {
            case "moon" -> "MOON PHASE";
            case "tides" -> "EARTH-MOON TIDES";
            case "tonight" -> "TONIGHT";
            case "aurora" -> "AURORA";
            case "meteors" -> "METEOR SHOWERS";
            case "launches" -> "NEXT LAUNCH";
            case "events" -> "UPCOMING EVENTS";
            case "solar" -> "SOLAR ACTIVITY";
            case "radiant" -> "RADIANT";
            case "system" -> "SOLAR SYSTEM";
            case "earth" -> "EARTH";
            case "near" -> "NEAR EARTH";
            case "passes" -> "OVERHEAD";
            case "deep" -> "DEEP SPACE";
            case "seasons" -> "EVENTS";
            case "sky" -> "SHOWERS";
            case "asteroids" -> "CLOSE APPROACH";
            case "comets" -> "COMET";
            case "history" -> "HISTORY";
            default -> card;
        };
    }

    private static Map<String, Object> moon(AstronomicalSnapshot snapshot) {
        Map<String, Object> data = new LinkedHashMap<>();
        if (snapshot == null || snapshot.moonPhaseName() == null) {
            data.put("ready", false);
            return data;
        }
        data.put("phase", snapshot.moonPhaseName());
        data.put("illumination", snapshot.moonIlluminationPercent());
        data.put("ageDays", snapshot.moonAgeDays());
        data.put("waxing", snapshot.moonAgeDays() < 15);
        data.put("nextFullMoon", snapshot.nextFullMoon());
        data.put("distanceKm", Math.round(snapshot.moonDistanceKm()));
        return data;
    }

    private static Map<String, Object> tonight(AstronomicalSnapshot snapshot) {
        Map<String, Object> data = new LinkedHashMap<>();
        if (snapshot == null || snapshot.moonPhaseName() == null) {
            data.put("ready", false);
            return data;
        }
        data.put("phase", snapshot.moonPhaseName());
        data.put("illumination", snapshot.moonIlluminationPercent());
        data.put("waxing", snapshot.moonAgeDays() < 15);
        data.put("moonset", snapshot.nextMoonset());
        data.put("daysUntilFullMoon", snapshot.daysUntilFullMoon());
        return data;
    }

    /**
     * Equilibrium high and low at Greenwich (longitude 0), the same geometry as the tides card.
     * There are no heights in metres and no harbour times.
     */
    static Map<String, Object> tides(Instant now) {
        ZonedDateTime utc = now.atZone(ZoneOffset.UTC);
        TidalMechanics.Report report = TidalMechanics.report(utc);
        TidalMechanics.Sample current = report.current();
        double jd = current.epochMillis() / 86_400_000.0 + 2440587.5;
        double hour = TidalMechanics.lunarHourAngleDeg(0.0, current.moonLongitudeDeg(), jd);
        boolean falling = Math.sin(Math.toRadians(2.0 * hour)) >= 0;
        TidalMechanics.HighAndLow next = TidalMechanics.nextHighAndLow(hour);
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("falling", falling);
        data.put("nextLow", Instant.ofEpochMilli(current.epochMillis()
                + Math.round(next.low().hoursAhead() * 3_600_000.0)).toString());
        data.put("nextHigh", Instant.ofEpochMilli(current.epochMillis()
                + Math.round(next.high().hoursAhead() * 3_600_000.0)).toString());
        data.put("regime", current.regime());
        data.put("nextSpring", report.nextSpring());
        data.put("place", "Greenwich, UK time");
        data.put("model", "Equilibrium model");
        return data;
    }

    private static Map<String, Object> aurora(SpaceWeatherReport.Report weather) {
        Map<String, Object> data = new LinkedHashMap<>();
        if (weather == null || weather.kp() == null || weather.kp().isEmpty()) {
            data.put("ready", false);
            return data;
        }
        SpaceWeatherReport.KpPoint current = null;
        for (SpaceWeatherReport.KpPoint point : weather.kp()) {
            if (point.current()) current = point;
        }
        if (current == null) current = weather.kp().getLast();
        double kp = current.kp();
        data.put("kp", kp);
        data.put("level", kpLevel(kp));
        SpaceWeatherReport.SolarWind wind = weather.solarWind();
        if (wind != null && wind.speed() != null) data.put("speed", (int) Math.round(wind.speed()));
        if (wind != null && wind.bzGsm() != null) data.put("bz", wind.bzGsm());
        String g = weather.gScale() == null ? null : weather.gScale().current();
        data.put("gScale", g == null || g.isBlank() || "0".equals(g) ? "0" : g);
        return data;
    }

    static String kpLevel(double kp) {
        if (kp >= 7) return "strong";
        if (kp >= 5) return "storm";
        if (kp >= 4) return "active";
        if (kp >= 3) return "unsettled";
        return "quiet";
    }

    private static Map<String, Object> meteors(Instant now) {
        LocalDate today = LocalDate.ofInstant(now, ZoneOffset.UTC);
        MeteorShowerCalendar.Report report = MeteorShowerCalendar.report(today);
        MeteorShowerCalendar.Shower next = report.showers().stream()
                .filter(shower -> shower.daysToPeak() >= 0)
                .min(Comparator.comparingLong(MeteorShowerCalendar.Shower::daysToPeak)
                        .thenComparing(MeteorShowerCalendar.Shower::id))
                .orElse(null);
        Map<String, Object> data = new LinkedHashMap<>();
        if (next == null) {
            data.put("ready", false);
            return data;
        }
        data.put("name", next.name());
        data.put("peakDate", next.peakDate());
        data.put("daysToPeak", next.daysToPeak());
        data.put("moonLit", next.peakMoonIlluminationPercent());
        data.put("rating", next.peakMoonRating());
        data.put("zhr", next.zhr());
        return data;
    }

    private static Map<String, Object> launches(LaunchesReport.Page page, Instant now) {
        Map<String, Object> data = new LinkedHashMap<>();
        if (page == null || page.launches() == null) {
            data.put("ready", false);
            return data;
        }
        LaunchesReport.Launch next = page.launches().stream()
                .filter(launch -> launch.net() != null)
                .filter(launch -> {
                    try {
                        return Instant.parse(launch.net()).isAfter(now);
                    } catch (RuntimeException e) {
                        return false;
                    }
                })
                .min(Comparator.comparing(LaunchesReport.Launch::net))
                .orElse(null);
        if (next == null) {
            data.put("ready", false);
            return data;
        }
        data.put("mission", mission(next));
        data.put("rocket", next.rocket());
        data.put("provider", next.provider());
        data.put("net", next.net());
        data.put("netPrecision", next.netPrecision());
        data.put("status", next.status() == null ? "" : next.status().abbrev());
        data.put("statusName", next.status() == null ? "" : next.status().name());
        return data;
    }

    private static String mission(LaunchesReport.Launch launch) {
        String name = launch.name() == null ? "" : launch.name();
        int bar = name.lastIndexOf('|');
        String tail = bar >= 0 ? name.substring(bar + 1).trim() : name.trim();
        if (!tail.isEmpty()) return tail;
        return launch.missionName() == null ? name : launch.missionName();
    }

    private static Map<String, Object> events(Instant now) {
        LocalDate today = LocalDate.ofInstant(now, ZoneOffset.UTC);
        List<Map<String, Object>> upcoming = SkyEvents.upcoming(today, 8).stream()
                .map(event -> SkyEvents.view(event, today))
                .toList();
        Map<String, Object> data = new LinkedHashMap<>();
        if (upcoming.isEmpty()) {
            data.put("ready", false);
            return data;
        }
        Map<String, Object> first = upcoming.getFirst();
        data.put("name", first.get("name"));
        data.put("date", first.get("date"));
        data.put("days", first.get("daysFromToday"));
        if (first.get("moonLitPercent") != null) data.put("moonLit", first.get("moonLitPercent"));
        if (upcoming.size() > 1) {
            Map<String, Object> then = upcoming.get(1);
            data.put("thenName", then.get("name"));
            data.put("thenDate", then.get("date"));
        }
        return data;
    }

    private static Map<String, Object> solar(SolarActivityReport.Report report) {
        Map<String, Object> data = new LinkedHashMap<>();
        if (report == null || report.xray() == null || report.xray().currentClass() == null) {
            data.put("ready", false);
            return data;
        }
        SolarActivityReport.Xray xray = report.xray();
        data.put("currentClass", xray.currentClass());
        data.put("scale", xray.currentScale());
        data.put("level", solarLevel(xray.currentScale()));
        data.put("peak24hClass", xray.peak24hClass());
        if (report.sunspots() != null) {
            data.put("sunspots", (int) Math.round(report.sunspots().ssn()));
            data.put("sunspotPeriod", report.sunspots().period());
        }
        data.put("cme", report.cme() != null);
        return data;
    }

    static String solarLevel(String scale) {
        return switch (scale == null ? "" : scale) {
            case "A" -> "very_low";
            case "B" -> "low";
            case "C" -> "moderate";
            case "M" -> "high";
            case "X" -> "very_high";
            default -> "low";
        };
    }

    /** Next shower, with the constellation the radiant card draws. */
    private static Map<String, Object> radiant(Instant now) {
        MeteorShowerCalendar.Shower next = nextShower(now);
        Map<String, Object> data = new LinkedHashMap<>();
        if (next == null) {
            data.put("ready", false);
            return data;
        }
        data.put("id", next.id());
        data.put("name", next.name());
        data.put("constellation", next.constellation());
        data.put("peakDate", next.peakDate());
        data.put("daysToPeak", next.daysToPeak());
        data.put("zhr", next.zhr());
        data.put("speed", next.velocityKmS());
        return data;
    }

    /** Sun and the three planets the orrery card leads with. Distances are from the Sun. */
    private static Map<String, Object> system(AstronomicalSnapshot snapshot) {
        Map<String, Object> data = new LinkedHashMap<>();
        if (snapshot == null || snapshot.sunDistanceAu() <= 0) {
            data.put("ready", false);
            return data;
        }
        data.put("sunAu", snapshot.sunDistanceAu());
        data.put("marsAu", snapshot.marsHelioDistanceAu() > 0 ? snapshot.marsHelioDistanceAu() : snapshot.marsDistanceAu());
        data.put("jupiterAu", snapshot.jupiterHelioDistanceAu() > 0 ? snapshot.jupiterHelioDistanceAu() : snapshot.jupiterDistanceAu());
        data.put("saturnAu", snapshot.saturnHelioDistanceAu() > 0 ? snapshot.saturnHelioDistanceAu() : snapshot.saturnDistanceAu());
        return data;
    }

    /** Orbital speed, tilt and the next solstice. Daylight and rise/set stay off this card. */
    private static Map<String, Object> earth(AstronomicalSnapshot snapshot) {
        Map<String, Object> data = new LinkedHashMap<>();
        if (snapshot == null || snapshot.earthSpeedKmPerSec() <= 0) {
            data.put("ready", false);
            return data;
        }
        data.put("speed", snapshot.earthSpeedKmPerSec());
        data.put("tilt", snapshot.earthAxialTiltDegrees());
        long summer = snapshot.daysUntilSummerSolstice();
        long winter = snapshot.daysUntilWinterSolstice();
        data.put("solstice", summer <= winter ? "summer" : "winter");
        data.put("solsticeDays", summer <= winter ? summer : winter);
        return data;
    }

    private static Map<String, Object> near(AstronomicalSnapshot snapshot) {
        Map<String, Object> data = new LinkedHashMap<>();
        if (snapshot == null) {
            data.put("ready", false);
            return data;
        }
        boolean any = false;
        if (snapshot.totalPeopleInSpace() >= 0) {
            data.put("people", snapshot.totalPeopleInSpace());
            any = true;
        }
        if (snapshot.issCrew() >= 0) {
            data.put("issCrew", snapshot.issCrew());
            any = true;
        }
        if (snapshot.issAltitudeKm() > 0) {
            data.put("issKm", Math.round(snapshot.issAltitudeKm()));
            any = true;
        }
        if (!any) data.put("ready", false);
        return data;
    }

    /** Altitudes only. Pass times are calculated in the browser for a saved place. */
    private static Map<String, Object> passes(AstronomicalSnapshot snapshot) {
        Map<String, Object> data = new LinkedHashMap<>();
        if (snapshot == null) {
            data.put("ready", false);
            return data;
        }
        boolean any = false;
        if (snapshot.issAltitudeKm() > 0) {
            data.put("issKm", Math.round(snapshot.issAltitudeKm()));
            any = true;
        }
        if (snapshot.tiangongAltitudeKm() > 0) {
            data.put("tiangongKm", Math.round(snapshot.tiangongAltitudeKm()));
            any = true;
        }
        if (snapshot.hubbleAltitudeKm() > 0) {
            data.put("hubbleKm", Math.round(snapshot.hubbleAltitudeKm()));
            any = true;
        }
        if (!any) data.put("ready", false);
        return data;
    }

    private static Map<String, Object> deep(AstronomicalSnapshot snapshot) {
        Map<String, Object> data = new LinkedHashMap<>();
        if (snapshot == null) {
            data.put("ready", false);
            return data;
        }
        boolean any = false;
        if (snapshot.jamesWebbDistanceKm() > 0) {
            data.put("jwstKm", Math.round(snapshot.jamesWebbDistanceKm()));
            any = true;
        }
        if (snapshot.voyager1DistanceAu() > 0) {
            data.put("voyager1Au", snapshot.voyager1DistanceAu());
            any = true;
        }
        if (snapshot.voyager2DistanceAu() > 0) {
            data.put("voyager2Au", snapshot.voyager2DistanceAu());
            any = true;
        }
        if (snapshot.newHorizonsDistanceAu() > 0) {
            data.put("newHorizonsAu", snapshot.newHorizonsDistanceAu());
            any = true;
        }
        if (!any) data.put("ready", false);
        return data;
    }

    /** The four countdowns on the Upcoming Events card. */
    private static Map<String, Object> seasons(AstronomicalSnapshot snapshot) {
        Map<String, Object> data = new LinkedHashMap<>();
        if (snapshot == null) {
            data.put("ready", false);
            return data;
        }
        data.put("summer", snapshot.daysUntilSummerSolstice());
        data.put("winter", snapshot.daysUntilWinterSolstice());
        data.put("perihelion", snapshot.daysUntilPerihelion());
        data.put("aphelion", snapshot.daysUntilAphelion());
        return data;
    }

    /** Next shower, plus the next eclipse, for the sky-calendar card. */
    private static Map<String, Object> sky(Instant now) {
        MeteorShowerCalendar.Shower next = nextShower(now);
        Map<String, Object> data = new LinkedHashMap<>();
        if (next == null) {
            data.put("ready", false);
            return data;
        }
        data.put("id", next.id());
        data.put("name", next.name());
        data.put("peakDate", next.peakDate());
        data.put("daysToPeak", next.daysToPeak());
        data.put("zhr", next.zhr());
        LocalDate today = LocalDate.ofInstant(now, ZoneOffset.UTC);
        SkyEvents.upcoming(today, 40).stream()
                .filter(event -> event.kind() != SkyEvents.Kind.METEOR_SHOWER)
                .findFirst()
                .ifPresent(eclipse -> {
                    data.put("eclipseKey", eclipse.key());
                    data.put("eclipseName", eclipse.name());
                    data.put("eclipseDate", eclipse.date().toString());
                });
        return data;
    }

    private static MeteorShowerCalendar.Shower nextShower(Instant now) {
        LocalDate today = LocalDate.ofInstant(now, ZoneOffset.UTC);
        return MeteorShowerCalendar.report(today).showers().stream()
                .filter(shower -> shower.daysToPeak() >= 0)
                .min(Comparator.comparingLong(MeteorShowerCalendar.Shower::daysToPeak)
                        .thenComparing(MeteorShowerCalendar.Shower::id))
                .orElse(null);
    }

    private static Map<String, Object> asteroids(AsteroidsReport.Page page, Instant now) {
        Map<String, Object> data = new LinkedHashMap<>();
        if (page == null) {
            data.put("ready", false);
            return data;
        }
        AsteroidsReport.Page upcoming = page.upcoming(now, 1);
        if (upcoming.approaches().isEmpty()) {
            data.put("ready", false);
            return data;
        }
        AsteroidsReport.Approach next = upcoming.approaches().getFirst();
        data.put("name", next.name());
        data.put("time", next.time());
        data.put("distanceLd", next.distanceLd());
        if (next.speedKmS() != null) data.put("speed", next.speedKmS());
        return data;
    }

    private static Map<String, Object> comets(CometsReport.Page page, Instant now) {
        Map<String, Object> data = new LinkedHashMap<>();
        if (page == null) {
            data.put("ready", false);
            return data;
        }
        CometsReport.Page upcoming = page.upcoming(LocalDate.ofInstant(now, ZoneOffset.UTC), 1);
        if (upcoming.comets().isEmpty()) {
            data.put("ready", false);
            return data;
        }
        CometsReport.Comet next = upcoming.comets().getFirst();
        data.put("name", next.fullname());
        data.put("date", next.eventDate());
        if (next.eventMag() != null) data.put("magnitude", next.eventMag());
        return data;
    }

    /** Latest readings the history chart can graph. Not a stored series. */
    private static Map<String, Object> history(AstronomicalSnapshot snapshot) {
        Map<String, Object> data = new LinkedHashMap<>();
        if (snapshot == null || snapshot.moonPhaseName() == null) {
            data.put("ready", false);
            return data;
        }
        data.put("moonLit", snapshot.moonIlluminationPercent());
        data.put("moonKm", Math.round(snapshot.moonDistanceKm()));
        data.put("speed", snapshot.earthSpeedKmPerSec());
        data.put("tidal", snapshot.tidalIndex());
        return data;
    }

    public record Sources(
            AstronomicalSnapshot snapshot,
            SpaceWeatherReport.Report weather,
            LaunchesReport.Page launches,
            SolarActivityReport.Report solar,
            AsteroidsReport.Page asteroids,
            CometsReport.Page comets) {}
}
