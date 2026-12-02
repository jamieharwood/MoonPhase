package org.iHarwood;

import org.bson.Document;
import org.junit.jupiter.api.Test;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.aggregation.Aggregation;
import org.springframework.data.mongodb.core.aggregation.AggregationResults;
import org.springframework.data.mongodb.core.index.Index;
import org.springframework.data.mongodb.core.index.IndexInfo;
import org.springframework.data.mongodb.core.index.IndexOperations;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class SnapshotIndexMaintenanceTest {

    @Test
    void idsToDropKeepsTheFirstIdInEachGroup() {
        Document pair = new Document("ids", List.of("keep", "drop-a", "drop-b"));
        Document single = new Document("ids", List.of("only"));
        Document missing = new Document();
        assertEquals(List.of("drop-a", "drop-b"), SnapshotIndexMaintenance.idsToDrop(List.of(pair, single, missing)));
        assertTrue(SnapshotIndexMaintenance.idsToDrop(null).isEmpty());
    }

    @Test
    void startupFailureDoesNotEscape() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        when(mongo.collectionExists(SnapshotDocument.class)).thenThrow(new IllegalStateException("mongo down"));
        assertDoesNotThrow(() -> new SnapshotIndexMaintenance(mongo));
    }

    @Test
    void duplicatesAreRemovedAndAUniqueIndexIsEnsured() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        when(mongo.collectionExists(SnapshotDocument.class)).thenReturn(true);
        Document group = new Document("ids", List.of("keep", "drop"));
        when(mongo.aggregate(any(Aggregation.class), eq(SnapshotDocument.class), eq(Document.class)))
                .thenReturn(new AggregationResults<>(List.of(group), new Document()));
        IndexOperations ops = mock(IndexOperations.class);
        when(mongo.indexOps(SnapshotDocument.class)).thenReturn(ops);
        when(ops.getIndexInfo()).thenReturn(List.of());
        when(mongo.getCollectionName(SnapshotDocument.class)).thenReturn("snapshots");
        when(mongo.executeCommand(any(Document.class))).thenReturn(new Document("ok", 1));

        assertDoesNotThrow(() -> new SnapshotIndexMaintenance(mongo));

        verify(mongo).remove(any(), eq(SnapshotDocument.class));
        verify(ops).createIndex(argThat(index -> {
            Document options = index.getIndexOptions();
            return Boolean.TRUE.equals(options.get("unique"))
                    && SnapshotIndexMaintenance.INDEX_NAME.equals(options.get("name"))
                    && index.getIndexKeys().get("timestamp") != null;
        }));
    }

    @Test
    void indexOptionsConflictIsLoggedAndSwallowed() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        when(mongo.collectionExists(SnapshotDocument.class)).thenReturn(true);
        when(mongo.aggregate(any(Aggregation.class), eq(SnapshotDocument.class), eq(Document.class)))
                .thenReturn(new AggregationResults<>(List.of(), new Document()));
        IndexOperations ops = mock(IndexOperations.class);
        when(mongo.indexOps(SnapshotDocument.class)).thenReturn(ops);
        when(ops.getIndexInfo()).thenReturn(List.of());
        when(ops.createIndex(any(Index.class))).thenThrow(new IllegalStateException("duplicate key"));
        assertDoesNotThrow(() -> new SnapshotIndexMaintenance(mongo));
    }

    @Test
    void indexInfoHelperIgnoresTheIdIndex() {
        assertFalse(SnapshotIndexMaintenance.isNonUniqueTimestampIndex(indexNamed("_id_", false)));
    }

    private static IndexInfo indexNamed(String name, boolean unique) {
        return new IndexInfo(List.of(), name, unique, false, "");
    }
}
