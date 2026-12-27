package dev.nestaida.mtr4atc.common;

/** Upper inclusive distance boundary for a dynamic transponder signal value, in metres. */
public record DistanceSignalBand(double maximumDistanceMeters, int signalValue) {
    public DistanceSignalBand {
        if (!Double.isFinite(maximumDistanceMeters) || maximumDistanceMeters <= 0)
            throw new IllegalArgumentException("maximumDistanceMeters must be finite and positive");
    }
}
