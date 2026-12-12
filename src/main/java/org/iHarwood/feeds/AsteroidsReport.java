package org.iHarwood.feeds;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/**
 * JSON shape for {@code /api/asteroids}. These records are not part of {@code AstronomicalSnapshot}.
 * Distances are lunar distances (LD). A missing size is null rather than a guessed number.
 */
public final class AsteroidsReport {

    private AsteroidsReport() {}

    /**
     * One Earth close approach that has not been filtered yet. {@code time} is an ISO-8601
     * instant in UTC. {@code timeUncertain} is true when the published time uncertainty is
     * longer than one hour. {@code sizeMinKm} and {@code sizeMaxKm} are equal when a measured
     * diameter is known, a range when only the absolute magnitude is known, and null when
     * neither is available.
     */
    public record Approach(
            String name,
            String time,
            boolean timeUncertain,
            double distanceLd,
            Double sizeMinKm,
            Double sizeMaxKm,
            Double speedKmS) {}

    /** Approaches in chronological order, including any that have already passed. */
    public record Page(List<Approach> approaches) {
        public Page {
            approaches = approaches == null ? List.of() : List.copyOf(approaches);
        }

        /** The soonest approaches that have not passed by {@code now}, at most {@code max}. */
        public Page upcoming(Instant now, int max) {
            if (now == null || max < 1) {
                return new Page(List.of());
            }
            List<Approach> kept = new ArrayList<>();
            for (Approach approach : approaches) {
                if (approach == null || approach.time() == null) {
                    continue;
                }
                Instant when = Instant.parse(approach.time());
                if (when.isBefore(now)) {
                    continue;
                }
                kept.add(approach);
                if (kept.size() >= max) {
                    break;
                }
            }
            return new Page(kept);
        }
    }
}
