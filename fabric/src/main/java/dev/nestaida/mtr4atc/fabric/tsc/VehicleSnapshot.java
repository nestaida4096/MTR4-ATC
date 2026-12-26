package dev.nestaida.mtr4atc.fabric.tsc;

import java.util.List;

/** Immutable data copied from TSC; contains no Minecraft or mutable TSC objects. */
public record VehicleSnapshot(
        String dimension,
        long consistId,
        boolean onRoute,
        boolean reversed,
        boolean moving,
        double headX,
        double headY,
        double headZ,
        List<String> carVehicleIds,
        long capturedAtNanos
) {
    public VehicleSnapshot {
        carVehicleIds = List.copyOf(carVehicleIds);
    }
}
