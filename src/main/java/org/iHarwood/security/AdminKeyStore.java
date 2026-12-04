package org.iHarwood.security;

import com.mongodb.client.MongoCollection;
import com.mongodb.client.model.Filters;
import com.mongodb.client.model.ReplaceOptions;
import jakarta.annotation.PostConstruct;
import org.bson.Document;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.Base64;
import java.util.Date;

/**
 * The admin key that unlocks the dashboard's Advanced actions (refresh, populate history,
 * delete history), kept as a salted one-way hash ({@link AdminKeyHash}) in the MongoDB
 * collection {@value #COLLECTION}. The key itself is never stored.
 *
 * <ul>
 *   <li>With MongoDB ({@code app.history.enabled=true}), the hash is read from the database on
 *       each check, so a key set or changed there takes effect without a restart.</li>
 *   <li>{@code ADMIN_API_KEY}, when set, seeds it: its hash is written to MongoDB at start-up
 *       (unless the stored hash already matches), after which the variable can be removed.
 *       Without MongoDB, its hash is kept in memory instead.</li>
 *   <li>With neither, no admin key is set up and the Advanced actions are refused.</li>
 * </ul>
 */
@Component
@ConditionalOnWebApplication
public class AdminKeyStore {

    static final String COLLECTION = "admin_keys";
    static final String ID = "admin";

    private static final Logger logger = LoggerFactory.getLogger(AdminKeyStore.class);

    private final String seed;
    private final ObjectProvider<MongoTemplate> mongo;
    private volatile AdminKeyHash memory;   // the seed's hash when there is no MongoDB

    public AdminKeyStore(@Value("${app.admin.api-key:}") String seed, ObjectProvider<MongoTemplate> mongo) {
        this.seed = seed == null ? "" : seed.trim();
        this.mongo = mongo;
    }

    @PostConstruct
    void seedFromEnvironment() {
        boolean database = mongo.getIfAvailable() != null;
        if (!seed.isEmpty()) {
            // Lets you check the variable arrived as intended without the key reaching the logs:
            // compare with  printf %s '<key>' | sha256sum | cut -c1-8
            logger.info("ADMIN_API_KEY received: {} characters, fingerprint {}", seed.length(), fingerprint(seed));
            if (!database) {
                memory = AdminKeyHash.of(seed);
                logger.info("Advanced actions use the admin key from ADMIN_API_KEY (no MongoDB to store its hash in)");
                return;
            }
            try {
                AdminKeyHash stored = load();
                if (stored != null && stored.matches(seed)) {
                    logger.info("Admin key hash in MongoDB matches ADMIN_API_KEY; the variable can be removed");
                } else {
                    save(AdminKeyHash.of(seed));
                    logger.info("Stored the hash of ADMIN_API_KEY in MongoDB ({}); the variable can now be removed",
                            COLLECTION);
                }
            } catch (RuntimeException e) {
                memory = AdminKeyHash.of(seed);
                logger.warn("Could not store the admin key hash in MongoDB ({}); using ADMIN_API_KEY from memory",
                        e.getMessage());
            }
            return;
        }
        if (!isConfigured()) {
            logger.warn("No admin key set up: the Advanced actions (refresh, populate, delete history) are locked. "
                    + "Set ADMIN_API_KEY once{} to set one.", database ? " (its hash is then kept in MongoDB)" : "");
        }
    }

    /**
     * The first 8 hex digits of the key's SHA-256: enough to tell two keys apart in a log,
     * far too little to recover it. Same as {@code printf %s '<key>' | sha256sum | cut -c1-8}.
     */
    static String fingerprint(String key) {
        try {
            byte[] digest = java.security.MessageDigest.getInstance("SHA-256")
                    .digest(key.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            return java.util.HexFormat.of().formatHex(digest, 0, 4);
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Whether an admin key has been set up. */
    public boolean isConfigured() {
        return current() != null;
    }

    /** Whether {@code key} is the admin key. */
    public boolean matches(String key) {
        AdminKeyHash hash = current();
        return hash != null && hash.matches(key);
    }

    private AdminKeyHash current() {
        if (mongo.getIfAvailable() != null) {
            try {
                AdminKeyHash stored = load();
                if (stored != null) return stored;
            } catch (RuntimeException e) {
                logger.warn("Could not read the admin key hash from MongoDB: {}", e.getMessage());
            }
        }
        return memory;
    }

    /** The stored hash, or null when there is none. */
    AdminKeyHash load() {
        Document doc = collection().find(Filters.eq("_id", ID)).first();
        if (doc == null) return null;
        Base64.Decoder b64 = Base64.getDecoder();
        // Any numeric type: a document written by hand or another tool may hold a long or double.
        return new AdminKeyHash(((Number) doc.get("iterations")).intValue(), b64.decode(doc.getString("salt")),
                b64.decode(doc.getString("hash")));
    }

    void save(AdminKeyHash hash) {
        Base64.Encoder b64 = Base64.getEncoder();
        Document doc = new Document("_id", ID)
                .append("algorithm", "pbkdf2-sha256")
                .append("iterations", hash.iterations())
                .append("salt", b64.encodeToString(hash.salt()))
                .append("hash", b64.encodeToString(hash.hash()))
                .append("updatedAt", Date.from(Instant.now()));
        collection().replaceOne(Filters.eq("_id", ID), doc, new ReplaceOptions().upsert(true));
    }

    private MongoCollection<Document> collection() {
        return mongo.getObject().getCollection(COLLECTION);
    }
}
