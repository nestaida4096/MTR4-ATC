package dev.nestaida.mtr4atc.fabric.mixin.access;

import org.mtr.core.generated.data.VehicleSchema;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Read-only access to the route-global progress maintained by TSC. */
@Mixin(value = VehicleSchema.class, remap = false)
public interface VehicleSchemaAccessor {
    @Accessor(value = "railProgress", remap = false)
    double mtr4atc$getRailProgress();
}
