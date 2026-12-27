package dev.nestaida.mtr4atc.fabric;

import dev.nestaida.mtr4atc.common.SignalValue;
import dev.nestaida.mtr4atc.common.TransponderVolume;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.world.chunk.WorldChunk;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Logical-server-thread registry populated only from loaded chunks. */
public final class TransponderRegistry {
    private static final Map<String, Map<Long, Map<BlockPos, TransponderVolume>>> LOADED = new HashMap<>();

    private TransponderRegistry() {}

    public static void onChunkLoad(ServerWorld world, WorldChunk chunk) {
        String dimension = world.getRegistryKey().getValue().toString();
        long chunkKey = chunk.getPos().toLong();
        Map<BlockPos, TransponderVolume> entries = new HashMap<>();
        chunk.getBlockEntities().values().forEach(entity -> {
            if (entity instanceof TransponderBlockEntity transponder) {
                entries.put(entity.getPos().toImmutable(), volume(dimension, transponder));
            }
        });
        LOADED.computeIfAbsent(dimension, ignored -> new HashMap<>()).put(chunkKey, entries);
    }

    public static void onChunkUnload(ServerWorld world, WorldChunk chunk) {
        String dimension = world.getRegistryKey().getValue().toString();
        Map<Long, Map<BlockPos, TransponderVolume>> chunks = LOADED.get(dimension);
        if (chunks == null) return;
        chunks.remove(chunk.getPos().toLong());
        if (chunks.isEmpty()) LOADED.remove(dimension);
    }

    public static void refresh(ServerWorld world, TransponderBlockEntity entity) {
        if (world == null || entity == null || entity.isRemoved()) return;
        String dimension = world.getRegistryKey().getValue().toString();
        long chunkKey = new ChunkPos(entity.getPos()).toLong();
        Map<Long, Map<BlockPos, TransponderVolume>> chunks =
                LOADED.computeIfAbsent(dimension, ignored -> new HashMap<>());
        Map<BlockPos, TransponderVolume> entries = chunks.get(chunkKey);
        if (entries == null) return; // Never force-load a chunk just to register a block entity.
        entries.put(entity.getPos().toImmutable(), volume(dimension, entity));
    }

    public static void remove(ServerWorld world, BlockPos pos) {
        if (world == null) return;
        String dimension = world.getRegistryKey().getValue().toString();
        Map<Long, Map<BlockPos, TransponderVolume>> chunks = LOADED.get(dimension);
        if (chunks == null) return;
        Map<BlockPos, TransponderVolume> entries = chunks.get(new ChunkPos(pos).toLong());
        if (entries != null) entries.remove(pos);
    }

    public static List<TransponderVolume> volumes(String dimension) {
        Map<Long, Map<BlockPos, TransponderVolume>> chunks = LOADED.get(dimension);
        if (chunks == null) return List.of();
        List<TransponderVolume> result = new ArrayList<>();
        chunks.values().forEach(entries -> result.addAll(entries.values()));
        return List.copyOf(result);
    }

    /** Maximum configured dynamic observation horizon for this dimension, or zero when unused. */
    public static double maximumDynamicDistanceMeters(String dimension) {
        double maximum = 0;
        for (TransponderVolume volume : volumes(dimension)) {
            if (volume.mode() == dev.nestaida.mtr4atc.common.TransponderMode.DYNAMIC) {
                var bands = volume.dynamicProfile().bands();
                maximum = Math.max(maximum, bands.get(bands.size() - 1).maximumDistanceMeters());
            }
        }
        return maximum;
    }

    public static void clear() { LOADED.clear(); }

    private static TransponderVolume volume(String dimension, TransponderBlockEntity entity) {
        BlockPos pos = entity.getPos();
        return new TransponderVolume(dimension, entity.getTransponderId(),
                pos.getX(), pos.getY(), pos.getZ(),
                pos.getX() + 1.0, pos.getY() + 1.0, pos.getZ() + 1.0,
                new SignalValue(entity.getSignalValue()), 0, 0, 0, false,
                entity.getMode(), entity.getDynamicProfile());
    }
}
