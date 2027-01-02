package dev.nestaida.mtr4atc.common;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class TransponderCrossingTrackerTest {
    private static final TransponderVolume TARGET = new TransponderVolume(
            "minecraft:overworld", "tp-A",
            10, 0, 0, 11, 2, 2, new SignalValue(-123)
    );

    private VehicleSnapshot vehicle(long id, double x, double y, double z, boolean onRoute, long time) {
        return new VehicleSnapshot("minecraft:overworld", id, onRoute, false, true,
                x, y, z, List.of("mtr:shared-car"), time);
    }

    @Test
    void detectsFastSweepAcrossVolumeBetweenSamples() {
        var tracker = new TransponderCrossingTracker();
        assertTrue(tracker.update(vehicle(1, 9, 1, 1, true, 1), List.of(TARGET)).isEmpty());

        var events = tracker.update(vehicle(1, 12, 1, 1, true, 2), List.of(TARGET));
        assertEquals(1, events.size());
        assertEquals(-123, events.get(0).output().value());
        assertEquals(3, events.get(0).deltaX());
    }

    @Test
    void emitsOnlyOneEventWhileVehicleRemainsInside() {
        var tracker = new TransponderCrossingTracker();
        tracker.update(vehicle(1, 9, 1, 1, true, 1), List.of(TARGET));

        assertEquals(1, tracker.update(vehicle(1, 10.2, 1, 1, true, 2), List.of(TARGET)).size());
        assertTrue(tracker.update(vehicle(1, 10.5, 1, 1, true, 3), List.of(TARGET)).isEmpty());
        assertTrue(tracker.update(vehicle(1, 10.8, 1, 1, true, 4), List.of(TARGET)).isEmpty());
    }

    @Test
    void canTriggerAgainAfterLeavingAndReentering() {
        var tracker = new TransponderCrossingTracker();
        tracker.update(vehicle(1, 9, 1, 1, true, 1), List.of(TARGET));
        assertEquals(1, tracker.update(vehicle(1, 10.5, 1, 1, true, 2), List.of(TARGET)).size());
        assertTrue(tracker.update(vehicle(1, 12, 1, 1, true, 3), List.of(TARGET)).isEmpty());
        assertEquals(1, tracker.update(vehicle(1, 10.5, 1, 1, true, 4), List.of(TARGET)).size());
    }

    @Test
    void runtimeConsistIdsSeparateVehiclesSharingSameResourceCarId() {
        var tracker = new TransponderCrossingTracker();
        tracker.update(vehicle(100, 9, 1, 1, true, 1), List.of(TARGET));
        tracker.update(vehicle(200, 9, 1, 1, true, 1), List.of(TARGET));

        assertEquals(1, tracker.update(vehicle(100, 12, 1, 1, true, 2), List.of(TARGET)).size());
        assertEquals(1, tracker.update(vehicle(200, 12, 1, 1, true, 2), List.of(TARGET)).size());
    }

    @Test
    void reverseDirectionIsReportedBySignedMotionDelta() {
        var tracker = new TransponderCrossingTracker();
        tracker.update(vehicle(1, 12, 1, 1, true, 1), List.of(TARGET));

        var events = tracker.update(vehicle(1, 9, 1, 1, true, 2), List.of(TARGET));
        assertEquals(1, events.size());
        assertEquals(-3, events.get(0).deltaX());
    }

    @Test
    void detectsCrossingWithMtrSimulatorDimensionFormat() {
        var tracker = new TransponderCrossingTracker();
        var mtrVolume = new TransponderVolume("minecraft/overworld", "tp-MTR",
                10, 0, 0, 11, 2, 2, new SignalValue(25));
        var first = new VehicleSnapshot("minecraft/overworld", 77, true, false, true,
                9, 1, 1, List.of("mtr:shared-car"), 1);
        var second = new VehicleSnapshot("minecraft/overworld", 77, true, false, true,
                12, 1, 1, List.of("mtr:shared-car"), 2);
        assertTrue(tracker.update(first, List.of(mtrVolume)).isEmpty());
        var events = tracker.update(second, List.of(mtrVolume));
        assertEquals(1, events.size());
        assertEquals(25, events.get(0).output().value());
    }

    @Test
    void dimensionMismatchDoesNotTrigger() {
        var tracker = new TransponderCrossingTracker();
        tracker.update(vehicle(1, 9, 1, 1, true, 1), List.of(TARGET));
        var nether = new TransponderVolume("minecraft:the_nether", "tp-A",
                10, 0, 0, 11, 2, 2, new SignalValue(1));
        assertTrue(tracker.update(vehicle(1, 12, 1, 1, true, 2), List.of(nether)).isEmpty());
    }

    @Test
    void offRouteSnapshotClearsVehicleHistory() {
        var tracker = new TransponderCrossingTracker();
        tracker.update(vehicle(1, 9, 1, 1, true, 1), List.of(TARGET));
        tracker.update(vehicle(1, 12, 1, 1, false, 2), List.of(TARGET));

        assertEquals(0, tracker.trackedVehicleCount());
        assertTrue(tracker.update(vehicle(1, 12, 1, 1, true, 3), List.of(TARGET)).isEmpty());
    }

    @Test
    void doesNotInferCrossingAcrossUnloadedTransponderGap() {
        var tracker = new TransponderCrossingTracker();
        tracker.update(vehicle(1, 9, 1, 1, true, 1), List.of(TARGET));
        tracker.update(vehicle(1, 9.5, 1, 1, true, 2), List.of());
        assertTrue(tracker.update(vehicle(1, 10.5, 1, 1, true, 3), List.of(TARGET)).isEmpty());
        assertTrue(tracker.update(vehicle(1, 9, 1, 1, true, 4), List.of(TARGET)).isEmpty());
        assertEquals(1, tracker.update(vehicle(1, 12, 1, 1, true, 5), List.of(TARGET)).size());
    }

    @Test
    void expiresTrackerStateForDespawnedOrDimensionChangedConsists() {
        var tracker = new TransponderCrossingTracker();
        tracker.update(vehicle(1, 9, 1, 1, true, 100), List.of(TARGET));

        assertEquals(0, tracker.expireStale(200, 100));
        assertEquals(1, tracker.expireStale(201, 100));
        assertEquals(0, tracker.trackedVehicleCount());
        assertThrows(IllegalArgumentException.class, () -> tracker.expireStale(300, 0));
    }


    @Test
    void directionalVirtualTransponderAcceptsOnlyEntryDirection() {
        var forwardTracker = new TransponderCrossingTracker();
        var directional = new TransponderVolume("minecraft:overworld", "virtual-entry",
                10, 0, 0, 11, 2, 2, new SignalValue(0), 1, 0, 0, true);
        forwardTracker.update(vehicle(10, 9, 1, 1, true, 1), List.of(directional));
        assertEquals(1, forwardTracker.update(vehicle(10, 12, 1, 1, true, 2), List.of(directional)).size());

        var reverseTracker = new TransponderCrossingTracker();
        reverseTracker.update(vehicle(11, 12, 1, 1, true, 1), List.of(directional));
        assertTrue(reverseTracker.update(vehicle(11, 9, 1, 1, true, 2), List.of(directional)).isEmpty());
    }

    @Test
    void dynamicTerminalSelectsValueFromAuthoritativeMtrDistance() {
        var tracker = new TransponderCrossingTracker();
        var profile = new DynamicSignalProfile(List.of(
                new DistanceSignalBand(50, 7), new DistanceSignalBand(100, 8)), 9, -1);
        var dynamic = new TransponderVolume("minecraft:overworld", "dynamic-A",
                10, 0, 0, 11, 2, 2, new SignalValue(0), 0, 0, 0,
                false, TransponderMode.DYNAMIC, profile);
        tracker.update(vehicle(5, 9, 1, 1, true, 1), List.of(dynamic));
        var passing = new VehicleSnapshot("minecraft:overworld", 5, true, false, true,
                12, 1, 1, List.of("mtr:shared-car"), 2, List.of(), 42);
        var events = tracker.update(passing, List.of(dynamic));
        assertEquals(1, events.size());
        assertEquals(7, events.get(0).output().value());
    }

    @Test
    void dynamicTerminalFailsClosedWhenMtrObservationIsUnavailable() {
        var tracker = new TransponderCrossingTracker();
        var profile = new DynamicSignalProfile(List.of(new DistanceSignalBand(50, 7)), 9, -1);
        var dynamic = new TransponderVolume("minecraft:overworld", "dynamic-B",
                10, 0, 0, 11, 2, 2, new SignalValue(0), 0, 0, 0,
                false, TransponderMode.DYNAMIC, profile);
        tracker.update(vehicle(6, 9, 1, 1, true, 1), List.of(dynamic));
        var events = tracker.update(vehicle(6, 12, 1, 1, true, 2), List.of(dynamic));
        assertEquals(1, events.size());
        assertEquals(-1, events.get(0).output().value());
    }


    @Test
    void railCircuitPublishesContinuouslyWhileVehicleFootprintOccupiesIt() {
        var tracker = new TransponderCrossingTracker();
        var circuit = new TransponderVolume("minecraft/overworld", "circuit-A",
                10, 0, 0, 11, 2, 2, new SignalValue(42), 0, 0, 0,
                false, TransponderMode.STATIC, null, null, true);
        var first = new VehicleSnapshot("minecraft/overworld", 99, true, false, true,
                8, 1, 1, List.of("mtr:shared-car"), 1,
                List.of(new Vec3(10.5, 1, 1)), Double.NaN, -1);
        var second = new VehicleSnapshot("minecraft/overworld", 99, true, false, true,
                8.5, 1, 1, List.of("mtr:shared-car"), 2,
                List.of(new Vec3(10.5, 1, 1)), Double.NaN, -1);
        var third = new VehicleSnapshot("minecraft/overworld", 99, true, false, true,
                11.5, 1, 1, List.of("mtr:shared-car"), 3,
                List.of(new Vec3(11.5, 1, 1)), Double.NaN, -1);

        assertEquals(42, tracker.update(first, List.of(circuit)).get(0).output().value());
        assertEquals(42, tracker.update(second, List.of(circuit)).get(0).output().value());
        assertTrue(tracker.update(third, List.of(circuit)).isEmpty());
    }

    @Test
    void rejectsInvalidVolumeBounds() {
        assertThrows(IllegalArgumentException.class, () -> new TransponderVolume(
                "minecraft:overworld", "bad", 1, 1, 1, 1, 2, 2, new SignalValue(1)));
    }
}
