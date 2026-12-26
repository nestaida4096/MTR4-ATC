package dev.nestaida.mtr4atc.fabric.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import dev.nestaida.mtr4atc.fabric.tsc.SimulatorContext;
import org.mtr.core.simulation.Simulator;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = Simulator.class, remap = false)
public abstract class SimulatorMixin {

    /**
     * Wrap the complete TSC tick so the context is restored even when simulation throws.
     * The previous value is a stack-local, not an instance field: separate simulator
     * instances and nested calls cannot overwrite one another's restoration state.
     */
    @WrapMethod(method = "tick", remap = false)
    private void mtr4atc$withSimulatorContext(Operation<Void> original) {
        Simulator previous = SimulatorContext.enter((Simulator) (Object) this);
        try {
            original.call();
        } finally {
            SimulatorContext.exit(previous);
        }
    }
}
