package dev.nestaida.mtr4atc.fabric;

import dev.nestaida.mtr4atc.common.SignalValue;
import dev.nestaida.mtr4atc.common.TransponderVolume;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.world.chunk.WorldChunk;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

public final class TransponderRegistry {
    private static final Map<String, Map<Long, Map<BlockPos, TransponderVolume>>> LOADED = new HashMap<>();
    private static final ConcurrentMap<String, Double> MAX_DYNAMIC_DISTANCE = new ConcurrentHashMap<>();
    private TransponderRegistry() {}

    public static void onChunkLoad(ServerWorld world, WorldChunk chunk) {
        String dimension = mtrDimension(world);
        long chunkKey = chunk.getPos().toLong();
        Map<BlockPos, TransponderVolume> entries = new HashMap<>();
        chunk.getBlockEntities().values().forEach(entity -> {
            if (entity instanceof TransponderBlockEntity transponder)
                entries.put(entity.getPos().toImmutable(), volume(dimension, transponder));
        });
        LOADED.computeIfAbsent(dimension, ignored -> new HashMap<>()).put(chunkKey, entries);
        recomputeMaximumDynamicDistanceMeters(dimension);
    }
    public static void onChunkUnload(ServerWorld world, WorldChunk chunk) {
        String dimension = mtrDimension(world);
        Map<Long, Map<BlockPos, TransponderVolume>> chunks = LOADED.get(dimension);
        if (chunks == null) return;
        chunks.remove(chunk.getPos().toLong());
        if (chunks.isEmpty()) LOADED.remove(dimension);
        recomputeMaximumDynamicDistanceMeters(dimension);
    }
    public static void refresh(ServerWorld world, TransponderBlockEntity entity) {
        if (world == null || entity == null || entity.isRemoved()) return;
        String dimension = mtrDimension(world);
        long chunkKey = new ChunkPos(entity.getPos()).toLong();
        Map<Long, Map<BlockPos, TransponderVolume>> chunks = LOADED.computeIfAbsent(dimension, ignored -> new HashMap<>());
        Map<BlockPos, TransponderVolume> entries = chunks.get(chunkKey);
        if (entries == null) return;
        entries.put(entity.getPos().toImmutable(), volume(dimension, entity));
        recomputeMaximumDynamicDistanceMeters(dimension);
    }
    public static void remove(ServerWorld world, BlockPos pos) {
        if (world == null) return;
        String dimension = mtrDimension(world);
        Map<Long, Map<BlockPos, TransponderVolume>> chunks = LOADED.get(dimension);
        if (chunks == null) return;
        Map<BlockPos, TransponderVolume> entries = chunks.get(new ChunkPos(pos).toLong());
        if (entries != null) { entries.remove(pos); recomputeMaximumDynamicDistanceMeters(dimension); }
    }
    public static List<TransponderVolume> volumes(String dimension) {
        Map<Long, Map<BlockPos, TransponderVolume>> chunks = LOADED.get(dimension);
        if (chunks == null) return List.of();
        List<TransponderVolume> result = new ArrayList<>();
        chunks.values().forEach(entries -> result.addAll(entries.values()));
        return List.copyOf(result);
    }
    public static double maximumDynamicDistanceMeters(String dimension) {
        return MAX_DYNAMIC_DISTANCE.getOrDefault(dimension, 0.0);
    }
    private static void recomputeMaximumDynamicDistanceMeters(String dimension) {
        Map<Long, Map<BlockPos, TransponderVolume>> chunks = LOADED.get(dimension);
        if (chunks == null) { MAX_DYNAMIC_DISTANCE.remove(dimension); return; }
        double maximum = 0;
        for (Map<BlockPos, TransponderVolume> entries : chunks.values())
            for (TransponderVolume volume : entries.values())
                if (volume.mode() == dev.nestaida.mtr4atc.common.TransponderMode.DYNAMIC)
                    maximum = Math.max(maximum, volume.dynamicProfile().bands()
                            .get(volume.dynamicProfile().bands().size() - 1).maximumDistanceMeters());
        if (maximum > 0) MAX_DYNAMIC_DISTANCE.put(dimension, maximum);
        else MAX_DYNAMIC_DISTANCE.remove(dimension);
    }
    public static void clear() { LOADED.clear(); MAX_DYNAMIC_DISTANCE.clear(); }

    /** TSC Simulator.dimension uses namespace/path, not Minecraft Identifier#toString()'s namespace:path. */
    private static String mtrDimension(ServerWorld world) {
        var id = world.getRegistryKey().getValue();
        return id.getNamespace() + "/" + id.getPath();
    }

    private static TransponderVolume volume(String dimension, TransponderBlockEntity entity) {
        double x = entity.getAnchorX(), y = entity.getAnchorY(), z = entity.getAnchorZ();
        return new TransponderVolume(dimension, entity.getTransponderId(),
                x - 0.22, y - 0.45, z - 0.22,
                x + 0.22, y + 0.95, z + 0.22,
                new SignalValue(entity.getSignalValue()), 0, 0, 0, false,
                entity.getMode(), entity.getDynamicProfile());
    }
}
