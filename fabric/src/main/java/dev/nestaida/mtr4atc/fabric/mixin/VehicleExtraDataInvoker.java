package dev.nestaida.mtr4atc.fabric.mixin;
import org.mtr.core.data.VehicleExtraData; import org.spongepowered.asm.mixin.Mixin; import org.spongepowered.asm.mixin.gen.Invoker;
@Mixin(value=VehicleExtraData.class,remap=false)
public interface VehicleExtraDataInvoker {
 @Invoker(value="setPowerLevel",remap=false) void mtr4atc$setPowerLevel(int value);
 @Invoker(value="setSpeedTarget",remap=false) void mtr4atc$setSpeedTarget(double value);
}
