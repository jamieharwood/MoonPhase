package org.iHarwood.security;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.mongodb.core.MongoTemplate;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** The admin key is only ever kept as a salted hash, in MongoDB when there is one. */
class AdminKeyStoreTest {

    private static final String KEY = "00000000-test-key-not-real-000000000000";

    /** An AdminKeyStore whose "MongoDB" is a field. */
    static class FakeMongoStore extends AdminKeyStore {
        AdminKeyHash stored;
        int saves;
        boolean broken;

        FakeMongoStore(String seed) {
            super(seed, provider(mock(MongoTemplate.class)));
        }

        @Override
        AdminKeyHash load() {
            if (broken) throw new IllegalStateException("down");
            return stored;
        }

        @Override
        void save(AdminKeyHash hash) {
            if (broken) throw new IllegalStateException("down");
            stored = hash;
            saves++;
        }
    }

    @SuppressWarnings("unchecked")
    static ObjectProvider<MongoTemplate> provider(MongoTemplate template) {
        ObjectProvider<MongoTemplate> p = mock(ObjectProvider.class);
        when(p.getIfAvailable()).thenReturn(template);
        when(p.getObject()).thenReturn(template);
        return p;
    }

    @Test
    void hashesMatchOnlyTheirKeyAndDoNotContainIt() {
        AdminKeyHash hash = AdminKeyHash.of(KEY);
        assertTrue(hash.matches(KEY));
        assertFalse(hash.matches(KEY.toUpperCase()));
        assertFalse(hash.matches(""));
        assertFalse(hash.matches(null));
        assertFalse(hash.encoded().contains(KEY));
        assertFalse(hash.toString().contains(KEY));
        assertEquals(AdminKeyHash.ITERATIONS, hash.iterations());
        // Salted: the same key hashes differently each time, and both still match.
        AdminKeyHash again = AdminKeyHash.of(KEY);
        assertNotEquals(hash.encoded(), again.encoded());
        assertTrue(AdminKeyHash.decode(again.encoded()).matches(KEY));
    }

    @Test
    void theEnvironmentKeySeedsMongoOnce() {
        FakeMongoStore store = new FakeMongoStore(KEY);
        store.seedFromEnvironment();
        assertEquals(1, store.saves);
        assertTrue(store.matches(KEY));
        assertFalse(store.matches("something-else"));
        AdminKeyHash first = store.stored;
        store.seedFromEnvironment();                  // a restart with the same key: left alone
        assertEquals(1, store.saves);
        assertSame(first, store.stored);
    }

    @Test
    void aKeyStoredInMongoWorksWithoutTheEnvironment() {
        FakeMongoStore store = new FakeMongoStore("");
        store.stored = AdminKeyHash.of(KEY);
        store.seedFromEnvironment();
        assertEquals(0, store.saves);
        assertTrue(store.isConfigured());
        assertTrue(store.matches(KEY));
    }

    @Test
    void noKeyAnywhereMeansLocked() {
        FakeMongoStore store = new FakeMongoStore("");
        store.seedFromEnvironment();
        assertFalse(store.isConfigured());
        assertFalse(store.matches(KEY));
    }

    @Test
    void ifMongoIsDownTheEnvironmentKeyStillWorks() {
        FakeMongoStore store = new FakeMongoStore(KEY);
        store.broken = true;
        store.seedFromEnvironment();
        assertTrue(store.matches(KEY));
    }

    @Test
    void theFingerprintMatchesSha256sumAndHidesTheKey() {
        // printf %s 'local-test-key' | sha256sum | cut -c1-8
        assertEquals("ed80667e", AdminKeyStore.fingerprint("local-test-key"));
        assertEquals(8, AdminKeyStore.fingerprint(KEY).length());
        assertFalse(KEY.contains(AdminKeyStore.fingerprint(KEY)));
    }
}
