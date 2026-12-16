package org.iHarwood.devices;

import org.bson.Document;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MongoDeviceStoreTest {

    @Test
    void theSessionIndexIsUniqueOnOwnerPlusCardAndIgnoresEmptyCards() {
        Document keys = MongoDeviceStore.sessionCardKeys();
        Document filter = MongoDeviceStore.sessionCardFilter();
        assertEquals(1, keys.get("ownerId"));
        assertEquals(1, keys.get("card"));
        assertEquals("string", filter.get("card", Document.class).getString("$type"));
        assertEquals("online", filter.getString("state"));
        assertTrue(filter.get("card", Document.class).containsKey("$type"));
    }
}
