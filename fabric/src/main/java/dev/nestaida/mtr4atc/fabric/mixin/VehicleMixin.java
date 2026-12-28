package dev.nestaida.mtr4atc.fabric.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import dev.nestaida.mtr4atc.common.AtcSpeedLimit;
import dev.nestaida.mtr4atc.fabric.VehicleScriptRuntime;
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
import org.spongepowered.asm.mixin.gen.Invoker;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = Vehicle.class, remap = false)
public abstract class VehicleMixin {
    @Shadow(remap = false) @Final private boolean isClientside;
    @Shadow(remap = false) private double deviationSpeedAdjustment;

    @Invoker(value = "isCurrentlyManual", remap = false)
    protected abstract boolean mtr4atc$isCurrentlyManual();

    /**
     * MTR computes a local speedTarget inside simulateMoving and immediately uses that local
     * value for acceleration/deceleration. Changing VehicleExtraData.speedTarget at TAIL only
     * changes the value sent to clients; it is too late to constrain server physics.
     *
     * Clamp each source of MTR's local target at the invocation site, before the local value
     * is used by the physics step. Path data itself remains untouched because it is shared.
     */
    private double mtr4atc$capLocalSpeedTarget(double original, double adjustment) {
        if (isClientside || original < 0) return original;
        Double limit = VehicleScriptRuntime.speedLimitMetersPerMillisecond((Vehicle) (Object) this);
        if (limit == null) return original;
        double factor = Double.isFinite(adjustment) && adjustment > 0 ? adjustment : 1;
        double capped = AtcSpeedLimit.clampSpeedTarget(original, limit / factor);
        if (Double.compare(capped, original) != 0) VehicleScriptRuntime.recordClampedTick();
        return capped;
    }

    @ModifyExpressionValue(
            method = "simulateMoving",
            at = @At(value = "INVOKE",
                    target = "Lorg/mtr/core/data/PathData;getSpeedLimitMetersPerMillisecond()D"),
            remap = false)
    private double mtr4atc$capPathSpeedTarget(double original) {
        return mtr4atc$capLocalSpeedTarget(original, deviationSpeedAdjustment);
    }

    @ModifyExpressionValue(
            method = "simulateMoving",
            at = @At(value = "INVOKE",
                    target = "Lorg/mtr/core/data/Siding;getUpcomingSlowerSpeed(Lorg/mtr/libraries/it/unimi/dsi/fastutil/objects/ObjectList;IDDD)D"),
            remap = false)
    private double mtr4atc$capUpcomingSpeedTarget(double original) {
        return mtr4atc$capLocalSpeedTarget(original, deviationSpeedAdjustment);
    }

    @ModifyExpressionValue(
            method = "simulateMoving",
            at = @At(value = "INVOKE",
                    target = "Lorg/mtr/core/data/VehicleExtraData;getMaxManualSpeed()D"),
            remap = false)
    private double mtr4atc$capManualSpeedTarget(double original) {
        return mtr4atc$capLocalSpeedTarget(original, 1);
    }

    /** Apply MTR's normal service brake while a manual train is under a latched ATC 0. */
    @ModifyExpressionValue(
            method = "simulateMoving",
            at = @At(value = "INVOKE",
                    target = "Lorg/mtr/core/data/VehicleExtraData;getPowerLevel()I"),
            remap = false)
    private int mtr4atc$brakeForManualAtcStop(int original) {
        Vehicle vehicle = (Vehicle) (Object) this;
        return !isClientside && mtr4atc$isCurrentlyManual()
                && VehicleScriptRuntime.isStopLatched(vehicle)
                ? -Vehicle.POWER_LEVEL_RATIO : original;
    }

    /**
     * A zero-speed ATC action is a latched stop, not a momentary speed target.
     * MTR calls simulateStopped only after speed has reached zero. Automatic
     * operation acknowledges the stop at that point; manual operation remains
     * held until the driver explicitly requests reset.
     */
    @Inject(method = "simulateStopped", at = @At("HEAD"), cancellable = true, remap = false)
    private void mtr4atc$handleStoppedAtcLatch(long millisElapsed,
            ObjectArrayList<Object2ObjectAVLTreeMap<Position, Object2ObjectAVLTreeMap<Position, VehiclePosition>>> vehiclePositions,
            int currentIndex, CallbackInfo ci) {
        if (isClientside) return;
        Vehicle vehicle = (Vehicle) (Object) this;
        if (!VehicleScriptRuntime.isStopLatched(vehicle)) return;
        if (mtr4atc$isCurrentlyManual()) {
            ci.cancel();
            return;
        }
        VehicleScriptRuntime.recoverAutomaticStop(vehicle);
    }

    @Inject(method = "simulate", at = @At("TAIL"), remap = false)
    private void mtr4atc$captureAfterSimulation(long millisElapsed,
            ObjectArrayList<Object2ObjectAVLTreeMap<Position, Object2ObjectAVLTreeMap<Position, VehiclePosition>>> vehiclePositions,
            Long2LongAVLTreeMap vehicleTimesAlongRoute, CallbackInfo ci) {
        VehicleSnapshotBridge.capture((Vehicle) (Object) this, isClientside, vehiclePositions);
    }
}
