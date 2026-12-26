package dev.nestaida.mtr4atc.common;

import java.util.Objects;

/** A ground-side signal output. The integer's meaning is intentionally opaque here. */
public record WaysideSignal(String signalId, SignalValue output, boolean enabled) {
    public WaysideSignal {
        Objects.requireNonNull(signalId, "signalId");
        Objects.requireNonNull(output, "output");
        if (signalId.isBlank()) throw new IllegalArgumentException("Signal ID must not be blank");
    }

    public SignalValue outputFor(GroundBlockSection section) {
        if (!enabled || section.state() == BlockSectionState.OUT_OF_SERVICE) return new SignalValue(0);
        return output;
    }
}
