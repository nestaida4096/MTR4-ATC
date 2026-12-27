package dev.nestaida.mtr4atc.fabric;

import dev.nestaida.mtr4atc.common.DistanceSignalBand;
import dev.nestaida.mtr4atc.common.DynamicSignalProfile;
import dev.nestaida.mtr4atc.common.TransponderMode;
import net.minecraft.block.BlockState;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtList;
import net.minecraft.nbt.NbtElement;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

public final class TransponderBlockEntity extends BlockEntity {
    private int signalValue;
    private String transponderId;
    private TransponderMode mode = TransponderMode.STATIC;
    private DynamicSignalProfile dynamicProfile;
    private UUID owner;

    public TransponderBlockEntity(BlockPos pos, BlockState state) {
        super(Mtr4AtcFabric.TRANSPONDER_ENTITY, pos, state);
        transponderId = "tp-" + java.util.UUID.randomUUID().toString().replace("-", "").substring(0, 16);
    }

    /** Static output; for dynamic mode this returns the configured unknown-observation fallback. */
    public int getSignalValue() {
        return mode == TransponderMode.DYNAMIC && dynamicProfile != null
                ? dynamicProfile.unknownValue() : signalValue;
    }
    public String getTransponderId() { return transponderId; }
    public TransponderMode getMode() { return mode; }
    public DynamicSignalProfile getDynamicProfile() { return dynamicProfile; }
    public UUID getOwner() { return owner; }
    public boolean isOwner(UUID playerId) { return owner != null && owner.equals(playerId); }
    public void assignOwnerIfAbsent(UUID playerId) { if (owner == null && playerId != null) { owner = playerId; markDirty(); } }

    /** Backwards-compatible configuration path; legacy callers always configure a static terminal. */
    public void configure(String id, int value) { configureStatic(id, value); }

    public void configureStatic(String id, int value) {
        validateId(id);
        transponderId = id;
        signalValue = value;
        mode = TransponderMode.STATIC;
        dynamicProfile = null;
        refresh();
    }

    public void configureDynamic(String id, DynamicSignalProfile profile) {
        validateId(id);
        if (profile == null) throw new IllegalArgumentException("dynamic profile must not be null");
        transponderId = id;
        mode = TransponderMode.DYNAMIC;
        dynamicProfile = profile;
        signalValue = profile.unknownValue();
        refresh();
    }

    private static void validateId(String id) {
        if (id == null || id.isBlank()) throw new IllegalArgumentException("transponder id must not be blank");
    }

    private void refresh() {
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
        nbt.putString("Mode", mode.name());
        if (owner != null) nbt.putUuid("Owner", owner);
        if (mode == TransponderMode.DYNAMIC && dynamicProfile != null) {
            nbt.putInt("ClearValue", dynamicProfile.clearValue());
            nbt.putInt("UnknownValue", dynamicProfile.unknownValue());
            NbtList bands = new NbtList();
            for (DistanceSignalBand band : dynamicProfile.bands()) {
                NbtCompound entry = new NbtCompound();
                entry.putDouble("MaximumDistance", band.maximumDistanceMeters());
                entry.putInt("SignalValue", band.signalValue());
                bands.add(entry);
            }
            nbt.put("DistanceBands", bands);
        }
    }

    @Override
    public void readNbt(NbtCompound nbt) {
        super.readNbt(nbt);
        signalValue = nbt.getInt("SignalValue");
        String storedId = nbt.contains("TransponderId") ? nbt.getString("TransponderId") : "";
        transponderId = storedId.isBlank() || storedId.equals("default")
                ? "tp-" + java.util.UUID.randomUUID().toString().replace("-", "").substring(0, 16)
                : storedId;
        owner = nbt.containsUuid("Owner") ? nbt.getUuid("Owner") : null;
        mode = TransponderMode.STATIC;
        dynamicProfile = null;
        if (nbt.contains("Mode") && "DYNAMIC".equals(nbt.getString("Mode"))) {
            try {
                NbtList entries = nbt.getList("DistanceBands", NbtElement.COMPOUND_TYPE);
                List<DistanceSignalBand> bands = new ArrayList<>();
                for (int i = 0; i < entries.size(); i++) {
                    NbtCompound entry = entries.getCompound(i);
                    bands.add(new DistanceSignalBand(
                            entry.getDouble("MaximumDistance"), entry.getInt("SignalValue")));
                }
                dynamicProfile = new DynamicSignalProfile(bands,
                        nbt.getInt("ClearValue"), nbt.getInt("UnknownValue"));
                mode = TransponderMode.DYNAMIC;
            } catch (RuntimeException invalidProfile) {
                // Corrupt/unsupported dynamic configuration is downgraded to static fallback.
                mode = TransponderMode.STATIC;
                dynamicProfile = null;
            }
        }
    }
}
