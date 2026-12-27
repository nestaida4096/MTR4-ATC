package dev.nestaida.mtr4atc.fabric.mixin;

import dev.nestaida.mtr4atc.common.AtcSpeedLimit;
import dev.nestaida.mtr4atc.fabric.VehicleScriptRuntime;
import dev.nestaida.mtr4atc.fabric.mixin.VehicleExtraDataInvoker;
import dev.nestaida.mtr4atc.fabric.mixin.access.VehicleSchemaAccessor;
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

    @Inject(method = "simulateMoving", at = @At("TAIL"), remap = false)
    private void mtr4atc$publishAtcSpeedTarget(long millisElapsed,
            ObjectArrayList<Object2ObjectAVLTreeMap<Position, Object2ObjectAVLTreeMap<Position, VehiclePosition>>> vehiclePositions,
            int currentIndex, CallbackInfo ci) {
        if (isClientside) return;
        Vehicle vehicle = (Vehicle) (Object) this;
        Double limit = VehicleScriptRuntime.speedLimitMetersPerMillisecond(vehicle);
        if (limit == null) return;

        // Publish the cap before Vehicle.simulate calls writeVehiclePositions/checkForUpdate,
        // ensuring that the capped target is included in this tick's client synchronization.
        VehicleExtraDataInvoker extraData = (VehicleExtraDataInvoker) vehicle.vehicleExtraData;
        double mtrTarget = vehicle.vehicleExtraData.getSpeedTarget();
        double cappedTarget = AtcSpeedLimit.clampSpeedTarget(mtrTarget, limit);
        if (Double.compare(cappedTarget, mtrTarget) != 0) {
            extraData.mtr4atc$setSpeedTarget(cappedTarget);
        }
    }

    @Inject(method = "simulate", at = @At("TAIL"), remap = false)
    private void mtr4atc$applyAtcLimitAndCapture(long millisElapsed,
            ObjectArrayList<Object2ObjectAVLTreeMap<Position, Object2ObjectAVLTreeMap<Position, VehiclePosition>>> vehiclePositions,
            Long2LongAVLTreeMap vehicleTimesAlongRoute, CallbackInfo ci) {
        Vehicle vehicle = (Vehicle) (Object) this;
        if (!isClientside) {
            VehicleSchemaAccessor access = (VehicleSchemaAccessor) vehicle;
            Double limit = VehicleScriptRuntime.speedLimitMetersPerMillisecond(vehicle);
            if (limit != null) {
                AtcSpeedLimit.Result clamped = AtcSpeedLimit.clamp(
                        access.mtr4atc$getSpeed(), access.mtr4atc$getRailProgress(), millisElapsed, limit);
                if (clamped.speedMetersPerMillisecond() != access.mtr4atc$getSpeed()) {
                    access.mtr4atc$setSpeed(clamped.speedMetersPerMillisecond());
                    access.mtr4atc$setRailProgress(clamped.railProgress());
                    VehicleScriptRuntime.recordClampedTick();
                }
            }
        }
        VehicleSnapshotBridge.capture(vehicle, isClientside, vehiclePositions);
    }
}
