package dev.nestaida.mtr4atc.common;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class VehicleSnapshotHandoffTest {
    private static final long TTL = 100;

    private VehicleSnapshot snapshot(long id, boolean onRoute, long capturedAt) {
        return new VehicleSnapshot("minecraft:overworld", id, onRoute, false, true,
                1, 2, 3, List.of("mtr:car"), capturedAt);
    }

    @Test
    void drainsInFifoOrderAndPublishesLatestState() {
        var handoff = new VehicleSnapshotHandoff(8, TTL);
        handoff.offer(snapshot(7, true, 10));
        handoff.offer(snapshot(7, true, 20));

        assertEquals(2, handoff.drain(20));
        assertEquals(20, handoff.latest("minecraft:overworld", 7).capturedAtNanos());
    }

    @Test
    void delayedOlderSnapshotCannotOverwriteNewerState() {
        var handoff = new VehicleSnapshotHandoff(8, TTL);
        handoff.offer(snapshot(7, true, 30));
        handoff.offer(snapshot(7, true, 20));

        handoff.drain(30);
        assertEquals(30, handoff.latest("minecraft:overworld", 7).capturedAtNanos());
    }

    @Test
    void delayedRouteExitCannotRemoveNewerOnRouteState() {
        var handoff = new VehicleSnapshotHandoff(8, TTL);
        handoff.offer(snapshot(7, false, 20));
        handoff.offer(snapshot(7, true, 30));

        handoff.drain(30);
        assertNotNull(handoff.latest("minecraft:overworld", 7));
        assertEquals(30, handoff.latest("minecraft:overworld", 7).capturedAtNanos());
    }

    @Test
    void routeExitRemovesOlderCachedSnapshot() {
        var handoff = new VehicleSnapshotHandoff(8, TTL);
        handoff.offer(snapshot(7, true, 10));
        handoff.drain(10);
        handoff.offer(snapshot(7, false, 20));

        handoff.drain(20);
        assertNull(handoff.latest("minecraft:overworld", 7));
        assertEquals(0, handoff.trackedCount());
    }

    @Test
    void expiresSnapshotsPastTtlButKeepsBoundary() {
        var handoff = new VehicleSnapshotHandoff(8, TTL);
        handoff.offer(snapshot(1, true, 100));
        handoff.offer(snapshot(2, true, 100));
        handoff.drain(200);

        assertNotNull(handoff.latest("minecraft:overworld", 1));
        assertEquals(1, handoff.drain(201));
        assertNull(handoff.latest("minecraft:overworld", 1));
    }

    @Test
    void queueOverflowIsNonBlockingAndCounted() {
        var handoff = new VehicleSnapshotHandoff(1, TTL);
        assertTrue(handoff.offer(snapshot(1, true, 1)));
        assertFalse(handoff.offer(snapshot(2, true, 2)));

        assertEquals(1, handoff.pendingCount());
        assertEquals(1, handoff.droppedCount());
        handoff.drain(1);
        assertNotNull(handoff.latest("minecraft:overworld", 1));
        assertNull(handoff.latest("minecraft:overworld", 2));
    }

    @Test
    void clearRemovesPendingAndPublishedStateWithoutResettingDropMetric() {
        var handoff = new VehicleSnapshotHandoff(1, TTL);
        handoff.offer(snapshot(1, true, 1));
        handoff.offer(snapshot(2, true, 2));
        handoff.drain(1);
        handoff.clear();

        assertEquals(0, handoff.pendingCount());
        assertEquals(0, handoff.trackedCount());
        assertEquals(1, handoff.droppedCount());
    }

    @Test
    void rejectsInvalidCapacityAndTtl() {
        assertThrows(IllegalArgumentException.class, () -> new VehicleSnapshotHandoff(0, TTL));
        assertThrows(IllegalArgumentException.class, () -> new VehicleSnapshotHandoff(1, 0));
    }
}
