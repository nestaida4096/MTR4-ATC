package dev.nestaida.mtr4atc.common;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class VehicleSignalStateStoreTest {
    @Test void preservesEverySignedIntIncludingZeroAndExtremes() {
        VehicleSignalStateStore store = new VehicleSignalStateStore(4);
        assertTrue(store.publish("overworld", 7, 1, Integer.MIN_VALUE, 10));
        assertEquals(Integer.MIN_VALUE, store.lookup("overworld", 7, 11).value());
        assertTrue(store.publish("overworld", 7, 2, 0, 12));
        assertEquals(0, store.lookup("overworld", 7, 13).value());
        assertTrue(store.publish("overworld", 7, 3, Integer.MAX_VALUE, 14));
        assertEquals(Integer.MAX_VALUE, store.lookup("overworld", 7, 15).value());
    }

    @Test void retainsLastPublishedValueAcrossArbitrarilyLongGapsAndSeparatesDimensions() {
        VehicleSignalStateStore store = new VehicleSignalStateStore(4);
        assertTrue(store.publish("overworld", 7, 5, 123, 10));
        assertFalse(store.publish("overworld", 7, 4, 456, 11));
        assertEquals(123, store.lookup("overworld", 7, 10_000_000_000_000L).value());
        assertEquals(VehicleSignalStateStore.Status.AVAILABLE,
                store.lookup("overworld", 7, 10_000_000_000_000L).status());
        assertEquals(VehicleSignalStateStore.Status.UNAVAILABLE,
                store.lookup("the_nether", 7, 12).status());
    }

    @Test void distinguishesUnavailableFromPublishedAndSupportsCleanup() {
        VehicleSignalStateStore store = new VehicleSignalStateStore(2);
        assertEquals(VehicleSignalStateStore.Status.UNAVAILABLE, store.lookup("overworld", 1, 0).status());
        assertTrue(store.publish("overworld", 1, 1, -1, 5));
        assertEquals(VehicleSignalStateStore.Status.AVAILABLE, store.lookup("overworld", 1, Long.MAX_VALUE).status());
        store.remove("overworld", 1);
        assertEquals(VehicleSignalStateStore.Status.UNAVAILABLE, store.lookup("overworld", 1, 16).status());
        assertEquals(VehicleSignalStateStore.Status.UNKNOWN, VehicleSignalStateStore.Lookup.unknown().status());
    }

    @Test void rollbackOnlyRemovesTheMatchingPublicationAndPreservesNewerValues() {
        VehicleSignalStateStore store = new VehicleSignalStateStore(8);
        assertTrue(store.publish("overworld", 7L, 10L, 100, 1L));
        assertTrue(store.publish("overworld", 7L, 11L, 200, 2L));
        assertFalse(store.removeIfSequence("overworld", 7L, 10L));
        assertEquals(200, store.lookup("overworld", 7L, 3L).value());
        assertTrue(store.removeIfSequence("overworld", 7L, 11L));
        assertEquals(VehicleSignalStateStore.Status.UNAVAILABLE, store.lookup("overworld", 7L, 4L).status());
    }

    @Test void enforcesCapacity() {
        VehicleSignalStateStore store = new VehicleSignalStateStore(1);
        assertTrue(store.publish("overworld", 1, 1, 1, 1));
        assertFalse(store.publish("overworld", 2, 1, 2, 1));
    }
}
