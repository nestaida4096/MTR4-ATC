package dev.nestaida.mtr4atc.common;

import java.util.Objects;

/** Derives a wayside aspect exclusively from ground-owned section and route state. */
public final class GroundSignalController {
    private final GroundInterlocking interlocking;
    private final SignalOutputTable outputs;

    public GroundSignalController(GroundInterlocking interlocking, SignalOutputTable outputs) {
        this.interlocking = Objects.requireNonNull(interlocking, "interlocking");
        this.outputs = Objects.requireNonNull(outputs, "outputs");
    }

    /**
     * The protected section governs STOP; the next section governs CAUTION.
     * A missing/competing route is always STOP. An out-of-service protected
     * section is fail-safe integer zero through SignalOutputTable.
     */
    public SignalValue output(BlockSectionId protectedSection, BlockSectionId nextSection,
                              boolean enabled, boolean routeAvailable) {
        GroundBlockSection protectedState = interlocking.get(protectedSection);
        if (!enabled || !routeAvailable || protectedState.state() != BlockSectionState.CLEAR) {
            return outputs.select(SignalAspect.STOP, enabled, protectedState);
        }
        if (nextSection != null) {
            GroundBlockSection nextState = interlocking.get(nextSection);
            if (nextState.state() == BlockSectionState.OUT_OF_SERVICE) {
                return outputs.select(SignalAspect.STOP, true, protectedState);
            }
            if (nextState.state() == BlockSectionState.OCCUPIED || nextState.state() == BlockSectionState.RESERVED) {
                return outputs.select(SignalAspect.CAUTION, true, protectedState);
            }
        }
        return outputs.select(SignalAspect.PROCEED, true, protectedState);
    }
}
