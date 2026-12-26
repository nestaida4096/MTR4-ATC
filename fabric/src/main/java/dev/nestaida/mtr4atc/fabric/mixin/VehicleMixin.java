package dev.nestaida.mtr4atc.fabric.mixin;

import dev.nestaida.mtr4atc.fabric.tsc.VehicleSnapshotBridge;
import org.mtr.core.data.Vehicle;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Vehicle.class)
public abstract class VehicleMixin {
    @Shadow @Final private boolean isClientside;

    @Inject(method = "simulate", at = @At("TAIL"))
    private void mtr4atc$captureServerVehicle(CallbackInfo ci) {
        VehicleSnapshotBridge.capture((Vehicle) (Object) this, isClientside);
    }
}
