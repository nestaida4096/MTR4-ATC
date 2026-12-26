package dev.nestaida.mtr4atc.common;

import java.util.EnumMap;
import java.util.Map;
import java.util.Objects;

/** Configurable mapping from ground-side aspects to opaque signed 32-bit vehicle values. */
public final class SignalOutputTable {
    private final Map<SignalAspect, SignalValue> outputs;

    public SignalOutputTable(Map<SignalAspect, SignalValue> outputs) {
        Objects.requireNonNull(outputs, "outputs");
        EnumMap<SignalAspect, SignalValue> copy = new EnumMap<>(SignalAspect.class);
        outputs.forEach((aspect, value) ->
                copy.put(Objects.requireNonNull(aspect, "aspect"), Objects.requireNonNull(value, "value")));
        this.outputs = Map.copyOf(copy);
    }

    /** Missing aspects, disabled outputs, and out-of-service sections fail safe to integer zero. */
    public SignalValue select(SignalAspect aspect, boolean enabled, GroundBlockSection section) {
        Objects.requireNonNull(aspect, "aspect");
        Objects.requireNonNull(section, "section");
        if (!enabled || section.state() == BlockSectionState.OUT_OF_SERVICE) return new SignalValue(0);
        return outputs.getOrDefault(aspect, new SignalValue(0));
    }

    public Map<SignalAspect, SignalValue> outputs() {
        return outputs;
    }
}
