package org.iHarwood;

import org.bson.Document;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.aggregation.Aggregation;
import org.springframework.data.mongodb.core.aggregation.AggregationResults;
import org.springframework.data.mongodb.core.index.Index;
import org.springframework.data.mongodb.core.index.IndexField;
import org.springframework.data.mongodb.core.index.IndexInfo;
import org.springframework.data.mongodb.core.index.IndexOperations;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * Makes {@code snapshots.timestamp} unique without taking the app down when the collection
 * already contains duplicates.
 *
 * <p>On startup this drops extra documents that share a timestamp (the first {@code _id} in
 * each group is kept), then creates a unique index. {@code spring.data.mongodb.auto-index-creation}
 * is left off — {@code @Indexed} on the entity is not what creates the index, this class is.
 * If dedupe or index creation fails, the error is logged and startup continues. History
 * populate still upserts by timestamp, so a later successful start can finish the cleanup.
 *
 * <p>A moderate {@code $jsonSchema} requires {@code timestamp} to be a BSON date on new writes.
 * Existing documents are not revalidated. A validator failure is logged and ignored.
 */
@Component
@ConditionalOnProperty(name = "app.history.enabled", havingValue = "true")
public class SnapshotIndexMaintenance {

    static final String INDEX_NAME = "timestamp_unique";

    private static final Logger logger = LoggerFactory.getLogger(SnapshotIndexMaintenance.class);

    private final MongoTemplate mongoTemplate;

    public SnapshotIndexMaintenance(MongoTemplate mongoTemplate) {
        this.mongoTemplate = mongoTemplate;
        ensureUniqueTimestamp();
    }

    /**
     * Idempotent. Safe to call more than once. Never throws.
     */
    public final void ensureUniqueTimestamp() {
        try {
            if (!mongoTemplate.collectionExists(SnapshotDocument.class)) {
                mongoTemplate.createCollection(SnapshotDocument.class);
            }
        } catch (RuntimeException e) {
            logger.error("Could not prepare the snapshots collection. Unique timestamp index was not created. "
                    + "The app will keep running. Cause: {}", e.toString());
            return;
        }
        try {
            int removed = removeDuplicateTimestamps();
            if (removed > 0) {
                logger.warn("Removed {} duplicate snapshot document(s) that shared a timestamp. "
                        + "Kept the first _id in each group.", removed);
            }
        } catch (RuntimeException e) {
            logger.error("Could not remove duplicate snapshot timestamps. Unique index creation will be attempted "
                    + "anyway and skipped if duplicates remain. Cause: {}", e.toString());
        }
        try {
            ensureUniqueIndex();
        } catch (RuntimeException e) {
            logger.error("Could not create the unique timestamp index on snapshots. The app will keep running. "
                    + "Repeated history populates upsert by timestamp, so they do not add duplicates, but an "
                    + "existing duplicate set may remain until this succeeds. Cause: {}", e.toString());
        }
        try {
            ensureValidator();
        } catch (RuntimeException e) {
            logger.warn("Could not set the snapshots $jsonSchema validator (timestamp must be a date). "
                    + "Writes are unchanged. Cause: {}", e.toString());
        }
    }

    private int removeDuplicateTimestamps() {
        Aggregation aggregation = Aggregation.newAggregation(
                Aggregation.group("timestamp").push("_id").as("ids").count().as("n"),
                Aggregation.match(Criteria.where("n").gt(1)));
        AggregationResults<Document> results = mongoTemplate.aggregate(aggregation, SnapshotDocument.class, Document.class);
        List<Object> drop = idsToDrop(results.getMappedResults());
        if (drop.isEmpty()) {
            return 0;
        }
        mongoTemplate.remove(Query.query(Criteria.where("_id").in(drop)), SnapshotDocument.class);
        return drop.size();
    }

    /**
     * @param groups aggregate rows with {@code ids} (every {@code _id} sharing one timestamp)
     * @return every id except the first in each group
     */
    static List<Object> idsToDrop(List<Document> groups) {
        List<Object> drop = new ArrayList<>();
        if (groups == null) {
            return drop;
        }
        for (Document group : groups) {
            Object raw = group.get("ids");
            if (!(raw instanceof List<?> ids) || ids.size() < 2) {
                continue;
            }
            drop.addAll(ids.subList(1, ids.size()));
        }
        return drop;
    }

    private void ensureUniqueIndex() {
        IndexOperations ops = mongoTemplate.indexOps(SnapshotDocument.class);
        for (IndexInfo info : ops.getIndexInfo()) {
            if (isNonUniqueTimestampIndex(info)) {
                logger.info("Dropping non-unique timestamp index '{}' before creating {}", info.getName(), INDEX_NAME);
                ops.dropIndex(info.getName());
            }
        }
        ops.createIndex(new Index().on("timestamp", Sort.Direction.ASC).unique().named(INDEX_NAME));
        logger.info("Unique index {} is in place on snapshots.timestamp", INDEX_NAME);
    }

    static boolean isNonUniqueTimestampIndex(IndexInfo info) {
        if (info.isUnique() || "_id_".equals(info.getName())) {
            return false;
        }
        List<IndexField> fields = info.getIndexFields();
        return fields.size() == 1 && "timestamp".equals(fields.get(0).getKey());
    }

    private void ensureValidator() {
        Document validator = new Document("$jsonSchema", new Document("bsonType", "object")
                .append("required", List.of("timestamp"))
                .append("properties", new Document("timestamp", new Document("bsonType", "date"))));
        Document command = new Document("collMod", mongoTemplate.getCollectionName(SnapshotDocument.class))
                .append("validator", validator)
                .append("validationLevel", "moderate")
                .append("validationAction", "error");
        mongoTemplate.executeCommand(command);
        logger.info("snapshots collection validator requires timestamp to be a BSON date (validationLevel=moderate)");
    }
}
