package dev.nestaida.mtr4atc.fabric;

import net.minecraft.block.BlockState;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;

public final class TransponderBlockEntity extends BlockEntity {
    private int signalValue;
    private String transponderId;

    public TransponderBlockEntity(BlockPos pos, BlockState state) {
        super(Mtr4AtcFabric.TRANSPONDER_ENTITY, pos, state);
        transponderId = "tp-" + java.util.UUID.randomUUID().toString().replace("-", "").substring(0, 16);
    }

    public int getSignalValue() { return signalValue; }
    public String getTransponderId() { return transponderId; }

    public void configure(String id, int value) {
        if (id == null || id.isBlank()) throw new IllegalArgumentException("transponder id must not be blank");
        this.transponderId = id;
        this.signalValue = value;
        markDirty();
        if (world instanceof ServerWorld serverWorld) {
            TransponderRegistry.refresh(serverWorld, this);
            world.updateListeners(pos, getCachedState(), getCachedState(), 3);
        }
    }

    @Override
    protected void writeNbt(NbtCompound nbt) {
        super.writeNbt(nbt);
        nbt.putInt("SignalValue", signalValue);
        nbt.putString("TransponderId", transponderId);
    }

    @Override
    public void readNbt(NbtCompound nbt) {
        super.readNbt(nbt);
        signalValue = nbt.getInt("SignalValue");
        String storedId = nbt.contains("TransponderId") ? nbt.getString("TransponderId") : "";
        transponderId = storedId.isBlank() || storedId.equals("default")
                ? "tp-" + java.util.UUID.randomUUID().toString().replace("-", "").substring(0, 16)
                : storedId;
    }
}
