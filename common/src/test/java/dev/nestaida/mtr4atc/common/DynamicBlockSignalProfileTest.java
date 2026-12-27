package dev.nestaida.mtr4atc.common;

import org.junit.jupiter.api.Test;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

class DynamicBlockSignalProfileTest {
    @Test
    void mapsOccupiedBlockCountToSignedSignalValues() {
        var profile = new DynamicBlockSignalProfile(List.of(
                new DynamicBlockSignalBand(1, 10), new DynamicBlockSignalBand(2, 20),
                new DynamicBlockSignalBand(3, 30)), 40, -1);
        assertEquals(10, profile.select(0));
        assertEquals(10, profile.select(1));
        assertEquals(20, profile.select(2));
        assertEquals(30, profile.select(3));
        assertEquals(40, profile.select(Integer.MAX_VALUE));
        assertEquals(-1, profile.select(-1));
    }

    @Test
    void sortsBandsAndRejectsDuplicateLimits() {
        var profile = new DynamicBlockSignalProfile(List.of(
                new DynamicBlockSignalBand(3, 30), new DynamicBlockSignalBand(1, 10),
                new DynamicBlockSignalBand(2, 20)), 0, -1);
        assertEquals(1, profile.bands().get(0).maximumBlockCount());
        assertThrows(IllegalArgumentException.class, () -> new DynamicBlockSignalProfile(List.of(
                new DynamicBlockSignalBand(2, 1), new DynamicBlockSignalBand(2, 2)), 0, -1));
        assertThrows(IllegalArgumentException.class, () -> new DynamicBlockSignalBand(0, 1));
    }

    @Test
    void crossingUsesBlockCountObservationAndFailsClosedWhenUnknown() {
        var tracker = new TransponderCrossingTracker();
        var profile = new DynamicBlockSignalProfile(List.of(
                new DynamicBlockSignalBand(1, 1), new DynamicBlockSignalBand(2, 2),
                new DynamicBlockSignalBand(3, 3)), 4, -1);
        var terminal = new TransponderVolume("minecraft/overworld", "block-profile",
                10, 0, 0, 11, 2, 2, new SignalValue(0), 0, 0, 0,
                false, TransponderMode.DYNAMIC_BLOCKS, null, profile);
        tracker.update(snapshot(91, 9, 1), List.of(terminal));
        assertEquals(3, tracker.update(snapshot(91, 12, 3), List.of(terminal)).get(0).output().value());

        var unknownTracker = new TransponderCrossingTracker();
        unknownTracker.update(snapshot(92, 9, 1), List.of(terminal));
        assertEquals(-1, unknownTracker.update(snapshot(92, 12, -1), List.of(terminal)).get(0).output().value());
    }

    private static VehicleSnapshot snapshot(long id, double x, int blockCount) {
        return new VehicleSnapshot("minecraft/overworld", id, true, false, true,
                x, 1, 1, List.of("mtr:shared-car"), System.nanoTime(), List.of(), Double.NaN, blockCount);
    }
}
