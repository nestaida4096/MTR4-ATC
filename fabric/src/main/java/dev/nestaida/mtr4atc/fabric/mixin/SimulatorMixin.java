package dev.nestaida.mtr4atc.fabric.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import dev.nestaida.mtr4atc.fabric.tsc.SimulatorContext;
import dev.nestaida.mtr4atc.fabric.tsc.TscRailGraphBridge;
import org.mtr.core.simulation.Simulator;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = Simulator.class, remap = false)
public abstract class SimulatorMixin {
    @WrapMethod(method = "tick", remap = false)
    private void mtr4atc$withSimulatorContext(Operation<Void> original) {
        Simulator simulator = (Simulator) (Object) this;
        Simulator previous = SimulatorContext.enter(simulator);
        try {
            original.call();
        } finally {
            try {
                TscRailGraphBridge.capture(simulator);
            } finally {
                SimulatorContext.exit(previous);
            }
        }
    }
}
