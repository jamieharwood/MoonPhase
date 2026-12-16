package org.iHarwood.devices;

import org.iHarwood.devices.CardAllocator.Assignment;
import org.iHarwood.devices.DeviceDocs.DeviceDoc;
import org.iHarwood.devices.DeviceDocs.OwnerDoc;
import org.iHarwood.devices.DeviceDocs.SessionDoc;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CardAllocatorTest {

    private static final Instant START = Instant.parse("2026-12-16T12:00:00Z");

    @Test
    void eachOnlineDisplayGetsADifferentCard() {
        Harness harness = harness(CardAllocator.POOL);
        harness.owner("a");
        List<String> cards = new ArrayList<>();
        for (int i = 0; i < CardAllocator.POOL.size(); i++) {
            harness.device("d" + i, "a");
            cards.add(harness.allocator.open("d" + i).card());
        }
        assertEquals(CardAllocator.POOL.size(), new HashSet<>(cards).size());
        assertEquals(CardAllocator.POOL, cards);
    }

    @Test
    void theStoreRejectsASecondOnlineSessionOnTheSameCard() {
        Harness harness = harness(List.of("moon"));
        harness.owner("a");
        Instant now = harness.clock.instant();
        harness.store.saveSession(session("d1", "a", "moon", now));
        assertThrows(DuplicateCardException.class, () -> harness.store.saveSession(session("d2", "a", "moon", now)));
    }

    @Test
    void twoDisplaysRegisteringTogetherStillGetDifferentCards() throws Exception {
        Harness harness = harness(CardAllocator.POOL);
        harness.owner("a");
        for (int i = 0; i < CardAllocator.POOL.size(); i++) harness.device("d" + i, "a");
        ExecutorService pool = Executors.newFixedThreadPool(CardAllocator.POOL.size());
        try {
            List<Future<Assignment>> futures = new ArrayList<>();
            for (int i = 0; i < CardAllocator.POOL.size(); i++) {
                String id = "d" + i;
                futures.add(pool.submit(() -> harness.allocator.open(id)));
            }
            Set<String> cards = new HashSet<>();
            for (Future<Assignment> future : futures) cards.add(future.get().card());
            assertEquals(CardAllocator.POOL.size(), cards.size());
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void aCardIsFreedWhenTheHeartbeatWindowPasses() {
        Harness harness = harness(List.of("moon"));
        harness.owner("a");
        harness.device("desk", "a");
        harness.device("spare", "a");
        assertEquals("moon", harness.allocator.open("desk").card());
        harness.clock.advance(Duration.ofSeconds(91));
        assertEquals("moon", harness.allocator.open("spare").card());
        assertEquals("waiting", harness.allocator.heartbeat("desk").state());
    }

    @Test
    void aCleanReleaseFreesTheCardAtOnceAndHandsItToTheLongestWait() {
        Harness harness = harness(List.of("moon", "tides"));
        harness.owner("a");
        harness.device("desk", "a");
        harness.device("shelf", "a");
        harness.device("spare", "a");
        assertEquals("moon", harness.allocator.open("desk").card());
        assertEquals("tides", harness.allocator.open("shelf").card());
        Assignment waiting = harness.allocator.open("spare");
        assertEquals("waiting", waiting.state());
        assertEquals(1, waiting.queuePosition());
        harness.allocator.release("desk");
        assertEquals("moon", harness.store.session("spare").card());
        assertNull(harness.store.session("desk"));
    }

    @Test
    void aDisplayThatReturnsWithinFiveMinutesGetsItsCardBack() {
        Harness harness = harness(List.of("moon", "tides"));
        harness.owner("a");
        harness.device("desk", "a");
        harness.store.saveDevice(harness.store.device("desk").pinned("tides"));
        assertEquals("tides", harness.allocator.open("desk").card());
        harness.allocator.act("desk", "unpin");
        harness.allocator.release("desk");

        harness.clock.advance(Duration.ofMinutes(4));
        assertEquals("tides", harness.allocator.open("desk").card(), "the previous card is still free");

        harness.allocator.release("desk");
        harness.clock.advance(Duration.ofMinutes(6));
        assertEquals("moon", harness.allocator.open("desk").card(), "after five minutes it is treated as new");
    }

    @Test
    void twoOwnersCanShowTheSameCardAndStayApart() {
        Harness harness = harness(List.of("moon"));
        harness.owner("a");
        harness.owner("b");
        harness.device("a1", "a");
        harness.device("b1", "b");
        assertEquals("moon", harness.allocator.open("a1").card());
        assertEquals("moon", harness.allocator.open("b1").card());
        assertEquals("a", harness.store.session("a1").ownerId());
        assertEquals("b", harness.store.session("b1").ownerId());
    }

    @Test
    void aPinWaitsUntilItsCardIsFreeAndAnOfflinePinDoesNotReserveIt() {
        Harness harness = harness(List.of("moon", "tides"));
        harness.owner("a");
        harness.device("desk", "a");
        harness.device("shelf", "a");
        assertEquals("moon", harness.allocator.open("desk").card());
        assertEquals("tides", harness.allocator.open("shelf").card());
        harness.store.saveDevice(harness.store.device("shelf").pinned("moon"));
        Assignment waitingPin = harness.allocator.followPin("shelf");
        assertEquals("tides", waitingPin.card());

        harness.allocator.release("desk");
        assertEquals("moon", harness.store.session("shelf").card());

        Harness offline = harness(List.of("moon", "tides"));
        offline.owner("a");
        offline.device("away", "a");
        offline.store.saveDevice(offline.store.device("away").pinned("moon"));
        offline.device("visitor", "a");
        assertEquals("moon", offline.allocator.open("visitor").card(), "an offline pin does not lock the card away");
        assertEquals("tides", offline.allocator.open("away").card());
    }

    @Test
    void extraDisplaysWaitAndTakeTheNextReleasedCardInOrder() {
        Harness harness = harness(List.of("moon", "tides"));
        harness.owner("a");
        harness.device("one", "a");
        harness.device("two", "a");
        harness.device("three", "a");
        harness.device("four", "a");
        harness.allocator.open("one");
        harness.clock.advance(Duration.ofSeconds(1));
        harness.allocator.open("two");
        harness.clock.advance(Duration.ofSeconds(1));
        assertEquals(1, harness.allocator.open("three").queuePosition());
        harness.clock.advance(Duration.ofSeconds(1));
        assertEquals(2, harness.allocator.open("four").queuePosition());
        harness.allocator.release("one");
        assertEquals("moon", harness.store.session("three").card());
        assertNull(harness.store.session("four").card());
        harness.allocator.release("two");
        assertEquals("tides", harness.store.session("four").card());
    }

    @Test
    void revokeFreesTheCardForTheDisplayThatWasWaiting() {
        Harness harness = harness(List.of("moon"));
        harness.owner("a");
        harness.device("desk", "a");
        harness.device("spare", "a");
        harness.allocator.open("desk");
        assertEquals("waiting", harness.allocator.open("spare").state());
        harness.allocator.revoke("desk");
        assertNull(harness.store.device("desk").secretHash());
        assertNotEquals(null, harness.store.device("desk").revokedAt());
        assertEquals("moon", harness.store.session("spare").card());
        assertThrows(DeviceException.class, () -> harness.allocator.heartbeat("desk"));
    }

    @Test
    void aSwipeNeverTakesACardAnotherDisplayIsShowingAndAPinIgnoresSwipes() {
        Harness harness = harness(List.of("moon", "tides"));
        harness.owner("a");
        harness.device("desk", "a");
        harness.device("shelf", "a");
        harness.allocator.open("desk");
        harness.allocator.open("shelf");
        Assignment blocked = harness.allocator.act("desk", "next");
        assertEquals("moon", blocked.card());
        assertEquals(CardAllocator.NOTE_NONE_FREE, blocked.note());

        harness.allocator.act("desk", "pin");
        Assignment pinned = harness.allocator.act("desk", "next");
        assertEquals("moon", pinned.card());
        assertTrue(pinned.pinned());
        assertEquals(CardAllocator.NOTE_PINNED, pinned.note());
    }

    @Test
    void unpinThenNextMovesOffAPinnedMoonCard() {
        Harness harness = harness(CardAllocator.POOL);
        harness.owner("a");
        harness.device("desk", "a");
        assertEquals("moon", harness.allocator.open("desk").card());
        harness.allocator.act("desk", "pin");
        Assignment held = harness.allocator.act("desk", "next");
        assertEquals("moon", held.card());
        assertEquals(CardAllocator.NOTE_PINNED, held.note());
        assertTrue(held.pinned());

        Assignment cleared = harness.allocator.act("desk", "unpin");
        assertEquals(false, cleared.pinned());
        Assignment moved = harness.allocator.act("desk", "next");
        assertEquals("tides", moved.card());
        assertEquals(false, moved.pinned());
        assertNull(moved.note());
    }

    @Test
    void nextMovesToAFreeCardAndReleasesTheOldOne() {
        Harness harness = harness(List.of("moon", "tides", "tonight"));
        harness.owner("a");
        harness.device("desk", "a");
        harness.device("shelf", "a");
        harness.device("spare", "a");
        assertEquals("moon", harness.allocator.open("desk").card());
        harness.store.saveDevice(harness.store.device("shelf").pinned("tides"));
        assertEquals("tides", harness.allocator.open("shelf").card());
        assertEquals("tonight", harness.allocator.open("spare").card());
        harness.allocator.release("spare");
        assertEquals("tonight", harness.allocator.act("desk", "next").card());
        assertNull(harness.store.session("spare"));
        boolean moonHeld = false;
        for (SessionDoc session : harness.store.sessionsOf("a")) {
            if ("moon".equals(session.card())) moonHeld = true;
        }
        assertEquals(false, moonHeld);
    }

    private static SessionDoc session(String deviceId, String ownerId, String card, Instant now) {
        return new SessionDoc(deviceId, ownerId, card, SessionDoc.ONLINE, now, now,
                now.plus(CardAllocator.SESSION_TTL), null);
    }

    private static Harness harness(List<String> pool) {
        MemoryDeviceStore store = new MemoryDeviceStore();
        MutableClock clock = new MutableClock(START);
        return new Harness(store, clock, new CardAllocator(store, clock, pool));
    }

    private record Harness(MemoryDeviceStore store, MutableClock clock, CardAllocator allocator) {
        void owner(String id) {
            Instant now = clock.instant();
            store.saveOwner(new OwnerDoc(id, "hash-" + id, now, now, allocator.pool(), false));
        }

        void device(String id, String ownerId) {
            Instant now = clock.instant();
            store.saveDevice(new DeviceDoc(id, ownerId, id, "secret-" + id, "virtual", "web",
                    null, null, null, now, null, now));
        }
    }

    private static final class MutableClock extends Clock {
        private Instant now;

        private MutableClock(Instant now) {
            this.now = now;
        }

        void advance(Duration duration) {
            now = now.plus(duration);
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    }
}
