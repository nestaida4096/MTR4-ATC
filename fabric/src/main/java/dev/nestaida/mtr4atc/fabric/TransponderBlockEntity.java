package dev.nestaida.mtr4atc.fabric;

import dev.nestaida.mtr4atc.common.DistanceSignalBand;
import dev.nestaida.mtr4atc.common.DynamicBlockSignalBand;
import dev.nestaida.mtr4atc.common.DynamicBlockSignalProfile;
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
    private DynamicBlockSignalProfile dynamicBlockProfile;
    private UUID owner;
    private double anchorX = Double.NaN, anchorY = Double.NaN, anchorZ = Double.NaN;

    public TransponderBlockEntity(BlockPos pos, BlockState state) {
        super(Mtr4AtcFabric.TRANSPONDER_ENTITY, pos, state);
        transponderId = "tp-" + java.util.UUID.randomUUID().toString().replace("-", "").substring(0, 16);
    }

    public int getSignalValue() {
        if (mode == TransponderMode.DYNAMIC && dynamicProfile != null) return dynamicProfile.unknownValue();
        if (mode == TransponderMode.DYNAMIC_BLOCKS && dynamicBlockProfile != null) return dynamicBlockProfile.unknownValue();
        return signalValue;
    }
    public boolean isRailCircuit() { return getCachedState().isOf(Mtr4AtcFabric.RAIL_CIRCUIT); }
    public String getTransponderId() { return transponderId; }
    public TransponderMode getMode() { return mode; }
    public DynamicSignalProfile getDynamicProfile() { return dynamicProfile; }
    public DynamicBlockSignalProfile getDynamicBlockProfile() { return dynamicBlockProfile; }
    public UUID getOwner() { return owner; }
    public boolean isOwner(UUID playerId) { return owner != null && owner.equals(playerId); }
    public void assignOwnerIfAbsent(UUID playerId) { if (owner == null && playerId != null) { owner = playerId; markDirty(); } }

    public double getAnchorX() { return Double.isFinite(anchorX) ? anchorX : pos.getX() + 0.5; }
    public double getAnchorY() { return Double.isFinite(anchorY) ? anchorY : pos.getY() + 1.0; }
    public double getAnchorZ() { return Double.isFinite(anchorZ) ? anchorZ : pos.getZ() + 0.5; }

    public void setAnchor(double x, double y, double z) {
        if (!Double.isFinite(x) || !Double.isFinite(y) || !Double.isFinite(z)
                || x < pos.getX() || x > pos.getX() + 1 || y < pos.getY() + 1 || y > pos.getY() + 2
                || z < pos.getZ() || z > pos.getZ() + 1)
            throw new IllegalArgumentException("Anchor must be within the rail-height cell directly above the terminal");
        anchorX = x; anchorY = y; anchorZ = z; refresh();
    }

    public void configure(String id, int value) { configureStatic(id, value); }
    public void configureStatic(String id, int value) {
        validateId(id); transponderId = id; signalValue = value; mode = TransponderMode.STATIC;
        dynamicProfile = null; dynamicBlockProfile = null; refresh();
    }
    public void configureDynamic(String id, DynamicSignalProfile profile) {
        validateId(id);
        if (profile == null) throw new IllegalArgumentException("dynamic profile must not be null");
        transponderId = id; mode = TransponderMode.DYNAMIC; dynamicProfile = profile; dynamicBlockProfile = null;
        signalValue = profile.unknownValue(); refresh();
    }
    public void configureDynamicBlocks(String id, DynamicBlockSignalProfile profile) {
        validateId(id);
        if (profile == null) throw new IllegalArgumentException("dynamic block profile must not be null");
        transponderId = id; mode = TransponderMode.DYNAMIC_BLOCKS; dynamicBlockProfile = profile; dynamicProfile = null;
        signalValue = profile.unknownValue(); refresh();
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

    @Override protected void writeNbt(NbtCompound nbt) {
        super.writeNbt(nbt);
        nbt.putInt("SignalValue", signalValue);
        nbt.putString("TransponderId", transponderId);
        nbt.putString("Mode", mode.name());
        if (owner != null) nbt.putUuid("Owner", owner);
        if (Double.isFinite(anchorX) && Double.isFinite(anchorY) && Double.isFinite(anchorZ)) {
            nbt.putDouble("AnchorX", anchorX); nbt.putDouble("AnchorY", anchorY); nbt.putDouble("AnchorZ", anchorZ);
        }
        if (mode == TransponderMode.DYNAMIC && dynamicProfile != null) {
            nbt.putInt("ClearValue", dynamicProfile.clearValue());
            nbt.putInt("UnknownValue", dynamicProfile.unknownValue());
            NbtList bands = new NbtList();
            for (DistanceSignalBand band : dynamicProfile.bands()) {
                NbtCompound entry = new NbtCompound();
                entry.putDouble("MaximumDistance", band.maximumDistanceMeters());
                entry.putInt("SignalValue", band.signalValue()); bands.add(entry);
            }
            nbt.put("DistanceBands", bands);
        } else if (mode == TransponderMode.DYNAMIC_BLOCKS && dynamicBlockProfile != null) {
            nbt.putInt("BlockClearValue", dynamicBlockProfile.clearValue());
            nbt.putInt("BlockUnknownValue", dynamicBlockProfile.unknownValue());
            NbtList bands = new NbtList();
            for (DynamicBlockSignalBand band : dynamicBlockProfile.bands()) {
                NbtCompound entry = new NbtCompound();
                entry.putInt("MaximumBlockCount", band.maximumBlockCount());
                entry.putInt("SignalValue", band.signalValue()); bands.add(entry);
            }
            nbt.put("BlockCountBands", bands);
        }
    }

    @Override public void readNbt(NbtCompound nbt) {
        super.readNbt(nbt);
        signalValue = nbt.getInt("SignalValue");
        String storedId = nbt.contains("TransponderId") ? nbt.getString("TransponderId") : "";
        transponderId = storedId.isBlank() || storedId.equals("default")
                ? "tp-" + java.util.UUID.randomUUID().toString().replace("-", "").substring(0, 16) : storedId;
        owner = nbt.containsUuid("Owner") ? nbt.getUuid("Owner") : null;
        anchorX = nbt.contains("AnchorX") ? nbt.getDouble("AnchorX") : Double.NaN;
        anchorY = nbt.contains("AnchorY") ? nbt.getDouble("AnchorY") : Double.NaN;
        anchorZ = nbt.contains("AnchorZ") ? nbt.getDouble("AnchorZ") : Double.NaN;
        mode = TransponderMode.STATIC; dynamicProfile = null; dynamicBlockProfile = null;
        String storedMode = nbt.getString("Mode");
        try {
            if ("DYNAMIC".equals(storedMode)) {
                NbtList entries = nbt.getList("DistanceBands", NbtElement.COMPOUND_TYPE);
                List<DistanceSignalBand> bands = new ArrayList<>();
                for (int i = 0; i < entries.size(); i++) {
                    NbtCompound entry = entries.getCompound(i);
                    bands.add(new DistanceSignalBand(entry.getDouble("MaximumDistance"), entry.getInt("SignalValue")));
                }
                dynamicProfile = new DynamicSignalProfile(bands, nbt.getInt("ClearValue"), nbt.getInt("UnknownValue"));
                mode = TransponderMode.DYNAMIC;
            } else if ("DYNAMIC_BLOCKS".equals(storedMode)) {
                NbtList entries = nbt.getList("BlockCountBands", NbtElement.COMPOUND_TYPE);
                List<DynamicBlockSignalBand> bands = new ArrayList<>();
                for (int i = 0; i < entries.size(); i++) {
                    NbtCompound entry = entries.getCompound(i);
                    bands.add(new DynamicBlockSignalBand(entry.getInt("MaximumBlockCount"), entry.getInt("SignalValue")));
                }
                dynamicBlockProfile = new DynamicBlockSignalProfile(bands, nbt.getInt("BlockClearValue"), nbt.getInt("BlockUnknownValue"));
                mode = TransponderMode.DYNAMIC_BLOCKS;
            }
        } catch (RuntimeException invalidProfile) {
            mode = TransponderMode.STATIC; dynamicProfile = null; dynamicBlockProfile = null;
        }
    }
}
