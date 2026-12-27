package dev.nestaida.mtr4atc.common;

import java.util.List;

/** Immutable vehicle state copied from TSC; contains no mutable TSC objects. */
public record VehicleSnapshot(String dimension, long consistId, boolean onRoute, boolean reversed, boolean moving,
        double headX, double headY, double headZ, List<String> carVehicleIds, long capturedAtNanos,
        List<Vec3> footprintPoints, double nearestObstacleDistanceMeters) {
    public VehicleSnapshot {
        if (dimension == null || dimension.isBlank()) throw new IllegalArgumentException("dimension must not be blank");
        carVehicleIds = List.copyOf(carVehicleIds);
        footprintPoints = List.copyOf(footprintPoints);
    }

    /** Compatibility constructor for snapshots without an MTR occupancy observation. */
    public VehicleSnapshot(String dimension, long consistId, boolean onRoute, boolean reversed, boolean moving,
            double headX, double headY, double headZ, List<String> carVehicleIds,
            long capturedAtNanos, List<Vec3> footprintPoints) {
        this(dimension, consistId, onRoute, reversed, moving, headX, headY, headZ,
                carVehicleIds, capturedAtNanos, footprintPoints, Double.NaN);
    }

    public VehicleSnapshot(String dimension, long consistId, boolean onRoute, boolean reversed, boolean moving,
            double headX, double headY, double headZ, List<String> carVehicleIds, long capturedAtNanos) {
        this(dimension, consistId, onRoute, reversed, moving, headX, headY, headZ,
                carVehicleIds, capturedAtNanos, List.of(), Double.NaN);
    }

    public String key() { return dimension + "#" + consistId; }
}
