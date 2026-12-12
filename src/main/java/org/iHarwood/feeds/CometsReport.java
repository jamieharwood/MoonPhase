package org.iHarwood.feeds;

import java.util.List;

/**
 * JSON shape for {@code /api/comets}. These records are not part of {@code AstronomicalSnapshot}.
 * Magnitudes are estimates from the observation archive. Nothing here says a comet can be seen
 * from a particular place.
 */
public final class CometsReport {

    private CometsReport() {}

    /**
     * One active comet bright enough to list. {@code peakMag} and the two dates are null when
     * the archive did not send a usable value. Dates are kept as published calendar text.
     */
    public record Comet(
            String fullname,
            double currentMag,
            Double peakMag,
            String peakMagDate,
            String perihelionDate) {}

    /** Brightest first, at most five. */
    public record Page(List<Comet> comets) {
        public Page {
            comets = comets == null ? List.of() : List.copyOf(comets);
        }
    }
}
