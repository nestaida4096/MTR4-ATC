package dev.nestaida.mtr4atc.fabric.mixin;

import dev.nestaida.mtr4atc.fabric.tsc.SimulatorContext;
import org.mtr.core.simulation.Simulator;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = Simulator.class, remap = false)
public abstract class SimulatorMixin {
    @Unique private Simulator mtr4atc$previousSimulator;

    @Inject(method = "tick", at = @At("HEAD"), remap = false)
    private void mtr4atc$enterTick(CallbackInfo ci) {
        mtr4atc$previousSimulator = SimulatorContext.enter((Simulator) (Object) this);
    }

    @Inject(method = "tick", at = @At("RETURN"), remap = false)
    private void mtr4atc$exitTick(CallbackInfo ci) {
        SimulatorContext.exit(mtr4atc$previousSimulator);
        mtr4atc$previousSimulator = null;
    }
}
