package org.iHarwood.devices;

import org.iHarwood.config.AppProperties;
import org.iHarwood.devices.CardAllocator.Assignment;
import org.iHarwood.devices.DeviceDocs.DeviceDoc;
import org.iHarwood.devices.DeviceDocs.OwnerDoc;
import org.iHarwood.devices.DeviceDocs.PairingDoc;
import org.iHarwood.devices.DeviceDocs.SessionDoc;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Pairing, owner keys and sessions. The owner key is checked against its hash and is never
 * written to a device. Device secrets are returned once, on the pairing poll, and stored as a hash.
 */
@Service
@ConditionalOnWebApplication
public class DeviceService {

    static final Duration PAIRING_TTL = Duration.ofMinutes(10);
    static final Duration LIMIT_WINDOW = Duration.ofMinutes(10);
    static final int PENDING_CAP = 500;

    private final DeviceStore store;
    private final CardAllocator allocator;
    private final MicroCardBuilder cards;
    private final Clock clock;
    private final AppProperties.Devices limits;
    private final ConcurrentHashMap<String, Window> windows = new ConcurrentHashMap<>();

    @Autowired
    public DeviceService(DeviceStore store, CardAllocator allocator, MicroCardBuilder cards, AppProperties properties) {
        this(store, allocator, cards, Clock.systemUTC(), properties.getDevices());
    }

    DeviceService(DeviceStore store, CardAllocator allocator, MicroCardBuilder cards, Clock clock, AppProperties.Devices limits) {
        this.store = store;
        this.allocator = allocator;
        this.cards = cards;
        this.clock = clock;
        this.limits = limits;
    }

    public Map<String, Object> startPairing(String deviceId, String model, String firmware, String name, String clientIp) {
        if (!DeviceSecrets.deviceId(deviceId)) throw new DeviceException(400, "invalid_device");
        allow("pair:" + clientIp, limits.getPairStartsPerIp());
        if (store.pendingPairings() >= PENDING_CAP) throw new DeviceException(429, "too_many_requests", 60L);
        DeviceDoc existing = store.device(deviceId);
        if (existing != null && existing.secretHash() != null && existing.revokedAt() == null) {
            throw new DeviceException(409, "already_paired");
        }
        String cleanModel = DeviceSecrets.cleanModel(model);
        String cleanFirmware = DeviceSecrets.cleanFirmware(firmware);
        String cleanName = DeviceSecrets.cleanName(name, CardAllocator.MODEL_VIRTUAL.equals(cleanModel) ? "Browser" : "Display");
        store.deletePendingForDevice(deviceId);
        String code = uniqueCode();
        String poll = DeviceSecrets.pollToken();
        Instant now = clock.instant();
        store.savePairing(new PairingDoc(code, deviceId, DeviceSecrets.sha256(poll), PairingDoc.PENDING,
                null, null, now, now.plus(PAIRING_TTL), cleanModel, cleanFirmware, cleanName));
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("code", code);
        body.put("pollToken", poll);
        body.put("expiresAt", now.plus(PAIRING_TTL).toString());
        body.put("claimPath", "/devices#pair=" + code);
        body.put("heartbeatSeconds", CardAllocator.HEARTBEAT.toSeconds());
        return body;
    }

    public Map<String, Object> pairStatus(String pollToken) {
        if (pollToken == null || pollToken.isBlank()) throw new DeviceException(401, "unknown_device");
        PairingDoc pairing = store.pairingByPoll(DeviceSecrets.sha256(pollToken.trim()));
        if (pairing == null) throw new DeviceException(404, "code_rejected");
        Instant now = clock.instant();
        if (pairing.expiresAt() == null || !pairing.expiresAt().isAfter(now)) {
            store.deletePairing(pairing.code());
            throw new DeviceException(410, "code_rejected");
        }
        Map<String, Object> body = new LinkedHashMap<>();
        if (PairingDoc.PENDING.equals(pairing.status())) {
            body.put("status", PairingDoc.PENDING);
            body.put("expiresAt", pairing.expiresAt().toString());
            return body;
        }
        body.put("status", PairingDoc.CLAIMED);
        if (pairing.secretOnce() != null) {
            body.put("secret", pairing.secretOnce());
            body.put("deviceId", pairing.deviceId());
            store.savePairing(pairing.collected());
        } else {
            body.put("collected", true);
        }
        return body;
    }

    public Map<String, Object> claim(String ownerKey, String code, String clientIp) {
        allow("claim-ip:" + clientIp, limits.getClaimAttempts());
        OwnerDoc owner = owner(ownerKey, true);
        allow("claim-owner:" + owner.id(), limits.getClaimAttempts());
        String normalised = code == null ? "" : code.trim().toUpperCase();
        PairingDoc pairing = store.pairing(normalised);
        Instant now = clock.instant();
        if (pairing == null || !PairingDoc.PENDING.equals(pairing.status())
                || pairing.expiresAt() == null || !pairing.expiresAt().isAfter(now)) {
            throw new DeviceException(400, "code_rejected");
        }
        sweepIdleVirtuals(owner.id(), now);
        List<DeviceDoc> devices = store.devicesOf(owner.id());
        long active = devices.stream().filter(device -> device.secretHash() != null && device.revokedAt() == null).count();
        if (active >= limits.getMaxPerOwner()) throw new DeviceException(409, "too_many_devices");
        boolean virtual = CardAllocator.MODEL_VIRTUAL.equals(pairing.model());
        long virtuals = devices.stream().filter(device -> device.virtual() && device.secretHash() != null && device.revokedAt() == null).count();
        if (virtual && virtuals >= limits.getMaxVirtualPerOwner()) throw new DeviceException(409, "too_many_virtual");
        String secret = DeviceSecrets.deviceSecret();
        DeviceDoc device = new DeviceDoc(pairing.deviceId(), owner.id(), pairing.name(), DeviceSecrets.sha256(secret),
                pairing.model(), pairing.firmware(), null, null, null, now, null, now);
        store.saveDevice(device);
        store.savePairing(pairing.claimed(owner.id(), secret, now));
        store.saveOwner(owner.touch(now));
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("deviceId", device.id());
        body.put("name", device.name());
        body.put("model", device.model());
        body.put("virtual", device.virtual());
        return body;
    }

    public Map<String, Object> list(String ownerKey) {
        OwnerDoc owner = owner(ownerKey, true);
        Instant now = clock.instant();
        sweepIdleVirtuals(owner.id(), now);
        store.saveOwner(owner.touch(now));
        List<Map<String, Object>> devices = new ArrayList<>();
        for (DeviceDoc device : store.devicesOf(owner.id())) {
            if (device.secretHash() == null || device.revokedAt() != null) continue;
            devices.add(deviceView(device, now));
        }
        devices.sort((a, b) -> String.valueOf(a.get("name")).compareToIgnoreCase(String.valueOf(b.get("name"))));
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("ownerId", owner.id());
        body.put("cardOrder", owner.cardOrder());
        body.put("allowSharing", owner.allowSharing());
        body.put("maxDevices", limits.getMaxPerOwner());
        body.put("devices", devices);
        return body;
    }

    public Map<String, Object> rename(String ownerKey, String deviceId, String name) {
        DeviceDoc device = owned(ownerKey, deviceId);
        String clean = DeviceSecrets.cleanName(name, "");
        if (clean.isEmpty()) throw new DeviceException(400, "invalid_name");
        store.saveDevice(device.named(clean));
        return deviceView(store.device(deviceId), clock.instant());
    }

    public Map<String, Object> pin(String ownerKey, String deviceId, String card) {
        owned(ownerKey, deviceId);
        if (card == null) {
            allocator.act(deviceId, "unpin");
            return deviceView(store.device(deviceId), clock.instant());
        }
        if (!allocator.pool().contains(card)) throw new DeviceException(400, "invalid_card");
        store.saveDevice(store.device(deviceId).pinned(card));
        allocator.followPin(deviceId);
        return deviceView(store.device(deviceId), clock.instant());
    }

    public Map<String, Object> actForOwner(String ownerKey, String deviceId, String action) {
        owned(ownerKey, deviceId);
        Assignment assignment = allocator.act(deviceId, action);
        return sessionView(assignment);
    }

    public void revoke(String ownerKey, String deviceId) {
        owned(ownerKey, deviceId);
        allocator.revoke(deviceId);
    }

    public Map<String, Object> rotate(String ownerKey) {
        OwnerDoc owner = owner(ownerKey, false);
        String next = UUID.randomUUID().toString();
        store.retireKey(owner.keyHash());
        store.saveOwner(owner.withHash(DeviceSecrets.sha256(next), clock.instant()));
        return Map.of("ownerKey", next);
    }

    public Map<String, Object> openSession(String deviceId, String secret) {
        authenticate(deviceId, secret);
        return sessionView(allocator.open(deviceId));
    }

    public Map<String, Object> heartbeat(String deviceId, String secret) {
        authenticate(deviceId, secret);
        return sessionView(allocator.heartbeat(deviceId));
    }

    public void release(String deviceId, String secret) {
        authenticate(deviceId, secret);
        allocator.release(deviceId);
    }

    public Map<String, Object> actForDevice(String deviceId, String secret, String action) {
        authenticate(deviceId, secret);
        return sessionView(allocator.act(deviceId, action));
    }

    public Map<String, Object> firmware(String deviceId, String secret) {
        authenticate(deviceId, secret);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("update", false);
        return body;
    }

    private Map<String, Object> deviceView(DeviceDoc device, Instant now) {
        SessionDoc session = store.session(device.id());
        boolean online = session != null && session.online(now);
        String card = online ? session.card() : null;
        String state = !online ? "offline" : card == null ? "waiting" : "assigned";
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("id", device.id());
        body.put("name", device.name());
        body.put("model", device.model());
        body.put("virtual", device.virtual());
        body.put("firmware", device.firmware());
        body.put("online", online);
        body.put("state", state);
        body.put("card", card);
        body.put("pinnedCard", device.pinnedCard());
        body.put("queuePosition", "waiting".equals(state) ? queuePosition(device, now) : null);
        body.put("lastCard", device.lastCard());
        body.put("pairedAt", device.pairedAt() == null ? null : device.pairedAt().toString());
        String previewCard = card != null ? card : device.lastCard();
        if (previewCard != null && allocator.pool().contains(previewCard)) {
            body.put("preview", cards.build(previewCard));
            body.put("previewStale", card == null);
        } else {
            body.put("preview", null);
            body.put("previewStale", false);
        }
        return body;
    }

    private int queuePosition(DeviceDoc device, Instant now) {
        List<SessionDoc> waiting = new ArrayList<>();
        for (SessionDoc session : store.sessionsOf(device.ownerId())) {
            if (session.online(now) && session.card() == null) waiting.add(session);
        }
        waiting.sort((a, b) -> {
            Instant left = a.waitingSince() == null ? Instant.MAX : a.waitingSince();
            Instant right = b.waitingSince() == null ? Instant.MAX : b.waitingSince();
            int byTime = left.compareTo(right);
            return byTime != 0 ? byTime : a.deviceId().compareTo(b.deviceId());
        });
        for (int i = 0; i < waiting.size(); i++) {
            if (waiting.get(i).deviceId().equals(device.id())) return i + 1;
        }
        return 1;
    }

    Map<String, Object> sessionView(Assignment assignment) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("deviceId", assignment.deviceId());
        body.put("device", assignment.name());
        body.put("card", assignment.card());
        body.put("title", assignment.card() == null ? null : MicroCardBuilder.title(assignment.card()));
        body.put("state", "assigned".equals(assignment.state()) ? "assigned" : "waiting");
        body.put("queuePosition", assignment.queuePosition() == 0 ? null : assignment.queuePosition());
        body.put("pinned", assignment.pinned());
        body.put("changed", assignment.changed());
        body.put("note", assignment.note());
        body.put("heartbeatSeconds", CardAllocator.HEARTBEAT.toSeconds());
        DeviceDoc device = store.device(assignment.deviceId());
        body.put("virtual", device != null && device.virtual());
        body.put("model", device == null ? null : device.model());
        if (assignment.card() != null) {
            Map<String, Object> micro = cards.build(assignment.card());
            body.put("micro", micro);
            body.put("data", micro.get("data"));
            body.put("version", micro.get("version"));
            body.put("title", micro.get("title"));
        } else {
            body.put("version", clock.instant().toString());
        }
        return body;
    }

    private void authenticate(String deviceId, String secret) {
        if (!DeviceSecrets.deviceId(deviceId) || secret == null || secret.isBlank()) {
            throw new DeviceException(401, "unknown_device");
        }
        DeviceDoc device = store.device(deviceId);
        if (device == null || device.secretHash() == null || device.revokedAt() != null
                || !DeviceSecrets.matches(secret, device.secretHash())) {
            throw new DeviceException(401, "unknown_device");
        }
    }

    private DeviceDoc owned(String ownerKey, String deviceId) {
        OwnerDoc owner = owner(ownerKey, false);
        DeviceDoc device = store.device(deviceId);
        if (device == null || device.revokedAt() != null || device.secretHash() == null
                || !owner.id().equals(device.ownerId())) {
            throw new DeviceException(404, "not_found");
        }
        return device;
    }

    private OwnerDoc owner(String ownerKey, boolean create) {
        if (!DeviceSecrets.ownerKey(ownerKey)) throw new DeviceException(401, "invalid_key");
        String hash = DeviceSecrets.sha256(ownerKey.trim());
        OwnerDoc owner = store.ownerByHash(hash);
        if (owner != null) return owner;
        if (store.keyRetired(hash)) throw new DeviceException(401, "invalid_key");
        if (!create) throw new DeviceException(401, "invalid_key");
        Instant now = clock.instant();
        OwnerDoc created = new OwnerDoc(UUID.randomUUID().toString(), hash, now, now,
                CardAllocator.POOL, false);
        store.saveOwner(created);
        return created;
    }

    private void sweepIdleVirtuals(String ownerId, Instant now) {
        Instant cutoff = now.minus(Duration.ofDays(limits.getVirtualIdleDays()));
        for (DeviceDoc device : store.devicesOf(ownerId)) {
            if (!device.virtual() || device.secretHash() == null || device.revokedAt() != null) continue;
            Instant seen = device.lastSeenAt() != null ? device.lastSeenAt() : device.pairedAt();
            if (seen != null && seen.isBefore(cutoff)) allocator.revoke(device.id());
        }
    }

    private String uniqueCode() {
        for (int attempt = 0; attempt < 8; attempt++) {
            String code = DeviceSecrets.pairingCode();
            if (store.pairing(code) == null) return code;
        }
        throw new DeviceException(429, "too_many_requests", 1L);
    }

    private void allow(String key, int capacity) {
        Window window = windows.computeIfAbsent(key, ignored -> new Window());
        long retry;
        synchronized (window) {
            long now = clock.millis();
            if (window.startMillis == 0 || now - window.startMillis >= LIMIT_WINDOW.toMillis()) {
                window.startMillis = now;
                window.count = 0;
            }
            if (window.count >= capacity) {
                long remaining = LIMIT_WINDOW.toMillis() - (now - window.startMillis);
                retry = Math.max(1, (remaining + 999) / 1000);
            } else {
                window.count++;
                retry = -1;
            }
        }
        if (retry >= 0) throw new DeviceException(429, "too_many_requests", retry);
    }

    private static final class Window {
        private long startMillis;
        private int count;
    }
}
