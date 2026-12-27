package dev.nestaida.mtr4atc.common;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Immutable distance-to-signal mapping for dynamic terminals.
 * The adapter must provide an authoritative MTR-derived nearest-obstacle distance.
 */
public record DynamicSignalProfile(List<DistanceSignalBand> bands, int clearValue, int unknownValue) {
    public DynamicSignalProfile {
        if (bands == null || bands.isEmpty() || bands.size() > 32)
            throw new IllegalArgumentException("A dynamic profile requires 1..32 distance bands");
        List<DistanceSignalBand> sorted = new ArrayList<>(bands);
        sorted.sort(Comparator.comparingDouble(DistanceSignalBand::maximumDistanceMeters));
        double previous = 0;
        for (DistanceSignalBand band : sorted) {
            if (band == null || band.maximumDistanceMeters() <= previous)
                throw new IllegalArgumentException("Distance band limits must be non-null and strictly increasing");
            previous = band.maximumDistanceMeters();
        }
        bands = List.copyOf(sorted);
    }

    /**
     * Selects a value from an authoritative observation.
     * NaN, negative and non-finite values other than positive infinity fail closed.
     * Positive infinity explicitly means the MTR adapter proved no obstacle within its search horizon.
     */
    public int select(double nearestObstacleDistanceMeters) {
        if (Double.isNaN(nearestObstacleDistanceMeters) || nearestObstacleDistanceMeters < 0
                || nearestObstacleDistanceMeters == Double.NEGATIVE_INFINITY) {
            return unknownValue;
        }
        if (nearestObstacleDistanceMeters == Double.POSITIVE_INFINITY) return clearValue;
        for (DistanceSignalBand band : bands) {
            if (nearestObstacleDistanceMeters <= band.maximumDistanceMeters()) return band.signalValue();
        }
        return clearValue;
    }

    /** Used when the MTR adapter cannot prove that the observation is current and authoritative. */
    public int unknownValue() { return unknownValue; }
}
