package org.iHarwood.devices;

import com.mongodb.MongoWriteException;
import com.mongodb.client.MongoCollection;
import com.mongodb.client.model.Filters;
import com.mongodb.client.model.IndexOptions;
import com.mongodb.client.model.ReplaceOptions;
import jakarta.annotation.PostConstruct;
import org.bson.Document;
import org.iHarwood.devices.DeviceDocs.DeviceDoc;
import org.iHarwood.devices.DeviceDocs.OwnerDoc;
import org.iHarwood.devices.DeviceDocs.PairingDoc;
import org.iHarwood.devices.DeviceDocs.SessionDoc;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;

/**
 * Device documents in the same MongoDB database as history. Sessions carry a unique partial
 * index on owner plus card so two of one owner's displays cannot hold the same card, including
 * across an app restart. Pairings expire through a TTL index as well as the allocator's own check.
 */
@Component
@ConditionalOnWebApplication
@ConditionalOnProperty(name = "app.history.enabled", havingValue = "true")
public class MongoDeviceStore implements DeviceStore {

    static final String OWNERS = "device_owners";
    static final String DEVICES = "devices";
    static final String PAIRINGS = "device_pairings";
    static final String SESSIONS = "device_sessions";
    static final String RETIRED_KEYS = "device_retired_keys";
    static final String SESSION_CARD_INDEX = "owner_card_unique";

    private static final Logger logger = LoggerFactory.getLogger(MongoDeviceStore.class);
    private static final ReplaceOptions UPSERT = new ReplaceOptions().upsert(true);

    private final MongoTemplate mongo;

    public MongoDeviceStore(MongoTemplate mongo) {
        this.mongo = mongo;
    }

    /** Partial filter for the unique owner+card index: online sessions whose card is a string. */
    public static Document sessionCardFilter() {
        return new Document("card", new Document("$type", "string")).append("state", SessionDoc.ONLINE);
    }

    public static Document sessionCardKeys() {
        return new Document("ownerId", 1).append("card", 1);
    }

    @PostConstruct
    void ensureIndexes() {
        MongoCollection<Document> owners = collection(OWNERS);
        owners.createIndex(new Document("keyHash", 1), new IndexOptions().name("key_hash").unique(true));

        MongoCollection<Document> devices = collection(DEVICES);
        devices.createIndex(new Document("ownerId", 1), new IndexOptions().name("owner"));

        MongoCollection<Document> pairings = collection(PAIRINGS);
        pairings.createIndex(new Document("pollTokenHash", 1), new IndexOptions().name("poll_token").unique(true));
        pairings.createIndex(new Document("deviceId", 1), new IndexOptions().name("pairing_device"));
        pairings.createIndex(new Document("expiresAt", 1), new IndexOptions().name("pairing_ttl").expireAfter(0L, java.util.concurrent.TimeUnit.SECONDS));

        MongoCollection<Document> sessions = collection(SESSIONS);
        sessions.createIndex(sessionCardKeys(), new IndexOptions()
                .name(SESSION_CARD_INDEX)
                .unique(true)
                .partialFilterExpression(sessionCardFilter()));
        sessions.createIndex(new Document("ownerId", 1), new IndexOptions().name("session_owner"));
        sessions.createIndex(new Document("expiresAt", 1),
                new IndexOptions().name("session_ttl").expireAfter(0L, java.util.concurrent.TimeUnit.SECONDS));
        logger.info("Device indexes ready, including unique {} on device_sessions", SESSION_CARD_INDEX);
    }

    @Override
    public OwnerDoc owner(String id) {
        return owner(collection(OWNERS).find(Filters.eq("_id", id)).first());
    }

    @Override
    public OwnerDoc ownerByHash(String keyHash) {
        return owner(collection(OWNERS).find(Filters.eq("keyHash", keyHash)).first());
    }

    @Override
    public void saveOwner(OwnerDoc owner) {
        collection(OWNERS).replaceOne(Filters.eq("_id", owner.id()), ownerDoc(owner), UPSERT);
    }

    @Override
    public void retireKey(String keyHash) {
        collection(RETIRED_KEYS).replaceOne(Filters.eq("_id", keyHash),
                new Document("_id", keyHash).append("retiredAt", new Date()), UPSERT);
    }

    @Override
    public boolean keyRetired(String keyHash) {
        return collection(RETIRED_KEYS).find(Filters.eq("_id", keyHash)).first() != null;
    }

    @Override
    public DeviceDoc device(String id) {
        return device(collection(DEVICES).find(Filters.eq("_id", id)).first());
    }

    @Override
    public void saveDevice(DeviceDoc device) {
        collection(DEVICES).replaceOne(Filters.eq("_id", device.id()), deviceDoc(device), UPSERT);
    }

    @Override
    public List<DeviceDoc> devicesOf(String ownerId) {
        List<DeviceDoc> out = new ArrayList<>();
        for (Document doc : collection(DEVICES).find(Filters.eq("ownerId", ownerId))) {
            out.add(device(doc));
        }
        return List.copyOf(out);
    }

    @Override
    public PairingDoc pairing(String code) {
        return pairing(collection(PAIRINGS).find(Filters.eq("_id", code)).first());
    }

    @Override
    public PairingDoc pairingByPoll(String pollTokenHash) {
        return pairing(collection(PAIRINGS).find(Filters.eq("pollTokenHash", pollTokenHash)).first());
    }

    @Override
    public PairingDoc pendingForDevice(String deviceId) {
        Document doc = collection(PAIRINGS).find(Filters.and(
                Filters.eq("deviceId", deviceId),
                Filters.eq("status", PairingDoc.PENDING))).first();
        return pairing(doc);
    }

    @Override
    public void savePairing(PairingDoc pairing) {
        collection(PAIRINGS).replaceOne(Filters.eq("_id", pairing.code()), pairingDoc(pairing), UPSERT);
    }

    @Override
    public void deletePairing(String code) {
        collection(PAIRINGS).deleteOne(Filters.eq("_id", code));
    }

    @Override
    public void deletePendingForDevice(String deviceId) {
        collection(PAIRINGS).deleteMany(Filters.and(
                Filters.eq("deviceId", deviceId),
                Filters.eq("status", PairingDoc.PENDING)));
    }

    @Override
    public int pendingPairings() {
        return (int) collection(PAIRINGS).countDocuments(Filters.eq("status", PairingDoc.PENDING));
    }

    @Override
    public SessionDoc session(String deviceId) {
        return session(collection(SESSIONS).find(Filters.eq("_id", deviceId)).first());
    }

    @Override
    public List<SessionDoc> sessionsOf(String ownerId) {
        List<SessionDoc> out = new ArrayList<>();
        for (Document doc : collection(SESSIONS).find(Filters.eq("ownerId", ownerId))) {
            out.add(session(doc));
        }
        return List.copyOf(out);
    }

    @Override
    public void saveSession(SessionDoc session) {
        try {
            collection(SESSIONS).replaceOne(Filters.eq("_id", session.deviceId()), sessionDoc(session), UPSERT);
        } catch (MongoWriteException e) {
            if (e.getError() != null && e.getError().getCode() == 11000) {
                throw new DuplicateCardException(session.ownerId(), session.card());
            }
            throw e;
        }
    }

    @Override
    public void deleteSession(String deviceId) {
        collection(SESSIONS).deleteOne(Filters.eq("_id", deviceId));
    }

    private MongoCollection<Document> collection(String name) {
        return mongo.getCollection(name);
    }

    private static Document ownerDoc(OwnerDoc owner) {
        return new Document("_id", owner.id())
                .append("keyHash", owner.keyHash())
                .append("createdAt", date(owner.createdAt()))
                .append("lastUsedAt", date(owner.lastUsedAt()))
                .append("cardOrder", owner.cardOrder())
                .append("allowSharing", owner.allowSharing());
    }

    private static OwnerDoc owner(Document doc) {
        if (doc == null) return null;
        List<String> order = doc.getList("cardOrder", String.class);
        return new OwnerDoc(doc.getString("_id"), doc.getString("keyHash"),
                instant(doc, "createdAt"), instant(doc, "lastUsedAt"),
                order == null ? List.of() : List.copyOf(order),
                Boolean.TRUE.equals(doc.getBoolean("allowSharing")));
    }

    private static Document deviceDoc(DeviceDoc device) {
        return new Document("_id", device.id())
                .append("ownerId", device.ownerId())
                .append("name", device.name())
                .append("secretHash", device.secretHash())
                .append("model", device.model())
                .append("firmware", device.firmware())
                .append("pinnedCard", device.pinnedCard())
                .append("lastCard", device.lastCard())
                .append("lastCardAt", date(device.lastCardAt()))
                .append("pairedAt", date(device.pairedAt()))
                .append("revokedAt", date(device.revokedAt()))
                .append("lastSeenAt", date(device.lastSeenAt()));
    }

    private static DeviceDoc device(Document doc) {
        if (doc == null) return null;
        return new DeviceDoc(
                doc.getString("_id"), doc.getString("ownerId"), doc.getString("name"),
                doc.getString("secretHash"), doc.getString("model"), doc.getString("firmware"),
                doc.getString("pinnedCard"), doc.getString("lastCard"), instant(doc, "lastCardAt"),
                instant(doc, "pairedAt"), instant(doc, "revokedAt"), instant(doc, "lastSeenAt"));
    }

    private static Document pairingDoc(PairingDoc pairing) {
        return new Document("_id", pairing.code())
                .append("deviceId", pairing.deviceId())
                .append("pollTokenHash", pairing.pollTokenHash())
                .append("status", pairing.status())
                .append("ownerId", pairing.ownerId())
                .append("secretOnce", pairing.secretOnce())
                .append("createdAt", date(pairing.createdAt()))
                .append("expiresAt", date(pairing.expiresAt()))
                .append("model", pairing.model())
                .append("firmware", pairing.firmware())
                .append("name", pairing.name());
    }

    private static PairingDoc pairing(Document doc) {
        if (doc == null) return null;
        return new PairingDoc(
                doc.getString("_id"), doc.getString("deviceId"), doc.getString("pollTokenHash"),
                doc.getString("status"), doc.getString("ownerId"), doc.getString("secretOnce"),
                instant(doc, "createdAt"), instant(doc, "expiresAt"),
                doc.getString("model"), doc.getString("firmware"), doc.getString("name"));
    }

    private static Document sessionDoc(SessionDoc session) {
        return new Document("_id", session.deviceId())
                .append("ownerId", session.ownerId())
                .append("card", session.card())
                .append("state", session.state())
                .append("startedAt", date(session.startedAt()))
                .append("lastHeartbeatAt", date(session.lastHeartbeatAt()))
                .append("expiresAt", date(session.expiresAt()))
                .append("waitingSince", date(session.waitingSince()));
    }

    private static SessionDoc session(Document doc) {
        if (doc == null) return null;
        return new SessionDoc(
                doc.getString("_id"), doc.getString("ownerId"), doc.getString("card"), doc.getString("state"),
                instant(doc, "startedAt"), instant(doc, "lastHeartbeatAt"),
                instant(doc, "expiresAt"), instant(doc, "waitingSince"));
    }

    private static Date date(Instant instant) {
        return instant == null ? null : Date.from(instant);
    }

    private static Instant instant(Document doc, String field) {
        Date date = doc.getDate(field);
        return date == null ? null : date.toInstant();
    }
}
