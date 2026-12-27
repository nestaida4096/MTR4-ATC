package dev.nestaida.mtr4atc.fabric.mixin;

import dev.nestaida.mtr4atc.fabric.tsc.VehicleSnapshotBridge;
import org.mtr.core.data.Position;
import org.mtr.core.data.Vehicle;
import org.mtr.core.data.VehiclePosition;
import org.mtr.libraries.it.unimi.dsi.fastutil.longs.Long2LongAVLTreeMap;
import org.mtr.libraries.it.unimi.dsi.fastutil.objects.Object2ObjectAVLTreeMap;
import org.mtr.libraries.it.unimi.dsi.fastutil.objects.ObjectArrayList;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = Vehicle.class, remap = false)
public abstract class VehicleMixin {
    @Shadow(remap = false) @Final private boolean isClientside;

    @Inject(method = "simulate", at = @At("TAIL"), remap = false)
    private void mtr4atc$captureServerVehicle(long millisElapsed,
            ObjectArrayList<Object2ObjectAVLTreeMap<Position, Object2ObjectAVLTreeMap<Position, VehiclePosition>>> vehiclePositions,
            Long2LongAVLTreeMap vehicleTimesAlongRoute, CallbackInfo ci) {
        VehicleSnapshotBridge.capture((Vehicle) (Object) this, isClientside, vehiclePositions);
    }
}
