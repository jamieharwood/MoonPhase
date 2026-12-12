package org.iHarwood.meteors;

import org.iHarwood.MoonPhaseModule.MoonPhase;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Annual meteor showers for the radiant-sky card. Windows, peaks, zenithal hourly rates,
 * entry speeds, parent bodies and radiants follow the International Meteor Organization
 * working list and the IAU Meteor Data Center. Peak dates, rates and radiant positions
 * match {@link org.iHarwood.MoonPhaseModule.SkyEvents} so this card and the sky calendar
 * agree. Nothing here calls the network.
 *
 * <p>Moon ratings use Orbitly's lunar illumination at noon UTC on the date
 * ({@link MoonPhase#fromDate}). A shower is active on every date from its start through
 * its end, inclusive. Quadrantids cross the new year: the window is 28 December to 12 January.
 */
public final class MeteorShowerCalendar {

    public static final LocalDate FIRST = LocalDate.of(1900, 1, 1);
    public static final LocalDate LAST = LocalDate.of(2100, 12, 31);

    /** Peak is this many days away, and today is inside the window. */
    public static final int PEAKING_SOON_DAYS = 3;

    public static final String ACTIVE = "active";
    public static final String PEAKING = "peaking";
    public static final String PEAKING_SOON = "peaking_soon";
    public static final String UPCOMING = "upcoming";

    public static final String MOON_EXCELLENT = "excellent";
    public static final String MOON_GOOD = "good";
    public static final String MOON_FAIR = "fair";
    public static final String MOON_POOR = "poor";

    /** Illumination at or below this is a dark sky. Then good, fair, and poor. */
    static final int MOON_EXCELLENT_MAX = 20;
    static final int MOON_GOOD_MAX = 45;
    static final int MOON_FAIR_MAX = 70;

    private MeteorShowerCalendar() {}

    /** One bright guide star, J2000 right ascension and declination in degrees. */
    public record GuideStar(String name, double raDeg, double decDeg, double magnitude) {}

    /**
     * One shower as seen from {@code asOf}. Dates are ISO-8601. {@code daysToPeak} is negative
     * after the peak. {@code daysUntilActive} is 0 once the window has opened.
     * {@code daysRemaining} counts days from today through the end of an open window.
     */
    public record Shower(
            String id,
            String name,
            String constellation,
            String status,
            String activeStart,
            String activeEnd,
            String peakDate,
            long daysToPeak,
            long daysUntilActive,
            long daysRemaining,
            int zhr,
            int velocityKmS,
            String parentBody,
            double radiantRaDeg,
            double radiantDecDeg,
            double radiantRaHours,
            String viewingHint,
            int moonIlluminationPercent,
            String moonRating,
            int peakMoonIlluminationPercent,
            String peakMoonRating,
            List<GuideStar> guideStars) {}

    /** Showers ordered by the next relevant peak, plus the one the card should open on. */
    public record Report(String asOf, String highlightId, List<Shower> showers) {}

    private record Def(
            String id, String name,
            int startMonth, int startDay, int endMonth, int endDay, int peakMonth, int peakDay,
            int zhr, int velocityKmS, String parentBody, String constellation,
            double raDeg, double decDeg, String viewingHint, List<GuideStar> guideStars) {}

    private record Span(LocalDate start, LocalDate peak, LocalDate end) {}

    private static GuideStar star(String name, double raDeg, double decDeg, double magnitude) {
        return new GuideStar(name, raDeg, decDeg, magnitude);
    }

    private static final List<Def> SHOWERS = List.of(
            new Def("quadrantids", "Quadrantids", 12, 28, 1, 12, 1, 3,
                    110, 41, "2003 EH1", "bootes", 230, 49, "pre_dawn", List.of(
                    star("Arcturus", 213.92, 19.18, -0.05),
                    star("Izar", 221.25, 27.07, 2.37),
                    star("Nekkar", 225.49, 40.39, 3.49),
                    star("Seginus", 218.02, 38.31, 3.03),
                    star("Alkaid", 206.89, 49.31, 1.86),
                    star("Mizar", 200.98, 54.93, 2.23))),
            new Def("lyrids", "Lyrids", 4, 14, 4, 30, 4, 22,
                    18, 49, "C/1861 G1 (Thatcher)", "lyra", 271, 34, "after_midnight", List.of(
                    star("Vega", 279.23, 38.78, 0.03),
                    star("Sheliak", 282.52, 33.36, 3.52),
                    star("Sulafat", 284.74, 32.69, 3.25),
                    star("Deneb", 310.36, 45.28, 1.25),
                    star("Altair", 297.70, 8.87, 0.76))),
            new Def("eta_aquariids", "Eta Aquariids", 4, 19, 5, 28, 5, 6,
                    50, 66, "1P/Halley", "aquarius", 338, -1, "pre_dawn_south", List.of(
                    star("Sadalmelik", 331.45, -0.32, 2.94),
                    star("Sadalsuud", 322.89, -5.57, 2.90),
                    star("Skat", 343.66, -15.82, 3.27),
                    star("Fomalhaut", 344.41, -29.62, 1.16),
                    star("Markab", 346.19, 15.21, 2.49))),
            new Def("delta_aquariids", "Southern Delta Aquariids", 7, 12, 8, 23, 7, 30,
                    25, 41, "96P/Machholz", "aquarius", 340, -16, "pre_dawn_south", List.of(
                    star("Skat", 343.66, -15.82, 3.27),
                    star("Fomalhaut", 344.41, -29.62, 1.16),
                    star("Sadalmelik", 331.45, -0.32, 2.94),
                    star("Sadalsuud", 322.89, -5.57, 2.90),
                    star("Deneb Algedi", 326.76, -16.13, 2.85))),
            new Def("perseids", "Perseids", 7, 17, 8, 24, 8, 12,
                    100, 59, "109P/Swift-Tuttle", "perseus", 48, 58, "after_midnight", List.of(
                    star("Mirfak", 51.08, 49.86, 1.79),
                    star("Algol", 47.04, 40.96, 2.12),
                    star("Capella", 79.17, 45.99, 0.08),
                    star("Aldebaran", 68.98, 16.51, 0.87),
                    star("Schedar", 10.13, 56.54, 2.24),
                    star("Almach", 30.97, 42.33, 2.10))),
            new Def("draconids", "Draconids", 10, 6, 10, 10, 10, 8,
                    10, 21, "21P/Giacobini-Zinner", "draco", 262, 54, "evening", List.of(
                    star("Rastaban", 262.61, 52.30, 2.79),
                    star("Eltanin", 269.15, 51.49, 2.24),
                    star("Vega", 279.23, 38.78, 0.03),
                    star("Deneb", 310.36, 45.28, 1.25),
                    star("Kochab", 222.68, 74.16, 2.07))),
            new Def("orionids", "Orionids", 10, 2, 11, 7, 10, 21,
                    20, 66, "1P/Halley", "orion", 95, 16, "after_midnight", List.of(
                    star("Betelgeuse", 88.79, 7.41, 0.45),
                    star("Bellatrix", 81.28, 6.35, 1.64),
                    star("Alnilam", 84.05, -1.20, 1.69),
                    star("Alnitak", 85.19, -1.94, 1.74),
                    star("Rigel", 78.63, -8.20, 0.13),
                    star("Saiph", 86.94, -9.67, 2.06),
                    star("Alhena", 99.43, 16.40, 1.90))),
            new Def("s_taurids", "Southern Taurids", 9, 10, 11, 20, 11, 5,
                    5, 27, "2P/Encke", "taurus", 52, 15, "all_night", List.of(
                    star("Aldebaran", 68.98, 16.51, 0.87),
                    star("Alcyone", 56.87, 24.11, 2.87),
                    star("Elnath", 81.57, 28.61, 1.65),
                    star("Capella", 79.17, 45.99, 0.08),
                    star("Hamal", 31.79, 23.46, 2.01))),
            new Def("n_taurids", "Northern Taurids", 10, 20, 12, 10, 11, 12,
                    5, 29, "2P/Encke", "taurus", 58, 22, "all_night", List.of(
                    star("Aldebaran", 68.98, 16.51, 0.87),
                    star("Alcyone", 56.87, 24.11, 2.87),
                    star("Elnath", 81.57, 28.61, 1.65),
                    star("Capella", 79.17, 45.99, 0.08),
                    star("Hamal", 31.79, 23.46, 2.01))),
            new Def("leonids", "Leonids", 11, 6, 11, 30, 11, 17,
                    15, 71, "55P/Tempel-Tuttle", "leo", 152, 22, "pre_dawn", List.of(
                    star("Regulus", 152.09, 11.97, 1.36),
                    star("Algieba", 154.99, 19.84, 2.08),
                    star("Zosma", 168.53, 20.52, 2.56),
                    star("Denebola", 177.26, 14.57, 2.14))),
            new Def("geminids", "Geminids", 12, 4, 12, 17, 12, 14,
                    150, 35, "3200 Phaethon", "gemini", 112, 33, "all_night", List.of(
                    star("Pollux", 116.33, 28.03, 1.14),
                    star("Castor", 113.65, 31.89, 1.58),
                    star("Betelgeuse", 88.79, 7.41, 0.45),
                    star("Rigel", 78.63, -8.20, 0.13),
                    star("Alnilam", 84.05, -1.20, 1.69),
                    star("Procyon", 114.83, 5.22, 0.37),
                    star("Capella", 79.17, 45.99, 0.08))),
            new Def("ursids", "Ursids", 12, 17, 12, 26, 12, 22,
                    10, 33, "8P/Tuttle", "ursa_minor", 217, 76, "all_night", List.of(
                    star("Polaris", 37.95, 89.26, 1.98),
                    star("Kochab", 222.68, 74.16, 2.07),
                    star("Pherkad", 230.18, 71.83, 3.00))));

    /** Dates outside 1900–2100 are pulled back to that range, matching the sky calendar. */
    public static LocalDate clamp(LocalDate date) {
        if (date.isBefore(FIRST)) return FIRST;
        if (date.isAfter(LAST)) return LAST;
        return date;
    }

    /**
     * Viewing-conditions word for a lunar illumination percentage.
     * 0–20 excellent, 21–45 good, 46–70 fair, 71–100 poor.
     */
    public static String moonRating(int illuminationPercent) {
        int lit = Math.max(0, Math.min(100, illuminationPercent));
        if (lit <= MOON_EXCELLENT_MAX) return MOON_EXCELLENT;
        if (lit <= MOON_GOOD_MAX) return MOON_GOOD;
        if (lit <= MOON_FAIR_MAX) return MOON_FAIR;
        return MOON_POOR;
    }

    public static int moonIllumination(LocalDate date) {
        return MoonPhase.fromDate(date).getIlluminationPercent();
    }

    /** Every major shower for {@code today}, soonest relevant peak first. */
    public static Report report(LocalDate today) {
        LocalDate day = clamp(today);
        int todayLit = moonIllumination(day);
        String todayRating = moonRating(todayLit);
        List<Shower> showers = new ArrayList<>(SHOWERS.size());
        for (Def def : SHOWERS) {
            showers.add(view(def, day, todayLit, todayRating));
        }
        showers.sort(Comparator.comparing((Shower s) -> LocalDate.parse(s.peakDate())).thenComparing(Shower::id));
        String highlight = showers.stream().min(MeteorShowerCalendar::compareHighlight).orElseThrow().id();
        return new Report(day.toString(), highlight, List.copyOf(showers));
    }

    private static String status(LocalDate today, Span span) {
        boolean open = !today.isBefore(span.start) && !today.isAfter(span.end);
        if (!open) return UPCOMING;
        long days = ChronoUnit.DAYS.between(today, span.peak);
        if (days == 0) return PEAKING;
        if (days > 0 && days <= PEAKING_SOON_DAYS) return PEAKING_SOON;
        return ACTIVE;
    }

    /** Negative when {@code a} should be the card's featured shower ahead of {@code b}. */
    static int compareHighlight(Shower a, Shower b) {
        int rank = Integer.compare(statusRank(a.status()), statusRank(b.status()));
        if (rank != 0) return rank;
        int within = switch (a.status()) {
            case PEAKING -> 0;
            case PEAKING_SOON, UPCOMING -> Long.compare(a.daysToPeak(), b.daysToPeak());
            case ACTIVE -> compareActive(a, b);
            default -> 0;
        };
        if (within != 0) return within;
        int zhr = Integer.compare(b.zhr(), a.zhr());
        if (zhr != 0) return zhr;
        return a.id().compareTo(b.id());
    }

    private static int compareActive(Shower a, Shower b) {
        boolean aAhead = a.daysToPeak() >= 0;
        boolean bAhead = b.daysToPeak() >= 0;
        if (aAhead != bAhead) return aAhead ? -1 : 1;
        if (aAhead) return Long.compare(a.daysToPeak(), b.daysToPeak());
        return Long.compare(b.daysToPeak(), a.daysToPeak());
    }

    private static int statusRank(String status) {
        return switch (status) {
            case PEAKING -> 0;
            case PEAKING_SOON -> 1;
            case ACTIVE -> 2;
            case UPCOMING -> 3;
            default -> 4;
        };
    }

    private static Shower view(Def def, LocalDate today, int todayLit, String todayRating) {
        Span span = relevant(def, today);
        boolean open = !today.isBefore(span.start) && !today.isAfter(span.end);
        int peakLit = moonIllumination(span.peak);
        long daysToPeak = ChronoUnit.DAYS.between(today, span.peak);
        long until = today.isBefore(span.start) ? ChronoUnit.DAYS.between(today, span.start) : 0;
        long left = open ? ChronoUnit.DAYS.between(today, span.end) : 0;
        return new Shower(
                def.id, def.name, def.constellation, status(today, span),
                span.start.toString(), span.end.toString(), span.peak.toString(),
                daysToPeak, until, left,
                def.zhr, def.velocityKmS, def.parentBody,
                def.raDeg, def.decDeg, raHours(def.raDeg), def.viewingHint,
                todayLit, todayRating, peakLit, moonRating(peakLit),
                def.guideStars);
    }

    /** The open window, or the next one that has not yet ended. */
    private static Span relevant(Def def, LocalDate today) {
        Span best = null;
        for (int year = today.getYear() - 1; year <= today.getYear() + 1; year++) {
            Span span = spanForPeakYear(def, year);
            if (span.end.isBefore(today)) continue;
            if (best == null || span.peak.isBefore(best.peak)) best = span;
        }
        return best != null ? best : spanForPeakYear(def, today.getYear() + 1);
    }

    /**
     * Peak year anchors the window. A start after the peak (Quadrantids) belongs to the
     * previous year. An end before the peak belongs to the next year.
     */
    private static Span spanForPeakYear(Def def, int peakYear) {
        return spanForPeakYear(def.startMonth, def.startDay, def.endMonth, def.endDay,
                def.peakMonth, def.peakDay, peakYear);
    }

    private static Span spanForPeakYear(int startMonth, int startDay, int endMonth, int endDay,
                                int peakMonth, int peakDay, int peakYear) {
        LocalDate peak = LocalDate.of(peakYear, peakMonth, peakDay);
        LocalDate start = LocalDate.of(peakYear, startMonth, startDay);
        LocalDate end = LocalDate.of(peakYear, endMonth, endDay);
        if (start.isAfter(peak)) start = start.minusYears(1);
        if (end.isBefore(peak)) end = end.plusYears(1);
        return new Span(start, peak, end);
    }

    /** Sidereal hours, same rounding as the sky calendar. */
    static double raHours(double raDeg) {
        return Math.round((raDeg / 15.0) * 10000.0) / 10000.0;
    }
}
