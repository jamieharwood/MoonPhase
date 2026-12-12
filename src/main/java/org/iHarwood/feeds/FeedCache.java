package org.iHarwood.feeds;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;

/**
 * In-memory cache for one upstream feed. A value younger than the fresh TTL is served as-is.
 * After that, and until the stale-if-error window ends, the previous value is served with
 * {@code stale=true} while at most one refresh runs. Concurrent callers share that refresh.
 * A failed refresh keeps the previous value until the stale window ends, and is not retried
 * until a short cooldown has passed. A loader may throw {@link HoldOff} to ask for a longer
 * wait, which is how a throttled upstream (HTTP 429) is honoured. The cache holds nothing
 * on disk, so it works with MongoDB history turned off.
 *
 * @param <T> the parsed feed value
 */
public final class FeedCache<T> {

    /** How long to wait after a failed refresh before calling upstream again. */
    static final Duration FAILURE_COOLDOWN = Duration.ofSeconds(30);

    /**
     * A loader throws this when upstream asked us not to call again yet. The cache serves
     * the previous value (if it is still inside the stale window) and does not call the
     * loader until {@code retryAfter} has elapsed.
     */
    public static final class HoldOff extends RuntimeException {
        private final Duration retryAfter;

        public HoldOff(Duration retryAfter) {
            super("upstream hold-off");
            if (retryAfter == null || retryAfter.isNegative() || retryAfter.isZero()) {
                throw new IllegalArgumentException("retryAfter must be positive");
            }
            this.retryAfter = retryAfter;
        }

        public Duration retryAfter() {
            return retryAfter;
        }
    }

    /**
     * A cached value. {@code stale} is true when the fresh TTL has passed and the value is
     * only still usable because the stale-if-error window has not ended.
     */
    public record Snapshot<T>(T value, Instant fetchedAt, boolean stale) {
        private Snapshot<T> withStale(boolean staleFlag) {
            return stale == staleFlag ? this : new Snapshot<>(value, fetchedAt, staleFlag);
        }
    }

    private final Duration freshTtl;
    private final Duration staleIfError;
    private final Executor executor;
    private final Clock clock;
    private final Supplier<T> loader;

    private final AtomicReference<Snapshot<T>> current = new AtomicReference<>();
    private final AtomicReference<CompletableFuture<Snapshot<T>>> inFlight = new AtomicReference<>();
    private volatile Instant retryNotBefore = Instant.EPOCH;

    public FeedCache(Duration freshTtl, Duration staleIfError, Executor executor, Clock clock, Supplier<T> loader) {
        if (freshTtl == null || freshTtl.isNegative() || freshTtl.isZero()) {
            throw new IllegalArgumentException("freshTtl must be positive");
        }
        if (staleIfError == null || staleIfError.compareTo(freshTtl) < 0) {
            throw new IllegalArgumentException("staleIfError must be at least the fresh TTL");
        }
        this.freshTtl = freshTtl;
        this.staleIfError = staleIfError;
        this.executor = executor;
        this.clock = clock;
        this.loader = loader;
    }

    /**
     * The current snapshot, refreshing when the fresh TTL has passed. With nothing cached,
     * this waits for the single in-flight refresh. Empty when that refresh fails and no
     * value remains inside the stale-if-error window.
     */
    public Optional<Snapshot<T>> get() {
        Instant now = clock.instant();
        Snapshot<T> snap = current.get();
        if (isFresh(snap, now)) {
            return Optional.of(snap.withStale(false));
        }
        boolean usable = isUsable(snap, now);
        if (!refreshAllowed(now)) {
            return usable ? Optional.of(snap.withStale(true)) : Optional.empty();
        }
        if (usable) {
            // Return immediately. The refresh shares one upstream call with any waiter.
            start();
            Snapshot<T> after = current.get();
            if (isFresh(after, now)) {
                return Optional.of(after.withStale(false));
            }
            Snapshot<T> still = isUsable(after, now) ? after : snap;
            return Optional.of(still.withStale(true));
        }
        try {
            return Optional.of(start().join().withStale(false));
        } catch (CompletionException failed) {
            Snapshot<T> after = current.get();
            if (isUsable(after, now)) {
                return Optional.of(after.withStale(true));
            }
            return Optional.empty();
        }
    }

    private boolean isFresh(Snapshot<T> snap, Instant now) {
        return snap != null && now.isBefore(snap.fetchedAt().plus(freshTtl));
    }

    private boolean isUsable(Snapshot<T> snap, Instant now) {
        return snap != null && now.isBefore(snap.fetchedAt().plus(staleIfError));
    }

    private boolean refreshAllowed(Instant now) {
        return !now.isBefore(retryNotBefore);
    }

    /** {@link HoldOff} (including when wrapped) sets the wait. Anything else uses the short cooldown. */
    private static Duration cooldownFor(Throwable failed) {
        Throwable current = failed;
        while (current != null) {
            if (current instanceof HoldOff hold) {
                return hold.retryAfter();
            }
            current = current.getCause();
        }
        return FAILURE_COOLDOWN;
    }

    private CompletableFuture<Snapshot<T>> start() {
        while (true) {
            CompletableFuture<Snapshot<T>> existing = inFlight.get();
            if (existing != null) {
                return existing;
            }
            CompletableFuture<Snapshot<T>> created = new CompletableFuture<>();
            if (!inFlight.compareAndSet(null, created)) {
                continue;
            }
            try {
                executor.execute(() -> run(created));
            } catch (RuntimeException rejected) {
                inFlight.compareAndSet(created, null);
                created.completeExceptionally(rejected);
            }
            return created;
        }
    }

    private void run(CompletableFuture<Snapshot<T>> created) {
        try {
            T value = loader.get();
            if (value == null) {
                throw new IllegalStateException("feed loader returned null");
            }
            Snapshot<T> snap = new Snapshot<>(value, clock.instant(), false);
            current.set(snap);
            retryNotBefore = Instant.EPOCH;
            created.complete(snap);
        } catch (Throwable failed) {
            retryNotBefore = clock.instant().plus(cooldownFor(failed));
            created.completeExceptionally(failed);
        } finally {
            inFlight.compareAndSet(created, null);
        }
    }
}
