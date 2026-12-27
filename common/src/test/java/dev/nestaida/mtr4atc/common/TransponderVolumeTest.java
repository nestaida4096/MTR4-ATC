package dev.nestaida.mtr4atc.common;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class TransponderVolumeTest {
    @Test
    void betweenNodeAnchorUsesItsOwnSmallDetectionVolume() {
        // Simulates a selected point at x=10.63 between two MTR rail nodes.
        TransponderVolume volume = new TransponderVolume(
                "minecraft:overworld", "tp-between-nodes",
                10.41, 64.55, 20.41,
                10.85, 65.95, 20.85,
                new SignalValue(42)
        );

        assertTrue(volume.contains(new Vec3(10.63, 65.1, 20.63)));
        assertTrue(volume.intersects(
                new Vec3(10.2, 65.1, 20.63),
                new Vec3(11.0, 65.1, 20.63)));
        assertFalse(volume.contains(new Vec3(10.1, 65.1, 20.63)));
        assertFalse(volume.intersects(
                new Vec3(10.2, 66.2, 20.63),
                new Vec3(11.0, 66.2, 20.63)));
    }
}
