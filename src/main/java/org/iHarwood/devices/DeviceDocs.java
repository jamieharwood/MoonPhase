package org.iHarwood.devices;

import java.time.Instant;
import java.util.List;

/**
 * MongoDB (and in-memory) documents for anonymous display owners.
 * Secrets are stored only as SHA-256 hex. The owner key never appears here.
 */
public final class DeviceDocs {

    private DeviceDocs() {}

    /** One anonymous owner. {@code id} stays put when the key is rotated; only {@code keyHash} changes. */
    public record OwnerDoc(
            String id,
            String keyHash,
            Instant createdAt,
            Instant lastUsedAt,
            List<String> cardOrder,
            boolean allowSharing) {

        public OwnerDoc touch(Instant when) {
            return new OwnerDoc(id, keyHash, createdAt, when, cardOrder, allowSharing);
        }

        public OwnerDoc withHash(String hash, Instant when) {
            return new OwnerDoc(id, hash, createdAt, when, cardOrder, allowSharing);
        }
    }

    /**
     * One paired display. {@code secretHash} is null once the display is revoked.
     * {@code model} is {@code virtual} for a browser standing in for a board.
     */
    public record DeviceDoc(
            String id,
            String ownerId,
            String name,
            String secretHash,
            String model,
            String firmware,
            String pinnedCard,
            String lastCard,
            Instant lastCardAt,
            Instant pairedAt,
            Instant revokedAt,
            Instant lastSeenAt) {

        public boolean revoked() {
            return revokedAt != null || secretHash == null;
        }

        public boolean virtual() {
            return CardAllocator.MODEL_VIRTUAL.equals(model);
        }

        public DeviceDoc named(String next) {
            return new DeviceDoc(id, ownerId, next, secretHash, model, firmware, pinnedCard,
                    lastCard, lastCardAt, pairedAt, revokedAt, lastSeenAt);
        }

        public DeviceDoc pinned(String card) {
            return new DeviceDoc(id, ownerId, name, secretHash, model, firmware, card,
                    lastCard, lastCardAt, pairedAt, revokedAt, lastSeenAt);
        }

        public DeviceDoc remembered(String card, Instant when) {
            return new DeviceDoc(id, ownerId, name, secretHash, model, firmware, pinnedCard,
                    card, when, pairedAt, revokedAt, lastSeenAt);
        }

        public DeviceDoc seen(Instant when) {
            return new DeviceDoc(id, ownerId, name, secretHash, model, firmware, pinnedCard,
                    lastCard, lastCardAt, pairedAt, revokedAt, when);
        }

        /** Drops the secret and the pin. The same device id can be paired again. */
        public DeviceDoc revoked(Instant when) {
            return new DeviceDoc(id, ownerId, name, null, model, firmware, null,
                    lastCard, lastCardAt, pairedAt, when, lastSeenAt);
        }
    }

    /**
     * A short-lived pairing. {@code secretOnce} is the device secret in plaintext until the
     * display collects it, then null. The device document keeps only the hash.
     */
    public record PairingDoc(
            String code,
            String deviceId,
            String pollTokenHash,
            String status,
            String ownerId,
            String secretOnce,
            Instant createdAt,
            Instant expiresAt,
            String model,
            String firmware,
            String name) {

        public static final String PENDING = "pending";
        public static final String CLAIMED = "claimed";

        public PairingDoc claimed(String owner, String secret, Instant when) {
            return new PairingDoc(code, deviceId, pollTokenHash, CLAIMED, owner, secret,
                    createdAt, expiresAt, model, firmware, name);
        }

        public PairingDoc collected() {
            return new PairingDoc(code, deviceId, pollTokenHash, status, ownerId, null,
                    createdAt, expiresAt, model, firmware, name);
        }
    }

    /** One online display. {@code card} is null while it is waiting for a free card. */
    public record SessionDoc(
            String deviceId,
            String ownerId,
            String card,
            String state,
            Instant startedAt,
            Instant lastHeartbeatAt,
            Instant expiresAt,
            Instant waitingSince) {

        public static final String ONLINE = "online";

        public boolean online(Instant now) {
            return ONLINE.equals(state) && expiresAt != null && expiresAt.isAfter(now);
        }

        public SessionDoc beat(Instant now, java.time.Duration ttl) {
            return new SessionDoc(deviceId, ownerId, card, state, startedAt, now, now.plus(ttl), waitingSince);
        }
    }
}
