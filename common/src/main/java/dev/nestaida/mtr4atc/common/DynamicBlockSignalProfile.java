package dev.nestaida.mtr4atc.common;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** Immutable MTR signal-block-count to signal-value mapping. */
public record DynamicBlockSignalProfile(List<DynamicBlockSignalBand> bands, int clearValue, int unknownValue) {
    public DynamicBlockSignalProfile {
        if (bands == null || bands.isEmpty() || bands.size() > 32)
            throw new IllegalArgumentException("A block profile requires 1..32 bands");
        if (bands.stream().anyMatch(java.util.Objects::isNull))
            throw new IllegalArgumentException("Block bands must not contain null");
        List<DynamicBlockSignalBand> sorted = new ArrayList<>(bands);
        sorted.sort(Comparator.comparingInt(DynamicBlockSignalBand::maximumBlockCount));
        int previous = 0;
        for (DynamicBlockSignalBand band : sorted) {
            if (band.maximumBlockCount() <= previous)
                throw new IllegalArgumentException("Block count limits must be strictly increasing");
            previous = band.maximumBlockCount();
        }
        bands = List.copyOf(sorted);
    }

    public int maximumBlockCount() {
        return bands.get(bands.size() - 1).maximumBlockCount();
    }

    /** -1 is unknown; Integer.MAX_VALUE means a complete horizon was inspected and clear. */
    public int select(int nearestOccupiedBlockCount) {
        if (nearestOccupiedBlockCount < 0) return unknownValue;
        if (nearestOccupiedBlockCount == Integer.MAX_VALUE) return clearValue;
        for (DynamicBlockSignalBand band : bands) {
            if (nearestOccupiedBlockCount <= band.maximumBlockCount()) return band.signalValue();
        }
        return clearValue;
    }
}
