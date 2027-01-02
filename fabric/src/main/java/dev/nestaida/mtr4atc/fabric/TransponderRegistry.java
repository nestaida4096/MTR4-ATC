package dev.nestaida.mtr4atc.fabric;

import dev.nestaida.mtr4atc.common.TransponderMode;
import dev.nestaida.mtr4atc.common.TransponderVolume;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.world.chunk.WorldChunk;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

public final class TransponderRegistry {
    private static final ConcurrentMap<String, List<TransponderVolume>> INDEX = new ConcurrentHashMap<>();
    private static final ConcurrentMap<String, Double> MAX_DYNAMIC_DISTANCE = new ConcurrentHashMap<>();
    private static final ConcurrentMap<String, Integer> MAX_DYNAMIC_BLOCK_COUNT = new ConcurrentHashMap<>();
    private TransponderRegistry() {}

    /** Load durable indexes for every dimension before TSC vehicle simulation starts. */
    public static void loadServer(MinecraftServer server) {
        for (ServerWorld world : server.getWorlds()) {
            String dimension = mtrDimension(world);
            INDEX.put(dimension, TransponderWorldState.get(world).volumes());
            recomputeMaximums(dimension);
        }
        Mtr4AtcFabric.LOGGER.info("Restored transponder index for {} dimensions ({} terminals)",
                INDEX.size(), INDEX.values().stream().mapToInt(List::size).sum());
    }

    public static void onChunkLoad(ServerWorld world, WorldChunk chunk) {
        String dimension = mtrDimension(world);
        TransponderWorldState state = TransponderWorldState.get(world);
        long chunkKey = chunk.getPos().toLong();
        // Reconcile this chunk against its authoritative block entities, removing stale
        // entries for blocks broken while the chunk was unavailable.
        state.replaceChunk(chunk.getPos(), chunk.getBlockEntities().values().stream()
                .filter(TransponderBlockEntity.class::isInstance)
                .map(TransponderBlockEntity.class::cast)
                .map(entity -> new TransponderWorldState.Entry(entity.getPos().asLong(), volume(dimension, entity)))
                .toList());
        publish(dimension, state);
    }

    /** Keep durable data on unload; MTR simulation can cross terminals in unloaded chunks. */
    public static void onChunkUnload(ServerWorld world, WorldChunk chunk) { }

    public static void refresh(ServerWorld world, TransponderBlockEntity entity) {
        if (world == null || entity == null || entity.isRemoved()) return;
        String dimension = mtrDimension(world);
        TransponderWorldState state = TransponderWorldState.get(world);
        state.put(entity.getPos().asLong(), volume(dimension, entity));
        publish(dimension, state);
    }

    public static void remove(ServerWorld world, BlockPos pos) {
        if (world == null) return;
        String dimension = mtrDimension(world);
        TransponderWorldState state = TransponderWorldState.get(world);
        state.remove(pos.asLong());
        publish(dimension, state);
    }

    public static List<TransponderVolume> volumes(String dimension) {
        return INDEX.getOrDefault(dimension, List.of());
    }
    public static double maximumDynamicDistanceMeters(String dimension) { return MAX_DYNAMIC_DISTANCE.getOrDefault(dimension, 0.0); }
    public static int maximumDynamicBlockCount(String dimension) { return MAX_DYNAMIC_BLOCK_COUNT.getOrDefault(dimension, 0); }

    private static void publish(String dimension, TransponderWorldState state) {
        INDEX.put(dimension, state.volumes());
        recomputeMaximums(dimension);
    }

    private static void recomputeMaximums(String dimension) {
        double maximumDistance = 0;
        int maximumBlocks = 0;
        for (TransponderVolume volume : INDEX.getOrDefault(dimension, List.of())) {
            if (volume.mode() == TransponderMode.DYNAMIC)
                maximumDistance = Math.max(maximumDistance, volume.dynamicProfile().bands()
                        .get(volume.dynamicProfile().bands().size() - 1).maximumDistanceMeters());
            else if (volume.mode() == TransponderMode.DYNAMIC_BLOCKS)
                maximumBlocks = Math.max(maximumBlocks, volume.dynamicBlockProfile().maximumBlockCount());
        }
        if (maximumDistance > 0) MAX_DYNAMIC_DISTANCE.put(dimension, maximumDistance); else MAX_DYNAMIC_DISTANCE.remove(dimension);
        if (maximumBlocks > 0) MAX_DYNAMIC_BLOCK_COUNT.put(dimension, maximumBlocks); else MAX_DYNAMIC_BLOCK_COUNT.remove(dimension);
    }

    public static void clear() {
        INDEX.clear(); MAX_DYNAMIC_DISTANCE.clear(); MAX_DYNAMIC_BLOCK_COUNT.clear();
    }

    private static String mtrDimension(ServerWorld world) {
        var id = world.getRegistryKey().getValue();
        return id.getNamespace() + "/" + id.getPath();
    }

    private static TransponderVolume volume(String dimension, TransponderBlockEntity entity) {
        double x = entity.getAnchorX(), y = entity.getAnchorY(), z = entity.getAnchorZ();
        boolean continuous = entity.isRailCircuit();
        BlockPos pos = entity.getPos();
        double minX = continuous ? pos.getX() : x - 0.22;
        double minY = continuous ? pos.getY() + 1.0 : y - 0.45;
        double minZ = continuous ? pos.getZ() : z - 0.22;
        double maxX = continuous ? pos.getX() + 1.0 : x + 0.22;
        double maxY = continuous ? pos.getY() + 2.0 : y + 0.95;
        double maxZ = continuous ? pos.getZ() + 1.0 : z + 0.22;
        return new TransponderVolume(dimension, entity.getTransponderId(),
                minX, minY, minZ, maxX, maxY, maxZ,
                new dev.nestaida.mtr4atc.common.SignalValue(entity.getSignalValue()), 0, 0, 0, false,
                entity.getMode(), entity.getDynamicProfile(), entity.getDynamicBlockProfile(), continuous);
    }
}
