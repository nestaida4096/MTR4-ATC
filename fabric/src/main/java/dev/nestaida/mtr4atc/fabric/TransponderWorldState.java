package dev.nestaida.mtr4atc.fabric;

import dev.nestaida.mtr4atc.common.DistanceSignalBand;
import dev.nestaida.mtr4atc.common.DynamicBlockSignalBand;
import dev.nestaida.mtr4atc.common.DynamicBlockSignalProfile;
import dev.nestaida.mtr4atc.common.DynamicSignalProfile;
import dev.nestaida.mtr4atc.common.SignalValue;
import dev.nestaida.mtr4atc.common.TransponderMode;
import dev.nestaida.mtr4atc.common.TransponderVolume;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.nbt.NbtList;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.world.PersistentState;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Per-dimension durable index; unlike chunk block entities it is available to TSC while chunks are unloaded. */
public final class TransponderWorldState extends PersistentState {
    private static final String KEY = "mtr4_atc_transponders";
    public record Entry(long pos, TransponderVolume volume) { }
    private final Map<Long, TransponderVolume> entries = new HashMap<>();

    public static TransponderWorldState get(ServerWorld world) {
        return world.getPersistentStateManager().getOrCreate(
                TransponderWorldState::fromNbt, TransponderWorldState::new, KEY);
    }

    private static TransponderWorldState fromNbt(NbtCompound nbt) {
        TransponderWorldState state = new TransponderWorldState();
        NbtList list = nbt.getList("Entries", NbtElement.COMPOUND_TYPE);
        for (int i = 0; i < list.size(); i++) {
            try {
                TransponderVolume volume = readVolume(list.getCompound(i));
                state.entries.put(list.getCompound(i).getLong("Pos"), volume);
            } catch (RuntimeException invalid) {
                Mtr4AtcFabric.LOGGER.warn("Skipping invalid saved transponder index entry {}", i, invalid);
            }
        }
        return state;
    }

    public synchronized void put(long pos, TransponderVolume volume) {
        entries.put(pos, volume);
        markDirty();
    }

    public synchronized void replaceChunk(net.minecraft.util.math.ChunkPos chunk, List<Entry> replacements) {
        entries.entrySet().removeIf(entry -> new net.minecraft.util.math.ChunkPos(net.minecraft.util.math.BlockPos.fromLong(entry.getKey())).equals(chunk));
        for (Entry entry : replacements) entries.put(entry.pos(), entry.volume());
        markDirty();
    }

    public synchronized void remove(long pos) {
        if (entries.remove(pos) != null) markDirty();
    }

    public synchronized List<TransponderVolume> volumes() {
        return List.copyOf(entries.values());
    }

    @Override public synchronized NbtCompound writeNbt(NbtCompound nbt) {
        NbtList list = new NbtList();
        entries.forEach((pos, volume) -> {
            NbtCompound entry = new NbtCompound();
            entry.putLong("Pos", pos);
            writeVolume(entry, volume);
            list.add(entry);
        });
        nbt.put("Entries", list);
        return nbt;
    }

    private static void writeVolume(NbtCompound n, TransponderVolume v) {
        n.putString("Dimension", v.dimension()); n.putString("Id", v.transponderId());
        n.putDouble("MinX", v.minX()); n.putDouble("MinY", v.minY()); n.putDouble("MinZ", v.minZ());
        n.putDouble("MaxX", v.maxX()); n.putDouble("MaxY", v.maxY()); n.putDouble("MaxZ", v.maxZ());
        n.putInt("Output", v.output().value()); n.putString("Mode", v.mode().name()); n.putBoolean("ContinuousSignal", v.continuousSignal());
        if (v.mode() == TransponderMode.DYNAMIC) {
            n.putInt("Clear", v.dynamicProfile().clearValue()); n.putInt("Unknown", v.dynamicProfile().unknownValue());
            NbtList bands = new NbtList();
            for (DistanceSignalBand b : v.dynamicProfile().bands()) {
                NbtCompound x = new NbtCompound(); x.putDouble("Limit", b.maximumDistanceMeters()); x.putInt("Value", b.signalValue()); bands.add(x);
            }
            n.put("DistanceBands", bands);
        } else if (v.mode() == TransponderMode.DYNAMIC_BLOCKS) {
            n.putInt("Clear", v.dynamicBlockProfile().clearValue()); n.putInt("Unknown", v.dynamicBlockProfile().unknownValue());
            NbtList bands = new NbtList();
            for (DynamicBlockSignalBand b : v.dynamicBlockProfile().bands()) {
                NbtCompound x = new NbtCompound(); x.putInt("Limit", b.maximumBlockCount()); x.putInt("Value", b.signalValue()); bands.add(x);
            }
            n.put("BlockBands", bands);
        }
    }

    private static TransponderVolume readVolume(NbtCompound n) {
        TransponderMode mode = TransponderMode.valueOf(n.getString("Mode"));
        DynamicSignalProfile distance = null;
        DynamicBlockSignalProfile blocks = null;
        if (mode == TransponderMode.DYNAMIC) {
            NbtList list = n.getList("DistanceBands", NbtElement.COMPOUND_TYPE);
            List<DistanceSignalBand> bands = new ArrayList<>();
            for (int i = 0; i < list.size(); i++) bands.add(new DistanceSignalBand(list.getCompound(i).getDouble("Limit"), list.getCompound(i).getInt("Value")));
            distance = new DynamicSignalProfile(bands, n.getInt("Clear"), n.getInt("Unknown"));
        } else if (mode == TransponderMode.DYNAMIC_BLOCKS) {
            NbtList list = n.getList("BlockBands", NbtElement.COMPOUND_TYPE);
            List<DynamicBlockSignalBand> bands = new ArrayList<>();
            for (int i = 0; i < list.size(); i++) bands.add(new DynamicBlockSignalBand(list.getCompound(i).getInt("Limit"), list.getCompound(i).getInt("Value")));
            blocks = new DynamicBlockSignalProfile(bands, n.getInt("Clear"), n.getInt("Unknown"));
        }
        return new TransponderVolume(n.getString("Dimension"), n.getString("Id"),
                n.getDouble("MinX"), n.getDouble("MinY"), n.getDouble("MinZ"),
                n.getDouble("MaxX"), n.getDouble("MaxY"), n.getDouble("MaxZ"),
                new SignalValue(n.getInt("Output")), 0, 0, 0, false, mode, distance, blocks, n.getBoolean("ContinuousSignal"));
    }
}
