package org.iHarwood.meteors;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Function;

/**
 * Remembers a shower report per date for a short time. A failed rebuild of a date that
 * already succeeded returns that report marked stale. The catalogue is calculated locally,
 * so a miss only happens if that calculation throws.
 */
final class MeteorShowerCache {

    record Result(MeteorShowerCalendar.Report report, boolean stale) {}

    private record Entry(MeteorShowerCalendar.Report report, Instant expires) {}

    private final Function<LocalDate, MeteorShowerCalendar.Report> source;
    private final Clock clock;
    private final Duration ttl;
    private final Map<LocalDate, Entry> fresh = new LinkedHashMap<>(8, 0.75f, false) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<LocalDate, Entry> eldest) {
            return size() > 8;
        }
    };

    MeteorShowerCache(Function<LocalDate, MeteorShowerCalendar.Report> source, Clock clock, Duration ttl) {
        this.source = source;
        this.clock = clock;
        this.ttl = ttl;
    }

    synchronized Result load(LocalDate day) {
        Instant now = clock.instant();
        Entry hit = fresh.get(day);
        if (hit != null && !hit.expires.isBefore(now)) {
            return new Result(hit.report, false);
        }
        try {
            MeteorShowerCalendar.Report report = source.apply(day);
            if (report == null) throw new IllegalStateException("empty shower report");
            fresh.put(day, new Entry(report, now.plus(ttl)));
            return new Result(report, false);
        } catch (RuntimeException ex) {
            if (hit != null) return new Result(hit.report, true);
            return null;
        }
    }
}
