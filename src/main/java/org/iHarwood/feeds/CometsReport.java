package org.iHarwood.feeds;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * JSON shape for {@code /api/comets}. These records are not part of {@code AstronomicalSnapshot}.
 * Magnitudes are estimates. Nothing here says a comet can be seen from a particular place.
 */
public final class CometsReport {

    private CometsReport() {}

    /**
     * One comet with an apparition still ahead. {@code currentMag} is the archive's magnitude
     * for today when it sent one. {@code eventMag} is the magnitude used for the card: the
     * fainter of the archive's upcoming peak and an elongation-limited estimate from the orbit.
     * {@code eventDate} is the next peak or perihelion, {@code yyyy-MM-dd}. The other dates are
     * null once they have passed, and a peak magnitude is null when the archive did not send
     * a usable one.
     */
    public record Comet(
            String fullname,
            double currentMag,
            Double peakMag,
            String peakMagDate,
            String perihelionDate,
            String eventDate,
            Double eventMag) {}

    /** Soonest apparition first. Includes every qualifying return; the response trims it. */
    public record Page(List<Comet> comets) {
        public Page {
            comets = comets == null ? List.of() : List.copyOf(comets);
        }

        /**
         * Apparitions that still have a peak or perihelion on or after {@code today},
         * soonest of those dates first, at most {@code limit}.
         */
        public Page upcoming(LocalDate today, int limit) {
            if (today == null || limit < 1) {
                return new Page(List.of());
            }
            List<Comet> kept = new ArrayList<>();
            for (Comet comet : comets) {
                if (nextOnOrAfter(today, comet) != null) {
                    kept.add(comet);
                }
            }
            kept.sort(Comparator
                    .comparing((Comet comet) -> nextOnOrAfter(today, comet))
                    .thenComparing(Comet::eventMag, Comparator.nullsLast(Double::compare))
                    .thenComparing(Comet::fullname, Comparator.nullsLast(String::compareTo)));
            if (kept.size() > limit) {
                kept = new ArrayList<>(kept.subList(0, limit));
            }
            return new Page(kept);
        }

        private static LocalDate nextOnOrAfter(LocalDate today, Comet comet) {
            if (comet == null) {
                return null;
            }
            LocalDate next = null;
            for (String raw : new String[] {comet.eventDate(), comet.perihelionDate(), comet.peakMagDate()}) {
                LocalDate day = calendarDay(raw);
                if (day == null || day.isBefore(today)) {
                    continue;
                }
                if (next == null || day.isBefore(next)) {
                    next = day;
                }
            }
            return next;
        }

        private static LocalDate calendarDay(String value) {
            if (value == null || value.length() < 10) {
                return null;
            }
            try {
                return LocalDate.parse(value.substring(0, 10));
            } catch (DateTimeParseException e) {
                return null;
            }
        }
    }
}
