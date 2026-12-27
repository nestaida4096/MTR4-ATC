package dev.nestaida.mtr4atc.fabric.mixin;

import org.mtr.core.data.PathData;
import org.mtr.core.data.Vehicle;
import org.mtr.libraries.it.unimi.dsi.fastutil.doubles.DoubleDoubleImmutablePair;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/** Accesses TSC's native route-distance to rail-coordinate conversion. */
@Mixin(value = Vehicle.class, remap = false)
public interface VehicleOccupancyInvoker {
    @Invoker(value = "getBlockedBounds", remap = false)
    static DoubleDoubleImmutablePair mtr4atc$getBlockedBounds(PathData path, double startDistance, double endDistance) {
        throw new AssertionError("Mixin invoker was not transformed");
    }
}
