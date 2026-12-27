package dev.nestaida.mtr4atc.common;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class VehicleSnapshotEventGateTest {
    private VehicleSnapshot snapshot(long capturedAt) {
        return new VehicleSnapshot("minecraft:overworld", 5, true, false, true,
                0, 0, 0, List.of(), capturedAt);
    }

    @Test
    void acceptsFreshEventsOnlyInStrictTimestampOrder() {
        VehicleSnapshotEventGate gate = new VehicleSnapshotEventGate(100);
        assertTrue(gate.accept(snapshot(20), 30));
        assertFalse(gate.accept(snapshot(10), 30), "delayed older event must be ignored");
        assertFalse(gate.accept(snapshot(20), 30), "duplicate event must be ignored");
        assertTrue(gate.accept(snapshot(21), 30));
    }

    @Test
    void staleEventCannotBeUsedToClearOccupancyAndLaterFreshEventCanRecover() {
        VehicleSnapshotEventGate gate = new VehicleSnapshotEventGate(100);
        assertFalse(gate.accept(snapshot(10), 111));
        assertTrue(gate.accept(snapshot(112), 120));
        assertEquals(1, gate.trackedCount());
        gate.clear();
        assertEquals(0, gate.trackedCount());
    }

    @Test
    void rejectsInvalidTtl() {
        assertThrows(IllegalArgumentException.class, () -> new VehicleSnapshotEventGate(0));
    }
}
