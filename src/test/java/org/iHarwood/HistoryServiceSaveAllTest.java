package org.iHarwood;

import org.bson.Document;
import org.junit.jupiter.api.Test;
import org.springframework.data.mongodb.core.BulkOperations;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.convert.MongoConverter;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;

import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class HistoryServiceSaveAllTest {

    @Test
    void repeatedTimestampsUpsertOnceAndDoNotInsert() {
        SnapshotRepository repository = mock(SnapshotRepository.class);
        MongoTemplate mongo = mock(MongoTemplate.class);
        MongoConverter converter = mock(MongoConverter.class);
        BulkOperations bulk = mock(BulkOperations.class);
        when(mongo.getConverter()).thenReturn(converter);
        when(mongo.bulkOps(BulkOperations.BulkMode.UNORDERED, SnapshotDocument.class)).thenReturn(bulk);
        when(bulk.upsert(any(Query.class), any(Update.class))).thenReturn(bulk);
        doAnswer(invocation -> {
            SnapshotDocument source = invocation.getArgument(0);
            Document target = invocation.getArgument(1);
            target.put("_id", "generated");
            target.put("timestamp", source.getTimestamp());
            target.put("daylightHours", source.getDaylightHours());
            return null;
        }).when(converter).write(any(), any());

        Instant noon = Instant.parse("2024-06-01T12:00:00Z");
        SnapshotDocument first = SnapshotDocument.from(
                AstronomicalSnapshot.builder().daylightHours(8).lastUpdated("x").build(), noon);
        SnapshotDocument replacement = SnapshotDocument.from(
                AstronomicalSnapshot.builder().daylightHours(9).lastUpdated("x").build(), noon);
        SnapshotDocument nextDay = SnapshotDocument.from(
                AstronomicalSnapshot.builder().daylightHours(10).lastUpdated("x").build(),
                noon.plusSeconds(86_400));

        HistoryService service = new HistoryService(repository, 0, mongo);
        assertEquals(2, service.saveAll(List.of(first, replacement, nextDay)));

        verify(repository, never()).saveAll(any());
        verify(bulk, times(2)).upsert(any(Query.class), argThat(update -> {
            Document set = (Document) update.getUpdateObject().get("$set");
            return set != null && !set.containsKey("_id") && set.get("timestamp") instanceof Instant;
        }));
        verify(bulk).execute();
    }

    @Test
    void emptyBatchDoesNotTouchMongo() {
        SnapshotRepository repository = mock(SnapshotRepository.class);
        HistoryService service = new HistoryService(repository, 0, mock(MongoTemplate.class));
        assertEquals(0, service.saveAll(List.of()));
        assertEquals(0, service.saveAll(null));
        verifyNoInteractions(repository);
    }
}
