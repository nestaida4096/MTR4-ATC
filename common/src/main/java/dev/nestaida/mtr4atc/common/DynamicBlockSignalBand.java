package dev.nestaida.mtr4atc.common;

/** Inclusive upper signal-block count mapped to a signed 32-bit output. */
public record DynamicBlockSignalBand(int maximumBlockCount, int signalValue) {
    public DynamicBlockSignalBand {
        if (maximumBlockCount < 1 || maximumBlockCount > 256)
            throw new IllegalArgumentException("maximumBlockCount must be in 1..256");
    }
}
