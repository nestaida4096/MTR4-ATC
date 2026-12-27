package dev.nestaida.mtr4atc.fabric.mixin.access;

import org.mtr.core.generated.data.VehicleSchema;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Narrow access to the route progress and current speed fields maintained by TSC. */
@Mixin(value = VehicleSchema.class, remap = false)
public interface VehicleSchemaAccessor {
    @Accessor(value = "railProgress", remap = false)
    double mtr4atc$getRailProgress();

    @Accessor(value = "railProgress", remap = false)
    void mtr4atc$setRailProgress(double value);

    @Accessor(value = "speed", remap = false)
    double mtr4atc$getSpeed();

    @Accessor(value = "speed", remap = false)
    void mtr4atc$setSpeed(double value);
}
