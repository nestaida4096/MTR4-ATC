package dev.nestaida.mtr4atc.common;

import java.util.List;

/** Immutable vehicle state copied from TSC; contains no Minecraft or mutable TSC objects. */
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
        if (dimension == null || dimension.isBlank()) {
            throw new IllegalArgumentException("dimension must not be blank");
        }
        carVehicleIds = List.copyOf(carVehicleIds);
    }

    public String key() {
        return dimension + "#" + consistId;
    }
}
