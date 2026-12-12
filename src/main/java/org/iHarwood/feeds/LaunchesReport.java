package org.iHarwood.feeds;

import java.util.List;

/**
 * JSON shape for {@code /api/launches}. These records are not part of {@code AstronomicalSnapshot}.
 * No images are kept: the dashboard only needs names, times, and a stream link.
 */
public final class LaunchesReport {

    private LaunchesReport() {}

    /** Launch Library status. {@code abbrev} is the short chip (Go, TBC, TBD, Hold, …). */
    public record Status(String abbrev, String name) {}

    /**
     * One upcoming launch. {@code netPrecision} is one of {@code SEC}, {@code MIN}, {@code HR},
     * {@code DAY}, {@code MONTH}, {@code QUARTER}, {@code YEAR}, or {@code TBD}. Coarse values
     * must not be shown as a clock time. {@code streamUrl} is null when Launch Library has
     * no web stream. {@code crewed} is derived from the launch's crew list, mission type, and
     * program — 2.2.0 normal mode does not send a crewed flag of its own.
     */
    public record Launch(
            String id,
            String name,
            String net,
            String netPrecision,
            Status status,
            String provider,
            String rocket,
            String padName,
            String padLocation,
            String missionName,
            String missionType,
            String streamUrl,
            boolean crewed) {}

    /**
     * The upcoming list (soonest first) and the next crewed flight in that list, or null when
     * none of them carries a crew.
     */
    public record Page(List<Launch> launches, Launch nextCrewed) {
        public Page {
            launches = launches == null ? List.of() : List.copyOf(launches);
        }

        /** The first {@code limit} launches. {@code nextCrewed} stays the one from the full list. */
        public Page limited(int limit) {
            if (launches.size() <= limit) {
                return this;
            }
            return new Page(launches.subList(0, limit), nextCrewed);
        }
    }
}
