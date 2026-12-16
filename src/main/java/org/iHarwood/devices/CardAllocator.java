package org.iHarwood.devices;

import org.iHarwood.devices.DeviceDocs.DeviceDoc;
import org.iHarwood.devices.DeviceDocs.OwnerDoc;
import org.iHarwood.devices.DeviceDocs.SessionDoc;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

/**
 * Gives each of an owner's online displays a different card.
 *
 * <p>Order: the display's pin if that card is free, otherwise the card it held in the last
 * five minutes if that card is free, otherwise the first free card in the owner's order.
 * A card is released when its session expires (90 seconds after the last heartbeat) or when
 * the display releases it. The freed card goes to a display pinned to it, or to the one that
 * has been waiting longest. Allocation for one owner runs under a lock. The store's unique
 * owner-plus-card index rejects a duplicate if the lock is ever bypassed.
 */
@Component
@ConditionalOnWebApplication
public class CardAllocator {

    public static final Duration HEARTBEAT = Duration.ofSeconds(30);
    public static final Duration SESSION_TTL = Duration.ofSeconds(90);
    public static final Duration RECONNECT = Duration.ofMinutes(5);
    public static final String MODEL_VIRTUAL = "virtual";
    public static final String NOTE_PINNED = "pinned";
    public static final String NOTE_NONE_FREE = "none_free";

    /** First pool. Link names match the dashboard cards these micro-cards are drawn from. */
    public static final List<String> POOL = List.of(
            "moon", "tides", "tonight", "aurora", "meteors", "launches", "events", "solar");

    private final DeviceStore store;
    private final Clock clock;
    private final List<String> pool;
    private final ConcurrentHashMap<String, Object> locks = new ConcurrentHashMap<>();

    @Autowired
    public CardAllocator(DeviceStore store) {
        this(store, Clock.systemUTC(), POOL);
    }

    CardAllocator(DeviceStore store, Clock clock, List<String> pool) {
        this.store = store;
        this.clock = clock;
        this.pool = List.copyOf(pool);
    }

    public List<String> pool() {
        return pool;
    }

    public Assignment open(String deviceId) {
        DeviceDoc device = device(deviceId);
        return lock(device.ownerId(), () -> {
            Instant now = clock.instant();
            sweep(device.ownerId(), now);
            SessionDoc session = store.session(deviceId);
            if (session != null && session.online(now)) {
                return refresh(reload(deviceId), session, now, false, null);
            }
            return place(reload(deviceId), now, true);
        });
    }

    public Assignment heartbeat(String deviceId) {
        DeviceDoc device = device(deviceId);
        return lock(device.ownerId(), () -> {
            Instant now = clock.instant();
            sweep(device.ownerId(), now);
            SessionDoc session = store.session(deviceId);
            if (session == null || !session.online(now)) {
                return place(reload(deviceId), now, true);
            }
            return refresh(reload(deviceId), session, now, false, null);
        });
    }

    public void release(String deviceId) {
        DeviceDoc device = store.device(deviceId);
        if (device == null) return;
        lock(device.ownerId(), () -> {
            Instant now = clock.instant();
            sweep(device.ownerId(), now);
            end(reload(deviceId), now, true);
            return null;
        });
    }

    /**
     * Touch gesture or the Devices page acting for a display.
     * {@code next} and {@code previous} move to a free card. A pin ignores both.
     * {@code pin} pins the card on screen. {@code unpin} clears it.
     */
    public Assignment act(String deviceId, String action) {
        DeviceDoc device = device(deviceId);
        return lock(device.ownerId(), () -> {
            Instant now = clock.instant();
            sweep(device.ownerId(), now);
            DeviceDoc current = reload(deviceId);
            return switch (action) {
                case "next" -> step(current, now, 1);
                case "previous" -> step(current, now, -1);
                case "pin" -> pinCurrent(current, now);
                case "unpin" -> unpin(current, now);
                default -> throw new DeviceException(400, "invalid_action");
            };
        });
    }

    /** The owner pinned or unpinned a named card. A pin waits while another display holds it. */
    public Assignment followPin(String deviceId) {
        DeviceDoc device = device(deviceId);
        return lock(device.ownerId(), () -> {
            Instant now = clock.instant();
            sweep(device.ownerId(), now);
            DeviceDoc current = reload(deviceId);
            SessionDoc session = store.session(deviceId);
            if (session == null || !session.online(now)) {
                return view(current, false, null, now);
            }
            String pin = current.pinnedCard();
            if (pin != null && pool.contains(pin) && !pin.equals(session.card()) && holder(current.ownerId(), pin, now) == null) {
                move(current, session.card(), pin, now);
                return view(reload(deviceId), true, null, now);
            }
            return refresh(current, store.session(deviceId), now, false, null);
        });
    }

    public void revoke(String deviceId) {
        DeviceDoc device = store.device(deviceId);
        if (device == null) return;
        lock(device.ownerId(), () -> {
            Instant now = clock.instant();
            sweep(device.ownerId(), now);
            DeviceDoc current = reload(deviceId);
            SessionDoc session = store.session(deviceId);
            String card = session != null && session.online(now) ? session.card() : null;
            store.deleteSession(deviceId);
            DeviceDoc revoked = current.revoked(now);
            if (card != null) revoked = revoked.remembered(card, now);
            store.saveDevice(revoked);
            if (card != null) handOff(current.ownerId(), card, deviceId, now);
            return null;
        });
    }

    private Assignment place(DeviceDoc device, Instant now, boolean changed) {
        String card = choose(device, now);
        if (card == null) {
            wait(device, now);
            return view(reload(device.id()), changed, null, now);
        }
        if (!tryAssign(device, card, now)) {
            wait(device, now);
        }
        return view(reload(device.id()), changed, null, now);
    }

    private Assignment refresh(DeviceDoc device, SessionDoc session, Instant now, boolean changed, String note) {
        if (session.card() != null && !pool.contains(session.card())) {
            String replacement = choose(device, now);
            store.deleteSession(device.id());
            if (replacement == null || !tryAssign(device, replacement, now)) wait(device, now);
            return view(reload(device.id()), true, null, now);
        }
        String pin = device.pinnedCard();
        if (pin != null && pool.contains(pin) && !pin.equals(session.card()) && holder(device.ownerId(), pin, now) == null) {
            move(device, session.card(), pin, now);
            return view(reload(device.id()), true, null, now);
        }
        if (session.card() == null) {
            wait(device, now);
        } else {
            store.saveSession(session.beat(now, SESSION_TTL));
            store.saveDevice(device.seen(now));
        }
        return view(reload(device.id()), changed, note, now);
    }

    private Assignment step(DeviceDoc device, Instant now, int direction) {
        if (device.pinnedCard() != null) {
            return view(device, false, NOTE_PINNED, now);
        }
        SessionDoc session = store.session(device.id());
        if (session == null || !session.online(now) || session.card() == null) {
            return view(device, false, NOTE_NONE_FREE, now);
        }
        String next = adjacent(device.ownerId(), session.card(), direction, now);
        if (next == null) return view(device, false, NOTE_NONE_FREE, now);
        move(device, session.card(), next, now);
        return view(reload(device.id()), true, null, now);
    }

    private Assignment pinCurrent(DeviceDoc device, Instant now) {
        SessionDoc session = store.session(device.id());
        if (session == null || !session.online(now) || session.card() == null) {
            return view(device, false, null, now);
        }
        store.saveDevice(device.pinned(session.card()).seen(now));
        store.saveSession(session.beat(now, SESSION_TTL));
        return view(reload(device.id()), false, null, now);
    }

    private Assignment unpin(DeviceDoc device, Instant now) {
        store.saveDevice(device.pinned(null).seen(now));
        SessionDoc session = store.session(device.id());
        if (session != null && session.online(now)) store.saveSession(session.beat(now, SESSION_TTL));
        return view(reload(device.id()), false, null, now);
    }

    private void move(DeviceDoc device, String from, String to, Instant now) {
        if (!tryAssign(device, to, now)) return;
        if (from != null && !from.equals(to)) handOff(device.ownerId(), from, device.id(), now);
    }

    private boolean tryAssign(DeviceDoc device, String card, Instant now) {
        SessionDoc existing = store.session(device.id());
        Instant started = existing != null && existing.online(now) ? existing.startedAt() : now;
        try {
            store.saveSession(new SessionDoc(device.id(), device.ownerId(), card, SessionDoc.ONLINE,
                    started, now, now.plus(SESSION_TTL), null));
        } catch (DuplicateCardException e) {
            return false;
        }
        store.saveDevice(device.remembered(card, now).seen(now));
        return true;
    }

    private void wait(DeviceDoc device, Instant now) {
        SessionDoc existing = store.session(device.id());
        boolean stillWaiting = existing != null && existing.online(now) && existing.card() == null;
        Instant started = existing != null && existing.online(now) ? existing.startedAt() : now;
        Instant since = stillWaiting && existing.waitingSince() != null ? existing.waitingSince() : now;
        store.saveSession(new SessionDoc(device.id(), device.ownerId(), null, SessionDoc.ONLINE,
                started, now, now.plus(SESSION_TTL), since));
        store.saveDevice(device.seen(now));
    }

    private void end(DeviceDoc device, Instant now, boolean handOff) {
        SessionDoc session = store.session(device.id());
        String card = session != null && session.online(now) ? session.card() : null;
        store.deleteSession(device.id());
        if (card != null) {
            store.saveDevice(device.remembered(card, now).seen(now));
            if (handOff) handOff(device.ownerId(), card, device.id(), now);
        }
    }

    private void handOff(String ownerId, String card, String except, Instant now) {
        if (card == null || !pool.contains(card) || holder(ownerId, card, now) != null) return;
        DeviceDoc pinned = onlinePinned(ownerId, card, except, now);
        if (pinned != null) {
            SessionDoc session = store.session(pinned.id());
            String previous = session == null ? null : session.card();
            if (tryAssign(pinned, card, now) && previous != null && !previous.equals(card)) {
                handOff(ownerId, previous, pinned.id(), now);
            }
            return;
        }
        SessionDoc waiter = oldestWaiter(ownerId, now);
        if (waiter != null) {
            DeviceDoc device = store.device(waiter.deviceId());
            if (device != null && !device.revoked()) tryAssign(device, card, now);
        }
    }

    private String choose(DeviceDoc device, Instant now) {
        String pin = device.pinnedCard();
        if (pin != null && pool.contains(pin) && holder(device.ownerId(), pin, now) == null) return pin;
        if (device.lastCard() != null && device.lastCardAt() != null
                && !Duration.between(device.lastCardAt(), now).minus(RECONNECT).isPositive()
                && pool.contains(device.lastCard())
                && holder(device.ownerId(), device.lastCard(), now) == null) {
            return device.lastCard();
        }
        for (String card : orderOf(device.ownerId())) {
            if (holder(device.ownerId(), card, now) == null) return card;
        }
        return null;
    }

    /**
     * {@code Duration.between(last, now)} compared with the reconnect window.
     * {@code between.minus(RECONNECT).isPositive()} is false when the gap is within the window,
     * including a gap of exactly five minutes.
     */
    private String adjacent(String ownerId, String current, int direction, Instant now) {
        List<String> order = orderOf(ownerId);
        int start = order.indexOf(current);
        if (start < 0 || order.size() < 2) return null;
        int size = order.size();
        for (int step = 1; step < size; step++) {
            int index = Math.floorMod(start + direction * step, size);
            String candidate = order.get(index);
            if (holder(ownerId, candidate, now) == null) return candidate;
        }
        return null;
    }

    private String holder(String ownerId, String card, Instant now) {
        for (SessionDoc session : store.sessionsOf(ownerId)) {
            if (session.online(now) && card.equals(session.card())) return session.deviceId();
        }
        return null;
    }

    private DeviceDoc onlinePinned(String ownerId, String card, String except, Instant now) {
        DeviceDoc best = null;
        SessionDoc bestSession = null;
        for (DeviceDoc device : store.devicesOf(ownerId)) {
            if (device.id().equals(except) || device.revoked() || !card.equals(device.pinnedCard())) continue;
            SessionDoc session = store.session(device.id());
            if (session == null || !session.online(now) || card.equals(session.card())) continue;
            if (best == null || prefer(session, bestSession)) {
                best = device;
                bestSession = session;
            }
        }
        return best;
    }

    /** A waiting display comes before one that already has a card, then the one waiting longest. */
    private static boolean prefer(SessionDoc candidate, SessionDoc current) {
        boolean candidateWaiting = candidate.card() == null;
        boolean currentWaiting = current.card() == null;
        if (candidateWaiting != currentWaiting) return candidateWaiting;
        Instant a = candidateWaiting ? candidate.waitingSince() : candidate.startedAt();
        Instant b = currentWaiting ? current.waitingSince() : current.startedAt();
        if (a == null) return false;
        if (b == null) return true;
        return a.isBefore(b);
    }

    private SessionDoc oldestWaiter(String ownerId, Instant now) {
        return store.sessionsOf(ownerId).stream()
                .filter(session -> session.online(now) && session.card() == null)
                .min(Comparator.comparing((SessionDoc session) -> session.waitingSince() == null
                                ? Instant.MAX : session.waitingSince())
                        .thenComparing(SessionDoc::deviceId))
                .orElse(null);
    }

    private int position(String ownerId, String deviceId, Instant now) {
        List<SessionDoc> waiting = new ArrayList<>();
        for (SessionDoc session : store.sessionsOf(ownerId)) {
            if (session.online(now) && session.card() == null) waiting.add(session);
        }
        waiting.sort(Comparator.comparing((SessionDoc session) -> session.waitingSince() == null
                        ? Instant.MAX : session.waitingSince())
                .thenComparing(SessionDoc::deviceId));
        for (int i = 0; i < waiting.size(); i++) {
            if (waiting.get(i).deviceId().equals(deviceId)) return i + 1;
        }
        return 0;
    }

    private List<String> orderOf(String ownerId) {
        OwnerDoc owner = store.owner(ownerId);
        List<String> preferred = owner == null || owner.cardOrder() == null || owner.cardOrder().isEmpty()
                ? pool : owner.cardOrder();
        List<String> order = new ArrayList<>();
        for (String card : preferred) {
            if (pool.contains(card) && !order.contains(card)) order.add(card);
        }
        for (String card : pool) {
            if (!order.contains(card)) order.add(card);
        }
        return order;
    }

    private void sweep(String ownerId, Instant now) {
        List<String> freed = new ArrayList<>();
        for (SessionDoc session : store.sessionsOf(ownerId)) {
            if (!SessionDoc.ONLINE.equals(session.state()) || session.online(now)) continue;
            DeviceDoc device = store.device(session.deviceId());
            store.deleteSession(session.deviceId());
            if (device != null && session.card() != null) {
                Instant ended = session.expiresAt() == null ? now : session.expiresAt();
                store.saveDevice(device.remembered(session.card(), ended));
                freed.add(session.card());
            }
        }
        for (String card : freed) handOff(ownerId, card, null, now);
    }

    private Assignment view(DeviceDoc device, boolean changed, String note, Instant now) {
        SessionDoc session = store.session(device.id());
        boolean online = session != null && session.online(now);
        String card = online ? session.card() : null;
        String state = !online ? "offline" : card == null ? "waiting" : "assigned";
        int queue = "waiting".equals(state) ? position(device.ownerId(), device.id(), now) : 0;
        return new Assignment(device.id(), device.ownerId(), device.name(), card, state, queue,
                device.pinnedCard() != null, changed, note);
    }

    private DeviceDoc device(String deviceId) {
        DeviceDoc device = store.device(deviceId);
        if (device == null || device.revoked()) throw new DeviceException(401, "unknown_device");
        return device;
    }

    private DeviceDoc reload(String deviceId) {
        DeviceDoc device = store.device(deviceId);
        if (device == null) throw new DeviceException(401, "unknown_device");
        return device;
    }

    private <T> T lock(String ownerId, Supplier<T> work) {
        Object lock = locks.computeIfAbsent(ownerId, ignored -> new Object());
        synchronized (lock) {
            return work.get();
        }
    }

    /** What one display is showing after an allocation. {@code queuePosition} is 0 unless it is waiting. */
    public record Assignment(
            String deviceId,
            String ownerId,
            String name,
            String card,
            String state,
            int queuePosition,
            boolean pinned,
            boolean changed,
            String note) {}
}
