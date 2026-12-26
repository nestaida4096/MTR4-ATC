package dev.nestaida.mtr4atc.fabric.tsc;

import dev.nestaida.mtr4atc.common.VehicleSnapshot;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class VehicleSnapshotTest {

    @Test
    void carIdsAreDefensivelyCopied() {
        List<String> source = new ArrayList<>(List.of("train:front", "train:rear"));
        VehicleSnapshot snapshot = new VehicleSnapshot(
                "minecraft:overworld", 42L, true, false, true,
                1.0, 2.0, 3.0, source, 100L
        );

        source.add("train:unexpected");

        assertEquals(List.of("train:front", "train:rear"), snapshot.carVehicleIds());
        assertThrows(UnsupportedOperationException.class,
                () -> snapshot.carVehicleIds().add("train:mutation"));
    }

    @Test
    void routeExitSnapshotCanCarryNoPosition() {
        VehicleSnapshot snapshot = new VehicleSnapshot(
                "minecraft:overworld", 42L, false, false, false,
                0.0, 0.0, 0.0, List.of(), 200L
        );

        assertEquals(false, snapshot.onRoute());
        assertEquals(List.of(), snapshot.carVehicleIds());
    }
}
