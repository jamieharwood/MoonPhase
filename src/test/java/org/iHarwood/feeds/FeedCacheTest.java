package org.iHarwood.feeds;

import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FeedCacheTest {

    @Test
    void aFreshValueIsServedWithoutAnotherUpstreamCall() {
        AtomicInteger calls = new AtomicInteger();
        ManualClock clock = new ManualClock(Instant.parse("2026-05-11T12:00:00Z"));
        FeedCache<String> cache = cache(clock, () -> {
            calls.incrementAndGet();
            return "kp";
        });

        FeedCache.Snapshot<String> first = cache.get().orElseThrow();
        assertEquals("kp", first.value());
        assertFalse(first.stale());
        clock.plus(Duration.ofMinutes(9));
        assertFalse(cache.get().orElseThrow().stale());
        assertEquals(1, calls.get());

        clock.plus(Duration.ofMinutes(2));
        assertFalse(cache.get().orElseThrow().stale());
        assertEquals(2, calls.get());
    }

    @Test
    void aFailedRefreshKeepsTheValueUntilTheStaleWindowEnds() {
        AtomicInteger calls = new AtomicInteger();
        AtomicInteger mode = new AtomicInteger(); // 0 ok, 1 fail
        ManualClock clock = new ManualClock(Instant.parse("2026-05-11T12:00:00Z"));
        FeedCache<String> cache = cache(clock, () -> {
            calls.incrementAndGet();
            if (mode.get() == 1) {
                throw new IllegalStateException("noaa down");
            }
            return "kp-4.7";
        });

        assertEquals("kp-4.7", cache.get().orElseThrow().value());
        mode.set(1);
        clock.plus(Duration.ofMinutes(11));
        FeedCache.Snapshot<String> stale = cache.get().orElseThrow();
        assertTrue(stale.stale());
        assertEquals("kp-4.7", stale.value());
        assertEquals(2, calls.get());

        // Inside the failure cooldown the stale value is served and NOAA is left alone.
        clock.plus(Duration.ofSeconds(1));
        assertTrue(cache.get().orElseThrow().stale());
        assertEquals(2, calls.get());

        clock.plus(Duration.ofSeconds(31));
        assertTrue(cache.get().orElseThrow().stale());
        assertEquals(3, calls.get());

        clock.plus(Duration.ofHours(6));
        assertTrue(cache.get().isEmpty());
    }

    @Test
    void theFirstFailureDoesNotHammerTheUpstream() {
        AtomicInteger calls = new AtomicInteger();
        ManualClock clock = new ManualClock(Instant.parse("2026-05-11T12:00:00Z"));
        FeedCache<String> cache = cache(clock, () -> {
            calls.incrementAndGet();
            throw new IllegalStateException("noaa down");
        });
        assertEquals(Optional.empty(), cache.get());
        assertEquals(Optional.empty(), cache.get());
        assertEquals(1, calls.get());
        clock.plus(Duration.ofSeconds(31));
        assertEquals(Optional.empty(), cache.get());
        assertEquals(2, calls.get());
    }

    @Test
    void concurrentMissesShareOneUpstreamCall() throws Exception {
        AtomicInteger calls = new AtomicInteger();
        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        FeedCache<String> cache = new FeedCache<>(Duration.ofMinutes(10), Duration.ofHours(6),
                Executors.newVirtualThreadPerTaskExecutor(), Clock.systemUTC(), () -> {
            calls.incrementAndGet();
            entered.countDown();
            try {
                if (!release.await(5, TimeUnit.SECONDS)) {
                    throw new IllegalStateException("refresh was not released");
                }
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException(interrupted);
            }
            return "ok";
        });
        try (ExecutorService pool = Executors.newVirtualThreadPerTaskExecutor()) {
            var first = pool.submit(cache::get);
            assertTrue(entered.await(5, TimeUnit.SECONDS));
            var second = pool.submit(cache::get);
            Thread.sleep(100);
            release.countDown();
            FeedCache.Snapshot<String> a = first.get(5, TimeUnit.SECONDS).orElseThrow();
            FeedCache.Snapshot<String> b = second.get(5, TimeUnit.SECONDS).orElseThrow();
            assertEquals("ok", a.value());
            assertEquals("ok", b.value());
            assertFalse(a.stale());
            assertEquals(1, calls.get());
        }
    }

    @Test
    void theStaleWindowCannotBeShorterThanTheFreshTtl() {
        assertThrows(IllegalArgumentException.class, () -> new FeedCache<String>(Duration.ofMinutes(10),
                Duration.ofMinutes(5), command -> command.run(), Clock.systemUTC(), () -> "x"));
    }

    private static FeedCache<String> cache(ManualClock clock, java.util.function.Supplier<String> loader) {
        return new FeedCache<>(Duration.ofMinutes(10), Duration.ofHours(6), command -> command.run(), clock, loader);
    }

    static final class ManualClock extends Clock {
        private Instant now;

        ManualClock(Instant now) {
            this.now = now;
        }

        void plus(Duration duration) {
            now = now.plus(duration);
        }

        @Override
        public Instant instant() {
            return now;
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }
    }
}
